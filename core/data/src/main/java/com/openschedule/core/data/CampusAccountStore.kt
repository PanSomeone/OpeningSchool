package com.openschedule.core.data

import android.content.Context
import android.util.Base64
import com.openschedule.core.model.Course
import com.openschedule.core.model.Timetable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher

data class CampusAccount(
    val username: String = "",
    val password: String = "",
    val portalToken: String = "",
    val jwxtToken: String = "",
    val displayName: String = "",
) {
    val isConfigured: Boolean get() = username.isNotBlank() && password.isNotBlank()
}

sealed interface CampusLoginResult {
    data class Success(val displayName: String) : CampusLoginResult
    data class MfaRequired(val sessionId: String, val phone: String) : CampusLoginResult
    data class Error(val message: String) : CampusLoginResult
}

data class LionScoreItem(
    val name: String,
    val credit: Double,
    val score: Double?,
    val rawScore: String,
    val term: String,
)

/**
 * 统一校园账号存储：在「设置」中登录一次后，所有原生插件通过 `campus.*` 键自动共享，无需重复登录。
 */
class CampusAccountStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _account = MutableStateFlow(readFromPrefs())
    val account: StateFlow<CampusAccount> = _account.asStateFlow()

    val current: CampusAccount get() = _account.value

    private fun readFromPrefs(): CampusAccount = CampusAccount(
        username = prefs.getString(K_USERNAME, "").orEmpty(),
        password = prefs.getString(K_PASSWORD, "").orEmpty(),
        portalToken = prefs.getString(K_PORTAL_TOKEN, "").orEmpty(),
        jwxtToken = prefs.getString(K_JWXT_TOKEN, "").orEmpty(),
        displayName = prefs.getString(K_DISPLAY_NAME, "").orEmpty(),
    )

    fun save(
        username: String,
        password: String,
        portalToken: String = current.portalToken,
        jwxtToken: String = current.jwxtToken,
        displayName: String = current.displayName,
    ) {
        val next = CampusAccount(
            username = username.trim(),
            password = password,
            portalToken = portalToken,
            jwxtToken = jwxtToken,
            displayName = displayName.trim(),
        )
        prefs.edit()
            .putString(K_USERNAME, next.username)
            .putString(K_PASSWORD, next.password)
            .putString(K_PORTAL_TOKEN, next.portalToken)
            .putString(K_JWXT_TOKEN, next.jwxtToken)
            .putString(K_DISPLAY_NAME, next.displayName)
            .apply()
        _account.value = next
    }

    fun clear() {
        prefs.edit().clear().apply()
        _account.value = CampusAccount()
    }

    fun getSharedKey(key: String): String? = when (key) {
        KEY_USERNAME -> current.username
        KEY_PASSWORD -> current.password
        KEY_PORTAL_TOKEN -> current.portalToken
        KEY_JWXT_TOKEN -> current.jwxtToken
        KEY_DISPLAY_NAME -> current.displayName
        KEY_EXAMS_JSON -> prefs.getString(K_EXAMS_JSON, "").orEmpty()
        else -> null
    }

    fun putSharedKey(key: String, value: String): Boolean {
        if (key == KEY_EXAMS_JSON) {
            prefs.edit().putString(K_EXAMS_JSON, value).apply()
            return true
        }
        val cur = current
        val next = when (key) {
            KEY_USERNAME -> cur.copy(username = value.trim())
            KEY_PASSWORD -> cur.copy(password = value)
            KEY_PORTAL_TOKEN -> cur.copy(portalToken = value)
            KEY_JWXT_TOKEN -> cur.copy(jwxtToken = value)
            KEY_DISPLAY_NAME -> cur.copy(displayName = value.trim())
            else -> return false
        }
        save(next.username, next.password, next.portalToken, next.jwxtToken, next.displayName)
        return true
    }

    fun removeSharedKey(key: String): Boolean = when (key) {
        KEY_EXAMS_JSON -> {
            prefs.edit().remove(K_EXAMS_JSON).apply()
            true
        }
        KEY_USERNAME, KEY_PASSWORD, KEY_PORTAL_TOKEN, KEY_JWXT_TOKEN, KEY_DISPLAY_NAME -> {
            putSharedKey(key, "")
            true
        }
        else -> false
    }

    /** 使用学号密码直连狮山有你统一认证登录，自动获取姓名与令牌。 */
    suspend fun loginAndVerify(username: String, password: String): CampusLoginResult =
        withContext(Dispatchers.IO) {
            val u = username.trim()
            if (u.isBlank() || password.isBlank()) {
                return@withContext CampusLoginResult.Error("请输入学号和密码")
            }
            try {
                val enc = encryptLionPassword(password)
                val resp = postJson(
                    "$LION_BASE/bind",
                    JSONObject().put("username", u).put("password", enc).put("type", 1),
                )
                handleLoginResp(u, password, resp)
            } catch (e: Exception) {
                CampusLoginResult.Error(e.message ?: "网络连接失败")
            }
        }

    suspend fun sendSmsCode(sessionId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = postJson("$LION_BASE/sendCode", JSONObject().put("sessionId", sessionId))
            if (resp.optInt("code", -1) != 2) {
                error(resp.optString("msg").ifBlank { "发送短信验证码失败" })
            }
        }
    }

    suspend fun submitSmsCode(
        username: String,
        password: String,
        sessionId: String,
        smsCode: String,
    ): CampusLoginResult = withContext(Dispatchers.IO) {
        try {
            val resp = postJson(
                "$LION_BASE/submitCode",
                JSONObject().put("sessionId", sessionId).put("smsCode", smsCode.trim()),
            )
            handleLoginResp(username.trim(), password, resp)
        } catch (e: Exception) {
            CampusLoginResult.Error(e.message ?: "短信验证失败")
        }
    }

    private fun handleLoginResp(u: String, p: String, resp: JSONObject): CampusLoginResult {
        val code = resp.optInt("code", -1)
        val rawData = resp.opt("data")
        val data = when (rawData) {
            is JSONObject -> rawData
            is String -> runCatching { JSONObject(rawData) }.getOrNull() ?: JSONObject()
            else -> JSONObject()
        }
        if (code == 22) {
            return CampusLoginResult.MfaRequired(
                sessionId = data.optString("sessionId"),
                phone = data.optString("phone"),
            )
        }
        if (code != 2) {
            return CampusLoginResult.Error(resp.optString("msg").ifBlank { "登录失败（code=$code）" })
        }
        val token = data.optString("portalToken")
        if (token.isBlank()) return CampusLoginResult.Error("登录失败：未返回令牌")

        val name = runCatching {
            val sl = postJson(
                "$LION_BASE/southlake",
                JSONObject().put("username", u).put("portalToken", token),
            )
            val d = sl.optJSONObject("data")
            listOf(d?.optString("name").orEmpty(), d?.optString("className").orEmpty())
                .filter { it.isNotBlank() }
                .joinToString(" · ")
        }.getOrDefault("")

        save(username = u, password = p, portalToken = token, jwxtToken = "", displayName = name)
        return CampusLoginResult.Success(name.ifBlank { u })
    }

    /** 直接使用已登录的统一账号从智慧狮山获取全学期课程成绩。 */
    suspend fun fetchScoresFromLion(): Result<List<LionScoreItem>> = withContext(Dispatchers.IO) {
        val acc = current
        if (!acc.isConfigured) {
            return@withContext Result.failure(IllegalStateException("请先在「设置」登录华农统一账号"))
        }
        var token = acc.portalToken
        var jwxt = acc.jwxtToken
        if (token.isBlank()) {
            when (val res = loginAndVerify(acc.username, acc.password)) {
                is CampusLoginResult.Success -> {
                    token = current.portalToken
                    jwxt = current.jwxtToken
                }
                is CampusLoginResult.MfaRequired -> {
                    return@withContext Result.failure(IllegalStateException("需在设置完成短信验证 (${res.phone})"))
                }
                is CampusLoginResult.Error -> {
                    return@withContext Result.failure(IllegalStateException(res.message))
                }
            }
        }
        runCatching {
            fun requestOnce(pTok: String, jTok: String): JSONObject {
                val body = JSONObject()
                    .put("xnm", "0")
                    .put("xqm", "0")
                    .put("username", acc.username)
                    .put("yhm", acc.username)
                    .put("portalToken", pTok)
                    .put("jwxtToken", jTok)
                return postJson("$LION_BASE/score", body)
            }

            var resp = requestOnce(token, jwxt)
            if (resp.optInt("code", -1) != 2) {
                when (val relogin = loginAndVerify(acc.username, acc.password)) {
                    is CampusLoginResult.Success -> {
                        token = current.portalToken
                        jwxt = current.jwxtToken
                        resp = requestOnce(token, jwxt)
                    }
                    is CampusLoginResult.MfaRequired -> error("登录态已失效，请在设置完成短信验证")
                    is CampusLoginResult.Error -> error(relogin.message)
                }
            }
            if (resp.optInt("code", -1) != 2) {
                error(resp.optString("msg").ifBlank { "成绩接口返回异常（code=${resp.optInt("code")}）" })
            }
            val newJwxt = resp.optString("token").trim()
            if (newJwxt.isNotBlank() && newJwxt != current.jwxtToken) {
                save(
                    username = current.username,
                    password = current.password,
                    portalToken = token,
                    jwxtToken = newJwxt,
                    displayName = current.displayName,
                )
            }
            val arr = resp.optJSONArray("data") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("kcmc").trim()
                    if (name.isBlank()) continue
                    val credit = obj.optString("xf").trim().toDoubleOrNull()
                        ?: obj.optDouble("xf", 0.0).takeIf { !it.isNaN() }
                        ?: 0.0
                    val rawScore = obj.optString("cj").trim()
                    val numScore = rawScore.toDoubleOrNull()
                    val xnm = obj.optString("xnm").trim()
                    val xqmLabel = when (obj.optString("xqm").trim()) {
                        "3" -> "1"
                        "12" -> "2"
                        "16" -> "3"
                        else -> obj.optString("xqmmc").trim()
                    }
                    val term = if (xnm.isNotBlank() && xqmLabel.isNotBlank()) "$xnm-$xqmLabel" else xnm
                    add(LionScoreItem(name = name, credit = credit, score = numScore, rawScore = rawScore, term = term))
                }
            }
        }
    }

    /** 直接使用已登录的统一账号从智慧狮山获取个人考试安排，并同步写入 shared KEY_EXAMS_JSON。 */
    suspend fun fetchExamsFromLion(): Result<String> = withContext(Dispatchers.IO) {
        val acc = current
        if (!acc.isConfigured) {
            return@withContext Result.failure(IllegalStateException("请先在「设置」登录华农统一账号"))
        }
        var token = acc.portalToken
        var jwxt = acc.jwxtToken
        if (token.isBlank()) {
            when (val res = loginAndVerify(acc.username, acc.password)) {
                is CampusLoginResult.Success -> {
                    token = current.portalToken
                    jwxt = current.jwxtToken
                }
                is CampusLoginResult.MfaRequired -> {
                    return@withContext Result.failure(IllegalStateException("需在设置完成短信验证 (${res.phone})"))
                }
                is CampusLoginResult.Error -> {
                    return@withContext Result.failure(IllegalStateException(res.message))
                }
            }
        }
        runCatching {
            fun requestOnce(pTok: String, jTok: String): JSONObject {
                val body = JSONObject()
                    .put("xnm", "0")
                    .put("xqm", "0")
                    .put("username", acc.username)
                    .put("yhm", acc.username)
                    .put("portalToken", pTok)
                    .put("jwxtToken", jTok)
                return postJson("$LION_BASE/exam", body)
            }

            var resp = requestOnce(token, jwxt)
            if (resp.optInt("code", -1) != 2) {
                when (val relogin = loginAndVerify(acc.username, acc.password)) {
                    is CampusLoginResult.Success -> {
                        token = current.portalToken
                        jwxt = current.jwxtToken
                        resp = requestOnce(token, jwxt)
                    }
                    is CampusLoginResult.MfaRequired -> error("登录态已失效，请在设置完成短信验证")
                    is CampusLoginResult.Error -> error(relogin.message)
                }
            }
            if (resp.optInt("code", -1) != 2) {
                error(resp.optString("msg").ifBlank { "考试接口返回异常（code=${resp.optInt("code")}）" })
            }
            val newJwxt = resp.optString("token").trim()
            if (newJwxt.isNotBlank() && newJwxt != current.jwxtToken) {
                save(
                    username = current.username,
                    password = current.password,
                    portalToken = token,
                    jwxtToken = newJwxt,
                    displayName = current.displayName,
                )
            }
            val arrJson = (resp.optJSONArray("data") ?: org.json.JSONArray()).toString()
            prefs.edit().putString(K_EXAMS_JSON, arrJson).apply()
            arrJson
        }
    }

    /** 直接使用已登录的统一账号从智慧狮山拉取指定学年学期课表（无需打开浏览器手动选择）。 */
    suspend fun fetchTimetableFromLion(year: Int, term: Int): Result<Timetable> = withContext(Dispatchers.IO) {
        val acc = current
        if (!acc.isConfigured) {
            return@withContext Result.failure(IllegalStateException("请先在「设置」登录华农统一账号"))
        }
        var token = acc.portalToken
        var jwxt = acc.jwxtToken
        if (token.isBlank()) {
            when (val res = loginAndVerify(acc.username, acc.password)) {
                is CampusLoginResult.Success -> {
                    token = current.portalToken
                    jwxt = current.jwxtToken
                }
                is CampusLoginResult.MfaRequired -> {
                    return@withContext Result.failure(IllegalStateException("需在设置完成短信验证 (${res.phone})"))
                }
                is CampusLoginResult.Error -> {
                    return@withContext Result.failure(IllegalStateException(res.message))
                }
            }
        }
        runCatching {
            fun requestOnce(pTok: String, jTok: String): JSONObject {
                val body = JSONObject()
                    .put("year", year.toString())
                    .put("term", term.toString())
                    .put("username", acc.username)
                    .put("yhm", acc.username)
                    .put("portalToken", pTok)
                    .put("jwxtToken", jTok)
                return postJson("$LION_BASE/timetable", body)
            }

            var resp = requestOnce(token, jwxt)
            if (resp.optInt("code", -1) != 2) {
                when (val relogin = loginAndVerify(acc.username, acc.password)) {
                    is CampusLoginResult.Success -> {
                        token = current.portalToken
                        jwxt = current.jwxtToken
                        resp = requestOnce(token, jwxt)
                    }
                    is CampusLoginResult.MfaRequired -> error("登录态已失效，请在设置完成短信验证")
                    is CampusLoginResult.Error -> error(relogin.message)
                }
            }
            if (resp.optInt("code", -1) != 2) {
                error(resp.optString("msg").ifBlank { "课表接口返回异常（code=${resp.optInt("code")}）" })
            }
            val newJwxt = resp.optString("token").trim()
            if (newJwxt.isNotBlank() && newJwxt != current.jwxtToken) {
                save(
                    username = current.username,
                    password = current.password,
                    portalToken = token,
                    jwxtToken = newJwxt,
                    displayName = current.displayName,
                )
            }

            val dataObj = resp.optJSONObject("data") ?: JSONObject()
            val models = dataObj.optJSONArray("timetableModels") ?: org.json.JSONArray()
            val colorByName = linkedMapOf<String, Int>()
            val courses = buildList {
                for (i in 0 until models.length()) {
                    val m = models.optJSONObject(i) ?: continue
                    val name = m.optString("name").trim()
                    if (name.isBlank()) continue
                    val day = m.optInt("day", 1).coerceIn(1, 7)
                    val start = m.optInt("start", 1).coerceIn(1, 12)
                    val step = m.optInt("step", 2).coerceAtLeast(1)
                    val end = (start + step - 1).coerceIn(start, 12)
                    val room = m.optString("room").trim()
                    val teacher = m.optString("teacher").trim()
                    val weeksArr = m.optJSONArray("weekList")
                    val weeks = linkedSetOf<Int>()
                    if (weeksArr != null) {
                        for (w in 0 until weeksArr.length()) {
                            val wk = weeksArr.optInt(w, -1)
                            if (wk in 1..30) weeks.add(wk)
                        }
                    }
                    val color = colorByName.getOrPut(name) {
                        val rawColor = m.optInt("colorRandom", colorByName.size)
                        ((rawColor % 16) + 16) % 16
                    }
                    add(
                        Course(
                            id = "lion_${year}_${term}_${i}_${name.hashCode().and(0xFFFF)}",
                            name = name,
                            teacher = teacher,
                            location = room,
                            day = day,
                            startPeriod = start,
                            endPeriod = end,
                            weeks = weeks,
                            color = color,
                            note = m.optString("weeks").trim(),
                        ),
                    )
                }
            }
            if (courses.isEmpty()) {
                error("该学期（$year-$term）未查询到课程，请尝试切换其他学期")
            }
            val semStart = when {
                year == 2026 && term == 1 -> "2026-08-31"
                year == 2025 && term == 2 -> "2026-03-02"
                year == 2025 && term == 1 -> "2025-09-01"
                else -> ""
            }
            Timetable(
                name = "华农 $year-$term 课表",
                semesterStart = semStart,
                // 统一至少 20 周，避免仅按结课周（如第 16 周）截断而遗漏后续考试周
                totalWeeks = resolveImportedTotalWeeks(courses),
                courses = courses,
            )
        }
    }

    private fun encryptLionPassword(plain: String): String {
        val keyBytes = Base64.decode(LION_PUBLIC_KEY_B64, Base64.DEFAULT)
        val pubKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pubKey)
        val encrypted = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(encrypted, Base64.NO_WRAP) + "_RSA"
    }

    private fun postJson(url: String, body: JSONObject): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 10_000
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..399) conn.inputStream else conn.errorStream
            val text = stream?.use { BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText() }.orEmpty()
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /**
         * 一键导入课表时统一至少保留 20 周，防止仅按最后结课周（如第 16 周）截断而丢失后续考试周。
         */
        fun resolveImportedTotalWeeks(courses: List<Course>): Int {
            val maxCourseWeek = courses.flatMap { it.weeks }.maxOrNull() ?: 0
            return maxOf(Timetable.DEFAULT_TOTAL_WEEKS, maxCourseWeek).coerceAtMost(30)
        }

        private const val PREFS_NAME = "openschedule_campus_account"
        private const val LION_BASE = "https://lion.hzau.edu.cn/app/v2"
        private const val LION_PUBLIC_KEY_B64 =
            "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQC4juOc5iyP+n1xZCtEtT4lZNeZ" +
                "9UsFMla+t/+wIEx62Kwej7fiMZq04XfeS9yJQ1yTIT+08xezGGOo06H9OeKXy4et" +
                "WZ/tRqrSp8Qv/IOJO+RxgcarrZqdSKZaoygscePqWaZzWv0z26vkY43z5tdm7MSC" +
                "CAwbgL5zteyGGD5gmQIDAQAB"

        private const val K_USERNAME = "username"
        private const val K_PASSWORD = "password"
        private const val K_PORTAL_TOKEN = "portal_token"
        private const val K_JWXT_TOKEN = "jwxt_token"
        private const val K_DISPLAY_NAME = "display_name"
        private const val K_EXAMS_JSON = "exams_json"

        const val KEY_USERNAME = "campus.username"
        const val KEY_PASSWORD = "campus.password"
        const val KEY_PORTAL_TOKEN = "campus.portal_token"
        const val KEY_JWXT_TOKEN = "campus.jwxt_token"
        const val KEY_DISPLAY_NAME = "campus.display_name"
        const val KEY_EXAMS_JSON = "campus.exams_json"
        const val EVENT_ACCOUNT_UPDATED = "campus.account.updated"
        const val EVENT_SYNC_EXAMS = "campus.sync_exams"
        const val EVENT_EXAMS_UPDATED = "campus.exams_updated"
        const val EVENT_ADD_COURSE = "timetable.add_course"
        const val EVENT_MERGE_CALENDAR = "timetable.merge_calendar"
        const val EVENT_REMOVE_CALENDAR = "timetable.remove_calendar"
        const val EVENT_OPEN_SETTINGS = "host.open_settings"
    }
}
