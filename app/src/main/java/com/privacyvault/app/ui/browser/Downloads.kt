package com.privacyvault.app.ui.browser

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.privacyvault.app.ui.util.findActivity
import com.privacyvault.app.domain.Category
import com.privacyvault.app.security.BiometricHelper
import com.privacyvault.app.ui.components.PinField
import com.privacyvault.app.ui.media.VideoPlayerScreen
import com.privacyvault.app.ui.util.vaultApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Downloads alag space mein: main vault ki lists aur backup mein nahi aate. */
private const val SPACE = 2

/** File ko vault mein encrypted save karta hai. Sirf https. */
internal suspend fun downloadToVault(ctx: Context, url: String, userAgent: String, wifiOnly: Boolean): String =
    withContext(Dispatchers.IO) {
        val host = Uri.parse(url).host.orEmpty()
        if (!url.startsWith("https://")) return@withContext "Only secure (https) files can be downloaded"
        if (listOf("youtube.com", "youtu.be", "googlevideo.com").any { host == it || host.endsWith(".$it") })
            return@withContext "Downloading from YouTube is not supported"
        val net = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (wifiOnly && net.isActiveNetworkMetered) return@withContext "Connect to Wi-Fi to download"
        val dir = File(ctx.cacheDir, "dl").apply { mkdirs() }
        var file: File? = null
        try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", userAgent)
            CookieManager.getInstance().getCookie(url)?.let { conn.setRequestProperty("Cookie", it) }
            if (conn.responseCode != 200) return@withContext "Download failed (${conn.responseCode})"
            val name = URLUtil.guessFileName(url, conn.getHeaderField("Content-Disposition"), conn.contentType)
            file = File(dir, name)
            conn.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
            val video = conn.contentType.orEmpty().startsWith("video/") || name.endsWith(".mp4") || name.endsWith(".webm")
            val ok = ctx.vaultApp().container.repo.importUri(
                Uri.fromFile(file), SPACE, if (video) Category.MEDIA else Category.DOCS,
                name, if (video) "video/mp4" else conn.contentType
            )
            if (ok) "Saved to Downloads: $name" else "Could not save the file"
        } catch (e: java.io.IOException) {
            "Download failed"
        } finally {
            file?.delete()
        }
    }

private fun hashPin(pin: String, salt: ByteArray): String = Base64.encodeToString(
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 20_000, 256)).encoded,
    Base64.NO_WRAP
)

@Composable
internal fun DownloadsPanel(store: Store) {
    val ctx = LocalContext.current
    val container = ctx.vaultApp().container
    val repo = container.repo
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(store.prefs.getString("dl_pin", null)) }
    var unlocked by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var forgot by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf<String?>(null) }
    val lockOn = store.flag("dl_lock", true)

    if (lockOn && !unlocked) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val create = saved == null || forgot
            Text(if (create) "Set a download PIN" else "Downloads are locked", style = MaterialTheme.typography.titleLarge)
            if (forgot) {
                Text(container.prefs.question())
                OutlinedTextField(answer, { answer = it }, label = { Text("Answer") }, singleLine = true)
            }
            PinField(pin, if (create) "New PIN (4–6 digits)" else "Download PIN", { pin = it })
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Button(onClick = {
                error = ""
                if (create) {
                    if (forgot && !container.prefs.verifyAnswer(answer)) error = "Wrong answer"
                    else if (pin.length !in 4..6) error = "PIN must be 4–6 digits"
                    else {
                        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                        val value = Base64.encodeToString(salt, Base64.NO_WRAP) + ":" + hashPin(pin, salt)
                        store.prefs.edit().putString("dl_pin", value).apply()
                        saved = value
                        unlocked = true
                    }
                } else {
                    val (salt, hash) = saved!!.split(":")
                    if (hashPin(pin, Base64.decode(salt, Base64.NO_WRAP)) == hash) unlocked = true else error = "Wrong PIN"
                }
                pin = ""
            }) { Text(if (create) "Save PIN" else "Unlock") }
            if (!create) {
                if (BiometricHelper.isAvailable(ctx)) OutlinedButton(onClick = {
                    ctx.findActivity()?.let { BiometricHelper.authenticate(it) { unlocked = true } }
                }) { Text("Use fingerprint or face") }
                TextButton(onClick = { forgot = true; error = "" }) { Text("Forgot PIN?") }
            }
        }
        return
    }

    playing?.let { id ->
        VideoPlayerScreen(id = id, onBack = { playing = null }, space = SPACE)
        return
    }

    val videos by remember { repo.files(SPACE, Category.MEDIA) }.collectAsState(emptyList())
    val others by remember { repo.files(SPACE, Category.DOCS) }.collectAsState(emptyList())
    val all = videos + others

    LaunchedEffect(Unit) {
        val days = store.prefs.getInt("dl_days", 0)
        if (days > 0) {
            val before = System.currentTimeMillis() - days * 86_400_000L
            (repo.files(SPACE, Category.MEDIA).first() + repo.files(SPACE, Category.DOCS).first())
                .filter { it.addedAt < before }.forEach { repo.deleteNow(it.id) }
        }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(if (all.isEmpty()) "No downloads yet" else "Downloads", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
        }
        items(all) { f ->
            ListItem(
                headlineContent = { Text(f.name) },
                supportingContent = { Text(if (f.isVideo) "Tap to play" else "Tap to save a copy to Downloads/Hidex") },
                trailingContent = {
                    IconButton(onClick = { scope.launch { repo.deleteNow(f.id) } }) { Icon(Icons.Filled.Delete, "Delete") }
                },
                modifier = Modifier.clickable {
                    if (f.isVideo) playing = f.id
                    else scope.launch {
                        val ok = repo.exportFile(f)
                        Toast.makeText(ctx, if (ok) "Saved to Downloads/Hidex" else "Could not save", Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }
}
