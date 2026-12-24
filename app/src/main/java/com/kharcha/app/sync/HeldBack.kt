package com.kharcha.app.sync

import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.Duplicates
import com.kharcha.app.data.APP_PREFIX
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Txn

/**
 * What sync must leave on this phone. Anything learned only from notifications (UPI, bank and email apps) stays here
 * unless the user chose [share]: payments no SMS reported, and the name or category a notification added to a payment known from elsewhere.
 * Deliberately has no defaults: code that syncs doesn't compile until it says what to hold back.
 */
class HeldBack(private val share: Boolean, private val filledFromApps: Set<String>) {
    fun filled(t: Txn) = t.uid in filledFromApps || Duplicates.keyOf(t) in filledFromApps
    fun wholly(t: Txn) = !share && t.smsRef.startsWith(APP_PREFIX)
    fun details(t: Txn) = !share && filled(t)

    /** Merchant keys known only from notifications: rules and names learned for them would give the shop away. */
    suspend fun merchantKeys(db: AppDatabase): Set<String> {
        if (share) return emptySet()
        val txns = db.txns().all()
        val (own, open) = txns.partition { wholly(it) || details(it) }
        val alerts = db.pending().merchants()
        val (apps, sms) = alerts.partition { it.fingerprint.startsWith(APP_PREFIX) }
        fun keys(names: List<String>) = names.map(Repository::merchantKey).filter { it.isNotEmpty() }.toSet()
        return keys(own.flatMap { listOf(it.merchant, it.rawMerchant) } + apps.flatMap { listOf(it.merchant, it.rawMerchant) }) -
            keys(open.flatMap { listOf(it.merchant, it.rawMerchant) } +
                sms.filter { it.fingerprint !in filledFromApps }.flatMap { listOf(it.merchant, it.rawMerchant) })
    }
}
