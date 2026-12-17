package com.privacyvault.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import com.privacyvault.app.ui.components.HeroCard
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privacyvault.app.data.update.UpdateChecker
import com.privacyvault.app.ui.components.VaultTopBar
import com.privacyvault.app.ui.util.appViewModel
import com.privacyvault.app.ui.util.armGuard

/** Manual update check. The only network request this app makes: one GET to the public GitHub releases API. */
@Composable
fun UpdateScreen(onBack: () -> Unit) {
    val vm = appViewModel<UpdateViewModel>()
    val ctx = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()

    fun open(url: String) {
        ctx.armGuard()
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "No browser found", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(topBar = { VaultTopBar("App updates", onBack) }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            HeroCard(
                icon = Icons.Filled.SystemUpdate,
                title = "Hidex",
                subtitle = "Installed version ${vm.currentVersion}",
                footer = {
                    val line = when (val st = state) {
                        UpdateState.Idle -> "Not checked yet. Tap Check for updates."
                        UpdateState.Checking -> "Checking for a newer version…"
                        is UpdateState.Failed -> "Could not check. See the message below."
                        is UpdateState.Done -> if (st.info.newer) "New version ${st.info.tag} is available" else "You are on the latest version"
                    }
                    Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            )

            when (val s = state) {
                UpdateState.Idle -> Text("Tap the button to see if a newer version has been published.", style = MaterialTheme.typography.bodyMedium)
                UpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Text("  Checking GitHub…", style = MaterialTheme.typography.bodyMedium)
                }
                is UpdateState.Failed -> Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                    Text("  ${s.message}", color = MaterialTheme.colorScheme.error)
                }
                is UpdateState.Done -> {
                    val info = s.info
                    if (info.newer) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.FileDownload, null, tint = MaterialTheme.colorScheme.primary)
                            Text("  New version available: ${info.tag}", style = MaterialTheme.typography.titleMedium)
                        }
                        if (info.notes.isNotBlank()) {
                            Text("What's new", style = MaterialTheme.typography.labelLarge)
                            Text(info.notes.take(1200), style = MaterialTheme.typography.bodyMedium)
                        }
                        Button(
                            onClick = { open(info.apkUrl ?: info.pageUrl) },
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) {
                            Icon(Icons.Filled.FileDownload, null)
                            Spacer(Modifier.size(8.dp))
                            Text("Download update")
                        }
                        OutlinedButton(onClick = { open(info.pageUrl) }, modifier = Modifier.fillMaxWidth()) { Text("Open release page") }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, null, tint = Color(0xFF43A047))
                            Text("  You have the latest version (${info.tag}).", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }

            Button(
                onClick = { vm.check() }, enabled = state != UpdateState.Checking,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text(if (state is UpdateState.Done) "Check again" else "Check for updates") }

            Text("Updating is safe for your data", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            UpdateStep("1", "Tap Check for updates. If a newer version exists, tap Download update.")
            UpdateStep("2", "Open the downloaded file. Android shows Update (not Install). Tap it.")
            UpdateStep("3", "Your photos, files, notes, contacts and settings stay exactly as they were.")
            Text(
                "This works because every release from version 1.3 onward is signed with the same key. " +
                    "Only a debug build, or a version older than 1.3, needs a one-time reinstall. Back up first in that case.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "Tip: before a big update, make a backup in Settings > Backup & restore.",
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium
            )
            Text(
                "Privacy: checking sends a single request to api.github.com asking for the latest release of ${UpdateChecker.REPO}. " +
                    "No personal data, vault data or device identifiers are sent. Hidex never checks in the background; " +
                    "it only checks when you tap the button.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun UpdateStep(number: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(number, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp, top = 2.dp))
    }
}
