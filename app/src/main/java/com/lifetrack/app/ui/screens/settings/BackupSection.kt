package com.lifetrack.app.ui.screens.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.PhonelinkSetup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.data.repository.BackupException
import com.lifetrack.app.data.repository.BackupSummary
import com.lifetrack.app.data.sync.DriveAuth
import com.lifetrack.app.data.sync.DriveBackupInfo
import com.lifetrack.app.data.sync.DriveSyncException
import com.lifetrack.app.data.sync.DriveSyncWorker
import com.lifetrack.app.ui.appViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

data class BackupUi(
    val busy: Boolean = false,
    val message: String? = null,
    /** Set when Google needs to show its consent screen. */
    val consent: android.app.PendingIntent? = null,
    /** A Drive backup was found while this phone already has data: ask which to keep. */
    val driveChoice: DriveBackupInfo? = null,
    /** A backup file was picked: confirm before replacing data. */
    val fileToImport: String? = null
)

class BackupViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(BackupUi())
    val ui = _ui.asStateFlow()
    private var token: String? = null

    private fun msg(m: String) = _ui.update { it.copy(busy = false, message = m) }
    fun messageShown() = _ui.update { it.copy(message = null) }

    private fun describe(s: BackupSummary) = "Restored ${s.habits} habits, ${s.habitLogs} history records and ${s.tasks} tasks."

    private suspend fun afterRestore() {
        c.maintenance.run()
        c.reminders.rescheduleAll()
    }

    private suspend fun hasLocalData() = withContext(Dispatchers.IO) {
        c.database.habitDao().getAll().isNotEmpty() || c.database.taskDao().getAll().isNotEmpty()
    }

    // ---- Backup file (save anywhere, including Google Drive, via the system file picker) ----

    fun exportTo(uri: Uri, resolver: android.content.ContentResolver) = viewModelScope.launch {
        _ui.update { it.copy(busy = true) }
        try {
            val json = c.backup.export()
            withContext(Dispatchers.IO) {
                resolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray()) } ?: throw java.io.IOException()
            }
            c.settings.update { it.copy(lastFileBackupAt = c.time.currentMillis()) }
            msg("Backup saved.")
        } catch (e: Exception) {
            msg("Couldn't save the backup file.")
        }
    }

    fun pickedFile(uri: Uri, resolver: android.content.ContentResolver) = viewModelScope.launch {
        try {
            val text = withContext(Dispatchers.IO) { resolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }
            if (text.isNullOrBlank()) msg("That file is empty.") else _ui.update { it.copy(fileToImport = text) }
        } catch (e: Exception) {
            msg("Couldn't read that file.")
        }
    }

    fun confirmFileImport() {
        val json = _ui.value.fileToImport ?: return
        _ui.update { it.copy(fileToImport = null, busy = true) }
        viewModelScope.launch {
            try {
                val s = c.backup.import(json); afterRestore(); msg(describe(s))
            } catch (e: BackupException) { msg(e.message ?: "Restore failed.") }
        }
    }

    fun cancelFileImport() = _ui.update { it.copy(fileToImport = null) }

    // ---- Google Drive sync ----

    fun connect() = viewModelScope.launch {
        _ui.update { it.copy(busy = true) }
        handleAuth(c.driveSync.authorize())
    }

    fun consentLaunched() = _ui.update { it.copy(consent = null) }

    fun consentResult(resultCode: Int, data: Intent?) = viewModelScope.launch {
        if (resultCode != Activity.RESULT_OK) { msg("Google sign-in was cancelled."); return@launch }
        handleAuth(c.driveSync.resultFromIntent(data))
    }

    private suspend fun handleAuth(auth: DriveAuth) {
        when (auth) {
            is DriveAuth.NeedsConsent -> _ui.update { it.copy(consent = auth.intent) }
            is DriveAuth.Failed -> msg(auth.message)
            is DriveAuth.Granted -> {
                token = auth.token
                try {
                    val existing = c.driveSync.find(auth.token)
                    when {
                        existing != null && !hasLocalData() -> {
                            // Fresh install: bring everything back automatically.
                            val s = c.driveSync.restore(auth.token); afterRestore()
                            enableSync(); msg("Connected to Google Drive. " + (s?.let { describe(it) } ?: ""))
                        }
                        existing != null -> _ui.update { it.copy(busy = false, driveChoice = existing) }
                        else -> { c.driveSync.upload(auth.token); enableSync(); msg("Connected. Your data is now backed up to Google Drive.") }
                    }
                } catch (e: DriveSyncException) { msg(e.message ?: "Google Drive error.") }
                catch (e: BackupException) { msg(e.message ?: "Restore failed.") }
            }
        }
    }

    private suspend fun enableSync() {
        c.settings.update { it.copy(driveSyncEnabled = true) }
        DriveSyncWorker.schedule(contextRef, true)
    }

    lateinit var contextRef: android.content.Context

    /** User decided which copy wins when both the phone and Drive have data. */
    fun resolveChoice(useDrive: Boolean) {
        val t = token ?: return
        _ui.update { it.copy(driveChoice = null, busy = true) }
        viewModelScope.launch {
            try {
                if (useDrive) { val s = c.driveSync.restore(t); afterRestore(); enableSync(); msg(s?.let { describe(it) } ?: "Nothing to restore.") }
                else { c.driveSync.upload(t); enableSync(); msg("This phone's data was backed up to Google Drive.") }
            } catch (e: Exception) { msg(e.message ?: "Google Drive error.") }
        }
    }

    fun cancelChoice() = _ui.update { it.copy(driveChoice = null, busy = false) }

    fun syncNow() = viewModelScope.launch {
        _ui.update { it.copy(busy = true) }
        when (val auth = c.driveSync.authorize()) {
            is DriveAuth.Granted -> try { token = auth.token; c.driveSync.upload(auth.token); msg("Synced to Google Drive.") } catch (e: Exception) { msg(e.message ?: "Sync failed.") }
            is DriveAuth.NeedsConsent -> _ui.update { it.copy(consent = auth.intent, busy = false) }
            is DriveAuth.Failed -> msg(auth.message)
        }
    }

    fun restoreFromDrive() = viewModelScope.launch {
        _ui.update { it.copy(busy = true) }
        when (val auth = c.driveSync.authorize()) {
            is DriveAuth.Granted -> try {
                token = auth.token
                val info = c.driveSync.find(auth.token)
                if (info == null) msg("No LifeTrack backup found in your Google Drive yet.")
                else _ui.update { it.copy(busy = false, driveChoice = info) }
            } catch (e: Exception) { msg(e.message ?: "Google Drive error.") }
            is DriveAuth.NeedsConsent -> _ui.update { it.copy(consent = auth.intent, busy = false) }
            is DriveAuth.Failed -> msg(auth.message)
        }
    }

    fun disconnect() = viewModelScope.launch {
        c.settings.update { it.copy(driveSyncEnabled = false) }
        DriveSyncWorker.schedule(contextRef, false)
        msg("Google Drive sync turned off. Your Drive backup is kept.")
    }
}

private fun formatTime(ms: Long): String =
    if (ms <= 0) "never" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupSection(driveEnabled: Boolean, lastDriveSync: Long, lastFileBackup: Long, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val vm = appViewModel { BackupViewModel(it) }
    vm.contextRef = context.applicationContext
    val ui by vm.ui.collectAsStateWithLifecycle()

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportTo(uri, context.contentResolver)
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.pickedFile(uri, context.contentResolver)
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        vm.consentResult(r.resultCode, r.data)
    }
    LaunchedEffect(ui.consent) {
        ui.consent?.let { consent.launch(IntentSenderRequest.Builder(it.intentSender).build()); vm.consentLaunched() }
    }
    LaunchedEffect(ui.message) { ui.message?.let { onMessage(it); vm.messageShown() } }

    Column {
        if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        ListItem(
            headlineContent = { Text(if (driveEnabled) "Google Drive sync is on" else "Sync with Google Drive") },
            supportingContent = {
                Text(
                    if (driveEnabled) "Backed up automatically every day and when you leave the app. Last sync: ${formatTime(lastDriveSync)}"
                    else "Sign in with Google to keep your data safe. After reinstalling, connect again and everything comes back."
                )
            },
            leadingContent = { Icon(if (driveEnabled) Icons.Filled.CloudDone else Icons.Filled.Cloud, null) }
        )
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!driveEnabled) FilledTonalButton(onClick = vm::connect, enabled = !ui.busy) { Text("Connect Google account") }
            else {
                FilledTonalButton(onClick = vm::syncNow, enabled = !ui.busy) { Text("Sync now") }
                OutlinedButton(onClick = vm::restoreFromDrive, enabled = !ui.busy) { Text("Restore") }
                TextButton(onClick = vm::disconnect, enabled = !ui.busy) { Text("Turn off") }
            }
        }
        ListItem(
            headlineContent = { Text("Backup file") },
            supportingContent = { Text("Save a backup file to Google Drive, Downloads or anywhere else, and restore it later. Last saved: ${formatTime(lastFileBackup)}") },
            leadingContent = { Icon(Icons.Filled.PhonelinkSetup, null) }
        )
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { createDoc.launch("lifetrack-backup-${LocalDate.now()}.json") }, enabled = !ui.busy) {
                Icon(Icons.Filled.FileUpload, null); Text(" Save backup")
            }
            OutlinedButton(onClick = { openDoc.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) }, enabled = !ui.busy) {
                Icon(Icons.Filled.FileDownload, null); Text(" Restore file")
            }
        }
        Text(
            "Android also backs up LifeTrack to your Google account automatically (if Google backup is on in your phone's settings).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp)
        )
    }

    ui.driveChoice?.let { info ->
        AlertDialog(
            onDismissRequest = vm::cancelChoice,
            title = { Text("Backup found in Google Drive") },
            text = { Text("A backup from ${info.modifiedTime.take(16).replace('T', ' ')} (UTC) exists. Restore it, replacing the data on this phone? Or keep this phone's data and overwrite the Drive backup?") },
            confirmButton = { TextButton(onClick = { vm.resolveChoice(true) }) { Text("Restore from Drive") } },
            dismissButton = { TextButton(onClick = { vm.resolveChoice(false) }) { Text("Keep this phone's data") } }
        )
    }
    ui.fileToImport?.let {
        AlertDialog(
            onDismissRequest = vm::cancelFileImport,
            title = { Text("Restore this backup?") },
            text = { Text("All habits, history and tasks on this phone will be replaced by the backup.") },
            confirmButton = { TextButton(onClick = vm::confirmFileImport) { Text("Restore", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = vm::cancelFileImport) { Text("Cancel") } }
        )
    }
}
