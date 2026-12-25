package com.kharcha.app.sms

import android.content.Context
import android.net.Uri
import android.provider.Telephony
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.PendingStatus
import com.kharcha.app.data.APP_PREFIX
import com.kharcha.app.alerts.PaymentApps
import com.kharcha.app.alerts.AppKind
import com.kharcha.app.alerts.AlertText
import com.kharcha.app.data.Account
import com.kharcha.app.data.Pots
import com.kharcha.app.data.Reconcile
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Cards
import com.kharcha.app.data.Category
import com.kharcha.app.data.MerchantRule
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Seed
import com.kharcha.app.data.TxnType
import com.kharcha.app.work.Notifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Default merchant keyword -> (category, sub-category) guesses, using the default category names (see [place]). */
object CategoryGuesser {
    private val keywords: List<Pair<List<String>, Pair<String, String?>>> = listOf(
        listOf("swiggy", "zomato", "eternal", "eatsure", "dominos", "pizza", "kfc", "mcdonald", "burger", "restaurant", "cafe",
            "canteen", "tiffin", "dosa", "sweets", "bakery", "juice", "lassi", "momo", "eazydiner", "smoor") to ("Grocery/Food" to "Food Ordering"),
        listOf("bigbasket", "blinkit", "blinkmerce", "zepto", "instamart", "dmart", "d-mart", "grofers", "jiomart", "more retail",
            "reliance fresh", "grocery", "supermarket", "fruit", "vegetable", "fish", "nonveg", "chicken", "dairy") to ("Grocery/Food" to "Monthly Grocery"),
        listOf("petrol", "fuel", "hpcl", "hp pay", "iocl", "bpcl", "indianoil", "indian oil", "shell", "bharat petroleum",
            "filling station", "petroleum") to ("Transportation" to "Petrol"),
        listOf("uber", "olacabs", "ola cabs", "rapido", "metro", "fastag", "toll", "parking") to ("Transportation" to "Extra"),
        listOf("amazon", "flipkart", "myntra", "ajio", "nykaa", "meesho", "tata cliq", "croma", "decathlon") to ("Shopping & Leisure" to "Shopping"),
        listOf("netflix", "hotstar", "primevideo", "prime video", "spotify", "youtube", "sonyliv", "zee5", "jiocinema", "times prime") to ("Shopping & Leisure" to "OTT"),
        listOf("claude", "anthropic", "openai", "chatgpt") to ("Studies" to "Studies"),
        listOf("airtel", "jio", "vodafone", "vi recharge", "bsnl", "recharge") to ("Bills/Recharges" to "Mobile Recharge"),
        listOf("bookmyshow", "book my sho", "pvr", "inox", "cinema") to ("Shopping & Leisure" to "Entertainment"),
        listOf("indane", "hp gas", "bharatgas", "gas") to ("Bills/Recharges" to "Gas Bill"),
        listOf("bescom", "electricity", "tneb", "msedcl", "tata power", "adani elec", "power") to ("Electricity" to "Electricity Bill"),
        listOf("apollo", "pharmacy", "pharmeasy", "medplus", "1mg", "netmeds", "hospital", "clinic", "diagnostic", "practo",
            "chemist", "medical", "healthcare", "health labs", "pathlab", "dental", "derma") to ("Medical Expenses" to "Consultation"),
        listOf("makemytrip", "irctc", "indigo", "goibibo", "agoda", "airbnb", "cleartrip", "yatra", "oyo", "akasa", "air india",
            "vistara", "redbus", "confirmtkt", "confirm tkt", "flight") to ("Travel" to "Travel"),
        listOf("cult", "gym", "cricket", "sports") to ("Fitness & Sports" to "Gym"),
        listOf("salon", "parlour", "parlor", "urban company") to ("Parlor/Salon" to null),
        listOf("school", "fees", "tuition", "grayquest", "educational") to ("School Expenses" to "School Fees"),
        listOf("udemy", "coursera", "byju", "unacademy", "books") to ("Studies" to "Studies"),
        listOf("licindia", "lic of india", "licnew", "insurance", "insu", "godigit", "policy", "policybazaar") to ("Investments & Insurance" to "Life Insurance"),
        listOf("mutual fund", " sip ", "zerodha", "groww", "ppf", "bse clearing", "nse clearing", "indian clearing") to ("Investments & Insurance" to "MF & PPF"),
        listOf("maintenance", "maintainance", "society", "mygate", "nobroker") to ("Maintenance" to "Maintain"),
        listOf("broadband", "act fibernet", "dth", "tata play", "bill") to ("Bills/Recharges" to "Bills"),
        listOf("newspaper", "news paper") to ("Subscriptions" to "Newspaper"),
        listOf("salary", "sal ") to ("Salary" to null),
        listOf("interest") to ("Interest" to null),
        listOf("refund", "cashback", "reversal") to ("Refund & Cashback" to null),
    )

    fun guess(
        merchant: String, body: String, type: TxnType,
        categories: List<Category>, rules: List<MerchantRule>,
    ): Pair<Long?, Long?> {
        val key = Repository.merchantKey(merchant)
        if (key.isNotEmpty()) {
            val valid = rules.filter { r -> categories.any { c -> c.id == r.categoryId } }
            // Exact merchant first; otherwise a close name ("Swiggy" vs "Swiggy Instamart"), preferring the longest overlap.
            val hit = valid.firstOrNull { it.merchantKey == key }
                ?: valid.filter { !UpiAddress.isAddress(merchant) && Repository.sameMerchant(it.merchantKey, key) }
                    .maxByOrNull { minOf(it.merchantKey.length, key.length) }
            if (hit != null) return hit.categoryId to hit.subCategoryId
        }
        // Known businesses (named in the built-in directory), then generic keywords.
        MerchantDirectory.find(merchant)?.takeIf { !UpiAddress.isAddress(merchant) }?.let { vendor -> place(vendor.category, vendor.sub, type, categories)?.let { return it.first to it.second } }
        val hay = (merchant + " " + body).lowercase()
        for ((words, target) in keywords) if (words.any { hay.contains(it) }) place(target.first, target.second, type, categories)?.let { (parent, sub) ->
            return parent to (sub ?: if (target.second == null) categories.filter { it.parentId == parent }.singleOrNull()?.id else null)
        }
        return null to null
    }

    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Where a default category and sub-category are in the user's own list. They may have renamed them, so the category is also
     * found by its icon, and a sub-category by part of its name ("Petrol" in "Car & Bike Petrol") or in another category.
     */
    private fun place(name: String, sub: String?, type: TxnType, categories: List<Category>): Pair<Long, Long?>? {
        val tops = categories.filter { it.parentId == null && it.type == type }
        val icon = Seed.categories.firstOrNull { it.name == name }?.icon
        val parent = tops.firstOrNull { it.name.equals(name, true) } ?: tops.firstOrNull { it.icon == icon }
        if (sub == null) return parent?.let { it.id to null }
        val want = plain(sub)
        parent?.let { p ->
            val subs = categories.filter { it.parentId == p.id }
            (subs.firstOrNull { plain(it.name) == want } ?: subs.firstOrNull { plain(it.name).contains(want) })?.let { return p.id to it.id }
        }
        val ids = tops.map { it.id }.toSet()
        categories.filter { it.parentId in ids && plain(it.name) == want }.singleOrNull()?.let { return it.parentId!! to it.id }
        return parent?.let { it.id to null }
    }
}

object SmsProcessor {

    val bankHints = mapOf(
        "HDFC" to "HDFC", "AXIS" to "AXIS", "ICICI" to "ICICI", "SBI" to "SBI", "KOTAK" to "KOTAK", "HSBC" to "HSBC",
        "INDUS" to "INDUSIND", "IDFC" to "IDFC", "YES" to "YES", "BOB" to "BOB", "BARODA" to "BOB", "CITI" to "CITI",
        "AMEX" to "AMEX", "AUBANK" to "AU", "JUPITER" to "JUPITER", "ONECARD" to "ONECARD",
    )

    fun matchAccount(sender: String, body: String, last4: String, accounts: List<Account>): Long? {
        val live = accounts.filter { !it.archived }
        fun has(a: Account) = last4.isNotEmpty() && a.last4.isNotEmpty() && a.last4.endsWith(last4.takeLast(4))
        if (SmsParser.namesDebitCard(body) || (SmsParser.isDebitCard(body) && live.none { it.type == AccountType.CREDIT_CARD && has(it) }))
            return matchDebitCard(sender, body, last4, live)
        live.firstOrNull(::has)?.let { return it.id }
        // A shorter alert (from a UPI app, say) may give the debit card's number without saying what it is.
        linkedTo(last4, live, hintsIn("$sender $body"))?.let { return it.id }
        val isCard = body.contains("card", ignoreCase = true)
        // The bank that sent it. The text can name the other side's bank too.
        val bank = hintsIn(sender).ifEmpty { hintsIn(body) }.firstOrNull() ?: return null
        val candidates = live.filter { it.name.uppercase().replace(" ", "").contains(bank) }
        return (if (isCard) candidates.firstOrNull { it.type == AccountType.CREDIT_CARD } else candidates.firstOrNull { it.type == AccountType.BANK })
            ?.id ?: candidates.firstOrNull()?.id
    }

    /** The bank account a debit card belongs to: the one that lists the card, else the card's bank. Never a credit card. */
    private fun matchDebitCard(sender: String, body: String, last4: String, live: List<Account>): Long? {
        val banks = live.filter { it.type != AccountType.CREDIT_CARD }
        // The sender first: the body can name another bank as the shop.
        val hints = (hintsIn(sender) + hintsIn(body)).distinct()
        if (last4.isNotEmpty()) {
            linkedTo(last4, banks, hints)?.let { return it.id }
            banks.firstOrNull { it.last4.isNotEmpty() && it.last4.endsWith(last4) }?.let { return it.id }
        }
        for (bank in hints) banks.filter { it.type == AccountType.BANK && named(it, bank) }.let { l -> l.firstOrNull { it.parentUid.isEmpty() } ?: l.firstOrNull() }?.let { return it.id }
        return null
    }

    /** The account that lists debit card [last4]. Two banks' cards can end alike, so the bank decides then. */
    fun linkedTo(last4: String, accounts: List<Account>, hints: List<String>): Account? {
        val l = accounts.filter { !it.archived && last4.length == 4 && last4 in it.debitCardNumbers }
        return hints.firstNotNullOfOrNull { h -> l.firstOrNull { named(it, h) } } ?: l.firstOrNull()
    }

    internal fun hintsIn(text: String): List<String> {
        // "ravi.sbi@ybl" says where the other person banks.
        val s = UpiAddress.without(text).uppercase()
        return bankHints.entries.filter { s.contains(it.key) }.map { it.value }.distinct()
    }

    private fun named(a: Account, bank: String) = a.name.uppercase().replace(" ", "").contains(bank)

    /** The credit card an SMS is about: by its last 4 digits, else by the bank named next to "card". */
    fun matchCard(sender: String, body: String, cardLast4: String, accounts: List<Account>): Long? {
        val cards = accounts.filter { !it.archived && it.type == AccountType.CREDIT_CARD }
        if (cardLast4.isNotEmpty()) cards.firstOrNull { it.last4.isNotEmpty() && it.last4.endsWith(cardLast4) }?.let { return it.id }
        val at = body.indexOf("card", ignoreCase = true)
        val near = if (at >= 0) body.substring(maxOf(0, at - 40), minOf(body.length, at + 10)) else ""
        for (text in listOf(near, sender, body)) {
            for (bank in hintsIn(text)) cards.firstOrNull { named(it, bank) }?.let { return it.id }
        }
        return null
    }

    /** The bank account a card bill was paid from: by its last 4 digits, else by the sending bank. */
    fun matchBank(sender: String, accountLast4: String, accounts: List<Account>): Long? {
        val banks = accounts.filter { !it.archived && it.type != AccountType.CREDIT_CARD }
        linkedTo(accountLast4, banks, hintsIn(sender))?.let { return it.id }
        if (accountLast4.isNotEmpty()) banks.firstOrNull { it.last4.isNotEmpty() && it.last4.endsWith(accountLast4) }?.let { return it.id }
        for (bank in hintsIn(sender)) banks.firstOrNull { it.type == AccountType.BANK && named(it, bank) }?.let { return it.id }
        return null
    }

    /**
     * SMS are handled one at a time: the live receiver and an inbox scan can see the same messages at once, and
     * matching a card payment to its other half must not race.
     */
    private val lock = Mutex()

    /** Runs [block] while no message is being handled. */
    suspend fun <T> exclusive(block: suspend () -> T): T = lock.withLock { block() }

    /**
     * Parse one SMS and store it as a detected transaction (or add it directly when auto-add is on). Returns true if new.
     * [force]: the user asked for it, so also when it is from before they started fresh, or its entry was deleted.
     */
    suspend fun process(context: Context, sender: String, body: String, timestamp: Long, notify: Boolean, force: Boolean = false): Boolean {
        if (!SmsParser.isLikelyBankSender(sender)) return false
        val parsed = SmsParser.parse(body) ?: return false
        val app = context.applicationContext as KharchaApp
        if (notify) runCatching { AccountFinder.onMessage(app, sender, body, timestamp) }.onFailure { com.kharcha.app.util.SafeLog.w("Account not added", it) }
        return lock.withLock {
            // From before the user started fresh: already part of the balances they entered.
            val fresh = app.prefs.freshStart
            val print = "${timestamp / 60000}|${parsed.amount}|${body.hashCode()}"
            val new = if (timestamp < fresh && !force) false
            else if (app.repo.seenSms(sender, body, timestamp)) force && app.repo.deletedEntryOf(sender, body, timestamp)?.let { app.repo.restore(it, app.prefs.current.autoAddSms) } == true
            else if (timestamp < fresh) app.repo.keepingBalances(fresh) { record(context, sender, body, timestamp, notify, parsed, print) }
            else record(context, sender, body, timestamp, notify, parsed, print)
            // After a scan, once for all of them.
            if (new && notify) coverMoves(app)
            new
        }
    }

    /** A second copy of a notification this soon after the first is the app refreshing it, not another payment. */
    private const val REPOST_WINDOW = 60_000L

    /** The same for a notification from [pkg]: [key] and [timestamp] tell two alike ones apart. */
    suspend fun processNotification(context: Context, pkg: String, key: String, title: String, text: String, timestamp: Long, notify: Boolean): Boolean {
        val app = context.applicationContext as KharchaApp
        val source = PaymentApps.find(pkg)
        val kind = source?.kind ?: AppKind.BANK
        val alert = AlertText.read(kind, title, text) ?: return false
        val label = source?.label ?: pkg.substringAfterLast('.')
        val sender = alert.sender?.let { "$label · ${it.take(60)}" } ?: label
        return lock.withLock {
            if (timestamp < app.prefs.freshStart) return@withLock false
            // Not the text: apps add things like "tap to rate" to the same notification later.
            val print = "$APP_PREFIX$pkg|$timestamp|${key.hashCode()}|${alert.parsed.amount}|${alert.parsed.type}"
            if (app.db.pending().byFingerprint(print) != null ||
                app.db.pending().countSame(sender, alert.text, timestamp - REPOST_WINDOW, timestamp + REPOST_WINDOW) > 0) return@withLock false
            // Anyone can send an email that looks like a bank's, and its notification doesn't prove who did. So it is only
            // recorded by itself when it names one of the user's own accounts; otherwise it waits for their OK.
            val number = alert.parsed.last4.ifEmpty { alert.parsed.cardLast4 }
            val trusted = kind != AppKind.MAIL || (number.length >= 3 && app.db.accounts().all().any { (it.last4.isNotEmpty() && it.last4.endsWith(number)) || number in it.debitCardNumbers })
            record(context, sender, alert.text, timestamp, notify, alert.parsed, print, trusted, bankFromText = kind != AppKind.UPI).also { if (it && notify) coverMoves(app) }
        }
    }

    private suspend fun coverMoves(app: KharchaApp) {
        runCatching { com.kharcha.app.money.CoverMoves.check(app) }.onFailure { com.kharcha.app.util.SafeLog.w("Card bill transfers not checked", it) }
    }

    /** Remembers the bank's own balance from this SMS, to check the app's figure against it (see [Reconcile]). */
    private fun noteBalance(app: KharchaApp, body: String, timestamp: Long, accountId: Long?, accounts: List<Account>) {
        // Older than the balances the user entered when they started fresh.
        if (timestamp < app.prefs.freshStart) return
        val bal = SmsParser.balance(body) ?: return
        val a = accounts.firstOrNull { it.id == accountId } ?: return
        if (a.type == AccountType.CREDIT_CARD) return
        app.bankBalances.note(Reconcile.root(a, accounts).uid, bal, timestamp)
    }

    /** [trusted]: may be added without asking. [bankFromText]: false for UPI apps, where "Bobby" is a person and not the BOB bank. */
    private suspend fun record(
        context: Context, sender: String, body: String, timestamp: Long, notify: Boolean, parsed: ParsedSms, fingerprint: String,
        trusted: Boolean = true, bankFromText: Boolean = true,
    ): Boolean {
        val app = context.applicationContext as KharchaApp
        val repo = app.repo
        val accounts = repo.db.accounts().all()
        val categories = repo.db.categories().all()
        // The user's own name for this merchant (or the built-in vendor name) is shown; the SMS's own name is kept as the code.
        val shown = repo.nameFor(parsed.merchant, body)
        val rules = repo.rules()
        val (cat, sub) = CategoryGuesser.guess(shown, body, parsed.type, categories, rules)
            .takeIf { it.first != null } ?: CategoryGuesser.guess(parsed.merchant, body, parsed.type, categories, rules)
        val matched = if (bankFromText || parsed.last4.isNotEmpty()) matchAccount(if (bankFromText) sender else "", if (bankFromText) body else "", parsed.last4, accounts) else null
        // A debit card and its account are one place: an alert that names the card and one that names the account can be the same payment.
        val number = accounts.firstOrNull { it.id == matched }?.takeIf { parsed.last4 in it.debitCardNumbers && it.last4.isNotEmpty() }?.last4?.takeLast(4) ?: parsed.last4
        // The payment may be known already: the same one by SMS and by notification, or from the bank and the UPI app.
        val seen = PendingSms(
            fingerprint = fingerprint, sender = sender, body = body, timestamp = timestamp,
            // A refund is kept as a negative expense, so it comes off the same category's spending.
            amount = if (parsed.kind == SmsKind.REFUND) -parsed.amount else parsed.amount, type = parsed.type,
            merchant = shown, rawMerchant = parsed.merchant, last4 = number, accountId = null, categoryId = cat, subCategoryId = sub,
        )
        // A bank SMS names the real account; if the match is a pot, work from its main account.
        val mainId = matched?.let { id -> accounts.firstOrNull { it.id == id }?.let { Reconcile.root(it, accounts).id } }
        val accountId = mainId?.let { Pots.route(it, cat, accounts, categories) }
        val autoAdd = app.prefs.current.autoAddSms && trusted
        if (repo.mergeIfRepeated(seen, accountId)) {
            noteBalance(app, body, timestamp, matched, accounts)
            // An SMS that confirms a payment still waiting for the user's OK settles it.
            val waiting = app.db.pending().byFingerprint(fingerprint)?.takeIf { it.status == PendingStatus.PENDING }
            if (waiting != null && autoAdd) repo.defaultAccountId()?.let { repo.acceptPending(waiting, it) }
            return false
        }
        if (parsed.kind == SmsKind.CARD_PAYMENT) {
            // Paid with a debit card: the SMS names that card, so it says nothing about which credit card was paid.
            val card = if (SmsParser.isDebitCard(body)) null else matchCard(sender, body, parsed.cardLast4, accounts)
            val from = if (parsed.fromBank) matchBank(sender, parsed.last4, accounts) else null
            noteBalance(app, body, timestamp, from, accounts)
            return recordCardPayment(context, sender, body, timestamp, notify, parsed, fingerprint, accounts, card, from, autoAdd)
        }
        billPayment(sender, body, timestamp, parsed, accounts, repo)?.takeIf { !com.kharcha.app.money.CoverMoves.expects(app, matched, parsed.amount, timestamp) }?.let { m ->
            return recordCardPayment(context, sender, body, timestamp, notify, parsed, fingerprint, accounts, m.card, m.from, autoAdd)
        }
        noteBalance(app, body, timestamp, matched, accounts)
        val pending = seen.copy(accountId = accountId)
        val id = repo.addPending(pending)
        if (id <= 0) return false
        if (autoAdd) {
            val fallback = repo.defaultAccountId() ?: return true
            repo.acceptPending(pending.copy(id = id), fallback)
            if (notify) Notifier.smsAdded(context, pending)
            // After a scan, the app checks once for all of them.
            if (notify) runCatching { com.kharcha.app.work.BudgetAlerts.check(app) }
        } else if (notify) {
            Notifier.smsDetected(context, pending)
        }
        return true
    }

    private suspend fun recordCardPayment(
        context: Context, sender: String, body: String, timestamp: Long, notify: Boolean, parsed: ParsedSms,
        fingerprint: String, accounts: List<Account>, card: Long?, from: Long?, autoAdd: Boolean,
    ): Boolean {
        val app = context.applicationContext as KharchaApp
        val repo = app.repo
        val p = PendingSms(
            fingerprint = fingerprint, sender = sender, body = body, timestamp = timestamp, amount = parsed.amount,
            type = TxnType.TRANSFER, merchant = card?.let { c -> accounts.firstOrNull { it.id == c }?.name?.let { "$it bill" } } ?: "Credit card bill",
            last4 = parsed.last4.ifEmpty { parsed.cardLast4 }, accountId = from, categoryId = null, subCategoryId = null,
            toAccountId = card,
        )
        val r = repo.addCardPayment(p)
        if (r.pendingId <= 0) return false
        val held = repo.getPending(r.pendingId) ?: return r.isNew
        // Added as soon as the card is known. Paid from the default account until the bank's own SMS says which.
        val fallback = held.accountId ?: repo.defaultAccountId()
        if (autoAdd && held.toAccountId != null && fallback != null && repo.acceptPending(held, fallback)) {
            if (notify) Notifier.smsAdded(context, held)
        } else if (notify && r.isNew) {
            Notifier.smsDetected(context, held)
        }
        return r.isNew
    }

    /** A bill payment recognised by its amount: the [card] it paid, and the bank it came [from] if known. */
    data class BillMatch(val card: Long, val from: Long?)

    /**
     * An SMS with no "payment" wording that is still a card bill payment, because its amount is what a card owes:
     *  - money credited to a credit card (that card's bill, or the one card whose bill it matches);
     *  - money debited from a bank account matching exactly one card's bill (a purchase costing exactly the bill
     *    is rare; the user can change it if so).
     */
    suspend fun billPayment(sender: String, body: String, timestamp: Long, parsed: ParsedSms, accounts: List<Account>, repo: Repository): BillMatch? {
        if (parsed.kind != SmsKind.NORMAL || accounts.none { it.type == AccountType.CREDIT_CARD && !it.archived }) return null
        val day = java.time.Instant.ofEpochMilli(timestamp).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val aboutCard = parsed.cardLast4.isNotEmpty() ||
            (cardWord.containsMatchIn(body) && !SmsParser.isDebitCard(body))
        return when (parsed.type) {
            TxnType.INCOME -> {
                if (!aboutCard) return null
                val named = matchCard(sender, body, parsed.cardLast4, accounts)
                val g = Cards.billMatching(parsed.amount, accounts, repo.txnsBefore(timestamp), day, among = named) ?: return null
                BillMatch(named ?: g.main.id, from = null)
            }
            TxnType.EXPENSE -> {
                val bank = matchAccount(sender, body, parsed.last4, accounts)
                    ?.takeIf { id -> accounts.firstOrNull { it.id == id }?.type != AccountType.CREDIT_CARD }
                // Paid to a card by its number: "NEFT ... to A/c ***2222", where 2222 is one of the user's cards.
                // (Only from a bank account: a card's own purchase SMS also shows that card's number.)
                if (bank != null) cardNamedIn(body, parsed.last4, accounts)?.let { return BillMatch(it, from = bank) }
                if (aboutCard || bank == null) return null
                val g = Cards.billMatching(parsed.amount, accounts, repo.txnsBefore(timestamp), day) ?: return null
                BillMatch(g.main.id, from = bank)
            }
            else -> null
        }
    }

    /** One of the user's credit cards whose number a debit SMS names (other than the debited account's). */
    fun cardNamedIn(body: String, debitedLast4: String, accounts: List<Account>): Long? {
        val numbers = maskedNumber.findAll(body).map { it.groupValues[1].takeLast(4) }.filter { it != debitedLast4.takeLast(4) }.toSet()
        if (numbers.isEmpty()) return null
        return accounts.filter { !it.archived && it.type == AccountType.CREDIT_CARD && it.last4.length >= 4 && it.last4.takeLast(4) in numbers }
            .singleOrNull()?.id
    }

    /** "XX2222", "***2222", "x2222", "ending 2222". */
    private val maskedNumber = Regex("""(?i)(?:[x*]{1,}\s*|ending\s+(?:with\s+|in\s+)?)(\d{4,6})\b""")

    private val cardWord = Regex("""(?i)(credit\s*card|\bcard\b|\bcc\b)""")

    /** A scan of past SMS the user asked for. [left] is null once it is done. */
    data class Scan(val days: Int, val left: Int?, val added: Int = 0, val read: Int = 0, val failed: Boolean = false)

    private val _scan = MutableStateFlow<Scan?>(null)
    val scan: StateFlow<Scan?> = _scan.asStateFlow()
    fun scanSeen() { _scan.update { if (it?.left == null) null else it } }

    /** Reads the last [days] days again, whatever was read, deleted or erased before. Goes on when the screen is closed. */
    fun startScan(app: KharchaApp, days: Int) {
        if (_scan.value?.left != null) return
        _scan.value = Scan(days, left = 0)
        app.appScope.launch {
            val done = runCatching { scanInbox(app, days, force = true) { left, added, read -> _scan.value = Scan(days, left, added, read) } }
            done.onFailure { com.kharcha.app.util.SafeLog.w("Scan stopped", it) }
            coverMoves(app)
            _scan.value = (_scan.value ?: Scan(days, 0)).copy(left = null, failed = done.isFailure)
        }
    }

    /** Scan the SMS inbox for the last [days] days. Returns number of new transactions found. [force]: see [process]. */
    suspend fun scanInbox(context: Context, days: Int, force: Boolean = false, progress: (left: Int, added: Int, read: Int) -> Unit = { _, _, _ -> }): Int {
        // The accounts first, so each payment lands on the right one.
        runCatching { AccountFinder.run(context.applicationContext as KharchaApp, tell = false) }.onFailure { com.kharcha.app.util.SafeLog.w("Accounts not added", it) }
        return readInbox(context, System.currentTimeMillis() - days * 24L * 3600 * 1000, force, progress)
    }

    private suspend fun readInbox(context: Context, since: Long, force: Boolean, progress: (Int, Int, Int) -> Unit = { _, _, _ -> }): Int {
        var found = 0; var read = 0
        // Oldest first: a card's bill is recognised by what was spent on the card before.
        val cursor = context.contentResolver.query(
            Uri.parse("content://sms/inbox"),
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} ASC"
        ) ?: error("No SMS inbox")
        cursor.use {
            while (it.moveToNext()) {
                val addr = it.getString(0) ?: continue
                val body = it.getString(1) ?: continue
                val date = it.getLong(2)
                // One unreadable message must not stop the scan.
                if (runCatching { process(context, addr, body, date, notify = false, force = force) }.getOrElse { e -> com.kharcha.app.util.SafeLog.w("SMS skipped", e); false }) found++
                if (SmsParser.isLikelyBankSender(addr) && SmsParser.parse(body) != null) read++
                progress(it.count - it.position - 1, found, read)
            }
        }
        return found
    }

    /**
     * Records SMS that came while the phone kept the app from running. Looks at what arrived since the last time (a week at
     * most); the first time there is nothing to compare with, so it only notes the time.
     */
    suspend fun catchUp(app: KharchaApp) {
        val sp = app.getSharedPreferences("app", Context.MODE_PRIVATE)
        val can = app.prefs.current.smsTracking && app.checkSelfPermission(android.Manifest.permission.READ_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!can) { sp.edit().remove("smsReadTo").apply(); return }
        val now = System.currentTimeMillis()
        val last = sp.getLong("smsReadTo", 0)
        if (last > 0) readInbox(app, maxOf(last - 3_600_000L, now - 7L * 24 * 3_600_000), force = false)
        sp.edit().putLong("smsReadTo", now).apply()
        coverMoves(app)
    }
}
