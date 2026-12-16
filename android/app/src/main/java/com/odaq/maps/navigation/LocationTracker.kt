package com.odaq.maps.navigation

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import com.odaq.maps.data.model.LocationPermissionLevel
import com.odaq.maps.data.model.LocationState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * F05: Preserves true measurement timestamp, monotonic elapsedRealtimeNanos, provider,
 * cache provenance, and nullable speed/bearing (never fabricates 0 km/h or 0° bearing).
 */
data class GpsFix(
    val lat: Double,
    val lon: Double,
    val speedKmh: Float?,
    val bearing: Float?,
    val accuracyMeters: Float,
    val timestampMs: Long,
    val elapsedRealtimeNanos: Long,
    val provider: String,
    val isCached: Boolean = false
) {
    fun ageMs(nowElapsedNanos: Long = SystemClock.elapsedRealtimeNanos()): Long {
        if (elapsedRealtimeNanos <= 0L) return Long.MAX_VALUE
        return ((nowElapsedNanos - elapsedRealtimeNanos).coerceAtLeast(0L)) / 1_000_000L
    }
}

/**
 * F05: Pure JVM evaluator for multi-provider arbitration and location reliability classification.
 */
object LocationQualityEvaluator {
    const val MAX_RELIABLE_AGE_MS = 15_000L
    const val MAX_RELIABLE_ACCURACY_METERS = 35f
    const val MAX_CACHED_SEED_AGE_MS = 5 * 60 * 1000L
    const val FIRST_FIX_TIMEOUT_MS = 12_000L

    private fun providerRank(provider: String): Int = when (provider.lowercase()) {
        "gps" -> 3
        "fused" -> 2
        "network" -> 1
        else -> 0
    }

    /**
     * Decides whether [candidate] should supersede [current] across GPS, Fused, and Network providers.
     */
    fun isBetterFix(candidate: GpsFix, current: GpsFix?): Boolean {
        if (current == null) return true
        // Never let a cached lastKnownLocation replace a live fix
        if (candidate.isCached && !current.isCached) return false
        // Always let a live fix replace a cached seed
        if (!candidate.isCached && current.isCached) return true

        val timeDeltaMs = (candidate.elapsedRealtimeNanos - current.elapsedRealtimeNanos) / 1_000_000L
        // Significantly newer (> 12s) always wins
        if (timeDeltaMs > 12_000L) return true
        // Older than current by > 2s loses
        if (timeDeltaMs < -2_000L) return false

        val accDelta = candidate.accuracyMeters - current.accuracyMeters
        val isMoreAccurate = accDelta < -5f
        val isSignificantlyLessAccurate = accDelta > 25f
        val sameProvider = candidate.provider.equals(current.provider, ignoreCase = true)
        val candRank = providerRank(candidate.provider)
        val currRank = providerRank(current.provider)
        val higherProvider = candRank > currRank
        val lowerProvider = candRank < currRank

        return when {
            // Prevent GPS <-> Fused/Network ping-pong jitter while GPS is fresh (< 3.5s)
            lowerProvider && timeDeltaMs < 3_500L && !isMoreAccurate -> false
            isMoreAccurate && timeDeltaMs >= -500L -> true
            timeDeltaMs >= 0L && sameProvider -> true
            timeDeltaMs >= 0L && higherProvider && !isSignificantlyLessAccurate -> true
            // Fallback to lower-rank provider once higher-rank provider is >= 3.5s quiet
            timeDeltaMs >= 3_500L && !isSignificantlyLessAccurate -> true
            else -> false
        }
    }

    /**
     * Classifies the overall location reliability state for UI, route snapping, arrival, and parked car.
     */
    fun classifyState(
        permissionLevel: LocationPermissionLevel,
        gpsEnabled: Boolean,
        fix: GpsFix?,
        nowElapsedNanos: Long,
        maxAgeMs: Long = MAX_RELIABLE_AGE_MS,
        maxReliableAccuracyMeters: Float = MAX_RELIABLE_ACCURACY_METERS
    ): LocationState {
        if (permissionLevel == LocationPermissionLevel.NONE) return LocationState.NO_PERMISSION
        if (!gpsEnabled) return LocationState.GPS_DISABLED
        if (permissionLevel == LocationPermissionLevel.COARSE) return LocationState.COARSE_ONLY
        if (fix == null) return LocationState.WAITING_FIRST_FIX

        val ageMs = fix.ageMs(nowElapsedNanos)
        if (fix.isCached || ageMs > maxAgeMs) return LocationState.WEAK_OR_STALE
        if (fix.accuracyMeters <= 0f || fix.accuracyMeters > maxReliableAccuracyMeters) {
            return LocationState.WEAK_OR_STALE
        }
        return LocationState.RELIABLE
    }
}

/**
 * Pure Android LocationManager tracker (zero Google Play Services dependency).
 * F05: True timestamps, monotonic elapsedRealtimeNanos, provider arbitration, first-fix & staleness watchdog.
 * F16: Battery-saver intervals that preserve active navigation accuracy.
 */
class LocationTracker(context: Context) {
    private val locationManager = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _currentFix = MutableStateFlow<GpsFix?>(null)
    val currentFix: StateFlow<GpsFix?> = _currentFix.asStateFlow()

    private val _gpsSignalLost = MutableStateFlow(false)
    val gpsSignalLost: StateFlow<Boolean> = _gpsSignalLost.asStateFlow()

    private val _waitingForFirstFixTimedOut = MutableStateFlow(false)
    val waitingForFirstFixTimedOut: StateFlow<Boolean> = _waitingForFirstFixTimedOut.asStateFlow()

    private var watchdogJob: Job? = null
    private var isTracking = false
    private var trackingStartedElapsedNanos = 0L

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val fix = locationToFix(location, isCached = false)
            if (LocationQualityEvaluator.isBetterFix(fix, _currentFix.value)) {
                _currentFix.value = fix
                _gpsSignalLost.value = false
                _waitingForFirstFixTimedOut.value = false
            }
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
                // Do not clear signalLost until a fresh fix actually arrives
            }
        }
    }

    private fun locationToFix(location: Location, isCached: Boolean): GpsFix {
        val speedKmh = if (location.hasSpeed() && location.speed.isFinite() && location.speed >= 0f) {
            location.speed * 3.6f
        } else {
            null
        }
        val bearing = if (location.hasBearing() && location.bearing.isFinite()) {
            ((location.bearing % 360f) + 360f) % 360f
        } else {
            null
        }
        val accuracy = if (location.hasAccuracy() && location.accuracy.isFinite() && location.accuracy > 0f) {
            location.accuracy
        } else {
            999f
        }
        return GpsFix(
            lat = location.latitude,
            lon = location.longitude,
            speedKmh = speedKmh,
            bearing = bearing,
            accuracyMeters = accuracy,
            timestampMs = location.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
            elapsedRealtimeNanos = location.elapsedRealtimeNanos.takeIf { it > 0L }
                ?: SystemClock.elapsedRealtimeNanos(),
            provider = location.provider ?: "unknown",
            isCached = isCached
        )
    }

    @SuppressLint("MissingPermission")
    fun start(batterySaver: Boolean, highFrequencyNav: Boolean) {
        stop()
        // F16: Keep active navigation responsive even in battery saver
        val minTimeMs = when {
            highFrequencyNav && batterySaver -> 1500L
            highFrequencyNav -> 500L
            batterySaver -> 5000L
            else -> 2000L
        }
        val minDistM = when {
            highFrequencyNav && batterySaver -> 3f
            highFrequencyNav -> 0f
            batterySaver -> 15f
            else -> 2f
        }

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

        // Seed only with reasonably recent cached location, clearly marked isCached = true
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val bestCached = providers.mapNotNull { p ->
            runCatching { locationManager.getLastKnownLocation(p) }.getOrNull()
        }.map { locationToFix(it, isCached = true) }
            .filter { it.ageMs(nowNanos) <= LocationQualityEvaluator.MAX_CACHED_SEED_AGE_MS }
            .minByOrNull { it.ageMs(nowNanos) }

        if (bestCached != null && _currentFix.value == null) {
            _currentFix.value = bestCached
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
        trackingStartedElapsedNanos = nowNanos
        _waitingForFirstFixTimedOut.value = false

        watchdogJob = scope.launch {
            while (isActive && isTracking) {
                delay(3000L)
                val now = SystemClock.elapsedRealtimeNanos()
                val fix = _currentFix.value
                if (fix == null || fix.isCached) {
                    val waitMs = (now - trackingStartedElapsedNanos) / 1_000_000L
                    if (waitMs > LocationQualityEvaluator.FIRST_FIX_TIMEOUT_MS) {
                        _waitingForFirstFixTimedOut.value = true
                        _gpsSignalLost.value = true
                    }
                } else {
                    val ageMs = fix.ageMs(now)
                    if (ageMs > LocationQualityEvaluator.MAX_RELIABLE_AGE_MS) {
                        _gpsSignalLost.value = true
                    }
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
