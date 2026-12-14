package com.openschedule.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openschedule.core.data.AppLog
import com.openschedule.core.data.TimetableStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

data class DailyWeather(
    val date: String,
    val condition: String,
    val high: Int,
    val low: Int,
)

data class WeatherUi(
    val city: String,
    val temperature: Int,
    val high: Int,
    val low: Int,
    val condition: String,
    val humidity: Int? = null,
    val windSpeed: Double? = null,
    val daily: List<DailyWeather> = emptyList(),
    val source: String = "和风天气",
)

class HomeViewModel(
    timetableStore: TimetableStore,
    private val weatherStore: WeatherStore,
) : ViewModel() {

    val timetable = timetableStore.timetable

    private val _places = MutableStateFlow(
        weatherStore.loadPlaces().ifEmpty { listOf(WeatherStore.Wuhan) },
    )
    val places: StateFlow<List<WeatherPlace>> = _places.asStateFlow()

    private val _activePlace = MutableStateFlow(
        _places.value.firstOrNull { it.id == weatherStore.loadActiveId() }
            ?: _places.value.first(),
    )
    val activePlace: StateFlow<WeatherPlace> = _activePlace.asStateFlow()

    private val _weather = MutableStateFlow<WeatherUi?>(null)
    val weather: StateFlow<WeatherUi?> = _weather.asStateFlow()

    private val _loadingWeather = MutableStateFlow(false)
    val loadingWeather: StateFlow<Boolean> = _loadingWeather.asStateFlow()

    private val _weatherError = MutableStateFlow<String?>(null)
    val weatherError: StateFlow<String?> = _weatherError.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    private val _searchResults = MutableStateFlow<List<WeatherPlace>>(emptyList())
    val searchResults: StateFlow<List<WeatherPlace>> = _searchResults.asStateFlow()

    private val _searchError = MutableStateFlow<String?>(null)
    val searchError: StateFlow<String?> = _searchError.asStateFlow()

    private val _qweatherHost = MutableStateFlow(weatherStore.loadQWeatherHost())
    val qweatherHost: StateFlow<String> = _qweatherHost.asStateFlow()

    /** 仅暴露用户自定义覆盖的 API Key；内置密钥永不向 UI 回显。 */
    private val _customQWeatherKey = MutableStateFlow(weatherStore.loadCustomQWeatherKey())
    val customQWeatherKey: StateFlow<String> = _customQWeatherKey.asStateFlow()

    val hasBuiltInQWeatherKey: Boolean = weatherStore.hasBuiltInQWeatherKey()

    fun saveQWeatherConfig(host: String, customApiKey: String) {
        weatherStore.saveQWeatherConfig(host, customApiKey)
        _qweatherHost.value = weatherStore.loadQWeatherHost()
        _customQWeatherKey.value = weatherStore.loadCustomQWeatherKey()
        refreshWeather()
    }

    private var weatherJob: Job? = null
    private var searchJob: Job? = null
    private var weatherRequest = 0

    init {
        persist()
        refreshWeather()
    }

    fun refreshWeather() {
        val place = _activePlace.value
        val request = ++weatherRequest
        weatherJob?.cancel()
        _loadingWeather.value = true
        _weatherError.value = null
        weatherJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { fetchWeather(place) }
                if (request == weatherRequest) _weather.value = result
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (request == weatherRequest) {
                    AppLog.w("Weather", "${place.name} 刷新失败: ${error.message}")
                    _weatherError.value = "天气暂不可用"
                }
            } finally {
                if (request == weatherRequest) _loadingWeather.value = false
            }
        }
    }

    fun selectPlace(id: String) {
        val place = _places.value.firstOrNull { it.id == id } ?: return
        if (place.id == _activePlace.value.id) return
        _activePlace.value = place
        _weather.value = null
        persist()
        refreshWeather()
    }

    fun addPlace(place: WeatherPlace) {
        val existing = _places.value.firstOrNull {
            it.id == place.id ||
                (it.name == place.name && it.latitude == place.latitude && it.longitude == place.longitude)
        }
        if (existing != null) {
            selectPlace(existing.id)
            return
        }
        val next = (_places.value + place).take(MAX_PLACES)
        _places.value = next
        _activePlace.value = place
        _weather.value = null
        persist()
        refreshWeather()
    }

    fun removePlace(id: String) {
        if (_places.value.size <= 1) return
        val next = _places.value.filterNot { it.id == id }
        if (next.isEmpty()) return
        _places.value = next
        if (_activePlace.value.id == id) {
            _activePlace.value = next.first()
            _weather.value = null
            persist()
            refreshWeather()
        } else {
            persist()
        }
    }

    fun searchPlaces(query: String) {
        val trimmed = query.trim()
        searchJob?.cancel()
        _searchResults.value = emptyList()
        _searchError.value = null
        if (trimmed.isBlank()) {
            _searching.value = false
            return
        }
        _searching.value = true
        searchJob = viewModelScope.launch {
            try {
                val results = withContext(Dispatchers.IO) {
                    weatherStore.searchAreas(trimmed).ifEmpty { geocode(trimmed) }
                }
                _searchResults.value = results
                if (results.isEmpty()) _searchError.value = "没有找到该地区"
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                AppLog.w("Weather", "地区搜索失败: ${error.message}")
                _searchError.value = "搜索失败，请检查网络"
            } finally {
                _searching.value = false
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchResults.value = emptyList()
        _searchError.value = null
        _searching.value = false
    }

    private fun persist() {
        weatherStore.save(_places.value, _activePlace.value.id)
    }

    private fun fetchWeather(place: WeatherPlace): WeatherUi {
        val errors = mutableListOf<String>()

        val qwKey = weatherStore.resolveQWeatherKey()
        if (qwKey.isNotBlank()) {
            val hosts = buildList {
                val custom = _qweatherHost.value.trim()
                if (custom.isNotBlank()) add(custom)
                add("devapi.qweather.com")
                add("api.qweather.com")
            }.distinct()
            for (host in hosts) {
                val res = runCatching { fetchFromQWeather(place, host, qwKey) }
                if (res.isSuccess) return res.getOrThrow()
                errors += "QWeather($host): ${res.exceptionOrNull()?.message}"
            }
        }

        val domesticRes = runCatching { fetchFromChinaDomestic(place) }
        if (domesticRes.isSuccess) return domesticRes.getOrThrow()
        errors += "ChinaWeather: ${domesticRes.exceptionOrNull()?.message}"

        val openMeteoRes = runCatching { fetchFromOpenMeteo(place) }
        if (openMeteoRes.isSuccess) return openMeteoRes.getOrThrow()
        errors += "Open-Meteo: ${openMeteoRes.exceptionOrNull()?.message}"

        throw IOException(errors.joinToString(" | "))
    }

    private fun httpGetText(url: String, headers: Map<String, String> = emptyMap()): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 6_000
        connection.readTimeout = 6_000
        connection.requestMethod = "GET"
        connection.setRequestProperty("Accept-Encoding", "gzip")
        headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code")
            }
            val rawStream = connection.inputStream
            val stream = if (connection.contentEncoding.equals("gzip", ignoreCase = true)) {
                GZIPInputStream(rawStream)
            } else {
                rawStream
            }
            return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchFromQWeather(place: WeatherPlace, host: String, apiKey: String): WeatherUi {
        val loc = String.format(Locale.US, "%.2f,%.2f", place.longitude, place.latitude)
        val headers = mapOf("X-QW-Api-Key" to apiKey)
        val nowBody = httpGetText(
            "https://$host/v7/weather/now?location=$loc",
            headers,
        )
        val nowRoot = Json.parseToJsonElement(nowBody).jsonObject
        val nowCode = nowRoot["code"]?.jsonPrimitive?.content.orEmpty()
        if (nowCode != "200") throw IOException("qweather code=$nowCode")
        val nowObj = nowRoot["now"]?.jsonObject ?: throw IOException("missing now")
        val temp = nowObj["temp"]?.jsonPrimitive?.content?.toDoubleOrNull()?.roundToInt()
            ?: throw IOException("missing temp")
        val text = nowObj["text"]?.jsonPrimitive?.content.orEmpty().ifBlank { "晴" }
        val humidity = nowObj["humidity"]?.jsonPrimitive?.content?.toIntOrNull()
        val windSpeed = nowObj["windSpeed"]?.jsonPrimitive?.content?.toDoubleOrNull()

        val dailyList = runCatching {
            val dBody = httpGetText(
                "https://$host/v7/weather/3d?location=$loc",
                headers,
            )
            val dRoot = Json.parseToJsonElement(dBody).jsonObject
            if (dRoot["code"]?.jsonPrimitive?.content != "200") return@runCatching emptyList()
            val arr = dRoot["daily"]?.jsonArray ?: return@runCatching emptyList()
            arr.mapNotNull { el ->
                val obj = el.jsonObject
                val fxDate = obj["fxDate"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val maxT = obj["tempMax"]?.jsonPrimitive?.content?.toDoubleOrNull()?.roundToInt()
                    ?: return@mapNotNull null
                val minT = obj["tempMin"]?.jsonPrimitive?.content?.toDoubleOrNull()?.roundToInt()
                    ?: return@mapNotNull null
                val cond = obj["textDay"]?.jsonPrimitive?.content.orEmpty().ifBlank { text }
                DailyWeather(date = fxDate, condition = cond, high = maxT, low = minT)
            }
        }.getOrDefault(emptyList())

        return WeatherUi(
            city = place.name,
            temperature = temp,
            high = dailyList.firstOrNull()?.high ?: temp,
            low = dailyList.firstOrNull()?.low ?: temp,
            condition = text,
            humidity = humidity,
            windSpeed = windSpeed,
            daily = dailyList,
            source = "和风天气",
        )
    }

    private fun fetchFromChinaDomestic(place: WeatherPlace): WeatherUi {
        val cityCode = CHINA_CITY_CODES.entries.firstOrNull { (k, _) ->
            place.name.contains(k) || place.subtitle.contains(k)
        }?.value ?: throw IOException("no domestic city code for ${place.name}")

        val body = httpGetText("http://t.weather.itboy.net/api/weather/city/$cityCode")
        val root = Json.parseToJsonElement(body).jsonObject
        val status = root["status"]?.jsonPrimitive?.int ?: -1
        if (status != 200) throw IOException("itboy status=$status")
        val data = root["data"]?.jsonObject ?: throw IOException("missing data")
        val temp = data["wendu"]?.jsonPrimitive?.content?.toDoubleOrNull()?.roundToInt()
            ?: throw IOException("missing wendu")
        val humidity = data["shidu"]?.jsonPrimitive?.content?.replace("%", "")?.trim()?.toIntOrNull()
        val forecastArr = data["forecast"]?.jsonArray
        val numRegex = Regex("-?\\d+")
        val daily = forecastArr?.take(3)?.mapNotNull { el ->
            val obj = el.jsonObject
            val ymd = obj["ymd"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val highStr = obj["high"]?.jsonPrimitive?.content.orEmpty()
            val lowStr = obj["low"]?.jsonPrimitive?.content.orEmpty()
            val h = numRegex.find(highStr)?.value?.toIntOrNull() ?: temp
            val l = numRegex.find(lowStr)?.value?.toIntOrNull() ?: temp
            val cond = obj["type"]?.jsonPrimitive?.content.orEmpty().ifBlank { "多云" }
            DailyWeather(date = ymd, condition = cond, high = h, low = l)
        }.orEmpty()
        val today = daily.firstOrNull()
        return WeatherUi(
            city = place.name,
            temperature = temp,
            high = today?.high ?: temp,
            low = today?.low ?: temp,
            condition = today?.condition ?: "多云",
            humidity = humidity,
            windSpeed = null,
            daily = daily,
            source = "国内气象",
        )
    }

    private fun fetchFromOpenMeteo(place: WeatherPlace): WeatherUi {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=${place.latitude}&longitude=${place.longitude}" +
            "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&timezone=Asia%2FShanghai&forecast_days=3"
        val body = httpGetText(url)
        val root = Json.parseToJsonElement(body).jsonObject
        val current = root["current"]?.jsonObject ?: throw IOException("missing current")
        val daily = root["daily"]?.jsonObject ?: throw IOException("missing daily")
        val temperature = current["temperature_2m"]?.jsonPrimitive?.double
            ?: throw IOException("missing temperature")
        val code = current["weather_code"]?.jsonPrimitive?.int ?: 0
        val highs = daily["temperature_2m_max"]?.jsonArray
        val lows = daily["temperature_2m_min"]?.jsonArray
        val codes = daily["weather_code"]?.jsonArray
        val dates = daily["time"]?.jsonArray
        val high = highs?.firstOrNull()?.jsonPrimitive?.double ?: temperature
        val low = lows?.firstOrNull()?.jsonPrimitive?.double ?: temperature
        val forecast = dates?.mapIndexedNotNull { index, date ->
            val dayHigh = highs?.getOrNull(index)?.jsonPrimitive?.double
                ?: return@mapIndexedNotNull null
            val dayLow = lows?.getOrNull(index)?.jsonPrimitive?.double
                ?: return@mapIndexedNotNull null
            val dayCode = codes?.getOrNull(index)?.jsonPrimitive?.int ?: 0
            DailyWeather(
                date = date.jsonPrimitive.content,
                condition = weatherLabel(dayCode),
                high = dayHigh.roundToInt(),
                low = dayLow.roundToInt(),
            )
        }.orEmpty()
        return WeatherUi(
            city = place.name,
            temperature = temperature.roundToInt(),
            high = high.roundToInt(),
            low = low.roundToInt(),
            condition = weatherLabel(code),
            humidity = current["relative_humidity_2m"]?.jsonPrimitive?.int,
            windSpeed = current["wind_speed_10m"]?.jsonPrimitive?.double,
            daily = forecast,
            source = "Open-Meteo",
        )
    }

    private fun geocode(query: String): List<WeatherPlace> {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val url = "https://geocoding-api.open-meteo.com/v1/search" +
            "?name=$encoded&count=8&language=zh&format=json"
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 6_000
        connection.readTimeout = 6_000
        connection.requestMethod = "GET"
        try {
            if (connection.responseCode !in 200..299) return emptyList()
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val root = Json.parseToJsonElement(body).jsonObject
            val results = root["results"]?.jsonArray ?: return emptyList()
            return results.mapNotNull { element ->
                val item = element.jsonObject
                val name = item["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val latitude = item["latitude"]?.jsonPrimitive?.double ?: return@mapNotNull null
                val longitude = item["longitude"]?.jsonPrimitive?.double ?: return@mapNotNull null
                val admin = item["admin1"]?.jsonPrimitive?.content.orEmpty()
                val country = item["country"]?.jsonPrimitive?.content.orEmpty()
                val rawId = item["id"]?.jsonPrimitive?.content
                    ?: "${latitude},${longitude}"
                WeatherPlace(
                    id = "geo:$rawId",
                    name = name,
                    latitude = latitude,
                    longitude = longitude,
                    subtitle = listOf(admin, country)
                        .filter { it.isNotBlank() && it != name }
                        .distinct()
                        .joinToString(" · "),
                )
            }.distinctBy { it.id }
        } finally {
            connection.disconnect()
        }
    }

    private fun weatherLabel(code: Int): String = when (code) {
        0 -> "晴"
        1, 2 -> "多云"
        3 -> "阴"
        45, 48 -> "雾"
        in 51..57 -> "毛毛雨"
        in 61..67 -> "雨"
        in 71..77 -> "雪"
        in 80..82 -> "阵雨"
        in 85..86 -> "阵雪"
        in 95..99 -> "雷雨"
        else -> "多云"
    }

    private companion object {
        const val MAX_PLACES = 12
        val CHINA_CITY_CODES = mapOf(
            "武汉" to "101200101",
            "洪山" to "101200101",
            "武昌" to "101200101",
            "北京" to "101010100",
            "上海" to "101020100",
            "天津" to "101030100",
            "重庆" to "101040100",
            "广州" to "101280101",
            "深圳" to "101280601",
            "杭州" to "101210101",
            "南京" to "101190101",
            "苏州" to "101190401",
            "成都" to "101270101",
            "西安" to "101110101",
            "长沙" to "101250101",
            "郑州" to "101180101",
            "合肥" to "101220101",
            "南昌" to "101240101",
            "福州" to "101230101",
            "厦门" to "101230201",
            "济南" to "101120101",
            "青岛" to "101120201",
            "沈阳" to "101070101",
            "哈尔滨" to "101050101",
            "长春" to "101060101",
            "昆明" to "101290101",
            "贵阳" to "101260101",
            "南宁" to "101300101",
            "海口" to "101310101",
            "石家庄" to "101090101",
            "太原" to "101100101",
            "兰州" to "101160101",
            "乌鲁木齐" to "101130101",
            "呼和浩特" to "101080101",
            "拉萨" to "101140101",
            "银川" to "101170101",
            "西宁" to "101150101",
            "襄阳" to "101200201",
            "宜昌" to "101200901",
            "荆州" to "101200801",
            "黄石" to "101200601",
            "十堰" to "101201101",
            "孝感" to "101200401",
            "黄冈" to "101200501",
            "咸宁" to "101200701",
            "恩施" to "101201001",
        )
    }
}
