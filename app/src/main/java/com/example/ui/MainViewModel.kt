package com.example.ui

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PRWorkApplication
import com.example.data.BlockedDomainEntity
import com.example.data.ExecutionLogEntity
import com.example.data.ScriptEntity
import com.example.domain.AccountSessionState
import com.example.domain.AppTab
import com.example.domain.EngineConfig
import com.example.domain.EngineSnapshot
import com.example.domain.LogLevel
import com.example.domain.PermissionStatus
import com.example.domain.SiteTarget
import com.example.domain.TaskMode
import com.example.service.AutoRunnerForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PRWorkApplication
    private val repo = app.repository
    val webViewFactory = app.webViewFactory

    val sessionState: StateFlow<AccountSessionState> = repo.sessionState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AccountSessionState())

    val config: StateFlow<EngineConfig> = repo.preferences.config
    val engineSnapshot: StateFlow<EngineSnapshot> = app.engine.snapshot

    val scripts: StateFlow<List<ScriptEntity>> = repo.scripts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val logs: StateFlow<List<ExecutionLogEntity>> = repo.logs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val blockedDomains: StateFlow<List<BlockedDomainEntity>> = repo.blockedDomains
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isBrowserUnlocked = MutableStateFlow(false)
    val isBrowserUnlocked: StateFlow<Boolean> = _isBrowserUnlocked.asStateFlow()

    private val _activeTab = MutableStateFlow(AppTab.BROWSER)
    val activeTab: StateFlow<AppTab> = _activeTab.asStateFlow()

    private val _activeSite = MutableStateFlow(SiteTarget.PR_SOCIAL)
    val activeSite: StateFlow<SiteTarget> = _activeSite.asStateFlow()

    private val _permissions = MutableStateFlow(checkPermissions())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _scriptsUnlocked = MutableStateFlow(false)
    val scriptsUnlocked: StateFlow<Boolean> = _scriptsUnlocked.asStateFlow()

    private val _lastManualOutput = MutableStateFlow<String?>(null)
    val lastManualOutput: StateFlow<String?> = _lastManualOutput.asStateFlow()

    init {
        viewModelScope.launch {
            AutoRunnerForegroundService.navigationEvents.collect { tab ->
                if (_isBrowserUnlocked.value) {
                    _activeTab.value = tab
                }
            }
        }
    }

    fun refreshPermissions() {
        _permissions.value = checkPermissions()
    }

    private fun checkPermissions(): PermissionStatus {
        val ctx = getApplication<Application>()
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                ctx,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true

        val overlayOk = Settings.canDrawOverlays(ctx)
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(ctx.packageName)

        return PermissionStatus(
            notificationsGranted = notifOk,
            overlayGranted = overlayOk,
            batteryIgnored = batteryOk
        )
    }

    fun confirmAccount(target: SiteTarget) {
        viewModelScope.launch {
            repo.saveSession(target, true, null)
            repo.log(LogLevel.SUCCESS, "Gate", "Compte ${target.label} validé")
        }
    }

    fun resetAccount(target: SiteTarget) {
        viewModelScope.launch {
            repo.saveSession(target, false, null)
            _isBrowserUnlocked.value = false
            repo.log(LogLevel.WARN, "Gate", "Session ${target.label} réinitialisée")
        }
    }

    fun unlockBrowser() {
        if (!sessionState.value.allConnected) return
        _isBrowserUnlocked.value = true
        _activeTab.value = AppTab.BROWSER
        AutoRunnerForegroundService.sendAction(getApplication(), AutoRunnerForegroundService.ACTION_SHOW_BUBBLE)
    }

    fun startFromGate() {
        if (!sessionState.value.allConnected) return
        _isBrowserUnlocked.value = true
        _activeTab.value = AppTab.BROWSER
        AutoRunnerForegroundService.sendAction(getApplication(), AutoRunnerForegroundService.ACTION_START)
    }

    fun toggleEngine() {
        val action = if (engineSnapshot.value.isRunning) {
            AutoRunnerForegroundService.ACTION_STOP
        } else {
            AutoRunnerForegroundService.ACTION_START
        }
        AutoRunnerForegroundService.sendAction(getApplication(), action)
    }

    fun selectTab(tab: AppTab) {
        _activeTab.value = tab
    }

    fun selectSite(site: SiteTarget) {
        _activeSite.value = site
    }

    fun setTaskMode(mode: TaskMode) {
        repo.preferences.updateTaskMode(mode)
    }

    fun setDataSaver(enabled: Boolean) {
        repo.preferences.setDataSaverEnabled(enabled)
    }

    fun setSoftwareRendering(enabled: Boolean) {
        repo.preferences.setUseSoftwareRendering(enabled)
        webViewFactory.applySoftwareRenderingToAll(enabled)
    }

    fun unlockScripts(password: String): Boolean {
        val ok = repo.preferences.verifyAdminPassword(password)
        if (ok) _scriptsUnlocked.value = true
        return ok
    }

    fun lockScripts() {
        _scriptsUnlocked.value = false
    }

    fun saveScript(entity: ScriptEntity) {
        viewModelScope.launch {
            repo.saveScript(entity)
            repo.log(LogLevel.INFO, "Scripts", "Script enregistré : ${entity.name}")
        }
    }

    fun toggleScriptEnabled(name: String, enabled: Boolean) {
        viewModelScope.launch {
            repo.toggleScript(name, enabled)
        }
    }

    fun runScriptManually(entity: ScriptEntity) {
        viewModelScope.launch {
            val target = runCatching { SiteTarget.valueOf(entity.targetSite) }
                .getOrDefault(SiteTarget.PR_SOCIAL)
            val result = app.engine.runManualScript(entity.name, target)
            _lastManualOutput.value = "${entity.name} → $result"
        }
    }

    fun clearLogs() {
        viewModelScope.launch { repo.clearLogs() }
    }

    fun clearBlockedDomains() {
        viewModelScope.launch { repo.clearBlockedDomains() }
    }
}
