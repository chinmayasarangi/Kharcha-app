package com.kharcha.app.alerts

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AlertUi(
    /** Whether Android currently lets the app see notifications. Only the user can change it, in the phone's settings. */
    val granted: Boolean = false,
    /** It was given before and is gone now (Android drops it after some updates), so payments are being missed. */
    val lost: Boolean = false,
    /** Known payment apps the user switched off, and other apps they switched on. */
    val off: Set<String> = emptySet(),
    val on: Set<String> = emptySet(),
    /** Let payments found in notifications go to the household sync. Off unless the user turns it on. */
    val shareInSync: Boolean = false,
) {
    fun reads(pkg: String) = if (PaymentApps.find(pkg) != null) pkg !in off else pkg in on
}

/** Which apps' notifications are read. */
class AlertPrefs(private val context: Context) {
    private val sp = context.getSharedPreferences("payment_alerts", Context.MODE_PRIVATE)
    private val _ui = MutableStateFlow(AlertUi(
        off = sp.getStringSet("off", null).orEmpty().toSet(), on = sp.getStringSet("on", null).orEmpty().toSet(),
        shareInSync = sp.getBoolean("shareInSync", false),
    ))
    val ui: StateFlow<AlertUi> = _ui.asStateFlow()

    init { refresh(reconnect = false) }

    /** Looks up the permission again; called whenever the app comes to the front, and daily. */
    fun refresh(reconnect: Boolean = true) {
        val granted = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
        if (granted) {
            sp.edit().putBoolean("wasGranted", true).apply()
            // Android can leave the reader disconnected after an app update or a kill; but reconnecting re-reads
            // every notification on show, so only ask when it is needed.
            if (reconnect && !PaymentListener.connected) runCatching { NotificationListenerService.requestRebind(ComponentName(context, PaymentListener::class.java)) }
        }
        set(_ui.value.copy(granted = granted, lost = !granted && sp.getBoolean("wasGranted", false)))
    }

    /** The user turned access off on purpose: stop reminding them. */
    fun dismissLost() {
        sp.edit().remove("wasGranted").apply()
        set(_ui.value.copy(lost = false))
    }

    fun setApp(pkg: String, read: Boolean) = with(_ui.value) {
        if (PaymentApps.find(pkg) != null) set(copy(off = if (read) off - pkg else off + pkg))
        else set(copy(on = if (read) on + pkg else on - pkg))
    }

    fun setShare(share: Boolean) = set(_ui.value.copy(shareInSync = share))

    @Synchronized
    private fun set(s: AlertUi) {
        sp.edit().putStringSet("off", s.off).putStringSet("on", s.on).putBoolean("shareInSync", s.shareInSync).apply()
        _ui.value = s
    }
}
