package com.privacyvault.app.ui.settings

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import com.privacyvault.app.data.backup.DriveApi
import com.privacyvault.app.data.backup.DriveAuth
import com.privacyvault.app.data.backup.DriveAuthorizer
import com.privacyvault.app.data.backup.DriveBackupInfo
import com.privacyvault.app.data.backup.FolderBackup
import com.privacyvault.app.di.AppContainer
import com.privacyvault.app.logic.NotABackupException
import com.privacyvault.app.logic.TruncatedBackupException
import com.privacyvault.app.logic.WrongPasswordException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One backup can go to three places at the same time (the user switches each on or off):
 *  - a phone folder picked once (internal storage, SD card, or a cloud app's synced folder)
 *  - Google Drive (a hidden folder only Hidex can open)
 *  - "Share a file" (the system share sheet: PC, SD card, Telegram, WhatsApp, email ...)
 * The file is built once, checked by reading it back with the password, and only then copied to each place.
 */
class BackupViewModel(private val c: AppContainer) : ViewModel() {
    val busy = MutableStateFlow(false)
    val progress = MutableStateFlow(0f)
    val status = MutableStateFlow("")
    val message = MutableStateFlow<String?>(null)
    val lastBackup: StateFlow<Long> = c.prefs.lastBackup

    val toFolder: StateFlow<Boolean> = c.prefs.backupToFolder
    val toDrive: StateFlow<Boolean> = c.prefs.backupToDrive
    val toShare: StateFlow<Boolean> = c.prefs.backupToShare
    val folderUri: StateFlow<String?> = c.prefs.backupFolder

    /** Set when the Google consent screen must be shown; the screen launches it and calls [consentShown]. */
    val driveConsent = MutableStateFlow<PendingIntent?>(null)
    /** Set when the finished backup file should be handed to the share sheet. */
    val shareFile = MutableStateFlow<File?>(null)
    /** Backups found in Google Drive, shown in a picker; null = no picker open. */
    val driveBackups = MutableStateFlow<List<DriveBackupInfo>?>(null)
    /** Set right after Google Drive was connected, so the screen opens the backup password dialog straight away. */
    val askBackup = MutableStateFlow(false)

    private var consentWaiter: CompletableDeferred<String?>? = null
    private var driveError: String? = null

    fun suggestedName(): String =
        "Hidex_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".pvbackup"

    fun folderLabel(): String? = folderUri.value?.let { FolderBackup.label(Uri.parse(it)) }

    // ---------------------------------------------------------------- destinations

    fun setFolder(uri: Uri) {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            c.context.contentResolver.takePersistableUriPermission(uri, flags)
            c.prefs.backupFolder.value?.let { old ->
                if (old != uri.toString()) {
                    try { c.context.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) } catch (ignored: Exception) { }
                }
            }
            c.prefs.setBackupFolder(uri.toString())
            c.prefs.setBackupToFolder(true)
        } catch (e: SecurityException) {
            message.value = "Hidex could not get permission to use that folder. Please choose another folder."
        }
    }

    fun setToFolder(on: Boolean) = c.prefs.setBackupToFolder(on)
    fun setToShare(on: Boolean) = c.prefs.setBackupToShare(on)
    fun setToDrive(on: Boolean) = c.prefs.setBackupToDrive(on)

    /** Turns Google Drive on after Google has confirmed access. */
    fun connectDrive() {
        if (busy.value) return
        busy.value = true
        status.value = "Connecting to Google Drive…"
        c.appScope.launch {
            try {
                val token = driveToken()
                if (token != null) {
                    c.prefs.setBackupToDrive(true)
                    askBackup.value = true
                } else {
                    message.value = "Google Drive was not connected.\n${driveError ?: ""}".trim()
                }
            } finally {
                busy.value = false
                status.value = ""
            }
        }
    }

    private suspend fun driveToken(): String? {
        driveError = null
        return when (val a = DriveAuthorizer.authorize(c.context)) {
            is DriveAuth.Token -> a.value
            is DriveAuth.Failed -> { driveError = a.message; null }
            is DriveAuth.NeedsConsent -> {
                val waiter = CompletableDeferred<String?>()
                consentWaiter = waiter
                driveConsent.value = a.pendingIntent
                val token = withTimeoutOrNull(180_000L) { waiter.await() }
                consentWaiter = null
                if (token == null && driveError == null) driveError = "Google sign-in was cancelled or timed out."
                token
            }
        }
    }

    fun consentShown() {
        driveConsent.value = null
    }

    fun backupAsked() {
        askBackup.value = false
    }

    fun onConsentResult(resultCode: Int, data: Intent?) {
        val waiter = consentWaiter ?: return
        if (resultCode != Activity.RESULT_OK) {
            driveError = DriveAuthorizer.describeResult(c.context, resultCode, data)
            waiter.complete(null)
            return
        }
        when (val r = DriveAuthorizer.fromConsentIntent(c.context, data)) {
            is DriveAuth.Token -> waiter.complete(r.value)
            is DriveAuth.Failed -> { driveError = r.message; waiter.complete(null) }
            is DriveAuth.NeedsConsent -> { driveError = "Google asked for sign-in again. Please try once more."; waiter.complete(null) }
        }
    }

    fun shareShown() {
        shareFile.value = null
    }

    // ---------------------------------------------------------------- backup

    fun backup(password: String) {
        if (busy.value) return
        val wantFolder = c.prefs.backupToFolder.value
        val wantDrive = c.prefs.backupToDrive.value
        val wantShare = c.prefs.backupToShare.value
        val folder = c.prefs.backupFolder.value?.let { Uri.parse(it) }
        if (!(wantFolder && folder != null) && !wantDrive && !wantShare) {
            message.value = "Switch on at least one place to save the backup (phone folder, Google Drive or share a file)."
            return
        }
        busy.value = true
        progress.value = 0f
        status.value = "Preparing…"
        c.appScope.launch {
            val dir = File(c.context.cacheDir, "backup")
            var keepFile = false
            try {
                val lines = ArrayList<String>()
                var saved = false

                // Google may need one tap, so do that before the long step.
                var token: String? = null
                if (wantDrive) {
                    status.value = "Connecting to Google Drive…"
                    token = driveToken()
                    if (token == null) lines += "✗ Google Drive: ${driveError ?: "not connected"}"
                }

                if (wantDrive && token == null && !wantFolder && !wantShare) {
                    message.value = "Backup failed\n\n" + lines.joinToString("\n")
                    return@launch
                }

                dir.deleteRecursively()
                dir.mkdirs()
                val name = suggestedName()
                val tmp = File(dir, name)

                status.value = "Encrypting your vault…"
                val count = c.backup.create(Uri.fromFile(tmp), password.toCharArray()) { progress.value = it * 0.6f }

                status.value = "Checking the backup file…"
                try {
                    c.backup.verify(tmp, password.toCharArray())
                } catch (e: Exception) {
                    throw IOException("The backup file could not be verified, so it was not saved anywhere.")
                }
                progress.value = 0.75f

                if (wantFolder) {
                    status.value = "Saving to the phone folder…"
                    if (folder == null) {
                        lines += "✗ Phone folder: no folder chosen"
                    } else if (!FolderBackup.hasAccess(c.context, folder)) {
                        lines += "✗ Phone folder: Hidex lost access to the folder, please choose it again"
                    } else {
                        try {
                            FolderBackup.save(c.context, folder, tmp, name)
                            lines += "✓ Phone folder: ${FolderBackup.label(folder)}"
                            saved = true
                        } catch (e: Exception) {
                            lines += "✗ Phone folder: ${e.message ?: "could not save"}"
                        }
                    }
                }
                progress.value = 0.8f

                if (wantDrive && token != null) {
                    status.value = "Uploading to Google Drive…"
                    try {
                        val api = DriveApi(token)
                        api.upload(tmp, name) { progress.value = 0.8f + it * 0.2f }
                        try { api.prune(KEEP_ON_DRIVE) } catch (ignored: Exception) { }
                        lines += "✓ Google Drive: uploaded (keeps the newest $KEEP_ON_DRIVE)"
                        saved = true
                    } catch (e: Exception) {
                        lines += "✗ Google Drive: ${e.message ?: "upload failed"}"
                    }
                }

                if (wantShare) {
                    keepFile = true
                    shareFile.value = tmp
                    lines += "✓ Share: pick an app to send the file to"
                    saved = true
                }

                if (saved) c.prefs.setLastBackup(System.currentTimeMillis())
                val allGood = lines.none { it.startsWith("✗") }
                val head = when {
                    allGood -> "Backup complete ($count file${if (count == 1) "" else "s"}, plus notes, contacts and links)"
                    saved -> "Backup finished, but some places failed"
                    else -> "Backup failed"
                }
                message.value = head + "\n\n" + lines.joinToString("\n")
            } catch (e: Exception) {
                message.value = "Backup failed: ${e.message ?: "unknown error"}"
            } finally {
                if (!keepFile) dir.deleteRecursively()
                busy.value = false
                status.value = ""
            }
        }
    }

    // ---------------------------------------------------------------- restore

    private fun describe(e: Exception): String = when (e) {
        is WrongPasswordException -> "Wrong password, or the backup file is damaged."
        is NotABackupException -> "That file is not a Hidex backup."
        is TruncatedBackupException -> "That backup file is incomplete (the upload or download was cut short)."
        else -> "Restore failed: ${e.message ?: "unknown error"}"
    }

    private fun summary(r: com.privacyvault.app.data.backup.BackupManager.RestoreResult): String = buildString {
        append("Restored ${r.files} file(s), ${r.notes} note(s), ${r.contacts} contact(s), ${r.links} link(s).")
        if (r.skipped > 0) append(" ${r.skipped} were already in the vault.")
        if (r.missing > 0) append(" Warning: ${r.missing} file(s) were missing from the backup.")
    }

    fun restore(source: Uri, password: String) {
        if (busy.value) return
        busy.value = true
        progress.value = 0f
        status.value = "Restoring…"
        c.appScope.launch {
            try {
                message.value = summary(c.backup.restore(source, password.toCharArray()) { progress.value = it })
            } catch (e: Exception) {
                message.value = describe(e)
            } finally {
                busy.value = false
                status.value = ""
            }
        }
    }

    /** Step 1 of restoring from Google Drive: find the backups. */
    fun loadDriveBackups() {
        if (busy.value) return
        busy.value = true
        status.value = "Looking for backups in Google Drive…"
        c.appScope.launch {
            try {
                val token = driveToken()
                if (token == null) {
                    message.value = "Could not connect to Google Drive.\n${driveError ?: ""}".trim()
                } else {
                    val list = DriveApi(token).list()
                    if (list.isEmpty()) message.value = "No Hidex backups were found in this Google account's Drive."
                    else driveBackups.value = list
                }
            } catch (e: Exception) {
                message.value = "Could not read Google Drive: ${e.message ?: "unknown error"}"
            } finally {
                busy.value = false
                status.value = ""
            }
        }
    }

    fun dismissDriveList() {
        driveBackups.value = null
    }

    /** Step 2: download the chosen backup and restore it. */
    fun restoreFromDrive(info: DriveBackupInfo, password: String) {
        if (busy.value) return
        busy.value = true
        progress.value = 0f
        status.value = "Downloading from Google Drive…"
        c.appScope.launch {
            val dir = File(c.context.cacheDir, "backup")
            try {
                val token = driveToken() ?: throw IOException(driveError ?: "Google Drive is not connected")
                dir.deleteRecursively()
                dir.mkdirs()
                val tmp = File(dir, "restore.pvbackup")
                DriveApi(token).download(info, tmp) { progress.value = it * 0.5f }
                status.value = "Restoring…"
                message.value = summary(c.backup.restore(Uri.fromFile(tmp), password.toCharArray()) { progress.value = 0.5f + it * 0.5f })
            } catch (e: Exception) {
                message.value = describe(e)
            } finally {
                dir.deleteRecursively()
                busy.value = false
                status.value = ""
            }
        }
    }

    fun clearMessage() {
        message.value = null
    }

    companion object {
        private const val KEEP_ON_DRIVE = 5
    }
}
