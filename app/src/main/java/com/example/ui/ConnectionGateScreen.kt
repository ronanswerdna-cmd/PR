package com.example.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.browser.AccountLoginModal
import com.example.browser.RestrictedWebViewFactory
import com.example.domain.AccountSessionState
import com.example.domain.PermissionStatus
import com.example.domain.SiteTarget
import com.example.ui.theme.BlockedRose
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

@Composable
fun ConnectionGateScreen(
    session: AccountSessionState,
    permissions: PermissionStatus,
    webViewFactory: RestrictedWebViewFactory,
    onConfirmAccount: (SiteTarget) -> Unit,
    onResetAccount: (SiteTarget) -> Unit,
    onRefreshPermissions: () -> Unit,
    onUnlockBrowser: () -> Unit,
    onStartFromGate: () -> Unit
) {
    val context = LocalContext.current
    var activeModal by remember { mutableStateOf<SiteTarget?>(null) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "PR Work",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary
        )
        Text(
            text = "Connectez vos deux comptes (${session.connectedCount}/2) pour déverrouiller le navigateur double WebView et le moteur automatique.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted
        )

        // Cartes comptes obligatoires
        AccountRowCard(
            title = "PR.SOCIAL",
            subtitle = if (session.prSocialConnected) "Session validée" else "Connexion requise sur https://pr.social",
            connected = session.prSocialConnected,
            onOpen = { activeModal = SiteTarget.PR_SOCIAL },
            onReset = { onResetAccount(SiteTarget.PR_SOCIAL) }
        )

        AccountRowCard(
            title = "Instagram",
            subtitle = if (session.instagramConnected) {
                session.instagramUsername?.let { "Connecté : @${it.removePrefix("@")}" } ?: "Session validée"
            } else {
                "Connexion requise sur https://instagram.com"
            },
            connected = session.instagramConnected,
            onOpen = { activeModal = SiteTarget.INSTAGRAM },
            onReset = { onResetAccount(SiteTarget.INSTAGRAM) }
        )

        HorizontalDivider(color = ObsidianBorder)

        Text(
            text = "Permissions Android requises",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary
        )

        Surface(
            color = ObsidianSurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ObsidianBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PermissionRow(
                    label = "Notifications (POST_NOTIFICATIONS)",
                    granted = permissions.notificationsGranted,
                    onRequest = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
                HorizontalDivider(color = ObsidianBorder)
                PermissionRow(
                    label = "Superposition (Bulle flottante)",
                    granted = permissions.overlayGranted,
                    onRequest = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    }
                )
                HorizontalDivider(color = ObsidianBorder)
                PermissionRow(
                    label = "Exemption optimisation batterie",
                    granted = permissions.batteryIgnored,
                    onRequest = {
                        val intent = Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        )
                        runCatching { context.startActivity(intent) }
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (session.allConnected) {
            Button(
                onClick = onStartFromGate,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldPrimary,
                    contentColor = ObsidianBg
                )
            ) {
                Text("Démarrer automatiquement", fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onUnlockBrowser,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Text("Ouvrir le navigateur", color = TextPrimary)
            }
        } else {
            Surface(
                color = ObsidianSurface,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Accès verrouillé · Validez PR.SOCIAL et Instagram (2/2) pour activer le moteur.",
                    style = MaterialTheme.typography.bodySmall,
                    color = BlockedRose,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }

    activeModal?.let { target ->
        AccountLoginModal(
            target = target,
            factory = webViewFactory,
            onConfirmed = {
                onConfirmAccount(target)
                activeModal = null
            },
            onDismiss = { activeModal = null }
        )
    }
}

@Composable
private fun AccountRowCard(
    title: String,
    subtitle: String,
    connected: Boolean,
    onOpen: () -> Unit,
    onReset: () -> Unit
) {
    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (connected) EmeraldPrimary.copy(alpha = 0.5f) else ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (connected) EmeraldPrimary else TextMuted
                )
            }
            if (connected) {
                TextButton(onClick = onReset) {
                    Text("Déconnecter", color = BlockedRose)
                }
            } else {
                Button(
                    onClick = onOpen,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldPrimary,
                        contentColor = ObsidianBg
                    )
                ) {
                    Text("Connecter", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    onRequest: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(
                text = if (granted) "Autorisée" else "À activer",
                style = MaterialTheme.typography.bodySmall,
                color = if (granted) EmeraldPrimary else BlockedRose
            )
        }
        if (!granted) {
            OutlinedButton(
                onClick = onRequest,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Text("Activer", color = TextPrimary)
            }
        }
    }
}
