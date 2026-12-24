package com.kharcha.app.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeTest {

    private fun rec(uid: String, at: Long, vararg kv: Pair<String, Any?>): JSONObject =
        JSONObject().put("uid", uid).put("updatedAt", at).also { o -> kv.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) } }

    private fun snap(
        txns: List<JSONObject> = emptyList(),
        accounts: List<JSONObject> = emptyList(),
        tombs: List<Tomb> = emptyList(),
        people: List<JSONObject> = emptyList(),
    ) = Snapshot(
        mapOf(
            "txns" to txns.associateBy { it.getString("uid") }, "accounts" to accounts.associateBy { it.getString("uid") },
            "people" to people.associateBy { it.getString("uid") },
        ),
        tombs.associateBy { it.uid },
    )

    @Test fun unionOfNewRecords() {
        val m = SyncMerge.merge(snap(txns = listOf(rec("a", 1))), snap(txns = listOf(rec("b", 2))))
        assertEquals(setOf("a", "b"), m.records("txns").keys)
    }

    @Test fun newerEditWins() {
        val m = SyncMerge.merge(snap(txns = listOf(rec("a", 5, "amount" to 10))), snap(txns = listOf(rec("a", 9, "amount" to 20))))
        assertEquals(20, m.records("txns").getValue("a").getInt("amount"))
    }

    @Test fun mergeIsOrderIndependent() {
        val x = snap(txns = listOf(rec("a", 5, "amount" to 10), rec("b", 1)), tombs = listOf(Tomb("c", "txns", 4)))
        val y = snap(txns = listOf(rec("a", 5, "amount" to 99), rec("c", 3)), tombs = listOf(Tomb("b", "txns", 7)))
        assertEquals(SyncMerge.toJson(SyncMerge.merge(x, y)), SyncMerge.toJson(SyncMerge.merge(y, x)))
    }

    @Test fun mergeIsIdempotent() {
        val x = snap(txns = listOf(rec("a", 5)), tombs = listOf(Tomb("z", "txns", 4)))
        val y = snap(txns = listOf(rec("b", 6)))
        val once = SyncMerge.merge(x, y)
        assertEquals(SyncMerge.toJson(once), SyncMerge.toJson(SyncMerge.merge(once, y)))
        assertEquals(SyncMerge.toJson(once), SyncMerge.toJson(SyncMerge.merge(once, x)))
    }

    @Test fun deletionBeatsOlderCopyOnTheOtherPhone() {
        val m = SyncMerge.merge(snap(txns = listOf(rec("a", 5))), snap(tombs = listOf(Tomb("a", "txns", 8))))
        assertNull(m.records("txns")["a"])
        assertTrue(m.tombstones.containsKey("a"))
    }

    @Test fun editAfterDeletionRestoresRecord() {
        val m = SyncMerge.merge(snap(txns = listOf(rec("a", 12))), snap(tombs = listOf(Tomb("a", "txns", 8))))
        assertTrue(m.records("txns").containsKey("a"))
    }

    @Test fun deletionPropagatesThroughThirdMerge() {
        // A deletes, merges with B; later C (still holding the old record) merges with the result.
        val ab = SyncMerge.merge(snap(tombs = listOf(Tomb("a", "txns", 8))), snap(txns = listOf(rec("a", 5))))
        val abc = SyncMerge.merge(ab, snap(txns = listOf(rec("a", 5))))
        assertFalse(abc.records("txns").containsKey("a"))
    }

    @Test fun equalTimestampsPickSameWinnerEitherWay() {
        val x = snap(txns = listOf(rec("a", 5, "amount" to 1)))
        val y = snap(txns = listOf(rec("a", 5, "amount" to 2)))
        assertEquals(
            SyncMerge.merge(x, y).records("txns").getValue("a").toString(),
            SyncMerge.merge(y, x).records("txns").getValue("a").toString(),
        )
    }

    @Test fun deletedAccountIsKeptWhenAnotherPhoneAddedATransactionOnIt() {
        val acc = rec("acc1", 1, "name" to "HDFC")
        val tx = rec("t1", 20, "accountUid" to "acc1")
        val m = SyncMerge.merge(snap(tombs = listOf(Tomb("acc1", "accounts", 10))), snap(txns = listOf(tx), accounts = listOf(acc)))
        assertTrue(m.records("accounts").containsKey("acc1"))
        // The revived account must outlive the old deletion, or the next sync would delete it again.
        assertTrue(SyncMerge.updatedAt(m.records("accounts").getValue("acc1")) > 10)
        val again = SyncMerge.merge(m, snap(tombs = listOf(Tomb("acc1", "accounts", 10))))
        assertTrue(again.records("accounts").containsKey("acc1"))
    }

    @Test fun bothPeopleSurviveAMerge() {
        val m = SyncMerge.merge(
            snap(people = listOf(rec("p1", 1, "name" to "Asha"))),
            snap(people = listOf(rec("p2", 2, "name" to "Ravi"))),
        )
        assertEquals(setOf("p1", "p2"), m.records("people").keys)
    }

    @Test fun renamingAPersonUsesTheLatestName() {
        val m = SyncMerge.merge(
            snap(people = listOf(rec("p1", 5, "name" to "Asha"))),
            snap(people = listOf(rec("p1", 9, "name" to "Asha S"))),
        )
        assertEquals("Asha S", m.records("people").getValue("p1").getString("name"))
    }

    @Test fun aRemovedPersonStaysRemoved() {
        val m = SyncMerge.merge(
            snap(people = listOf(rec("ghost", 1))),
            snap(tombs = listOf(Tomb("ghost", "people", 5))),
        )
        assertFalse(m.records("people").containsKey("ghost"))
    }

    @Test fun oldSyncFilesWithoutPeopleStillLoad() {
        val old = """{"app":"Kharcha","format":1,"txns":[],"tombstones":[]}"""
        assertTrue(SyncMerge.parse(old).records("people").isEmpty())
    }

    @Test fun jsonRoundTrip() {
        val x = snap(txns = listOf(rec("a", 5, "amount" to 10.5, "merchant" to "Swiggy")), tombs = listOf(Tomb("b", "txns", 3)))
        val parsed = SyncMerge.parse(SyncMerge.toJson(SyncMerge.merge(x, Snapshot.EMPTY)))
        assertEquals("Swiggy", parsed.records("txns").getValue("a").getString("merchant"))
        assertEquals(3L, parsed.tombstones.getValue("b").deletedAt)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsForeignFile() { SyncMerge.parse("""{"app":"Other"}""") }
}
