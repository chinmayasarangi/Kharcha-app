package com.kharcha.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TxnType { EXPENSE, INCOME, TRANSFER }

/** 50/30/20 bucket a category belongs to (mirrors the Needs / Wants / Investments blocks of a 50/30/20 budget). */
enum class CategoryGroup(val label: String) {
    NEEDS("Needs"), WANTS("Wants"), SAVINGS("Savings & Investments"), INCOME("Income")
}

enum class AccountType(val label: String) {
    BANK("Bank account"), CREDIT_CARD("Credit card"), CASH("Cash"), WALLET("Wallet / Coupon")
}

enum class Frequency(val label: String) {
    ONCE("One time"), WEEKLY("Weekly"), MONTHLY("Monthly"), QUARTERLY("Quarterly"),
    HALF_YEARLY("Half-yearly"), YEARLY("Yearly")
}

enum class PendingStatus {
    PENDING, ADDED, IGNORED,
    /** The other half of a card bill payment already detected (bank side / card side). Never shown; kept so a re-scan knows it. */
    MERGED,
}

@Entity(tableName = "categories", indices = [Index("parentId"), Index("uid")])
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable id shared across devices for sync. */
    @ColumnInfo(defaultValue = "") val uid: String = "",
    /** Last local/remote modification (epoch millis); newest wins when syncing. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
    val name: String,
    val type: TxnType = TxnType.EXPENSE,
    @ColumnInfo(name = "grp") val group: CategoryGroup = CategoryGroup.NEEDS,
    /** null for a top-level category, otherwise the parent category id (sub-category). */
    val parentId: Long? = null,
    val icon: String = "category",
    val color: Long = 0xFF607D8B,
    /** Monthly budget; only used on top-level expense categories. 0 = no budget. */
    val budget: Double = 0.0,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
)

@Entity(tableName = "accounts", indices = [Index("uid")])
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable id shared across devices for sync. */
    @ColumnInfo(defaultValue = "") val uid: String = "",
    /** Last local/remote modification (epoch millis); newest wins when syncing. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
    val name: String,
    val type: AccountType = AccountType.BANK,
    val openingBalance: Double = 0.0,
    /** Last 4 digits of account / card number, used to match bank SMS. */
    val last4: String = "",
    val color: Long = 0xFF1E6B52,
    val creditLimit: Double = 0.0,
    /** Day of month the card bill is due (credit cards only, 0 = unset). */
    val dueDay: Int = 0,
    /** Day of month the card statement is generated (credit cards only, 0 = unset). */
    @ColumnInfo(defaultValue = "0") val statementDay: Int = 0,
    /**
     * uid of the main card this card shares one bill and one credit limit with (add-on card, or cards on a shared limit).
     * Blank for a card that stands alone or is itself the main card of a group.
     */
    @ColumnInfo(defaultValue = "") val cardGroup: String = "",
    /** uid of the bank account this is a pot (sub-account) of, e.g. "Study" inside a savings account. Blank for a normal account. */
    @ColumnInfo(defaultValue = "") val parentUid: String = "",
    /** For a pot: comma-separated uids of categories whose SMS spends go to this pot. */
    @ColumnInfo(defaultValue = "") val routeCats: String = "",
    /** For a bank account: comma-separated last 4 digits of its debit cards. What is paid with them comes out of this account. */
    @ColumnInfo(defaultValue = "") val debitCards: String = "",
    val includeInTotal: Boolean = true,
    val archived: Boolean = false,
    val sortOrder: Int = 0,
) {
    val debitCardNumbers: List<String> get() = cardNumbers(debitCards)

    companion object {
        /** Every group of 4 digits in what the user typed ("1234, 5678"). */
        fun cardNumbers(text: String): List<String> = Regex("""(?<!\d)\d{4}(?!\d)""").findAll(text).map { it.value }.distinct().toList()
    }
}

@Entity(
    tableName = "txns",
    indices = [Index("timestamp"), Index("accountId"), Index("categoryId"), Index("toAccountId"), Index("uid")]
)
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable id shared across devices for sync. */
    @ColumnInfo(defaultValue = "") val uid: String = "",
    /** Last local/remote modification (epoch millis); newest wins when syncing. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
    val type: TxnType,
    val amount: Double,
    val categoryId: Long? = null,
    val subCategoryId: Long? = null,
    val accountId: Long,
    /** Destination account for transfers (e.g. "Salary Axis -> Travel KOTAK"). */
    val toAccountId: Long? = null,
    val timestamp: Long,
    val merchant: String = "",
    val note: String = "",
    /** Comma separated tags. */
    val tags: String = "",
    val source: String = "MANUAL",
    val billId: Long? = null,
    /** [Person.uid] of whoever this transaction belongs to. Blank only on rows from before households existed. */
    @ColumnInfo(defaultValue = "") val owner: String = "",
    /**
     * For a reimbursement: uid of the expense it pays back. Stored like a refund (an expense with a negative amount in
     * the same category), so only the part not paid back counts as spending.
     */
    @ColumnInfo(defaultValue = "") val reimburses: String = "",
    /** The name the bank SMS gave (often a code like "BLINKMERCEPVTLTD"), kept so a rename can find every one of them. */
    @ColumnInfo(defaultValue = "") val rawMerchant: String = "",
    /** Rows of one purchase split across categories share this id; each row holds one category's part of the amount. */
    @ColumnInfo(defaultValue = "") val splitGroup: String = "",
    /** For an EMI payment: uid of the loan it pays. */
    @ColumnInfo(defaultValue = "") val loanUid: String = "",
    /** Fingerprint of the bank SMS this was made from; the SMS itself stays on the phone that read it (see [PendingSms]). */
    @ColumnInfo(defaultValue = "") val smsRef: String = "",
) {
    /** A refund is stored as an expense with a negative amount, so it takes the spend back off its category and budget. */
    val isRefund: Boolean get() = type == TxnType.EXPENSE && amount < 0 && reimburses.isEmpty()
    val isReimbursement: Boolean get() = reimburses.isNotEmpty()
    /** Money that came back in (refund or reimbursement), shown as a positive amount. */
    val isMoneyBack: Boolean get() = type == TxnType.EXPENSE && amount < 0
}

/** A member of the household. Every phone has one; they are exchanged through sync so both can see each other. */
@Entity(tableName = "people")
data class Person(
    @PrimaryKey val uid: String,
    val name: String = "",
    val color: Long = 0xFF1E6B52,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
)

@Entity(tableName = "bills", indices = [Index("uid")])
data class Bill(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable id shared across devices for sync. */
    @ColumnInfo(defaultValue = "") val uid: String = "",
    /** Last local/remote modification (epoch millis); newest wins when syncing. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
    val name: String,
    val amount: Double,
    val type: TxnType = TxnType.EXPENSE,
    val categoryId: Long? = null,
    val subCategoryId: Long? = null,
    val accountId: Long,
    val toAccountId: Long? = null,
    val frequency: Frequency = Frequency.MONTHLY,
    /** Next due date as epoch day. */
    val nextDue: Long,
    val remindDaysBefore: Int = 2,
    /** Automatically record the transaction on the due date (scheduled transaction). */
    val autoAdd: Boolean = false,
    val active: Boolean = true,
    val note: String = "",
)

/**
 * A loan repaid in monthly instalments (EMIs). The schedule is worked out from these figures (see LoanMath);
 * payments are the transactions whose loanUid is this loan's uid.
 */
@Entity(tableName = "loans", indices = [Index("uid")])
data class Loan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(defaultValue = "") val uid: String = "",
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
    val name: String,
    val lender: String = "",
    val principal: Double,
    /** Interest per year, in percent (reducing balance). */
    val annualRate: Double,
    val tenureMonths: Int,
    val emi: Double,
    /** Due date of the first EMI, as an epoch day. Later EMIs fall on the same day of each month. */
    val firstDue: Long,
    /** EMIs already paid before the loan was added here. */
    val paidBefore: Int = 0,
    /** Account the EMI is paid from. */
    val accountId: Long,
    val categoryId: Long? = null,
    val subCategoryId: Long? = null,
    val remindDaysBefore: Int = 3,
    val active: Boolean = true,
    val note: String = "",
)

/** Learned merchant -> category mapping, so the next SMS from the same merchant is categorised automatically. */
@Entity(tableName = "merchant_rules")
data class MerchantRule(
    @PrimaryKey val merchantKey: String,
    val categoryId: Long,
    val subCategoryId: Long?,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
)

/** A name the user gave to a merchant code: every transaction and SMS with that code shows [name]. */
@Entity(tableName = "merchant_aliases")
data class MerchantAlias(
    @PrimaryKey val merchantKey: String,
    val name: String,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
)

/** Records a deletion so it can be synced to the other device. [uid] is the deleted record's uid. */
@Entity(tableName = "tombstones")
data class Tombstone(
    @PrimaryKey val uid: String,
    val tbl: String,
    val deletedAt: Long,
)

/** A bank SMS that looked like a transaction, waiting for the user to confirm. */
@Entity(tableName = "pending_sms", indices = [Index(value = ["fingerprint"], unique = true)])
data class PendingSms(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fingerprint: String,
    val sender: String,
    val body: String,
    val timestamp: Long,
    val amount: Double,
    val type: TxnType,
    val merchant: String,
    val last4: String,
    val accountId: Long?,
    val categoryId: Long?,
    val subCategoryId: Long?,
    val status: PendingStatus = PendingStatus.PENDING,
    /** Card bill payments are transfers: [accountId] is the bank it was paid from, this is the card. */
    @ColumnInfo(defaultValue = "NULL") val toAccountId: Long? = null,
    @ColumnInfo(defaultValue = "") val rawMerchant: String = "",
)
