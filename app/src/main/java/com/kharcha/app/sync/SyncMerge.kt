package com.kharcha.app.sync

import org.json.JSONArray
import org.json.JSONObject

/** A deletion: record [uid] in [table] was deleted at [deletedAt]. */
data class Tomb(val uid: String, val table: String, val deletedAt: Long)

/**
 * Full sync state: every live record (as JSON, keyed by uid, references expressed as uids) plus tombstones.
 * The same shape is stored in Google Drive and exported from the local database.
 */
data class Snapshot(
    val tables: Map<String, Map<String, JSONObject>>,
    val tombstones: Map<String, Tomb>,
) {
    fun records(table: String): Map<String, JSONObject> = tables[table] ?: emptyMap()

    companion object {
        val EMPTY = Snapshot(emptyMap(), emptyMap())
    }
}

internal fun JSONObject.str(key: String): String? = if (!has(key) || isNull(key)) null else getString(key)
internal fun JSONObject.lng(key: String): Long? = if (!has(key) || isNull(key)) null else getLong(key)

/**
 * Last-writer-wins merge per record. Deterministic and order-independent, so every phone ends up with
 * exactly the same data no matter who syncs first.
 */
object SyncMerge {
    const val FORMAT = 1
    val TABLES = listOf("categories", "accounts", "bills", "txns", "rules", "aliases", "loans", "people", Membership.TABLE)

    fun updatedAt(o: JSONObject): Long = o.optLong("updatedAt", 0L)

    /** Picks the winning version of one record. Ties are broken by content so every device picks the same one. */
    private fun newer(a: JSONObject, b: JSONObject): JSONObject {
        val ua = updatedAt(a)
        val ub = updatedAt(b)
        return when {
            ua > ub -> a
            ub > ua -> b
            else -> if (a.toString() >= b.toString()) a else b
        }
    }

    fun merge(a: Snapshot, b: Snapshot): Snapshot {
        val tombs = HashMap<String, Tomb>(a.tombstones)
        b.tombstones.values.forEach { t ->
            val cur = tombs[t.uid]
            if (cur == null || t.deletedAt > cur.deletedAt) tombs[t.uid] = t
        }

        val everything = TABLES.associateWith { table ->
            val out = HashMap<String, JSONObject>(a.records(table))
            b.records(table).forEach { (uid, rec) ->
                val cur = out[uid]
                out[uid] = if (cur == null) rec else newer(cur, rec)
            }
            out
        }

        // A record survives a deletion only if it was edited after the deletion.
        val live = everything.mapValues { (_, recs) ->
            recs.filter { (uid, rec) -> tombs[uid]?.let { it.deletedAt >= updatedAt(rec) } != true }.toMutableMap()
        }

        // One phone deleted an account while the other recorded transactions on it: keep the account, so nothing is orphaned.
        val referenced = HashSet<String>()
        (live["txns"].orEmpty().values + live["bills"].orEmpty().values).forEach { r ->
            r.str("accountUid")?.let(referenced::add)
            r.str("toAccountUid")?.let(referenced::add)
        }
        val accounts = live.getValue("accounts")
        referenced.filter { it !in accounts }.forEach { uid ->
            everything.getValue("accounts")[uid]?.let { rec ->
                val revived = JSONObject(rec.toString())
                revived.put("updatedAt", maxOf(updatedAt(rec), (tombs[uid]?.deletedAt ?: 0L) + 1))
                accounts[uid] = revived
            }
        }
        return Snapshot(live, tombs)
    }

    /** Canonical text form (records sorted by uid), so two equal snapshots serialize identically. */
    fun toJson(s: Snapshot): String {
        val root = JSONObject()
        root.put("app", "Kharcha").put("format", FORMAT)
        TABLES.forEach { table ->
            val arr = JSONArray()
            s.records(table).toSortedMap().values.forEach { arr.put(it) }
            root.put(table, arr)
        }
        val tombs = JSONArray()
        s.tombstones.toSortedMap().values.forEach {
            tombs.put(JSONObject().put("uid", it.uid).put("table", it.table).put("deletedAt", it.deletedAt))
        }
        root.put("tombstones", tombs)
        return root.toString()
    }

    fun parse(text: String): Snapshot {
        val root = JSONObject(text)
        require(root.optString("app") == "Kharcha") { "Sync file is not from Kharcha" }
        require(root.optInt("format", 1) <= FORMAT) { "Sync file is from a newer app version. Update the app." }
        val tables = TABLES.associateWith { table ->
            val arr = root.optJSONArray(table) ?: JSONArray()
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { it.optString("uid").isNotEmpty() }
                .associateBy { it.getString("uid") }
        }
        val tarr = root.optJSONArray("tombstones") ?: JSONArray()
        val tombs = (0 until tarr.length()).map { tarr.getJSONObject(it) }
            .map { Tomb(it.getString("uid"), it.optString("table"), it.getLong("deletedAt")) }
            .associateBy { it.uid }
        return Snapshot(tables, tombs)
    }
}
