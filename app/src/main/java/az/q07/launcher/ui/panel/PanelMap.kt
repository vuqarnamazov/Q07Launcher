package az.q07.launcher.ui.panel

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import az.q07.launcher.BuildConfig
import az.q07.launcher.data.AppSettings
import az.q07.launcher.modules.TripModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

/** Web Mercator: dünya 0..1 */
object Mercator {
    fun x(lon: Double) = (lon + 180) / 360
    fun y(lat: Double): Double {
        val r = lat.coerceIn(-85.0, 85.0) * PI / 180
        return (1 - ln(tan(r) + 1 / kotlin.math.cos(r)) / PI) / 2
    }
    fun lon(x: Double) = x * 360 - 180
    fun lat(y: Double) = atan(sinh(PI * (1 - 2 * y))) * 180 / PI
}

data class TileId(val z: Int, val x: Int, val y: Int)

/**
 * OpenStreetMap xəritə parçaları: yalnız ekranda görünənlər yüklənir, diskdə 30 gün saxlanır
 * (əvvəl getdiyiniz yerlər internetsiz də görünür). Diskdə ən çox ~150 MB tutur.
 */
object TileStore {
    private const val KEEP_MS = 30L * 24 * 3600 * 1000
    private const val MAX_FILES = 6000
    private val memory = LruCache<TileId, ImageBitmap>(80)
    private val gate = Semaphore(2)
    /** Testlərdə nümunə parça vermək üçün */
    internal var override: ((TileId) -> ImageBitmap?)? = null

    fun cached(id: TileId): ImageBitmap? = memory.get(id)

    suspend fun load(context: Context, id: TileId): ImageBitmap? {
        memory.get(id)?.let { return it }
        override?.let { f -> return f(id)?.also { memory.put(id, it) } }
        return gate.withPermit { withContext(Dispatchers.IO) { fetch(File(context.cacheDir, "osm"), id) } }
            ?.also { memory.put(id, it) }
    }

    private fun decode(f: File): ImageBitmap? = BitmapFactory.decodeFile(f.path)?.asImageBitmap()

    private fun fetch(dir: File, id: TileId): ImageBitmap? {
        val f = File(dir, "${id.z}_${id.x}_${id.y}.png")
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < KEEP_MS) decode(f)?.let { return it }
        return try {
            val c = URL("https://tile.openstreetmap.org/${id.z}/${id.x}/${id.y}.png").openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "Q07Launcher/${BuildConfig.VERSION_NAME} (+https://github.com/vuqarnamazov/Q07Launcher)")
            try {
                if (c.responseCode != 200) return if (f.exists()) decode(f) else null
                dir.mkdirs()
                val tmp = File.createTempFile("tile", null, dir)
                c.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                if (!tmp.renameTo(f)) tmp.delete()
            } finally { c.disconnect() }
            trim(dir)
            decode(f)
        } catch (e: Exception) {
            if (f.exists()) decode(f) else null       // internet yoxdur — köhnəsi də olar
        }
    }

    private var sinceTrim = 0
    private fun trim(dir: File) {
        if (++sinceTrim < 200) return
        sinceTrim = 0
        val all = dir.listFiles() ?: return
        if (all.size > MAX_FILES) all.sortedBy { it.lastModified() }.take(all.size - MAX_FILES * 3 / 4).forEach { it.delete() }
    }
}

@Stable
class MapState(lat: Double, lon: Double) {
    var cx by mutableDoubleStateOf(Mercator.x(lon))
    var cy by mutableDoubleStateOf(Mercator.y(lat))
    var zoom by mutableIntStateOf(15)
    /** Maşını izlə; barmaqla sürüşdürəndə dayanır */
    var follow by mutableStateOf(true)
    private var pinch = 1f

    fun zoomBy(d: Int) { zoom = (zoom + d).coerceIn(4, 18) }

    fun gesture(panX: Float, panY: Float, scale: Float, tilePx: Float) {
        val world = tilePx * 2.0.pow(zoom)
        if (panX != 0f || panY != 0f) {
            follow = false
            cx = (cx - panX / world).mod(1.0)
            cy = (cy - panY / world).coerceIn(0.0, 1.0)
        }
        pinch *= scale
        if (pinch > 1.6f) { zoomBy(1); pinch = 1f } else if (pinch < 0.62f) { zoomBy(-1); pinch = 1f }
    }

    fun center(lat: Double, lon: Double) { cx = Mercator.x(lon); cy = Mercator.y(lat) }
}

/** Gecə: rənglər tərsinə çevrilir, amma ton (yaşıl park, mavi su) qalır */
private val nightFilter = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    0.50f, -1.25f, -0.13f, 0f, 236f,
    -0.37f, -0.37f, -0.13f, 0f, 240f,
    -0.36f, -1.22f, 0.75f, 0f, 250f,
    0f, 0f, 0f, 1f, 0f
)))

@Composable
fun rememberMapState(): MapState {
    val city = AppSettings.city
    return remember { TripModule.last?.let { MapState(it.latitude, it.longitude) } ?: MapState(city.lat, city.lon) }
}

@Composable
fun PanelMap(state: MapState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val c = LocalPanel.current
    val density = LocalDensity.current
    val tilePx = with(density) { 220.dp.toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var loaded by remember { mutableStateOf<Map<TileId, ImageBitmap>>(emptyMap()) }
    val here = TripModule.last

    LaunchedEffect(here, state.follow) {
        if (state.follow && here != null) state.center(here.latitude, here.longitude)
    }

    fun visible(): List<TileId> {
        if (size == IntSize.Zero) return emptyList()
        val n = 1 shl state.zoom
        val px = state.cx * n
        val py = state.cy * n
        val hw = size.width / tilePx / 2.0
        val hh = size.height / tilePx / 2.0
        val out = ArrayList<TileId>()
        for (ty in floor(py - hh).toInt()..floor(py + hh).toInt()) {
            if (ty !in 0 until n) continue
            for (tx in floor(px - hw).toInt()..floor(px + hw).toInt()) out += TileId(state.zoom, tx, ty)
        }
        return out.sortedBy { (it.x + 0.5 - px).pow(2) + (it.y + 0.5 - py).pow(2) }
    }

    LaunchedEffect(state, tilePx) {
        snapshotFlow { visible() }.collectLatest { ids ->
            loaded = loaded.filterKeys { it in ids }
            ids.forEach { id ->
                if (id !in loaded) launch {
                    val real = id.copy(x = id.x.mod(1 shl id.z))
                    TileStore.load(context, real)?.let { loaded = loaded + (id to it) }
                }
            }
        }
    }

    Box(modifier.clipToBounds().onSizeChanged { size = it }) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(state, tilePx) {
                detectTransformGestures { _, pan, scale, _ -> state.gesture(pan.x, pan.y, scale, tilePx) }
            }
        ) {
            drawRect(if (c.dark) Color(0xFF18202E) else Color(0xFFE9E7E0))
            val n = 1 shl state.zoom
            val ox = this.size.width / 2.0 - state.cx * n * tilePx
            val oy = this.size.height / 2.0 - state.cy * n * tilePx
            loaded.forEach { (id, img) ->
                if (id.z != state.zoom) return@forEach
                val l = floor(ox + id.x * tilePx.toDouble()).toInt()
                val t = floor(oy + id.y * tilePx.toDouble()).toInt()
                val r = floor(ox + (id.x + 1) * tilePx.toDouble()).toInt()
                val b = floor(oy + (id.y + 1) * tilePx.toDouble()).toInt()
                drawImage(img, dstOffset = IntOffset(l, t), dstSize = IntSize(r - l, b - t),
                    colorFilter = if (c.dark) nightFilter else null)
            }
            if (here != null) {
                val p = Offset((ox + Mercator.x(here.longitude) * n * tilePx).toFloat(), (oy + Mercator.y(here.latitude) * n * tilePx).toFloat())
                val s = 15.dp.toPx()
                drawCircle(c.accent.copy(alpha = 0.22f), s * 2f, p)
                rotate(TripModule.bearing ?: 0f, p) {
                    val arrow = Path().apply {
                        moveTo(p.x, p.y - s); lineTo(p.x + s * 0.78f, p.y + s * 0.86f)
                        lineTo(p.x, p.y + s * 0.42f); lineTo(p.x - s * 0.78f, p.y + s * 0.86f); close()
                    }
                    drawPath(arrow, c.accent)
                    drawPath(arrow, Color.White, style = Stroke(2.5.dp.toPx()))
                }
            }
        }
        if (loaded.isEmpty()) Text(
            "Xəritə üçün internet lazımdır", fontSize = 16.sp, color = c.dim, modifier = Modifier.align(Alignment.Center)
        )
        Text("© OpenStreetMap", fontSize = 11.sp, color = c.dim,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 8.dp))
    }
}
