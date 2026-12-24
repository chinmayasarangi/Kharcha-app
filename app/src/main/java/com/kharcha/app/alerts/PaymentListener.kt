package com.kharcha.app.alerts

import android.app.Notification
import android.os.Build
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.kharcha.app.KharchaApp
import com.kharcha.app.sms.SmsProcessor
import com.kharcha.app.util.SafeLog
import kotlinx.coroutines.launch

/**
 * Reads payment notifications from the apps the user ticked. Android hands over every app's notifications, so the first
 * thing checked is the app: for any other, the contents are never looked at. It never changes or removes a notification.
 */
class PaymentListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn, notify = true)

    /** Catches up on what arrived while the reader was not running and is still showing. */
    override fun onListenerConnected() {
        connected = true
        // For phones that gave access before the manifest asked for this. Android acts on it once, and never over the user's own choice.
        if (Build.VERSION.SDK_INT >= 31) runCatching {
            migrateNotificationFilter(FLAG_FILTER_TYPE_CONVERSATIONS or FLAG_FILTER_TYPE_ALERTING or FLAG_FILTER_TYPE_SILENT, null)
        }.onFailure { SafeLog.w("Notification filter not set", it) }
        runCatching { activeNotifications?.forEach { handle(it, notify = false) } }.onFailure { SafeLog.w("Notifications not read", it) }
    }

    override fun onListenerDisconnected() { connected = false }

    override fun onDestroy() {
        connected = false
        super.onDestroy()
    }

    private fun handle(sbn: StatusBarNotification, notify: Boolean) {
        val app = applicationContext as KharchaApp
        val pkg = sbn.packageName
        if (!app.alertPrefs.ui.value.reads(pkg) || pkg == packageName || sbn.user != Process.myUserHandle()) return
        val n = sbn.notification ?: return
        if (n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT) != 0) return
        val raw = runCatching { contents(n) }.getOrNull() ?: return
        // An app can put any time in there, so an unlikely one is replaced by when it was shown.
        val time = n.`when`.takeIf { it in sbn.postTime - DAY..sbn.postTime } ?: sbn.postTime
        app.appScope.launch {
            // A notification that can't be read is skipped; it must never stop the reader.
            runCatching { SmsProcessor.processNotification(app, pkg, sbn.key, raw.first, raw.second, time, notify) }
                .onFailure { SafeLog.w("Notification skipped", it) }
        }
    }

    companion object {
        /** Whether Android has the reader running in this process. */
        @Volatile var connected = false
            private set

        private const val DAY = 24 * 3600 * 1000L

        /** Title and the fullest version of the text. */
        fun contents(n: Notification): Pair<String, String> {
            val x = n.extras
            fun s(key: String) = x.getCharSequence(key)?.toString().orEmpty()
            val text = s(Notification.EXTRA_BIG_TEXT).ifBlank { s(Notification.EXTRA_TEXT) }
                .ifBlank { x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.lastOrNull()?.toString().orEmpty() }
            return s(Notification.EXTRA_TITLE) to text
        }
    }
}
