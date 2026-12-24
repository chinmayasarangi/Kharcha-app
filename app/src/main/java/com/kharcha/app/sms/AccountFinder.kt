package com.kharcha.app.sms

import android.content.Context
import android.net.Uri
import android.provider.Telephony
import com.kharcha.app.KharchaApp
import com.kharcha.app.util.SafeLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Creates the user's bank accounts and cards from their own bank SMS: all at once when SMS tracking is turned on, and later
 * whenever a new account or card starts to appear. Everything is read on the phone; only the bank and last 4 digits are kept.
 */
object AccountFinder {
    private const val DAYS = 365

    private val _result = MutableStateFlow<Result?>(null)
    /** What the last full look found, until the user has seen it. */
    val result: StateFlow<Result?> = _result.asStateFlow()
    fun seen() { _result.value = null }

    /** [toMatch]: numbers that could be one of several accounts the user already has, so only they can say. */
    data class Result(val accounts: Int, val cards: Int, val toMatch: Int) {
        val title get() = when {
            accounts + cards > 0 -> "Found " + listOfNotNull(count(accounts, "account"), count(cards, "card")).joinToString(" and ") + " in your SMS"
            toMatch > 0 -> "${count(toMatch, "number")} to match"
            else -> "No bank accounts found in your SMS yet"
        }
        val detail get() = when {
            toMatch > 0 -> "Tap to say which account each one is"
            accounts + cards > 0 -> "Tap to check them and enter balances"
            else -> "They are added when bank messages arrive"
        }
        private fun count(n: Int, what: String) = if (n == 0) null else "$n $what" + if (n == 1) "" else "s"
    }

    /** Looks through the last year of SMS. [tell]: show the result even when nothing was found. */
    suspend fun run(app: KharchaApp, tell: Boolean) {
        val r = SmsProcessor.exclusive { add(app, inbox(app)) }
        if (tell || r.accounts + r.cards > 0) _result.value = r
    }

    /** A message has just come in. Reads older ones only when it names an account or card the app doesn't know. */
    suspend fun onMessage(app: KharchaApp, sender: String, body: String, at: Long) {
        val one = listOf(AccountScan.Msg(sender, body, at))
        val new = AccountScan.unknown(AccountScan.scan(one, minCount = 1), app.db.accounts().all(), app.moneyPrefs.state.value.accountsSeen)
        // The message itself may not be in the inbox yet.
        for (f in new) SmsProcessor.exclusive { add(app, one + inbox(app, f.last4), only = f.key) }
    }

    /** Creates or completes the accounts for the numbers in [messages] that are certainly the user's. */
    internal suspend fun add(app: KharchaApp, messages: List<AccountScan.Msg>, only: String? = null, now: Long = System.currentTimeMillis()): Result {
        val found = AccountScan.scan(messages.distinctBy { it.sender to it.body }, minCount = 1).filter { only == null || it.key == only }
        val plan = AccountScan.plan(found, app.db.accounts().all(), app.moneyPrefs.state.value.accountsSeen, now)
        if (plan.picks.isNotEmpty()) {
            app.repo.addFoundAccounts(plan.picks, keepStarter = app.syncState.ui.value.enabled)
            // Remembered, so an account the user deletes doesn't come back.
            app.moneyPrefs.update { it.copy(accountsSeen = it.accountsSeen + plan.keys) }
        }
        return Result(plan.picks.count { !it.card && !it.debitCard }, plan.picks.count { it.card || it.debitCard }, plan.unclear)
    }

    private fun inbox(context: Context, containing: String? = null): List<AccountScan.Msg> = try {
        val since = System.currentTimeMillis() - DAYS * 24L * 3600 * 1000
        val out = ArrayList<AccountScan.Msg>()
        context.contentResolver.query(
            Uri.parse("content://sms/inbox"), arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} >= ?" + if (containing != null) " AND ${Telephony.Sms.BODY} LIKE ?" else "",
            listOfNotNull(since.toString(), containing?.let { "%$it%" }).toTypedArray(), null,
        )?.use { c -> while (c.moveToNext()) out += AccountScan.Msg(c.getString(0) ?: "", c.getString(1) ?: "", c.getLong(2)) }
        out
    } catch (e: Exception) { SafeLog.w("Couldn't read SMS for accounts", e); emptyList() }
}
