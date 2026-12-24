package com.kharcha.app.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.Seed
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Shared-folder mode: a second phone must be approved before anything is shared. */
@RunWith(AndroidJUnit4::class)
class FolderJoinTest {
    private lateinit var ctx: Context
    private lateinit var remote: FakeRemote
    private lateinit var me: Phone
    private lateinit var wife: Phone
    private val dbs = ArrayList<AppDatabase>()

    private fun phone(name: String) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build().also { dbs += it }
        Seed.seedIfEmpty(db, testAccounts)
        Phone(name, db, remote, sharedFolder = true).also { it.repo.ensureSelf() }
    }

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        remote = FakeRemote()
        me = phone("me"); wife = phone("wife")
    }

    @After fun tearDown() { dbs.forEach { it.close() } }

    private suspend fun names() = remote.list().map { it.name }.sorted()

    @Test fun firstPhoneStartsTheHousehold() = runBlocking {
        me.addTxn(100.0, "Mine")
        val r = me.sync()
        assertEquals(JoinStatus.MEMBER, r.status)
        assertEquals(listOf("kharcha-sync-me.json"), names())
    }

    @Test fun secondPhoneOnlyAsksUntilApproved() = runBlocking {
        me.addTxn(100.0, "Mine"); me.sync()
        wife.addTxn(50.0, "Hers")

        val w = wife.sync()
        assertEquals(JoinStatus.WAITING, w.status)
        // She sent a request and nothing else; she got none of my entries, I got none of hers.
        assertEquals(listOf("kharcha-join-wife.json", "kharcha-sync-me.json"), names())
        assertEquals(listOf("Hers"), wife.txns().map { it.merchant })

        val m = me.sync()
        assertEquals(listOf("wife"), m.requests.map { it.deviceId })
        assertEquals(listOf("Mine"), me.txns().map { it.merchant })
    }

    @Test fun approvalConnectsBothWays() = runBlocking {
        me.addTxn(100.0, "Mine"); me.sync()
        wife.addTxn(50.0, "Hers"); wife.sync()
        val req = me.sync().requests.single()

        approve(me, req)
        me.sync()
        assertEquals(JoinStatus.MEMBER, wife.sync().status)
        me.sync()

        assertEquals(listOf("Hers", "Mine"), me.txns().map { it.merchant })
        assertEquals(listOf("Hers", "Mine"), wife.txns().map { it.merchant })
        assertTrue(me.sync().requests.isEmpty())
    }

    @Test fun declinedPhoneGetsNothingAndCanAskAgain() = runBlocking {
        me.addTxn(100.0, "Mine"); me.sync()
        wife.sync()
        val req = me.sync().requests.single()
        answer(me, req, Membership.DECLINED); me.sync()

        assertEquals(JoinStatus.DECLINED, wife.sync().status)
        assertTrue(wife.txns().isEmpty())
        assertTrue(me.sync().requests.isEmpty())

        wife.meta.joinRequestedAt = Membership.ASK_AGAIN   // "Ask again"
        assertEquals(JoinStatus.WAITING, wife.sync().status)
        assertEquals(1, me.sync().requests.size)
    }

    @Test fun removedPhoneStopsGettingNewEntries() = runBlocking {
        me.sync(); wife.sync()
        approve(me, me.sync().requests.single()); me.sync(); wife.sync(); me.sync()

        answer(me, Membership.toDevice(Membership.tableFromJson(me.meta.devicesJson).getValue("wife")).let {
            JoinRequest(it.deviceId, it.name, it.model, "", TestClock.now())
        }, Membership.REMOVED)
        me.addTxn(70.0, "AfterRemoval"); me.sync()

        assertEquals(JoinStatus.REMOVED, wife.sync().status)
        assertTrue(wife.txns().none { it.merchant == "AfterRemoval" })
        wife.addTxn(30.0, "HersLater")
        wife.sync(); me.sync()
        assertTrue(me.txns().none { it.merchant == "HersLater" })
    }

    @Test fun aStrangersSyncFileIsIgnored() = runBlocking {
        me.sync()
        // A phone that writes a sync file without being approved (e.g. an old app version or a copied file).
        remote.upload(null, "kharcha-sync-stranger.json", SyncMerge.toJson(SyncStore.export(wife.db, HeldBack(false, emptySet())).let {
            Snapshot(it.tables + (Membership.TABLE to mapOf("stranger" to Membership.record("stranger", "x", "", Membership.MEMBER, 0, TestClock.now()))), it.tombstones)
        }))
        wife.addTxn(9.0, "Stranger"); wife.db.txns().all()
        me.sync()
        assertTrue(me.txns().none { it.merchant == "Stranger" })
    }

    @Test fun phonesAlreadySyncingBeforeTheUpdateStayConnected() = runBlocking {
        // An older app version wrote a sync file with no list of phones.
        wife.addTxn(40.0, "FromOldVersion")
        remote.upload(null, "kharcha-sync-wife.json", SyncMerge.toJson(SyncStore.export(wife.db, HeldBack(false, emptySet())).let { Snapshot(it.tables - Membership.TABLE, it.tombstones) }))
        assertEquals(JoinStatus.MEMBER, me.sync().status)
        assertTrue(me.txns().any { it.merchant == "FromOldVersion" })
        // After updating, her phone finds itself on the list.
        assertEquals(JoinStatus.MEMBER, wife.sync().status)
    }

    @Test fun switchingFoldersForgetsTheOldHouseholdList() {
        val state = SyncState(ctx)
        state.devicesJson = Membership.tableToJson(mapOf(state.deviceId to Membership.record(state.deviceId, "x", "", Membership.MEMBER, 0, 1)))
        state.joinRequestedAt = 5
        state.resetFolderState()
        assertTrue(state.devicesJson.isEmpty())
        assertEquals(0L, state.joinRequestedAt)
    }

    @Test fun phoneWithNoListAsksToJoinSomeoneElsesFolder() = runBlocking {
        // Another household's folder: this phone has never been approved there.
        wife.sync()   // wife starts that household
        assertEquals(JoinStatus.WAITING, me.sync().status)
        assertTrue(remote.list().none { it.name == "kharcha-sync-me.json" })
    }

    private suspend fun approve(p: Phone, r: JoinRequest) = answer(p, r, Membership.MEMBER)

    private fun answer(p: Phone, r: JoinRequest, status: String) {
        val rec = Membership.record(r.deviceId, r.name, r.model, status, r.requestedAt, TestClock.now())
        p.meta.devicesJson = Membership.tableToJson(Membership.merge(Membership.tableFromJson(p.meta.devicesJson), mapOf(r.deviceId to rec)))
    }
}
