package com.odaq.maps.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 2,
    exportSchema = false
)
abstract class OdaqMapsDatabase : RoomDatabase() {
    abstract fun dao(): OdaqMapsDao

    companion object {
        @Volatile
        private var INSTANCE: OdaqMapsDatabase? = null

        /**
         * Lossless v1 -> v2 migration preserving all user places, routes, history, stats, and offline data:
         * - F12/F14: saved_places composite PK (id, type) + source column
         * - F13: favorite_routes stops/avoidances/fingerprint columns
         * - F17: offline_pois Turkish-folded columns + index + SQLite backfill
         * - F08: offline_region_meta component-level verification columns
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. saved_places: migrate to composite primary key (id, type) + source
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_places_new` (
                        `id` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `address` TEXT NOT NULL,
                        `lat` REAL NOT NULL,
                        `lon` REAL NOT NULL,
                        `type` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `source` TEXT NOT NULL DEFAULT '',
                        PRIMARY KEY(`id`, `type`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `saved_places_new` (
                        `id`, `label`, `name`, `address`, `lat`, `lon`, `type`, `category`, `createdAt`, `source`
                    )
                    SELECT `id`, `label`, `name`, `address`, `lat`, `lon`, `type`, `category`, `createdAt`, ''
                    FROM `saved_places`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `saved_places`")
                db.execSQL("ALTER TABLE `saved_places_new` RENAME TO `saved_places`")

                // 2. favorite_routes: preserve existing routes, add full preference columns
                db.execSQL("ALTER TABLE `favorite_routes` ADD COLUMN `intermediateStopsJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE `favorite_routes` ADD COLUMN `avoidTolls` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `favorite_routes` ADD COLUMN `avoidHighways` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `favorite_routes` ADD COLUMN `avoidFerries` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `favorite_routes` ADD COLUMN `fingerprint` TEXT NOT NULL DEFAULT ''")

                // 3. offline_pois: add folded Turkish/ASCII search columns + index + backfill
                db.execSQL("ALTER TABLE `offline_pois` ADD COLUMN `nameFolded` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `offline_pois` ADD COLUMN `addressFolded` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `offline_pois` ADD COLUMN `categoryFolded` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_offline_pois_nameFolded` ON `offline_pois` (`nameFolded`)")

                fun foldExpr(col: String): String =
                    "LOWER(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE($col, 'İ','i'), 'I','i'), 'ı','i'), 'Ş','s'), 'ş','s'), 'Ğ','g'), 'ğ','g'), 'Ü','u'), 'ü','u'), 'Ö','o'), 'ö','o'), 'Ç','c'), 'ç','c'), 'Â','a'))"

                db.execSQL(
                    """
                    UPDATE `offline_pois`
                    SET `nameFolded` = ${foldExpr("`name`")},
                        `addressFolded` = ${foldExpr("`address`")},
                        `categoryFolded` = ${foldExpr("`category`")}
                    """.trimIndent()
                )

                // 4. offline_region_meta: add component verification columns (reconciled on app start)
                db.execSQL("ALTER TABLE `offline_region_meta` ADD COLUMN `tilesState` TEXT NOT NULL DEFAULT 'NOT_INSTALLED'")
                db.execSQL("ALTER TABLE `offline_region_meta` ADD COLUMN `poiState` TEXT NOT NULL DEFAULT 'NOT_INSTALLED'")
                db.execSQL("ALTER TABLE `offline_region_meta` ADD COLUMN `graphState` TEXT NOT NULL DEFAULT 'NOT_INSTALLED'")
                db.execSQL("ALTER TABLE `offline_region_meta` ADD COLUMN `tilesSizeBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `offline_region_meta` ADD COLUMN `graphSizeBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `offline_region_meta` ADD COLUMN `graphChecksum` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `offline_region_meta` ADD COLUMN `schemaVersion` INTEGER NOT NULL DEFAULT 2")
                db.execSQL("ALTER TABLE `offline_region_meta` ADD COLUMN `errorMessage` TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): OdaqMapsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OdaqMapsDatabase::class.java,
                    "odaq_maps.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
