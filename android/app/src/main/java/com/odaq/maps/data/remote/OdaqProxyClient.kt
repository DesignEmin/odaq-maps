package com.odaq.maps.data.remote

import android.content.Context
import com.odaq.maps.BuildConfig
import com.odaq.maps.data.local.OdaqPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@Serializable
data class RemoteFeatureFlags(
    val liveTraffic: Boolean = false,
    val liveTrafficTiles: Boolean = false,
    val orbisRouting: Boolean = false,
    val orbisSearch: Boolean = false,
    val satellite: Boolean = true,
    val offlineMaps: Boolean = true
)

@Serializable
data class RemoteProxyConfig(
    val maintenanceMode: Boolean = false,
    val maintenanceMessageTr: String = "",
    val maintenanceMessageEn: String = "",
    val features: RemoteFeatureFlags = RemoteFeatureFlags(),
    val trafficStatus: String = "UNCONFIGURED" // ACTIVE, QUOTA_EXCEEDED, UNCONFIGURED, DISABLED
)

/**
 * Secure HTTPS client for the server-side ODAQ TomTom Orbis Proxy.
 * - Zero API keys stored in the Android app.
 * - Dynamically syncs feature flags, maintenance mode, and key availability from ODAQ ADMIN.
 */
class OdaqProxyClient(
    context: Context,
    httpClient: OkHttpClient,
    private val prefs: OdaqPreferences
) {
    private val baseUrl: String = BuildConfig.ODAQ_PROXY_BASE_URL.trimEnd('/')
    private val deviceType: String = if (context.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "phone"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val _remoteConfig = MutableStateFlow(RemoteProxyConfig())
    val remoteConfig: StateFlow<RemoteProxyConfig> = _remoteConfig.asStateFlow()

    private var lastConfigFetchMs = 0L

    fun buildRequest(url: String): Request {
        return Request.Builder()
            .url(url)
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .header("X-ODAQ-Device-ID", prefs.anonymousDeviceId)
            .header("X-ODAQ-Device-Type", deviceType)
            .build()
    }

    suspend fun refreshConfig(force: Boolean = false): RemoteProxyConfig = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && now - lastConfigFetchMs < 60_000L) {
            return@withContext _remoteConfig.value
        }
        runCatching {
            val req = buildRequest("$baseUrl/v1/config")
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext _remoteConfig.value
                val parsed = json.decodeFromString<RemoteProxyConfig>(resp.body?.string().orEmpty())
                lastConfigFetchMs = now
                _remoteConfig.value = parsed
                parsed
            }
        }.getOrElse { _remoteConfig.value }
    }

    fun getTrafficTileUrlTemplate(): String? {
        val cfg = _remoteConfig.value
        if (cfg.maintenanceMode || !cfg.features.liveTrafficTiles) return null
        return "$baseUrl/v1/orbis/traffic/tile/{z}/{x}/{y}.png?style=relative0"
    }

    fun getIncidentsUrl(bbox: String, langTag: String): String {
        return "$baseUrl/v1/orbis/traffic/incidents".toHttpUrl().newBuilder()
            .addQueryParameter("bbox", bbox)
            .addQueryParameter("lang", langTag)
            .build().toString()
    }

    fun getRouteUrl(
        locations: String,
        mode: String,
        langTag: String,
        avoidTolls: Boolean,
        avoidHighways: Boolean,
        avoidFerries: Boolean
    ): String {
        return "$baseUrl/v1/orbis/route".toHttpUrl().newBuilder()
            .addQueryParameter("locations", locations)
            .addQueryParameter("mode", mode)
            .addQueryParameter("lang", langTag)
            .addQueryParameter("avoidTolls", avoidTolls.toString())
            .addQueryParameter("avoidHighways", avoidHighways.toString())
            .addQueryParameter("avoidFerries", avoidFerries.toString())
            .build().toString()
    }

    fun getSearchUrl(query: String, lat: Double?, lon: Double?, langTag: String): String {
        val b = "$baseUrl/v1/orbis/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("lang", langTag)
            .addQueryParameter("limit", "10")
        if (lat != null && lon != null) {
            b.addQueryParameter("lat", String.format(java.util.Locale.US, "%.5f", lat))
            b.addQueryParameter("lon", String.format(java.util.Locale.US, "%.5f", lon))
        }
        return b.build().toString()
    }

    fun getNearbyUrl(category: String, lat: Double, lon: Double, radius: Int, langTag: String): String {
        return "$baseUrl/v1/orbis/nearby".toHttpUrl().newBuilder()
            .addQueryParameter("category", category)
            .addQueryParameter("lat", String.format(java.util.Locale.US, "%.5f", lat))
            .addQueryParameter("lon", String.format(java.util.Locale.US, "%.5f", lon))
            .addQueryParameter("radius", radius.toString())
            .addQueryParameter("lang", langTag)
            .build().toString()
    }

    fun executeGet(url: String): Pair<Int, String> {
        val req = buildRequest(url)
        client.newCall(req).execute().use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }
}
