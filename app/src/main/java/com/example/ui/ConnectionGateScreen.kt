package com.example.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.browser.AccountLoginModal
import com.example.browser.RestrictedWebViewFactory
import com.example.domain.AccountSessionState
import com.example.domain.AppFeedPayload
import com.example.domain.LicenseStatus
import com.example.domain.PermissionStatus
import com.example.domain.SiteTarget
import com.example.ui.theme.BlockedRose
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PrOrangeAccent
import com.example.ui.theme.PrOrangePrimary
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

@Composable
fun ConnectionGateScreen(
    session: AccountSessionState,
    permissions: PermissionStatus,
    licenseStatus: LicenseStatus,
    isCheckingLicense: Boolean,
    appFeed: AppFeedPayload,
    webViewFactory: RestrictedWebViewFactory,
    onActivateKey: (String) -> Unit,
    onResetKey: () -> Unit,
    onConfirmAccount: (SiteTarget) -> Unit,
    onResetAccount: (SiteTarget) -> Unit,
    onRefreshPermissions: () -> Unit,
    onUnlockBrowser: () -> Unit,
    onStartFromGate: () -> Unit
) {
    val context = LocalContext.current
    var activeModal by remember { mutableStateOf<SiteTarget?>(null) }
    var keyInput by remember(licenseStatus.code) { mutableStateOf(licenseStatus.code) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val canEnterApp = session.allConnected && licenseStatus.isValid

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_pr_team_logo),
                contentDescription = "Logo PR Work",
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "PR Work",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary
                )
                Text(
                    text = "Créé par Crypto MG",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PrOrangeAccent
                )
            }
        }
        Surface(
            color = ObsidianSurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(
                1.dp,
                if (licenseStatus.isValid) SuccessGreen.copy(alpha = 0.6f) else PrOrangePrimary.copy(alpha = 0.6f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Clé d'accès client",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    if (licenseStatus.isValid) {
                        TextButton(onClick = onResetKey) {
                            Text("Changer", color = TextMuted, fontSize = 11.5.sp)
                        }
                    }
                }

                if (licenseStatus.isValid) {
                    Text(
                        text = "Licence active · ${licenseStatus.daysLeft} jour(s) restant(s)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = SuccessGreen
                    )
                    if (licenseStatus.expiresAt.isNotBlank()) {
                        Text(
                            text = "Expiration : ${licenseStatus.expiresAt}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                } else {
                    Text(
                        text = "Entrez votre clé d'accès (1 à 30 jours) fournie par Crypto MG.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )

                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it.uppercase() },
                        singleLine = true,
                        placeholder = { Text("Ex: CMG-XXXX-XXXX", color = TextMuted, fontSize = 13.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrOrangePrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = PrOrangePrimary
                        )
                    )

                    if (licenseStatus.message.isNotBlank()) {
                        Text(
                            text = licenseStatus.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = BlockedRose
                        )
                    }

                    Button(
                        onClick = { onActivateKey(keyInput) },
                        enabled = !isCheckingLicense && keyInput.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PrOrangePrimary,
                            contentColor = ObsidianBg
                        )
                    ) {
                        if (isCheckingLicense) {
                            CircularProgressIndicator(
                                color = ObsidianBg,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Text("Activer la clé", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(appFeed.contactUrl))
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, PrOrangePrimary.copy(alpha = 0.7f))
                    ) {
                        Text(
                            text = appFeed.contactLabel,
                            color = PrOrangeAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Text(
            text = "Comptes requis (${session.connectedCount}/2)",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary
        )

        AccountRowCard(
            title = "PR.SOCIAL",
            subtitle = if (session.prSocialConnected) "Session connectée" else "Connexion requise sur pr.social",
            connected = session.prSocialConnected,
            onOpen = { activeModal = SiteTarget.PR_SOCIAL },
            onReset = { onResetAccount(SiteTarget.PR_SOCIAL) }
        )

        AccountRowCard(
            title = "Instagram",
            subtitle = if (session.instagramConnected) {
                session.instagramUsername?.let { "Connecté : @${it.removePrefix("@")}" } ?: "Session connectée"
            } else {
                "Connexion requise sur instagram.com"
            },
            connected = session.instagramConnected,
            onOpen = { activeModal = SiteTarget.INSTAGRAM },
            onReset = { onResetAccount(SiteTarget.INSTAGRAM) }
        )
        Text(
            text = "Autorisations système",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary
        )

        Surface(
            color = ObsidianSurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ObsidianBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PermissionRow(
                    label = "Notifications",
                    granted = permissions.notificationsGranted,
                    onRequest = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
                HorizontalDivider(color = ObsidianBorder)
                PermissionRow(
                    label = "Bulle flottante (Superposition)",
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
                    label = "Batterie sans restriction",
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

        if (canEnterApp) {
            Button(
                onClick = onStartFromGate,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrOrangePrimary,
                    contentColor = ObsidianBg
                )
            ) {
                Text("Démarrer le travail", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            OutlinedButton(
                onClick = onUnlockBrowser,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Text("Ouvrir le navigateur", color = TextPrimary, fontSize = 13.sp)
            }
        } else {
            Surface(
                color = ObsidianSurface,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        !licenseStatus.isValid -> "Activez votre clé d'accès Crypto MG pour déverrouiller l'application."
                        else -> "Connectez PR.SOCIAL et Instagram (2/2) pour continuer."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PrOrangeAccent,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Text(
            text = "PR Work · Créé par Crypto MG",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        )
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
        border = BorderStroke(1.dp, if (connected) SuccessGreen.copy(alpha = 0.5f) else ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (connected) SuccessGreen else TextMuted
                )
            }
            if (connected) {
                TextButton(onClick = onReset) {
                    Text("Déconnecter", color = BlockedRose, fontSize = 12.sp)
                }
            } else {
                Button(
                    onClick = onOpen,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PrOrangePrimary,
                        contentColor = ObsidianBg
                    )
                ) {
                    Text("Connecter", fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                color = if (granted) SuccessGreen else BlockedRose
            )
        }
        if (!granted) {
            OutlinedButton(
                onClick = onRequest,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Text("Activer", color = TextPrimary, fontSize = 12.sp)
            }
        }
    }
}
