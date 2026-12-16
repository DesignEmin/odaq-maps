package com.odaq.maps

import android.Manifest
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.LocationPermissionLevel
import com.odaq.maps.navigation.NavigationForegroundService
import com.odaq.maps.navigation.VoiceNavigator
import com.odaq.maps.ui.OdaqMapsScreen
import com.odaq.maps.ui.OdaqViewModel
import com.odaq.maps.widget.OdaqQuickNavWidget
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: OdaqViewModel by viewModels()
    private var hasAutoPromptedLocation = false
    private var isInPipMode by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        // F05: Distinguish FINE vs COARSE vs NONE accurately
        val fine = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val level = when {
            fine -> LocationPermissionLevel.FINE
            coarse -> LocationPermissionLevel.COARSE
            else -> LocationPermissionLevel.NONE
        }
        viewModel.onLocationPermissionLevelChanged(level)
        syncDeviceLocationState()
    }

    private val voiceSearchLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                viewModel.openFreshSearch()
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

    private val locationProviderReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == LocationManager.PROVIDERS_CHANGED_ACTION ||
                intent?.action == LocationManager.MODE_CHANGED_ACTION
            ) {
                syncDeviceLocationState()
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
        configureFullScreenCutoutAndRefreshRate(batterySaver = viewModel.uiState.value.batterySaverEnabled)

        // F16 / F21 + Google Maps PiP: Tie FLAG_KEEP_SCREEN_ON, refresh rate & auto-PiP to active navigation
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState
                    .map { (it.activeNav != null) to it.batterySaverEnabled }
                    .distinctUntilChanged()
                    .collect { (isActiveNav, batterySaver) ->
                        if (isActiveNav) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                        configureFullScreenCutoutAndRefreshRate(batterySaver)
                        updateAutoPipParams(isActiveNav)
                    }
            }
        }

        registerStopNavReceiver()
        registerLocationProviderReceiver()
        checkInitialLocationPermission()
        syncDeviceLocationState()
        handleIncomingIntent(intent)

        setContent {
            OdaqMapsScreen(
                viewModel = viewModel,
                isInPipMode = isInPipMode,
                onVoiceSearchRequest = { launchVoiceSearch() },
                onRequestLocationPermission = { launchLocationPermissionPrompt() },
                onOpenLocationSettings = { openLocationSettings() },
                onInstallTtsData = { openTtsInstallSettings() }
            )
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            viewModel.uiState.value.activeNav != null &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            runCatching {
                enterPictureInPictureMode(buildPipParams(autoEnter = false))
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    private fun buildPipParams(autoEnter: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(9, 14))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updateAutoPipParams(isActiveNav: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            runCatching {
                setPictureInPictureParams(buildPipParams(autoEnter = isActiveNav))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val level = readCurrentLocationPermissionLevel()
        viewModel.onLocationPermissionLevelChanged(level)
        syncDeviceLocationState()
        viewModel.onActivityResumed()
    }

    override fun onPause() {
        viewModel.onActivityPaused()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun readCurrentLocationPermissionLevel(): LocationPermissionLevel {
        val fineOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarseOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return when {
            fineOk -> LocationPermissionLevel.FINE
            coarseOk -> LocationPermissionLevel.COARSE
            else -> LocationPermissionLevel.NONE
        }
    }

    private fun configureFullScreenCutoutAndRefreshRate(batterySaver: Boolean) {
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

        runCatching {
            val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            }
            val modes = display?.supportedModes.orEmpty()
            val chosenMode = if (batterySaver) {
                modes.minByOrNull { it.refreshRate }
            } else {
                modes.maxByOrNull { it.refreshRate }
            }
            if (chosenMode != null) {
                attrs.preferredDisplayModeId = chosenMode.modeId
            }
        }
        window.attributes = attrs
    }

    private fun checkInitialLocationPermission() {
        val level = readCurrentLocationPermissionLevel()
        if (level != LocationPermissionLevel.NONE) {
            viewModel.onLocationPermissionLevelChanged(level)
        } else {
            viewModel.onLocationPermissionMissing()
            if (!hasAutoPromptedLocation) {
                hasAutoPromptedLocation = true
                launchLocationPermissionPrompt()
            }
        }
    }

    private fun syncDeviceLocationState() {
        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val gpsEnabled = lm != null && LocationManagerCompat.isLocationEnabled(lm)
        viewModel.onGpsServiceStateChanged(gpsEnabled)
    }

    private fun openLocationSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    private fun openTtsInstallSettings() {
        runCatching {
            startActivity(VoiceNavigator.buildInstallTtsDataIntent())
        }.onFailure {
            runCatching { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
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
            OdaqQuickNavWidget.ACTION_WIDGET_SEARCH -> viewModel.openFreshSearch()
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

    private fun registerLocationProviderReceiver() {
        val filter = IntentFilter().apply {
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
            addAction(LocationManager.MODE_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(locationProviderReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(locationProviderReceiver, filter)
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(stopNavReceiver) }
        runCatching { unregisterReceiver(locationProviderReceiver) }
        super.onDestroy()
    }
}
