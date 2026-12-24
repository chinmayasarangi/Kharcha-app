package com.kharcha.app.data

import android.content.Context
import com.kharcha.app.sms.MerchantDirectory
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a new install starts with. The user's own version is `private/assets/my-defaults.json`, a file that is never committed:
 * budgets, accounts, the monthly plan and neighbourhood shops say a lot about a person. Without it the app uses [Seed.sample].
 */
class Defaults(
    val categories: List<Seed.SeedCat>, val accounts: List<Seed.SeedAccount>, val plan: List<Planned>, val vendors: List<MerchantDirectory.Vendor>,
) {
    /** A monthly bill, or with [to] a transfer from the salary account into that account. */
    class Planned(val name: String, val amount: Double, val category: String = "", val sub: String = "", val from: String = "", val to: String = "")

    companion object {
        private const val FILE = "my-defaults.json"

        fun load(context: Context): Defaults =
            if (FILE in context.assets.list("").orEmpty()) parse(context.assets.open(FILE).use { it.readBytes().decodeToString() }) else Seed.sample

        fun parse(json: String): Defaults {
            val root = JSONObject(json)
            fun <T> list(key: String, f: (JSONObject) -> T): List<T> = (root.optJSONArray(key) ?: JSONArray()).let { a -> (0 until a.length()).map { f(a.getJSONObject(it)) } }
            fun JSONArray.strings() = (0 until length()).map { getString(it) }
            fun JSONObject.color() = getString("color").toLong(16)
            return Defaults(
                list("categories") {
                    Seed.SeedCat(
                        it.getString("name"), CategoryGroup.valueOf(it.getString("group")), it.optDouble("budget", 0.0), it.getString("icon"), it.color(),
                        it.getJSONArray("subs").strings(), if (it.optBoolean("income")) TxnType.INCOME else TxnType.EXPENSE,
                    )
                },
                list("accounts") { Seed.SeedAccount(it.getString("name"), AccountType.valueOf(it.getString("type")), it.color()) },
                list("plan") { Planned(it.getString("name"), it.getDouble("amount"), it.optString("category"), it.optString("sub"), it.optString("from"), it.optString("to")) },
                list("vendors") {
                    MerchantDirectory.Vendor(it.getString("name"), it.getString("category"), if (it.isNull("sub")) null else it.getString("sub"), *it.getJSONArray("keys").strings().toTypedArray())
                },
            )
        }
    }
}
