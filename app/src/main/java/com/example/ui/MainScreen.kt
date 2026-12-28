package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.example.domain.AppTab
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

@Composable
fun MainScreen(viewModel: MainViewModel) {
    val session by viewModel.sessionState.collectAsState()
    val permissions by viewModel.permissions.collectAsState()
    val isUnlocked by viewModel.isBrowserUnlocked.collectAsState()
    val activeTab by viewModel.activeTab.collectAsState()
    val activeSite by viewModel.activeSite.collectAsState()
    val config by viewModel.config.collectAsState()
    val snapshot by viewModel.engineSnapshot.collectAsState()
    val scripts by viewModel.scripts.collectAsState()
    val scriptsUnlocked by viewModel.scriptsUnlocked.collectAsState()
    val manualOutput by viewModel.lastManualOutput.collectAsState()
    val logs by viewModel.logs.collectAsState()
    val blockedDomains by viewModel.blockedDomains.collectAsState()

    if (!isUnlocked) {
        ConnectionGateScreen(
            session = session,
            permissions = permissions,
            webViewFactory = viewModel.webViewFactory,
            onConfirmAccount = viewModel::confirmAccount,
            onResetAccount = viewModel::resetAccount,
            onRefreshPermissions = viewModel::refreshPermissions,
            onUnlockBrowser = viewModel::unlockBrowser,
            onStartFromGate = viewModel::startFromGate
        )
        return
    }

    // BackHandler natif : revient à l'onglet Navigateur ou recule dans le WebView actif
    BackHandler(enabled = activeTab != AppTab.BROWSER) {
        viewModel.selectTab(AppTab.BROWSER)
    }

    BackHandler(enabled = activeTab == AppTab.BROWSER) {
        val wv = viewModel.webViewFactory.getOrCreate(activeSite)
        if (wv.canGoBack()) {
            wv.goBack()
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        bottomBar = {
            NavigationBar(containerColor = ObsidianSurface) {
                AppTab.entries.forEach { tab ->
                    val icon = when (tab) {
                        AppTab.BROWSER -> Icons.Default.Public
                        AppTab.SCRIPTS -> Icons.Default.Code
                        AppTab.CONSOLE -> Icons.Default.Terminal
                    }
                    NavigationBarItem(
                        selected = activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        icon = { Icon(icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = ObsidianBg,
                            selectedTextColor = EmeraldPrimary,
                            indicatorColor = EmeraldPrimary,
                            unselectedIconColor = TextMuted,
                            unselectedTextColor = TextMuted
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (activeTab) {
                AppTab.BROWSER -> BrowserScreen(
                    activeSite = activeSite,
                    config = config,
                    snapshot = snapshot,
                    factory = viewModel.webViewFactory,
                    onSelectSite = viewModel::selectSite,
                    onToggleEngine = viewModel::toggleEngine,
                    onSelectMode = viewModel::setTaskMode,
                    onToggleDataSaver = viewModel::setDataSaver,
                    onToggleSoftwareRendering = viewModel::setSoftwareRendering
                )
                AppTab.SCRIPTS -> ScriptsScreen(
                    unlocked = scriptsUnlocked,
                    scripts = scripts,
                    lastOutput = manualOutput,
                    onUnlock = viewModel::unlockScripts,
                    onLock = viewModel::lockScripts,
                    onToggleEnabled = viewModel::toggleScriptEnabled,
                    onSaveScript = viewModel::saveScript,
                    onRunScript = viewModel::runScriptManually
                )
                AppTab.CONSOLE -> ConsoleScreen(
                    logs = logs,
                    blockedDomains = blockedDomains,
                    onClearLogs = viewModel::clearLogs,
                    onClearBlocked = viewModel::clearBlockedDomains
                )
            }
        }
    }
}
