package dev.sonder.mobile

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.sonder.mobile.data.AppLanguage
import dev.sonder.mobile.data.AppPreferences
import dev.sonder.mobile.data.AppPreferencesStore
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
import dev.sonder.mobile.data.local.PlayHistoryTracker
import dev.sonder.mobile.data.local.ScanProgressState
import dev.sonder.mobile.data.local.resolveActiveLibrarySource
import java.io.File
import dev.sonder.mobile.playback.DspPreferencesStore
import dev.sonder.mobile.playback.DspSettings
import dev.sonder.mobile.playback.HybridPlaybackBackend
import dev.sonder.mobile.playback.PlaybackClientHolder
import dev.sonder.mobile.playback.PlaybackState
import dev.sonder.mobile.ui.components.AmbientBackdrop
import dev.sonder.mobile.ui.components.DesktopUnavailableEmptyState
import dev.sonder.mobile.ui.components.LocalSonderBottomContentPadding
import dev.sonder.mobile.ui.components.NowPlayingSheet
import dev.sonder.mobile.ui.components.computeBottomContentPadding
import dev.sonder.mobile.ui.screens.AlbumDetailScreen
import dev.sonder.mobile.ui.screens.ArtistDetailScreen
import dev.sonder.mobile.ui.screens.HistoryStatsScreen
import dev.sonder.mobile.ui.screens.HomeScreen
import dev.sonder.mobile.ui.screens.LibraryHubScreen
import dev.sonder.mobile.ui.screens.MiniPlayerBar
import dev.sonder.mobile.ui.screens.PairScreen
import dev.sonder.mobile.ui.screens.PlaylistDetailScreen
import dev.sonder.mobile.ui.screens.SearchScreen
import dev.sonder.mobile.ui.screens.SettingsScreen
import dev.sonder.mobile.ui.theme.LocalIsRootOverlayVisible
import dev.sonder.mobile.ui.theme.LocalNavAnimatedVisibilityScope
import dev.sonder.mobile.ui.theme.LocalSharedTransitionScope
import dev.sonder.mobile.ui.theme.SonderMotion
import dev.sonder.mobile.ui.theme.SonderTheme
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.rememberReducedMotion
import dev.sonder.mobile.ui.theme.tabSlideDirection
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppPreferencesStore.wrapContextWithLocale(newBase))
    }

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
    data object HistoryStats : NavDestination
    data class Album(val id: Long, val sharedArtKey: String? = null) : NavDestination
    data class Artist(val id: Long) : NavDestination
    data class Playlist(val id: Long) : NavDestination
}

private fun NavDestination.isRootTab(): Boolean = when (this) {
    NavDestination.Home,
    NavDestination.Library,
    NavDestination.Search,
    NavDestination.Settings,
    -> true
    else -> false
}

private fun NavDestination.rootTabOrdinal(): Int? = when (this) {
    NavDestination.Home -> 0
    NavDestination.Library -> 1
    NavDestination.Search -> 2
    NavDestination.Settings -> 3
    else -> null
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
    return pkgInfo?.versionName ?: BuildConfig.VERSION_NAME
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
    val dspPrefs = remember(context) { DspPreferencesStore(context) }
    val appPrefsStore = remember(context) { AppPreferencesStore(context) }

    val localRoots by localDb.rootDao().observeRoots().collectAsState(initial = emptyList())
    val localTrackCount by localDb.trackDao().observeTrackCount().collectAsState(initial = 0)
    val localAlbumCount by localDb.albumDao().observeAlbumCount().collectAsState(initial = 0)
    val scanProgress by localScanner.progress.collectAsState()
    val sourceMode by sourcePrefs.sourceModeFlow.collectAsState(initial = LibrarySourceMode.Auto)
    val usbDirectEnabled by sourcePrefs.usbDirectEnabledFlow.collectAsState(initial = false)
    val dspSettings by dspPrefs.settingsFlow.collectAsState(initial = DspSettings())
    val appPreferences by appPrefsStore.preferencesFlow.collectAsState(initial = AppPreferences())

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

    val playback = remember(context) { HybridPlaybackBackend(context) }
    val playbackState by playback.state.collectAsState()

    val historyTracker = remember(localRepository) {
        PlayHistoryTracker(
            onRecordPlay = { track ->
                scope.launch {
                    runCatching { localRepository.recordPlayHistory(track) }
                }
            },
        )
    }

    LaunchedEffect(playbackState.currentTrack?.id, playbackState.isPlaying) {
        while (isActive) {
            historyTracker.onPlaybackUpdate(
                track = playbackState.currentTrack,
                isPlaying = playbackState.isPlaying,
                nowMs = SystemClock.elapsedRealtime(),
            )
            if (!playbackState.isPlaying) break
            delay(1_000L)
        }
    }

    LaunchedEffect(usbDirectEnabled) {
        playback.setUsbDirectEnabled(usbDirectEnabled)
    }

    LaunchedEffect(dspSettings) {
        playback.setDspSettings(dspSettings)
    }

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
            destination is NavDestination.Playlist ||
            destination == NavDestination.HistoryStats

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

        @OptIn(ExperimentalSharedTransitionApi::class)
        SharedTransitionLayout {
            CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
            if (appPreferences.fogBackdropEnabled) {
                AmbientBackdrop(
                    artColors = playbackState.currentTrack?.artColors ?: emptyList(),
                    isPlaying = playbackState.isPlaying,
                )
            } else {
                Box(modifier = Modifier.fillMaxSize().background(SonderTokens.Canvas))
            }

            val showCompactFloatingChrome = !useNavigationRail && destination != NavDestination.Pair
            val hasMiniPlayer = playbackState.currentTrack != null
            val bottomContentPadding = computeBottomContentPadding(
                useNavigationRail = useNavigationRail,
                showFloatingToolbar = showCompactFloatingChrome,
                hasMiniPlayer = hasMiniPlayer,
            )

            CompositionLocalProvider(LocalSonderBottomContentPadding provides bottomContentPadding) {
                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = {
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = if (showCompactFloatingChrome) {
                                Modifier.padding(bottom = if (hasMiniPlayer) 168.dp else 92.dp)
                            } else {
                                Modifier
                            },
                        ) { data ->
                            Snackbar(
                                snackbarData = data,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                actionColor = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                ) { innerPadding ->
                    Box(modifier = Modifier.fillMaxSize()) {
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

                            val activeRootTab = destination.takeIf { it.isRootTab() }
                            val detailDestination = destination.takeUnless { it.isRootTab() }
                            CompositionLocalProvider(LocalIsRootOverlayVisible provides (detailDestination == null)) {
                                RetainedRootTabs(
                                    activeRoot = activeRootTab,
                                    reducedMotion = reduced,
                                ) { rootTab ->
                                    when (rootTab) {
                                        NavDestination.Home -> HomeScreen(
                                            connectionState = connectionState,
                                            repository = repository,
                                            onOpenAlbum = { destination = NavDestination.Album(it) },
                                            onOpenAlbumWithKey = { id, key ->
                                                destination = NavDestination.Album(id, key)
                                            },
                                            onOpenPlaylist = { destination = NavDestination.Playlist(it) },
                                            onPlayTracks = playTracks,
                                            onOpenSettings = selectSettings,
                                            isLocalLibrary = isLocalLibrary,
                                            onAddLocalFolder = requestAddLocalFolder,
                                            onOpenHistoryStats = { destination = NavDestination.HistoryStats },
                                        )
                                        NavDestination.Library -> LibraryHubScreen(
                                            connectionState = connectionState,
                                            repository = repository,
                                            onOpenAlbum = { destination = NavDestination.Album(it) },
                                            onOpenAlbumWithKey = { id, key ->
                                                destination = NavDestination.Album(id, key)
                                            },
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
                                        usbDirectEnabled = usbDirectEnabled,
                                        onToggleUsbDirect = { enabled ->
                                            scope.launch { sourcePrefs.setUsbDirectEnabled(enabled) }
                                            playback.setUsbDirectEnabled(enabled)
                                        },
                                        onRequestUsbPermission = { playback.requestUsbDirectPermission() },
                                        dspSettings = dspSettings,
                                        onUpdateDspSettings = { updated ->
                                            scope.launch { dspPrefs.save(updated) }
                                            playback.setDspSettings(updated)
                                        },
                                        appPreferences = appPreferences,
                                        onNowPlayingStyleChange = { style ->
                                            scope.launch { appPrefsStore.setNowPlayingStyle(style) }
                                        },
                                        onFogBackdropToggle = { enabled ->
                                            scope.launch { appPrefsStore.setFogBackdropEnabled(enabled) }
                                        },
                                        onLanguageChange = { lang ->
                                            scope.launch {
                                                appPrefsStore.setLanguage(lang)
                                                (context as? Activity)?.recreate()
                                            }
                                        },
                                        onOpenHistoryStats = { destination = NavDestination.HistoryStats },
                                    )
                                    else -> Unit
                                    }
                                }
                            }

                            AnimatedContent(
                                targetState = detailDestination,
                                modifier = Modifier.fillMaxSize(),
                                transitionSpec = {
                                    if (reduced) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        val morphSpring = spring<Float>(
                                            dampingRatio = SonderMotion.MorphSpatialDamping,
                                            stiffness = SonderMotion.MorphSpatialStiffness,
                                        )
                                        (fadeIn(morphSpring) + scaleIn(
                                            initialScale = 0.94f,
                                            animationSpec = morphSpring,
                                        )) togetherWith (fadeOut(morphSpring) + scaleOut(
                                            targetScale = 0.96f,
                                            animationSpec = morphSpring,
                                        ))
                                    } using SizeTransform(clip = false)
                                },
                                label = "detailDestinationTransition",
                            ) { dest ->
                                CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                                    when (dest) {
                                    null -> Unit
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
                                                sharedArtKey = dest.sharedArtKey,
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
                                    NavDestination.HistoryStats -> HistoryStatsScreen(
                                        localRepository = localRepository,
                                        onBack = { destination = previousRoot },
                                        onPlayTrack = { track ->
                                            scope.launch { localRepository.markTrackPlayed(track.id) }
                                            playback.playQueue(
                                                tracks = listOf(track),
                                                startIndex = 0,
                                                streamUrlOf = { localRepository.streamUrl(it) },
                                                artUrlOf = { localRepository.artUrl(it) },
                                            )
                                        },
                                    )
                                    else -> Unit
                                    }
                                }
                            }
                        }

                        if (useNavigationRail) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = !nowPlayingOpen && playbackState.currentTrack != null,
                                    enter = if (reduced) EnterTransition.None else fadeIn(
                                        spring(stiffness = SonderMotion.MorphSpatialStiffness),
                                    ),
                                    exit = if (reduced) ExitTransition.None else fadeOut(
                                        spring(stiffness = SonderMotion.MorphSpatialStiffness),
                                    ),
                                ) {
                                    CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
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
                }

                if (showCompactFloatingChrome) {
                    CompactFloatingBottomChrome(
                        isHomeSelected = isHomeSelected,
                        isLibrarySelected = isLibrarySelected,
                        isSearchSelected = isSearchSelected,
                        isSettingsSelected = isSettingsSelected,
                        onSelectHome = selectHome,
                        onSelectLibrary = selectLibrary,
                        onSelectSearch = selectSearch,
                        onSelectSettings = selectSettings,
                        playbackState = playbackState,
                        miniPlayerVisible = !nowPlayingOpen && playbackState.currentTrack != null,
                        artUrl = repository?.artUrl(playbackState.currentTrack?.artHash),
                        onTogglePlay = { playback.togglePlayPause() },
                        onNext = { playback.next() },
                        onOpenNowPlaying = {
                            if (repository != null && playbackState.currentTrack != null) {
                                nowPlayingOpen = true
                            }
                        },
                        reducedMotion = reduced,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding(),
                    )
                }
            }
        }
    }

            val slideSpec = if (reduced) {
                snap<IntOffset>()
            } else {
                spring(
                    dampingRatio = SonderMotion.MorphSpatialDamping,
                    stiffness = SonderMotion.MorphSpatialStiffness,
                )
            }
            val fadeSpec = if (reduced) snap<Float>() else spring(stiffness = SonderMotion.MorphSpatialStiffness)

            val activeRepo = repository
            if (activeRepo != null) {
                AnimatedVisibility(
                    visible = nowPlayingOpen && playbackState.currentTrack != null,
                    enter = slideInVertically(animationSpec = slideSpec) { it / 6 } + fadeIn(fadeSpec),
                    exit = slideOutVertically(animationSpec = slideSpec) { it / 6 } + fadeOut(fadeSpec),
                ) {
                    CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                        NowPlayingSheet(
                        playback = playbackState,
                        repository = activeRepo,
                        backend = playback,
                        onDismiss = { nowPlayingOpen = false },
                        onUpdateDspSettings = { updated ->
                            scope.launch { dspPrefs.save(updated) }
                            playback.setDspSettings(updated)
                        },
                        nowPlayingStyle = appPreferences.nowPlayingStyle,
                        onNowPlayingStyleChange = { style ->
                            scope.launch { appPrefsStore.setNowPlayingStyle(style) }
                        },
                        fogBackdropEnabled = appPreferences.fogBackdropEnabled,
                        onToggleFavorite = if (activeRepo is LocalLibraryRepository) {
                            { track ->
                                scope.launch {
                                    val next = activeRepo.toggleFavorite(track.id)
                                    playback.updateTrackFavorite(track.id, next)
                                }
                            }
                        } else {
                            null
                        },
                        onSaveQueueAsPlaylist = if (activeRepo is LocalLibraryRepository) {
                            { playlistName ->
                                val ids = playbackState.queue.map { it.id }
                                scope.launch {
                                    activeRepo.createPlaylist(playlistName, ids)
                                    snackbarHostState.showSnackbar(
                                        message = context.getString(R.string.playlist_saved_snackbar, playlistName),
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            }
                        } else {
                            null
                        },
                    )
                    }
                }
            }
        }
    }
            }
        }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CompactFloatingBottomChrome(
    isHomeSelected: Boolean,
    isLibrarySelected: Boolean,
    isSearchSelected: Boolean,
    isSettingsSelected: Boolean,
    onSelectHome: () -> Unit,
    onSelectLibrary: () -> Unit,
    onSelectSearch: () -> Unit,
    onSelectSettings: () -> Unit,
    playbackState: PlaybackState,
    miniPlayerVisible: Boolean,
    artUrl: String?,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = FloatingToolbarDefaults.ScreenOffset),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AnimatedVisibility(
            visible = miniPlayerVisible,
            enter = if (reducedMotion) EnterTransition.None else fadeIn(
                spring(stiffness = SonderMotion.MorphSpatialStiffness),
            ),
            exit = if (reducedMotion) ExitTransition.None else fadeOut(
                spring(stiffness = SonderMotion.MorphSpatialStiffness),
            ),
        ) {
            CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                MiniPlayerBar(
                    playback = playbackState,
                    artUrl = artUrl,
                    onTogglePlay = onTogglePlay,
                    onNext = onNext,
                    onOpenNowPlaying = onOpenNowPlaying,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .widthIn(max = 480.dp),
                )
            }
        }

        SonderFloatingNavToolbar(
            isHomeSelected = isHomeSelected,
            isLibrarySelected = isLibrarySelected,
            isSearchSelected = isSearchSelected,
            isSettingsSelected = isSettingsSelected,
            onSelectHome = onSelectHome,
            onSelectLibrary = onSelectLibrary,
            onSelectSearch = onSelectSearch,
            onSelectSettings = onSelectSettings,
            reducedMotion = reducedMotion,
        )
    }
}

private data class FloatingNavItem(
    val labelRes: Int,
    val icon: ImageVector,
    val selected: Boolean,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SonderFloatingNavToolbar(
    isHomeSelected: Boolean,
    isLibrarySelected: Boolean,
    isSearchSelected: Boolean,
    isSettingsSelected: Boolean,
    onSelectHome: () -> Unit,
    onSelectLibrary: () -> Unit,
    onSelectSearch: () -> Unit,
    onSelectSettings: () -> Unit,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val items = listOf(
        FloatingNavItem(R.string.nav_home, Icons.Default.Home, isHomeSelected, onSelectHome),
        FloatingNavItem(R.string.nav_library, Icons.Default.LibraryMusic, isLibrarySelected, onSelectLibrary),
        FloatingNavItem(R.string.nav_search, Icons.Default.Search, isSearchSelected, onSelectSearch),
        FloatingNavItem(R.string.nav_settings, Icons.Default.Settings, isSettingsSelected, onSelectSettings),
    )

    val spatialSizeSpec = remember(reducedMotion) {
        if (reducedMotion) {
            snap<IntSize>()
        } else {
            spring(
                dampingRatio = SonderMotion.NavPillSpatialDamping,
                stiffness = SonderMotion.NavPillSpatialStiffness,
            )
        }
    }
    val spatialDpSpec = remember(reducedMotion) {
        if (reducedMotion) {
            snap<Dp>()
        } else {
            spring<Dp>(
                dampingRatio = SonderMotion.NavPillSpatialDamping,
                stiffness = SonderMotion.NavPillSpatialStiffness,
            )
        }
    }
    val effectsAlphaSpec = remember(reducedMotion) {
        if (reducedMotion) {
            snap<Float>()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = SonderMotion.NavPillColorStiffness,
            )
        }
    }
    val effectsColorSpec = remember(reducedMotion) {
        if (reducedMotion) {
            snap<Color>()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = SonderMotion.NavPillColorStiffness,
            )
        }
    }

    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier.padding(horizontal = 16.dp),
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
            toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
            toolbarContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        shape = FloatingToolbarDefaults.ContainerShape,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
    ) {
        items.forEach { item ->
            val label = stringResource(item.labelRes)
            val containerColor by animateColorAsState(
                targetValue = if (item.selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    Color.Transparent
                },
                animationSpec = effectsColorSpec,
                label = "navPillContainerColor",
            )
            val contentColor by animateColorAsState(
                targetValue = if (item.selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = effectsColorSpec,
                label = "navPillContentColor",
            )
            val horizontalPadding by animateDpAsState(
                targetValue = if (item.selected) 16.dp else 12.dp,
                animationSpec = spatialDpSpec,
                label = "navPillHorizontalPadding",
            )

            Surface(
                selected = item.selected,
                onClick = item.onClick,
                shape = CircleShape,
                color = containerColor,
                contentColor = contentColor,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics {
                        contentDescription = label
                        role = Role.Tab
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                    AnimatedVisibility(
                        visible = item.selected,
                        enter = fadeIn(effectsAlphaSpec) + expandHorizontally(
                            animationSpec = spatialSizeSpec,
                            expandFrom = Alignment.Start,
                        ),
                        exit = fadeOut(effectsAlphaSpec) + shrinkHorizontally(
                            animationSpec = spatialSizeSpec,
                            shrinkTowards = Alignment.Start,
                        ),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Keeps visited root tabs alive in composition (preserving scroll position & loaded DTOs)
 * while only measuring, placing, and GPU-animating the active and outgoing tabs.
 */
@Composable
private fun RetainedRootTabs(
    activeRoot: NavDestination?,
    reducedMotion: Boolean,
    contentFor: @Composable (NavDestination) -> Unit,
) {
    val visited = remember { mutableStateListOf<NavDestination>() }
    if (activeRoot != null && activeRoot !in visited) {
        visited.add(activeRoot)
    }

    var previousRoot by remember { mutableStateOf<NavDestination?>(null) }
    var currentRoot by remember { mutableStateOf(activeRoot) }
    var isAnimating by remember { mutableStateOf(false) }
    val progress = remember { Animatable(1f) }
    var slideDirection by remember { mutableIntStateOf(0) }

    LaunchedEffect(activeRoot, reducedMotion) {
        if (activeRoot != currentRoot) {
            val prev = currentRoot
            previousRoot = prev
            slideDirection = tabSlideDirection(
                fromOrdinal = prev?.rootTabOrdinal(),
                toOrdinal = activeRoot?.rootTabOrdinal(),
            )
            currentRoot = activeRoot
            if (reducedMotion || activeRoot == null || prev == null) {
                isAnimating = false
                progress.snapTo(1f)
                previousRoot = null
            } else {
                isAnimating = true
                progress.snapTo(0f)
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = SonderMotion.TabSpatialDamping,
                        stiffness = SonderMotion.TabSpatialStiffness,
                    ),
                )
                isAnimating = false
                previousRoot = null
            }
        }
    }

    val slideDistancePx = with(LocalDensity.current) { SonderMotion.TabSlideDistanceDp.dp.toPx() }

    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            visited.forEach { tab ->
                key(tab) {
                    val isCurrent = tab == currentRoot
                    val isOutgoing = tab == previousRoot
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .layoutId(tab)
                            .graphicsLayer {
                                val p = progress.value
                                if (isCurrent) {
                                    alpha = if (previousRoot == null || reducedMotion) 1f else (p * 1.35f).coerceIn(0f, 1f)
                                    translationX = if (slideDirection != 0 && !reducedMotion) {
                                        slideDirection * slideDistancePx * (1f - p)
                                    } else {
                                        0f
                                    }
                                } else if (isOutgoing) {
                                    alpha = (1f - p * 1.6f).coerceIn(0f, 1f)
                                    translationX = if (slideDirection != 0 && !reducedMotion) {
                                        -slideDirection * slideDistancePx * p
                                    } else {
                                        0f
                                    }
                                } else {
                                    alpha = 0f
                                    translationX = 0f
                                }
                            },
                    ) {
                        contentFor(tab)
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val activeMeasurables = measurables.filter { m ->
            val id = m.layoutId
            id == currentRoot || (isAnimating && id == previousRoot)
        }
        val placeables = activeMeasurables.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEach { it.placeRelative(0, 0) }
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
