package com.odaq.maps

import android.app.Application
import com.odaq.maps.data.local.OdaqMapsDatabase
import com.odaq.maps.data.local.OdaqPreferences
import com.odaq.maps.data.offline.OfflineMapManager
import com.odaq.maps.data.offline.OfflineRouterEngine
import com.odaq.maps.data.remote.OdaqProxyClient
import com.odaq.maps.data.remote.RoutingRepository
import com.odaq.maps.data.remote.SearchRepository
import com.odaq.maps.data.remote.TrafficRepository
import com.odaq.maps.navigation.CompassTracker
import com.odaq.maps.navigation.LocationTracker
import com.odaq.maps.navigation.NavigationSessionController
import com.odaq.maps.navigation.VoiceNavigator
import com.odaq.maps.update.AppUpdateManager
import okhttp3.Cache
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import java.io.File
import java.util.concurrent.TimeUnit

class OdaqMapsApplication : Application() {

    lateinit var httpClient: OkHttpClient
        private set
    lateinit var database: OdaqMapsDatabase
        private set
    lateinit var prefs: OdaqPreferences
        private set
    lateinit var offlineRouter: OfflineRouterEngine
        private set
    lateinit var proxyClient: OdaqProxyClient
        private set
    lateinit var searchRepository: SearchRepository
        private set
    lateinit var trafficRepository: TrafficRepository
        private set
    lateinit var routingRepository: RoutingRepository
        private set
    lateinit var offlineMapManager: OfflineMapManager
        private set
    lateinit var locationTracker: LocationTracker
        private set
    lateinit var compassTracker: CompassTracker
        private set
    lateinit var voiceNavigator: VoiceNavigator
        private set
    lateinit var navigationSession: NavigationSessionController
        private set
    lateinit var updateManager: AppUpdateManager
        private set

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)

        httpClient = OkHttpClient.Builder()
            .cache(Cache(File(cacheDir, "http_cache"), 30L * 1024L * 1024L))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()

        database = OdaqMapsDatabase.getInstance(this)
        prefs = OdaqPreferences(this)
        proxyClient = OdaqProxyClient(this, httpClient, prefs)
        offlineRouter = OfflineRouterEngine(this)
        searchRepository = SearchRepository(httpClient, database.dao(), proxyClient)
        trafficRepository = TrafficRepository(proxyClient)
        routingRepository = RoutingRepository(httpClient, proxyClient, offlineRouter)
        offlineMapManager = OfflineMapManager(this, database.dao(), httpClient, offlineRouter)
        locationTracker = LocationTracker(this)
        compassTracker = CompassTracker(this)
        voiceNavigator = VoiceNavigator(this).apply {
            isEnabled = prefs.voiceGuidanceEnabled
            applyLanguage(prefs.language)
        }
        navigationSession = NavigationSessionController(
            appContext = this,
            prefs = prefs,
            locationTracker = locationTracker,
            voiceNavigator = voiceNavigator
        )
        updateManager = AppUpdateManager(this, httpClient, prefs)
    }

    override fun onTerminate() {
        locationTracker.stop()
        compassTracker.stop()
        voiceNavigator.shutdown()
        super.onTerminate()
    }
}
