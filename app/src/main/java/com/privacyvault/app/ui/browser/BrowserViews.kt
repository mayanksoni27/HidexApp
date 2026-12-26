@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.privacyvault.app.ui.browser

import android.content.ClipboardManager
import android.content.Context
import android.util.Base64
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun SiteIcon(site: Site, size: Int = 56) {
    val image = remember(site.icon) {
        if (site.icon.isEmpty()) null
        else runCatching { Base64.decode(site.icon, Base64.NO_WRAP).let { decodeScaled(it, 256) } }.getOrNull()
    }
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (image != null) Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(
            site.title.take(1).uppercase(), style = MaterialTheme.typography.titleLarge,
            color = if (site.color == 0) MaterialTheme.colorScheme.primary else ACCENTS[(site.color - 1) % ACCENTS.size]
        )
    }
}

@Composable
internal fun SearchPill(engine: String, onClick: () -> Unit, onMic: () -> Unit, onScan: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick).padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Text(engine.take(1), color = MaterialTheme.colorScheme.onPrimary)
        }
        Text("Search or type URL", Modifier.weight(1f).padding(start = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = onMic) { Icon(Icons.Filled.Mic, "Voice search") }
        IconButton(onClick = onScan) { Icon(Icons.Filled.QrCodeScanner, "Scan QR code") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomePage(
    theme: ThemeState,
    engine: String,
    shortcuts: List<Site>,
    onSearch: () -> Unit,
    onMic: () -> Unit,
    onScan: () -> Unit,
    onOpen: (Site) -> Unit,
    onHold: (Int) -> Unit,
    onAdd: () -> Unit,
    onPanel: (String) -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        Wallpaper(theme, Modifier.fillMaxSize())
        val onWall = if (theme.wall != 0) Color.White else MaterialTheme.colorScheme.onBackground
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Spacer(Modifier.height(32.dp))
            Icon(Icons.Filled.Shield, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Hidex", style = MaterialTheme.typography.headlineLarge, color = onWall)
            Text("Private browsing", style = MaterialTheme.typography.bodyMedium, color = onWall)
            SearchPill(engine, onSearch, onMic, onScan)
            (0..shortcuts.size).toList().chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { i ->
                        val site = shortcuts.getOrNull(i)
                        Column(
                            Modifier.weight(1f).combinedClickable(
                                onClick = { if (site == null) onAdd() else onOpen(site) },
                                onLongClick = { if (site != null) onHold(i) }
                            ),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (site != null) SiteIcon(site)
                            else Box(Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Add, "Add shortcut")
                            }
                            Text(site?.title ?: "Add", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = onWall)
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceAround) {
                    Quick(Icons.Filled.Star, "Bookmarks") { onPanel("Bookmarks") }
                    Quick(Icons.Filled.History, "History") { onPanel("History") }
                    Quick(Icons.Filled.Download, "Downloads") { onPanel("Downloads") }
                    Quick(Icons.Filled.Palette, "Themes") { onPanel("Themes") }
                }
            }
        }
    }
}

@Composable
internal fun Quick(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun SearchPage(
    initial: String,
    settings: BrowserSettings,
    local: List<Site>,
    onClose: () -> Unit,
    onMic: () -> Unit,
    onGo: (String) -> Unit
) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(initial) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(text, settings.suggest, settings.engine) {
        suggestions = emptyList()
        // A full address is never sent to the search engine.
        if (settings.suggest && text.isNotBlank() && !text.contains("://")) {
            delay(250)
            suggestions = fetchSuggestions(settings.engine, text)
        }
    }
    val matches = local.distinctBy { it.url }
        .filter { text.isNotBlank() && (it.title.contains(text, true) || it.url.contains(text, true)) }.take(6)

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding().imePadding()) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true, shape = CircleShape,
                placeholder = { Text("Search or type URL") },
                leadingIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                trailingIcon = {
                    if (text.isEmpty()) IconButton(onClick = onMic) { Icon(Icons.Filled.Mic, "Voice search") }
                    else IconButton(onClick = { text = "" }) { Icon(Icons.Filled.Close, "Clear") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onGo(text) }),
                modifier = Modifier.fillMaxWidth().padding(8.dp).focusRequester(focus)
            )
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                ListItem(
                    headlineContent = { Text("Paste from clipboard and go") },
                    leadingContent = { Icon(Icons.Filled.ContentPaste, null) },
                    modifier = Modifier.clickable {
                        val clip = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clip.primaryClip?.getItemAt(0)?.text?.toString()?.let(onGo)
                    }
                )
                suggestions.forEach { q ->
                    ListItem(
                        headlineContent = { Text(q) },
                        leadingContent = { Icon(Icons.Filled.Search, null) },
                        trailingContent = { IconButton(onClick = { text = q }) { Icon(Icons.Filled.NorthWest, "Edit") } },
                        modifier = Modifier.clickable { onGo(q) }
                    )
                }
                matches.forEach { m ->
                    ListItem(
                        headlineContent = { Text(m.title, maxLines = 1) },
                        supportingContent = { Text(m.url, maxLines = 1) },
                        leadingContent = { Icon(Icons.Filled.History, null) },
                        modifier = Modifier.clickable { onGo(m.url) }
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ENGINES.keys.forEach { name ->
                    FilterChip(
                        selected = settings.engine == name,
                        onClick = { settings.engine = name; settings.save() },
                        label = { Text(name.removeSuffix(" Search"), maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/** Add or edit a shortcut / bookmark. */
@Composable
internal fun SiteDialog(title: String, start: Site, engine: String, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (Site) -> Unit) {
    var site by remember { mutableStateOf(start) }
    val pick = rememberImagePicker(256) { site = site.copy(icon = Base64.encodeToString(it, Base64.NO_WRAP)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SiteIcon(site)
                    TextButton(onClick = pick) { Text("Upload icon") }
                    TextButton(onClick = { site = site.copy(icon = "", color = site.color % ACCENTS.size + 1) }) { Text("Colour") }
                }
                OutlinedTextField(site.title, { site = site.copy(title = it) }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(site.url, { site = site.copy(url = it) }, label = { Text("Address") }, singleLine = true)
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (site.title.isNotBlank() && site.url.isNotBlank())
                    onSave(site.copy(title = site.title.trim(), url = toUrl(site.url, engine)))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
