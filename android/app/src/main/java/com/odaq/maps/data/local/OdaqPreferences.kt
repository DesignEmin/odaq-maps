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
 */
class OdaqPreferences(context: Context) {
    private val appContext = context.applicationContext

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("odaq_maps_prefs", Context.MODE_PRIVATE)

    val anonymousDeviceId: String
        get() {
            val existing = prefs.getString("anon_device_uuid", null)
            if (!existing.isNullOrBlank()) return existing
            val generated = UUID.randomUUID().toString()
            prefs.edit().putString("anon_device_uuid", generated).apply()
            return generated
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

    var trafficOverlayEnabled: Boolean
        get() = prefs.getBoolean("traffic_overlay", true)
        set(value) = prefs.edit().putBoolean("traffic_overlay", value).apply()

    var avoidTolls: Boolean
        get() = prefs.getBoolean("avoid_tolls", false)
        set(value) = prefs.edit().putBoolean("avoid_tolls", value).apply()

    var avoidHighways: Boolean
        get() = prefs.getBoolean("avoid_highways", false)
        set(value) = prefs.edit().putBoolean("avoid_highways", value).apply()

    var avoidFerries: Boolean
        get() = prefs.getBoolean("avoid_ferries", false)
        set(value) = prefs.edit().putBoolean("avoid_ferries", value).apply()

    val updateManifestUrl: String
        get() = BuildConfig.UPDATE_MANIFEST_URL
}
