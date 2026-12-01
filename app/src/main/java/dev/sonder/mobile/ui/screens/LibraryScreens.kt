package dev.sonder.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.data.AlbumDetailDto
import dev.sonder.mobile.data.AlbumDto
import dev.sonder.mobile.data.ArtistDetailDto
import dev.sonder.mobile.data.ArtistDto
import dev.sonder.mobile.data.LibraryRepository
import dev.sonder.mobile.data.PlaylistDetailDto
import dev.sonder.mobile.data.PlaylistDto
import dev.sonder.mobile.data.TrackDto
import dev.sonder.mobile.playback.formatRate
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import dev.sonder.mobile.ui.theme.SonderTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class LibraryTab(val label: String) {
    Albums("Albums"),
    Artists("Artists"),
    Songs("Songs"),
    Playlists("Playlists"),
    Favorites("Favorites"),
}

@Composable
fun LibraryHubScreen(
    repository: LibraryRepository,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeTab by remember { mutableStateOf(LibraryTab.Albums) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SonderTokens.Canvas),
    ) {
        Text(
            text = "Library",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 12.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LibraryTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) SonderTokens.SoftActive else SonderTokens.Soft)
                        .border(1.dp, SonderTokens.Hairline, RoundedCornerShape(9.dp))
                        .clickable { activeTab = tab }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) SonderTokens.Ink else SonderTokens.Ink2,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        when (activeTab) {
            LibraryTab.Albums -> PaginatedAlbumsGrid(repository, onOpenAlbum)
            LibraryTab.Artists -> ArtistsList(repository, onOpenArtist)
            LibraryTab.Songs -> PaginatedSongsList(repository, onPlayTracks)
            LibraryTab.Playlists -> PlaylistsList(repository, onOpenPlaylist)
            LibraryTab.Favorites -> FavoritesList(repository, onPlayTracks)
        }
    }
}

@Composable
private fun PaginatedAlbumsGrid(
    repository: LibraryRepository,
    onOpenAlbum: (Long) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var albums by remember { mutableStateOf<List<AlbumDto>>(emptyList()) }
    var total by remember { mutableIntStateOf(Int.MAX_VALUE) }
    var loading by remember { mutableStateOf(false) }

    fun loadNextPage() {
        if (loading || albums.size >= total) return
        loading = true
        scope.launch {
            runCatching { repository.albums(limit = 50, offset = albums.size) }
                .onSuccess { page ->
                    albums = albums + page.items
                    total = page.total
                }
            loading = false
        }
    }

    LaunchedEffect(repository) {
        albums = emptyList()
        total = Int.MAX_VALUE
        loadNextPage()
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(albums, key = { _, a -> a.id }) { idx, album ->
            if (idx >= albums.size - 6 && albums.size < total) {
                LaunchedEffect(albums.size) { loadNextPage() }
            }
            Column(modifier = Modifier.clickable { onOpenAlbum(album.id) }) {
                CoverArtBox(
                    artUrl = repository.artUrl(album.artHash),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = album.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = album.artist ?: "Unknown Artist",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PaginatedSongsList(
    repository: LibraryRepository,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf<List<TrackDto>>(emptyList()) }
    var total by remember { mutableIntStateOf(Int.MAX_VALUE) }
    var loading by remember { mutableStateOf(false) }

    fun loadNextPage() {
        if (loading || tracks.size >= total) return
        loading = true
        scope.launch {
            runCatching { repository.tracks(limit = 100, offset = tracks.size) }
                .onSuccess { page ->
                    tracks = tracks + page.items
                    total = page.total
                }
            loading = false
        }
    }

    LaunchedEffect(repository) {
        tracks = emptyList()
        total = Int.MAX_VALUE
        loadNextPage()
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(tracks, key = { _, t -> t.id }) { idx, track ->
            if (idx >= tracks.size - 12 && tracks.size < total) {
                LaunchedEffect(tracks.size) { loadNextPage() }
            }
            TrackListRow(
                track = track,
                artUrl = repository.artUrl(track.artHash),
                onClick = { onPlayTracks(tracks, idx) },
            )
        }
    }
}

@Composable
private fun ArtistsList(
    repository: LibraryRepository,
    onOpenArtist: (Long) -> Unit,
) {
    var artists by remember { mutableStateOf<List<ArtistDto>>(emptyList()) }
    LaunchedEffect(repository) {
        artists = runCatching { repository.artists() }.getOrDefault(emptyList())
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(artists, key = { it.id }) { artist ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SonderTokens.Soft)
                    .border(1.dp, SonderTokens.Hairline, RoundedCornerShape(12.dp))
                    .clickable { onOpenArtist(artist.id) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CoverArtBox(
                    artUrl = repository.artUrl(artist.artHash),
                    modifier = Modifier.size(44.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(artist.name, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "${artist.albumCount} albums · ${artist.trackCount} tracks",
                        style = SonderFiguresStyle.copy(color = SonderTokens.Ink2),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistsList(
    repository: LibraryRepository,
    onOpenPlaylist: (Long) -> Unit,
) {
    var playlists by remember { mutableStateOf<List<PlaylistDto>>(emptyList()) }
    LaunchedEffect(repository) {
        playlists = runCatching { repository.playlists() }.getOrDefault(emptyList())
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(playlists, key = { it.id }) { pl ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SonderTokens.Soft)
                    .border(1.dp, SonderTokens.Hairline, RoundedCornerShape(12.dp))
                    .clickable { onOpenPlaylist(pl.id) }
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(pl.name, style = MaterialTheme.typography.bodyMedium)
                Text("${pl.itemCount} tracks", style = SonderFiguresStyle.copy(color = SonderTokens.Ink2))
            }
        }
    }
}

@Composable
private fun FavoritesList(
    repository: LibraryRepository,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
) {
    var tracks by remember { mutableStateOf<List<TrackDto>>(emptyList()) }
    LaunchedEffect(repository) {
        tracks = runCatching { repository.favorites() }.getOrDefault(emptyList())
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(tracks, key = { _, t -> t.id }) { idx, track ->
            TrackListRow(
                track = track,
                artUrl = repository.artUrl(track.artHash),
                onClick = { onPlayTracks(tracks, idx) },
            )
        }
    }
}

@Composable
fun AlbumDetailScreen(
    albumId: Long,
    repository: LibraryRepository,
    onBack: () -> Unit,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var detail by remember { mutableStateOf<AlbumDetailDto?>(null) }
    LaunchedEffect(albumId, repository) {
        detail = runCatching { repository.album(albumId) }.getOrNull()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(SonderTokens.Canvas),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text("← Back", color = SonderTokens.Ink2) }
        }
        val d = detail
        if (d == null) {
            item { CircularProgressIndicator(color = SonderTokens.Ink) }
        } else {
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverArtBox(
                        artUrl = repository.artUrl(d.album.artHash, full = true),
                        modifier = Modifier.size(116.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(d.album.title, style = MaterialTheme.typography.titleLarge)
                        Text(d.album.artist ?: "Unknown Artist", style = MaterialTheme.typography.bodySmall)
                        d.album.year?.let {
                            Text(it.toString(), style = SonderFiguresStyle.copy(color = SonderTokens.Ink3))
                        }
                    }
                }
            }
            itemsIndexed(d.tracks, key = { _, t -> t.id }) { idx, track ->
                TrackListRow(
                    track = track,
                    artUrl = null,
                    onClick = { onPlayTracks(d.tracks, idx) },
                )
            }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    artistId: Long,
    repository: LibraryRepository,
    onBack: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var detail by remember { mutableStateOf<ArtistDetailDto?>(null) }
    LaunchedEffect(artistId, repository) {
        detail = runCatching { repository.artist(artistId) }.getOrNull()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(SonderTokens.Canvas),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text("← Back", color = SonderTokens.Ink2) }
        }
        val d = detail
        if (d == null) {
            item { CircularProgressIndicator(color = SonderTokens.Ink) }
        } else {
            item { Text(d.artist.name, style = MaterialTheme.typography.headlineMedium) }
            if (d.albums.isNotEmpty()) {
                item { Text("Albums", style = MaterialTheme.typography.titleMedium) }
                items(d.albums, key = { it.id }) { album ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SonderTokens.Soft)
                            .clickable { onOpenAlbum(album.id) }
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CoverArtBox(repository.artUrl(album.artHash), Modifier.size(44.dp))
                        Column {
                            Text(album.title, style = MaterialTheme.typography.bodyMedium)
                            album.year?.let {
                                Text(it.toString(), style = SonderFiguresStyle.copy(color = SonderTokens.Ink3))
                            }
                        }
                    }
                }
            }
            if (d.tracks.isNotEmpty()) {
                item { Text("Tracks", style = MaterialTheme.typography.titleMedium) }
                itemsIndexed(d.tracks, key = { _, t -> t.id }) { idx, track ->
                    TrackListRow(
                        track = track,
                        artUrl = repository.artUrl(track.artHash),
                        onClick = { onPlayTracks(d.tracks, idx) },
                    )
                }
            }
        }
    }
}

@Composable
fun PlaylistDetailScreen(
    playlistId: Long,
    repository: LibraryRepository,
    onBack: () -> Unit,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var detail by remember { mutableStateOf<PlaylistDetailDto?>(null) }
    LaunchedEffect(playlistId, repository) {
        detail = runCatching { repository.playlist(playlistId) }.getOrNull()
    }
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(SonderTokens.Canvas),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { TextButton(onClick = onBack) { Text("← Back", color = SonderTokens.Ink2) } }
        val d = detail
        if (d == null) {
            item { CircularProgressIndicator(color = SonderTokens.Ink) }
        } else {
            val tracks = d.items.map { it.track }
            item { Text(d.playlist.name, style = MaterialTheme.typography.headlineMedium) }
            itemsIndexed(tracks, key = { i, t -> "${t.id}-$i" }) { idx, track ->
                TrackListRow(
                    track = track,
                    artUrl = repository.artUrl(track.artHash),
                    onClick = { onPlayTracks(tracks, idx) },
                )
            }
        }
    }
}

@Composable
fun SearchScreen(
    repository: LibraryRepository,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<TrackDto>>(emptyList()) }

    LaunchedEffect(query, repository) {
        val q = query.trim()
        if (q.isEmpty()) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(220)
        results = runCatching { repository.search(q, limit = 50) }.getOrDefault(emptyList())
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SonderTokens.Canvas)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Search", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Tracks, albums, artists") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = SonderTokens.Ink,
                unfocusedTextColor = SonderTokens.Ink,
                focusedBorderColor = SonderTokens.Ink2,
                unfocusedBorderColor = SonderTokens.Hairline,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(
            contentPadding = PaddingValues(bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(results, key = { _, t -> t.id }) { idx, track ->
                TrackListRow(
                    track = track,
                    artUrl = repository.artUrl(track.artHash),
                    onClick = { onPlayTracks(results, idx) },
                )
            }
        }
    }
}

@Composable
fun TrackListRow(
    track: TrackDto,
    artUrl: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SonderTokens.Soft)
            .border(1.dp, SonderTokens.Hairline, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (artUrl != null) {
            CoverArtBox(artUrl = artUrl, modifier = Modifier.size(42.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist ?: track.album,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            if (track.isDsd) {
                Text(
                    text = "DSD (v2)",
                    style = MaterialTheme.typography.labelSmall,
                    color = SonderTokens.Warn,
                )
            } else {
                Text(
                    text = "${track.format.uppercase()} · ${formatRate(track.sampleRate)}",
                    style = SonderFiguresStyle.copy(color = SonderTokens.Ink3),
                )
            }
            Text(
                text = formatDuration(track.durationMs),
                style = SonderFiguresStyle.copy(color = SonderTokens.Ink2),
            )
        }
    }
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
