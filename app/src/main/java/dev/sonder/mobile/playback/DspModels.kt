package dev.sonder.mobile.playback

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import uniffi.sonder_mobile_core.CrossfeedPresetKind
import uniffi.sonder_mobile_core.DspConfig
import uniffi.sonder_mobile_core.PeqBandConfig
import uniffi.sonder_mobile_core.PeqBandKind
import uniffi.sonder_mobile_core.ReplayGainMode

@Serializable
enum class DspBandKind(val label: String) {
    Peak("Peak"),
    LowShelf("Low Shelf"),
    HighShelf("High Shelf"),
    LowPass("Low Pass"),
    HighPass("High Pass"),
    BandPass("Band Pass"),
    Notch("Notch"),
    ;

    fun toUniffi(): PeqBandKind = when (this) {
        Peak -> PeqBandKind.PEAK
        LowShelf -> PeqBandKind.LOW_SHELF
        HighShelf -> PeqBandKind.HIGH_SHELF
        LowPass -> PeqBandKind.LOW_PASS
        HighPass -> PeqBandKind.HIGH_PASS
        BandPass -> PeqBandKind.BAND_PASS
        Notch -> PeqBandKind.NOTCH
    }

    companion object {
        fun fromUniffi(kind: PeqBandKind): DspBandKind = when (kind) {
            PeqBandKind.PEAK -> Peak
            PeqBandKind.LOW_SHELF -> LowShelf
            PeqBandKind.HIGH_SHELF -> HighShelf
            PeqBandKind.LOW_PASS -> LowPass
            PeqBandKind.HIGH_PASS -> HighPass
            PeqBandKind.BAND_PASS -> BandPass
            PeqBandKind.NOTCH -> Notch
        }
    }
}

@Serializable
data class DspPeqBand(
    val kind: DspBandKind = DspBandKind.Peak,
    val freqHz: Double = 1_000.0,
    val gainDb: Double = 0.0,
    val q: Double = 1.0,
    val enabled: Boolean = true,
) {
    fun toUniffi(): PeqBandConfig = PeqBandConfig(
        kind = kind.toUniffi(),
        freqHz = freqHz.coerceIn(10.0, 24_000.0),
        gainDb = gainDb.coerceIn(-24.0, 24.0),
        q = q.coerceIn(0.1, 20.0),
        enabled = enabled,
    )
}

@Serializable
enum class DspCrossfeedPreset(val label: String) {
    Default("Default (700 Hz / 4.5 dB)"),
    ChuMoy("Chu Moy (700 Hz / 6.0 dB)"),
    JanMeier("Jan Meier (650 Hz / 9.5 dB)"),
    Subtle("Subtle (650 Hz / 9.5 dB)"),
    ;

    fun toUniffi(): CrossfeedPresetKind = when (this) {
        Default -> CrossfeedPresetKind.DEFAULT
        ChuMoy -> CrossfeedPresetKind.CHU_MOY
        JanMeier -> CrossfeedPresetKind.JAN_MEIER
        Subtle -> CrossfeedPresetKind.SUBTLE
    }
}

@Serializable
enum class DspReplayGainMode(val label: String) {
    Off("Off"),
    Track("Track"),
    Album("Album"),
    ;

    fun toUniffi(): ReplayGainMode = when (this) {
        Off -> ReplayGainMode.OFF
        Track -> ReplayGainMode.TRACK
        Album -> ReplayGainMode.ALBUM
    }
}

@Serializable
data class DspSettings(
    val enabled: Boolean = false,
    val peqEnabled: Boolean = false,
    val peqPreampDb: Double = 0.0,
    val peqBands: List<DspPeqBand> = emptyList(),
    val peqPresetName: String? = null,
    val crossfeedEnabled: Boolean = false,
    val crossfeedPreset: DspCrossfeedPreset = DspCrossfeedPreset.Default,
    val replayGainMode: DspReplayGainMode = DspReplayGainMode.Off,
    val replayGainPreampDb: Double = 0.0,
) {
    val isPeqActive: Boolean
        get() = enabled && peqEnabled && (peqPreampDb != 0.0 || peqBands.any { it.enabled })

    val isCrossfeedActive: Boolean
        get() = enabled && crossfeedEnabled

    val isReplayGainActive: Boolean
        get() = enabled && replayGainMode != DspReplayGainMode.Off

    fun isEffectivelyActive(): Boolean = isPeqActive || isCrossfeedActive || isReplayGainActive

    fun toUniffi(): DspConfig = DspConfig(
        enabled = enabled,
        peqEnabled = peqEnabled,
        peqPreampDb = peqPreampDb.coerceIn(-60.0, 12.0),
        peqBands = peqBands.take(MAX_PEQ_BANDS).map { it.toUniffi() },
        crossfeedEnabled = crossfeedEnabled,
        crossfeedPreset = crossfeedPreset.toUniffi(),
        replayGainMode = replayGainMode.toUniffi(),
        replayGainPreampDb = replayGainPreampDb.coerceIn(-24.0, 24.0),
    )

    companion object {
        const val MAX_PEQ_BANDS = 10
    }
}

private val Context.dspDataStore by preferencesDataStore(name = "sonder_dsp_prefs")

class DspPreferencesStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val keySettings = stringPreferencesKey("dsp_settings_v1")

    val settingsFlow: Flow<DspSettings> = context.dspDataStore.data.map { prefs ->
        val raw = prefs[keySettings] ?: return@map DspSettings()
        runCatching { json.decodeFromString<DspSettings>(raw) }.getOrDefault(DspSettings())
    }

    suspend fun save(settings: DspSettings) {
        val encoded = json.encodeToString(settings)
        context.dspDataStore.edit { prefs ->
            prefs[keySettings] = encoded
        }
    }
}
