package com.kharcha.app.data

import androidx.room.withTransaction
import com.kharcha.app.util.Fmt
import com.kharcha.app.util.Period
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

data class AccountBalance(val account: Account, val balance: Double)

/** [pendingId] holds the payment (or -1 when nothing needs adding); [isNew] when a new entry was created for it. */
data class CardPaymentResult(val pendingId: Long, val isNew: Boolean)

/**
 * All user edits go through here, so every write gets a sync id + timestamp and every delete leaves a tombstone.
 * [onLocalChange] lets the app schedule a Google Drive sync after edits.
 */
class Repository(
    val db: AppDatabase,
    /** Who new transactions belong to on this phone. */
    private val myPersonId: () -> String = { "" },
    val notes: DuplicateNotes = MemoryDuplicateNotes(),
    private val onLocalChange: () -> Unit = {},
) {

    val categories: Flow<List<Category>> = db.categories().observeAll()
    val accounts: Flow<List<Account>> = db.accounts().observeAll()
    val bills: Flow<List<Bill>> = db.bills().observeAll()
    val loans: Flow<List<Loan>> = db.loans().observeAll()
    val pending: Flow<List<PendingSms>> = db.pending().observePending()
    val allTxns: Flow<List<Txn>> = db.txns().observeAll()
    val people: Flow<List<Person>> = db.people().observeAll()

    /** Expense uid -> amount paid back so far. */
    val reimbursed: Flow<Map<String, Double>> = db.txns().observeReimbursed().map { l -> l.associate { it.uid to it.total } }

    fun txnsIn(period: Period): Flow<List<Txn>> = db.txns().observeBetween(period.startMillis, period.endMillis)
    fun txnsBetween(startMillis: Long, endMillis: Long): Flow<List<Txn>> = db.txns().observeBetween(startMillis, endMillis)
    fun txnsForAccount(id: Long): Flow<List<Txn>> = db.txns().observeForAccount(id)

    val balances: Flow<List<AccountBalance>> = combine(
        accounts, db.txns().observeOutflows(), db.txns().observeTransfersIn()
    ) { accs, out, inn ->
        val o = out.associate { it.id to it.delta }
        val i = inn.associate { it.id to it.delta }
        accs.map { AccountBalance(it, it.openingBalance + (o[it.id] ?: 0.0) + (i[it.id] ?: 0.0)) }
    }

    private fun now() = System.currentTimeMillis()

    private suspend fun tombstone(uid: String, table: String) {
        if (uid.isNotEmpty()) db.tombstones().insertAll(listOf(Tombstone(uid, table, now())))
    }

    // ---------------- Transactions ----------------

    suspend fun getTxn(id: Long) = db.txns().get(id)
    suspend fun getTxnByUid(uid: String) = if (uid.isEmpty()) null else db.txns().byUid(uid)

    suspend fun saveTxn(t: Txn): Long {
        val id = db.withTransaction { saveTxnInTx(t) }
        onLocalChange()
        return id
    }

    private suspend fun saveTxnInTx(t: Txn, learn: Boolean = true): Long {
        val existing = if (t.id != 0L) db.txns().get(t.id) else null
        val stamped = t.copy(
            uid = t.uid.ifEmpty { existing?.uid ?: newUid() }, updatedAt = now(),
            rawMerchant = t.rawMerchant.ifEmpty { existing?.rawMerchant.orEmpty() },
            smsRef = t.smsRef.ifEmpty { existing?.smsRef.orEmpty() },
            owner = t.owner.ifEmpty { existing?.owner?.ifEmpty { null } ?: myPersonId() },
        )
        val id = if (stamped.id == 0L) db.txns().insert(stamped) else {
            db.txns().update(stamped); stamped.id
        }
        // Reimbursements follow their expense's category and person, so the expense nets out in the right place.
        if (stamped.type == TxnType.EXPENSE && !stamped.isMoneyBack) {
            db.txns().reimbursementsOf(stamped.uid)
                .filter { it.categoryId != stamped.categoryId || it.subCategoryId != stamped.subCategoryId || it.owner != stamped.owner }
                .forEach { db.txns().update(it.copy(categoryId = stamped.categoryId, subCategoryId = stamped.subCategoryId, owner = stamped.owner, updatedAt = now())) }
        }
        if (learn) learn(stamped)
        return id
    }

    /**
     * Money moved between two of the user's own accounts arrives as two SMS: a debit on one and a credit on the other.
     * Recorded on their own they would count as spending and income. When there is no doubt that the payment just recorded
     * as [id] has its other half (see [OwnTransfers]), the two become one transfer. Returns whether they did.
     */
    private suspend fun pairOwnTransferInTx(id: Long, provenOnly: Boolean = false): Boolean {
        val t = db.txns().get(id) ?: return false
        val rules = ownTransferRules()
        if (!rules.eligible(t)) return false
        // Wide enough to also see what else the other half could belong to.
        val all = sides(rules, db.txns().between(t.timestamp - Duplicates.REF_WINDOW, t.timestamp + Duplicates.REF_WINDOW + 1).filter { kotlin.math.abs(it.amount - t.amount) < 0.005 })
        val me = all.firstOrNull { it.txn.id == id } ?: return false
        val half = rules.half(me, all, provenOnly) ?: return false
        if (t.type == TxnType.EXPENSE) joinInTx(me, half) else joinInTx(half, me)
        return true
    }

    private suspend fun ownTransferRules() = OwnTransfers(db.accounts().all(), ownNameTokens(), notes::isSeparate)

    /** The payments among [txns] that could be half a transfer: read on this phone, and not already paid back by someone. */
    private suspend fun sides(rules: OwnTransfers, txns: List<Txn>): List<OwnTransfers.Side> = txns.filter(rules::eligible).mapNotNull { t ->
        if (t.type == TxnType.EXPENSE && t.uid.isNotEmpty() && db.txns().reimbursementsOf(t.uid).isNotEmpty()) null
        else db.pending().byFingerprint(t.smsRef)?.let { OwnTransfers.Side(t, it) }
    }

    private suspend fun joinInTx(out: OwnTransfers.Side, into: OwnTransfers.Side) {
        // The messages keep what was recorded, so the two can be brought back.
        for (s in listOf(out, into)) {
            db.pending().update(s.alert.copy(merchant = s.txn.merchant, rawMerchant = s.txn.rawMerchant, categoryId = s.txn.categoryId, subCategoryId = s.txn.subCategoryId))
            db.txns().delete(s.txn.id); tombstone(s.txn.uid, TABLE_TXNS)
        }
        val uid = newUid()
        notes.setJoined(uid, into.alert.fingerprint)
        db.txns().insert(Txn(
            uid = uid, updatedAt = now(), type = TxnType.TRANSFER, amount = out.txn.amount, accountId = out.txn.accountId,
            toAccountId = into.txn.accountId, timestamp = out.txn.timestamp, merchant = "Own transfer", source = "SMS",
            note = listOf(out.txn.note, into.txn.note).filter { it.isNotBlank() }.distinct().joinToString(" · "),
            tags = (out.txn.tags.split(',') + into.txn.tags.split(',')).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(","),
            owner = out.txn.owner.ifEmpty { myPersonId() }, smsRef = out.txn.smsRef,
        ))
    }

    /** Debits and credits of the last [OwnTransfers.ASK_DAYS] days that may be one transfer, for the user to decide. */
    val possibleTransfers: Flow<List<Pair<Txn, Txn>>> = combine(allTxns, accounts, people, notes.changes) { txns, _, _, _ ->
        val since = now() - OwnTransfers.ASK_DAYS * 24 * 3600 * 1000
        val rules = ownTransferRules()
        val recent = txns.filter { it.timestamp >= since && rules.eligible(it) }
        // Only amounts that both left and arrived are worth reading the messages for.
        val both = recent.groupBy { Math.round(it.amount * 100) }.values.filter { l -> l.any { it.type == TxnType.EXPENSE } && l.any { it.type == TxnType.INCOME } }.flatten()
        rules.questions(sides(rules, both)).map { (a, b) -> a.txn to b.txn }
    }.flowOn(kotlinx.coroutines.Dispatchers.IO)

    /** The user says [out] and [into] are one transfer. Returns a problem, or null. */
    suspend fun joinTransfer(out: Txn, into: Txn): String? {
        val problem = db.withTransaction {
            val rules = ownTransferRules()
            val s = sides(rules, listOfNotNull(db.txns().get(out.id), db.txns().get(into.id)))
            if (s.size < 2) return@withTransaction "One of them has changed. Open it to check."
            joinInTx(s[0], s[1]); null
        }
        if (problem == null) onLocalChange()
        return problem
    }

    fun notTransfer(out: Txn, into: Txn) = notes.setSeparate(out.smsRef, into.smsRef)

    /** The message about the money arriving, for a transfer joined from two on this phone. */
    suspend fun arrivalOf(t: Txn): PendingSms? =
        if (t.type != TxnType.TRANSFER || t.smsRef.isEmpty()) null else notes.joined(t.uid)?.let { db.pending().byFingerprint(it) }

    /** Brings back the payment and the income a transfer was joined from. They are not joined again. */
    suspend fun splitTransfer(id: Long): Boolean {
        val done = db.withTransaction {
            val t = db.txns().get(id)?.takeIf { it.source != "COVER" } ?: return@withTransaction false
            val into = arrivalOf(t) ?: return@withTransaction false
            val out = smsFor(t) ?: return@withTransaction false
            notes.setSeparate(out.fingerprint, into.fingerprint)
            for ((p, account) in listOf(out to t.accountId, into to (t.toAccountId ?: return@withTransaction false))) db.txns().insert(Txn(
                uid = newUid(), updatedAt = now(), type = p.type, amount = p.amount, categoryId = p.categoryId, subCategoryId = p.subCategoryId, accountId = account,
                timestamp = p.timestamp, merchant = p.merchant, rawMerchant = p.rawMerchant, source = "SMS", smsRef = p.fingerprint, owner = t.owner,
                note = if (p === out) t.note else "", tags = if (p === out) t.tags else "",
            ))
            db.txns().delete(t.id); tombstone(t.uid, TABLE_TXNS)
            true
        }
        if (done) onLocalChange()
        return done
    }

    /**
     * Joins transfers between the user's own accounts that older versions recorded as a spend and an income, going by the
     * bank reference both SMS carry. Returns how many.
     */
    suspend fun joinOwnTransfers(): Int {
        var n = 0
        db.withTransaction {
            val accounts = db.accounts().all()
            for (p in db.pending().added().filter { it.type == TxnType.EXPENSE && it.amount > 0 && Duplicates.transferRefs(it.body).isNotEmpty() }) {
                val t = db.txns().fromAlert(p.fingerprint).singleOrNull() ?: continue
                // The account number may have been missed then; an account the user chose stays.
                val number = if (p.last4.isEmpty()) com.kharcha.app.sms.SmsParser.parse(p.body)?.last4.orEmpty() else ""
                val real = accounts.firstOrNull { number.length == 4 && !it.archived && it.last4.endsWith(number) }
                val moved = real != null && t.accountId == (p.accountId ?: defaultAccountId()) && t.accountId != real.id && Reconcile.root(accounts.first { it.id == t.accountId }, accounts).id != real.id
                if (moved) db.txns().update(t.copy(accountId = real!!.id, updatedAt = now()))
                if (pairOwnTransferInTx(t.id, provenOnly = true)) n++ else if (moved) db.txns().update(t)
            }
        }
        if (n > 0) onLocalChange()
        return n
    }

    /** The phone owner's name, as words of 4+ letters ("Asha Verma" -> asha, verma), for spotting self transfers. */
    private suspend fun ownNameTokens(): List<String> =
        db.people().all().firstOrNull { it.uid == myPersonId() }?.name.orEmpty().lowercase()
            .split(Regex("[^a-z]+")).filter { it.length >= 4 && it != "self" }

    /** Deletes a transaction. Deleting an expense also deletes the reimbursements recorded against it. */
    suspend fun deleteTxn(id: Long) {
        db.withTransaction {
            val t = db.txns().get(id) ?: return@withTransaction
            val linked = if (t.uid.isNotEmpty() && !t.isMoneyBack) db.txns().reimbursementsOf(t.uid) else emptyList()
            val siblings = if (t.splitGroup.isNotEmpty()) db.txns().inSplit(t.splitGroup).filter { it.id != t.id } else emptyList()
            (listOf(t) + linked + siblings).forEach {
                db.txns().delete(it.id)
                tombstone(it.uid, TABLE_TXNS)
            }
        }
        onLocalChange()
    }

    // ---------- Money set aside for card bills (see CoverMoves) ----------

    suspend fun saveCover(parts: List<Txn>) {
        db.withTransaction { parts.forEach { saveTxnInTx(it, learn = false) } }
        onLocalChange()
    }

    /** [reported], recorded from the bank's alerts, is the transfer already recorded as [parts]: it goes, its alerts stay with them. */
    suspend fun attachToCover(parts: List<Txn>, reported: Txn) {
        db.withTransaction {
            val t = db.txns().get(reported.id) ?: return@withTransaction
            val rows = parts.mapNotNull { db.txns().byUid(it.uid) }
            val arrival = if (t.type == TxnType.INCOME) t.smsRef else arrivalOf(t)?.fingerprint
            if (arrival != null) rows.forEach { notes.setJoined(it.uid, arrival) }
            if (t.type != TxnType.INCOME) rows.forEach { db.txns().update(it.copy(smsRef = t.smsRef, timestamp = t.timestamp, updatedAt = now())) }
            db.txns().delete(t.id); tombstone(t.uid, TABLE_TXNS)
        }
        onLocalChange()
    }

    /** Deletes [parts] and records again, by themselves, the bank's alerts they had taken in. Returns those alerts. */
    suspend fun undoCover(parts: List<Txn>): Set<String> {
        val alerts = db.withTransaction {
            val rows = parts.mapNotNull { db.txns().byUid(it.uid) }
            val found = rows.flatMap { listOfNotNull(smsFor(it), arrivalOf(it)) }.distinctBy { it.id }
            rows.forEach { db.txns().delete(it.id); tombstone(it.uid, TABLE_TXNS) }
            found.sortedBy { it.timestamp }.forEach { restore(it, add = true) }
            found
        }
        onLocalChange()
        return alerts.map { it.fingerprint }.toSet()
    }

    /** Whether [t] names a shop or a person other than the user. */
    suspend fun namesSomeoneElse(t: Txn) = ownTransferRules().namesSomeoneElse(t.merchant)

    // ---------- Splitting a purchase across categories ----------

    class SplitPart(val categoryId: Long?, val subCategoryId: Long?, val amount: Double)

    /** All the rows of the purchase [t] belongs to: just [t] unless it is split. */
    suspend fun splitOf(t: Txn): List<Txn> = if (t.splitGroup.isEmpty()) listOf(t) else db.txns().inSplit(t.splitGroup).ifEmpty { listOf(t) }

    /**
     * Records [base] as one row per category in [parts] (at least two, each over zero), sharing a split id. An existing
     * purchase being split, or an already-split one being edited, has its rows reused so nothing is double counted.
     * Returns an error message, or null when saved.
     */
    suspend fun saveSplit(base: Txn, parts: List<SplitPart>, fromPending: Long = 0): String? {
        if (parts.size < 2) return "Add at least two categories"
        if (parts.any { it.amount <= 0.0 }) return "Every part needs an amount"
        if (base.type != TxnType.EXPENSE) return "Only expenses can be split"
        var error: String? = null
        db.withTransaction {
            val group = base.splitGroup.ifEmpty { newUid() }
            val old = db.txns().inSplit(group).toMutableList()
            if (base.id != 0L && old.none { it.id == base.id }) db.txns().get(base.id)?.let { old.add(0, it) }
            if (old.any { it.uid.isNotEmpty() && db.txns().reimbursementsOf(it.uid).isNotEmpty() }) {
                error = "Remove its reimbursements before splitting"; return@withTransaction
            }
            val sms = if (fromPending > 0) db.pending().get(fromPending) else null
            val raw = if (base.rawMerchant.isEmpty()) sms?.rawMerchant.orEmpty() else base.rawMerchant
            parts.forEachIndexed { i, p ->
                val reuse = old.getOrNull(i)
                saveTxnInTx(
                    base.copy(id = reuse?.id ?: 0, uid = reuse?.uid.orEmpty(), amount = p.amount, categoryId = p.categoryId,
                        subCategoryId = p.subCategoryId, splitGroup = group, rawMerchant = raw, smsRef = sms?.fingerprint.orEmpty()),
                    learn = false,
                )
            }
            old.drop(parts.size).forEach { db.txns().delete(it.id); tombstone(it.uid, TABLE_TXNS) }
            if (fromPending > 0) db.pending().setStatus(fromPending, PendingStatus.ADDED)
        }
        if (error == null) onLocalChange()
        return error
    }

    /** Turns a split back into one row: the first part's row stays (the caller saves it with the whole amount), the rest go. */
    suspend fun collapseSplit(group: String): Txn? {
        var keep: Txn? = null
        db.withTransaction {
            val rows = db.txns().inSplit(group)
            keep = rows.firstOrNull()
            rows.drop(1).forEach { db.txns().delete(it.id); tombstone(it.uid, TABLE_TXNS) }
        }
        return keep
    }

    // ---------- Loans and EMIs ----------

    suspend fun saveLoan(l: Loan): Long {
        val existing = if (l.id != 0L) db.loans().get(l.id) else null
        val stamped = l.copy(uid = l.uid.ifEmpty { existing?.uid ?: newUid() }, updatedAt = now())
        val id = db.loans().upsert(stamped).let { if (stamped.id != 0L) stamped.id else it }
        onLocalChange()
        return id
    }

    suspend fun deleteLoan(id: Long) {
        val l = db.loans().get(id)
        db.loans().delete(id)
        l?.let { tombstone(it.uid, TABLE_LOANS) }
        onLocalChange()
    }

    suspend fun getLoan(id: Long) = db.loans().get(id)

    /** The EMI payments recorded for a loan, newest first. */
    fun loanPayments(loanUid: String): Flow<List<Txn>> = db.txns().observeForLoan(loanUid)

    /** EMIs paid so far: the ones before the loan was added here plus the payments recorded. */
    suspend fun paidCount(l: Loan): Int = l.paidBefore + db.txns().forLoan(l.uid).count { !it.isMoneyBack && it.amount > 0 }

    /**
     * Records the next EMI as an expense from the loan's account. Every phone gives instalment number k the same id,
     * so paying it on two phones is one payment. Returns false if that instalment is already recorded or none is left.
     */
    suspend fun payLoanEmi(l: Loan, amount: Double = l.emi, on: LocalDate = LocalDate.now()): Boolean {
        val k = paidCount(l) + 1
        if (k > l.tenureMonths) return false
        val uid = "loan:${l.uid}:$k"
        if (db.txns().byUid(uid) != null) return false
        saveFromForm(Txn(
            uid = uid, type = TxnType.EXPENSE, amount = amount, categoryId = l.categoryId, subCategoryId = l.subCategoryId,
            accountId = l.accountId, timestamp = Fmt.millis(on.atTime(LocalTime.now())), merchant = l.name,
            note = "EMI $k of ${l.tenureMonths}", source = "LOAN", loanUid = l.uid,
        ))
        return true
    }

    /** The loan whose next EMI a debit of [amount] on [timestamp] most likely is, if any. */
    suspend fun matchLoan(amount: Double, timestamp: Long): Loan? {
        val day = Fmt.toDateTime(timestamp).toLocalDate().toEpochDay()
        return db.loans().all().filter { it.active && LoanMath.looksLikeEmi(it, amount) }.firstOrNull { l ->
            val next = LoanMath.status(l, paidCount(l)).next ?: return@firstOrNull false
            kotlin.math.abs(next.due.toEpochDay() - day) <= LOAN_MATCH_DAYS
        }
    }

    suspend fun reimbursementsOf(expense: Txn): List<Txn> =
        if (expense.uid.isEmpty()) emptyList() else db.txns().reimbursementsOf(expense.uid)

    /** Recent expenses that a reimbursement can be recorded against. */
    suspend fun reimbursableExpenses(days: Int = 180): List<Txn> =
        db.txns().expensesSince(System.currentTimeMillis() - days * 24L * 3600 * 1000).filter { !it.isMoneyBack }

    /**
     * Records money received for [expense] (an employer or friend paying it back). Only what isn't paid back stays as
     * spending. [replacing] is the reimbursement being edited, if any; [fromPending] marks a detected SMS as used.
     * Returns null on success, or why it couldn't be saved.
     */
    suspend fun saveReimbursement(
        expense: Txn, amount: Double, accountId: Long, timestamp: Long, note: String,
        replacing: Txn? = null, fromPending: Long = 0, merchant: String = "",
    ): String? {
        if (amount <= 0) return "Enter an amount"
        if (expense.type != TxnType.EXPENSE || expense.isMoneyBack || expense.uid.isEmpty()) return "Choose an expense to pay back"
        if (replacing != null && replacing.uid == expense.uid) return "An expense can't pay back itself"
        val result = db.withTransaction {
            val others = db.txns().reimbursementsOf(expense.uid).filter { it.id != replacing?.id }
            val left = expense.amount + others.sumOf { it.amount }
            if (amount > left + 0.005) return@withTransaction "Only ${Fmt.money(left.coerceAtLeast(0.0))} of this expense is left to pay back"
            saveTxnInTx(
                Txn(
                    id = replacing?.id ?: 0, uid = replacing?.uid ?: "",
                    type = TxnType.EXPENSE, amount = -amount, categoryId = expense.categoryId, subCategoryId = expense.subCategoryId,
                    accountId = accountId, timestamp = timestamp, merchant = merchant.ifBlank { expense.merchant }, note = note,
                    source = replacing?.source ?: if (fromPending > 0) "SMS" else "MANUAL", owner = expense.owner, reimburses = expense.uid,
                )
            )
            if (fromPending > 0) db.pending().setStatus(fromPending, PendingStatus.ADDED)
            null
        }
        if (result == null) onLocalChange()
        return result
    }

    /**
     * Credits SMS tracking found since shortly before [expense] (money rarely comes back before it is spent):
     * SMS still waiting in Detected, and credits already added as income. Newest first.
     */
    suspend fun smsCreditsFor(expense: Txn): List<SmsCredit> {
        val since = expense.timestamp - 86_400_000L
        val waiting = db.pending().pendingCreditsSince(since).map { SmsCredit(it.amount, it.timestamp, it.merchant, it.accountId, pending = it) }
        val added = db.txns().smsIncomeSince(since).map { SmsCredit(it.amount, it.timestamp, it.merchant, it.accountId, recorded = it) }
        return (waiting + added).sortedByDescending { it.timestamp }
    }

    /** Saves a transaction entered on the add/edit screen, and marks the SMS or bill it came from as done. */
    suspend fun saveFromForm(t: Txn, fromPending: Long = 0, fromBill: Long = 0): Long {
        val id = db.withTransaction {
            val sms = if (fromPending > 0) db.pending().get(fromPending) else null
            val raw = if (t.rawMerchant.isEmpty()) sms?.rawMerchant.orEmpty() else t.rawMerchant
            val id = saveTxnInTx(t.copy(rawMerchant = raw, smsRef = if (t.smsRef.isEmpty()) sms?.fingerprint.orEmpty() else t.smsRef))
            if (fromPending > 0) db.pending().setStatus(fromPending, PendingStatus.ADDED)
            if (fromBill > 0) db.bills().get(fromBill)?.let { advanceBillInTx(it) }
            id
        }
        onLocalChange()
        return id
    }

    suspend fun getBill(id: Long) = db.bills().get(id)

    /** Transactions recorded before [ts]: what a card owed when an SMS arrived. */
    suspend fun txnsBefore(ts: Long) = db.txns().between(0, ts)

    // ---------- Merchant names ----------

    /** What to show for a merchant an SMS named: the user's own name for it, else the built-in vendor name, else as given. */
    suspend fun nameFor(raw: String, body: String = ""): String =
        db.aliases().get(merchantKey(raw))?.name ?: oldAlias(raw, body) ?:
            if (com.kharcha.app.sms.UpiAddress.isAddress(raw)) raw else com.kharcha.app.sms.MerchantDirectory.displayName(raw)

    /** A name the user gave when the app still called this UPI address by its first word only ("Swiggy" for "swiggy.stores@..."). */
    private suspend fun oldAlias(raw: String, body: String): String? {
        val address = com.kharcha.app.sms.UpiAddress.find(body.replace('\n', ' ')) ?: return null
        if (com.kharcha.app.sms.UpiAddress.nameOf(address) != raw) return null
        val old = merchantKey(com.kharcha.app.sms.UpiAddress.oldNameOf(address))
        // A code that was called just "Paytm" could be any shop.
        if (com.kharcha.app.sms.UpiAddress.isAddress(raw) && old != merchantKey(address.substringBefore('@'))) return null
        return old.takeIf { it.length >= 4 }?.let { db.aliases().get(it)?.name }
    }

    private fun codeOf(t: Txn) = t.rawMerchant.ifEmpty { t.merchant }
    private fun codeOf(p: PendingSms) = p.rawMerchant.ifEmpty { p.merchant }

    /**
     * How many other recorded transactions and waiting SMS carry the merchant code [code] and would change if it
     * were renamed to [newName]. [exceptTxn] / [exceptPending] is the one being edited.
     */
    suspend fun renameCount(code: String, newName: String, exceptTxn: Long = 0, exceptPending: Long = 0): Int {
        val key = merchantKey(code)
        if (key.isEmpty()) return 0
        val txns = db.txns().all().count { it.id != exceptTxn && it.type != TxnType.TRANSFER && merchantKey(codeOf(it)) == key && it.merchant != newName }
        val waiting = db.pending().pendingNow().count { it.id != exceptPending && it.type != TxnType.TRANSFER && merchantKey(codeOf(it)) == key && it.merchant != newName }
        return txns + waiting
    }

    /**
     * Names the merchant code [code] as [newName]: every recorded transaction and waiting SMS with that code is
     * renamed now, and later SMS with the code are named the same. Returns how many were renamed.
     */
    suspend fun renameMerchant(code: String, newName: String): Int {
        val key = merchantKey(code)
        val name = newName.trim()
        if (key.isEmpty() || name.isEmpty()) return 0
        var n = 0
        db.withTransaction {
            db.aliases().upsert(MerchantAlias(key, name, now()))
            db.txns().all().filter { it.type != TxnType.TRANSFER && merchantKey(codeOf(it)) == key && it.merchant != name }.forEach {
                db.txns().update(it.copy(merchant = name, rawMerchant = codeOf(it), updatedAt = now())); n++
            }
            db.pending().pendingNow().filter { it.type != TxnType.TRANSFER && merchantKey(codeOf(it)) == key && it.merchant != name }.forEach {
                db.pending().update(it.copy(merchant = name, rawMerchant = codeOf(it))); n++
            }
        }
        onLocalChange()
        return n
    }

    /** Remember merchant -> category so future SMS from this merchant are auto-categorised. */
    private suspend fun learn(t: Txn) {
        val key = merchantKey(t.merchant)
        if (key.isNotEmpty() && t.categoryId != null && t.type != TxnType.TRANSFER) {
            db.rules().upsert(MerchantRule(key, t.categoryId, t.subCategoryId, now()))
            // Bank SMS from the same merchant still waiting for review get the category just chosen.
            db.pending().pendingNow()
                .filter { it.type == t.type && sameName(it.merchant, t.merchant) }
                .forEach { db.pending().setCategory(it.id, t.categoryId, t.subCategoryId) }
        }
    }

    // ---------------- People ----------------

    /** Makes sure this phone's person exists and that older transactions belong to someone. */
    suspend fun ensureSelf() {
        val me = myPersonId()
        if (me.isEmpty()) return
        if (db.people().get(me) == null) db.people().upsert(Person(me, "", PERSON_COLORS[0], now()))
        db.txns().claimUnowned(me, now())
    }

    suspend fun savePerson(p: Person) {
        db.people().upsert(p.copy(updatedAt = now()))
        onLocalChange()
    }

    /**
     * This phone now acts as [uid] (an existing household member). The person it used before is removed if it
     * has no transactions, so it doesn't linger as a ghost member.
     */
    suspend fun switchSelf(uid: String, previous: String) {
        if (uid == previous) return
        if (previous.isNotEmpty() && db.txns().countOwned(previous) == 0) {
            db.people().delete(previous)
            tombstone(previous, TABLE_PEOPLE)
        }
        onLocalChange()
    }

    // ---------------- Categories / accounts ----------------

    suspend fun saveCategory(c: Category): Long {
        val id = saveCategoryInTx(c)
        onLocalChange()
        return id
    }

    private suspend fun saveCategoryInTx(c: Category): Long {
        val existing = if (c.id != 0L) db.categories().get(c.id) else null
        val stamped = c.copy(uid = c.uid.ifEmpty { existing?.uid ?: newUid() }, updatedAt = now())
        return if (stamped.id == 0L) db.categories().insert(stamped) else {
            db.categories().update(stamped); stamped.id
        }
    }

    /** Saves a top-level category and keeps its sub-categories in the same 50/30/20 group. */
    suspend fun saveCategoryWithSubs(c: Category): Long {
        val id = db.withTransaction {
            val id = saveCategoryInTx(c)
            if (c.parentId == null && c.id != 0L) {
                db.categories().all().filter { it.parentId == c.id && it.group != c.group }
                    .forEach { saveCategoryInTx(it.copy(group = c.group)) }
            }
            id
        }
        onLocalChange()
        return id
    }

    suspend fun deleteCategory(c: Category) {
        db.withTransaction {
            val n = now()
            if (c.parentId == null) db.txns().clearCategory(c.id, n) else db.txns().clearSubCategory(c.id, n)
            val doomed = db.categories().all().filter { it.id == c.id || it.parentId == c.id }
            db.categories().deleteWithChildren(c.id)
            doomed.forEach { tombstone(it.uid, TABLE_CATEGORIES) }
        }
        onLocalChange()
    }

    suspend fun saveAccount(a: Account): Long {
        val existing = if (a.id != 0L) db.accounts().get(a.id) else null
        val stamped = a.copy(uid = a.uid.ifEmpty { existing?.uid ?: newUid() }, updatedAt = now())
        val id = if (stamped.id == 0L) db.accounts().insert(stamped) else {
            db.accounts().update(stamped); stamped.id
        }
        onLocalChange()
        if (stamped.debitCardNumbers != existing?.debitCardNumbers.orEmpty()) moveDebitCardPayments()
        return id
    }

    /**
     * Puts payments already recorded from debit card SMS on the account that lists the card, leaving any whose account the user
     * chose. Runs when a card is added to an account. Returns how many moved.
     */
    suspend fun moveDebitCardPayments(): Int {
        val accounts = db.accounts().all()
        val banks = accounts.filter { it.type != AccountType.CREDIT_CARD }
        if (banks.all { it.debitCards.isEmpty() }) return 0
        val categories = db.categories().all()
        val fallback = defaultAccountId()
        var n = 0
        db.withTransaction {
            for (p in db.pending().added() + db.pending().pendingNow()) {
                if (p.type == TxnType.TRANSFER || !com.kharcha.app.sms.SmsParser.isDebitCard(p.body)) continue
                val number = com.kharcha.app.sms.SmsParser.parse(p.body)?.last4.orEmpty()
                val card = com.kharcha.app.sms.SmsProcessor.linkedTo(number, banks, com.kharcha.app.sms.SmsProcessor.hintsIn(p.sender)) ?: continue
                val main = Reconcile.root(card, accounts)
                fun inside(id: Long) = accounts.firstOrNull { it.id == id }?.let { Reconcile.root(it, accounts).id } == main.id
                for (t in db.txns().fromAlert(p.fingerprint)) {
                    if (t.type == TxnType.TRANSFER || inside(t.accountId) || t.accountId != (p.accountId ?: fallback)) continue
                    db.txns().update(t.copy(accountId = Pots.route(main.id, t.categoryId, accounts, categories), updatedAt = now()))
                    n++
                }
                if (p.accountId == null || !inside(p.accountId)) db.pending().update(p.copy(accountId = Pots.route(main.id, p.categoryId, accounts, categories)))
            }
        }
        if (n > 0) onLocalChange()
        return n
    }

    /**
     * Repair for transactions added from an SMS by older versions: links the SMS (found by amount, time and type),
     * re-reads the merchant with the current parser when the user never renamed it, and gives an uncategorised
     * transaction the category the merchant or the SMS text points to. Safe to run again. Returns how many changed.
     */
    suspend fun relinkSms(): Int {
        val sms = db.pending().added()
        if (sms.isEmpty()) return 0
        var n = 0
        db.withTransaction {
            val all = db.txns().all()
            val used = all.map { it.smsRef }.filter { it.isNotEmpty() }.toMutableSet()
            val categories = db.categories().all()
            val rules = rules()
            for (t in all.filter { it.source == "SMS" && it.type != TxnType.TRANSFER }) {
                val p = if (t.smsRef.isNotEmpty()) sms.firstOrNull { it.fingerprint == t.smsRef }
                else sms.firstOrNull {
                    it.fingerprint !in used && it.timestamp == t.timestamp && it.type == t.type &&
                        kotlin.math.abs(it.amount) == kotlin.math.abs(t.amount) && it.merchant == t.merchant
                }
                if (p == null) continue
                used += p.fingerprint
                val parsed = com.kharcha.app.sms.SmsParser.parse(p.body)
                val fresh = parsed?.merchant.orEmpty()
                // Not renamed by the user: still what the SMS gave (or what an earlier repair put there).
                val unedited = t.merchant.isEmpty() || t.merchant == p.merchant || t.merchant == t.rawMerchant
                val merchant = if (unedited && fresh.isNotEmpty() && fresh != t.merchant) nameFor(fresh, p.body) else t.merchant
                var cat = t.categoryId; var sub = t.subCategoryId
                if (cat == null && !t.isReimbursement) {
                    val (c, sc) = com.kharcha.app.sms.CategoryGuesser.guess(merchant, p.body, t.type, categories, rules)
                        .takeIf { it.first != null } ?: com.kharcha.app.sms.CategoryGuesser.guess(fresh, p.body, t.type, categories, rules)
                    cat = c; sub = sc
                }
                val updated = t.copy(
                    smsRef = p.fingerprint, merchant = merchant,
                    rawMerchant = if (merchant != t.merchant && fresh.isNotEmpty()) fresh else t.rawMerchant,
                    categoryId = cat, subCategoryId = sub,
                )
                if (updated != t) { db.txns().update(updated.copy(updatedAt = now())); n++ }
            }
        }
        if (n > 0) onLocalChange()
        return n
    }

    /**
     * Corrects payments that older versions read only in part: named by the first piece of a UPI address ("C" for
     * "c.verma.sbi@..."), or without the account number because the bank writes "Acc". What the user changed stays, and so do
     * balances entered at [freshStart]. Returns how many transactions changed.
     */
    suspend fun rereadUpi(freshStart: Long): Int {
        var n = 0
        db.withTransaction {
            keepingBalances(freshStart) {
                val accounts = db.accounts().all(); val categories = db.categories().all(); val fallback = defaultAccountId()
                for (p in db.pending().added() + db.pending().pendingNow()) {
                    if (p.type == TxnType.TRANSFER) continue
                    val parsed = com.kharcha.app.sms.SmsParser.parse(p.body) ?: continue
                    val address = com.kharcha.app.sms.UpiAddress.find(p.body.replace('\n', ' '))
                    val old = address?.let { com.kharcha.app.sms.UpiAddress.oldNameOf(it) }
                    val rename = old != null && parsed.merchant != old && parsed.merchant == com.kharcha.app.sms.UpiAddress.nameOf(address)
                    val name = if (rename) nameFor(parsed.merchant, p.body) else ""
                    val number = if (p.last4.isEmpty()) parsed.last4 else ""
                    val real = if (number.length == 4) accounts.filter { !it.archived && it.last4.endsWith(number) }.singleOrNull()
                        // The bank's name alone, when its account has no number yet.
                        ?: accounts.firstOrNull { it.id == com.kharcha.app.sms.SmsProcessor.matchAccount(p.sender, p.body, number, accounts) } else null
                    val target = real?.let { Pots.route(Reconcile.root(it, accounts).id, p.categoryId, accounts, categories) }
                    var q = p
                    if (rename && p.merchant == old) q = q.copy(merchant = name, rawMerchant = parsed.merchant)
                    if (number.isNotEmpty()) q = q.copy(last4 = number, accountId = target ?: p.accountId)
                    if (q != p) db.pending().update(q)
                    for (t in db.txns().fromAlert(p.fingerprint)) {
                        if (t.type == TxnType.TRANSFER) continue
                        var u = t
                        if (rename && t.merchant == old) u = u.copy(merchant = name, rawMerchant = parsed.merchant)
                        // Only where the app itself had put it.
                        if (target != null && t.accountId == (p.accountId ?: fallback)) u = u.copy(accountId = target)
                        if (u != t) { db.txns().update(u.copy(updatedAt = now())); n++ }
                    }
                }
            }
        }
        if (n > 0) onLocalChange()
        return n
    }

    // ---------- Starting fresh ----------

    /**
     * Erases every transaction and saved alert and sets all balances to zero. Accounts, categories, budgets, bills and what
     * was learned about shops stay. All or nothing. See [FreshStart], which also clears what is kept outside the database.
     */
    suspend fun eraseHistory(at: Long) {
        db.withTransaction {
            // EMIs recorded as transactions still count as paid.
            db.loans().all().forEach { l ->
                val paid = paidCount(l).coerceAtMost(l.tenureMonths)
                if (paid != l.paidBefore) db.loans().upsert(l.copy(paidBefore = paid, updatedAt = maxOf(at, l.updatedAt + 1)))
            }
            // Never earlier than the last change, even one from a phone with a fast clock, or sync would bring it back.
            db.tombstones().insertAll(db.txns().all().filter { it.uid.isNotEmpty() }.map { Tombstone(it.uid, TABLE_TXNS, maxOf(at, it.updatedAt)) })
            db.txns().clear()
            db.pending().clear()
            db.accounts().all().filter { it.openingBalance != 0.0 }
                .forEach { db.accounts().update(it.copy(openingBalance = 0.0, updatedAt = maxOf(at, it.updatedAt + 1))) }
        }
        onLocalChange()
    }

    /** Makes accounts (by id) hold these amounts now, whatever has been recorded on them. What is owed on a card is negative. */
    suspend fun setBalances(amounts: Map<Long, Double>) {
        if (amounts.isEmpty()) return
        db.withTransaction {
            val txns = db.txns().all()
            amounts.forEach { (id, amount) ->
                val a = db.accounts().get(id) ?: return@forEach
                val opening = Math.round((amount - txns.sumOf { Cards.effect(it, id) }) * 100) / 100.0
                if (opening != a.openingBalance) db.accounts().update(a.copy(openingBalance = opening, updatedAt = now()))
            }
        }
        onLocalChange()
    }

    // ---------- Payments reported more than once ----------

    /**
     * Files [p] under the alert that already reported the same payment. False when it is news. A bank's SMS arriving after an app's
     * notification takes its place: it names the real account ([accountId]), and an SMS payment may sync.
     */
    suspend fun mergeIfRepeated(p: PendingSms, accountId: Long?): Boolean {
        var changed = false
        val merged = db.withTransaction {
            val known = db.pending().between(p.timestamp - Duplicates.REF_WINDOW, p.timestamp + Duplicates.REF_WINDOW)
            val main = Duplicates.repeated(p, known, notes.merged()) ?: return@withTransaction false
            if (main.isApp && !p.isApp && main.type == p.type) {
                takeOverInTx(main, p.copy(accountId = accountId))
                changed = true
                return@withTransaction true
            }
            db.pending().insert(p.copy(status = PendingStatus.MERGED))
            notes.setMerged(p.fingerprint, main.fingerprint)
            // The second alert often names the shop when the first didn't.
            if (!Duplicates.vague(p.merchant) && p.type != TxnType.TRANSFER) {
                // Noted before the name is stored, so sync can't pick it up in between.
                if (p.isApp && Duplicates.vague(main.merchant)) notes.setFilledFromApps(main.fingerprint)
                if (main.status == PendingStatus.PENDING && Duplicates.vague(main.merchant) && main.type == p.type) {
                    db.pending().update(main.copy(merchant = p.merchant, rawMerchant = p.rawMerchant,
                        categoryId = main.categoryId ?: p.categoryId, subCategoryId = if (main.categoryId == null) p.subCategoryId else main.subCategoryId))
                }
                db.txns().fromAlert(main.fingerprint).singleOrNull()?.takeIf { it.type == p.type && Duplicates.vague(it.merchant) }?.let { t ->
                    saveTxnInTx(t.copy(merchant = p.merchant, rawMerchant = p.rawMerchant,
                        categoryId = t.categoryId ?: p.categoryId, subCategoryId = if (t.categoryId == null) p.subCategoryId else t.subCategoryId), learn = false)
                    changed = true
                }
            }
            true
        }
        if (changed) onLocalChange()
        return merged
    }

    /** Makes the SMS [p] the main alert of a payment first seen in the notification [main]. */
    private suspend fun takeOverInTx(main: PendingSms, p: PendingSms) {
        // The name in the app is kept when the SMS has none, or only a UPI id that differs from it; it then stays off sync.
        val ownName = !Duplicates.vague(p.merchant) &&
            (Duplicates.vague(main.merchant) || sameMerchant(merchantKey(main.merchant), merchantKey(p.merchant)))
        if (!ownName && !Duplicates.vague(main.merchant)) notes.setFilledFromApps(p.fingerprint)
        db.pending().insert(p.copy(
            status = main.status, merchant = if (ownName) p.merchant else main.merchant, rawMerchant = if (ownName) p.rawMerchant else main.rawMerchant,
            categoryId = p.categoryId ?: main.categoryId, subCategoryId = if (p.categoryId == null) main.subCategoryId else p.subCategoryId,
            accountId = p.accountId ?: main.accountId,
        ))
        db.pending().setStatus(main.id, PendingStatus.MERGED)
        notes.merged().filterValues { it == main.fingerprint }.keys.forEach { notes.setMerged(it, p.fingerprint) }
        notes.setMerged(main.fingerprint, p.fingerprint)
        val guessed = main.accountId ?: defaultAccountId()
        db.txns().fromAlert(main.fingerprint).forEach { t ->
            val untouched = t.merchant == main.merchant
            saveTxnInTx(t.copy(
                smsRef = p.fingerprint,
                // The app didn't say which account; the bank does. Left alone if the user has chosen one.
                accountId = if (p.accountId != null && main.last4.isEmpty() && t.accountId == guessed) p.accountId else t.accountId,
                merchant = if (untouched && ownName) p.merchant else t.merchant, rawMerchant = if (untouched && ownName) p.rawMerchant else t.rawMerchant,
                categoryId = if (t.type == TxnType.TRANSFER) null else t.categoryId ?: p.categoryId,
                subCategoryId = if (t.type == TxnType.TRANSFER) null else if (t.categoryId == null) p.subCategoryId else t.subCategoryId,
            ), learn = false)
        }
    }

    /** App payments were held back from sync until now: marks them as changed, so the other phones take the full version. */
    suspend fun releaseAppTxns() {
        val filled = notes.filledFromApps()
        db.withTransaction {
            db.txns().all().filter { it.smsRef.startsWith(APP_PREFIX) || it.uid in filled || Duplicates.keyOf(it) in filled }
                // Always later than before, even if another phone with a fast clock changed it last.
                .forEach { db.txns().update(it.copy(updatedAt = maxOf(now(), it.updatedAt + 1))) }
        }
        onLocalChange()
    }

    /** The other alerts about a transaction, besides the one it was made from. */
    suspend fun alsoReported(t: Txn): List<PendingSms> =
        if (t.smsRef.isEmpty()) emptyList()
        else notes.merged().filterValues { it == t.smsRef }.keys.mapNotNull { db.pending().byFingerprint(it) }.sortedBy { it.timestamp }

    class AutoMerged(val alert: PendingSms, val txn: Txn)

    /** Recorded transactions reported more than once, newest first. */
    suspend fun autoMerged(since: Long): List<AutoMerged> = notes.merged().mapNotNull { (dup, main) ->
        val a = db.pending().byFingerprint(dup)?.takeIf { it.timestamp >= since } ?: return@mapNotNull null
        AutoMerged(a, db.txns().fromAlert(main).firstOrNull() ?: return@mapNotNull null)
    }.sortedByDescending { it.alert.timestamp }

    /** A merge was wrong: the alert becomes its own transaction, and the two are not matched again. */
    suspend fun separate(alert: PendingSms): Boolean {
        val main = notes.merged()[alert.fingerprint] ?: return false
        val like = db.txns().fromAlert(main).firstOrNull()
        val p = alert.copy(status = PendingStatus.PENDING, accountId = alert.accountId ?: like?.accountId)
        db.pending().update(p)
        notes.removeMerged(alert.fingerprint)
        notes.setSeparate(alert.fingerprint, main)
        val account = p.accountId ?: defaultAccountId() ?: return false
        return acceptPending(p, account)
    }

    /** Pairs of recorded transactions that may be one payment, for the user to decide. Updates as things change. */
    val possibleDuplicates: Flow<List<Pair<Txn, Txn>>> = combine(allTxns, accounts, notes.changes) { txns, accs, _ ->
        val byId = accs.associateBy { it.id }
        val since = now() - DUPLICATE_DAYS * 24 * 3600 * 1000
        val alerts = db.pending().between(since, Long.MAX_VALUE).associateBy { it.fingerprint }
        Duplicates.suspects(txns.filter { it.timestamp >= since }, alerts, notes) { id -> byId[id]?.let { Reconcile.root(it, accs).id } ?: id }
    }.flowOn(kotlinx.coroutines.Dispatchers.IO)

    fun keepBoth(a: Txn, b: Txn) = notes.setSeparate(Duplicates.keyOf(a), Duplicates.keyOf(b))

    /** Two transactions are one payment: keeps the more complete one, filled in from the other. Returns a problem, or null. */
    suspend fun mergeTxns(a: Txn, b: Txn): String? {
        val problem = db.withTransaction {
            val x = db.txns().get(a.id); val y = db.txns().get(b.id)
            if (x == null || y == null) return@withTransaction "One of them is already gone"
            val tied = listOf(x, y).filter { it.splitGroup.isNotEmpty() || it.loanUid.isNotEmpty() || (it.uid.isNotEmpty() && db.txns().reimbursementsOf(it.uid).isNotEmpty()) }
            if (tied.size == 2) return@withTransaction "Both have a split, reimbursement or loan. Delete one yourself."
            val keep = tied.firstOrNull() ?: listOf(x, y).maxByOrNull { t ->
                (if (t.categoryId != null) 4 else 0) + (if (!Duplicates.vague(t.merchant)) 2 else 0) + (if (t.note.isNotEmpty() || t.tags.isNotEmpty()) 1 else 0)
            }!!
            val drop = if (keep.id == x.id) y else x
            val named = if (Duplicates.vague(keep.merchant)) drop else keep
            val filed = if (keep.categoryId == null) drop else keep
            val fromApps = notes.filledFromApps()
            fun held(t: Txn) = t.smsRef.startsWith(APP_PREFIX) || t.uid in fromApps || Duplicates.keyOf(t) in fromApps
            if (held(keep) || (held(drop) && (named === drop || filed === drop))) notes.setFilledFromApps(keep.uid)
            saveTxnInTx(keep.copy(
                merchant = named.merchant.ifEmpty { keep.merchant }, rawMerchant = named.rawMerchant,
                categoryId = filed.categoryId, subCategoryId = filed.subCategoryId,
                note = listOf(keep.note, drop.note).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                tags = (keep.tags.split(',') + drop.tags.split(',')).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(","),
                smsRef = keep.smsRef.ifEmpty { drop.smsRef },
            ), learn = false)
            if (keep.smsRef.isNotEmpty() && drop.smsRef.isNotEmpty()) {
                db.pending().byFingerprint(drop.smsRef)?.let { db.pending().setStatus(it.id, PendingStatus.MERGED) }
                notes.merged().filterValues { it == drop.smsRef }.keys.forEach { notes.setMerged(it, keep.smsRef) }
                notes.setMerged(drop.smsRef, keep.smsRef)
            }
            db.txns().delete(drop.id); tombstone(drop.uid, TABLE_TXNS)
            null
        }
        if (problem == null) onLocalChange()
        return problem
    }

    /** The bank SMS a transaction was made from, if this phone read it. */
    suspend fun smsFor(t: Txn): PendingSms? = if (t.smsRef.isEmpty()) null else db.pending().byFingerprint(t.smsRef)

    /** One choice on the match-accounts screen: [target] is an account uid, [NEW] to add an account for the number, or blank to skip. */
    class AccountPick(val bank: String, val card: Boolean, val last4: String, val target: String, val debitCard: Boolean = false)

    /**
     * Adds the accounts found in the user's SMS, moves payments already recorded from those SMS onto them, and removes the
     * "Bank account" every install starts with if it was never touched. [keepStarter]: it is shared with another phone, which may use it.
     */
    suspend fun addFoundAccounts(picks: List<AccountPick>, keepStarter: Boolean) {
        val fallback = defaultAccountId()
        mapAccounts(picks)
        moveFoundPayments(picks, fallback)
        if (!keepStarter) removeStarter()
    }

    private suspend fun moveFoundPayments(picks: List<AccountPick>, fallback: Long?) {
        val accounts = db.accounts().all(); val categories = db.categories().all()
        var n = 0
        db.withTransaction {
            for (p in db.pending().added() + db.pending().pendingNow()) {
                if (p.type == TxnType.TRANSFER || p.last4.length != 4) continue
                val pick = picks.firstOrNull { !it.debitCard && it.last4 == p.last4 && it.bank == com.kharcha.app.sms.AccountScan.bankOf(p.sender) } ?: continue
                val to = accounts.firstOrNull { !it.archived && it.last4 == pick.last4 && (it.type == AccountType.CREDIT_CARD) == pick.card } ?: continue
                val target = Pots.route(to.id, p.categoryId, accounts, categories)
                // Only where the app itself had put it; an account the user chose stays.
                for (t in db.txns().fromAlert(p.fingerprint)) if (t.type != TxnType.TRANSFER && t.accountId != target && t.accountId == (p.accountId ?: fallback)) {
                    db.txns().update(t.copy(accountId = target, updatedAt = now())); n++
                }
                if (p.accountId != target) db.pending().update(p.copy(accountId = target))
            }
        }
        if (n > 0) onLocalChange()
    }

    private suspend fun removeStarter() {
        val all = db.accounts().all()
        // Never saved by the user: the starting accounts have no time of change.
        val a = all.firstOrNull { it.uid == Seed.accUid(Seed.STARTER) && it.updatedAt == 0L } ?: return
        if (all.none { it.id != a.id && it.type == AccountType.BANK && !it.archived } || all.any { it.parentUid == a.uid }) return
        if (db.txns().countForAccount(a.id) > 0 || db.pending().pendingNow().any { it.accountId == a.id }) return
        if (db.bills().all().any { it.accountId == a.id || it.toAccountId == a.id } || db.loans().all().any { it.accountId == a.id }) return
        db.accounts().delete(a)
        onLocalChange()
    }

    /** Gives each chosen account its number (so later SMS match it), or adds an account for numbers with none. Returns how many were applied. */
    suspend fun mapAccounts(picks: List<AccountPick>): Int {
        var n = 0
        for (p in picks) {
            if (p.target.isEmpty()) continue
            if (p.target == NEW) {
                val name = if (p.bank.length <= 4 || p.bank.any { it.isLowerCase() }) p.bank else p.bank.lowercase().replaceFirstChar { it.uppercase() }
                saveAccount(Account(
                    name = if (p.card) "$name Card ••${p.last4}" else "$name ••${p.last4}",
                    last4 = if (p.debitCard) "" else p.last4, debitCards = if (p.debitCard) p.last4 else "",
                    type = if (p.card) AccountType.CREDIT_CARD else AccountType.BANK,
                    color = db.accounts().all().firstOrNull { it.name.uppercase().replace(" ", "").contains(p.bank) }?.color ?: 0xFF1E6B52,
                    sortOrder = (db.accounts().all().maxOfOrNull { it.sortOrder } ?: 0) + 1,
                ))
            } else {
                val a = db.accounts().all().firstOrNull { it.uid == p.target || (p.debitCard && p.target == NEW + it.last4 && it.last4.isNotEmpty() && it.type == AccountType.BANK) } ?: continue
                saveAccount(if (p.debitCard) a.copy(debitCards = (a.debitCardNumbers + p.last4).distinct().joinToString(", ")) else a.copy(last4 = p.last4))
            }
            n++
        }
        return n
    }

    /** Puts accounts named "Bank - purpose" inside one account per bank (see [Pots.bankGroups]). Returns how many banks were grouped. */
    suspend fun groupByBank(): Int {
        val groups = Pots.bankGroups(db.accounts().all())
        for (g in groups) {
            val parent = g.existing ?: db.accounts().get(saveAccount(Pots.bankAccount(g)))!!
            // A bank's own account named just "<Bank>" is not a pot of itself.
            val all = db.accounts().all()
            g.members.filter { it.id != parent.id }.forEach { m ->
                // Pots go one level deep: anything that was a pot of this account becomes a pot of the bank instead.
                all.filter { it.parentUid == m.uid }.forEach { saveAccount(it.copy(parentUid = parent.uid)) }
                saveAccount(m.copy(parentUid = parent.uid))
            }
        }
        return groups.size
    }

    /** Deletes an account if unused, otherwise archives it. Returns true if deleted. */
    suspend fun deleteOrArchiveAccount(a: Account): Boolean {
        val deleted = if (db.txns().countForAccount(a.id) == 0) {
            db.accounts().delete(a)
            tombstone(a.uid, TABLE_ACCOUNTS)
            true
        } else {
            db.accounts().update(a.copy(archived = true, updatedAt = now()))
            false
        }
        onLocalChange()
        return deleted
    }

    // ---------------- Bills / scheduled ----------------

    suspend fun saveBill(b: Bill): Long {
        val existing = if (b.id != 0L) db.bills().get(b.id) else null
        val stamped = b.copy(uid = b.uid.ifEmpty { existing?.uid ?: newUid() }, updatedAt = now())
        val id = db.bills().upsert(stamped).let { if (stamped.id != 0L) stamped.id else it }
        onLocalChange()
        return id
    }

    suspend fun deleteBill(id: Long) {
        val b = db.bills().get(id)
        db.bills().delete(id)
        b?.let { tombstone(it.uid, TABLE_BILLS) }
        onLocalChange()
    }

    /** Records the bill as a transaction (dated today, or on the due date when auto-added) and moves it to the next due date. */
    suspend fun payBill(b: Bill, onDueDate: Boolean = false, amount: Double = b.amount) {
        val day = if (onDueDate) LocalDate.ofEpochDay(b.nextDue) else LocalDate.now()
        val ts = Fmt.millis(day.atTime(if (onDueDate) LocalTime.of(9, 0) else LocalTime.now()))
        // Both phones run the scheduler: the same occurrence gets the same id, so it syncs as one transaction.
        val uid = if (onDueDate && b.uid.isNotEmpty()) "bill:${b.uid}:${b.nextDue}" else ""
        db.withTransaction {
            // Already recorded (by a run that overlapped this one, or by the partner's phone through sync).
            if (uid.isEmpty() || db.txns().byUid(uid) == null) {
                saveTxnInTx(
                    Txn(
                        uid = uid, type = b.type, amount = amount, categoryId = b.categoryId, subCategoryId = b.subCategoryId,
                        accountId = b.accountId, toAccountId = b.toAccountId, timestamp = ts,
                        merchant = b.name, note = b.note, source = if (onDueDate) "SCHEDULED" else "BILL", billId = b.id,
                    )
                )
            }
            advanceBillInTx(b)
        }
        onLocalChange()
    }

    suspend fun advanceBill(b: Bill) {
        db.withTransaction { advanceBillInTx(b) }
        onLocalChange()
    }

    private suspend fun advanceBillInTx(b: Bill) {
        val next = if (b.frequency == Frequency.ONCE) b.copy(active = false) else b.copy(nextDue = nextDue(b.nextDue, b.frequency))
        db.bills().upsert(next.copy(uid = next.uid.ifEmpty { newUid() }, updatedAt = now()))
    }

    // ---------------- SMS ----------------

    suspend fun rules(): List<MerchantRule> = db.rules().all()
    suspend fun addPending(p: PendingSms): Long = db.pending().insert(p)

    /** True when this SMS was captured before (within [SAME_SMS_WINDOW] of [timestamp]). */
    suspend fun seenSms(sender: String, body: String, timestamp: Long): Boolean =
        db.pending().countSame(sender, body, timestamp - SAME_SMS_WINDOW, timestamp + SAME_SMS_WINDOW) > 0
    /**
     * The alert to record again when the user asks for an SMS that was read before: the one its entry was made from, if that
     * entry has been deleted since. Null when it is still recorded, waiting, or was ignored by the user.
     */
    suspend fun deletedEntryOf(sender: String, body: String, timestamp: Long): PendingSms? {
        val p = db.pending().same(sender, body, timestamp - SAME_SMS_WINDOW, timestamp + SAME_SMS_WINDOW).minByOrNull { kotlin.math.abs(it.timestamp - timestamp) } ?: return null
        val main = if (p.status == PendingStatus.MERGED) notes.merged()[p.fingerprint]?.let { db.pending().byFingerprint(it) } ?: return null else p
        if (main.status != PendingStatus.ADDED || db.txns().fromAlert(main.fingerprint).isNotEmpty()) return null
        if (notes.transfersFrom(main.fingerprint).any { db.txns().byUid(it) != null }) return null
        // Entries that don't say which SMS they came from: a reimbursement, or one from an older version.
        val near = db.txns().between(main.timestamp - 2 * 3_600_000L, main.timestamp + 2 * 3_600_000L + 1).filter { it.source == "SMS" && it.smsRef.isEmpty() }
        if (near.any { kotlin.math.abs(it.timestamp - main.timestamp) <= 60_000L || (it.type == TxnType.TRANSFER && kotlin.math.abs(it.amount - kotlin.math.abs(main.amount)) < 0.005) }) return null
        return main
    }

    /** Records an alert whose entry was deleted again, or puts it up for review when [add] is off. */
    suspend fun restore(p: PendingSms, add: Boolean): Boolean {
        db.pending().setStatus(p.id, PendingStatus.PENDING)
        if (add) (p.accountId ?: defaultAccountId())?.let { acceptPending(p.copy(status = PendingStatus.PENDING), it) }
        return true
    }

    /**
     * Runs [record], which adds something from before [moment], and keeps every balance as it was: the user entered theirs
     * at that moment, so older payments are already part of them.
     */
    suspend fun <T> keepingBalances(moment: Long, record: suspend () -> T): T {
        val before = effectsBefore(moment)
        val r = record()
        val after = effectsBefore(moment)
        for (id in before.keys + after.keys) {
            val moved = (after[id] ?: 0.0) - (before[id] ?: 0.0)
            if (kotlin.math.abs(moved) < 0.005) continue
            db.accounts().get(id)?.let { db.accounts().update(it.copy(openingBalance = Math.round((it.openingBalance - moved) * 100) / 100.0, updatedAt = now())) }
        }
        return r
    }

    private suspend fun effectsBefore(moment: Long): Map<Long, Double> {
        val sums = HashMap<Long, Double>()
        for (d in db.txns().outflowsBefore(moment) + db.txns().transfersInBefore(moment)) sums.merge(d.id, d.delta, Double::plus)
        return sums
    }

    suspend fun getPending(id: Long) = db.pending().get(id)
    suspend fun setPendingStatus(id: Long, s: PendingStatus) = db.pending().setStatus(id, s)
    suspend fun ignoreAllPending() = db.pending().ignoreAll()

    /**
     * Records a detected SMS as a transaction. A card bill payment needs to know the card; when it doesn't, it stays
     * waiting for review and this returns false.
     */
    /** The account an SMS is booked to when it doesn't say which: the default spending account, else the first bank. */
    suspend fun defaultAccountId(): Long? = MainAccounts.spending(db.accounts().all())?.id

    /**
     * Adds everything still waiting in Detected. A card bill payment whose card isn't known stays, since it can't be
     * booked to anything. Returns how many were added.
     */
    suspend fun addAllWaiting(): Int {
        val fallback = defaultAccountId() ?: return 0
        return db.pending().pendingNow().count { runCatching { acceptPending(it, fallback) }.getOrDefault(false) }
    }

    suspend fun acceptPending(p: PendingSms, fallbackAccountId: Long): Boolean {
        val from = p.accountId ?: fallbackAccountId
        if (p.type == TxnType.TRANSFER && (p.toAccountId == null || p.toAccountId == from)) return false
        db.withTransaction {
            // Added already (e.g. "Add" tapped twice, or added from the notification and the list).
            if (db.pending().get(p.id)?.status != PendingStatus.PENDING) return@withTransaction
            val loan = if (p.type == TxnType.EXPENSE && p.amount > 0) matchLoan(p.amount, p.timestamp) else null
            val saved = saveTxnInTx(Txn(
                type = p.type, amount = p.amount, loanUid = loan?.uid.orEmpty(),
                categoryId = if (p.type == TxnType.TRANSFER) null else p.categoryId ?: loan?.categoryId,
                subCategoryId = if (p.type == TxnType.TRANSFER) null else if (p.categoryId == null) loan?.subCategoryId else p.subCategoryId,
                accountId = from, toAccountId = if (p.type == TxnType.TRANSFER) p.toAccountId else null,
                timestamp = p.timestamp, merchant = p.merchant, note = "", source = "SMS", rawMerchant = p.rawMerchant, smsRef = p.fingerprint,
            ))
            if (p.type != TxnType.TRANSFER) pairOwnTransferInTx(saved)
            db.pending().setStatus(p.id, PendingStatus.ADDED)
        }
        onLocalChange()
        return true
    }

    /**
     * Adds a detected card bill payment, unless it is the other half of one already known. Paying a card bill
     * usually sends two SMS (the bank's "debited" and the card's "payment received"), and the user may have
     * entered the transfer by hand. Returns the id of the waiting entry that now holds this payment (new or
     * merged), or -1 when it is a duplicate or already recorded.
     */
    suspend fun addCardPayment(p: PendingSms): CardPaymentResult = db.withTransaction { addCardPaymentInTx(p) }

    private suspend fun addCardPaymentInTx(p: PendingSms): CardPaymentResult {
        val window = 4L * 24 * 3600 * 1000
        val fits = { from: Long?, to: Long?, amount: Double ->
            kotlin.math.abs(amount - p.amount) < 0.5 &&
                (p.accountId == null || from == null || from == p.accountId) &&
                (p.toAccountId == null || to == null || to == p.toAccountId)
        }
        // A payment already recorded: same card, same amount. Its bank may have been a guess (the card's SMS came
        // first and was added from the default account): the bank's own SMS corrects it.
        val recorded = db.txns().between(p.timestamp - window, p.timestamp + window)
            .filter { it.type == TxnType.TRANSFER && fits(null, it.toAccountId, it.amount) && (p.toAccountId != null || fits(it.accountId, null, it.amount)) }
            .minByOrNull { kotlin.math.abs(it.timestamp - p.timestamp) }
        // This SMS is the other half of a payment already known: keep it, hidden, so a later inbox scan skips it.
        val absorbed = suspend { db.pending().insert(p.copy(status = PendingStatus.MERGED)) }
        if (recorded != null) {
            if (p.accountId != null && recorded.accountId != p.accountId && recorded.source == "SMS" && recorded.toAccountId != p.accountId) {
                saveTxnInTx(recorded.copy(accountId = p.accountId, timestamp = p.timestamp))
            }
            absorbed()
            return CardPaymentResult(-1, false)
        }
        val twin = db.pending().transfersBetween(p.timestamp - window, p.timestamp + window)
            .filter { it.status != PendingStatus.MERGED && it.fingerprint != p.fingerprint && fits(it.accountId, it.toAccountId, it.amount) }
            .minByOrNull { kotlin.math.abs(it.timestamp - p.timestamp) }
        if (twin != null) {
            absorbed()
            if (twin.status != PendingStatus.PENDING) return CardPaymentResult(-1, false)
            val merged = twin.copy(
                accountId = twin.accountId ?: p.accountId, toAccountId = twin.toAccountId ?: p.toAccountId,
                merchant = if (twin.toAccountId == null && p.toAccountId != null) p.merchant else twin.merchant,
                // Keep the bank's SMS time: that is when the money left.
                timestamp = if (twin.accountId == null && p.accountId != null) p.timestamp else twin.timestamp,
                last4 = twin.last4.ifEmpty { p.last4 },
            )
            if (merged != twin) db.pending().update(merged)
            return CardPaymentResult(twin.id, false)
        }
        val id = db.pending().insert(p)
        return CardPaymentResult(if (id > 0) id else -1, id > 0)
    }

    companion object {
        /** A sent time and a received time of one SMS are never further apart than this. */
        const val SAME_SMS_WINDOW = 6L * 3600 * 1000
        /** A debit this close (in days) to a loan's due date, for its EMI amount, is taken for that EMI. */
        const val LOAN_MATCH_DAYS = 7L
        const val NEW = "NEW"
        /** How far back look-alike transactions are searched for. */
        const val DUPLICATE_DAYS = 90L
        const val TABLE_CATEGORIES = "categories"
        const val TABLE_ACCOUNTS = "accounts"
        const val TABLE_TXNS = "txns"
        const val TABLE_BILLS = "bills"
        const val TABLE_LOANS = "loans"
        const val TABLE_RULES = "rules"
        const val TABLE_PEOPLE = "people"
        val PERSON_COLORS = listOf(0xFF1E6B52, 0xFF3A6FD8, 0xFFD6609A, 0xFFE59A1C, 0xFF7B52C9, 0xFF00897B)

        fun newUid(): String = UUID.randomUUID().toString().replace("-", "")

        /** Same merchant, or one name contains the other ("Swiggy" / "Swiggy Instamart"). */
        fun sameMerchant(a: String, b: String) =
            a.isNotEmpty() && b.isNotEmpty() && (a == b || (minOf(a.length, b.length) >= 4 && (a.contains(b) || b.contains(a))))

        /** What tells a merchant apart. Codes of one payment company start alike, so for a UPI address the end counts. */
        fun merchantKey(m: String) = m.lowercase().replace(Regex("[^a-z0-9]"), "").let { if (com.kharcha.app.sms.UpiAddress.isAddress(m)) it.takeLast(24) else it.take(24) }

        /** [sameMerchant] for names. A UPI address is only ever the same as itself: "Paytm" isn't every Paytm code. */
        fun sameName(a: String, b: String) = merchantKey(a).let { x -> val y = merchantKey(b)
            if (com.kharcha.app.sms.UpiAddress.isAddress(a) || com.kharcha.app.sms.UpiAddress.isAddress(b)) x == y else sameMerchant(x, y) }

        fun nextDue(epochDay: Long, f: Frequency): Long {
            val d = LocalDate.ofEpochDay(epochDay)
            return when (f) {
                Frequency.ONCE -> d
                Frequency.WEEKLY -> d.plusWeeks(1)
                Frequency.MONTHLY -> d.plusMonths(1)
                Frequency.QUARTERLY -> d.plusMonths(3)
                Frequency.HALF_YEARLY -> d.plusMonths(6)
                Frequency.YEARLY -> d.plusYears(1)
            }.toEpochDay()
        }
    }
}

/** Money received that an SMS reported: either still waiting in Detected ([pending]) or already added as income ([recorded]). */
data class SmsCredit(
    val amount: Double, val timestamp: Long, val merchant: String, val accountId: Long?,
    val pending: PendingSms? = null, val recorded: Txn? = null,
)
