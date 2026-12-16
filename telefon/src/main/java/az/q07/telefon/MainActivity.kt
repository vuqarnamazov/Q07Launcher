package az.q07.telefon

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import az.q07.link.LinkEvent
import az.q07.link.LinkProtocol

/** Addım-addım qurma ekranı: hazır olan addım ✓ ilə göstərilir */
@SuppressLint("MissingPermission", "SetTextI18n")
class MainActivity : Activity() {
    private lateinit var box: LinearLayout
    private lateinit var st: Settings
    private lateinit var statusView: TextView
    private lateinit var journal: TextView
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        st = Settings(this)
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(32)) }
        setContentView(ScrollView(this).apply { addView(box); fitsSystemWindows = true })
    }

    override fun onResume() {
        super.onResume(); Listener.wake(this); draw()
        Sender.onStatus = { runOnUiThread { statusView.text = Sender.status; journal.text = Journal.text() } }
        box.postDelayed({ if (!isFinishing && Sender.onStatus != null) draw() }, 2000)      // xidmət qoşulubsa, ✓ görünsün
    }
    override fun onPause() { Sender.onStatus = null; super.onPause() }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) { super.onRequestPermissionsResult(r, p, g); draw() }

    private fun text(s: String, size: Float = 16f, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setPadding(0, dp(4), 0, dp(4)); if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun step(n: Int, title: String, done: Boolean, hint: String, button: String?, onClick: () -> Unit = {}) {
        box.addView(text((if (done) "✓  " else "$n.  ") + title, 18f, true).apply { setPadding(0, dp(18), 0, 0) })
        box.addView(text(hint, 15f))
        if (button != null) box.addView(Button(this).apply { text = button; isAllCaps = false; setOnClickListener { onClick() } },
            LinearLayout.LayoutParams(-1, -2))
    }

    private fun open(i: Intent): Boolean = runCatching { startActivity(i) }.isSuccess

    private fun draw() {
        box.removeAllViews()
        box.addView(text("Q07 Telefon", 26f, true))
        box.addView(text("Telefona gələn mesajları maşındakı Q07 Launcher-də göstərir və oradan yazdığınız cavabı göndərir. Ekran sönülü ola bilər."))

        val bt = Sender.canBluetooth(this)
        val devices = if (bt) runCatching { Sender.adapter(this)?.bondedDevices.orEmpty().toList() }.getOrDefault(emptyList()) else emptyList()
        val car = devices.firstOrNull { it.address == st.car }
        if (!bt) step(1, "Bluetooth icazəsi", false, "«Yaxındakı cihazlar» sualına «İcazə ver» deyin.", "İcazə ver") {
            if (Build.VERSION.SDK_INT >= 31) requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
        } else step(1, "Maşını seçin", car != null, car?.let { "Seçilib: ${it.name ?: it.address}" } ?: "Siyahıda yalnız Bluetooth ilə tanış edilmiş cihazlar görünür.",
            if (car == null) "Maşını seç" else "Dəyiş") {
            if (devices.isEmpty()) AlertDialog.Builder(this).setMessage("Bluetooth-u yandırın və telefonu əvvəlcə maşının öz Bluetooth menyusundan qoşun.").setPositiveButton("Oldu", null).show()
            else AlertDialog.Builder(this).setTitle("Hansı maşındır?").setItems(devices.map { it.name ?: it.address }.toTypedArray()) { _, i ->
                st.car = devices[i].address; Sender.disconnect(); draw()
            }.show()
        }

        step(2, "Maşındakı kodu yazın", st.code != null, "Maşında: dişli çarx → «Telefonu qoş (mesajlar)».", if (st.code == null) "Kodu yaz" else "Kodu dəyiş", ::askCode)

        val access = Listener.allowed(this)
        val works = access && Listener.instance != null
        step(3, "Bildirişlərə giriş", works,
            if (works) "Verilib və işləyir." else if (access) "İcazə var, amma telefon xidməti işə salmayıb, ona görə mesajlar tutulmur. «Aç» düyməsini basın, «Q07 Telefon»u söndürüb yenidən yandırın." else "Siyahıda «Q07 Telefon» yandırın. Açar bozdursa: aşağıdakı «Proqram haqqında» → sağ yuxarıda ⋮ → «Məhdudlaşdırılmış parametrlərə icazə ver», sonra qayıdıb yenidən sınayın.",
            if (works) null else "Aç") { open(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }

        val free = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        step(4, "Batareya məhdudiyyəti", free, if (free) "Götürülüb." else "Telefon proqramı yuxuya verməsin.", if (free) null else "Götür") {
            @SuppressLint("BatteryLife") val i = Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            if (!open(i)) open(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        if (Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")) step(5, "Xiaomi: avtomatik başlama", false,
            "Siyahıda «Q07 Telefon» yandırın. Bunu proqram özü yoxlaya bilmir, ona görə ✓ görünmür. Bu olmasa, Xiaomi proqramı bağlayır.", "Aç") {
            val mi = Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
            if (!open(mi)) appInfo()
        }

        box.addView(text("Yoxlama", 18f, true).apply { setPadding(0, dp(24), 0, 0) })
        statusView = text(Sender.status); box.addView(statusView)
        box.addView(text("Son bildirişlər (seçilmiş proqramlar):", 14f)); journal = text(Journal.text(), 14f); box.addView(journal)
        button("Maşına sınaq mesajı göndər") {
            Sender.test(this, LinkEvent.Message("sinaq", packageName, "Q07 Telefon", "Sınaq", "Salam! Telefon maşına qoşuldu.", System.currentTimeMillis()))
        }

        box.addView(text("Seçimlər", 18f, true).apply { setPadding(0, dp(24), 0, 0) })
        button("Hansı proqramlar göndərilsin", ::pickApps)
        box.addView(CheckBox(this).apply {
            text = "Bluetooth alınmasa, Wi-Fi ilə sına (telefon və maşın eyni Wi-Fi-da olmalıdır)"; isChecked = st.wifi
            setOnCheckedChangeListener { _, v -> st.wifi = v }
        })
        button("Proqram haqqında (sistem ayarı)") { appInfo() }
        box.addView(text("Mesajlar yalnız sizin maşına, şifrələnmiş göndərilir. Telefonda saxlanmır, internetə getmir. Təsdiq kodlarının özü göndərilmir.", 14f))
    }

    private fun button(s: String, f: () -> Unit) = box.addView(Button(this).apply { text = s; isAllCaps = false; setOnClickListener { f() } }, LinearLayout.LayoutParams(-1, -2))

    private fun appInfo() { open(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }

    private fun askCode() {
        val e = EditText(this).apply {
            hint = "XXXX-XXXX-XXXX"; textSize = 22f; isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val d = AlertDialog.Builder(this).setTitle("Maşındakı kod").setView(e).setPositiveButton("Yadda saxla", null).setNegativeButton("Ləğv et", null).create()
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { _: View ->
                val c = LinkProtocol.cleanCode(e.text.toString())
                if (c == null) e.error = "Kod 12 işarədir. 0, 1, O və I hərfləri olmur"
                else { st.code = c; Sender.disconnect(); d.dismiss(); draw() }
            }
        }
        d.show()
    }

    private fun pickApps() {
        val list = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.activityInfo.applicationInfo.loadLabel(packageManager).toString() }
            .distinctBy { it.first }.filter { it.first != packageName }
        val chosen = st.apps.toMutableSet()
        val sorted = list.sortedWith(compareBy({ it.first !in chosen }, { it.second.lowercase() }))
        AlertDialog.Builder(this).setTitle("Maşına göndərilsin")
            .setMultiChoiceItems(sorted.map { it.second }.toTypedArray(), BooleanArray(sorted.size) { sorted[it].first in chosen }) { _, i, on ->
                if (on) chosen += sorted[i].first else chosen -= sorted[i].first
            }.setPositiveButton("Yadda saxla") { _, _ -> st.apps = chosen; Sender.disconnect(); Sender.carArrived(this) }.setNegativeButton("Ləğv et", null).show()
    }
}
