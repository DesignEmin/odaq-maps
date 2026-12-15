package com.odaq.maps.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.odaq.maps.OdaqMapsApplication
import com.odaq.maps.data.local.FavoriteRouteEntity
import com.odaq.maps.data.local.LocationHistoryEntity
import com.odaq.maps.data.local.RecentSearchEntity
import com.odaq.maps.data.local.SavedPlaceEntity
import com.odaq.maps.data.local.TripStatEntity
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.AppUpdateInfo
import com.odaq.maps.data.model.DistanceUnit
import com.odaq.maps.data.model.GeoPoint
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
import com.odaq.maps.data.model.TrafficState
import com.odaq.maps.data.model.TransportMode
import com.odaq.maps.data.remote.SearchRepository
import com.odaq.maps.map.OdaqMapStyleBuilder
import com.odaq.maps.navigation.GpsFix
import com.odaq.maps.navigation.NavigationForegroundService
import com.odaq.maps.update.UpdateCheckResult
import com.odaq.maps.update.UpdateInstallResult
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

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

data class ActiveNavState(
    val route: NavigationRoute,
    val currentManeuverIndex: Int = 0,
    val distanceToNextManeuverMeters: Double = 0.0,
    val remainingDistanceMeters: Double = route.distanceMeters,
    val remainingDurationSeconds: Double = route.durationSeconds,
    val currentSpeedKmh: Int = 0,
    val speedLimitKmh: Int? = null,
    val isSpeedExceeded: Boolean = false,
    val isRecalculating: Boolean = false,
    val hasArrived: Boolean = false,
    val followCamera: Boolean = true,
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
}

data class CameraCommand(
    val lat: Double,
    val lon: Double,
    val zoom: Double = 15.5,
    val tilt: Double = 45.0,
    val bearing: Double = 0.0,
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
    val sheetMode: MainSheetMode = MainSheetMode.EXPLORE,
    val isOnline: Boolean = true,
    val hasLocationPermission: Boolean = false,
    val isGpsEnabled: Boolean = true,
    val showLocationRationale: Boolean = false,
    val showLayersSheet: Boolean = false,
    val showMenuSheet: Boolean = false,
    val showSearchPinsOnMap: Boolean = false,
    val isPickingOrigin: Boolean = false,
    val gpsFix: GpsFix? = null,
    val gpsSignalLost: Boolean = false,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<PlaceResult> = emptyList(),
    val activeCategory: PoiCategory? = null,
    val selectedPlace: PlaceResult? = null,
    val customOrigin: PlaceResult? = null,
    val intermediateStops: List<PlaceResult> = emptyList(),
    val routeOptions: RouteOptions = RouteOptions(),
    val isRouting: Boolean = false,
    val routes: List<NavigationRoute> = emptyList(),
    val selectedRouteIndex: Int = 0,
    val activeNav: ActiveNavState? = null,
    val trafficState: TrafficState = TrafficState(),
    val trafficOverlayEnabled: Boolean = true,
    val voiceEnabled: Boolean = true,
    val speedAlertsEnabled: Boolean = true,
    val batterySaverEnabled: Boolean = false,
    val locationHistoryEnabled: Boolean = false,
    val maintenanceBanner: String? = null,
    val updateManifestUrl: String = "",
    val updateStatusMessage: String? = null,
    val availableUpdate: AppUpdateInfo? = null,
    val updateDownloadProgress: Int? = null,
    val cameraCommand: CameraCommand? = null,
    val cameraBounds: CameraBoundsCommand? = null,
    val bannerMessage: String? = null
) {
    val selectedRoute: NavigationRoute?
        get() = routes.getOrNull(selectedRouteIndex)
}

class OdaqViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OdaqMapsApplication
    private val dao = app.database.dao()
    private val prefs = app.prefs

    private val _uiState = MutableStateFlow(
        OdaqUiState(
            language = prefs.language,
            themeMode = prefs.themeMode,
            mapLayer = prefs.mapLayer,
            distanceUnit = prefs.distanceUnit,
            trafficOverlayEnabled = prefs.trafficOverlayEnabled,
            voiceEnabled = prefs.voiceGuidanceEnabled,
            speedAlertsEnabled = prefs.speedAlertEnabled,
            batterySaverEnabled = prefs.batterySaverEnabled,
            locationHistoryEnabled = prefs.locationHistoryEnabled,
            updateManifestUrl = prefs.updateManifestUrl,
            routeOptions = RouteOptions(
                avoidTolls = prefs.avoidTolls,
                avoidHighways = prefs.avoidHighways,
                avoidFerries = prefs.avoidFerries,
                useLiveTraffic = prefs.trafficOverlayEnabled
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
    private var lastMapCenter = GeoPoint(39.92077, 32.85411) // Default: Ankara Kızılay, Türkiye
    private var hasAutoCenteredOnFirstFix = false
    private var lastFixForHistory: GpsFix? = null
    private var lastNavFix: GpsFix? = null
    private var offRouteStrikeCount = 0
    private var lastRerouteMs = 0L
    private var lastTrafficCheckMs = 0L
    private var announcedManeuverStage = mutableMapOf<Int, Int>()
    private var lastSpeedWarningMs = 0L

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
        viewModelScope.launch {
            app.locationTracker.gpsSignalLost.collect { lost ->
                _uiState.update { it.copy(gpsSignalLost = lost) }
                if (lost && _uiState.value.activeNav != null) {
                    val msg = if (_uiState.value.language == AppLanguage.TURKISH)
                        "GPS sinyali zayıfladı" else "GPS signal weakened"
                    app.voiceNavigator.speak(msg, flush = false)
                }
            }
        }
    }

    private fun isCurrentlyOnline(): Boolean {
        val net = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun onLocationPermissionMissing() {
        _uiState.update {
            it.copy(
                hasLocationPermission = false,
                showLocationRationale = true
            )
        }
    }

    fun dismissLocationRationale() {
        prefs.hasDismissedLocationRationale = true
        _uiState.update { it.copy(showLocationRationale = false) }
    }

    fun onLocationPermissionResult(granted: Boolean) {
        val wasGranted = _uiState.value.hasLocationPermission
        _uiState.update {
            it.copy(
                hasLocationPermission = granted,
                showLocationRationale = !granted
            )
        }
        if (granted && !wasGranted) {
            prefs.hasDismissedLocationRationale = true
            app.locationTracker.start(
                batterySaver = _uiState.value.batterySaverEnabled,
                highFrequencyNav = _uiState.value.activeNav != null
            )
        }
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
                    gpsSignalLost = true
                )
            }
        } else {
            _uiState.update { it.copy(isGpsEnabled = true) }
            if (!prev && _uiState.value.hasLocationPermission) {
                app.locationTracker.start(
                    batterySaver = _uiState.value.batterySaverEnabled,
                    highFrequencyNav = _uiState.value.activeNav != null
                )
            }
        }
    }

    fun onMapViewportChanged(center: GeoPoint, minLat: Double, minLon: Double, maxLat: Double, maxLon: Double) {
        lastMapCenter = center
        if (_uiState.value.trafficOverlayEnabled) {
            val now = System.currentTimeMillis()
            if (now - lastTrafficCheckMs > 12_000L) {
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

    fun recenterOnUser() {
        val fix = _uiState.value.gpsFix
        if (fix != null) {
            val tilt = if (_uiState.value.mapLayer == MapLayerType.VECTOR_3D) {
                if (_uiState.value.activeNav != null) 55.0 else 44.0
            } else 0.0
            val bearing = if (_uiState.value.mapOrientation == MapOrientationMode.HEADING_UP || _uiState.value.activeNav != null) {
                fix.bearing.toDouble()
            } else 0.0
            _uiState.update {
                it.copy(
                    cameraCommand = CameraCommand(fix.lat, fix.lon, zoom = if (it.activeNav != null) 17.2 else 16.2, tilt = tilt, bearing = bearing),
                    activeNav = it.activeNav?.copy(followCamera = true)
                )
            }
        } else {
            showBanner(
                if (_uiState.value.language == AppLanguage.TURKISH)
                    "GPS konumu bekleniyor…" else "Waiting for GPS fix…"
            )
        }
    }

    fun toggleMapOrientation() {
        val next = if (_uiState.value.mapOrientation == MapOrientationMode.NORTH_UP) {
            MapOrientationMode.HEADING_UP
        } else {
            MapOrientationMode.NORTH_UP
        }
        val fix = _uiState.value.gpsFix
        val targetLat = fix?.lat ?: lastMapCenter.lat
        val targetLon = fix?.lon ?: lastMapCenter.lon
        val bearing = if (next == MapOrientationMode.HEADING_UP) (fix?.bearing?.toDouble() ?: 0.0) else 0.0
        val tilt = if (_uiState.value.mapLayer == MapLayerType.VECTOR_3D) {
            if (_uiState.value.activeNav != null) 55.0 else 42.0
        } else 0.0
        _uiState.update {
            it.copy(
                mapOrientation = next,
                cameraCommand = CameraCommand(
                    lat = targetLat,
                    lon = targetLon,
                    zoom = if (it.activeNav != null) 17.0 else 15.6,
                    tilt = tilt,
                    bearing = bearing
                )
            )
        }
    }

    fun toggle2d3d() {
        val next = if (_uiState.value.mapLayer == MapLayerType.VECTOR_3D) {
            MapLayerType.VECTOR_2D
        } else {
            MapLayerType.VECTOR_3D
        }
        prefs.mapLayer = next
        val fix = _uiState.value.gpsFix
        val targetLat = fix?.lat ?: lastMapCenter.lat
        val targetLon = fix?.lon ?: lastMapCenter.lon
        _uiState.update {
            it.copy(
                mapLayer = next,
                cameraCommand = CameraCommand(
                    lat = targetLat,
                    lon = targetLon,
                    zoom = if (it.activeNav != null) 17.0 else 15.6,
                    tilt = if (next == MapLayerType.VECTOR_3D) (if (it.activeNav != null) 55.0 else 44.0) else 0.0,
                    bearing = if (it.activeNav != null) (fix?.bearing?.toDouble() ?: 0.0) else 0.0
                )
            )
        }
    }

    fun showRouteOverview() {
        val route = _uiState.value.activeNav?.route ?: _uiState.value.selectedRoute ?: return
        if (route.geometry.size < 2) return
        _uiState.update {
            it.copy(
                activeNav = it.activeNav?.copy(followCamera = false),
                cameraBounds = CameraBoundsCommand(route.geometry)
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

    fun searchAlongRoute(category: PoiCategory) {
        val nav = _uiState.value.activeNav ?: return
        val center = _uiState.value.gpsFix?.let { GeoPoint(it.lat, it.lon) }
            ?: nav.route.geometry.getOrNull(nav.route.geometry.size / 3)
            ?: lastMapCenter
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeCategory = category,
                    isSearching = true,
                    sheetMode = MainSheetMode.SEARCH,
                    searchQuery = if (it.language == AppLanguage.TURKISH) category.trLabel else category.enLabel
                )
            }
            val results = app.searchRepository.searchNearbyCategory(
                category = category,
                center = center,
                isOnline = _uiState.value.isOnline
            )
            _uiState.update { it.copy(isSearching = false, searchResults = results) }
        }
    }

    fun onUserDraggedMap() {
        _uiState.update { state ->
            state.activeNav?.let { nav ->
                state.copy(activeNav = nav.copy(followCamera = false))
            } ?: state
        }
    }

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

    /**
     * Always opens Search with a clean empty query (just like Google Maps) so a previous
     * search like "file metal" never stays stuck in the box after returning to the map.
     */
    fun openFreshSearch() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                sheetMode = MainSheetMode.SEARCH,
                showLayersSheet = false,
                showMenuSheet = false,
                showSearchPinsOnMap = false,
                isPickingOrigin = false,
                searchQuery = "",
                searchResults = emptyList(),
                activeCategory = null,
                isSearching = false
            )
        }
    }

    fun closeSearchToExplore() {
        searchJob?.cancel()
        val wasPickingOrigin = _uiState.value.isPickingOrigin
        _uiState.update {
            it.copy(
                sheetMode = if (wasPickingOrigin) MainSheetMode.ROUTE_PREVIEW else MainSheetMode.EXPLORE,
                isPickingOrigin = false,
                isSearching = false,
                searchQuery = if (it.showSearchPinsOnMap) it.searchQuery else "",
                searchResults = if (it.showSearchPinsOnMap) it.searchResults else emptyList(),
                activeCategory = if (it.showSearchPinsOnMap) it.activeCategory else null
            )
        }
    }

    fun closePlaceDetail() {
        _uiState.update {
            it.copy(
                sheetMode = MainSheetMode.EXPLORE,
                selectedPlace = null,
                routes = emptyList(),
                intermediateStops = emptyList(),
                searchQuery = if (it.showSearchPinsOnMap) it.searchQuery else "",
                searchResults = if (it.showSearchPinsOnMap) it.searchResults else emptyList()
            )
        }
    }

    /**
     * Handles Android system Back button cleanly step-by-step.
     * Returns true if Back was consumed inside the app, or false only on a clean Explore screen.
     */
    fun handleBackNavigation(): Boolean {
        val s = _uiState.value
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
                stopActiveNavigation()
                true
            }
            MainSheetMode.ROUTE_PREVIEW -> {
                if (s.selectedPlace != null) {
                    _uiState.update {
                        it.copy(
                            sheetMode = MainSheetMode.PLACE_DETAIL,
                            routes = emptyList(),
                            isRouting = false
                        )
                    }
                } else {
                    closePlaceDetail()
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

    fun openOriginPicker() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                isPickingOrigin = true,
                sheetMode = MainSheetMode.SEARCH,
                searchQuery = "",
                searchResults = emptyList(),
                activeCategory = null,
                isSearching = false
            )
        }
    }

    fun clearCustomOrigin() {
        _uiState.update { it.copy(customOrigin = null) }
        _uiState.value.selectedPlace?.let { calculateRouteTo(it, customOrigin = null) }
    }

    fun swapRouteOriginAndDestination() {
        val dest = _uiState.value.selectedPlace ?: return
        val currentOrigin = _uiState.value.customOrigin ?: _uiState.value.gpsFix?.let {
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
        _uiState.update { it.copy(customOrigin = dest, selectedPlace = currentOrigin) }
        calculateRouteTo(destination = currentOrigin, customOrigin = dest)
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query, activeCategory = null) }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        val instantLocal = matchLocalSavedAndRecent(query)
        if (instantLocal.isNotEmpty()) {
            _uiState.update { it.copy(searchResults = instantLocal) }
        }
        searchJob = viewModelScope.launch {
            delay(250L)
            executeSearch(query)
        }
    }

    fun submitSearch(query: String = _uiState.value.searchQuery) {
        searchJob?.cancel()
        if (query.isBlank()) return
        searchJob = viewModelScope.launch {
            executeSearch(query)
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
                    id = "saved_${sp.id}",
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

    private suspend fun executeSearch(query: String) {
        _uiState.update { it.copy(isSearching = true, sheetMode = MainSheetMode.SEARCH) }
        val userGps = _uiState.value.gpsFix?.let { GeoPoint(it.lat, it.lon) }
        val onlineResults = app.searchRepository.search(
            query = query,
            near = userGps,
            language = _uiState.value.language,
            isOnline = _uiState.value.isOnline,
            mapCenter = lastMapCenter
        )
        val localSaved = matchLocalSavedAndRecent(query)
        val merged = SearchRepository.rankAndDedupe(
            query = query,
            userOrigin = userGps ?: lastMapCenter,
            primary = onlineResults,
            secondary = localSaved
        )
        _uiState.update { it.copy(isSearching = false, searchResults = merged) }
    }

    fun searchNearbyCategory(category: PoiCategory) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeCategory = category,
                    isSearching = true,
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
            val pts = results.take(15).map { GeoPoint(it.lat, it.lon) }
            _uiState.update {
                it.copy(
                    isSearching = false,
                    searchResults = results,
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

    fun selectPlace(place: PlaceResult, addToRecents: Boolean = true) {
        if (_uiState.value.isPickingOrigin) {
            val dest = _uiState.value.selectedPlace
            _uiState.update { it.copy(customOrigin = place, isPickingOrigin = false) }
            if (dest != null) {
                calculateRouteTo(destination = dest, customOrigin = place)
            } else {
                _uiState.update { it.copy(sheetMode = MainSheetMode.EXPLORE) }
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
        val tilt = if (_uiState.value.mapLayer == MapLayerType.VECTOR_3D) 42.0 else 0.0
        _uiState.update {
            it.copy(
                selectedPlace = place,
                sheetMode = MainSheetMode.PLACE_DETAIL,
                showLayersSheet = false,
                searchQuery = if (it.showSearchPinsOnMap) it.searchQuery else "",
                searchResults = if (it.showSearchPinsOnMap) it.searchResults else emptyList(),
                isSearching = false,
                cameraCommand = CameraCommand(place.lat, place.lon, zoom = 16.2, tilt = tilt)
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
        _uiState.update { it.copy(selectedPlace = updated) }
        showBanner(
            if (_uiState.value.language == AppLanguage.TURKISH)
                "\"$cleanName\" kaydedildi — artık aramada anında çıkar"
            else
                "\"$cleanName\" saved — searchable anytime"
        )
    }

    fun startDirectNavigationTo(destination: PlaceResult) {
        viewModelScope.launch {
            calculateRouteInternal(destination = destination, customOrigin = _uiState.value.customOrigin, autoStartNav = true)
        }
    }

    fun onMapLongPress(lat: Double, lon: Double) {
        viewModelScope.launch {
            val reverse = if (_uiState.value.isOnline) {
                app.searchRepository.reverseGeocode(lat, lon, _uiState.value.language)
            } else null

            val place = reverse ?: PlaceResult(
                id = "pin_${lat}_$lon",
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

    fun addStopToRoute(stop: PlaceResult) {
        _uiState.update { it.copy(intermediateStops = it.intermediateStops + stop) }
        _uiState.value.selectedPlace?.let { dest ->
            calculateRouteTo(dest)
        }
    }

    fun clearIntermediateStops() {
        _uiState.update { it.copy(intermediateStops = emptyList()) }
        _uiState.value.selectedPlace?.let { dest ->
            calculateRouteTo(dest)
        }
    }

    fun removeIntermediateStop(index: Int) {
        val current = _uiState.value.intermediateStops
        if (index !in current.indices) return
        _uiState.update { it.copy(intermediateStops = current.filterIndexed { i, _ -> i != index }) }
        _uiState.value.selectedPlace?.let { dest -> calculateRouteTo(dest) }
    }

    fun moveIntermediateStop(index: Int, delta: Int) {
        val current = _uiState.value.intermediateStops.toMutableList()
        val target = index + delta
        if (index !in current.indices || target !in current.indices) return
        val item = current.removeAt(index)
        current.add(target, item)
        _uiState.update { it.copy(intermediateStops = current) }
        _uiState.value.selectedPlace?.let { dest -> calculateRouteTo(dest) }
    }

    fun calculateRouteTo(destination: PlaceResult, customOrigin: PlaceResult? = _uiState.value.customOrigin) {
        viewModelScope.launch {
            calculateRouteInternal(destination = destination, customOrigin = customOrigin, autoStartNav = false)
        }
    }

    private suspend fun calculateRouteInternal(
        destination: PlaceResult,
        customOrigin: PlaceResult?,
        autoStartNav: Boolean
    ) {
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

        val waypoints = buildList {
            add(origin)
            addAll(_uiState.value.intermediateStops)
            add(destination)
        }

        _uiState.update {
            it.copy(
                selectedPlace = destination,
                customOrigin = customOrigin,
                showSearchPinsOnMap = false,
                isRouting = true,
                sheetMode = MainSheetMode.ROUTE_PREVIEW
            )
        }

        val routes = app.routingRepository.calculateRoutes(
            waypoints = waypoints,
            options = _uiState.value.routeOptions,
            language = _uiState.value.language,
            isOnline = _uiState.value.isOnline
        )

        if (routes.isEmpty()) {
            _uiState.update { it.copy(isRouting = false) }
            showBanner(
                if (_uiState.value.language == AppLanguage.TURKISH)
                    "Rota hesaplanamadı. Çevrim dışıysanız bu şehrin haritasını indirin."
                else
                    "Could not calculate route. Download this city's offline map if offline."
            )
        } else {
            val primary = routes.first()
            _uiState.update {
                it.copy(
                    isRouting = false,
                    routes = routes,
                    selectedRouteIndex = 0,
                    cameraBounds = if (primary.geometry.size >= 2) CameraBoundsCommand(primary.geometry) else it.cameraBounds
                )
            }
            if (autoStartNav) {
                startActiveNavigation()
            }
        }
    }

    fun selectRouteIndex(index: Int) {
        if (index in _uiState.value.routes.indices) {
            _uiState.update { it.copy(selectedRouteIndex = index) }
            // If currently navigating, hot-swap to the selected alternative route!
            val active = _uiState.value.activeNav
            if (active != null) {
                val newRoute = _uiState.value.routes[index]
                announcedManeuverStage.clear()
                _uiState.update {
                    it.copy(
                        activeNav = active.copy(
                            route = newRoute,
                            currentManeuverIndex = 0,
                            remainingDistanceMeters = newRoute.distanceMeters,
                            remainingDurationSeconds = newRoute.durationSeconds
                        )
                    )
                }
            }
        }
    }

    fun updateRouteOptions(transform: (RouteOptions) -> RouteOptions) {
        val next = transform(_uiState.value.routeOptions)
        prefs.avoidTolls = next.avoidTolls
        prefs.avoidHighways = next.avoidHighways
        prefs.avoidFerries = next.avoidFerries
        _uiState.update { it.copy(routeOptions = next) }
        if (_uiState.value.sheetMode == MainSheetMode.ROUTE_PREVIEW) {
            _uiState.value.selectedPlace?.let { calculateRouteTo(it) }
        }
    }

    fun startActiveNavigation(): Boolean {
        if (!_uiState.value.hasLocationPermission || !_uiState.value.isGpsEnabled) {
            showBanner(
                if (_uiState.value.language == AppLanguage.TURKISH)
                    "Navigasyon için cihazın konumunu (GPS) açın"
                else
                    "Turn on device location (GPS) to start navigation"
            )
            return false
        }
        val route = _uiState.value.selectedRoute ?: return false
        announcedManeuverStage.clear()
        offRouteStrikeCount = 0
        lastNavFix = _uiState.value.gpsFix

        val firstManeuver = route.maneuvers.firstOrNull()
        val navState = ActiveNavState(
            route = route,
            currentManeuverIndex = 0,
            distanceToNextManeuverMeters = firstManeuver?.lengthMeters ?: route.distanceMeters,
            remainingDistanceMeters = route.distanceMeters,
            remainingDurationSeconds = route.durationSeconds,
            speedLimitKmh = firstManeuver?.speedLimitKmh
        )

        val originPt = _uiState.value.gpsFix?.let { GeoPoint(it.lat, it.lon) } ?: route.geometry.first()
        val initialBearing = if (route.geometry.size >= 2) {
            GeoMath.bearingDegrees(route.geometry[0], route.geometry[1])
        } else 0.0

        _uiState.update {
            it.copy(
                activeNav = navState,
                sheetMode = MainSheetMode.ACTIVE_NAV,
                cameraCommand = CameraCommand(
                    lat = originPt.lat,
                    lon = originPt.lon,
                    zoom = 17.2,
                    tilt = if (it.mapLayer == MapLayerType.VECTOR_3D) 55.0 else 0.0,
                    bearing = initialBearing
                )
            )
        }

        if (_uiState.value.hasLocationPermission) {
            app.locationTracker.start(
                batterySaver = _uiState.value.batterySaverEnabled,
                highFrequencyNav = true
            )
        }

        val startSpeech = firstManeuver?.verbalPreInstruction
            ?: if (_uiState.value.language == AppLanguage.TURKISH) "Navigasyon başlatıldı" else "Navigation started"
        app.voiceNavigator.speak(startSpeech)

        NavigationForegroundService.updateNotification(
            app,
            startSpeech,
            "${GeoMath.formatDistance(route.distanceMeters, _uiState.value.language)} • ${
                GeoMath.formatDuration(route.durationSeconds, _uiState.value.language)
            }"
        )
        return true
    }

    fun stopActiveNavigation() {
        val nav = _uiState.value.activeNav
        if (nav != null && nav.traveledMeters > 100.0) {
            val elapsedSec = ((System.currentTimeMillis() - nav.tripStartTimeMs) / 1000L).coerceAtLeast(1L)
            val avgSpeed = ((nav.traveledMeters / 1000.0) / (elapsedSec / 3600.0)).toFloat().coerceIn(0f, 250f)
            val destName = _uiState.value.selectedPlace?.name ?: nav.route.summary
            viewModelScope.launch {
                dao.insertTripStat(
                    TripStatEntity(
                        destinationName = destName,
                        distanceMeters = nav.traveledMeters,
                        durationSeconds = elapsedSec,
                        maxSpeedKmh = nav.maxSpeedKmh,
                        avgSpeedKmh = avgSpeed,
                        mode = _uiState.value.routeOptions.mode.name
                    )
                )
            }
        }
        NavigationForegroundService.stopService(app)
        app.voiceNavigator.stop()
        if (_uiState.value.hasLocationPermission) {
            app.locationTracker.start(
                batterySaver = _uiState.value.batterySaverEnabled,
                highFrequencyNav = false
            )
        }
        _uiState.update {
            it.copy(
                activeNav = null,
                routes = emptyList(),
                intermediateStops = emptyList(),
                sheetMode = MainSheetMode.EXPLORE
            )
        }
    }

    private fun handleNewGpsFix(fix: GpsFix) {
        val shouldAutoCenter = !hasAutoCenteredOnFirstFix &&
            _uiState.value.sheetMode == MainSheetMode.EXPLORE &&
            _uiState.value.selectedPlace == null
        if (shouldAutoCenter) {
            hasAutoCenteredOnFirstFix = true
        }
        val tilt = if (_uiState.value.mapLayer == MapLayerType.VECTOR_3D) 40.0 else 0.0
        _uiState.update {
            it.copy(
                gpsFix = fix,
                isGpsEnabled = true,
                cameraCommand = if (shouldAutoCenter) {
                    CameraCommand(fix.lat, fix.lon, zoom = 15.6, tilt = tilt, bearing = 0.0)
                } else it.cameraCommand
            )
        }

        // Opt-in local-only location history (default OFF)
        if (_uiState.value.locationHistoryEnabled) {
            val prev = lastFixForHistory
            if (prev == null || GeoMath.distanceMeters(prev.lat, prev.lon, fix.lat, fix.lon) > 60.0) {
                lastFixForHistory = fix
                viewModelScope.launch {
                    dao.insertLocationHistory(
                        LocationHistoryEntity(
                            lat = fix.lat,
                            lon = fix.lon,
                            speedKmh = fix.speedKmh,
                            accuracyMeters = fix.accuracyMeters
                        )
                    )
                }
            }
        }

        val nav = _uiState.value.activeNav ?: return
        if (nav.hasArrived) return

        val currentPt = GeoPoint(fix.lat, fix.lon)
        val stepDist = lastNavFix?.let { GeoMath.distanceMeters(it.lat, it.lon, fix.lat, fix.lon) } ?: 0.0
        lastNavFix = fix

        val snap = GeoMath.snapToRoute(currentPt, nav.route.geometry)
        val destPt = nav.route.geometry.last()
        val distToDest = GeoMath.distanceMeters(currentPt, destPt)

        // Arrival check (< 35m from destination)
        if (distToDest < 35.0) {
            val arrivedText = if (_uiState.value.language == AppLanguage.TURKISH)
                "Hedefinize ulaştınız" else "You have arrived at your destination"
            app.voiceNavigator.speak(arrivedText)
            _uiState.update {
                it.copy(
                    activeNav = nav.copy(
                        hasArrived = true,
                        remainingDistanceMeters = 0.0,
                        remainingDurationSeconds = 0.0,
                        traveledMeters = nav.traveledMeters + stepDist
                    )
                )
            }
            NavigationForegroundService.updateNotification(app, arrivedText, "")
            return
        }

        // Advance maneuver index cleanly along shape
        var mIdx = nav.currentManeuverIndex
        while (mIdx < nav.route.maneuvers.lastIndex) {
            val nextM = nav.route.maneuvers[mIdx + 1]
            if (snap.closestIndex >= nextM.beginShapeIndex) {
                mIdx++
            } else {
                break
            }
        }

        val targetManeuver = nav.route.maneuvers.getOrNull(mIdx + 1) ?: nav.route.maneuvers.getOrNull(mIdx)
        val distToNext = if (targetManeuver != null) {
            GeoMath.distanceMeters(currentPt.lat, currentPt.lon, targetManeuver.lat, targetManeuver.lon)
        } else {
            snap.remainingDistanceMeters
        }

        val speedMps = (fix.speedKmh / 3.6).takeIf { it > 1.8 }
            ?: (nav.route.distanceMeters / nav.route.durationSeconds.coerceAtLeast(1.0)).coerceAtLeast(2.0)
        val estRemSec = (snap.remainingDistanceMeters / speedMps).coerceAtLeast(10.0)
        val speedKmhInt = fix.speedKmh.toInt()
        val limit = nav.route.maneuvers.getOrNull(mIdx)?.speedLimitKmh
        val speedExceeded = limit != null && speedKmhInt > limit + 5

        // Speed limit voice warning (throttled every 20s)
        if (speedExceeded && _uiState.value.speedAlertsEnabled && System.currentTimeMillis() - lastSpeedWarningMs > 20_000L) {
            lastSpeedWarningMs = System.currentTimeMillis()
            val warn = if (_uiState.value.language == AppLanguage.TURKISH)
                "Hız sınırı $limit kilometre" else "Speed limit $limit kilometers per hour"
            app.voiceNavigator.speak(warn, flush = false)
        }

        // Turn-by-turn distance-triggered Turkish/English TTS announcements
        if (targetManeuver != null) {
            val stage = announcedManeuverStage[targetManeuver.index] ?: 0
            val lang = _uiState.value.language
            when {
                distToNext <= 50.0 && stage < 3 -> {
                    announcedManeuverStage[targetManeuver.index] = 3
                    app.voiceNavigator.speak(targetManeuver.verbalPreInstruction)
                }
                distToNext in 51.0..180.0 && stage < 2 -> {
                    announcedManeuverStage[targetManeuver.index] = 2
                    val prefix = if (lang == AppLanguage.TURKISH)
                        "${GeoMath.formatDistance(distToNext, lang)} sonra "
                    else
                        "In ${GeoMath.formatDistance(distToNext, lang)}, "
                    app.voiceNavigator.speak(prefix + targetManeuver.verbalPreInstruction)
                }
                distToNext in 450.0..650.0 && stage < 1 -> {
                    announcedManeuverStage[targetManeuver.index] = 1
                    val prefix = if (lang == AppLanguage.TURKISH)
                        "500 metre sonra " else "In 500 meters, "
                    app.voiceNavigator.speak(prefix + targetManeuver.verbalPreInstruction)
                }
            }
        }

        // Off-route detection (> 50m away from route polyline for 3 fixes) -> Auto-Recalculate
        val shouldReroute = if (snap.distanceFromRouteMeters > 50.0) {
            offRouteStrikeCount++
            offRouteStrikeCount >= 3 && System.currentTimeMillis() - lastRerouteMs > 12_000L
        } else {
            offRouteStrikeCount = 0
            false
        }

        val updatedNav = nav.copy(
            currentManeuverIndex = mIdx,
            distanceToNextManeuverMeters = distToNext,
            remainingDistanceMeters = snap.remainingDistanceMeters,
            remainingDurationSeconds = estRemSec,
            currentSpeedKmh = speedKmhInt,
            speedLimitKmh = limit,
            isSpeedExceeded = speedExceeded,
            isRecalculating = shouldReroute || nav.isRecalculating,
            maxSpeedKmh = maxOf(nav.maxSpeedKmh, fix.speedKmh),
            traveledMeters = nav.traveledMeters + if (stepDist < 200.0) stepDist else 0.0
        )

        val camCmd = if (updatedNav.followCamera) {
            CameraCommand(
                lat = fix.lat,
                lon = fix.lon,
                zoom = if (speedKmhInt > 80) 15.8 else 17.2,
                tilt = if (_uiState.value.mapLayer == MapLayerType.VECTOR_3D) 55.0 else 0.0,
                bearing = fix.bearing.toDouble()
            )
        } else null

        _uiState.update {
            it.copy(
                activeNav = updatedNav,
                cameraCommand = camCmd ?: it.cameraCommand
            )
        }

        // Update background foreground service notification
        val notifTitle = targetManeuver?.instruction ?: nav.route.summary
        val notifSub = "${GeoMath.formatDistance(distToNext, _uiState.value.language)} • " +
            "${GeoMath.formatDistance(snap.remainingDistanceMeters, _uiState.value.language)} • " +
            GeoMath.formatEta(estRemSec)
        NavigationForegroundService.updateNotification(app, notifTitle, notifSub)

        if (shouldReroute) {
            recalculateActiveRoute(fix)
        }
    }

    private fun recalculateActiveRoute(fix: GpsFix) {
        lastRerouteMs = System.currentTimeMillis()
        offRouteStrikeCount = 0
        val destination = _uiState.value.selectedPlace ?: return

        viewModelScope.launch {
            val speech = if (_uiState.value.language == AppLanguage.TURKISH)
                "Rota yeniden hesaplanıyor" else "Recalculating route"
            app.voiceNavigator.speak(speech)

            val origin = PlaceResult(
                id = "reroute_origin",
                name = "GPS",
                address = "",
                lat = fix.lat,
                lon = fix.lon
            )
            val newRoutes = app.routingRepository.calculateRoutes(
                waypoints = buildList {
                    add(origin)
                    addAll(_uiState.value.intermediateStops)
                    add(destination)
                },
                options = _uiState.value.routeOptions,
                language = _uiState.value.language,
                isOnline = _uiState.value.isOnline
            )
            if (newRoutes.isNotEmpty()) {
                val best = newRoutes.first()
                announcedManeuverStage.clear()
                _uiState.update { state ->
                    state.copy(
                        routes = newRoutes,
                        selectedRouteIndex = 0,
                        activeNav = state.activeNav?.copy(
                            route = best,
                            currentManeuverIndex = 0,
                            remainingDistanceMeters = best.distanceMeters,
                            remainingDurationSeconds = best.durationSeconds,
                            isRecalculating = false
                        )
                    )
                }
            } else {
                _uiState.update { state ->
                    state.copy(activeNav = state.activeNav?.copy(isRecalculating = false))
                }
            }
        }
    }

    // --- Saved Places, Home/Work, Parked Car, Favorite Routes ---

    fun toggleFavoritePlace(place: PlaceResult) {
        viewModelScope.launch {
            val existing = savedPlaces.value.firstOrNull { it.id == place.id && it.type == "FAVORITE" }
            if (existing != null) {
                dao.deleteSavedPlace(existing.id)
                showBanner(if (_uiState.value.language == AppLanguage.TURKISH) "Favorilerden çıkarıldı" else "Removed from favorites")
            } else {
                dao.upsertSavedPlace(
                    SavedPlaceEntity(
                        id = place.id,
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

    fun saveParkedCarAtCurrentLocation() {
        val fix = _uiState.value.gpsFix
        val lat = fix?.lat ?: lastMapCenter.lat
        val lon = fix?.lon ?: lastMapCenter.lon
        viewModelScope.launch {
            dao.deleteSavedPlaceByType("PARKED_CAR")
            dao.upsertSavedPlace(
                SavedPlaceEntity(
                    id = "special_PARKED_CAR",
                    label = if (_uiState.value.language == AppLanguage.TURKISH) "Park Edilen Araç" else "Parked Car",
                    name = if (_uiState.value.language == AppLanguage.TURKISH) "Park Edilen Araç" else "Parked Car",
                    address = String.format(Locale.US, "%.5f, %.5f", lat, lon),
                    lat = lat,
                    lon = lon,
                    type = "PARKED_CAR"
                )
            )
            showBanner(
                if (_uiState.value.language == AppLanguage.TURKISH)
                    "Aracın park konumu kaydedildi" else "Parked car location saved"
            )
        }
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
                openSheet(MainSheetMode.SEARCH)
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

    fun saveCurrentRouteAsFavorite() {
        val route = _uiState.value.selectedRoute ?: return
        val dest = _uiState.value.selectedPlace ?: return
        val origin = route.waypoints.firstOrNull() ?: return
        viewModelScope.launch {
            dao.insertFavoriteRoute(
                FavoriteRouteEntity(
                    title = "${origin.name} → ${dest.name}",
                    originName = origin.name,
                    originLat = origin.lat,
                    originLon = origin.lon,
                    destName = dest.name,
                    destLat = dest.lat,
                    destLon = dest.lon,
                    mode = _uiState.value.routeOptions.mode.name
                )
            )
            showBanner(
                if (_uiState.value.language == AppLanguage.TURKISH)
                    "Rota favorilere kaydedildi" else "Route saved to favorites"
            )
        }
    }

    fun deleteFavoriteRoute(id: Long) {
        viewModelScope.launch { dao.deleteFavoriteRoute(id) }
    }

    // --- Offline Maps ---

    fun downloadOfflineRegion(spec: OfflineRegionSpec, pixelRatio: Float) {
        app.offlineMapManager.downloadRegion(
            spec = spec,
            styleUrl = OdaqMapStyleBuilder.OPENFREEMAP_LIBERTY_STYLE_URL,
            pixelRatio = pixelRatio
        )
    }

    fun deleteOfflineRegion(spec: OfflineRegionSpec) {
        app.offlineMapManager.deleteRegion(spec)
    }

    // --- Settings, Theme, Language, Privacy, Updates ---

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

    fun setTrafficOverlayEnabled(enabled: Boolean) {
        prefs.trafficOverlayEnabled = enabled
        _uiState.update {
            it.copy(
                trafficOverlayEnabled = enabled,
                routeOptions = it.routeOptions.copy(useLiveTraffic = enabled)
            )
        }
    }

    fun setVoiceEnabled(enabled: Boolean) {
        prefs.voiceGuidanceEnabled = enabled
        app.voiceNavigator.isEnabled = enabled
        _uiState.update { it.copy(voiceEnabled = enabled) }
    }

    fun setSpeedAlertsEnabled(enabled: Boolean) {
        prefs.speedAlertEnabled = enabled
        _uiState.update { it.copy(speedAlertsEnabled = enabled) }
    }

    fun setBatterySaverEnabled(enabled: Boolean) {
        prefs.batterySaverEnabled = enabled
        _uiState.update {
            it.copy(
                batterySaverEnabled = enabled,
                mapLayer = if (enabled) MapLayerType.VECTOR_2D else it.mapLayer
            )
        }
        if (_uiState.value.hasLocationPermission) {
            app.locationTracker.start(
                batterySaver = enabled,
                highFrequencyNav = _uiState.value.activeNav != null
            )
        }
    }

    fun setLocationHistoryEnabled(enabled: Boolean) {
        prefs.locationHistoryEnabled = enabled
        _uiState.update { it.copy(locationHistoryEnabled = enabled) }
    }

    fun clearAllLocalData() {
        viewModelScope.launch {
            dao.clearRecentSearches()
            dao.clearLocationHistory()
            dao.clearTripStats()
            showBanner(
                if (_uiState.value.language == AppLanguage.TURKISH)
                    "Arama, konum geçmişi ve yolculuk kayıtları temizlendi"
                else
                    "Search, location history, and trip logs cleared"
            )
        }
    }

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
                    _uiState.update {
                        it.copy(
                            updateStatusMessage = if (it.language == AppLanguage.TURKISH)
                                "Güncelleme denetlenemedi: ${res.message}"
                            else
                                "Update check failed: ${res.message}"
                        )
                    }
                }
            }
        }
    }

    fun installAvailableUpdate() {
        val info = _uiState.value.availableUpdate ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(updateDownloadProgress = 1) }
            val result = app.updateManager.downloadAndInstall(info) { pct ->
                _uiState.update { it.copy(updateDownloadProgress = pct) }
            }
            _uiState.update {
                it.copy(
                    updateDownloadProgress = null,
                    updateStatusMessage = when (result) {
                        UpdateInstallResult.InstallerLaunched ->
                            if (it.language == AppLanguage.TURKISH) "Android kurulum ekranı açıldı" else "Android installer opened"
                        UpdateInstallResult.NeedsUnknownSourcesPermission ->
                            if (it.language == AppLanguage.TURKISH) "Lütfen ODAQ MAPS için kurulum izni verin ve tekrar deneyin"
                            else "Allow install permission for ODAQ MAPS and retry"
                        is UpdateInstallResult.Failed -> result.reason
                    }
                )
            }
        }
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
        super.onCleared()
    }
}
