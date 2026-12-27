@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.privacyvault.app.ui.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.privacyvault.app.ui.util.armGuard
import com.privacyvault.app.ui.util.vaultApp
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val ACCENTS = listOf(
    0xFFA8C7FA, 0xFFFF7A45, 0xFFFF6B78, 0xFFFF8BD0, 0xFFB69CFF,
    0xFF7C8CFF, 0xFF4FD8C4, 0xFF81D68A, 0xFFFFD166, 0xFFC7CBD6
).map { Color(it) }

internal val WALLS: List<Pair<String, List<Color>>> = listOf(
    "Ocean" to (0xFF0E1A3C to 0xFF31548F), "Sunset" to (0xFF5B2253 to 0xFFD9653B),
    "Aurora" to (0xFF062A3A to 0xFF1F9E7A), "Forest" to (0xFF0D2B22 to 0xFF3D7A55),
    "Lavender" to (0xFF2C2350 to 0xFF8D77C9), "Rose" to (0xFF4A1330 to 0xFFC4527A),
    "Ember" to (0xFF2A0D0D to 0xFFB8432F), "Galaxy" to (0xFF0B0B2A to 0xFF5B2A86),
    "Graphite" to (0xFF15171C to 0xFF4B505C)
).map { it.first to listOf(Color(it.second.first), Color(it.second.second)) }

/** mode: 0 system, 1 light, 2 dark, 3 AMOLED. wall: 0 none, 1..9 gradient, -1 own photo. */
internal class ThemeState(private val store: Store) {
    var mode by mutableIntStateOf(store.int("th_mode", 2))
    var accent by mutableIntStateOf(store.int("th_accent", 0))
    var wall by mutableIntStateOf(store.int("th_wall", 0))
    var dim by mutableIntStateOf(store.int("th_dim", 40))
    var blur by mutableStateOf(store.flag("th_blur", false))
    var photo by mutableStateOf<Bitmap?>(null)

    fun set(m: Int = mode, a: Int = accent, w: Int = wall, d: Int = dim, b: Boolean = blur) {
        mode = m; accent = a; wall = w; dim = d; blur = b
        store.put("th_mode", m); store.put("th_accent", a); store.put("th_wall", w)
        store.put("th_dim", d); store.put("th_blur", b)
    }
}

@Composable
internal fun BrowserTheme(theme: ThemeState, content: @Composable () -> Unit) {
    val dark = when (theme.mode) {
        0 -> isSystemInDarkTheme()
        1 -> false
        else -> true
    }
    val accent = ACCENTS[theme.accent.coerceIn(0, ACCENTS.lastIndex)]
    val on = Color(0xFF10131A)
    val base = if (dark) darkColorScheme(
        primary = accent, onPrimary = on, secondaryContainer = accent.copy(alpha = .28f),
        background = Color(0xFF111318), surface = Color(0xFF111318), surfaceVariant = Color(0xFF262932),
        onBackground = Color(0xFFF1F2F6), onSurface = Color(0xFFF1F2F6), onSurfaceVariant = Color(0xFFB4B6C2)
    ) else lightColorScheme(
        primary = lerpDark(accent), onPrimary = Color.White, secondaryContainer = accent.copy(alpha = .35f),
        background = Color(0xFFF7F8FC), surface = Color(0xFFF7F8FC), surfaceVariant = Color(0xFFE6E8F0),
        onBackground = on, onSurface = on, onSurfaceVariant = Color(0xFF4A4D59)
    )
    val scheme = if (theme.mode == 3) base.copy(background = Color.Black, surface = Color.Black) else base
    MaterialTheme(colorScheme = scheme, content = content)
}

private fun lerpDark(c: Color) = Color(c.red * .5f, c.green * .5f, c.blue * .5f)

/** Gradient or photo behind the home screen. */
@Composable
internal fun Wallpaper(theme: ThemeState, modifier: Modifier) {
    val photo = theme.photo
    Box(modifier) {
        if (theme.wall == -1 && photo != null) {
            Image(
                photo.asImageBitmap(), null,
                Modifier.fillMaxSize().then(if (theme.blur) Modifier.blur(12.dp) else Modifier),
                contentScale = ContentScale.Crop
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = theme.dim / 100f)))
        } else if (theme.wall in 1..WALLS.size) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(WALLS[theme.wall - 1].second)))
        }
    }
}

internal fun decodeScaled(bytes: ByteArray, max: Int): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    var sample = 1
    while (o.outWidth / sample > max || o.outHeight / sample > max) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

private fun jpegFrom(ctx: Context, uri: Uri, max: Int): ByteArray? = runCatching {
    val raw = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
    val out = ByteArrayOutputStream()
    decodeScaled(raw, max)!!.compress(Bitmap.CompressFormat.JPEG, 85, out)
    out.toByteArray()
}.getOrNull()

internal fun wallFile(ctx: Context) = File(ctx.filesDir, "browser_wall.bin")

internal suspend fun loadWallPhoto(ctx: Context): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = ctx.vaultApp().container.crypto.decryptBytes(wallFile(ctx))
        decodeScaled(bytes, 2048)
    }.getOrNull()
}

/** Opens the gallery and returns a down-scaled JPEG of the chosen picture. */
@Composable
internal fun rememberImagePicker(max: Int, onPicked: suspend (ByteArray) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { jpegFrom(ctx, uri, max) }?.let { onPicked(it) }
        }
    }
    return {
        ctx.armGuard()
        launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemePanel(theme: ThemeState) {
    val ctx = LocalContext.current
    val pick = rememberImagePicker(1600) { bytes ->
        withContext(Dispatchers.IO) { ctx.vaultApp().container.crypto.encryptBytes(bytes, wallFile(ctx)) }
        theme.photo = decodeScaled(bytes, 2048)
        theme.set(w = -1)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Themes", style = MaterialTheme.typography.headlineSmall)
        Section("Mode", Icons.Filled.Contrast)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("System", "Light", "Dark", "AMOLED").forEachIndexed { i, name ->
                FilterChip(selected = theme.mode == i, onClick = { theme.set(m = i) }, label = { Text(name) })
            }
        }
        Section("Accent colour", Icons.Filled.Palette)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ACCENTS.forEachIndexed { i, c ->
                Box(Modifier.size(44.dp).clip(CircleShape).background(c).clickable { theme.set(a = i) }, contentAlignment = Alignment.Center) {
                    if (theme.accent == i) Icon(Icons.Filled.Check, "Selected", tint = Color.Black)
                }
            }
        }
        Section("Wallpapers", Icons.Filled.Wallpaper)
        (listOf("None" to listOf(Color(0xFF111318), Color(0xFF111318))) + WALLS).chunked(3).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEachIndexed { c, (name, colors) ->
                    val id = r * 3 + c
                    Column(Modifier.weight(1f).clickable { theme.set(w = id) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(16.dp))
                                .background(Brush.verticalGradient(colors))
                                .border(2.dp, if (theme.wall == id) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = .4f), RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center
                        ) { if (theme.wall == id) Icon(Icons.Filled.Check, "Selected", tint = Color.White) }
                        Text(name, style = MaterialTheme.typography.bodySmall)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Section("Your own theme", Icons.Filled.AddPhotoAlternate)
        OutlinedButton(onClick = pick, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.Image, null); Text("  Upload photo from gallery") }
        if (theme.wall == -1) {
            Text("Background dim: ${theme.dim}%")
            Slider(theme.dim.toFloat(), { theme.set(d = it.toInt()) }, valueRange = 0f..80f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Background blur (Android 12+)", Modifier.weight(1f))
                Switch(theme.blur, { theme.set(b = it) })
            }
        }
        TextButton(onClick = {
            wallFile(ctx).delete()
            theme.photo = null
            theme.set(2, 0, 0, 40, false)
        }) { Icon(Icons.Filled.RestartAlt, null); Text("  Reset to default") }
    }
}

@Composable
internal fun Section(text: String, icon: ImageVector? = null) = Row(verticalAlignment = Alignment.CenterVertically) {
    if (icon != null) Icon(icon, null, Modifier.padding(end = 8.dp).size(18.dp), tint = MaterialTheme.colorScheme.primary)
    Text(text, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
}
