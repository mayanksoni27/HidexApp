package com.privacyvault.app.data.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Result of asking Google for permission to use Hidex's private Drive folder. */
sealed class DriveAuth {
    data class Token(val value: String) : DriveAuth()
    data class NeedsConsent(val pendingIntent: PendingIntent) : DriveAuth()
    data class Failed(val message: String) : DriveAuth()
}

data class DriveBackupInfo(val id: String, val name: String, val size: Long, val created: Long)

/**
 * Google sign-in / consent for the single scope "drive.appdata" (a hidden, app-only folder in the user's Drive).
 * Hidex can't see any other Drive file. This needs the app's package name + signing key (SHA-1) to be registered
 * once in Google Cloud (OAuth client of type Android); no secret or key is stored in the app.
 */
object DriveAuthorizer {
    private const val SCOPE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"

    private fun request(): AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE_APPDATA))).build()

    suspend fun authorize(context: Context): DriveAuth = try {
        fromResult(Identity.getAuthorizationClient(context).authorize(request()).await())
    } catch (e: Exception) {
        DriveAuth.Failed(explain(e))
    }

    fun fromConsentIntent(context: Context, data: Intent?): DriveAuth {
        if (data == null) return DriveAuth.Failed("Google did not send a response.")
        return try {
            fromResult(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data))
        } catch (e: Exception) {
            DriveAuth.Failed(explain(e))
        }
    }

    /** Explains why the Google consent screen did not return OK, using Google's own status code when there is one. */
    fun describeResult(context: Context, resultCode: Int, data: Intent?): String {
        if (data != null) {
            try {
                Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
            } catch (e: ApiException) {
                return "Google sign-in failed (code ${e.statusCode}). ${explain(e)}"
            } catch (e: Exception) {
                return "Google sign-in failed: ${e.message ?: "unknown error"}"
            }
        }
        return "Google sign-in did not finish (result code $resultCode). If you picked an account and then saw this, " +
            "the app's Google Cloud setup is probably wrong: add your Gmail as a Test user, and check that the " +
            "package name and signing SHA-1 match this APK."
    }

    private fun fromResult(r: AuthorizationResult): DriveAuth {
        val pi = r.pendingIntent
        if (r.hasResolution() && pi != null) return DriveAuth.NeedsConsent(pi)
        val token = r.accessToken
        return if (token.isNullOrEmpty()) DriveAuth.Failed("Google did not give Hidex access to Drive.")
        else DriveAuth.Token(token)
    }

    private fun explain(e: Throwable): String {
        val code = (e as? ApiException)?.statusCode
        return when (code) {
            10 -> "Google Drive is not set up for this version of Hidex yet (the app's package name and signing key must be registered in Google Cloud)."
            7, 8, 15 -> "No internet connection. Try again when you are online."
            1, 2, 3, 16, 17 -> "Google Play services is missing or out of date on this phone."
            12501 -> "Google sign-in was cancelled."
            else -> e.message ?: "Google sign-in failed."
        }
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
    }
}

/** Minimal Google Drive v3 REST client (plain HTTPS), limited to the hidden "appDataFolder". */
class DriveApi(private val token: String) {

    private fun open(url: String, method: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 30_000
            readTimeout = 120_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("User-Agent", "Hidex-Android")
        }

    private fun ensureOk(c: HttpURLConnection, vararg ok: Int) {
        val code = c.responseCode
        if (code in ok) return
        val body = try { c.errorStream?.bufferedReader()?.readText().orEmpty() } catch (e: Exception) { "" }
        c.disconnect()
        throw IOException(friendly(code, body))
    }

    private fun friendly(code: Int, body: String): String = when {
        code == 401 -> "Google sign-in expired. Try again."
        body.contains("storageQuotaExceeded") -> "Your Google Drive is full."
        body.contains("accessNotConfigured") || body.contains("SERVICE_DISABLED") ->
            "The Google Drive API is not switched on in the Google Cloud project."
        code == 403 -> "Google refused access to Drive."
        code == 404 -> "That backup was not found on Google Drive."
        else -> "Google Drive error ($code)."
    }

    /** Resumable upload of [file]. The file is streamed from disk, so size is no problem. */
    suspend fun upload(file: File, name: String, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put("appDataFolder")).toString()
        val init = open("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable", "POST")
        init.doOutput = true
        init.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        init.setRequestProperty("X-Upload-Content-Type", "application/octet-stream")
        init.setRequestProperty("X-Upload-Content-Length", file.length().toString())
        init.outputStream.use { it.write(meta.toByteArray(Charsets.UTF_8)) }
        ensureOk(init, 200)
        val session = init.getHeaderField("Location") ?: throw IOException("Google Drive did not start the upload.")
        init.disconnect()

        val put = (URL(session).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            connectTimeout = 30_000
            readTimeout = 300_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/octet-stream")
            setFixedLengthStreamingMode(file.length())
        }
        FileInputStream(file).use { input -> put.outputStream.use { copy(input, it, file.length(), onProgress) } }
        ensureOk(put, 200, 201)
        put.disconnect()
    }

    suspend fun list(): List<DriveBackupInfo> = withContext(Dispatchers.IO) {
        val fields = URLEncoder.encode("files(id,name,size,createdTime)", "UTF-8")
        val c = open("$BASE/files?spaces=appDataFolder&orderBy=createdTime%20desc&pageSize=50&fields=$fields", "GET")
        ensureOk(c, 200)
        val json = JSONObject(c.inputStream.bufferedReader().readText())
        c.disconnect()
        val arr = json.optJSONArray("files") ?: JSONArray()
        (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optString("name").endsWith(".pvbackup") }
            .map {
                DriveBackupInfo(
                    id = it.getString("id"), name = it.optString("name"),
                    size = it.optString("size", "0").toLongOrNull() ?: 0L,
                    created = parseTime(it.optString("createdTime"))
                )
            }
    }

    suspend fun download(info: DriveBackupInfo, dest: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val c = open("$BASE/files/${info.id}?alt=media", "GET")
        ensureOk(c, 200)
        c.inputStream.use { input -> FileOutputStream(dest).use { copy(input, it, info.size, onProgress) } }
        c.disconnect()
    }

    private suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        val c = open("$BASE/files/$id", "DELETE")
        ensureOk(c, 200, 204)
        c.disconnect()
    }

    /** Keeps only the newest [keep] backups in the hidden Drive folder so it never fills up. */
    suspend fun prune(keep: Int) {
        list().drop(keep).forEach { delete(it.id) }
    }

    private fun copy(input: InputStream, out: OutputStream, total: Long, onProgress: (Float) -> Unit) {
        val buf = ByteArray(256 * 1024)
        var done = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            done += n
            if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
        }
    }

    private fun parseTime(s: String): Long = try {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        f.parse(s.take(19))?.time ?: 0L
    } catch (e: Exception) {
        0L
    }

    companion object {
        private const val BASE = "https://www.googleapis.com/drive/v3"
    }
}
