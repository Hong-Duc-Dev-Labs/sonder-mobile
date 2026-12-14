package dev.sonder.mobile.dac

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class DacSnapshotEnvelope(
    val snapshots: Map<String, DacSnapshot> = emptyMap(),
)

private val Context.dacDataStore by preferencesDataStore(name = "sonder_dac_prefs")

/**
 * Persists the last successfully applied hardware configuration per device (VID:PID), so the
 * write-only DSP families show the user's values after reconnecting.
 */
class DacSnapshotStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val keySnapshots = stringPreferencesKey("dac_snapshots_v1")

    suspend fun snapshot(deviceKey: String): DacSnapshot? = readAll()[deviceKey]

    suspend fun save(snapshot: DacSnapshot) {
        context.dacDataStore.edit { prefs ->
            val current = decode(prefs[keySnapshots]).toMutableMap()
            current[snapshot.deviceKey] = snapshot
            prefs[keySnapshots] = json.encodeToString(
                DacSnapshotEnvelope.serializer(),
                DacSnapshotEnvelope(current),
            )
        }
    }

    suspend fun clear(deviceKey: String) {
        context.dacDataStore.edit { prefs ->
            val current = decode(prefs[keySnapshots]).toMutableMap()
            if (current.remove(deviceKey) != null) {
                prefs[keySnapshots] = json.encodeToString(
                    DacSnapshotEnvelope.serializer(),
                    DacSnapshotEnvelope(current),
                )
            }
        }
    }

    private suspend fun readAll(): Map<String, DacSnapshot> = context.dacDataStore.data
        .map { prefs -> decode(prefs[keySnapshots]) }
        .first()

    private fun decode(raw: String?): Map<String, DacSnapshot> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString(DacSnapshotEnvelope.serializer(), raw).snapshots
        }.getOrDefault(emptyMap())
    }
}
