package com.privacyvault.app.ui.media

import android.content.Context
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import android.net.Uri
import java.io.File
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privacyvault.app.domain.VaultItem
import com.privacyvault.app.ui.components.BusyOverlay
import com.privacyvault.app.ui.components.EmptyState
import com.privacyvault.app.ui.components.MessageEffect
import com.privacyvault.app.ui.components.OriginalsDeleteDialog
import com.privacyvault.app.ui.components.PickDialog
import com.privacyvault.app.ui.components.SearchField
import com.privacyvault.app.ui.components.VaultThumb
import com.privacyvault.app.ui.components.VaultTopBar
import com.privacyvault.app.ui.util.appViewModel
import com.privacyvault.app.ui.util.armGuard
import com.privacyvault.app.ui.util.formatDate
import com.privacyvault.app.ui.util.formatSize

/** OpenMultipleDocuments, but also asks for write access so the originals can be deleted after import. */
class OpenMultipleWithWrite : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
}

@Composable
fun MediaScreen(onBack: () -> Unit, onOpen: (VaultItem) -> Unit) {
    val vm = appViewModel<PhotosViewModel>()
    FileBrowserScreen(vm, "Photos & Videos", onBack, onOpen)
}

/**
 * One browser used for both "Photos & Videos" and "Documents & Files":
 * search, filter chips, sort, grid/list toggle, multi-select (long-press), favorites, export, Bin with Undo.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FileBrowserScreen(vm: FilesViewModel, title: String, onBack: () -> Unit, onOpen: (VaultItem) -> Unit) {
    val ctx = LocalContext.current
    val items by vm.items.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val mode by vm.viewMode.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val canUndo by vm.canUndo.collectAsStateWithLifecycle()
    val pending by vm.pendingOriginals.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var sortMenu by remember { mutableStateOf(false) }
    var viewPopup by remember { mutableStateOf(false) }
    var importMenu by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<VaultItem?>(null) }
    var renaming by remember { mutableStateOf<VaultItem?>(null) }
    val selecting = selected.isNotEmpty()

    val picker = rememberLauncherForActivityResult(OpenMultipleWithWrite()) { uris -> vm.importUris(uris) }
    // Gallery-style picker (photo grid with albums) instead of the Files app
    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        vm.importUris(uris)
    }
    MessageEffect(message, snackbar, if (canUndo) "Undo" else null, { vm.undo() }) { vm.clearMessage() }
    BackHandler(enabled = selecting) { vm.clearSelection() }

    // ---- private camera: capture straight into the vault; the temp file is deleted right after import ----
    var camFile by remember { mutableStateOf<File?>(null) }
    var camUri by remember { mutableStateOf<Uri?>(null) }
    var pendingVideo by remember { mutableStateOf(false) }
    var camMenu by remember { mutableStateOf(false) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        val f = camFile
        if (ok && u != null && f != null) vm.importCaptured(u, f) else f?.delete()
    }
    val takeVideo = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val u = camUri
        val f = camFile
        if (ok && u != null && f != null) vm.importCaptured(u, f) else f?.delete()
    }
    fun launchCapture(video: Boolean) {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "cap_${System.currentTimeMillis()}" + if (video) ".mp4" else ".jpg")
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        camFile = file
        camUri = uri
        ctx.armGuard()
        if (video) takeVideo.launch(uri) else takePhoto.launch(uri)
    }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCapture(pendingVideo) else vm.say("Camera permission is needed to capture")
    }
    fun startCapture(video: Boolean) {
        pendingVideo = video
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchCapture(video)
        } else {
            ctx.armGuard()
            camPerm.launch(Manifest.permission.CAMERA)
        }
    }

    val listMode = if (vm.isMedia) 3 else 1
    val cols = if (vm.isMedia) {
        when (mode) { 0 -> 4; 1 -> 3; 2 -> 2; else -> 0 }
    } else {
        if (mode == 0) 2 else 0
    }

    if (viewPopup) PickDialog(
        "View",
        if (vm.isMedia) listOf(0 to "Small grid", 1 to "Medium grid", 2 to "Large grid", 3 to "List")
        else listOf(0 to "Grid", 1 to "List"),
        mode, { vm.setView(it) }, { viewPopup = false }
    )

    fun click(item: VaultItem) {
        if (selecting) vm.toggleSelect(item.id)
        else if (vm.isMedia) onOpen(item)
        else detail = item
    }

    // ---- Import chooser: bottom sheet with Gallery / Files ----
    if (importMenu) {
        ModalBottomSheet(onDismissRequest = { importMenu = false }) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(
                    "Import from",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                ImportSourceRow(
                    icon = Icons.Filled.PhotoLibrary,
                    title = "Gallery",
                    subtitle = "Photos & videos, album wise"
                ) {
                    importMenu = false
                    ctx.armGuard()
                    galleryPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                }
                ImportSourceRow(
                    icon = Icons.Filled.Folder,
                    title = "Files",
                    subtitle = "Browse folders, Downloads, SD card"
                ) {
                    importMenu = false
                    ctx.armGuard()
                    picker.launch(arrayOf("image/*", "video/*"))
                }
            }
        }
    }

    Scaffold(
        topBar = {
            if (selecting) {
                TopAppBar(
                    title = { Text("${selected.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = { vm.clearSelection() }) { Icon(Icons.Filled.Close, "Cancel") }
                    },
                    actions = {
                        IconButton(onClick = { vm.selectAll() }) { Icon(Icons.Filled.SelectAll, "Select all") }
                        IconButton(onClick = { vm.favoriteSelected() }) { Icon(Icons.Filled.Star, "Favorite") }
                        IconButton(onClick = { vm.exportSelected() }) { Icon(Icons.Filled.FileDownload, "Export") }
                        IconButton(onClick = { vm.trashSelected() }) { Icon(Icons.Filled.Delete, "Move to Bin") }
                    }
                )
            } else {
                VaultTopBar(title, onBack, actions = {
                    if (vm.isMedia) {
                        IconButton(onClick = { camMenu = true }) { Icon(Icons.Filled.PhotoCamera, "Private camera") }
                        DropdownMenu(expanded = camMenu, onDismissRequest = { camMenu = false }) {
                            DropdownMenuItem(text = { Text("Take photo (saved only in vault)") }, onClick = { camMenu = false; startCapture(false) })
                            DropdownMenuItem(text = { Text("Record video (saved only in vault)") }, onClick = { camMenu = false; startCapture(true) })
                        }
                    }
                    IconButton(onClick = { viewPopup = true }) {
                        Icon(if (mode == listMode) Icons.Filled.ViewList else Icons.Filled.GridView, "Change view")
                    }
                    IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort") }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        SortMode.values().forEach { m ->
                            DropdownMenuItem(
                                text = { Text(if (m == sort) "✓ ${m.label}" else m.label) },
                                onClick = { vm.sort.value = m; sortMenu = false }
                            )
                        }
                    }
                })
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (!selecting) {
                ExtendedFloatingActionButton(
                    onClick = {
                        if (vm.isMedia) {
                            importMenu = true
                        } else {
                            ctx.armGuard()
                            picker.launch(arrayOf("*/*"))
                        }
                    },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text(if (vm.isMedia) "Import" else "Add files") }
                )
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad)) {
            SearchField(query, { vm.query.value = it }, if (vm.isMedia) "Search photos & videos" else "Search files")
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(vm.filters) { f ->
                    FilterChip(selected = f == filter, onClick = { vm.filter.value = f }, label = { Text(f.label) })
                }
            }
            Spacer(Modifier.height(8.dp))

            if (items.isEmpty()) {
                val filtered = query.isNotBlank() || filter != FileFilter.ALL
                EmptyState(
                    if (vm.isMedia) Icons.Filled.Image else Icons.Filled.Description,
                    if (filtered) "Nothing found" else if (vm.isMedia) "No photos or videos yet" else "No files hidden yet",
                    if (filtered) "Try another search or filter."
                    else if (vm.isMedia) "Tap Import to encrypt media from your gallery into the vault."
                    else "PDFs, ZIPs, APKs, Word files, audio — any file type can be encrypted here."
                )
            } else if (cols == 0) {
                LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                    items(items, key = { it.id }) { item ->
                        val isSel = item.id in selected
                        ListItem(
                            modifier = Modifier.combinedClickable(
                                onClick = { click(item) },
                                onLongClick = { vm.toggleSelect(item.id) }
                            ),
                            colors = ListItemDefaults.colors(
                                containerColor = if (isSel) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface
                            ),
                            leadingContent = {
                                if (vm.isMedia) {
                                    VaultThumb(
                                        item.id, item.isVideo, item.hasThumb,
                                        Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
                                    )
                                } else Icon(fileIcon(item.name, item.mime), null)
                            },
                            headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text("${formatSize(item.size)} · ${formatDate(item.addedAt)}") },
                            trailingContent = {
                                if (selecting) {
                                    Icon(
                                        if (isSel) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                                        tint = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                    )
                                } else if (item.favorite) {
                                    Icon(Icons.Filled.Star, "Favorite", tint = Color(0xFFFFC107))
                                }
                            }
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (vm.isMedia) 4.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (vm.isMedia) 4.dp else 10.dp)
                ) {
                    items(items, key = { it.id }) { item ->
                        val isSel = item.id in selected
                        if (vm.isMedia) {
                            val shape = RoundedCornerShape(10.dp)
                            Box(
                                Modifier.aspectRatio(1f).clip(shape)
                                    .then(if (isSel) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
                                    .combinedClickable(onClick = { click(item) }, onLongClick = { vm.toggleSelect(item.id) })
                            ) {
                                VaultThumb(item.id, item.isVideo, item.hasThumb, Modifier.fillMaxSize())
                                if (item.favorite) {
                                    Icon(
                                        Icons.Filled.Star, null, tint = Color(0xFFFFC107),
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(16.dp)
                                    )
                                }
                                if (selecting) {
                                    Icon(
                                        if (isSel) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                                        tint = if (isSel) MaterialTheme.colorScheme.primary else Color.White,
                                        modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                                    )
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                                    .combinedClickable(onClick = { click(item) }, onLongClick = { vm.toggleSelect(item.id) })
                            ) {
                                Column(Modifier.padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(fileIcon(item.name, item.mime), null, Modifier.size(32.dp))
                                        Spacer(Modifier.weight(1f))
                                        if (item.favorite) Icon(Icons.Filled.Star, null, tint = Color(0xFFFFC107), modifier = Modifier.size(18.dp))
                                        if (selecting) {
                                            Icon(
                                                if (isSel) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        formatSize(item.size), style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- file details / actions (documents) ----
    detail?.let { d ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(d.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    Text("${formatSize(d.size)} · ${d.mime}", style = MaterialTheme.typography.bodyMedium)
                    Text("Added ${formatDate(d.addedAt)}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    ActionRow(Icons.Filled.FileDownload, "Export to Downloads") { vm.export(d); detail = null }
                    ActionRow(Icons.Filled.DriveFileRenameOutline, "Rename") { renaming = d; detail = null }
                    ActionRow(
                        if (d.favorite) Icons.Filled.StarBorder else Icons.Filled.Star,
                        if (d.favorite) "Remove from favorites" else "Add to favorites"
                    ) { vm.toggleFavorite(d); detail = null }
                    ActionRow(Icons.Filled.Delete, "Move to Bin") { vm.trash(d); detail = null }
                }
            },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("Close") } }
        )
    }
    renaming?.let { r ->
        var name by remember(r.id) { mutableStateOf(r.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = { vm.rename(r, name); renaming = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } }
        )
    }

    BusyOverlay(busy)
    OriginalsDeleteDialog(pending) { vm.finishPending(it) }
}

@Composable
private fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(label) },
        modifier = Modifier.clickable(onClick = onClick)
    )
}

@Composable
private fun ImportSourceRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        },
        headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
        supportingContent = { Text(subtitle) },
        modifier = Modifier.clickable(onClick = onClick)
    )
}
