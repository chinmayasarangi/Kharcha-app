package com.kharcha.app.security

import android.content.Context
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.kharcha.app.util.SafeLog
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

/**
 * Keeps the database file encrypted (SQLCipher, AES-256). A database from before 1.3 is converted once: into a new file, which is
 * checked against the old one before it takes its place. Nothing is ever deleted because it can't be opened; it is set aside.
 */
class EncryptedDb private constructor(
    /** Null: this phone can't keep a key, so the database stays as Android stores it. */
    val factory: SupportSQLiteOpenHelper.Factory?,
    val sealer: Sealer,
    /** The old data could not be unlocked and a new, empty database was started. */
    val lost: Boolean,
) {
    val encrypted get() = factory != null

    companion object {
        private val PLAIN = "SQLite format 3\u0000".toByteArray()

        fun prepare(context: Context, name: String, vault: Vault = Vault(context), now: Long = System.currentTimeMillis()): EncryptedDb {
            val db = context.getDatabasePath(name)
            db.parentFile?.mkdirs()
            var lost = false
            val key = try {
                vault.open()
            } catch (e: Vault.KeyLost) {
                SafeLog.w("Encryption key lost", e)
                vault.setAside(now)
                lost = isLocked(db)
                if (lost) setAside(db, now)
                vault.open()
            } catch (e: Exception) {
                // With an encrypted database there is no safe way on: stop, and try again at the next start.
                if (isLocked(db)) throw e
                SafeLog.w("No encryption on this phone", e)
                return EncryptedDb(null, Sealer(null), false)
            }
            System.loadLibrary("sqlcipher")
            if (isPlain(db)) {
                try {
                    convert(db, key)
                } catch (e: Exception) {
                    // The original is untouched. Carry on with it and try again at the next start.
                    SafeLog.w("Database not converted", e)
                    return EncryptedDb(null, Sealer(key), false)
                }
            } else if (isLocked(db) && !opens(db, key)) {
                setAside(db, now); lost = true
            }
            return EncryptedDb(SupportOpenHelperFactory(raw(key).toByteArray()), Sealer(key), lost)
        }

        fun isPlain(f: File): Boolean = head(f)?.contentEquals(PLAIN) == true
        /** There is a database, and it isn't a plain one. */
        fun isLocked(f: File): Boolean = head(f)?.contentEquals(PLAIN) == false
        private fun head(f: File): ByteArray? = if (!f.exists() || f.length() < PLAIN.size) null else f.inputStream().use { s -> ByteArray(PLAIN.size).also { b -> var n = 0; while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r } } }

        /** SQLCipher's form for a key that is already random, so it isn't stretched like a password. */
        private fun raw(key: ByteArray) = key.joinToString("", "x'", "'") { "%02x".format(it) }

        // The library's own handler deletes a database it can't read. Never that.
        private val keep = DatabaseErrorHandler { _, _ -> }

        private fun open(f: File, password: String, flags: Int = SQLiteDatabase.OPEN_READWRITE) = SQLiteDatabase.openDatabase(f.path, password, null, flags, keep, null)

        fun opens(f: File, key: ByteArray): Boolean = runCatching { open(f, raw(key)).use { it.rawQuery("SELECT COUNT(*) FROM sqlite_master", null).use { c -> c.moveToFirst() } } }.getOrDefault(false)

        private fun setAside(db: File, now: Long) {
            for (end in listOf("", "-wal", "-shm")) File(db.path + end).takeIf { it.exists() }?.renameTo(File("${db.path.removeSuffix(".db")}-locked-$now.db$end"))
        }

        private fun SQLiteDatabase.one(sql: String): String = rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else "" }

        private fun counts(d: SQLiteDatabase): Map<String, String> = d.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'", null).use { c ->
            buildMap { while (c.moveToNext()) { val t = c.getString(0); put(t, d.one("SELECT COUNT(*) FROM `$t`")) } }
        }

        private fun convert(db: File, key: ByteArray) {
            val tmp = File(db.path + ".new")
            for (end in listOf("", "-wal", "-shm", "-journal")) File(tmp.path + end).delete()
            // The "create" flag is for the new file: without it ATTACH may not make one.
            val (tables, version) = open(db, "", SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY).use { d ->
                // Everything still in the side file goes into the main one, so the side file can be dropped afterwards.
                check(d.one("PRAGMA wal_checkpoint(TRUNCATE)") != "1") { "Database is busy" }
                d.rawExecSQL("ATTACH DATABASE '${tmp.path.replace("'", "''")}' AS enc KEY \"${raw(key)}\"")
                d.rawExecSQL("SELECT sqlcipher_export('enc')")
                val v = d.version
                d.rawExecSQL("PRAGMA enc.user_version = $v")
                val n = counts(d)
                d.rawExecSQL("DETACH DATABASE enc")
                n to v
            }
            open(tmp, raw(key)).use { d ->
                check(d.version == version && tables.isNotEmpty() && counts(d) == tables && d.one("PRAGMA integrity_check") == "ok") { "The copy does not match" }
            }
            check(isLocked(tmp)) { "The copy is not encrypted" }
            java.io.RandomAccessFile(tmp, "rw").use { it.fd.sync() }
            for (end in listOf("-wal", "-shm")) File(db.path + end).delete()
            check(tmp.renameTo(db)) { "Cannot replace the database" }
        }
    }
}
