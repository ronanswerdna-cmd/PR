package com.example.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.browser.RestrictedWebViewFactory
import com.example.domain.EngineConfig
import com.example.domain.EngineSnapshot
import com.example.domain.SiteTarget
import com.example.domain.TaskMode
import com.example.ui.theme.BlockedRose
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

@Composable
fun BrowserScreen(
    activeSite: SiteTarget,
    config: EngineConfig,
    snapshot: EngineSnapshot,
    factory: RestrictedWebViewFactory,
    onSelectSite: (SiteTarget) -> Unit,
    onToggleEngine: () -> Unit,
    onSelectMode: (TaskMode) -> Unit,
    onToggleDataSaver: (Boolean) -> Unit,
    onToggleSoftwareRendering: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // Barre de contrôle supérieure
        Surface(
            color = ObsidianSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = snapshot.phase.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = "Cycle ${snapshot.batchCompleted}/${config.batchTaskLimit} · Solde ${snapshot.stats.formattedBalance} · ${snapshot.currentMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1
                        )
                    }
                    Button(
                        onClick = onToggleEngine,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (snapshot.isRunning) BlockedRose else EmeraldPrimary,
                            contentColor = if (snapshot.isRunning) TextPrimary else ObsidianBg
                        )
                    ) {
                        Text(
                            text = if (snapshot.isRunning) "Arrêter" else "Démarrer",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Sélecteur dual WebView + Mode tâche
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SiteTarget.entries.forEach { site ->
                        val selected = site == activeSite
                        OutlinedButton(
                            onClick = { onSelectSite(site) },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(
                                1.dp,
                                if (selected) EmeraldPrimary else ObsidianBorder
                            ),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = site.label,
                                color = if (selected) EmeraldPrimary else TextMuted,
                                maxLines = 1
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TaskMode.entries.forEach { mode ->
                        FilterChip(
                            selected = config.taskMode == mode,
                            onClick = { onSelectMode(mode) },
                            label = {
                                Text(
                                    text = when (mode) {
                                        TaskMode.FOLLOWS_ONLY -> "Abonn."
                                        TaskMode.LIKES_ONLY -> "J'aime"
                                        TaskMode.FOLLOWS_THEN_LIKES -> "Abonn.→Like"
                                    },
                                    maxLines = 1
                                )
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Éco Data", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        Switch(
                            checked = config.dataSaverEnabled,
                            onCheckedChange = onToggleDataSaver,
                            colors = SwitchDefaults.colors(checkedTrackColor = EmeraldPrimary)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Rendu logiciel", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        Switch(
                            checked = config.useSoftwareRendering,
                            onCheckedChange = onToggleSoftwareRendering,
                            colors = SwitchDefaults.colors(checkedTrackColor = EmeraldPrimary)
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = ObsidianBorder)

        // Double WebView persistant empilé (les deux restent montés en mémoire)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(ObsidianBg)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        val prWv = factory.getOrCreate(SiteTarget.PR_SOCIAL)
                        val igWv = factory.getOrCreate(SiteTarget.INSTAGRAM)
                        (prWv.parent as? ViewGroup)?.removeView(prWv)
                        (igWv.parent as? ViewGroup)?.removeView(igWv)
                        addView(prWv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        addView(igWv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    }
                },
                update = { container ->
                    val prWv = factory.getOrCreate(SiteTarget.PR_SOCIAL)
                    val igWv = factory.getOrCreate(SiteTarget.INSTAGRAM)
                    prWv.visibility = if (activeSite == SiteTarget.PR_SOCIAL) View.VISIBLE else View.INVISIBLE
                    igWv.visibility = if (activeSite == SiteTarget.INSTAGRAM) View.VISIBLE else View.INVISIBLE
                    container.bringChildToFront(if (activeSite == SiteTarget.PR_SOCIAL) prWv else igWv)
                }
            )
        }
    }
}
