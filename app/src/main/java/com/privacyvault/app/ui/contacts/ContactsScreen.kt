package com.privacyvault.app.ui.contacts

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privacyvault.app.domain.PrivateContact
import com.privacyvault.app.ui.components.EmptyState
import com.privacyvault.app.ui.components.MessageEffect
import com.privacyvault.app.ui.components.PickDialog
import com.privacyvault.app.ui.components.SearchField
import com.privacyvault.app.ui.components.VaultTopBar
import com.privacyvault.app.ui.util.appViewModel
import com.privacyvault.app.ui.util.armGuard
import kotlin.math.abs

private fun dial(ctx: Context, number: String, direct: Boolean) {
    ctx.armGuard()
    val action = if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL
    ctx.startActivity(Intent(action, Uri.parse("tel:" + Uri.encode(number))))
}

private fun sms(ctx: Context, number: String) {
    ctx.armGuard()
    ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))))
}

private fun mail(ctx: Context, address: String) {
    ctx.armGuard()
    ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(address))))
}

private fun avatarColor(name: String): Color =
    Color.hsv((abs(name.hashCode()) % 360).toFloat(), 0.45f, 0.78f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactsScreen(onBack: () -> Unit) {
    val vm = appViewModel<ContactsViewModel>()
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val onlyFav by vm.onlyFavorites.collectAsStateWithLifecycle()
    val mode by vm.viewMode.collectAsStateWithLifecycle()
    var viewPopup by remember { mutableStateOf(false) }
    if (viewPopup) PickDialog("View", listOf(0 to "Grid", 1 to "List"), mode, { vm.setView(it) }, { viewPopup = false })
    val message by vm.message.collectAsStateWithLifecycle()
    val pendingDelete by vm.pendingPhonebookDelete.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var editing by remember { mutableStateOf<PrivateContact?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var pendingCall by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<Long?>(null) }

    MessageEffect(message, snackbar) { vm.clearMessage() }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        if (uri != null) vm.importFromPhonebook(uri)
    }
    val readPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            ctx.armGuard()
            pick.launch(null)
        } else vm.say("Contacts permission is needed to import from your phonebook")
    }
    val callPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pendingCall?.let { dial(ctx, it, granted) }
        pendingCall = null
    }
    val writePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val u = pendingDelete
        if (granted && u != null) vm.deleteFromPhonebook(u)
        else {
            vm.keepInPhonebook()
            if (!granted) vm.say("Permission denied: the original contact was kept")
        }
    }

    fun startImport() {
        ctx.armGuard()
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            pick.launch(null)
        } else {
            readPerm.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    fun call(number: String) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            dial(ctx, number, true)
        } else {
            pendingCall = number
            ctx.armGuard()
            callPerm.launch(Manifest.permission.CALL_PHONE)
        }
    }

    // flat list: section headers (String) and contacts, favorites first, then A–Z
    val flat: List<Any> = remember(contacts) {
        val out = mutableListOf<Any>()
        val favs = contacts.filter { it.favorite }
        if (favs.isNotEmpty()) {
            out += "★ Favorites"
            out.addAll(favs)
        }
        val rest = contacts.filter { !it.favorite }
        val groups = rest.groupBy { it.name.firstOrNull()?.uppercaseChar()?.takeIf { ch -> ch.isLetter() }?.toString() ?: "#" }
        groups.toSortedMap().forEach { (letter, list) ->
            out += letter
            out.addAll(list)
        }
        out
    }

    @Composable
    fun ContactMenu(c: PrivateContact) {
        DropdownMenu(expanded = menuFor == c.id, onDismissRequest = { menuFor = null }) {
            DropdownMenuItem(
                text = { Text(if (c.favorite) "Remove favorite" else "Add to favorites") },
                leadingIcon = { Icon(if (c.favorite) Icons.Filled.StarBorder else Icons.Filled.Star, null) },
                onClick = { menuFor = null; vm.toggleFavorite(c) }
            )
            DropdownMenuItem(
                text = { Text("Edit") }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                onClick = { menuFor = null; editing = c }
            )
            DropdownMenuItem(
                text = { Text("Copy number") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                onClick = { menuFor = null; clipboard.setText(AnnotatedString(c.phone)); vm.say("Number copied") }
            )
            if (c.email.isNotBlank()) {
                DropdownMenuItem(
                    text = { Text("Send email") }, leadingIcon = { Icon(Icons.Filled.Email, null) },
                    onClick = { menuFor = null; mail(ctx, c.email) }
                )
            }
            DropdownMenuItem(
                text = { Text("Move to Bin") }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                onClick = { menuFor = null; vm.trash(c.id) }
            )
        }
    }

    Scaffold(
        topBar = {
            VaultTopBar("Private Contacts", onBack, actions = {
                IconButton(onClick = { viewPopup = true }) {
                    Icon(if (mode == 0) Icons.Filled.ViewList else Icons.Filled.GridView, "Change view")
                }
                IconButton(onClick = { startImport() }) { Icon(Icons.Filled.PersonAdd, "Import from phonebook") }
            })
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("New contact") }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad)) {
            SearchField(query, { vm.query.value = it }, "Search name, number or email")
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(selected = !onlyFav, onClick = { vm.onlyFavorites.value = false }, label = { Text("All") })
                }
                item {
                    FilterChip(selected = onlyFav, onClick = { vm.onlyFavorites.value = true }, label = { Text("★ Favorites") })
                }
            }
            Spacer(Modifier.height(8.dp))

            if (contacts.isEmpty()) {
                EmptyState(
                    Icons.Filled.People,
                    if (query.isNotBlank() || onlyFav) "No matches" else "No private contacts",
                    "Add a contact, or import one from your phonebook with the person icon above."
                )
            } else if (mode == 1) {
                LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                    items(flat) { entry ->
                        if (entry is String) {
                            Text(
                                entry, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        } else if (entry is PrivateContact) {
                            val c = entry
                            ListItem(
                                leadingContent = { Avatar(c.name, 44) },
                                headlineContent = { Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text(listOf(c.phone, c.email).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingContent = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { call(c.phone) }) { Icon(Icons.Filled.Call, "Call") }
                                        IconButton(onClick = { sms(ctx, c.phone) }) { Icon(Icons.Filled.Sms, "Message") }
                                        Box {
                                            IconButton(onClick = { menuFor = c.id }) { Icon(Icons.Filled.MoreVert, "More") }
                                            ContactMenu(c)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(flat, span = { GridItemSpan(if (it is String) maxLineSpan else 1) }) { entry ->
                        if (entry is String) {
                            Text(entry, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                        } else if (entry is PrivateContact) {
                            val c = entry
                            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        if (c.favorite) Icon(Icons.Filled.Star, null, tint = Color(0xFFFFC107), modifier = Modifier.size(18.dp))
                                        Box { ContactMenu(c) }
                                    }
                                    Avatar(c.name, 56)
                                    Spacer(Modifier.height(8.dp))
                                    Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                    Text(c.phone, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row {
                                        IconButton(onClick = { call(c.phone) }) { Icon(Icons.Filled.Call, "Call") }
                                        IconButton(onClick = { sms(ctx, c.phone) }) { Icon(Icons.Filled.Sms, "Message") }
                                        IconButton(onClick = { menuFor = c.id }) { Icon(Icons.Filled.MoreVert, "More") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) ContactDialog(null, { n, p, e -> vm.save(0L, n, p, e) }) { showAdd = false }
    editing?.let { e -> ContactDialog(e, { n, p, em -> vm.save(e.id, n, p, em) }) { editing = null } }

    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { vm.keepInPhonebook() },
            title = { Text("Remove from phonebook?") },
            text = { Text("The contact is now stored privately in the vault. Remove the visible copy from your phone's contacts too?") },
            confirmButton = {
                TextButton(onClick = {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                        pendingDelete?.let { vm.deleteFromPhonebook(it) }
                    } else {
                        ctx.armGuard()
                        writePerm.launch(Manifest.permission.WRITE_CONTACTS)
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { vm.keepInPhonebook() }) { Text("Keep") } }
        )
    }
}

@Composable
private fun Avatar(name: String, sizeDp: Int) {
    Box(Modifier.size(sizeDp.dp).background(avatarColor(name), CircleShape), contentAlignment = Alignment.Center) {
        Text(
            name.firstOrNull()?.uppercase() ?: "?",
            color = Color.White,
            style = if (sizeDp > 48) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
private fun ContactDialog(initial: PrivateContact?, onSave: (String, String, String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var phone by remember { mutableStateOf(initial?.phone ?: "") }
    var email by remember { mutableStateOf(initial?.email ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New contact" else "Edit contact") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(
                    phone, { phone = it }, label = { Text("Phone number") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                )
                OutlinedTextField(
                    email, { email = it }, label = { Text("Email (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && phone.isNotBlank(),
                onClick = { onSave(name, phone, email); onDismiss() }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
