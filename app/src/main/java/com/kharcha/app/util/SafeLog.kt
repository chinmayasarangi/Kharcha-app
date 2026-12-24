package com.kharcha.app.util

import android.util.Log

/** Logs where something failed, never the error's message: that can quote an SMS, an email or a database row. */
object SafeLog {
    fun describe(e: Throwable): String =
        e.javaClass.name + e.stackTrace.filter { it.className.startsWith("com.kharcha") }.take(4).joinToString("") { " < ${it.fileName}:${it.lineNumber}" }

    fun w(what: String, e: Throwable) { Log.w("Kharcha", "$what: ${describe(e)}") }
}
