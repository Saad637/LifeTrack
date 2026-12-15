package com.lifetrack.app.data.sync

import android.app.PendingIntent
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.lifetrack.app.data.prefs.SettingsRepository
import com.lifetrack.app.data.repository.BackupRepository
import com.lifetrack.app.data.repository.BackupSummary
import com.lifetrack.app.domain.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Outcome of asking Google for Drive access. */
sealed interface DriveAuth {
    data class Granted(val token: String) : DriveAuth
    /** The user must see Google's account/consent screen first. */
    data class NeedsConsent(val intent: PendingIntent) : DriveAuth
    data class Failed(val message: String) : DriveAuth
}

data class DriveBackupInfo(val fileId: String, val modifiedTime: String)

class DriveSyncException(message: String) : Exception(message)

/**
 * Syncs the LifeTrack backup to the user's own Google Drive, in the hidden app-data folder that only
 * LifeTrack can read (scope drive.appdata). Uses Google Identity Services for sign-in/consent and the
 * Drive REST API directly, so no extra Drive SDK is needed.
 */
class DriveSync(
    private val context: Context,
    private val backup: BackupRepository,
    private val settings: SettingsRepository,
    private val time: TimeSource
) {
    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        const val FILE_NAME = "lifetrack-backup.json"
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
    }

    /** Requests Drive access. Returns a token silently when the user already agreed earlier. */
    suspend fun authorize(): DriveAuth = try {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()
        val result = Identity.getAuthorizationClient(context).authorize(request).await()
        handle(result)
    } catch (e: ApiException) {
        DriveAuth.Failed(explain(e))
    } catch (e: Exception) {
        DriveAuth.Failed("Couldn't connect to Google: ${e.message ?: e.javaClass.simpleName}")
    }

    /** Converts the result returned by Google's consent screen. */
    fun resultFromIntent(data: android.content.Intent?): DriveAuth = try {
        handle(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data))
    } catch (e: ApiException) {
        DriveAuth.Failed(explain(e))
    }

    private fun handle(result: AuthorizationResult): DriveAuth {
        val pi = result.pendingIntent
        return when {
            result.hasResolution() && pi != null -> DriveAuth.NeedsConsent(pi)
            result.accessToken != null -> DriveAuth.Granted(result.accessToken!!)
            else -> DriveAuth.Failed("Google didn't grant Drive access.")
        }
    }

    private fun explain(e: ApiException): String = when (e.statusCode) {
        CommonStatusCodes.DEVELOPER_ERROR ->
            "Google sign-in isn't set up for this app yet. Create the Android OAuth client described in the README (package com.lifetrack.app and the SHA-1 shown there)."
        CommonStatusCodes.NETWORK_ERROR -> "No internet connection."
        CommonStatusCodes.CANCELED, 16 -> "Sign-in was cancelled."
        else -> "Google sign-in failed (code ${e.statusCode})."
    }

    /** Uploads the current data, replacing the previous Drive backup. */
    suspend fun upload(token: String) = withContext(Dispatchers.IO) {
        val json = backup.export()
        val existing = find(token)
        if (existing == null) {
            val boundary = "lifetrack${System.nanoTime()}"
            val meta = JSONObject().put("name", FILE_NAME).put("parents", org.json.JSONArray().put("appDataFolder")).toString()
            val body = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
                "--$boundary\r\nContent-Type: application/json\r\n\r\n$json\r\n--$boundary--"
            request("POST", "$UPLOAD/files?uploadType=multipart", token, body, "multipart/related; boundary=$boundary")
        } else {
            // HttpURLConnection has no PATCH; Google APIs accept the override header.
            request("POST", "$UPLOAD/files/${existing.fileId}?uploadType=media", token, json, "application/json", mapOf("X-HTTP-Method-Override" to "PATCH"))
        }
        settings.update { it.copy(lastDriveSyncAt = time.currentMillis()) }
    }

    suspend fun find(token: String): DriveBackupInfo? = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode("name='$FILE_NAME' and trashed=false", "UTF-8")
        val res = JSONObject(request("GET", "$API/files?spaces=appDataFolder&q=$q&fields=files(id,modifiedTime)&orderBy=modifiedTime%20desc", token))
        val files = res.optJSONArray("files") ?: return@withContext null
        if (files.length() == 0) null else files.getJSONObject(0).let { DriveBackupInfo(it.getString("id"), it.optString("modifiedTime")) }
    }

    /** Downloads the Drive backup and replaces the data on this phone with it. */
    suspend fun restore(token: String): BackupSummary? {
        val info = find(token) ?: return null
        val json = withContext(Dispatchers.IO) { request("GET", "$API/files/${info.fileId}?alt=media", token) }
        val summary = backup.import(json)
        settings.update { it.copy(lastDriveSyncAt = time.currentMillis(), driveSyncEnabled = true) }
        return summary
    }

    private fun request(
        method: String, url: String, token: String, body: String? = null, contentType: String? = null,
        headers: Map<String, String> = emptyMap()
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $token")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", contentType ?: "application/json")
            }
        }
        try {
            body?.let { b -> conn.outputStream.use { it.write(b.toByteArray(Charsets.UTF_8)) } }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code == 401) throw DriveSyncException("Google access expired. Tap Connect again.")
            if (code == 403 && text.contains("accessNotConfigured", true))
                throw DriveSyncException("The Google Drive API isn't enabled in your Google Cloud project yet.")
            if (code !in 200..299) throw DriveSyncException("Google Drive error $code.")
            return text
        } catch (e: IOException) {
            throw DriveSyncException("Couldn't reach Google Drive. Check your internet connection.")
        } finally {
            conn.disconnect()
        }
    }

    /** Silent background sync, used by the daily worker. Returns false if the user needs to reconnect. */
    suspend fun syncInBackground(): Boolean {
        if (!settings.current().driveSyncEnabled) return true
        return when (val auth = authorize()) {
            is DriveAuth.Granted -> { upload(auth.token); true }
            else -> false
        }
    }
}
