package com.kharcha.app.data

import org.json.JSONObject

/** One place that turns an [Account] into JSON and back, shared by device sync and backups so a new field is added once. */
object AccountJson {
    fun write(a: Account): JSONObject = JSONObject()
        .put("uid", a.uid).put("updatedAt", a.updatedAt).put("name", a.name).put("type", a.type.name)
        .put("openingBalance", a.openingBalance).put("last4", a.last4).put("color", a.color)
        .put("creditLimit", a.creditLimit).put("dueDay", a.dueDay).put("statementDay", a.statementDay)
        .put("cardGroup", a.cardGroup).put("parentUid", a.parentUid).put("routeCats", a.routeCats).put("debitCards", a.debitCards)
        .put("includeInTotal", a.includeInTotal).put("archived", a.archived).put("sortOrder", a.sortOrder)

    fun read(j: JSONObject, id: Long, uid: String, updatedAt: Long) = Account(
        id = id, uid = uid, updatedAt = updatedAt, name = j.getString("name"),
        type = AccountType.valueOf(j.getString("type")), openingBalance = j.optDouble("openingBalance", 0.0),
        last4 = j.optString("last4"), color = j.getLong("color"), creditLimit = j.optDouble("creditLimit", 0.0),
        dueDay = j.optInt("dueDay"), statementDay = j.optInt("statementDay"), cardGroup = j.optString("cardGroup"),
        parentUid = j.optString("parentUid"), routeCats = j.optString("routeCats"), debitCards = j.optString("debitCards"),
        includeInTotal = j.optBoolean("includeInTotal", true), archived = j.optBoolean("archived"), sortOrder = j.optInt("sortOrder"),
    )
}
