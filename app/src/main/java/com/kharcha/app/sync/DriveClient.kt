package com.kharcha.app.sync

import com.kharcha.app.net.GoogleHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder

/** Minimal Google Drive v3 client for the hidden per-app folder (scope drive.appdata). */
class DriveClient(private val token: String) : RemoteStore {

    private fun get(url: String) = GoogleHttp.send(url, token, maxBytes = MAX_BYTES)

    override suspend fun list(): List<RemoteFile> = withContext(Dispatchers.IO) {
        val out = ArrayList<RemoteFile>()
        var page: String? = null
        do {
            val q = URLEncoder.encode("name contains '${SyncEngine.PREFIX}'", "UTF-8")
            val fields = URLEncoder.encode("nextPageToken,files(id,name,md5Checksum,modifiedTime)", "UTF-8")
            var url = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&pageSize=100&q=$q&fields=$fields"
            if (page != null) url += "&pageToken=" + URLEncoder.encode(page, "UTF-8")
            val json = JSONObject(get(url))
            val files = json.optJSONArray("files")
            for (i in 0 until (files?.length() ?: 0)) {
                val f = files!!.getJSONObject(i)
                out += RemoteFile(f.getString("id"), f.getString("name"), f.optString("md5Checksum").ifEmpty { f.optString("modifiedTime") })
            }
            page = json.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        out
    }

    override suspend fun download(id: String): String = withContext(Dispatchers.IO) {
        get("https://www.googleapis.com/drive/v3/files/$id?alt=media")
    }

    override suspend fun upload(existingId: String?, name: String, content: String) {
        withContext(Dispatchers.IO) {
            if (existingId != null) {
                // HttpURLConnection can't send PATCH: Google accepts POST plus the override header.
                GoogleHttp.send("https://www.googleapis.com/upload/drive/v3/files/$existingId?uploadType=media", token, content.toByteArray(),
                    headers = mapOf("X-HTTP-Method-Override" to "PATCH"), maxBytes = MAX_BYTES)
            } else {
                val boundary = "kharcha" + System.nanoTime()
                val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put("appDataFolder"))
                val body = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
                    "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$content\r\n--$boundary--"
                GoogleHttp.send("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart", token, body.toByteArray(),
                    contentType = "multipart/related; boundary=$boundary", maxBytes = MAX_BYTES)
            }
        }
    }

    private companion object {
        const val MAX_BYTES = 64 * 1024 * 1024
    }
}
