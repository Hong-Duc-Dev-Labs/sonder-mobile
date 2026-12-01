package dev.sonder.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DockedSearchBar
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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

@OptIn(ExperimentalMaterial3Api::class)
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
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
        ) {
            val count = LibraryTab.entries.size
            LibraryTab.entries.forEachIndexed { index, tab ->
                SegmentedButton(
                    selected = tab == activeTab,
                    onClick = { activeTab = tab },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = count),
                    icon = {},
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        activeContentColor = SonderTokens.Ink,
                        inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        inactiveContentColor = SonderTokens.Ink2,
                        activeBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaginatedAlbumsGrid(
    repository: LibraryRepository,
    onOpenAlbum: (Long) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var albums by remember { mutableStateOf<List<AlbumDto>>(emptyList()) }
    var total by remember { mutableIntStateOf(Int.MAX_VALUE) }
    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }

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

    fun refresh() {
        scope.launch {
            refreshing = true
            runCatching { repository.albums(limit = 50, offset = 0) }
                .onSuccess { page ->
                    albums = page.items
                    total = page.total
                }
            refreshing = false
        }
    }

    LaunchedEffect(repository) {
        albums = emptyList()
        total = Int.MAX_VALUE
        loadNextPage()
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = ::refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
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
                ElevatedCard(
                    onClick = { onOpenAlbum(album.id) },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        CoverArtBox(
                            artUrl = repository.artUrl(album.artHash),
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f),
                        )
                        Spacer(Modifier.height(8.dp))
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
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaginatedSongsList(
    repository: LibraryRepository,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf<List<TrackDto>>(emptyList()) }
    var total by remember { mutableIntStateOf(Int.MAX_VALUE) }
    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }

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

    fun refresh() {
        scope.launch {
            refreshing = true
            runCatching { repository.tracks(limit = 100, offset = 0) }
                .onSuccess { page ->
                    tracks = page.items
                    total = page.total
                }
            refreshing = false
        }
    }

    LaunchedEffect(repository) {
        tracks = emptyList()
        total = Int.MAX_VALUE
        loadNextPage()
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = ::refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtistsList(
    repository: LibraryRepository,
    onOpenArtist: (Long) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var artists by remember { mutableStateOf<List<ArtistDto>>(emptyList()) }
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(repository) {
        artists = runCatching { repository.artists() }.getOrDefault(emptyList())
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            scope.launch {
                refreshing = true
                artists = runCatching { repository.artists() }.getOrDefault(artists)
                refreshing = false
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(artists, key = { it.id }) { artist ->
                Card(
                    onClick = { onOpenArtist(artist.id) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            CoverArtBox(
                                artUrl = repository.artUrl(artist.artHash),
                                modifier = Modifier.size(44.dp),
                            )
                        },
                        headlineContent = {
                            Text(artist.name, style = MaterialTheme.typography.bodyMedium)
                        },
                        supportingContent = {
                            Text(
                                text = "${artist.albumCount} albums · ${artist.trackCount} tracks",
                                style = SonderFiguresStyle.copy(color = SonderTokens.Ink2),
                            )
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistsList(
    repository: LibraryRepository,
    onOpenPlaylist: (Long) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<PlaylistDto>>(emptyList()) }
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(repository) {
        playlists = runCatching { repository.playlists() }.getOrDefault(emptyList())
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            scope.launch {
                refreshing = true
                playlists = runCatching { repository.playlists() }.getOrDefault(playlists)
                refreshing = false
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(playlists, key = { it.id }) { pl ->
                Card(
                    onClick = { onOpenPlaylist(pl.id) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text(pl.name, style = MaterialTheme.typography.bodyMedium)
                        },
                        trailingContent = {
                            Text(
                                text = "${pl.itemCount} tracks",
                                style = SonderFiguresStyle.copy(color = SonderTokens.Ink2),
                            )
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoritesList(
    repository: LibraryRepository,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf<List<TrackDto>>(emptyList()) }
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(repository) {
        tracks = runCatching { repository.favorites() }.getOrDefault(emptyList())
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            scope.launch {
                refreshing = true
                tracks = runCatching { repository.favorites() }.getOrDefault(tracks)
                refreshing = false
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTopBar(
    title: String,
    onBack: () -> Unit,
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            FilledTonalIconButton(
                onClick = onBack,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = SonderTokens.Ink,
                ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = SonderTokens.Canvas,
            titleContentColor = SonderTokens.Ink,
        ),
        windowInsets = WindowInsets(0),
    )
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SonderTokens.Canvas),
    ) {
        DetailTopBar(title = detail?.album?.title ?: "Album", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SonderTokens.Canvas),
    ) {
        DetailTopBar(title = detail?.artist?.name ?: "Artist", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val d = detail
            if (d == null) {
                item { CircularProgressIndicator(color = SonderTokens.Ink) }
            } else {
                item { Text(d.artist.name, style = MaterialTheme.typography.headlineMedium) }
                if (d.albums.isNotEmpty()) {
                    item { Text("Albums", style = MaterialTheme.typography.titleMedium) }
                    items(d.albums, key = { it.id }) { album ->
                        Card(
                            onClick = { onOpenAlbum(album.id) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    CoverArtBox(repository.artUrl(album.artHash), Modifier.size(44.dp))
                                },
                                headlineContent = {
                                    Text(album.title, style = MaterialTheme.typography.bodyMedium)
                                },
                                supportingContent = album.year?.let { yr ->
                                    {
                                        Text(
                                            yr.toString(),
                                            style = SonderFiguresStyle.copy(color = SonderTokens.Ink3),
                                        )
                                    }
                                },
                            )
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SonderTokens.Canvas),
    ) {
        DetailTopBar(title = detail?.playlist?.name ?: "Playlist", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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
}

@OptIn(ExperimentalMaterial3Api::class)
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
        DockedSearchBar(
            inputField = {
                SearchBarDefaults.InputField(
                    query = query,
                    onQueryChange = { query = it },
                    onSearch = {},
                    expanded = false,
                    onExpandedChange = {},
                    placeholder = { Text("Tracks, albums, artists") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = SonderTokens.Ink2,
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search",
                                    tint = SonderTokens.Ink2,
                                )
                            }
                        }
                    },
                    colors = SearchBarDefaults.inputFieldColors(
                        focusedTextColor = SonderTokens.Ink,
                        unfocusedTextColor = SonderTokens.Ink,
                        cursorColor = SonderTokens.Ink,
                        focusedPlaceholderColor = SonderTokens.Ink3,
                        unfocusedPlaceholderColor = SonderTokens.Ink3,
                    ),
                )
            },
            expanded = false,
            onExpandedChange = {},
            colors = SearchBarDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                dividerColor = MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {}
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
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = if (artUrl != null) {
                { CoverArtBox(artUrl = artUrl, modifier = Modifier.size(44.dp)) }
            } else {
                null
            },
            headlineContent = {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Text(
                    text = track.artist ?: track.album,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingContent = {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                        AssistChip(
                            onClick = onClick,
                            modifier = Modifier.height(22.dp),
                            label = {
                                if (track.isDsd) {
                                    Text(
                                        text = "DSD (v2)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SonderTokens.Warn,
                                    )
                                } else {
                                    Text(
                                        text = "${track.format.uppercase()} · ${formatRate(track.sampleRate)}",
                                        style = SonderFiguresStyle.copy(color = SonderTokens.Ink2),
                                    )
                                }
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        )
                    }
                    Text(
                        text = formatDuration(track.durationMs),
                        style = SonderFiguresStyle.copy(color = SonderTokens.Ink2),
                    )
                }
            },
        )
    }
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
