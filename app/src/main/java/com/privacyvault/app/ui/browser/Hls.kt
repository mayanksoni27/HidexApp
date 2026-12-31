package com.privacyvault.app.ui.browser

import android.net.Uri
import android.webkit.CookieManager
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal fun isBlockedHost(url: String): Boolean {
    val host = Uri.parse(url).host.orEmpty()
    return listOf("youtube.com", "youtu.be", "youtube-nocookie.com", "googlevideo.com")
        .any { host == it || host.endsWith(".$it") }
}

internal fun isPlaylist(url: String) = Uri.parse(url).path.orEmpty().endsWith(".m3u8", true)

internal fun isMediaUrl(url: String): Boolean {
    val path = Uri.parse(url).path.orEmpty().lowercase()
    return url.startsWith("https://") && !isBlockedHost(url) &&
        listOf(".mp4", ".webm", ".m3u8").any { path.endsWith(it) }
}

internal fun connect(url: String, userAgent: String, referer: String?): HttpURLConnection {
    if (!url.startsWith("https://") || isBlockedHost(url)) throw IOException("Blocked address")
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 20_000
    conn.readTimeout = 30_000
    conn.setRequestProperty("User-Agent", userAgent)
    referer?.let { conn.setRequestProperty("Referer", it) }
    CookieManager.getInstance().getCookie(url)?.let { conn.setRequestProperty("Cookie", it) }
    if (conn.responseCode != 200) throw IOException("Server said ${conn.responseCode}")
    return conn
}

/** Lines of a playlist, plus its address after redirects: relative parts are resolved against that. */
private fun playlist(url: String, userAgent: String, referer: String?): Pair<String, List<String>> {
    val conn = connect(url, userAgent, referer)
    val body = conn.inputStream.bufferedReader().use { it.readText() }
    return conn.url.toString() to body.lines().map { it.trim() }.filter { it.isNotEmpty() }
}

private fun resolve(base: String, ref: String) = URL(URL(base), ref).toString()

private fun attr(line: String, name: String) =
    Regex("[:,]$name=(\"[^\"]*\"|[^,]*)").find(line)?.groupValues?.get(1)?.trim('"')

/** Quality choices of a master playlist, best first. A plain playlist gives itself. */
internal suspend fun hlsVariants(url: String, userAgent: String, referer: String?): List<Pair<String, String>> =
    withContext(Dispatchers.IO) {
        val (base, lines) = playlist(url, userAgent, referer)
        if (lines.any { it.startsWith("#EXT-X-MEDIA") && attr(it, "TYPE") == "AUDIO" && attr(it, "URI") != null })
            throw IOException("Separate audio stream is not supported")
        val found = lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF") }.mapNotNull { i ->
            val next = lines.drop(i + 1).firstOrNull { !it.startsWith("#") } ?: return@mapNotNull null
            val height = attr(lines[i], "RESOLUTION")?.substringAfter('x')?.toIntOrNull() ?: 0
            Triple(height, if (height > 0) "${height}p (stream)" else "Stream", resolve(base, next))
        }
        if (found.isEmpty()) listOf("Stream" to url)
        else found.sortedByDescending { it.first }.distinctBy { it.third }.map { it.second to it.third }
    }

/**
 * Joins the parts of a finished, unencrypted stream into one file in [dir].
 * Encrypted (protected), live and separate-audio streams are refused.
 */
internal suspend fun downloadHls(
    url: String, userAgent: String, referer: String?, dir: File, onProgress: (Int) -> Unit
): File {
    val (base, lines) = playlist(url, userAgent, referer)
    if (lines.any { it.startsWith("#EXT-X-KEY") && attr(it, "METHOD") != "NONE" })
        throw IOException("This video is protected")
    if (lines.none { it == "#EXT-X-ENDLIST" }) throw IOException("Live video cannot be downloaded")
    if (lines.any { it.startsWith("#EXT-X-BYTERANGE") || it.startsWith("#EXT-X-STREAM-INF") })
        throw IOException("This stream type is not supported")
    val init = lines.firstOrNull { it.startsWith("#EXT-X-MAP") }?.let { attr(it, "URI") }
    val segments = lines.filter { !it.startsWith("#") }
    if (segments.isEmpty()) throw IOException("No video found")
    val parts = listOfNotNull(init) + segments
    val out = File(dir, "video_${System.currentTimeMillis()}." + if (init != null) "mp4" else "ts")
    var done = false
    try {
        out.outputStream().use { sink ->
            parts.forEachIndexed { i, part ->
                coroutineContext.ensureActive()
                connect(resolve(base, part), userAgent, referer).inputStream.use { it.copyTo(sink) }
                onProgress((i + 1) * 100 / parts.size)
            }
        }
        done = true
    } finally {
        if (!done) out.delete()
    }
    return out
}
