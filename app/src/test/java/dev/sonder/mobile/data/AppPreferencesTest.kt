package dev.sonder.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPreferencesTest {

    @Test
    fun `default preferences match expected daily-driver defaults`() {
        val prefs = AppPreferences()
        assertEquals(NowPlayingStyle.VinylTurntable, prefs.nowPlayingStyle)
        assertTrue(prefs.fogBackdropEnabled)
        assertEquals(AppLanguage.System, prefs.language)
    }

    @Test
    fun `language fromTag resolves known and unknown tags`() {
        assertEquals(AppLanguage.English, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.Vietnamese, AppLanguage.fromTag("vi"))
        assertEquals(AppLanguage.System, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.System, AppLanguage.fromTag("fr"))
    }
}
