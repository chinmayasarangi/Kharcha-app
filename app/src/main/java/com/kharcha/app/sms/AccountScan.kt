package com.kharcha.app.sms

import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Repository
import org.json.JSONObject

/**
 * Reads bank SMS and lists the account and card numbers they talk about, so the user can say which app account each
 * one is (the app matches later SMS to accounts by those last 4 digits).
 */
object AccountScan {
    class Msg(val sender: String, val body: String, val time: Long)

    enum class Kind(val label: String) { ACCOUNT("account"), CARD("card"), DEBIT_CARD("debit card") }

    class Found(val bank: String, val kind: Kind, val last4: String, val count: Int, val last: Long, val debits: Int = 0,
        /** For a debit card: the account number an SMS named together with it. */
        val account: String = "",
        /** Messages only the owner gets: money left this account, or was spent on or paid to this card, told by its own bank. */
        val own: Int = 0) {
        val key get() = "$bank|$kind|$last4"
    }

    /** The word right before a number says what it is: "A/c XX1234" is an account, "card ending 1234" a card. */
    private val numberRx = Regex(
        """(?i)(a/?c|acct|account|\bac|[a-z]*card)\s*(?:no\.?|number)?\s*(?:ending(?:\s*(?:with|in))?)?\s*[:\-]?\s*[x*.\s]*(\d{4,6})"""
    )

    /** "Your A/C ending with 1111 ... charges for your Debit Card ending with 2222" says whose card it is. */
    private val linkRx = Regex("""(?i)(?:a/?c|acct|account)\s*(?:no\.?|number)?\s*(?:ending(?:\s*(?:with|in))?)?\s*[x*.\s]*(\d{4})\b.*debit\s*card\s*(?:ending(?:\s*(?:with|in))?)?\s*[x*.\s]*(\d{4})\b""")

    private fun kindOf(body: String, last4: String): Kind {
        val word = numberRx.findAll(body).firstOrNull { it.groupValues[2].takeLast(4) == last4 }?.groupValues?.get(1) ?: return Kind.ACCOUNT
        return if (!word.endsWith("card", ignoreCase = true)) Kind.ACCOUNT else if (SmsParser.isDebitCard(body)) Kind.DEBIT_CARD else Kind.CARD
    }

    /** More banks, by how their SMS sender id is spelt. Only for senders: these are too short to look for in a message's text. */
    private val moreSenders = mapOf(
        "PNB" to "PNB", "CANBNK" to "Canara", "UNIONB" to "Union Bank", "FEDBNK" to "Federal", "RBLBNK" to "RBL", "RBLCRD" to "RBL", "BOIIND" to "BOI", "IDBI" to "IDBI",
        "INDBNK" to "Indian Bank", "IOBCHN" to "IOB", "IOBBNK" to "IOB", "CENTBK" to "Central Bank", "UCOBNK" to "UCO", "KVBANK" to "KVB", "SIBSMS" to "South Indian Bank",
        "KBLBNK" to "Karnataka Bank", "DBSBNK" to "DBS", "SCBANK" to "Standard Chartered", "BANDHN" to "Bandhan", "MAHABK" to "Bank of Maharashtra", "UJJIVN" to "Ujjivan", "EQUTAS" to "Equitas",
    )

    /** The bank an SMS sender id such as "AX-HDFCBK" belongs to. */
    fun bankOf(sender: String): String? {
        val s = sender.uppercase().substringAfter('-')
        return (SmsProcessor.bankHints.entries + moreSenders.entries).firstOrNull { s.contains(it.key) }?.value
    }

    /** The numbers seen in transaction SMS from banks, seen at least [minCount] times, most frequent first. A debit card is used less, so once is enough. */
    fun scan(messages: Iterable<Msg>, minCount: Int = 5): List<Found> {
        class Acc(var n: Int = 0, var last: Long = 0, var debits: Int = 0, var account: String = "", var own: Int = 0)
        val seen = HashMap<Triple<String, Kind, String>, Acc>()
        for (m in messages) {
            if (!SmsParser.isLikelyBankSender(m.sender)) continue
            val bank = bankOf(m.sender) ?: continue
            val p = SmsParser.parse(m.body) ?: continue
            val link = linkRx.find(m.body.replace('\n', ' '))
            val numbers = buildList {
                if (p.kind == SmsKind.CARD_PAYMENT) {
                    if (p.cardLast4.isNotEmpty()) add(Kind.CARD to p.cardLast4)
                    if (p.last4.isNotEmpty()) add(Kind.ACCOUNT to p.last4)
                } else if (p.last4.isNotEmpty()) {
                    add(kindOf(m.body, p.last4) to p.last4)
                    link?.let { add(Kind.DEBIT_CARD to it.groupValues[2]) }
                }
            }
            for ((kind, last4) in numbers.distinct().filter { it.second.length == 4 }) {
                val a = seen.getOrPut(Triple(bank, kind, last4)) { Acc() }
                if (kind == Kind.DEBIT_CARD && link != null && link.groupValues[2] == last4) a.account = link.groupValues[1]
                a.n++; a.last = maxOf(a.last, m.time)
                // Only the user's own accounts and cards have money leaving them; other banks' numbers show up in credit alerts.
                if (p.type == com.kharcha.app.data.TxnType.EXPENSE || p.kind == SmsKind.CARD_PAYMENT) a.debits++
                val owns = when (p.kind) {
                    SmsKind.NORMAL -> p.type == com.kharcha.app.data.TxnType.EXPENSE
                    // A bank's "paid towards card 1234" can be about another bank's card, or someone else's.
                    SmsKind.CARD_PAYMENT -> if (kind == Kind.CARD) !p.fromBank else p.fromBank
                    SmsKind.REFUND -> false
                }
                if (owns) a.own++
            }
        }
        return seen.filter { it.value.n >= minCount || it.key.second == Kind.DEBIT_CARD }
            .map { (k, v) -> Found(k.first, k.second, k.third, v.n, v.last, v.debits, v.account, v.own) }
            .sortedWith(compareBy<Found> { it.bank }.thenByDescending { it.count })
    }

    /** What to show for matching by hand: numbers seen often, and the user's own even when rarely used. */
    fun toMatch(messages: Iterable<Msg>) = scan(messages, minCount = 1).filter { it.count >= 5 || it.own >= SURE || it.kind == Kind.DEBIT_CARD }

    /** Numbers an account already carries are done; the rest are what is left to map. */
    fun unmapped(found: List<Found>, accounts: List<Account>) = found.filter { f ->
        if (f.kind == Kind.DEBIT_CARD) accounts.none { !it.archived && it.type != AccountType.CREDIT_CARD && (f.last4 in it.debitCardNumbers || it.last4 == f.last4) }
        else accounts.none { !it.archived && it.last4.isNotEmpty() && it.last4.takeLast(4) == f.last4 }
    }

    fun typeFor(kind: Kind) = if (kind == Kind.CARD) AccountType.CREDIT_CARD else AccountType.BANK

    /** An account that could be [f]: of the right kind, named for the bank, with no number yet (and not a pot). A debit card can go with any of its bank's accounts. */
    fun candidates(f: Found, accounts: List<Account>) = if (f.kind == Kind.DEBIT_CARD) accounts.filter {
        !it.archived && it.parentUid.isEmpty() && it.type == AccountType.BANK && named(it, f.bank)
    } else accounts.filter {
        !it.archived && it.parentUid.isEmpty() && it.last4.isEmpty() &&
            (if (f.kind == Kind.CARD) it.type == AccountType.CREDIT_CARD else it.type != AccountType.CREDIT_CARD && it.type != AccountType.CASH) &&
            named(it, f.bank)
    }

    private fun named(a: Account, bank: String) = a.name.uppercase().replace(" ", "").contains(bank.uppercase().replace(" ", ""))

    /** Numbers that no account has, archived ones included, and that weren't dealt with before ([seen]). */
    fun unknown(found: List<Found>, accounts: List<Account>, seen: Set<String>) =
        unmapped(found, accounts.map { it.copy(archived = false) }).filter { it.own > 0 && it.key !in seen }

    /** [keys] are the numbers [picks] settle; [unclear] numbers fit several of the user's accounts, so they have to choose. */
    class Plan(val picks: List<Repository.AccountPick>, val keys: Set<String>, val unclear: Int)

    /**
     * Which accounts to add without asking: numbers the bank itself reported spending on, more than once and lately.
     * An account the user already made for that bank, with no number yet, gets the number instead of a second account.
     */
    fun plan(found: List<Found>, accounts: List<Account>, seen: Set<String>, now: Long): Plan {
        val sure = unknown(found, accounts, seen).filter { now - it.last < RECENT_MS && (it.own >= SURE || it.kind == Kind.DEBIT_CARD) }.sortedByDescending { it.own }
        val picks = ArrayList<Repository.AccountPick>(); val keys = HashSet<String>(); val taken = HashSet<String>()
        var unclear = 0
        fun pick(f: Found, target: String) {
            picks += Repository.AccountPick(f.bank, f.kind == Kind.CARD, f.last4, target, f.kind == Kind.DEBIT_CARD); keys += f.key
        }
        for (f in sure.filter { it.kind != Kind.DEBIT_CARD }.distinctBy { it.last4 }) {
            val open = candidates(f, accounts).filter { it.uid !in taken }
            when (open.size) {
                0 -> pick(f, Repository.NEW)
                1 -> { taken += open[0].uid; pick(f, open[0].uid) }
                else -> unclear++
            }
        }
        for (f in sure.filter { it.kind == Kind.DEBIT_CARD }) {
            // Its account can be one that is only being added now, so that one is named by its number.
            val old = candidates(f, accounts)
            val new = picks.filter { !it.card && !it.debitCard && it.bank == f.bank && it.target == Repository.NEW }
            val linked = old.firstOrNull { f.account.isNotEmpty() && it.last4.endsWith(f.account) }?.uid
                ?: new.firstOrNull { it.last4 == f.account }?.let { Repository.NEW + it.last4 }
            when {
                linked != null -> pick(f, linked)
                old.size + new.size == 1 -> pick(f, old.firstOrNull()?.uid ?: (Repository.NEW + new[0].last4))
                old.isEmpty() && new.isEmpty() -> if (f.own >= SURE) pick(f, Repository.NEW)
                else -> unclear++
            }
        }
        return Plan(picks, keys, unclear)
    }

    /** A first guess for each number: the bank's accounts in list order, the most used number first. Each account is used once. */
    fun suggest(found: List<Found>, accounts: List<Account>, now: Long = System.currentTimeMillis()): Map<String, String> {
        val taken = HashSet<String>(); val out = HashMap<String, String>()
        for (f in found.sortedByDescending { it.count }) {
            if (f.kind == Kind.DEBIT_CARD) {
                // Only when it is certain: the SMS said so, or the bank has one account. Otherwise the user picks.
                val own = candidates(f, accounts)
                val a = own.firstOrNull { f.account.isNotEmpty() && it.last4.endsWith(f.account) } ?: own.singleOrNull()
                if (a != null) out[f.key] = a.uid
                continue
            }
            val a = candidates(f, accounts).firstOrNull { it.uid !in taken }
            if (a != null) { taken += a.uid; out[f.key] = a.uid }
            // A number that is busy and recent but fits no account is most likely a real one the app doesn't have yet.
            else if (f.debits >= BUSY && now - f.last < RECENT_MS) out[f.key] = "NEW"
        }
        return out
    }

    private const val BUSY = 5
    private const val SURE = 2
    private const val RECENT_MS = 180L * 24 * 3600 * 1000

    /** Messages from an SMS backup file ({"listSms":[{"adress","body","time","type"}]}); only received ones, newer than [since]. */
    fun parseBackup(json: String, since: Long): List<Msg> {
        val arr = JSONObject(json).optJSONArray("listSms") ?: return emptyList()
        val out = ArrayList<Msg>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("type", 1) != 1) continue
            val time = o.optLong("time")
            if (time < since) continue
            val sender = o.optString("adress").ifEmpty { o.optString("address") }
            out += Msg(sender, o.optString("body"), time)
        }
        return out
    }
}
