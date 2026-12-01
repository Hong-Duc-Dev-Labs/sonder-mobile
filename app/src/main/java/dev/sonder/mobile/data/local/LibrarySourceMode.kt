package dev.sonder.mobile.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class LibrarySourceMode {
    Auto,
    Local,
    Desktop,
}

enum class ActiveLibrarySource {
    Local,
    Desktop,
    None,
}

fun resolveActiveLibrarySource(
    mode: LibrarySourceMode,
    desktopConnected: Boolean,
    desktopPaired: Boolean,
    hasLocalTracks: Boolean,
): ActiveLibrarySource = when (mode) {
    LibrarySourceMode.Local -> if (hasLocalTracks) ActiveLibrarySource.Local else ActiveLibrarySource.None
    LibrarySourceMode.Desktop -> if (desktopPaired) ActiveLibrarySource.Desktop else ActiveLibrarySource.None
    LibrarySourceMode.Auto -> when {
        desktopConnected -> ActiveLibrarySource.Desktop
        hasLocalTracks -> ActiveLibrarySource.Local
        desktopPaired -> ActiveLibrarySource.Desktop
        else -> ActiveLibrarySource.None
    }
}

private val Context.localLibraryPrefsDataStore by preferencesDataStore(name = "sonder_local_prefs")

class LibrarySourcePreferences(private val context: Context) {
    private val keySourceMode = stringPreferencesKey("library_source_mode")
    private val keyUsbDirectEnabled = booleanPreferencesKey("usb_direct_enabled")

    val sourceModeFlow: Flow<LibrarySourceMode> = context.localLibraryPrefsDataStore.data.map { prefs ->
        val raw = prefs[keySourceMode]
        LibrarySourceMode.entries.firstOrNull { it.name == raw } ?: LibrarySourceMode.Auto
    }

    val usbDirectEnabledFlow: Flow<Boolean> = context.localLibraryPrefsDataStore.data.map { prefs ->
        prefs[keyUsbDirectEnabled] ?: false
    }

    suspend fun setSourceMode(mode: LibrarySourceMode) {
        context.localLibraryPrefsDataStore.edit { prefs ->
            prefs[keySourceMode] = mode.name
        }
    }

    suspend fun setUsbDirectEnabled(enabled: Boolean) {
        context.localLibraryPrefsDataStore.edit { prefs ->
            prefs[keyUsbDirectEnabled] = enabled
        }
    }
}
