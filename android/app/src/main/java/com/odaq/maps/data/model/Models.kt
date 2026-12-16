package com.odaq.maps.data.model

import kotlinx.serialization.Serializable

@Serializable
data class GeoPoint(
    val lat: Double,
    val lon: Double
)

enum class TransportMode(val valhallaCosting: String, val tomtomMode: String) {
    DRIVE("auto", "car"),
    TRANSIT("bus", "bus"),
    WALK("pedestrian", "pedestrian"),
    BIKE("bicycle", "bicycle")
}

enum class MapThemeMode {
    AUTO,
    LIGHT,
    DARK,
    AMOLED
}

enum class MapLayerType {
    VECTOR_3D,
    VECTOR_2D,
    SATELLITE
}

enum class DistanceUnit {
    KM,
    MILES
}

enum class MapOrientationMode {
    NORTH_UP,
    HEADING_UP
}

/**
 * F20: Unified camera state machine modes so manual panning never fights GPS updates
 * and NORTH_UP is never overridden by movement bearing.
 */
enum class CameraMode {
    FREE_PAN,
    FOLLOW_NORTH_UP,
    FOLLOW_HEADING_UP,
    ROUTE_OVERVIEW
}

/**
 * F05: Distinct location permission granularity.
 */
enum class LocationPermissionLevel {
    NONE,
    COARSE,
    FINE
}

/**
 * F05: Distinct runtime location reliability state.
 */
enum class LocationState {
    NO_PERMISSION,
    COARSE_ONLY,
    GPS_DISABLED,
    WAITING_FIRST_FIX,
    WEAK_OR_STALE,
    RELIABLE
}

/**
 * F17: Explicit search lifecycle status (distinguishes searching, empty, network error).
 */
enum class SearchUiStatus {
    IDLE,
    SEARCHING,
    RESULTS,
    NO_RESULTS,
    NETWORK_ERROR
}

/**
 * F19: Three-state opening hours evaluation — never fabricates Open/Closed on ambiguous strings.
 */
enum class OpeningHoursState {
    OPEN,
    CLOSED,
    UNKNOWN
}

/**
 * F11: Explicit route traffic freshness classification.
 */
@Serializable
enum class RouteTrafficFreshness {
    LIVE,
    ESTIMATED,
    STALE,
    OFFLINE
}

enum class AppLanguage(val code: String, val localeTag: String) {
    TURKISH("tr", "tr-TR"),
    ENGLISH("en", "en-US")
}

enum class PoiCategory(
    val osmKey: String,
    val osmValue: String,
    val trLabel: String,
    val enLabel: String,
    val searchQueryTr: String
) {
    RESTAURANT("amenity", "restaurant", "Restoran", "Restaurants", "restoran"),
    CAFE("amenity", "cafe", "Kafe", "Cafes", "kafe"),
    FUEL("amenity", "fuel", "Benzinlik", "Gas", "akaryakıt benzinlik"),
    PHARMACY("amenity", "pharmacy", "Eczane", "Pharmacy", "eczane"),
    SUPERMARKET("shop", "supermarket", "Market", "Groceries", "market süpermarket"),
    HOSPITAL("amenity", "hospital", "Hastane", "Hospital", "hastane"),
    HOTEL("tourism", "hotel", "Otel", "Hotels", "otel"),
    PARKING("amenity", "parking", "Otopark", "Parking", "otopark"),
    MALL("shop", "mall", "AVM", "Malls", "alışveriş merkezi")
}

@Serializable
data class PlaceResult(
    val id: String,
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val category: String = "",
    val openingHours: String? = null,
    val phone: String? = null,
    val website: String? = null,
    val distanceMeters: Double? = null,
    val isOffline: Boolean = false
)

/**
 * F03 / F10: Trackable intermediate waypoint with explicit visited status.
 */
@Serializable
data class TripStop(
    val id: String,
    val place: PlaceResult,
    val visited: Boolean = false,
    val visitedAtMs: Long? = null,
    val routeShapeIndex: Int? = null
)

/**
 * F18: Candidate POI discovered along an active route corridor.
 */
@Serializable
data class AlongRoutePlace(
    val place: PlaceResult,
    val distanceAlongRouteMeters: Double,
    val lateralOffsetMeters: Double,
    val isOnRouteCorridor: Boolean,
    val detourSeconds: Int? = null // Only populated when computed by actual routing, never fabricated
)

@Serializable
data class RouteOptions(
    val mode: TransportMode = TransportMode.DRIVE,
    val avoidTolls: Boolean = false,
    val avoidHighways: Boolean = false,
    val avoidFerries: Boolean = false,
    val useLiveTraffic: Boolean = true
)

/**
 * F04: Request fingerprint matching a route calculation to its exact origin/destination/stops/options.
 */
data class RouteRequestSignature(
    val originLat: Double,
    val originLon: Double,
    val destinationId: String,
    val destinationLat: Double,
    val destinationLon: Double,
    val stopIds: List<String>,
    val options: RouteOptions
)

/**
 * F04: Explicit route preview state preventing stale routes from launching under a new destination.
 */
sealed interface RoutePreviewLoadState {
    data object Idle : RoutePreviewLoadState
    data class Loading(
        val requestId: Long,
        val signature: RouteRequestSignature
    ) : RoutePreviewLoadState

    data class Success(
        val requestId: Long,
        val signature: RouteRequestSignature,
        val routes: List<NavigationRoute>,
        val selectedIndex: Int = 0
    ) : RoutePreviewLoadState

    data class Error(
        val requestId: Long,
        val signature: RouteRequestSignature,
        val message: String
    ) : RoutePreviewLoadState
}

/**
 * F01: Real provider lane guidance supporting multi-direction arrows and active subset per lane.
 */
@Serializable
data class LaneGuidance(
    val directions: List<String>, // All painted markings on this lane, e.g. ["straight", "right"]
    val isValid: Boolean,
    val activeDirections: List<String> = if (isValid) directions else emptyList()
)

@Serializable
data class RouteManeuver(
    val index: Int,
    val type: Int,
    val instruction: String,
    val verbalPreInstruction: String,
    val verbalPostInstruction: String = "",
    val streetName: String = "",
    val lengthMeters: Double,
    val timeSeconds: Double,
    val beginShapeIndex: Int,
    val endShapeIndex: Int,
    val lat: Double,
    val lon: Double,
    val roundaboutExitCount: Int? = null,
    val lanes: List<LaneGuidance> = emptyList(),
    val speedLimitKmh: Int? = null // F02: Posted speed limit ONLY; null when unknown
)

@Serializable
data class TrafficDelaySegment(
    val startIndex: Int,
    val endIndex: Int,
    val severity: TrafficSeverity,
    val delaySeconds: Int = 0
)

enum class TrafficSeverity {
    FREE,
    MODERATE,
    HEAVY,
    CLOSED
}

@Serializable
data class TransitLeg(
    val mode: String, // WALK, BUS, SUBWAY, TRAM, RAIL, FERRY, REGIONAL_RAIL
    val lineName: String = "",
    val headsign: String = "",
    val fromName: String = "",
    val toName: String = "",
    val departureTimeLabel: String = "",
    val arrivalTimeLabel: String = "",
    val durationSeconds: Double = 0.0,
    val distanceMeters: Double = 0.0,
    val stopCount: Int = 0,
    val colorHex: String? = null
)

@Serializable
data class NavigationRoute(
    val id: String,
    val summary: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val trafficDelaySeconds: Int = 0,
    val geometry: List<GeoPoint>,
    val maneuvers: List<RouteManeuver>,
    val source: String, // "Valhalla", "TomTom Traffic", "Transitous GTFS", "ODAQ Offline"
    val trafficSegments: List<TrafficDelaySegment> = emptyList(),
    val hasToll: Boolean = false,
    val hasFerry: Boolean = false,
    val waypoints: List<PlaceResult> = emptyList(),
    val fetchedAtMillis: Long = System.currentTimeMillis(),
    val hasLiveTrafficData: Boolean = false,
    val trafficFreshness: RouteTrafficFreshness = RouteTrafficFreshness.ESTIMATED,
    val transitLegs: List<TransitLeg> = emptyList(),
    val transfers: Int = 0
)

/**
 * F03 / F10 / F21: Durable active trip state isolated from explore/search/preview UI state.
 */
@Serializable
data class ActiveTripSnapshot(
    val tripId: String,
    val destination: PlaceResult,
    val stops: List<TripStop> = emptyList(),
    val route: NavigationRoute,
    val alternativeRoutes: List<NavigationRoute> = emptyList(),
    val routeOptions: RouteOptions = RouteOptions(),
    val startedAtMs: Long = System.currentTimeMillis(),
    val lastShapeIndex: Int = 0,
    val distanceAlongRouteMeters: Double = 0.0,
    val currentManeuverIndex: Int = 0,
    val smoothedEtaSeconds: Double = route.durationSeconds,
    val maxSpeedKmh: Float = 0f,
    val speedSumKmh: Float = 0f,
    val speedSamples: Int = 0
)

@Serializable
data class TrafficIncident(
    val id: String,
    val type: IncidentType,
    val severity: TrafficSeverity,
    val title: String,
    val description: String,
    val roadName: String,
    val delaySeconds: Int,
    val lat: Double,
    val lon: Double
)

enum class IncidentType {
    ACCIDENT,
    ROAD_CLOSED,
    ROAD_WORKS,
    JAM,
    HAZARD
}

enum class TrafficProviderStatus {
    ACTIVE_TOMTOM,
    NO_API_KEY,
    QUOTA_EXCEEDED,
    OFFLINE,
    ERROR
}

data class TrafficState(
    val status: TrafficProviderStatus = TrafficProviderStatus.NO_API_KEY,
    val incidents: List<TrafficIncident> = emptyList(),
    val lastUpdatedMillis: Long? = null,
    val dailyRequestsUsed: Int = 0,
    val dailyRequestLimit: Int = 2000,
    val statusMessage: String = ""
)

/**
 * F08: Per-component verification state for offline packs.
 */
enum class OfflineComponentState {
    NOT_INSTALLED,
    DOWNLOADING,
    VERIFIED,
    FAILED,
    NOT_APPLICABLE
}

data class OfflineRegionSpec(
    val id: String,
    val nameTr: String,
    val nameEn: String,
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
    val minZoom: Double,
    val maxZoom: Double,
    val estimatedMb: Int,
    val centerLat: Double,
    val centerLon: Double,
    val supportsOfflineRouting: Boolean = true
)

data class OfflineRegionStatus(
    val spec: OfflineRegionSpec,
    val isDownloaded: Boolean = false,
    val isDownloading: Boolean = false,
    val progressPercent: Int = 0,
    val sizeBytes: Long = 0L,
    val poiCount: Int = 0,
    val roadNodesCount: Int = 0,
    val lastUpdatedMillis: Long? = null,
    val tilesState: OfflineComponentState = OfflineComponentState.NOT_INSTALLED,
    val poiState: OfflineComponentState = OfflineComponentState.NOT_INSTALLED,
    val graphState: OfflineComponentState = if (spec.supportsOfflineRouting) {
        OfflineComponentState.NOT_INSTALLED
    } else {
        OfflineComponentState.NOT_APPLICABLE
    },
    val tilesSizeBytes: Long = 0L,
    val graphSizeBytes: Long = 0L,
    val errorMessage: String? = null
) {
    val isRoutingReady: Boolean
        get() = spec.supportsOfflineRouting &&
            graphState == OfflineComponentState.VERIFIED &&
            roadNodesCount > 0
}

@Serializable
data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val releaseNotesTr: String,
    val releaseNotesEn: String,
    val releaseDate: String,
    val minAndroidSdk: Int = 26,
    val sizeBytes: Long = 0L,
    val sizeLabel: String = ""
)

/**
 * F22: Download progress that distinguishes indeterminate unknown-length downloads from real percentages.
 */
data class UpdateDownloadProgress(
    val percent: Int?,
    val bytesRead: Long,
    val totalBytes: Long?
)
