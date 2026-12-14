package com.openschedule.feature.home

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class WeatherPlace(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val subtitle: String = "",
)

class WeatherStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("openschedule_weather", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val areaIndex = WeatherAreaIndex(context)

    /** Chinese province/city/county search, including centers for weather requests. */
    fun searchAreas(query: String): List<WeatherPlace> = areaIndex.search(query)

    fun loadPlaces(): List<WeatherPlace> {
        val raw = prefs.getString(KEY_PLACES, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<WeatherPlace>>(raw)
        }.getOrDefault(emptyList())
    }

    fun loadActiveId(): String? = prefs.getString(KEY_ACTIVE, null)

    fun save(places: List<WeatherPlace>, activeId: String) {
        prefs.edit()
            .putString(KEY_PLACES, json.encodeToString(places))
            .putString(KEY_ACTIVE, activeId)
            .apply()
    }

    fun loadQWeatherHost(): String = prefs.getString(KEY_QWEATHER_HOST, "").orEmpty().trim()

    fun loadQWeatherKey(): String =
        prefs.getString(KEY_QWEATHER_KEY, DEFAULT_QWEATHER_KEY).orEmpty().trim()

    fun saveQWeatherConfig(host: String, apiKey: String) {
        val cleanHost = host.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
        val cleanKey = apiKey.trim()
        prefs.edit()
            .putString(KEY_QWEATHER_HOST, cleanHost)
            .putString(KEY_QWEATHER_KEY, cleanKey)
            .apply()
    }

    companion object {
        val Wuhan = WeatherPlace(
            id = "wuhan",
            name = "武汉",
            latitude = 30.5928,
            longitude = 114.3055,
        )

        const val DEFAULT_QWEATHER_KEY = "3e4c1298434a45989417cb9fe3f5343e"

        private const val KEY_PLACES = "places"
        private const val KEY_ACTIVE = "active"
        private const val KEY_QWEATHER_HOST = "qweather_host"
        private const val KEY_QWEATHER_KEY = "qweather_key"
    }
}
