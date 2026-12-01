package dev.sonder.mobile

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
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
import dev.sonder.mobile.data.DesktopConnectionReducer
import dev.sonder.mobile.data.DesktopConnectionState
import dev.sonder.mobile.data.PairingStore
import dev.sonder.mobile.data.PinnedTlsFactory
import dev.sonder.mobile.data.RemoteLibraryRepository
import dev.sonder.mobile.data.RootTab
import dev.sonder.mobile.data.SonderApiClient
import dev.sonder.mobile.data.TrackDto
import dev.sonder.mobile.data.local.ActiveLibrarySource
import dev.sonder.mobile.data.local.LibrarySourceMode
import dev.sonder.mobile.data.local.LibrarySourcePreferences
import dev.sonder.mobile.data.local.LocalLibraryDatabase
import dev.sonder.mobile.data.local.LocalLibraryRepository
import dev.sonder.mobile.data.local.LocalLibraryScanner
import dev.sonder.mobile.data.local.ScanProgressState
import dev.sonder.mobile.data.local.resolveActiveLibrarySource
import java.io.File
import dev.sonder.mobile.playback.Media3PlaybackBackend
import dev.sonder.mobile.playback.PlaybackClientHolder
import dev.sonder.mobile.ui.components.AmbientBackdrop
import dev.sonder.mobile.ui.components.DesktopUnavailableEmptyState
import dev.sonder.mobile.ui.components.NowPlayingSheet
import dev.sonder.mobile.ui.screens.AlbumDetailScreen
import dev.sonder.mobile.ui.screens.ArtistDetailScreen
import dev.sonder.mobile.ui.screens.HomeScreen
import dev.sonder.mobile.ui.screens.LibraryHubScreen
import dev.sonder.mobile.ui.screens.MiniPlayerBar
import dev.sonder.mobile.ui.screens.PairScreen
import dev.sonder.mobile.ui.screens.PlaylistDetailScreen
import dev.sonder.mobile.ui.screens.SearchScreen
import dev.sonder.mobile.ui.screens.SettingsScreen
import dev.sonder.mobile.ui.theme.SonderTheme
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.rememberReducedMotion
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            SonderMobileRoot(windowSizeClass = windowSizeClass)
        }
    }
}

private sealed interface NavDestination {
    data object Home : NavDestination
    data object Library : NavDestination
    data object Search : NavDestination
    data object Settings : NavDestination
    data object Pair : NavDestination
    data class Album(val id: Long) : NavDestination
    data class Artist(val id: Long) : NavDestination
    data class Playlist(val id: Long) : NavDestination
}

private fun RootTab.toDestination(): NavDestination = when (this) {
    RootTab.Home -> NavDestination.Home
    RootTab.Library -> NavDestination.Library
    RootTab.Search -> NavDestination.Search
    RootTab.Settings -> NavDestination.Settings
}

private fun appVersionName(context: Context): String {
    val pkgInfo = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0L),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
    }.getOrNull()
    return pkgInfo?.versionName ?: "0.1.7"
}

@OptIn(coil3.annotation.DelicateCoilApi::class)
@Composable
private fun SonderMobileRoot(windowSizeClass: WindowSizeClass) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reduced = rememberReducedMotion()
    val pairingStore = remember(context) { PairingStore(context) }
    val appVersion = remember(context) { appVersionName(context) }

    var connectionState by remember { mutableStateOf(DesktopConnectionState()) }
    LaunchedEffect(pairingStore) {
        pairingStore.configFlow.collect { loadedConfig ->
            connectionState = DesktopConnectionReducer.onConfigLoaded(connectionState, loadedConfig)
        }
    }

    // Configure Coil once against the dynamic Call.Factory so TLS pins & tokens update atomically.
    remember(context) {
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(context)
                .components {
                    add(OkHttpNetworkFetcherFactory(callFactory = { PlaybackClientHolder.dynamicCallFactory }))
                }
                .build(),
        )
        true
    }

    val activeConfig = if (connectionState.shouldExposeRemoteLibrary) connectionState.config else null
    val pinnedClient = remember(activeConfig?.fingerprint, activeConfig?.token) {
        if (activeConfig != null) {
            PinnedTlsFactory.buildPinnedClient(
                expectedSpkiSha256 = activeConfig.fingerprint,
                bearerTokenProvider = { activeConfig.token },
            ).also { PlaybackClientHolder.setClient(it) }
        } else {
            OkHttpClient().also { PlaybackClientHolder.setClient(it) }
        }
    }
    val apiClient = remember(activeConfig?.baseUrl, pinnedClient) {
        activeConfig?.let { SonderApiClient(it.baseUrl, pinnedClient) }
    }
    val remoteRepository = remember(apiClient) {
        apiClient?.let { RemoteLibraryRepository(it) }
    }

    val artCacheDir = remember(context) { File(context.cacheDir, "art") }
    val localDb = remember(context) { LocalLibraryDatabase.getInstance(context) }
    val localScanner = remember(context, localDb, artCacheDir) {
        LocalLibraryScanner(context, localDb, artCacheDir)
    }
    val localRepository = remember(localDb, artCacheDir) {
        LocalLibraryRepository(localDb, artCacheDir)
    }
    val sourcePrefs = remember(context) { LibrarySourcePreferences(context) }

    val localRoots by localDb.rootDao().observeRoots().collectAsState(initial = emptyList())
    val localTrackCount by localDb.trackDao().observeTrackCount().collectAsState(initial = 0)
    val localAlbumCount by localDb.albumDao().observeAlbumCount().collectAsState(initial = 0)
    val scanProgress by localScanner.progress.collectAsState()
    val sourceMode by sourcePrefs.sourceModeFlow.collectAsState(initial = LibrarySourceMode.Auto)

    val activeSource = resolveActiveLibrarySource(
        mode = sourceMode,
        desktopConnected = connectionState.isConnected,
        desktopPaired = connectionState.shouldExposeRemoteLibrary,
        hasLocalTracks = localTrackCount > 0,
    )
    val isLocalLibrary = activeSource == ActiveLibrarySource.Local
    val repository = when (activeSource) {
        ActiveLibrarySource.Desktop -> remoteRepository
        ActiveLibrarySource.Local -> localRepository
        ActiveLibrarySource.None -> null
    }

    val playback = remember(context) { Media3PlaybackBackend(context) }
    val playbackState by playback.state.collectAsState()

    DisposableEffect(playback) {
        onDispose { playback.release() }
    }

    SonderTheme(artColors = playbackState.currentTrack?.artColors ?: emptyList()) {
        val snackbarHostState = remember { SnackbarHostState() }
        val openFolderLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree(),
        ) { uri: Uri? ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                scope.launch {
                    localScanner.addSafRoot(uri)
                    localScanner.scanAllRoots()
                }
            }
        }
        val mediaPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val mediaPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                scope.launch { localScanner.scanMediaStore() }
            } else {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.local_scan_permission_denied),
                        duration = SnackbarDuration.Short,
                    )
                }
            }
        }
        val requestAddLocalFolder: () -> Unit = { openFolderLauncher.launch(null) }
        val requestScanMediaStore: () -> Unit = {
            if (ContextCompat.checkSelfPermission(context, mediaPermission) == PackageManager.PERMISSION_GRANTED) {
                scope.launch { localScanner.scanMediaStore() }
            } else {
                mediaPermissionLauncher.launch(mediaPermission)
            }
        }
        LaunchedEffect(playbackState.errorMessage) {
            val msg = playbackState.errorMessage
            if (!msg.isNullOrBlank()) {
                snackbarHostState.showSnackbar(
                    message = msg,
                    duration = SnackbarDuration.Short,
                )
            }
        }

        // Health probe when paired and connected/connecting for graceful PC sleep reconnect banner.
        var retryEpoch by remember { mutableIntStateOf(0) }
        LaunchedEffect(apiClient, connectionState.manualDisconnected, retryEpoch) {
            val client = apiClient ?: return@LaunchedEffect
            if (connectionState.manualDisconnected) return@LaunchedEffect
            runCatching { client.health() }
                .onSuccess { health ->
                    connectionState = DesktopConnectionReducer.onHealthProbeSuccess(connectionState, health)
                }
                .onFailure { err ->
                    connectionState = DesktopConnectionReducer.onHealthProbeFailure(connectionState, err.message)
                }
        }

        val initialRoot = remember { DesktopConnectionReducer.resolveStartupTab(connectionState).toDestination() }
        var destination by remember { mutableStateOf(initialRoot) }
        var previousRoot by remember { mutableStateOf(initialRoot) }
        var nowPlayingOpen by remember { mutableStateOf(false) }

        val isDetailDestination = destination is NavDestination.Album ||
            destination is NavDestination.Artist ||
            destination is NavDestination.Playlist

        BackHandler(enabled = !nowPlayingOpen && destination == NavDestination.Pair) {
            destination = NavDestination.Settings
            previousRoot = NavDestination.Settings
        }
        BackHandler(enabled = !nowPlayingOpen && isDetailDestination) {
            destination = previousRoot
        }
        BackHandler(enabled = nowPlayingOpen) {
            nowPlayingOpen = false
        }

        val useNavigationRail = windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact
        val isHomeSelected = destination == NavDestination.Home
        val isLibrarySelected = destination == NavDestination.Library || isDetailDestination
        val isSearchSelected = destination == NavDestination.Search
        val isSettingsSelected = destination == NavDestination.Settings || destination == NavDestination.Pair

        val selectHome = {
            destination = NavDestination.Home
            previousRoot = NavDestination.Home
        }
        val selectLibrary = {
            destination = NavDestination.Library
            previousRoot = NavDestination.Library
        }
        val selectSearch = {
            destination = NavDestination.Search
            previousRoot = NavDestination.Search
        }
        val selectSettings = {
            destination = NavDestination.Settings
            previousRoot = NavDestination.Settings
        }

        val unavailableDetailFallback = @Composable {
            DesktopUnavailableEmptyState(
                connectionState = connectionState,
                standaloneTitle = stringResource(R.string.standalone_library_title),
                standaloneDescription = stringResource(R.string.standalone_library_body),
                onOpenSettings = selectSettings,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            AmbientBackdrop(
                artColors = playbackState.currentTrack?.artColors ?: emptyList(),
                isPlaying = playbackState.isPlaying,
            )

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = {
                    SnackbarHost(hostState = snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            actionColor = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                bottomBar = {
                    if (!useNavigationRail) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            MiniPlayerBar(
                                playback = playbackState,
                                artUrl = repository?.artUrl(playbackState.currentTrack?.artHash),
                                onTogglePlay = { playback.togglePlayPause() },
                                onNext = { playback.next() },
                                onOpenNowPlaying = {
                                    if (repository != null && playbackState.currentTrack != null) {
                                        nowPlayingOpen = true
                                    }
                                },
                            )
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f),
                                tonalElevation = 0.dp,
                            ) {
                                val itemColors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                )
                                NavigationBarItem(
                                    selected = isHomeSelected,
                                    onClick = selectHome,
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
                                    selected = isLibrarySelected,
                                    onClick = selectLibrary,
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
                                    selected = isSearchSelected,
                                    onClick = selectSearch,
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
                                NavigationBarItem(
                                    selected = isSettingsSelected,
                                    onClick = selectSettings,
                                    icon = {
                                        Icon(
                                            Icons.Default.Settings,
                                            contentDescription = stringResource(R.string.nav_settings),
                                        )
                                    },
                                    label = { Text(stringResource(R.string.nav_settings)) },
                                    alwaysShowLabel = true,
                                    colors = itemColors,
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            windowInsets = WindowInsets(0),
                        ) {
                            val railColors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                            )
                            Spacer(Modifier.size(12.dp))
                            NavigationRailItem(
                                selected = isHomeSelected,
                                onClick = selectHome,
                                icon = {
                                    Icon(
                                        Icons.Default.Home,
                                        contentDescription = stringResource(R.string.nav_home),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_home)) },
                                alwaysShowLabel = true,
                                colors = railColors,
                            )
                            NavigationRailItem(
                                selected = isLibrarySelected,
                                onClick = selectLibrary,
                                icon = {
                                    Icon(
                                        Icons.Default.LibraryMusic,
                                        contentDescription = stringResource(R.string.nav_library),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_library)) },
                                alwaysShowLabel = true,
                                colors = railColors,
                            )
                            NavigationRailItem(
                                selected = isSearchSelected,
                                onClick = selectSearch,
                                icon = {
                                    Icon(
                                        Icons.Default.Search,
                                        contentDescription = stringResource(R.string.nav_search),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_search)) },
                                alwaysShowLabel = true,
                                colors = railColors,
                            )
                            NavigationRailItem(
                                selected = isSettingsSelected,
                                onClick = selectSettings,
                                icon = {
                                    Icon(
                                        Icons.Default.Settings,
                                        contentDescription = stringResource(R.string.nav_settings),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_settings)) },
                                alwaysShowLabel = true,
                                colors = railColors,
                            )
                        }
                        VerticalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.fillMaxHeight(),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        val serverName = connectionState.config?.serverName.orEmpty()
                        if (activeSource == ActiveLibrarySource.Desktop &&
                            connectionState.shouldShowReconnectBanner &&
                            destination != NavDestination.Settings &&
                            destination != NavDestination.Pair
                        ) {
                            ReconnectBanner(
                                serverName = serverName,
                                onRetry = {
                                    connectionState = DesktopConnectionReducer.onReconnectRequested(connectionState)
                                    retryEpoch++
                                },
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.TopStart,
                        ) {
                            val playTracks = { tracks: List<TrackDto>, idx: Int ->
                                val repo = repository
                                if (repo != null) {
                                    if (repo is LocalLibraryRepository) {
                                        tracks.getOrNull(idx)?.let { played ->
                                            scope.launch { repo.markTrackPlayed(played.id) }
                                        }
                                    }
                                    playback.playQueue(
                                        tracks = tracks,
                                        startIndex = idx,
                                        streamUrlOf = { repo.streamUrl(it) },
                                        artUrlOf = { repo.artUrl(it) },
                                    )
                                }
                            }

                            when (val dest = destination) {
                                NavDestination.Home -> HomeScreen(
                                    connectionState = connectionState,
                                    repository = repository,
                                    onOpenAlbum = { destination = NavDestination.Album(it) },
                                    onOpenPlaylist = { destination = NavDestination.Playlist(it) },
                                    onPlayTracks = playTracks,
                                    onOpenSettings = selectSettings,
                                    isLocalLibrary = isLocalLibrary,
                                    onAddLocalFolder = requestAddLocalFolder,
                                )
                                NavDestination.Library -> LibraryHubScreen(
                                    connectionState = connectionState,
                                    repository = repository,
                                    onOpenAlbum = { destination = NavDestination.Album(it) },
                                    onOpenArtist = { destination = NavDestination.Artist(it) },
                                    onOpenPlaylist = { destination = NavDestination.Playlist(it) },
                                    onPlayTracks = playTracks,
                                    onOpenSettings = selectSettings,
                                    onAddLocalFolder = requestAddLocalFolder,
                                )
                                NavDestination.Search -> SearchScreen(
                                    connectionState = connectionState,
                                    repository = repository,
                                    onPlayTracks = playTracks,
                                    onOpenSettings = selectSettings,
                                    onAddLocalFolder = requestAddLocalFolder,
                                )
                                NavDestination.Settings -> SettingsScreen(
                                    connectionState = connectionState,
                                    playbackState = playbackState,
                                    appVersion = appVersion,
                                    onOpenPairing = { destination = NavDestination.Pair },
                                    onConnect = {
                                        connectionState = DesktopConnectionReducer.onReconnectRequested(connectionState)
                                        retryEpoch++
                                    },
                                    onDisconnect = {
                                        playback.stop()
                                        nowPlayingOpen = false
                                        connectionState = DesktopConnectionReducer.onDisconnectRequested(connectionState)
                                    },
                                    onForgetServer = {
                                        val removedName = connectionState.config?.serverName
                                        playback.stop()
                                        nowPlayingOpen = false
                                        connectionState = DesktopConnectionReducer.onForgetServer(connectionState)
                                        scope.launch {
                                            pairingStore.clear()
                                            if (!removedName.isNullOrBlank()) {
                                                snackbarHostState.showSnackbar(
                                                    message = context.getString(R.string.forgotten_snackbar, removedName),
                                                    duration = SnackbarDuration.Short,
                                                )
                                            }
                                        }
                                    },
                                    localRoots = localRoots,
                                    localAlbumCount = localAlbumCount,
                                    localTrackCount = localTrackCount,
                                    scanProgress = scanProgress,
                                    sourceMode = sourceMode,
                                    onSourceModeChange = { mode ->
                                        scope.launch { sourcePrefs.setSourceMode(mode) }
                                    },
                                    onAddLocalFolder = requestAddLocalFolder,
                                    onScanMediaStore = requestScanMediaStore,
                                    onRescanLocal = {
                                        scope.launch { localScanner.scanAllRoots() }
                                    },
                                    onRemoveLocalRoot = { rootId ->
                                        scope.launch { localScanner.removeRoot(rootId) }
                                    },
                                    onSelectAudioOutput = { playback.selectAudioOutput(it) },
                                )
                                NavDestination.Pair -> PairScreen(
                                    onPaired = { newConfig ->
                                        connectionState = DesktopConnectionReducer.onPairingSucceeded(
                                            connectionState,
                                            newConfig,
                                        )
                                        destination = NavDestination.Settings
                                        previousRoot = NavDestination.Settings
                                        scope.launch { pairingStore.save(newConfig) }
                                    },
                                    onBack = {
                                        destination = NavDestination.Settings
                                        previousRoot = NavDestination.Settings
                                    },
                                    isRepair = connectionState.isPaired,
                                    initialHost = connectionState.config?.host.orEmpty(),
                                    initialPort = connectionState.config?.port,
                                )
                                is NavDestination.Album -> {
                                    val repo = repository
                                    if (repo != null) {
                                        AlbumDetailScreen(
                                            albumId = dest.id,
                                            repository = repo,
                                            onBack = { destination = previousRoot },
                                            onPlayTracks = playTracks,
                                        )
                                    } else {
                                        unavailableDetailFallback()
                                    }
                                }
                                is NavDestination.Artist -> {
                                    val repo = repository
                                    if (repo != null) {
                                        ArtistDetailScreen(
                                            artistId = dest.id,
                                            repository = repo,
                                            onBack = { destination = previousRoot },
                                            onOpenAlbum = { destination = NavDestination.Album(it) },
                                            onPlayTracks = playTracks,
                                        )
                                    } else {
                                        unavailableDetailFallback()
                                    }
                                }
                                is NavDestination.Playlist -> {
                                    val repo = repository
                                    if (repo != null) {
                                        PlaylistDetailScreen(
                                            playlistId = dest.id,
                                            repository = repo,
                                            onBack = { destination = previousRoot },
                                            onPlayTracks = playTracks,
                                        )
                                    } else {
                                        unavailableDetailFallback()
                                    }
                                }
                            }
                        }

                        if (useNavigationRail && playbackState.currentTrack != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                MiniPlayerBar(
                                    playback = playbackState,
                                    artUrl = repository?.artUrl(playbackState.currentTrack?.artHash),
                                    onTogglePlay = { playback.togglePlayPause() },
                                    onNext = { playback.next() },
                                    onOpenNowPlaying = {
                                        if (repository != null) nowPlayingOpen = true
                                    },
                                    modifier = Modifier.widthIn(max = 680.dp),
                                )
                            }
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

            val activeRepo = repository
            if (activeRepo != null) {
                AnimatedVisibility(
                    visible = nowPlayingOpen && playbackState.currentTrack != null,
                    enter = slideInVertically(animationSpec = slideSpec) { it } + fadeIn(fadeSpec),
                    exit = slideOutVertically(animationSpec = slideSpec) { it } + fadeOut(fadeSpec),
                ) {
                    NowPlayingSheet(
                        playback = playbackState,
                        repository = activeRepo,
                        backend = playback,
                        onDismiss = { nowPlayingOpen = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReconnectBanner(
    serverName: String,
    onRetry: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.reconnect_banner, serverName),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(
                onClick = onRetry,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Text(stringResource(R.string.action_retry))
            }
        }
    }
}
