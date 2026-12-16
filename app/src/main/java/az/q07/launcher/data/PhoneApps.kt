package az.q07.launcher.data

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import az.q07.link.LinkEvent
import az.q07.link.LinkReply
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** Telefondakı proqram: maşında xanaya qoyula bilər */
data class PhoneApp(val pkg: String, val label: String, val icon: ImageBitmap?)

enum class LineState { RECEIVED, SENDING, SENT, FAILED }
data class ChatLine(val text: String, val time: Long, val state: LineState, val id: Long = 0L, val error: String = "")
data class ChatThread(
    val key: String, val pkg: String, val app: String, val title: String,
    val lines: List<ChatLine>, val unread: Int, val canReply: Boolean
) { val time: Long get() = lines.lastOrNull()?.time ?: 0L }

/**
 * Telefondakı proqramlar və onların yazışmaları.
 * Diskdə yalnız proqramların adı və ikonu qalır; mesajlar RAM-dadır, launcher bağlananda silinir.
 */
object PhoneApps {
    private const val SLOT = "telefon:"
    private const val MAX_THREADS = 30
    private const val MAX_LINES = 40
    private lateinit var dir: File
    private val main = Handler(Looper.getMainLooper())
    private val ids = AtomicLong(System.currentTimeMillis())
    private val _apps = MutableStateFlow<List<PhoneApp>>(emptyList())
    val apps: StateFlow<List<PhoneApp>> = _apps
    private val _threads = MutableStateFlow<List<ChatThread>>(emptyList())
    val threads: StateFlow<List<ChatThread>> = _threads
    /** Vidjetdən seçilmiş yazışma; əsas ekran onu açıb sıfırlayır */
    val openRequest = mutableStateOf<ChatThread?>(null)

    fun slot(pkg: String) = SLOT + pkg
    fun pkgOf(slot: String): String? = slot.takeIf { it.startsWith(SLOT) }?.removePrefix(SLOT)

    @Synchronized
    fun init(context: Context) {
        if (::dir.isInitialized) return
        dir = File(context.filesDir, "phone_apps").apply { mkdirs() }
        runCatching {
            val a = JSONArray(File(dir, "list.json").takeIf { it.exists() }?.readText() ?: "[]")
            _apps.value = List(a.length()) { i ->
                val o = a.getJSONObject(i); val p = o.getString("pkg")
                PhoneApp(p, o.getString("label"), icon(runCatching { iconFile(p).readBytes() }.getOrNull()))
            }
        }
    }

    private fun iconFile(pkg: String) = File(dir, pkg.filter { it.isLetterOrDigit() || it == '.' || it == '_' } + ".png")
    private fun icon(b: ByteArray?): ImageBitmap? =
        b?.takeIf { it.isNotEmpty() }?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }

    private fun save() = runCatching {
        File(dir, "list.json").writeText(JSONArray().apply { _apps.value.forEach { put(JSONObject().put("pkg", it.pkg).put("label", it.label)) } }.toString())
    }

    @Synchronized
    fun hello(pkgs: List<String>) {
        _apps.value.filter { it.pkg !in pkgs }.forEach { iconFile(it.pkg).delete() }
        _apps.value = _apps.value.filter { it.pkg in pkgs }
        save()
    }

    @Synchronized
    fun app(e: LinkEvent.App) {
        if (e.icon.isNotEmpty()) runCatching { iconFile(e.pkg).writeBytes(e.icon) }
        val old = _apps.value.firstOrNull { it.pkg == e.pkg }
        _apps.value = (_apps.value.filterNot { it.pkg == e.pkg } + PhoneApp(e.pkg, e.label, icon(e.icon) ?: old?.icon)).sortedBy { it.label.lowercase() }
        save()
    }

    @Synchronized
    fun received(m: LinkEvent.Message) {
        val old = _threads.value.firstOrNull { it.key == m.key }
        // təkrar qoşulanda telefon gözləyən bildirişləri yenidən göndərir
        if (old != null && old.lines.any { it.state == LineState.RECEIVED && it.text == m.text && it.time == m.time }) return
        put(
            (old ?: ChatThread(m.key, m.pkg, m.app, m.sender, emptyList(), 0, m.canReply)).let {
                it.copy(title = m.sender.ifBlank { m.app }, canReply = m.canReply, unread = it.unread + 1,
                    lines = (it.lines + ChatLine(m.text, m.time, LineState.RECEIVED)).takeLast(MAX_LINES))
            }
        )
    }

    private fun put(t: ChatThread) {
        _threads.value = (listOf(t) + _threads.value.filterNot { it.key == t.key }).sortedByDescending { it.time }.take(MAX_THREADS)
    }

    @Synchronized
    private fun edit(key: String, f: (ChatThread) -> ChatThread) {
        _threads.value = _threads.value.map { if (it.key == key) f(it) else it }
    }

    /** Maşında açıldı və ya telefonda oxundu */
    fun read(key: String) {
        if (_threads.value.any { it.key == key && it.unread > 0 }) edit(key) { it.copy(unread = 0) }
        MessagesRepo.removed(PhoneLink.PREFIX + key)
    }

    @Synchronized
    fun clear(forgetApps: Boolean) {
        _threads.value = emptyList()
        if (forgetApps) hello(emptyList())
    }

    private fun mark(id: Long, from: LineState, state: LineState, error: String = "") = synchronized(this) {
        _threads.value = _threads.value.map { t ->
            if (t.lines.none { it.id == id && it.state == from }) t
            else t.copy(lines = t.lines.map { if (it.id == id) it.copy(state = state, error = error) else it })
        }
    }

    fun reply(key: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val id = ids.incrementAndGet()
        edit(key) { it.copy(unread = 0, lines = (it.lines + ChatLine(clean, System.currentTimeMillis(), LineState.SENDING, id)).takeLast(MAX_LINES)) }
        MessagesRepo.removed(PhoneLink.PREFIX + key)
        PhoneLink.reply(LinkReply(id, key, clean)) { mark(id, LineState.SENDING, LineState.FAILED, "Telefon qoşulu deyil, cavab getmədi") }
        main.postDelayed({ mark(id, LineState.SENDING, LineState.FAILED, "Telefondan təsdiq gəlmədi. Göndərilib-göndərilmədiyini telefonda yoxlayın") }, 20_000)
    }

    /** Gec gələn təsdiq də qəbul olunur */
    fun result(r: LinkEvent.ReplyResult) {
        val state = if (r.error.isEmpty()) LineState.SENT else LineState.FAILED
        mark(r.id, LineState.SENDING, state, r.error)
        if (state == LineState.SENT) mark(r.id, LineState.FAILED, state)
    }
}
