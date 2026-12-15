package az.q07.launcher.media

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import az.q07.launcher.data.MessagesRepo

/**
 * Sistemin bu launcher-ə aktiv media sessiyalarını (hansı musiqi çalır) oxumağa icazə verməsi
 * üçün lazımdır. Eyni icazə ilə «Mesajlar» vidjeti messencer bildirişlərini göstərir.
 * Mətnlər yalnız yaddaşda (RAM) qalır: fayla yazılmır və heç yerə göndərilmir.
 *
 * İcazəni ADB ilə bir dəfə ver:
 *   adb shell cmd notification allow_listener az.q07.launcher/az.q07.launcher.media.MediaListenerService
 */
class MediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        runCatching { MessagesRepo.reset(activeNotifications?.toList().orEmpty(), packageManager) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        runCatching { MessagesRepo.posted(sbn, packageManager) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        runCatching { MessagesRepo.removed(sbn.key) }
    }
}
