package dev.sonder.mobile.data

import android.content.Context
import android.content.res.Configuration
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale

enum class NowPlayingStyle {
    VinylTurntable,
    AlbumCover,
}

enum class AppLanguage(val tag: String?) {
    System(null),
    English("en"),
    Vietnamese("vi"),
    ;

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag == tag } ?: System
    }
}

data class AppPreferences(
    val nowPlayingStyle: NowPlayingStyle = NowPlayingStyle.VinylTurntable,
    val fogBackdropEnabled: Boolean = true,
    val language: AppLanguage = AppLanguage.System,
)

private val Context.appPrefsDataStore by preferencesDataStore(name = "sonder_app_prefs")

class AppPreferencesStore(private val context: Context) {
    private val keyNowPlayingStyle = stringPreferencesKey("now_playing_style")
    private val keyFogBackdropEnabled = booleanPreferencesKey("fog_backdrop_enabled")
    private val keyLanguage = stringPreferencesKey("app_language")

    val preferencesFlow: Flow<AppPreferences> = context.appPrefsDataStore.data.map { prefs ->
        val style = prefs[keyNowPlayingStyle]?.let { raw ->
            NowPlayingStyle.entries.firstOrNull { it.name == raw }
        } ?: NowPlayingStyle.VinylTurntable
        val fog = prefs[keyFogBackdropEnabled] ?: true
        val lang = prefs[keyLanguage]?.let { raw ->
            AppLanguage.entries.firstOrNull { it.name == raw }
        } ?: AppLanguage.System
        AppPreferences(
            nowPlayingStyle = style,
            fogBackdropEnabled = fog,
            language = lang,
        )
    }

    suspend fun setNowPlayingStyle(style: NowPlayingStyle) {
        context.appPrefsDataStore.edit { prefs ->
            prefs[keyNowPlayingStyle] = style.name
        }
    }

    suspend fun setFogBackdropEnabled(enabled: Boolean) {
        context.appPrefsDataStore.edit { prefs ->
            prefs[keyFogBackdropEnabled] = enabled
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        // Mirror synchronously so MainActivity.attachBaseContext applies it on next launch/recreate.
        context.getSharedPreferences(LOCALE_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOCALE_TAG, language.tag ?: "")
            .apply()
        context.appPrefsDataStore.edit { prefs ->
            prefs[keyLanguage] = language.name
        }
    }

    companion object {
        private const val LOCALE_PREFS_NAME = "sonder_locale_sync"
        private const val KEY_LOCALE_TAG = "locale_tag"

        fun readSavedLocaleTag(context: Context): String? {
            val tag = context.getSharedPreferences(LOCALE_PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LOCALE_TAG, "")
                .orEmpty()
            return tag.ifBlank { null }
        }

        fun wrapContextWithLocale(base: Context): Context {
            val tag = readSavedLocaleTag(base) ?: return base
            val locale = Locale.forLanguageTag(tag)
            Locale.setDefault(locale)
            val config = Configuration(base.resources.configuration)
            config.setLocale(locale)
            return base.createConfigurationContext(config)
        }
    }
}
