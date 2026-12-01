package dev.sonder.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopConnectionStateTest {
    private val sampleConfig = PairedServerConfig(
        host = "192.168.1.42",
        port = 48210,
        fingerprint = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
        serverName = "Studio Desktop",
        deviceId = "pixel-9",
        token = "secret-bearer-token",
    )

    private val sampleHealth = HealthDto(
        serverName = "Studio Desktop",
        version = "0.9.4",
        apiVersion = 1,
        dsdSupported = true,
    )

    @Test
    fun unpairedStartupOpensDirectlyOnHomeInStandaloneState() {
        val initial = DesktopConnectionState()
        assertFalse(initial.configLoaded)
        assertEquals(RootTab.Home, DesktopConnectionReducer.resolveStartupTab(initial))

        val loaded = DesktopConnectionReducer.onConfigLoaded(initial, null)
        assertEquals(RootTab.Home, DesktopConnectionReducer.resolveStartupTab(loaded))
        assertTrue(loaded.configLoaded)
        assertFalse(loaded.isPaired)
        assertFalse(loaded.isConnected)
        assertFalse(loaded.isDisconnected)
        assertFalse(loaded.shouldExposeRemoteLibrary)
        assertFalse(loaded.shouldShowReconnectBanner)
        assertNull(loaded.config)
    }

    @Test
    fun pairingAndHealthProbeTransitionsReflectConnectedAndUnreachableStates() {
        val standalone = DesktopConnectionReducer.onConfigLoaded(DesktopConnectionState(), null)
        val paired = DesktopConnectionReducer.onPairingSucceeded(standalone, sampleConfig)

        assertTrue(paired.configLoaded)
        assertTrue(paired.isPaired)
        assertTrue(paired.isChecking)
        assertTrue(paired.shouldExposeRemoteLibrary)
        assertFalse(paired.shouldShowReconnectBanner)
        assertEquals(RootTab.Home, DesktopConnectionReducer.resolveStartupTab(paired))

        val connected = DesktopConnectionReducer.onHealthProbeSuccess(paired, sampleHealth)
        assertTrue(connected.isConnected)
        assertFalse(connected.isDisconnected)
        assertFalse(connected.shouldShowReconnectBanner)
        assertEquals(sampleHealth, connected.health)
        assertNull(connected.lastError)

        val unreachable = DesktopConnectionReducer.onHealthProbeFailure(connected, "timeout")
        assertFalse(unreachable.isConnected)
        assertTrue(unreachable.isDisconnected)
        assertTrue(unreachable.shouldExposeRemoteLibrary)
        assertTrue(unreachable.shouldShowReconnectBanner)
        assertNull(unreachable.health)
        assertEquals("timeout", unreachable.lastError)
    }

    @Test
    fun disconnectPreservesPairingForReconnectAndSuppressesReconnectBanner() {
        val paired = DesktopConnectionReducer.onConfigLoaded(DesktopConnectionState(), sampleConfig)
        val connected = DesktopConnectionReducer.onHealthProbeSuccess(paired, sampleHealth)

        val disconnected = DesktopConnectionReducer.onDisconnectRequested(connected)
        assertTrue(disconnected.isPaired)
        assertTrue(disconnected.manualDisconnected)
        assertTrue(disconnected.isDisconnected)
        assertFalse(disconnected.isConnected)
        assertFalse(disconnected.shouldExposeRemoteLibrary)
        assertFalse(disconnected.shouldShowReconnectBanner)
        assertNull(disconnected.health)

        // Late probe responses or DataStore re-emissions must not override manual disconnect.
        assertEquals(
            disconnected,
            DesktopConnectionReducer.onHealthProbeSuccess(disconnected, sampleHealth),
        )
        assertEquals(
            disconnected,
            DesktopConnectionReducer.onConfigLoaded(disconnected, sampleConfig),
        )

        val reconnecting = DesktopConnectionReducer.onReconnectRequested(disconnected)
        assertFalse(reconnecting.manualDisconnected)
        assertTrue(reconnecting.isChecking)
        assertTrue(reconnecting.shouldExposeRemoteLibrary)
    }

    @Test
    fun forgetServerClearsCredentialsAndReturnsToStandalone() {
        val connected = DesktopConnectionReducer.onHealthProbeSuccess(
            DesktopConnectionReducer.onConfigLoaded(DesktopConnectionState(), sampleConfig),
            sampleHealth,
        )

        val forgotten = DesktopConnectionReducer.onForgetServer(connected)
        assertTrue(forgotten.configLoaded)
        assertFalse(forgotten.isPaired)
        assertFalse(forgotten.isConnected)
        assertFalse(forgotten.isDisconnected)
        assertFalse(forgotten.manualDisconnected)
        assertFalse(forgotten.shouldExposeRemoteLibrary)
        assertFalse(forgotten.shouldShowReconnectBanner)
        assertEquals(DesktopReachability.Idle, forgotten.reachability)
        assertNull(forgotten.config)
        assertNull(forgotten.health)

        // Disconnect/reconnect on unpaired state are safe no-ops.
        assertEquals(forgotten, DesktopConnectionReducer.onDisconnectRequested(forgotten))
        assertEquals(forgotten, DesktopConnectionReducer.onReconnectRequested(forgotten))
    }

    @Test
    fun formatsTlsFingerprintPreview() {
        assertEquals(
            "01234567…89abcdef",
            DesktopConnectionReducer.formatFingerprintPreview("  0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF "),
        )
        assertEquals("short", DesktopConnectionReducer.formatFingerprintPreview("SHORT"))
    }
}
