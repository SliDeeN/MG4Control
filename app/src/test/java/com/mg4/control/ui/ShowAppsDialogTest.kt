package com.mg4.control.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import com.mg4.control.R
import com.mg4.control.model.ShowIn
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Choix des applications où les boutons flottants se cachent (issue #261). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class ShowAppsDialogTest {

    private fun installer(pm: android.content.pm.PackageManager, paquet: String, nom: String, lancable: Boolean) {
        val app = ApplicationInfo().apply { packageName = paquet; nonLocalizedLabel = nom; name = nom }
        shadowOf(pm).installPackage(PackageInfo().apply { packageName = paquet; applicationInfo = app })
        if (lancable) shadowOf(pm).addResolveInfoForIntent(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            ResolveInfo().apply {
                nonLocalizedLabel = nom
                activityInfo = ActivityInfo().apply { packageName = paquet; name = "$paquet.Main"; applicationInfo = app }
            })
    }

    @Test
    fun `cocher, decocher, tout d un coup`() {
        val activite = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        activite.setTheme(R.style.Theme_MG4Control)
        val pm = activite.packageManager
        installer(pm, "com.allgo.app.androidauto", "AA", lancable = false)
        installer(pm, "com.waze", "Waze", lancable = true)
        installer(pm, "com.abrp", "ABRP", lancable = true)
        val applis = ShowAppsDialog.candidates(activite)
        assertEquals(listOf("Android Auto", "MG4 Control", "ABRP", "Waze"), applis.map { it.second })

        var recu: ShowIn? = ShowIn(only = true)
        fun ouvrir(regle: ShowIn?) {
            ShowAppsDialog.show(activite, "Clim", regle, applis) { recu = it }
            shadowOf(Looper.getMainLooper()).idle()
        }
        fun vue() = ShadowDialog.getLatestDialog()
        fun cases() = tous(vue().findViewById(R.id.choice_rows)).filterIsInstance<CheckBox>()
        fun toucher(nom: String) = tous(vue().window!!.decorView).filterIsInstance<TextView>().first { it.text.toString() == nom }
            .let { t -> generateSequence<View>(t) { it.parent as? View }.first { it.hasOnClickListeners() } }.performClick()
        fun enregistrer() = vue().findViewById<TextView>(R.id.choice_cancel).performClick()

        ouvrir(null)
        assertEquals("tout est coché par défaut", List(4) { true }, cases().map { it.isChecked })
        toucher("Waze")
        capture("afficher_dans_1", vue())
        enregistrer()
        assertEquals(ShowIn(apps = listOf("com.waze")), recu)

        ouvrir(recu)
        assertEquals(listOf(true, true, true, false), cases().map { it.isChecked })
        toucher(activite.getString(R.string.floating_show_none)); toucher("Android Auto")
        capture("afficher_dans_2", vue())
        enregistrer()
        assertEquals("après « Tout décocher », une liste de choisies", ShowIn(only = true, apps = listOf("com.allgo.app.androidauto")), recu)

        ouvrir(recu); toucher(activite.getString(R.string.floating_show_all)); enregistrer()
        assertEquals(null, recu)
        // Annuler ne change rien.
        recu = ShowIn(only = true, apps = listOf("x"))
        ouvrir(null); toucher("Waze"); vue().findViewById<TextView>(R.id.choice_back).performClick()
        assertEquals(ShowIn(only = true, apps = listOf("x")), recu)
    }

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    private fun capture(nom: String, dialogue: android.app.Dialog) {
        val dossier = File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
        val decor = dialogue.window!!.decorView
        // L'animation des cases, figée à son début par le rendu de test.
        tous(decor).forEach { it.jumpDrawablesToCurrentState() }
        decor.measure(View.MeasureSpec.makeMeasureSpec(1100, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        val b = Bitmap.createBitmap(decor.measuredWidth, decor.measuredHeight, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(b))
        File(dossier, "$nom.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
