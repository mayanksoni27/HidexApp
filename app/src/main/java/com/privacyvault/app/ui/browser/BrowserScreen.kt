package com.privacyvault.app.ui.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.*
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.privacyvault.app.ui.util.armGuard
import org.json.JSONArray

internal data class Site(val title: String, val url: String)

private val ENGINES = linkedMapOf(
    "Brave Search" to "https://search.brave.com/search?q=",
    "Google" to "https://www.google.com/search?q=",
    "DuckDuckGo" to "https://duckduckgo.com/?q="
)

/** Bookmarks, shortcuts, history aur settings: sab encrypted. */
internal class Store(context: Context) {
    val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context, "pv_browser",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun list(key: String, default: List<Site> = emptyList()): List<Site> {
        val raw = prefs.getString(key, null) ?: return default
        val a = JSONArray(raw)
        return List(a.length()) { a.getJSONArray(it).let { s -> Site(s.getString(0), s.getString(1)) } }
    }

    fun save(key: String, items: List<Site>) {
        val a = JSONArray()
        items.forEach { a.put(JSONArray().put(it.title).put(it.url)) }
        prefs.edit().putString(key, a.toString()).apply()
    }

    fun flag(key: String, default: Boolean) = prefs.getBoolean(key, default)
}

private class WebTab(val web: WebView) {
    var url by mutableStateOf("")
    var loading by mutableStateOf(false)
}

private fun toUrl(input: String, engine: String): String {
    val t = input.trim()
    return when {
        t.startsWith("https://") -> t
        t.startsWith("http://") -> "https://" + t.removePrefix("http://")
        t.contains('.') && !t.contains(' ') -> "https://$t"
        else -> ENGINES.getValue(engine) + Uri.encode(t)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val store = remember { Store(ctx) }
    var engine by remember { mutableStateOf(store.prefs.getString("engine", null) ?: "Brave Search") }
    var keepHistory by remember { mutableStateOf(store.flag("keep_history", false)) }
    var js by remember { mutableStateOf(store.flag("js", true)) }
    var thirdParty by remember { mutableStateOf(store.flag("third_party", false)) }
    var bookmarks by remember { mutableStateOf(store.list("bookmarks")) }
    var history by remember { mutableStateOf(if (keepHistory) store.list("history") else emptyList()) }
    var shortcuts by remember {
        mutableStateOf(store.list("shortcuts", listOf(
            Site("Google", "https://www.google.com"),
            Site("Wikipedia", "https://www.wikipedia.org"),
            Site("YouTube", "https://m.youtube.com")
        )))
    }
    var panel by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var desktop by remember { mutableStateOf(false) }
    var safe by remember { mutableStateOf(store.flag("safe", true)) }
    var wifiOnly by remember { mutableStateOf(store.flag("wifi_only", false)) }
    var dlLock by remember { mutableStateOf(store.flag("dl_lock", true)) }
    var dlDays by remember { mutableIntStateOf(store.prefs.getInt("dl_days", 0)) }
    var historyDays by remember { mutableIntStateOf(store.prefs.getInt("history_days", 0)) }
    var find by remember { mutableStateOf<String?>(null) }
    var sources by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var typing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Purani history (chune hue din ke baad) hatao
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        val since = store.prefs.getLong("history_since", now)
        if (historyDays > 0 && now - since > historyDays * 86_400_000L) {
            history = emptyList()
            store.save("history", history)
            store.prefs.edit().putLong("history_since", now).apply()
        } else if (!store.prefs.contains("history_since")) {
            store.prefs.edit().putLong("history_since", now).apply()
        }
    }

    fun download(url: String) {
        val agent = WebSettings.getDefaultUserAgent(ctx)
        Toast.makeText(ctx, "Downloading… keep the browser open", Toast.LENGTH_SHORT).show()
        scope.launch {
            Toast.makeText(ctx, downloadToVault(ctx, url, agent, wifiOnly), Toast.LENGTH_LONG).show()
        }
    }
    var fullscreen by remember { mutableStateOf<View?>(null) }
    var fullscreenDone by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    fun exitFullscreen() {
        fullscreen?.let { (it.parent as? ViewGroup)?.removeView(it) }
        fullscreenDone?.onCustomViewHidden()
        fullscreen = null
        fullscreenDone = null
    }

    fun newTab(): WebTab {
        val web = WebView(ctx)
        val tab = WebTab(web)
        web.settings.apply {
            javaScriptEnabled = js
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = safe
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, thirdParty)
        web.setDownloadListener { url, _, _, _, _ -> sources = listOf("File" to url) }
        web.webViewClient = object : WebViewClient() {
            // Sirf https; intent://, upi:// jaise links block
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.scheme != "https"

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                tab.url = if (url == "about:blank") "" else url
                tab.loading = true
            }

            override fun onPageFinished(view: WebView, url: String) {
                tab.loading = false
                if (url == "about:blank") return
                val site = Site(view.title ?: url, url)
                history = (listOf(site) + history.filter { it.url != url }).take(200)
                if (keepHistory) store.save("history", history)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                fullscreen = view
                fullscreenDone = callback
                view.setBackgroundColor(android.graphics.Color.BLACK)
                ((ctx as Activity).window.decorView as ViewGroup).addView(view)
            }

            override fun onHideCustomView() = exitFullscreen()
        }
        return tab
    }

    val tabs = remember { mutableStateListOf(newTab()) }
    var index by remember { mutableIntStateOf(0) }
    val tab = tabs[index.coerceIn(0, tabs.lastIndex)]
    val atHome = tab.url.isEmpty()
    var text by remember(tab, tab.url) { mutableStateOf(tab.url) }

    fun open(input: String) {
        if (input.isBlank()) return
        focus.clearFocus()
        panel = ""
        tab.url = toUrl(input, engine)
        tab.web.loadUrl(tab.url)
    }

    fun addTab() {
        tabs.add(newTab())
        index = tabs.lastIndex
        panel = ""
    }

    fun closeTab(i: Int) {
        tabs.removeAt(i).web.destroy()
        if (tabs.isEmpty()) tabs.add(newTab())
        index = (if (i < index) index - 1 else index).coerceIn(0, tabs.lastIndex)
    }

    fun clearData() {
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        tabs.forEach { it.web.clearCache(true); it.web.clearHistory(); it.web.clearFormData() }
        history = emptyList()
        store.save("history", history)
    }

    // Browser band hote hi ya vault lock hote hi sab saaf
    DisposableEffect(Unit) {
        onDispose {
            exitFullscreen()
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
            tabs.forEach { it.web.clearCache(true); it.web.destroy() }
            if (!keepHistory) store.save("history", emptyList())
        }
    }

    BackHandler {
        when {
            fullscreen != null -> exitFullscreen()
            panel.isNotEmpty() -> panel = ""
            !atHome && tab.web.canGoBack() -> tab.web.goBack()
            !atHome -> { tab.web.loadUrl("about:blank"); tab.url = "" }
            else -> onBack()
        }
    }

    Scaffold(
        topBar = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Search or type URL") },
                leadingIcon = { IconButton(onClick = onBack) { Icon(Icons.Filled.Close, "Close browser") } },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { open(text) }),
                modifier = Modifier.statusBarsPadding().fillMaxWidth().padding(8.dp).onFocusChanged { typing = it.isFocused }
            )
        },
        bottomBar = {
            BottomAppBar {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    IconButton(onClick = { tab.web.loadUrl("about:blank"); tab.url = ""; panel = "" }) { Icon(Icons.Filled.Home, "Home") }
                    IconButton(onClick = { panel = "Bookmarks" }) { Icon(Icons.Filled.BookmarkBorder, "Bookmarks") }
                    IconButton(onClick = { text = ""; tab.url = ""; panel = "" }) { Icon(Icons.Filled.Search, "Search") }
                    TextButton(onClick = { panel = "Tabs" }) { Text("[${tabs.size}]") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
                        DropdownMenu(menu, { menu = false }) {
                            @Composable
                            fun item(label: String, action: () -> Unit) =
                                DropdownMenuItem({ Text(label) }, { menu = false; action() })
                            item("New tab") { addTab() }
                            item("Downloads") { panel = "Downloads" }
                            if (!atHome) {
                                item("Find in page") { find = ""; panel = "" }
                                item("Download video") {
                                    val script = "(function(){var r=[];document.querySelectorAll('video').forEach(function(v){" +
                                        "v.querySelectorAll('source').forEach(function(s){r.push([s.getAttribute('label')||s.getAttribute('size')||'Video',s.src])});" +
                                        "if(v.currentSrc)r.push(['Playing now',v.currentSrc])});return r})()"
                                    tab.web.evaluateJavascript(script) { json ->
                                        val a = runCatching { JSONArray(json) }.getOrNull() ?: JSONArray()
                                        sources = List(a.length()) { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }
                                            .filter { it.second.startsWith("https://") }.distinctBy { it.second }
                                        if (sources.isEmpty()) Toast.makeText(ctx, "No downloadable video on this page", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            item("Bookmarks") { panel = "Bookmarks" }
                            item("History") { panel = "History" }
                            if (!atHome) {
                                item("Add to bookmarks") {
                                    bookmarks = listOf(Site(tab.web.title ?: tab.url, tab.url)) + bookmarks.filter { it.url != tab.url }
                                    store.save("bookmarks", bookmarks)
                                }
                                item("Refresh") { tab.web.reload() }
                                item("Forward") { if (tab.web.canGoForward()) tab.web.goForward() }
                                item("Copy link") {
                                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                        .setPrimaryClip(ClipData.newPlainText("Link", tab.url))
                                }
                                item("Share") {
                                    ctx.armGuard()
                                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, tab.url)
                                    ctx.startActivity(Intent.createChooser(send, "Share link"))
                                }
                                item(if (desktop) "Mobile site" else "Desktop site") {
                                    desktop = !desktop
                                    tab.web.settings.userAgentString =
                                        if (desktop) "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/120 Safari/537.36" else null
                                    tab.web.reload()
                                }
                            }
                            item("Clear data") { clearData(); Toast.makeText(ctx, "Browsing data cleared", Toast.LENGTH_SHORT).show() }
                            item("Browser settings") { panel = "Settings" }
                        }
                    }
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                panel == "Settings" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    ENGINES.keys.forEach { name ->
                        ListItem(
                            headlineContent = { Text(name) },
                            supportingContent = { Text("Search engine") },
                            trailingContent = { RadioButton(engine == name, null) },
                            modifier = Modifier.clickable { engine = name; store.prefs.edit().putString("engine", name).apply() }
                        )
                    }
                    @Composable
                    fun toggle(label: String, sub: String, key: String, value: Boolean, set: (Boolean) -> Unit) =
                        ListItem(
                            headlineContent = { Text(label) },
                            supportingContent = { Text(sub) },
                            trailingContent = { Switch(value, { set(it); store.prefs.edit().putBoolean(key, it).apply() }) }
                        )
                    toggle("Safe Browsing", "Warn about dangerous sites", "safe", safe) { on -> safe = on; tabs.forEach { it.web.settings.safeBrowsingEnabled = on } }
                    toggle("Download lock", "PIN or fingerprint for Downloads", "dl_lock", dlLock) { dlLock = it }
                    toggle("Download on Wi-Fi only", "Save mobile data", "wifi_only", wifiOnly) { wifiOnly = it }
                    @Composable
                    fun days(label: String, key: String, value: Int, zero: String, set: (Int) -> Unit) = ListItem(
                        headlineContent = { Text(label) },
                        supportingContent = { Text(if (value == 0) zero else "After $value day(s)") },
                        modifier = Modifier.clickable {
                            val next = when (value) { 0 -> 1; 1 -> 7; 7 -> 30; else -> 0 }
                            set(next)
                            store.prefs.edit().putInt(key, next).apply()
                        }
                    )
                    days("Delete history", "history_days", historyDays, if (keepHistory) "Never" else "When browser closes") { historyDays = it }
                    days("Delete downloads", "dl_days", dlDays, "Never") { dlDays = it }
                    ListItem(
                        headlineContent = { Text("Always protected") },
                        supportingContent = { Text("HTTPS only, pop-ups blocked, camera, mic and location blocked for websites, cookies and cache cleared on close") }
                    )
                    toggle("Keep history", "Save history after the browser closes", "keep_history", keepHistory) { keepHistory = it; store.save("history", if (it) history else emptyList()) }
                    toggle("JavaScript", "Needed by most websites", "js", js) { on -> js = on; tabs.forEach { it.web.settings.javaScriptEnabled = on } }
                    toggle("Third-party cookies", "Off is more private", "third_party", thirdParty) { on -> thirdParty = on; tabs.forEach { CookieManager.getInstance().setAcceptThirdPartyCookies(it.web, on) } }
                }

                panel == "Downloads" -> DownloadsPanel(store)

                panel == "Tabs" -> LazyColumn(Modifier.fillMaxSize()) {
                    items(tabs.size) { i ->
                        ListItem(
                            headlineContent = { Text(tabs[i].url.ifEmpty { "New tab" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = { IconButton(onClick = { closeTab(i) }) { Icon(Icons.Filled.Close, "Close tab") } },
                            modifier = Modifier.clickable { index = i; panel = "" }
                        )
                    }
                    item { TextButton(onClick = { addTab() }) { Text("New tab") } }
                }

                panel.isNotEmpty() -> {
                    val isHistory = panel == "History"
                    val list = if (isHistory) history else bookmarks
                    LazyColumn(Modifier.fillMaxSize()) {
                        item { Text(if (list.isEmpty()) "$panel is empty" else panel, Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge) }
                        items(list) { site ->
                            ListItem(
                                headlineContent = { Text(site.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text(site.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingContent = {
                                    IconButton(onClick = {
                                        if (isHistory) { history = history - site; if (keepHistory) store.save("history", history) }
                                        else { bookmarks = bookmarks - site; store.save("bookmarks", bookmarks) }
                                    }) { Icon(Icons.Filled.Delete, "Delete") }
                                },
                                modifier = Modifier.clickable { open(site.url) }
                            )
                        }
                    }
                }

                atHome -> LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
                    items(shortcuts) { site ->
                        Column(
                            Modifier.combinedClickable(
                                onClick = { open(site.url) },
                                onLongClick = { shortcuts = shortcuts - site; store.save("shortcuts", shortcuts) }
                            ).padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            FilledTonalIconButton(onClick = { open(site.url) }) { Text(site.title.take(1).uppercase()) }
                            Text(site.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    item {
                        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            FilledTonalIconButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, "Add shortcut") }
                            Text("Add new", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Card(Modifier.padding(top = 16.dp)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Private Browser", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Cookies and cache are cleared when you close or lock." +
                                        (if (keepHistory) "" else " History is cleared too.") +
                                        " Your network and websites can still see your activity.\nPress and hold a shortcut to remove it.",
                                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                else -> key(tab) {
                    AndroidView(
                        factory = { tab.web.also { w -> (w.parent as? ViewGroup)?.removeView(w) } },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            if (tab.loading && panel.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (typing && text.isNotBlank() && text != tab.url) {
                val matches = (bookmarks + history).distinctBy { it.url }
                    .filter { it.title.contains(text, true) || it.url.contains(text, true) }.take(5)
                Surface(Modifier.fillMaxWidth()) {
                    Column {
                        ListItem(
                            headlineContent = { Text("Search for \"$text\"") },
                            supportingContent = { Text(engine) },
                            modifier = Modifier.clickable { open(text) }
                        )
                        matches.forEach { m ->
                            ListItem(
                                headlineContent = { Text(m.title, maxLines = 1) },
                                supportingContent = { Text(m.url, maxLines = 1) },
                                modifier = Modifier.clickable { open(m.url) }
                            )
                        }
                    }
                }
            }
            find?.let { query ->
                Surface(Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            query, { find = it; tab.web.findAllAsync(it) },
                            modifier = Modifier.weight(1f), singleLine = true, label = { Text("Find in page") }
                        )
                        TextButton(onClick = { tab.web.findNext(true) }) { Text("Next") }
                        TextButton(onClick = { tab.web.clearMatches(); find = null }) { Text("Done") }
                    }
                }
            }
        }
    }

    if (sources.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { sources = emptyList() },
            title = { Text("Choose quality") },
            text = {
                Column {
                    sources.forEach { (label, url) ->
                        TextButton(onClick = { sources = emptyList(); download(url) }) { Text(label, maxLines = 1) }
                    }
                    Text("Download only files you have the right to save.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { sources = emptyList() }) { Text("Cancel") } }
        )
    }

    if (adding) {
        var name by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add shortcut") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(address, { address = it }, label = { Text("Website, e.g. example.com") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank() && address.isNotBlank()) {
                        shortcuts = shortcuts + Site(name.trim(), toUrl(address, engine))
                        store.save("shortcuts", shortcuts)
                        adding = false
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } }
        )
    }
}
