package com.mg4.control.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Raccourci « Thème clair / sombre » : l'appui donne l'inverse de ce qui est AFFICHÉ.
 *
 * Le piège est le mode Auto : la préférence ne dit pas ce qu'on voit. Basculer sur la préférence
 * seule (« auto » → « dark », par exemple) ne changerait rien à l'écran quand le lanceur est déjà
 * en sombre — l'utilisateur appuierait sans effet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ThemeToggleTest {

    @Test
    fun `sombre passe en clair et clair en sombre`() {
        assertEquals("light", ThemeToggle.next("dark", nightShown = true))
        assertEquals("dark", ThemeToggle.next("light", nightShown = false))
    }

    @Test
    fun `en auto on prend l'inverse de ce qui est affiche`() {
        assertEquals("light", ThemeToggle.next("auto", nightShown = true))
        assertEquals("dark", ThemeToggle.next("auto", nightShown = false))
    }

    @Test
    fun `une preference absente ou inconnue se comporte comme auto`() {
        assertEquals("light", ThemeToggle.next(null, nightShown = true))
        assertEquals("dark", ThemeToggle.next("sepia", nightShown = false))
    }

    @Test
    fun `l'appui enregistre le nouveau mode et le rend`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE)
        prefs.edit().putString(ThemeHelper.PREF_THEME_MODE, "dark").commit()

        assertEquals("light", ThemeToggle.toggle(ctx))
        assertEquals("light", prefs.getString(ThemeHelper.PREF_THEME_MODE, null))

        assertEquals("dark", ThemeToggle.toggle(ctx))
        assertEquals("dark", prefs.getString(ThemeHelper.PREF_THEME_MODE, null))
    }

    @Test
    fun `le nom affiche suit le mode enregistre`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE)
        prefs.edit().putString(ThemeHelper.PREF_THEME_MODE, "light").commit()
        assertEquals(false, ThemeToggle.nightShown(ctx))
        prefs.edit().putString(ThemeHelper.PREF_THEME_MODE, "dark").commit()
        assertEquals(true, ThemeToggle.nightShown(ctx))
    }
}
