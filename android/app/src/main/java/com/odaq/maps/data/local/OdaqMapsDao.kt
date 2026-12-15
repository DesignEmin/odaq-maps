package com.odaq.maps.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface OdaqMapsDao {
    // Saved Places (Favorites, Home, Work, Parked Car) — F12/F13/F14
    @Query("SELECT * FROM saved_places ORDER BY createdAt DESC")
    fun observeSavedPlaces(): Flow<List<SavedPlaceEntity>>

    @Query("SELECT * FROM saved_places WHERE type = :type ORDER BY createdAt DESC LIMIT 1")
    suspend fun getPlaceByType(type: String): SavedPlaceEntity?

    @Query("SELECT * FROM saved_places WHERE id = :id AND type = :type LIMIT 1")
    suspend fun getSavedPlace(id: String, type: String): SavedPlaceEntity?

    @Query("SELECT * FROM saved_places WHERE type = 'FAVORITE' ORDER BY createdAt DESC")
    fun observeFavorites(): Flow<List<SavedPlaceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedPlace(place: SavedPlaceEntity)

    @Query("UPDATE saved_places SET name = :name, label = :label WHERE id = :id AND type = :type")
    suspend fun updateSavedPlaceName(id: String, type: String, name: String, label: String)

    @Query("DELETE FROM saved_places WHERE id = :id AND type = :type")
    suspend fun deleteSavedPlace(id: String, type: String)

    @Query("DELETE FROM saved_places WHERE type = :type")
    suspend fun deleteSavedPlaceByType(type: String)

    @Query("DELETE FROM saved_places")
    suspend fun clearAllSavedPlaces()

    @Query("SELECT COUNT(*) FROM saved_places")
    suspend fun countSavedPlaces(): Int

    // Recent Searches
    @Query("SELECT * FROM recent_searches ORDER BY timestamp DESC LIMIT 20")
    fun observeRecentSearches(): Flow<List<RecentSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecentSearch(search: RecentSearchEntity)

    @Query("DELETE FROM recent_searches")
    suspend fun clearRecentSearches()

    @Query("SELECT COUNT(*) FROM recent_searches")
    suspend fun countRecentSearches(): Int

    // Favorite Routes — F13
    @Query("SELECT * FROM favorite_routes ORDER BY createdAt DESC")
    fun observeFavoriteRoutes(): Flow<List<FavoriteRouteEntity>>

    @Query("SELECT * FROM favorite_routes WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun findFavoriteRouteByFingerprint(fingerprint: String): FavoriteRouteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavoriteRoute(route: FavoriteRouteEntity): Long

    @Query("UPDATE favorite_routes SET title = :title WHERE id = :id")
    suspend fun updateFavoriteRouteTitle(id: Long, title: String)

    @Query("DELETE FROM favorite_routes WHERE id = :id")
    suspend fun deleteFavoriteRoute(id: Long)

    @Query("DELETE FROM favorite_routes")
    suspend fun clearAllFavoriteRoutes()

    @Query("SELECT COUNT(*) FROM favorite_routes")
    suspend fun countFavoriteRoutes(): Int

    // Opt-in Location History — F15/F16
    @Query("SELECT * FROM location_history ORDER BY timestamp DESC LIMIT 200")
    fun observeLocationHistory(): Flow<List<LocationHistoryEntity>>

    @Insert
    suspend fun insertLocationHistory(point: LocationHistoryEntity)

    @Query("DELETE FROM location_history")
    suspend fun clearLocationHistory()

    @Query("SELECT COUNT(*) FROM location_history")
    suspend fun countLocationHistory(): Int

    // Trip Statistics
    @Query("SELECT * FROM trip_stats ORDER BY completedAt DESC LIMIT 50")
    fun observeTripStats(): Flow<List<TripStatEntity>>

    @Insert
    suspend fun insertTripStat(stat: TripStatEntity)

    @Query("DELETE FROM trip_stats")
    suspend fun clearTripStats()

    @Query("SELECT COUNT(*) FROM trip_stats")
    suspend fun countTripStats(): Int

    // Offline POIs — F08/F17
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOfflinePois(pois: List<OfflinePoiEntity>)

    @Transaction
    suspend fun replaceOfflinePoisForRegion(regionId: String, pois: List<OfflinePoiEntity>) {
        deleteOfflinePoisForRegion(regionId)
        if (pois.isNotEmpty()) {
            pois.chunked(500).forEach { batch -> insertOfflinePois(batch) }
        }
    }

    @Query(
        """
        SELECT * FROM offline_pois
        WHERE nameFolded LIKE '%' || :queryFolded || '%'
           OR addressFolded LIKE '%' || :queryFolded || '%'
           OR categoryFolded LIKE '%' || :queryFolded || '%'
           OR nameLower LIKE '%' || :queryLower || '%'
        ORDER BY ((lat - :refLat) * (lat - :refLat) + (lon - :refLon) * (lon - :refLon) * :cosLatSq) ASC
        LIMIT :limit
        """
    )
    suspend fun searchOfflinePoisNearest(
        queryFolded: String,
        queryLower: String,
        refLat: Double,
        refLon: Double,
        cosLatSq: Double,
        limit: Int = 60
    ): List<OfflinePoiEntity>

    @Query(
        """
        SELECT * FROM offline_pois
        WHERE nameFolded LIKE '%' || :queryFolded || '%'
           OR addressFolded LIKE '%' || :queryFolded || '%'
           OR categoryFolded LIKE '%' || :queryFolded || '%'
           OR nameLower LIKE '%' || :queryLower || '%'
        LIMIT :limit
        """
    )
    suspend fun searchOfflinePois(
        queryFolded: String,
        queryLower: String,
        limit: Int = 60
    ): List<OfflinePoiEntity>

    @Query("DELETE FROM offline_pois WHERE regionId = :regionId")
    suspend fun deleteOfflinePoisForRegion(regionId: String)

    @Query("DELETE FROM offline_pois")
    suspend fun clearAllOfflinePois()

    @Query("SELECT COUNT(*) FROM offline_pois WHERE regionId = :regionId")
    suspend fun countOfflinePoisForRegion(regionId: String): Int

    // Offline Region Metadata — F08
    @Query("SELECT * FROM offline_region_meta")
    fun observeOfflineRegions(): Flow<List<OfflineRegionMetaEntity>>

    @Query("SELECT * FROM offline_region_meta")
    suspend fun getAllOfflineRegions(): List<OfflineRegionMetaEntity>

    @Query("SELECT * FROM offline_region_meta WHERE regionId = :regionId LIMIT 1")
    suspend fun getOfflineRegion(regionId: String): OfflineRegionMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOfflineRegion(meta: OfflineRegionMetaEntity)

    @Query("DELETE FROM offline_region_meta WHERE regionId = :regionId")
    suspend fun deleteOfflineRegion(regionId: String)

    @Query("DELETE FROM offline_region_meta")
    suspend fun clearAllOfflineRegions()
}
