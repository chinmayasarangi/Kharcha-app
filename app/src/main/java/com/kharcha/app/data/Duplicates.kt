package com.kharcha.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/** Starts the fingerprint of every alert read from an app's notification ("app|<package>|..."), and so the [Txn.smsRef] of a payment found in one. */
const val APP_PREFIX = "app|"
val PendingSms.isApp: Boolean get() = fingerprint.startsWith(APP_PREFIX)
/** Where an alert came from: SMS, or one particular app. Each reports a payment once. */
val PendingSms.channel: String get() = if (isApp) fingerprint.split('|')[1] else "sms"

/**
 * What this phone knows about payments reported more than once: which alert was merged into which, and which look-alikes
 * the user said are separate payments. Alerts never leave the phone, so neither does this.
 */
interface DuplicateNotes {
    /** Changes whenever a note does, so screens can refresh. */
    val changes: StateFlow<Int>
    /** Merged alert's fingerprint -> fingerprint of the alert it repeats. */
    fun merged(): Map<String, String>
    fun setMerged(duplicate: String, main: String)
    fun removeMerged(duplicate: String)
    fun isSeparate(a: String, b: String): Boolean
    fun setSeparate(a: String, b: String)
    /** Transactions ([Duplicates.keyOf]) whose shop name or category came from a notification. */
    fun filledFromApps(): Set<String>
    fun setFilledFromApps(key: String)
    /** For a transfer (uid) made from two alerts: fingerprint of the one about the money arriving. */
    fun joined(transfer: String): String?
    fun setJoined(transfer: String, arrival: String)
    /** The transfers (uid) ever made from the alert [arrival]. */
    fun transfersFrom(arrival: String): Set<String>
    /** Forgets everything, when the transactions themselves are erased. */
    fun clear()

    companion object {
        fun pair(a: String, b: String) = if (a <= b) "$a~$b" else "$b~$a"
    }
}

class MemoryDuplicateNotes : DuplicateNotes {
    private val m = LinkedHashMap<String, String>()
    private val s = HashSet<String>()
    private val f = HashSet<String>()
    private val t = HashMap<String, String>()
    @Synchronized override fun joined(transfer: String) = t[transfer]
    @Synchronized override fun setJoined(transfer: String, arrival: String) { t[transfer] = arrival }
    @Synchronized override fun transfersFrom(arrival: String) = t.filterValues { it == arrival }.keys.toSet()
    @Synchronized override fun filledFromApps() = f.toSet()
    @Synchronized override fun clear() { m.clear(); s.clear(); f.clear(); t.clear(); changes.value++ }
    @Synchronized override fun setFilledFromApps(key: String) { f += key }
    override val changes = MutableStateFlow(0)
    @Synchronized override fun merged() = m.toMap()
    @Synchronized override fun setMerged(duplicate: String, main: String) { m[duplicate] = main; changes.value++ }
    @Synchronized override fun removeMerged(duplicate: String) { m.remove(duplicate); changes.value++ }
    @Synchronized override fun isSeparate(a: String, b: String) = DuplicateNotes.pair(a, b) in s
    @Synchronized override fun setSeparate(a: String, b: String) { s += DuplicateNotes.pair(a, b); changes.value++ }
}

class SavedDuplicateNotes(context: Context) : DuplicateNotes {
    private val sp = context.getSharedPreferences("duplicates", Context.MODE_PRIVATE)
    override val changes = MutableStateFlow(0)
    override fun filledFromApps() = sp.all.keys.filter { it.startsWith("f:") }.map { it.drop(2) }.toSet()
    override fun setFilledFromApps(key: String) { sp.edit().putBoolean("f:$key", true).apply() }
    override fun joined(transfer: String) = sp.getString("t:$transfer", null)
    override fun setJoined(transfer: String, arrival: String) { sp.edit().putString("t:$transfer", arrival).apply() }
    override fun transfersFrom(arrival: String) = sp.all.filter { it.key.startsWith("t:") && it.value == arrival }.keys.map { it.drop(2) }.toSet()
    override fun merged() = sp.all.entries.filter { it.key.startsWith("m:") }.associate { it.key.drop(2) to it.value.toString() }
    override fun setMerged(duplicate: String, main: String) { sp.edit().putString("m:$duplicate", main).apply(); bump() }
    override fun removeMerged(duplicate: String) { sp.edit().remove("m:$duplicate").apply(); bump() }
    override fun isSeparate(a: String, b: String) = sp.contains("s:" + DuplicateNotes.pair(a, b))
    override fun setSeparate(a: String, b: String) { sp.edit().putBoolean("s:" + DuplicateNotes.pair(a, b), true).apply(); bump() }
    override fun clear() { sp.edit().clear().apply(); bump() }
    @Synchronized private fun bump() { changes.value++ }
}

/** Decides whether two alerts, or two transactions, are the same payment. */
object Duplicates {
    enum class Verdict { SAME, MAYBE, NO }

    private const val MINUTE = 60_000L
    /** Two alerts about one payment that name the same account arrive this close together (emails lag). */
    const val SURE_WINDOW = 60 * MINUTE
    /** The same without an account number: with the same name, with a name in only one, and with different names (a UPI id and a shop name, say). */
    private const val NAMED_WINDOW = 15 * MINUTE
    private const val UNNAMED_WINDOW = 5 * MINUTE
    private const val CLASH_WINDOW = 2 * MINUTE
    /** A late SMS or alert this far apart is not merged by itself, but the user is asked. */
    const val MAYBE_WINDOW = 6 * 60 * MINUTE
    /** A shared UPI reference is proof on its own; this only bounds the search (a delayed alert, say). */
    const val REF_WINDOW = 4 * 24 * 60 * MINUTE

    // The 12-digit UPI/IMPS reference. Tied to its label, because "SMS BLOCK to 919999999999" is 12 digits too.
    private val refRx = Regex(
        """(?i)(?:\bUPI/P2[AM]/|\bRRN\b\D{0,12}|\bUTR\b\D{0,12}|\bUPI\b\D{0,40}|\bref(?:erence)?\b\D{0,30})(\d{12})(?!\d)"""
    )

    private val undoRx = Regex("""(?i)\b(revers(?:ed|al)|refund(?:ed)?)\b""")

    fun refs(body: String): Set<String> = refRx.findAll(body).map { it.groupValues[1] }.toSet()

    /** A NEFT, RTGS or IMPS reference such as "ABCDH01234567890": the sender's bank code and a long number. A branch code is shorter. */
    private val bankRefRx = Regex("""(?i)(?<![a-z0-9])(?!x{4})[a-z]{4}[a-z0-9]{2}[0-9]{8,16}(?![a-z0-9])""")

    /** Every reference in [body] that both banks give for one movement of money. */
    fun transferRefs(body: String): Set<String> = refs(body) + bankRefRx.findAll(body).map { it.value.uppercase() }

    /** Names the parser falls back to; they say nothing about who was paid. */
    fun vague(merchant: String) = merchant.isBlank() || merchant == "Credit" || merchant == "Refund" || merchant.startsWith("Transfer ••") ||
        com.kharcha.app.sms.UpiAddress.isAddress(merchant)

    private fun sameAmount(a: Double, b: Double) = abs(a - b) < 0.005

    private fun namesClash(a: String, b: String) =
        if (com.kharcha.app.sms.UpiAddress.isAddress(a) && com.kharcha.app.sms.UpiAddress.isAddress(b)) a != b
        else !vague(a) && !vague(b) && !Repository.sameMerchant(Repository.merchantKey(a), Repository.merchantKey(b))

    /** "AX-HDFCBK-S" and "VM-HDFCBK" are the same bank. */
    private fun header(sender: String) = sender.uppercase().split('-').filter { it.length > 2 }.maxByOrNull { it.length } ?: sender.uppercase()

    fun compare(a: PendingSms, b: PendingSms): Verdict {
        if (!sameAmount(a.amount, b.amount)) return Verdict.NO
        // Card bill payments have their own matching; a transfer is only compared with an alert not recognised as one.
        val oneTransfer = (a.type == TxnType.TRANSFER) != (b.type == TxnType.TRANSFER)
        if (a.type == TxnType.TRANSFER && b.type == TxnType.TRANSFER) return Verdict.NO
        if (a.type != b.type && !oneTransfer) return Verdict.NO
        // A reversal carries the reference of the payment it undoes.
        if (undoRx.containsMatchIn(a.body) != undoRx.containsMatchIn(b.body)) return Verdict.NO
        val gap = abs(a.timestamp - b.timestamp)
        val ra = refs(a.body); val rb = refs(b.body)
        if (ra.isNotEmpty() && rb.isNotEmpty()) return if (gap <= REF_WINDOW && ra.any { it in rb }) Verdict.SAME else Verdict.NO

        val bothNumbers = a.last4.isNotEmpty() && b.last4.isNotEmpty()
        val sameNumber = bothNumbers && (a.last4.endsWith(b.last4) || b.last4.endsWith(a.last4))
        if (bothNumbers && !sameNumber) return Verdict.NO
        val clash = namesClash(a.merchant, b.merchant)
        if (a.channel != b.channel) {
            if (oneTransfer) return if (sameNumber && gap <= SURE_WINDOW) Verdict.SAME else Verdict.NO
            val sure = when {
                clash -> CLASH_WINDOW
                sameNumber -> SURE_WINDOW
                vague(a.merchant) || vague(b.merchant) -> UNNAMED_WINDOW
                else -> NAMED_WINDOW
            }
            // Not sure enough to merge: the user is asked. Different names hours apart are simply two payments.
            val ask = if (clash) SURE_WINDOW else MAYBE_WINDOW
            return if (gap <= sure) Verdict.SAME else if (gap <= ask) Verdict.MAYBE else Verdict.NO
        }
        if (oneTransfer) return Verdict.NO
        // The bank and the shop both writing about one payment; or one bank writing twice.
        return if (header(a.sender) != header(b.sender)) (if (gap <= 15 * MINUTE) Verdict.MAYBE else Verdict.NO)
        else if (gap <= 5 * MINUTE && !clash) Verdict.MAYBE else Verdict.NO
    }

    /**
     * The alert among [known] that already reported [p]. Without a shared reference each alert pairs with only one from any other source:
     * two teas at the same price, both reported by SMS and by an app, stay two payments.
     */
    fun repeated(p: PendingSms, known: List<PendingSms>, merged: Map<String, String>): PendingSms? {
        val byPrint = known.associateBy { it.fingerprint }
        val followers = merged.entries.groupBy({ it.value }, { it.key })
        val ref = refs(p.body)
        return known.filter { it.fingerprint != p.fingerprint && it.fingerprint !in merged && it.status != PendingStatus.MERGED }
            .filter { k ->
                val group = listOf(k) + followers[k.fingerprint].orEmpty().mapNotNull(byPrint::get)
                if (ref.isNotEmpty()) {
                    val groupRefs = group.flatMap { refs(it.body) }
                    if (groupRefs.isNotEmpty() && groupRefs.none { it in ref }) return@filter false
                }
                val hit = group.firstOrNull { compare(p, it) == Verdict.SAME } ?: return@filter false
                refs(hit.body).any { it in ref } || group.none { it.channel == p.channel }
            }
            .minWithOrNull(compareBy({ namesClash(it.merchant, p.merchant) }, { abs(it.timestamp - p.timestamp) }))
    }

    /** Stands for a transaction in the "separate payments" notes. */
    fun keyOf(t: Txn) = t.smsRef.ifEmpty { t.uid }

    /** Two recorded transactions that may be one payment. [alerts] is by fingerprint; [rootOf] gives a pot's main account. */
    fun suspects(txns: List<Txn>, alerts: Map<String, PendingSms>, notes: DuplicateNotes, rootOf: (Long) -> Long = { it }): List<Pair<Txn, Txn>> {
        val out = ArrayList<Pair<Txn, Txn>>()
        val used = HashSet<Long>()
        val eligible = txns.filter { it.type != TxnType.TRANSFER && it.splitGroup.isEmpty() && it.reimburses.isEmpty() }
        for (group in eligible.groupBy { Triple(it.type, Math.round(it.amount * 100), it.owner) }.values) {
            val list = group.sortedBy { it.timestamp }
            for (i in list.indices) {
                if (list[i].id in used) continue
                for (j in i + 1 until list.size) {
                    val a = list[i]; val b = list[j]
                    if (b.id in used) continue
                    if (b.timestamp - a.timestamp > REF_WINDOW) break
                    if (!alike(a, b, alerts, rootOf) || notes.isSeparate(keyOf(a), keyOf(b))) continue
                    out += a to b; used += a.id; used += b.id
                    break
                }
            }
        }
        return out.sortedByDescending { it.second.timestamp }
    }

    private fun alike(a: Txn, b: Txn, alerts: Map<String, PendingSms>, rootOf: (Long) -> Long): Boolean {
        val pa = alerts[a.smsRef]; val pb = alerts[b.smsRef]
        if (pa != null && pb != null) return compare(pa, pb) != Verdict.NO
        val gap = abs(a.timestamp - b.timestamp)
        val clash = namesClash(a.merchant, b.merchant)
        val together = rootOf(a.accountId) == rootOf(b.accountId)
        // Typed by hand (often hours later) and also picked up from the bank.
        if ((a.source == "SMS") != (b.source == "SMS")) return gap <= 2 * MAYBE_WINDOW && !clash && together
        return a.source != "SMS" && gap <= 5 * MINUTE && together && !vague(a.merchant) && !clash
    }
}
