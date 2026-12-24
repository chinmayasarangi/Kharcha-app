package com.kharcha.app.sync

import com.kharcha.app.data.AppDatabase
import org.json.JSONObject
import java.security.MessageDigest

data class RemoteFile(val id: String, val name: String, val version: String)

/** Where the sync files live (a shared folder, Google Drive's hidden app folder, or a fake in tests). */
interface RemoteStore {
    suspend fun list(): List<RemoteFile>
    suspend fun download(id: String): String
    /** Creates the file when [existingId] is null, otherwise replaces its content. */
    suspend fun upload(existingId: String?, name: String, content: String)
}

/** Small bits of per-device sync bookkeeping. */
interface SyncMeta {
    var lastUploadedHash: String
    fun seenVersion(fileName: String): String?
    fun setSeenVersion(fileName: String, version: String)
    /** The household's phones, as last seen (JSON array of device records). */
    var devicesJson: String
    /** When this phone last asked to join (0 = hasn't asked yet). */
    var joinRequestedAt: Long
}

data class SyncReport(
    val filesRead: Int,
    val uploaded: Boolean,
    val status: JoinStatus = JoinStatus.MEMBER,
    val requests: List<JoinRequest> = emptyList(),
    val devices: List<Device> = emptyList(),
)

/**
 * Every phone writes only its own file (kharcha-sync-<deviceId>.json) holding the full merged state, and merges
 * the other phones' files into its database. One writer per file means two phones can never overwrite each
 * other's upload, even when they sync at the same moment.
 *
 * With [me] set (shared-folder mode) only approved phones take part; see [Membership]. Without it (one Google
 * account's private app folder, which nobody else can reach) every phone's file is merged.
 */
class SyncEngine(
    private val db: AppDatabase,
    private val remote: RemoteStore,
    private val deviceId: String,
    private val meta: SyncMeta,
    private val me: Identity? = null,
    private val held: HeldBack,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun run(): SyncReport {
        val files = remote.list()
        val ownName = fileName(deviceId)
        val own = files.firstOrNull { it.name == ownName }

        // Other phones' files that changed since this phone last merged them.
        val changed = ArrayList<Triple<String, RemoteFile, Snapshot>>()   // (deviceId, file, content)
        var unreadable = false
        for (f in files) {
            val id = Membership.deviceIdOf(f.name, PREFIX) ?: continue
            if (f.name == ownName) continue
            // Unchanged since last time: its content is already merged into this phone's database.
            if (meta.seenVersion(f.name) == f.version) continue
            // A file another phone is still writing can be unreadable for a moment: skip it now, read it next time.
            val parsed = try { SyncMerge.parse(remote.download(f.id)) } catch (e: org.json.JSONException) { unreadable = true; continue }
            catch (e: IllegalArgumentException) { unreadable = true; continue }
            changed += Triple(id, f, parsed)
        }

        var devices = Membership.tableFromJson(meta.devicesJson)
        if (me == null || devices.isEmpty()) {
            // Nothing known yet (a phone that is asking to join): learn the list from whatever is in the folder.
            changed.forEach { devices = Membership.merge(devices, it.third.records(Membership.TABLE)) }
        } else {
            // Only members change the list: a file from a phone that isn't one can't approve itself.
            var grew = true
            val pending = changed.toMutableList()
            while (grew) {
                val fromMembers = pending.filter { Membership.isMember(devices, it.first) }
                pending.removeAll(fromMembers)
                fromMembers.forEach { devices = Membership.merge(devices, it.third.records(Membership.TABLE)) }
                grew = fromMembers.isNotEmpty()
            }
        }

        var requests = emptyList<JoinRequest>()
        if (me != null) {
            // The first phone in an empty folder starts the household. So does a folder written only by an older
            // app version that had no approvals, so phones already syncing there stay connected. Never when another
            // phone's file couldn't be read this time: it may hold the list that says this phone isn't approved.
            if (devices.isEmpty() && unreadable) return SyncReport(0, false, JoinStatus.WAITING)
            if (devices.isEmpty()) {
                // Phones already syncing here before approvals existed keep syncing together.
                val at = now()
                devices = (listOf(deviceId) + changed.map { it.first }).distinct().associateWith { id ->
                    if (id == deviceId) Membership.record(id, me.name, me.model, Membership.MEMBER, 0, at)
                    else Membership.record(id, "", "", Membership.MEMBER, 0, at)
                }
            }
            val status = Membership.statusOf(devices, deviceId, meta.joinRequestedAt)
            if (status != JoinStatus.MEMBER) {
                meta.devicesJson = Membership.tableToJson(devices)
                if (status == JoinStatus.WAITING) askToJoin(files)
                // Nothing is merged or uploaded, and no file is marked as read, so everything is merged once approved.
                return SyncReport(0, false, status, emptyList(), devices.values.map(Membership::toDevice))
            }
            // Keep this phone's name on the list current.
            devices[deviceId]?.let { rec ->
                if (rec.optString("name") != me.name || rec.optString("model") != me.model) {
                    devices = devices + (deviceId to JSONObject(rec.toString()).put("name", me.name).put("model", me.model).put("updatedAt", now()))
                }
            }
            requests = Membership.open(readRequests(files), devices)
        }

        // Only members' files are merged. The rest stay unread, so they are picked up if the phone is approved later.
        val used = if (me == null) changed else changed.filter { Membership.isMember(devices, it.first) }

        val local = SyncStore.export(db, held)
        var merged = Snapshot(local.tables + (Membership.TABLE to devices), local.tombstones)
        used.forEach { merged = SyncMerge.merge(merged, it.third) }
        SyncStore.apply(db, merged, held)
        meta.devicesJson = Membership.tableToJson(merged.records(Membership.TABLE))

        val json = SyncMerge.toJson(merged)
        val hash = sha256(json)
        val upload = own == null || hash != meta.lastUploadedHash
        if (upload) {
            remote.upload(own?.id, ownName, json)
            meta.lastUploadedHash = hash
        }
        used.forEach { meta.setSeenVersion(it.second.name, it.second.version) }
        return SyncReport(used.size, upload, JoinStatus.MEMBER, requests, merged.records(Membership.TABLE).values.map(Membership::toDevice))
    }

    private suspend fun askToJoin(files: List<RemoteFile>) {
        val name = Membership.joinFileName(deviceId)
        val existing = files.firstOrNull { it.name == name }
        if (existing != null && meta.joinRequestedAt > 0) return
        val at = now()
        remote.upload(existing?.id, name, Membership.requestJson(deviceId, me!!, at))
        meta.joinRequestedAt = at
    }

    private suspend fun readRequests(files: List<RemoteFile>): List<JoinRequest> = files.mapNotNull { f ->
        val id = Membership.deviceIdOf(f.name, Membership.JOIN_PREFIX) ?: return@mapNotNull null
        if (id == deviceId) return@mapNotNull null
        runCatching { Membership.parseRequest(remote.download(f.id)) }.getOrNull()?.takeIf { it.deviceId == id }
    }

    companion object {
        const val PREFIX = "kharcha-sync-"
        fun fileName(deviceId: String) = "$PREFIX$deviceId.json"

        fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
