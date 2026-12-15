package com.odaq.maps.data.model

import kotlinx.serialization.Serializable

@Serializable
data class GeoPoint(
    val lat: Double,
    val lon: Double
)

enum class TransportMode(val valhallaCosting: String, val tomtomMode: String) {
    DRIVE("auto", "car"),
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

@Serializable
data class RouteOptions(
    val mode: TransportMode = TransportMode.DRIVE,
    val avoidTolls: Boolean = false,
    val avoidHighways: Boolean = false,
    val avoidFerries: Boolean = false,
    val useLiveTraffic: Boolean = true
)

@Serializable
data class LaneGuidance(
    val directions: List<String>, // e.g. ["left", "straight"]
    val isValid: Boolean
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
    val speedLimitKmh: Int? = null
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
data class NavigationRoute(
    val id: String,
    val summary: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val trafficDelaySeconds: Int = 0,
    val geometry: List<GeoPoint>,
    val maneuvers: List<RouteManeuver>,
    val source: String, // "Valhalla", "TomTom Traffic", "ODAQ Offline"
    val trafficSegments: List<TrafficDelaySegment> = emptyList(),
    val hasToll: Boolean = false,
    val hasFerry: Boolean = false,
    val waypoints: List<PlaceResult> = emptyList()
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
    val centerLon: Double
)

data class OfflineRegionStatus(
    val spec: OfflineRegionSpec,
    val isDownloaded: Boolean = false,
    val isDownloading: Boolean = false,
    val progressPercent: Int = 0,
    val sizeBytes: Long = 0L,
    val poiCount: Int = 0,
    val roadNodesCount: Int = 0,
    val lastUpdatedMillis: Long? = null
)

@Serializable
data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val releaseNotesTr: String,
    val releaseNotesEn: String,
    val releaseDate: String,
    val minAndroidSdk: Int = 26
)
