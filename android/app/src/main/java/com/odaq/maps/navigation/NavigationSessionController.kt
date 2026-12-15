package com.odaq.maps.navigation

import android.content.Context
import com.odaq.maps.data.local.OdaqPreferences
import com.odaq.maps.data.model.ActiveTripSnapshot
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * F21: Application-scoped active navigation session controller.
 * Decouples trip persistence and notification termination from MainActivity lifecycle:
 * - Persists ActiveTripSnapshot JSON so Activity recreation & process restoration recover destination, stops, and progress.
 * - Allows NavigationForegroundService ("Bitir"/"End") to genuinely terminate GPS, TTS, persisted snapshot, and service
 *   even when MainActivity is backgrounded or destroyed.
 */
class NavigationSessionController(
    private val appContext: Context,
    private val prefs: OdaqPreferences,
    private val locationTracker: LocationTracker,
    private val voiceNavigator: VoiceNavigator
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    private val _activeTrip = MutableStateFlow<ActiveTripSnapshot?>(loadPersistedSnapshot())
    val activeTrip: StateFlow<ActiveTripSnapshot?> = _activeTrip.asStateFlow()

    private val _sessionTerminatedEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val sessionTerminatedEvents: SharedFlow<String> = _sessionTerminatedEvents.asSharedFlow()

    private var lastPersistMs = 0L

    private fun loadPersistedSnapshot(): ActiveTripSnapshot? {
        val raw = prefs.activeTripSnapshotJson ?: return null
        return runCatching { json.decodeFromString<ActiveTripSnapshot>(raw) }.getOrNull()
    }

    fun startOrUpdateTrip(snapshot: ActiveTripSnapshot, forcePersist: Boolean = false) {
        _activeTrip.value = snapshot
        val now = System.currentTimeMillis()
        if (forcePersist || now - lastPersistMs >= 4_000L) {
            lastPersistMs = now
            runCatching {
                prefs.activeTripSnapshotJson = json.encodeToString(snapshot)
            }
        }
    }

    /**
     * Terminates active navigation from either the UI or the foreground notification action.
     * Safe to invoke when Activity is destroyed or screen is locked.
     */
    fun terminateSession(reason: String, stopLocationCompletely: Boolean = false) {
        val wasActive = _activeTrip.value != null || prefs.activeTripSnapshotJson != null
        _activeTrip.value = null
        prefs.activeTripSnapshotJson = null
        voiceNavigator.stop()
        voiceNavigator.announcementGate.reset()
        NavigationForegroundService.stopService(appContext)
        if (stopLocationCompletely) {
            locationTracker.stop()
        }
        if (wasActive) {
            _sessionTerminatedEvents.tryEmit(reason)
        }
    }
}
