package com.kharcha.app.data

import kotlin.math.abs

/**
 * Decides whether a debit and a credit are one transfer between two of the user's own accounts. The same bank reference
 * proves it. Without one, equal amounts close in time only suggest it: a friend may be paying back exactly what was spent.
 */
class OwnTransfers(private val accounts: List<Account>, names: List<String>, private val separate: (String, String) -> Boolean) {
    enum class Match { NO, MAYBE, SURE, PROVEN }

    /** A recorded payment with the bank message it was made from. */
    class Side(val txn: Txn, val alert: PendingSms) {
        val refs = Duplicates.transferRefs(alert.body)
    }

    private val byId = accounts.associateBy { it.id }
    private val names = names.map { it.lowercase() }

    /** Only whole payments recorded from a message, on a bank account or wallet. */
    fun eligible(t: Txn) = t.source == "SMS" && t.smsRef.isNotEmpty() && t.type != TxnType.TRANSFER && !t.isMoneyBack && t.splitGroup.isEmpty() &&
        t.reimburses.isEmpty() && byId[t.accountId]?.let { it.type == AccountType.BANK || it.type == AccountType.WALLET } == true

    fun match(a: Side, b: Side): Match {
        if (a.txn.type == b.txn.type || abs(a.txn.amount - b.txn.amount) >= 0.005 || a.txn.accountId == b.txn.accountId || a.txn.owner != b.txn.owner) return Match.NO
        if (separate(a.alert.fingerprint, b.alert.fingerprint)) return Match.NO
        val gap = abs(a.txn.timestamp - b.txn.timestamp)
        if (a.refs.any { it in b.refs }) return if (gap <= Duplicates.REF_WINDOW) Match.PROVEN else Match.NO
        if (gap > ASK_WINDOW || undo.containsMatchIn(a.alert.body) || undo.containsMatchIn(b.alert.body)) return Match.NO
        // Two references of the same sort that differ are two payments. A UPI and a NEFT number can't be compared.
        if (listOf(true, false).any { digits -> a.refs.any { plain(it) == digits } && b.refs.any { plain(it) == digits } }) return Match.NO
        // A pot is part of its bank account, so a debit and a credit there never are a transfer between two.
        if (sameBankAccount(a, b)) return Match.NO
        // When the bank didn't say which account it was, the app only guessed it.
        val known = a.alert.accountId != null && b.alert.accountId != null
        val stranger = other(a, b) || other(b, a)
        val window = if (mine(a.txn.merchant) || mine(b.txn.merchant)) NAMED_WINDOW else JOIN_WINDOW
        return if (known && !stranger && a.txn.loanUid.isEmpty() && b.txn.loanUid.isEmpty() && gap <= window) Match.SURE else Match.MAYBE
    }

    /** The other half of [t] in [all], when there is no doubt about it. */
    fun half(t: Side, all: List<Side>, provenOnly: Boolean = false): Side? {
        val fits = options(t, all)
        fits.firstOrNull { it.second == Match.PROVEN }?.let { return it.first }
        val only = fits.singleOrNull()?.takeIf { !provenOnly && it.second == Match.SURE }?.first ?: return null
        return only.takeIf { options(it, all).size == 1 }
    }

    /** Pairs only the user can judge, as debit and credit, newest first. Each payment is in one question at a time. */
    fun questions(all: List<Side>): List<Pair<Side, Side>> {
        val used = HashSet<Long>()
        val credits = all.filter { it.txn.type == TxnType.INCOME }.groupBy { Math.round(it.txn.amount * 100) }
        return all.filter { it.txn.type == TxnType.EXPENSE }.sortedByDescending { it.txn.timestamp }.mapNotNull { out ->
            val into = options(out, credits[Math.round(out.txn.amount * 100)].orEmpty()).firstOrNull { it.first.txn.id !in used }?.first ?: return@mapNotNull null
            used += into.txn.id
            out to into
        }
    }

    private fun options(t: Side, all: List<Side>) = all.filter { it.txn.id != t.txn.id }.map { it to match(t, it) }.filter { it.second != Match.NO }
        .sortedWith(compareBy({ -it.second.ordinal }, { abs(it.first.txn.timestamp - t.txn.timestamp) }))

    private fun sameBankAccount(a: Side, b: Side): Boolean {
        val x = byId[a.txn.accountId] ?: return true; val y = byId[b.txn.accountId] ?: return true
        if (Reconcile.root(x, accounts).id != Reconcile.root(y, accounts).id) return false
        return a.alert.last4.isEmpty() || b.alert.last4.isEmpty() || a.alert.last4 == b.alert.last4
    }

    private fun mine(merchant: String): Boolean {
        val s = merchant.lowercase()
        return SELF_WORDS.any { it in s } || names.any { it in s.replace(" ", "") }
    }

    /** [a] names a shop, another person, or an account that isn't [b]'s. */
    private fun other(a: Side, b: Side): Boolean {
        val m = a.txn.merchant
        if (m.startsWith("Transfer ••")) {
            val number = m.substringAfter("••").trim()
            // Older versions put the user's own account number here for money received.
            return !a.alert.last4.endsWith(number) && b.alert.last4.isNotEmpty() && !b.alert.last4.endsWith(number)
        }
        return namesSomeoneElse(m)
    }

    fun namesSomeoneElse(m: String): Boolean {
        // An unnamed QR code is still somebody else's, unless the address has the user's name in it.
        if (com.kharcha.app.sms.UpiAddress.isAddress(m)) return !mine(m)
        return !Duplicates.vague(m) && !mine(m) && !channelRx.matches(m)
    }

    companion object {
        private const val HOUR = 3_600_000L
        const val JOIN_WINDOW = HOUR
        /** The same when a side names the user. */
        const val NAMED_WINDOW = 2 * HOUR
        const val ASK_WINDOW = 6 * HOUR
        /** How far back the user is asked about pairs. */
        const val ASK_DAYS = 30L
        private val SELF_WORDS = listOf("self", "own a/c", "own account", "own transfer", "a/c transfer", "account transfer", "fund transfer to own")
        private val undo = Regex("""(?i)\b(revers(?:ed|al)|refund(?:ed)?|returned)\b""")
        /** How the money went, which names nobody: "IMPS 1234", "Net Banking". */
        private val channelRx = Regex("""(?i)(?:(?:neft|imps|rtgs|upi|net\s?banking|mobile\s?banking|fund\s?transfer|transfer|ref|txn|dr|cr|no)\b[\s\d./:*-]*)+""")
        private fun plain(ref: String) = ref.all { it.isDigit() }
    }
}
