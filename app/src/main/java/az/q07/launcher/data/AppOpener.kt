package az.q07.launcher.data

import android.content.Context
import androidx.compose.runtime.mutableStateOf

/** Proqram açılanda: tam ekran, yoxsa solda launcher paneli qalsın */
enum class OpenMode(val title: String, val area: WindowLauncher.Area) {
    FULL("Tam ekran", WindowLauncher.Area.FULL),
    PANEL("Sol panel qalsın", WindowLauncher.Area.BESIDE_DOCK)
}

object AppOpener {
    /** Seçim pəncərəsi gözləyən proqram */
    val asking = mutableStateOf<AppEntry?>(null)

    private fun prefs(c: Context) = c.getSharedPreferences("q07_open_mode", Context.MODE_PRIVATE)
    fun mode(c: Context, pkg: String): OpenMode? = prefs(c).getString(pkg, null)?.let { n -> OpenMode.entries.firstOrNull { it.name == n } }
    /** null — hər dəfə soruş */
    fun remember(c: Context, pkg: String, m: OpenMode?) = prefs(c).edit().apply { if (m == null) remove(pkg) else putString(pkg, m.name) }.apply()

    fun reset(c: Context) = prefs(c).edit().clear().apply()

    fun open(c: Context, app: AppEntry) {
        val m = mode(c, app.packageName)
        if (m == null) asking.value = app else AppRepository.launch(c, app, m.area)
    }
}
