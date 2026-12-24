package com.kharcha.app.backup

import android.content.Context
import android.net.Uri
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
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.security.BackupCrypto
import com.kharcha.app.util.Fmt
import org.json.JSONArray
import org.json.JSONObject
import java.time.format.DateTimeFormatter

object BackupManager {

    private fun JSONObject.optLongOrNull(k: String): Long? = if (isNull(k) || !has(k)) null else getLong(k)

    /** With a [password] only that password opens the file; without one anybody can read it. */
    suspend fun exportJson(context: Context, db: AppDatabase, uri: Uri, filledFromApps: Set<String>, money: JSONObject, password: CharArray?, freshStart: Long = 0) {
        val root = JSONObject()
        root.put("app", "Kharcha").put("version", 1).put("exportedAt", System.currentTimeMillis())
        root.put("categories", JSONArray().apply {
            db.categories().all().forEach { c ->
                put(JSONObject().put("id", c.id).put("uid", c.uid).put("updatedAt", c.updatedAt).put("name", c.name).put("type", c.type.name).put("group", c.group.name)
                    .put("parentId", c.parentId ?: JSONObject.NULL).put("icon", c.icon).put("color", c.color)
                    .put("budget", c.budget).put("sortOrder", c.sortOrder).put("archived", c.archived))
            }
        })
        root.put("accounts", JSONArray().apply {
            db.accounts().all().forEach { a ->
                put(com.kharcha.app.data.AccountJson.write(a).put("id", a.id))
            }
        })
        root.put("txns", JSONArray().apply {
            db.txns().all().forEach { t ->
                put(JSONObject().put("id", t.id).put("uid", t.uid).put("updatedAt", t.updatedAt).put("type", t.type.name).put("amount", t.amount)
                    .put("categoryId", t.categoryId ?: JSONObject.NULL).put("subCategoryId", t.subCategoryId ?: JSONObject.NULL)
                    .put("accountId", t.accountId).put("toAccountId", t.toAccountId ?: JSONObject.NULL)
                    .put("timestamp", t.timestamp).put("merchant", t.merchant).put("note", t.note).put("tags", t.tags)
                    .put("source", t.source).put("billId", t.billId ?: JSONObject.NULL).put("owner", t.owner).put("reimburses", t.reimburses).put("rawMerchant", t.rawMerchant).put("smsRef", t.smsRef).put("splitGroup", t.splitGroup).put("loanUid", t.loanUid))
            }
        })
        root.put("bills", JSONArray().apply {
            db.bills().all().forEach { b ->
                put(JSONObject().put("id", b.id).put("uid", b.uid).put("updatedAt", b.updatedAt).put("name", b.name).put("amount", b.amount).put("type", b.type.name)
                    .put("categoryId", b.categoryId ?: JSONObject.NULL).put("subCategoryId", b.subCategoryId ?: JSONObject.NULL)
                    .put("accountId", b.accountId).put("toAccountId", b.toAccountId ?: JSONObject.NULL)
                    .put("frequency", b.frequency.name).put("nextDue", b.nextDue).put("remindDaysBefore", b.remindDaysBefore)
                    .put("autoAdd", b.autoAdd).put("active", b.active).put("note", b.note))
            }
        })
        root.put("rules", JSONArray().apply {
            db.rules().all().forEach { r ->
                put(JSONObject().put("merchantKey", r.merchantKey).put("categoryId", r.categoryId)
                    .put("subCategoryId", r.subCategoryId ?: JSONObject.NULL).put("updatedAt", r.updatedAt))
            }
        })
        root.put("loans", JSONArray().apply {
            db.loans().all().forEach { l ->
                put(JSONObject().put("id", l.id).put("uid", l.uid).put("updatedAt", l.updatedAt).put("name", l.name).put("lender", l.lender)
                    .put("principal", l.principal).put("annualRate", l.annualRate).put("tenureMonths", l.tenureMonths).put("emi", l.emi)
                    .put("firstDue", l.firstDue).put("paidBefore", l.paidBefore).put("accountId", l.accountId)
                    .put("categoryId", l.categoryId ?: JSONObject.NULL).put("subCategoryId", l.subCategoryId ?: JSONObject.NULL)
                    .put("remindDaysBefore", l.remindDaysBefore).put("active", l.active).put("note", l.note))
            }
        })
        root.put("aliases", JSONArray().apply {
            db.aliases().all().forEach { a -> put(JSONObject().put("merchantKey", a.merchantKey).put("name", a.name).put("updatedAt", a.updatedAt)) }
        })
        // Restored too, so what came from notifications is still held back from sync on the next phone.
        root.put("filledFromApps", JSONArray(filledFromApps.toList()))
        root.put("money", money)
        root.put("freshStart", freshStart)
        root.put("people", JSONArray().apply {
            db.people().all().forEach { p ->
                put(JSONObject().put("uid", p.uid).put("name", p.name).put("color", p.color).put("updatedAt", p.updatedAt))
            }
        })
        val plain = root.toString(1).toByteArray()
        val data = if (password == null) plain else BackupCrypto.encrypt(plain, password)
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(data) }
            ?: error("Cannot write file")
    }

    /**
     * Replaces all data with the backup's contents. Transactions without an owner (older backups) go to
     * [myPersonId]; people already on this phone are kept. [freshStart] is when this phone last started fresh: a backup from
     * before that undoes it, so what it brings back has to win over the erasing, on every phone that syncs.
     */
    suspend fun importJson(context: Context, db: AppDatabase, uri: Uri, myPersonId: String = "", password: CharArray?, markFilled: (String) -> Unit,
        freshStart: Long = 0, restoreFreshStart: (Long) -> Unit = {}, restoreMoney: (JSONObject) -> Unit) {
        val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Cannot read file")
        val root = JSONObject((if (BackupCrypto.isEncrypted(data)) BackupCrypto.decrypt(data, password ?: throw BackupCrypto.WrongPassword()) else data).decodeToString())
        require(root.optString("app") == "Kharcha") { "Not a Kharcha backup file" }

        fun arr(k: String) = root.optJSONArray(k) ?: JSONArray()
        fun <T> JSONArray.map(f: (JSONObject) -> T) = (0 until length()).map { f(getJSONObject(it)) }

        fun JSONObject.uid() = optString("uid").ifEmpty { com.kharcha.app.data.Repository.newUid() }
        fun JSONObject.upd() = optLong("updatedAt", System.currentTimeMillis())

        val rawCats = arr("categories").map {
            Category(
                id = it.getLong("id"), uid = it.optString("uid"), updatedAt = it.upd(), name = it.getString("name"),
                type = TxnType.valueOf(it.getString("type")), group = CategoryGroup.valueOf(it.getString("group")),
                parentId = it.optLongOrNull("parentId"), icon = it.optString("icon", "category"), color = it.getLong("color"),
                budget = it.optDouble("budget", 0.0), sortOrder = it.optInt("sortOrder"), archived = it.optBoolean("archived"),
            )
        }
        val accs = arr("accounts").map {
            com.kharcha.app.data.AccountJson.read(
                it, id = it.getLong("id"), updatedAt = it.upd(),
                uid = it.optString("uid").ifEmpty { com.kharcha.app.data.Seed.accUid(it.getString("name")) },
            )
        }
        // Backups from before sync existed have no ids: use the same name-based ids as the defaults.
        val catById = rawCats.associateBy { it.id }
        val cats = rawCats.map { c ->
            if (c.uid.isNotEmpty()) c
            else c.copy(uid = c.parentId?.let { p -> com.kharcha.app.data.Seed.subUid(catById[p]?.name ?: "", c.name) }
                ?: com.kharcha.app.data.Seed.catUid(c.name))
        }
        val txns = arr("txns").map {
            Txn(
                id = it.getLong("id"), uid = it.uid(), updatedAt = it.upd(), type = TxnType.valueOf(it.getString("type")),
                amount = it.getDouble("amount"), categoryId = it.optLongOrNull("categoryId"),
                subCategoryId = it.optLongOrNull("subCategoryId"), accountId = it.getLong("accountId"),
                toAccountId = it.optLongOrNull("toAccountId"), timestamp = it.getLong("timestamp"),
                merchant = it.optString("merchant"), note = it.optString("note"), tags = it.optString("tags"),
                source = it.optString("source", "MANUAL"), billId = it.optLongOrNull("billId"),
                owner = it.optString("owner").ifEmpty { myPersonId }, reimburses = it.optString("reimburses"),
                rawMerchant = it.optString("rawMerchant"), smsRef = it.optString("smsRef"), splitGroup = it.optString("splitGroup"), loanUid = it.optString("loanUid"),
            )
        }
        val bills = arr("bills").map {
            Bill(
                id = it.getLong("id"), uid = it.uid(), updatedAt = it.upd(), name = it.getString("name"),
                amount = it.getDouble("amount"), type = TxnType.valueOf(it.getString("type")),
                categoryId = it.optLongOrNull("categoryId"), subCategoryId = it.optLongOrNull("subCategoryId"),
                accountId = it.getLong("accountId"), toAccountId = it.optLongOrNull("toAccountId"),
                frequency = Frequency.valueOf(it.getString("frequency")), nextDue = it.getLong("nextDue"),
                remindDaysBefore = it.optInt("remindDaysBefore", 2), autoAdd = it.optBoolean("autoAdd"),
                active = it.optBoolean("active", true), note = it.optString("note"),
            )
        }
        val rules = arr("rules").map {
            MerchantRule(it.getString("merchantKey"), it.getLong("categoryId"), it.optLongOrNull("subCategoryId"), it.upd())
        }
        val loans = arr("loans").map {
            Loan(
                id = it.getLong("id"), uid = it.uid(), updatedAt = it.upd(), name = it.getString("name"), lender = it.optString("lender"),
                principal = it.getDouble("principal"), annualRate = it.getDouble("annualRate"), tenureMonths = it.getInt("tenureMonths"),
                emi = it.getDouble("emi"), firstDue = it.getLong("firstDue"), paidBefore = it.optInt("paidBefore"),
                accountId = it.getLong("accountId"), categoryId = it.optLongOrNull("categoryId"), subCategoryId = it.optLongOrNull("subCategoryId"),
                remindDaysBefore = it.optInt("remindDaysBefore", 3), active = it.optBoolean("active", true), note = it.optString("note"),
            )
        }
        val aliases = arr("aliases").map { MerchantAlias(it.getString("merchantKey"), it.getString("name"), it.upd()) }
        val people = arr("people").map { Person(it.getString("uid"), it.optString("name"), it.optLong("color", 0xFF1E6B52), it.upd()) }
        val undo = root.optLong("freshStart") < freshStart
        val now = System.currentTimeMillis()
        root.optJSONArray("filledFromApps")?.let { a -> for (i in 0 until a.length()) markFilled(a.getString(i)) }
        db.withTransaction {
            people.forEach { p -> if (db.people().get(p.uid) == null) db.people().upsert(p) }
            db.txns().clear(); db.bills().clear(); db.rules().clear(); db.aliases().clear(); db.loans().clear(); db.categories().clear(); db.accounts().clear()
            db.categories().insertAll(cats)
            db.accounts().insertAll(if (undo) accs.map { it.copy(updatedAt = now) } else accs)
            val erased = if (undo) db.tombstones().all().associate { it.uid to it.deletedAt } else emptyMap()
            db.txns().insertAll(if (undo) txns.map { it.copy(updatedAt = maxOf(now, (erased[it.uid] ?: 0) + 1)) } else txns)
            db.bills().insertAll(bills)
            db.rules().insertAll(rules)
            db.aliases().insertAll(aliases)
            db.loans().insertAll(if (undo) loans.map { it.copy(updatedAt = now) } else loans)
        }
        root.optJSONObject("money")?.let(restoreMoney)
        restoreFreshStart(root.optLong("freshStart"))
    }

    /** Whether the file needs a password. */
    fun isEncrypted(context: Context, uri: Uri): Boolean = context.contentResolver.openInputStream(uri)?.use { s ->
        val b = ByteArray(64); var n = 0
        while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r }
        BackupCrypto.isEncrypted(b.copyOf(n))
    } ?: error("Cannot read file")

    /** Quotes a cell. Text a spreadsheet would run as a formula (a shop name can hold anything) is marked as text. */
    internal fun csv(cell: String): String {
        val s = if (cell.isNotEmpty() && cell[0] in "=+-@\t\r" && cell.toDoubleOrNull() == null) "'$cell" else cell
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    suspend fun exportCsv(context: Context, db: AppDatabase, uri: Uri) {
        val cats = db.categories().all().associateBy { it.id }
        val accs = db.accounts().all().associateBy { it.id }
        val who = db.people().all().associate { it.uid to it.name }
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
        val sb = StringBuilder("Date,Time,Type,Amount,Category,Sub-Category,Group,Account,To Account,Merchant,Note,Tags,Person\n")
        db.txns().all().forEach { t ->
            val dt = Fmt.toDateTime(t.timestamp)
            val cat = t.categoryId?.let { cats[it] }
            sb.append(listOf(
                dt.format(dateFmt), dt.format(timeFmt), t.type.name, Fmt.plain(t.amount),
                cat?.name ?: "", t.subCategoryId?.let { cats[it]?.name } ?: "", cat?.group?.label ?: "",
                accs[t.accountId]?.name ?: "", t.toAccountId?.let { accs[it]?.name } ?: "",
                t.merchant, t.note, t.tags, who[t.owner] ?: "",
            ).joinToString(",") { csv(it) }).append('\n')
        }
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(sb.toString().toByteArray()) }
            ?: error("Cannot write file")
    }
}
