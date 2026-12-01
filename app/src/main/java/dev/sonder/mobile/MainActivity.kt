package dev.sonder.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    val repository = remember(config.baseUrl, pinnedClient) {
        RemoteLibraryRepository(SonderApiClient(config.baseUrl, pinnedClient))
    }
    val playback = remember(context) { Media3PlaybackBackend(context) }
    val playbackState by playback.state.collectAsState()

    DisposableEffect(playback) {
        onDispose { playback.release() }
    }

    var destination by remember { mutableStateOf<NavDestination>(NavDestination.Home) }
    var previousRoot by remember { mutableStateOf<NavDestination>(NavDestination.Home) }

    Scaffold(
        containerColor = SonderTokens.Canvas,
        bottomBar = {
            Column(modifier = Modifier.background(SonderTokens.Canvas)) {
                MiniPlayerBar(
                    playback = playbackState,
                    artUrl = repository.artUrl(playbackState.currentTrack?.artHash),
                    onTogglePlay = { playback.togglePlayPause() },
                    onNext = { playback.next() },
                    onOpenNowPlaying = {},
                )
                NavigationBar(containerColor = SonderTokens.GlassTint) {
                    val itemColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = SonderTokens.Ink,
                        selectedTextColor = SonderTokens.Ink,
                        unselectedIconColor = SonderTokens.Ink3,
                        unselectedTextColor = SonderTokens.Ink3,
                        indicatorColor = SonderTokens.SoftActive,
                    )
                    NavigationBarItem(
                        selected = destination == NavDestination.Home,
                        onClick = {
                            destination = NavDestination.Home
                            previousRoot = NavDestination.Home
                        },
                        icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                        label = { Text("Home") },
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
                        icon = { Icon(Icons.Default.LibraryMusic, contentDescription = "Library") },
                        label = { Text("Library") },
                        colors = itemColors,
                    )
                    NavigationBarItem(
                        selected = destination == NavDestination.Search,
                        onClick = {
                            destination = NavDestination.Search
                            previousRoot = NavDestination.Search
                        },
                        icon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                        label = { Text("Search") },
                        colors = itemColors,
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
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
