package com.kharcha.app.data

import android.content.Context

/** The newest balance a bank has stated in an SMS for an account (kept on this phone only), keyed by the account's uid. */
class BankBalances(context: Context, private val sealer: com.kharcha.app.security.Sealer) {
    private val sp = context.getSharedPreferences("bank_balances", Context.MODE_PRIVATE)

    class Reported(val amount: Double, val at: Long)

    @Synchronized
    fun note(uid: String, amount: Double, at: Long) {
        if (uid.isEmpty()) return
        val old = get(uid)
        if (old == null || at >= old.at) sp.edit().putString(uid, sealer.seal("$amount|$at")).apply()
    }

    fun get(uid: String): Reported? {
        val p = sp.getString(uid, null)?.let(sealer::open)?.split('|') ?: return null
        return Reported(p.getOrNull(0)?.toDoubleOrNull() ?: return null, p.getOrNull(1)?.toLongOrNull() ?: return null)
    }

    /** Encrypts what an older version stored. */
    @Synchronized
    fun sealAll() {
        val old = sp.all.mapNotNull { (k, v) -> (v as? String)?.takeIf { '|' in it }?.let { k to it } }
        if (old.isNotEmpty()) sp.edit().apply { old.forEach { (k, v) -> putString(k, sealer.seal(v)) } }.apply()
    }

    fun clearAll() = sp.edit().clear().apply()
    fun clear(uid: String) = sp.edit().remove(uid).apply()
}

/** Compares what the app thinks a bank account holds (with its pots) against the balance the bank last reported. */
object Reconcile {
    /** The real bank account: a pot's main account, or the account itself. */
    fun root(a: Account, accounts: List<Account>): Account =
        if (a.parentUid.isEmpty()) a else accounts.firstOrNull { it.uid == a.parentUid } ?: a

    class Check(val bank: Double, val at: Long, val app: Double) {
        val diff get() = bank - app
        val matches get() = kotlin.math.abs(diff) < 1.0
    }

    /**
     * The app's balance for [main] and its pots as of the moment the bank reported, so later transactions don't count.
     * Archived pots still hold their money, so they are included.
     */
    fun check(main: Account, accounts: List<Account>, txns: List<Txn>, reported: BankBalances.Reported): Check {
        val members = listOf(main) + accounts.filter { it.parentUid.isNotEmpty() && it.parentUid == main.uid }
        var total = members.sumOf { it.openingBalance }
        for (t in txns) if (t.timestamp <= reported.at) for (m in members) total += Cards.effect(t, m.id)
        return Check(reported.amount, reported.at, total)
    }
}
