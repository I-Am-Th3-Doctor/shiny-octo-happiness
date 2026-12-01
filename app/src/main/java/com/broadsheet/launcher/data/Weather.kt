package com.broadsheet.launcher.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Weather from Open-Meteo (free, no key), split by model per hour ([ModelBlend]: HRRR for the next
 * 48 hours, ECMWF IFS for days 3-7, best_match for any whole hour a model lacks), plus NWS alerts.
 * One fetch feeds both the weather tile and the detail page, for the displayed location, so they
 * always agree. The last good forecast is kept on disk and stays up if a refresh fails.
 */
class WeatherRepository(private val context: Context, private val store: Store) {
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val forecastFile = java.io.File(context.filesDir, "forecast.json")
    private val _forecast = MutableStateFlow(loadForecast())
    /** The full forecast for the detail page (null before the first successful fetch). */
    val forecast: StateFlow<com.broadsheet.launcher.data.weather.Forecast?> = _forecast
    private val _lastRefreshFailed = MutableStateFlow(false)
    /** The last refresh failed: the page says "Couldn't refresh — showing last data". */
    val lastRefreshFailed: StateFlow<Boolean> = _lastRefreshFailed

    private fun loadForecast(): com.broadsheet.launcher.data.weather.Forecast? = try {
        if (forecastFile.exists()) BroadsheetJson.decodeFromString(com.broadsheet.launcher.data.weather.Forecast.serializer(), forecastFile.readText()) else null
    } catch (_: Exception) { null }

    private fun saveForecast(f: com.broadsheet.launcher.data.weather.Forecast) {
        try {
            val tmp = java.io.File(forecastFile.path + ".tmp")
            tmp.writeText(BroadsheetJson.encodeToString(com.broadsheet.launcher.data.weather.Forecast.serializer(), f))
            tmp.renameTo(forecastFile)
        } catch (_: Exception) {}
    }

    /** Tests: show [f] as the last good forecast. */
    fun setForecastForTest(f: com.broadsheet.launcher.data.weather.Forecast?, failed: Boolean = false) {
        _forecast.value = f; _lastRefreshFailed.value = failed
    }

    /** Tests: stand in for the network (url, accept header) -> body. */
    @Volatile var httpForTest: ((String, String?) -> String)? = null

    fun isStale(maxAgeMs: Long = 30 * 60_000L): Boolean {
        val w = store.state.value.weather ?: return true
        return System.currentTimeMillis() - w.fetchedAt > maxAgeMs
    }

    suspend fun refresh() {
        if (_busy.value) return
        _busy.value = true
        try {
            val loc = resolveLocation()
            if (loc == null) {
                _error.value = "No location"
                return
            }
            val f = withContext(Dispatchers.IO) { fetch(loc) }
            _forecast.value = f
            saveForecast(f)
            store.update { it.copy(weather = f.toCache()) }
            _error.value = null
            _lastRefreshFailed.value = false
        } catch (e: Exception) {
            // Keep the last good data on screen; say it couldn't refresh.
            _error.value = "Offline"
            _lastRefreshFailed.value = true
        } finally {
            _busy.value = false
        }
    }

    private suspend fun resolveLocation(): SavedLocation? {
        store.state.value.settings.manualLocation?.let { return it }
        val loc = deviceLocation() ?: return store.state.value.weather?.let { SavedLocation(it.place, it.lat, it.lon) }
        val name = withContext(Dispatchers.IO) { placeName(loc.latitude, loc.longitude) }
        return SavedLocation(name, loc.latitude, loc.longitude)
    }

    fun hasLocationPermission() =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private suspend fun deviceLocation(): Location? {
        if (!hasLocationPermission()) return null
        val lm = context.getSystemService(LocationManager::class.java)
        val providers = lm.getProviders(true)
        val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < 3 * 3600_000L) return last
        if (Build.VERSION.SDK_INT >= 30) {
            val provider = when {
                LocationManager.NETWORK_PROVIDER in providers -> LocationManager.NETWORK_PROVIDER
                LocationManager.FUSED_PROVIDER in providers -> LocationManager.FUSED_PROVIDER
                else -> providers.firstOrNull()
            } ?: return last
            val fresh = withTimeoutOrNull(10_000) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    lm.getCurrentLocation(provider, signal, context.mainExecutor) { cont.resume(it) }
                }
            }
            return fresh ?: last
        }
        return last
    }

    @Suppress("DEPRECATION")
    private fun placeName(lat: Double, lon: Double): String = try {
        val a = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()
        a?.locality ?: a?.subAdminArea ?: a?.adminArea ?: String.format(Locale.US, "%.2f, %.2f", lat, lon)
    } catch (_: Exception) {
        String.format(Locale.US, "%.2f, %.2f", lat, lon)
    }

    private fun fetch(loc: SavedLocation): com.broadsheet.launcher.data.weather.Forecast {
        val now = System.currentTimeMillis()
        val om = com.broadsheet.launcher.data.weather.OpenMeteo
        var f = om.parseForecast(httpGet(om.forecastUrl(loc.lat, loc.lon)), loc.name, loc.lat, loc.lon, now)
        // NWS alerts (US; free). 4xx: none here (outside the US). Other failures keep the last ones.
        val nws = com.broadsheet.launcher.data.weather.NwsAlerts
        val alerts = try {
            nws.parse(httpGet(nws.url(loc.lat, loc.lon), "application/geo+json"), now)
        } catch (e: HttpStatus) {
            if (e.code in 400..499) emptyList() else _forecast.value?.alerts
        } catch (_: Exception) {
            _forecast.value?.alerts
        }
        f = f.copy(alerts = alerts)
        return f
    }

    private fun com.broadsheet.launcher.data.weather.Forecast.toCache() = WeatherCache(
        tempC = temperatureC, code = code, place = place, lat = latitude, lon = longitude, fetchedAt = fetchedAt,
        sunrises = daily.mapNotNull { it.sunrise }, sunsets = daily.mapNotNull { it.sunset },
    )

    private class HttpStatus(val code: Int) : Exception("HTTP $code")

    /** City search for a manual weather location (Open-Meteo geocoding, also keyless). */
    suspend fun searchPlaces(query: String): List<SavedLocation> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val lang = Locale.getDefault().language
        val json = JSONObject(httpGet("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=8&language=$lang"))
        val arr = json.optJSONArray("results") ?: return@withContext emptyList()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val label = listOfNotNull(o.optString("name"), o.optString("admin1").ifBlank { null }, o.optString("country").ifBlank { null })
                .joinToString(", ")
            SavedLocation(label, o.getDouble("latitude"), o.getDouble("longitude"))
        }
    }

    private fun httpGet(url: String, accept: String? = null): String {
        httpForTest?.let { return it(url, accept) }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        // NWS asks every client to identify itself; a generic name, nothing about the user.
        conn.setRequestProperty("User-Agent", "Broadsheet-Launcher")
        accept?.let { conn.setRequestProperty("Accept", it) }
        try {
            if (conn.responseCode !in 200..299) throw HttpStatus(conn.responseCode)
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        fun words(code: Int): String = com.broadsheet.launcher.data.weather.WeatherCodes.describe(code)


        /**
         * Night = after today's sunset and before the next sunrise, from the weather
         * location's own times. Null when we have no sun times yet.
         */
        fun isNight(w: WeatherCache?, now: Long = System.currentTimeMillis()): Boolean? {
            if (w == null || w.sunrises.isEmpty() || w.sunsets.isEmpty()) return null
            val events = (w.sunrises.map { it to false } + w.sunsets.map { it to true }).sortedBy { it.first }
            // Before the first known event: night if the next event is a sunrise.
            val last = events.lastOrNull { it.first <= now } ?: return !events.first().second
            return last.second
        }
    }
}
