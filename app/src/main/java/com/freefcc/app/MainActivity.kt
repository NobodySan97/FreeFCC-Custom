package com.freefcc.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

import com.freefcc.app.ui.components.SideNavigationRail
import com.freefcc.app.ui.screens.DiagnosticsScreen
import com.freefcc.app.ui.screens.FccScreen
import com.freefcc.app.ui.screens.ModemScreen
import com.freefcc.app.ui.screens.UpdateScreen
import com.freefcc.app.ui.theme.BrandCyan
import com.freefcc.app.ui.theme.DarkBackground
import com.freefcc.app.ui.theme.DarkBackgroundMid
import com.freefcc.app.ui.theme.DarkSurface
import com.freefcc.app.ui.theme.FreeFccTheme
import com.freefcc.app.ui.theme.TextMuted
import com.freefcc.app.ui.theme.TextPrimary
import com.freefcc.app.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {

    private val viewModel: FccViewModel by viewModels()
    private var pendingAutoHomePointAfterSettings = false
    private var showAccessibilityPrompt by mutableStateOf(false)
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) AppForegroundService.start(this)
        continueStartupPromptsAfterNotifications()
    }
    private val batteryExemptionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        maybeShowAccessibilityPrompt()
    }
    private val accessibilitySettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val prefs = getSharedPreferences("freefcc", MODE_PRIVATE)
        if (FccKeepaliveService.isDjiFlyTextAccessEnabled(this) &&
            !prefs.contains("cellular_aircraft")
        ) {
            viewModel.setAutoFccMode(AutoFccMode.HOME_POINT_TEXT, true)
        } else {
            viewModel.refreshAutoFccSelection()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || 
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            AppForegroundService.start(this)
        }
        viewModel.init()
        val notificationIntentHandled = intent?.action == AppForegroundService.ACTION_SELECT_HOME_POINT
        handleNotificationAction(intent)
        if (!notificationIntentHandled && !requestNotificationPermissionIfNeeded()) {
            continueStartupPromptsAfterNotifications()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                moveTaskToBack(true)
            }
        })

        setContent {
            FreeFccTheme {
                AppRoot(viewModel)
                if (showAccessibilityPrompt) {
                    AlertDialog(
                        onDismissRequest = { dismissAccessibilityPrompt() },
                        containerColor = DarkSurface,
                        title = {
                            Text("Enable Accessibility?", color = TextPrimary)
                        },
                        text = {
                            Text(
                                "FreeFCC uses the Android Accessibility service to detect when DJI Fly sets a Home Point and automatically apply FCC mode. You can also grant it later in the FCC tab.",
                                color = TextSecondary
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = { openAccessibilityFromPrompt() }) {
                                Text("Open Settings", color = BrandCyan)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { dismissAccessibilityPrompt() }) {
                                Text("Not Now", color = TextMuted)
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationAction(intent)
    }

    private fun handleNotificationAction(intent: Intent?) {
        if (intent?.action != AppForegroundService.ACTION_SELECT_HOME_POINT) return
        intent.action = null
        val prefs = getSharedPreferences("freefcc", MODE_PRIVATE)
        if (prefs.contains("cellular_aircraft")) {
            Toast.makeText(
                this,
                "4G session active — stop 4G before enabling Auto FCC.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        if (FccKeepaliveService.isDjiFlyTextAccessEnabled(this)) {
            viewModel.setAutoFccMode(AutoFccMode.HOME_POINT_TEXT, true)
            return
        }

        // Do not persist Home Point mode before Accessibility is granted.
        // Once the user grants accessibility and returns, onStart() enables it.
        pendingAutoHomePointAfterSettings = true
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            pendingAutoHomePointAfterSettings = false
            Toast.makeText(
                this,
                "Accessibility settings are unavailable on this controller",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun requestNotificationPermissionIfNeeded(): Boolean {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return true
        }
        return false
    }

    private fun continueStartupPromptsAfterNotifications() {
        if (!requestBatteryExemptionOnce()) {
            maybeShowAccessibilityPrompt()
        }
    }

    /**
     * Asks once to leave the battery optimization list. Auto FCC and the LAN
     * bridge run inside this process, so a doze kill stops them silently.
     * The prompt is never repeated: the user can still grant it later from
     * Android settings.
     */
    private fun requestBatteryExemptionOnce(): Boolean {
        val prefs = getSharedPreferences("freefcc", MODE_PRIVATE)
        if (prefs.getBoolean("battery_exemption_asked", false)) return false
        val power = getSystemService(PowerManager::class.java) ?: return false
        if (power.isIgnoringBatteryOptimizations(packageName)) return false

        prefs.edit().putBoolean("battery_exemption_asked", true).apply()
        return try {
            batteryExemptionLauncher.launch(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "Battery optimization settings are unavailable on this controller",
                Toast.LENGTH_LONG
            ).show()
            false
        }
    }

    private fun maybeShowAccessibilityPrompt() {
        if (FccKeepaliveService.isDjiFlyTextAccessEnabled(this)) return
        val prefs = getSharedPreferences("freefcc", MODE_PRIVATE)
        if (prefs.getBoolean("accessibility_prompt_asked", false)) return
        showAccessibilityPrompt = true
    }

    private fun dismissAccessibilityPrompt() {
        getSharedPreferences("freefcc", MODE_PRIVATE)
            .edit().putBoolean("accessibility_prompt_asked", true).apply()
        showAccessibilityPrompt = false
    }

    private fun openAccessibilityFromPrompt() {
        getSharedPreferences("freefcc", MODE_PRIVATE)
            .edit().putBoolean("accessibility_prompt_asked", true).apply()
        showAccessibilityPrompt = false
        try {
            accessibilitySettingsLauncher.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "Accessibility settings are unavailable on this controller",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onStart() {
        super.onStart()
        if (pendingAutoHomePointAfterSettings) {
            pendingAutoHomePointAfterSettings = false
            if (FccKeepaliveService.isDjiFlyTextAccessEnabled(this)) {
                viewModel.setAutoFccMode(AutoFccMode.HOME_POINT_TEXT, true)
            }
        }
        viewModel.refreshAutoFccSelection()
        viewModel.refreshLanBridgeBinding()
    }
}

private val AppRootBackgroundBrush = Brush.verticalGradient(
    listOf(DarkBackground, DarkBackgroundMid, DarkBackground)
)

@Composable
private fun AppRoot(viewModel: FccViewModel) {
    val updateAvailable by remember(viewModel) {
        viewModel.state.map { it.updateAvailable }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val pagerState = rememberPagerState(initialPage = 0) { 4 }
    val scope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppRootBackgroundBrush)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Side navigation
            SideNavigationRail(
                currentPage = pagerState.currentPage,
                onPageSelected = { index ->
                    scope.launch {
                        if (kotlin.math.abs(index - pagerState.currentPage) <= 1) {
                            pagerState.animateScrollToPage(index)
                        } else {
                            pagerState.scrollToPage(index)
                        }
                    }
                },
                updateAvailable = updateAvailable
            )

            // Page content — keep all 4 pages composed to avoid mid-swipe stutters,
            // while stripping semantics from offscreen pages so Accessibility traversal stays O(visible).
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 3,
                modifier = Modifier.fillMaxSize().weight(1f),
                userScrollEnabled = true
            ) { page ->
                val activeForSemantics = page == pagerState.currentPage || page == pagerState.targetPage
                Box(
                    modifier = if (activeForSemantics) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier.fillMaxSize().clearAndSetSemantics {}
                    }
                ) {
                    when (page) {
                        0 -> FccScreen(viewModel = viewModel)
                        1 -> ModemScreen(viewModel = viewModel)
                        2 -> DiagnosticsScreen(viewModel = viewModel)
                        3 -> UpdateScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }
}
