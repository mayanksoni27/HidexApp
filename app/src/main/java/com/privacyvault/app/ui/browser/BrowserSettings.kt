@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.privacyvault.app.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

internal class BrowserSettings(private val store: Store) {
    var engine by mutableStateOf(store.prefs.getString("engine", null)?.takeIf { it in ENGINES } ?: "Brave Search")
    var suggest by mutableStateOf(store.flag("suggest", false))
    var bottomBar by mutableStateOf(store.flag("toolbar_bottom", false))
    var textZoom by mutableIntStateOf(store.int("text_zoom", 100))
    var tabGrid by mutableStateOf(store.flag("tab_grid", true))
    var blockAds by mutableStateOf(store.flag("block_ads", true))
    var thirdParty by mutableStateOf(store.flag("third_party", false))
    var clearOnClose by mutableStateOf(store.flag("clear_close", true))
    var safe by mutableStateOf(store.flag("safe", true))
    var js by mutableStateOf(store.flag("js", true))
    var lockNew by mutableStateOf(store.flag("dl_lock_new", true))
    var wifiOnly by mutableStateOf(store.flag("wifi_only", false))
    var keepHistory by mutableStateOf(store.flag("keep_history", false))
    var historyDays by mutableIntStateOf(store.int("history_days", 0))
    var dlDays by mutableIntStateOf(store.int("dl_days", 0))

    fun save() {
        listOf<Pair<String, Any>>(
            "engine" to engine, "suggest" to suggest, "toolbar_bottom" to bottomBar, "text_zoom" to textZoom,
            "tab_grid" to tabGrid, "block_ads" to blockAds, "third_party" to thirdParty, "clear_close" to clearOnClose,
            "safe" to safe, "js" to js, "dl_lock_new" to lockNew, "wifi_only" to wifiOnly, "keep_history" to keepHistory,
            "history_days" to historyDays, "dl_days" to dlDays
        ).forEach { store.put(it.first, it.second) }
    }

    fun reset() {
        engine = "Brave Search"; suggest = false; bottomBar = false; textZoom = 100; tabGrid = true
        blockAds = true; thirdParty = false; clearOnClose = true; safe = true; js = true
        lockNew = true; wifiOnly = false; keepHistory = false; historyDays = 0; dlDays = 0
        save()
    }
}

/** [apply] pushes the values into the open tabs; [clearData] and [onThemes] are screen actions. */
@Composable
internal fun SettingsPanel(s: BrowserSettings, apply: () -> Unit, clearData: () -> Unit, onThemes: () -> Unit) {
    var query by remember { mutableStateOf("") }
    fun changed() { s.save(); apply() }
    fun shows(label: String) = query.isBlank() || label.contains(query.trim(), true)

    @Composable
    fun header(text: String) {
        if (query.isBlank()) Box(Modifier.padding(start = 16.dp, top = 16.dp)) { Section(text) }
    }

    @Composable
    fun row(icon: ImageVector, label: String, sub: String = "", trailing: String = "", onClick: () -> Unit) {
        if (shows(label)) ListItem(
            leadingContent = { SettingIcon(icon) },
            headlineContent = { Text(label) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            supportingContent = if (sub.isEmpty()) null else ({ Text(sub) }),
            trailingContent = { Text(trailing) },
            modifier = Modifier.clickable { onClick() }
        )
    }

    @Composable
    fun toggle(icon: ImageVector, label: String, sub: String, value: Boolean, set: (Boolean) -> Unit) {
        if (shows(label)) ListItem(
            leadingContent = { SettingIcon(icon) },
            headlineContent = { Text(label) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            supportingContent = { Text(sub) },
            trailingContent = { Switch(value, { set(it); changed() }) }
        )
    }

    fun nextDays(d: Int) = when (d) { 0 -> 1; 1 -> 7; 7 -> 30; else -> 0 }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("Settings", Modifier.padding(16.dp), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            query, { query = it }, placeholder = { Text("Search settings") }, singleLine = true,
            shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )
        header("Search")
        Group {
        ENGINES.keys.forEach { name ->
            if (shows(name)) ListItem(
                leadingContent = { SettingIcon(Icons.Filled.Search) },
                headlineContent = { Text(name) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                trailingContent = { RadioButton(s.engine == name, null) },
                modifier = Modifier.clickable { s.engine = name; changed() }
            )
        }
        toggle(Icons.Filled.Lightbulb, "Search suggestions", "Sends what you type to the search engine", s.suggest) { s.suggest = it }
        }
        header("Appearance")
        Group {
        row(Icons.Filled.Palette, "Themes", "Colours, wallpapers, your photo") { onThemes() }
        row(Icons.Filled.VerticalAlignBottom, "Toolbar position", trailing = if (s.bottomBar) "Bottom" else "Top") { s.bottomBar = !s.bottomBar; changed() }
        row(Icons.Filled.FormatSize, "Text size", "For web pages", "${s.textZoom}%") {
            s.textZoom = when (s.textZoom) { 75 -> 100; 100 -> 125; 125 -> 150; else -> 75 }
            changed()
        }
        row(Icons.Filled.GridView, "Tab layout", trailing = if (s.tabGrid) "Grid" else "List") { s.tabGrid = !s.tabGrid; changed() }
        }
        header("Privacy and security")
        Group {
        toggle(Icons.Filled.Shield, "Block ads and trackers", "Basic list", s.blockAds) { s.blockAds = it }
        toggle(Icons.Filled.VerifiedUser, "Safe Browsing", "Warn about dangerous sites", s.safe) { s.safe = it }
        toggle(Icons.Filled.Cookie, "Third-party cookies", "Off is more private", s.thirdParty) { s.thirdParty = it }
        toggle(Icons.Filled.DeleteSweep, "Clear data on close", "Cookies, site data and cache", s.clearOnClose) { s.clearOnClose = it }
        row(Icons.Filled.CleaningServices, "Clear browsing data now", "Cookies, cache and history") { clearData() }
        row(Icons.Filled.Lock, "Always protected", "HTTPS only, pop-ups blocked, camera, mic and location blocked for websites") {}
        }
        header("Downloads and history")
        Group {
        toggle(Icons.Filled.Lock, "Lock new downloads", "Lock switch starts on when you download", s.lockNew) { s.lockNew = it }
        toggle(Icons.Filled.Wifi, "Download on Wi-Fi only", "Save mobile data", s.wifiOnly) { s.wifiOnly = it }
        toggle(Icons.Filled.History, "Keep history", "Save history after the browser closes", s.keepHistory) { s.keepHistory = it }
        row(Icons.Filled.Schedule, "Delete history", trailing = if (s.historyDays > 0) "After ${s.historyDays} day(s)" else if (s.keepHistory) "Never" else "On close") {
            s.historyDays = nextDays(s.historyDays); changed()
        }
        row(Icons.Filled.Delete, "Delete downloads", trailing = if (s.dlDays > 0) "After ${s.dlDays} day(s)" else "Never") {
            s.dlDays = nextDays(s.dlDays); changed()
        }
        }
        header("Advanced")
        Group {
        toggle(Icons.Filled.Code, "JavaScript", "Needed by most websites", s.js) { s.js = it }
        row(Icons.Filled.RestartAlt, "Reset settings", "Locked files stay locked") { s.reset(); apply() }
        row(Icons.Filled.Info, "About", "Hidex Private Browser, built on Android WebView") {}
        }
        Spacer(Modifier.height(24.dp))
    }
}
