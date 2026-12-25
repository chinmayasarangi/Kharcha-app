package com.kharcha.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class AccountDelta(val id: Long, val delta: Double)

/** How much of the expense with [uid] has been paid back. */
data class Reimbursed(val uid: String, val total: Double)

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<Category>>

    @Query("SELECT * FROM categories ORDER BY sortOrder, name")
    suspend fun all(): List<Category>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun get(id: Long): Category?

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Insert
    suspend fun insert(c: Category): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(c: List<Category>)

    @Update
    suspend fun update(c: Category)

    @Query("DELETE FROM categories WHERE id = :id OR parentId = :id")
    suspend fun deleteWithChildren(id: Long)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteOne(id: Long)

    @Query("UPDATE txns SET categoryId = NULL, subCategoryId = NULL WHERE categoryId = :id")
    suspend fun detachTxnsFromCategory(id: Long)

    @Query("UPDATE txns SET subCategoryId = NULL WHERE subCategoryId = :id")
    suspend fun detachTxnsFromSub(id: Long)

    @Query("DELETE FROM categories")
    suspend fun clear()
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<Account>>

    @Query("SELECT * FROM accounts ORDER BY sortOrder, name")
    suspend fun all(): List<Account>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun get(id: Long): Account?

    @Insert
    suspend fun insert(a: Account): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(a: List<Account>)

    @Update
    suspend fun update(a: Account)

    @Delete
    suspend fun delete(a: Account)

    @Query("DELETE FROM accounts")
    suspend fun clear()
}

@Dao
interface TxnDao {
    @Query("SELECT * FROM txns WHERE timestamp >= :start AND timestamp < :end ORDER BY timestamp DESC, id DESC")
    fun observeBetween(start: Long, end: Long): Flow<List<Txn>>

    @Query("SELECT * FROM txns ORDER BY timestamp DESC, id DESC")
    fun observeAll(): Flow<List<Txn>>

    @Query("SELECT * FROM txns ORDER BY timestamp DESC, id DESC")
    suspend fun all(): List<Txn>

    @Query("SELECT * FROM txns WHERE splitGroup = :group ORDER BY id")
    suspend fun inSplit(group: String): List<Txn>

    @Query("SELECT * FROM txns WHERE loanUid = :loanUid ORDER BY timestamp")
    suspend fun forLoan(loanUid: String): List<Txn>

    @Query("SELECT * FROM txns WHERE loanUid = :loanUid ORDER BY timestamp DESC")
    fun observeForLoan(loanUid: String): Flow<List<Txn>>

    @Query("SELECT * FROM txns WHERE accountId = :accountId OR toAccountId = :accountId ORDER BY timestamp DESC, id DESC")
    fun observeForAccount(accountId: Long): Flow<List<Txn>>

    @Query("SELECT * FROM txns WHERE id = :id")
    suspend fun get(id: Long): Txn?

    @Query("SELECT * FROM txns WHERE timestamp >= :start AND timestamp < :end")
    suspend fun between(start: Long, end: Long): List<Txn>

    @Query("SELECT * FROM txns WHERE smsRef = :ref ORDER BY id")
    suspend fun fromAlert(ref: String): List<Txn>

    @Query("SELECT * FROM txns WHERE uid = :uid LIMIT 1")
    suspend fun byUid(uid: String): Txn?

    @Query("SELECT * FROM txns WHERE reimburses = :uid ORDER BY timestamp")
    suspend fun reimbursementsOf(uid: String): List<Txn>

    @Query("SELECT reimburses AS uid, -SUM(amount) AS total FROM txns WHERE reimburses != '' GROUP BY reimburses")
    fun observeReimbursed(): Flow<List<Reimbursed>>

    /** Expenses that can still be paid back: recent, positive, not refunds or reimbursements themselves. */
    @Query("SELECT * FROM txns WHERE type = 'EXPENSE' AND amount > 0 AND timestamp >= :since ORDER BY timestamp DESC")
    suspend fun expensesSince(since: Long): List<Txn>

    /** Money received that SMS tracking already recorded as income. */
    @Query("SELECT * FROM txns WHERE type = 'INCOME' AND source = 'SMS' AND timestamp >= :since ORDER BY timestamp DESC LIMIT 50")
    suspend fun smsIncomeSince(since: Long): List<Txn>

    @Query(
        """SELECT accountId AS id,
           SUM(CASE WHEN type = 'INCOME' THEN amount ELSE -amount END) AS delta
           FROM txns GROUP BY accountId"""
    )
    fun observeOutflows(): Flow<List<AccountDelta>>

    @Query("SELECT toAccountId AS id, SUM(amount) AS delta FROM txns WHERE type = 'TRANSFER' AND toAccountId IS NOT NULL GROUP BY toAccountId")
    fun observeTransfersIn(): Flow<List<AccountDelta>>

    /** The same two sums, of what is dated before [moment] only. */
    @Query("SELECT accountId AS id, SUM(CASE WHEN type = 'INCOME' THEN amount ELSE -amount END) AS delta FROM txns WHERE timestamp < :moment GROUP BY accountId")
    suspend fun outflowsBefore(moment: Long): List<AccountDelta>

    @Query("SELECT toAccountId AS id, SUM(amount) AS delta FROM txns WHERE type = 'TRANSFER' AND toAccountId IS NOT NULL AND timestamp < :moment GROUP BY toAccountId")
    suspend fun transfersInBefore(moment: Long): List<AccountDelta>

    @Insert
    suspend fun insert(t: Txn): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(t: List<Txn>)

    @Update
    suspend fun update(t: Txn)

    @Query("DELETE FROM txns WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE txns SET categoryId = NULL, subCategoryId = NULL, updatedAt = :now WHERE categoryId = :catId")
    suspend fun clearCategory(catId: Long, now: Long)

    @Query("UPDATE txns SET subCategoryId = NULL, updatedAt = :now WHERE subCategoryId = :subId")
    suspend fun clearSubCategory(subId: Long, now: Long)

    @Query("SELECT COUNT(*) FROM txns WHERE accountId = :id OR toAccountId = :id")
    suspend fun countForAccount(id: Long): Int

    @Query("DELETE FROM txns")
    suspend fun clear()

    /** Gives rows from before households existed to [owner]. Bumps updatedAt so the change wins when synced. */
    @Query("UPDATE txns SET owner = :owner, updatedAt = :now WHERE owner = ''")
    suspend fun claimUnowned(owner: String, now: Long): Int

    @Query("UPDATE txns SET owner = :to, updatedAt = :now WHERE owner = :from")
    suspend fun reassign(from: String, to: String, now: Long): Int

    @Query("SELECT COUNT(*) FROM txns WHERE owner = :owner")
    suspend fun countOwned(owner: String): Int
}

@Dao
interface PeopleDao {
    @Query("SELECT * FROM people ORDER BY name COLLATE NOCASE, uid")
    fun observeAll(): Flow<List<Person>>

    @Query("SELECT * FROM people")
    suspend fun all(): List<Person>

    @Query("SELECT * FROM people WHERE uid = :uid")
    suspend fun get(uid: String): Person?

    @Upsert
    suspend fun upsert(p: Person)

    @Query("DELETE FROM people WHERE uid = :uid")
    suspend fun delete(uid: String)

    @Query("DELETE FROM people")
    suspend fun clear()
}

@Dao
interface BillDao {
    @Query("SELECT * FROM bills ORDER BY active DESC, nextDue")
    fun observeAll(): Flow<List<Bill>>

    @Query("SELECT * FROM bills WHERE active = 1")
    suspend fun active(): List<Bill>

    @Query("SELECT * FROM bills")
    suspend fun all(): List<Bill>

    @Query("SELECT * FROM bills WHERE id = :id")
    suspend fun get(id: Long): Bill?

    @Upsert
    suspend fun upsert(b: Bill): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(b: List<Bill>)

    @Query("DELETE FROM bills WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM bills")
    suspend fun clear()
}

@Dao
interface LoanDao {
    @Query("SELECT * FROM loans ORDER BY active DESC, name")
    fun observeAll(): Flow<List<Loan>>

    @Query("SELECT * FROM loans")
    suspend fun all(): List<Loan>

    @Query("SELECT * FROM loans WHERE id = :id")
    suspend fun get(id: Long): Loan?

    @Query("SELECT * FROM loans WHERE uid = :uid")
    suspend fun byUid(uid: String): Loan?

    @Upsert
    suspend fun upsert(l: Loan): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(l: List<Loan>)

    @Query("DELETE FROM loans WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM loans")
    suspend fun clear()
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM merchant_rules")
    suspend fun all(): List<MerchantRule>

    @Upsert
    suspend fun upsert(r: MerchantRule)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(r: List<MerchantRule>)

    @Query("DELETE FROM merchant_rules")
    suspend fun clear()

    @Query("DELETE FROM merchant_rules WHERE merchantKey = :key")
    suspend fun delete(key: String)
}

@Dao
interface AliasDao {
    @Query("SELECT * FROM merchant_aliases")
    suspend fun all(): List<MerchantAlias>

    @Query("SELECT * FROM merchant_aliases WHERE merchantKey = :key")
    suspend fun get(key: String): MerchantAlias?

    @Upsert
    suspend fun upsert(a: MerchantAlias)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(a: List<MerchantAlias>)

    @Query("DELETE FROM merchant_aliases")
    suspend fun clear()
}

@Dao
interface TombstoneDao {
    @Query("SELECT * FROM tombstones")
    suspend fun all(): List<Tombstone>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(t: List<Tombstone>)

    @Query("DELETE FROM tombstones")
    suspend fun clear()
}

@Dao
interface PendingDao {
    @Query("SELECT * FROM pending_sms WHERE status = 'PENDING' ORDER BY timestamp DESC")
    fun observePending(): Flow<List<PendingSms>>

    @Query("SELECT * FROM pending_sms WHERE id = :id")
    suspend fun get(id: Long): PendingSms?

    @Query("SELECT * FROM pending_sms WHERE status = 'ADDED'")
    suspend fun added(): List<PendingSms>

    @Query("SELECT fingerprint, merchant, rawMerchant FROM pending_sms")
    suspend fun merchants(): List<AlertMerchant>

    /** Forgets the text of every notification read so far; the transactions stay. */
    @Query("UPDATE pending_sms SET body = '' WHERE fingerprint LIKE 'app|%'")
    suspend fun forgetAppText()

    /** Every alert in a period, whatever became of it. */
    @Query("SELECT * FROM pending_sms WHERE timestamp >= :start AND timestamp <= :end")
    suspend fun between(start: Long, end: Long): List<PendingSms>

    @Query("SELECT * FROM pending_sms WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun byFingerprint(fingerprint: String): PendingSms?

    /** Returns -1 when the same SMS was already captured. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(p: PendingSms): Long

    @Update
    suspend fun update(p: PendingSms)

    @Query("SELECT * FROM pending_sms WHERE type = 'TRANSFER' AND timestamp >= :start AND timestamp < :end")
    suspend fun transfersBetween(start: Long, end: Long): List<PendingSms>

    /** The alerts [countSame] counts. */
    @Query("SELECT * FROM pending_sms WHERE sender = :sender AND body = :body AND timestamp >= :start AND timestamp <= :end ORDER BY id")
    suspend fun same(sender: String, body: String, start: Long, end: Long): List<PendingSms>

    /** Same SMS already captured: the live receiver and an inbox scan stamp it with slightly different times. */
    @Query("SELECT COUNT(*) FROM pending_sms WHERE sender = :sender AND body = :body AND timestamp >= :start AND timestamp <= :end")
    suspend fun countSame(sender: String, body: String, start: Long, end: Long): Int

    @Query("UPDATE pending_sms SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: PendingStatus)

    @Query("SELECT * FROM pending_sms WHERE status = 'PENDING'")
    suspend fun pendingNow(): List<PendingSms>

    /** Money-received SMS still waiting for review. */
    @Query("SELECT * FROM pending_sms WHERE status = 'PENDING' AND type = 'INCOME' AND timestamp >= :since ORDER BY timestamp DESC LIMIT 50")
    suspend fun pendingCreditsSince(since: Long): List<PendingSms>

    @Query("UPDATE pending_sms SET merchant = :name WHERE id = :id")
    suspend fun setMerchant(id: Long, name: String)

    @Query("UPDATE pending_sms SET categoryId = :cat, subCategoryId = :sub WHERE id = :id")
    suspend fun setCategory(id: Long, cat: Long?, sub: Long?)

    @Query("UPDATE pending_sms SET status = 'IGNORED' WHERE status = 'PENDING'")
    suspend fun ignoreAll()

    @Query("DELETE FROM pending_sms")
    suspend fun clear()
}

data class AlertMerchant(val fingerprint: String, val merchant: String, val rawMerchant: String)
