package az.q07.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 2-ci səhifədən açılan proqramın SOLUNDA launcher menyusunu saxlayan yan panel.
 * Changan sistemi üçüncü tərəf tətbiqləri həmişə tam ekran açır (freeform yalnız zavod tətbiqlərinə),
 * ona görə panel xüsusi imkan qatı kimi proqramın üstündə, solda göstərilir.
 */
object SidePanel {
    /** 2-ci səhifədən açılmış paketlər — bunlar önə gələndə panel görünür */
    val panelPackages = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    @Volatile var showing = false
        private set

    private var view: View? = null
    private var lpRef: WindowManager.LayoutParams? = null
    private var fullHeight = 0
    private var panelTop = 0
    private val main = Handler(Looper.getMainLooper())
    private var ticker: Runnable? = null

    @Volatile private var lastPkg: String? = null

    /** Launcher-dən açılmış tətbiq hazırda sağda freeform pəncərədə görünürmü */
    fun freeformOnTop(service: DriveModeService): Boolean = runCatching {
        val r = android.graphics.Rect()
        service.windows.any { w ->
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) return@any false
            w.getBoundsInScreen(r)
            val p = w.root?.packageName?.toString()
            p != null && p != service.packageName && p in panelPackages && r.left > 100
        }
    }.getOrDefault(false)

    fun onForeground(service: DriveModeService, pkg: String) {
        if (pkg != "com.android.systemui" && !pkg.startsWith("com.incall.apps.hmi")) lastPkg = pkg
        when {
            // freeform açılanda launcher-in özünün də hadisəsi gəlir — pəncərə hələ sağdadırsa panel qalır
            pkg == service.packageName || pkg == FactoryBridge.HOME ->
                if (freeformOnTop(service)) show(service) else hide(service)
            // Changan freeform pəncərəsi açılanda sistem arxadakı launcher-i gizlədir (səth silinir, sol tərəf qara qalır),
            // ona görə sol panel həmişə xüsusi imkan qatı kimi çəkilir
            pkg in panelPackages -> show(service)
            pkg == "com.android.systemui" || pkg.startsWith("com.incall.apps.hmi") -> Unit
            else -> if (!freeformOnTop(service)) hide(service)
        }
    }

    /** Pəncərələr dəyişəndə (freeform bağlandı/açıldı) paneli yenilə */
    fun onWindowsChanged(service: DriveModeService) {
        if (freeformOnTop(service)) { show(service); fitAboveKeyboard(service); return }
        if (showing && lastPkg !in panelPackages) hide(service) else fitAboveKeyboard(service)
    }

    /**
     * Klaviatura (sistem IME pəncərəsi) bütün en boyu açılır — panel onun üstünü örtməsin deyə
     * klaviatura görünəndə panel qısalır (klaviaturanın üstündə bitir), bağlananda əvvəlki ölçüyə qayıdır.
     */
    fun fitAboveKeyboard(service: DriveModeService) {
        val v = view ?: return
        val lp = lpRef ?: return
        val imeTop = runCatching {
            val r = android.graphics.Rect()
            service.windows.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                ?.let { it.getBoundsInScreen(r); r.top }
        }.getOrNull()
        val target = if (imeTop != null && imeTop < panelTop + fullHeight) (imeTop - panelTop - 8).coerceAtLeast(0) else fullHeight
        if (lp.height == target) return
        lp.height = target
        v.visibility = if (target < 120) View.INVISIBLE else View.VISIBLE
        runCatching { (service.getSystemService(Context.WINDOW_SERVICE) as WindowManager).updateViewLayout(v, lp) }
    }

    /** Paneldə «Tam ekran» düyməsi üçün: hazırda sağda açıq olan proqram */
    private fun openApp(service: DriveModeService): String? = runCatching {
        val r = android.graphics.Rect()
        service.windows.firstNotNullOfOrNull { w ->
            w.getBoundsInScreen(r)
            w.root?.packageName?.toString()?.takeIf { r.left > 100 && it in panelPackages }
        }
    }.getOrNull()

    private fun component(c: Context, pkg: String) = c.packageManager.getLaunchIntentForPackage(pkg)?.component

    fun show(service: DriveModeService) {
        if (view != null) return
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val screen = android.graphics.Point().also { @Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(it) }
        // Sistem sağdakı pəncərəni 2560×1600 ekranda həmişə 664,112-2528,1408 yerinə qoyur; panel onun solunu tutur
        val k = screen.x / 2560f
        val margin = (20 * k).toInt()
        val width = (664 * k).toInt() - margin * 2
        val top = (112 * k).toInt()
        val height = (1296 * k).toInt()
        val s = width / 300f // panel daxili miqyas
        fun px(v: Int) = (v * s).toInt()
        fun card(color: Long, radius: Int) = GradientDrawable().apply { setColor(color.toInt()); cornerRadius = radius * s }
        fun label(size: Int, color: Long = 0xFFFFFFFF, bold: Boolean = false) = TextView(service).apply {
            setTextColor(color.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_PX, size * s); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END; if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        fun column(vararg v: View) = LinearLayout(service).apply { orientation = LinearLayout.VERTICAL; v.forEach { addView(it) } }
        fun gap(v: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(v) }

        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(14), px(14), px(14))
            background = card(0xFF10151F, 18).apply { setStroke(2, 0x33FFFFFF) }
        }

        // saat və sürət
        val clock = label(40, bold = true)
        val date = label(13, 0xFF9AA4B2)
        val speed = label(40, bold = true).apply { gravity = Gravity.END }
        val gear = label(13, 0xFF9AA4B2).apply { gravity = Gravity.END }
        root.addView(LinearLayout(service).apply {
            addView(column(clock, date), LinearLayout.LayoutParams(0, -2, 1f))
            addView(column(speed, gear), LinearLayout.LayoutParams(-2, -2))
        })

        // musiqi
        val title = label(16, bold = true)
        val artist = label(13, 0xFF9AA4B2)
        fun key(icon: Int, about: String, f: () -> Unit) = ImageView(service).apply {
            setImageResource(icon); contentDescription = about; setColorFilter(0xFFFFFFFF.toInt())
            setPadding(px(10), px(10), px(10), px(10)); background = card(0xFF263042, 24)
            setOnClickListener { runCatching(f) }
        }
        val play = key(android.R.drawable.ic_media_play, "Oxut və ya dayandır") { MediaRepo.togglePlay() }
        val music = column(title, artist).apply { setPadding(px(12), px(10), px(12), px(10)); background = card(0xFF1A2130, 14) }
        music.addView(LinearLayout(service).apply {
            gravity = Gravity.CENTER
            val control = { f: (android.media.session.MediaController.TransportControls) -> Unit -> { MediaRepo.state.value.controller?.transportControls?.let(f); Unit } }
            listOf(
                key(android.R.drawable.ic_media_previous, "Əvvəlki", control { it.skipToPrevious() }), play,
                key(android.R.drawable.ic_media_next, "Növbəti", control { it.skipToNext() })
            ).forEach { addView(it, LinearLayout.LayoutParams(px(44), px(44)).apply { marginStart = px(8); marginEnd = px(8) }) }
        }, gap(8))
        root.addView(music, gap(12))

        // xanalardakı proqramlar
        val list = LinearLayout(service).apply { orientation = LinearLayout.VERTICAL }
        val pm = service.packageManager
        for (slot in LauncherPrefs.dockSlots.take(AppSettings.dockSlotCount)) {
            val cmp = ComponentName.unflattenFromString(slot) ?: continue
            val name = runCatching { pm.getActivityInfo(cmp, 0).loadLabel(pm).toString() }.getOrNull() ?: continue
            val row = LinearLayout(service).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(10), px(8), px(10), px(8)); background = card(0xFF1A2130, 14)
                // panel açıqdırsa, növbəti proqram da sağda açılır
                setOnClickListener { WindowLauncher.launch(service, cmp, WindowLauncher.Area.BESIDE_DOCK) }
            }
            row.addView(ImageView(service).apply { setImageDrawable(runCatching { pm.getActivityIcon(cmp) }.getOrNull()) }, LinearLayout.LayoutParams(px(34), px(34)))
            row.addView(label(16).apply { text = LauncherPrefs.displayLabel(slot, name); setPadding(px(12), 0, 0, 0) })
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(7) })
        }
        root.addView(ScrollView(service).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = px(12) })

        fun button(t: String, color: Long, f: () -> Unit) = label(16, bold = true).apply {
            text = t; gravity = Gravity.CENTER; setPadding(0, px(13), 0, px(13)); background = card(color, 14)
            setOnClickListener { runCatching(f) }
        }
        root.addView(button("Tam ekran", 0xFF263042) {
            val cmp = openApp(service)?.let { component(service, it) }
            if (cmp != null) { hide(service); WindowLauncher.launch(service, cmp, WindowLauncher.Area.FULL) }
        }, gap(8))
        root.addView(button("Q07 Launcher", 0xFF2D6BFF) {
            hide(service)
            service.startActivity(Intent(service, az.q07.launcher.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }, gap(8))

        val lp = WindowManager.LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = margin; y = top }
        if (runCatching { wm.addView(root, lp) }.isFailure) return
        view = root
        lpRef = lp; fullHeight = height; panelTop = top
        fitAboveKeyboard(service)
        showing = true
        MediaRepo.acquire(service)

        val fmtT = SimpleDateFormat("HH:mm", Locale.ROOT)
        val fmtD = SimpleDateFormat("d MMMM, EEEE", Locale("az"))
        val r = object : Runnable {
            override fun run() {
                val now = Date()
                clock.text = fmtT.format(now); date.text = fmtD.format(now)
                val t = VehicleTelemetryReader.state.value
                val o = ObdMonitor.state.value
                speed.text = (t.speedKmh ?: o.values["speed"]?.takeIf { o.connected })?.toInt()?.toString() ?: "–"
                gear.text = listOfNotNull("km/saat", t.gear, (t.batteryPercent ?: o.values["soc"]?.toInt())?.let { "$it%" }).joinToString("  ")
                val m = MediaRepo.state.value
                title.text = if (m.active) m.title else "Musiqi yoxdur"
                artist.text = m.artist
                play.setImageResource(if (m.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
                main.postDelayed(this, 1000)
            }
        }
        ticker = r; r.run()
    }

    fun hide(service: DriveModeService) {
        val v = view ?: return
        view = null; showing = false; lpRef = null
        ticker?.let { main.removeCallbacks(it) }; ticker = null
        MediaRepo.release()
        runCatching { (service.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v) }
    }
}
