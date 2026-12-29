package com.freefcc.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freefcc.app.AppState
import com.freefcc.app.AutoFccMode
import com.freefcc.app.FCC_FRAMES_SENT_UNVERIFIED
import com.freefcc.app.FccKeepaliveService
import com.freefcc.app.FccMode
import com.freefcc.app.FccPath
import com.freefcc.app.FccViewModel
import com.freefcc.app.UpdateInfo
import com.freefcc.app.fccUiPresentation
import com.freefcc.app.ui.components.AutoModeToggle
import com.freefcc.app.ui.components.ConnectionStateHeader
import com.freefcc.app.ui.components.DroneSerialCard
import com.freefcc.app.ui.components.FccPowerRingGauge
import com.freefcc.app.ui.components.GlowButton
import com.freefcc.app.ui.components.GlowButtonSize
import com.freefcc.app.ui.components.GlowCard
import com.freefcc.app.ui.components.ModeBadge
import com.freefcc.app.ui.components.ProgressDisplay
import com.freefcc.app.ui.components.PulsingStatusDot
import com.freefcc.app.ui.components.StatusBadge
import com.freefcc.app.ui.theme.Amber
import com.freefcc.app.ui.theme.BrandCyan
import com.freefcc.app.ui.theme.BrandOrange
import com.freefcc.app.ui.theme.DarkBackgroundMid
import com.freefcc.app.ui.theme.DarkBorder
import com.freefcc.app.ui.theme.DarkSurfaceElevated
import com.freefcc.app.ui.theme.FreeFccTheme
import com.freefcc.app.ui.theme.StatusGreen
import com.freefcc.app.ui.theme.StatusRed
import com.freefcc.app.ui.theme.TextMuted
import com.freefcc.app.ui.theme.TextPrimary
import com.freefcc.app.ui.theme.TextSecondary


private val PageHorizontalPadding = 16.dp
private val PageTopPadding = 8.dp
private val PageBottomPadding = 16.dp
private val SectionSpacing = 10.dp

/**
 * Milestone M3: Stateful entry composable for the main FCC control screen.
 * Collects [AppState] from [FccViewModel] via [collectAsStateWithLifecycle] and handles
 * system permission dialog launchers for Home Point accessibility and overlay button.
 */
@Composable
fun FccScreen(
    viewModel: FccViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Accessibility Permission Launcher for Auto FCC Home Point mode
    val accessibilitySettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (FccKeepaliveService.isDjiFlyTextAccessEnabled(context)) {
            viewModel.setAutoFccMode(AutoFccMode.HOME_POINT_TEXT, true)
        } else {
            Toast.makeText(
                context,
                "Enable FreeFCC accessibility service for Auto FCC Home Point",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val onRequestAccessibility: () -> Unit = {
        if (FccKeepaliveService.isDjiFlyTextAccessEnabled(context)) {
            viewModel.setAutoFccMode(AutoFccMode.HOME_POINT_TEXT, true)
        } else {
            Toast.makeText(
                context,
                "Enable Accessibility service, then return to FreeFCC",
                Toast.LENGTH_LONG
            ).show()
            try {
                accessibilitySettingsLauncher.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(
                    context,
                    "Accessibility settings are unavailable on this controller",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // Overlay Permission Launcher for Floating Button
    val overlaySettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(context)) {
            viewModel.setFloatingButtonEnabled(true)
        } else {
            Toast.makeText(
                context,
                "Overlay permission ('Display over other apps') required for Floating Button",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val onRequestOverlay: (Boolean) -> Unit = { enabled: Boolean ->
        if (!enabled) {
            viewModel.setFloatingButtonEnabled(false)
        } else if (Settings.canDrawOverlays(context)) {
            viewModel.setFloatingButtonEnabled(true)
        } else {
            Toast.makeText(
                context,
                "Grant overlay permission for FreeFCC",
                Toast.LENGTH_LONG
            ).show()
            try {
                overlaySettingsLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(
                    context,
                    "Overlay settings are unavailable on this device",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    FccScreenContent(
        state = state,
        onConnectClick = { viewModel.connect() },
        onProbeSerial = { viewModel.probeSerial() },
        onSetManualSerial = { serial -> viewModel.setManualSerial(serial) },
        onEnableFcc = { viewModel.enableFcc() },
        onDisableFcc = { viewModel.disableFcc() },
        onSelectFccMode = { mode -> viewModel.selectFccMode(mode) },
        onSetAutoFccMode = { mode, enabled -> viewModel.setAutoFccMode(mode, enabled) },
        onRequestAccessibility = onRequestAccessibility,
        onRequestOverlay = onRequestOverlay,
        onLaunchDjiFly = { viewModel.launchDjiFly() },
        onDownloadUpdate = { viewModel.downloadUpdate() },
        onInstallUpdate = { viewModel.installUpdate() },
        modifier = modifier
    )
}

/**
 * Convenient stateless overload accepting [AppState] directly.
 */
@Composable
fun FccScreen(
    state: AppState,
    onConnectClick: () -> Unit,
    onProbeSerial: () -> Unit,
    onSetManualSerial: (String) -> Unit,
    onEnableFcc: () -> Unit,
    onDisableFcc: () -> Unit = {},
    onSelectFccMode: (FccMode) -> Unit = {},
    onSetAutoFccMode: (AutoFccMode, Boolean) -> Unit,
    onRequestAccessibility: () -> Unit,
    onRequestOverlay: (Boolean) -> Unit,
    onLaunchDjiFly: () -> Unit,
    onDownloadUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    FccScreenContent(
        state = state,
        onConnectClick = onConnectClick,
        onProbeSerial = onProbeSerial,
        onSetManualSerial = onSetManualSerial,
        onEnableFcc = onEnableFcc,
        onDisableFcc = onDisableFcc,
        onSelectFccMode = onSelectFccMode,
        onSetAutoFccMode = onSetAutoFccMode,
        onRequestAccessibility = onRequestAccessibility,
        onRequestOverlay = onRequestOverlay,
        onLaunchDjiFly = onLaunchDjiFly,
        onDownloadUpdate = onDownloadUpdate,
        onInstallUpdate = onInstallUpdate,
        modifier = modifier
    )
}

/**
 * Pure stateless content composable for [FccScreen].
 * Decoupled from ViewModel for previews, testing, and clean architecture.
 */
@Composable
fun FccScreenContent(
    state: AppState,
    onConnectClick: () -> Unit,
    onProbeSerial: () -> Unit,
    onSetManualSerial: (String) -> Unit,
    onEnableFcc: () -> Unit,
    onSetAutoFccMode: (AutoFccMode, Boolean) -> Unit,
    onRequestAccessibility: () -> Unit,
    onRequestOverlay: (Boolean) -> Unit,
    onLaunchDjiFly: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onDisableFcc: () -> Unit = {},
    onSelectFccMode: (FccMode) -> Unit = {},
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

        // 1. App Title Header Bar
        FccAppHeader(controllerModel = state.controllerModel)

        Spacer(Modifier.height(SectionSpacing))

        // 2. Update Available Banner (if update is pending)
        if (state.updateAvailable && state.updateInfo != null && !state.isCheckingUpdate) {
            FccUpdateAlertCard(
                updateInfo = state.updateInfo,
                isDownloading = state.isDownloadingUpdate,
                downloadProgress = state.updateDownloadProgress,
                isDownloaded = state.isUpdateDownloaded,
                onDownloadUpdate = onDownloadUpdate,
                onInstallUpdate = onInstallUpdate
            )
            Spacer(Modifier.height(SectionSpacing))
        }

        // 3. Connection State Header
        ConnectionStateHeader(
            state = state,
            onConnectClick = onConnectClick
        )

        Spacer(Modifier.height(SectionSpacing))

        // 4. Primary FCC Power Control & Quick Launch Card
        FccPowerControlCard(
            state = state,
            onEnableFcc = onEnableFcc,
            onDisableFcc = onDisableFcc,
            onSelectFccMode = onSelectFccMode,
            onLaunchDjiFly = onLaunchDjiFly
        )

        Spacer(Modifier.height(SectionSpacing))

        // 5. Auto FCC Modes & Floating Button Selection Card
        AutoFccModesCard(
            selectedAutoMode = state.selectedAutoMode,
            isFloatingButtonEnabled = state.isFloatingButtonEnabled,
            isHardwareBusy = state.isHardwareBusy,
            autoModesLocked = state.cellularSession || state.is4gBusy ||
                state.wirelessOnly || state.fccPath != FccPath.LEGACY,
            lockReason = when {
                state.cellularSession || state.is4gBusy -> "Paused while 4G session is active."
                state.wirelessOnly -> "Unavailable on wireless-only links."
                state.fccPath != FccPath.LEGACY -> "Legacy TCP links only."
                else -> null
            },
            onSetAutoFccMode = onSetAutoFccMode,
            onRequestAccessibility = onRequestAccessibility,
            onRequestOverlay = onRequestOverlay
        )

        Spacer(Modifier.height(SectionSpacing))

        // 6. Collapsible Aircraft Serial Card (compact by default unless manual/probing)
        CollapsibleSerialSection(
            state = state,
            onProbeSerial = onProbeSerial,
            onSetManualSerial = onSetManualSerial
        )

        Spacer(Modifier.height(SectionSpacing))

        // 7. System Permissions Card (auto-compacts when both permissions are active)
        SystemPermissionsCard(
            onRequestAccessibility = onRequestAccessibility,
            onRequestOverlay = { onRequestOverlay(true) }
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════
// Sub-Composables
// ═══════════════════════════════════════════════════════════════════════

@Composable
private fun FccAppHeader(
    controllerModel: String,
    modifier: Modifier = Modifier
) {
    val versionAndModel = if (controllerModel.isNotEmpty()) {
        "v${FccViewModel.APP_VERSION} · $controllerModel"
    } else {
        "v${FccViewModel.APP_VERSION}"
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "FreeFCC Custom",
            color = BrandOrange,
            fontSize = 20.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.5.sp
        )
        val isPreRelease = FccViewModel.APP_VERSION.contains('-')
        Spacer(Modifier.width(8.dp))
        StatusBadge(
            text = if (isPreRelease) "🧪 BETA" else "STABLE",
            color = if (isPreRelease) Amber else StatusGreen
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = versionAndModel,
            color = TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun FccUpdateAlertCard(
    updateInfo: UpdateInfo,
    isDownloading: Boolean,
    downloadProgress: Float,
    isDownloaded: Boolean,
    onDownloadUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlowCard(
        borderColor = StatusGreen,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = StatusGreen,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Update v${updateInfo.version}",
                        color = StatusGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when {
                            isDownloaded -> "Ready to install"
                            isDownloading -> "Downloading: ${(downloadProgress * 100).toInt()}%"
                            else -> "New version available"
                        },
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            if (isDownloading) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = StatusGreen,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                GlowButton(
                    text = if (isDownloaded) "INSTALL" else "DOWNLOAD",
                    color = StatusGreen,
                    onClick = if (isDownloaded) onInstallUpdate else onDownloadUpdate,
                    size = GlowButtonSize.COMPACT,
                    filled = true,
                    modifier = Modifier.width(100.dp)
                )
            }
        }
        if (isDownloading && downloadProgress > 0f) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { downloadProgress },
                modifier = Modifier.fillMaxWidth(),
                color = StatusGreen,
                trackColor = DarkBorder
            )
        }
    }
}

@Composable
private fun FccPowerControlCard(
    state: AppState,
    onEnableFcc: () -> Unit,
    onDisableFcc: () -> Unit,
    onSelectFccMode: (FccMode) -> Unit,
    onLaunchDjiFly: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardBorder = if (state.isFccEnabled) StatusGreen.copy(alpha = 0.5f) else BrandOrange.copy(alpha = 0.35f)
    val presentation = fccUiPresentation(writeEvidence = state.isFccEnabled)
    val isCeAction = state.message.startsWith("CE restore", ignoreCase = true) ||
        (state.appliedVia.startsWith("CE", ignoreCase = true) && !state.message.startsWith("FCC", ignoreCase = true))
    val badgeTitle = when {
        state.cellularSession -> "FCC PAUSED (4G ACTIVE)"
        state.isFccEnabled && state.fccOutcome == "verified" -> "FCC REGION VERIFIED"
        isCeAction && state.fccOutcome == "verified" -> "CE REGION VERIFIED"
        state.isFccEnabled && state.fccOutcome == "sent" -> "FCC ENABLED"
        isCeAction && state.fccOutcome == "sent" -> "CE RESTORE SENT"
        state.fccOutcome == "mismatch" -> if (isCeAction) "CE NOT CONFIRMED" else "FCC NOT CONFIRMED"
        state.fccOutcome == "failed" -> if (isCeAction) "CE RESTORE FAILED" else "FCC APPLY FAILED"
        else -> presentation.badgeTitle
    }
    val badgeDetail = when {
        state.cellularSession -> "FCC is paused while the WA341 4G session holds the radio."
        state.isFccEnabled && state.fccOutcome == "verified" -> state.fccDetail.ifEmpty { "Region readback matches the requested FCC descriptor" }
        isCeAction && state.fccOutcome == "verified" -> state.fccDetail.ifEmpty { "Region readback confirms factory CE restore" }
        state.isFccEnabled && state.fccOutcome == "sent" -> FCC_FRAMES_SENT_UNVERIFIED
        isCeAction && state.fccOutcome == "sent" -> state.fccDetail.ifEmpty { "Factory CE restore frames written." }
        state.fccOutcome == "mismatch" -> state.fccDetail.ifEmpty { "Frames written, but the readback still shows another region" }
        state.fccOutcome == "failed" -> state.fccDetail.ifEmpty { "No frame could be written" }
        else -> presentation.detail
    }

    GlowCard(
        borderColor = cardBorder,
        modifier = modifier
    ) {
        Text(
            text = "RF TRANSMISSION & QUICK LAUNCH",
            color = TextMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )
        Spacer(Modifier.height(8.dp))

        // Side-by-side Gauge + Status Badge to keep primary actions visible on 5.5" screens
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FccPowerRingGauge(
                isFccEnabled = state.isFccEnabled,
                fccOutcome = state.fccOutcome,
                regionReadback = state.regionReadback
            )
            ModeBadge(
                isFccEnabled = state.isFccEnabled,
                badgeTitle = badgeTitle,
                detail = badgeDetail,
                modifier = Modifier.weight(1f)
            )
        }

        if (state.isConnected && !state.isBusy && !state.cellularSession) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(DarkBackgroundMid)
                    .padding(3.dp)
            ) {
                for (mode in FccMode.entries) {
                    val selected = state.fccMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) DarkSurfaceElevated else androidx.compose.ui.graphics.Color.Transparent)
                            .selectable(
                                selected = selected,
                                enabled = !state.isHardwareBusy,
                                role = Role.RadioButton
                            ) { onSelectFccMode(mode) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            color = if (selected) BrandCyan else TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = when (state.fccMode) {
                    FccMode.AUTO -> "Auto uses detected firmware routes or the original TCP sequence."
                    FccMode.NEW_FW -> "New FW uses 21 frames per round, even without a route reply. No CE reset or hold."
                    FccMode.COMPACT -> "Compact uses 5 frames per round without a background hold."
                },
                color = TextMuted,
                fontSize = 10.5.sp,
                lineHeight = 14.sp
            )
        }

        if (!state.isBusy && state.appliedVia.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Path: ${state.appliedVia}",
                color = TextSecondary,
                fontSize = 11.sp
            )
            if (state.lastAckSummary.isNotEmpty()) {
                Text(
                    text = state.lastAckSummary,
                    color = TextMuted,
                    fontSize = 10.5.sp
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Progress display or status message
        if (state.isBusy) {
            ProgressDisplay(progress = state.busyProgress, label = state.message.ifEmpty { "Sending FCC frames in progress..." })
        } else if (state.cellularSession) {
            Surface(
                color = Amber.copy(alpha = 0.15f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "4G session active — FCC is paused. Stop the 4G session on the 4G tab before applying FCC.",
                    color = Amber,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        } else if (state.message.isNotEmpty()) {
            Surface(
                color = DarkBorder.copy(alpha = 0.3f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = state.message,
                    color = TextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        } else {
            Text(
                text = "Press the button to send FCC unlock commands to the remote controller.",
                color = TextMuted,
                fontSize = 11.sp
            )
        }

        Spacer(Modifier.height(12.dp))

        // Prominent FCC Enable Action Button
        GlowButton(
            text = if (state.isFccEnabled) "RESEND FCC REQUEST" else "ENABLE FCC MODE",
            color = BrandOrange,
            filled = true,
            size = GlowButtonSize.LARGE,
            isLoading = state.isBusy,
            enabled = state.isConnected && !state.isHardwareBusy && !state.isBusy && !state.cellularSession && !state.is4gBusy,
            icon = Icons.Default.Bolt,
            onClick = onEnableFcc,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(8.dp))

        if (state.fccPath == FccPath.ROUTED || state.wirelessOnly) {
            GlowButton(
                text = "OPEN DJI FLY",
                color = StatusGreen,
                filled = true,
                size = GlowButtonSize.DEFAULT,
                icon = Icons.AutoMirrored.Filled.Launch,
                onClick = onLaunchDjiFly,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "New firmware / wireless route: no CE reset. Power down after testing and check the region on restart.",
                color = Amber,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlowButton(
                    text = "RESTORE CE",
                    color = BrandCyan,
                    filled = false,
                    size = GlowButtonSize.DEFAULT,
                    enabled = state.isConnected && !state.isHardwareBusy && !state.isBusy && !state.cellularSession,
                    onClick = onDisableFcc,
                    modifier = Modifier.weight(1f)
                )
                GlowButton(
                    text = "OPEN DJI FLY",
                    color = StatusGreen,
                    filled = true,
                    size = GlowButtonSize.DEFAULT,
                    icon = Icons.AutoMirrored.Filled.Launch,
                    onClick = onLaunchDjiFly,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AutoFccModesCard(
    selectedAutoMode: AutoFccMode?,
    isFloatingButtonEnabled: Boolean,
    isHardwareBusy: Boolean,
    autoModesLocked: Boolean,
    lockReason: String?,
    onSetAutoFccMode: (AutoFccMode, Boolean) -> Unit,
    onRequestAccessibility: () -> Unit,
    onRequestOverlay: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    GlowCard(
        borderColor = BrandCyan.copy(alpha = 0.35f),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Default.Shield,
                contentDescription = null,
                tint = BrandCyan,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "AUTOMATIC MODES & OVERLAY",
                color = TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            )
        }

        if (lockReason != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = lockReason,
                color = Amber,
                fontSize = 11.sp
            )
        }

        Spacer(Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Auto FCC Home Point
            AutoModeToggle(
                text = "Auto FCC - Home Point (DJI Fly Text)",
                checked = selectedAutoMode == AutoFccMode.HOME_POINT_TEXT,
                enabled = !isHardwareBusy && (!autoModesLocked || selectedAutoMode == AutoFccMode.HOME_POINT_TEXT),
                onCheckedChange = { checked ->
                    if (checked) {
                        onRequestAccessibility()
                    } else {
                        onSetAutoFccMode(AutoFccMode.HOME_POINT_TEXT, false)
                    }
                }
            )

            // Auto FCC 10s periodic
            AutoModeToggle(
                text = "Auto FCC - Periodic every 10 seconds",
                checked = selectedAutoMode == AutoFccMode.PERIODIC_10S,
                enabled = !isHardwareBusy && (!autoModesLocked || selectedAutoMode == AutoFccMode.PERIODIC_10S),
                onCheckedChange = { checked ->
                    onSetAutoFccMode(AutoFccMode.PERIODIC_10S, checked)
                }
            )

            // Floating Overlay Button
            AutoModeToggle(
                text = "On-screen Floating Button (Overlay)",
                checked = isFloatingButtonEnabled,
                onCheckedChange = { checked ->
                    onRequestOverlay(checked)
                }
            )
        }
    }
}

@Composable
private fun CollapsibleSerialSection(
    state: AppState,
    onProbeSerial: () -> Unit,
    onSetManualSerial: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val shouldExpand = expanded || state.manualSerial.isNotEmpty() || state.isProbingSerial
    val activeSerial = state.manualSerial.ifEmpty { state.aircraftSerial }

    if (!shouldExpand) {
        GlowCard(
            borderColor = DarkBorder,
            modifier = modifier.clickable { expanded = true }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Aircraft S/N: ${activeSerial.ifEmpty { "Auto-detect on connect" }}",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                StatusBadge(text = "SERIAL ▾", color = BrandCyan)
            }
        }
    } else {
        Column(modifier = modifier.fillMaxWidth()) {
            DroneSerialCard(
                state = state,
                onProbeSerial = onProbeSerial,
                onSetManualSerial = onSetManualSerial
            )
            if (expanded && state.manualSerial.isEmpty() && !state.isProbingSerial) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    StatusBadge(
                        text = "HIDE SERIAL ▴",
                        color = TextMuted,
                        modifier = Modifier.clickable { expanded = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun SystemPermissionsCard(
    onRequestAccessibility: () -> Unit,
    onRequestOverlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isAccessEnabled by remember { mutableStateOf(FccKeepaliveService.isDjiFlyTextAccessEnabled(context)) }
    var isOverlayEnabled by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var manualExpand by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isAccessEnabled = FccKeepaliveService.isDjiFlyTextAccessEnabled(context)
                isOverlayEnabled = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val allGranted = isAccessEnabled && isOverlayEnabled
    if (allGranted && !manualExpand) {
        GlowCard(
            borderColor = StatusGreen.copy(alpha = 0.35f),
            modifier = modifier.clickable { manualExpand = true }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Permissions: Accessibility ✓ · Overlay ✓",
                    color = StatusGreen,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                StatusBadge(text = "OK", color = StatusGreen)
            }
        }
        return
    }

    GlowCard(
        borderColor = if (allGranted) DarkBorder else Amber.copy(alpha = 0.45f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SYSTEM STATUS & PERMISSIONS",
                color = TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            if (allGranted) {
                StatusBadge(
                    text = "COMPACT ▴",
                    color = TextMuted,
                    modifier = Modifier.clickable { manualExpand = false }
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        // Accessibility Permission Item
        PermissionStatusRow(
            title = "Accessibility (Home Point Text)",
            isGranted = isAccessEnabled,
            onGrantClick = onRequestAccessibility
        )

        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = DarkBorder.copy(alpha = 0.4f), thickness = 0.5.dp)
        Spacer(Modifier.height(6.dp))

        // Overlay Permission Item
        PermissionStatusRow(
            title = "Overlay Permission (Floating Button)",
            isGranted = isOverlayEnabled,
            onGrantClick = onRequestOverlay
        )
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    isGranted: Boolean,
    onGrantClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            PulsingStatusDot(
                color = if (isGranted) StatusGreen else StatusRed,
                isPulsing = !isGranted,
                sizeDp = 8
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Surface(
            color = if (isGranted) StatusGreen.copy(alpha = 0.15f) else BrandCyan.copy(alpha = 0.15f),
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, if (isGranted) StatusGreen.copy(alpha = 0.5f) else BrandCyan.copy(alpha = 0.5f)),
            modifier = Modifier.clickable(enabled = !isGranted, onClick = onGrantClick)
        ) {
            Text(
                text = if (isGranted) "ACTIVE 🟢" else "ENABLE ↗",
                color = if (isGranted) StatusGreen else BrandCyan,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════
// Compose Previews
// ═══════════════════════════════════════════════════════════════════════

@Composable
fun FccScreenPreviewConnectedFccOn() {
    FreeFccTheme {
        FccScreenContent(
            state = AppState(
                isConnected = true,
                controllerModel = "RM510",
                aircraftModelName = "DJI Air 3",
                aircraftModelCode = "WM161",
                aircraftSerial = "1581F4X123456789",
                isFccEnabled = true,
                message = "FCC frames sent - $FCC_FRAMES_SENT_UNVERIFIED"
            ),
            onConnectClick = {},
            onProbeSerial = {},
            onSetManualSerial = {},
            onEnableFcc = {},
            onSetAutoFccMode = { _, _ -> },
            onRequestAccessibility = {},
            onRequestOverlay = {},
            onLaunchDjiFly = {},
            onDownloadUpdate = {},
            onInstallUpdate = {}
        )
    }
}

@Composable
fun FccScreenPreviewDisconnected() {
    FreeFccTheme {
        FccScreenContent(
            state = AppState(
                isConnected = false,
                controllerModel = "RM510",
                aircraftSerial = "",
                isFccEnabled = false,
                message = "Controller not found. Ensure drone is powered on and connected."
            ),
            onConnectClick = {},
            onProbeSerial = {},
            onSetManualSerial = {},
            onEnableFcc = {},
            onSetAutoFccMode = { _, _ -> },
            onRequestAccessibility = {},
            onRequestOverlay = {},
            onLaunchDjiFly = {},
            onDownloadUpdate = {},
            onInstallUpdate = {}
        )
    }
}

@Composable
fun FccScreenPreviewBusyApplying() {
    FreeFccTheme {
        FccScreenContent(
            state = AppState(
                isConnected = true,
                controllerModel = "RM510",
                aircraftModelName = "DJI Mavic 3 Pro",
                aircraftModelCode = "WM260",
                aircraftSerial = "1581F4X11223344",
                isFccEnabled = false,
                isBusy = true,
                isHardwareBusy = true,
                busyProgress = 0.65f,
                message = "Sending DUML FCC frames in progress (65%)..."
            ),
            onConnectClick = {},
            onProbeSerial = {},
            onSetManualSerial = {},
            onEnableFcc = {},
            onSetAutoFccMode = { _, _ -> },
            onRequestAccessibility = {},
            onRequestOverlay = {},
            onLaunchDjiFly = {},
            onDownloadUpdate = {},
            onInstallUpdate = {}
        )
    }
}

@Composable
fun FccScreenPreviewDisabledCE() {
    FreeFccTheme {
        FccScreenContent(
            state = AppState(
                isConnected = true,
                controllerModel = "RM510",
                aircraftModelName = "DJI Mini 4 Pro",
                aircraftModelCode = "WM162",
                aircraftSerial = "1581F4X987654321",
                isFccEnabled = false,
                message = "Factory CE state"
            ),
            onConnectClick = {},
            onProbeSerial = {},
            onSetManualSerial = {},
            onEnableFcc = {},
            onSetAutoFccMode = { _, _ -> },
            onRequestAccessibility = {},
            onRequestOverlay = {},
            onLaunchDjiFly = {},
            onDownloadUpdate = {},
            onInstallUpdate = {}
        )
    }
}

@Composable
fun FccScreenPreviewAutoFccActive() {
    FreeFccTheme {
        FccScreenContent(
            state = AppState(
                isConnected = true,
                controllerModel = "RM510",
                aircraftModelName = "DJI Avata 2",
                aircraftModelCode = "WM169",
                aircraftSerial = "1581F4X55667788",
                isFccEnabled = true,
                selectedAutoMode = AutoFccMode.PERIODIC_10S,
                isFloatingButtonEnabled = true,
                message = "Auto-FCC running - profile every 10s, radio hold every 2s"
            ),
            onConnectClick = {},
            onProbeSerial = {},
            onSetManualSerial = {},
            onEnableFcc = {},
            onSetAutoFccMode = { _, _ -> },
            onRequestAccessibility = {},
            onRequestOverlay = {},
            onLaunchDjiFly = {},
            onDownloadUpdate = {},
            onInstallUpdate = {}
        )
    }
}
