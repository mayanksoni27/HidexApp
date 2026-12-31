package com.privacyvault.app.ui.browser

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

internal data class Site(val title: String, val url: String, val color: Int = 0, val icon: String = "")

internal val ENGINES = linkedMapOf(
    "Brave Search" to "https://search.brave.com/search?q=",
    "Google" to "https://www.google.com/search?q=",
    "DuckDuckGo" to "https://duckduckgo.com/?q="
)

private val SUGGEST = mapOf(
    "Brave Search" to "https://search.brave.com/api/suggest?q=",
    "Google" to "https://suggestqueries.google.com/complete/search?client=firefox&q=",
    "DuckDuckGo" to "https://duckduckgo.com/ac/?type=list&q="
)

/** Basic ad/tracker list: the host itself and every subdomain are blocked. */
private val AD_HOSTS = listOf(
    "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
    "googletagmanager.com", "googletagservices.com", "adnxs.com", "adsrvr.org", "amazon-adsystem.com",
    "taboola.com", "outbrain.com", "criteo.com", "criteo.net", "scorecardresearch.com", "quantserve.com",
    "rubiconproject.com", "pubmatic.com", "openx.net", "hotjar.com", "mixpanel.com", "popads.net",
    "propellerads.com", "adform.net", "moatads.com", "casalemedia.com", "smartadserver.com"
)

/** Large public list (StevenBlack/hosts, MIT) shipped in assets; filled by [loadAdList]. */
@Volatile
private var adList: Set<String> = emptySet()

internal fun loadAdList(context: android.content.Context) {
    if (adList.isNotEmpty()) return
    adList = runCatching {
        context.assets.open("adhosts.txt").bufferedReader().useLines { it.toHashSet() }
    }.getOrDefault(emptySet())
}

/** True when the host or any parent domain is listed. */
internal fun isAdHost(host: String?): Boolean =
    host != null && generateSequence(host.lowercase()) { it.substringAfter('.', "").ifEmpty { null } }
        .any { it in AD_HOSTS || it in adList }

/** Hides the empty boxes that common ad slots leave behind. */
internal const val HIDE_ADS_SCRIPT = "(function(){if(document.getElementById('hx-noads'))return;" +
    "var s=document.createElement('style');s.id='hx-noads';" +
    "s.textContent='ins.adsbygoogle,[id^=\\\"google_ads_\\\"],[id^=\\\"div-gpt-ad\\\"],iframe[src*=\\\"doubleclick.net\\\"]," +
    ".ad-banner,.ad-container,.adsbox,[id^=\\\"taboola-\\\"],.OUTBRAIN{display:none!important}';" +
    "(document.head||document.documentElement).appendChild(s)})()"

internal fun toUrl(input: String, engine: String): String {
    val t = input.trim()
    return when {
        t.startsWith("https://") -> t
        t.startsWith("http://") -> "https://" + t.removePrefix("http://")
        t.contains('.') && !t.contains(' ') -> "https://$t"
        else -> ENGINES.getValue(engine) + Uri.encode(t)
    }
}

internal suspend fun fetchSuggestions(engine: String, query: String): List<String> = withContext(Dispatchers.IO) {
    runCatching {
        val conn = URL(SUGGEST.getValue(engine) + Uri.encode(query)).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 4_000
            conn.readTimeout = 4_000
            val a = JSONArray(conn.inputStream.bufferedReader().use { it.readText() }).getJSONArray(1)
            List(minOf(a.length(), 5)) { a.getString(it) }
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(emptyList())
}

internal fun wipeWebData() {
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
    WebStorage.getInstance().deleteAllData()
}

/** Bookmarks, shortcuts, history aur settings: sab encrypted. */
internal class Store(context: Context) {
    val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context, "pv_browser",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    /** Reads the old [title, url] format too. */
    fun list(key: String, default: List<Site> = emptyList()): List<Site> {
        val raw = prefs.getString(key, null) ?: return default
        val a = JSONArray(raw)
        return List(a.length()) {
            val s = a.getJSONArray(it)
            Site(s.getString(0), s.getString(1), s.optInt(2, 0), s.optString(3, ""))
        }
    }

    fun save(key: String, items: List<Site>) {
        val a = JSONArray()
        items.forEach { a.put(JSONArray().put(it.title).put(it.url).put(it.color).put(it.icon)) }
        prefs.edit().putString(key, a.toString()).apply()
    }

    fun flag(key: String, default: Boolean) = prefs.getBoolean(key, default)
    fun int(key: String, default: Int) = prefs.getInt(key, default)
    fun put(key: String, value: Any) {
        val e = prefs.edit()
        when (value) {
            is Boolean -> e.putBoolean(key, value)
            is Int -> e.putInt(key, value)
            else -> e.putString(key, value.toString())
        }
        e.apply()
    }
}
