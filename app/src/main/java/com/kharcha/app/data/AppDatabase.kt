package com.kharcha.app.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Category::class, Account::class, Txn::class, Bill::class, MerchantRule::class, MerchantAlias::class, Loan::class, PendingSms::class, Tombstone::class, Person::class,
    ],
    version = 10,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2, spec = AppDatabase.SyncIds::class),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categories(): CategoryDao
    abstract fun accounts(): AccountDao
    abstract fun txns(): TxnDao
    abstract fun bills(): BillDao
    abstract fun rules(): RuleDao
    abstract fun aliases(): AliasDao
    abstract fun loans(): LoanDao
    abstract fun pending(): PendingDao
    abstract fun tombstones(): TombstoneDao
    abstract fun people(): PeopleDao

    /** v1 -> v2: give every existing row a sync id. Seeded names get the same ids [Seed] uses, so two phones match up. */
    class SyncIds : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE categories SET uid = 'cat:' || lower(name) WHERE parentId IS NULL")
            db.execSQL(
                "UPDATE categories SET uid = 'cat:' || lower((SELECT p.name FROM categories p WHERE p.id = categories.parentId))" +
                    " || '/' || lower(name) WHERE parentId IS NOT NULL"
            )
            db.execSQL("UPDATE accounts SET uid = 'acc:' || lower(name)")
            db.execSQL("UPDATE txns SET uid = lower(hex(randomblob(16)))")
            db.execSQL("UPDATE bills SET uid = lower(hex(randomblob(16)))")
            val now = System.currentTimeMillis()
            // Data that already exists on this phone should win over a freshly installed phone's untouched defaults.
            db.execSQL("UPDATE categories SET updatedAt = $now")
            db.execSQL("UPDATE accounts SET updatedAt = $now")
            db.execSQL("UPDATE txns SET updatedAt = $now")
            db.execSQL("UPDATE bills SET updatedAt = $now")
            db.execSQL("UPDATE merchant_rules SET updatedAt = $now")
        }
    }

    companion object {
        const val NAME = "kharcha.db"

        fun build(context: Context, factory: androidx.sqlite.db.SupportSQLiteOpenHelper.Factory?): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME).apply { factory?.let(::openHelperFactory) }.build()
    }
}
