package com.privacyvault.app.ui.browser

import android.annotation.SuppressLint
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.app.Activity
import android.content.*
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.Home as HomeOutline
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import org.json.JSONArray

private class WebTab(val web: WebView) {
    var url by mutableStateOf("")
    var title by mutableStateOf("")
    var loading by mutableStateOf(false)
    /** Video addresses seen on this page, with the Referer each was asked with. */
    var media by mutableStateOf<Map<String, String?>>(emptyMap())
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { loadAdList(ctx.applicationContext) } }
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
    var panel by remember { mutableStateOf(store.prefs.getString("resume_panel", "").orEmpty()) }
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

    var referers by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var progress by remember { mutableStateOf<Int?>(null) }

    fun download(url: String, referer: String?, locked: Boolean) {
        if (progress != null) { toast("Please wait, one download is already running"); return }
        progress = 0
        val agent = WebSettings.getDefaultUserAgent(ctx)
        scope.launch {
            val result = try {
                downloadToVault(ctx, url, agent, referer, settings.wifiOnly, { progress = it }) { if (locked) lock.set(it, true) }
            } finally {
                progress = null
            }
            Toast.makeText(ctx, result, Toast.LENGTH_LONG).show()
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

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val address = request.url.toString()
                if (isMediaUrl(address)) view.post {
                    if (!isBlockedHost(tab.url) && tab.media.size < 12)
                        tab.media = tab.media + (address to request.requestHeaders["Referer"])
                }
                return if (settings.blockAds && !request.isForMainFrame && isAdHost(request.url.host))
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                else null
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                tab.url = if (url == "about:blank") "" else url
                tab.title = ""
                tab.loading = true
                tab.media = emptyMap()
            }

            override fun onPageFinished(view: WebView, url: String) {
                tab.loading = false
                if (url == "about:blank") return
                if (settings.blockAds) view.evaluateJavascript(HIDE_ADS_SCRIPT, null)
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

    // Tabs saved while the browser is open, so unlocking the vault brings you back to the same page.
    val tabs = remember {
        val saved = store.list("resume_tabs")
        mutableStateListOf<WebTab>().apply {
            if (saved.isEmpty()) add(newTab())
            else saved.forEach { site ->
                add(newTab().also { t ->
                    if (site.url.isNotEmpty()) {
                        t.url = site.url
                        t.title = site.title
                        t.web.loadUrl(site.url)
                    }
                })
            }
        }
    }
    var index by remember { mutableIntStateOf(store.int("resume_index", 0)) }
    var closed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        snapshotFlow { Triple(tabs.map { Site(it.title, it.url) }, index, panel) }.collect { (open, at, shown) ->
            if (!closed) {
                store.save("resume_tabs", open)
                store.put("resume_index", at)
                store.put("resume_panel", shown)
            }
        }
    }

    // Leaving on purpose: nothing to come back to.
    fun exit() {
        closed = true
        store.prefs.edit().remove("resume_tabs").remove("resume_index").remove("resume_panel").apply()
        onBack()
    }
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

    // Shortcuts set to "Auto" get the site's own logo, one time.
    LaunchedEffect(shortcuts) {
        shortcuts.filter { it.color == 0 && it.icon.isEmpty() }.forEach { site ->
            val icon = fetchFavicon(site.url)
            saveShortcuts(shortcuts.map { if (it.url == site.url && it.color == 0 && it.icon.isEmpty()) it.copy(icon = icon) else it })
        }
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
        val page = tab.url
        if (isBlockedHost(page)) { toast("Downloading from YouTube is not supported"); return }
        val seen = tab.media
        val script = "(function(){var r=[];document.querySelectorAll('video').forEach(function(v){" +
            "v.querySelectorAll('source').forEach(function(s){r.push(s.src)});" +
            "if(v.currentSrc)r.push(v.currentSrc)});return r})()"
        tab.web.evaluateJavascript(script) { json ->
            val a = runCatching { JSONArray(json) }.getOrNull() ?: JSONArray()
            val onPage = List(a.length()) { a.getString(it) }.filter { it.startsWith("https://") && !isBlockedHost(it) }
            val all = (onPage + seen.keys).distinct()
            scope.launch {
                val agent = WebSettings.getDefaultUserAgent(ctx)
                val files = all.filter { !isPlaylist(it) }
                var error: String? = null
                val streams = all.filter { isPlaylist(it) }.map { url ->
                    url to try {
                        hlsVariants(url, agent, seen[url] ?: page)
                    } catch (e: java.io.IOException) {
                        error = e.message
                        emptyList()
                    }
                }
                // A quality playlist that its master already lists is not shown twice
                val listed = streams.flatMap { (url, v) -> v.map { it.second }.filter { it != url } }.toSet()
                referers = streams.flatMap { (url, v) -> v.map { it.second to (seen[url] ?: page) } }.toMap() +
                    files.associateWith { seen[it] ?: page }
                // Stream qualities when the page has them; plain video files only otherwise
                val qualities = streams.filter { it.first !in listed }.flatMap { it.second }.distinctBy { it.second }
                sources = qualities.ifEmpty {
                    files.mapIndexed { i, url ->
                        val type = if (Uri.parse(url).path.orEmpty().endsWith(".webm", true)) "WebM video" else "MP4 video"
                        (if (files.size > 1) "$type ${i + 1}" else type) to url
                    }
                }
                if (sources.isEmpty()) toast(error ?: "No downloadable video on this page")
            }
        }
    }

    // Small menu that opens right beside the held shortcut
    val shortcutMenu: @Composable (Int) -> Unit = shortcutMenu@{ i ->
        val site = shortcuts.getOrNull(i) ?: return@shortcutMenu
        if (held == i) BackHandler { held = null }
        // Rounded, plain-text menu; its colour follows the browser theme
        MaterialTheme(shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(18.dp))) {
        DropdownMenu(
            expanded = held == i, onDismissRequest = { held = null },
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant).widthIn(min = 200.dp),
            properties = PopupProperties(focusable = false)
        ) {
            @Composable
            fun item(label: String, onClick: () -> Unit) = DropdownMenuItem(
                text = { Text(label) }, onClick = { held = null; onClick() }
            )
            item("Add site") { editing = -1 }
            item("Open in new tab") { addTab(site.url) }
            item("Edit shortcut") { editing = i }
            item("Pin to top") {
                saveShortcuts(listOf(site) + shortcuts.filterIndexed { n, _ -> n != i })
            }
            item("Copy link") { copy(site.url) }
            item("Share") { share(site.url) }
            item("Delete") { saveShortcuts(shortcuts.filterIndexed { n, _ -> n != i }) }
        }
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
            else -> exit()
        }
    }

    BrowserTheme(theme) {
        @Composable
        fun addressBar() {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = 8.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { searching = true }.padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Shield, null, tint = Color(0xFFFF6A3D))
                Text(
                    if (atHome) "Search ${settings.engine.removeSuffix(" Search")} or type URL" else tab.url,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 14.dp)
                )
                if (atHome) {
                    IconButton(onClick = { listen() }) { Icon(Icons.Filled.Mic, "Voice search") }
                    IconButton(onClick = { scan() }) { Icon(Icons.Filled.QrCodeScanner, "Scan QR code") }
                } else IconButton(onClick = { tab.web.reload() }) { Icon(Icons.Filled.Refresh, "Reload") }
            }
        }

        Box(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    Box(Modifier.statusBarsPadding()) { if (!settings.bottomBar) addressBar() }
                },
                bottomBar = {
                    Column(Modifier.background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
                        if (settings.bottomBar) addressBar()
                        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.SpaceAround) {
                            IconButton(onClick = { goHome() }) { Icon(Icons.Outlined.HomeOutline, "Home") }
                            IconButton(onClick = { panel = "Bookmarks" }) { Icon(Icons.Filled.BookmarkBorder, "Bookmarks") }
                            IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search") }
                            IconButton(onClick = { panel = "Tabs" }) {
                                Box(
                                    Modifier.size(22.dp).border(2.dp, LocalContentColor.current, RoundedCornerShape(5.dp))
                                        .semantics { contentDescription = "Tabs" },
                                    contentAlignment = Alignment.Center
                                ) { Text("${tabs.size}", style = MaterialTheme.typography.labelSmall) }
                            }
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
                                    Group {
                                        ListItem(
                                            leadingContent = { SettingIcon(if (isHistory) Icons.Filled.History else Icons.Filled.Star) },
                                            headlineContent = { Text(site.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            supportingContent = { Text(site.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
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
                        }

                        atHome -> HomePage(
                            theme, shortcuts,
                            onOpen = { open(it.url) },
                            onHold = { held = it },
                            holdMenu = { i -> shortcutMenu(i) },
                            onReorder = { saveShortcuts(it) },
                            onAdd = { editing = -1 }
                        )

                        else -> key(tab) {
                            AndroidView(
                                factory = { tab.web.also { w -> (w.parent as? ViewGroup)?.removeView(w) } },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    if (tab.loading && panel.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
                    // Round download button in the theme's colours; turns into a progress ring while saving
                    val percent = progress
                    if (panel.isEmpty() && find == null && (tab.media.isNotEmpty() || percent != null)) {
                        Surface(
                            onClick = { if (percent == null) downloadVideo() },
                            shape = CircleShape, shadowElevation = 8.dp,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).size(60.dp)
                                .semantics { contentDescription = "Download video" }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (percent == null) Icon(Icons.Filled.Download, null, Modifier.size(30.dp))
                                else {
                                    val ring = Modifier.fillMaxSize().padding(5.dp)
                                    if (percent in 1..99) {
                                        CircularProgressIndicator({ percent / 100f }, ring, color = MaterialTheme.colorScheme.onPrimary)
                                        Text("$percent%", style = MaterialTheme.typography.labelSmall)
                                    } else CircularProgressIndicator(ring, color = MaterialTheme.colorScheme.onPrimary)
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
            if (searching) SearchPage(
                if (atHome) "" else tab.url, settings, bookmarks + history,
                onClose = { searching = false }, onMic = { listen() }, onGo = { open(it) }
            )
        }

        @Composable
        fun action(icon: ImageVector, label: String, onClick: () -> Unit) =
            Option(icon, label) { menu = false; held = null; onClick() }

        @Composable
        fun quick(icon: ImageVector, label: String, onClick: () -> Unit) {
            Column(
                Modifier.clickable { menu = false; onClick() }.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                SettingIcon(icon)
                Text(label, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (menu) ModalBottomSheet(onDismissRequest = { menu = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    quick(Icons.AutoMirrored.Filled.ArrowBack, "Back") {
                        panel = ""
                        if (tab.web.canGoBack()) tab.web.goBack() else goHome()
                    }
                    quick(Icons.AutoMirrored.Filled.ArrowForward, "Forward") { if (tab.web.canGoForward()) tab.web.goForward() }
                    quick(Icons.Filled.Share, "Share") { if (atHome) toast("Open a page first") else share(tab.url) }
                    quick(Icons.Filled.Refresh, "Reload") { if (!atHome) tab.web.reload() }
                }
                Group { action(Icons.Filled.Add, "New tab") { addTab() } }
                Group {
                    action(Icons.Filled.Star, "Bookmarks") { panel = "Bookmarks" }
                    action(Icons.Filled.History, "History") { panel = "History" }
                    action(Icons.Filled.Download, "Downloads") { panel = "Downloads" }
                }
                if (!atHome) Group {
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
                }
                Group {
                    action(Icons.Filled.Palette, "Themes") { panel = "Themes" }
                    action(Icons.Filled.Settings, "Settings") { panel = "Settings" }
                    action(Icons.Filled.Close, "Close browser") { exit() }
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
                if (locked && !lock.hasPin) pendingLocked = url else download(url, referers[url], locked)
            }
        }
        pendingLocked?.let { url ->
            PinGate(lock, onCancel = { pendingLocked = null }) {
                pendingLocked = null
                download(url, referers[url], true)
            }
        }
    }
}
