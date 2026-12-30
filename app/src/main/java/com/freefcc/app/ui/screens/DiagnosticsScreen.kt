package com.freefcc.app.ui.screens

import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freefcc.app.AppState
import com.freefcc.app.FccViewModel
import com.freefcc.app.GpsState
import com.freefcc.app.LedState
import com.freefcc.app.ui.components.GlowCard
import com.freefcc.app.ui.components.StatusBadge
import com.freefcc.app.ui.theme.Amber
import com.freefcc.app.ui.theme.BrandCyan
import com.freefcc.app.ui.theme.BrandOrange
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
fun DiagnosticsScreen(
    viewModel: FccViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    DiagnosticsScreenContent(
        state = state,
        onSetLanLoggingEnabled = { enabled -> viewModel.setLanLoggingEnabled(enabled) },
        onRefreshAircraftIdentity = { viewModel.refreshAircraftIdentity() },
        onSetGps = { enabled -> viewModel.setGps(enabled) },
        onRefreshGpsState = { viewModel.refreshGpsState() },
        onSetLed = { on -> viewModel.setLed(on) },
        onRefreshLedState = { viewModel.refreshLedState() },
        onRunFccDiagnostic = { viewModel.runFccDiagnostic() },
        onQueryDeviceInfo = { viewModel.queryDeviceInfo() },
        modifier = modifier
    )
}

@Composable
fun DiagnosticsScreenContent(
    state: AppState,
    onSetLanLoggingEnabled: (Boolean) -> Unit,
    onRefreshAircraftIdentity: () -> Unit,
    onSetGps: (Boolean) -> Unit,
    onRefreshGpsState: () -> Unit,
    onSetLed: (Boolean) -> Unit,
    onRefreshLedState: () -> Unit,
    onRunFccDiagnostic: () -> Unit = {},
    onQueryDeviceInfo: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var isLogsCleared by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PageHorizontalPadding)
            .padding(bottom = PageBottomPadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(PageTopPadding))

        // 1. Diagnostics Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Info, null, tint = BrandCyan, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "DIAGNOSTICS & LOGS",
                color = BrandCyan,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.5.sp
            )
            Spacer(Modifier.weight(1f))
            StatusBadge(text = "v${FccViewModel.APP_VERSION}", color = StatusGreen)
        }

        Spacer(Modifier.height(SectionSpacing))

        // 2. FCC Diagnostic Panel (primary field troubleshooting action)
        GlowCard(borderColor = BrandOrange.copy(alpha = 0.35f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Default.Refresh,
                    null,
                    tint = BrandOrange,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "FCC Diagnostic",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (state.isRunningDiagnostic) {
                    CircularProgressIndicator(color = BrandOrange, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                "Sends one round of the FCC profile with a 400 ms ACK window and records each frame's result, region readback and controller/aircraft firmware versions. It does not update the app's FCC switch, but the frames can change the radio's region.",
                color = TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )

            if (state.appliedVia.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                InfoRow("FCC Path", state.appliedVia, valueColor = BrandCyan)
            }
            if (state.aircraftFirmware.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                InfoRow("Aircraft Firmware", state.aircraftFirmware, valueColor = BrandCyan)
            }
            if (state.lastAckSummary.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                InfoRow("Last ACK Summary", state.lastAckSummary)
            }
            if (state.fccOutcome.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                InfoRow(
                    "Last Apply Verdict",
                    buildString {
                        append(state.fccOutcome.uppercase())
                        if (state.fccDetail.isNotEmpty()) append(" - ${state.fccDetail}")
                        if (state.regionReadback.isNotEmpty()) append(" (readback ${state.regionReadback})")
                    }
                )
            }

            if (state.isKeepaliveRunning && !state.isRunningDiagnostic) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Tip: stop Auto-FCC first so it does not interleave with the diagnostic.",
                    color = Amber,
                    fontSize = 11.sp
                )
            }

            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onRunFccDiagnostic,
                enabled = state.isConnected && !state.isRunningDiagnostic && !state.isHardwareBusy && !state.cellularSession,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandOrange)
            ) {
                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (state.isRunningDiagnostic) "RUNNING FCC DIAGNOSTIC..." else "RUN FCC DIAGNOSTIC",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (state.diagnosticReport.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Diagnostic Report (copy for a bug report)",
                        color = BrandCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { clipboardManager.setText(AnnotatedString(state.diagnosticReport)) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, "Copy diagnostic report", tint = BrandCyan, modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, state.diagnosticReport)
                            }
                            try {
                                context.startActivity(Intent.createChooser(sendIntent, "Share FCC diagnostic"))
                            } catch (_: Exception) {
                                Toast.makeText(context, "No app available to share diagnostics", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Share, "Share diagnostic report", tint = BrandCyan, modifier = Modifier.size(16.dp))
                    }
                }
                Surface(
                    color = Color(0xFF0F141C),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        state.diagnosticReport,
                        color = TextSecondary,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        softWrap = false,
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(SectionSpacing))

        // 3. Process Logs Viewer & Clear Log Actions Card
        GlowCard(borderColor = DarkBorder) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Process Logs", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    StatusBadge(
                        text = if (isLogsCleared) "0 entries" else "${state.logMessages.size} entries",
                        color = TextMuted
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Copy Logs Button
                    IconButton(
                        onClick = {
                            val header = "FreeFCC ${FccViewModel.APP_VERSION} · ${state.controllerModel.ifEmpty { "unknown" }} · Android ${Build.VERSION.RELEASE}\n"
                            val logText = header + state.logMessages.asReversed().joinToString("\n")
                            clipboardManager.setText(AnnotatedString(logText))
                        },
                        enabled = state.logMessages.isNotEmpty() && !isLogsCleared,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, "Copy Logs", tint = BrandCyan, modifier = Modifier.size(18.dp))
                    }

                    // Clear Logs Button
                    IconButton(
                        onClick = { isLogsCleared = !isLogsCleared },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.DeleteSweep,
                            "Clear Logs",
                            tint = if (isLogsCleared) StatusGreen else BrandOrange,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            val displayedLogs = if (isLogsCleared) emptyList() else state.logMessages

            if (displayedLogs.isEmpty()) {
                Text(
                    if (isLogsCleared) "Logs cleared in UI view. Tap trash to restore." else "No log messages available.",
                    color = TextMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                Surface(
                    color = Color(0xFF0C0E11),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .clearAndSetSemantics { contentDescription = "Diagnostic log console" }
                ) {
                    LazyColumn(modifier = Modifier.padding(8.dp).fillMaxSize()) {
                        itemsIndexed(
                            items = displayedLogs,
                            key = { index, _ -> index }
                        ) { index, entry ->
                            val color = when {
                                entry.contains("enabled", true) || entry.contains("connected", true) ||
                                entry.contains("restored", true) || entry.contains("received", true) -> StatusGreen
                                entry.contains("fail", true) || entry.contains("error", true) -> StatusRed
                                entry.contains("Enabling", true) || entry.contains("Disabling", true) ||
                                entry.contains("Probing", true) || entry.contains("Querying", true) ||
                                entry.contains("Loaded", true) -> Amber
                                else -> BrandCyan.copy(0.7f)
                            }
                            if (index > 0) {
                                HorizontalDivider(color = DarkBorder.copy(0.2f), thickness = 0.5.dp)
                            }
                            Text(
                                entry,
                                color = color,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 14.sp,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(SectionSpacing))

        // 4. GPS Diagnostic Panel
        GlowCard(borderColor = DarkBorder) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.GpsFixed, null, tint = BrandCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Drone GPS Diagnostics", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                val gpsBadgeText = when (state.gpsState) {
                    GpsState.ON -> "GPS ACTIVE"
                    GpsState.OFF -> "GPS DISABLED"
                    GpsState.UNEXPECTED -> "UNEXPECTED STATE"
                    GpsState.UNKNOWN -> "UNVERIFIED"
                }
                val gpsBadgeColor = when (state.gpsState) {
                    GpsState.ON -> StatusGreen
                    GpsState.OFF -> StatusRed
                    GpsState.UNEXPECTED -> Amber
                    GpsState.UNKNOWN -> TextMuted
                }
                StatusBadge(text = gpsBadgeText, color = gpsBadgeColor)
            }

            Spacer(Modifier.height(6.dp))
            Text(
                state.gpsStatus.ifEmpty { "GPS state not verified yet." },
                color = TextSecondary,
                fontSize = 11.5.sp
            )

            Spacer(Modifier.height(10.dp))
            if (state.isGpsBusy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                ) {
                    CircularProgressIndicator(color = BrandCyan, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("GPS command in progress...", color = BrandCyan, fontSize = 12.sp)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { onSetGps(true) },
                        enabled = !state.isGpsBusy && !state.isHardwareBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = StatusGreen, contentColor = Color(0xFF0C0E11)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Enable GPS", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { onSetGps(false) },
                        enabled = !state.isGpsBusy && !state.isHardwareBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = StatusRed, contentColor = Color.White),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Disable GPS", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onRefreshGpsState,
                        enabled = !state.isGpsBusy && !state.isHardwareBusy,
                        border = BorderStroke(1.dp, BrandCyan.copy(0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = BrandCyan),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Verify", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(Modifier.height(SectionSpacing))

        // 5. LED Diagnostic Panel (compact banner on RM700)
        GlowCard(borderColor = DarkBorder) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lightbulb, null, tint = BrandCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Drone LED Diagnostics", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                if (state.controllerModel.equals("rm700", ignoreCase = true)) {
                    StatusBadge(text = "UNAVAILABLE", color = TextMuted)
                } else {
                    val ledBadgeText = when (state.ledState) {
                        LedState.ON -> "LED ON"
                        LedState.OFF -> "LED OFF"
                        LedState.PARTIAL -> "PARTIAL"
                        LedState.UNKNOWN -> "UNVERIFIED"
                    }
                    val ledBadgeColor = when (state.ledState) {
                        LedState.ON -> StatusGreen
                        LedState.OFF -> StatusRed
                        LedState.PARTIAL -> Amber
                        LedState.UNKNOWN -> TextMuted
                    }
                    StatusBadge(text = ledBadgeText, color = ledBadgeColor)
                }
            }

            Spacer(Modifier.height(6.dp))
            if (state.controllerModel.equals("rm700", ignoreCase = true)) {
                Text(
                    "LED control is not available on RM700 controllers.",
                    color = TextMuted,
                    fontSize = 11.5.sp
                )
            } else {
                Text(
                    state.ledStatus.ifEmpty { "LED state not verified yet." },
                    color = TextSecondary,
                    fontSize = 11.5.sp
                )

                Spacer(Modifier.height(10.dp))
                if (state.isLedBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        CircularProgressIndicator(color = BrandCyan, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("LED command in progress...", color = BrandCyan, fontSize = 12.sp)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { onSetLed(true) },
                            enabled = !state.isLedBusy && !state.isHardwareBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = StatusGreen, contentColor = Color(0xFF0C0E11)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Turn ON LED", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { onSetLed(false) },
                            enabled = !state.isLedBusy && !state.isHardwareBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = StatusRed, contentColor = Color.White),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Turn OFF LED", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onRefreshLedState,
                            enabled = !state.isLedBusy && !state.isHardwareBusy,
                            border = BorderStroke(1.dp, BrandCyan.copy(0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = BrandCyan),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Verify", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(SectionSpacing))

        // 6. LAN Control Bridge Card
        GlowCard(borderColor = BrandCyan.copy(0.35f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Wifi, null, tint = BrandCyan, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("LAN Control Bridge", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Live status and commands via private Wi-Fi", color = TextSecondary, fontSize = 11.sp)
                }
                if (state.isLanLogStarting) {
                    CircularProgressIndicator(color = BrandCyan, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                } else {
                    Switch(
                        checked = state.lanLogUrl.isNotEmpty(),
                        onCheckedChange = onSetLanLoggingEnabled
                    )
                }
            }

            if (state.lanLogMessage.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    state.lanLogMessage,
                    color = if (state.lanLogMessage.contains("failed", ignoreCase = true)) StatusRed else TextSecondary,
                    fontSize = 11.sp
                )
            }

            if (state.lanLogUrl.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        color = Color(0xFF0F141C),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            state.lanLogUrl,
                            color = BrandCyan,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        onClick = { clipboardManager.setText(AnnotatedString(state.lanLogUrl)) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, "Copy URL", tint = BrandCyan, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(SectionSpacing))

        // 7. System Technical Details & Controller Version Query
        GlowCard(borderColor = DarkBorder) {
            Text("System Technical Details", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))

            InfoRow("App Version", FccViewModel.APP_VERSION)
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = DarkBorder.copy(0.4f))
            InfoRow("Remote Controller Code", state.controllerModel.ifEmpty { "Not detected" })
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = DarkBorder.copy(0.4f))
            InfoRow("Drone Model", state.aircraftModelName.ifEmpty { state.aircraftModelCode.ifEmpty { "Not detected" } })
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = DarkBorder.copy(0.4f))
            InfoRow("Drone Code", state.aircraftModelCode.ifEmpty { "Not detected" })
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = DarkBorder.copy(0.4f))
            InfoRow("Drone S/N", state.aircraftSerial.ifEmpty { "Not detected" })

            if (state.lanLogUrl.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = DarkBorder.copy(0.4f))
                InfoRow("LAN Bridge Endpoint", state.lanLogUrl, valueColor = BrandCyan)
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRefreshAircraftIdentity,
                    enabled = !state.isHardwareBusy,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = BrandCyan),
                    border = BorderStroke(1.dp, BrandCyan.copy(0.5f)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Identity", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onQueryDeviceInfo,
                    enabled = state.isConnected && !state.isHardwareBusy && !state.isQueryingInfo,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = BrandCyan),
                    border = BorderStroke(1.dp, BrandCyan.copy(0.5f)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Outlined.Info, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (state.isQueryingInfo) "Querying..." else "RC Version",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (state.deviceInfo.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = Color(0xFF0F141C),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        state.deviceInfo,
                        color = TextSecondary,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, valueColor: Color = TextPrimary) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.width(8.dp))
        Text(value, color = valueColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
