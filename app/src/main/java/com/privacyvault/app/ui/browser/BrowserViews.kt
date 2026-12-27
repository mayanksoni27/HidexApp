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

/** color 0: the site's own icon, -1: picture from the gallery, 1..n: first letter in that colour. */
@Composable
internal fun SiteIcon(site: Site, size: Int = 56) {
    val image = remember(site.icon) {
        if (site.icon.length < 2) null
        else runCatching { decodeScaled(Base64.decode(site.icon, Base64.NO_WRAP), 256) }.getOrNull()
    }
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (image != null && site.color == -1) Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (image != null) Image(image.asImageBitmap(), null, Modifier.size((size / 2 + 4).dp).clip(RoundedCornerShape(6.dp)))
        else Text(
            site.title.take(1).uppercase(), style = MaterialTheme.typography.titleLarge,
            color = if (site.color <= 0) MaterialTheme.colorScheme.primary else ACCENTS[(site.color - 1) % ACCENTS.size]
        )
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
    val pick = rememberImagePicker(256) { site = site.copy(icon = Base64.encodeToString(it, Base64.NO_WRAP), color = -1) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { SiteIcon(site) },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Logo")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = site.color == 0, label = { Text("Auto") },
                        onClick = { site = site.copy(icon = "", color = 0) }
                    )
                    FilterChip(
                        selected = site.color == -1, label = { Text("Gallery") },
                        leadingIcon = { Icon(Icons.Filled.Image, null) }, onClick = pick
                    )
                    FilterChip(
                        selected = site.color > 0, label = { Text("Letter") },
                        onClick = { site = site.copy(icon = "", color = if (site.color > 0) site.color % ACCENTS.size + 1 else 1) }
                    )
                }
                OutlinedTextField(
                    site.title, { site = site.copy(title = it) }, label = { Text("Name") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Edit, null) }
                )
                OutlinedTextField(
                    site.url, { site = site.copy(url = it) }, label = { Text("Address") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Link, null) }
                )
                if (onDelete != null) TextButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error)
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (site.title.isNotBlank() && site.url.isNotBlank()) {
                    val url = toUrl(site.url, engine)
                    // A new address needs a new automatic logo.
                    val icon = if (site.color == 0 && url != start.url) "" else site.icon
                    onSave(site.copy(title = site.title.trim(), url = url, icon = icon))
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
