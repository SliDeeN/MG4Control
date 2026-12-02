package com.mg4.control.util

import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.MainActivity
import com.mg4.control.R
import com.mg4.control.accessibility.AdvancedShortcuts
import com.mg4.control.automation.CustomRuleStore
import com.mg4.control.automation.CustomRules
import com.mg4.control.backup.SettingsBackup
import com.mg4.control.model.CustomRule
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.FloatingSet
import com.mg4.control.model.RegenLevel
import com.mg4.control.model.RuleAction
import com.mg4.control.profile.ProfileManager
import com.mg4.control.shortcut.PressType
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.ui.ShortcutCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/** « Module suivant » retiré des boutons du volant (2026-11-29) : ceux qui le portaient sont libérés, et c'est dit une fois. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RemovedShortcutsTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun prefs(n: String) = ctx.getSharedPreferences(n, Context.MODE_PRIVATE)

    @Before
    fun vider() {
        for (f in listOf("mg4_settings", "mg4_shortcuts", "mg4_profiles", "mg4_custom_rules")) prefs(f).edit().clear().commit()
    }

    @Test
    fun `nothing to free, no message`() {
        prefs("mg4_shortcuts").edit().putInt("shortcut_btn1_single", ShortcutAction.TYRE_POPUP.id).commit()
        assertEquals(0, RemovedShortcuts.clean(ctx))
        assertFalse(RemovedShortcuts.noticePending(ctx))
        assertEquals(ShortcutAction.TYRE_POPUP.id, prefs("mg4_shortcuts").getInt("shortcut_btn1_single", 0))
    }

    @Test
    fun `buttons, classic and captured, are freed and nothing else`() {
        prefs("mg4_shortcuts").edit().putInt("shortcut_btn1_single", 56).putInt("shortcut_btn2_long", 56)
            .putInt("shortcut_btn2_single", ShortcutAction.CHARGE_POPUP.id).putInt("shortcut_volume_drop", 56).commit()
        prefs("mg4_settings").edit().putInt("adv_sc_298_single", 56).putInt("adv_sc_17_double@un-profil", 59)
            .putInt("adv_sc_298_long", ShortcutAction.CHARGE_POPUP.id).putInt("autobri_day", 56).commit()
        assertEquals(4, RemovedShortcuts.clean(ctx))
        assertEquals(0, prefs("mg4_shortcuts").getInt("shortcut_btn1_single", -1))
        assertEquals(0, prefs("mg4_shortcuts").getInt("shortcut_btn2_long", -1))
        assertEquals(ShortcutAction.CHARGE_POPUP.id, prefs("mg4_shortcuts").getInt("shortcut_btn2_single", 0))
        // Un réglage qui vaut 56 par hasard n'est pas un raccourci.
        assertEquals(56, prefs("mg4_shortcuts").getInt("shortcut_volume_drop", 0))
        assertEquals(56, prefs("mg4_settings").getInt("autobri_day", 0))
        assertFalse(prefs("mg4_settings").contains("adv_sc_298_single"))
        assertFalse(prefs("mg4_settings").contains("adv_sc_17_double@un-profil"))
        assertEquals(ShortcutAction.CHARGE_POPUP, AdvancedShortcuts.actionFor(ctx, 298, PressType.LONG))
        // La touche libérée n'est plus prise par la capture : la voiture la reçoit de nouveau.
        assertFalse(AdvancedShortcuts.isClaimed(ctx, 17))
    }

    @Test
    fun `bubbles and automations keep it`() {
        ProfileManager(ctx).save(DrivingProfile("p1", "Un", DriveMode.ECO, RegenLevel.LOW,
            floating = FloatingSet(true, listOf(FloatingButton(id = "a", action = "CLUSTER_NEXT_MODULE")))))
        CustomRuleStore.add(ctx, CustomRule("r1", "Suivant", actions = listOf(RuleAction(RuleAction.Type.SHORTCUT, shortcut = "CLUSTER_NEXT_MODULE"))))
        assertEquals(0, RemovedShortcuts.clean(ctx))
        assertFalse(RemovedShortcuts.noticePending(ctx))
        assertEquals("CLUSTER_NEXT_MODULE", ProfileManager(ctx).getById("p1")!!.floating!!.buttons!!.single().action)
        val r = CustomRuleStore.all(ctx).single()
        assertTrue(r.enabled)
        assertEquals("CLUSTER_NEXT_MODULE", r.actions.single().shortcut)
    }

    @Test
    fun `the message is shown until it is acknowledged, and comes back with an old backup`() {
        prefs("mg4_shortcuts").edit().putInt("shortcut_btn1_single", 56).commit()
        RemovedShortcuts.clean(ctx)
        assertTrue(RemovedShortcuts.noticePending(ctx))
        // Redémarrage sans l'avoir lu : rien à nettoyer, mais il reste à montrer.
        assertEquals(0, RemovedShortcuts.clean(ctx))
        assertTrue(RemovedShortcuts.noticePending(ctx))
        RemovedShortcuts.noticeSeen(ctx)
        assertEquals(0, RemovedShortcuts.clean(ctx))
        assertFalse(RemovedShortcuts.noticePending(ctx))
        // Un état de cet écran : jamais dans la sauvegarde des réglages.
        assertTrue(SettingsBackup.exclue("mg4_settings", RemovedShortcuts.KEY_NOTICE))
        // Un fichier d'avant ramène le raccourci : nettoyé, et dit de nouveau.
        prefs("mg4_settings").edit().putInt("adv_sc_286_long", 56).commit()
        assertEquals(1, RemovedShortcuts.clean(ctx))
        assertTrue(RemovedShortcuts.noticePending(ctx))
    }

    /** Au lancement de l'application, jusqu'à « J'ai compris ». */
    @Test
    @Config(sdk = [28], qualifiers = "w1920dp-h720dp-mdpi")
    fun `the window opens at launch until it is acknowledged`() {
        fun lancer(): android.app.Dialog? {
            ShadowDialog.reset()
            val c = Robolectric.buildActivity(MainActivity::class.java).setup()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            return ShadowDialog.getShownDialogs().firstOrNull { d ->
                d.findViewById<TextView>(R.id.confirm_dialog_title)?.text?.toString() == c.get().getString(R.string.cluster_joystick_notice_title)
            }
        }
        LocaleHelper.setLanguage(ctx, "fr")
        FirmwareInfo.forceGeneration(ctx, FirmwareInfo.Gen.SWI133)
        prefs("mg4_settings").edit().putBoolean("auto_check_update", false).putBoolean("restore_prompt_dismissed", true).commit()
        assertEquals(null, lancer())
        prefs("mg4_settings").edit().putBoolean(RemovedShortcuts.KEY_NOTICE, true).commit()
        val d = lancer()!!
        assertTrue(d.findViewById<TextView>(R.id.confirm_dialog_message).text.contains("joystick droit"))
        assertEquals(View.GONE, d.findViewById<View>(R.id.confirm_dialog_no).visibility)
        // Pas touchée : elle reste à montrer. « J'ai compris » : plus jamais.
        assertTrue(RemovedShortcuts.noticePending(ctx))
        d.findViewById<View>(R.id.confirm_dialog_yes).performClick()
        assertFalse(RemovedShortcuts.noticePending(ctx))
        assertFalse(d.isShowing)
        assertEquals(null, lancer())
    }

    /** Proposés aux bulles et aux automatisations, jamais aux boutons du volant ; numéros fixes. */
    @Test
    fun `next and previous are offered everywhere but on the wheel`() {
        FirmwareInfo.forceGeneration(ctx, FirmwareInfo.Gen.SWI133)
        LocaleHelper.setLanguage(ctx, "fr")
        val actions = ShortcutCatalog.items(LocaleHelper.applyLocale(ctx)).associate { it.action to it.label }
        assertEquals("Module suivant (écran conducteur)", actions[ShortcutAction.CLUSTER_NEXT_MODULE])
        assertEquals("Module précédent (écran conducteur)", actions[ShortcutAction.CLUSTER_PREV_MODULE])
        assertEquals(listOf(ShortcutAction.CLUSTER_NEXT_MODULE, ShortcutAction.CLUSTER_PREV_MODULE), ShortcutAction.entries.filter { !it.onWheel })
        assertTrue(CustomRules.INTERDITS.none { !it.onWheel })
        assertEquals(ShortcutAction.CLUSTER_NEXT_MODULE, ShortcutAction.fromId(56))
        assertEquals(ShortcutAction.CLUSTER_PREV_MODULE, ShortcutAction.fromId(59))
        // Ailleurs que sur les firmwares dont le combiné montre nos modules : rien.
        FirmwareInfo.forceGeneration(ctx, FirmwareInfo.Gen.SWI69)
        assertTrue(ShortcutCatalog.items(ctx).none { !it.action.onWheel })
    }
}
