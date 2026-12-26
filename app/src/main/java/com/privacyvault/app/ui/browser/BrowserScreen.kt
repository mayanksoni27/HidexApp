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
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.privacyvault.app.ui.util.armGuard
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.speech.RecognizerIntent
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.io.ByteArrayInputStream
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import org.json.JSONArray

private class WebTab(val web: WebView) {
    var url by mutableStateOf("")
    var title by mutableStateOf("")
    var loading by mutableStateOf(false)
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    val settings = remember { BrowserSettings(store) }
    val theme = remember { ThemeState(store) }
    val lock = remember { DownloadLock(store) }
    var pendingLocked by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { lock.migrate(ctx) }
    // Agar pichli baar app kill ho gaya tha to bacha hua data pehle saaf karo
    remember { if (settings.clearOnClose) wipeWebData() }
    var bookmarks by remember { mutableStateOf(store.list("bookmarks")) }
    var history by remember { mutableStateOf(if (settings.keepHistory) store.list("history") else emptyList()) }
    var shortcuts by remember {
        mutableStateOf(store.list("shortcuts", listOf(
            Site("Google", "https://www.google.com"),
            Site("Wikipedia", "https://www.wikipedia.org"),
            Site("YouTube", "https://m.youtube.com")
        )))
    }
    var panel by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var desktop by remember { mutableStateOf(false) }
    var find by remember { mutableStateOf<String?>(null) }
    var sources by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var held by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var editingBookmark by remember { mutableStateOf<Site?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { theme.photo = loadWallPhoto(ctx) }

    // Purani history (chune hue din ke baad) hatao
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        val since = store.prefs.getLong("history_since", now)
        val days = settings.historyDays
        if (days > 0 && now - since > days * 86_400_000L) {
            history = emptyList()
            store.save("history", history)
            store.prefs.edit().putLong("history_since", now).apply()
        } else if (!store.prefs.contains("history_since")) {
            store.prefs.edit().putLong("history_since", now).apply()
        }
    }

    fun toast(message: String) = Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()

    fun download(url: String, locked: Boolean) {
        val agent = WebSettings.getDefaultUserAgent(ctx)
        toast("Downloading… keep the browser open")
        scope.launch {
            Toast.makeText(ctx, downloadToVault(ctx, url, agent, settings.wifiOnly) { if (locked) lock.set(it, true) }, Toast.LENGTH_LONG).show()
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

    fun configure(web: WebView) {
        web.settings.javaScriptEnabled = settings.js
        web.settings.safeBrowsingEnabled = settings.safe
        web.settings.textZoom = settings.textZoom
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, settings.thirdParty)
    }

    fun newTab(): WebTab {
        val web = WebView(ctx)
        val tab = WebTab(web)
        web.settings.apply {
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        configure(web)
        web.setDownloadListener { url, _, _, _, _ -> sources = listOf("File" to url) }
        web.webViewClient = object : WebViewClient() {
            // Sirf https; intent://, upi:// jaise links block
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.scheme != "https"

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (settings.blockAds && !request.isForMainFrame && isAdHost(request.url.host))
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                else null

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                tab.url = if (url == "about:blank") "" else url
                tab.title = ""
                tab.loading = true
            }

            override fun onPageFinished(view: WebView, url: String) {
                tab.loading = false
                if (url == "about:blank") return
                tab.title = view.title ?: url
                val site = Site(tab.title, url)
                history = (listOf(site) + history.filter { it.url != url }).take(200)
                if (settings.keepHistory) store.save("history", history)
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

    fun open(input: String) {
        if (input.isBlank()) return
        searching = false
        panel = ""
        tab.url = toUrl(input, settings.engine)
        tab.web.loadUrl(tab.url)
    }

    fun goHome() {
        tab.web.loadUrl("about:blank")
        tab.url = ""
        panel = ""
        find = null
    }

    fun addTab(url: String = "") {
        val t = newTab()
        tabs.add(t)
        index = tabs.lastIndex
        panel = ""
        if (url.isNotEmpty()) {
            t.url = url
            t.web.loadUrl(url)
        }
    }

    fun closeTab(i: Int) {
        tabs.removeAt(i).web.destroy()
        if (tabs.isEmpty()) tabs.add(newTab())
        index = (if (i < index) index - 1 else index).coerceIn(0, tabs.lastIndex)
    }

    fun clearData() {
        wipeWebData()
        tabs.forEach { it.web.clearCache(true); it.web.clearHistory(); it.web.clearFormData() }
        history = emptyList()
        store.save("history", history)
        toast("Browsing data cleared")
    }

    fun saveShortcuts(list: List<Site>) {
        shortcuts = list
        store.save("shortcuts", list)
    }

    fun copy(url: String) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Link", url))
        toast("Link copied")
    }

    fun share(url: String) {
        ctx.armGuard()
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
        ctx.startActivity(Intent.createChooser(send, "Share link"))
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { open(it) }
    }

    fun listen() {
        ctx.armGuard()
        try {
            voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
        } catch (e: ActivityNotFoundException) {
            toast("Voice search is not available on this phone")
        }
    }

    fun scan() {
        ctx.armGuard()
        GmsBarcodeScanning.getClient(ctx).startScan()
            .addOnSuccessListener { code -> code.rawValue?.let { open(it) } }
            .addOnFailureListener { toast("QR scanner is not available on this phone") }
    }

    fun downloadVideo() {
        val script = "(function(){var r=[];document.querySelectorAll('video').forEach(function(v){" +
            "v.querySelectorAll('source').forEach(function(s){r.push([s.getAttribute('label')||s.getAttribute('size')||'Video',s.src])});" +
            "if(v.currentSrc)r.push(['Playing now',v.currentSrc])});return r})()"
        tab.web.evaluateJavascript(script) { json ->
            val a = runCatching { JSONArray(json) }.getOrNull() ?: JSONArray()
            sources = List(a.length()) { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }
                .filter { it.second.startsWith("https://") }.distinctBy { it.second }
            if (sources.isEmpty()) toast("No downloadable video on this page")
        }
    }

    // Browser band hote hi ya vault lock hote hi sab saaf
    DisposableEffect(Unit) {
        onDispose {
            exitFullscreen()
            if (settings.clearOnClose) wipeWebData()
            tabs.forEach { if (settings.clearOnClose) it.web.clearCache(true); it.web.destroy() }
            if (!settings.keepHistory) store.save("history", emptyList())
        }
    }

    BackHandler {
        when {
            fullscreen != null -> exitFullscreen()
            searching -> searching = false
            find != null -> { tab.web.clearMatches(); find = null }
            panel.isNotEmpty() -> panel = ""
            !atHome && tab.web.canGoBack() -> tab.web.goBack()
            !atHome -> goHome()
            else -> onBack()
        }
    }

    BrowserTheme(theme) {
        @Composable
        fun addressBar() {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.Close, "Close browser") }
                Text(
                    if (atHome) "Search or type URL" else tab.url, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { searching = true }.padding(horizontal = 16.dp, vertical = 12.dp)
                )
                if (!atHome) IconButton(onClick = { tab.web.reload() }) { Icon(Icons.Filled.Refresh, "Reload") }
            }
        }

        Box(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    Box(Modifier.statusBarsPadding()) { if (!settings.bottomBar) addressBar() }
                },
                bottomBar = {
                    Column(Modifier.background(MaterialTheme.colorScheme.surfaceVariant).navigationBarsPadding()) {
                        if (settings.bottomBar) addressBar()
                        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.SpaceAround) {
                            IconButton(onClick = { if (panel.isNotEmpty()) panel = "" else if (tab.web.canGoBack()) tab.web.goBack() else goHome() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                            }
                            IconButton(onClick = { if (tab.web.canGoForward()) tab.web.goForward() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, "Forward")
                            }
                            IconButton(onClick = { goHome() }) { Icon(Icons.Filled.Home, "Home") }
                            TextButton(onClick = { panel = "Tabs" }) { Text("[${tabs.size}]") }
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
                        }
                    }
                }
            ) { pad ->
                Box(Modifier.padding(pad).fillMaxSize()) {
                    when {
                        panel == "Settings" -> SettingsPanel(
                            settings,
                            apply = { tabs.forEach { configure(it.web) } },
                            clearData = { clearData() },
                            onThemes = { panel = "Themes" }
                        )

                        panel == "Themes" -> ThemePanel(theme)

                        panel == "Downloads" -> DownloadsPanel(store, lock)

                        panel == "Tabs" -> LazyVerticalGrid(
                            GridCells.Fixed(if (settings.tabGrid) 2 else 1), Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(tabs.size) { i ->
                                val t = tabs[i]
                                Card(onClick = { index = i; panel = "" }) {
                                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            t.title.ifEmpty { t.url.ifEmpty { "New tab" } }, Modifier.weight(1f),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            color = if (i == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                        IconButton(onClick = { closeTab(i) }) { Icon(Icons.Filled.Close, "Close tab") }
                                    }
                                    if (settings.tabGrid) Text(
                                        t.url, Modifier.padding(12.dp).height(80.dp), maxLines = 4,
                                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Button(onClick = { addTab() }, Modifier.fillMaxWidth()) { Text("New tab") }
                            }
                        }

                        panel == "Bookmarks" || panel == "History" -> {
                            val isHistory = panel == "History"
                            val list = if (isHistory) history else bookmarks
                            LazyColumn(Modifier.fillMaxSize()) {
                                item { Text(if (list.isEmpty()) "$panel is empty" else panel, Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge) }
                                items(list) { site ->
                                    ListItem(
                                        headlineContent = { Text(site.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        supportingContent = { Text(site.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        trailingContent = {
                                            Row {
                                                if (!isHistory) IconButton(onClick = { editingBookmark = site }) { Icon(Icons.Filled.Edit, "Edit") }
                                                IconButton(onClick = {
                                                    if (isHistory) { history = history - site; if (settings.keepHistory) store.save("history", history) }
                                                    else { bookmarks = bookmarks - site; store.save("bookmarks", bookmarks) }
                                                }) { Icon(Icons.Filled.Delete, "Delete") }
                                            }
                                        },
                                        modifier = Modifier.clickable { open(site.url) }
                                    )
                                }
                            }
                        }

                        atHome -> HomePage(
                            theme, settings.engine, shortcuts,
                            onSearch = { searching = true },
                            onMic = { listen() },
                            onScan = { scan() },
                            onOpen = { open(it.url) },
                            onHold = { held = it },
                            onAdd = { editing = -1 },
                            onPanel = { panel = it }
                        )

                        else -> key(tab) {
                            AndroidView(
                                factory = { tab.web.also { w -> (w.parent as? ViewGroup)?.removeView(w) } },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    if (tab.loading && panel.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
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
            if (searching) SearchPage(
                if (atHome) "" else tab.url, settings, bookmarks + history,
                onClose = { searching = false }, onMic = { listen() }, onGo = { open(it) }
            )
        }

        @Composable
        fun action(icon: ImageVector, label: String, onClick: () -> Unit) = ListItem(
            headlineContent = { Text(label) },
            leadingContent = { Icon(icon, null) },
            modifier = Modifier.clickable { menu = false; held = null; onClick() }
        )

        if (menu) ModalBottomSheet(onDismissRequest = { menu = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                action(Icons.Filled.Add, "New tab") { addTab() }
                action(Icons.Filled.Star, "Bookmarks") { panel = "Bookmarks" }
                action(Icons.Filled.History, "History") { panel = "History" }
                action(Icons.Filled.Download, "Downloads") { panel = "Downloads" }
                if (!atHome) {
                    action(Icons.Filled.BookmarkAdd, "Add to bookmarks") {
                        bookmarks = listOf(Site(tab.title.ifEmpty { tab.url }, tab.url)) + bookmarks.filter { it.url != tab.url }
                        store.save("bookmarks", bookmarks)
                        toast("Bookmarked")
                    }
                    action(Icons.Filled.PushPin, "Add to shortcuts") {
                        saveShortcuts(shortcuts + Site(tab.title.ifEmpty { tab.url }, tab.url))
                        toast("Added to shortcuts")
                    }
                    action(Icons.Filled.FindInPage, "Find in page") { find = ""; panel = "" }
                    action(Icons.Filled.DesktopWindows, if (desktop) "Mobile site" else "Desktop site") {
                        desktop = !desktop
                        tab.web.settings.userAgentString =
                            if (desktop) "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/120 Safari/537.36" else null
                        tab.web.reload()
                    }
                    action(Icons.Filled.VideoLibrary, "Download video") { downloadVideo() }
                    action(Icons.Filled.ContentCopy, "Copy link") { copy(tab.url) }
                    action(Icons.Filled.Share, "Share") { share(tab.url) }
                }
                action(Icons.Filled.Palette, "Themes") { panel = "Themes" }
                action(Icons.Filled.Settings, "Settings") { panel = "Settings" }
            }
        }

        val heldIndex = held
        val heldSite = heldIndex?.let { shortcuts.getOrNull(it) }
        if (heldIndex != null && heldSite != null) {
            val i = heldIndex
            val site = heldSite
            fun move(to: Int) {
                val list = shortcuts.toMutableList()
                list.add(to.coerceIn(0, list.lastIndex), list.removeAt(i))
                saveShortcuts(list)
            }
            ModalBottomSheet(onDismissRequest = { held = null }) {
                Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                    Text(site.title, Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                    action(Icons.Filled.Tab, "Open in new tab") { addTab(site.url) }
                    action(Icons.Filled.Edit, "Edit name, address and icon") { editing = i }
                    action(Icons.Filled.PushPin, "Pin to top") { move(0) }
                    action(Icons.Filled.KeyboardArrowUp, "Move earlier") { move(i - 1) }
                    action(Icons.Filled.KeyboardArrowDown, "Move later") { move(i + 1) }
                    action(Icons.Filled.ContentCopy, "Copy link") { copy(site.url) }
                    action(Icons.Filled.Share, "Share") { share(site.url) }
                    action(Icons.Filled.Delete, "Delete") { saveShortcuts(shortcuts.filterIndexed { n, _ -> n != i }) }
                }
            }
        }

        editing?.let { i ->
            val old = shortcuts.getOrNull(i)
            SiteDialog(
                if (old == null) "Add shortcut" else "Edit shortcut", old ?: Site("", ""), settings.engine,
                onDismiss = { editing = null },
                onDelete = old?.let { { saveShortcuts(shortcuts.filterIndexed { n, _ -> n != i }); editing = null } }
            ) { new ->
                saveShortcuts(if (old == null) shortcuts + new else shortcuts.mapIndexed { n, s -> if (n == i) new else s })
                editing = null
            }
        }

        editingBookmark?.let { old ->
            SiteDialog("Edit bookmark", old, settings.engine, onDismiss = { editingBookmark = null }, onDelete = null) { new ->
                bookmarks = bookmarks.map { if (it == old) new else it }
                store.save("bookmarks", bookmarks)
                editingBookmark = null
            }
        }

        if (sources.isNotEmpty()) {
            DownloadSheet(sources, settings.lockNew, onDismiss = { sources = emptyList() }) { url, locked ->
                sources = emptyList()
                // A locked download needs a PIN first.
                if (locked && !lock.hasPin) pendingLocked = url else download(url, locked)
            }
        }
        pendingLocked?.let { url ->
            PinGate(lock, onCancel = { pendingLocked = null }) {
                pendingLocked = null
                download(url, true)
            }
        }
    }
}
