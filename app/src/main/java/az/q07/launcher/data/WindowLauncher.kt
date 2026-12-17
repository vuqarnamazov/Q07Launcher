package az.q07.launcher.data

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect

/**
 * Tətbiqləri ayrı pəncərələrdə (freeform) açır.
 * Q07-də freeform aktivdir (enable_freeform_support=1, force_resizable_activities=1 — yoxlanılıb 22.11.2026).
 * ActivityOptions.setLaunchBounds → sistem tətbiqi verilən çərçivədə pəncərə kimi açır.
 */
object WindowLauncher {
    enum class Area(val title: String) {
        FULL("Tam ekran"),
        BESIDE_DOCK("Launcher-in sağında"),
        LEFT_HALF("Sol yarıda"),
        RIGHT_HALF("Sağ yarıda"),
        CENTER("Ortada pəncərə")
    }

    /** Kompakt rejimdə launcher panelinin ekran eninə nisbəti */
    const val DOCK_FRACTION = 0.26f

    /** 2-ci səhifədə dock-un sağ kənarı (ekran px) — tətbiq bunun sağında açılır */
    @Volatile var dockRightPx: Int = 0

    fun bounds(context: Context, area: Area): Rect? {
        val dm = context.resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        return when (area) {
            Area.FULL -> null
            // zavodun öz çərçivəsi kimi: üst zolaq 112px, alt iqlim zolağından yuxarı, sağda 32px boşluq
            Area.BESIDE_DOCK -> Rect(
                if (dockRightPx > 0) dockRightPx else (w * DOCK_FRACTION).toInt(),
                (h * 0.07f).toInt(), w - (w * 0.0125f).toInt(), (h * 0.88f).toInt()
            )
            Area.LEFT_HALF -> Rect(0, 0, w / 2, h)
            Area.RIGHT_HALF -> Rect(w / 2, 0, w, h)
            Area.CENTER -> Rect((w * 0.15f).toInt(), (h * 0.08f).toInt(), (w * 0.85f).toInt(), (h * 0.92f).toInt())
        }
    }

    /**
     * Changan sistemi (services.jar, ActivityStarter.isStartFullScreen) kənar tətbiqləri tam ekran açır,
     * yalnız «freeform siyahısındakı» paketləri pəncərədə açır. Siyahıya əlavə etmək üçün sistemin öz
     * IWindowManager.setApplicationFullScreenForRuntime(paket, true) metodu var (zavod launcher-i istifadə edir).
     * Qeyd: siyahı yenidən yüklənmədə sıfırlanır — hər açılışda yenidən çağırılır.
     */
    private val registered = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    @Volatile var freeformWorks: Boolean? = null
        private set

    fun registerFreeform(pkg: String): Boolean {
        SidePanel.panelPackages.add(pkg)
        lastLaunchAt = android.os.SystemClock.elapsedRealtime()
        if (pkg in registered) return true
        val ok = setFreeform(pkg, true)
        freeformWorks = ok
        if (ok) registered += pkg
        return ok
    }

    /** Proqram tam ekran açılmalıdır: pəncərə siyahısından çıxır, sol panel göstərilmir */
    fun unregisterFreeform(pkg: String) {
        SidePanel.panelPackages.remove(pkg)
        registered -= pkg
        setFreeform(pkg, false)
    }

    private fun setFreeform(pkg: String, on: Boolean): Boolean = runCatching {
        val wms = org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(Class.forName("android.view.WindowManagerGlobal"), null, "getWindowManagerService")
        org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(
            Class.forName("android.view.IWindowManager"), wms, "setApplicationFullScreenForRuntime", pkg, on
        )
        android.util.Log.i("Q07WIN", "$pkg pəncərə=$on")
        true
    }.getOrElse { android.util.Log.w("Q07WIN", "$pkg pəncərə=$on alınmadı: $it"); false }

    /**
     * 1.90 launcher-in özünü də pəncərə siyahısına salmışdı: sistem onu ekranın sağ hissəsinə sıxır.
     * (Siyahıdakı proqramın ölçüsünü sistem özü qoyur — 664,112-2528,1408; verilən çərçivə nəzərə alınmır.)
     * Siyahıdan çıxarır və launcher pəncərədə qalıbsa tam ekranda yenidən açır.
     */
    fun restoreSelf(a: android.app.Activity) {
        if (!a.isInMultiWindowMode) return
        setFreeform(a.packageName, false)
        val p = a.getSharedPreferences("q07_window", Context.MODE_PRIVATE)
        if (System.currentTimeMillis() - p.getLong("restored", 0) < 60_000) return      // dövrəyə düşməsin
        p.edit().putLong("restored", System.currentTimeMillis()).commit()
        val app = a.applicationContext
        a.finishAndRemoveTask()
        app.startActivity(Intent(app, az.q07.launcher.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Son pəncərə açılışı — bu zaman sistem zavod launcher-ini arxaya özü gətirir, HomeGuard toxunmamalıdır */
    @Volatile var lastLaunchAt = 0L

    fun launch(context: Context, component: ComponentName, area: Area): Boolean {
        lastLaunchAt = android.os.SystemClock.elapsedRealtime()
        if (area != Area.FULL) registerFreeform(component.packageName) else unregisterFreeform(component.packageName)
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (area == Area.FULL) intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val b = bounds(context, area)
        return try {
            if (b != null) {
                val opts = ActivityOptions.makeBasic().setLaunchBounds(b)
                forceMode(opts, 5)
                context.startActivity(intent, opts.toBundle())
            } else {
                // əvvəl pəncərədə açılmış tapşırıq da tam ekrana qayıtsın
                context.startActivity(intent, ActivityOptions.makeBasic().also { forceMode(it, 1) }.toBundle())
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Tətbiqin köhnə tam ekran tapşırığı varsa, sistem bounds-u nəzərə almır.
     * Gizli setLaunchWindowingMode ilə rejim məcbur edilir: 5 — pəncərə, 1 — tam ekran.
     */
    private fun forceMode(opts: ActivityOptions, mode: Int) {
        runCatching {
            org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(
                ActivityOptions::class.java, opts, "setLaunchWindowingMode", mode
            )
        }.onFailure { android.util.Log.w("Q07WIN", "windowing mode: $it") }
    }

    /** Launcher-dən adi açılış: kompakt rejimdə tətbiq launcher-in sağında pəncərədə açılır */
    fun defaultArea(): Area = Area.FULL
}
