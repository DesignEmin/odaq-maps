package com.odaq.maps.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OdaqMapsDao {
    // Saved Places (Favorites, Home, Work, Parked Car)
    @Query("SELECT * FROM saved_places ORDER BY createdAt DESC")
    fun observeSavedPlaces(): Flow<List<SavedPlaceEntity>>

    @Query("SELECT * FROM saved_places WHERE type = :type ORDER BY createdAt DESC LIMIT 1")
    suspend fun getPlaceByType(type: String): SavedPlaceEntity?

    @Query("SELECT * FROM saved_places WHERE type = 'FAVORITE' ORDER BY createdAt DESC")
    fun observeFavorites(): Flow<List<SavedPlaceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedPlace(place: SavedPlaceEntity)

    @Query("DELETE FROM saved_places WHERE id = :id")
    suspend fun deleteSavedPlace(id: String)

    @Query("DELETE FROM saved_places WHERE type = :type")
    suspend fun deleteSavedPlaceByType(type: String)

    // Recent Searches
    @Query("SELECT * FROM recent_searches ORDER BY timestamp DESC LIMIT 20")
    fun observeRecentSearches(): Flow<List<RecentSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecentSearch(search: RecentSearchEntity)

    @Query("DELETE FROM recent_searches")
    suspend fun clearRecentSearches()

    // Favorite Routes
    @Query("SELECT * FROM favorite_routes ORDER BY createdAt DESC")
    fun observeFavoriteRoutes(): Flow<List<FavoriteRouteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavoriteRoute(route: FavoriteRouteEntity)

    @Query("DELETE FROM favorite_routes WHERE id = :id")
    suspend fun deleteFavoriteRoute(id: Long)

    // Opt-in Location History
    @Query("SELECT * FROM location_history ORDER BY timestamp DESC LIMIT 200")
    fun observeLocationHistory(): Flow<List<LocationHistoryEntity>>

    @Insert
    suspend fun insertLocationHistory(point: LocationHistoryEntity)

    @Query("DELETE FROM location_history")
    suspend fun clearLocationHistory()

    // Trip Statistics
    @Query("SELECT * FROM trip_stats ORDER BY completedAt DESC LIMIT 50")
    fun observeTripStats(): Flow<List<TripStatEntity>>

    @Insert
    suspend fun insertTripStat(stat: TripStatEntity)

    @Query("DELETE FROM trip_stats")
    suspend fun clearTripStats()

    // Offline POIs
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOfflinePois(pois: List<OfflinePoiEntity>)

    @Query(
        """
        SELECT * FROM offline_pois
        WHERE nameLower LIKE '%' || :queryLower || '%'
           OR LOWER(address) LIKE '%' || :queryLower || '%'
           OR LOWER(category) LIKE '%' || :queryLower || '%'
        LIMIT :limit
        """
    )
    suspend fun searchOfflinePois(queryLower: String, limit: Int = 25): List<OfflinePoiEntity>

    @Query("DELETE FROM offline_pois WHERE regionId = :regionId")
    suspend fun deleteOfflinePoisForRegion(regionId: String)

    @Query("SELECT COUNT(*) FROM offline_pois WHERE regionId = :regionId")
    suspend fun countOfflinePoisForRegion(regionId: String): Int

    // Offline Region Metadata
    @Query("SELECT * FROM offline_region_meta")
    fun observeOfflineRegions(): Flow<List<OfflineRegionMetaEntity>>

    @Query("SELECT * FROM offline_region_meta WHERE regionId = :regionId LIMIT 1")
    suspend fun getOfflineRegion(regionId: String): OfflineRegionMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOfflineRegion(meta: OfflineRegionMetaEntity)

    @Query("DELETE FROM offline_region_meta WHERE regionId = :regionId")
    suspend fun deleteOfflineRegion(regionId: String)
}
