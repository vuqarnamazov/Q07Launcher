package az.q07.launcher.ui.panel

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Vidjet növləri. sizes: icazə verilən ölçülər (sütun × sətir), birincisi standartdır */
enum class PanelWidget(val title: String, val hint: String, val sizes: List<Pair<Int, Int>>) {
    MAP("Xəritə", "OpenStreetMap, yeriniz, marşrut düyməsi", listOf(4 to 3, 3 to 4, 4 to 4, 3 to 3, 3 to 2, 2 to 2)),
    SPEED("Sürət", "Sürət, ötürücü, batareya və yürüş", listOf(2 to 2, 3 to 2, 2 to 3)),
    MUSIC("Musiqi", "Çalan mahnı və düymələr", listOf(3 to 1, 4 to 2, 3 to 2, 4 to 1, 2 to 2)),
    MESSAGES("Mesajlar", "Maşındakı messencerlərdən son mesaj", listOf(2 to 1, 2 to 2, 3 to 1, 3 to 2)),
    CLOCK("Saat", "Saat və tarix", listOf(1 to 1, 2 to 1, 2 to 2)),
    WEATHER("Hava", "İndiki hava və proqnoz", listOf(1 to 1, 2 to 1, 2 to 2)),
    ROUTE("Marşrut", "Növbəti dönüş, Ev və İş", listOf(4 to 1, 3 to 1, 2 to 1, 2 to 2)),
    TRIP("Səfər", "Yolda vaxt, məsafə, orta sürət", listOf(2 to 1, 3 to 1, 1 to 1)),
    CONTROLS("Sürüş rejimi", "Enerji, sürüş və enerji bərpası", listOf(4 to 2, 3 to 2)),
    TYRES("Təkərlər", "Dörd təkərin təzyiqi", listOf(2 to 2, 2 to 1)),
    CAR("Maşın", "Batareya, yürüş və temperatur", listOf(1 to 1, 2 to 1)),
    APPS("Son proqramlar", "Ən son açdıqlarınız", listOf(4 to 2, 3 to 1, 4 to 1, 2 to 2, 2 to 1)),
    ASSISTANT("Assistent", "Gemini-ni açır", listOf(1 to 1, 2 to 1));
}

data class Placed(val type: PanelWidget, val x: Int, val y: Int, val w: Int, val h: Int) {
    fun overlaps(o: Placed) = x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h
}

/** Şəbəkə qaydaları — ekrandan asılı deyil, ayrıca test olunur */
object PanelGrid {
    const val COLS = 6
    const val ROWS = 4
    const val SCREENS = 3

    val defaults: List<List<Placed>> = listOf(
        // 1. Yol
        listOf(
            Placed(PanelWidget.CLOCK, 0, 0, 1, 1), Placed(PanelWidget.WEATHER, 1, 0, 1, 1),
            Placed(PanelWidget.SPEED, 0, 1, 2, 2), Placed(PanelWidget.MESSAGES, 0, 3, 2, 1),
            Placed(PanelWidget.MAP, 2, 0, 4, 3), Placed(PanelWidget.MUSIC, 2, 3, 3, 1),
            Placed(PanelWidget.ASSISTANT, 5, 3, 1, 1)
        ),
        // 2. Sürüş
        listOf(
            Placed(PanelWidget.SPEED, 0, 0, 2, 2), Placed(PanelWidget.ROUTE, 2, 0, 4, 1),
            Placed(PanelWidget.TRIP, 2, 1, 2, 1), Placed(PanelWidget.WEATHER, 4, 1, 2, 1),
            Placed(PanelWidget.CONTROLS, 0, 2, 4, 2), Placed(PanelWidget.TYRES, 4, 2, 2, 2)
        ),
        // 3. Media
        listOf(
            Placed(PanelWidget.MUSIC, 0, 0, 4, 2), Placed(PanelWidget.MESSAGES, 4, 0, 2, 2),
            Placed(PanelWidget.APPS, 0, 2, 4, 2), Placed(PanelWidget.CLOCK, 4, 2, 2, 1),
            Placed(PanelWidget.CAR, 4, 3, 1, 1), Placed(PanelWidget.ASSISTANT, 5, 3, 1, 1)
        )
    )

    fun fits(list: List<Placed>, p: Placed, ignore: Placed? = null): Boolean =
        p.x >= 0 && p.y >= 0 && p.x + p.w <= COLS && p.y + p.h <= ROWS &&
            list.none { it != ignore && it.overlaps(p) }

    /** Köçür: boş yerə qoyur; eyni ölçülü vidjetin üstünə düşsə yerlərini dəyişir; olmasa null */
    fun move(list: List<Placed>, from: Placed, x: Int, y: Int): List<Placed>? {
        val to = from.copy(x = x, y = y)
        if (fits(list, to, from)) return list.map { if (it == from) to else it }
        val other = list.firstOrNull { it != from && it.x == x && it.y == y && it.w == from.w && it.h == from.h } ?: return null
        return list.map { if (it == from) to else if (it == other) other.copy(x = from.x, y = from.y) else it }
    }

    /** Növbəti sığan ölçü; başqa ölçü sığmırsa null */
    fun resize(list: List<Placed>, p: Placed): List<Placed>? {
        val sizes = p.type.sizes
        val start = sizes.indexOf(p.w to p.h)
        for (i in 1..sizes.size) {
            val (w, h) = sizes[(start + i).mod(sizes.size)]
            if (w == p.w && h == p.h) continue
            val q = p.copy(w = w, h = h)
            if (fits(list, q, p)) return list.map { if (it == p) q else it }
        }
        return null
    }

    /** Yeni vidjeti ilk boş yerə qoyur (böyük ölçüdən kiçiyə) */
    fun add(list: List<Placed>, type: PanelWidget): List<Placed>? {
        for ((w, h) in type.sizes.sortedByDescending { it.first * it.second })
            for (y in 0..ROWS - h) for (x in 0..COLS - w) {
                val p = Placed(type, x, y, w, h)
                if (fits(list, p)) return list + p
            }
        return null
    }

    fun encode(screens: List<List<Placed>>): String =
        screens.joinToString("|") { s -> s.joinToString(";") { "${it.type.name},${it.x},${it.y},${it.w},${it.h}" } }

    /** Pozulmuş və ya üst-üstə düşən yazılar atılır; ekran sayı düz deyilsə standart qayıdır */
    fun decode(text: String?): List<List<Placed>> {
        val parts = text?.split("|") ?: return defaults
        if (parts.size != SCREENS) return defaults
        return parts.map { s ->
            s.split(";").filter { it.isNotBlank() }.fold(emptyList()) { acc, item ->
                val f = item.split(",")
                val type = PanelWidget.entries.firstOrNull { it.name == f[0] }
                val n = f.drop(1).mapNotNull { it.toIntOrNull() }
                if (type == null || n.size != 4 || (n[2] to n[3]) !in type.sizes) acc
                else Placed(type, n[0], n[1], n[2], n[3]).let { if (fits(acc, it)) acc + it else acc }
            }
        }
    }
}

/** Vidjetlərin yeri — yadda saxlanır */
object PanelStore {
    private var prefs: SharedPreferences? = null
    var screens by mutableStateOf(PanelGrid.defaults)
        private set

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences("q07_panel", Context.MODE_PRIVATE)
        screens = PanelGrid.decode(prefs?.getString("screens", null))
    }

    fun set(screen: Int, list: List<Placed>) {
        screens = screens.mapIndexed { i, old -> if (i == screen) list else old }
        prefs?.edit()?.putString("screens", PanelGrid.encode(screens))?.apply()
    }
}
