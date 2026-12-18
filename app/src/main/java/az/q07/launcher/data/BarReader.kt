package az.q07.launcher.data

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import java.util.concurrent.Executors

/**
 * Üst zolağı saniyədə bir dəfə oxuyur: ekranın şəkli alınır, yalnız yuxarı sol künc (700×96) baxılır,
 * şəkil dərhal silinir — heç yerə yazılmır və göndərilmir.
 * Yalnız launcher və ya sol panel görünəndə işləyir.
 */
class BarReader(private val service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val px = IntArray(W * H)
    private val ocr by lazy { BarOcr(listOf(Typeface.DEFAULT, Typeface.DEFAULT_BOLD).flatMap(::templates)) }
    private var last: BarReading? = null
    private var failed = 0

    private val tick = object : Runnable {
        override fun run() {
            main.postDelayed(this, 1100)
            if (!AppVisibility.visible && !SidePanel.showing) return
            runCatching { service.takeScreenshot(Display.DEFAULT_DISPLAY, io, callback) }.onFailure { fail("${it.message}") }
        }
    }

    private val callback = object : AccessibilityService.TakeScreenshotCallback {
        override fun onSuccess(s: AccessibilityService.ScreenshotResult) {
            val buffer = s.hardwareBuffer
            try {
                val hw = Bitmap.wrapHardwareBuffer(buffer, s.colorSpace) ?: return
                val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
                hw.recycle()
                if (soft == null) return
                val ok = soft.width >= W && soft.height >= H
                if (ok) soft.getPixels(px, 0, W, 0, 0, W, H)
                soft.recycle()
                val r = (if (ok) ocr.read(px, W, H) else null) ?: return
                if (r != last) { last = r; Log.i("Q07TEL", "zolaq: $r") }
                VehicleTelemetryReader.fromBar(r)
            } catch (t: Throwable) {
                fail(t.toString())
            } finally {
                buffer.close()
            }
        }
        override fun onFailure(errorCode: Int) = fail("kod $errorCode")
    }

    private fun fail(why: String) { if (failed++ < 5) Log.w("Q07TEL", "zolaq oxunmadı: $why") }

    fun start() { main.removeCallbacks(tick); main.post(tick) }
    fun stop() { main.removeCallbacks(tick); io.shutdown() }

    /** Nümunə simvollar maşının öz şrifti ilə çəkilir */
    private fun templates(face: Typeface): List<BarOcr.Glyph> {
        val n = 160
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = 96f; color = Color.WHITE }
        return "0123456789kPRND".map { ch ->
            val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            Canvas(b).drawText(ch.toString(), 30f, 120f, p)
            val a = IntArray(n * n); b.getPixels(a, 0, n, 0, 0, n, n); b.recycle()
            fun on(x: Int, y: Int) = BarOcr.luma(a[y * n + x]) > 128
            val xs = (0 until n).filter { x -> (0 until n).any { on(x, it) } }
            val ys = (0 until n).filter { y -> (0 until n).any { on(it, y) } }
            BarOcr.glyph(ch, xs.last() - xs.first() + 1, ys.last() - ys.first() + 1) { x, y -> on(x + xs.first(), y + ys.first()) }
        }
    }

    private companion object { const val W = 700; const val H = 96 }
}
