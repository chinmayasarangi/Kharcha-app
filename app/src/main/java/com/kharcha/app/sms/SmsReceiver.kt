package com.kharcha.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.kharcha.app.KharchaApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Captures bank SMS as they arrive (Axio-style automatic tracking). */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val app = context.applicationContext as KharchaApp
        if (!app.prefs.current.smsTracking) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return
        // A long SMS arrives in parts: join them per sender.
        val bySender = messages.groupBy { it.originatingAddress ?: "" }
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                bySender.forEach { (sender, parts) ->
                    val body = parts.joinToString("") { it.messageBody ?: "" }
                    val ts = parts.first().timestampMillis
                    // A message the parser can't handle is skipped; it must never crash the app.
                    runCatching { SmsProcessor.process(context, sender, body, ts, notify = true) }
                        .onFailure { com.kharcha.app.util.SafeLog.w("SMS skipped", it) }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
