package com.kharcha.app.net

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class AuthExpiredException : IOException("Google sign-in expired")

/**
 * The only place in the app that opens a network connection. It talks to Google Drive's API over HTTPS and nothing else,
 * and only when the user turned on Google Drive sync: an address elsewhere is refused, and redirects are not followed, so a token or a reply can't be sent on.
 */
object GoogleHttp {
    val HOSTS = setOf("www.googleapis.com")

    fun check(url: String): URL {
        val u = URL(url)
        if (u.protocol != "https" || u.host !in HOSTS || u.userInfo != null || (u.port != -1 && u.port != 443)) throw IOException("Address not allowed")
        return u
    }

    /** Sends one request and returns the reply's text. [body] makes it a POST. */
    fun send(
        url: String, token: String?, body: ByteArray? = null, contentType: String = "application/json; charset=UTF-8",
        headers: Map<String, String> = emptyMap(), maxBytes: Int,
    ): String {
        val c = check(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            headers.forEach(c::setRequestProperty)
            if (body != null) {
                c.requestMethod = "POST"
                c.setRequestProperty("Content-Type", contentType)
                c.doOutput = true
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            if (code == 401) throw AuthExpiredException()
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { readCapped(it, maxBytes) }.orEmpty()
            if (code !in 200..299) {
                val why = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault("")
                throw IOException("Google error $code" + if (why.isEmpty()) "" else ": ${why.take(200)}")
            }
            return text
        } finally {
            c.disconnect()
        }
    }

    fun readCapped(input: InputStream, max: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > max) throw IOException("Reply too large")
            out.write(buf, 0, n)
        }
        return out.toString("UTF-8")
    }
}
