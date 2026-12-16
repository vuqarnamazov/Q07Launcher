package az.q07.launcher.data

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import az.q07.launcher.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Waze-i əsas ekrandakı xəritə vidjetinin yerində göstərir.
 *
 * Changan sistemi pəncərə (freeform) proqramının arxasına öz əsas ekranını qoyur, adi tam ekran proqramı gizlədir.
 * Ona görə launcher özü də pəncərə rejiminə keçir, Waze onun üstündə vidjet ölçüsündə açılır.
 * Launcher-ə toxunanda öndəki Waze itməsin deyə launcher pəncərəsi həmin vaxt fokus almır.
 */
object WazeEmbed {
    const val WAZE = "com.waze"
    private const val TAG = "Q07WAZE"

    /** İstifadəçi Waze-i xəritədə görmək istəyir */
    var wanted by mutableStateOf(false)
        private set
    /** Waze indi vidjetin üstündədir */
    var shown by mutableStateOf(false)
        private set
    /** Vidjetin ekrandakı yeri, px */
    @Volatile var area: Rect? = null

    private val scope = MainScope()
    private var job: Job? = null
    private var covered = false
    private val opens = ArrayDeque<Long>()

    private fun note(s: String) { Log.i(TAG, s); SelfDiag.log("waze", s) }

    fun installed(c: Context) = c.packageManager.getLaunchIntentForPackage(WAZE) != null
    fun want() { opens.clear(); wanted = true }

    fun close(a: Activity) {
        wanted = false
        toFront(a)
    }

    fun fullScreen(a: Activity) {
        wanted = false; shown = false
        focusable(a, true)
        a.packageManager.getLaunchIntentForPackage(WAZE)?.component?.let { WindowLauncher.launch(a, it, WindowLauncher.Area.FULL) }
    }

    /** [cover]: menyu, dialoq və ya başqa səhifə açıqdır — launcher Waze-in önündə olmalıdır */
    fun sync(a: Activity, cover: Boolean) {
        covered = cover
        if (!wanted || job?.isActive == true) return
        if (cover) { if (shown) toFront(a) } else job = scope.launch { show(a) }
    }

    private fun focusable(a: Activity, yes: Boolean) {
        val f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (yes) a.window.clearFlags(f) else a.window.addFlags(f)
    }

    private fun options(r: Rect) = ActivityOptions.makeBasic().setLaunchBounds(r).also { WindowLauncher.forceFreeform(it) }.toBundle()

    private fun self(a: Context) = Intent(a, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Launcher-in indiki görünən sahəsi: üst və alt zavod zolaqlarının arası */
    private fun frame(a: Activity): Rect {
        val m = a.windowManager.currentWindowMetrics
        val i = m.windowInsets.getInsets(WindowInsets.Type.systemBars())
        return Rect(m.bounds.left + i.left, m.bounds.top + i.top, m.bounds.right - i.right, m.bounds.bottom - i.bottom)
    }

    private fun toFront(a: Activity) {
        shown = false
        focusable(a, true)
        WindowLauncher.lastLaunchAt = SystemClock.elapsedRealtime()
        runCatching { a.startActivity(self(a).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), options(frame(a))) }
    }

    private fun fail(a: Context, why: String) {
        note("alınmadı: $why")
        wanted = false; shown = false
        QuickActions.toast(a, "Waze xəritə yerində açılmadı, geniş pəncərədə açılır")
        QuickActions.launchPackage(a, WAZE)
    }

    private suspend fun show(a: Activity) {
        val now = SystemClock.elapsedRealtime()
        while (opens.isNotEmpty() && now - opens.first() > 12_000) opens.removeFirst()
        if (opens.size >= 3) { note("dövrə: dayandırıldı"); wanted = false; focusable(a, true); return }
        opens.addLast(now)

        if (!WindowLauncher.registerFreeform(a.packageName) || !WindowLauncher.registerFreeform(WAZE)) return fail(a, "freeform siyahısı")
        if (!a.isInMultiWindowMode) {
            val f = frame(a)
            note("launcher pəncərə rejiminə keçir: $f")
            runCatching { a.startActivity(self(a), options(f)) }
            delay(900)
            if (!a.isInMultiWindowMode) {
                // açıq tapşırığın rejimi dəyişmədi: yeni tapşırıqda açılır, yeni ekran işi özü davam etdirir
                if (restarted) return fail(a, "launcher tam ekranda qaldı")
                restarted = true
                note("launcher yenidən açılır")
                val app = a.applicationContext
                val o = options(f)
                a.finishAndRemoveTask()
                app.startActivity(self(app), o)
                return
            }
        }
        restarted = false
        delay(150)
        val r = area ?: return fail(a, "vidjetin yeri bilinmir")
        val i = a.packageManager.getLaunchIntentForPackage(WAZE) ?: return fail(a, "Waze yoxdur")
        if (covered) return
        note("Waze açılır: $r")
        WindowLauncher.lastLaunchAt = SystemClock.elapsedRealtime()
        focusable(a, false)
        shown = true
        runCatching { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options(r)) }.onFailure { focusable(a, true); return fail(a, "$it") }
        delay(2500)
        if (!AppVisibility.visible) { focusable(a, true); return fail(a, "sistem launcher-i gizlətdi") }
        note("hazırdır")
        if (covered && wanted) toFront(a)
    }
    private var restarted = false
}
