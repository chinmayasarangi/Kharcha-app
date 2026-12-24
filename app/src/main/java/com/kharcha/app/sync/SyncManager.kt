package com.kharcha.app.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.kharcha.app.KharchaApp
import com.kharcha.app.net.AuthExpiredException
import com.kharcha.app.work.Notifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

data class SyncUiState(
    val enabled: Boolean = false,
    val email: String? = null,
    val lastSyncAt: Long = 0,
    val error: String? = null,
    /** Sign-in has to be repeated on the Sync screen (access revoked or expired). */
    val needsSignIn: Boolean = false,
    val syncing: Boolean = false,
    /** Shared-folder mode: the picked folder (null = Google Drive app folder mode). */
    val folderUri: String? = null,
    val folderName: String? = null,
    /** Shared-folder mode: whether this phone is approved yet. */
    val joinStatus: JoinStatus = JoinStatus.MEMBER,
    /** Phones asking to join, waiting for this phone's answer. */
    val requests: List<JoinRequest> = emptyList(),
    /** The household's phones (members, and ones turned down or removed). */
    val devices: List<Device> = emptyList(),
)

/** Persists sync settings and per-device bookkeeping. */
class SyncState(context: Context) : SyncMeta {
    private val sp = context.getSharedPreferences("kharcha_sync", Context.MODE_PRIVATE)
    private val _ui = MutableStateFlow(load())
    val ui: StateFlow<SyncUiState> = _ui.asStateFlow()

    val deviceId: String = sp.getString("deviceId", null) ?: UUID.randomUUID().toString().replace("-", "").take(16).also {
        sp.edit().putString("deviceId", it).apply()
    }

    private fun load() = SyncUiState(
        enabled = sp.getBoolean("enabled", false),
        email = sp.getString("email", null),
        lastSyncAt = sp.getLong("lastSyncAt", 0),
        error = sp.getString("error", null),
        needsSignIn = sp.getBoolean("needsSignIn", false),
        folderUri = sp.getString("folderUri", null),
        folderName = sp.getString("folderName", null),
        joinStatus = runCatching { JoinStatus.valueOf(sp.getString("joinStatus", null) ?: "MEMBER") }.getOrDefault(JoinStatus.MEMBER),
        requests = Membership.requestsFromJson(sp.getString("requests", "") ?: ""),
        devices = Membership.tableFromJson(sp.getString("devices", "") ?: "").values.map(Membership::toDevice),
    )

    fun update(block: (SyncUiState) -> SyncUiState) {
        val s = block(_ui.value)
        sp.edit().putBoolean("enabled", s.enabled).putString("email", s.email).putLong("lastSyncAt", s.lastSyncAt)
            .putString("error", s.error).putBoolean("needsSignIn", s.needsSignIn)
            .putString("folderUri", s.folderUri).putString("folderName", s.folderName)
            .putString("joinStatus", s.joinStatus.name).putString("requests", Membership.requestsToJson(s.requests)).apply()
        _ui.value = s
    }

    fun disconnect() {
        // Forget everything about the old folder, its list of phones included: another folder is another household.
        // Picking the same folder again re-learns the list from its members' files.
        resetFolderState()
        update { SyncUiState() }
    }

    override var lastUploadedHash: String
        get() = sp.getString("lastUploadedHash", "") ?: ""
        set(v) { sp.edit().putString("lastUploadedHash", v).apply() }

    override fun seenVersion(fileName: String): String? = sp.getString("seen:$fileName", null)
    override fun setSeenVersion(fileName: String, version: String) { sp.edit().putString("seen:$fileName", version).apply() }

    override var devicesJson: String
        get() = sp.getString("devices", "") ?: ""
        set(v) { sp.edit().putString("devices", v).apply() }

    override var joinRequestedAt: Long
        get() = sp.getLong("joinRequestedAt", 0)
        set(v) { sp.edit().putLong("joinRequestedAt", v).apply() }

    /** Records an answer to a join request (or a removal) in the household list; the next sync shares it. */
    fun setDeviceStatus(deviceId: String, name: String, model: String, status: String, requestedAt: Long) {
        val rec = Membership.record(deviceId, name, model, status, requestedAt, System.currentTimeMillis())
        val devices = Membership.merge(Membership.tableFromJson(devicesJson), mapOf(deviceId to rec))
        devicesJson = Membership.tableToJson(devices)
        update { s -> s.copy(requests = s.requests.filter { it.deviceId != deviceId }, devices = devices.values.map(Membership::toDevice)) }
    }

    /** Clears what this phone knows about a folder's household. Called when the folder changes or sync stops. */
    fun resetFolderState() {
        val e = sp.edit().remove("lastUploadedHash").remove("devices").remove("joinRequestedAt").remove("requests")
        sp.all.keys.filter { it.startsWith("seen:") }.forEach { e.remove(it) }
        e.apply()
        _ui.value = _ui.value.copy(joinStatus = JoinStatus.MEMBER, requests = emptyList(), devices = emptyList())
    }

    /** True the first time a given request is seen, so each request notifies once. */
    fun firstTimeSeen(r: JoinRequest): Boolean {
        val key = "notified:${r.deviceId}:${r.requestedAt}"
        if (sp.getBoolean(key, false)) return false
        sp.edit().putBoolean(key, true).apply()
        return true
    }
}

object SyncManager {
    private val mutex = Mutex()

    /** Runs [block] while no sync is running. */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Runs one sync. Returns null on success, otherwise a user-readable problem. */
    suspend fun sync(app: KharchaApp): String? = mutex.withLock {
        val state = app.syncState
        if (!state.ui.value.enabled) return null
        state.update { it.copy(syncing = true) }
        try {
            state.ui.value.folderUri?.let { uri ->
                val before = state.ui.value.joinStatus
                val report = SyncEngine(app.db, FolderStore(app, android.net.Uri.parse(uri)), state.deviceId, state, identity(app), held = heldBack(app)).run()
                state.update {
                    it.copy(
                        lastSyncAt = if (report.status == JoinStatus.MEMBER) System.currentTimeMillis() else it.lastSyncAt,
                        error = null, needsSignIn = false, syncing = false,
                        joinStatus = report.status, requests = report.requests, devices = report.devices,
                    )
                }
                report.requests.filter(state::firstTimeSeen).forEach { Notifier.joinRequest(app, it.label()) }
                if (before != JoinStatus.MEMBER && report.status == JoinStatus.MEMBER && state.joinRequestedAt > 0) Notifier.joinApproved(app)
                return null
            }
            when (val auth = GoogleAuth.authorize(app, state.ui.value.email)) {
                is AuthOutcome.NeedsConsent -> {
                    state.update { it.copy(needsSignIn = true, error = "Google needs you to sign in again.", syncing = false) }
                    return "Google needs you to sign in again."
                }
                is AuthOutcome.Token -> {
                    SyncEngine(app.db, DriveClient(auth.accessToken), state.deviceId, state, held = heldBack(app)).run()
                    state.update {
                        it.copy(email = auth.email ?: it.email, lastSyncAt = System.currentTimeMillis(), error = null,
                            needsSignIn = false, syncing = false)
                    }
                    return null
                }
            }
        } catch (e: FolderAccessException) {
            state.update { it.copy(needsSignIn = true, error = e.message, syncing = false) }
            e.message
        } catch (e: AuthExpiredException) {
            state.update { it.copy(needsSignIn = true, error = "Google sign-in expired. Sign in again.", syncing = false) }
            "Google sign-in expired. Sign in again."
        } catch (e: IOException) {
            val msg = "Couldn't reach Google Drive (${e.message ?: "network error"})."
            state.update { it.copy(error = msg, syncing = false) }
            msg
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            state.update { it.copy(error = msg, syncing = false) }
            msg
        }
    }

    private fun heldBack(app: KharchaApp) = HeldBack(app.alertPrefs.ui.value.shareInSync, app.repo.notes.filledFromApps())

    suspend fun identity(app: KharchaApp): Identity {
        val me = app.prefs.personId
        val name = app.db.people().get(me)?.name.orEmpty()
        val model = listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL).filter { !it.isNullOrBlank() }
            .joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
        return Identity(name, model, me)
    }

    /** Approve or turn down a phone that asked to join, then share the answer. */
    suspend fun answer(app: KharchaApp, r: JoinRequest, approve: Boolean): String? {
        mutex.withLock {
            app.syncState.setDeviceStatus(r.deviceId, r.name, r.model, if (approve) Membership.MEMBER else Membership.DECLINED, r.requestedAt)
        }
        return sync(app)
    }

    /** Stop syncing with a phone (e.g. a lost one). Its past entries stay; it gets nothing new. */
    suspend fun removeDevice(app: KharchaApp, d: Device): String? {
        mutex.withLock {
            app.syncState.setDeviceStatus(d.deviceId, d.name, d.model, Membership.REMOVED, maxOf(d.requestedAt, System.currentTimeMillis()))
        }
        return sync(app)
    }

    /** After a "no": send a fresh request. */
    suspend fun askAgain(app: KharchaApp): String? {
        app.syncState.joinRequestedAt = Membership.ASK_AGAIN
        return sync(app)
    }

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    /** Background polling can wait for a charge; edits and app opens still sync straight away. */
    private val polite = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()

    /** A grouped background sync is queued and hasn't started, so it will carry any further changes too. */
    @Volatile internal var laterQueued = false

    /**
     * Sync soon after a local edit. Edits made within the delay collapse into a single sync. Payments recorded while the app is
     * closed (SMS, notifications) wait longer and go together: each sync wakes the network, and nobody is watching.
     */
    fun requestSoon(app: KharchaApp) {
        if (!app.syncState.ui.value.enabled) return
        if (!app.onScreen) return requestLater(app)
        val req = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).setInitialDelay(30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(app).enqueueUniqueWork("sync-soon", ExistingWorkPolicy.REPLACE, req)
    }

    @Synchronized
    private fun requestLater(app: KharchaApp) {
        if (laterQueued) return
        laterQueued = true
        val req = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).setInitialDelay(LATER_MINUTES, TimeUnit.MINUTES)
            .setInputData(workDataOf(LATER to true)).build()
        // Added after one that is running right now, which may have missed this change.
        WorkManager.getInstance(app).enqueueUniqueWork("sync-later", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    const val LATER_MINUTES = 15L
    internal const val LATER = "later"

    fun syncNowInBackground(app: KharchaApp) {
        if (!app.syncState.ui.value.enabled) return
        val req = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).build()
        val wm = WorkManager.getInstance(app)
        wm.enqueueUniqueWork("sync-now", ExistingWorkPolicy.REPLACE, req)
        // This one carries what the grouped sync was waiting to send.
        wm.cancelUniqueWork("sync-later")
        laterQueued = false
    }

    fun schedulePeriodic(app: KharchaApp, renew: Boolean = true) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS, 1, TimeUnit.HOURS).setConstraints(polite).build()
        WorkManager.getInstance(app).enqueueUniquePeriodicWork("sync-periodic", if (renew) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancelAll(app: KharchaApp) {
        val wm = WorkManager.getInstance(app)
        wm.cancelUniqueWork("sync-soon"); wm.cancelUniqueWork("sync-now"); wm.cancelUniqueWork("sync-periodic"); wm.cancelUniqueWork("sync-later")
        laterQueued = false
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        // Changes from here on need a sync of their own.
        if (inputData.getBoolean(SyncManager.LATER, false)) SyncManager.laterQueued = false
        SyncManager.sync(applicationContext as KharchaApp)
        return Result.success()
    }
}
