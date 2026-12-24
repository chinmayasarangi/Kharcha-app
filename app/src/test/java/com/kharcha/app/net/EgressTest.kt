package com.kharcha.app.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

/** Guards the promise that the app talks to Google Drive's API and nobody else. */
class EgressTest {
    @Test fun onlyGoogleApiHostsOverHttps() {
        GoogleHttp.check("https://www.googleapis.com/drive/v3/files")
        for (bad in listOf("http://www.googleapis.com/x", "https://evil.com/x", "https://www.googleapis.com.evil.com/x", "https://www.googleapis.com@evil.com/x",
            "https://user@www.googleapis.com/x", "https://www.googleapis.com:8443/x", "https://evil.com/www.googleapis.com", "file:///data/x"))
            assertThrows(bad, IOException::class.java) { GoogleHttp.check(bad) }
    }

    @Test fun theNotificationReaderNeverTouchesTheNetworkOrSync() {
        val files = File("src/main/java/com/kharcha/app/alerts").listFiles()!!
        assertTrue(files.isNotEmpty())
        assertTrue(files.none { Regex("app\\.(net|sync)\\b").containsMatchIn(it.readText()) })
    }

    @Test fun repliesAreCapped() {
        assertEquals("abc", GoogleHttp.readCapped(ByteArrayInputStream("abc".toByteArray()), 3))
        assertThrows(IOException::class.java) { GoogleHttp.readCapped(ByteArrayInputStream(ByteArray(40_000)), 39_999) }
    }

    @Test fun nothingElseInTheAppOpensAConnection() {
        val src = File("src/main/java").walk().filter { it.extension == "kt" }.toList()
        assertTrue(src.size > 40)
        val rx = Regex("""openConnection|openStream\(|\bSocket\(|SocketFactory|okhttp|retrofit|WebView|DownloadManager|ACTION_SEND|ACTION_VIEW|firebase|crashlytics|analytics""", RegexOption.IGNORE_CASE)
        assertEquals(listOf("GoogleHttp.kt"), src.filter { rx.containsMatchIn(it.readText()) }.map { it.name })
    }

    @Test fun errorsAreNeverLoggedWithTheirMessage() {
        val rx = Regex("""\bLog\.[a-z]+\(|printStackTrace|println\(""")
        assertEquals(listOf("SafeLog.kt"), File("src/main/java").walk().filter { it.extension == "kt" && rx.containsMatchIn(it.readText()) }.map { it.name }.toList())
    }
}
