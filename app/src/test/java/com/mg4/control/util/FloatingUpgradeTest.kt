package com.mg4.control.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.FloatingMerge
import com.mg4.control.profile.ProfileManager
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Random

/** Non-régression (2026-12-28) : les données écrites par la version publique 2.7.1, relues par celle-ci. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class FloatingUpgradeTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val gson = Gson()

    @Before fun vider() {
        FloatingProfiles.flush(ctx); FloatingProfiles.editingId = null
        for (f in listOf("mg4_settings", "mg4_profiles")) ctx.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** Un bouton tel que l'écrivait la 2.7.1 : ses champs à elle, présents ou non. */
    private fun ancien(h: Random, i: Int) = JsonObject().apply {
        fun peut(faire: () -> Unit) { if (h.nextBoolean()) faire() }
        addProperty("id", "b$i"); addProperty("action", listOf("OPEN_APP", "HVAC_POPUP", "OPEN_CUSTOM_APP", "CUSTOM")[h.nextInt(4)])
        addProperty("actionLabel", "Raccourci $i"); addProperty("size", h.nextInt(101)); addProperty("textSp", 10 + h.nextInt(31))
        addProperty("x", h.nextFloat()); addProperty("y", h.nextFloat())
        peut { addProperty("customTitle", "Titre é $i") }; peut { addProperty("topBar", true) }; peut { addProperty("bold", true) }
        peut { addProperty("customId", "com.waze") }; peut { addProperty("color", h.nextInt()) }; peut { addProperty("opacity", h.nextInt(101)) }
        peut { addProperty("fill", listOf("tint", "dark", "black", "light")[h.nextInt(4)]) }; peut { addProperty("border", false) }; peut { addProperty("dimIdle", true) }
        peut { addProperty("widthDp", 60 + h.nextInt(300)) }
        if (h.nextBoolean()) { addProperty("info", listOf("SOC", "TIME", "TRIP_ENERGY")[h.nextInt(3)]); peut { addProperty("infoStyle", listOf("value", "icon")[h.nextInt(2)]) }
            peut { addProperty("tapAction", false) }; peut { addProperty("unit", "wh") }; peut { addProperty("net", true) }; peut { addProperty("period", "boot") } }
        else { peut { addProperty("iconContent", true) }; peut { addProperty("iconTitle", true) }; peut { addProperty("icon", "sym:home") } }
    }

    private fun profils(h: Random, n: Int) = JsonArray().apply {
        for (p in 0 until n) add(JsonObject().apply {
            addProperty("id", "p$p"); addProperty("name", "Profil $p"); addProperty("driveMode", "NORMAL"); addProperty("regenLevel", "MEDIUM")
            add("floating", JsonObject().apply {
                if (h.nextBoolean()) addProperty("enabled", h.nextBoolean())
                add("buttons", JsonArray().apply { for (i in 0 until h.nextInt(7)) add(ancien(h, p * 10 + i)) }) }) }) }

    /** Chaque champ d'avant est encore là, avec la même valeur. */
    private fun garde(avant: JsonObject, apres: JsonObject, ou: String, rates: MutableList<String>) = avant.entrySet().forEach { (k, v) ->
        val w = apres.get(k)
        if (w == null || (if (v.isJsonPrimitive && v.asJsonPrimitive.isNumber) v.asDouble.toFloat() != w.asDouble.toFloat() else v != w)) rates += "$ou.$k : $v devenu $w" }

    @Test
    fun `les boutons de la 2_7_1 traversent la mise a jour sans rien perdre`() {
        val rates = mutableListOf<String>()
        val cle = cleProfils()
        for (graine in 1..60) {
            vider()
            val avant = profils(Random(graine.toLong()), 3)
            ctx.getSharedPreferences("mg4_profiles", Context.MODE_PRIVATE).edit().putString(cle, avant.toString()).commit()
            ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).edit().putBoolean("floating_per_profile_migrated", true)
                .putBoolean("floating_hide_apps_on", graine % 2 == 0).putStringSet("floating_hide_apps", setOf("com.waze")).commit()
            // Le démarrage de l'application, deux fois.
            repeat(2) { FloatingProfiles.migrateIfNeeded(ctx); FloatingProfiles.migrateHideApps(ctx) }
            // La page ouverte sur chaque profil, puis un changement ailleurs qui réécrit tous les profils.
            for (p in 0..2) { FloatingProfiles.editingId = "p$p"; FloatingButtonSettings.mergeSingles(ctx) }
            FloatingProfiles.editingId = "p0"; FloatingButtonSettings.save(ctx, FloatingButtonSettings.buttons(ctx)); FloatingProfiles.flush(ctx); FloatingProfiles.editingId = null
            val apres = JsonParser.parseString(gson.toJson(ProfileManager(ctx).getAll())).asJsonArray
            assertEquals(3, apres.size())
            for (p in 0..2) {
                val x = avant[p].asJsonObject.getAsJsonObject("floating"); val y = apres[p].asJsonObject.getAsJsonObject("floating")
                if (x.get("enabled") != y.get("enabled")) rates += "graine $graine p$p : interrupteur"
                val bx = x.getAsJsonArray("buttons"); val by = y.getAsJsonArray("buttons")
                if (bx.size() != by.size() || y.has("bars")) { rates += "graine $graine p$p : ${bx.size()} boutons devenus ${by.size()}, barres ${y.has("bars")}"; continue }
                for (i in 0 until bx.size()) {
                    garde(bx[i].asJsonObject, by[i].asJsonObject, "graine $graine p$p bouton $i", rates)
                    val masque = by[i].asJsonObject.getAsJsonObject("showIn")?.getAsJsonArray("apps")?.map { it.asString }
                    if (masque != if (graine % 2 == 0) listOf("com.waze") else null) rates += "graine $graine p$p bouton $i : masqué dans $masque"
                }
            }
        }
        assertEquals("${rates.size} raté(s)\n" + rates.take(12).joinToString("\n"), 0, rates.size)
    }

    /** La clé des profils, lue sur un vrai enregistrement. */
    private fun cleProfils(): String {
        ProfileManager(ctx).save(com.mg4.control.model.DrivingProfile(id = "x", name = "x", driveMode = com.mg4.control.model.DriveMode.NORMAL, regenLevel = com.mg4.control.model.RegenLevel.MEDIUM))
        return ctx.getSharedPreferences("mg4_profiles", Context.MODE_PRIVATE).all.entries.first { it.value.toString().trim().startsWith("[") }.key
    }

    /** Un bouton d'avant devient une barre, est enregistré, relu, puis redevient lui-même. */
    @Test
    fun `aller et retour en barre par l enregistrement, au hasard`() {
        val rates = mutableListOf<String>()
        for (graine in 1..500) {
            val h = Random(graine.toLong())
            val b = gson.fromJson(ancien(h, graine), FloatingButton::class.java)
            val plus = if (h.nextBoolean()) FloatingButtonSettings.barIcon("QUICK_SETTINGS") else FloatingButtonSettings.barInfo("SOC")
            var r = gson.fromJson(gson.toJson(FloatingMerge.toBar(b, plus)), FloatingBar::class.java)
            // Rangée dans tous les sens avant de retirer l'autre.
            repeat(h.nextInt(4)) { r = FloatingBars.move(r, h.nextInt(2), if (h.nextBoolean()) 1 else -1) }
            val fin = FloatingMerge.toButton(FloatingBars.without(r, r.items!!.indexOfFirst { it.id == plus.id })!!)!!
            // « Son pictogramme » s'écrit en toutes lettres au retour ; la page garde le dessin d'un bouton-icône.
            fun sansIcone(x: FloatingButton) = if (x.icon == com.mg4.control.model.BubbleIcon.ACTION) x.copy(icon = null) else x
            if (sansIcone(fin) != b) rates += "graine $graine :\n  $b\n  $fin"
        }
        assertEquals("${rates.size} raté(s)\n" + rates.take(4).joinToString("\n"), 0, rates.size)
    }
}
