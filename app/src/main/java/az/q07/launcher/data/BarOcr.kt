package az.q07.launcher.data

import kotlin.math.abs

/** Zavodun üst zolağından oxunanlar; oxunmayan sahə null */
data class BarReading(val gear: String?, val speed: Int?, val range: Int?, val battery: Int?)

/**
 * Üst zolağın şəklindən ötürmə, sürət və batareyanı tanıyır. Android-ə bağlı deyil (JVM-də yoxlanır).
 * Simvollar [glyphs] nümunələri ilə müqayisə olunur; əmin olmayanda dəyər verilmir.
 */
class BarOcr(private val glyphs: List<Glyph>) {
    class Glyph(val ch: Char, val cells: FloatArray, val aspect: Float)
    private class Box(val l: Int, val t: Int, val r: Int, val b: Int) { val w get() = r - l; val h get() = b - t }

    /** [px] — ekranın sol yuxarı küncü (ARGB), eni [w] ≥ 630, hündürlüyü [h] ≥ 80 */
    fun read(px: IntArray, w: Int, h: Int): BarReading? {
        if (w < 630 || h < 80) return null
        val bg = background(px, w) ?: return null
        val ink = BooleanArray(w * h) { abs(luma(px[it]) - bg) > 90 }
        fun boxes(x0: Int, x1: Int, y0: Int, y1: Int) = boxes(ink, w, x0, x1, y0, y1)

        val gear = boxes(20, 130, 8, 80).firstOrNull()?.takeIf { it.h in 36..60 && it.w in 20..60 }
            ?.let { match(ink, w, it, "PRND", 0.17f) }?.toString()

        // Sürətin rəqəmləri «km/h» yazısından hündürdür
        val sp = boxes(212, 445, 8, 80).filter { it.h in 34..60 && it.w >= 8 }
        val speed = sp.takeIf { it.size in 1..3 }?.let { number(ink, w, it) }?.takeIf { it <= 260 }

        // Elektrik məsafəsi: nişan, rəqəmlər, «km»
        val digits = ArrayList<Box>(); var unit = false
        for (b in boxes(448, 625, 24, 60)) {
            if (b.w > b.h) { if (digits.isEmpty()) continue else break }
            if (b.h < 18) break
            if (match(ink, w, b, "0123456789k", 0.17f) == 'k') { unit = true; break }
            digits.add(b)
        }
        val range = digits.takeIf { unit && it.size in 1..4 }?.let { number(ink, w, it) }
        return BarReading(gear, speed, range, level(px, w, h, bg))
    }

    /** Batareya zolağı: rəngli hissə / bütöv uzunluq */
    private fun level(px: IntArray, w: Int, h: Int, bg: Int): Int? {
        val y = 71
        if (y >= h) return null
        fun lit(x: Int) = px[y * w + x].let { abs(luma(it) - bg) > 10 || sat(it) > 60 }
        val s = (430..480).firstOrNull { lit(it) } ?: return null
        var e = s; while (e < 625 && lit(e)) e++
        if (e - s !in 120..190) return null
        var f = s; while (f < e && sat(px[y * w + f]) > 60) f++
        return Math.round((f - s) * 100f / (e - s)).coerceIn(0, 100)
    }

    /** Zolağın fonu birrəngli olmalıdır — başqa ekran (kamera, film) oxunmasın */
    private fun background(px: IntArray, w: Int): Int? {
        val v = IntArray(60) { luma(px[4 * w + 10 + it * 10]) }
        v.sort()
        return v[30].takeIf { v[57] - v[2] < 24 }
    }

    private fun number(ink: BooleanArray, w: Int, bs: List<Box>): Int? {
        val s = StringBuilder()
        for (b in bs) s.append(match(ink, w, b, "0123456789", 0.17f) ?: return null)
        return s.toString().toIntOrNull()
    }

    private fun boxes(ink: BooleanArray, w: Int, x0: Int, x1: Int, y0: Int, y1: Int): List<Box> {
        val out = ArrayList<Box>(); var s = -1
        for (x in x0..x1) {
            val on = x < x1 && (y0 until y1).any { ink[it * w + x] }
            if (on && s < 0) s = x
            if (!on && s >= 0) {
                val rows = (y0 until y1).filter { y -> (s until x).any { ink[y * w + it] } }
                out.add(Box(s, rows.first(), x, rows.last() + 1)); s = -1
            }
        }
        return out
    }

    private fun match(ink: BooleanArray, w: Int, b: Box, allowed: String, limit: Float): Char? {
        val g = glyph('?', b.w, b.h) { x, y -> ink[(b.t + y) * w + b.l + x] }
        val best = HashMap<Char, Float>()
        for (t in glyphs) {
            if (t.ch !in allowed) continue
            var d = 0f
            for (i in t.cells.indices) { val q = t.cells[i] - g.cells[i]; d += q * q }
            d = d / t.cells.size + 0.5f * abs(t.aspect - g.aspect)
            if (d < (best[t.ch] ?: 9f)) best[t.ch] = d
        }
        val top = best.entries.sortedBy { it.value }
        val a = top.firstOrNull() ?: return null
        return a.key.takeIf { a.value < limit && (top.size < 2 || top[1].value - a.value > 0.012f) }
    }

    companion object {
        private const val GW = 10
        private const val GH = 14

        fun luma(c: Int) = ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10
        private fun sat(c: Int): Int {
            val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
            return maxOf(r, g, b) - minOf(r, g, b)
        }

        /** Simvolu sabit ölçülü şəbəkəyə gətirir */
        fun glyph(ch: Char, w: Int, h: Int, on: (Int, Int) -> Boolean): Glyph {
            val c = FloatArray(GW * GH)
            for (gy in 0 until GH) for (gx in 0 until GW) {
                var n = 0
                for (sy in 0 until 4) for (sx in 0 until 4)
                    if (on(((gx + (sx + 0.5f) / 4) * w / GW).toInt(), ((gy + (sy + 0.5f) / 4) * h / GH).toInt())) n++
                c[gy * GW + gx] = n / 16f
            }
            return Glyph(ch, c, w.toFloat() / h)
        }
    }
}
