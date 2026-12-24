package com.kharcha.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Settings(
    val appLock: Boolean = false,
    val smsTracking: Boolean = false,
    /** Detected SMS go straight into transactions; the user corrects any that are wrong. */
    val autoAddSms: Boolean = true,
    /** 0 = follow system, 1 = light, 2 = dark */
    val theme: Int = 0,
    /** Day of month the budget cycle starts (e.g. salary day). */
    val monthStartDay: Int = 1,
    val billReminders: Boolean = true,
    /** Notify when a category reaches 80% and 100% of its monthly budget. */
    val budgetAlerts: Boolean = true,
    /** Notify about unusual payments, accounts about to run short, price rises, renewals and an arrived salary. */
    val moneyAlerts: Boolean = true,
    val currency: String = "₹",
    /** Whose transactions the screens show: "" = everyone together, otherwise a [Person.uid]. */
    val scope: String = "",
)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("kharcha_prefs", Context.MODE_PRIVATE)
    /**
     * True on the first start after auto-add became the default: installs from before then had it off, so it is
     * switched on once (the user can still turn it off) and what was waiting for review gets added.
     */
    val autoAddJustEnabled: Boolean = !sp.contains(AUTO_ADD_DEFAULT_KEY).also {
        if (!it) sp.edit().putBoolean("autoAddSms", true).putBoolean(AUTO_ADD_DEFAULT_KEY, true).apply()
    }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()
    val current: Settings get() = _settings.value

    private fun load() = Settings(
        appLock = sp.getBoolean("appLock", false),
        smsTracking = sp.getBoolean("smsTracking", false),
        autoAddSms = sp.getBoolean("autoAddSms", true),
        theme = sp.getInt("theme", 0),
        monthStartDay = sp.getInt("monthStartDay", 1),
        billReminders = sp.getBoolean("billReminders", true),
        budgetAlerts = sp.getBoolean("budgetAlerts", true),
        moneyAlerts = sp.getBoolean("moneyAlerts", true),
        currency = sp.getString("currency", "₹") ?: "₹",
        scope = sp.getString("scope", "") ?: "",
    )

    /** Identifies this phone's owner in the household. Created once, then stable. */
    var personId: String = sp.getString("personId", null) ?: java.util.UUID.randomUUID().toString().replace("-", "")
        .also { sp.edit().putString("personId", it).apply() }
        private set

    /** The encrypted data could not be unlocked, and the user has not been told yet. */
    var dataLost: Boolean
        get() = sp.getBoolean("dataLost", false)
        set(v) { sp.edit().putBoolean("dataLost", v).apply() }

    /** When the user last chose Start fresh (0 = never). Messages from before it are never read again. */
    var freshStart: Long
        get() = sp.getLong("freshStart", 0)
        set(v) { sp.edit().putLong("freshStart", v).apply() }

    /** Use [uid] as this phone's owner from now on (e.g. after moving to a new phone). */
    fun adoptPerson(uid: String) {
        personId = uid
        sp.edit().putString("personId", uid).apply()
    }

    fun update(block: (Settings) -> Settings) {
        val s = block(_settings.value)
        sp.edit()
            .putBoolean("appLock", s.appLock)
            .putBoolean("smsTracking", s.smsTracking)
            .putBoolean("autoAddSms", s.autoAddSms)
            .putInt("theme", s.theme)
            .putInt("monthStartDay", s.monthStartDay.coerceIn(1, 28))
            .putBoolean("billReminders", s.billReminders)
            .putBoolean("budgetAlerts", s.budgetAlerts)
            .putBoolean("moneyAlerts", s.moneyAlerts)
            .putString("currency", s.currency)
            .putString("scope", s.scope)
            .apply()
        _settings.value = s.copy(monthStartDay = s.monthStartDay.coerceIn(1, 28))
    }

    private companion object {
        const val AUTO_ADD_DEFAULT_KEY = "autoAddDefaultOn"
    }
}
