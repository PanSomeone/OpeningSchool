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

    fun hasBuiltInQWeatherKey(): Boolean = BuildConfig.QW_DATA.isNotEmpty()

    /**
     * 读取用户自行覆盖的和风 API Key（默认为空，不向界面回显内置密钥）。
     * 若旧版本曾把默认明文密钥写入 SharedPreferences，此处会自动清理。
     */
    fun loadCustomQWeatherKey(): String {
        val stored = prefs.getString(KEY_QWEATHER_KEY, "").orEmpty().trim()
        if (stored.isNotEmpty() && stored == decodeBuiltInKey()) {
            prefs.edit().remove(KEY_QWEATHER_KEY).apply()
            return ""
        }
        return stored
    }

    /** 仅在发起天气请求时在内存中解析实际使用的密钥，不在源码、界面或持久化中明文暴露内置密钥。 */
    fun resolveQWeatherKey(): String = loadCustomQWeatherKey().ifBlank { decodeBuiltInKey() }

    fun saveQWeatherConfig(host: String, customApiKey: String) {
        val cleanHost = host.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
        val cleanKey = customApiKey.trim()
        val editor = prefs.edit().putString(KEY_QWEATHER_HOST, cleanHost)
        if (cleanKey.isBlank() || cleanKey == decodeBuiltInKey()) {
            editor.remove(KEY_QWEATHER_KEY)
        } else {
            editor.putString(KEY_QWEATHER_KEY, cleanKey)
        }
        editor.apply()
    }

    private fun decodeBuiltInKey(): String {
        val data = BuildConfig.QW_DATA
        val mask = BuildConfig.QW_MASK
        if (data.isEmpty() || data.size != mask.size) return ""
        val out = ByteArray(data.size) { i -> ((data[i] xor mask[i]) and 0xFF).toByte() }
        return String(out, Charsets.UTF_8)
    }

    companion object {
        val Wuhan = WeatherPlace(
            id = "wuhan",
            name = "武汉",
            latitude = 30.5928,
            longitude = 114.3055,
        )

        private const val KEY_PLACES = "places"
        private const val KEY_ACTIVE = "active"
        private const val KEY_QWEATHER_HOST = "qweather_host"
        private const val KEY_QWEATHER_KEY = "qweather_key"
    }
}
