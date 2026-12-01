package dev.sonder.mobile.data

/**
 * Top-level destinations in the adaptive app shell.
 * Startup always lands on [Home] without forcing a pairing gate.
 */
enum class RootTab {
    Home,
    Library,
    Search,
    Settings,
}

enum class DesktopReachability {
    Idle,
    Checking,
    Connected,
    Disconnected,
}

/**
 * Immutable connection state for the optional Sonder Desktop server managed inside Settings.
 */
data class DesktopConnectionState(
    val config: PairedServerConfig? = null,
    val configLoaded: Boolean = false,
    val manualDisconnected: Boolean = false,
    val reachability: DesktopReachability = DesktopReachability.Idle,
    val health: HealthDto? = null,
    val lastError: String? = null,
) {
    val isPaired: Boolean get() = config != null
    val isConnected: Boolean get() = config != null && !manualDisconnected && reachability == DesktopReachability.Connected
    val isDisconnected: Boolean get() = config != null && (manualDisconnected || reachability == DesktopReachability.Disconnected)
    val isChecking: Boolean get() = config != null && !manualDisconnected && reachability == DesktopReachability.Checking
    val shouldExposeRemoteLibrary: Boolean get() = config != null && !manualDisconnected
    val shouldShowReconnectBanner: Boolean get() = config != null && !manualDisconnected && reachability == DesktopReachability.Disconnected
}

/**
 * Pure state transitions for standalone startup and Settings-driven Desktop pairing/disconnection.
 */
object DesktopConnectionReducer {

    fun resolveStartupTab(@Suppress("UNUSED_PARAMETER") state: DesktopConnectionState): RootTab =
        RootTab.Home

    fun onConfigLoaded(
        current: DesktopConnectionState,
        config: PairedServerConfig?,
    ): DesktopConnectionState {
        if (config == null) {
            return DesktopConnectionState(config = null, configLoaded = true)
        }
        if (config == current.config) {
            return current.copy(configLoaded = true)
        }
        return DesktopConnectionState(
            config = config,
            configLoaded = true,
            manualDisconnected = false,
            reachability = DesktopReachability.Checking,
        )
    }

    fun onPairingSucceeded(
        @Suppress("UNUSED_PARAMETER") current: DesktopConnectionState,
        config: PairedServerConfig,
    ): DesktopConnectionState = DesktopConnectionState(
        config = config,
        configLoaded = true,
        manualDisconnected = false,
        reachability = DesktopReachability.Checking,
    )

    fun onDisconnectRequested(current: DesktopConnectionState): DesktopConnectionState {
        if (current.config == null) return current
        return current.copy(
            manualDisconnected = true,
            reachability = DesktopReachability.Disconnected,
            health = null,
            lastError = null,
        )
    }

    fun onReconnectRequested(current: DesktopConnectionState): DesktopConnectionState {
        if (current.config == null) return current
        return current.copy(
            manualDisconnected = false,
            reachability = DesktopReachability.Checking,
            lastError = null,
        )
    }

    fun onHealthProbeSuccess(
        current: DesktopConnectionState,
        health: HealthDto,
    ): DesktopConnectionState {
        if (current.config == null || current.manualDisconnected) return current
        return current.copy(
            reachability = DesktopReachability.Connected,
            health = health,
            lastError = null,
        )
    }

    fun onHealthProbeFailure(
        current: DesktopConnectionState,
        errorMessage: String?,
    ): DesktopConnectionState {
        if (current.config == null || current.manualDisconnected) return current
        return current.copy(
            reachability = DesktopReachability.Disconnected,
            health = null,
            lastError = errorMessage,
        )
    }

    fun onForgetServer(current: DesktopConnectionState): DesktopConnectionState =
        DesktopConnectionState(
            config = null,
            configLoaded = current.configLoaded,
            manualDisconnected = false,
            reachability = DesktopReachability.Idle,
            health = null,
            lastError = null,
        )

    fun formatFingerprintPreview(fingerprint: String): String {
        val trimmed = fingerprint.trim().lowercase()
        return if (trimmed.length >= 16) {
            "${trimmed.take(8)}…${trimmed.takeLast(8)}"
        } else {
            trimmed
        }
    }
}
