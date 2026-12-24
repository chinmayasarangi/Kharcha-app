package com.kharcha.app.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Seed
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Made-up accounts for tests that move money between named accounts. */
internal val testAccounts = listOf(
    Seed.SeedAccount("Cash", com.kharcha.app.data.AccountType.CASH, 0xFF6D4C41), Seed.SeedAccount("Alpha - Salary", com.kharcha.app.data.AccountType.BANK, 0xFF1565C0),
    Seed.SeedAccount("Alpha - Spending", com.kharcha.app.data.AccountType.BANK, 0xFF1565C0), Seed.SeedAccount("Beta - Holiday", com.kharcha.app.data.AccountType.BANK, 0xFFED1C24),
)

/** In-memory stand-in for the Drive app folder shared by both phones. */
class FakeRemote : RemoteStore {
    private val files = LinkedHashMap<String, Pair<String, String>>() // id -> (name, content)
    private var counter = 0
    override suspend fun list() = files.map { (id, v) -> RemoteFile(id, v.first, SyncEngine.sha256(v.second)) }
    override suspend fun download(id: String) = files.getValue(id).second
    override suspend fun upload(existingId: String?, name: String, content: String) {
        val id = existingId ?: "f${++counter}"
        files[id] = name to content
    }
}

class FakeMeta : SyncMeta {
    override var lastUploadedHash = ""
    private val seen = HashMap<String, String>()
    override fun seenVersion(fileName: String) = seen[fileName]
    override fun setSeenVersion(fileName: String, version: String) { seen[fileName] = version }
    override var devicesJson = ""
    override var joinRequestedAt = 0L
}

/** A clock that always moves forward, so request and answer times never tie in tests. */
object TestClock { private var t = 1_000_000L; fun now() = ++t }

class Phone(val name: String, val db: AppDatabase, val remote: RemoteStore, sharedFolder: Boolean = false) {
    var me = "person-$name"
    val repo = Repository(db, myPersonId = { me })
    val meta = FakeMeta()
    private val engine = SyncEngine(db, remote, name, meta,
        if (sharedFolder) Identity(name, "Test phone", me) else null, HeldBack(false, emptySet()), TestClock::now)
    suspend fun sync() = engine.run()

    suspend fun accountId(accName: String) = db.accounts().all().first { it.name == accName }.id
    suspend fun catId(catName: String) = db.categories().all().first { it.name == catName && it.parentId == null }.id
    suspend fun addTxn(amount: Double, merchant: String, cat: String = "Grocery/Food", acc: String = "Alpha - Spending"): Long =
        repo.saveTxn(Txn(type = TxnType.EXPENSE, amount = amount, categoryId = catId(cat), accountId = accountId(acc),
            timestamp = System.currentTimeMillis(), merchant = merchant))
    suspend fun txns() = db.txns().all().sortedBy { it.merchant }
}

@RunWith(AndroidJUnit4::class)
class TwoPhoneSyncTest {
    private lateinit var ctx: Context
    private lateinit var remote: FakeRemote
    private lateinit var a: Phone
    private lateinit var b: Phone

    private fun newDb() = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()

    @Before fun setUp() = runBlocking {
        ctx = ApplicationProvider.getApplicationContext()
        remote = FakeRemote()
        val dbA = newDb(); val dbB = newDb()
        // Both phones install the app and seed the same defaults independently, as on real devices.
        Seed.seedIfEmpty(dbA, testAccounts); Seed.seedIfEmpty(dbB, testAccounts)
        a = Phone("phoneA", dbA, remote); b = Phone("phoneB", dbB, remote)
        a.repo.ensureSelf(); b.repo.ensureSelf()
    }

    @After fun tearDown() { a.db.close(); b.db.close() }

    @Test fun seededDefaultsMergeInsteadOfDuplicating() = runBlocking {
        val catsBefore = a.db.categories().all().size
        val accsBefore = a.db.accounts().all().size
        a.sync(); b.sync(); a.sync()
        assertEquals(catsBefore, a.db.categories().all().size)
        assertEquals(catsBefore, b.db.categories().all().size)
        assertEquals(accsBefore, b.db.accounts().all().size)
    }

    @Test fun newTransactionAppearsOnOtherPhone() = runBlocking {
        a.addTxn(450.0, "Swiggy")
        a.sync(); b.sync()
        val t = b.txns().single()
        assertEquals("Swiggy", t.merchant)
        assertEquals(450.0, t.amount, 0.001)
        // References were rebuilt against phone B's own ids.
        assertEquals("Grocery/Food", b.db.categories().get(t.categoryId!!)!!.name)
        assertEquals("Alpha - Spending", b.db.accounts().get(t.accountId)!!.name)
    }

    @Test fun bothPhonesAddDifferentTransactionsAndConverge() = runBlocking {
        a.addTxn(100.0, "A-one"); b.addTxn(200.0, "B-one")
        a.sync(); b.sync(); a.sync()
        assertEquals(listOf("A-one", "B-one"), a.txns().map { it.merchant })
        assertEquals(listOf("A-one", "B-one"), b.txns().map { it.merchant })
    }

    @Test fun editOnOnePhoneUpdatesTheOther() = runBlocking {
        a.addTxn(100.0, "Lunch")
        a.sync(); b.sync()
        Thread.sleep(5)
        val t = b.txns().single()
        b.repo.saveTxn(t.copy(amount = 175.0, note = "with team"))
        b.sync(); a.sync()
        val onA = a.txns().single()
        assertEquals(175.0, onA.amount, 0.001)
        assertEquals("with team", onA.note)
    }

    @Test fun mostRecentEditWinsWhenBothEdit() = runBlocking {
        a.addTxn(100.0, "Lunch")
        a.sync(); b.sync()
        a.repo.saveTxn(a.txns().single().copy(amount = 111.0))
        Thread.sleep(5)
        b.repo.saveTxn(b.txns().single().copy(amount = 222.0))
        a.sync(); b.sync(); a.sync()
        assertEquals(222.0, a.txns().single().amount, 0.001)
        assertEquals(222.0, b.txns().single().amount, 0.001)
    }

    @Test fun deleteOnOnePhoneDeletesOnTheOther() = runBlocking {
        a.addTxn(100.0, "Oops")
        a.addTxn(50.0, "Keep")
        a.sync(); b.sync()
        b.repo.deleteTxn(b.txns().first { it.merchant == "Oops" }.id)
        b.sync(); a.sync()
        assertEquals(listOf("Keep"), a.txns().map { it.merchant })
        // And it stays deleted after more syncs in both directions.
        a.sync(); b.sync(); a.sync()
        assertEquals(listOf("Keep"), a.txns().map { it.merchant })
        assertEquals(listOf("Keep"), b.txns().map { it.merchant })
    }

    @Test fun customCategoryAndBudgetSyncAndBalancesMatch() = runBlocking {
        val id = a.repo.saveCategory(com.kharcha.app.data.Category(name = "Pets", budget = 1500.0))
        a.addTxn(300.0, "Vet", cat = "Pets")
        val acc = a.db.accounts().all().first { it.name == "Alpha - Spending" }
        a.repo.saveAccount(acc.copy(openingBalance = 50_000.0))
        a.sync(); b.sync()
        val pets = b.db.categories().all().first { it.name == "Pets" }
        assertEquals(1500.0, pets.budget, 0.001)
        assertEquals(pets.id, b.txns().single().categoryId)
        assertEquals(50_000.0, b.db.accounts().all().first { it.name == "Alpha - Spending" }.openingBalance, 0.001)
        assertNotNull(id)
    }

    @Test fun deletedCategoryDisappearsAndTransactionsBecomeUncategorised() = runBlocking {
        a.addTxn(80.0, "Snack", cat = "Miscellaneous")
        a.sync(); b.sync()
        val misc = a.db.categories().all().first { it.name == "Miscellaneous" && it.parentId == null }
        a.repo.deleteCategory(misc)
        a.sync(); b.sync()
        assertNull(b.db.categories().all().firstOrNull { it.name == "Miscellaneous" && it.parentId == null })
        // Its sub-category (also called Miscellaneous) went with it; School Expenses' own sub-category is untouched.
        assertEquals(1, b.db.categories().all().count { it.name == "Miscellaneous" })
        assertNull(b.txns().single().categoryId)
    }

    @Test fun transferBetweenAccountsKeepsBothEnds() = runBlocking {
        a.repo.saveTxn(Txn(type = TxnType.TRANSFER, amount = 12_500.0, accountId = a.accountId("Alpha - Salary"),
            toAccountId = a.accountId("Beta - Holiday"), timestamp = System.currentTimeMillis()))
        a.sync(); b.sync()
        val t = b.txns().single()
        assertEquals("Alpha - Salary", b.db.accounts().get(t.accountId)!!.name)
        assertEquals("Beta - Holiday", b.db.accounts().get(t.toAccountId!!)!!.name)
    }

    @Test fun repeatedSyncWithoutChangesUploadsNothing() = runBlocking {
        a.addTxn(10.0, "x")
        assertTrue(a.sync().uploaded)
        assertTrue(!a.sync().uploaded)
        b.sync()                      // first sync on B: reads A's file, uploads B's own
        assertTrue(!b.sync().uploaded)
        a.sync()                      // picks up B's file once; merged result equals what A had, so nothing new to upload
        val again = a.sync()
        assertEquals(0, again.filesRead)
        assertTrue(!again.uploaded)
    }

    @Test fun scheduledBillRecordedOnBothPhonesBecomesOneTransaction() = runBlocking {
        val billId = a.repo.saveBill(com.kharcha.app.data.Bill(
            name = "Maid", amount = 3500.0, accountId = a.accountId("Alpha - Spending"), nextDue = 20_000, autoAdd = true))
        a.sync(); b.sync()
        // Both phones' schedulers run on the due date.
        a.repo.db.bills().get(billId)!!.let { a.repo.payBill(it, onDueDate = true) }
        b.db.bills().all().single().let { b.repo.payBill(it, onDueDate = true) }
        a.sync(); b.sync(); a.sync()
        assertEquals(1, a.db.txns().all().size)
        assertEquals(1, b.db.txns().all().size)
    }

    @Test fun threeSyncsOfLargeDataStayConsistent() = runBlocking {
        repeat(300) { a.addTxn(it + 1.0, "m$it") }
        repeat(200) { b.addTxn(it + 1000.0, "n$it") }
        a.sync(); b.sync(); a.sync(); b.sync()
        assertEquals(500, a.db.txns().all().size)
        assertEquals(500, b.db.txns().all().size)
        val sumA = a.db.txns().all().sumOf { it.amount }
        assertEquals(sumA, b.db.txns().all().sumOf { it.amount }, 0.001)
    }

    // ---------------- household: two people sharing one set of books ----------------

    @Test fun bothPeopleAppearOnBothPhonesAndKeepTheirTransactions() = runBlocking {
        a.addTxn(100.0, "AliceLunch"); b.addTxn(200.0, "BobDinner")
        a.sync(); b.sync(); a.sync()
        for (p in listOf(a, b)) {
            assertEquals(setOf("person-phoneA", "person-phoneB"), p.db.people().all().map { it.uid }.toSet())
            val owners = p.txns().associate { it.merchant to it.owner }
            assertEquals("person-phoneA", owners["AliceLunch"])
            assertEquals("person-phoneB", owners["BobDinner"])
        }
    }

    @Test fun combinedAndSeparateTotalsAddUp() = runBlocking {
        repeat(3) { a.addTxn(100.0, "a$it") }
        repeat(2) { b.addTxn(50.0, "b$it") }
        a.sync(); b.sync(); a.sync()
        val all = a.db.txns().all()
        val mineA = all.filter { it.owner == a.me }.sumOf { it.amount }
        val mineB = all.filter { it.owner == b.me }.sumOf { it.amount }
        assertEquals(300.0, mineA, 0.001)
        assertEquals(100.0, mineB, 0.001)
        assertEquals(all.sumOf { it.amount }, mineA + mineB, 0.001)
    }

    @Test fun editingAPartnersTransactionKeepsItsOwner() = runBlocking {
        a.addTxn(100.0, "Groceries")
        a.sync(); b.sync()
        val t = b.txns().single()
        b.repo.saveTxn(t.copy(amount = 120.0))   // Bob corrects Alice's entry
        b.sync(); a.sync()
        val onA = a.txns().single()
        assertEquals(120.0, onA.amount, 0.001)
        assertEquals(a.me, onA.owner)
    }

    @Test fun paidByCanBeChosenWhenAddingForSomeoneElse() = runBlocking {
        a.sync(); b.sync(); a.sync()
        a.repo.saveTxn(Txn(type = TxnType.EXPENSE, amount = 75.0, categoryId = a.catId("Grocery/Food"),
            accountId = a.accountId("Alpha - Spending"), timestamp = System.currentTimeMillis(), merchant = "ForBob", owner = b.me))
        a.sync(); b.sync()
        assertEquals(b.me, b.txns().single().owner)
    }

    @Test fun transactionsFromBeforeHouseholdsExistGoToThePhoneOwner() = runBlocking {
        a.db.txns().insert(Txn(uid = "legacy1", type = TxnType.EXPENSE, amount = 10.0, accountId = a.accountId("Alpha - Spending"),
            timestamp = 1L, merchant = "old"))
        a.repo.ensureSelf()
        assertEquals(a.me, a.db.txns().all().single().owner)
    }

    @Test fun movingToANewPhoneKeepsYourHistoryAndDropsTheGhostPerson() = runBlocking {
        a.addTxn(100.0, "History")
        a.sync(); b.sync()
        // Bob's phone is actually Alice's new phone: it adopts Alice's identity.
        val previous = b.me
        b.me = a.me
        b.repo.switchSelf(a.me, previous)
        b.sync(); a.sync(); b.sync()
        assertEquals(listOf(a.me), a.db.people().all().map { it.uid })
        assertEquals(listOf(a.me), b.db.people().all().map { it.uid })
        b.addTxn(5.0, "OnNewPhone")
        assertEquals(a.me, b.txns().first { it.merchant == "OnNewPhone" }.owner)
    }
}
