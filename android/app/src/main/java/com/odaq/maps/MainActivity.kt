package com.odaq.maps

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.navigation.NavigationForegroundService
import com.odaq.maps.ui.MainSheetMode
import com.odaq.maps.ui.OdaqMapsScreen
import com.odaq.maps.ui.OdaqViewModel
import com.odaq.maps.widget.OdaqQuickNavWidget

class MainActivity : ComponentActivity() {

    private val viewModel: OdaqViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val fineGranted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        viewModel.onLocationPermissionResult(fineGranted)
    }

    private val voiceSearchLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                viewModel.updateSearchQuery(spoken)
                viewModel.submitSearch(spoken)
            }
        }
    }

    private val stopNavReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == NavigationForegroundService.BROADCAST_STOP_NAV) {
                viewModel.stopActiveNavigation()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        configureFullScreenCutoutAndRefreshRate()

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        registerStopNavReceiver()
        checkInitialLocationPermission()
        handleIncomingIntent(intent)

        setContent {
            OdaqMapsScreen(
                viewModel = viewModel,
                onVoiceSearchRequest = { launchVoiceSearch() },
                onRequestLocationPermission = { launchLocationPermissionPrompt() }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun configureFullScreenCutoutAndRefreshRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        val attrs = window.attributes
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        // Opt into highest supported 60/90/120 Hz display mode for silky map & Liquid Glass motion
        runCatching {
            val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            }
            val highestMode = display?.supportedModes?.maxByOrNull { it.refreshRate }
            if (highestMode != null) {
                attrs.preferredDisplayModeId = highestMode.modeId
            }
        }
        window.attributes = attrs
    }

    private fun checkInitialLocationPermission() {
        val fineOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarseOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (fineOk || coarseOk) {
            viewModel.onLocationPermissionResult(true)
        } else {
            // Open the map immediately and surface the clear, unobtrusive first-launch GPS rationale banner
            viewModel.onLocationPermissionMissing()
        }
    }

    private fun launchLocationPermissionPrompt() {
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun launchVoiceSearch() {
        val langTag = viewModel.uiState.value.language.localeTag
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
            putExtra(
                RecognizerIntent.EXTRA_PROMPT,
                if (viewModel.uiState.value.language == AppLanguage.TURKISH)
                    "Gitmek istediğiniz yeri söyleyin"
                else
                    "Speak your destination"
            )
        }
        runCatching { voiceSearchLauncher.launch(intent) }
            .onFailure {
                viewModel.showBanner(
                    if (viewModel.uiState.value.language == AppLanguage.TURKISH)
                        "Cihazda sesli arama motoru bulunamadı"
                    else
                        "Voice recognition service unavailable on this device"
                )
            }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        when (intent?.action) {
            OdaqQuickNavWidget.ACTION_WIDGET_SEARCH -> viewModel.openSheet(MainSheetMode.SEARCH)
            OdaqQuickNavWidget.ACTION_WIDGET_HOME -> viewModel.navigateToSpecialPlace("HOME")
            OdaqQuickNavWidget.ACTION_WIDGET_WORK -> viewModel.navigateToSpecialPlace("WORK")
            OdaqQuickNavWidget.ACTION_WIDGET_PARKED -> viewModel.navigateToSpecialPlace("PARKED_CAR")
            Intent.ACTION_VIEW -> {
                intent.dataString?.let { viewModel.handleGeoUri(it) }
            }
        }
    }

    private fun registerStopNavReceiver() {
        val filter = IntentFilter(NavigationForegroundService.BROADCAST_STOP_NAV)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stopNavReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(stopNavReceiver, filter)
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(stopNavReceiver) }
        super.onDestroy()
    }
}
