package com.odaq.maps.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SavedPlaceEntity::class,
        RecentSearchEntity::class,
        FavoriteRouteEntity::class,
        LocationHistoryEntity::class,
        TripStatEntity::class,
        OfflinePoiEntity::class,
        OfflineRegionMetaEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class OdaqMapsDatabase : RoomDatabase() {
    abstract fun dao(): OdaqMapsDao

    companion object {
        @Volatile
        private var INSTANCE: OdaqMapsDatabase? = null

        fun getInstance(context: Context): OdaqMapsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OdaqMapsDatabase::class.java,
                    "odaq_maps.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
