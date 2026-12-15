package com.odaq.maps.navigation

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class GpsFix(
    val lat: Double,
    val lon: Double,
    val speedKmh: Float,
    val bearing: Float,
    val accuracyMeters: Float,
    val timestampMs: Long,
    val provider: String
)

/**
 * Pure Android LocationManager tracker (zero Google Play Services dependency).
 * Supports high-precision GPS, Fused provider (Android 12+), battery-saver intervals,
 * and automatic GPS signal loss detection.
 */
class LocationTracker(context: Context) {
    private val locationManager = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val scope = CoroutineScope(Dispatchers.Default)

    private val _currentFix = MutableStateFlow<GpsFix?>(null)
    val currentFix: StateFlow<GpsFix?> = _currentFix.asStateFlow()

    private val _gpsSignalLost = MutableStateFlow(false)
    val gpsSignalLost: StateFlow<Boolean> = _gpsSignalLost.asStateFlow()

    private var watchdogJob: Job? = null
    private var isTracking = false
    private var lastFixTimeMs = 0L

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            lastFixTimeMs = System.currentTimeMillis()
            _gpsSignalLost.value = false
            val speedKmh = if (location.hasSpeed()) (location.speed * 3.6f).coerceAtLeast(0f) else 0f
            val bearing = if (location.hasBearing()) location.bearing else (_currentFix.value?.bearing ?: 0f)
            _currentFix.value = GpsFix(
                lat = location.latitude,
                lon = location.longitude,
                speedKmh = speedKmh,
                bearing = bearing,
                accuracyMeters = location.accuracy,
                timestampMs = lastFixTimeMs,
                provider = location.provider ?: "gps"
            )
        }

        @Deprecated("Required for API < 29 compatibility")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderDisabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) {
                _gpsSignalLost.value = true
            }
        }
        override fun onProviderEnabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) {
                _gpsSignalLost.value = false
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start(batterySaver: Boolean, highFrequencyNav: Boolean) {
        stop()
        val minTimeMs = when {
            batterySaver -> 4000L
            highFrequencyNav -> 1000L
            else -> 2000L
        }
        val minDistM = if (batterySaver) 10f else 1f

        val providers = buildList {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                locationManager.allProviders.contains(LocationManager.FUSED_PROVIDER)
            ) {
                add(LocationManager.FUSED_PROVIDER)
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
        }

        // Seed with last known location immediately for instant UX
        providers.firstNotNullOfOrNull { p ->
            runCatching { locationManager.getLastKnownLocation(p) }.getOrNull()
        }?.let { last ->
            listener.onLocationChanged(last)
        }

        providers.forEach { provider ->
            runCatching {
                locationManager.requestLocationUpdates(
                    provider,
                    minTimeMs,
                    minDistM,
                    listener,
                    Looper.getMainLooper()
                )
            }
        }

        isTracking = true
        lastFixTimeMs = System.currentTimeMillis()
        watchdogJob = scope.launch {
            while (isActive && isTracking) {
                delay(4000L)
                val elapsed = System.currentTimeMillis() - lastFixTimeMs
                if (elapsed > 14_000L && _currentFix.value != null) {
                    _gpsSignalLost.value = true
                }
            }
        }
    }

    fun stop() {
        isTracking = false
        watchdogJob?.cancel()
        watchdogJob = null
        runCatching { locationManager.removeUpdates(listener) }
    }
}
