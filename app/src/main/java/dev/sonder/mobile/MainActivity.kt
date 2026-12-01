package dev.sonder.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.sonder.mobile.data.PairedServerConfig
import dev.sonder.mobile.data.PairingStore
import dev.sonder.mobile.data.PinnedTlsFactory
import dev.sonder.mobile.data.RemoteLibraryRepository
import dev.sonder.mobile.data.SonderApiClient
import dev.sonder.mobile.playback.Media3PlaybackBackend
import dev.sonder.mobile.playback.PlaybackClientHolder
import dev.sonder.mobile.ui.components.AmbientBackdrop
import dev.sonder.mobile.ui.components.NowPlayingSheet
import dev.sonder.mobile.ui.screens.AlbumDetailScreen
import dev.sonder.mobile.ui.screens.ArtistDetailScreen
import dev.sonder.mobile.ui.screens.HomeScreen
import dev.sonder.mobile.ui.screens.LibraryHubScreen
import dev.sonder.mobile.ui.screens.MiniPlayerBar
import dev.sonder.mobile.ui.screens.PairScreen
import dev.sonder.mobile.ui.screens.PlaylistDetailScreen
import dev.sonder.mobile.ui.screens.SearchScreen
import dev.sonder.mobile.ui.theme.SonderTheme
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.rememberReducedMotion
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            SonderTheme {
                SonderMobileApp()
            }
        }
    }
}

private sealed interface NavDestination {
    data object Home : NavDestination
    data object Library : NavDestination
    data object Search : NavDestination
    data class Album(val id: Long) : NavDestination
    data class Artist(val id: Long) : NavDestination
    data class Playlist(val id: Long) : NavDestination
}

@OptIn(coil3.annotation.DelicateCoilApi::class)
@Composable
private fun SonderMobileApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reduced = rememberReducedMotion()
    val pairingStore = remember(context) { PairingStore(context) }
    val pairedConfig by pairingStore.configFlow.collectAsState(initial = null)

    if (pairedConfig == null) {
        PairScreen(
            onPaired = { config ->
                scope.launch { pairingStore.save(config) }
            },
        )
        return
    }

    val config: PairedServerConfig = pairedConfig ?: return
    val pinnedClient = remember(config.fingerprint, config.token) {
        val client = PinnedTlsFactory.buildPinnedClient(
            expectedSpkiSha256 = config.fingerprint,
            bearerTokenProvider = { config.token },
        )
        PlaybackClientHolder.setClient(client)
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(context)
                .components {
                    add(OkHttpNetworkFetcherFactory(callFactory = { client }))
                }
                .build(),
        )
        client
    }
    val apiClient = remember(config.baseUrl, pinnedClient) {
        SonderApiClient(config.baseUrl, pinnedClient)
    }
    val repository = remember(apiClient) { RemoteLibraryRepository(apiClient) }
    val playback = remember(context) { Media3PlaybackBackend(context) }
    val playbackState by playback.state.collectAsState()

    DisposableEffect(playback) {
        onDispose { playback.release() }
    }

    // Health probe for graceful PC disconnect/sleep reconnect banner.
    var serverOffline by remember { mutableStateOf(false) }
    var retryEpoch by remember { mutableIntStateOf(0) }
    LaunchedEffect(apiClient, retryEpoch) {
        serverOffline = runCatching { apiClient.health() }.isFailure
    }

    var destination by remember { mutableStateOf<NavDestination>(NavDestination.Home) }
    var previousRoot by remember { mutableStateOf<NavDestination>(NavDestination.Home) }
    var nowPlayingOpen by remember { mutableStateOf(false) }

    BackHandler(enabled = nowPlayingOpen) {
        nowPlayingOpen = false
    }

    Box(modifier = Modifier.fillMaxSize().background(SonderTokens.Canvas)) {
        AmbientBackdrop(
            artColors = playbackState.currentTrack?.artColors ?: emptyList(),
            isPlaying = playbackState.isPlaying,
        )
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    MiniPlayerBar(
                        playback = playbackState,
                        artUrl = repository.artUrl(playbackState.currentTrack?.artHash),
                        onTogglePlay = { playback.togglePlayPause() },
                        onNext = { playback.next() },
                        onOpenNowPlaying = {
                            if (playbackState.currentTrack != null) nowPlayingOpen = true
                        },
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                        tonalElevation = 0.dp,
                    ) {
                        val itemColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = SonderTokens.Ink,
                            selectedTextColor = SonderTokens.Ink,
                            unselectedIconColor = SonderTokens.Ink3,
                            unselectedTextColor = SonderTokens.Ink3,
                            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                        )
                        NavigationBarItem(
                            selected = destination == NavDestination.Home,
                            onClick = {
                                destination = NavDestination.Home
                                previousRoot = NavDestination.Home
                            },
                            icon = {
                                Icon(
                                    Icons.Default.Home,
                                    contentDescription = stringResource(R.string.nav_home),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_home)) },
                            alwaysShowLabel = true,
                            colors = itemColors,
                        )
                        NavigationBarItem(
                            selected = destination == NavDestination.Library ||
                                destination is NavDestination.Album ||
                                destination is NavDestination.Artist ||
                                destination is NavDestination.Playlist,
                            onClick = {
                                destination = NavDestination.Library
                                previousRoot = NavDestination.Library
                            },
                            icon = {
                                Icon(
                                    Icons.Default.LibraryMusic,
                                    contentDescription = stringResource(R.string.nav_library),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_library)) },
                            alwaysShowLabel = true,
                            colors = itemColors,
                        )
                        NavigationBarItem(
                            selected = destination == NavDestination.Search,
                            onClick = {
                                destination = NavDestination.Search
                                previousRoot = NavDestination.Search
                            },
                            icon = {
                                Icon(
                                    Icons.Default.Search,
                                    contentDescription = stringResource(R.string.nav_search),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_search)) },
                            alwaysShowLabel = true,
                            colors = itemColors,
                        )
                    }
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (serverOffline) {
                    ReconnectBanner(
                        serverName = config.serverName,
                        onRetry = { retryEpoch++ },
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.TopStart,
                ) {
                    val playTracks = { tracks: List<dev.sonder.mobile.data.TrackDto>, idx: Int ->
                        playback.playQueue(
                            tracks = tracks,
                            startIndex = idx,
                            streamUrlOf = { repository.streamUrl(it) },
                            artUrlOf = { repository.artUrl(it) },
                        )
                    }

                    when (val dest = destination) {
                        NavDestination.Home -> HomeScreen(
                            serverName = config.serverName,
                            repository = repository,
                            onOpenAlbum = { destination = NavDestination.Album(it) },
                            onOpenPlaylist = { destination = NavDestination.Playlist(it) },
                            onPlayTracks = playTracks,
                            onDisconnect = {
                                playback.stop()
                                scope.launch { pairingStore.clear() }
                            },
                        )
                        NavDestination.Library -> LibraryHubScreen(
                            repository = repository,
                            onOpenAlbum = { destination = NavDestination.Album(it) },
                            onOpenArtist = { destination = NavDestination.Artist(it) },
                            onOpenPlaylist = { destination = NavDestination.Playlist(it) },
                            onPlayTracks = playTracks,
                        )
                        NavDestination.Search -> SearchScreen(
                            repository = repository,
                            onPlayTracks = playTracks,
                        )
                        is NavDestination.Album -> AlbumDetailScreen(
                            albumId = dest.id,
                            repository = repository,
                            onBack = { destination = previousRoot },
                            onPlayTracks = playTracks,
                        )
                        is NavDestination.Artist -> ArtistDetailScreen(
                            artistId = dest.id,
                            repository = repository,
                            onBack = { destination = previousRoot },
                            onOpenAlbum = { destination = NavDestination.Album(it) },
                            onPlayTracks = playTracks,
                        )
                        is NavDestination.Playlist -> PlaylistDetailScreen(
                            playlistId = dest.id,
                            repository = repository,
                            onBack = { destination = previousRoot },
                            onPlayTracks = playTracks,
                        )
                    }
                }
            }
        }

        // DiscFlight-inspired spring transition (zeta = 0.58, omega = 10 rad/s) into NowPlayingSheet.
        val slideSpec = if (reduced) {
            snap<IntOffset>()
        } else {
            spring(
                dampingRatio = SonderTokens.SpringDampingRatio,
                stiffness = SonderTokens.SpringStiffness,
            )
        }
        val fadeSpec = if (reduced) snap<Float>() else spring(stiffness = SonderTokens.SpringStiffness)

        AnimatedVisibility(
            visible = nowPlayingOpen && playbackState.currentTrack != null,
            enter = slideInVertically(animationSpec = slideSpec) { it } + fadeIn(fadeSpec),
            exit = slideOutVertically(animationSpec = slideSpec) { it } + fadeOut(fadeSpec),
        ) {
            NowPlayingSheet(
                playback = playbackState,
                repository = repository,
                backend = playback,
                onDismiss = { nowPlayingOpen = false },
            )
        }
    }
}

@Composable
private fun ReconnectBanner(
    serverName: String,
    onRetry: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.reconnect_banner, serverName),
                style = MaterialTheme.typography.bodySmall,
                color = SonderTokens.Warn,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(onClick = onRetry) {
                Text(stringResource(R.string.action_retry))
            }
        }
    }
}
