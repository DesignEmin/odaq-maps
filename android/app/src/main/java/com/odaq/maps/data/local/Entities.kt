package com.odaq.maps.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "saved_places")
data class SavedPlaceEntity(
    @PrimaryKey val id: String,
    val label: String,
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val type: String, // "FAVORITE", "HOME", "WORK", "PARKED_CAR"
    val category: String = "",
    val createdAt: Long = System.currentTimeMillis()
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
    val createdAt: Long = System.currentTimeMillis()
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

@Entity(
    tableName = "offline_pois",
    indices = [Index(value = ["regionId"]), Index(value = ["nameLower"])]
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
    val website: String? = null
)

@Entity(tableName = "offline_region_meta")
data class OfflineRegionMetaEntity(
    @PrimaryKey val regionId: String,
    val mapLibreRegionId: Long,
    val sizeBytes: Long,
    val poiCount: Int,
    val roadNodesCount: Int,
    val updatedAt: Long
)
