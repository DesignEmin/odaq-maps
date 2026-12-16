package com.odaq.maps.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.odaq.maps.OdaqMapsApplication
import com.odaq.maps.data.local.FavoriteRouteEntity
import com.odaq.maps.data.local.LocationHistoryEntity
import com.odaq.maps.data.local.RecentSearchEntity
import com.odaq.maps.data.local.SavedPlaceEntity
import com.odaq.maps.data.local.TripStatEntity
import com.odaq.maps.data.model.ActiveTripSnapshot
import com.odaq.maps.data.model.AlongRoutePlace
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.AppUpdateInfo
import com.odaq.maps.data.model.CameraMode
import com.odaq.maps.data.model.DistanceUnit
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.LocationPermissionLevel
import com.odaq.maps.data.model.LocationState
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.MapOrientationMode
import com.odaq.maps.data.model.MapThemeMode
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.OfflineRegionSpec
import com.odaq.maps.data.model.OfflineRegionStatus
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.PoiCategory
import com.odaq.maps.data.model.RouteManeuver
import com.odaq.maps.data.model.RouteOptions
import com.odaq.maps.data.model.RoutePreviewLoadState
import com.odaq.maps.data.model.RouteRequestSignature
import com.odaq.maps.data.model.SearchUiStatus
import com.odaq.maps.data.model.TrafficState
import com.odaq.maps.data.model.TransportMode
import com.odaq.maps.data.model.TripStop
import com.odaq.maps.data.model.UpdateDownloadProgress
import com.odaq.maps.data.remote.SearchRepository
import com.odaq.maps.map.OdaqMapStyleBuilder
import com.odaq.maps.navigation.GpsFix
import com.odaq.maps.navigation.HeadingResolver
import com.odaq.maps.navigation.LocationQualityEvaluator
import com.odaq.maps.navigation.NavigationForegroundService
import com.odaq.maps.navigation.NavigationProgressEngine
import com.odaq.maps.navigation.TtsLanguageStatus
import com.odaq.maps.update.UpdateCheckResult
import com.odaq.maps.update.UpdateInstallResult
import com.odaq.maps.update.UpdateManifestValidator
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.UUID

enum class MainSheetMode {
    EXPLORE,
    SEARCH,
    PLACE_DETAIL,
    ROUTE_PREVIEW,
    ACTIVE_NAV,
    OFFLINE_MAPS,
    SETTINGS,
    SAVED_HUB
}

/**
 * F03 / F05 / F06 / F07 / F10 / F21: Isolated active trip state.
 * Completely independent from inspectedPlace and RoutePreviewState so inspecting a POI,
 * opening search/settings, or cancelling a preview NEVER mutates the active destination or stops.
 */
data class ActiveNavState(
    val tripId: String = UUID.randomUUID().toString(),
    val destination: PlaceResult,
    val stops: List<TripStop> = emptyList(),
    val route: NavigationRoute,
    val alternativeRoutes: List<NavigationRoute> = listOf(route),
    val selectedRouteIndex: Int = 0,
    val routeOptions: RouteOptions = RouteOptions(),
    val currentManeuverIndex: Int = 0,
    val lastShapeIndex: Int = 0,
    val distanceAlongRouteMeters: Double = 0.0,
    val distanceToNextManeuverMeters: Double = 0.0,
    val remainingDistanceMeters: Double = route.distanceMeters,
    val remainingDurationSeconds: Double = route.durationSeconds,
    val currentSpeedKmh: Int? = null, // F05: null when unknown -> UI shows "--", never fake 0
    val speedLimitKmh: Int? = null,   // F02: posted limit ONLY, null when unknown
    val isSpeedExceeded: Boolean = false,
    val isRecalculating: Boolean = false,
    val lastRerouteFailed: Boolean = false,
    val hasArrived: Boolean = false,
    val followCamera: Boolean = true,
    val displayPoint: GeoPoint? = null,
    val drivingHeadingDeg: Float? = null,
    val tripStartTimeMs: Long = System.currentTimeMillis(),
    val maxSpeedKmh: Float = 0f,
    val traveledMeters: Double = 0.0
) {
    val currentManeuver: RouteManeuver?
        get() = route.maneuvers.getOrNull(currentManeuverIndex)
    val nextManeuver: RouteManeuver?
        get() = route.maneuvers.getOrNull(currentManeuverIndex + 1)
    val afterNextManeuver: RouteManeuver?
        get() = route.maneuvers.getOrNull(currentManeuverIndex + 2)
    val unvisitedStops: List<TripStop>
        get() = stops.filter { !it.visited }

    fun toSnapshot(): ActiveTripSnapshot = ActiveTripSnapshot(
        tripId = tripId,
        destination = destination,
        stops = stops,
        route = route,
        alternativeRoutes = alternativeRoutes,
        routeOptions = routeOptions,
        startedAtMs = tripStartTimeMs,
        lastShapeIndex = lastShapeIndex,
        distanceAlongRouteMeters = distanceAlongRouteMeters,
        currentManeuverIndex = currentManeuverIndex,
        smoothedEtaSeconds = remainingDurationSeconds,
        maxSpeedKmh = maxSpeedKmh
    )

    companion object {
        fun fromSnapshot(snap: ActiveTripSnapshot): ActiveNavState {
            val cumDist = GeoMath.computeCumulativeDistances(snap.route.geometry)
            val nextM = snap.route.maneuvers.getOrNull(snap.currentManeuverIndex + 1)
                ?: snap.route.maneuvers.getOrNull(snap.currentManeuverIndex)
            val distNext = if (nextM != null && cumDist.isNotEmpty()) {
                GeoMath.alongRouteDistanceToManeuver(nextM, cumDist, snap.distanceAlongRouteMeters)
            } else {
                snap.route.distanceMeters
            }
            val remDist = (cumDist.lastOrNull()?.minus(snap.distanceAlongRouteMeters) ?: snap.route.distanceMeters)
                .coerceAtLeast(0.0)
            return ActiveNavState(
                tripId = snap.tripId,
                destination = snap.destination,
                stops = snap.stops,
                route = snap.route,
                alternativeRoutes = snap.alternativeRoutes.ifEmpty { listOf(snap.route) },
                selectedRouteIndex = 0,
                routeOptions = snap.routeOptions,
                currentManeuverIndex = snap.currentManeuverIndex,
                lastShapeIndex = snap.lastShapeIndex,
                distanceAlongRouteMeters = snap.distanceAlongRouteMeters,
                distanceToNextManeuverMeters = distNext,
                remainingDistanceMeters = remDist,
                remainingDurationSeconds = snap.smoothedEtaSeconds,
                currentSpeedKmh = null,
                speedLimitKmh = if (snap.routeOptions.mode == TransportMode.DRIVE) {
                    snap.route.maneuvers.getOrNull(snap.currentManeuverIndex)?.speedLimitKmh
                } else null,
                tripStartTimeMs = snap.startedAtMs,
                maxSpeedKmh = snap.maxSpeedKmh
            )
        }
    }
}

/**
 * F03 / F04: Isolated route-preview state with request-matched load status.
 */
data class RoutePreviewState(
    val customOrigin: PlaceResult? = null,
    val destination: PlaceResult? = null,
    val stops: List<PlaceResult> = emptyList(),
    val loadState: RoutePreviewLoadState = RoutePreviewLoadState.Idle
) {
    val routes: List<NavigationRoute>
        get() = (loadState as? RoutePreviewLoadState.Success)?.routes.orEmpty()
    val selectedRouteIndex: Int
        get() = (loadState as? RoutePreviewLoadState.Success)?.selectedIndex ?: 0
    val selectedRoute: NavigationRoute?
        get() = routes.getOrNull(selectedRouteIndex)
    val isLoading: Boolean
        get() = loadState is RoutePreviewLoadState.Loading
    val errorMessage: String?
        get() = (loadState as? RoutePreviewLoadState.Error)?.message
}

data class CameraCommand(
    val lat: Double,
    val lon: Double,
    val zoom: Double = 15.5,
    val tilt: Double = 45.0,
    val bearing: Double = 0.0,
    val isContinuousFollow: Boolean = false,
    val nonce: Long = System.nanoTime()
)

data class CameraBoundsCommand(
    val points: List<GeoPoint>,
    val nonce: Long = System.nanoTime()
)

data class OdaqUiState(
    val language: AppLanguage = AppLanguage.TURKISH,
    val themeMode: MapThemeMode = MapThemeMode.AUTO,
    val mapLayer: MapLayerType = MapLayerType.VECTOR_3D,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val mapOrientation: MapOrientationMode = MapOrientationMode.NORTH_UP,
    val cameraMode: CameraMode = CameraMode.FOLLOW_NORTH_UP,
    val sheetMode: MainSheetMode = MainSheetMode.EXPLORE,
    val isOnline: Boolean = true,
    val permissionLevel: LocationPermissionLevel = LocationPermissionLevel.NONE,
    val isGpsEnabled: Boolean = true,
    val locationState: LocationState = LocationState.NO_PERMISSION,
    val showLocationRationale: Boolean = false,
    val showLayersSheet: Boolean = false,
    val showMenuSheet: Boolean = false,
    val showManualParkPicker: Boolean = false,
    val showSearchPinsOnMap: Boolean = false,
    val isPickingOrigin: Boolean = false,
    val gpsFix: GpsFix? = null,
    val compassAzimuthDeg: Float? = null,
    val hasCompassSensor: Boolean = false,
    val gpsSignalLost: Boolean = false,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val searchStatus: SearchUiStatus = SearchUiStatus.IDLE,
    val searchResults: List<PlaceResult> = emptyList(),
    val alongRouteResults: List<AlongRoutePlace> = emptyList(),
    val isAlongRouteSearch: Boolean = false,
    val activeCategory: PoiCategory? = null,
    // F03: Separate inspected POI from RoutePreviewState and ActiveNavState!
    val inspectedPlace: PlaceResult? = null,
    val routePreview: RoutePreviewState = RoutePreviewState(),
    val routeOptions: RouteOptions = RouteOptions(),
    val activeNav: ActiveNavState? = null,
    val trafficState: TrafficState = TrafficState(),
    // F11: Traffic display overlay and traffic-aware routing are strictly independent
    val trafficOverlayEnabled: Boolean = true,
    val trafficRoutingEnabled: Boolean = true,
    val voiceEnabled: Boolean = true,
    val ttsLanguageStatus: TtsLanguageStatus = TtsLanguageStatus.CHECKING,
    val speedAlertsEnabled: Boolean = true,
    val batterySaverEnabled: Boolean = false,
    val locationHistoryEnabled: Boolean = false,
    val anonymousTelemetryEnabled: Boolean = false,
    val maintenanceBanner: String? = null,
    val updateManifestUrl: String = "",
    val updateStatusMessage: String? = null,
    val availableUpdate: AppUpdateInfo? = null,
    val updateDownloadProgress: UpdateDownloadProgress? = null,
    val isUpdateDownloading: Boolean = false,
    val cameraCommand: CameraCommand? = null,
    val cameraBounds: CameraBoundsCommand? = null,
    val bannerMessage: String? = null
) {
    val hasLocationPermission: Boolean
        get() = permissionLevel != LocationPermissionLevel.NONE

    val effectiveMapLayer: MapLayerType
        get() = if (batterySaverEnabled && mapLayer == MapLayerType.VECTOR_3D) MapLayerType.VECTOR_2D else mapLayer

    /** Backwards-compatible projection for UI surfaces displaying the currently focused place. */
    val selectedPlace: PlaceResult?
        get() = when (sheetMode) {
            MainSheetMode.PLACE_DETAIL -> inspectedPlace
            MainSheetMode.ROUTE_PREVIEW -> routePreview.destination
            MainSheetMode.ACTIVE_NAV -> activeNav?.destination
            else -> inspectedPlace ?: activeNav?.destination ?: routePreview.destination
        }

    val customOrigin: PlaceResult?
        get() = routePreview.customOrigin

    val intermediateStops: List<PlaceResult>
        get() = routePreview.stops

    val isRouting: Boolean
        get() = routePreview.isLoading

    val routes: List<NavigationRoute>
        get() = when {
            sheetMode == MainSheetMode.ROUTE_PREVIEW -> routePreview.routes
            activeNav != null -> activeNav.alternativeRoutes.ifEmpty { listOf(activeNav.route) }
            else -> emptyList()
        }

    val selectedRouteIndex: Int
        get() = when {
            sheetMode == MainSheetMode.ROUTE_PREVIEW -> routePreview.selectedRouteIndex
            activeNav != null -> activeNav.selectedRouteIndex
            else -> 0
        }

    val selectedRoute: NavigationRoute?
        get() = routes.getOrNull(selectedRouteIndex)

    val canStartPreviewNavigation: Boolean
        get() = routePreview.loadState is RoutePreviewLoadState.Success && routePreview.routes.isNotEmpty()

    val resolvedDisplayPuckPoint: GeoPoint?
        get() = when {
            activeNav != null && sheetMode == MainSheetMode.ACTIVE_NAV ->
                activeNav.displayPoint ?: gpsFix?.let { GeoPoint(it.lat, it.lon) }
            else -> gpsFix?.let { GeoPoint(it.lat, it.lon) }
        }

    val resolvedUserHeadingDeg: Float?
        get() = when {
            activeNav != null && sheetMode == MainSheetMode.ACTIVE_NAV && activeNav.drivingHeadingDeg != null ->
                activeNav.drivingHeadingDeg
            else -> HeadingResolver.resolveHeading(gpsFix, compassAzimuthDeg)
        }
}

class OdaqViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OdaqMapsApplication
    private val dao = app.database.dao()
    private val prefs = app.prefs
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    private val _uiState = MutableStateFlow(
        OdaqUiState(
            language = prefs.language,
            themeMode = prefs.themeMode,
            mapLayer = prefs.mapLayer,
            distanceUnit = prefs.distanceUnit,
            trafficOverlayEnabled = prefs.trafficOverlayEnabled,
            trafficRoutingEnabled = prefs.trafficRoutingEnabled,
            voiceEnabled = prefs.voiceGuidanceEnabled,
            speedAlertsEnabled = prefs.speedAlertEnabled,
            batterySaverEnabled = prefs.batterySaverEnabled,
            locationHistoryEnabled = prefs.locationHistoryEnabled,
            anonymousTelemetryEnabled = prefs.anonymousTelemetryEnabled,
            hasCompassSensor = app.compassTracker.hasCompassSensor,
            updateManifestUrl = prefs.updateManifestUrl,
            routeOptions = RouteOptions(
                avoidTolls = prefs.avoidTolls,
                avoidHighways = prefs.avoidHighways,
                avoidFerries = prefs.avoidFerries,
                useLiveTraffic = prefs.trafficRoutingEnabled
            )
        )
    )
    val uiState: StateFlow<OdaqUiState> = _uiState.asStateFlow()

    val savedPlaces: StateFlow<List<SavedPlaceEntity>> = dao.observeSavedPlaces()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentSearches: StateFlow<List<RecentSearchEntity>> = dao.observeRecentSearches()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteRoutes: StateFlow<List<FavoriteRouteEntity>> = dao.observeFavoriteRoutes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tripStats: StateFlow<List<TripStatEntity>> = dao.observeTripStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val locationHistory: StateFlow<List<LocationHistoryEntity>> = dao.observeLocationHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val offlineRegions: StateFlow<List<OfflineRegionStatus>> = app.offlineMapManager.regionsState

    private var searchJob: Job? = null
    private var searchRequestSeq = 0L
    private var routeJob: Job? = null
    private var routeRequestSeq = 0L
    private var rerouteJob: Job? = null
    private var updateJob: Job? = null

    private var lastMapCenter = GeoPoint(39.92077, 32.85411) // Default: Ankara Kızılay, Türkiye
    private var hasAutoCenteredOnFirstFix = false
    private var lastFixForHistory: GpsFix? = null
    private var lastNavFix: GpsFix? = null
    private var smoothedNavZoom: Double = 17.0
    private var smoothedNavBearing: Float? = null
    private var offRouteStrikeCount = 0
    private var lastRerouteMs = 0L
    private var lastTrafficCheckMs = 0L
    private var lastSpeedWarningMs = 0L
    private var activeRouteCumDist: DoubleArray = DoubleArray(0)
    private var activeRouteCumDistId: String = ""

    private val connectivityManager =
        application.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _uiState.update { it.copy(isOnline = true) }
        }

        override fun onLost(network: Network) {
            _uiState.update { it.copy(isOnline = isCurrentlyOnline()) }
        }
    }

    init {
        _uiState.update { it.copy(isOnline = isCurrentlyOnline()) }
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(req, networkCallback)
        }

        // F21: Restore persisted active navigation session in Google Maps HEADING_UP driving view
        app.navigationSession.activeTrip.value?.let { persisted ->
            val restored = ActiveNavState.fromSnapshot(persisted)
            cacheRouteCumDist(restored.route)
            val initBear = NavigationProgressEngine.routeBearingAt(restored.route.geometry, restored.lastShapeIndex) ?: 0.0
            smoothedNavBearing = initBear.toFloat()
            _uiState.update {
                it.copy(
                    activeNav = restored.copy(drivingHeadingDeg = initBear.toFloat()),
                    sheetMode = MainSheetMode.ACTIVE_NAV,
                    mapOrientation = MapOrientationMode.HEADING_UP,
                    cameraMode = CameraMode.FOLLOW_HEADING_UP
                )
            }
        }

        // F21: Sync UI if Notification "Bitir" terminated the session while backgrounded
        viewModelScope.launch {
            app.navigationSession.sessionTerminatedEvents.collect { reason ->
                if (reason != "ui_stop") {
                    rerouteJob?.cancel()
                    lastNavFix = null
                    offRouteStrikeCount = 0
                    _uiState.update {
                        it.copy(
                            activeNav = null,
                            sheetMode = if (it.sheetMode == MainSheetMode.ACTIVE_NAV) MainSheetMode.EXPLORE else it.sheetMode
                        )
                    }
                }
            }
        }

        viewModelScope.launch {
            val cfg = app.proxyClient.refreshConfig(force = true)
            if (cfg.maintenanceMode) {
                val msg = if (_uiState.value.language == AppLanguage.TURKISH)
                    cfg.maintenanceMessageTr else cfg.maintenanceMessageEn
                _uiState.update { it.copy(maintenanceBanner = msg.ifBlank { null }) }
            }
        }

        // Observe GPS fixes
        viewModelScope.launch {
            app.locationTracker.currentFix.collect { fix ->
                if (fix != null) {
                    handleNewGpsFix(fix)
                }
            }
        }

        // Observe GPS signal loss & first-fix timeout
        viewModelScope.launch {
            app.locationTracker.gpsSignalLost.collect { lost ->
                val stateNow = _uiState.value
                val newLocState = LocationQualityEvaluator.classifyState(
                    permissionLevel = stateNow.permissionLevel,
                    gpsEnabled = stateNow.isGpsEnabled,
                    fix = stateNow.gpsFix,
                    nowElapsedNanos = SystemClock.elapsedRealtimeNanos()
                )
                _uiState.update {
                    it.copy(
                        gpsSignalLost = lost,
                        locationState = newLocState,
                        // F05: Clear stale speed display when signal is lost
                        activeNav = if (lost) it.activeNav?.copy(currentSpeedKmh = null) else it.activeNav
                    )
                }
                if (lost && stateNow.activeNav != null && !stateNow.gpsSignalLost) {
                    val msg = if (stateNow.language == AppLanguage.TURKISH)
                        "GPS sinyali zayıfladı" else "GPS signal weakened"
                    app.voiceNavigator.speak(msg, flush = false)
                }
            }
        }

        // F20: Observe real hardware compass azimuth without causing 16Hz recomposition storms while driving
        viewModelScope.launch {
            app.compassTracker.azimuthDegrees.collect { az ->
                if (az == null) return@collect
                val s = _uiState.value
                val fix = s.gpsFix
                // While moving >= 5 km/h with valid GPS course, HeadingResolver ignores compass -> skip UI mutation
                val usingGpsCourse = fix != null &&
                    !fix.isCached &&
                    (fix.speedKmh ?: 0f) >= HeadingResolver.MIN_GPS_COURSE_SPEED_KMH &&
                    fix.bearing != null
                if (usingGpsCourse) return@collect
                val prev = s.compassAzimuthDeg
                if (prev != null && kotlin.math.abs(HeadingResolver.shortestAngleDelta(prev, az)) < 2.0f) {
                    return@collect
                }
                _uiState.update { it.copy(compassAzimuthDeg = az) }
            }
        }

        // F21: Observe TTS language availability status
        viewModelScope.launch {
            app.voiceNavigator.languageStatus.collect { ttsStatus ->
                _uiState.update { it.copy(ttsLanguageStatus = ttsStatus) }
            }
        }
    }

    private fun isCurrentlyOnline(): Boolean {
        val net = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun cacheRouteCumDist(route: NavigationRoute): DoubleArray {
        if (activeRouteCumDistId != route.id || activeRouteCumDist.size != route.geometry.size) {
            activeRouteCumDist = GeoMath.computeCumulativeDistances(route.geometry)
            activeRouteCumDistId = route.id
        }
        return activeRouteCumDist
    }

    private fun computeCurrentLocationState(
        permissionLevel: LocationPermissionLevel = _uiState.value.permissionLevel,
        gpsEnabled: Boolean = _uiState.value.isGpsEnabled,
        fix: GpsFix? = _uiState.value.gpsFix
    ): LocationState = LocationQualityEvaluator.classifyState(
        permissionLevel = permissionLevel,
        gpsEnabled = gpsEnabled,
        fix = fix,
        nowElapsedNanos = SystemClock.elapsedRealtimeNanos()
    )

    // --- Location & Permissions (F05) ---

    fun onLocationPermissionMissing() {
        _uiState.update {
            it.copy(
                permissionLevel = LocationPermissionLevel.NONE,
                locationState = LocationState.NO_PERMISSION,
                showLocationRationale = true
            )
        }
    }

    fun dismissLocationRationale() {
        prefs.hasDismissedLocationRationale = true
        _uiState.update { it.copy(showLocationRationale = false) }
    }

    fun onLocationPermissionLevelChanged(level: LocationPermissionLevel) {
        val prevLevel = _uiState.value.permissionLevel
        val locState = computeCurrentLocationState(permissionLevel = level)
        _uiState.update {
            it.copy(
                permissionLevel = level,
                locationState = locState,
                showLocationRationale = level == LocationPermissionLevel.NONE
            )
        }
        if (level != LocationPermissionLevel.NONE && prevLevel == LocationPermissionLevel.NONE) {
            prefs.hasDismissedLocationRationale = true
            app.locationTracker.start(
                batterySaver = _uiState.value.batterySaverEnabled,
                highFrequencyNav = _uiState.value.activeNav != null
            )
            app.compassTracker.start(batterySaver = _uiState.value.batterySaverEnabled)
        } else if (level == LocationPermissionLevel.NONE) {
            app.locationTracker.stop()
        }
    }

    fun onLocationPermissionResult(granted: Boolean) {
        onLocationPermissionLevelChanged(if (granted) LocationPermissionLevel.FINE else LocationPermissionLevel.NONE)
    }

    fun onGpsServiceStateChanged(enabled: Boolean) {
        val prev = _uiState.value.isGpsEnabled
        if (!enabled) {
            app.locationTracker.stop()
            app.voiceNavigator.stop()
            if (_uiState.value.activeNav != null) {
                NavigationForegroundService.stopService(app)
            }
            _uiState.update {
                it.copy(
                    isGpsEnabled = false,
                    gpsFix = null,
                    gpsSignalLost = true,
                    locationState = if (it.permissionLevel == LocationPermissionLevel.NONE) {
                        LocationState.NO_PERMISSION
                    } else {
                        LocationState.GPS_DISABLED
                    },
                    activeNav = it.activeNav?.copy(currentSpeedKmh = null)
                )
            }
        } else {
            val newState = computeCurrentLocationState(gpsEnabled = true)
            _uiState.update { it.copy(isGpsEnabled = true, locationState = newState) }
            if (!prev && _uiState.value.hasLocationPermission) {
                app.locationTracker.start(
                    batterySaver = _uiState.value.batterySaverEnabled,
                    highFrequencyNav = _uiState.value.activeNav != null
                )
            }
        }
    }

    fun onActivityResumed() {
        if (_uiState.value.hasLocationPermission) {
            app.compassTracker.start(batterySaver = _uiState.value.batterySaverEnabled)
        }
        // F22: Resume pending verified update install if user just granted Unknown Sources permission
        viewModelScope.launch {
            val res = app.updateManager.resumePendingInstallIfAuthorized() ?: return@launch
            val lang = _uiState.value.language
            val msg = when (res) {
                UpdateInstallResult.InstallerLaunched ->
                    if (lang == AppLanguage.TURKISH) "Android kurulum ekranı açıldı" else "Android installer opened"
                UpdateInstallResult.NeedsUnknownSourcesPermission ->
                    if (lang == AppLanguage.TURKISH) "Kurulum izni gerekiyor" else "Install permission required"
                UpdateInstallResult.AlreadyInProgress -> null
                is UpdateInstallResult.Failed -> UpdateManifestValidator.localizeError(res.code, res.detail, lang)
            }
            if (msg != null) {
                _uiState.update { it.copy(updateStatusMessage = msg) }
                showBanner(msg)
            }
        }
    }

    fun onActivityPaused() {
        app.compassTracker.stop()
    }

    // --- Map Viewport, Traffic & Camera State Machine (F11, F20) ---

    fun getLastMapCenter(): GeoPoint = lastMapCenter

    fun onMapViewportChanged(center: GeoPoint, minLat: Double, minLon: Double, maxLat: Double, maxLon: Double) {
        lastMapCenter = center
        if (_uiState.value.trafficOverlayEnabled) {
            val now = System.currentTimeMillis()
            val cadenceMs = if (_uiState.value.batterySaverEnabled) 30_000L else 12_000L
            if (now - lastTrafficCheckMs > cadenceMs) {
                lastTrafficCheckMs = now
                refreshTraffic(minLat, minLon, maxLat, maxLon)
            }
        }
    }

    fun refreshTraffic(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double) {
        viewModelScope.launch {
            val state = app.trafficRepository.fetchIncidentsForViewport(
                minLat = minLat,
                minLon = minLon,
                maxLat = maxLat,
                maxLon = maxLon,
                language = _uiState.value.language,
                isOnline = _uiState.value.isOnline
            )
            _uiState.update { it.copy(trafficState = state) }
        }
    }

    fun getTrafficFlowTileUrl(): String? {
        if (!_uiState.value.trafficOverlayEnabled || !_uiState.value.isOnline) return null
        return app.trafficRepository.getTrafficFlowTileUrl()
    }

    /**
     * F20: Computes consistent camera bearing respecting NORTH_UP vs HEADING_UP.
     * NORTH_UP ALWAYS stays 0.0 (never overridden by GPS bearing).
     */
    private fun resolveCameraBearing(orientation: MapOrientationMode, headingDeg: Float?): Double {
        return when (orientation) {
            MapOrientationMode.NORTH_UP -> 0.0
            MapOrientationMode.HEADING_UP -> headingDeg?.toDouble() ?: 0.0
        }
    }

    fun recenterOnUser() {
        val state = _uiState.value
        val fix = state.gpsFix
        val displayPt = state.resolvedDisplayPuckPoint ?: fix?.let { GeoPoint(it.lat, it.lon) }
        if (displayPt != null) {
            val isNav = state.activeNav != null
            val tilt = if (state.effectiveMapLayer == MapLayerType.VECTOR_3D) {
                if (isNav) 56.0 else 0.0
            } else 0.0
            // Google Maps behaviour: tapping Recenter during active navigation snaps back to Heading-Up 3D driving view
            val targetOrientation = if (isNav) MapOrientationMode.HEADING_UP else state.mapOrientation
            val nextMode = if (targetOrientation == MapOrientationMode.HEADING_UP) {
                CameraMode.FOLLOW_HEADING_UP
            } else {
                CameraMode.FOLLOW_NORTH_UP
            }
            val heading = state.resolvedUserHeadingDeg ?: smoothedNavBearing
            val bearing = resolveCameraBearing(targetOrientation, heading)
            _uiState.update {
                it.copy(
                    mapOrientation = targetOrientation,
                    cameraMode = nextMode,
                    cameraBounds = null,
                    cameraCommand = CameraCommand(
                        lat = displayPt.lat,
                        lon = displayPt.lon,
                        zoom = if (isNav) smoothedNavZoom else 16.0,
                        tilt = tilt,
                        bearing = bearing,
                        isContinuousFollow = false
                    ),
                    activeNav = it.activeNav?.copy(followCamera = true)
                )
            }
        } else {
            showBanner(
                if (state.language == AppLanguage.TURKISH)
                    "GPS konumu bekleniyor…" else "Waiting for GPS fix…"
            )
        }
    }

    fun toggleMapOrientation() {
        val state = _uiState.value
        val nextOrientation = if (state.mapOrientation == MapOrientationMode.NORTH_UP) {
            MapOrientationMode.HEADING_UP
        } else {
            MapOrientationMode.NORTH_UP
        }
        val nextCamMode = if (nextOrientation == MapOrientationMode.HEADING_UP) {
            CameraMode.FOLLOW_HEADING_UP
        } else {
            CameraMode.FOLLOW_NORTH_UP
        }
        val displayPt = state.resolvedDisplayPuckPoint ?: lastMapCenter
        val heading = state.resolvedUserHeadingDeg ?: smoothedNavBearing
        val bearing = resolveCameraBearing(nextOrientation, heading)
        val isNav = state.activeNav != null
        val tilt = if (state.effectiveMapLayer == MapLayerType.VECTOR_3D) {
            when {
                isNav && nextOrientation == MapOrientationMode.HEADING_UP -> 56.0
                isNav -> 0.0 // Flat North-Up overview when user explicitly picks North-Up in nav
                else -> 0.0
            }
        } else 0.0

        _uiState.update {
            it.copy(
                mapOrientation = nextOrientation,
                cameraMode = nextCamMode,
                cameraBounds = null,
                activeNav = it.activeNav?.copy(followCamera = true),
                cameraCommand = CameraCommand(
                    lat = displayPt.lat,
                    lon = displayPt.lon,
                    zoom = if (isNav) smoothedNavZoom else 15.6,
                    tilt = tilt,
                    bearing = bearing,
                    isContinuousFollow = false
                )
            )
        }
    }

    fun toggle2d3d() {
        val state = _uiState.value
        val next = if (state.mapLayer == MapLayerType.VECTOR_3D) {
            MapLayerType.VECTOR_2D
        } else {
            MapLayerType.VECTOR_3D
        }
        prefs.mapLayer = next
        val effectiveNext = if (state.batterySaverEnabled && next == MapLayerType.VECTOR_3D) MapLayerType.VECTOR_2D else next
        val displayPt = state.resolvedDisplayPuckPoint ?: lastMapCenter
        val heading = state.resolvedUserHeadingDeg ?: smoothedNavBearing
        val bearing = resolveCameraBearing(state.mapOrientation, heading)
        val isNav = state.activeNav != null
        _uiState.update {
            it.copy(
                mapLayer = next,
                cameraBounds = null,
                cameraCommand = CameraCommand(
                    lat = displayPt.lat,
                    lon = displayPt.lon,
                    zoom = if (isNav) smoothedNavZoom else 15.6,
                    tilt = if (effectiveNext == MapLayerType.VECTOR_3D) (if (isNav) 56.0 else 42.0) else 0.0,
                    bearing = bearing,
                    isContinuousFollow = false
                )
            )
        }
    }

    fun showRouteOverview() {
        val route = _uiState.value.activeNav?.route ?: _uiState.value.routePreview.selectedRoute ?: return
        if (route.geometry.size < 2) return
        _uiState.update {
            it.copy(
                cameraMode = CameraMode.ROUTE_OVERVIEW,
                activeNav = it.activeNav?.copy(followCamera = false),
                cameraCommand = null,
                cameraBounds = CameraBoundsCommand(route.geometry)
            )
        }
    }

    fun onUserDraggedMap() {
        _uiState.update { state ->
            state.copy(
                cameraMode = CameraMode.FREE_PAN,
                activeNav = state.activeNav?.copy(followCamera = false)
            )
        }
    }

    fun setShowLayersSheet(visible: Boolean) {
        _uiState.update { it.copy(showLayersSheet = visible, showMenuSheet = if (visible) false else it.showMenuSheet) }
    }

    fun setShowMenuSheet(visible: Boolean) {
        _uiState.update { it.copy(showMenuSheet = visible, showLayersSheet = if (visible) false else it.showLayersSheet) }
    }

    fun showSearchResultsOnMap() {
        val results = _uiState.value.searchResults
        if (results.isEmpty()) return
        val pts = results.take(15).map { GeoPoint(it.lat, it.lon) }
        _uiState.update {
            it.copy(
                sheetMode = MainSheetMode.EXPLORE,
                showSearchPinsOnMap = true,
                cameraMode = CameraMode.FREE_PAN,
                cameraBounds = if (pts.size >= 2) CameraBoundsCommand(pts) else it.cameraBounds,
                cameraCommand = if (pts.size == 1) CameraCommand(pts[0].lat, pts[0].lon, zoom = 15.5) else it.cameraCommand
            )
        }
    }

    fun clearSearchPinsOnMap() {
        _uiState.update {
            it.copy(
                showSearchPinsOnMap = false,
                activeCategory = null,
                searchResults = emptyList(),
                alongRouteResults = emptyList(),
                isAlongRouteSearch = false,
                searchStatus = SearchUiStatus.IDLE,
                searchQuery = ""
            )
        }
    }

    fun onEmptyMapTap() {
        if (_uiState.value.showLayersSheet) {
            _uiState.update { it.copy(showLayersSheet = false) }
        }
    }

    fun onMapPoiTap(poiName: String?, lat: Double, lon: Double) {
        viewModelScope.launch {
            val reverse = if (_uiState.value.isOnline) {
                app.searchRepository.reverseGeocode(lat, lon, _uiState.value.language)
            } else null
            val anchor = _uiState.value.gpsFix?.let { GeoPoint(it.lat, it.lon) }
            val resolvedName = poiName?.takeIf { it.isNotBlank() }
                ?: reverse?.name
                ?: if (_uiState.value.language == AppLanguage.TURKISH) "İşaretlenen Konum" else "Dropped Pin"
            val place = PlaceResult(
                id = "tap_${(lat * 1e5).toInt()}_${(lon * 1e5).toInt()}",
                name = resolvedName,
                address = reverse?.address ?: String.format(Locale.US, "%.5f, %.5f", lat, lon),
                lat = lat,
                lon = lon,
                category = reverse?.category.orEmpty(),
                openingHours = reverse?.openingHours,
                phone = reverse?.phone,
                website = reverse?.website,
                distanceMeters = anchor?.let { GeoMath.distanceMeters(it.lat, it.lon, lat, lon) },
                isOffline = !_uiState.value.isOnline
            )
            selectPlace(place, addToRecents = false)
        }
    }

    /**
     * F18: Searches forward along the active route corridor (NOT just radial around GPS),
     * keeping active destination untouched (F03) and honestly separating corridor matches vs nearby places.
     */
    fun searchAlongRoute(category: PoiCategory) {
        val nav = _uiState.value.activeNav ?: return
        val geom = nav.route.geometry
        if (geom.size < 2) return
        val cumDist = cacheRouteCumDist(nav.route)
        val curIdx = nav.lastShapeIndex.coerceIn(0, geom.lastIndex)

        // Sample up to 3 forward anchors along remaining route (e.g. 2km, 8km, 20km ahead or midpoint)
        val remSpan = (geom.lastIndex - curIdx).coerceAtLeast(1)
        val anchors = listOf(
            geom[(curIdx + (remSpan * 0.15).toInt()).coerceIn(curIdx, geom.lastIndex)],
            geom[(curIdx + (remSpan * 0.45).toInt()).coerceIn(curIdx, geom.lastIndex)]
        ).distinct()

        searchJob?.cancel()
        val reqId = ++searchRequestSeq
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeCategory = category,
                    isSearching = true,
                    isAlongRouteSearch = true,
                    alongRouteResults = emptyList(),
                    searchResults = emptyList(),
                    searchStatus = SearchUiStatus.SEARCHING,
                    sheetMode = MainSheetMode.SEARCH,
                    searchQuery = if (it.language == AppLanguage.TURKISH) category.trLabel else category.enLabel
                )
            }
            val gathered = ArrayList<PlaceResult>()
            for (anchor in anchors) {
                val hits = app.searchRepository.searchNearbyCategory(
                    category = category,
                    center = anchor,
                    radiusMeters = 3500,
                    isOnline = _uiState.value.isOnline
                )
                gathered.addAll(hits)
            }
            if (reqId != searchRequestSeq) return@launch

            val deduped = gathered.distinctBy { "${it.name.lowercase()}_${(it.lat * 1000).toInt()}_${(it.lon * 1000).toInt()}" }
            val corridorOffset = if (nav.routeOptions.mode == TransportMode.DRIVE) 600.0 else 250.0
            val ranked = GeoMath.filterAndRankAlongRoutePlaces(
                candidates = deduped,
                route = geom,
                cumDist = cumDist,
                currentShapeIndex = curIdx,
                currentDistanceAlongMeters = nav.distanceAlongRouteMeters,
                maxCorridorOffsetMeters = corridorOffset
            )
            _uiState.update {
                it.copy(
                    isSearching = false,
                    alongRouteResults = ranked,
                    searchResults = ranked.map { ar -> ar.place },
                    searchStatus = if (ranked.isEmpty()) SearchUiStatus.NO_RESULTS else SearchUiStatus.RESULTS
                )
            }
        }
    }

    // --- Sheet & Back Navigation (F03 preserves active trip!) ---

    fun openSheet(mode: MainSheetMode) {
        _uiState.update {
            it.copy(
                sheetMode = mode,
                showLayersSheet = false,
                showMenuSheet = false,
                isPickingOrigin = if (mode != MainSheetMode.SEARCH) false else it.isPickingOrigin
            )
        }
    }

    fun openFreshSearch() {
        searchJob?.cancel()
        searchRequestSeq++
        _uiState.update {
            it.copy(
                sheetMode = MainSheetMode.SEARCH,
                showLayersSheet = false,
                showMenuSheet = false,
                showSearchPinsOnMap = false,
                isPickingOrigin = false,
                isAlongRouteSearch = false,
                alongRouteResults = emptyList(),
                searchQuery = "",
                searchResults = emptyList(),
                searchStatus = SearchUiStatus.IDLE,
                activeCategory = null,
                isSearching = false
            )
        }
    }

    fun closeSearchToExplore() {
        searchJob?.cancel()
        searchRequestSeq++
        val s = _uiState.value
        val targetSheet = when {
            s.isPickingOrigin -> MainSheetMode.ROUTE_PREVIEW
            s.activeNav != null -> MainSheetMode.ACTIVE_NAV // F03: Return to active trip intact!
            else -> MainSheetMode.EXPLORE
        }
        _uiState.update {
            it.copy(
                sheetMode = targetSheet,
                isPickingOrigin = false,
                isAlongRouteSearch = false,
                alongRouteResults = emptyList(),
                isSearching = false,
                searchStatus = if (it.showSearchPinsOnMap) it.searchStatus else SearchUiStatus.IDLE,
                searchQuery = if (it.showSearchPinsOnMap) it.searchQuery else "",
                searchResults = if (it.showSearchPinsOnMap) it.searchResults else emptyList(),
                activeCategory = if (it.showSearchPinsOnMap) it.activeCategory else null
            )
        }
    }

    /**
     * F03: Closing PlaceDetail ONLY clears inspectedPlace — NEVER wipes activeNav or routePreview stops!
     */
    fun closePlaceDetail() {
        _uiState.update {
            it.copy(
                sheetMode = if (it.activeNav != null) MainSheetMode.ACTIVE_NAV else MainSheetMode.EXPLORE,
                inspectedPlace = null,
                searchQuery = if (it.showSearchPinsOnMap) it.searchQuery else "",
                searchResults = if (it.showSearchPinsOnMap) it.searchResults else emptyList()
            )
        }
    }

    fun handleBackNavigation(): Boolean {
        val s = _uiState.value
        if (s.showManualParkPicker) {
            _uiState.update { it.copy(showManualParkPicker = false) }
            return true
        }
        if (s.showMenuSheet) {
            _uiState.update { it.copy(showMenuSheet = false) }
            return true
        }
        if (s.showLayersSheet) {
            _uiState.update { it.copy(showLayersSheet = false) }
            return true
        }
        return when (s.sheetMode) {
            MainSheetMode.ACTIVE_NAV -> {
                // F03: If user panned away, recenter first; otherwise require explicit End tap or confirm dialog
                if (s.activeNav?.followCamera == false) {
                    recenterOnUser()
                }
                true
            }
            MainSheetMode.ROUTE_PREVIEW -> {
                routeJob?.cancel()
                routeRequestSeq++
                _uiState.update { state ->
                    when {
                        state.inspectedPlace != null -> state.copy(
                            sheetMode = MainSheetMode.PLACE_DETAIL,
                            routePreview = state.routePreview.copy(loadState = RoutePreviewLoadState.Idle)
                        )
                        state.activeNav != null -> state.copy(
                            sheetMode = MainSheetMode.ACTIVE_NAV,
                            routePreview = RoutePreviewState()
                        )
                        else -> state.copy(
                            sheetMode = MainSheetMode.EXPLORE,
                            routePreview = RoutePreviewState()
                        )
                    }
                }
                true
            }
            MainSheetMode.PLACE_DETAIL -> {
                closePlaceDetail()
                true
            }
            MainSheetMode.SEARCH -> {
                closeSearchToExplore()
                true
            }
            MainSheetMode.SETTINGS, MainSheetMode.OFFLINE_MAPS, MainSheetMode.SAVED_HUB -> {
                _uiState.update {
                    it.copy(sheetMode = if (it.activeNav != null) MainSheetMode.ACTIVE_NAV else MainSheetMode.EXPLORE)
                }
                true
            }
            MainSheetMode.EXPLORE -> {
                if (s.showSearchPinsOnMap) {
                    clearSearchPinsOnMap()
                    true
                } else {
                    false
                }
            }
        }
    }

    // --- Origin & Stop Manipulation (F03, F04, F10) ---

    fun openOriginPicker() {
        searchJob?.cancel()
        searchRequestSeq++
        _uiState.update {
            it.copy(
                isPickingOrigin = true,
                isAlongRouteSearch = false,
                sheetMode = MainSheetMode.SEARCH,
                searchQuery = "",
                searchResults = emptyList(),
                searchStatus = SearchUiStatus.IDLE,
                activeCategory = null,
                isSearching = false
            )
        }
    }

    fun clearCustomOrigin() {
        val dest = _uiState.value.routePreview.destination
        _uiState.update { it.copy(routePreview = it.routePreview.copy(customOrigin = null)) }
        if (dest != null) calculateRouteTo(dest, customOrigin = null)
    }

    fun swapRouteOriginAndDestination() {
        val dest = _uiState.value.routePreview.destination ?: return
        val currentOrigin = _uiState.value.routePreview.customOrigin ?: _uiState.value.gpsFix?.let {
            PlaceResult(
                id = "gps_origin",
                name = if (_uiState.value.language == AppLanguage.TURKISH) "Konumunuz" else "Your Location",
                address = "",
                lat = it.lat,
                lon = it.lon
            )
        } ?: PlaceResult(
            id = "center_origin",
            name = if (_uiState.value.language == AppLanguage.TURKISH) "Harita Merkezi" else "Map Center",
            address = "",
            lat = lastMapCenter.lat,
            lon = lastMapCenter.lon
        )
        _uiState.update {
            it.copy(
                routePreview = it.routePreview.copy(
                    customOrigin = dest,
                    destination = currentOrigin
                )
            )
        }
        calculateRouteTo(destination = currentOrigin, customOrigin = dest)
    }

    /**
     * F03 / F10: When active navigation is running (A -> B), adding POI C inserts C into activeNav.stops
     * producing A -> C -> B WITHOUT replacing destination B!
     * When in Route Preview, appends C to routePreview.stops and recalculates preview.
     */
    fun addStopToRoute(stop: PlaceResult) {
        val active = _uiState.value.activeNav
        if (active != null && _uiState.value.sheetMode != MainSheetMode.ROUTE_PREVIEW) {
            val newStop = TripStop(id = "stop_${UUID.randomUUID()}", place = stop, visited = false)
            val updatedStops = active.stops + newStop
            _uiState.update {
                it.copy(
                    activeNav = active.copy(stops = updatedStops, isRecalculating = true),
                    inspectedPlace = null,
                    isAlongRouteSearch = false,
                    alongRouteResults = emptyList(),
                    sheetMode = MainSheetMode.ACTIVE_NAV
                )
            }
            val fix = _uiState.value.gpsFix
            if (fix != null) {
                recalculateActiveRoute(fix, announce = false)
            } else {
                // Recompute from current route position if GPS momentarily unavailable
                val fallbackPt = active.route.geometry.getOrNull(active.lastShapeIndex) ?: active.route.geometry.first()
                recalculateActiveRouteFromPoint(fallbackPt, announce = false)
            }
            showBanner(
                if (_uiState.value.language == AppLanguage.TURKISH)
                    "\"${stop.name}\" ara durak olarak eklendi (hedef korundu)"
                else
                    "Added \"${stop.name}\" as a stop (destination preserved)"
            )
            return
        }

        val currentPreview = _uiState.value.routePreview
        val dest = currentPreview.destination
        if (dest != null && dest.id != stop.id) {
            val nextStops = currentPreview.stops + stop
            _uiState.update { it.copy(routePreview = currentPreview.copy(stops = nextStops)) }
            calculateRouteTo(dest, customOrigin = currentPreview.customOrigin, stops = nextStops)
        } else {
            // No active route or preview yet -> start a route preview to this place
            calculateRouteTo(stop)
        }
    }

    fun clearIntermediateStops() {
        val currentPreview = _uiState.value.routePreview
        _uiState.update { it.copy(routePreview = currentPreview.copy(stops = emptyList())) }
        currentPreview.destination?.let { dest ->
            calculateRouteTo(dest, customOrigin = currentPreview.customOrigin, stops = emptyList())
        }
    }

    fun removeIntermediateStop(index: Int) {
        val currentPreview = _uiState.value.routePreview
        if (index !in currentPreview.stops.indices) return
        val nextStops = currentPreview.stops.filterIndexed { i, _ -> i != index }
        _uiState.update { it.copy(routePreview = currentPreview.copy(stops = nextStops)) }
        currentPreview.destination?.let { dest ->
            calculateRouteTo(dest, customOrigin = currentPreview.customOrigin, stops = nextStops)
        }
    }

    fun moveIntermediateStop(index: Int, delta: Int) {
        val currentPreview = _uiState.value.routePreview
        val mutable = currentPreview.stops.toMutableList()
        val target = index + delta
        if (index !in mutable.indices || target !in mutable.indices) return
        val item = mutable.removeAt(index)
        mutable.add(target, item)
        _uiState.update { it.copy(routePreview = currentPreview.copy(stops = mutable)) }
        currentPreview.destination?.let { dest ->
            calculateRouteTo(dest, customOrigin = currentPreview.customOrigin, stops = mutable)
        }
    }

    // --- Progressive Search (F17) ---

    fun updateSearchQuery(query: String) {
        _uiState.update {
            it.copy(
                searchQuery = query,
                activeCategory = null,
                isAlongRouteSearch = false,
                alongRouteResults = emptyList()
            )
        }
        searchJob?.cancel()
        val reqId = ++searchRequestSeq
        if (query.trim().length < 2) {
            _uiState.update {
                it.copy(
                    searchResults = emptyList(),
                    isSearching = false,
                    searchStatus = SearchUiStatus.IDLE
                )
            }
            return
        }
        val instantLocal = matchLocalSavedAndRecent(query)
        if (instantLocal.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    searchResults = instantLocal,
                    searchStatus = SearchUiStatus.SEARCHING
                )
            }
        }
        searchJob = viewModelScope.launch {
            delay(220L)
            executeSearchProgressive(query, reqId)
        }
    }

    fun submitSearch(query: String = _uiState.value.searchQuery) {
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        val reqId = ++searchRequestSeq
        searchJob = viewModelScope.launch {
            executeSearchProgressive(trimmed, reqId)
        }
    }

    private fun matchLocalSavedAndRecent(query: String): List<PlaceResult> {
        val folded = SearchRepository.foldTurkish(query)
        if (folded.length < 2) return emptyList()
        val anchor = _uiState.value.gpsFix?.let { GeoPoint(it.lat, it.lon) } ?: lastMapCenter
        val savedHits = savedPlaces.value.mapNotNull { sp ->
            val hay = SearchRepository.foldTurkish("${sp.name} ${sp.address}")
            if (hay.contains(folded)) {
                PlaceResult(
                    id = "saved_${sp.type}_${sp.id}",
                    name = sp.name,
                    address = sp.address,
                    lat = sp.lat,
                    lon = sp.lon,
                    category = sp.category.ifBlank { sp.type },
                    distanceMeters = GeoMath.distanceMeters(anchor.lat, anchor.lon, sp.lat, sp.lon)
                )
            } else null
        }
        val recentHits = recentSearches.value.mapNotNull { rec ->
            val hay = SearchRepository.foldTurkish("${rec.placeName} ${rec.address}")
            if (hay.contains(folded)) {
                PlaceResult(
                    id = "rec_${rec.lat}_${rec.lon}",
                    name = rec.placeName,
                    address = rec.address,
                    lat = rec.lat,
                    lon = rec.lon,
                    distanceMeters = GeoMath.distanceMeters(anchor.lat, anchor.lon, rec.lat, rec.lon)
                )
            } else null
        }
        return (savedHits + recentHits).distinctBy { it.id }.take(5)
    }

    private suspend fun executeSearchProgressive(query: String, requestId: Long) {
        if (requestId != searchRequestSeq) return
        _uiState.update {
            it.copy(
                isSearching = true,
                searchStatus = SearchUiStatus.SEARCHING,
                sheetMode = MainSheetMode.SEARCH
            )
        }
        val userGps = _uiState.value.gpsFix?.let { GeoPoint(it.lat, it.lon) }
        val localSaved = matchLocalSavedAndRecent(query)

        try {
            app.searchRepository.searchProgressive(
                query = query,
                near = userGps,
                language = _uiState.value.language,
                isOnline = _uiState.value.isOnline,
                mapCenter = lastMapCenter
            ).collect { batch ->
                // F17: Strictly discard stale emissions from superseded queries
                if (requestId != searchRequestSeq) return@collect
                val merged = SearchRepository.rankAndDedupe(
                    query = query,
                    userOrigin = userGps ?: lastMapCenter,
                    primary = batch.results,
                    secondary = localSaved
                )
                val nextStatus = when {
                    !batch.isComplete -> SearchUiStatus.SEARCHING
                    merged.isNotEmpty() -> SearchUiStatus.RESULTS
                    batch.hadOnlineError -> SearchUiStatus.NETWORK_ERROR
                    else -> SearchUiStatus.NO_RESULTS
                }
                _uiState.update {
                    if (requestId != searchRequestSeq) it
                    else it.copy(
                        isSearching = !batch.isComplete,
                        searchResults = merged,
                        searchStatus = nextStatus
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (requestId == searchRequestSeq) {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        searchStatus = if (it.searchResults.isEmpty()) SearchUiStatus.NETWORK_ERROR else SearchUiStatus.RESULTS
                    )
                }
            }
        }
    }

    fun searchNearbyCategory(category: PoiCategory) {
        searchJob?.cancel()
        val reqId = ++searchRequestSeq
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeCategory = category,
                    isSearching = true,
                    isAlongRouteSearch = false,
                    alongRouteResults = emptyList(),
                    searchStatus = SearchUiStatus.SEARCHING,
                    showSearchPinsOnMap = true,
                    sheetMode = MainSheetMode.EXPLORE,
                    searchQuery = if (it.language == AppLanguage.TURKISH) category.trLabel else category.enLabel
                )
            }
            val center = lastMapCenter
            val results = app.searchRepository.searchNearbyCategory(
                category = category,
                center = center,
                radiusMeters = 4500,
                isOnline = _uiState.value.isOnline
            )
            if (reqId != searchRequestSeq) return@launch
            val pts = results.take(15).map { GeoPoint(it.lat, it.lon) }
            _uiState.update {
                it.copy(
                    isSearching = false,
                    searchResults = results,
                    searchStatus = if (results.isEmpty()) SearchUiStatus.NO_RESULTS else SearchUiStatus.RESULTS,
                    showSearchPinsOnMap = results.isNotEmpty(),
                    cameraBounds = if (pts.size >= 2) CameraBoundsCommand(pts) else it.cameraBounds
                )
            }
            if (results.isEmpty()) {
                showBanner(
                    if (_uiState.value.language == AppLanguage.TURKISH)
                        "Bu alanda eşleşen ${category.trLabel.lowercase()} bulunamadı"
                    else
                        "No ${category.enLabel.lowercase()} found in this area"
                )
            }
        }
    }

    /**
     * F03: Selecting/inspecting a place sets ONLY inspectedPlace (never mutates activeNav.destination!).
     */
    fun selectPlace(place: PlaceResult, addToRecents: Boolean = true) {
        if (_uiState.value.isPickingOrigin) {
            val dest = _uiState.value.routePreview.destination
            _uiState.update {
                it.copy(
                    routePreview = it.routePreview.copy(customOrigin = place),
                    isPickingOrigin = false
                )
            }
            if (dest != null) {
                calculateRouteTo(destination = dest, customOrigin = place)
            } else {
                _uiState.update {
                    it.copy(sheetMode = if (it.activeNav != null) MainSheetMode.ACTIVE_NAV else MainSheetMode.EXPLORE)
                }
            }
            return
        }

        if (addToRecents) {
            viewModelScope.launch {
                dao.upsertRecentSearch(
                    RecentSearchEntity(
                        query = place.name,
                        placeName = place.name,
                        address = place.address,
                        lat = place.lat,
                        lon = place.lon
                    )
                )
            }
        }
        val tilt = if (_uiState.value.effectiveMapLayer == MapLayerType.VECTOR_3D) 42.0 else 0.0
        _uiState.update {
            it.copy(
                inspectedPlace = place,
                sheetMode = MainSheetMode.PLACE_DETAIL,
                showLayersSheet = false,
                isAlongRouteSearch = false,
                searchQuery = if (it.showSearchPinsOnMap) it.searchQuery else "",
                searchResults = if (it.showSearchPinsOnMap) it.searchResults else emptyList(),
                isSearching = false,
                cameraMode = CameraMode.FREE_PAN,
                cameraBounds = null,
                cameraCommand = CameraCommand(place.lat, place.lon, zoom = 16.2, tilt = tilt, isContinuousFollow = false)
            )
        }
    }

    fun saveCustomNamedPlace(place: PlaceResult, customName: String) {
        val cleanName = customName.trim()
        if (cleanName.isEmpty()) return
        val updated = place.copy(
            id = "custom_${(place.lat * 1e5).toInt()}_${(place.lon * 1e5).toInt()}_${cleanName.hashCode()}",
            name = cleanName
        )
        viewModelScope.launch {
            dao.upsertSavedPlace(
                SavedPlaceEntity(
                    id = updated.id,
                    label = updated.name,
                    type = "FAVORITE",
                    name = updated.name,
                    address = updated.address,
                    lat = updated.lat,
                    lon = updated.lon,
                    category = updated.category.ifBlank { "Özel Yer" }
                )
            )
        }
        _uiState.update { it.copy(inspectedPlace = updated) }
        showBanner(
            if (_uiState.value.language == AppLanguage.TURKISH)
                "\"$cleanName\" kaydedildi — artık aramada anında çıkar"
            else
                "\"$cleanName\" saved — searchable anytime"
        )
    }

    fun startDirectNavigationTo(destination: PlaceResult) {
        calculateRouteInternalAsync(
            destination = destination,
            customOrigin = null,
            stops = emptyList(),
            optionsOverride = null,
            autoStartNav = true
        )
    }

    fun onMapLongPress(lat: Double, lon: Double) {
        viewModelScope.launch {
            val reverse = if (_uiState.value.isOnline) {
                app.searchRepository.reverseGeocode(lat, lon, _uiState.value.language)
            } else null

            val place = reverse ?: PlaceResult(
                id = "pin_${(lat * 1e5).toInt()}_${(lon * 1e5).toInt()}",
                name = if (_uiState.value.language == AppLanguage.TURKISH) "İşaretlenen Konum" else "Dropped Pin",
                address = String.format(Locale.US, "%.5f, %.5f", lat, lon),
                lat = lat,
                lon = lon,
                isOffline = !_uiState.value.isOnline
            )
            selectPlace(place, addToRecents = false)
        }
    }

    fun handleGeoUri(uriString: String) {
        GeoMath.parseCoordinates(uriString)?.let { pt ->
            onMapLongPress(pt.lat, pt.lon)
        }
    }

    // --- Race-Safe Route Calculation (F04) ---

    fun calculateRouteTo(
        destination: PlaceResult,
        customOrigin: PlaceResult? = _uiState.value.routePreview.customOrigin,
        stops: List<PlaceResult> = _uiState.value.routePreview.stops,
        optionsOverride: RouteOptions? = null
    ) {
        calculateRouteInternalAsync(
            destination = destination,
            customOrigin = customOrigin,
            stops = stops,
            optionsOverride = optionsOverride,
            autoStartNav = false
        )
    }

    fun retryPreviewRoute() {
        val preview = _uiState.value.routePreview
        val dest = preview.destination ?: return
        calculateRouteTo(dest, customOrigin = preview.customOrigin, stops = preview.stops)
    }

    private fun calculateRouteInternalAsync(
        destination: PlaceResult,
        customOrigin: PlaceResult?,
        stops: List<PlaceResult>,
        optionsOverride: RouteOptions?,
        autoStartNav: Boolean
    ) {
        // F04: Cancel any superseded route calculation immediately
        routeJob?.cancel()
        val requestId = ++routeRequestSeq

        val effectiveOptions = optionsOverride ?: _uiState.value.routeOptions
        val origin = customOrigin ?: _uiState.value.gpsFix?.let {
            PlaceResult(
                id = "gps_origin",
                name = if (_uiState.value.language == AppLanguage.TURKISH) "Konumunuz" else "Your Location",
                address = "",
                lat = it.lat,
                lon = it.lon
            )
        } ?: PlaceResult(
            id = "center_origin",
            name = if (_uiState.value.language == AppLanguage.TURKISH) "Harita Merkezi" else "Map Center",
            address = "",
            lat = lastMapCenter.lat,
            lon = lastMapCenter.lon
        )

        val signature = RouteRequestSignature(
            originLat = origin.lat,
            originLon = origin.lon,
            destinationId = destination.id,
            destinationLat = destination.lat,
            destinationLon = destination.lon,
            stopIds = stops.map { it.id },
            options = effectiveOptions
        )

        val waypoints = buildList {
            add(origin)
            addAll(stops)
            add(destination)
        }

        // F04: Immediately replace preview state with Loading (clears any stale previous route!)
        _uiState.update {
            it.copy(
                routeOptions = effectiveOptions,
                routePreview = RoutePreviewState(
                    customOrigin = customOrigin,
                    destination = destination,
                    stops = stops,
                    loadState = RoutePreviewLoadState.Loading(requestId, signature)
                ),
                showSearchPinsOnMap = false,
                sheetMode = MainSheetMode.ROUTE_PREVIEW
            )
        }

        routeJob = viewModelScope.launch {
            val routes = try {
                app.routingRepository.calculateRoutes(
                    waypoints = waypoints,
                    options = effectiveOptions,
                    language = _uiState.value.language,
                    isOnline = _uiState.value.isOnline
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }

            // F04: Discard late/superseded results
            if (requestId != routeRequestSeq) return@launch

            if (routes.isEmpty()) {
                val isTransit = effectiveOptions.mode == TransportMode.TRANSIT
                val errMsg = if (_uiState.value.language == AppLanguage.TURKISH) {
                    when {
                        isTransit && !_uiState.value.isOnline ->
                            "Otobüs / toplu taşıma hatları için internet bağlantısı gereklidir."
                        isTransit ->
                            "Bu güzergâh için kayıtlı otobüs / toplu taşıma hattı bulunamadı."
                        !_uiState.value.isOnline ->
                            "Çevrim dışı rota hesaplanamadı. Bu şehir için doğrulanmış harita ve yol ağı paketini indirin."
                        else ->
                            "Rota hesaplanamadı. Bağlantınızı veya seçili durakları kontrol edip tekrar deneyin."
                    }
                } else {
                    when {
                        isTransit && !_uiState.value.isOnline ->
                            "Internet connection is required for bus / public transit schedules."
                        isTransit ->
                            "No public transit / bus route found for this corridor."
                        !_uiState.value.isOnline ->
                            "Offline route unavailable. Download a verified city map & road network pack."
                        else ->
                            "Could not calculate route. Check connection or stops and try again."
                    }
                }
                _uiState.update {
                    if (requestId != routeRequestSeq) it
                    else it.copy(
                        routePreview = it.routePreview.copy(
                            loadState = RoutePreviewLoadState.Error(requestId, signature, errMsg)
                        )
                    )
                }
                showBanner(errMsg)
            } else {
                val primary = routes.first()
                val fitPoints = buildList {
                    addAll(primary.geometry)
                    waypoints.forEach { add(GeoPoint(it.lat, it.lon)) }
                }
                _uiState.update {
                    if (requestId != routeRequestSeq) it
                    else it.copy(
                        routePreview = it.routePreview.copy(
                            loadState = RoutePreviewLoadState.Success(requestId, signature, routes, selectedIndex = 0)
                        ),
                        cameraMode = CameraMode.ROUTE_OVERVIEW,
                        cameraCommand = null,
                        cameraBounds = if (fitPoints.size >= 2) CameraBoundsCommand(fitPoints) else it.cameraBounds
                    )
                }
                if (autoStartNav) {
                    startActiveNavigation()
                }
            }
        }
    }

    fun selectRouteIndex(index: Int) {
        val state = _uiState.value
        if (state.sheetMode == MainSheetMode.ROUTE_PREVIEW) {
            val success = state.routePreview.loadState as? RoutePreviewLoadState.Success ?: return
            if (index !in success.routes.indices) return
            val chosen = success.routes[index]
            val fitPoints = buildList {
                addAll(chosen.geometry)
                chosen.waypoints.forEach { add(GeoPoint(it.lat, it.lon)) }
            }
            _uiState.update {
                it.copy(
                    routePreview = it.routePreview.copy(
                        loadState = success.copy(selectedIndex = index)
                    ),
                    cameraCommand = null,
                    cameraBounds = if (fitPoints.size >= 2) CameraBoundsCommand(fitPoints) else it.cameraBounds
                )
            }
            return
        }

        // Hot-swap alternative route during Active Navigation while preserving destination & stops (F03/F10)
        val active = state.activeNav ?: return
        if (index !in active.alternativeRoutes.indices) return
        val newRoute = active.alternativeRoutes[index]
        cacheRouteCumDist(newRoute)
        app.voiceNavigator.announcementGate.reset()
        val reboundStops = NavigationProgressEngine.bindStopsToRoute(active.stops, newRoute)
        val updatedActive = active.copy(
            route = newRoute,
            selectedRouteIndex = index,
            stops = reboundStops,
            currentManeuverIndex = 0,
            lastShapeIndex = 0,
            distanceAlongRouteMeters = 0.0,
            remainingDistanceMeters = newRoute.distanceMeters,
            remainingDurationSeconds = newRoute.durationSeconds
        )
        _uiState.update { it.copy(activeNav = updatedActive) }
        app.navigationSession.startOrUpdateTrip(updatedActive.toSnapshot(), forcePersist = true)
    }

    fun updateRouteOptions(transform: (RouteOptions) -> RouteOptions) {
        val next = transform(_uiState.value.routeOptions)
        prefs.avoidTolls = next.avoidTolls
        prefs.avoidHighways = next.avoidHighways
        prefs.avoidFerries = next.avoidFerries
        prefs.trafficRoutingEnabled = next.useLiveTraffic
        _uiState.update {
            it.copy(
                routeOptions = next,
                trafficRoutingEnabled = next.useLiveTraffic
            )
        }
        if (_uiState.value.sheetMode == MainSheetMode.ROUTE_PREVIEW) {
            val preview = _uiState.value.routePreview
            preview.destination?.let { dest ->
                calculateRouteTo(dest, customOrigin = preview.customOrigin, stops = preview.stops, optionsOverride = next)
            }
        }
    }

    /**
     * F04 / F05 / F10 / F21: Starts active navigation ONLY from a verified matching Preview Success
     * and only when Fine Location permission & GPS are active.
     */
    fun startActiveNavigation(): Boolean {
        val state = _uiState.value
        val tr = state.language == AppLanguage.TURKISH
        when (state.locationState) {
            LocationState.NO_PERMISSION -> {
                showBanner(if (tr) "Navigasyon için tam konum izni verin" else "Grant precise location permission for navigation")
                return false
            }
            LocationState.COARSE_ONLY -> {
                showBanner(if (tr) "Adım adım navigasyon için 'Tam Konum' izni gereklidir" else "Precise location permission is required for turn-by-turn navigation")
                return false
            }
            LocationState.GPS_DISABLED -> {
                showBanner(if (tr) "Navigasyon için cihazın konumunu (GPS) açın" else "Turn on device location (GPS) to start navigation")
                return false
            }
            else -> Unit
        }

        // F04: Refuse to launch from Loading/Error/Idle or mismatched stale route
        val success = state.routePreview.loadState as? RoutePreviewLoadState.Success ?: return false
        val destination = state.routePreview.destination ?: return false
        if (success.signature.destinationId != destination.id) return false
        val route = success.routes.getOrNull(success.selectedIndex) ?: return false

        app.voiceNavigator.announcementGate.reset()
        offRouteStrikeCount = 0
        lastNavFix = state.gpsFix
        smoothedNavZoom = NavigationProgressEngine.computeSmoothNavZoom(
            speedKmh = state.gpsFix?.speedKmh,
            previousZoom = null,
            distanceToNextManeuverMeters = route.maneuvers.firstOrNull()?.lengthMeters
        )
        cacheRouteCumDist(route)

        val initialStops = NavigationProgressEngine.bindStopsToRoute(
            stops = state.routePreview.stops.map { TripStop(id = "stop_${UUID.randomUUID()}", place = it) },
            route = route
        )

        val firstManeuver = route.maneuvers.firstOrNull()
        val originPt = state.gpsFix?.let { GeoPoint(it.lat, it.lon) } ?: route.geometry.first()
        // Google Maps: ALWAYS launch active navigation in HEADING_UP (road straight up!) aligned to the starting route direction
        val routeStartBearing = NavigationProgressEngine.routeBearingAt(route.geometry, 0)
            ?: state.gpsFix?.bearing?.toDouble()
            ?: 0.0
        val initialBearing = if (state.gpsFix != null &&
            !state.gpsFix.isCached &&
            (state.gpsFix.speedKmh ?: 0f) >= HeadingResolver.MIN_GPS_COURSE_SPEED_KMH &&
            state.gpsFix.bearing != null &&
            kotlin.math.abs(HeadingResolver.shortestAngleDelta(state.gpsFix.bearing, routeStartBearing.toFloat())) <= 70f
        ) {
            HeadingResolver.smoothAzimuth(routeStartBearing.toFloat(), state.gpsFix.bearing, alpha = 0.35f, deadbandDeg = 0f).toDouble()
        } else {
            routeStartBearing
        }
        smoothedNavBearing = initialBearing.toFloat()

        val navState = ActiveNavState(
            tripId = UUID.randomUUID().toString(),
            destination = destination,
            stops = initialStops,
            route = route,
            alternativeRoutes = success.routes,
            selectedRouteIndex = success.selectedIndex,
            routeOptions = state.routeOptions,
            currentManeuverIndex = 0,
            lastShapeIndex = 0,
            distanceAlongRouteMeters = 0.0,
            distanceToNextManeuverMeters = firstManeuver?.lengthMeters ?: route.distanceMeters,
            remainingDistanceMeters = route.distanceMeters,
            remainingDurationSeconds = route.durationSeconds,
            currentSpeedKmh = state.gpsFix?.takeIf { !it.isCached }?.speedKmh?.toInt(),
            speedLimitKmh = if (state.routeOptions.mode == TransportMode.DRIVE) firstManeuver?.speedLimitKmh else null,
            displayPoint = originPt,
            drivingHeadingDeg = initialBearing.toFloat()
        )

        _uiState.update {
            it.copy(
                activeNav = navState,
                inspectedPlace = null,
                sheetMode = MainSheetMode.ACTIVE_NAV,
                mapOrientation = MapOrientationMode.HEADING_UP,
                cameraMode = CameraMode.FOLLOW_HEADING_UP,
                cameraBounds = null,
                cameraCommand = CameraCommand(
                    lat = originPt.lat,
                    lon = originPt.lon,
                    zoom = smoothedNavZoom,
                    tilt = if (it.effectiveMapLayer == MapLayerType.VECTOR_3D) 56.0 else 0.0,
                    bearing = initialBearing,
                    isContinuousFollow = false
                )
            )
        }

        app.navigationSession.startOrUpdateTrip(navState.toSnapshot(), forcePersist = true)

        if (state.hasLocationPermission) {
            app.locationTracker.start(
                batterySaver = state.batterySaverEnabled,
                highFrequencyNav = true
            )
        }

        val startSpeech = firstManeuver?.verbalPreInstruction
            ?: if (tr) "Navigasyon başlatıldı" else "Navigation started"
        app.voiceNavigator.speak(startSpeech)

        NavigationForegroundService.updateNotification(
            app,
            startSpeech,
            "${GeoMath.formatDistance(route.distanceMeters, state.language, state.distanceUnit)} • ${
                GeoMath.formatDuration(route.durationSeconds, state.language)
            }"
        )
        return true
    }

    fun stopActiveNavigation() {
        rerouteJob?.cancel()
        val nav = _uiState.value.activeNav
        if (nav != null && nav.traveledMeters > 100.0) {
            val elapsedSec = ((System.currentTimeMillis() - nav.tripStartTimeMs) / 1000L).coerceAtLeast(1L)
            val avgSpeed = ((nav.traveledMeters / 1000.0) / (elapsedSec / 3600.0)).toFloat().coerceIn(0f, 250f)
            val destName = nav.destination.name
            viewModelScope.launch {
                dao.insertTripStat(
                    TripStatEntity(
                        destinationName = destName,
                        distanceMeters = nav.traveledMeters,
                        durationSeconds = elapsedSec,
                        maxSpeedKmh = nav.maxSpeedKmh,
                        avgSpeedKmh = avgSpeed,
                        mode = nav.routeOptions.mode.name
                    )
                )
            }
        }
        app.navigationSession.terminateSession(reason = "ui_stop", stopLocationCompletely = false)
        lastNavFix = null
        smoothedNavZoom = 17.5
        smoothedNavBearing = null
        offRouteStrikeCount = 0
        if (_uiState.value.hasLocationPermission && _uiState.value.isGpsEnabled) {
            app.locationTracker.start(
                batterySaver = _uiState.value.batterySaverEnabled,
                highFrequencyNav = false
            )
        }
        val returnPt = _uiState.value.gpsFix?.let { GeoPoint(it.lat, it.lon) } ?: lastMapCenter
        _uiState.update {
            it.copy(
                activeNav = null,
                routePreview = RoutePreviewState(),
                mapOrientation = MapOrientationMode.NORTH_UP,
                cameraMode = CameraMode.FOLLOW_NORTH_UP,
                cameraBounds = null,
                cameraCommand = CameraCommand(
                    lat = returnPt.lat,
                    lon = returnPt.lon,
                    zoom = 15.6,
                    tilt = 0.0,
                    bearing = 0.0,
                    isContinuousFollow = false
                ),
                sheetMode = MainSheetMode.EXPLORE
            )
        }
    }

    // --- Live GPS Processing (F02, F05, F06, F07, F10, F20, F21) ---

    private fun handleNewGpsFix(fix: GpsFix) {
        val state = _uiState.value
        val nowElapsed = SystemClock.elapsedRealtimeNanos()
        val nowMs = System.currentTimeMillis()
        val locState = LocationQualityEvaluator.classifyState(
            permissionLevel = state.permissionLevel,
            gpsEnabled = state.isGpsEnabled,
            fix = fix,
            nowElapsedNanos = nowElapsed
        )

        val shouldAutoCenter = !hasAutoCenteredOnFirstFix &&
            !fix.isCached &&
            state.sheetMode == MainSheetMode.EXPLORE &&
            state.inspectedPlace == null &&
            state.activeNav == null
        if (shouldAutoCenter) {
            hasAutoCenteredOnFirstFix = true
        }

        _uiState.update {
            it.copy(
                gpsFix = fix,
                isGpsEnabled = true,
                gpsSignalLost = locState == LocationState.WEAK_OR_STALE,
                locationState = locState,
                cameraCommand = if (shouldAutoCenter) {
                    CameraCommand(fix.lat, fix.lon, zoom = 15.6, tilt = 0.0, bearing = 0.0, isContinuousFollow = false)
                } else it.cameraCommand
            )
        }

        // F16 / F23: Opt-in local-only location history (default OFF; only record fresh accurate fixes)
        if (state.locationHistoryEnabled && locState == LocationState.RELIABLE) {
            val prev = lastFixForHistory
            if (prev == null || GeoMath.distanceMeters(prev.lat, prev.lon, fix.lat, fix.lon) > 60.0) {
                lastFixForHistory = fix
                viewModelScope.launch {
                    dao.insertLocationHistory(
                        LocationHistoryEntity(
                            lat = fix.lat,
                            lon = fix.lon,
                            speedKmh = fix.speedKmh ?: 0f,
                            accuracyMeters = fix.accuracyMeters,
                            timestamp = fix.timestampMs
                        )
                    )
                }
            }
        }

        val nav = _uiState.value.activeNav ?: return
        if (nav.hasArrived) return

        val cumDist = cacheRouteCumDist(nav.route)
        val tick = NavigationProgressEngine.evaluateTick(
            input = NavigationProgressEngine.ProgressInput(
                route = nav.route,
                mode = nav.routeOptions.mode,
                stops = nav.stops,
                currentManeuverIndex = nav.currentManeuverIndex,
                lastShapeIndex = nav.lastShapeIndex,
                distanceAlongRouteMeters = nav.distanceAlongRouteMeters,
                previousSmoothedEtaSeconds = nav.remainingDurationSeconds,
                traveledMeters = nav.traveledMeters,
                maxSpeedKmh = nav.maxSpeedKmh,
                offRouteStrikeCount = offRouteStrikeCount,
                lastRerouteMs = lastRerouteMs,
                speedAlertsEnabled = _uiState.value.speedAlertsEnabled,
                lastSpeedWarningMs = lastSpeedWarningMs,
                lastFix = lastNavFix
            ),
            fix = fix,
            locationState = locState,
            cumDist = cumDist,
            nowMs = nowMs
        )
        if (tick.isLocationReliable) {
            lastNavFix = fix
        }
        offRouteStrikeCount = tick.offRouteStrikeCount

        val lang = _uiState.value.language
        val unit = _uiState.value.distanceUnit

        if (tick.newlyVisitedStop != null) {
            val stopName = tick.newlyVisitedStop.place.name
            val msg = if (lang == AppLanguage.TURKISH)
                "Ara durak geçildi: $stopName" else "Stop reached: $stopName"
            showBanner(msg)
            app.voiceNavigator.speak(msg, flush = false)
        }

        if (tick.hasArrived) {
            val arrivedText = if (lang == AppLanguage.TURKISH)
                "Hedefinize ulaştınız" else "You have arrived at your destination"
            app.voiceNavigator.speak(arrivedText)
            val arrivedNav = nav.copy(
                stops = tick.updatedStops,
                currentManeuverIndex = tick.currentManeuverIndex,
                lastShapeIndex = tick.lastShapeIndex,
                distanceAlongRouteMeters = tick.distanceAlongRouteMeters,
                distanceToNextManeuverMeters = 0.0,
                remainingDistanceMeters = 0.0,
                remainingDurationSeconds = 0.0,
                currentSpeedKmh = tick.currentSpeedKmh,
                hasArrived = true,
                displayPoint = tick.snappedPoint ?: GeoPoint(fix.lat, fix.lon),
                traveledMeters = tick.traveledMeters,
                maxSpeedKmh = tick.maxSpeedKmh
            )
            _uiState.update { it.copy(activeNav = arrivedNav) }
            app.navigationSession.startOrUpdateTrip(arrivedNav.toSnapshot(), forcePersist = true)
            NavigationForegroundService.updateNotification(app, arrivedText, nav.destination.name)
            return
        }

        // F02: Localized speed warning using user's selected unit (km/h or mph)
        if (tick.shouldTriggerSpeedWarning && tick.speedLimitKmh != null) {
            lastSpeedWarningMs = nowMs
            val displayLimit = GeoMath.formatSpeedValue(tick.speedLimitKmh, unit)
            val warn = when {
                unit == DistanceUnit.MILES && lang == AppLanguage.TURKISH -> "Hız sınırı $displayLimit mil"
                unit == DistanceUnit.MILES -> "Speed limit $displayLimit miles per hour"
                lang == AppLanguage.TURKISH -> "Hız sınırı $displayLimit kilometre"
                else -> "Speed limit $displayLimit kilometers per hour"
            }
            app.voiceNavigator.speak(warn, flush = false)
        }

        // F07 / F21: Along-route maneuver voice announcements via route-keyed ManeuverAnnouncementGate
        val targetManeuver = nav.route.maneuvers.getOrNull(tick.currentManeuverIndex + 1)
            ?: nav.route.maneuvers.getOrNull(tick.currentManeuverIndex)
        if (tick.isLocationReliable && targetManeuver != null) {
            val stage = app.voiceNavigator.announcementGate.evaluateStage(
                routeId = nav.route.id,
                maneuverIndex = targetManeuver.index,
                distanceAlongRouteMeters = tick.distanceToNextManeuverMeters
            )
            when (stage) {
                3 -> app.voiceNavigator.speak(targetManeuver.verbalPreInstruction)
                2 -> {
                    val distLabel = GeoMath.formatDistance(tick.distanceToNextManeuverMeters, lang, unit)
                    val prefix = if (lang == AppLanguage.TURKISH) "$distLabel sonra " else "In $distLabel, "
                    app.voiceNavigator.speak(prefix + targetManeuver.verbalPreInstruction)
                }
                1 -> {
                    val distLabel = GeoMath.formatDistance(tick.distanceToNextManeuverMeters, lang, unit)
                    val prefix = if (lang == AppLanguage.TURKISH) "$distLabel sonra " else "In $distLabel, "
                    app.voiceNavigator.speak(prefix + targetManeuver.verbalPreInstruction)
                }
            }
        }

        // Google Maps Smart Road-Lock: aligns puck & driving bearing cleanly to road ahead when on-route & reliable
        val displayPose = NavigationProgressEngine.resolveDrivingDisplayPose(
            fix = fix,
            locationState = locState,
            routeGeometry = nav.route.geometry,
            snappedPoint = tick.snappedPoint,
            snappedShapeIndex = tick.lastShapeIndex,
            distanceFromRouteMeters = tick.distanceFromRouteMeters,
            compassAzimuthDeg = _uiState.value.compassAzimuthDeg
        )
        val smoothDrivingHeading = if (displayPose.headingDeg != null) {
            HeadingResolver.smoothAzimuth(smoothedNavBearing, displayPose.headingDeg, alpha = 0.32f, deadbandDeg = 0.8f)
                .also { smoothedNavBearing = it }
        } else {
            smoothedNavBearing
        }

        val updatedNav = nav.copy(
            stops = tick.updatedStops,
            currentManeuverIndex = tick.currentManeuverIndex,
            lastShapeIndex = tick.lastShapeIndex,
            distanceAlongRouteMeters = tick.distanceAlongRouteMeters,
            distanceToNextManeuverMeters = tick.distanceToNextManeuverMeters,
            remainingDistanceMeters = tick.remainingDistanceMeters,
            remainingDurationSeconds = tick.remainingDurationSeconds,
            currentSpeedKmh = tick.currentSpeedKmh,
            speedLimitKmh = tick.speedLimitKmh,
            isSpeedExceeded = tick.isSpeedExceeded,
            isRecalculating = tick.shouldReroute || nav.isRecalculating,
            displayPoint = displayPose.point,
            drivingHeadingDeg = smoothDrivingHeading,
            maxSpeedKmh = tick.maxSpeedKmh,
            traveledMeters = tick.traveledMeters
        )

        // F20: Google Maps 3D Heading-Up follow (with junction zoom-in & strict NORTH_UP respect when user explicitly toggles)
        val camCmd = if (updatedNav.followCamera &&
            (_uiState.value.cameraMode == CameraMode.FOLLOW_NORTH_UP || _uiState.value.cameraMode == CameraMode.FOLLOW_HEADING_UP)
        ) {
            smoothedNavZoom = NavigationProgressEngine.computeSmoothNavZoom(
                speedKmh = fix.speedKmh,
                previousZoom = smoothedNavZoom,
                distanceToNextManeuverMeters = tick.distanceToNextManeuverMeters
            )
            val orientation = _uiState.value.mapOrientation
            val tilt = when {
                _uiState.value.effectiveMapLayer != MapLayerType.VECTOR_3D -> 0.0
                orientation == MapOrientationMode.NORTH_UP -> 0.0
                else -> 56.0
            }
            val bearing = resolveCameraBearing(orientation, smoothDrivingHeading)
            CameraCommand(
                lat = displayPose.point.lat,
                lon = displayPose.point.lon,
                zoom = smoothedNavZoom,
                tilt = tilt,
                bearing = bearing,
                isContinuousFollow = true
            )
        } else null

        _uiState.update {
            it.copy(
                activeNav = updatedNav,
                cameraBounds = if (camCmd != null) null else it.cameraBounds,
                cameraCommand = camCmd ?: it.cameraCommand
            )
        }
        app.navigationSession.startOrUpdateTrip(updatedNav.toSnapshot(), forcePersist = tick.newlyVisitedStop != null)

        val notifTitle = targetManeuver?.instruction ?: nav.route.summary
        val notifSub = "${GeoMath.formatDistance(tick.distanceToNextManeuverMeters, lang, unit)} • " +
            "${GeoMath.formatDistance(tick.remainingDistanceMeters, lang, unit)} • " +
            GeoMath.formatEta(tick.remainingDurationSeconds)
        NavigationForegroundService.updateNotification(app, notifTitle, notifSub)

        if (tick.shouldReroute) {
            recalculateActiveRoute(fix, announce = true)
        }
    }

    /**
     * F03 / F10: Reroutes STRICTLY from activeNav.destination and ONLY activeNav.unvisitedStops!
     * Never uses inspectedPlace and never sends the driver back to already-visited stops.
     */
    private fun recalculateActiveRoute(fix: GpsFix, announce: Boolean) {
        recalculateActiveRouteFromPoint(GeoPoint(fix.lat, fix.lon), announce)
    }

    private fun recalculateActiveRouteFromPoint(originPt: GeoPoint, announce: Boolean) {
        val nav = _uiState.value.activeNav ?: return
        lastRerouteMs = System.currentTimeMillis()
        offRouteStrikeCount = 0
        val tripId = nav.tripId
        val destination = nav.destination
        val remainingStops = nav.unvisitedStops.map { it.place }
        val tripOptions = nav.routeOptions

        rerouteJob?.cancel()
        rerouteJob = viewModelScope.launch {
            if (announce) {
                val speech = if (_uiState.value.language == AppLanguage.TURKISH)
                    "Rota yeniden hesaplanıyor" else "Recalculating route"
                app.voiceNavigator.speak(speech)
            }

            val origin = PlaceResult(
                id = "reroute_origin",
                name = "GPS",
                address = "",
                lat = originPt.lat,
                lon = originPt.lon
            )
            val newRoutes = runCatching {
                app.routingRepository.calculateRoutes(
                    waypoints = buildList {
                        add(origin)
                        addAll(remainingStops)
                        add(destination)
                    },
                    options = tripOptions,
                    language = _uiState.value.language,
                    isOnline = _uiState.value.isOnline
                )
            }.getOrDefault(emptyList())

            val latestActive = _uiState.value.activeNav
            if (latestActive == null || latestActive.tripId != tripId) return@launch

            if (newRoutes.isNotEmpty()) {
                val best = newRoutes.first()
                cacheRouteCumDist(best)
                app.voiceNavigator.announcementGate.reset()
                val reboundStops = NavigationProgressEngine.bindStopsToRoute(latestActive.stops, best)
                val updated = latestActive.copy(
                    route = best,
                    alternativeRoutes = newRoutes,
                    selectedRouteIndex = 0,
                    stops = reboundStops,
                    currentManeuverIndex = 0,
                    lastShapeIndex = 0,
                    distanceAlongRouteMeters = 0.0,
                    distanceToNextManeuverMeters = best.maneuvers.firstOrNull()?.lengthMeters ?: best.distanceMeters,
                    remainingDistanceMeters = best.distanceMeters,
                    remainingDurationSeconds = best.durationSeconds,
                    isRecalculating = false,
                    lastRerouteFailed = false
                )
                _uiState.update { it.copy(activeNav = updated) }
                app.navigationSession.startOrUpdateTrip(updated.toSnapshot(), forcePersist = true)
            } else {
                // F04: Preserve existing active route coherently when reroute fails
                _uiState.update { state ->
                    state.copy(
                        activeNav = state.activeNav?.copy(
                            isRecalculating = false,
                            lastRerouteFailed = true
                        )
                    )
                }
                showBanner(
                    if (_uiState.value.language == AppLanguage.TURKISH)
                        "Rota yenilenemedi — mevcut rota korunuyor"
                    else
                        "Could not refresh route — keeping current route"
                )
            }
        }
    }

    // --- Saved Places, Home/Work, Parked Car, Favorite Routes (F12, F13, F14) ---

    /**
     * F12: Toggling Favorite ONLY adds/removes the ("FAVORITE") row — NEVER touches HOME/WORK/PARKED_CAR!
     */
    fun toggleFavoritePlace(place: PlaceResult) {
        viewModelScope.launch {
            val existing = savedPlaces.value.firstOrNull {
                it.type == "FAVORITE" && (it.id == place.id || GeoMath.distanceMeters(it.lat, it.lon, place.lat, place.lon) < 25.0)
            }
            if (existing != null) {
                dao.deleteSavedPlace(existing.id, "FAVORITE")
                showBanner(if (_uiState.value.language == AppLanguage.TURKISH) "Favorilerden çıkarıldı" else "Removed from favorites")
            } else {
                val favId = if (place.id.startsWith("special_")) {
                    "fav_${(place.lat * 1e5).toInt()}_${(place.lon * 1e5).toInt()}"
                } else {
                    place.id
                }
                dao.upsertSavedPlace(
                    SavedPlaceEntity(
                        id = favId,
                        label = place.name,
                        name = place.name,
                        address = place.address,
                        lat = place.lat,
                        lon = place.lon,
                        type = "FAVORITE",
                        category = place.category
                    )
                )
                showBanner(if (_uiState.value.language == AppLanguage.TURKISH) "Favorilere eklendi" else "Saved to favorites")
            }
        }
    }

    fun saveHomeOrWork(place: PlaceResult, type: String) {
        viewModelScope.launch {
            dao.deleteSavedPlaceByType(type)
            dao.upsertSavedPlace(
                SavedPlaceEntity(
                    id = "special_$type",
                    label = if (type == "HOME") "Ev" else "İş",
                    name = place.name,
                    address = place.address,
                    lat = place.lat,
                    lon = place.lon,
                    type = type
                )
            )
            val msg = if (_uiState.value.language == AppLanguage.TURKISH) {
                if (type == "HOME") "Ev adresi kaydedildi" else "İş adresi kaydedildi"
            } else {
                if (type == "HOME") "Home address saved" else "Work address saved"
            }
            showBanner(msg)
        }
    }

    fun deleteSavedPlace(id: String, type: String) {
        viewModelScope.launch {
            dao.deleteSavedPlace(id, type)
            showBanner(if (_uiState.value.language == AppLanguage.TURKISH) "Kayıtlı yer kaldırıldı" else "Saved place removed")
        }
    }

    fun renameSavedPlace(id: String, type: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            dao.updateSavedPlaceName(id, type, clean, clean)
            showBanner(if (_uiState.value.language == AppLanguage.TURKISH) "Yer adı güncellendi" else "Place renamed")
        }
    }

    /**
     * F14: Uses ONLY a verified fresh reliable GPS fix for auto-park.
     * If GPS is unavailable/stale/inaccurate, NEVER silently saves map center — opens explicit manual picker!
     */
    fun saveParkedCarAtCurrentLocation() {
        val state = _uiState.value
        val fix = state.gpsFix
        val isFreshReliable = state.locationState == LocationState.RELIABLE &&
            fix != null &&
            !fix.isCached &&
            fix.ageMs() <= 30_000L &&
            fix.accuracyMeters <= 50f

        if (!isFreshReliable || fix == null) {
            _uiState.update { it.copy(showManualParkPicker = true) }
            showBanner(
                if (state.language == AppLanguage.TURKISH)
                    "Güvenilir GPS konumu yok — park noktasını haritadan elle onaylayın"
                else
                    "No reliable GPS fix — confirm your parked spot manually on the map"
            )
            return
        }

        viewModelScope.launch {
            val reverse = if (state.isOnline) {
                app.searchRepository.reverseGeocode(fix.lat, fix.lon, state.language)
            } else null
            dao.deleteSavedPlaceByType("PARKED_CAR")
            dao.upsertSavedPlace(
                SavedPlaceEntity(
                    id = "special_PARKED_CAR",
                    label = if (state.language == AppLanguage.TURKISH) "Park Edilen Araç" else "Parked Car",
                    name = if (state.language == AppLanguage.TURKISH) "Park Edilen Araç" else "Parked Car",
                    address = reverse?.address ?: String.format(Locale.US, "%.5f, %.5f", fix.lat, fix.lon),
                    lat = fix.lat,
                    lon = fix.lon,
                    type = "PARKED_CAR",
                    source = "AUTO_GPS"
                )
            )
            showBanner(
                if (state.language == AppLanguage.TURKISH)
                    "Park konumu GPS ile kaydedildi (±${fix.accuracyMeters.toInt()} m)"
                else
                    "Parked car saved via GPS (±${fix.accuracyMeters.toInt()} m)"
            )
        }
    }

    fun confirmManualParkedCar(lat: Double = lastMapCenter.lat, lon: Double = lastMapCenter.lon, customAddress: String? = null) {
        _uiState.update { it.copy(showManualParkPicker = false) }
        val lang = _uiState.value.language
        viewModelScope.launch {
            val addr = customAddress?.takeIf { it.isNotBlank() } ?: if (_uiState.value.isOnline) {
                app.searchRepository.reverseGeocode(lat, lon, lang)?.address
            } else null
            dao.deleteSavedPlaceByType("PARKED_CAR")
            dao.upsertSavedPlace(
                SavedPlaceEntity(
                    id = "special_PARKED_CAR",
                    label = if (lang == AppLanguage.TURKISH) "Park Edilen Araç" else "Parked Car",
                    name = if (lang == AppLanguage.TURKISH) "Park Edilen Araç" else "Parked Car",
                    address = addr ?: String.format(Locale.US, "%.5f, %.5f", lat, lon),
                    lat = lat,
                    lon = lon,
                    type = "PARKED_CAR",
                    source = "MANUAL"
                )
            )
            showBanner(
                if (lang == AppLanguage.TURKISH)
                    "Park konumu elle kaydedildi" else "Parked car location saved manually"
            )
        }
    }

    fun dismissManualParkPicker() {
        _uiState.update { it.copy(showManualParkPicker = false) }
    }

    fun saveParkedCarAtPlace(place: PlaceResult) {
        confirmManualParkedCar(place.lat, place.lon, place.address.ifBlank { place.name })
    }

    fun navigateToSpecialPlace(type: String) {
        viewModelScope.launch {
            val saved = dao.getPlaceByType(type)
            if (saved == null) {
                showBanner(
                    if (_uiState.value.language == AppLanguage.TURKISH)
                        "Önce bir konum seçip bu kısayola kaydedin"
                    else
                        "Select a place first to assign this shortcut"
                )
                openFreshSearch()
            } else {
                calculateRouteTo(
                    PlaceResult(
                        id = saved.id,
                        name = saved.name,
                        address = saved.address,
                        lat = saved.lat,
                        lon = saved.lon
                    )
                )
            }
        }
    }

    /**
     * F13: Persists full route preferences (mode, ordered stops JSON, avoidances) and deduplicates by fingerprint.
     */
    fun saveCurrentRouteAsFavorite() {
        val state = _uiState.value
        val route = state.routePreview.selectedRoute ?: state.activeNav?.route ?: return
        val dest = state.routePreview.destination ?: state.activeNav?.destination ?: return
        val origin = route.waypoints.firstOrNull() ?: return
        val stops = if (state.sheetMode == MainSheetMode.ROUTE_PREVIEW) {
            state.routePreview.stops
        } else {
            state.activeNav?.stops?.map { it.place }.orEmpty()
        }
        val opts = if (state.sheetMode == MainSheetMode.ROUTE_PREVIEW) state.routeOptions else (state.activeNav?.routeOptions ?: state.routeOptions)
        val stopsJson = runCatching { json.encodeToString(stops) }.getOrDefault("[]")
        val fp = buildRouteFingerprint(origin, stops, dest, opts)

        viewModelScope.launch {
            val existing = dao.findFavoriteRouteByFingerprint(fp)
            if (existing != null) {
                showBanner(
                    if (state.language == AppLanguage.TURKISH)
                        "Bu rota zaten favorilerinizde kayıtlı" else "This route is already saved in favorites"
                )
                return@launch
            }
            dao.insertFavoriteRoute(
                FavoriteRouteEntity(
                    title = "${origin.name} → ${dest.name}",
                    originName = origin.name,
                    originLat = origin.lat,
                    originLon = origin.lon,
                    destName = dest.name,
                    destLat = dest.lat,
                    destLon = dest.lon,
                    mode = opts.mode.name,
                    intermediateStopsJson = stopsJson,
                    avoidTolls = opts.avoidTolls,
                    avoidHighways = opts.avoidHighways,
                    avoidFerries = opts.avoidFerries,
                    fingerprint = fp
                )
            )
            showBanner(
                if (state.language == AppLanguage.TURKISH)
                    "Rota tüm tercihlerle favorilere kaydedildi" else "Route & preferences saved to favorites"
            )
        }
    }

    /**
     * F13: Restores transport mode, avoidances, ordered intermediate stops, origin, and destination cleanly.
     */
    fun openFavoriteRoute(fr: FavoriteRouteEntity) {
        val restoredMode = runCatching { TransportMode.valueOf(fr.mode) }.getOrDefault(TransportMode.DRIVE)
        val restoredStops = runCatching {
            json.decodeFromString<List<PlaceResult>>(fr.intermediateStopsJson)
        }.getOrDefault(emptyList())
        val restoredOptions = RouteOptions(
            mode = restoredMode,
            avoidTolls = fr.avoidTolls,
            avoidHighways = fr.avoidHighways,
            avoidFerries = fr.avoidFerries,
            useLiveTraffic = _uiState.value.trafficRoutingEnabled
        )
        prefs.avoidTolls = fr.avoidTolls
        prefs.avoidHighways = fr.avoidHighways
        prefs.avoidFerries = fr.avoidFerries

        val origin = PlaceResult("fr_o_${fr.id}", fr.originName, "", fr.originLat, fr.originLon)
        val dest = PlaceResult("fr_d_${fr.id}", fr.destName, "", fr.destLat, fr.destLon)
        calculateRouteTo(
            destination = dest,
            customOrigin = origin,
            stops = restoredStops,
            optionsOverride = restoredOptions
        )
    }

    fun renameFavoriteRoute(id: Long, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            dao.updateFavoriteRouteTitle(id, clean)
            showBanner(if (_uiState.value.language == AppLanguage.TURKISH) "Rota adı güncellendi" else "Route renamed")
        }
    }

    fun deleteFavoriteRoute(id: Long) {
        viewModelScope.launch { dao.deleteFavoriteRoute(id) }
    }

    // --- Offline Maps (F08) ---

    fun downloadOfflineRegion(spec: OfflineRegionSpec, pixelRatio: Float) {
        app.offlineMapManager.downloadRegion(
            spec = spec,
            styleUrl = OdaqMapStyleBuilder.OPENFREEMAP_LIBERTY_STYLE_URL,
            pixelRatio = pixelRatio
        )
    }

    fun cancelOfflineRegionDownload(regionId: String) {
        app.offlineMapManager.cancelDownload(regionId)
    }

    fun deleteOfflineRegion(spec: OfflineRegionSpec) {
        app.offlineMapManager.deleteRegion(spec)
    }

    // --- Settings, Privacy, Data Clearing & Updates (F11, F15, F16, F21, F22, F23) ---

    fun setLanguage(lang: AppLanguage) {
        prefs.language = lang
        app.voiceNavigator.applyLanguage(lang)
        _uiState.update { it.copy(language = lang) }
    }

    fun setThemeMode(mode: MapThemeMode) {
        prefs.themeMode = mode
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setMapLayer(layer: MapLayerType) {
        prefs.mapLayer = layer
        _uiState.update { it.copy(mapLayer = layer) }
    }

    fun setDistanceUnit(unit: DistanceUnit) {
        prefs.distanceUnit = unit
        _uiState.update { it.copy(distanceUnit = unit) }
    }

    /**
     * F11: Toggles visual traffic colors & incident markers ONLY (does NOT disable traffic-aware routing!).
     */
    fun setTrafficOverlayEnabled(enabled: Boolean) {
        prefs.trafficOverlayEnabled = enabled
        _uiState.update { it.copy(trafficOverlayEnabled = enabled) }
    }

    /**
     * F11: Independently toggles whether live traffic is factored into route calculations.
     */
    fun setTrafficRoutingEnabled(enabled: Boolean) {
        prefs.trafficRoutingEnabled = enabled
        _uiState.update {
            it.copy(
                trafficRoutingEnabled = enabled,
                routeOptions = it.routeOptions.copy(useLiveTraffic = enabled)
            )
        }
    }

    fun setVoiceEnabled(enabled: Boolean) {
        prefs.voiceGuidanceEnabled = enabled
        app.voiceNavigator.isEnabled = enabled // Immediately stops ongoing speech & abandons AudioFocus (F21)
        _uiState.update { it.copy(voiceEnabled = enabled) }
    }

    fun setSpeedAlertsEnabled(enabled: Boolean) {
        prefs.speedAlertEnabled = enabled
        _uiState.update { it.copy(speedAlertsEnabled = enabled) }
    }

    /**
     * F16: Preserves user's chosen mapLayer in prefs while overriding rendering to 2D + 30fps + lower polling.
     */
    fun setBatterySaverEnabled(enabled: Boolean) {
        prefs.batterySaverEnabled = enabled
        _uiState.update { it.copy(batterySaverEnabled = enabled) }
        if (_uiState.value.hasLocationPermission && _uiState.value.isGpsEnabled) {
            app.locationTracker.start(
                batterySaver = enabled,
                highFrequencyNav = _uiState.value.activeNav != null
            )
            app.compassTracker.stop()
            app.compassTracker.start(batterySaver = enabled)
        }
    }

    fun setLocationHistoryEnabled(enabled: Boolean) {
        prefs.locationHistoryEnabled = enabled
        _uiState.update { it.copy(locationHistoryEnabled = enabled) }
    }

    fun setAnonymousTelemetryEnabled(enabled: Boolean) {
        prefs.anonymousTelemetryEnabled = enabled
        _uiState.update { it.copy(anonymousTelemetryEnabled = enabled) }
    }

    fun resetAnonymousDeviceIdentifier() {
        prefs.resetAnonymousDeviceId()
        showBanner(
            if (_uiState.value.language == AppLanguage.TURKISH)
                "Anonim cihaz kimliği yenilendi" else "Anonymous device identifier rotated"
        )
    }

    /**
     * F15: Clears ONLY history tables (recent searches, location history, trip stats) and verifies deletion.
     * Explicitly preserves saved places, favorite routes, and offline maps.
     */
    fun clearHistoryData(alsoDisableLocationHistory: Boolean = false) {
        val lang = _uiState.value.language
        viewModelScope.launch {
            val verified = runCatching {
                withContext(Dispatchers.IO) {
                    dao.clearRecentSearches()
                    dao.clearLocationHistory()
                    dao.clearTripStats()
                    dao.countRecentSearches() == 0 &&
                        dao.countLocationHistory() == 0 &&
                        dao.countTripStats() == 0
                }
            }.getOrDefault(false)

            if (alsoDisableLocationHistory) {
                setLocationHistoryEnabled(false)
            }
            showBanner(
                if (verified) {
                    if (lang == AppLanguage.TURKISH)
                        "Arama, konum geçmişi ve yolculuk kayıtları silindi (kayıtlı yerler korundu)"
                    else
                        "Search, location history & trip logs cleared (saved places kept)"
                } else {
                    if (lang == AppLanguage.TURKISH)
                        "Geçmiş temizlenirken hata oluştu" else "Failed to verify history cleanup"
                }
            )
        }
    }

    /**
     * F15 / F23: Genuine Full Reset — wipes ALL Room tables, MapLibre offline regions,
     * road graphs, HTTP & update caches, in-memory caches, and SharedPreferences (including device UUID),
     * verifying completion before reporting success.
     */
    fun performFullReset() {
        val lang = _uiState.value.language
        viewModelScope.launch {
            stopActiveNavigation()
            val verified = runCatching {
                withContext(Dispatchers.IO) {
                    dao.clearAllSavedPlaces()
                    dao.clearRecentSearches()
                    dao.clearAllFavoriteRoutes()
                    dao.clearLocationHistory()
                    dao.clearTripStats()
                    val offlineCleared = app.offlineMapManager.deleteAllRegions()
                    app.searchRepository.clearCaches()
                    app.trafficRepository.clearCache()
                    val updatesCleared = app.updateManager.clearCachedUpdates()
                    runCatching { app.httpClient.cache?.evictAll() }
                    File(app.cacheDir, "http_cache").deleteRecursively()
                    val prefsCleared = prefs.clearAllPreferences()

                    val dbEmpty = dao.countSavedPlaces() == 0 &&
                        dao.countRecentSearches() == 0 &&
                        dao.countFavoriteRoutes() == 0 &&
                        dao.countLocationHistory() == 0 &&
                        dao.countTripStats() == 0

                    dbEmpty && offlineCleared && updatesCleared && prefsCleared
                }
            }.getOrDefault(false)

            if (verified) {
                app.voiceNavigator.isEnabled = prefs.voiceGuidanceEnabled
                app.voiceNavigator.applyLanguage(prefs.language)
                _uiState.update { state ->
                    OdaqUiState(
                        language = prefs.language,
                        themeMode = prefs.themeMode,
                        mapLayer = prefs.mapLayer,
                        distanceUnit = prefs.distanceUnit,
                        isOnline = state.isOnline,
                        permissionLevel = state.permissionLevel,
                        isGpsEnabled = state.isGpsEnabled,
                        locationState = state.locationState,
                        gpsFix = state.gpsFix,
                        hasCompassSensor = state.hasCompassSensor,
                        trafficOverlayEnabled = prefs.trafficOverlayEnabled,
                        trafficRoutingEnabled = prefs.trafficRoutingEnabled,
                        voiceEnabled = prefs.voiceGuidanceEnabled,
                        speedAlertsEnabled = prefs.speedAlertEnabled,
                        batterySaverEnabled = prefs.batterySaverEnabled,
                        locationHistoryEnabled = prefs.locationHistoryEnabled,
                        anonymousTelemetryEnabled = prefs.anonymousTelemetryEnabled,
                        updateManifestUrl = prefs.updateManifestUrl,
                        routeOptions = RouteOptions(useLiveTraffic = prefs.trafficRoutingEnabled)
                    )
                }
                showBanner(
                    if (lang == AppLanguage.TURKISH)
                        "Uygulama tamamen sıfırlandı (tüm veriler, haritalar ve kimlik temizlendi)"
                    else
                        "Full reset complete (all data, offline maps & device ID cleared)"
                )
            } else {
                showBanner(
                    if (lang == AppLanguage.TURKISH)
                        "Tam sıfırlama doğrulanamadı; lütfen tekrar deneyin"
                    else
                        "Could not verify full reset; please retry"
                )
            }
        }
    }

    // Backwards-compatible alias
    fun clearAllLocalData() = clearHistoryData(alsoDisableLocationHistory = false)

    // --- Reliable Self-Updater (F22) ---

    fun checkForUpdates() {
        val url = prefs.updateManifestUrl
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    updateStatusMessage = if (it.language == AppLanguage.TURKISH)
                        "Güncellemeler denetleniyor…" else "Checking for updates…"
                )
            }
            when (val res = app.updateManager.checkForUpdate(url)) {
                is UpdateCheckResult.UpToDate -> {
                    _uiState.update {
                        it.copy(
                            availableUpdate = null,
                            updateStatusMessage = if (it.language == AppLanguage.TURKISH)
                                "ODAQ MAPS güncel (v${com.odaq.maps.BuildConfig.VERSION_NAME})"
                            else
                                "ODAQ MAPS is up to date (v${com.odaq.maps.BuildConfig.VERSION_NAME})"
                        )
                    }
                }
                is UpdateCheckResult.UpdateAvailable -> {
                    _uiState.update {
                        it.copy(
                            availableUpdate = res.info,
                            updateStatusMessage = if (it.language == AppLanguage.TURKISH)
                                "Yeni sürüm hazır: v${res.info.versionName}"
                            else
                                "New release available: v${res.info.versionName}"
                        )
                    }
                }
                is UpdateCheckResult.Error -> {
                    val localized = UpdateManifestValidator.localizeError(res.code, res.detail, _uiState.value.language)
                    _uiState.update { it.copy(updateStatusMessage = localized) }
                }
            }
        }
    }

    /**
     * F22: Single-flight update download guarded against double-tap & recomposition.
     */
    fun installAvailableUpdate() {
        if (updateJob?.isActive == true || _uiState.value.isUpdateDownloading) return
        val info = _uiState.value.availableUpdate ?: return

        updateJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUpdateDownloading = true,
                    updateDownloadProgress = UpdateDownloadProgress(percent = null, bytesRead = 0L, totalBytes = null)
                )
            }
            try {
                val result = app.updateManager.downloadAndInstall(info) { progress ->
                    _uiState.update { it.copy(updateDownloadProgress = progress) }
                }
                val lang = _uiState.value.language
                _uiState.update {
                    it.copy(
                        isUpdateDownloading = false,
                        updateDownloadProgress = null,
                        updateStatusMessage = when (result) {
                            UpdateInstallResult.InstallerLaunched ->
                                if (lang == AppLanguage.TURKISH) "Android kurulum ekranı açıldı" else "Android installer opened"
                            UpdateInstallResult.NeedsUnknownSourcesPermission ->
                                if (lang == AppLanguage.TURKISH)
                                    "ODAQ MAPS için kurulum izni verin; geri döndüğünüzde kurulum otomatik devam eder"
                                else
                                    "Allow install permission for ODAQ MAPS; installation resumes automatically on return"
                            UpdateInstallResult.AlreadyInProgress ->
                                if (lang == AppLanguage.TURKISH) "İndirme zaten sürüyor" else "Download already in progress"
                            is UpdateInstallResult.Failed ->
                                UpdateManifestValidator.localizeError(result.code, result.detail, lang)
                        }
                    )
                }
            } catch (ce: CancellationException) {
                val lang = _uiState.value.language
                _uiState.update {
                    it.copy(
                        isUpdateDownloading = false,
                        updateDownloadProgress = null,
                        updateStatusMessage = if (lang == AppLanguage.TURKISH) "İndirme iptal edildi" else "Download cancelled"
                    )
                }
                throw ce
            }
        }
    }

    fun cancelUpdateDownload() {
        updateJob?.cancel()
        updateJob = null
    }

    fun showBanner(message: String) {
        _uiState.update { it.copy(bannerMessage = message) }
        viewModelScope.launch {
            delay(4000L)
            _uiState.update { current ->
                if (current.bannerMessage == message) current.copy(bannerMessage = null) else current
            }
        }
    }

    override fun onCleared() {
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        app.compassTracker.stop()
        super.onCleared()
    }

    companion object {
        fun buildRouteFingerprint(
            origin: PlaceResult,
            stops: List<PlaceResult>,
            destination: PlaceResult,
            options: RouteOptions
        ): String {
            fun quant(lat: Double, lon: Double) = String.format(Locale.US, "%.4f,%.4f", lat, lon)
            val stopStr = stops.joinToString(";") { quant(it.lat, it.lon) }
            return "${quant(origin.lat, origin.lon)}|$stopStr|${quant(destination.lat, destination.lon)}|${options.mode.name}|${options.avoidTolls}|${options.avoidHighways}|${options.avoidFerries}"
        }
    }
}
