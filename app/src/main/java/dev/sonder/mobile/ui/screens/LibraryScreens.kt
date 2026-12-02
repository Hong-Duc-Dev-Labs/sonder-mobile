package dev.sonder.mobile.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DockedSearchBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.data.AlbumDetailDto
import dev.sonder.mobile.data.AlbumDto
import dev.sonder.mobile.data.ArtistDetailDto
import dev.sonder.mobile.data.ArtistDto
import dev.sonder.mobile.data.DesktopConnectionState
import dev.sonder.mobile.data.LibraryRepository
import dev.sonder.mobile.data.PlaylistDetailDto
import dev.sonder.mobile.data.PlaylistDto
import dev.sonder.mobile.data.TrackDto
import dev.sonder.mobile.data.isHiRes
import dev.sonder.mobile.data.isHiResAlbum
import dev.sonder.mobile.data.local.LocalLibraryRepository
import dev.sonder.mobile.ui.components.DesktopUnavailableEmptyState
import dev.sonder.mobile.ui.components.HiResAudioBadge
import dev.sonder.mobile.ui.components.LocalSonderBottomContentPadding
import dev.sonder.mobile.ui.components.SonderEmptyState
import dev.sonder.mobile.ui.components.SonderErrorState
import dev.sonder.mobile.ui.components.SonderGroupedListContainer
import dev.sonder.mobile.ui.components.SonderLoadingState
import dev.sonder.mobile.ui.components.SonderPullToRefreshBox
import dev.sonder.mobile.ui.components.TrackFormatBadge
import dev.sonder.mobile.ui.theme.LocalIsRootOverlayVisible
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import dev.sonder.mobile.ui.theme.sonderCallerManagedSharedElement
import dev.sonder.mobile.ui.theme.sonderSharedElement
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

enum class LibraryTab(@StringRes val labelRes: Int) {
    Albums(R.string.tab_albums),
    Artists(R.string.tab_artists),
    Songs(R.string.tab_songs),
    Playlists(R.string.tab_playlists),
    Favorites(R.string.tab_favorites),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryHubScreen(
    connectionState: DesktopConnectionState,
    repository: LibraryRepository?,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onAddLocalFolder: (() -> Unit)? = null,
    onOpenAlbumWithKey: ((Long, String) -> Unit)? = null,
) {
    var activeTab by rememberSaveable { mutableStateOf(LibraryTab.Albums) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.nav_library),
                    style = MaterialTheme.typography.headlineMedium,
                )
            },
            scrollBehavior = scrollBehavior,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
            windowInsets = WindowInsets(0),
        )

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isWide = maxWidth >= 600.dp
            if (isWide) {
                PrimaryTabRow(
                    selectedTabIndex = activeTab.ordinal,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.primary,
                    divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) },
                ) {
                    LibraryTabRowContent(activeTab = activeTab, onSelect = { activeTab = it })
                }
            } else {
                PrimaryScrollableTabRow(
                    selectedTabIndex = activeTab.ordinal,
                    edgePadding = 12.dp,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.primary,
                    divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) },
                ) {
                    LibraryTabRowContent(activeTab = activeTab, onSelect = { activeTab = it })
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        ) {
            when {
                !connectionState.configLoaded -> SonderLoadingState()
                repository == null -> DesktopUnavailableEmptyState(
                    connectionState = connectionState,
                    standaloneTitle = stringResource(R.string.standalone_library_title),
                    standaloneDescription = stringResource(R.string.standalone_library_body),
                    onOpenSettings = onOpenSettings,
                    onAddLocalFolder = onAddLocalFolder,
                )
                else -> when (activeTab) {
                    LibraryTab.Albums -> PaginatedAlbumsGrid(
                        connectionState = connectionState,
                        repository = repository,
                        onOpenAlbum = onOpenAlbum,
                        onOpenSettings = onOpenSettings,
                        onOpenAlbumWithKey = onOpenAlbumWithKey,
                    )
                    LibraryTab.Artists -> ArtistsList(connectionState, repository, onOpenArtist, onOpenSettings)
                    LibraryTab.Songs -> PaginatedSongsList(connectionState, repository, onPlayTracks, onOpenSettings)
                    LibraryTab.Playlists -> PlaylistsList(connectionState, repository, onOpenPlaylist, onOpenSettings)
                    LibraryTab.Favorites -> FavoritesList(connectionState, repository, onPlayTracks, onOpenSettings)
                }
            }
        }
    }
}

@Composable
private fun LibraryLoadErrorOrOfflineState(
    connectionState: DesktopConnectionState,
    connectionFailure: Boolean,
    errorMessage: String,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    if (connectionState.isDisconnected || connectionFailure) {
        DesktopUnavailableEmptyState(
            connectionState = connectionState,
            standaloneTitle = stringResource(R.string.standalone_library_title),
            standaloneDescription = stringResource(R.string.standalone_library_body),
            onOpenSettings = onOpenSettings,
        )
    } else {
        SonderErrorState(
            message = errorMessage,
            onRetry = onRetry,
        )
    }
}

@Composable
private fun LibraryTabRowContent(
    activeTab: LibraryTab,
    onSelect: (LibraryTab) -> Unit,
) {
    LibraryTab.entries.forEach { tab ->
        val selected = tab == activeTab
        Tab(
            selected = selected,
            onClick = { onSelect(tab) },
            selectedContentColor = MaterialTheme.colorScheme.primary,
            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            text = {
                Text(
                    text = stringResource(tab.labelRes),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaginatedAlbumsGrid(
    connectionState: DesktopConnectionState,
    repository: LibraryRepository,
    onOpenAlbum: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAlbumWithKey: ((Long, String) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var albums by remember { mutableStateOf<List<AlbumDto>>(emptyList()) }
    var total by remember { mutableIntStateOf(Int.MAX_VALUE) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var connectionFailure by remember { mutableStateOf(false) }

    fun loadNextPage() {
        if (loadingMore || albums.size >= total) return
        loadingMore = true
        scope.launch {
            runCatching { repository.albums(limit = 50, offset = albums.size) }
                .onSuccess { page ->
                    albums = albums + page.items
                    total = page.total
                    error = null
                    connectionFailure = false
                }
                .onFailure { err ->
                    if (albums.isEmpty()) {
                        connectionFailure = err is IOException
                        error = err.message ?: "Unable to load albums"
                    }
                }
            loading = false
            loadingMore = false
        }
    }

    fun refresh() {
        scope.launch {
            refreshing = true
            error = null
            connectionFailure = false
            runCatching { repository.albums(limit = 50, offset = 0) }
                .onSuccess { page ->
                    albums = page.items
                    total = page.total
                }
                .onFailure { err ->
                    if (albums.isEmpty()) {
                        connectionFailure = err is IOException
                        error = err.message ?: "Unable to load albums"
                    }
                }
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(repository) {
        albums = emptyList()
        total = Int.MAX_VALUE
        loading = true
        error = null
        connectionFailure = false
        loadNextPage()
    }

    SonderPullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = ::refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            loading && albums.isEmpty() -> SonderLoadingState()
            error != null && albums.isEmpty() -> LibraryLoadErrorOrOfflineState(
                connectionState = connectionState,
                connectionFailure = connectionFailure,
                errorMessage = error.orEmpty(),
                onRetry = {
                    loading = true
                    error = null
                    connectionFailure = false
                    loadNextPage()
                },
                onOpenSettings = onOpenSettings,
            )
            albums.isEmpty() -> SonderEmptyState(
                icon = Icons.Default.Album,
                title = stringResource(R.string.tab_albums),
                description = stringResource(R.string.library_empty_albums),
                actionLabel = stringResource(R.string.action_refresh),
                onAction = ::refresh,
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = LocalSonderBottomContentPadding.current),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(albums, key = { _, a -> a.id }) { idx, album ->
                    if (idx >= albums.size - 6 && albums.size < total) {
                        LaunchedEffect(albums.size) { loadNextPage() }
                    }
                    val sharedKey = "library_album_${album.id}"
                    val rootVisible = LocalIsRootOverlayVisible.current
                    ElevatedCard(
                        onClick = {
                            if (onOpenAlbumWithKey != null) onOpenAlbumWithKey(album.id, sharedKey) else onOpenAlbum(album.id)
                        },
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            CoverArtBox(
                                artUrl = repository.artUrl(album.artHash),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .sonderCallerManagedSharedElement(key = sharedKey, visible = rootVisible),
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = album.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = album.artist ?: stringResource(R.string.unknown_artist),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (album.isHiResAlbum()) {
                                    HiResAudioBadge(height = 28.dp)
                                }
                            }
                        }
                    }
                }
                if (loadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SonderLoadingState()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaginatedSongsList(
    connectionState: DesktopConnectionState,
    repository: LibraryRepository,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf<List<TrackDto>>(emptyList()) }
    var total by remember { mutableIntStateOf(Int.MAX_VALUE) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var connectionFailure by remember { mutableStateOf(false) }

    fun loadNextPage() {
        if (loadingMore || tracks.size >= total) return
        loadingMore = true
        scope.launch {
            runCatching { repository.tracks(limit = 100, offset = tracks.size) }
                .onSuccess { page ->
                    tracks = tracks + page.items
                    total = page.total
                    error = null
                    connectionFailure = false
                }
                .onFailure { err ->
                    if (tracks.isEmpty()) {
                        connectionFailure = err is IOException
                        error = err.message ?: "Unable to load tracks"
                    }
                }
            loading = false
            loadingMore = false
        }
    }

    fun refresh() {
        scope.launch {
            refreshing = true
            error = null
            connectionFailure = false
            runCatching { repository.tracks(limit = 100, offset = 0) }
                .onSuccess { page ->
                    tracks = page.items
                    total = page.total
                }
                .onFailure { err ->
                    if (tracks.isEmpty()) {
                        connectionFailure = err is IOException
                        error = err.message ?: "Unable to load tracks"
                    }
                }
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(repository) {
        tracks = emptyList()
        total = Int.MAX_VALUE
        loading = true
        error = null
        connectionFailure = false
        loadNextPage()
    }

    SonderPullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = ::refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            loading && tracks.isEmpty() -> SonderLoadingState()
            error != null && tracks.isEmpty() -> LibraryLoadErrorOrOfflineState(
                connectionState = connectionState,
                connectionFailure = connectionFailure,
                errorMessage = error.orEmpty(),
                onRetry = {
                    loading = true
                    error = null
                    connectionFailure = false
                    loadNextPage()
                },
                onOpenSettings = onOpenSettings,
            )
            tracks.isEmpty() -> SonderEmptyState(
                icon = Icons.Default.MusicNote,
                title = stringResource(R.string.tab_songs),
                description = stringResource(R.string.library_empty_songs),
                actionLabel = stringResource(R.string.action_refresh),
                onAction = ::refresh,
            )
            else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                var playlistTargetTrack by remember { mutableStateOf<TrackDto?>(null) }
                val localRepo = repository as? LocalLibraryRepository
                if (playlistTargetTrack != null && localRepo != null) {
                    AddToPlaylistDialog(
                        track = playlistTargetTrack!!,
                        localRepository = localRepo,
                        onDismiss = { playlistTargetTrack = null },
                    )
                }
                LazyColumn(
                    contentPadding = PaddingValues(top = 6.dp, bottom = LocalSonderBottomContentPadding.current),
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
                ) {
                    itemsIndexed(tracks, key = { _, t -> t.id }) { idx, track ->
                        if (idx >= tracks.size - 12 && tracks.size < total) {
                            LaunchedEffect(tracks.size) { loadNextPage() }
                        }
                        TrackListRow(
                            track = track,
                            artUrl = repository.artUrl(track.artHash),
                            onClick = { onPlayTracks(tracks, idx) },
                            onToggleFavorite = localRepo?.let { repo ->
                                {
                                    scope.launch {
                                        val next = repo.toggleFavorite(track.id)
                                        tracks = tracks.map {
                                            if (it.id == track.id) it.copy(isFavorite = next) else it
                                        }
                                    }
                                }
                            },
                            onAddToPlaylist = localRepo?.let { { playlistTargetTrack = track } },
                        )
                        if (idx < tracks.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                    if (loadingMore) {
                        item { SonderLoadingState() }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtistsList(
    connectionState: DesktopConnectionState,
    repository: LibraryRepository,
    onOpenArtist: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var artists by remember { mutableStateOf<List<ArtistDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var connectionFailure by remember { mutableStateOf(false) }

    suspend fun load(isRefresh: Boolean) {
        if (isRefresh) refreshing = true else loading = true
        error = null
        connectionFailure = false
        runCatching { repository.artists() }
            .onSuccess { artists = it }
            .onFailure { err ->
                if (artists.isEmpty()) {
                    connectionFailure = err is IOException
                    error = err.message ?: "Unable to load artists"
                }
            }
        loading = false
        refreshing = false
    }

    LaunchedEffect(repository) { load(isRefresh = false) }

    SonderPullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { scope.launch { load(isRefresh = true) } },
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            loading && artists.isEmpty() -> SonderLoadingState()
            error != null && artists.isEmpty() -> LibraryLoadErrorOrOfflineState(
                connectionState = connectionState,
                connectionFailure = connectionFailure,
                errorMessage = error.orEmpty(),
                onRetry = { scope.launch { load(isRefresh = false) } },
                onOpenSettings = onOpenSettings,
            )
            artists.isEmpty() -> SonderEmptyState(
                icon = Icons.Default.Person,
                title = stringResource(R.string.tab_artists),
                description = stringResource(R.string.library_empty_artists),
                actionLabel = stringResource(R.string.action_refresh),
                onAction = { scope.launch { load(isRefresh = true) } },
            )
            else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    contentPadding = PaddingValues(top = 6.dp, bottom = LocalSonderBottomContentPadding.current),
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
                ) {
                    itemsIndexed(artists, key = { _, a -> a.id }) { idx, artist ->
                        ListItem(
                            modifier = Modifier.clickable { onOpenArtist(artist.id) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                CoverArtBox(
                                    artUrl = repository.artUrl(artist.artHash),
                                    modifier = Modifier.size(44.dp),
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = artist.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = "${pluralStringResource(R.plurals.album_count, artist.albumCount, artist.albumCount)} · ${pluralStringResource(R.plurals.track_count, artist.trackCount, artist.trackCount)}",
                                    style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                        if (idx < artists.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistsList(
    connectionState: DesktopConnectionState,
    repository: LibraryRepository,
    onOpenPlaylist: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val localRepo = repository as? LocalLibraryRepository
    var playlists by remember { mutableStateOf<List<PlaylistDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var connectionFailure by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PlaylistDto?>(null) }
    var deleteTarget by remember { mutableStateOf<PlaylistDto?>(null) }

    suspend fun load(isRefresh: Boolean) {
        if (isRefresh) refreshing = true else loading = true
        error = null
        connectionFailure = false
        runCatching { repository.playlists() }
            .onSuccess { playlists = it }
            .onFailure { err ->
                if (playlists.isEmpty()) {
                    connectionFailure = err is IOException
                    error = err.message ?: "Unable to load playlists"
                }
            }
        loading = false
        refreshing = false
    }

    LaunchedEffect(repository) { load(isRefresh = false) }

    if (showCreateDialog && localRepo != null) {
        PlaylistNameDialog(
            title = stringResource(R.string.playlist_create_title),
            initialName = "",
            confirmLabel = stringResource(R.string.action_create),
            onConfirm = { name ->
                showCreateDialog = false
                scope.launch {
                    localRepo.createPlaylist(name)
                    load(isRefresh = true)
                }
            },
            onDismiss = { showCreateDialog = false },
        )
    }

    if (renameTarget != null && localRepo != null) {
        val target = renameTarget!!
        PlaylistNameDialog(
            title = stringResource(R.string.playlist_rename_title),
            initialName = target.name,
            confirmLabel = stringResource(R.string.action_save),
            onConfirm = { name ->
                renameTarget = null
                scope.launch {
                    localRepo.renamePlaylist(target.id, name)
                    load(isRefresh = true)
                }
            },
            onDismiss = { renameTarget = null },
        )
    }

    if (deleteTarget != null && localRepo != null) {
        val target = deleteTarget!!
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.playlist_delete_title, target.name)) },
            text = { Text(stringResource(R.string.playlist_delete_body)) },
            confirmButton = {
                FilledTonalButton(
                    onClick = {
                        deleteTarget = null
                        scope.launch {
                            localRepo.deletePlaylist(target.id)
                            load(isRefresh = true)
                        }
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    SonderPullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { scope.launch { load(isRefresh = true) } },
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            loading && playlists.isEmpty() -> SonderLoadingState()
            error != null && playlists.isEmpty() -> LibraryLoadErrorOrOfflineState(
                connectionState = connectionState,
                connectionFailure = connectionFailure,
                errorMessage = error.orEmpty(),
                onRetry = { scope.launch { load(isRefresh = false) } },
                onOpenSettings = onOpenSettings,
            )
            playlists.isEmpty() -> SonderEmptyState(
                icon = Icons.AutoMirrored.Filled.QueueMusic,
                title = stringResource(R.string.tab_playlists),
                description = stringResource(
                    if (localRepo != null) R.string.library_empty_playlists_local else R.string.library_empty_playlists,
                ),
                actionLabel = stringResource(
                    if (localRepo != null) R.string.playlist_create_action else R.string.action_refresh,
                ),
                onAction = {
                    if (localRepo != null) {
                        showCreateDialog = true
                    } else {
                        scope.launch { load(isRefresh = true) }
                    }
                },
            )
            else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    contentPadding = PaddingValues(top = 6.dp, bottom = LocalSonderBottomContentPadding.current),
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
                ) {
                    if (localRepo != null) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                FilledTonalButton(onClick = { showCreateDialog = true }) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.playlist_create_action))
                                }
                            }
                        }
                    }
                    itemsIndexed(playlists, key = { _, pl -> pl.id }) { idx, pl ->
                        var menuOpen by remember { mutableStateOf(false) }
                        ListItem(
                            modifier = Modifier.clickable { onOpenPlaylist(pl.id) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = pl.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = pluralStringResource(R.plurals.track_count, pl.itemCount, pl.itemCount),
                                    style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailingContent = if (localRepo != null) {
                                {
                                    Box {
                                        IconButton(onClick = { menuOpen = true }) {
                                            Icon(
                                                imageVector = Icons.Default.MoreVert,
                                                contentDescription = stringResource(R.string.action_more),
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = menuOpen,
                                            onDismissRequest = { menuOpen = false },
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.playlist_rename_action)) },
                                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                                onClick = {
                                                    menuOpen = false
                                                    renameTarget = pl
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.action_delete)) },
                                                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                                onClick = {
                                                    menuOpen = false
                                                    deleteTarget = pl
                                                },
                                            )
                                        }
                                    }
                                }
                            } else {
                                null
                            },
                        )
                        if (idx < playlists.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoritesList(
    connectionState: DesktopConnectionState,
    repository: LibraryRepository,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val localRepo = repository as? LocalLibraryRepository
    var tracks by remember { mutableStateOf<List<TrackDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var connectionFailure by remember { mutableStateOf(false) }

    suspend fun load(isRefresh: Boolean) {
        if (isRefresh) refreshing = true else loading = true
        error = null
        connectionFailure = false
        runCatching { repository.favorites() }
            .onSuccess { tracks = it }
            .onFailure { err ->
                if (tracks.isEmpty()) {
                    connectionFailure = err is IOException
                    error = err.message ?: "Unable to load favorites"
                }
            }
        loading = false
        refreshing = false
    }

    LaunchedEffect(repository) { load(isRefresh = false) }

    SonderPullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { scope.launch { load(isRefresh = true) } },
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            loading && tracks.isEmpty() -> SonderLoadingState()
            error != null && tracks.isEmpty() -> LibraryLoadErrorOrOfflineState(
                connectionState = connectionState,
                connectionFailure = connectionFailure,
                errorMessage = error.orEmpty(),
                onRetry = { scope.launch { load(isRefresh = false) } },
                onOpenSettings = onOpenSettings,
            )
            tracks.isEmpty() -> SonderEmptyState(
                icon = Icons.Default.FavoriteBorder,
                title = stringResource(R.string.tab_favorites),
                description = stringResource(
                    if (localRepo != null) R.string.library_empty_favorites_local else R.string.library_empty_favorites,
                ),
                actionLabel = stringResource(R.string.action_refresh),
                onAction = { scope.launch { load(isRefresh = true) } },
            )
            else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    contentPadding = PaddingValues(top = 6.dp, bottom = LocalSonderBottomContentPadding.current),
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
                ) {
                    itemsIndexed(tracks, key = { _, t -> t.id }) { idx, track ->
                        TrackListRow(
                            track = track,
                            artUrl = repository.artUrl(track.artHash),
                            onClick = { onPlayTracks(tracks, idx) },
                            onToggleFavorite = localRepo?.let { repo ->
                                {
                                    scope.launch {
                                        val next = repo.toggleFavorite(track.id)
                                        if (!next) {
                                            tracks = tracks.filterNot { it.id == track.id }
                                        }
                                    }
                                }
                            },
                        )
                        if (idx < tracks.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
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
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                )
            }
        },
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        windowInsets = WindowInsets(0),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumDetailScreen(
    albumId: Long,
    repository: LibraryRepository,
    onBack: () -> Unit,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    modifier: Modifier = Modifier,
    sharedArtKey: String? = null,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var detail by remember { mutableStateOf<AlbumDetailDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retryEpoch by remember { mutableIntStateOf(0) }

    LaunchedEffect(albumId, repository, retryEpoch) {
        loading = true
        error = null
        runCatching { repository.album(albumId) }
            .onSuccess { detail = it }
            .onFailure { error = it.message ?: "Unable to load album" }
        loading = false
    }

    Column(modifier = modifier.fillMaxSize()) {
        DetailTopBar(
            title = detail?.album?.title ?: stringResource(R.string.detail_album_fallback),
            scrollBehavior = scrollBehavior,
            onBack = onBack,
        )
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        ) {
            val isWide = maxWidth >= 600.dp
            val d = detail
            when {
                loading && d == null -> SonderLoadingState()
                error != null && d == null -> SonderErrorState(
                    message = error.orEmpty(),
                    onRetry = { retryEpoch++ },
                )
                d != null -> {
                    val albumIsHiRes = d.album.isHiResAlbum() || d.tracks.any { it.isHiRes() }
                    if (isWide) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            Column(
                                modifier = Modifier.width(260.dp).fillMaxHeight().padding(top = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(modifier = Modifier.size(184.dp)) {
                                    CoverArtBox(
                                        artUrl = repository.artUrl(d.album.artHash, full = true),
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(
                                                if (sharedArtKey != null) {
                                                    Modifier.sonderSharedElement(key = sharedArtKey, zIndexInOverlay = 1f)
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                    )
                                    if (albumIsHiRes) {
                                        HiResAudioBadge(
                                            height = 30.dp,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(10.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = d.album.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = d.album.artist ?: stringResource(R.string.unknown_artist),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val meta = listOfNotNull(
                                    d.album.year?.toString(),
                                    pluralStringResource(R.plurals.track_count, d.tracks.size, d.tracks.size),
                                ).joinToString(" · ")
                                Text(
                                    text = meta,
                                    style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (d.tracks.isNotEmpty()) {
                                    FilledTonalButton(onClick = { onPlayTracks(d.tracks, 0) }) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                                        Spacer(Modifier.size(8.dp))
                                        Text(stringResource(R.string.control_play_all))
                                    }
                                }
                            }
                            LazyColumn(
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                contentPadding = PaddingValues(top = 8.dp, bottom = LocalSonderBottomContentPadding.current),
                            ) {
                                itemsIndexed(d.tracks, key = { _, t -> t.id }) { idx, track ->
                                    TrackListRow(
                                        track = track,
                                        artUrl = null,
                                        onClick = { onPlayTracks(d.tracks, idx) },
                                    )
                                    if (idx < d.tracks.lastIndex) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant,
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 8.dp, bottom = LocalSonderBottomContentPadding.current),
                        ) {
                            item {
                                Column(
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(modifier = Modifier.size(116.dp)) {
                                            CoverArtBox(
                                                artUrl = repository.artUrl(d.album.artHash, full = true),
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .then(
                                                        if (sharedArtKey != null) {
                                                            Modifier.sonderSharedElement(key = sharedArtKey, zIndexInOverlay = 1f)
                                                        } else {
                                                            Modifier
                                                        },
                                                    ),
                                            )
                                            if (albumIsHiRes) {
                                                HiResAudioBadge(
                                                    height = 28.dp,
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(10.dp),
                                                )
                                            }
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = d.album.title,
                                                style = MaterialTheme.typography.titleLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = d.album.artist ?: stringResource(R.string.unknown_artist),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            d.album.year?.let {
                                                Text(
                                                    text = it.toString(),
                                                    style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    if (d.tracks.isNotEmpty()) {
                                        FilledTonalButton(onClick = { onPlayTracks(d.tracks, 0) }) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                                            Spacer(Modifier.size(8.dp))
                                            Text(stringResource(R.string.control_play_all))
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
                                if (idx < d.tracks.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistDetailScreen(
    artistId: Long,
    repository: LibraryRepository,
    onBack: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var detail by remember { mutableStateOf<ArtistDetailDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retryEpoch by remember { mutableIntStateOf(0) }

    LaunchedEffect(artistId, repository, retryEpoch) {
        loading = true
        error = null
        runCatching { repository.artist(artistId) }
            .onSuccess { detail = it }
            .onFailure { error = it.message ?: "Unable to load artist" }
        loading = false
    }

    Column(modifier = modifier.fillMaxSize()) {
        DetailTopBar(
            title = detail?.artist?.name ?: stringResource(R.string.detail_artist_fallback),
            scrollBehavior = scrollBehavior,
            onBack = onBack,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentAlignment = Alignment.TopCenter,
        ) {
            val d = detail
            when {
                loading && d == null -> SonderLoadingState()
                error != null && d == null -> SonderErrorState(
                    message = error.orEmpty(),
                    onRetry = { retryEpoch++ },
                )
                d != null -> LazyColumn(
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = LocalSonderBottomContentPadding.current),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = d.artist.name,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${pluralStringResource(R.plurals.album_count, d.artist.albumCount, d.artist.albumCount)} · ${pluralStringResource(R.plurals.track_count, d.artist.trackCount, d.artist.trackCount)}",
                                    style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (d.tracks.isNotEmpty()) {
                                FilledTonalButton(onClick = { onPlayTracks(d.tracks, 0) }) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.control_play_all))
                                }
                            }
                        }
                    }
                    if (d.albums.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.tab_albums),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 18.dp),
                            )
                        }
                        item {
                            SonderGroupedListContainer(modifier = Modifier.padding(horizontal = 18.dp)) {
                                d.albums.forEachIndexed { idx, album ->
                                    ListItem(
                                        modifier = Modifier.clickable { onOpenAlbum(album.id) },
                                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                        leadingContent = {
                                            CoverArtBox(repository.artUrl(album.artHash), Modifier.size(44.dp))
                                        },
                                        headlineContent = {
                                            Text(
                                                text = album.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        supportingContent = album.year?.let { yr ->
                                            {
                                                Text(
                                                    text = yr.toString(),
                                                    style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        },
                                        trailingContent = if (album.isHiResAlbum()) {
                                            { HiResAudioBadge(height = 28.dp) }
                                        } else {
                                            null
                                        },
                                    )
                                    if (idx < d.albums.lastIndex) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant,
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (d.tracks.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.detail_tracks_heading),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                            )
                        }
                        itemsIndexed(d.tracks, key = { _, t -> t.id }) { idx, track ->
                            TrackListRow(
                                track = track,
                                artUrl = repository.artUrl(track.artHash),
                                onClick = { onPlayTracks(d.tracks, idx) },
                            )
                            if (idx < d.tracks.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    playlistId: Long,
    repository: LibraryRepository,
    onBack: () -> Unit,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var detail by remember { mutableStateOf<PlaylistDetailDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retryEpoch by remember { mutableIntStateOf(0) }

    LaunchedEffect(playlistId, repository, retryEpoch) {
        loading = true
        error = null
        runCatching { repository.playlist(playlistId) }
            .onSuccess { detail = it }
            .onFailure { error = it.message ?: "Unable to load playlist" }
        loading = false
    }

    Column(modifier = modifier.fillMaxSize()) {
        DetailTopBar(
            title = detail?.playlist?.name ?: stringResource(R.string.detail_playlist_fallback),
            scrollBehavior = scrollBehavior,
            onBack = onBack,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentAlignment = Alignment.TopCenter,
        ) {
            val d = detail
            when {
                loading && d == null -> SonderLoadingState()
                error != null && d == null -> SonderErrorState(
                    message = error.orEmpty(),
                    onRetry = { retryEpoch++ },
                )
                d != null -> {
                    val tracks = d.items.map { it.track }
                    if (tracks.isEmpty()) {
                        SonderEmptyState(
                            icon = Icons.AutoMirrored.Filled.QueueMusic,
                            title = d.playlist.name,
                            description = stringResource(R.string.library_empty_songs),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
                            contentPadding = PaddingValues(top = 8.dp, bottom = LocalSonderBottomContentPadding.current),
                        ) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = d.playlist.name,
                                            style = MaterialTheme.typography.headlineMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = pluralStringResource(R.plurals.track_count, tracks.size, tracks.size),
                                            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    FilledTonalButton(onClick = { onPlayTracks(tracks, 0) }) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                                        Spacer(Modifier.size(6.dp))
                                        Text(stringResource(R.string.control_play_all))
                                    }
                                }
                            }
                            itemsIndexed(tracks, key = { i, t -> "${t.id}-$i" }) { idx, track ->
                                val localRepo = repository as? LocalLibraryRepository
                                TrackListRow(
                                    track = track,
                                    artUrl = repository.artUrl(track.artHash),
                                    onClick = { onPlayTracks(tracks, idx) },
                                    onRemoveFromPlaylist = localRepo?.let { repo ->
                                        {
                                            kotlinx.coroutines.MainScope().launch {
                                                repo.removeTrackFromPlaylist(playlistId, track.id)
                                                retryEpoch++
                                            }
                                        }
                                    },
                                )
                                if (idx < tracks.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    connectionState: DesktopConnectionState,
    repository: LibraryRepository?,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onAddLocalFolder: (() -> Unit)? = null,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember(repository) { mutableStateOf<List<TrackDto>>(emptyList()) }
    var searching by remember(repository) { mutableStateOf(false) }
    var error by remember(repository) { mutableStateOf<String?>(null) }
    var connectionFailure by remember(repository) { mutableStateOf(false) }
    var retryEpoch by remember { mutableIntStateOf(0) }

    LaunchedEffect(query, repository, retryEpoch) {
        val repo = repository
        val q = query.trim()
        if (repo == null || q.isEmpty()) {
            results = emptyList()
            searching = false
            error = null
            connectionFailure = false
            return@LaunchedEffect
        }
        searching = true
        error = null
        connectionFailure = false
        delay(220)
        runCatching { repo.search(q, limit = 50) }
            .onSuccess { results = it }
            .onFailure { err ->
                results = emptyList()
                connectionFailure = err is IOException
                error = err.message ?: "Search failed"
            }
        searching = false
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.nav_search),
                    style = MaterialTheme.typography.headlineMedium,
                )
            },
            scrollBehavior = scrollBehavior,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
            windowInsets = WindowInsets(0),
        )

        val activeRepo = repository
        if (!connectionState.configLoaded) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                SonderLoadingState()
            }
        } else if (activeRepo == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                DesktopUnavailableEmptyState(
                    connectionState = connectionState,
                    standaloneTitle = stringResource(R.string.standalone_search_title),
                    standaloneDescription = stringResource(R.string.standalone_search_body),
                    onOpenSettings = onOpenSettings,
                    onAddLocalFolder = onAddLocalFolder,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                DockedSearchBar(
                    inputField = {
                        SearchBarDefaults.InputField(
                            query = query,
                            onQueryChange = { query = it },
                            onSearch = {},
                            expanded = false,
                            onExpandedChange = {},
                            placeholder = { Text(stringResource(R.string.search_placeholder)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(onClick = { query = "" }) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.action_clear_search),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            },
                            colors = SearchBarDefaults.inputFieldColors(
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                cursorColor = MaterialTheme.colorScheme.primary,
                                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    },
                    expanded = false,
                    onExpandedChange = {},
                    colors = SearchBarDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        dividerColor = MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {}

                if (searching) {
                    LinearProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                    )
                }

                val trimmed = query.trim()
                when {
                    trimmed.isEmpty() -> SonderEmptyState(
                        icon = Icons.Default.Search,
                        title = stringResource(R.string.search_idle_title),
                        description = stringResource(R.string.search_idle_body),
                    )
                    error != null -> if (connectionState.isDisconnected || connectionFailure) {
                        DesktopUnavailableEmptyState(
                            connectionState = connectionState,
                            standaloneTitle = stringResource(R.string.standalone_search_title),
                            standaloneDescription = stringResource(R.string.standalone_search_body),
                            onOpenSettings = onOpenSettings,
                        )
                    } else {
                        SonderErrorState(
                            message = error.orEmpty(),
                            onRetry = { retryEpoch++ },
                        )
                    }
                    !searching && results.isEmpty() -> SonderEmptyState(
                        icon = Icons.Default.Search,
                        title = stringResource(R.string.search_empty_title),
                        description = stringResource(R.string.search_empty_body, trimmed),
                    )
                    else -> LazyColumn(
                        contentPadding = PaddingValues(top = 6.dp, bottom = LocalSonderBottomContentPadding.current),
                        modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
                    ) {
                        itemsIndexed(results, key = { _, t -> t.id }) { idx, track ->
                            TrackListRow(
                                track = track,
                                artUrl = activeRepo.artUrl(track.artHash),
                                onClick = { onPlayTracks(results, idx) },
                            )
                            if (idx < results.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TrackListRow(
    track: TrackDto,
    artUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleFavorite: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
) {
    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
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
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Text(
                text = track.artist ?: track.album,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TrackFormatBadge(track = track)
                    Text(
                        text = formatDuration(track.durationMs),
                        style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onToggleFavorite != null) {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (track.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = stringResource(
                                if (track.isFavorite) R.string.favorite_remove else R.string.favorite_add,
                            ),
                            tint = if (track.isFavorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (onAddToPlaylist != null) {
                    IconButton(onClick = onAddToPlaylist) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = stringResource(R.string.playlist_add_track),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (onRemoveFromPlaylist != null) {
                    IconButton(onClick = onRemoveFromPlaylist) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.playlist_remove_track),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.playlist_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) onConfirm(trimmed)
                },
                enabled = name.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun AddToPlaylistDialog(
    track: TrackDto,
    localRepository: LocalLibraryRepository,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<PlaylistDto>>(emptyList()) }
    var newName by remember { mutableStateOf("") }

    LaunchedEffect(localRepository) {
        playlists = runCatching { localRepository.playlists() }.getOrDefault(emptyList())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.playlist_add_track)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                playlists.forEach { pl ->
                    ListItem(
                        modifier = Modifier.clickable {
                            scope.launch {
                                localRepository.addTrackToPlaylist(pl.id, track.id)
                                onDismiss()
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null)
                        },
                        headlineContent = { Text(pl.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(pluralStringResource(R.plurals.track_count, pl.itemCount, pl.itemCount))
                        },
                    )
                }
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.playlist_create_new_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = newName.trim()
                    if (trimmed.isNotEmpty()) {
                        scope.launch {
                            localRepository.createPlaylist(trimmed, listOf(track.id))
                            onDismiss()
                        }
                    }
                },
                enabled = newName.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
