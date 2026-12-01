package br.com.jotdown.ui.screens.settings

import android.app.Application
import android.content.Intent
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.WorkManager
import br.com.jotdown.JotdownApplication
import br.com.jotdown.R
import br.com.jotdown.data.sync.CloudBackends
import br.com.jotdown.data.sync.onedrive.OneDriveAuth
import br.com.jotdown.data.sync.onedrive.OneDriveBackend
import br.com.jotdown.data.sync.onedrive.OneDriveNotFoundException
import br.com.jotdown.data.sync.onedrive.OneDriveVersion
import br.com.jotdown.util.BackupUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

class OneDriveSettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val app get() = getApplication<JotdownApplication>()

    private val _connected = MutableStateFlow(OneDriveAuth.isSignedIn(application))
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _accountLabel = MutableStateFlow(OneDriveAuth.accountLabel(application))
    val accountLabel: StateFlow<String?> = _accountLabel.asStateFlow()

    private val _autoBackup = MutableStateFlow(CloudBackends.isAutoBackupEnabled(application, OneDriveBackend.ID))
    val autoBackup: StateFlow<Boolean> = _autoBackup.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()

    /** Null while the version picker is closed. */
    private val _versions = MutableStateFlow<List<OneDriveVersion>?>(null)
    val versions: StateFlow<List<OneDriveVersion>?> = _versions.asStateFlow()

    fun refresh() {
        _connected.value = OneDriveAuth.isSignedIn(app)
        _accountLabel.value = OneDriveAuth.accountLabel(app)
        _autoBackup.value = CloudBackends.isAutoBackupEnabled(app, OneDriveBackend.ID)
    }

    fun getSignInIntent(): Intent? = OneDriveAuth.getSignInIntent(app).also { intent ->
        if (intent == null) _status.value = app.getString(R.string.onedrive_status_login_error, "")
    }

    fun handleSignInResult(data: Intent?) = viewModelScope.launch {
        if (data == null) return@launch // user closed the browser tab
        _busy.value = true
        val result = OneDriveAuth.handleSignInResult(app, data)
        _busy.value = false
        result.onFailure { e ->
            _status.value = app.getString(R.string.onedrive_status_login_error, e.message ?: "")
        }
        refresh()
    }

    fun disconnect() {
        OneDriveAuth.signOut(app)
        CloudBackends.setAutoBackupEnabled(app, OneDriveBackend.ID, false)
        _status.value = null
        refresh()
    }

    fun setAutoBackup(enabled: Boolean) = viewModelScope.launch {
        CloudBackends.setAutoBackupEnabled(app, OneDriveBackend.ID, enabled)
        _autoBackup.value = enabled
        if (enabled) ensurePeriodicBackupScheduled()
    }

    fun backupNow() = viewModelScope.launch {
        _busy.value = true
        _status.value = app.getString(R.string.onedrive_status_backup_running)
        val zip = withContext(Dispatchers.IO) { BackupUtil.createZipBackupFile(app) }
        if (zip == null) {
            _busy.value = false
            _status.value = app.getString(R.string.onedrive_status_backup_error, app.getString(R.string.onedrive_status_zip_error))
            return@launch
        }
        val result = try {
            OneDriveBackend.uploadBackup(app, zip)
        } finally {
            runCatching { zip.delete() }
        }
        _busy.value = false
        _status.value = result.fold(
            onSuccess = { app.getString(R.string.onedrive_status_backup_done) },
            onFailure = { e -> app.getString(R.string.onedrive_status_backup_error, e.message ?: "") }
        )
    }

    fun restoreLatest() = restore { dest -> OneDriveBackend.downloadLatestBackup(app, dest) }

    fun restoreVersion(version: OneDriveVersion) {
        _versions.value = null
        restore { dest -> OneDriveBackend.downloadVersion(app, version.id, dest) }
    }

    fun openVersions() = viewModelScope.launch {
        _busy.value = true
        _status.value = app.getString(R.string.onedrive_status_versions_loading)
        val result = OneDriveBackend.listVersions(app)
        _busy.value = false
        result.fold(
            onSuccess = { list ->
                _status.value = null
                _versions.value = list.sortedByDescending { it.lastModified ?: 0L }
            },
            onFailure = { e -> _status.value = errorMessage(R.string.onedrive_status_versions_error, e) }
        )
    }

    fun closeVersions() {
        _versions.value = null
    }

    private fun restore(download: suspend (File) -> Result<Unit>) = viewModelScope.launch {
        _busy.value = true
        _status.value = app.getString(R.string.onedrive_status_downloading)
        val dest = File(app.cacheDir, "onedrive_restore_${System.currentTimeMillis()}.zip")
        val result = try {
            download(dest).fold(
                onSuccess = { BackupUtil.restoreFromZipFileChecked(app, dest) },
                onFailure = { Result.failure(it) }
            )
        } finally {
            runCatching { dest.delete() }
        }
        _busy.value = false
        result.fold(
            onSuccess = {
                _status.value = app.getString(R.string.onedrive_status_restore_done)
                delay(2000)
                val intent = app.packageManager.getLaunchIntentForPackage(app.packageName)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
                    app.startActivity(intent)
                }
                Runtime.getRuntime().exit(0)
            },
            onFailure = { e -> _status.value = errorMessage(R.string.onedrive_status_restore_error, e) }
        )
    }

    private fun errorMessage(format: Int, e: Throwable): String =
        if (e is OneDriveNotFoundException) app.getString(R.string.onedrive_status_no_backup)
        else app.getString(format, e.message ?: "")

    /** Keeps the frequency the user already picked for Drive; schedules the 1 h default otherwise. */
    private suspend fun ensurePeriodicBackupScheduled() {
        val alreadyScheduled = withContext(Dispatchers.IO) {
            runCatching {
                WorkManager.getInstance(app).getWorkInfosForUniqueWork(PERIODIC_BACKUP_WORK).get()
                    .any { !it.state.isFinished }
            }.getOrDefault(false)
        }
        if (!alreadyScheduled) app.syncManager.schedulePeriodicBackup(DEFAULT_BACKUP_HOURS)
    }

    private companion object {
        // Unique work name used by SyncManager.schedulePeriodicBackup().
        const val PERIODIC_BACKUP_WORK = "PeriodicBackup"
        const val DEFAULT_BACKUP_HOURS = 1L
    }
}

@Composable
fun OneDriveSettingsSection() {
    val context = LocalContext.current
    val application = context.applicationContext as? JotdownApplication ?: return
    val billing = application.billingProvider
    val isPro by billing.isPro.collectAsState()
    if (!OneDriveAuth.isConfigured() || !billing.isBillingSupported || !isPro) return

    val viewModel: OneDriveSettingsViewModel = viewModel()
    val connected by viewModel.connected.collectAsState()
    val accountLabel by viewModel.accountLabel.collectAsState()
    val autoBackup by viewModel.autoBackup.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val status by viewModel.status.collectAsState()
    val versions by viewModel.versions.collectAsState()

    var confirmLatest by remember { mutableStateOf(false) }
    var pendingVersion by remember { mutableStateOf<OneDriveVersion?>(null) }

    LaunchedEffect(Unit) { viewModel.refresh() }

    val signInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.handleSignInResult(result.data)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HorizontalDivider()
        Text("OneDrive", style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.onedrive_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline
        )

        if (!connected) {
            Button(
                onClick = { viewModel.getSignInIntent()?.let { signInLauncher.launch(it) } },
                enabled = !busy
            ) {
                Text(stringResource(R.string.onedrive_connect))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    accountLabel?.let { stringResource(R.string.onedrive_connected_as, it) }
                        ?: stringResource(R.string.onedrive_connected),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            OutlinedButton(onClick = { viewModel.disconnect() }, enabled = !busy) {
                Text(stringResource(R.string.onedrive_disconnect))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.onedrive_auto_backup), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.onedrive_auto_backup_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                Switch(checked = autoBackup, onCheckedChange = { viewModel.setAutoBackup(it) })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { viewModel.backupNow() }, enabled = !busy) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.onedrive_backup_now))
                }
                Button(
                    onClick = { confirmLatest = true },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.onedrive_restore))
                }
            }
            OutlinedButton(onClick = { viewModel.openVersions() }, enabled = !busy) {
                Icon(Icons.Default.History, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.onedrive_restore_version))
            }
        }

        if (busy) CircularProgressIndicator()
        status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    }

    if (confirmLatest) {
        AlertDialog(
            onDismissRequest = { confirmLatest = false },
            title = { Text(stringResource(R.string.onedrive_restore_confirm_title)) },
            text = { Text(stringResource(R.string.onedrive_restore_confirm_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLatest = false
                    viewModel.restoreLatest()
                }) { Text(stringResource(R.string.onedrive_restore)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLatest = false }) { Text(stringResource(R.string.onedrive_cancel)) }
            }
        )
    }

    versions?.let { list ->
        AlertDialog(
            onDismissRequest = { viewModel.closeVersions() },
            title = { Text(stringResource(R.string.onedrive_versions_title)) },
            text = {
                if (list.isEmpty()) {
                    Text(stringResource(R.string.onedrive_versions_empty))
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        list.forEach { version ->
                            Text(
                                versionLabel(context, version),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { pendingVersion = version }
                                    .padding(vertical = 12.dp),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.closeVersions() }) { Text(stringResource(R.string.onedrive_cancel)) }
            }
        )
    }

    pendingVersion?.let { version ->
        AlertDialog(
            onDismissRequest = { pendingVersion = null },
            title = { Text(stringResource(R.string.onedrive_restore_confirm_title)) },
            text = {
                Text(stringResource(R.string.onedrive_restore_version_confirm_msg, versionLabel(context, version)))
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingVersion = null
                    viewModel.restoreVersion(version)
                }) { Text(stringResource(R.string.onedrive_restore)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingVersion = null }) { Text(stringResource(R.string.onedrive_cancel)) }
            }
        )
    }
}

private fun versionLabel(context: android.content.Context, version: OneDriveVersion): String {
    val date = version.lastModified
        ?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }
        ?: version.id
    return "$date · ${Formatter.formatShortFileSize(context, version.size)}"
}
