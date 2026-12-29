package com.freefcc.app.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.freefcc.app.AppState
import com.freefcc.app.CellularSession
import com.freefcc.app.FccViewModel
import kotlinx.coroutines.delay
import com.freefcc.app.ui.components.ConnectionStateHeader
import com.freefcc.app.ui.components.DroneSerialCard
import com.freefcc.app.ui.components.GlowButton
import com.freefcc.app.ui.components.GlowButtonSize
import com.freefcc.app.ui.components.GlowCard
import com.freefcc.app.ui.components.ProgressDisplay
import com.freefcc.app.ui.components.StatusBadge
import com.freefcc.app.ui.theme.Amber
import com.freefcc.app.ui.theme.BrandCyan
import com.freefcc.app.ui.theme.BrandOrange
import com.freefcc.app.ui.theme.DarkBorder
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
 * Stateful entry point for the 4G Modem & Cellular configuration screen.
 * Collects [AppState] from [FccViewModel] via [collectAsStateWithLifecycle].
 */
@Composable
fun ModemScreen(
    viewModel: FccViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    ModemScreenContent(
        state = state,
        onConnectClick = { viewModel.connect() },
        onProbeSerial = { viewModel.probeSerial() },
        onSetManualSerial = { serial -> viewModel.setManualSerial(serial) },
        onProbe4gEndpoint = { viewModel.probe4gEndpoint() },
        onCheck4gLink = { viewModel.check4gLink() },
        onCheck4gLinkMonitor = { viewModel.check4gLink(monitor = true) },
        onSend4gActivationFrames = { viewModel.send4gActivationFrames() },
        onChange4g = { serial, enable -> viewModel.change4g(serial, enable) },
        onLaunchDjiFly = { viewModel.launchDjiFly() },
        modifier = modifier
    )
}

/**
 * Convenient stateless overload accepting [AppState] directly for previews and testing.
 */
@Composable
fun ModemScreen(
    state: AppState,
    onConnectClick: () -> Unit,
    onProbeSerial: () -> Unit,
    onSetManualSerial: (String) -> Unit,
    onProbe4gEndpoint: () -> Unit,
    onCheck4gLink: () -> Unit = {},
    onCheck4gLinkMonitor: () -> Unit = {},
    onSend4gActivationFrames: () -> Unit,
    onChange4g: (String, Boolean) -> Unit = { _, _ -> },
    onLaunchDjiFly: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    ModemScreenContent(
        state = state,
        onConnectClick = onConnectClick,
        onProbeSerial = onProbeSerial,
        onSetManualSerial = onSetManualSerial,
        onProbe4gEndpoint = onProbe4gEndpoint,
        onCheck4gLink = onCheck4gLink,
        onCheck4gLinkMonitor = onCheck4gLinkMonitor,
        onSend4gActivationFrames = onSend4gActivationFrames,
        onChange4g = onChange4g,
        onLaunchDjiFly = onLaunchDjiFly,
        modifier = modifier
    )
}

/**
 * Pure stateless presentation composable for [ModemScreen].
 * Decoupled from ViewModel for previews, testing, and clean architecture.
 */
@Composable
fun ModemScreenContent(
    state: AppState,
    onConnectClick: () -> Unit,
    onProbeSerial: () -> Unit,
    onSetManualSerial: (String) -> Unit,
    onProbe4gEndpoint: () -> Unit,
    onSend4gActivationFrames: () -> Unit,
    onCheck4gLink: () -> Unit = {},
    onCheck4gLinkMonitor: () -> Unit = {},
    onChange4g: (String, Boolean) -> Unit = { _, _ -> },
    onLaunchDjiFly: () -> Unit = {},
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
        ModemHeaderBar(controllerModel = state.controllerModel)

        Spacer(Modifier.height(SectionSpacing))

        // 2. Connection State Header Component
        ConnectionStateHeader(
            state = state,
            onConnectClick = onConnectClick
        )

        Spacer(Modifier.height(SectionSpacing))

        // 3. Read-only 4G link-mode check (WlmProbe) — primary daily check
        FourGLinkModeCard(
            state = state,
            onCheck4gLink = onCheck4gLink,
            onCheck4gLinkMonitor = onCheck4gLinkMonitor,
            onLaunchDjiFly = onLaunchDjiFly
        )

        Spacer(Modifier.height(SectionSpacing))

        // 4. Experimental WA341 4G Session (On / Off + CE Restore)
        FourGExperimentalWa341Card(
            state = state,
            onChange4g = onChange4g
        )

        Spacer(Modifier.height(SectionSpacing))

        // 5. 4G Activation (0x51:0x1A Hybrid Mode)
        FourGActivationCard(
            state = state,
            onSend4gActivationFrames = onSend4gActivationFrames
        )

        if (state.fourGMessage.isNotEmpty() || state.is4gBusy) {
            Spacer(Modifier.height(SectionSpacing))
            FourGMessageDisplayCard(
                fourGMessage = state.fourGMessage
            )
        }

        Spacer(Modifier.height(SectionSpacing))

        // 6. Collapsible Aircraft Serial Card (auto-expands if invalid/manual/probing)
        val activeSerial = state.manualSerial.ifEmpty { state.aircraftSerial }.trim()
        var serialExpanded by remember { mutableStateOf(false) }
        val showFullSerial = serialExpanded ||
            state.manualSerial.isNotEmpty() ||
            state.isProbingSerial ||
            !CellularSession.validSerial(activeSerial)
        if (!showFullSerial) {
            GlowCard(
                borderColor = DarkBorder,
                onClick = { serialExpanded = true }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Aircraft S/N: $activeSerial",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    StatusBadge(text = "SERIAL ▾", color = BrandCyan)
                }
            }
        } else {
            DroneSerialCard(
                state = state,
                onProbeSerial = onProbeSerial,
                onSetManualSerial = onSetManualSerial
            )
        }

        Spacer(Modifier.height(SectionSpacing))

        // 7. Collapsible Advanced 4G Socket Endpoint Probe
        var probeExpanded by remember { mutableStateOf(false) }
        if (!probeExpanded) {
            GlowCard(
                borderColor = DarkBorder,
                onClick = { probeExpanded = true }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Advanced: 4G Socket Probe (/duss/mb/0x205)",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    StatusBadge(text = "PROBE ▾", color = BrandCyan)
                }
            }
        } else {
            FourGEndpointProbeCard(
                state = state,
                onProbe4gEndpoint = onProbe4gEndpoint
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════
// Sub-Composables
// ═══════════════════════════════════════════════════════════════════════

@Composable
private fun ModemHeaderBar(
    controllerModel: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.SettingsInputAntenna,
            contentDescription = null,
            tint = BrandOrange,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "4G MODEM & CELLULAR",
            color = BrandOrange,
            fontSize = 18.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.5.sp
        )
        Spacer(Modifier.width(8.dp))
        StatusBadge(text = "🧪 HYBRID 4G", color = Amber)
        Spacer(Modifier.weight(1f))
        if (controllerModel.isNotEmpty()) {
            Text(
                text = controllerModel,
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun FourGEndpointProbeCard(
    state: AppState,
    onProbe4gEndpoint: () -> Unit,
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
                imageVector = Icons.Default.SettingsInputAntenna,
                contentDescription = null,
                tint = BrandCyan,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "4G DUSS ENDPOINT PROBE",
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            )
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = "Verify local socket /duss/mb/0x205 reachability before sending activation frames.",
            color = TextSecondary,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )

        Spacer(Modifier.height(10.dp))

        GlowButton(
            text = "PROBE 4G ENDPOINT",
            color = BrandCyan,
            filled = false,
            size = GlowButtonSize.DEFAULT,
            icon = Icons.Default.Search,
            isLoading = state.is4gBusy,
            enabled = !state.isHardwareBusy && !state.is4gBusy,
            onClick = onProbe4gEndpoint,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun FourGLinkModeCard(
    state: AppState,
    onCheck4gLink: () -> Unit,
    onCheck4gLinkMonitor: () -> Unit,
    onLaunchDjiFly: () -> Unit,
    modifier: Modifier = Modifier
) {
    var monitoring by remember { mutableStateOf(false) }
    var setupExpanded by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(monitoring, state.isConnected, lifecycle) {
        if (monitoring && state.isConnected) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                onCheck4gLinkMonitor()
                delay(10_000)
            }
        }
    }

    val linkColor = when {
        state.fourGLinkMode.contains("HYBRID", ignoreCase = true) -> StatusGreen
        state.fourGLinkMode.contains("SDR", ignoreCase = true) -> Amber
        else -> TextMuted
    }

    GlowCard(
        borderColor = BrandCyan.copy(alpha = 0.3f),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.SettingsInputAntenna,
                    contentDescription = null,
                    tint = BrandCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "4G LINK MODE (READ-ONLY)",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
            StatusBadge(
                text = state.fourGLinkMode.ifEmpty { "NOT CHECKED" },
                color = linkColor
            )
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = "Use only on the ground with motors off. Reads the radio's wireless-link mode (SDR / transitional / HYBRID) without writing anything.",
            color = TextSecondary,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )

        Spacer(Modifier.height(10.dp))

        GlowButton(
            text = "CHECK 4G LINK MODE",
            color = BrandCyan,
            filled = false,
            size = GlowButtonSize.DEFAULT,
            icon = Icons.Default.Search,
            isLoading = state.is4gBusy,
            enabled = !state.isHardwareBusy && !state.is4gBusy,
            onClick = onCheck4gLink,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Monitor while open (every 10s)",
                color = if (state.isConnected) TextPrimary else TextMuted,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = monitoring && state.isConnected,
                enabled = state.isConnected,
                onCheckedChange = { monitoring = it }
            )
        }

        TextButton(onClick = { setupExpanded = !setupExpanded }) {
            Text(if (setupExpanded) "Hide SIM and APN setup" else "SIM and APN setup", color = BrandCyan)
        }
        if (setupExpanded) {
            Text(
                text = "Fit a supported dongle and active data SIM. In the flight app, open Enhanced Transmission and check the dongle status. If APN settings are available, use the APN and credentials from your carrier. Recheck the link here. Never post SIM or APN credentials.",
                color = TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
            Spacer(Modifier.height(8.dp))
            GlowButton(
                text = "OPEN FLIGHT APP",
                color = BrandCyan,
                filled = false,
                size = GlowButtonSize.COMPACT,
                onClick = onLaunchDjiFly,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun FourGExperimentalWa341Card(
    state: AppState,
    onChange4g: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeSerial = state.manualSerial.ifEmpty { state.aircraftSerial }.trim().uppercase()
    var confirm by remember(activeSerial) { mutableStateOf<Boolean?>(null) }
    val valid = CellularSession.validSerial(activeSerial)
    val conflict = (!state.cellularSession && state.selectedAutoMode != null) || state.isKeepaliveRunning
    val enabled = state.isConnected && valid && !conflict && !state.isHardwareBusy && !state.is4gBusy

    GlowCard(
        borderColor = Amber.copy(alpha = 0.4f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "EXPERIMENTAL · WA341 4G SESSION",
                color = Amber,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            )
            StatusBadge(
                text = if (state.cellularSession) "4G SESSION ACTIVE" else "IDLE",
                color = if (state.cellularSession) StatusGreen else TextMuted
            )
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = when {
                !state.isConnected -> "Connect to the controller first."
                conflict -> "Turn off Auto-FCC modes before changing 4G."
                !valid -> "Enter or probe the full 20-character aircraft serial above. A model code is not enough."
                state.cellularSession -> "FCC paused for this 4G session. Use the same aircraft to stop it and restore CE."
                else -> "Activation sets CN region and link control (dbg.wlm_link_ctrl). Stopping clears link control and restores CE."
            },
            color = TextSecondary,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )

        Spacer(Modifier.height(10.dp))

        GlowButton(
            text = when {
                state.is4gBusy -> "WORKING…"
                state.cellularSession -> "RETRY 4G ON"
                else -> "TURN 4G ON (WA341)"
            },
            color = Amber,
            filled = false,
            size = GlowButtonSize.DEFAULT,
            enabled = enabled,
            onClick = { confirm = true },
            modifier = Modifier.fillMaxWidth()
        )

        if (state.cellularSession) {
            Spacer(Modifier.height(8.dp))
            GlowButton(
                text = "TURN 4G OFF & RESTORE CE",
                color = StatusRed,
                filled = false,
                size = GlowButtonSize.DEFAULT,
                enabled = enabled,
                onClick = { confirm = false },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    confirm?.let { turnOn ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (turnOn) "Test 4G on WA341?" else "Stop 4G on WA341?") },
            text = {
                Text(
                    "Confirm this is a WA341 with an active dongle, serial ending ${activeSerial.takeLast(4)}, on the ground with motors off. " +
                        (if (turnOn) "This changes the radio region to CN and can interrupt the link. Use only where permitted."
                        else "This clears link control, restores the CE region and can interrupt the link.") +
                        " Check the radio before flight."
                )
            },
            confirmButton = {
                TextButton(enabled = enabled, onClick = {
                    confirm = null
                    onChange4g(activeSerial, turnOn)
                }) { Text(if (turnOn) "Confirm 4G on" else "Confirm 4G off") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FourGActivationCard(
    state: AppState,
    onSend4gActivationFrames: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardBorder = if (state.is4gBusy) Amber.copy(alpha = 0.6f) else BrandOrange.copy(alpha = 0.35f)

    GlowCard(
        borderColor = cardBorder,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Bolt,
                    contentDescription = null,
                    tint = Amber,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "4G ACTIVATION (HYBRID MODE)",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
            StatusBadge(text = "SERVICE 0x51:0x1A", color = Amber)
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = "Send targeted S/N frames to activate 4G LTE mod. Ensure cellular dongle is paired and active.",
            color = TextSecondary,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )

        Spacer(Modifier.height(12.dp))

        if (state.is4gBusy) {
            ProgressDisplay(
                progress = state.busyProgress,
                label = "Sending 4G frames in progress...",
                startColor = Amber,
                endColor = BrandCyan
            )
        } else {
            GlowButton(
                text = "SEND 4G ACTIVATION FRAMES",
                color = Amber,
                filled = true,
                size = GlowButtonSize.LARGE,
                icon = Icons.Default.Bolt,
                enabled = state.isConnected && !state.isHardwareBusy && !state.is4gBusy &&
                    !state.cellularSession && state.selectedAutoMode == null && !state.isKeepaliveRunning,
                onClick = onSend4gActivationFrames,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun FourGMessageDisplayCard(
    fourGMessage: String,
    modifier: Modifier = Modifier
) {
    val (statusLabel, statusColor) = when {
        fourGMessage.contains("0,0,0") || fourGMessage.contains("ACCEPTED") -> "ACCEPTED" to StatusGreen
        fourGMessage.contains("3,3,3") || fourGMessage.contains("REFUSED") -> "UNAVAILABLE" to StatusRed
        fourGMessage.contains("9,9,9") || fourGMessage.contains("invalid") -> "INVALID" to StatusRed
        fourGMessage.contains("unknown") || fourGMessage.contains("timeout") -> "UNKNOWN" to TextMuted
        fourGMessage.contains("No full aircraft serial") -> "MISSING REQUIREMENT" to StatusRed
        fourGMessage.contains("not reachable") -> "UNREACHABLE" to Amber
        fourGMessage.isNotEmpty() -> "RESPONSE RECEIVED" to BrandCyan
        else -> "READY" to TextMuted
    }

    GlowCard(
        borderColor = DarkBorder,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "4G STATUS & MESSAGES",
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
            StatusBadge(text = statusLabel, color = statusColor)
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = DarkBorder.copy(alpha = 0.5f), thickness = 1.dp)
        Spacer(Modifier.height(8.dp))

        val displayText = fourGMessage.ifEmpty {
            "Targeted experimental 4G request (HYBRID mode). Endpoint reachability and successful write do not guarantee active 4G modem link if the cellular dongle is not armed."
        }

        Surface(
            color = Color(0xFF0F141C),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
            ) {
                Text(
                    text = displayText,
                    color = if (fourGMessage.isNotEmpty()) TextPrimary else TextSecondary,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════
// Compose Previews
// ═══════════════════════════════════════════════════════════════════════

@Composable
fun ModemScreenPreviewConnected() {
    FreeFccTheme {
        ModemScreenContent(
            state = AppState(
                isConnected = true,
                controllerModel = "RM510",
                aircraftModelName = "DJI Air 3",
                aircraftModelCode = "WM161",
                aircraftSerial = "1581F4X123456789",
                is4gBusy = false,
                fourGMessage = "4G switch request ACCEPTED by the controller (resp 0,0,0) — the link switch is running; check 4G status on the aircraft."
            ),
            onConnectClick = {},
            onProbeSerial = {},
            onSetManualSerial = {},
            onProbe4gEndpoint = {},
            onSend4gActivationFrames = {}
        )
    }
}

@Composable
fun ModemScreenPreviewDisconnected() {
    FreeFccTheme {
        ModemScreenContent(
            state = AppState(
                isConnected = false,
                controllerModel = "RM510",
                aircraftSerial = "",
                is4gBusy = false,
                fourGMessage = ""
            ),
            onConnectClick = {},
            onProbeSerial = {},
            onSetManualSerial = {},
            onProbe4gEndpoint = {},
            onSend4gActivationFrames = {}
        )
    }
}
