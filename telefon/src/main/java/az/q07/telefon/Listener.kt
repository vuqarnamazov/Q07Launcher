package az.q07.telefon

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import az.q07.link.LinkEvent
import az.q07.link.SecretFilter

/** Seçilmiş proqramların bildirişlərini maşına ötürür. Ekran sönülü və kilidli olanda da işləyir. */
class Listener : NotificationListenerService() {
    private val sent = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 100
    }

    /** Cavab düymələri. Bildiriş telefonda bağlansa da, düymə adətən bir müddət işləyir. Yalnız yaddaşda. */
    private val replies = object : LinkedHashMap<String, Notification.Action>() {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Notification.Action>?) = size > 100
    }

    override fun onListenerConnected() {
        instance = this
        Sender.carArrived(this)      // telefon yenidən açılıb və maşın artıq qoşuludursa
    }
    override fun onListenerDisconnected() {
        instance = null
        runCatching { requestRebind(ComponentName(this, Listener::class.java)) }
    }
    override fun onDestroy() { instance = null; super.onDestroy() }

    private fun convert(s: StatusBarNotification): LinkEvent.Message? {
        val n = s.notification ?: return null
        if (s.isOngoing || s.packageName !in Settings(this).apps) return null
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = (n.extras.getCharSequence(Notification.EXTRA_TEXT) ?: n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty().trim()
        if (title.isEmpty() && text.isEmpty()) return null
        val action = replyAction(n)
        if (action != null) synchronized(replies) { replies[s.key] = action }
        if (text.isNotEmpty() && mine[s.key] == text) return null      // öz cavabımız yeni mesaj kimi qayıtmasın
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(s.packageName, 0)).toString() }.getOrDefault(s.packageName)
        val safe = if (SecretFilter.looksSecret("$title $text")) "Təsdiq kodu gəldi. Telefonda baxın" else text
        return LinkEvent.Message(s.key, s.packageName, label, title, safe, s.postTime, action != null)
    }

    override fun onNotificationPosted(s: StatusBarNotification?) {
        if (s == null || s.packageName !in Settings(this).apps) return
        val m = try { convert(s) } catch (e: Exception) { Journal.add(s.packageName, "oxunmadı: ${e.javaClass.simpleName}"); return } ?: return
        val mark = m.sender + "\n" + m.text
        if (synchronized(sent) { sent.put(m.key, mark) } == mark) return       // eyni mətn təkrar yenilənir
        Sender.send(this, m) { ok -> Journal.add(m.app, if (ok) "maşına çatdı" else "maşına getmədi") }
    }

    override fun onNotificationRemoved(s: StatusBarNotification?) {
        val key = s?.key ?: return
        if (synchronized(sent) { sent.remove(key) } != null) Sender.send(this, LinkEvent.Removed(key))
    }

    private fun replyAction(n: Notification): Notification.Action? =
        (n.actions.orEmpty().toList() + Notification.WearableExtender(n).actions).firstOrNull { a ->
            a.actionIntent != null && a.remoteInputs.orEmpty().any { it.allowFreeFormInput }
        }

    /** Maşından göndərdiyimiz son cavab: WhatsApp onu həmin bildirişdə yeniləyib geri göstərir */
    private val mine = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Maşından gələn cavabı həmin proqramın öz «Cavabla» düyməsi ilə göndərir. Uğurludursa boş sətir qaytarır. */
    fun reply(key: String, text: String): String {
        val live = runCatching { activeNotifications.orEmpty().firstOrNull { it.key == key }?.notification?.let(::replyAction) }.getOrNull()
        val a = live ?: synchronized(replies) { replies[key] } ?: return "Bu mesaja cavab vermək olmur"
        return try {
            val inputs = a.remoteInputs
            val values = Bundle().apply { inputs.filter { it.allowFreeFormInput }.forEach { putCharSequence(it.resultKey, text) } }
            val i = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            RemoteInput.addResultsToIntent(inputs, i, values)
            RemoteInput.setResultsSource(i, RemoteInput.SOURCE_FREE_FORM_INPUT)
            mine[key] = text
            a.actionIntent.send(this, 0, i)
            ""
        } catch (_: PendingIntent.CanceledException) {
            synchronized(replies) { replies.remove(key) }
            "Mesaj telefonda bağlanıb, cavab getmədi"
        } catch (e: Exception) { "Telefon göndərə bilmədi: ${e.javaClass.simpleName}" }
    }

    /** Hazırda telefonda duran oxunmamış bildirişlər */
    fun waiting(): List<LinkEvent> = runCatching {
        activeNotifications.orEmpty().sortedBy { it.postTime }.mapNotNull { s ->
            runCatching { convert(s) }.getOrNull()?.also { m -> synchronized(sent) { sent[m.key] = m.sender + "\n" + m.text } }
        }.takeLast(20)
    }.getOrDefault(emptyList())

    companion object {
        @Volatile var instance: Listener? = null; private set

        fun allowed(c: Context) = android.provider.Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners").orEmpty().contains("${c.packageName}/")

        /** Proqram yenilənəndən sonra telefon xidməti çox vaxt özü qoşmur: yenidən istənir */
        fun wake(c: Context) { if (instance == null && allowed(c)) runCatching { requestRebind(ComponentName(c, Listener::class.java)) } }
    }
}

/** Son hadisələr: yalnız proqramın adı, saat və nəticə. Adam və mətn yazılmır, proqram bağlananda silinir. */
object Journal {
    private val list = ArrayDeque<String>()
    @Synchronized fun add(app: String, result: String) {
        list.addFirst(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date()) + "  $app: $result")
        while (list.size > 8) list.removeLast()
    }
    @Synchronized fun text() = if (list.isEmpty()) "Hələ bildiriş tutulmayıb" else list.joinToString("\n")
}

/** Seçilmiş maşın Bluetooth-a qoşulanda / ayrılanda */
class CarReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != BluetoothDevice.ACTION_ACL_CONNECTED && i.action != BluetoothDevice.ACTION_ACL_DISCONNECTED) return
        val d: BluetoothDevice = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
        if (d.address != Settings(c).car) return
        Listener.wake(c)
        if (i.action == BluetoothDevice.ACTION_ACL_CONNECTED) Sender.carArrived(c)
        else Sender.disconnect()
    }
}
