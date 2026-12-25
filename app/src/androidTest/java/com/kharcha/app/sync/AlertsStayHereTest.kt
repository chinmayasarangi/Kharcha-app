package com.kharcha.app.sync

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.security.NetworkSecurityPolicy
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.Account
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.sms.SmsProcessor
import com.kharcha.app.work.Notifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** What sync uploads is captured and searched for anything that came only from a notification. Everything here is made up. */
@RunWith(AndroidJUnit4::class)
class AlertsStayHereTest {
    private val app = ApplicationProvider.getApplicationContext<KharchaApp>()
    private val start = System.currentTimeMillis() - 3 * 3600_000L

    private class Folder : RemoteStore {
        val files = LinkedHashMap<String, String>()
        override suspend fun list() = files.map { RemoteFile(it.key, it.key, it.value.hashCode().toString()) }
        override suspend fun download(id: String) = files.getValue(id)
        override suspend fun upload(existingId: String?, name: String, content: String) { files[name] = content }
    }

    private class Meta : SyncMeta {
        private val seen = HashMap<String, String>()
        override var lastUploadedHash = ""
        override var devicesJson = ""
        override var joinRequestedAt = 0L
        override fun seenVersion(fileName: String) = seen[fileName]
        override fun setSeenVersion(fileName: String, version: String) { seen[fileName] = version }
    }

    private val folder = Folder()
    private val meta = Meta()
    private suspend fun sync(share: Boolean = false) = SyncEngine(app.db, folder, "me", meta, held = HeldBack(share, app.repo.notes.filledFromApps())).run()
    private fun sent() = folder.files.getValue(SyncEngine.fileName("me"))

    @Before fun setUp() = runBlocking {
        repeat(50) { if (app.db.accounts().all().isEmpty()) delay(100) }
        app.db.txns().all().forEach { app.repo.deleteTxn(it.id) }
        listOf("pending_sms", "merchant_rules", "tombstones").forEach { app.db.openHelper.writableDatabase.execSQL("DELETE FROM $it") }
        if (app.db.accounts().all().none { it.last4 == "7777" }) app.repo.saveAccount(Account(name = "Test bank", last4 = "7777"))
        app.prefs.freshStart = 0
        app.prefs.update { it.copy(autoAddSms = true) }
        SmsProcessor.process(app, "AX-HDFCBK-S", "Rs.6123.00 debited from A/c XX7777 on 10-12-26. UPI Ref 100000000001. Not you? Call 1800", start, notify = false)
        suspend fun mail(id: String, amount: Int, ref: Int, name: String) = SmsProcessor.processNotification(app, "com.google.android.gm", id, "HDFC Bank InstaAlerts",
            "UPI txn\nDear Customer, Rs.$amount.00 has been debited from account 7777 to VPA q$ref@ybl $name on 10-12-26. Your UPI transaction reference number is 10000000000$ref.", start + 60_000, notify = false)
        assertFalse(mail("keyaaa", 6123, 1, "ZEBRA CLINIC")); assertTrue(mail("keybbb", 4321, 2, "QUOKKA PHARMACY"))
        // The user files the payment, which also teaches the app a rule for that shop.
        val cat = app.db.categories().all().first { it.type == TxnType.EXPENSE && it.parentId == null }.id
        app.db.txns().all().forEach { app.repo.saveTxn(it.copy(categoryId = cat)) }
    }

    private fun assertClean(text: String) = listOf("zebra", "quokka", "4321", "app|", "InstaAlerts", "@ybl", "android.gm").forEach {
        assertFalse("sync sent '$it'", text.contains(it, ignoreCase = true))
    }

    @Test fun nothingFromNotificationsIsUploaded() = runBlocking {
        assertEquals(setOf("Zebra Clinic", "Quokka Pharmacy"), app.db.txns().all().map { it.merchant }.toSet())
        sync()
        assertTrue("6123" in sent())   // The SMS payment itself still syncs.
        assertClean(sent())
        // Still none after the transaction is deleted.
        app.repo.deleteTxn(app.db.txns().all().first { it.amount == 4321.0 }.id)
        sync(); assertClean(sent())
    }

    @Test fun thisPhoneKeepsItsDetailsWhenThePartnerEdits() = runBlocking {
        val before = app.db.txns().all().associate { it.uid to Triple(it.merchant, it.categoryId, it.smsRef) }
        sync()
        val other = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        try {
            val m2 = Meta()
            SyncEngine(other, folder, "partner", m2, held = HeldBack(false, emptySet())).run()
            val t = other.txns().all().single()
            assertEquals("", t.merchant); assertNull(t.categoryId)
            sync()
            assertEquals(before, app.db.txns().all().associate { it.uid to Triple(it.merchant, it.categoryId, it.smsRef) })
            other.txns().update(t.copy(note = "ours", updatedAt = System.currentTimeMillis() + 1000))
            SyncEngine(other, folder, "partner", m2, held = HeldBack(false, emptySet())).run(); sync()
            val mine = app.db.txns().all().first { it.uid == t.uid }
            assertEquals("ours", mine.note); assertEquals("Zebra Clinic", mine.merchant); assertEquals(before[t.uid]!!.second, mine.categoryId)
            assertClean(sent())

            // Only once the user chooses to share do the details go, and even then not the notification's id or text.
            app.repo.releaseAppTxns(); sync(share = true)
            assertTrue("Quokka" in sent() && "Zebra" in sent()); assertFalse("app|" in sent() || "@ybl" in sent())
            SyncEngine(other, folder, "partner", m2, held = HeldBack(false, emptySet())).run()
            assertEquals(setOf("Zebra Clinic", "Quokka Pharmacy"), other.txns().all().map(Txn::merchant).toSet())
            sync(share = true)
            assertTrue(app.db.txns().all().any { it.smsRef.startsWith("app|com.google.android.gm|") })
        } finally { other.close() }
    }

    @Test fun aNameFromANotificationStaysHeldBackAfterMergingByHand() = runBlocking {
        val acc = app.db.accounts().all().first { it.last4 == "7777" }.id
        val id = app.repo.saveTxn(Txn(type = TxnType.EXPENSE, amount = 4321.0, accountId = acc, timestamp = start))
        val (hand, mail) = app.db.txns().all().filter { it.amount == 4321.0 }.partition { it.smsRef.isEmpty() }
        assertNull(app.repo.mergeTxns(hand.single(), mail.single()))
        sync(); assertClean(sent())
    }

    @Test fun savedNotificationTextCanBeForgotten() = runBlocking {
        app.db.pending().forgetAppText()
        val all = app.db.pending().between(0, Long.MAX_VALUE)
        assertTrue(all.filter { it.fingerprint.startsWith("app|") }.let { m -> m.size == 2 && m.all { it.body.isEmpty() } })
        assertTrue(all.first { !it.fingerprint.startsWith("app|") }.body.isNotEmpty())
    }

    @Test fun platformSettingsKeepDataIn() {
        assertEquals(0, app.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        assertFalse(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted)
        assertFalse(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("www.googleapis.com"))
    }

    @Test fun otherAppsCannotSteerNavigation() {
        fun route(r: String) = Notifier.routeOf(Intent().putExtra(Notifier.EXTRA_ROUTE, r))
        assertEquals("cover", route("cover"))
        assertEquals("account/12", route("account/12")); assertEquals("home", route("home"))
        listOf("alerts", "txn?amount=5", "account/x", "nowhere", "home\n", "../more").forEach { assertNull(it, route(it)) }
    }
}
