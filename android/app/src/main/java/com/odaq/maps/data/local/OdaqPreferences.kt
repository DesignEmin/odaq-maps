package com.odaq.maps.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.odaq.maps.BuildConfig
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.MapThemeMode
import java.time.LocalDate

class OdaqPreferences(context: Context) {
    private val appContext = context.applicationContext

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("odaq_maps_prefs", Context.MODE_PRIVATE)

    private val securePrefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            "odaq_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (_: Exception) {
        appContext.getSharedPreferences("odaq_secure_fallback", Context.MODE_PRIVATE)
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

    var tomTomApiKey: String
        get() = securePrefs.getString("tomtom_api_key", null)
            ?.takeIf { it.isNotBlank() }
            ?: BuildConfig.DEFAULT_TOMTOM_API_KEY
        set(value) = securePrefs.edit().putString("tomtom_api_key", value.trim()).apply()

    var updateManifestUrl: String
        get() = prefs.getString("update_manifest_url", BuildConfig.UPDATE_MANIFEST_URL)
            ?: BuildConfig.UPDATE_MANIFEST_URL
        set(value) = prefs.edit().putString("update_manifest_url", value.trim()).apply()

    // Daily TomTom free quota protection (conservative hard cap to never incur paid charges)
    var dailyTomTomCap: Int
        get() = prefs.getInt("tomtom_daily_cap", 2000)
        set(value) = prefs.edit().putInt("tomtom_daily_cap", value.coerceIn(100, 2400)).apply()

    fun getDailyTomTomUsage(): Int {
        val today = LocalDate.now().toString()
        val storedDate = prefs.getString("tomtom_usage_date", "")
        if (storedDate != today) {
            prefs.edit()
                .putString("tomtom_usage_date", today)
                .putInt("tomtom_usage_count", 0)
                .apply()
            return 0
        }
        return prefs.getInt("tomtom_usage_count", 0)
    }

    fun incrementTomTomUsage(cost: Int = 1): Int {
        val current = getDailyTomTomUsage()
        val next = current + cost
        prefs.edit()
            .putString("tomtom_usage_date", LocalDate.now().toString())
            .putInt("tomtom_usage_count", next)
            .apply()
        return next
    }

    fun hasTomTomQuotaRemaining(cost: Int = 1): Boolean {
        return getDailyTomTomUsage() + cost <= dailyTomTomCap
    }
}
