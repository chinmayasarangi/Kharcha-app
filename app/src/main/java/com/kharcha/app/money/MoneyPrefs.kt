package com.kharcha.app.money

import android.content.Context
import com.kharcha.app.security.Sealer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class MoneyState(
    /** Accounts (uid) counted in "safe to spend"; null until the user chooses. */
    val counted: Set<String>? = null,
    val regulars: Map<String, RegularNote> = emptyMap(),
    /** Findings the user has looked at. */
    val dismissed: Set<String> = emptySet(),
    /** What a notification was already shown for. */
    val notified: Set<String> = emptySet(),
    /** How the user divides their salary: account uid -> amount. */
    val plan: Map<String, Double> = emptyMap(),
    /** The salary (uid) whose division the user is done with. */
    val splitDone: String = "",
    /** Payments before this moment never cause a notification. 0 until the first check. */
    val alertsFrom: Long = 0,
    /** Account and card numbers from SMS that were already added once (bank, kind, last 4 digits). */
    val accountsSeen: Set<String> = emptySet(),
    /** Which pots pay for which spending; null until the user saves it. See [Cover]. */
    val cover: CoverPlan? = null,
    /** What each transfer recorded for card bills (uid) was for: category uid -> amount. */
    val coverFor: Map<String, Map<String, Double>> = emptyMap(),
    /** Bank alerts of transfers the user said aren't for card bills. */
    val coverNot: Set<String> = emptySet(),
    val coverSkips: List<CoverSkip> = emptyList(),
) {
    fun json(): JSONObject = JSONObject()
        .put("counted", counted?.let { JSONArray(it.toList()) } ?: JSONObject.NULL)
        .put("regulars", JSONObject().apply { regulars.forEach { (k, n) -> put(k, JSONObject().put("choice", n.choice.name).put("day", n.day)) } })
        .put("dismissed", JSONArray(dismissed.toList())).put("notified", JSONArray(notified.toList()))
        .put("plan", JSONObject().apply { plan.forEach { (k, v) -> put(k, v) } }).put("splitDone", splitDone).put("alertsFrom", alertsFrom)
        .put("accountsSeen", JSONArray(accountsSeen.toList()))
        .put("cover", cover?.let { JSONObject().put("payer", it.payer).put("links", JSONObject(it.links)).put("chosen", JSONArray(it.chosen.toList())).put("from", it.from) } ?: JSONObject.NULL)
        .put("coverFor", JSONObject().apply { coverFor.forEach { (k, v) -> put(k, JSONObject(v)) } }).put("coverNot", JSONArray(coverNot.toList()))
        .put("coverSkips", JSONArray().apply { coverSkips.forEach { s -> put(JSONObject().put("id", s.id).put("at", s.at).put("pots", JSONObject().apply { s.pots.forEach { (k, v) -> put(k, JSONObject(v)) } })) } })

    companion object {
        private fun JSONArray?.set(): Set<String> = this?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()

        private fun JSONObject?.amounts(): Map<String, Map<String, Double>> =
            this?.let { m -> m.keys().asSequence().associateWith { k -> m.getJSONObject(k).let { v -> v.keys().asSequence().associateWith { v.getDouble(it) } } } } ?: emptyMap()

        fun read(o: JSONObject) = MoneyState(
            counted = if (o.isNull("counted")) null else o.optJSONArray("counted").set(),
            regulars = o.optJSONObject("regulars")?.let { r -> r.keys().asSequence().associateWith { k -> r.getJSONObject(k).let { RegularNote(RegularChoice.valueOf(it.getString("choice")), it.getLong("day")) } } } ?: emptyMap(),
            dismissed = o.optJSONArray("dismissed").set(), notified = o.optJSONArray("notified").set(),
            plan = o.optJSONObject("plan")?.let { p -> p.keys().asSequence().associateWith { p.getDouble(it) } } ?: emptyMap(),
            splitDone = o.optString("splitDone"), alertsFrom = o.optLong("alertsFrom"),
            accountsSeen = o.optJSONArray("accountsSeen").set(),
            cover = o.optJSONObject("cover")?.let { c ->
                CoverPlan(c.getString("payer"), c.getJSONObject("links").let { l -> l.keys().asSequence().associateWith { l.getString(it) } }, c.optJSONArray("chosen").set(), c.optLong("from"))
            },
            coverFor = o.optJSONObject("coverFor").amounts(),
            coverNot = o.optJSONArray("coverNot").set(),
            coverSkips = o.optJSONArray("coverSkips")?.let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { CoverSkip(it.getString("id"), it.getLong("at"), it.optJSONObject("pots").amounts()) } } } ?: emptyList(),
        )
    }
}

/** The user's choices for the money features. They stay on this phone, encrypted, and are part of a backup. */
class MoneyPrefs(context: Context, private val sealer: Sealer) {
    private val sp = context.getSharedPreferences("money", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(runCatching { sp.getString("state", null)?.let(sealer::open)?.let { MoneyState.read(JSONObject(it)) } }.getOrNull() ?: MoneyState())
    val state: StateFlow<MoneyState> = _state.asStateFlow()

    @Synchronized
    fun update(f: (MoneyState) -> MoneyState) {
        val s = f(_state.value).let { it.copy(dismissed = it.dismissed.last(KEEP), notified = it.notified.last(KEEP)) }
        if (s == _state.value) return
        sp.edit().putString("state", sealer.seal(s.json().toString())).apply()
        _state.value = s
    }

    fun note(key: String, choice: RegularChoice?, day: Long) = update { it.copy(regulars = if (choice == null) it.regulars - key else it.regulars + (key to RegularNote(choice, day))) }
    fun dismiss(id: String) = update { it.copy(dismissed = it.dismissed + id) }

    private fun Set<String>.last(n: Int) = if (size <= n) this else toList().takeLast(n).toSet()
    private companion object { const val KEEP = 1_000 }
}
