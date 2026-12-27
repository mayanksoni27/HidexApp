package com.privacyvault.app.ui.browser

import android.graphics.Bitmap
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun read(url: String, limit: Int): ByteArray? = runCatching {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.connectTimeout = 5_000
        conn.readTimeout = 5_000
        if (conn.responseCode != 200 || conn.url.protocol != "https") return@runCatching null
        conn.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            while (out.size() < limit) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
    } finally {
        conn.disconnect()
    }
}.getOrNull()

/** The site's own icon as base64 PNG, asked only from that site. "-" means none was found. */
internal suspend fun fetchFavicon(pageUrl: String): String = withContext(Dispatchers.IO) {
    runCatching {
        val page = URL(pageUrl)
        val root = URL("https://" + page.host)
        fun image(url: String): Bitmap? = read(url, 600_000)?.let { decodeScaled(it, 192) }

        var bitmap = image(URL(root, "/apple-touch-icon.png").toString())
        if (bitmap == null) {
            val html = read(pageUrl, 300_000)?.toString(Charsets.UTF_8).orEmpty()
            val link = Regex("<link[^>]+rel=[\"'][^\"']*icon[^\"']*[\"'][^>]*>", RegexOption.IGNORE_CASE)
            val href = Regex("href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            bitmap = link.findAll(html)
                .mapNotNull { href.find(it.value)?.groupValues?.get(1) }
                .map { URL(page, it).toString() }
                .filter { it.startsWith("https://") }
                .take(3)
                .firstNotNullOfOrNull { image(it) }
        }
        if (bitmap == null) bitmap = image(URL(root, "/favicon.ico").toString())
        bitmap?.let {
            val out = ByteArrayOutputStream()
            it.compress(Bitmap.CompressFormat.PNG, 100, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } ?: "-"
    }.getOrDefault("-")
}
