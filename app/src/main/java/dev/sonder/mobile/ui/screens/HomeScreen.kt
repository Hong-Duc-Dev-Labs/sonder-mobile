package dev.sonder.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.sonder.mobile.R
import dev.sonder.mobile.data.AlbumDto
import dev.sonder.mobile.data.DesktopConnectionState
import dev.sonder.mobile.data.HomeDto
import dev.sonder.mobile.data.LibraryRepository
import dev.sonder.mobile.data.PlaylistDto
import dev.sonder.mobile.data.TrackDto
import dev.sonder.mobile.ui.components.DesktopUnavailableEmptyState
import dev.sonder.mobile.ui.components.SonderEmptyState
import dev.sonder.mobile.ui.components.SonderErrorState
import dev.sonder.mobile.ui.components.SonderGroupedListContainer
import dev.sonder.mobile.ui.components.SonderLoadingState
import dev.sonder.mobile.ui.components.SonderPullToRefreshBox
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    connectionState: DesktopConnectionState,
    repository: LibraryRepository?,
    onOpenAlbum: (Long) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    isLocalLibrary: Boolean = false,
    onAddLocalFolder: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var home by remember(repository) { mutableStateOf<HomeDto?>(null) }
    var loading by remember(repository) { mutableStateOf(repository != null) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember(repository) { mutableStateOf<String?>(null) }
    var connectionFailure by remember(repository) { mutableStateOf(false) }

    suspend fun fetchHome(isRefresh: Boolean) {
        val repo = repository ?: run {
            loading = false
            refreshing = false
            return
        }
        if (isRefresh) refreshing = true else loading = true
        error = null
        connectionFailure = false
        runCatching { repo.home() }
            .onSuccess { home = it }
            .onFailure { err ->
                connectionFailure = err is IOException
                error = err.message ?: "Unable to load library"
            }
        loading = false
        refreshing = false
    }

    LaunchedEffect(repository) {
        if (repository != null) {
            fetchHome(isRefresh = false)
        } else {
            home = null
            loading = false
            error = null
            connectionFailure = false
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                val statusIcon = when {
                    isLocalLibrary -> Icons.Default.LibraryMusic
                    connectionState.isConnected -> Icons.Default.CheckCircle
                    connectionState.isPaired -> Icons.Default.CloudOff
                    else -> Icons.Default.Computer
                }
                val statusTint = when {
                    isLocalLibrary -> MaterialTheme.colorScheme.secondary
                    connectionState.isConnected -> MaterialTheme.colorScheme.secondary
                    connectionState.isPaired -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val statusText = when {
                    isLocalLibrary -> stringResource(R.string.status_local_library)
                    connectionState.isConnected -> connectionState.config?.serverName.orEmpty()
                    connectionState.isPaired -> connectionState.config?.serverName.orEmpty()
                    else -> stringResource(R.string.status_standalone)
                }
                Surface(
                    onClick = onOpenSettings,
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = if (connectionState.isConnected) {
                                stringResource(R.string.connected_to_server, statusText)
                            } else {
                                statusText
                            },
                            tint = statusTint,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            scrollBehavior = scrollBehavior,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
            windowInsets = WindowInsets(0),
        )

        SonderPullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { fetchHome(isRefresh = true) } },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 600.dp
                val shelfCardWidth = if (isWide) 176.dp else 156.dp

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    item {
                        Text(
                            text = timeOfDayGreeting(),
                            style = MaterialTheme.typography.displayLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 18.dp),
                        )
                    }

                    if (!connectionState.configLoaded || (loading && home == null)) {
                        item { SonderLoadingState() }
                    } else if (repository == null || (!isLocalLibrary && (connectionState.isDisconnected || connectionFailure) && home == null)) {
                        item {
                            DesktopUnavailableEmptyState(
                                connectionState = connectionState,
                                standaloneTitle = stringResource(R.string.standalone_home_title),
                                standaloneDescription = stringResource(R.string.standalone_home_body),
                                onOpenSettings = onOpenSettings,
                                onAddLocalFolder = onAddLocalFolder,
                            )
                        }
                    } else if (error != null && home == null) {
                        item {
                            SonderErrorState(
                                message = error.orEmpty(),
                                onRetry = { scope.launch { fetchHome(isRefresh = false) } },
                            )
                        }
                    } else {
                        val data = home ?: return@LazyColumn
                        val isEmpty = data.recentAlbums.isEmpty() &&
                            data.recentlyAddedAlbums.isEmpty() &&
                            data.favoriteTracks.isEmpty() &&
                            data.playlists.isEmpty()

                        if (isEmpty) {
                            item {
                                SonderEmptyState(
                                    icon = Icons.Default.LibraryMusic,
                                    title = stringResource(R.string.home_empty_title),
                                    description = stringResource(R.string.home_empty_body),
                                    actionLabel = stringResource(R.string.action_refresh),
                                    onAction = { scope.launch { fetchHome(isRefresh = true) } },
                                )
                            }
                        } else {
                            if (data.recentAlbums.isNotEmpty()) {
                                item {
                                    AlbumShelf(
                                        title = stringResource(R.string.section_recently_played),
                                        albums = data.recentAlbums,
                                        cardWidth = shelfCardWidth,
                                        artUrlOf = { repository.artUrl(it) },
                                        onOpenAlbum = onOpenAlbum,
                                    )
                                }
                            }

                            if (data.recentlyAddedAlbums.isNotEmpty()) {
                                item {
                                    AlbumShelf(
                                        title = stringResource(R.string.section_recently_added),
                                        albums = data.recentlyAddedAlbums,
                                        cardWidth = shelfCardWidth,
                                        artUrlOf = { repository.artUrl(it) },
                                        onOpenAlbum = onOpenAlbum,
                                    )
                                }
                            }

                            if (isWide && data.favoriteTracks.isNotEmpty() && data.playlists.isNotEmpty()) {
                                item {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 18.dp),
                                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        FavoritesSection(
                                            tracks = data.favoriteTracks,
                                            artUrlOf = { repository.artUrl(it) },
                                            onPlayTracks = onPlayTracks,
                                            modifier = Modifier.weight(1f),
                                        )
                                        PlaylistsSection(
                                            playlists = data.playlists,
                                            onOpenPlaylist = onOpenPlaylist,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            } else {
                                if (data.favoriteTracks.isNotEmpty()) {
                                    item {
                                        FavoritesSection(
                                            tracks = data.favoriteTracks,
                                            artUrlOf = { repository.artUrl(it) },
                                            onPlayTracks = onPlayTracks,
                                            modifier = Modifier.padding(horizontal = 18.dp),
                                        )
                                    }
                                }

                                if (data.playlists.isNotEmpty()) {
                                    item {
                                        PlaylistsSection(
                                            playlists = data.playlists,
                                            onOpenPlaylist = onOpenPlaylist,
                                            modifier = Modifier.padding(horizontal = 18.dp),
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
}

@Composable
private fun FavoritesSection(
    tracks: List<TrackDto>,
    artUrlOf: (String?) -> String?,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown = tracks.take(6)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.section_favorites),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        SonderGroupedListContainer {
            shown.forEachIndexed { idx, track ->
                TrackListRow(
                    track = track,
                    artUrl = artUrlOf(track.artHash),
                    onClick = { onPlayTracks(tracks, idx) },
                )
                if (idx < shown.lastIndex) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistsSection(
    playlists: List<PlaylistDto>,
    onOpenPlaylist: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.section_playlists),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        SonderGroupedListContainer {
            playlists.forEachIndexed { idx, pl ->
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
                    trailingContent = {
                        Text(
                            text = pluralStringResource(R.plurals.track_count, pl.itemCount, pl.itemCount),
                            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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

@Composable
private fun AlbumShelf(
    title: String,
    albums: List<AlbumDto>,
    cardWidth: androidx.compose.ui.unit.Dp,
    artUrlOf: (String?) -> String?,
    onOpenAlbum: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(albums, key = { it.id }) { album ->
                ElevatedCard(
                    onClick = { onOpenAlbum(album.id) },
                    modifier = Modifier.width(cardWidth),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        CoverArtBox(
                            artUrl = artUrlOf(album.artHash),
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
                            text = album.artist ?: stringResource(R.string.unknown_artist),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CoverArtBox(
    artUrl: String?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (artUrl != null) {
            AsyncImage(
                model = artUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun timeOfDayGreeting(): String {
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    return when (hour) {
        in 5..11 -> stringResource(R.string.greeting_morning)
        in 12..16 -> stringResource(R.string.greeting_afternoon)
        in 17..21 -> stringResource(R.string.greeting_evening)
        else -> stringResource(R.string.greeting_night)
    }
}
