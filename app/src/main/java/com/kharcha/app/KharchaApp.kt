package com.kharcha.app

import android.app.Application
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.Prefs
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Seed
import com.kharcha.app.sync.SyncManager
import com.kharcha.app.sync.SyncState
import com.kharcha.app.util.Fmt
import com.kharcha.app.work.BillWorker
import com.kharcha.app.work.BudgetAlerts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import com.kharcha.app.work.Notifier
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class KharchaApp : Application() {
    lateinit var db: AppDatabase
        private set
    lateinit var repo: Repository
        private set
    lateinit var prefs: Prefs
    lateinit var bankBalances: com.kharcha.app.data.BankBalances
        private set
    lateinit var syncState: SyncState
        private set
    lateinit var alertPrefs: com.kharcha.app.alerts.AlertPrefs
        private set
    lateinit var moneyPrefs: com.kharcha.app.money.MoneyPrefs
        private set
    /** How this phone's data is stored: encrypted, unless the phone can't keep a key. */
    lateinit var storage: com.kharcha.app.security.EncryptedDb
        private set
    /** Background work started by the app itself. A failure is logged instead of crashing the app. */
    val appScope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> com.kharcha.app.util.SafeLog.w("Background task failed", e) }
    )

    /** App lock: whether the user has unlocked since this process started, and when the app last left the screen. */
    var unlocked = false
    var leftAt = 0L

    /** The app is open in front of the user. Work nobody is waiting for is put off and grouped while it isn't. */
    @Volatile var onScreen = false
        private set
    /** This phone's own data is tagged, so the partner never sees blank owners. Nothing syncs by itself before that. */
    @Volatile private var readyToSync = false
    private var openSyncAt = 0L

    /** Picks up the other phone's changes when the app is opened, at most every two minutes. */
    fun opened() { onScreen = true; syncOnOpen() }
    fun closed() { onScreen = false }

    @Synchronized
    private fun syncOnOpen() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!onScreen || !readyToSync || (openSyncAt > 0 && now - openSyncAt < 120_000)) return
        openSyncAt = now
        // First what came by SMS while the app couldn't run, so it is synced too.
        appScope.launch { runCatching { com.kharcha.app.sms.SmsProcessor.catchUp(this@KharchaApp) }.onFailure { com.kharcha.app.util.SafeLog.w("Missed SMS not read", it) } }
        SyncManager.syncNowInBackground(this)
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        Fmt.currency = prefs.current.currency
        syncState = SyncState(this)
        alertPrefs = com.kharcha.app.alerts.AlertPrefs(this)
        storage = com.kharcha.app.security.EncryptedDb.prepare(this, AppDatabase.NAME)
        if (storage.lost) prefs.dataLost = true
        db = AppDatabase.build(this, storage.factory)
        bankBalances = com.kharcha.app.data.BankBalances(this, storage.sealer).also { it.sealAll() }
        moneyPrefs = com.kharcha.app.money.MoneyPrefs(this, storage.sealer)
        repo = Repository(db, myPersonId = { prefs.personId }, notes = com.kharcha.app.data.SavedDuplicateNotes(this)) { SyncManager.requestSoon(this) }
        Notifier.createChannels(this)
        // The daily and six-hourly jobs outlive the app's process; only an update can change them.
        val app = getSharedPreferences("app", MODE_PRIVATE)
        val version = packageManager.getPackageInfo(packageName, 0).let { androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(it) }
        val updated = app.getLong("jobsFrom", 0) != version
        appScope.launch {
            Seed.seedIfEmpty(db)
            repo.ensureSelf()
            // Phones that already had data get the same bank/pot layout once (a fresh install is seeded that way).
            val done = getSharedPreferences("migrations", MODE_PRIVATE)
            if (!done.getBoolean("pots_v1", false)) { repo.groupByBank(); done.edit().putBoolean("pots_v1", true).apply() }
            if (!done.getBoolean("sms_link_v2", false)) { repo.relinkSms(); done.edit().putBoolean("sms_link_v2", true).apply() }
            if (!done.getBoolean("upi_name_v1", false)) { repo.rereadUpi(prefs.freshStart); done.edit().putBoolean("upi_name_v1", true).apply() }
            if (!done.getBoolean("own_transfer_v1", false)) { repo.joinOwnTransfers(); done.edit().putBoolean("own_transfer_v1", true).apply() }
            // Turned on before this version, which finds accounts by itself.
            if (updated && prefs.current.smsTracking) runCatching { com.kharcha.app.sms.AccountFinder.run(this@KharchaApp, tell = false) }
            BillWorker.runChecks(this@KharchaApp, remind = false)
            // Auto-add just became the default: add what was left waiting for review under the old behaviour.
            if (prefs.autoAddJustEnabled) repo.addAllWaiting()
            if (syncState.ui.value.enabled) SyncManager.schedulePeriodic(this@KharchaApp, renew = updated)
            if (updated) app.edit().putLong("jobsFrom", version).apply()
        }.invokeOnCompletion {
            // Android also starts the app unseen, for an SMS or a job. Then the periodic sync is enough.
            readyToSync = true
            syncOnOpen()
        }
        // Wherever SMS tracking is turned on, the user's accounts and cards are added from their SMS.
        appScope.launch {
            prefs.settings.map { it.smsTracking }.distinctUntilChanged().drop(1)
                .collect { on -> if (on) runCatching { com.kharcha.app.sms.AccountFinder.run(this@KharchaApp, tell = true) }.onFailure { com.kharcha.app.util.SafeLog.w("Accounts not added", it) } }
        }
        BillWorker.schedule(this, renew = updated)
        // Budget alerts follow every change to this cycle's transactions: SMS, hand-entered or synced from the partner.
        appScope.launch {
            prefs.settings.map { it.monthStartDay }.distinctUntilChanged()
                .flatMapLatest { day -> repo.txnsIn(com.kharcha.app.util.Period.current(day)) }
                // The database reports every write to the table, also ones that change nothing here.
                .distinctUntilChanged()
                .debounce(2_000)
                .collect {
                    runCatching { BudgetAlerts.check(this@KharchaApp) }
                    runCatching { com.kharcha.app.work.MoneyAlerts.check(this@KharchaApp) }.onFailure { com.kharcha.app.util.SafeLog.w("Money check failed", it) }
                }
        }
    }
}
