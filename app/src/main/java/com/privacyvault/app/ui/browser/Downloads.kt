@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.privacyvault.app.ui.browser

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.util.Base64
import android.webkit.URLUtil
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.privacyvault.app.domain.Category
import com.privacyvault.app.domain.VaultItem
import com.privacyvault.app.security.BiometricHelper
import com.privacyvault.app.ui.media.VideoPlayerScreen
import com.privacyvault.app.ui.util.findActivity
import com.privacyvault.app.ui.util.formatSize
import com.privacyvault.app.ui.util.vaultApp
import java.io.File
import kotlinx.coroutines.ensureActive
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Downloads alag space mein: main vault ki lists aur backup mein nahi aate. */
private const val SPACE = 2

/** File ko vault mein encrypted save karta hai. Sirf https. */
internal suspend fun downloadToVault(
    ctx: Context, url: String, userAgent: String, referer: String?, wifiOnly: Boolean,
    onProgress: (Int) -> Unit, onId: (String) -> Unit
): String =
    withContext(Dispatchers.IO) {
        if (!url.startsWith("https://")) return@withContext "Only secure (https) files can be downloaded"
        if (isBlockedHost(url) || referer?.let { isBlockedHost(it) } == true)
            return@withContext "Downloading from YouTube is not supported"
        val net = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (wifiOnly && net.isActiveNetworkMetered) return@withContext "Connect to Wi-Fi to download"
        val dir = File(ctx.cacheDir, "dl").apply { mkdirs() }
        var file: File? = null
        try {
            val name: String
            val mime: String?
            if (isPlaylist(url)) {
                val joined = downloadHls(url, userAgent, referer, dir, onProgress)
                file = joined
                name = joined.name
                mime = if (name.endsWith(".mp4")) "video/mp4" else "video/mp2t"
            } else {
                val conn = connect(url, userAgent, referer)
                name = URLUtil.guessFileName(url, conn.getHeaderField("Content-Disposition"), conn.contentType)
                val video = conn.contentType.orEmpty().startsWith("video/") || name.endsWith(".mp4") || name.endsWith(".webm")
                mime = if (!video) conn.contentType else if (name.endsWith(".webm")) "video/webm" else "video/mp4"
                val target = File(dir, name)
                file = target
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    target.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var read = 0L
                        var shown = -1
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            read += n
                            val percent = if (total > 0) (read * 100 / total).toInt() else 0
                            if (percent != shown) { shown = percent; onProgress(percent) }
                        }
                    }
                }
            }
            val ok = ctx.vaultApp().container.repo.importUri(
                Uri.fromFile(file), SPACE, if (mime.orEmpty().startsWith("video/")) Category.MEDIA else Category.DOCS,
                name, mime, onId
            )
            if (ok) "Saved to Downloads: $name" else "Could not save the file"
        } catch (e: java.io.IOException) {
            "Download failed: ${e.message}"
        } finally {
            file?.delete()
        }
    }

private fun hashPin(pin: String, salt: ByteArray): String = Base64.encodeToString(
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 20_000, 256)).encoded,
    Base64.NO_WRAP
)

/** Which downloads are locked, and the download PIN. */
internal class DownloadLock(private val store: Store) {
    var ids by mutableStateOf(store.prefs.getStringSet("locked_ids", emptySet()).orEmpty().toSet())
        private set
    var hasPin by mutableStateOf(store.prefs.contains("dl_pin"))
        private set

    @Synchronized
    fun set(id: String, locked: Boolean) {
        ids = if (locked) ids + id else ids - id
        store.prefs.edit().putStringSet("locked_ids", ids).apply()
    }

    fun savePin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val value = Base64.encodeToString(salt, Base64.NO_WRAP) + ":" + hashPin(pin, salt)
        store.prefs.edit().putString("dl_pin", value).apply()
        hasPin = true
    }

    fun check(pin: String): Boolean {
        val saved = store.prefs.getString("dl_pin", null) ?: return false
        val (salt, hash) = saved.split(":")
        return hashPin(pin, Base64.decode(salt, Base64.NO_WRAP)) == hash
    }

    /** Old versions locked the whole Downloads screen: keep those files locked, one by one. */
    suspend fun migrate(context: Context) {
        if (store.flag("lock_v2", false)) return
        if (hasPin && store.flag("dl_lock", true)) {
            val repo = context.vaultApp().container.repo
            (repo.files(SPACE, Category.MEDIA).first() + repo.files(SPACE, Category.DOCS).first())
                .forEach { set(it.id, true) }
        }
        store.put("lock_v2", true)
    }
}

/** Full-screen number pad. Creates a PIN if there is none, otherwise asks for it. */
@Composable
internal fun PinGate(lock: DownloadLock, onCancel: () -> Unit, onOk: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.vaultApp().container.prefs
    var creating by remember { mutableStateOf(!lock.hasPin) }
    var forgot by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    fun submit() {
        error = ""
        if (pin.length !in 4..6) error = "PIN must be 4 to 6 digits"
        else if (!creating) {
            if (lock.check(pin)) onOk() else error = "Wrong PIN"
        } else if (first.isEmpty()) first = pin
        else if (first != pin) {
            error = "PINs do not match, start again"
            first = ""
        } else {
            lock.savePin(pin)
            onOk()
        }
        pin = ""
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Filled.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                if (forgot) {
                    Text(prefs.question(), style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(answer, { answer = it }, label = { Text("Answer") }, singleLine = true)
                    Button(onClick = {
                        if (prefs.verifyAnswer(answer)) {
                            forgot = false; creating = true; first = ""; pin = ""; error = ""
                        } else error = "Wrong answer"
                    }) { Text("Continue") }
                } else {
                    Text(
                        if (!creating) "Downloads locked" else if (first.isEmpty()) "Set a download PIN" else "Enter the PIN again",
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (!creating) Text("Enter your download PIN, then tap ✓", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        repeat(6) { i ->
                            Box(
                                Modifier.size(14.dp).clip(CircleShape).background(
                                    if (i < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                                )
                            )
                        }
                    }
                    listOf("123", "456", "789", "<0>").forEach { keys ->
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            keys.forEach { k ->
                                FilledTonalButton(
                                    onClick = {
                                        when (k) {
                                            '<' -> pin = pin.dropLast(1)
                                            '>' -> submit()
                                            else -> if (pin.length < 6) pin += k
                                        }
                                    },
                                    modifier = Modifier.size(68.dp), shape = CircleShape,
                                    contentPadding = PaddingValues(0.dp)
                                ) {
                                    Text(if (k == '<') "⌫" else if (k == '>') "✓" else k.toString(), style = MaterialTheme.typography.titleLarge)
                                }
                            }
                        }
                    }
                    if (!creating) {
                        if (BiometricHelper.isAvailable(ctx)) OutlinedButton(onClick = {
                            ctx.findActivity()?.let { BiometricHelper.authenticate(it, onOk) }
                        }) { Text("Use fingerprint or face") }
                        TextButton(onClick = { forgot = true; error = "" }) { Text("Forgot PIN?") }
                    }
                }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
    }
}

/** Quality + lock choice shown before a download. */
@Composable
internal fun DownloadSheet(
    sources: List<Pair<String, String>>,
    lockByDefault: Boolean,
    onDismiss: () -> Unit,
    onDownload: (url: String, locked: Boolean) -> Unit
) {
    var chosen by remember(sources) { mutableIntStateOf(0) }
    var locked by remember { mutableStateOf(lockByDefault) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val isFile = sources.firstOrNull()?.first == "File"
            Text(if (isFile) "Download file" else "Download video", style = MaterialTheme.typography.titleLarge)
            sources.forEachIndexed { i, (label, _) ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .border(
                            2.dp,
                            if (chosen == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(16.dp)
                        )
                        .clickable { chosen = i }.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(chosen == i, { chosen = i })
                    Text(label, maxLines = 1)
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(if (isFile) "Lock this file" else "Lock this video")
                        Text("PIN or fingerprint needed, name stays hidden", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(locked, { locked = it })
                }
            }
            Button(onClick = { sources.getOrNull(chosen)?.let { onDownload(it.second, locked) } }, modifier = Modifier.fillMaxWidth()) {
                Text("Download")
            }
            Text("Download only files you have the right to save.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Thumb(item: VaultItem, locked: Boolean) {
    val repo = LocalContext.current.vaultApp().container.repo
    val bitmap by produceState<android.graphics.Bitmap?>(null, item.id, locked) {
        value = if (locked || !item.hasThumb) null else repo.thumbnail(item.id)
    }
    Box(
        Modifier.size(width = 80.dp, height = 54.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val b = bitmap
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(if (locked) Icons.Filled.Lock else if (item.isVideo) Icons.Filled.PlayArrow else Icons.Filled.Description, null)
    }
}

@Composable
internal fun DownloadsPanel(store: Store, lock: DownloadLock) {
    val ctx = LocalContext.current
    val repo = ctx.vaultApp().container.repo
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf("All") }
    var playing by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<VaultItem?>(null) }
    var renaming by remember { mutableStateOf<VaultItem?>(null) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }

    playing?.let { id ->
        BackHandler { playing = null }
        VideoPlayerScreen(id = id, onBack = { playing = null }, space = SPACE, hidden = lock.ids)
        return
    }

    val videos by remember { repo.files(SPACE, Category.MEDIA) }.collectAsState(emptyList())
    val others by remember { repo.files(SPACE, Category.DOCS) }.collectAsState(emptyList())
    val all = (videos + others).sortedByDescending { it.addedAt }
    val shown = all.filter {
        when (filter) {
            "Videos" -> it.isVideo
            "Files" -> !it.isVideo
            "Locked" -> it.id in lock.ids
            else -> true
        }
    }

    LaunchedEffect(Unit) {
        val days = store.int("dl_days", 0)
        if (days > 0) {
            val before = System.currentTimeMillis() - days * 86_400_000L
            (repo.files(SPACE, Category.MEDIA).first() + repo.files(SPACE, Category.DOCS).first())
                .filter { it.addedAt < before }.forEach { repo.deleteNow(it.id); lock.set(it.id, false) }
        }
    }

    fun toast(message: String) = Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()

    /** Locked files ask for the PIN before anything is done with them. */
    fun guarded(item: VaultItem, action: () -> Unit) {
        if (item.id in lock.ids) pending = action else action()
    }

    fun save(item: VaultItem) {
        scope.launch { toast(if (repo.exportFile(item)) "Saved to Downloads/Hidex" else "Could not save") }
    }

    fun openItem(item: VaultItem) = guarded(item) { if (item.isVideo) playing = item.id else save(item) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(if (all.isEmpty()) "No downloads yet" else "Downloads", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "All" to Icons.Filled.Apps, "Videos" to Icons.Filled.VideoLibrary,
                    "Files" to Icons.Filled.Description, "Locked" to Icons.Filled.Lock
                ).forEach { (name, icon) ->
                    FilterChip(
                        selected = filter == name, onClick = { filter = name }, label = { Text(name) },
                        leadingIcon = { Icon(icon, null, Modifier.size(16.dp)) }
                    )
                }
            }
        }
        items(shown, key = { it.id }) { f ->
            val locked = f.id in lock.ids
            Group {
                ListItem(
                    leadingContent = { Thumb(f, locked) },
                    headlineContent = { Text(if (locked) (if (f.isVideo) "Locked video" else "Locked file") else f.name, maxLines = 2) },
                    supportingContent = { Text(formatSize(f.size)) },
                    trailingContent = { IconButton(onClick = { menuFor = f }) { Icon(Icons.Filled.MoreVert, "Options") } },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { openItem(f) }
                )
            }
        }
    }

    menuFor?.let { f ->
        val locked = f.id in lock.ids
        @Composable
        fun option(icon: ImageVector, label: String, onClick: () -> Unit) =
            Option(icon, label) { menuFor = null; onClick() }

        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Column(Modifier.navigationBarsPadding()) {
                Group {
                    if (locked) option(Icons.Filled.LockOpen, "Unlock this file") { pending = { lock.set(f.id, false) } }
                    else option(Icons.Filled.Lock, "Lock this file") {
                        if (lock.hasPin) lock.set(f.id, true) else pending = { lock.set(f.id, true) }
                    }
                    option(Icons.Filled.Edit, "Rename") { guarded(f) { renaming = f } }
                    option(Icons.Filled.SaveAlt, "Save to phone") { guarded(f) { save(f) } }
                    option(Icons.Filled.Delete, "Delete") { guarded(f) { scope.launch { repo.deleteNow(f.id); lock.set(f.id, false) } } }
                }
            }
        }
    }

    renaming?.let { f ->
        var name by remember(f.id) { mutableStateOf(f.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    var clean = name.trim().replace('/', '_')
                    // The video player needs the extension, so keep it.
                    val ext = f.name.substringAfterLast('.', "")
                    if (ext.isNotEmpty() && !clean.endsWith(".$ext", true)) clean += ".$ext"
                    if (name.isNotBlank()) scope.launch { repo.renameFile(f.id, clean) }
                    renaming = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } }
        )
    }

    pending?.let { action ->
        PinGate(lock, onCancel = { pending = null }) {
            pending = null
            action()
        }
    }
}
