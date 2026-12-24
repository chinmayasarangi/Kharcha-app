package com.kharcha.app.sync

import androidx.room.withTransaction
import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.Bill
import com.kharcha.app.data.Category
import com.kharcha.app.data.CategoryGroup
import com.kharcha.app.data.Frequency
import com.kharcha.app.data.Loan
import com.kharcha.app.data.MerchantAlias
import com.kharcha.app.data.MerchantRule
import com.kharcha.app.data.Person
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Tombstone
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import org.json.JSONObject

/**
 * Converts between the local Room database and the device-independent [Snapshot].
 * Local row ids differ per phone, so records reference each other by uid in the snapshot.
 */
object SyncStore {

    private fun JSONObject.putN(k: String, v: Any?): JSONObject = put(k, v ?: JSONObject.NULL)

    /** Rows created before sync existed (or by an unexpected path) get a sync id here. */
    private suspend fun ensureUids(db: AppDatabase) {
        db.categories().all().filter { it.uid.isEmpty() }.forEach { db.categories().update(it.copy(uid = Repository.newUid(), updatedAt = System.currentTimeMillis())) }
        db.accounts().all().filter { it.uid.isEmpty() }.forEach { db.accounts().update(it.copy(uid = Repository.newUid(), updatedAt = System.currentTimeMillis())) }
        db.bills().all().filter { it.uid.isEmpty() }.forEach { db.bills().upsert(it.copy(uid = Repository.newUid(), updatedAt = System.currentTimeMillis())) }
        db.txns().all().filter { it.uid.isEmpty() }.forEach { db.txns().update(it.copy(uid = Repository.newUid(), updatedAt = System.currentTimeMillis())) }
    }

    /** Everything the other phones may have. What only a notification reported is left out, see [HeldBack]. */
    suspend fun export(db: AppDatabase, held: HeldBack): Snapshot {
        ensureUids(db)
        val appKeys = held.merchantKeys(db)
        val cats = db.categories().all()
        val accs = db.accounts().all()
        val bills = db.bills().all()
        val txns = db.txns().all().filterNot(held::wholly).map { t ->
            // A notification's id means nothing on another phone.
            val c = if (t.smsRef.startsWith(com.kharcha.app.data.APP_PREFIX)) t.copy(smsRef = "") else t
            if (held.details(t)) c.copy(merchant = "", rawMerchant = "", categoryId = null, subCategoryId = null) else c
        }
        val catUid = cats.associate { it.id to it.uid }
        val accUid = accs.associate { it.id to it.uid }
        val billUid = bills.associate { it.id to it.uid }

        val categories = cats.associate { c ->
            c.uid to JSONObject().put("uid", c.uid).put("updatedAt", c.updatedAt).put("name", c.name)
                .put("type", c.type.name).put("group", c.group.name).putN("parentUid", c.parentId?.let(catUid::get))
                .put("icon", c.icon).put("color", c.color).put("budget", c.budget).put("sortOrder", c.sortOrder)
                .put("archived", c.archived)
        }
        val accounts = accs.associate { a ->
            a.uid to com.kharcha.app.data.AccountJson.write(a)
        }
        val billRecs = bills.associate { b ->
            b.uid to JSONObject().put("uid", b.uid).put("updatedAt", b.updatedAt).put("name", b.name)
                .put("amount", b.amount).put("type", b.type.name).putN("categoryUid", b.categoryId?.let(catUid::get))
                .putN("subCategoryUid", b.subCategoryId?.let(catUid::get)).putN("accountUid", accUid[b.accountId])
                .putN("toAccountUid", b.toAccountId?.let(accUid::get)).put("frequency", b.frequency.name)
                .put("nextDue", b.nextDue).put("remindDaysBefore", b.remindDaysBefore).put("autoAdd", b.autoAdd)
                .put("active", b.active).put("note", b.note)
        }
        val txnRecs = txns.associate { t ->
            t.uid to JSONObject().put("uid", t.uid).put("updatedAt", t.updatedAt).put("type", t.type.name)
                .put("amount", t.amount).putN("categoryUid", t.categoryId?.let(catUid::get))
                .putN("subCategoryUid", t.subCategoryId?.let(catUid::get)).putN("accountUid", accUid[t.accountId])
                .putN("toAccountUid", t.toAccountId?.let(accUid::get)).put("timestamp", t.timestamp)
                .put("merchant", t.merchant).put("note", t.note).put("tags", t.tags).put("source", t.source)
                .putN("billUid", t.billId?.let(billUid::get)).put("owner", t.owner).put("reimburses", t.reimburses)
                .put("rawMerchant", t.rawMerchant).put("smsRef", t.smsRef).put("splitGroup", t.splitGroup).put("loanUid", t.loanUid)
        }
        val loanRecs = db.loans().all().filter { it.uid.isNotEmpty() }.associate { l ->
            l.uid to JSONObject().put("uid", l.uid).put("updatedAt", l.updatedAt).put("name", l.name).put("lender", l.lender)
                .put("principal", l.principal).put("annualRate", l.annualRate).put("tenureMonths", l.tenureMonths).put("emi", l.emi)
                .put("firstDue", l.firstDue).put("paidBefore", l.paidBefore).putN("accountUid", accUid[l.accountId])
                .putN("categoryUid", l.categoryId?.let(catUid::get)).putN("subCategoryUid", l.subCategoryId?.let(catUid::get))
                .put("remindDaysBefore", l.remindDaysBefore).put("active", l.active).put("note", l.note)
        }
        val aliasRecs = db.aliases().all().filter { it.merchantKey !in appKeys }.associate { a ->
            val uid = "alias:" + a.merchantKey
            uid to JSONObject().put("uid", uid).put("updatedAt", a.updatedAt).put("merchantKey", a.merchantKey).put("name", a.name)
        }
        val ruleRecs = db.rules().all().mapNotNull { r ->
            if (r.merchantKey in appKeys) return@mapNotNull null
            val cu = catUid[r.categoryId] ?: return@mapNotNull null
            val uid = "rule:" + r.merchantKey
            uid to JSONObject().put("uid", uid).put("updatedAt", r.updatedAt).put("merchantKey", r.merchantKey)
                .put("categoryUid", cu).putN("subCategoryUid", r.subCategoryId?.let(catUid::get))
        }.toMap()
        val peopleRecs = db.people().all().associate { p ->
            p.uid to JSONObject().put("uid", p.uid).put("updatedAt", p.updatedAt).put("name", p.name).put("color", p.color)
        }
        val tombs = db.tombstones().all().associate { it.uid to Tomb(it.uid, it.tbl, it.deletedAt) }

        return Snapshot(
            mapOf("categories" to categories, "accounts" to accounts, "bills" to billRecs, "txns" to txnRecs, "rules" to ruleRecs, "aliases" to aliasRecs, "loans" to loanRecs, "people" to peopleRecs),
            tombs,
        )
    }

    /**
     * Writes [merged] into the local database. Rows are only touched when they differ, a local edit made after
     * the merge was computed is never overwritten, and rows are only deleted when a newer deletion covers them.
     */
    suspend fun apply(db: AppDatabase, merged: Snapshot, held: HeldBack) = db.withTransaction {
        val tombs = merged.tombstones
        fun deleted(uid: String, updatedAt: Long) = tombs[uid]?.let { it.deletedAt >= updatedAt } == true

        // ---- categories (parents first so sub-categories can resolve their parent) ----
        val localCats = db.categories().all().filter { it.uid.isNotEmpty() }.associateBy { it.uid }
        val catIds = HashMap<String, Long>().apply { localCats.forEach { (u, c) -> put(u, c.id) } }
        val mergedCats = merged.records("categories").values
        for (pass in 0..1) {
            for (j in mergedCats.filter { (it.str("parentUid") == null) == (pass == 0) }) {
                val uid = j.getString("uid")
                val parentUid = j.str("parentUid")
                val parentId = if (parentUid == null) null else (catIds[parentUid] ?: continue)
                val existing = localCats[uid]
                if (existing != null && existing.updatedAt > SyncMerge.updatedAt(j)) continue
                val e = Category(
                    id = existing?.id ?: 0, uid = uid, updatedAt = SyncMerge.updatedAt(j), name = j.getString("name"),
                    type = TxnType.valueOf(j.getString("type")), group = CategoryGroup.valueOf(j.getString("group")),
                    parentId = parentId, icon = j.optString("icon", "category"), color = j.getLong("color"),
                    budget = j.optDouble("budget", 0.0), sortOrder = j.optInt("sortOrder"), archived = j.optBoolean("archived"),
                )
                if (existing == null) catIds[uid] = db.categories().insert(e)
                else if (e != existing) db.categories().update(e)
            }
        }

        // ---- accounts ----
        val localAccs = db.accounts().all().filter { it.uid.isNotEmpty() }.associateBy { it.uid }
        val accIds = HashMap<String, Long>().apply { localAccs.forEach { (u, a) -> put(u, a.id) } }
        for (j in merged.records("accounts").values) {
            val uid = j.getString("uid")
            val existing = localAccs[uid]
            if (existing != null && existing.updatedAt > SyncMerge.updatedAt(j)) continue
            val e = com.kharcha.app.data.AccountJson.read(j, existing?.id ?: 0, uid, SyncMerge.updatedAt(j))
            if (existing == null) accIds[uid] = db.accounts().insert(e)
            else if (e != existing) db.accounts().update(e)
        }

        // ---- bills ----
        val localBills = db.bills().all().filter { it.uid.isNotEmpty() }.associateBy { it.uid }
        val billIds = HashMap<String, Long>().apply { localBills.forEach { (u, b) -> put(u, b.id) } }
        for (j in merged.records("bills").values) {
            val uid = j.getString("uid")
            val existing = localBills[uid]
            if (existing != null && existing.updatedAt > SyncMerge.updatedAt(j)) continue
            val accountId = accIds[j.str("accountUid") ?: continue] ?: continue
            val e = Bill(
                id = existing?.id ?: 0, uid = uid, updatedAt = SyncMerge.updatedAt(j), name = j.getString("name"),
                amount = j.getDouble("amount"), type = TxnType.valueOf(j.getString("type")),
                categoryId = j.str("categoryUid")?.let(catIds::get), subCategoryId = j.str("subCategoryUid")?.let(catIds::get),
                accountId = accountId, toAccountId = j.str("toAccountUid")?.let(accIds::get),
                frequency = Frequency.valueOf(j.getString("frequency")), nextDue = j.getLong("nextDue"),
                remindDaysBefore = j.optInt("remindDaysBefore", 2), autoAdd = j.optBoolean("autoAdd"),
                active = j.optBoolean("active", true), note = j.optString("note"),
            )
            if (existing == null) billIds[uid] = db.bills().upsert(e)
            else if (e != existing) db.bills().upsert(e)
        }

        // ---- loans ----
        val localLoans = db.loans().all().filter { it.uid.isNotEmpty() }.associateBy { it.uid }
        for (j in merged.records("loans").values) {
            val uid = j.getString("uid")
            val existing = localLoans[uid]
            if (existing != null && existing.updatedAt > SyncMerge.updatedAt(j)) continue
            val accountId = accIds[j.str("accountUid") ?: continue] ?: continue
            val e = Loan(
                id = existing?.id ?: 0, uid = uid, updatedAt = SyncMerge.updatedAt(j), name = j.getString("name"),
                lender = j.optString("lender"), principal = j.getDouble("principal"), annualRate = j.getDouble("annualRate"),
                tenureMonths = j.getInt("tenureMonths"), emi = j.getDouble("emi"), firstDue = j.getLong("firstDue"),
                paidBefore = j.optInt("paidBefore"), accountId = accountId, categoryId = j.str("categoryUid")?.let(catIds::get),
                subCategoryId = j.str("subCategoryUid")?.let(catIds::get), remindDaysBefore = j.optInt("remindDaysBefore", 3),
                active = j.optBoolean("active", true), note = j.optString("note"),
            )
            if (e != existing) db.loans().upsert(e)
        }

        // ---- transactions ----
        val localTxns = db.txns().all().filter { it.uid.isNotEmpty() }.associateBy { it.uid }
        for (j in merged.records("txns").values) {
            val uid = j.getString("uid")
            val existing = localTxns[uid]
            if (existing != null && existing.updatedAt > SyncMerge.updatedAt(j)) continue
            val accountId = accIds[j.str("accountUid") ?: continue] ?: continue
            val r = Txn(
                id = existing?.id ?: 0, uid = uid, updatedAt = SyncMerge.updatedAt(j), type = TxnType.valueOf(j.getString("type")),
                amount = j.getDouble("amount"), categoryId = j.str("categoryUid")?.let(catIds::get),
                subCategoryId = j.str("subCategoryUid")?.let(catIds::get), accountId = accountId,
                toAccountId = j.str("toAccountUid")?.let(accIds::get), timestamp = j.getLong("timestamp"),
                merchant = j.optString("merchant"), note = j.optString("note"), tags = j.optString("tags"),
                source = j.optString("source", "MANUAL"), billId = j.str("billUid")?.let(billIds::get),
                owner = j.optString("owner"), reimburses = j.optString("reimburses"), rawMerchant = j.optString("rawMerchant"), smsRef = j.optString("smsRef"),
                splitGroup = j.optString("splitGroup"), loanUid = j.optString("loanUid"),
            )
            // The snapshot lacks what was held back; this phone's own copy keeps it.
            val e = if (existing == null) r else r.copy(smsRef = r.smsRef.ifEmpty { existing.smsRef }).let { c ->
                if (!held.filled(existing)) c
                else c.copy(
                    merchant = c.merchant.ifEmpty { existing.merchant }, rawMerchant = c.rawMerchant.ifEmpty { existing.rawMerchant },
                    categoryId = c.categoryId ?: existing.categoryId, subCategoryId = if (c.categoryId == null) existing.subCategoryId else c.subCategoryId,
                )
            }
            if (existing == null) db.txns().insert(e)
            else if (e != existing) db.txns().update(e)
        }

        // ---- learned merchant rules ----
        val localRules = db.rules().all().associateBy { it.merchantKey }
        for (j in merged.records("rules").values) {
            val key = j.getString("merchantKey")
            val existing = localRules[key]
            if (existing != null && existing.updatedAt > SyncMerge.updatedAt(j)) continue
            val catId = catIds[j.str("categoryUid") ?: continue] ?: continue
            val e = MerchantRule(key, catId, j.str("subCategoryUid")?.let(catIds::get), SyncMerge.updatedAt(j))
            if (e != existing) db.rules().upsert(e)
        }

        // ---- merchant names the user chose ----
        val localAliases = db.aliases().all().associateBy { it.merchantKey }
        for (j in merged.records("aliases").values) {
            val key = j.getString("merchantKey")
            val existing = localAliases[key]
            if (existing != null && existing.updatedAt > SyncMerge.updatedAt(j)) continue
            val e = MerchantAlias(key, j.optString("name"), SyncMerge.updatedAt(j))
            if (e.name.isNotBlank() && e != existing) db.aliases().upsert(e)
        }

        // ---- people ----
        val localPeople = db.people().all().associateBy { it.uid }
        for (j in merged.records("people").values) {
            val uid = j.getString("uid")
            val existing = localPeople[uid]
            if (existing != null && existing.updatedAt > SyncMerge.updatedAt(j)) continue
            val e = Person(uid, j.optString("name"), j.optLong("color", 0xFF1E6B52), SyncMerge.updatedAt(j))
            if (e != existing) db.people().upsert(e)
        }

        // ---- deletions (only where a deletion newer than the local row exists) ----
        db.people().all().filter { deleted(it.uid, it.updatedAt) }.forEach { db.people().delete(it.uid) }
        db.txns().all().filter { it.uid.isNotEmpty() && deleted(it.uid, it.updatedAt) }.forEach { db.txns().delete(it.id) }
        db.bills().all().filter { it.uid.isNotEmpty() && deleted(it.uid, it.updatedAt) }.forEach { db.bills().delete(it.id) }
        db.loans().all().filter { it.uid.isNotEmpty() && deleted(it.uid, it.updatedAt) }.forEach { db.loans().delete(it.id) }
        db.accounts().all().filter { it.uid.isNotEmpty() && deleted(it.uid, it.updatedAt) }
            .filter { db.txns().countForAccount(it.id) == 0 }.forEach { db.accounts().delete(it) }
        db.categories().all().filter { it.uid.isNotEmpty() && deleted(it.uid, it.updatedAt) }.forEach { c ->
            if (c.parentId == null) db.categories().detachTxnsFromCategory(c.id) else db.categories().detachTxnsFromSub(c.id)
            db.categories().deleteOne(c.id)
        }

        // Tombstones are only ever added here: one created locally while syncing must not be lost.
        db.tombstones().insertAll(tombs.values.map { Tombstone(it.uid, it.table, it.deletedAt) })
    }
}
