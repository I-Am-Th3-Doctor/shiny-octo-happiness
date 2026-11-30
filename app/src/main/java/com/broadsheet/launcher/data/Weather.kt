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
 * Weather from Open-Meteo (free, no key). Plain best-match forecast: we don't pass a
 * `models` parameter, so Open-Meteo picks its best model for the location.
 */
class WeatherRepository(private val context: Context, private val store: Store) {
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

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
            val cache = withContext(Dispatchers.IO) { fetch(loc) }
            store.update { it.copy(weather = cache) }
            _error.value = null
        } catch (e: Exception) {
            _error.value = "Offline"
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

    private fun fetch(loc: SavedLocation): WeatherCache {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=${loc.lat}&longitude=${loc.lon}" +
            "&current=temperature_2m,weather_code,is_day" +
            "&daily=sunrise,sunset&timezone=auto&forecast_days=3&timeformat=unixtime"
        val json = JSONObject(httpGet(url))
        val current = json.getJSONObject("current")
        val daily = json.getJSONObject("daily")
        fun longs(name: String) = daily.getJSONArray(name).let { a -> (0 until a.length()).map { a.getLong(it) * 1000 } }
        return WeatherCache(
            tempC = current.getDouble("temperature_2m"),
            code = current.getInt("weather_code"),
            place = loc.name,
            lat = loc.lat,
            lon = loc.lon,
            fetchedAt = System.currentTimeMillis(),
            sunrises = longs("sunrise"),
            sunsets = longs("sunset"),
        )
    }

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

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", "Broadsheet-Launcher")
        try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        fun words(code: Int): String = when (code) {
            0 -> "Clear"
            1 -> "Mostly clear"
            2 -> "Partly cloudy"
            3 -> "Overcast"
            45, 48 -> "Fog"
            51, 53, 55 -> "Drizzle"
            56, 57 -> "Freezing drizzle"
            61 -> "Light rain"
            63 -> "Rain"
            65 -> "Heavy rain"
            66, 67 -> "Freezing rain"
            71 -> "Light snow"
            73 -> "Snow"
            75 -> "Heavy snow"
            77 -> "Snow grains"
            80, 81 -> "Showers"
            82 -> "Heavy showers"
            85, 86 -> "Snow showers"
            95 -> "Thunderstorm"
            96, 99 -> "Thunderstorm, hail"
            else -> "—"
        }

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
