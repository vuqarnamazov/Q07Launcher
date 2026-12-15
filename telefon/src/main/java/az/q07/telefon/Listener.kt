package az.q07.telefon

import android.app.Notification
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import az.q07.link.LinkEvent
import az.q07.link.SecretFilter

/** Seçilmiş proqramların bildirişlərini maşına ötürür. Ekran sönülü və kilidli olanda da işləyir. */
class Listener : NotificationListenerService() {
    private val sent = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 100
    }

    override fun onListenerConnected() { instance = this }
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
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(s.packageName, 0)).toString() }.getOrDefault(s.packageName)
        val safe = if (SecretFilter.looksSecret("$title $text")) "Təsdiq kodu gəldi. Telefonda baxın" else text
        return LinkEvent.Message(s.key, s.packageName, label, title, safe, s.postTime)
    }

    override fun onNotificationPosted(s: StatusBarNotification?) {
        val m = runCatching { s?.let(::convert) }.getOrNull() ?: return
        val mark = m.sender + "\n" + m.text
        if (synchronized(sent) { sent.put(m.key, mark) } == mark) return       // eyni mətn təkrar yenilənir
        Sender.send(this, m)
    }

    override fun onNotificationRemoved(s: StatusBarNotification?) {
        val key = s?.key ?: return
        if (synchronized(sent) { sent.remove(key) } != null) Sender.send(this, LinkEvent.Removed(key))
    }

    /** Hazırda telefonda duran oxunmamış bildirişlər */
    fun waiting(): List<LinkEvent> = runCatching {
        activeNotifications.orEmpty().sortedBy { it.postTime }.mapNotNull { s ->
            runCatching { convert(s) }.getOrNull()?.also { m -> synchronized(sent) { sent[m.key] = m.sender + "\n" + m.text } }
        }.takeLast(20)
    }.getOrDefault(emptyList())

    companion object { @Volatile var instance: Listener? = null; private set }
}

/** Seçilmiş maşın Bluetooth-a qoşulanda / ayrılanda */
class CarReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != BluetoothDevice.ACTION_ACL_CONNECTED && i.action != BluetoothDevice.ACTION_ACL_DISCONNECTED) return
        val d: BluetoothDevice = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
        if (d.address != Settings(c).car) return
        if (i.action == BluetoothDevice.ACTION_ACL_CONNECTED) Sender.carArrived(c) { Listener.instance?.waiting().orEmpty() }
        else Sender.disconnect()
    }
}
