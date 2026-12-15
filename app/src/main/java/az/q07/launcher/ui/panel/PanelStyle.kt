package az.q07.launcher.ui.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import az.q07.launcher.data.AppSettings
import az.q07.launcher.data.City
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/** Panelin rəngləri: gecə və gündüz. Vurğu rəngi Ayarlardan gəlir. */
data class PanelColors(
    val dark: Boolean,
    val glass: Color, val inner: Color, val line: Color,
    val text: Color, val dim: Color, val accent: Color,
    val good: Color, val warn: Color
) {
    /** Vurğu rənginin üstündəki yazı / işarə */
    val onAccent: Color get() = Color(0xFF08121F)
}

val LocalPanel = staticCompositionLocalOf { panelColors(true) }

fun panelColors(dark: Boolean): PanelColors = if (dark) PanelColors(
    dark = true,
    glass = Color(0xB80D1424), inner = Color(0x1FFFFFFF), line = Color(0x2EFFFFFF),
    text = Color(0xFFF3F6FB), dim = Color(0xFFB4BFD2), accent = AppSettings.accentColor,
    good = Color(0xFF45D6A0), warn = Color(0xFFFFB648)
) else PanelColors(
    dark = false,
    glass = Color(0xDBFBFCFE), inner = Color(0x12102038), line = Color(0x24102038),
    text = Color(0xFF121A28), dim = Color(0xFF47546A), accent = lerp(AppSettings.accentColor, Color(0xFF0A3A78), 0.30f),
    good = Color(0xFF0B7F57), warn = Color(0xFFA85A00)
)

/** Günəşin üfüqdən hündürlüyü, dərəcə (təxmini; gecə/gündüz keçidi üçün kifayətdir) */
fun sunAltitude(city: City, millis: Long): Double {
    val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
    val day = c.get(Calendar.DAY_OF_YEAR)
    val hour = c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60.0
    val r = PI / 180
    val b = 2 * PI * (day - 81) / 364.0
    val equation = 9.87 * sin(2 * b) - 7.53 * cos(b) - 1.5 * sin(b)      // dəqiqə
    val decl = 23.45 * sin(2 * PI * (284 + day) / 365.0) * r
    val angle = 15 * (hour + city.lon / 15 + equation / 60 - 12) * r
    return asin(sin(city.lat * r) * sin(decl) + cos(city.lat * r) * cos(decl) * cos(angle)) / r
}

@Composable
fun rememberPanelDark(): Boolean {
    val city = AppSettings.city
    val sunDown by produceState(sunAltitude(city, System.currentTimeMillis()) < -0.8, city) {
        while (true) { value = sunAltitude(city, System.currentTimeMillis()) < -0.8; delay(120_000) }
    }
    return when (AppSettings.panelMode) { "dark" -> true; "light" -> false; else -> sunDown }
}

private val cardShape = RoundedCornerShape(22.dp)

fun Modifier.glass(c: PanelColors): Modifier =
    clip(cardShape).background(c.glass).border(1.dp, c.line, cardShape)

/** Dağ silsiləsinin hündürlük xətti: 0..1 */
private fun ridge(x: Float, seed: Float, sharp: Float): Float {
    val a = sin(x * 5.1f + seed) * 0.42f + sin(x * 11.7f + seed * 2.3f) * 0.24f
    val b = kotlin.math.abs(sin(x * 23f * sharp + seed * 1.7f)) * 0.20f + sin(x * 47f * sharp + seed) * 0.05f
    return (0.5f + (a + b) * 0.55f).coerceIn(0f, 1f)
}

/**
 * Fon: dağ silsiləsi və yol. Şəkil faylı yoxdur — bir dəfə çəkilib yadda qalır,
 * ölçü və ya gecə/gündüz dəyişməyincə yenidən hesablanmır.
 */
fun Modifier.panelScene(dark: Boolean): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val sky = if (dark) Brush.verticalGradient(
        0f to Color(0xFF0A1022), 0.30f to Color(0xFF1C2145), 0.46f to Color(0xFF5A3A5C), 0.56f to Color(0xFFC9704F), 1f to Color(0xFF1A1522)
    ) else Brush.verticalGradient(
        0f to Color(0xFF7FB2E0), 0.34f to Color(0xFFBBD7EC), 0.56f to Color(0xFFFBE6C8), 1f to Color(0xFFE5E9E4)
    )
    // uzaqdan yaxına: (başlanğıc y, amplituda, rəng, toxum, itilik)
    val far = if (dark) Color(0xFF4A3553) else Color(0xFF9DB6CB)
    val near = if (dark) Color(0xFF080D18) else Color(0xFF466072)
    val layers = List(5) { i ->
        val t = i / 4f
        val base = h * (0.60f + 0.10f * i)
        val amp = h * (0.26f - 0.028f * i)
        val p = Path().apply {
            moveTo(0f, h)
            var x = 0f
            while (x <= w + 4f) { lineTo(x, base - amp * ridge(x / w, 1.3f + i * 2.1f, 1f - t * 0.45f)); x += 4f }
            lineTo(w, h); close()
        }
        p to lerp(far, near, t)
    }
    val stars = if (dark) List(90) { i ->
        val rx = ((i * 7919) % 1000) / 1000f
        val ry = ((i * 6151) % 1000) / 1000f
        Triple(Offset(rx * w, ry * h * 0.34f), 0.8f + (i % 3) * 0.5f, 0.25f + (i % 5) * 0.11f)
    } else emptyList()
    val orb = Offset(w * 0.74f, h * (if (dark) 0.52f else 0.22f))
    val glow = Brush.radialGradient(
        listOf(if (dark) Color(0x66FFB27A) else Color(0x99FFF6DC), Color.Transparent), orb, h * 0.42f
    )
    onDrawBehind {
        drawRect(sky)
        stars.forEach { (o, r, a) -> drawCircle(Color.White.copy(alpha = a), r, o) }
        drawRect(glow, topLeft = Offset.Zero, size = Size(w, h))
        layers.forEach { (p, c) -> drawPath(p, c) }
    }
}
