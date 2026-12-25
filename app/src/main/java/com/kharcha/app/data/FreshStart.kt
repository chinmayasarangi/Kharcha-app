package com.kharcha.app.data

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.kharcha.app.KharchaApp
import com.kharcha.app.sms.SmsProcessor
import com.kharcha.app.sync.SyncManager
import com.kharcha.app.util.SafeLog

/** Start fresh: erases what was recorded and read so far, and keeps the way the app is set up. */
object FreshStart {
    /** Returns null when done, otherwise why nothing was erased. */
    suspend fun run(app: KharchaApp): String? {
        // The shared copy has to forget the same transactions, so first find out everything it has.
        SyncManager.sync(app)?.let { return "Nothing was erased, because sync didn't work: $it" }
        // No sync and no message may be half way through while the data goes.
        SyncManager.exclusive { SmsProcessor.exclusive { erase(app) } }
        return null
    }

    private suspend fun erase(app: KharchaApp) {
        val before = app.prefs.freshStart
        val now = System.currentTimeMillis()
        app.prefs.freshStart = now
        try {
            app.repo.eraseHistory(now)
        } catch (e: Exception) {
            app.prefs.freshStart = before
            throw e
        }
        app.repo.notes.clear()
        app.bankBalances.clearAll()
        // The chosen accounts and the salary plan are settings; the rest is about payments that are gone.
        app.moneyPrefs.update { it.copy(regulars = emptyMap(), dismissed = emptySet(), notified = emptySet(), splitDone = "", alertsFrom = now, coverFor = emptyMap(), coverNot = emptySet(), coverSkips = emptyList()) }
        app.getSharedPreferences("budget_alerts", Context.MODE_PRIVATE).edit().clear().apply()
        runCatching { NotificationManagerCompat.from(app).cancelAll() }
        // Also drops the erased rows from the file itself, not only from its index.
        runCatching {
            val d = app.db.openHelper.writableDatabase
            d.execSQL("VACUUM")
            d.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        }.onFailure { SafeLog.w("Database not compacted", it) }
    }
}
