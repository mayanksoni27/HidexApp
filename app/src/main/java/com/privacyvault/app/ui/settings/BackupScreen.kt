package com.privacyvault.app.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privacyvault.app.data.backup.DriveBackupInfo
import com.privacyvault.app.ui.components.HeroCard
import com.privacyvault.app.ui.components.VaultTopBar
import com.privacyvault.app.ui.util.appViewModel
import com.privacyvault.app.ui.util.armGuard
import com.privacyvault.app.ui.util.formatDate
import com.privacyvault.app.ui.util.formatSize

/**
 * Encrypted backup & restore. One backup file, locked with a password you choose (AES-256), can be saved to a phone
 * folder, to your own Google Drive, and/or shared as a file. Switch on the places you want.
 */
@Composable
fun BackupScreen(onBack: () -> Unit) {
    val vm = appViewModel<BackupViewModel>()
    val ctx = LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val lastBackup by vm.lastBackup.collectAsStateWithLifecycle()
    val toFolder by vm.toFolder.collectAsStateWithLifecycle()
    val toDrive by vm.toDrive.collectAsStateWithLifecycle()
    val toShare by vm.toShare.collectAsStateWithLifecycle()
    val folderUri by vm.folderUri.collectAsStateWithLifecycle()
    val consent by vm.driveConsent.collectAsStateWithLifecycle()
    val shareFile by vm.shareFile.collectAsStateWithLifecycle()
    val driveList by vm.driveBackups.collectAsStateWithLifecycle()
    val askBackup by vm.askBackup.collectAsStateWithLifecycle()

    var showCreate by remember { mutableStateOf(false) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var driveChoice by remember { mutableStateOf<DriveBackupInfo?>(null) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setFolder(uri)
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreUri = uri
    }
    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        vm.onConsentResult(res.resultCode, res.data)
    }

    // Google's consent screen (needed once, the first time Drive is used)
    LaunchedEffect(consent) {
        consent?.let { pi ->
            ctx.armGuard()
            consentLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            vm.consentShown()
        }
    }

    // Google Drive was just connected: go straight to the backup password dialog so the backup starts right away
    LaunchedEffect(askBackup) {
        if (askBackup) {
            showCreate = true
            vm.backupAsked()
        }
    }

    // "Share a file": hand the finished backup to the system share sheet
    LaunchedEffect(shareFile) {
        shareFile?.let { f ->
            try {
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, f.name)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.armGuard()
                ctx.startActivity(Intent.createChooser(send, "Send backup file"))
            } catch (e: Exception) {
                Toast.makeText(ctx, "Could not open the share sheet", Toast.LENGTH_SHORT).show()
            }
            vm.shareShown()
        }
    }

    val places = buildList {
        if (toFolder && folderUri != null) add("Phone folder")
        if (toDrive) add("Google Drive")
        if (toShare) add("Share a file")
    }

    Scaffold(topBar = { VaultTopBar("Backup & restore", onBack) }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            HeroCard(
                icon = Icons.Filled.Shield,
                title = "Encrypted backup",
                subtitle = if (lastBackup == 0L) "No backup yet. Make your first one below."
                else "Last backup: ${formatDate(lastBackup)}",
                footer = {
                    Text(
                        if (places.isEmpty()) "Saves to: nowhere yet. Switch on a place below."
                        else "Saves to: " + places.joinToString("  •  "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            )

            Text("Where to save", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Switch on one or more places. Backup now saves the same locked file to every place you switch on.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            DestinationCard(
                icon = Icons.Filled.Folder,
                title = "Phone folder",
                subtitle = vm.folderLabel() ?: "Choose a folder, for example Documents/Hidex. A folder that a cloud app syncs gets copied to the cloud too.",
                checked = toFolder && folderUri != null,
                enabled = !busy,
                onCheckedChange = { on ->
                    if (on && folderUri == null) {
                        ctx.armGuard()
                        folderPicker.launch(null)
                    } else vm.setToFolder(on)
                },
                actionLabel = if (folderUri != null) "Change folder" else null,
                onAction = { ctx.armGuard(); folderPicker.launch(null) }
            )
            DestinationCard(
                icon = Icons.Filled.Cloud,
                title = "Google Drive",
                subtitle = if (toDrive) "Connected. Saved in a private Hidex folder in your Drive; only Hidex can open it. Keeps the newest 5."
                else "Sign in with Google to keep your backup in your own Drive. Restore on a new phone with the same account.",
                checked = toDrive,
                enabled = !busy,
                onCheckedChange = { on -> if (on) vm.connectDrive() else vm.setToDrive(false) }
            )
            DestinationCard(
                icon = Icons.Filled.Share,
                title = "Share a file",
                subtitle = "Opens the share sheet so you can send the file to a PC, SD card, Telegram, WhatsApp or email.",
                checked = toShare,
                enabled = !busy,
                onCheckedChange = { vm.setToShare(it) }
            )

            Text("What is in a backup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Included: all photos, videos and documents, plus notes, private contacts and links, with their names, dates and favorites.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "Not included: the decoy vault, your PIN and app settings. Set these up again after restoring on a new phone.",
                style = MaterialTheme.typography.bodyMedium
            )

            Text("How it stays private", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Your vault is locked again with your backup password (AES-256) on this phone, before the file goes anywhere. " +
                    "Your storage, Google and any app you share it with only ever see an unreadable file. " +
                    "Hidex can only open its own hidden folder in Google Drive; it cannot see your other Drive files.",
                style = MaterialTheme.typography.bodyMedium
            )

            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Do not lose your backup password",
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        "Hidex does not store it anywhere. If you forget it, nobody, not even the developer, can open the backup. Write it down and keep it safe.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            if (busy) {
                Text(status.ifEmpty { "Working…" } + "  Keep the app open.", style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }

            Button(
                onClick = { showCreate = true }, enabled = !busy && places.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Icon(Icons.Filled.CloudUpload, null)
                Spacer(Modifier.size(8.dp))
                Text("Backup now")
            }

            Text("Restore", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Restoring adds what is missing. Items already in your vault are never overwritten or duplicated.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = {
                    ctx.armGuard()
                    restoreLauncher.launch(arrayOf("*/*"))
                },
                enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Icon(Icons.Filled.Restore, null)
                Spacer(Modifier.size(8.dp))
                Text("Restore from a file")
            }
            OutlinedButton(
                onClick = { vm.loadDriveBackups() },
                enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Icon(Icons.Filled.CloudDownload, null)
                Spacer(Modifier.size(8.dp))
                Text("Restore from Google Drive")
            }
        }
    }

    if (showCreate) {
        var pw by remember { mutableStateOf("") }
        var pw2 by remember { mutableStateOf("") }
        val error = when {
            pw.isNotEmpty() && pw.length < 6 -> "Use at least 6 characters"
            pw2.isNotEmpty() && pw != pw2 -> "Passwords don't match"
            else -> null
        }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Backup password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Choose a password for this backup. You will need it to restore. Saving to: " + places.joinToString(", ") + ".",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    PasswordField(pw, "Password") { pw = it }
                    PasswordField(pw2, "Confirm password") { pw2 = it }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pw.length >= 6 && pw == pw2,
                    onClick = {
                        showCreate = false
                        vm.backup(pw)
                    }
                ) { Text("Start backup") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }

    restoreUri?.let { uri ->
        PasswordPrompt(
            title = "Restore backup",
            body = "Enter the password you chose when you made this backup. Existing items are kept; nothing is overwritten.",
            onConfirm = { restoreUri = null; vm.restore(uri, it) },
            onDismiss = { restoreUri = null }
        )
    }

    driveList?.let { list ->
        AlertDialog(
            onDismissRequest = { vm.dismissDriveList() },
            title = { Text("Backups in Google Drive") },
            text = {
                Column(
                    Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    list.forEach { b ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth().clickable { driveChoice = b; vm.dismissDriveList() }
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(formatDate(b.created), style = MaterialTheme.typography.titleSmall)
                                Text(formatSize(b.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { vm.dismissDriveList() }) { Text("Cancel") } }
        )
    }

    driveChoice?.let { info ->
        PasswordPrompt(
            title = "Restore from Google Drive",
            body = "Backup from ${formatDate(info.created)}. Enter the password you chose when you made it.",
            onConfirm = { driveChoice = null; vm.restoreFromDrive(info, it) },
            onDismiss = { driveChoice = null }
        )
    }

    message?.let { m ->
        AlertDialog(
            onDismissRequest = { vm.clearMessage() },
            title = { Text("Backup") },
            text = { Text(m) },
            confirmButton = { TextButton(onClick = { vm.clearMessage() }) { Text("OK") } }
        )
    }
}

@Composable
private fun PasswordField(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun PasswordPrompt(title: String, body: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body, style = MaterialTheme.typography.bodyMedium)
                PasswordField(pw, "Password") { pw = it }
            }
        },
        confirmButton = { TextButton(enabled = pw.isNotEmpty(), onClick = { onConfirm(pw) }) { Text("Restore") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** One "place to save" row: icon, title, explanation, optional action link and an on/off switch. */
@Composable
private fun DestinationCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    actionLabel: String? = null,
    onAction: () -> Unit = {}
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        border = if (checked) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (actionLabel != null) {
                    TextButton(onClick = onAction, enabled = enabled) { Text(actionLabel) }
                }
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
    }
}
