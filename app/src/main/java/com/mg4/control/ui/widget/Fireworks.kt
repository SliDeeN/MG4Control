package com.mg4.control.ui.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Feu d'artifice de bonne année (2026-12-26, maquette « réaliste » choisie) : les étoiles seules, sur du
 * noir, dans une image de [width] × [height] px que le décor ([NewYearDecor]) ajoute au ciel. Ce qui change
 * d'une année à l'autre est dans [show] ; les textes, dans [FireworksView].
 *
 * Aucun état d'une image à l'autre : chaque étoile est placée par la formule d'un corps freiné par l'air
 * et tiré par la pesanteur (e = 1 − exp(−k·u)), à tout instant. Une image lente ou sautée ne change donc
 * rien au spectacle. Une traînée est la même formule un peu plus tôt : le temps ne dépend pas de l'étoile,
 * l'exponentielle est calculée une fois par éclat. Les étoiles d'un éclat partent en trois lots de lignes
 * ([Canvas.drawLines]) : quelques dizaines d'appels par image.
 *
 * Le coût, sur le boîtier : les traits font un pixel au plus (au-delà, Android calcule le contour de
 * chacun), et tout ce qui est grand et flou — lueur des étoiles, éclairs, fumée — va dans une toute petite
 * image ([Frame.glow]), que la puce graphique agrandit en l'ajoutant au ciel.
 *
 * Unités : 480 de haut, quelle que soit la taille ; l'horizon est à [HORIZON]. Un seul fil à la fois.
 */
class Fireworks(val width: Int, val height: Int, private val show: NewYearShow) {

    private val year = show.year.toString()
    /** Tirages au sort fixés d'avance : le même spectacle à chaque fois, et une simple lecture. */
    private val hasard = java.util.Random(show.seed).let { r -> FloatArray(8192) { r.nextFloat() } }
    private fun alea(i: Int): Float = hasard[(i * -1640531527 ushr 19) and 8191]

    private val echelle = height / HORIZON
    private val large = width / echelle

    private enum class Genre(val n: Int, val k: Float, val g: Float, val vie: Float, val traine: Float, val pas: Int, val trait: Float) {
        PIVOINE(150, 2.3f, 42f, 2f, .17f, 4, 2.1f),
        SAULE(120, 1.45f, 52f, 3.8f, .85f, 9, 1.5f),
        PALMIER(15, 1.5f, 66f, 2.7f, .65f, 8, 3.4f),
        CREPITE(100, 2.5f, 44f, 1.9f, .13f, 4, 1.9f),
        ANNEAU(64, 2.2f, 40f, 1.9f, .15f, 4, 2.3f);
        val dore get() = this == SAULE || this == PALMIER
    }

    private class Tir(val t: Float, val x: Float, val y: Float, val r: Float, val genre: Genre, val a: Int, val b: Int, val s: Int)

    /** Directions (x, y) et durée de vie de chaque étoile d'un éclat. */
    private class Etoiles(val xy: FloatArray, val vie: FloatArray)

    /** Une image du spectacle : le ciel, et ce qui l'éclaire, à ajouter par-dessus en l'agrandissant. */
    class Frame(width: Int, height: Int) {
        val sky: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val glow: Bitmap = Bitmap.createBitmap((width / PETIT).coerceAtLeast(1), (height / PETIT).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        /** Ce que les éclats en cours donnent de lumière au paysage (0 : la nuit), et leur couleur. */
        var light = 0f
            internal set
        var tint = Color.BLACK
            internal set
        /** Lumière reçue de gauche, de droite et de tout le ciel : force, puis rouge, vert, bleu (0 à 1). */
        val sides = Array(3) { FloatArray(4) }
        /** Les lueurs renversées dans le sol mouillé, très étalées en hauteur : [RANGS] rangs suffisent. */
        val ground: Bitmap = Bitmap.createBitmap(glow.width, RANGS, Bitmap.Config.ARGB_8888)
        internal val surSky = Canvas(sky)
        internal val surGlow = Canvas(glow)
    }

    fun newFrame() = Frame(width, height)

    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; xfermode = add }
    private val semis = Paint().apply { style = Paint.Style.STROKE; xfermode = add }
    /** Les étoiles de l'année, vues de plus longtemps que les autres : rondes. */
    private val rond = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; xfermode = add }
    private val plein = Paint().apply { xfermode = add }
    private val halo = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = add }
    /** Un pixel de l'image, dans l'unité de la scène : la plus large ligne tracée vite. */
    private val pixel = .98f / echelle
    /** Les mêmes étoiles, en plus gros et plus pâle, dans [Frame.glow] : un pixel de la petite image. */
    private val lueur = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; xfermode = add; strokeWidth = .98f * PETIT / echelle }
    private val cadre = RectF()

    /** Tache douce, sans couleur : teintée par le pinceau (éclair, fumée, étoiles de l'année). */
    private val tache: Bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ALPHA_8).also { b ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.BLACK, 0x59000000, 0), floatArrayOf(0f, .35f, 1f), Shader.TileMode.CLAMP)
        }
        Canvas(b).drawRect(0f, 0f, 128f, 128f, p)
    }

    private val lignes = FloatArray(4 * 160)
    private val points = FloatArray(2 * 600)
    private val lots = Array(3) { FloatArray(2 * 900) }
    private val z = FloatArray(10)
    private val chute = FloatArray(10)
    private val memoire = object : LinkedHashMap<Int, Etoiles>(48, .75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, Etoiles>?) = size > 40
    }
    /** Étoiles de l'année : x, y autour du centre de leur chiffre, tirage au sort, rang du chiffre. */
    private val annee: FloatArray = lireAnnee()

    // ── Une image ────────────────────────────────────────────────────────────

    /** Le ciel à [t] secondes ; [quality] (0 à 1) : part des étoiles dessinées ([com.mg4.control.model.FrameBudget]). */
    fun draw(f: Frame, t: Float, quality: Float = 1f) {
        val c = f.surSky
        f.sky.eraseColor(Color.BLACK)
        c.save()
        c.scale(echelle, echelle)
        f.glow.eraseColor(Color.BLACK)
        val g = f.surGlow
        g.save()
        g.scale(f.glow.width / large, f.glow.height / HORIZON)
        val tirs = tirs(t)
        eclairer(f, tirs, t)
        val lumiere = f.light
        for (q in tirs) {
            val u = t - q.t
            fumee(g, q, u, lumiere, 4)
            if (u in 0f..0.9f) eclair(g, q.x, q.y, q.r * 2.4f, q.a, exp(-5f * u))
        }
        for (q in tirs) {
            val u = t - q.t
            if (u < 0f) fusee(c, q.x, q.y, q.s, u, t) else eclat(c, g, q, u, t, quality)
        }
        chiffres(c, g, t)
        c.restore()
        g.restore()
        if (!show.terrace) return
        for (k in 0 until 3) eclairerCote(f.sides[k], tirs, k, t)
        mouiller(f)
    }

    /** Lumière des éclats encore vifs, et la moyenne de leurs couleurs. */
    private fun eclairer(f: Frame, tirs: List<Tir>, t: Float) {
        var total = 0f
        var r = 0f
        var v = 0f
        var b = 0f
        for (q in tirs) {
            if (t <= q.t) continue
            val p = exp(-2f * (t - q.t))
            total += p
            r += p * Color.red(q.a)
            v += p * Color.green(q.a)
            b += p * Color.blue(q.a)
        }
        f.light = min(1.6f, total)
        f.tint = if (total > 0f) Color.rgb((r / total).toInt(), (v / total).toInt(), (b / total).toInt()) else Color.BLACK
    }

    /** Ce que reçoit une face de la voiture, à droite de la scène : [k] 0, de gauche ; 1, de droite ; 2, de partout. */
    private fun eclairerCote(s: FloatArray, tirs: List<Tir>, k: Int, t: Float) {
        s.fill(0f)
        fun ajouter(col: Int, p: Float) {
            s[0] += p
            s[1] += p * Color.red(col) / 255f
            s[2] += p * Color.green(col) / 255f
            s[3] += p * Color.blue(col) / 255f
        }
        for (q in tirs) {
            val u = t - q.t
            if (u <= 0f) continue
            val x = ((q.x / large - .3f) / .55f).coerceIn(0f, 1f)
            val part = when (k) { 0 -> 1f - .78f * x; 1 -> .22f + .78f * x; else -> 1f }
            // L'éclair, bref et presque blanc, puis la boule, qui s'éteint.
            ajouter(melange(q.a, BLANC, .55f), part * .55f * exp(-9f * u))
            ajouter(if (u > q.genre.vie * .5f) q.b else q.a, part * .85f * exp(-1.7f * u) * (u / .05f).coerceAtMost(1f))
        }
        // L'année, à gauche, éclaire en or tant qu'elle brille.
        val an = ((t - ANNEE_S) / 1.2f).coerceIn(0f, 1f) * (1f - (t - PLUIE_S) / 1.8f).coerceIn(0f, 1f) * (.9f + .1f * sin(t * 13f))
        ajouter(OR, an * when (k) { 0 -> .34f; 1 -> .05f; else -> .16f })
        if (s[0] > 0f) for (i in 1..3) s[i] /= s[0]
    }

    private var lueurs = IntArray(0)
    private var sol = IntArray(0)
    private var poids = emptyArray<FloatArray>()

    /** [Frame.ground] : colonne par colonne, la lueur du ciel à la hauteur que le sol renvoie. */
    private fun mouiller(f: Frame) {
        val w = f.glow.width
        val h = f.glow.height
        if (lueurs.size != w * h) {
            lueurs = IntArray(w * h)
            sol = IntArray(w * RANGS)
            poids = Array(RANGS) { j ->
                val bas = j / (RANGS - 1f)
                val p = FloatArray(h) { y -> val d = (y - h * (.72f - .55f * bas)) / (h * .24f); exp(-d * d) }
                val total = p.sum() / (7.8f - 2.7f * bas)
                FloatArray(h) { p[it] / total }
            }
        }
        f.glow.getPixels(lueurs, 0, w, 0, 0, w, h)
        for (j in 0 until RANGS) {
            val p = poids[j]
            for (x in 0 until w) {
                var r = 0f
                var v = 0f
                var b = 0f
                for (y in 0 until h) {
                    val c = lueurs[y * w + x]
                    r += p[y] * (c shr 16 and 255)
                    v += p[y] * (c shr 8 and 255)
                    b += p[y] * (c and 255)
                }
                // Plafonné sans changer de couleur : saturé, un reflet rouge deviendrait blanc.
                val fort = max(r, max(v, b))
                val k = if (fort > 0f) 235f * (1f - exp(-fort / 235f)) / fort else 0f
                sol[j * w + x] = Color.rgb((r * k).toInt(), (v * k).toInt(), (b * k).toInt())
            }
        }
        f.ground.setPixels(sol, 0, w, 0, 0, w, RANGS)
    }

    private fun fumee(c: Canvas, f: Tir, u: Float, lumiere: Float, n: Int) {
        if (u < .05f || u > FUMEE_S) return
        val o = .2f * (u / .8f).coerceAtMost(1f) * (1f - u / FUMEE_S).pow(1.3f) * (1f + 1.1f * lumiere)
        halo.color = couleur(FUMEE, o * .55f)
        for (i in 0 until n) {
            val s = f.r * (.8f + .2f * u) * (.8f + .5f * alea(f.s + i))
            tacher(c, f.x + (alea(f.s + i * 9) - .5f) * f.r * .95f + 13f * u, f.y + (alea(f.s + i * 9 + 4) - .5f) * f.r * .7f + 5f * u, s / 2f, s * .4f, halo)
        }
    }

    private fun tacher(c: Canvas, x: Float, y: Float, rx: Float, ry: Float, p: Paint) {
        cadre.set(x - rx, y - ry, x + rx, y + ry)
        c.drawBitmap(tache, null, cadre, p)
    }

    /** La montée, qui ralentit, et ses étincelles ; [u] < 0 : le temps avant l'éclat. */
    private fun fusee(c: Canvas, x: Float, y: Float, s: Int, u: Float, t: Float) {
        val p = (u + MONTEE_S) / MONTEE_S
        if (p < 0f) return
        val dx = (alea(s + 9001) - .5f) * 70f
        fun py(v: Float) = HORIZON - (HORIZON - y) * (1f - (1f - v).pow(2.1f))
        fun px(v: Float) = x + dx * (1f - v) + sin(v * 19f + s) * 1.3f
        val b = floor(t * 30f).toInt()
        for (j in 0 until 24) {
            val v = p - j * .017f
            if (v < 0f) break
            val age = j * .017f * MONTEE_S
            plein.color = couleur(OR, .75f * (1f - j / 24f).pow(1.5f) * (1f - .45f * p))
            val bx = px(v) + (alea(j * 3 + b) - .5f) * (1f + age * 30f)
            val by = py(v) + age * 26f
            c.drawRect(bx, by, bx + 1.7f, by + 2.6f, plein)
        }
        halo.color = couleur(BLANC, .8f)
        tacher(c, px(p), py(p), 6f, 6f, halo)
    }

    private fun eclat(c: Canvas, petit: Canvas, f: Tir, u: Float, t: Float, quality: Float) {
        val g = f.genre
        if (u > g.vie) return
        val e = memoire.getOrPut(f.s) { tirer(g, f.s) }
        // Un anneau ou un palmier auquel il manque des branches se verrait.
        val n = if (g == Genre.ANNEAU || g == Genre.PALMIER) g.n else (g.n * quality).toInt()
        val fin = ((g.vie - u) / (g.vie * .5f)).coerceIn(0f, 1f)
        for (j in 0..g.pas) {
            val v = max(0f, u - g.traine * j / g.pas)
            z[j] = (1f - exp(-g.k * v)) * f.r
            chute[j] = g.g / g.k * (v - z[j] / f.r / g.k)
        }
        for (lot in 0 until 3) {
            val scintille = if (u < g.vie * .45f) 1f else .55f + .45f * sin(t * 31f + lot * 2.1f + f.s)
            for (j in g.pas - 1 downTo 0) {
                if (u - g.traine * j / g.pas <= 0f) continue
                var k = 0
                var i = lot
                while (i < n) {
                    if (u <= e.vie[i]) {
                        val ex = e.xy[2 * i]
                        val ey = e.xy[2 * i + 1]
                        lignes[k++] = f.x + ex * z[j + 1]; lignes[k++] = f.y + ey * z[j + 1] + chute[j + 1]
                        lignes[k++] = f.x + ex * z[j]; lignes[k++] = f.y + ey * z[j] + chute[j]
                    }
                    i += 3
                }
                if (k == 0) continue
                val l = 1f - j / g.pas.toFloat()
                val vu = u - g.traine * j / g.pas
                var col = melange(f.a, f.b, (vu - g.vie * .38f) / (g.vie * .22f))
                if (vu < .16f) col = melange(BLANC, col, vu / .16f)
                if (j > 0 && g.dore) col = melange(col, ORANGE, .45f * (1f - l))
                val o = fin * scintille * l.pow(1.5f)
                // Un pixel au plus ; la tête, plus épaisse, est tracée une seconde fois à côté.
                trait.strokeWidth = pixel * (g.trait * (.4f + .6f * l) * echelle).coerceAtMost(1f)
                trait.color = couleur(if (j == 0) melange(col, BLANC, .3f) else col, o)
                c.drawLines(lignes, 0, k, trait)
                if (j == 0) {
                    // Encore serrées, les étoiles satureraient quelques points de la petite image : un carré.
                    lueur.color = couleur(col, o * .34f * (z[0] / f.r * 1.8f).coerceAtMost(1f).pow(2))
                    petit.drawLines(lignes, 0, k, lueur)
                }
                if (j < (if (g == Genre.PALMIER) 6 else 2)) {
                    c.translate(pixel * .8f, pixel * .5f)
                    c.drawLines(lignes, 0, k, trait)
                    c.translate(-pixel * .8f, -pixel * .5f)
                }
            }
        }
        if (g.dore) paillettes(c, f, e, n, u, t, fin)
        if (g == Genre.CREPITE && u > .85f) crepiter(c, f, e, n, u, t)
    }

    /** Poussière dorée qui scintille dans les traînées. */
    private fun paillettes(c: Canvas, f: Tir, e: Etoiles, n: Int, u: Float, t: Float, fin: Float) {
        val g = f.genre
        val b = floor(t * 22f).toInt()
        var k = 0
        for (i in 0 until n) for (j in 0 until if (g == Genre.PALMIER) 9 else 3) {
            if (u > e.vie[i] || alea(i * 7 + j * 13 + b) < .62f || k + 2 > points.size) continue
            val v = u - g.traine * 1.25f * alea(i + j * 31 + b * 5)
            if (v < .1f) continue
            val r = 1f - exp(-g.k * v)
            points[k++] = f.x + e.xy[2 * i] * f.r * r + (alea(i + b) - .5f) * 5f
            points[k++] = f.y + e.xy[2 * i + 1] * f.r * r + g.g / g.k * (v - r / g.k) + 4f * alea(j + b)
        }
        semer(c, k, 1.6f, couleur(0xFFE2A5, .85f * fin))
    }

    /** Chaque étoile finit en petites étincelles blanches. */
    private fun crepiter(c: Canvas, f: Tir, e: Etoiles, n: Int, u: Float, t: Float) {
        val b = floor(t * 26f).toInt()
        var k = 0
        for (i in 0 until n) {
            if (alea(i * 3 + b) < .66f) continue
            for (j in 0 until 4) {
                if (k + 2 > points.size) break
                points[k++] = f.x + e.xy[2 * i] * z[0] + (alea(i + j * 17 + b) - .5f) * 22f
                points[k++] = f.y + e.xy[2 * i + 1] * z[0] + chute[0] + (alea(i + j * 29 + b) - .5f) * 22f
            }
        }
        semer(c, k, 1.8f, couleur(0xFFF6DC, .95f * ((f.genre.vie - u) / .4f).coerceIn(0f, 1f)))
    }

    private fun semer(c: Canvas, k: Int, taille: Float, col: Int) {
        if (k == 0) return
        semis.strokeWidth = taille
        semis.color = col
        c.drawPoints(points, 0, k, semis)
    }

    private fun eclair(c: Canvas, x: Float, y: Float, r: Float, col: Int, k: Float) {
        halo.color = couleur(col, .4f * k)
        tacher(c, x, y, r, r, halo)
        halo.color = couleur(melange(col, BLANC, .6f), .9f * k)
        tacher(c, x, y, r * .3f, r * .3f, halo)
    }

    // ── L'année ──────────────────────────────────────────────────────────────

    /** Quatre fusées écrivent l'année en étoiles dorées, qui scintillent puis retombent en pluie. */
    private fun chiffres(c: Canvas, petit: Canvas, t: Float) {
        val n = year.length
        for (i in 0 until n) {
            val x = centre(i)
            val u = t - (ANNEE_S + i * ECART_S)
            if (u < 0f) fusee(c, x, show.yearY, 950 + i, u, t) else if (u < 1f) eclair(petit, x, show.yearY, 230f, OR, exp(-5f * u))
        }
        if (t < ANNEE_S || t > PLUIE_S + 4f) return
        val clignote = floor(t * 20f).toInt()
        val nb = IntArray(lots.size)
        trait.strokeWidth = pixel
        var i = 0
        while (i < annee.size) {
            val dx = annee[i]
            val dy = annee[i + 1]
            val p = annee[i + 2]
            val rang = annee[i + 3].toInt()
            i += 4
            val u = t - (ANNEE_S + rang * ECART_S)
            if (u < 0f) continue
            val cx = centre(rang)
            val v = 3.6f * (.85f + .3f * p)
            val e = 1f - exp(-v * u)
            var x = cx + dx * e
            var y = show.yearY + dy * e
            var o = .72f + .28f * sin(t * (8f + 7f * p) + p * 50f)
            var x0 = x
            var y0 = y
            if (u < 1.1f) {
                val e0 = 1f - exp(-v * max(0f, u - .13f))
                x0 = cx + dx * e0
                y0 = show.yearY + dy * e0
            }
            val w = t - (PLUIE_S + rang * .12f + p * 1.1f)
            if (w > 0f) {
                x += (p - .5f) * 16f * (1f - exp(-1.3f * w)) / 1.3f
                y += tombe(w)
                x0 = x
                y0 = show.yearY + dy + tombe(max(0f, w - .32f))
                o *= (1f - w / (1.5f + .7f * p)).coerceIn(0f, 1f) * if (alea(i + clignote) > .25f) 1f else .35f
            }
            if (o < .03f || y > HORIZON) continue
            if (abs(x - x0) + abs(y - y0) > 1f) {
                trait.color = couleur(OR, o * .6f)
                c.drawLine(x0, y0, x, y, trait)
            }
            val l = (o * lots.size).toInt().coerceIn(0, lots.size - 1)
            if (nb[l] + 2 > lots[l].size) continue
            lots[l][nb[l]++] = x
            lots[l][nb[l]++] = y
        }
        // Trois éclats seulement : trois appels au lieu de cinq cents.
        for (l in lots.indices) {
            if (nb[l] == 0) continue
            semis.strokeWidth = 5f
            semis.color = couleur(ORANGE, .3f * (l + .6f) / lots.size)
            c.drawPoints(lots[l], 0, nb[l], semis)
            lueur.color = couleur(0xFFB060, .2f * (l + .6f) / lots.size)
            petit.drawPoints(lots[l], 0, nb[l], lueur)
            rond.strokeWidth = 2.7f
            rond.color = couleur(0xFFEBC0, (l + .9f) / lots.size)
            c.drawPoints(lots[l], 0, nb[l], rond)
        }
    }

    private fun tombe(w: Float) = 73f * (w - (1f - exp(-1.3f * w)) / 1.3f)
    private fun centre(rang: Int) = large * show.centre + (rang - (year.length - 1) / 2f) * show.yearStep

    /** Les chiffres, relevés point par point dans un texte. */
    private fun lireAnnee(): FloatArray {
        val cote = 260
        val b = Bitmap.createBitmap(cote, cote, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 218f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val cadreTexte = Rect()
        val px = IntArray(cote * cote)
        val r = ArrayList<Float>()
        year.forEachIndexed { rang, ch ->
            b.eraseColor(0)
            p.getTextBounds(year, 0, year.length, cadreTexte)
            c.drawText(ch.toString(), cote / 2f, cote / 2f - cadreTexte.exactCenterY(), p)
            b.getPixels(px, 0, cote, 0, 0, cote, cote)
            var rangee = 0
            var y = 4f
            while (y < cote) {
                var x = 4f + (rangee % 2) * PAS / 2f
                while (x < cote) {
                    if (Color.alpha(px[y.toInt() * cote + x.toInt()]) > 130) {
                        val k = r.size
                        r += show.yearScale * (x - cote / 2f) + (alea(k) - .5f) * 2.4f
                        r += show.yearScale * (y - cote / 2f) + (alea(k + 5000) - .5f) * 2.4f
                        r += alea(k + 900)
                        r += rang.toFloat()
                    }
                    x += PAS
                }
                y += PAS
                rangee++
            }
        }
        b.recycle()
        return r.toFloatArray()
    }

    // ── Le programme ─────────────────────────────────────────────────────────

    /**
     * Les tirs qui se voient à [t], fumée comprise : trois pour ouvrir, puis de chaque côté tant que
     * l'année est écrite, et le bouquet final dans tout le ciel.
     */
    private fun tirs(t: Float): List<Tir> {
        val l = ArrayList<Tir>(24)
        fun ajouter(f: Tir) { if (t > f.t - MONTEE_S - .05f && t < f.t + FUMEE_S) l += f }
        fun ouvrir(i: Int, t: Float, genre: Genre, a: Int, b: Int) =
            show.opening[i].let { ajouter(Tir(t, large * it.part + it.shift, it.y, it.r, genre, a, b, 901 + i)) }
        ouvrir(0, 1.35f, Genre.PIVOINE, ROUGE, OR)
        ouvrir(1, 1.8f, Genre.SAULE, OR, OR)
        ouvrir(2, 2.35f, Genre.PIVOINE, BLEU, ARGENT)
        var t0 = 4.3f
        var n = 1
        while (t0 < DERNIER_S && t0 < t + 2f) {
            val final = t0 > PLUIE_S + 1.6f
            val r = alea(n + 50)
            val genre = SUITE[(alea(n + 30) * SUITE.size).toInt() % SUITE.size]
            val (a, b) = PAIRES[(alea(n + 70) * PAIRES.size).toInt() % PAIRES.size]
            val x = if (final) 170f + (large - 340f) * r
                else show.sides[n % 2].let { large * it.part + it.shift + (large * it.spanPart + it.span) * r }
            ajouter(Tir(t0 + (alea(n) - .5f) * .3f, x, show.burstTop + show.burstSpan * alea(n + 90), (if (final) show.finaleRadius else show.burstRadius) + 48f * alea(n + 110), genre,
                if (genre.dore) OR else a, if (genre.dore) (if (alea(n + 12) > .5f) OR else ARGENT) else b, n))
            t0 += if (final) show.finaleEvery else show.burstEvery
            n++
        }
        return l
    }

    private fun tirer(g: Genre, s: Int): Etoiles {
        val xy = FloatArray(2 * g.n)
        val vie = FloatArray(g.n)
        val a = alea(s + 300) * 2f * PI.toFloat()
        val incline = .3f + alea(s + 600) * .4f
        for (i in 0 until g.n) {
            val r = alea(s * 31 + i)
            val q = alea(s * 57 + i + 400)
            var x: Float
            var y: Float
            var v = .93f + .1f * q
            when (g) {
                Genre.ANNEAU -> {
                    val b = i / g.n.toFloat() * 2f * PI.toFloat()
                    x = cos(b) * cos(a) - sin(b) * incline * sin(a)
                    y = cos(b) * sin(a) + sin(b) * incline * cos(a)
                    v = 1f
                }
                Genre.PALMIER -> {
                    val b = i / g.n.toFloat() * 2f * PI.toFloat() + r * .3f
                    x = cos(b)
                    y = sin(b) * .85f - .25f
                    v = .75f + .3f * q
                }
                // Une vraie sphère vue de loin : les étoiles se serrent vers le bord. Réparties en spirale
                // (angle d'or), à peine dérangées : au hasard, l'éclat a des trous. Prises dans le désordre,
                // elles couvrent toute la sphère même quand on n'en dessine qu'une partie.
                else -> {
                    val rang = (i * 47) % g.n
                    val h = (1f - (2f * rang + 1f + (r - .5f) * 1.6f) / g.n).coerceIn(-1f, 1f)
                    val b = rang * 2.39996f + (q - .5f) * .5f + a
                    x = cos(b) * sqrt(1f - h * h)
                    y = sin(b) * sqrt(1f - h * h)
                }
            }
            xy[2 * i] = x * v
            xy[2 * i + 1] = y * v
            vie[i] = g.vie * (.78f + .22f * r)
        }
        return Etoiles(xy, vie)
    }

    companion object {
        /** Hauteur de la scène, l'unité de tout le spectacle. */
        const val SCENE = 480f
        /** Hauteur du ciel dans la scène de 480 : le lac commence là. */
        const val HORIZON = 398f
        private const val MONTEE_S = 1.25f
        private const val FUMEE_S = 5f
        private const val ANNEE_S = 3.45f
        private const val ECART_S = .3f
        private const val PLUIE_S = 10f
        /** Dernier tir : tout est retombé quand la fenêtre se ferme. */
        private const val DERNIER_S = 17.4f
        private const val PAS = 7.6f
        /** Réduction de [Frame.glow]. */
        private const val PETIT = 8
        private const val RANGS = 8

        private const val OR = 0xFFC469
        private const val BLANC = 0xFFFAEE
        private const val ROUGE = 0xFF4842
        private const val VERT = 0x54E880
        private const val BLEU = 0x5C96FF
        private const val VIOLET = 0xC470FF
        private const val ARGENT = 0xD6E4FF
        private const val ORANGE = 0xFF8430
        private const val FUMEE = 0x96A4BE
        private val PAIRES = listOf(ROUGE to OR, BLEU to ARGENT, VERT to OR, VIOLET to ARGENT, ORANGE to ROUGE, ARGENT to BLEU)
        private val SUITE = arrayOf(Genre.PIVOINE, Genre.SAULE, Genre.CREPITE, Genre.ANNEAU, Genre.PIVOINE, Genre.PALMIER, Genre.CREPITE, Genre.PIVOINE)

        private fun melange(a: Int, b: Int, k: Float): Int {
            val q = k.coerceIn(0f, 1f)
            fun un(d: Int) = ((a shr d and 255) + ((b shr d and 255) - (a shr d and 255)) * q).toInt() shl d
            return un(16) or un(8) or un(0)
        }

        private fun couleur(rgb: Int, o: Float): Int = ((o.coerceIn(0f, 1f) * 255f).roundToInt() shl 24) or (rgb and 0xFFFFFF)
    }
}
