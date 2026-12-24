package com.privacyvault.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.privacyvault.app.data.update.UpdateChecker
import com.privacyvault.app.data.update.UpdateInfo
import com.privacyvault.app.ui.util.armGuard

/** App khulne par ek hi baar check hota hai; "Later" ke baad agli baar app khulne tak nahi dikhega. */
private var checked = false
private var pending: UpdateInfo? = null

@Composable
fun UpdatePrompt() {
    val ctx = LocalContext.current
    val current = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
    }
    var info by remember { mutableStateOf(pending) }

    LaunchedEffect(Unit) {
        if (!checked) {
            // Offline ya GitHub error ho to chup-chaap chhod do
            val result = runCatching { UpdateChecker.check(current) }.getOrNull() ?: return@LaunchedEffect
            checked = true
            pending = result.takeIf { it.newer }
            info = pending
        }
    }

    val update = info ?: return
    val dismiss = { pending = null; info = null }
    val notes = update.notes.replace(Regex("(?m)^#+\\s*"), "").replace("**", "").trim()

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Update available") },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                Text("Version $current to ${update.tag.removePrefix("v")}\n")
                Text("What's new\n" + notes.ifBlank { "Bug fixes and improvements." })
            }
        },
        confirmButton = {
            Button(onClick = {
                ctx.armGuard()
                runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.apkUrl ?: update.pageUrl)))
                }
                dismiss()
            }) { Text("Update now") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Later") } }
    )
}
