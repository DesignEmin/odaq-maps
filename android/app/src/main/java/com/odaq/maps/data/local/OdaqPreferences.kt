package com.odaq.maps.data.local

import android.content.Context
import android.content.SharedPreferences
import com.odaq.maps.BuildConfig
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.DistanceUnit
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.MapThemeMode
import java.util.UUID

/**
 * Clean consumer-only user preferences (zero API keys, zero admin or server settings).
 * F11: Separates trafficOverlayEnabled (map display) from trafficRoutingEnabled (route calculation).
 * F15/F16/F23: Explicit controls for location history, battery saver, opt-in anonymous usage metrics,
 * and verifiable full-reset/device-id rotation.
 */
class OdaqPreferences(context: Context) {
    private val appContext = context.applicationContext

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val anonymousDeviceId: String
        get() {
            val existing = prefs.getString(KEY_ANON_DEVICE_UUID, null)
            if (!existing.isNullOrBlank()) return existing
            val generated = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_ANON_DEVICE_UUID, generated).apply()
            return generated
        }

    fun resetAnonymousDeviceId(): String {
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_ANON_DEVICE_UUID, generated).commit()
        return generated
    }

    /**
     * F23: Opt-in anonymous device/usage counting sent to ODAQ proxy (X-ODAQ-Device-ID).
     * Default OFF so fresh installs never send persistent device identifiers without user consent.
     */
    var anonymousTelemetryEnabled: Boolean
        get() = prefs.getBoolean(KEY_ANON_TELEMETRY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ANON_TELEMETRY, value).apply()
        }

    var language: AppLanguage
        get() = if (prefs.getString("lang", "tr") == "en") AppLanguage.ENGLISH else AppLanguage.TURKISH
        set(value) = prefs.edit().putString("lang", value.code).apply()

    var themeMode: MapThemeMode
        get() = runCatching {
            MapThemeMode.valueOf(prefs.getString("theme_mode", MapThemeMode.AUTO.name)!!)
        }.getOrDefault(MapThemeMode.AUTO)
        set(value) = prefs.edit().putString("theme_mode", value.name).apply()

    var mapLayer: MapLayerType
        get() = runCatching {
            MapLayerType.valueOf(prefs.getString("map_layer", MapLayerType.VECTOR_3D.name)!!)
        }.getOrDefault(MapLayerType.VECTOR_3D)
        set(value) = prefs.edit().putString("map_layer", value.name).apply()

    var distanceUnit: DistanceUnit
        get() = runCatching {
            DistanceUnit.valueOf(prefs.getString("distance_unit", DistanceUnit.KM.name)!!)
        }.getOrDefault(DistanceUnit.KM)
        set(value) = prefs.edit().putString("distance_unit", value.name).apply()

    var hasDismissedLocationRationale: Boolean
        get() = prefs.getBoolean("dismissed_location_rationale", false)
        set(value) = prefs.edit().putBoolean("dismissed_location_rationale", value).apply()

    var voiceGuidanceEnabled: Boolean
        get() = prefs.getBoolean("voice_guidance", true)
        set(value) = prefs.edit().putBoolean("voice_guidance", value).apply()

    var speedAlertEnabled: Boolean
        get() = prefs.getBoolean("speed_alert", true)
        set(value) = prefs.edit().putBoolean("speed_alert", value).apply()

    var locationHistoryEnabled: Boolean
        get() = prefs.getBoolean("location_history_enabled", false) // Privacy-first: default OFF
        set(value) = prefs.edit().putBoolean("location_history_enabled", value).apply()

    var batterySaverEnabled: Boolean
        get() = prefs.getBoolean("battery_saver", false)
        set(value) = prefs.edit().putBoolean("battery_saver", value).apply()

    /**
     * F11: Controls visual traffic colors & incident markers on the map ONLY.
     */
    var trafficOverlayEnabled: Boolean
        get() = prefs.getBoolean("traffic_overlay", true)
        set(value) = prefs.edit().putBoolean("traffic_overlay", value).apply()

    /**
     * F11: Controls whether live traffic data is used during route calculation independently of map visuals.
     */
    var trafficRoutingEnabled: Boolean
        get() = prefs.getBoolean("traffic_routing", true)
        set(value) = prefs.edit().putBoolean("traffic_routing", value).apply()

    var avoidTolls: Boolean
        get() = prefs.getBoolean("avoid_tolls", false)
        set(value) = prefs.edit().putBoolean("avoid_tolls", value).apply()

    var avoidHighways: Boolean
        get() = prefs.getBoolean("avoid_highways", false)
        set(value) = prefs.edit().putBoolean("avoid_highways", value).apply()

    var avoidFerries: Boolean
        get() = prefs.getBoolean("avoid_ferries", false)
        set(value) = prefs.edit().putBoolean("avoid_ferries", value).apply()

    /**
     * F21: Durable active trip JSON snapshot for Activity recreation / process restoration.
     */
    var activeTripSnapshotJson: String?
        get() = prefs.getString(KEY_ACTIVE_TRIP_JSON, null)
        set(value) {
            if (value == null) {
                prefs.edit().remove(KEY_ACTIVE_TRIP_JSON).commit()
            } else {
                prefs.edit().putString(KEY_ACTIVE_TRIP_JSON, value).apply()
            }
        }

    /**
     * F22: Pending verified APK install state across Unknown Sources permission screen round-trip.
     */
    var pendingUpdateApkPath: String?
        get() = prefs.getString(KEY_PENDING_UPDATE_APK, null)
        set(value) {
            if (value == null) {
                prefs.edit().remove(KEY_PENDING_UPDATE_APK).apply()
            } else {
                prefs.edit().putString(KEY_PENDING_UPDATE_APK, value).apply()
            }
        }

    var pendingUpdateSha256: String?
        get() = prefs.getString(KEY_PENDING_UPDATE_SHA, null)
        set(value) {
            if (value == null) {
                prefs.edit().remove(KEY_PENDING_UPDATE_SHA).apply()
            } else {
                prefs.edit().putString(KEY_PENDING_UPDATE_SHA, value).apply()
            }
        }

    val updateManifestUrl: String
        get() = BuildConfig.UPDATE_MANIFEST_URL

    /**
     * F15/F23: Synchronously clears all preferences including anonymous device UUID.
     */
    fun clearAllPreferences(): Boolean {
        return prefs.edit().clear().commit()
    }

    companion object {
        const val PREFS_NAME = "odaq_maps_prefs"
        private const val KEY_ANON_DEVICE_UUID = "anon_device_uuid"
        private const val KEY_ANON_TELEMETRY = "anon_telemetry_enabled"
        private const val KEY_ACTIVE_TRIP_JSON = "active_trip_snapshot_json"
        private const val KEY_PENDING_UPDATE_APK = "pending_update_apk_path"
        private const val KEY_PENDING_UPDATE_SHA = "pending_update_sha256"
    }
}
