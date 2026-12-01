package dev.sonder.mobile.data.local

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import dev.sonder.mobile.playback.RustCoreBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

sealed interface ScanProgressState {
    data object Idle : ScanProgressState
    data class Scanning(val rootName: String, val done: Int, val total: Int) : ScanProgressState
    data class Completed(val added: Int, val updated: Int, val removed: Int, val unchanged: Int) : ScanProgressState
    data class Failed(val message: String) : ScanProgressState
}

data class ScanSummary(
    val added: Int = 0,
    val updated: Int = 0,
    val removed: Int = 0,
    val unchanged: Int = 0,
    val error: String? = null,
)

class LocalLibraryScanner(
    private val context: Context,
    private val db: LocalLibraryDatabase,
    private val artCacheDir: File = File(context.cacheDir, "art"),
) {
    private val scanMutex = Mutex()
    private val _progress = MutableStateFlow<ScanProgressState>(ScanProgressState.Idle)
    val progress: StateFlow<ScanProgressState> = _progress.asStateFlow()

    suspend fun addSafRoot(treeUri: Uri): LocalRootEntity = withContext(Dispatchers.IO) {
        val uriString = treeUri.toString()
        val existing = db.rootDao().getRootByUri(uriString)
        if (existing != null) return@withContext existing

        val displayName = resolveTreeDisplayName(treeUri)
        val entity = LocalRootEntity(
            treeUri = uriString,
            displayName = displayName,
            addedAt = System.currentTimeMillis(),
        )
        val id = db.rootDao().insert(entity)
        entity.copy(id = if (id > 0) id else db.rootDao().getRootByUri(uriString)?.id ?: 0L)
    }

    suspend fun removeRoot(rootId: Long) = withContext(Dispatchers.IO) {
        db.rootDao().deleteById(rootId)
        db.albumDao().deleteOrphanedAlbums()
    }

    suspend fun scanAllRoots(): ScanSummary = scanMutex.withLock {
        withContext(Dispatchers.IO) {
            val roots = db.rootDao().getRoots()
            if (roots.isEmpty()) {
                _progress.value = ScanProgressState.Completed(0, 0, 0, 0)
                return@withContext ScanSummary()
            }

            var totalAdded = 0
            var totalUpdated = 0
            var totalRemoved = 0
            var totalUnchanged = 0
            var lastError: String? = null

            for (root in roots) {
                val summary = if (root.treeUri == MEDIASTORE_ROOT_URI) {
                    scanMediaStoreRoot(root)
                } else {
                    scanSafRoot(root)
                }
                totalAdded += summary.added
                totalUpdated += summary.updated
                totalRemoved += summary.removed
                totalUnchanged += summary.unchanged
                if (summary.error != null) lastError = summary.error
            }

            db.albumDao().deleteOrphanedAlbums()
            _progress.value = if (lastError != null && totalAdded + totalUpdated + totalRemoved + totalUnchanged == 0) {
                ScanProgressState.Failed(lastError)
            } else {
                ScanProgressState.Completed(totalAdded, totalUpdated, totalRemoved, totalUnchanged)
            }
            ScanSummary(totalAdded, totalUpdated, totalRemoved, totalUnchanged, lastError)
        }
    }

    suspend fun scanMediaStore(): ScanSummary = scanMutex.withLock {
        withContext(Dispatchers.IO) {
            val existing = db.rootDao().getRootByUri(MEDIASTORE_ROOT_URI)
            val root = existing ?: run {
                val entity = LocalRootEntity(
                    treeUri = MEDIASTORE_ROOT_URI,
                    displayName = "Device MediaStore",
                    addedAt = System.currentTimeMillis(),
                )
                val id = db.rootDao().insert(entity)
                entity.copy(id = id)
            }
            val summary = scanMediaStoreRoot(root)
            db.albumDao().deleteOrphanedAlbums()
            _progress.value = if (summary.error != null) {
                ScanProgressState.Failed(summary.error)
            } else {
                ScanProgressState.Completed(summary.added, summary.updated, summary.removed, summary.unchanged)
            }
            summary
        }
    }

    private suspend fun scanSafRoot(root: LocalRootEntity): ScanSummary {
        _progress.value = ScanProgressState.Scanning(root.displayName, 0, 0)
        val treeUri = Uri.parse(root.treeUri)
        val discovered = mutableListOf<DiscoveredAudioFile>()
        val walkOk = walkSafTree(treeUri, root.displayName, discovered)
        if (!walkOk) {
            return ScanSummary(error = "Cannot access folder: ${root.displayName}")
        }
        return reconcileRoot(root, discovered)
    }

    private suspend fun scanMediaStoreRoot(root: LocalRootEntity): ScanSummary {
        _progress.value = ScanProgressState.Scanning(root.displayName, 0, 0)
        val discovered = mutableListOf<DiscoveredAudioFile>()
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.DATE_MODIFIED)
            add(MediaStore.Audio.Media.SIZE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
                add(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
            }
        }.toTypedArray()

        val ok = runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val modCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val fileName = cursor.getString(nameCol) ?: continue
                    val ext = AudioHeaderParser.supportedExtension(fileName) ?: continue
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val folderKey = if (relCol >= 0) cursor.getString(relCol).orEmpty() else "mediastore"
                    val folderName = if (bucketCol >= 0) cursor.getString(bucketCol).orEmpty() else "Music"
                    discovered.add(
                        DiscoveredAudioFile(
                            documentUri = uri.toString(),
                            folderKey = folderKey,
                            folderName = folderName,
                            fileName = fileName,
                            extension = ext,
                            lastModified = cursor.getLong(modCol),
                            sizeBytes = cursor.getLong(sizeCol),
                        ),
                    )
                }
            }
        }.isSuccess

        if (!ok) {
            return ScanSummary(error = "MediaStore audio permission required")
        }
        return reconcileRoot(root, discovered)
    }

    private suspend fun reconcileRoot(root: LocalRootEntity, discovered: List<DiscoveredAudioFile>): ScanSummary {
        val trackDao = db.trackDao()
        val existing = trackDao.getSignaturesForRoot(root.id)
        val diff = computeScanDiff(existing, discovered)

        val totalWork = diff.toAdd.size + diff.toUpdate.size
        var done = 0
        val now = System.currentTimeMillis()

        for (file in diff.toAdd) {
            _progress.value = ScanProgressState.Scanning(root.displayName, done, totalWork)
            extractAndUpsertTrack(root.id, existingId = null, file = file, now = now)
            done++
        }

        for ((existingId, file) in diff.toUpdate) {
            _progress.value = ScanProgressState.Scanning(root.displayName, done, totalWork)
            extractAndUpsertTrack(root.id, existingId = existingId, file = file, now = now)
            done++
        }

        if (diff.toRemoveIds.isNotEmpty()) {
            diff.toRemoveIds.chunked(500).forEach { chunk ->
                trackDao.deleteByIds(chunk)
            }
        }

        return ScanSummary(
            added = diff.toAdd.size,
            updated = diff.toUpdate.size,
            removed = diff.toRemoveIds.size,
            unchanged = diff.unchangedCount,
        )
    }

    private suspend fun extractAndUpsertTrack(
        rootId: Long,
        existingId: Long?,
        file: DiscoveredAudioFile,
        now: Long,
    ) {
        val uri = Uri.parse(file.documentUri)
        val nativeMeta = if (RustCoreBridge.isAvailable) {
            runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    RustCoreBridge.probeFd(pfd.fd, file.extension)
                }
            }.getOrNull()
        } else {
            null
        }

        val headerInfo = if (nativeMeta == null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    AudioHeaderParser.parse(stream, file.extension)
                }
            }.getOrNull()
        } else {
            null
        }

        var title: String? = nativeMeta?.title
        var artist: String? = nativeMeta?.artist
        var albumArtist: String? = nativeMeta?.albumArtist
        var albumTag: String? = nativeMeta?.album
        var trackNo: Int? = nativeMeta?.trackNo?.toInt()
        var discNo: Int? = nativeMeta?.discNo?.toInt()
        var year: Int? = nativeMeta?.year
        var genre: String? = nativeMeta?.genre
        var durationMs = nativeMeta?.durationMs?.toLong() ?: headerInfo?.durationMs ?: 0L
        var sampleRate = nativeMeta?.sampleRate?.toInt() ?: headerInfo?.sampleRate ?: 0
        var bitDepth = nativeMeta?.bitDepth?.toInt() ?: headerInfo?.bitDepth
        val channels = nativeMeta?.channels?.toInt() ?: headerInfo?.channels ?: 2
        var artBytes: ByteArray? = nativeMeta?.coverBytes

        if (nativeMeta == null) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()?.takeIf { it.isNotEmpty() }
                albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()?.takeIf { it.isNotEmpty() }
                albumTag = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()?.takeIf { it.isNotEmpty() }
                trackNo = parseTrackOrDiscNumber(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER))
                discNo = parseTrackOrDiscNumber(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER))
                year = parseYear(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                        ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE),
                )
                genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim()?.takeIf { it.isNotEmpty() }

                if (durationMs <= 0L) {
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (sampleRate <= 0) {
                        sampleRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
                    }
                    if (bitDepth == null) {
                        bitDepth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
                    }
                }
                artBytes = retriever.embeddedPicture
            } catch (_: Throwable) {
                // Fall back to headerInfo + filename when MediaMetadataRetriever cannot read a format (e.g. DSF/DFF).
            } finally {
                runCatching { retriever.release() }
            }
        }

        if (sampleRate <= 0) sampleRate = 44100

        var artHash: String? = null
        var artColors: List<String> = emptyList()
        if (artBytes != null && artBytes.isNotEmpty()) {
            val hash = ArtColorExtractor.sha256Hex(artBytes)
            artHash = hash
            if (!artCacheDir.exists()) artCacheDir.mkdirs()
            val artFile = File(artCacheDir, "$hash.jpg")
            if (!artFile.exists()) {
                runCatching { artFile.writeBytes(artBytes) }
            }
            artColors = runCatching { ArtColorExtractor.extractCoverColorsFromBytes(artBytes) }.getOrDefault(emptyList())
        }

        val sidecarLyrics = file.lrcUri?.let { lrcUriStr ->
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(lrcUriStr))?.use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.size <= MAX_LRC_BYTES) bytes.toString(Charsets.UTF_8) else null
                }
            }.getOrNull()
        }
        val lyricsText = sidecarLyrics ?: nativeMeta?.lyrics

        val identity = AlbumGrouping.computeAlbumIdentity(
            albumTag = albumTag,
            albumArtistTag = albumArtist,
            trackArtistTag = artist,
            folderKey = file.folderKey,
            folderName = file.folderName,
        )

        val artColorsJson = Json.encodeToString(artColors)
        val albumId = resolveOrInsertAlbum(identity, year, artHash, artColorsJson, now)

        val trackTitle = title ?: file.fileName.substringBeforeLast('.')
        val entity = LocalTrackEntity(
            id = existingId ?: 0L,
            rootId = rootId,
            documentUri = file.documentUri,
            folderKey = file.folderKey,
            fileName = file.fileName,
            lastModified = file.lastModified,
            sizeBytes = file.sizeBytes,
            albumId = albumId,
            albumTitle = identity.title,
            title = trackTitle,
            artist = artist ?: albumArtist,
            albumArtist = albumArtist,
            trackNo = trackNo,
            discNo = discNo,
            year = year,
            genre = genre,
            format = nativeMeta?.format ?: headerInfo?.format ?: file.extension,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            channels = channels,
            isDsd = nativeMeta?.isDsd ?: headerInfo?.isDsd ?: (file.extension == "dsf" || file.extension == "dff"),
            durationMs = durationMs.coerceAtLeast(0L),
            artHash = artHash,
            artColorsJson = artColorsJson,
            lyricsText = lyricsText,
            rgTrackGain = nativeMeta?.rgTrackGain,
            rgTrackPeak = nativeMeta?.rgTrackPeak,
            rgAlbumGain = nativeMeta?.rgAlbumGain,
            rgAlbumPeak = nativeMeta?.rgAlbumPeak,
            addedAt = now,
        )

        db.trackDao().insert(entity)
    }

    private suspend fun resolveOrInsertAlbum(
        identity: AlbumIdentity,
        year: Int?,
        artHash: String?,
        artColorsJson: String,
        now: Long,
    ): Long {
        val albumDao = db.albumDao()
        val existing = albumDao.getByGroupKey(identity.groupKey)
        if (existing != null) {
            val updatedArtHash = existing.artHash ?: artHash
            val updatedColors = if (existing.artColorsJson == "[]" && artColorsJson != "[]") {
                artColorsJson
            } else {
                existing.artColorsJson
            }
            val updatedYear = existing.year ?: year
            val updatedArtist = existing.artist ?: identity.artist
            if (updatedArtHash != existing.artHash ||
                updatedColors != existing.artColorsJson ||
                updatedYear != existing.year ||
                updatedArtist != existing.artist
            ) {
                albumDao.update(
                    existing.copy(
                        artHash = updatedArtHash,
                        artColorsJson = updatedColors,
                        year = updatedYear,
                        artist = updatedArtist,
                    ),
                )
            }
            return existing.id
        }

        val inserted = albumDao.insert(
            LocalAlbumEntity(
                groupKey = identity.groupKey,
                title = identity.title,
                artist = identity.artist,
                year = year,
                artHash = artHash,
                artColorsJson = artColorsJson,
                addedAt = now,
            ),
        )
        return if (inserted > 0) inserted else albumDao.getByGroupKey(identity.groupKey)?.id ?: 0L
    }

    private fun walkSafTree(
        treeUri: Uri,
        rootName: String,
        out: MutableList<DiscoveredAudioFile>,
    ): Boolean {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return false
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add(rootDocId to rootName)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )

        while (queue.isNotEmpty()) {
            val (parentDocId, folderName) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val audioInFolder = mutableListOf<DiscoveredAudioFile>()
            val lrcByStem = mutableMapOf<String, String>()

            val queried = runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val modCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    val sizeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

                    while (cursor.moveToNext()) {
                        val docId = cursor.getString(idCol) ?: continue
                        val name = cursor.getString(nameCol) ?: continue
                        if (name.startsWith(".")) continue
                        val mime = cursor.getString(mimeCol).orEmpty()

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.add(docId to name)
                            continue
                        }

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
                        val lowerName = name.lowercase(Locale.ROOT)
                        if (lowerName.endsWith(".lrc")) {
                            val stem = lowerName.substringBeforeLast('.')
                            lrcByStem[stem] = docUri
                            continue
                        }

                        val ext = AudioHeaderParser.supportedExtension(name) ?: continue
                        audioInFolder.add(
                            DiscoveredAudioFile(
                                documentUri = docUri,
                                folderKey = parentDocId,
                                folderName = folderName,
                                fileName = name,
                                extension = ext,
                                lastModified = cursor.getLong(modCol),
                                sizeBytes = cursor.getLong(sizeCol),
                            ),
                        )
                    }
                    true
                } ?: false
            }.getOrDefault(false)

            if (!queried && parentDocId == rootDocId) {
                return false
            }

            for (audio in audioInFolder) {
                val stem = audio.fileName.substringBeforeLast('.').lowercase(Locale.ROOT)
                val lrcUri = lrcByStem[stem]
                out.add(if (lrcUri != null) audio.copy(lrcUri = lrcUri) else audio)
            }
        }
        return true
    }

    private fun resolveTreeDisplayName(treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        if (docId != null) {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            runCatching {
                context.contentResolver.query(
                    docUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val name = cursor.getString(0)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
            val colonIdx = docId.lastIndexOf(':')
            if (colonIdx >= 0 && colonIdx + 1 < docId.length) {
                return docId.substring(colonIdx + 1).ifBlank { "Local Folder" }
            }
        }
        return treeUri.lastPathSegment ?: "Local Folder"
    }

    private fun parseTrackOrDiscNumber(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val part = raw.trim().substringBefore('/').trim()
        return part.toIntOrNull()?.takeIf { it > 0 }
    }

    private fun parseYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("""\b(19\d{2}|20\d{2})\b""").find(raw)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    companion object {
        const val MEDIASTORE_ROOT_URI = "mediastore://audio"
        private const val MAX_LRC_BYTES = 512 * 1024
    }
}
