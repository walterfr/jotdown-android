package br.com.jotdown.ui.viewmodel

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import br.com.jotdown.JotdownApplication
import br.com.jotdown.R
import br.com.jotdown.data.sync.CloudBackends
import br.com.jotdown.data.sync.CloudFileInfo
import br.com.jotdown.data.sync.WebDavBackend
import br.com.jotdown.data.sync.WebDavConfig
import br.com.jotdown.data.sync.WebDavConfigStore
import br.com.jotdown.util.BackupUtil
import br.com.jotdown.util.WebDavSyncUtil
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SettingsViewModel(private val application: JotdownApplication) : ViewModel() {
    private val syncProvider = application.syncProvider
    private val billingProvider = application.billingProvider

    // ── Drawing ─────────────────────────────────────────────────────────────
    // Same file/keys read by ReaderScreen ("pdf_prefs" / "draw_with_finger", …).
    private val readerPrefs = application.getSharedPreferences("pdf_prefs", Context.MODE_PRIVATE)

    private val _drawWithFinger = MutableStateFlow(readerPrefs.getBoolean("draw_with_finger", false))
    val drawWithFinger: StateFlow<Boolean> = _drawWithFinger.asStateFlow()

    fun setDrawWithFinger(enabled: Boolean) {
        readerPrefs.edit().putBoolean("draw_with_finger", enabled).apply()
        _drawWithFinger.value = enabled
    }

    private val _doubleTapToDeselect = MutableStateFlow(readerPrefs.getBoolean("double_tap_to_deselect", false))
    val doubleTapToDeselect: StateFlow<Boolean> = _doubleTapToDeselect.asStateFlow()

    fun setDoubleTapToDeselect(enabled: Boolean) {
        readerPrefs.edit().putBoolean("double_tap_to_deselect", enabled).apply()
        _doubleTapToDeselect.value = enabled
    }

    private val _twoFingerScroll = MutableStateFlow(readerPrefs.getBoolean("two_finger_scroll", false))
    val twoFingerScroll: StateFlow<Boolean> = _twoFingerScroll.asStateFlow()

    fun setTwoFingerScroll(enabled: Boolean) {
        readerPrefs.edit().putBoolean("two_finger_scroll", enabled).apply()
        _twoFingerScroll.value = enabled
    }

    private val _twoThreeFingerUndo = MutableStateFlow(readerPrefs.getBoolean("two_three_finger_undo", true))
    val twoThreeFingerUndo: StateFlow<Boolean> = _twoThreeFingerUndo.asStateFlow()

    fun setTwoThreeFingerUndo(enabled: Boolean) {
        readerPrefs.edit().putBoolean("two_three_finger_undo", enabled).apply()
        _twoThreeFingerUndo.value = enabled
    }

    private val _stylusButtonAction = MutableStateFlow(readerPrefs.getString("stylus_button_action", "ERASER") ?: "ERASER")
    val stylusButtonAction: StateFlow<String> = _stylusButtonAction.asStateFlow()

    fun setStylusButtonAction(action: String) {
        readerPrefs.edit().putString("stylus_button_action", action).apply()
        _stylusButtonAction.value = action
    }

    private val _holdToShape = MutableStateFlow(readerPrefs.getBoolean("hold_to_shape", true))
    val holdToShape: StateFlow<Boolean> = _holdToShape.asStateFlow()

    fun setHoldToShape(enabled: Boolean) {
        readerPrefs.edit().putBoolean("hold_to_shape", enabled).apply()
        _holdToShape.value = enabled
    }

    // ── Reader Tabs ──────────────────────────────────────────────────────────
    val isBillingSupported: Boolean = billingProvider.isBillingSupported

    private val _tabsInFullscreen = MutableStateFlow(readerPrefs.getBoolean("tabs_in_fullscreen", false))
    val tabsInFullscreen: StateFlow<Boolean> = _tabsInFullscreen.asStateFlow()

    fun setTabsInFullscreen(enabled: Boolean) {
        readerPrefs.edit().putBoolean("tabs_in_fullscreen", enabled).apply()
        _tabsInFullscreen.value = enabled
    }

    val isPro: StateFlow<Boolean> = billingProvider.isPro
    val proPrice: StateFlow<String?> = billingProvider.proPrice

    fun launchPurchase(activity: android.app.Activity) = billingProvider.launchPurchase(activity)

    private val _signedInEmail = MutableStateFlow<String?>(null)
    val signedInEmail: StateFlow<String?> = _signedInEmail.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private val dictionaryRepository = application.dictionaryRepository

    private val _isPtDictDownloaded = MutableStateFlow(false)
    val isPtDictDownloaded: StateFlow<Boolean> = _isPtDictDownloaded.asStateFlow()

    private val _isEnDictDownloaded = MutableStateFlow(false)
    val isEnDictDownloaded: StateFlow<Boolean> = _isEnDictDownloaded.asStateFlow()

    private val _dictDownloadProgress = MutableStateFlow<Map<String, Int>>(emptyMap())
    val dictDownloadProgress: StateFlow<Map<String, Int>> = _dictDownloadProgress.asStateFlow()

    init {
        checkDictionaryStatus()
    }

    fun checkDictionaryStatus() {
        _isPtDictDownloaded.value = dictionaryRepository.isDownloaded("pt")
        _isEnDictDownloaded.value = dictionaryRepository.isDownloaded("en")
    }

    fun downloadDictionary(lang: String) {
        viewModelScope.launch {
            _dictDownloadProgress.value = _dictDownloadProgress.value.toMutableMap().apply { put(lang, 0) }
            val success = dictionaryRepository.downloadDictionary(lang) { progress ->
                _dictDownloadProgress.value = _dictDownloadProgress.value.toMutableMap().apply { put(lang, progress) }
            }
            if (success) {
                _syncMessage.value = application.getString(R.string.msg_dict_downloaded, lang)
            } else {
                _syncMessage.value = application.getString(R.string.msg_dict_download_error, lang)
            }
            _dictDownloadProgress.value = _dictDownloadProgress.value.toMutableMap().apply { remove(lang) }
            checkDictionaryStatus()
        }
    }

    fun deleteDictionary(lang: String) {
        if (dictionaryRepository.deleteDictionary(lang)) {
            _syncMessage.value = application.getString(R.string.msg_dict_removed, lang)
        } else {
            _syncMessage.value = application.getString(R.string.msg_dict_remove_error, lang)
        }
        checkDictionaryStatus()
    }

    fun checkSignInStatus() {
        _signedInEmail.value = syncProvider.getSignedInAccountEmail(application)
    }

    fun setSyncMessage(message: String) {
        _syncMessage.value = message
    }

    fun getSignInIntent(): Intent? {
        return syncProvider.getSignInIntent(application)
    }

    fun handleSignInResult(intent: Intent?) {
        viewModelScope.launch {
            val result = syncProvider.handleSignInResult(application, intent)
            if (result.isSuccess) {
                checkSignInStatus()
            } else {
                _syncMessage.value = application.getString(R.string.msg_login_error, result.exceptionOrNull()?.message ?: "")
            }
        }
    }

    fun signOut() {
        syncProvider.signOut(application)
        _signedInEmail.value = null
    }

    fun backupNow() {
        viewModelScope.launch {
            _isSyncing.value = true
            _syncMessage.value = application.getString(R.string.msg_backup_running)
            val result = syncProvider.backupNow(application)
            _isSyncing.value = false
            if (result.isSuccess) {
                _syncMessage.value = application.getString(R.string.msg_backup_done)
            } else {
                _syncMessage.value = application.getString(R.string.msg_backup_error, result.exceptionOrNull()?.message ?: "")
            }
        }
    }

    fun restoreNow() {
        viewModelScope.launch {
            _isSyncing.value = true
            _syncMessage.value = application.getString(R.string.msg_restore_starting)
            val result = syncProvider.restoreNow(application)
            _isSyncing.value = false
            if (result.isSuccess) {
                _syncMessage.value = application.getString(R.string.msg_restore_done)
                kotlinx.coroutines.delay(2000)
                val intent = application.packageManager.getLaunchIntentForPackage(application.packageName)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
                    application.startActivity(intent)
                }
                Runtime.getRuntime().exit(0)
            } else {
                val detail = result.exceptionOrNull()?.let { BackupUtil.restoreErrorDetail(application, it) } ?: ""
                _syncMessage.value = application.getString(R.string.msg_restore_error, detail)
            }
        }
    }

    fun schedulePeriodicBackup(hours: Long) {
        // Persisted so enabling another backend's auto-backup reuses the same interval.
        CloudBackends.setBackupIntervalHours(application, hours)
        application.syncManager.schedulePeriodicBackup(hours)
    }

    // ── Drive Library ─────────────────────────────────────────────────────────

    private val drivePrefs = application.getSharedPreferences("jotdown_drive", Context.MODE_PRIVATE)

    private val _driveFolderName = MutableStateFlow<String?>(drivePrefs.getString("folder_name", null))
    val driveFolderName: StateFlow<String?> = _driveFolderName.asStateFlow()

    private val _driveFolderConnecting = MutableStateFlow(false)
    val driveFolderConnecting: StateFlow<Boolean> = _driveFolderConnecting.asStateFlow()

    fun hasDriveReadAccess(): Boolean = syncProvider.hasDriveReadAccess(application)

    fun getDriveLibraryIntent(): Intent? = syncProvider.getDriveLibraryIntent(application)

    fun handleDriveLibrarySignIn(intent: Intent?, pendingFolderName: String) {
        viewModelScope.launch {
            val result = syncProvider.handleSignInResult(application, intent)
            if (result.isSuccess) {
                checkSignInStatus()
                // Picker will be opened by the launcher callback in SettingsScreen
            } else {
                _syncMessage.value = application.getString(R.string.msg_drive_auth_error, result.exceptionOrNull()?.message ?: "")
            }
        }
    }

    fun connectDriveFolder(folderName: String) = viewModelScope.launch {
        _driveFolderConnecting.value = true
        _syncMessage.value = application.getString(R.string.msg_drive_search_folder, folderName)
        val result = syncProvider.findDriveFolderByName(application, folderName)
        result.fold(
            onSuccess = { folder ->
                if (folder != null) {
                    drivePrefs.edit()
                        .putString("folder_id", folder.id)
                        .putString("folder_name", folderName)
                        .apply()
                    _driveFolderName.value = folderName
                    _syncMessage.value = application.getString(R.string.msg_drive_folder_connected, folderName)
                } else {
                    _syncMessage.value = application.getString(R.string.msg_drive_folder_not_found, folderName)
                }
            },
            onFailure = { e ->
                _syncMessage.value = application.getString(R.string.msg_drive_folder_error, e.message ?: "")
            }
        )
        _driveFolderConnecting.value = false
    }

    fun disconnectDriveFolder() {
        drivePrefs.edit().remove("folder_id").remove("folder_name").apply()
        _driveFolderName.value = null
        _syncMessage.value = null
    }

    // ── Drive Folder Picker ─────────────────────────────────────────────────

    /** Breadcrumb entry: folder id + display name. Root uses id="root". */
    data class BreadcrumbEntry(val id: String, val name: String)

    data class DriveFolderPickerState(
        val isOpen: Boolean = false,
        val breadcrumb: List<BreadcrumbEntry> = listOf(BreadcrumbEntry("root", "Meu Drive")),
        val folders: List<CloudFileInfo> = emptyList(),
        val loading: Boolean = false,
        val error: String? = null
    )

    private val _pickerState = MutableStateFlow(DriveFolderPickerState())
    val pickerState: StateFlow<DriveFolderPickerState> = _pickerState.asStateFlow()

    fun openFolderPicker() {
        val rootName = application.getString(R.string.drive_my_drive)
        _pickerState.value = DriveFolderPickerState(
            isOpen = true,
            breadcrumb = listOf(BreadcrumbEntry("root", rootName))
        )
        loadPickerFolder("root", rootName)
    }

    fun closeFolderPicker() {
        _pickerState.value = _pickerState.value.copy(isOpen = false)
    }

    fun navigateIntoFolder(folder: CloudFileInfo) {
        val newCrumb = _pickerState.value.breadcrumb + BreadcrumbEntry(folder.id, folder.name)
        _pickerState.value = _pickerState.value.copy(breadcrumb = newCrumb)
        loadPickerFolder(folder.id, folder.name)
    }

    fun navigateToBreadcrumb(index: Int) {
        val entry = _pickerState.value.breadcrumb.getOrNull(index) ?: return
        val newCrumb = _pickerState.value.breadcrumb.take(index + 1)
        _pickerState.value = _pickerState.value.copy(breadcrumb = newCrumb)
        loadPickerFolder(entry.id, entry.name)
    }

    private fun loadPickerFolder(folderId: String, folderName: String) = viewModelScope.launch {
        _pickerState.value = _pickerState.value.copy(loading = true, error = null, folders = emptyList())
        val result = syncProvider.listDriveFolders(application, folderId)
        result.fold(
            onSuccess = { folders ->
                _pickerState.value = _pickerState.value.copy(loading = false, folders = folders)
            },
            onFailure = { e ->
                _pickerState.value = _pickerState.value.copy(loading = false, error = e.message)
            }
        )
    }

    /** Called when the user presses "Selecionar esta pasta". Saves the current folder. */
    fun selectCurrentPickerFolder() {
        val current = _pickerState.value.breadcrumb.last()
        drivePrefs.edit()
            .putString("folder_id", current.id)
            .putString("folder_name", current.name)
            .apply()
        _driveFolderName.value = current.name
        _syncMessage.value = application.getString(R.string.msg_drive_folder_connected, current.name)
        closeFolderPicker()
    }

    // ── Open FOSS WebDAV Sync ─────────────────────────────────────────────────

    // Password lives in the Keystore-backed SecureStore; WebDavConfigStore handles it.
    private val initialWebdavConfig = WebDavConfigStore.load(application)

    private val _webdavUrl = MutableStateFlow(initialWebdavConfig.url)
    val webdavUrl: StateFlow<String> = _webdavUrl.asStateFlow()

    private val _webdavFilename = MutableStateFlow(initialWebdavConfig.filename)
    val webdavFilename: StateFlow<String> = _webdavFilename.asStateFlow()

    private val _webdavUsername = MutableStateFlow(initialWebdavConfig.username)
    val webdavUsername: StateFlow<String> = _webdavUsername.asStateFlow()

    private val _webdavPassword = MutableStateFlow(initialWebdavConfig.password)
    val webdavPassword: StateFlow<String> = _webdavPassword.asStateFlow()

    private val _webdavAutoBackup = MutableStateFlow(
        CloudBackends.isAutoBackupEnabled(application, WebDavBackend.ID)
    )
    val webdavAutoBackup: StateFlow<Boolean> = _webdavAutoBackup.asStateFlow()

    fun setWebdavAutoBackup(enabled: Boolean) {
        CloudBackends.setAutoBackupEnabled(application, WebDavBackend.ID, enabled)
        _webdavAutoBackup.value = enabled
        // The periodic worker is shared by all backends; disabling WebDAV leaves it
        // running for the others (it does nothing when no backend is enabled).
        if (enabled) {
            application.syncManager.schedulePeriodicBackup(CloudBackends.backupIntervalHours(application))
        }
    }

    private val _webdavBusy = MutableStateFlow(false)
    val webdavBusy: StateFlow<Boolean> = _webdavBusy.asStateFlow()

    private val _webdavStatus = MutableStateFlow<String?>(null)
    val webdavStatus: StateFlow<String?> = _webdavStatus.asStateFlow()

    fun updateWebdavConfig(
        url: String = _webdavUrl.value,
        filename: String = _webdavFilename.value,
        username: String = _webdavUsername.value,
        password: String = _webdavPassword.value
    ) {
        _webdavUrl.value = url
        _webdavFilename.value = filename
        _webdavUsername.value = username
        _webdavPassword.value = password
        WebDavConfigStore.save(
            application,
            WebDavConfig(url = url, filename = filename, username = username, password = password)
        )
    }

    fun testWebdavConnection() = viewModelScope.launch {
        _webdavBusy.value = true
        _webdavStatus.value = application.getString(R.string.msg_webdav_testing)
        val result = WebDavSyncUtil.testConnection(
            serverUrl = _webdavUrl.value,
            username = _webdavUsername.value,
            password = _webdavPassword.value
        )
        _webdavBusy.value = false
        _webdavStatus.value = result.fold(
            onSuccess = { code -> application.getString(R.string.msg_webdav_test_ok, code) },
            onFailure = { e -> application.getString(R.string.msg_webdav_test_error, e.message ?: "") }
        )
    }

    fun uploadWebdavBackup() = viewModelScope.launch {
        _webdavBusy.value = true
        _webdavStatus.value = application.getString(R.string.msg_webdav_uploading)
        val filename = _webdavFilename.value.ifBlank { "jotdown_backup.zip" }
        val result = WebDavSyncUtil.uploadBackup(
            context = application,
            serverUrl = _webdavUrl.value,
            remoteFileName = filename,
            username = _webdavUsername.value,
            password = _webdavPassword.value
        )
        _webdavBusy.value = false
        _webdavStatus.value = result.fold(
            onSuccess = { application.getString(R.string.msg_webdav_upload_ok) },
            onFailure = { e -> application.getString(R.string.msg_webdav_upload_error, e.message ?: "") }
        )
    }

    fun restoreWebdavBackup() = viewModelScope.launch {
        _webdavBusy.value = true
        _webdavStatus.value = application.getString(R.string.msg_webdav_downloading)
        val filename = _webdavFilename.value.ifBlank { "jotdown_backup.zip" }
        val downloadResult = WebDavSyncUtil.downloadBackup(
            context = application,
            serverUrl = _webdavUrl.value,
            remoteFileName = filename,
            username = _webdavUsername.value,
            password = _webdavPassword.value
        )
        val file = downloadResult.getOrElse { e ->
            _webdavBusy.value = false
            _webdavStatus.value = application.getString(R.string.msg_restore_error, e.message ?: "")
            return@launch
        }

        val restored = try {
            BackupUtil.restoreFromZipFileChecked(application, file)
        } finally {
            runCatching { file.delete() }
        }

        _webdavBusy.value = false
        if (restored.isSuccess) {
            _webdavStatus.value = application.getString(R.string.msg_restore_done)
            delay(1500)
            val intent = application.packageManager.getLaunchIntentForPackage(application.packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
                application.startActivity(intent)
            }
            Runtime.getRuntime().exit(0)
        } else {
            val error = restored.exceptionOrNull()
            val reason = error?.let { BackupUtil.restoreErrorDetail(application, it) }
                ?: application.getString(R.string.msg_webdav_invalid_archive)
            _webdavStatus.value = application.getString(R.string.msg_restore_error, reason)
        }
    }
}

class SettingsViewModelFactory(private val application: JotdownApplication) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(application) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
