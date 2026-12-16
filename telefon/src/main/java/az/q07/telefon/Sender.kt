package az.q07.telefon

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import az.q07.link.LinkEvent
import az.q07.link.LinkProtocol
import az.q07.link.LinkReply
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Ayarlar. Mesaj mətnləri heç vaxt yazılmır. */
class Settings(context: Context) {
    private val p: SharedPreferences = context.applicationContext.getSharedPreferences("q07_telefon", Context.MODE_PRIVATE)
    var car: String? get() = p.getString("car", null); set(v) = p.edit().putString("car", v).apply()
    var code: String? get() = p.getString("code", null); set(v) = p.edit().putString("code", v).apply()
    var wifi: Boolean get() = p.getBoolean("wifi", false); set(v) = p.edit().putBoolean("wifi", v).apply()
    var apps: Set<String>
        get() = p.getStringSet("apps", null) ?: DEFAULT_APPS
        set(v) = p.edit().putStringSet("apps", v).apply()

    companion object {
        val DEFAULT_APPS = setOf(
            "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
            "com.whatsapp", "com.whatsapp.w4b", "com.viber.voip", "com.facebook.orca", "com.instagram.android",
            "com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging"
        )
    }
}

/** Maşına göndərən tək növbə: bir bağlantı açıq qalır, qırılanda növbəti hadisədə yenidən qurulur. */
@SuppressLint("MissingPermission")
object Sender {
    private val work = Executors.newSingleThreadScheduledExecutor { Thread(it, "q07-sender").apply { isDaemon = true } }
    private val watchdog = Executors.newSingleThreadScheduledExecutor { Thread(it, "q07-watchdog").apply { isDaemon = true } }
    private var link: LinkProtocol.Client? = null
    private var socket: Closeable? = null
    private var cachedKey: Pair<String, ByteArray>? = null
    @Volatile var status: String = "Hələ qoşulmayıb"; private set
    @Volatile var onStatus: (() -> Unit)? = null

    private fun say(s: String) { status = s; onStatus?.invoke() }

    fun canBluetooth(c: Context) = Build.VERSION.SDK_INT < 31 ||
        c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun adapter(c: Context): BluetoothAdapter? = c.getSystemService(BluetoothManager::class.java)?.adapter

    /** Maşın indi Bluetooth ilə qoşuludurmu. Sistem cavab vermirsə «bəli» sayılır — cəhd özü göstərər. */
    private fun near(d: BluetoothDevice): Boolean =
        runCatching { BluetoothDevice::class.java.getMethod("isConnected").invoke(d) as Boolean }.getOrDefault(true)

    fun send(c: Context, e: LinkEvent, done: (Boolean) -> Unit = {}) {
        val a = c.applicationContext
        work.execute { val ok = runCatching { deliver(a, e, false) }.getOrDefault(false); done(ok); onStatus?.invoke() }
    }

    /** Düymə ilə sınaq: maşın uzaqda görünsə belə cəhd edir */
    fun test(c: Context, e: LinkEvent) { val a = c.applicationContext; work.execute { drop(); say("Qoşulur…"); runCatching { deliver(a, e, true) } } }

    fun disconnect() { work.execute { drop(); oldCar = false } }

    /** Maşındakı launcher 1.88-dirsə «Hello»nu tanımır: onda yalnız mesajlar gedir, cavab olmur */
    private var oldCar = false
    private var arrival: ScheduledFuture<*>? = null

    /** Maşına minəndə: launcher hələ açılmamış ola bilər, ona görə bir neçə dəfə cəhd edilir */
    fun carArrived(c: Context) { val a = c.applicationContext; work.execute { arrive(a) } }

    private fun arrive(a: Context) {
        arrival?.cancel(false)
        fun attempt(i: Int) {
            val waits = longArrayOf(4, 15, 30, 60, 120)
            if (i >= waits.size) return
            arrival = work.schedule({
                if (runCatching { deliver(a, LinkEvent.Ping, false) }.getOrDefault(false)) Listener.instance?.waiting().orEmpty().forEach { runCatching { deliver(a, it, false) } }
                else attempt(i + 1)
            }, waits[i], TimeUnit.SECONDS)
        }
        attempt(0)
    }

    /** Maşın bağlantını qırdı (məsələn, launcher yenidən açıldı): yaxındadırsa özü qayıdır ki, cavab kanalı açıq qalsın */
    private fun lost(a: Context, s: Closeable) = work.execute { if (socket === s) { drop(); say("Bağlantı qırıldı"); arrive(a) } }

    private fun answer(a: Context, r: LinkReply) = work.execute {
        val error = Listener.instance?.reply(r.key, r.text) ?: "Telefonda bildirişlərə giriş sönülüdür"
        runCatching { deliver(a, LinkEvent.ReplyResult(r.id, error), false) }
    }

    /** Kodu yoxlayır, sonra proqramların siyahısını və ikonlarını göndərir */
    private fun greet(c: Context, l: LinkProtocol.Client) {
        l.send(LinkEvent.Ping)
        if (oldCar) return
        val pm = c.packageManager
        val apps = Settings(c).apps.mapNotNull { p -> runCatching { pm.getApplicationInfo(p, 0) }.getOrNull() }
        try { l.send(LinkEvent.Hello(apps.map { it.packageName })) } catch (e: Exception) { oldCar = true; throw e }
        apps.forEach { i -> l.send(LinkEvent.App(i.packageName, i.loadLabel(pm).toString(), runCatching { icon(i.loadIcon(pm)) }.getOrDefault(ByteArray(0)))) }
    }

    private fun icon(d: Drawable): ByteArray {
        val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 96, 96); d.draw(Canvas(b))
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun open(c: Context, s: Closeable, i: InputStream, o: OutputStream, key: ByteArray): LinkProtocol.Client {
        val a = c.applicationContext
        return LinkProtocol.Client(i, o, key, onReply = { answer(a, it) }, onClosed = { lost(a, s) })
    }

    private fun drop() { runCatching { socket?.close() }; socket = null; link = null }

    private fun <T> guarded(s: Closeable, seconds: Long, block: () -> T): T {
        val bomb = watchdog.schedule({ runCatching { s.close() } }, seconds, TimeUnit.SECONDS)
        try { return block() } finally { bomb.cancel(false) }
    }

    private fun deliver(c: Context, e: LinkEvent, force: Boolean): Boolean {
        for (attempt in 0..1) {
            val reused = link != null
            val wasOld = oldCar
            try {
                val l = link ?: (connect(c, force) ?: return false).also { n -> guarded(socket!!, 30) { greet(c, n) } }
                guarded(socket!!, 10) { l.send(e) }
                say("Qoşulub, son göndərmə: " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date()))
                return true
            } catch (x: Exception) {
                // maşın cavab verib, amma ilk kadrı açmayıb → kod uyğun deyil
                val refused = link != null
                val old = oldCar
                drop()
                if (!reused && old && !wasOld) continue      // köhnə launcher: «Hello»suz yenidən
                if (!reused) {
                    say(if (refused) "Maşın cavab verdi, amma kodu qəbul etmədi. Kodu yoxlayın" else "Maşına qoşulmadı. Maşında Q07 Launcher açıq olmalıdır")
                    return false
                }      // köhnə bağlantı qırılmışdısa bir dəfə yenidən
            }
        }
        return false
    }

    private fun connect(c: Context, force: Boolean): LinkProtocol.Client? {
        val st = Settings(c)
        val code = st.code ?: run { say("Kod yazılmayıb"); return null }
        val key = cachedKey?.takeIf { it.first == code }?.second ?: LinkProtocol.key(code).also { cachedKey = code to it }
        var error: Exception? = null
        val device = st.car?.takeIf { canBluetooth(c) }?.let { mac -> runCatching { adapter(c)?.takeIf { it.isEnabled }?.getRemoteDevice(mac) }.getOrNull() }
        if (device != null && (force || near(device))) try {
            val s = device.createRfcommSocketToServiceRecord(LinkProtocol.SERVICE)
            socket = s
            return guarded(s, 15) { s.connect(); open(c, s, s.inputStream, s.outputStream, key) }.also { link = it }
        } catch (x: Exception) { drop(); error = x }
        if (st.wifi) try {
            val at = findCar(c)
            if (at != null) {
                val s = Socket(); socket = s
                return guarded(s, 8) { s.connect(at, 4000); open(c, s, s.getInputStream(), s.getOutputStream(), key) }.also { link = it }
            }
        } catch (x: Exception) { drop(); error = x }
        if (error != null) throw error
        if (device == null && !st.wifi) say("Maşın seçilməyib və ya Bluetooth sönülüdür")
        return null
    }

    @Suppress("DEPRECATION")
    private fun findCar(c: Context): InetSocketAddress? {
        val nsd = c.getSystemService(NsdManager::class.java)
        val done = CountDownLatch(1)
        var found: InetSocketAddress? = null
        val l = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(i: NsdServiceInfo) = runCatching {
                nsd.resolveService(i, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo?, e: Int) {}
                    override fun onServiceResolved(i: NsdServiceInfo) { found = InetSocketAddress(i.host, i.port); done.countDown() }
                })
            }.let { }
            override fun onDiscoveryStarted(t: String?) {}
            override fun onDiscoveryStopped(t: String?) {}
            override fun onServiceLost(i: NsdServiceInfo?) {}
            override fun onStartDiscoveryFailed(t: String?, e: Int) { done.countDown() }
            override fun onStopDiscoveryFailed(t: String?, e: Int) {}
        }
        nsd.discoverServices(LinkProtocol.LAN_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
        done.await(5, TimeUnit.SECONDS)
        runCatching { nsd.stopServiceDiscovery(l) }
        return found
    }
}
