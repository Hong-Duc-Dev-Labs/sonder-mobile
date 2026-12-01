package dev.sonder.mobile.playback

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Progressive HTTP stream cache for Desktop pinned-TLS HTTPS audio streams.
 *
 * Streams bytes via [callFactory] into `<cacheDir>/<trackId>.tmp`, signaling readiness
 * as soon as [initialBufferBytes] (default 128 KB) or EOF are written so `RustAudioDecoder`
 * can begin decoding without waiting for the entire Hi-Res file to download.
 */
class RemoteStreamCache(
    private val cacheDir: File,
    private val callFactory: Call.Factory = PlaybackClientHolder.dynamicCallFactory,
    private val initialBufferBytes: Long = DEFAULT_INITIAL_BUFFER_BYTES,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val activeHandles = ConcurrentHashMap<Long, StreamHandle>()

    init {
        pruneStaleFiles()
    }

    /**
     * Starts progressive download of [url] into `cacheDir/<trackId>.tmp`.
     * Cancels any previous active stream for the same [trackId].
     */
    fun startStream(trackId: Long, url: String): StreamHandle {
        activeHandles.remove(trackId)?.cancel()
        cacheDir.mkdirs()
        evictIfNeeded(excludeTrackId = trackId)

        val tempFile = File(cacheDir, "$trackId.tmp")
        if (tempFile.exists()) {
            tempFile.delete()
        }

        val handle = StreamHandle(
            trackId = trackId,
            file = tempFile,
            initialBufferBytes = initialBufferBytes,
        )
        activeHandles[trackId] = handle

        val request = Request.Builder().url(url).get().build()
        val call = callFactory.newCall(request)
        handle.attachCall(call)

        val job = scope.launch {
            streamToFile(handle, call)
        }
        handle.attachJob(job)
        return handle
    }

    fun cancelStream(trackId: Long) {
        activeHandles.remove(trackId)?.cancel()
    }

    fun cancelAll() {
        val handles = activeHandles.values.toList()
        activeHandles.clear()
        handles.forEach { it.cancel() }
    }

    fun release() {
        cancelAll()
        scope.cancel()
        cacheDir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".tmp")) {
                file.delete()
            }
        }
    }

    private fun streamToFile(handle: StreamHandle, call: Call) {
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}: ${response.message}")
                }
                val body = response.body ?: throw IOException("Empty response body")
                val contentLength = body.contentLength().takeIf { it >= 0L }
                handle.setContentLength(contentLength)
                safeLogI("start track=${handle.trackId} contentLength=$contentLength")

                val buffer = ByteArray(READ_CHUNK_BYTES)
                body.byteStream().use { input ->
                    FileOutputStream(handle.file).use { output ->
                        var total = 0L
                        var readySignaled = false
                        while (!handle.isCancelled) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue

                            output.write(buffer, 0, read)
                            total += read

                            if (!readySignaled && total >= initialBufferBytes) {
                                output.flush()
                                readySignaled = true
                                handle.recordProgress(total)
                                handle.signalReady()
                                safeLogI("ready track=${handle.trackId} bytes=$total")
                            } else if (!readySignaled || total % FLUSH_INTERVAL_BYTES < read) {
                                output.flush()
                                handle.recordProgress(total)
                            } else {
                                handle.recordProgress(total)
                            }
                        }
                        output.flush()
                    }
                }

                if (handle.isCancelled) {
                    safeLogI("cancelled track=${handle.trackId} bytes=${handle.bytesWritten}")
                    handle.fail(CancellationException("Stream cancelled"))
                } else {
                    safeLogI("complete track=${handle.trackId} bytes=${handle.bytesWritten}")
                    handle.markComplete()
                    handle.signalReady()
                }
            }
        } catch (t: Throwable) {
            if (!handle.isCancelled) {
                safeLogE("error track=${handle.trackId}: ${t.message}", t)
            }
            handle.fail(t)
            if (handle.isCancelled || !handle.isReady) {
                handle.file.delete()
            }
        }
    }

    private fun pruneStaleFiles() {
        if (!cacheDir.exists()) return
        cacheDir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".tmp")) {
                file.delete()
            }
        }
    }

    private fun evictIfNeeded(excludeTrackId: Long) {
        if (!cacheDir.exists()) return
        val files = cacheDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".tmp") }
            ?.sortedBy { it.lastModified() }
            ?: return
        var totalSize = files.sumOf { it.length() }
        for (file in files) {
            if (totalSize <= maxCacheBytes) break
            val id = file.name.removeSuffix(".tmp").toLongOrNull()
            val isActive = id != null && activeHandles[id]?.let {
                !it.isComplete && !it.isCancelled && it.error == null
            } == true
            if (id != null && (id == excludeTrackId || isActive)) continue
            val len = file.length()
            if (file.delete()) {
                if (id != null) activeHandles.remove(id)
                totalSize -= len
            }
        }
    }

    class StreamHandle(
        val trackId: Long,
        val file: File,
        private val initialBufferBytes: Long,
    ) {
        private val readyDeferred = CompletableDeferred<File>()
        private val _bytesWritten = AtomicLong(0L)
        private val _contentLength = AtomicReference<Long?>(null)
        private val _isComplete = AtomicBoolean(false)
        private val _isCancelled = AtomicBoolean(false)
        private val _error = AtomicReference<Throwable?>(null)
        private val callRef = AtomicReference<Call?>(null)
        private val jobRef = AtomicReference<Job?>(null)
        private val progressSinkRef = AtomicReference<StreamProgressSink?>(null)
        private val statusVersion = MutableStateFlow(0L)

        interface StreamProgressSink {
            fun onProgress(bytesWritten: Long)
            fun onComplete(totalBytes: Long)
            fun onFailed()
            fun onCancelled()
        }

        fun attachProgressSink(sink: StreamProgressSink) {
            progressSinkRef.set(sink)
            sink.onProgress(_bytesWritten.get())
            if (_isCancelled.get()) {
                sink.onCancelled()
            } else if (_error.get() != null) {
                sink.onFailed()
            } else if (_isComplete.get()) {
                sink.onComplete(_bytesWritten.get())
            }
        }

        val bytesWritten: Long
            get() = _bytesWritten.get()

        val contentLength: Long?
            get() = _contentLength.get()

        val isComplete: Boolean
            get() = _isComplete.get()

        val isCancelled: Boolean
            get() = _isCancelled.get()

        val error: Throwable?
            get() = _error.get()

        val isReady: Boolean
            get() = readyDeferred.isCompleted && !readyDeferred.isCancelled

        internal fun attachCall(call: Call) {
            callRef.set(call)
        }

        internal fun attachJob(job: Job) {
            jobRef.set(job)
        }

        internal fun setContentLength(length: Long?) {
            _contentLength.set(length)
        }

        internal fun recordProgress(totalBytes: Long) {
            _bytesWritten.set(totalBytes)
            statusVersion.value += 1L
            progressSinkRef.get()?.onProgress(totalBytes)
        }

        internal fun signalReady() {
            readyDeferred.complete(file)
        }

        internal fun markComplete() {
            _isComplete.set(true)
            statusVersion.value += 1L
            progressSinkRef.get()?.onComplete(_bytesWritten.get())
        }

        internal fun fail(t: Throwable) {
            _error.compareAndSet(null, t)
            readyDeferred.completeExceptionally(t)
            statusVersion.value += 1L
            progressSinkRef.get()?.onFailed()
        }

        /**
         * Suspends until at least [initialBufferBytes] or EOF have been written to [file].
         */
        suspend fun awaitReady(): File = readyDeferred.await()

        /**
         * Suspends until at least [afterBytes] + [minDeltaBytes] (or > [afterBytes] when
         * [minDeltaBytes] == 0) are written, or the stream completes/fails/cancels.
         * Returns `true` if more bytes are available or the stream completed cleanly.
         */
        suspend fun awaitMoreBytesOrComplete(
            afterBytes: Long,
            minDeltaBytes: Long = 0L,
        ): Boolean {
            val target = afterBytes + minDeltaBytes.coerceAtLeast(0L)
            statusVersion.first {
                val written = _bytesWritten.get()
                (if (minDeltaBytes > 0L) written >= target else written > afterBytes) ||
                    _isComplete.get() ||
                    _isCancelled.get() ||
                    _error.get() != null
            }
            return !_isCancelled.get() && _error.get() == null
        }

        fun cancel() {
            if (_isCancelled.compareAndSet(false, true)) {
                callRef.getAndSet(null)?.cancel()
                jobRef.getAndSet(null)?.cancel()
                readyDeferred.cancel()
                statusVersion.value += 1L
                progressSinkRef.get()?.onCancelled()
                file.delete()
            }
        }
    }

    companion object {
        private const val TAG = "SonderStreamCache"
        const val DEFAULT_INITIAL_BUFFER_BYTES = 32L * 1024L
        const val DEFAULT_MAX_CACHE_BYTES = 256L * 1024L * 1024L
        private const val READ_CHUNK_BYTES = 16 * 1024
        private const val FLUSH_INTERVAL_BYTES = 16 * 1024L

        private fun safeLogI(msg: String) {
            runCatching { Log.i(TAG, msg) }
        }

        private fun safeLogE(msg: String, t: Throwable? = null) {
            runCatching { Log.e(TAG, msg, t) }
        }
    }
}
