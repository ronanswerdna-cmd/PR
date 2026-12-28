package com.example.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        // Micro-barre supérieure compacte (laisser un maximum d'espace au WebView)
        Surface(
            color = ObsidianSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SiteTarget.entries.forEach { site ->
                    val selected = site == activeSite
                    OutlinedButton(
                        onClick = { onSelectSite(site) },
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        border = BorderStroke(
                            1.dp,
                            if (selected) EmeraldPrimary else ObsidianBorder
                        ),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = site.label,
                            color = if (selected) EmeraldPrimary else TextMuted,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }

                Button(
                    onClick = onToggleEngine,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (snapshot.isRunning) BlockedRose else EmeraldPrimary,
                        contentColor = if (snapshot.isRunning) TextPrimary else ObsidianBg
                    )
                ) {
                    Text(
                        text = if (snapshot.isRunning) "Stop" else "Start",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        HorizontalDivider(color = ObsidianBorder)

        // Double WebView persistant empilé (occupe tout le reste de l'écran)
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
