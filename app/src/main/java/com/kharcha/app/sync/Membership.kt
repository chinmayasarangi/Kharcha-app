package com.kharcha.app.sync

import org.json.JSONArray
import org.json.JSONObject

/** Who this phone is, as shown to the other phones in a join request. */
data class Identity(val name: String, val model: String, val personUid: String)

/** A phone asking to join the household through the shared folder. */
data class JoinRequest(val deviceId: String, val name: String, val model: String, val personUid: String, val requestedAt: Long) {
    fun label() = name.ifBlank { model.ifBlank { "A phone" } }
}

/** A phone the household knows about. [status] is one of the Membership constants. */
data class Device(
    val deviceId: String, val name: String, val model: String, val status: String,
    val requestedAt: Long, val updatedAt: Long,
) {
    fun label() = name.ifBlank { model.ifBlank { "A phone" } }
}

enum class JoinStatus { MEMBER, WAITING, DECLINED, REMOVED }

/**
 * Shared-folder membership. The household's list of phones travels inside every member's sync file as the
 * "devices" table (last-writer-wins per phone, like any other record). A phone not on that list as a member
 * only leaves a small join request in the folder: it neither reads the household's data nor uploads its own
 * until a member approves it, and members ignore sync files from phones that are not members.
 *
 * This is a consent step between people who already share the folder. Who can open the folder at all is
 * still decided by the folder's own sharing (e.g. Google Drive's share settings).
 */
object Membership {
    const val TABLE = "devices"
    const val MEMBER = "member"
    const val DECLINED = "declined"
    const val REMOVED = "removed"
    const val JOIN_PREFIX = "kharcha-join-"
    /** Stored as the request time when the user taps "Ask again": the next sync sends a fresh request. */
    const val ASK_AGAIN = -1L

    fun joinFileName(deviceId: String) = "$JOIN_PREFIX$deviceId.json"

    fun deviceIdOf(fileName: String, prefix: String): String? =
        if (fileName.startsWith(prefix) && fileName.endsWith(".json")) fileName.removePrefix(prefix).removeSuffix(".json") else null

    fun record(deviceId: String, name: String, model: String, status: String, requestedAt: Long, now: Long): JSONObject =
        JSONObject().put("uid", deviceId).put("name", name).put("model", model).put("status", status)
            .put("requestedAt", requestedAt).put("updatedAt", now)

    fun toDevice(o: JSONObject) = Device(
        o.optString("uid"), o.optString("name"), o.optString("model"), o.optString("status"),
        o.optLong("requestedAt"), o.optLong("updatedAt"),
    )

    /** Last-writer-wins merge of two device tables. */
    fun merge(a: Map<String, JSONObject>, b: Map<String, JSONObject>): Map<String, JSONObject> {
        val out = HashMap(a)
        b.forEach { (uid, rec) ->
            val cur = out[uid]
            out[uid] = when {
                cur == null -> rec
                SyncMerge.updatedAt(rec) > SyncMerge.updatedAt(cur) -> rec
                SyncMerge.updatedAt(rec) < SyncMerge.updatedAt(cur) -> cur
                else -> if (rec.toString() >= cur.toString()) rec else cur
            }
        }
        return out
    }

    fun isMember(devices: Map<String, JSONObject>, deviceId: String) = devices[deviceId]?.optString("status") == MEMBER

    /**
     * Requests still waiting for an answer: from phones not on the list, or turned down / removed before
     * this request was made (asking again after a "no" shows up again).
     */
    fun open(requests: List<JoinRequest>, devices: Map<String, JSONObject>): List<JoinRequest> = requests.filter { r ->
        val d = devices[r.deviceId] ?: return@filter true
        d.optString("status") != MEMBER && d.optLong("requestedAt") < r.requestedAt
    }.sortedBy { it.requestedAt }

    /** How this phone stands, given the household's list and the time of its own latest request. */
    fun statusOf(devices: Map<String, JSONObject>, deviceId: String, myRequestAt: Long): JoinStatus {
        val d = devices[deviceId] ?: return JoinStatus.WAITING
        if (myRequestAt == ASK_AGAIN && d.optString("status") != MEMBER) return JoinStatus.WAITING
        return when (d.optString("status")) {
            MEMBER -> JoinStatus.MEMBER
            // An answer to an older request doesn't count once this phone has asked again.
            DECLINED -> if (d.optLong("requestedAt") >= myRequestAt) JoinStatus.DECLINED else JoinStatus.WAITING
            REMOVED -> if (d.optLong("requestedAt") >= myRequestAt) JoinStatus.REMOVED else JoinStatus.WAITING
            else -> JoinStatus.WAITING
        }
    }

    fun requestJson(deviceId: String, me: Identity, at: Long): String =
        JSONObject().put("app", "Kharcha").put("type", "join").put("deviceId", deviceId).put("name", me.name)
            .put("model", me.model).put("personUid", me.personUid).put("requestedAt", at).toString()

    fun parseRequest(text: String): JoinRequest? = runCatching {
        val o = JSONObject(text)
        if (o.optString("app") != "Kharcha" || o.optString("type") != "join") return null
        JoinRequest(o.getString("deviceId"), o.optString("name"), o.optString("model"), o.optString("personUid"), o.getLong("requestedAt"))
    }.getOrNull()

    fun tableToJson(t: Map<String, JSONObject>): String = JSONArray().apply { t.toSortedMap().values.forEach { put(it) } }.toString()

    fun tableFromJson(s: String): Map<String, JSONObject> = runCatching {
        val a = JSONArray(s.ifBlank { "[]" })
        (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("uid").isNotEmpty() }.associateBy { it.getString("uid") }
    }.getOrDefault(emptyMap())

    fun requestsToJson(r: List<JoinRequest>): String = JSONArray().apply {
        r.forEach { put(JSONObject().put("deviceId", it.deviceId).put("name", it.name).put("model", it.model)
            .put("personUid", it.personUid).put("requestedAt", it.requestedAt)) }
    }.toString()

    fun requestsFromJson(s: String): List<JoinRequest> = runCatching {
        val a = JSONArray(s.ifBlank { "[]" })
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            JoinRequest(it.getString("deviceId"), it.optString("name"), it.optString("model"), it.optString("personUid"), it.getLong("requestedAt"))
        }
    }.getOrDefault(emptyList())
}
