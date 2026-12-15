package com.odaq.maps.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * F12 / F14: Composite primary key (id, type) allows a place to simultaneously be
 * HOME / WORK / PARKED_CAR and FAVORITE without REPLACE clobbering.
 * `source` records "AUTO_GPS" vs "MANUAL" for parked-car transparency.
 */
@Entity(
    tableName = "saved_places",
    primaryKeys = ["id", "type"]
)
data class SavedPlaceEntity(
    val id: String,
    val label: String,
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val type: String, // "FAVORITE", "HOME", "WORK", "PARKED_CAR"
    val category: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val source: String = "" // "AUTO_GPS", "MANUAL", or ""
)

@Entity(tableName = "recent_searches")
data class RecentSearchEntity(
    @PrimaryKey val query: String,
    val placeName: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * F13: Preserves full route configuration (mode, ordered intermediate stops, avoidances, fingerprint).
 */
@Entity(tableName = "favorite_routes")
data class FavoriteRouteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val originName: String,
    val originLat: Double,
    val originLon: Double,
    val destName: String,
    val destLat: Double,
    val destLon: Double,
    val mode: String,
    val createdAt: Long = System.currentTimeMillis(),
    val intermediateStopsJson: String = "[]",
    val avoidTolls: Boolean = false,
    val avoidHighways: Boolean = false,
    val avoidFerries: Boolean = false,
    val fingerprint: String = ""
)

@Entity(tableName = "location_history")
data class LocationHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val lat: Double,
    val lon: Double,
    val speedKmh: Float,
    val accuracyMeters: Float,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "trip_stats")
data class TripStatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val destinationName: String,
    val distanceMeters: Double,
    val durationSeconds: Long,
    val maxSpeedKmh: Float,
    val avgSpeedKmh: Float,
    val mode: String,
    val completedAt: Long = System.currentTimeMillis()
)

/**
 * F17: Pre-folded Turkish/ASCII search columns enable fast diacritic-insensitive SQLite queries.
 */
@Entity(
    tableName = "offline_pois",
    indices = [
        Index(value = ["regionId"]),
        Index(value = ["nameLower"]),
        Index(value = ["nameFolded"])
    ]
)
data class OfflinePoiEntity(
    @PrimaryKey val id: String,
    val regionId: String,
    val name: String,
    val nameLower: String,
    val address: String,
    val category: String,
    val lat: Double,
    val lon: Double,
    val openingHours: String? = null,
    val phone: String? = null,
    val website: String? = null,
    val nameFolded: String = "",
    val addressFolded: String = "",
    val categoryFolded: String = ""
)

/**
 * F08: Per-component verification metadata so incomplete/failed packs never appear 100% ready.
 */
@Entity(tableName = "offline_region_meta")
data class OfflineRegionMetaEntity(
    @PrimaryKey val regionId: String,
    val mapLibreRegionId: Long,
    val sizeBytes: Long,
    val poiCount: Int,
    val roadNodesCount: Int,
    val updatedAt: Long,
    val tilesState: String = "NOT_INSTALLED",
    val poiState: String = "NOT_INSTALLED",
    val graphState: String = "NOT_INSTALLED",
    val tilesSizeBytes: Long = 0L,
    val graphSizeBytes: Long = 0L,
    val graphChecksum: String = "",
    val schemaVersion: Int = 2,
    val errorMessage: String = ""
)
