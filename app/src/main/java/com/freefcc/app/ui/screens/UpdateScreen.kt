package com.freefcc.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freefcc.app.AppState
import com.freefcc.app.FccViewModel
import com.freefcc.app.ui.components.GlowButton
import com.freefcc.app.ui.components.GlowButtonSize
import com.freefcc.app.ui.components.GlowCard
import com.freefcc.app.ui.components.ProgressDisplay
import com.freefcc.app.ui.components.StatusBadge
import com.freefcc.app.ui.theme.Amber
import com.freefcc.app.ui.theme.BrandCyan
import com.freefcc.app.ui.theme.DarkBorder
import com.freefcc.app.ui.theme.StatusGreen
import com.freefcc.app.ui.theme.StatusRed
import com.freefcc.app.ui.theme.TextMuted
import com.freefcc.app.ui.theme.TextPrimary
import com.freefcc.app.ui.theme.TextSecondary


private val PageHorizontalPadding = 16.dp
private val PageTopPadding = 8.dp
private val PageBottomPadding = 16.dp
private val SectionSpacing = 10.dp

@Composable
fun UpdateScreen(
    viewModel: FccViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        val cachedInfo = state.updateInfo
        if (cachedInfo != null &&
            cachedInfo.version != FccViewModel.APP_VERSION &&
            !state.updateAvailable &&
            !state.isCheckingUpdate
        ) {
            viewModel.checkForUpdates(force = true)
        }
    }

    UpdateScreenContent(
        state = state,
        onCheckForUpdates = { viewModel.checkForUpdates(force = true) },
        onSetUpdateChannel = { channel -> viewModel.setUpdateChannel(channel) },
        onDownloadUpdate = { viewModel.downloadUpdate() },
        onInstallUpdate = { viewModel.installUpdate() },
        onReDownloadUpdate = { viewModel.reDownloadUpdate() },
        modifier = modifier
    )
}

@Composable
fun UpdateScreenContent(
    state: AppState,
    onCheckForUpdates: () -> Unit,
    onSetUpdateChannel: (String) -> Unit,
    onDownloadUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onReDownloadUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PageHorizontalPadding)
            .padding(bottom = PageBottomPadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(PageTopPadding))

        // 1. Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.SystemUpdate, null, tint = BrandCyan, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "APP UPDATES",
                color = BrandCyan,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.5.sp
            )
            Spacer(Modifier.weight(1f))
            StatusBadge(
                text = if (state.updateAvailable) "🔴 UPDATE AVAILABLE" else "🟢 UP TO DATE",
                color = if (state.updateAvailable) StatusRed else StatusGreen
            )
        }

        Spacer(Modifier.height(SectionSpacing))

        // 2. Checking state / Error state / Content
        if (state.isCheckingUpdate) {
            GlowCard(borderColor = BrandCyan.copy(0.4f)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp, color = BrandCyan, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Checking for updates on GitHub...", color = BrandCyan, fontSize = 12.sp)
                }
            }
            return
        }

        val info = state.updateInfo
        if (info == null) {
            if (state.updateChecked) {
                GlowCard(borderColor = StatusRed.copy(0.35f)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Outlined.CloudOff, null, tint = TextMuted, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Unable to check for updates", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            state.updateError.ifEmpty { "Make sure you are connected to Wi-Fi and try again." },
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        UpdateChannelSelector(
                            updateChannel = state.updateChannel,
                            onSetUpdateChannel = onSetUpdateChannel
                        )
                        Spacer(Modifier.height(12.dp))
                        GlowButton(
                            text = "RETRY NOW",
                            color = BrandCyan,
                            onClick = onCheckForUpdates,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            } else {
                GlowCard(borderColor = DarkBorder) {
                    Text("Current Version: v${FccViewModel.APP_VERSION}", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    UpdateChannelSelector(
                        updateChannel = state.updateChannel,
                        onSetUpdateChannel = onSetUpdateChannel
                    )
                    Spacer(Modifier.height(12.dp))
                    GlowButton(
                        text = "CHECK FOR UPDATES",
                        color = BrandCyan,
                        onClick = onCheckForUpdates,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            SupportKofiCard()
            return
        }

        // 3. Status Overview Card
        GlowCard(borderColor = if (state.updateAvailable) StatusGreen.copy(0.5f) else DarkBorder) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (state.updateAvailable) "Update Available" else "App Up to Date",
                        color = if (state.updateAvailable) StatusGreen else TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text("Current Version: v${FccViewModel.APP_VERSION}", color = TextSecondary, fontSize = 12.sp)
                }
                Icon(
                    if (state.updateAvailable) Icons.Filled.NewReleases else Icons.Filled.CheckCircle,
                    null,
                    tint = if (state.updateAvailable) StatusGreen else TextMuted,
                    modifier = Modifier.size(34.dp)
                )
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = DarkBorder.copy(0.5f), thickness = 1.dp)
            Spacer(Modifier.height(10.dp))

            UpdateChannelSelector(
                updateChannel = state.updateChannel,
                onSetUpdateChannel = onSetUpdateChannel
            )

            if (state.updateAvailable) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = DarkBorder.copy(0.5f), thickness = 1.dp)
                Spacer(Modifier.height(10.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Latest Version:", color = TextSecondary, fontSize = 12.sp)
                    Text("v${info.version}", color = StatusGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Release Date:", color = TextSecondary, fontSize = 12.sp)
                    Text(
                        info.publishedAt.split("T").firstOrNull() ?: "",
                        color = TextPrimary, fontSize = 12.sp
                    )
                }
                if (info.apkSize > 0) {
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("APK Size:", color = TextSecondary, fontSize = 12.sp)
                        Text(
                            "%.1f MB".format(java.util.Locale.US, info.apkSize / 1048576.0),
                            color = TextPrimary, fontSize = 12.sp
                        )
                    }
                }
            }

            // Changelog / Release Notes
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = DarkBorder.copy(0.5f), thickness = 1.dp)
            Spacer(Modifier.height(10.dp))

            Text("Release Notes (v${info.version})", color = BrandCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))

            Surface(
                color = Color(0xFF0F141C),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    info.changelog.ifEmpty { "No release notes provided." },
                    color = TextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }

            Spacer(Modifier.height(12.dp))

            // Action Buttons
            if (state.updateAvailable) {
                when {
                    state.isDownloadingUpdate -> {
                        ProgressDisplay(
                            progress = state.updateDownloadProgress,
                            label = if (state.updateDownloadProgress <= 0f) "Connecting to GitHub..." else "Downloading... (${(state.updateDownloadProgress * 100).toInt()}%)",
                            startColor = StatusGreen,
                            endColor = BrandCyan
                        )
                    }
                    state.isUpdateDownloaded -> {
                        GlowButton(
                            text = "INSTALL UPDATE",
                            color = StatusGreen,
                            filled = true,
                            size = GlowButtonSize.LARGE,
                            onClick = onInstallUpdate,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        GlowButton(
                            text = "DOWNLOAD AGAIN",
                            color = BrandCyan,
                            filled = false,
                            onClick = onReDownloadUpdate,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    else -> {
                        GlowButton(
                            text = "DOWNLOAD UPDATE v${info.version}",
                            color = StatusGreen,
                            filled = true,
                            size = GlowButtonSize.LARGE,
                            onClick = onDownloadUpdate,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            if (state.updateError.isNotEmpty()) {
                Text(
                    state.updateError,
                    color = StatusRed,
                    fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }

            GlowButton(
                text = "CHECK AGAIN",
                color = BrandCyan,
                filled = false,
                onClick = onCheckForUpdates,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(16.dp))
            SupportKofiCard()
        }
    }
}

@Composable
private fun SupportKofiCard() {
    val uriHandler = LocalUriHandler.current
    GlowCard(
        borderColor = Color(0xFFFF5E5B).copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Support Development",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Text(
                    text = "Buy a coffee to support FreeFCC Custom",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
            GlowButton(
                text = "☕ KO-FI",
                color = Color(0xFFFF5E5B),
                filled = true,
                size = GlowButtonSize.COMPACT,
                onClick = {
                    try {
                        uriHandler.openUri("https://ko-fi.com/nobodysan")
                    } catch (_: Exception) {}
                },
                modifier = Modifier.width(100.dp)
            )
        }
    }
}

@Composable
private fun UpdateChannelSelector(
    updateChannel: String,
    onSetUpdateChannel: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text("Update Channel", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val isStable = updateChannel == "stable"
            Surface(
                onClick = { onSetUpdateChannel("stable") },
                shape = RoundedCornerShape(8.dp),
                color = if (isStable) StatusGreen.copy(0.2f) else DarkBorder.copy(0.3f),
                border = BorderStroke(1.dp, if (isStable) StatusGreen else DarkBorder),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    Text("🟢 Stable", color = if (isStable) StatusGreen else TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            val isExperimental = updateChannel == "experimental"
            Surface(
                onClick = { onSetUpdateChannel("experimental") },
                shape = RoundedCornerShape(8.dp),
                color = if (isExperimental) Amber.copy(0.2f) else DarkBorder.copy(0.3f),
                border = BorderStroke(1.dp, if (isExperimental) Amber else DarkBorder),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    Text("🧪 Beta / Pre-release", color = if (isExperimental) Amber else TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
