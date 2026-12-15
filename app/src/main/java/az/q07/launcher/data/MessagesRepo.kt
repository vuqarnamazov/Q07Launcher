package az.q07.launcher.data

import android.app.Notification
import android.app.PendingIntent
import android.content.pm.PackageManager
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class ChatMessage(
    val key: String,
    val pkg: String,
    val app: String,
    val sender: String,
    val text: String,
    val time: Long,
    val open: PendingIntent? = null
)

/** Google Maps-in naviqasiya bildirişindən növbəti manevr */
data class NextTurn(val key: String, val title: String, val text: String)

/** Maşındakı messencerlərin bildirişləri. Yalnız RAM-da saxlanır. */
object MessagesRepo {
    private const val MAPS = "com.google.android.apps.maps"
    private const val MAX = 20
    private val messengers = setOf(
        "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
        "com.whatsapp", "com.whatsapp.w4b", "com.viber.voip", "com.facebook.orca",
        "com.instagram.android", "com.google.android.apps.messaging", "com.android.mms",
        "com.samsung.android.messaging", "com.tencent.mm", "com.discord", "org.thoughtcrime.securesms"
    )

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages
    private val _turn = MutableStateFlow<NextTurn?>(null)
    val turn: StateFlow<NextTurn?> = _turn

    @Synchronized
    fun reset(list: List<StatusBarNotification>, pm: PackageManager) {
        // telefondan gələnlər bu siyahıya aid deyil — qalsın
        _messages.value = _messages.value.filter { it.key.startsWith(PhoneLink.PREFIX) }
        _turn.value = null
        list.sortedBy { it.postTime }.forEach { posted(it, pm) }
    }

    @Synchronized
    fun posted(sbn: StatusBarNotification, pm: PackageManager) {
        val n = sbn.notification ?: return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().trim()
        if (sbn.packageName == MAPS) {
            if (sbn.isOngoing && title.isNotEmpty()) _turn.value = NextTurn(sbn.key, title, text)
            return
        }
        if (sbn.packageName !in messengers || sbn.isOngoing) return
        // qrup başlığı eyni mesajı ikinci dəfə göstərir
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (title.isEmpty() && text.isEmpty()) return
        val label = runCatching {
            pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault(sbn.packageName)
        add(ChatMessage(sbn.key, sbn.packageName, label, title, text, sbn.postTime, n.contentIntent))
    }

    @Synchronized
    internal fun add(m: ChatMessage) {
        _messages.value = (listOf(m) + _messages.value.filterNot { it.key == m.key }).sortedByDescending { it.time }.take(MAX)
    }

    @Synchronized
    fun clearPhone() { _messages.value = _messages.value.filterNot { it.key.startsWith(PhoneLink.PREFIX) } }

    @Synchronized
    fun removed(key: String) {
        if (_messages.value.any { it.key == key }) _messages.value = _messages.value.filterNot { it.key == key }
        if (_turn.value?.key == key) _turn.value = null
    }
}
