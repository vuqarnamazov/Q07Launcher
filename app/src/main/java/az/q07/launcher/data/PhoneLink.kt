package az.q07.launcher.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.SharedPreferences
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import az.q07.link.LinkEvent
import az.q07.link.LinkProtocol
import az.q07.link.LinkReply
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.AEADBadTagException
import kotlin.concurrent.thread

data class PhoneLinkState(
    val code: String? = null,
    val bluetooth: String = "Yoxlanılır",
    val connected: Int = 0,
    val lastAt: Long = 0L,
    val wrongCode: Boolean = false
)

/**
 * Telefondakı «Q07 Telefon» köməkçisindən bildirişləri qəbul edir: əsas yol Bluetooth, ehtiyat Wi-Fi.
 * Kod yaradılmayıbsa heç nə işləmir. Gözləmə rejimi bloklanmış accept()-dir, prosessoru yükləmir.
 */
object PhoneLink {
    /** Telefondan gələn mesajların açarı bununla başlayır */
    const val PREFIX = "telefon:"
    private lateinit var prefs: SharedPreferences
    private lateinit var app: Context
    private val _state = MutableStateFlow(PhoneLinkState())
    val state: StateFlow<PhoneLinkState> = _state
    private val generation = AtomicInteger()
    private val open = java.util.Collections.synchronizedSet(mutableSetOf<Closeable>())
    private var nsd: NsdManager.RegistrationListener? = null
    /** Cavab qəbul edən telefonun açıq bağlantısı */
    @Volatile private var session: LinkProtocol.Session? = null
    private val sender = Executors.newSingleThreadExecutor { Thread(it, "q07-link-reply").apply { isDaemon = true } }

    /** Cavabı telefona ötürür; bağlantı yoxdursa və ya qırılıbsa [failed] çağırılır */
    fun reply(r: LinkReply, failed: () -> Unit) {
        sender.execute { if (runCatching { session!!.reply(r) }.isFailure) failed() }
    }

    @Synchronized
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("q07_phone_link", Context.MODE_PRIVATE)
        PhoneApps.init(app)
        restart()
    }

    /** Yeni kod əvvəlki telefonu ayırır */
    @Synchronized
    fun newCode() {
        prefs.edit().putString("code", LinkProtocol.newCode()).apply()
        MessagesRepo.clearPhone()
        PhoneApps.clear(forgetApps = false)
        restart()
    }

    @Synchronized
    fun forget() {
        prefs.edit().remove("code").apply()
        MessagesRepo.clearPhone()
        PhoneApps.clear(forgetApps = true)
        restart()
    }

    private fun update(f: (PhoneLinkState) -> PhoneLinkState) = synchronized(_state) { _state.value = f(_state.value) }

    private fun restart() {
        val gen = generation.incrementAndGet()
        synchronized(open) { open.toList() }.forEach { runCatching { it.close() } }
        nsd?.let { l -> runCatching { app.getSystemService(NsdManager::class.java).unregisterService(l) } }
        nsd = null
        val code = prefs.getString("code", null)
        _state.value = PhoneLinkState(code = code, bluetooth = if (code == null) "Söndürülüb" else "Yoxlanılır")
        if (code == null) return
        thread(name = "q07-link-bt", isDaemon = true) {
            val key = runCatching { LinkProtocol.key(code) }.getOrNull() ?: return@thread
            thread(name = "q07-link-lan", isDaemon = true) { lan(gen, key) }
            bluetooth(gen, key)
        }
    }

    private fun alive(gen: Int) = generation.get() == gen

    @SuppressLint("MissingPermission")
    private fun bluetooth(gen: Int, key: ByteArray) {
        while (alive(gen)) {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter == null) { update { it.copy(bluetooth = "Bu qurğuda proqramlara açıq deyil") }; return }
            if (!adapter.isEnabled) { update { it.copy(bluetooth = "Sönülüdür") }; Thread.sleep(15_000); continue }
            try {
                adapter.listenUsingRfcommWithServiceRecord("Q07 Launcher", LinkProtocol.SERVICE).use { server ->
                    open += server
                    if (!alive(gen)) return
                    update { it.copy(bluetooth = "Hazırdır" + (runCatching { adapter.name }.getOrNull()?.let { n -> " ($n)" } ?: "")) }
                    try {
                        while (alive(gen)) {
                            val s = server.accept()
                            serve(gen, key, s, s.inputStream, s.outputStream)
                        }
                    } finally { open -= server }
                }
            } catch (e: Exception) {
                if (!alive(gen)) return
                SelfDiag.log("phonelink", "Bluetooth: ${e.javaClass.simpleName} ${e.message}")
                update { it.copy(bluetooth = "Xəta: ${e.message ?: e.javaClass.simpleName}") }
                Thread.sleep(15_000)
            }
        }
    }

    private fun lan(gen: Int, key: ByteArray) {
        try {
            ServerSocket(0).use { server ->
                open += server
                if (!alive(gen)) return
                val l = object : NsdManager.RegistrationListener {
                    override fun onServiceRegistered(i: NsdServiceInfo?) {}
                    override fun onRegistrationFailed(i: NsdServiceInfo?, e: Int) {}
                    override fun onServiceUnregistered(i: NsdServiceInfo?) {}
                    override fun onUnregistrationFailed(i: NsdServiceInfo?, e: Int) {}
                }
                synchronized(this) {
                    if (!alive(gen)) return
                    nsd = l
                    runCatching {
                        app.getSystemService(NsdManager::class.java).registerService(NsdServiceInfo().apply {
                            serviceName = "Q07"; serviceType = LinkProtocol.LAN_TYPE; port = server.localPort
                        }, NsdManager.PROTOCOL_DNS_SD, l)
                    }.onFailure { SelfDiag.log("phonelink", "Wi-Fi elanı: ${it.message}") }
                }
                try {
                    while (alive(gen)) {
                        val s = server.accept()
                        s.keepAlive = true
                        serve(gen, key, s, s.getInputStream(), s.getOutputStream())
                    }
                } finally { open -= server }
            }
        } catch (e: Exception) {
            if (alive(gen)) SelfDiag.log("phonelink", "Wi-Fi: ${e.javaClass.simpleName} ${e.message}")
        }
    }

    private fun serve(gen: Int, key: ByteArray, s: Closeable, i: InputStream, o: OutputStream) {
        if (synchronized(open) { open.size } > 8) { runCatching { s.close() }; return }
        open += s
        thread(name = "q07-link-client", isDaemon = true) {
            var counted = false
            var mine: LinkProtocol.Session? = null
            try {
                LinkProtocol.serve(i, o, key) { e, ses ->
                    if (!alive(gen)) throw java.io.IOException("dayandırıldı")
                    if (!counted) { counted = true; update { it.copy(connected = it.connected + 1, wrongCode = false) } }
                    update { it.copy(lastAt = System.currentTimeMillis()) }
                    when (e) {
                        is LinkEvent.Message -> {
                            PhoneApps.received(e)
                            MessagesRepo.add(ChatMessage(PREFIX + e.key, e.pkg, e.app, e.sender, e.text, e.time))
                        }
                        is LinkEvent.Removed -> PhoneApps.read(e.key)
                        is LinkEvent.Hello -> { mine = ses; session = ses; PhoneApps.hello(e.pkgs) }
                        is LinkEvent.App -> PhoneApps.app(e)
                        is LinkEvent.ReplyResult -> PhoneApps.result(e)
                        LinkEvent.Ping -> Unit
                    }
                }
            } catch (e: AEADBadTagException) {
                if (alive(gen)) update { it.copy(wrongCode = true) }
            } catch (_: Exception) {
            } finally {
                runCatching { s.close() }
                open -= s
                if (mine != null && session === mine) session = null
                if (counted && alive(gen)) update { it.copy(connected = (it.connected - 1).coerceAtLeast(0)) }
            }
        }
    }
}
