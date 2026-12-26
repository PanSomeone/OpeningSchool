package com.openschedule.plugin.hzau.shared

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import javax.crypto.Cipher

/**
 * 华中农业大学开放校园接口零依赖客户端（参考 Leobuddy 接口规范）。
 *
 * 完整覆盖：
 * 1. 「狮山有你」应用后端 (/app/v2 接口族) RSA 加密登录、MFA 短信验证、南湖跑、寝室电量、空教室、图书馆、成绩、考试、蹭课、指南、社团；
 * 2. 统一身份认证 CAS SSO (cas-paas.hzau.edu.cn) 与门户下级应用：健康云 (tygl)、校园网费 (zizhu)、财务办公 (cwsppt)、新学工请假 (bkxgxt)、校园维修 (bx)；
 * 3. 免登录实时接口：智慧校巴 (car.hzau.edu.cn)、校园充电桩 (bus.hzau.edu.cn/cdz)；
 * 4. 智慧场馆 (zhcg.hzau.edu.cn) 前端 MD5 签名协议；
 * 5. 学费/网费/电费官方缴费入口（仅返回/跳转官方入口，不下单、不代扣款）。
 */
object HzauCrypto {

    private const val LION_PUBLIC_KEY_B64 =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQC4juOc5iyP+n1xZCtEtT4lZNeZ" +
            "9UsFMla+t/+wIEx62Kwej7fiMZq04XfeS9yJQ1yTIT+08xezGGOo06H9OeKXy4et" +
            "WZ/tRqrSp8Qv/IOJO+RxgcarrZqdSKZaoygscePqWaZzWv0z26vkY43z5tdm7MSC" +
            "CAwbgL5zteyGGD5gmQIDAQAB"

    /** 狮山有你密码加密：RSA/ECB/PKCS1Padding + Base64(NO_WRAP) + "_RSA" */
    fun encryptLionPassword(plain: String): String {
        val encoded = rsaEncryptBase64(plain, LION_PUBLIC_KEY_B64)
        return "${encoded}_RSA"
    }

    /** 统一身份认证 CAS 密码加密："__RSA__" + Base64(RSA_PKCS1(plain)) */
    fun encryptCasPassword(plain: String, pemPublicKey: String): String {
        val clean = pemPublicKey
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("\\s+".toRegex(), "")
        return "__RSA__" + rsaEncryptBase64(plain, clean)
    }

    private fun rsaEncryptBase64(plain: String, base64Der: String): String {
        val keyBytes = Base64.decode(base64Der, Base64.DEFAULT)
        val pubKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pubKey)
        val encrypted = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    /** 还原智慧场馆 (zhcg.hzau.edu.cn) 前端签名密钥。 */
    fun deriveVenueSignKey(): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val mid = buildString {
            append(alphabet[28])
            append(alphabet[56])
            append(alphabet[52])
            append(alphabet[27])
            append(alphabet[29])
            append(alphabet[60])
            append(alphabet[28])
        }
        val t = "752769392d3907"
        val a = (0 until t.length step 2).map { t[it] }.joinToString("")
        val r = (1 until t.length step 2).map { t[it] }.reversed()
        val c = listOf(7, 6, 7, 5, 3, 5).reversed()
        val iArr = listOf(7, 2, 9, 2, 2)
        val u = buildString {
            for (k in c.indices) {
                append(c[k])
                if (k < iArr.size) append(iArr[k])
            }
        }
        val s = buildString {
            for (k in r.indices) {
                append(a[k])
                append(r[k])
            }
        }
        return u + mid + s
    }

    fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun buildVenueSignedQuery(): String {
        val appId = "1497016617475903488"
        val chars = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz0123456789"
        val rng = SecureRandom()
        val nonce = buildString(32) { repeat(32) { append(chars[rng.nextInt(chars.length)]) } }
        val ts = System.currentTimeMillis()
        val raw = "appId=$appId&nonce=$nonce&timeStamp=$ts&key=${deriveVenueSignKey()}"
        val sign = md5Hex(raw)
        return "appId=$appId&timeStamp=$ts&nonce=$nonce&sign=$sign"
    }
}

open class HzauApiException(message: String, val code: Int? = null) : RuntimeException(message)

class HzauMfaException(val sessionId: String, val phone: String) :
    HzauApiException("需要短信验证码进行二次验证", 22)

data class LionSession(
    val username: String,
    val portalToken: String,
    val jwxtToken: String = "",
    val expireAt: Long = 0L,
)

/** 通用 JSON HTTP 请求辅助。 */
internal object HzauHttp {

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    fun requestText(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        contentType: String? = null,
        timeoutMs: Int = 12_000,
    ): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (contentType != null) setRequestProperty("Content-Type", contentType)
        }
        try {
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val text = stream?.use {
                BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText()
            }.orEmpty()
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    fun requestJson(
        method: String,
        url: String,
        body: JSONObject? = null,
        headers: Map<String, String> = emptyMap(),
    ): JSONObject {
        val allHeaders = buildMap {
            put("Accept", "application/json")
            putAll(headers)
        }
        val (status, text) = requestText(
            method = method,
            url = url,
            headers = allHeaders,
            body = body?.toString(),
            contentType = if (body != null) "application/json; charset=utf-8" else null,
        )
        if (status !in 200..299) throw HzauApiException("HTTP $status: $url")
        return JSONObject(text)
    }
}

/** 狮山有你 (/app/v2) 客户端。 */
object HzauLionClient {

    private const val BASE = "https://lion.hzau.edu.cn/app/v2"

    private fun unwrapData(resp: JSONObject): Any? {
        val raw = resp.opt("data")
        if (raw is String) {
            val trimmed = raw.trim()
            if (trimmed.startsWith("{")) return runCatching { JSONObject(trimmed) }.getOrDefault(raw)
            if (trimmed.startsWith("[")) return runCatching { JSONArray(trimmed) }.getOrDefault(raw)
        }
        return raw
    }

    private fun checkResp(resp: JSONObject, path: String): Any? {
        val code = resp.optInt("code", -1)
        val data = unwrapData(resp)
        if (code == 22) {
            val obj = data as? JSONObject ?: JSONObject()
            throw HzauMfaException(obj.optString("sessionId"), obj.optString("phone"))
        }
        if (code == 23) throw HzauApiException("登录令牌已过期，请重新登录", 23)
        if (code != 2) throw HzauApiException(resp.optString("msg").ifBlank { "接口返回异常: $path (code=$code)" }, code)
        return data
    }

    fun login(username: String, password: String): LionSession {
        val body = JSONObject()
            .put("username", username)
            .put("password", HzauCrypto.encryptLionPassword(password))
            .put("type", 1)
        val resp = HzauHttp.requestJson("POST", "$BASE/bind", body)
        val data = checkResp(resp, "/bind") as? JSONObject ?: JSONObject()
        val token = data.optString("portalToken")
        if (token.isBlank()) throw HzauApiException("登录成功但未返回 portalToken")
        return LionSession(username = username, portalToken = token, expireAt = data.optLong("expireAt"))
    }

    fun sendSmsCode(sessionId: String) {
        val resp = HzauHttp.requestJson("POST", "$BASE/sendCode", JSONObject().put("sessionId", sessionId))
        checkResp(resp, "/sendCode")
    }

    fun submitSmsCode(username: String, sessionId: String, smsCode: String): LionSession {
        val resp = HzauHttp.requestJson(
            "POST",
            "$BASE/submitCode",
            JSONObject().put("sessionId", sessionId).put("smsCode", smsCode),
        )
        val data = checkResp(resp, "/submitCode") as? JSONObject ?: JSONObject()
        val token = data.optString("portalToken")
        if (token.isBlank()) throw HzauApiException("短信验证通过但未返回 portalToken")
        return LionSession(username = username, portalToken = token, expireAt = data.optLong("expireAt"))
    }

    fun getSouthLake(session: LionSession): JSONObject {
        val body = JSONObject()
            .put("username", session.username)
            .put("portalToken", session.portalToken)
        val resp = HzauHttp.requestJson("POST", "$BASE/southlake", body)
        return checkResp(resp, "/southlake") as? JSONObject ?: JSONObject()
    }

    fun getPowerRooms(buildName: String, floorName: String): JSONArray {
        val q = "buildName=${HzauHttp.encode(buildName)}&floorName=${HzauHttp.encode(floorName)}"
        val resp = HzauHttp.requestJson("GET", "$BASE/power/rooms?$q")
        return checkResp(resp, "/power/rooms") as? JSONArray ?: JSONArray()
    }

    fun getPowerValue(session: LionSession, roomCode: String): JSONObject {
        val body = JSONObject()
            .put("code", roomCode)
            .put("username", session.username)
            .put("portalToken", session.portalToken)
        val resp = HzauHttp.requestJson("POST", "$BASE/power/value", body)
        return checkResp(resp, "/power/value") as? JSONObject ?: JSONObject()
    }

    fun getFreeRooms(siteName: String, dateStr: String = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)): JSONArray {
        val q = "dateStr=${HzauHttp.encode(dateStr)}&siteName=${HzauHttp.encode(siteName)}"
        val resp = HzauHttp.requestJson("GET", "$BASE/freeroom?$q")
        return when (val data = checkResp(resp, "/freeroom")) {
            is JSONArray -> data
            is JSONObject -> {
                val inner = data.opt("data")
                when (inner) {
                    is JSONArray -> inner
                    is String -> runCatching { JSONArray(inner.trim()) }.getOrElse { JSONArray() }
                    else -> JSONArray()
                }
            }
            else -> JSONArray()
        }
    }

    fun searchBooks(keyword: String, searchType: String = "wrd", page: Int = 1): JSONObject {
        val q = "kw=${HzauHttp.encode(keyword)}&searchType=${HzauHttp.encode(searchType)}&page=$page"
        val resp = HzauHttp.requestJson("GET", "$BASE/library/books?$q")
        return checkResp(resp, "/library/books") as? JSONObject ?: JSONObject()
    }

    fun getBookDetail(rd: String, no: String): JSONObject {
        val q = "rd=${HzauHttp.encode(rd)}&no=${HzauHttp.encode(no)}"
        val resp = HzauHttp.requestJson("GET", "$BASE/library/detail?$q")
        return checkResp(resp, "/library/detail") as? JSONObject ?: JSONObject()
    }

    fun getExams(session: LionSession, xnm: String = "0", xqm: String = "0"): Pair<JSONArray, String> {
        val body = JSONObject()
            .put("xnm", xnm)
            .put("xqm", xqm)
            .put("username", session.username)
            .put("yhm", session.username)
            .put("portalToken", session.portalToken)
            .put("jwxtToken", session.jwxtToken)
        val resp = HzauHttp.requestJson("POST", "$BASE/exam", body)
        val newToken = resp.optString("token").ifBlank { session.jwxtToken }
        val arr = checkResp(resp, "/exam") as? JSONArray ?: JSONArray()
        return arr to newToken
    }

    fun getScores(session: LionSession, xnm: String = "0", xqm: String = "0"): Pair<JSONArray, String> {
        val body = JSONObject()
            .put("xnm", xnm)
            .put("xqm", xqm)
            .put("username", session.username)
            .put("yhm", session.username)
            .put("portalToken", session.portalToken)
            .put("jwxtToken", session.jwxtToken)
        val resp = HzauHttp.requestJson("POST", "$BASE/score", body)
        val newToken = resp.optString("token").ifBlank { session.jwxtToken }
        val arr = checkResp(resp, "/score") as? JSONArray ?: JSONArray()
        return arr to newToken
    }

    fun searchRubCourses(keyword: String): JSONArray {
        val resp = HzauHttp.requestJson("GET", "$BASE/rub/courses?keyword=${HzauHttp.encode(keyword)}")
        return checkResp(resp, "/rub/courses") as? JSONArray ?: JSONArray()
    }

    fun getRubDetail(classCode: String): JSONObject {
        val resp = HzauHttp.requestJson("GET", "$BASE/rub/detail?classCode=${HzauHttp.encode(classCode)}")
        return checkResp(resp, "/rub/detail") as? JSONObject ?: JSONObject()
    }

    fun getGuides(): JSONArray {
        val resp = HzauHttp.requestJson("GET", "$BASE/guide/list")
        return checkResp(resp, "/guide/list") as? JSONArray ?: JSONArray()
    }

    fun getGuideDetail(id: String): JSONObject {
        val resp = HzauHttp.requestJson("GET", "$BASE/guide/detail?id=${HzauHttp.encode(id)}")
        return checkResp(resp, "/guide/detail") as? JSONObject ?: JSONObject()
    }

    fun getClubs(): JSONArray {
        val resp = HzauHttp.requestJson("GET", "$BASE/club/list")
        return checkResp(resp, "/club/list") as? JSONArray ?: JSONArray()
    }

    fun getClubDetail(id: String): JSONObject {
        val resp = HzauHttp.requestJson("GET", "$BASE/club/detail?id=${HzauHttp.encode(id)}")
        return checkResp(resp, "/club/detail") as? JSONObject ?: JSONObject()
    }
}

/** 免登录公共服务（校巴、充电桩、智慧场馆）。 */
object HzauPublicClient {

    fun getBusRoutes(): JSONArray {
        val resp = HzauHttp.requestJson("GET", "https://car.hzau.edu.cn/api/routeStation/getAllStation")
        return resp.optJSONArray("data") ?: JSONArray()
    }

    fun getOnlineBuses(): JSONArray {
        val resp = HzauHttp.requestJson(
            "POST",
            "https://car.hzau.edu.cn/api/base/homeMap/statOnlineVehicles",
            JSONObject(),
        )
        return resp.optJSONArray("data") ?: JSONArray()
    }

    fun getChargerStatus(groupKeyword: String = ""): JSONObject {
        val resp = HzauHttp.requestJson("GET", "https://bus.hzau.edu.cn/cdz/api/status")
        val all = resp.optJSONArray("devices") ?: JSONArray()
        val kw = groupKeyword.trim()
        val filtered = JSONArray()
        var totalPorts = 0
        var freePorts = 0
        for (i in 0 until all.length()) {
            val d = all.optJSONObject(i) ?: continue
            val group = d.optString("group")
            val name = d.optString("name")
            if (kw.isNotEmpty() && !group.contains(kw, ignoreCase = true) && !name.contains(kw, ignoreCase = true)) {
                continue
            }
            filtered.put(d)
            totalPorts += d.optInt("count", 0)
            freePorts += d.optInt("free", 0)
        }
        return JSONObject()
            .put("device_count", filtered.length())
            .put("total_ports", totalPorts)
            .put("free_ports", freePorts)
            .put("server_time", resp.optString("server_time"))
            .put("devices", filtered)
    }

    fun getVenueBanners(): JSONObject {
        val q = HzauCrypto.buildVenueSignedQuery()
        return HzauHttp.requestJson(
            "GET",
            "https://zhcg.hzau.edu.cn/site/api/ms/banner/list?$q",
            headers = mapOf("Language-Set" to "zh_CN"),
        )
    }

    fun queryVenue(
        token: String,
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        queryParams: Map<String, String> = emptyMap(),
        apiVersion: String? = null,
    ): JSONObject {
        val q = buildString {
            append(HzauCrypto.buildVenueSignedQuery())
            queryParams.forEach { (k, v) ->
                if (v.isNotBlank()) {
                    append("&").append(HzauHttp.encode(k)).append("=").append(HzauHttp.encode(v))
                }
            }
        }
        val hdrs = linkedMapOf("Language-Set" to "zh_CN", "token" to token)
        if (!apiVersion.isNullOrBlank()) {
            hdrs["x-api-version"] = apiVersion
        }
        return HzauHttp.requestJson(
            method = method,
            url = "https://zhcg.hzau.edu.cn/site$path?$q",
            body = if (method == "POST") (body ?: JSONObject()) else null,
            headers = hdrs,
        )
    }

    /** 原生 CAS 单点免登智慧场馆：支持已登录 TGC 免密直通或学号密码登录，换取 /site/cas/token。 */
    fun loginVenueWithCas(username: String, password: String, casTgc: String = ""): JSONObject {
        val q1 = HzauCrypto.buildVenueSignedQuery()
        val redirectUrl = HzauHttp.encode("https://zhcg.hzau.edu.cn/#/blank")
        val addrResp = HzauHttp.requestJson(
            method = "GET",
            url = "https://zhcg.hzau.edu.cn/site/cas/address?redirectUrl=$redirectUrl&$q1",
            headers = mapOf("Language-Set" to "zh_CN"),
        )
        val loginUrl = addrResp.optString("data").trim()
        if (loginUrl.isBlank()) {
            throw HzauApiException(addrResp.optString("msg").ifBlank { "未获取到智慧场馆 CAS 登录入口" })
        }

        val tokenRegex = Regex("uniToken=([^&'\"\\s#]+)")
        fun fetchUniToken(cas: HzauCasSession): String? {
            val (finalUrl, html) = cas.request("GET", loginUrl)
            return tokenRegex.find(finalUrl)?.groupValues?.getOrNull(1)
                ?: tokenRegex.find(html)?.groupValues?.getOrNull(1)
        }

        var rawUniToken: String? = null
        if (casTgc.isNotBlank()) {
            val tgcCas = HzauCasSession().also { it.restoreTgc(casTgc) }
            rawUniToken = runCatching { fetchUniToken(tgcCas) }.getOrNull()
        }
        if (rawUniToken.isNullOrBlank()) {
            if (username.isBlank() || password.isBlank()) {
                throw HzauApiException(
                    if (casTgc.isNotBlank()) "统一认证会话已过期，请在「设置」重新验证码登录" else "请先在「设置」登录华农统一账号",
                )
            }
            val pwdCas = HzauCasSession().also { it.login(username, password) }
            rawUniToken = fetchUniToken(pwdCas)
        }
        if (rawUniToken.isNullOrBlank()) {
            throw HzauApiException("未解析到智慧场馆 uniToken，请确认统一身份认证有效")
        }
        val uniToken = java.net.URLDecoder.decode(rawUniToken, "UTF-8")

        val q2 = HzauCrypto.buildVenueSignedQuery()
        val exchangeBody = JSONObject()
            .put("platForm", "CAS")
            .put("client", "PC")
            .put("token", uniToken)
        val exchangeResp = HzauHttp.requestJson(
            method = "POST",
            url = "https://zhcg.hzau.edu.cn/site/cas/token?$q2",
            body = exchangeBody,
            headers = mapOf("Language-Set" to "zh_CN"),
        )
        val code = exchangeResp.optInt("code", -1)
        if (code != 0) {
            throw HzauApiException(exchangeResp.optString("msg").ifBlank { "智慧场馆换取令牌失败 (code=$code)" })
        }
        val data = exchangeResp.optJSONObject("data")
            ?: throw HzauApiException("智慧场馆返回会话为空")
        val token = data.optString("token").trim()
        if (token.isNotBlank()) {
            runCatching { getVenueLoginUser(token) }.getOrNull()?.let { user ->
                val internalId = user.optString("id").trim()
                if (internalId.isNotBlank()) data.put("userId", internalId)
                val nick = user.optString("nickName").ifBlank { user.optString("name") }.trim()
                if (nick.isNotBlank()) data.put("nickName", nick)
            }
        }
        return data
    }

    /** 查询智慧场馆当前登录用户信息（返回内部用户 id，如 "47185"，供 resvMember 提交预约使用）。 */
    fun getVenueLoginUser(token: String): JSONObject {
        val resp = queryVenue(
            token = token,
            path = "/system/login/getLoginUser",
            method = "GET",
            apiVersion = "2.0.0",
        )
        if (resp.optInt("code", -1) != 0) {
            throw HzauApiException(resp.optString("message").ifBlank { resp.optString("msg").ifBlank { "获取场馆用户信息失败" } })
        }
        return resp.optJSONObject("data") ?: JSONObject()
    }

    fun getVenueScenes(token: String): JSONArray {
        val resp = queryVenue(token, "/api/site/scene/list", "GET")
        if (resp.optInt("code", -1) != 0) {
            throw HzauApiException(resp.optString("msg").ifBlank { "加载场馆列表失败" })
        }
        return resp.optJSONArray("data") ?: JSONArray()
    }

    /** v2.0.0 智慧场馆菜单与同级场馆完整配置（含 sceneUseType 整场/按人模式、订场须知）。 */
    fun getVenueMenuScenes(token: String): List<HzauParsers.VenueScene> {
        val menuResp = runCatching {
            queryVenue(token, "/api/site/menu", "GET", apiVersion = "2.0.0")
        }.getOrNull()
        val menuItems = mutableListOf<Triple<String, String, String>>() // groupName, uuid, name
        val groups = menuResp?.takeIf { it.optInt("code", -1) == 0 }?.optJSONArray("data")
        if (groups != null) {
            for (g in 0 until groups.length()) {
                val grp = groups.optJSONObject(g) ?: continue
                val grpName = grp.optString("menuName").trim()
                val children = grp.optJSONArray("childrenVo") ?: continue
                for (c in 0 until children.length()) {
                    val ch = children.optJSONObject(c) ?: continue
                    val u = ch.optString("uuid").trim()
                    val n = ch.optString("menuName").trim()
                    if (u.isNotBlank() && n.isNotBlank()) {
                        menuItems += Triple(grpName, u, n)
                    }
                }
            }
        }
        if (menuItems.isEmpty()) {
            val raw = getVenueScenes(token)
            for (i in 0 until raw.length()) {
                val o = raw.optJSONObject(i) ?: continue
                val u = o.optString("uuid").trim()
                val n = o.optString("sceneName").trim()
                if (u.isNotBlank() && n.isNotBlank()) menuItems += Triple("体育馆", u, n)
            }
        }
        if (menuItems.isEmpty()) return emptyList()

        val detailByUuid = linkedMapOf<String, JSONObject>()
        val firstUuid = menuItems.first().second
        val sameResp = runCatching {
            queryVenue(
                token = token,
                path = "/api/site/scene/sameLevel",
                method = "GET",
                queryParams = mapOf("uuid" to firstUuid),
                apiVersion = "2.0.0",
            )
        }.getOrNull()
        val sameArr = sameResp?.takeIf { it.optInt("code", -1) == 0 }
            ?.optJSONObject("data")?.optJSONArray("siteSceneList")
        if (sameArr != null) {
            for (i in 0 until sameArr.length()) {
                val o = sameArr.optJSONObject(i) ?: continue
                val u = o.optString("uuid").trim()
                if (u.isNotBlank()) detailByUuid[u] = o
            }
        }

        return menuItems.map { (grpName, uuid, name) ->
            val det = detailByUuid[uuid]
            val rawIntro = det?.optString("intro").orEmpty()
            val cleanIntro = HzauParsers.stripHtmlNotice(rawIntro)
            val useTypeInt = det?.optInt("sceneUseType", if (name.contains("游泳")) 4 else 2)
                ?: if (name.contains("游泳")) 4 else 2
            HzauParsers.VenueScene(
                uuid = uuid,
                name = name,
                groupName = grpName.ifBlank { "东体育馆" },
                relatedType = det?.optString("relatedType").orEmpty().ifBlank { "DEV" },
                sceneUseTypeInt = useTypeInt,
                singleReserveNum = det?.optInt("singleReserveNum", 2) ?: 2,
                sysNo = det?.optInt("sysNo", 100)?.takeIf { it > 0 } ?: 100,
                introText = cleanIntro,
            )
        }
    }

    /** 查询场馆设备分类 UUID（v2.0.0 /api/site/devKind/list）。 */
    fun getVenueDevKindUuid(token: String, sceneUuid: String): String {
        val resp = runCatching {
            queryVenue(
                token = token,
                path = "/api/site/devKind/list",
                method = "GET",
                queryParams = mapOf("uuid" to sceneUuid),
                apiVersion = "2.0.0",
            )
        }.getOrNull()
        val arr = resp?.takeIf { it.optInt("code", -1) == 0 }?.optJSONArray("data")
        return arr?.optJSONObject(0)?.optString("uuid").orEmpty().trim()
    }

    /** v2.0.0 查询某场馆指定日期全部场地及实时场次/定价（sessionVo + userFeeDetails）。 */
    fun getVenueSessionCourts(
        token: String,
        scene: HzauParsers.VenueScene,
        reserveDate: String,
        devKindUuid: String = "",
    ): List<HzauParsers.VenueCourt> {
        val resolvedDevKind = devKindUuid.ifBlank { getVenueDevKindUuid(token, scene.uuid) }
        val body = JSONObject()
            .put("sceneUuid", scene.uuid)
            .put("resvKind", "CURRENT_RESERVE")
            .put("siteType", scene.relatedType)
            .put("reserveDate", reserveDate)
            .put("sceneUseType", scene.useTypeParam)
            .put("pageNum", 1)
            .put("pageSize", 100)
        if (resolvedDevKind.isNotBlank()) {
            body.put("devKindUuid", resolvedDevKind)
        }
        val resp = queryVenue(
            token = token,
            path = "/api/reserve/current/page",
            method = "POST",
            body = body,
            apiVersion = "2.0.0",
        )
        val code = resp.optInt("code", -1)
        if (code != 0) {
            val errCode = resp.optInt("errorCode", code)
            val msg = resp.optString("message").ifBlank { resp.optString("msg") }
            if (msg.contains("over limit", ignoreCase = true)) {
                throw HzauApiException("请求过快，请稍等 1 秒后重试", errCode)
            }
            throw HzauApiException(msg.ifBlank { "加载场地时段失败（code=$code）" }, errCode)
        }
        val arr = resp.optJSONArray("data")
            ?: resp.optJSONObject("data")?.optJSONArray("records")
            ?: JSONArray()
        return HzauParsers.parseVenueCourts(arr, scene.uuid)
    }

    private fun resolveVenueStartTime(session: HzauParsers.VenueSession): String {
        val dateIso = session.dateIso()
        val defaultStart = "$dateIso ${session.beginTime}:00"
        val todayIso = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
        if (dateIso != todayIso) return defaultStart
        val now = java.time.LocalTime.now()
        val slotStart = runCatching {
            val parts = session.beginTime.split(":")
            java.time.LocalTime.of(parts[0].toInt(), parts[1].toInt())
        }.getOrNull() ?: return defaultStart
        if (!slotStart.isAfter(now)) {
            val adjusted = now.plusSeconds(30)
            val hhmmss = adjusted.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
            return "$dateIso $hhmmss"
        }
        return defaultStart
    }

    private fun ensureVenueInternalUserId(token: String, candidateUserId: String): String {
        val trimmed = candidateUserId.trim()
        // 华农学号通常为 10~14 位纯数字，而智慧场馆内部 userId 较短且由 /system/login/getLoginUser 返回
        if (trimmed.isNotBlank() && trimmed.length < 10) return trimmed
        val fetched = runCatching { getVenueLoginUser(token).optString("id").trim() }.getOrNull().orEmpty()
        return fetched.ifBlank { trimmed }
    }

    /** v2.0.0 提交单个场次预约（/api/reserve/addReserve）。 */
    fun addVenueReserve(
        token: String,
        userId: String,
        court: HzauParsers.VenueCourt,
        session: HzauParsers.VenueSession,
    ): JSONObject {
        val resolvedUid = ensureVenueInternalUserId(token, userId)
        val dateIso = session.dateIso()
        val startFull = resolveVenueStartTime(session)
        val endFull = "$dateIso ${session.endTime}:00"
        val timeObj = JSONObject()
            .put("startTime", startFull)
            .put("endTime", endFull)
        val reserveTimeArr = JSONArray().put(timeObj)
        val sessionItem = JSONObject()
            .put("sessionDetailUuid", session.uuid)
            .put("reserveTime", timeObj)
        val siteSessionArr = JSONArray().put(sessionItem)

        var deployUuid = ""
        if (court.formUuid.isNotBlank()) {
            val brief = runCatching {
                queryVenue(token, "/workflow/process/brief/${court.formUuid}", "GET", apiVersion = "2.0.0")
            }.getOrNull()
            deployUuid = brief?.optJSONObject("data")?.optString("deployUuid").orEmpty().trim()
        }

        val formParam = JSONObject()
            .put("formId", court.formUuid)
            .put("deployUuid", deployUuid)
            .put("variables", JSONObject())
            .put("chooseCandidates", JSONObject())

        val members = JSONArray()
        if (resolvedUid.isNotBlank()) members.put(resolvedUid)

        val body = JSONObject()
            .put("sceneUuid", court.sceneUuid)
            .put("sceneUseType", session.sceneUseType)
            .put("siteUuid", court.uuid)
            .put("siteType", court.siteType)
            .put("reserveTime", reserveTimeArr)
            .put("siteSessionReserve", siteSessionArr)
            .put("resvMember", members)
            .put("resvKind", "CURRENT_RESERVE")
            .put("payType", "PAY_ONLINE")
            .put("purchaseUuid", "")
            .put("formParam", formParam)
            .put("captcha", "")

        val resp = queryVenue(
            token = token,
            path = "/api/reserve/addReserve",
            method = "POST",
            body = body,
            apiVersion = "2.0.0",
        )
        val code = resp.optInt("code", -1)
        if (code != 0) {
            val errCode = resp.optInt("errorCode", code)
            val msg = resp.optString("message").ifBlank { resp.optString("msg") }
            throw HzauApiException(msg.ifBlank { "提交预约失败（code=$code）" }, errCode)
        }
        val resvIds = resp.optJSONObject("data")?.optJSONArray("resvIds")
        if (resvIds != null && resvIds.length() > 0 && resolvedUid.isNotBlank()) {
            runCatching {
                queryVenue(
                    token = token,
                    path = "/resv/order/check",
                    method = "POST",
                    body = JSONObject().put("resvUuidList", resvIds).put("userId", resolvedUid),
                    apiVersion = "2.0.0",
                )
            }
        }
        return resp
    }

    /** v2.0.0 提交运动场馆预约（与官网 chunk-602a21f0 完全一致：singleReserveNum != 1 时统一走 addMultiReserve）。 */
    fun addVenueMultiReserve(
        token: String,
        userId: String,
        selections: List<Pair<HzauParsers.VenueCourt, HzauParsers.VenueSession>>,
        singleReserveNum: Int = 2,
        sysNo: Int = 100,
    ): JSONObject {
        if (selections.isEmpty()) throw HzauApiException("请先选择至少一个场次")
        val resolvedUid = ensureVenueInternalUserId(token, userId)
        if (singleReserveNum == 1 && selections.size == 1) {
            val (c, s) = selections.first()
            return addVenueReserve(token, resolvedUid, c, s)
        }
        val firstCourt = selections.first().first
        var deployUuid = ""
        if (firstCourt.formUuid.isNotBlank()) {
            val brief = runCatching {
                queryVenue(token, "/workflow/process/brief/${firstCourt.formUuid}", "GET", apiVersion = "2.0.0")
            }.getOrNull()
            deployUuid = brief?.optJSONObject("data")?.optString("deployUuid").orEmpty().trim()
        }

        // 与官网 chunk-602a21f0 一致：同一场地多个时段合并到同一 siteSessionReserve 数组中
        val groupedBySite = linkedMapOf<String, Pair<HzauParsers.VenueCourt, MutableList<HzauParsers.VenueSession>>>()
        selections.forEach { (court, session) ->
            val entry = groupedBySite.getOrPut(court.uuid) { court to mutableListOf() }
            entry.second.add(session)
        }
        val multiArr = JSONArray()
        groupedBySite.values.forEach { (court, sessions) ->
            val sessionArr = JSONArray()
            sessions.forEach { session ->
                val dateIso = session.dateIso()
                val timeObj = JSONObject()
                    .put("startTime", resolveVenueStartTime(session))
                    .put("endTime", "$dateIso ${session.endTime}:00")
                sessionArr.put(
                    JSONObject()
                        .put("sessionDetailUuid", session.uuid)
                        .put("reserveTime", timeObj),
                )
            }
            val item = JSONObject()
                .put("siteUuid", court.uuid)
                .put("siteType", court.siteType)
                .put("resvKind", "CURRENT_RESERVE")
                .put("sceneUseType", sessions.first().sceneUseType)
                .put("siteSessionReserve", sessionArr)
            multiArr.put(item)
        }

        val formParam = JSONObject()
            .put("formId", firstCourt.formUuid)
            .put("deployUuid", deployUuid)
            .put("variables", JSONObject())
            .put("chooseCandidates", JSONObject())
        val members = JSONArray()
        if (resolvedUid.isNotBlank()) members.put(resolvedUid)

        val body = JSONObject()
            .put("sceneUuid", firstCourt.sceneUuid)
            .put("multiSiteSessionReserve", multiArr)
            .put("resvMember", members)
            .put("payType", "PAY_ONLINE")
            .put("purchaseUuid", "")
            .put("formParam", formParam)
            .put("captcha", "")
            .put("sysNo", sysNo.takeIf { it > 0 } ?: 100)

        val resp = queryVenue(
            token = token,
            path = "/api/reserve/addMultiReserve",
            method = "POST",
            body = body,
            apiVersion = "2.0.0",
        )
        val code = resp.optInt("code", -1)
        if (code != 0) {
            val errCode = resp.optInt("errorCode", code)
            val msg = resp.optString("message").ifBlank { resp.optString("msg") }
            throw HzauApiException(msg.ifBlank { "提交预约失败（code=$code）" }, errCode)
        }
        val resvIds = resp.optJSONArray("data")
            ?: resp.optJSONObject("data")?.optJSONArray("resvIds")
        if (resvIds != null && resvIds.length() > 0 && resolvedUid.isNotBlank()) {
            runCatching {
                queryVenue(
                    token = token,
                    path = "/resv/order/check",
                    method = "POST",
                    body = JSONObject().put("resvUuidList", resvIds).put("userId", resolvedUid),
                    apiVersion = "2.0.0",
                )
            }
        }
        return resp
    }

    fun getVenueCurrentPage(token: String, sceneUuid: String, reserveDate: String): JSONArray {
        val body = JSONObject()
            .put("sceneUuid", sceneUuid)
            .put("resvKind", "CURRENT_RESERVE")
            .put("reserveDate", reserveDate)
            .put("pageNum", 1)
            .put("pageSize", 50)
        val resp = queryVenue(token, "/api/reserve/current/page", "POST", body)
        if (resp.optInt("code", -1) != 0) {
            throw HzauApiException(resp.optString("msg").ifBlank { "加载场地状态失败" })
        }
        val dataObj = resp.optJSONObject("data")
        return dataObj?.optJSONArray("records")
            ?: resp.optJSONArray("data")
            ?: JSONArray()
    }

    fun getVenueRecords(token: String): JSONArray {
        val resp = queryVenue(
            token,
            "/api/reserve/reserveRecord",
            "POST",
            JSONObject().put("pageNum", 1).put("pageSize", 20),
            apiVersion = "2.0.0",
        )
        val dataObj = resp.optJSONObject("data")
        return dataObj?.optJSONArray("records") ?: resp.optJSONArray("data") ?: JSONArray()
    }

    fun getVenueHistory(token: String): JSONArray {
        val resp = queryVenue(
            token,
            "/api/reserve/historyRecord",
            "POST",
            JSONObject().put("pageNum", 1).put("pageSize", 15),
            apiVersion = "2.0.0",
        )
        val dataObj = resp.optJSONObject("data")
        return dataObj?.optJSONArray("records") ?: resp.optJSONArray("data") ?: JSONArray()
    }

    fun cancelVenueReserve(token: String, uuid: String): JSONObject {
        val resp = queryVenue(
            token,
            "/api/reserve/cancelReserve",
            "POST",
            JSONObject().put("resvUuid", uuid),
            apiVersion = "2.0.0",
        )
        if (resp.optInt("code", -1) != 0) {
            val errCode = resp.optInt("errorCode", -1)
            val msg = resp.optString("message").ifBlank { resp.optString("msg") }
            throw HzauApiException(msg.ifBlank { "取消预约失败" }, errCode)
        }
        return resp
    }
}

/** 轻量级 CAS SSO 会话器（支持跨子域名 Cookie 管理与 HTML 表格解析）。 */
class HzauCasSession {

    private val cookiesByHost = mutableMapOf<String, MutableMap<String, String>>()
    var loggedIn: Boolean = false
        private set

    private fun storeCookies(host: String, conn: HttpURLConnection) {
        val headers = conn.headerFields["Set-Cookie"] ?: conn.headerFields["set-cookie"] ?: return
        val jar = cookiesByHost.getOrPut(host) { linkedMapOf() }
        headers.forEach { raw ->
            val pair = raw.substringBefore(";").trim()
            val eq = pair.indexOf('=')
            if (eq > 0) {
                jar[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
            }
        }
    }

    private fun cookieHeader(host: String): String {
        val merged = linkedMapOf<String, String>()
        cookiesByHost.forEach { (h, map) ->
            if (host == h || host.endsWith(".$h")) merged.putAll(map)
        }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun request(
        method: String,
        url: String,
        formBody: String? = null,
        maxRedirects: Int = 10,
    ): Pair<String, String> {
        var currentUrl = url
        var currentMethod = method
        var currentBody = formBody
        repeat(maxRedirects) {
            val u = URL(currentUrl)
            val conn = (u.openConnection() as HttpURLConnection).apply {
                requestMethod = currentMethod
                connectTimeout = 15_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0")
                val ck = cookieHeader(u.host)
                if (ck.isNotEmpty()) setRequestProperty("Cookie", ck)
                if (currentBody != null) {
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                }
            }
            val status: Int
            val location: String?
            val bodyText: String
            try {
                if (currentBody != null) {
                    conn.doOutput = true
                    conn.outputStream.use { it.write(currentBody!!.toByteArray(StandardCharsets.UTF_8)) }
                }
                status = conn.responseCode
                storeCookies(u.host, conn)
                location = conn.getHeaderField("Location")
                val stream = if (status in 200..399) conn.inputStream else conn.errorStream
                bodyText = stream?.use {
                    BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText()
                }.orEmpty()
            } finally {
                conn.disconnect()
            }
            if (status in listOf(301, 302, 303, 307, 308) && !location.isNullOrBlank()) {
                currentUrl = URL(u, location).toString()
                currentMethod = "GET"
                currentBody = null
            } else {
                return currentUrl to bodyText
            }
        }
        throw HzauApiException("CAS 重定向次数过多")
    }

    /** 直接注入通过手机验证码登录获取的 CAS TGC 凭据，免密访问所有校内 CAS 子系统。 */
    fun restoreTgc(tgc: String) {
        val clean = tgc.trim()
        if (clean.isBlank()) throw HzauApiException("CAS 会话凭据为空")
        cookiesByHost.getOrPut("cas-paas.hzau.edu.cn") { linkedMapOf() }["TGC"] = clean
        loggedIn = true
    }

    /** 优先复用手机验证码登录的 CAS TGC；无 TGC 时回退至学号密码登录。 */
    fun loginOrRestore(username: String, password: String, casTgc: String = "") {
        if (casTgc.isNotBlank()) {
            restoreTgc(casTgc)
        } else if (username.isNotBlank() && password.isNotBlank()) {
            login(username, password)
        } else {
            throw HzauApiException("请先在「设置」登录华农统一账号")
        }
    }

    fun login(username: String, password: String) {
        val loginUrl = "https://cas-paas.hzau.edu.cn/cas/login?service=${HzauHttp.encode("https://portal-paas.hzau.edu.cn/main.html")}"
        val (_, html) = request("GET", loginUrl)
        val execMatch = Regex("name=\"execution\"\\s+value=\"([^\"]+)\"").find(html)
            ?: throw HzauApiException("未解析到 CAS 登录 execution 参数，请确认处于校园网/VPN 环境")
        val (_, pubPem) = request("GET", "https://cas-paas.hzau.edu.cn/cas/jwt/publicKey")
        val encPwd = HzauCrypto.encryptCasPassword(password, pubPem)
        val form = listOf(
            "username" to username,
            "password" to encPwd,
            "execution" to execMatch.groupValues[1],
            "currentMenu" to "1",
            "failN" to "-1",
            "_eventId" to "submit",
        ).joinToString("&") { (k, v) -> "${HzauHttp.encode(k)}=${HzauHttp.encode(v)}" }
        val (finalUrl, finalHtml) = request("POST", loginUrl, form)
        if (finalUrl.contains("/cas/login") && finalHtml.contains("fm1")) {
            throw HzauApiException("CAS 统一身份认证失败，请核对学号密码或是否触发验证码")
        }
        loggedIn = true
    }

    fun cookiesForUrl(targetUrl: String): List<String> {
        val host = runCatching { URL(targetUrl).host }.getOrNull().orEmpty()
        if (host.isBlank()) return emptyList()
        val list = mutableListOf<String>()
        cookiesByHost.forEach { (h, map) ->
            if (host == h || host.endsWith(".$h")) {
                map.forEach { (k, v) -> list += "$k=$v; Path=/" }
            }
        }
        return list
    }

    fun fetchHealthTables(title: String, year: String = ""): List<List<List<String>>> {
        val (ssoUrl, _) = request(
            "GET",
            "https://cas-paas.hzau.edu.cn/cas/login?service=${HzauHttp.encode("https://tygl.hzau.edu.cn/")}",
        )
        if (ssoUrl.contains("/cas/login") || ssoUrl.contains("logout")) {
            throw HzauApiException("健康云登录会话已失效，请稍后重试")
        }
        val suffix = if (year.isNotBlank()) "&year=${HzauHttp.encode(year)}" else ""
        val (finalUrl, html) = request("GET", "https://tygl.hzau.edu.cn/main.php?module=stu&title=$title$suffix")
        if (finalUrl.contains("/cas/login") || finalUrl.contains("logout")) {
            throw HzauApiException("健康云会话被抢占，请稍后重试")
        }
        return HtmlTables.parse(html)
    }

    companion object {
        private val casLock = Any()
        private var cachedUser: String = ""
        private var cachedPwdHash: Int = 0
        private var cachedTgcHash: Int = 0
        private var cachedAtMs: Long = 0L
        private var cachedSession: HzauCasSession? = null
        private const val SESSION_TTL_MS = 4 * 60 * 1000L

        /**
         * 串行化访问华农健康云（tygl.hzau.edu.cn）：
         * 1. 支持学号密码登录或手机验证码 TGC 免密直通
         * 2. 加锁避免多次点击或切页并发触发 CAS 互踢（跳回 logout）
         * 3. 复用 4 分钟内有效 CAS 会话；若失效则自动重登重试一次
         */
        fun fetchHealthTablesSafe(
            username: String,
            password: String,
            title: String,
            year: String = "",
            casTgc: String = "",
        ): List<List<List<String>>> = synchronized(casLock) {
            val pwdHash = password.hashCode()
            val tgcHash = casTgc.hashCode()
            val now = System.currentTimeMillis()
            var session = cachedSession?.takeIf {
                it.loggedIn &&
                    cachedUser == username &&
                    cachedPwdHash == pwdHash &&
                    cachedTgcHash == tgcHash &&
                    (now - cachedAtMs) < SESSION_TTL_MS
            }
            if (session == null) {
                session = HzauCasSession().also { it.loginOrRestore(username, password, casTgc) }
                cachedUser = username
                cachedPwdHash = pwdHash
                cachedTgcHash = tgcHash
                cachedAtMs = System.currentTimeMillis()
                cachedSession = session
            }
            try {
                session.fetchHealthTables(title, year)
            } catch (e: Exception) {
                if (password.isBlank()) {
                    cachedSession = null
                    throw HzauApiException("统一认证会话已过期，请在「设置」重新验证码登录")
                }
                val fresh = HzauCasSession().also { it.login(username, password) }
                cachedUser = username
                cachedPwdHash = pwdHash
                cachedTgcHash = tgcHash
                cachedAtMs = System.currentTimeMillis()
                cachedSession = fresh
                fresh.fetchHealthTables(title, year)
            }
        }
    }

    fun fetchNetworkTables(): List<List<List<String>>> {
        val (u, html) = request("GET", "https://zizhu.hzau.edu.cn/sso/ids")
        val targetHtml = if (u.contains("/home")) html else request("GET", "https://zizhu.hzau.edu.cn/home").second
        return HtmlTables.parse(targetHtml)
    }

    fun fetchFinanceTables(): List<List<List<String>>> {
        val (_, html) = request("GET", "https://cwsppt.hzau.edu.cn/dlpt/caslogin.aspx")
        return HtmlTables.parse(html)
    }

    fun fetchXgxtServices(keyword: String = ""): JSONArray {
        request(
            "GET",
            "https://cas-paas.hzau.edu.cn/cas/login?service=${HzauHttp.encode("https://bkxgxt.hzau.edu.cn/zftal-xgxt-web/xtgl/login/ssoLogin.zf")}",
        )
        val (_, body) = request("GET", "https://bkxgxt.hzau.edu.cn/zftal-xgxt-web/fwgl/client/myAllFwList.zf")
        val all = JSONObject(body).optJSONArray("myAllFwList") ?: JSONArray()
        if (keyword.isBlank()) return all
        val out = JSONArray()
        for (i in 0 until all.length()) {
            val item = all.optJSONObject(i) ?: continue
            if (item.optString("fwmc").contains(keyword, ignoreCase = true)) out.put(item)
        }
        return out
    }

    fun fetchXgxtApplications(): JSONObject {
        request(
            "GET",
            "https://cas-paas.hzau.edu.cn/cas/login?service=${HzauHttp.encode("https://bkxgxt.hzau.edu.cn/zftal-xgxt-web/xtgl/login/ssoLogin.zf")}",
        )
        val (_, body) = request(
            "GET",
            "https://bkxgxt.hzau.edu.cn/zftal-xgxt-web/bizFlow/applylist.zf?showCount=10&currentPage=1&flowStatus=underway%2Cback%2Cwait",
        )
        return JSONObject(body)
    }

    /** 发送携带当前 CAS 子站 Cookie 的 JSON POST 请求。 */
    fun requestJsonPost(url: String, jsonBody: String = "{}"): Pair<String, String> {
        val u = URL(url)
        val conn = (u.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            val ck = cookieHeader(u.host)
            if (ck.isNotEmpty()) setRequestProperty("Cookie", ck)
            doOutput = true
        }
        return try {
            conn.outputStream.use { it.write(jsonBody.toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            storeCookies(u.host, conn)
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val text = stream?.use {
                BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText()
            }.orEmpty()
            conn.url.toString() to text
        } finally {
            conn.disconnect()
        }
    }

    // ---- 图书馆座位预约 (libseat.hzau.edu.cn) ----

    fun ensureLibSeatSso() {
        val target = "http://libseat.hzau.edu.cn/cas"
        val (u, _) = request("GET", "https://cas-paas.hzau.edu.cn/cas/login?service=${HzauHttp.encode(target)}")
        if (u.contains("cas-paas.hzau.edu.cn") || u.contains("/login")) {
            throw HzauApiException("图书馆座位预约 CAS 认证未通过，请重新登录")
        }
    }

    fun fetchLibSeatFree(onDate: String = ""): String {
        ensureLibSeatSso()
        val url = "http://libseat.hzau.edu.cn/freeBook/ajaxSearch" +
            "?onDate=${HzauHttp.encode(onDate)}&building=null&room=null&hour=null&startMin=null&endMin=null&power=null&window=null"
        return request("GET", url).second
    }

    fun fetchLibSeatHistoryHtml(): String {
        ensureLibSeatSso()
        return request("GET", "http://libseat.hzau.edu.cn/history?type=SEAT").second
    }

    fun fetchLibSeatViolationsHtml(): String {
        ensureLibSeatSso()
        return request("GET", "http://libseat.hzau.edu.cn/user/violations").second
    }

    // ---- 图书馆信息空间/研讨间预约 (libroom.hzau.edu.cn) ----

    fun ensureLibRoomSso() {
        val service = "http://libroom.hzau.edu.cn/loginall.aspx?page=center"
        val (u, _) = request("GET", "https://cas-paas.hzau.edu.cn/cas/login?service=${HzauHttp.encode(service)}")
        if (u.contains("cas-paas.hzau.edu.cn")) {
            throw HzauApiException("图书馆信息空间 CAS 认证未通过，请重新登录")
        }
    }

    fun fetchLibRoomStatus(kindId: String, dateYmd: String): String {
        ensureLibRoomSso()
        val url = "http://libroom.hzau.edu.cn/ClientWeb/pro/ajax/device.aspx" +
            "?dev_order=&kind_order=&classkind=1&display=cld&md=d&kind_id=${HzauHttp.encode(kindId)}" +
            "&purpose=&selectOpenAty=&cld_name=default&date=${HzauHttp.encode(dateYmd)}&act=get_rsv_sta"
        return request("GET", url).second
    }

    fun fetchLibRoomHistory(): String {
        ensureLibRoomSso()
        return request(
            "GET",
            "http://libroom.hzau.edu.cn/ClientWeb/pro/ajax/center.aspx?act=get_History_resv&strat=90&StatFlag=New",
        ).second
    }

    // ---- 校园维修 / 宿舍报修 (bx.hzau.edu.cn) ----

    fun ensureRepairSso() {
        val (u, _) = request(
            "GET",
            "https://cas-paas.hzau.edu.cn/cas/login?service=${HzauHttp.encode("https://bx.hzau.edu.cn/appcasRepaire/sso/login.jsp")}",
        )
        if (u.contains("cas-paas.hzau.edu.cn")) {
            throw HzauApiException("校园维修 CAS 认证未通过，请重新登录")
        }
    }

    fun fetchMyRepairs(studentId: String): String {
        ensureRepairSso()
        val ts = System.currentTimeMillis()
        val url = "https://bx.hzau.edu.cn/appor/wx/repair/list" +
            "?t=$ts&applicantId=${HzauHttp.encode(studentId)}&queryMyRepair=1&page=1&size=15"
        return requestJsonPost(url, "{}").second
    }
}

/** 纯 Kotlin 轻量 HTML 表格提取器（先剥离 script/style/注释，防止 JS 代码混入）。 */
object HtmlTables {

    private val scriptRe = Regex("<script\\b[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE)
    private val styleRe = Regex("<style\\b[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE)
    private val commentRe = Regex("<!--[\\s\\S]*?-->")
    private val tableRe = Regex("<table\\b[^>]*>(.*?)</table>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val rowRe = Regex("<tr\\b[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val cellRe = Regex("<t[dh]\\b[^>]*>(.*?)</t[dh]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val tagRe = Regex("<[^>]+>")
    private val jsGarbageRe = Regex(
        "buffer\\d+\\.append|temp_rets|majortemp|Math\\.floor|newDate\\.toLocaleString|" +
            "Button with icon only|\\+\\s*(minlimit|isround|academicyear|sex|property)\\s*\\+",
        RegexOption.IGNORE_CASE,
    )

    fun parse(html: String): List<List<List<String>>> {
        val cleanedHtml = html
            .replace(scriptRe, " ")
            .replace(styleRe, " ")
            .replace(commentRe, " ")
        return tableRe.findAll(cleanedHtml).mapNotNull { tbl ->
            val rows = rowRe.findAll(tbl.groupValues[1]).mapNotNull { tr ->
                val cells = cellRe.findAll(tr.groupValues[1]).map { td ->
                    td.groupValues[1]
                        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
                        .replace(tagRe, "")
                        .replace("&nbsp;", " ")
                        .replace("&amp;", "&")
                        .replace("&lt;", "<")
                        .replace("&gt;", ">")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                }.toList()
                val joined = cells.joinToString(" ")
                cells.takeIf { list ->
                    list.any { it.isNotEmpty() } && !jsGarbageRe.containsMatchIn(joined)
                }
            }.toList()
            rows.takeIf { it.isNotEmpty() }
        }.toList()
    }
}

/** 华农多系统返回数据的结构化清洗与解析器（对齐实测接口格式）。 */
object HzauParsers {

    data class HealthTestItem(
        val name: String,
        val result: String,
        val score: String,
        val level: String,
    )

    data class HealthTestSummary(
        val year: String = "",
        val totalScore: String = "",
        val level: String = "",
        val height: String = "",
        val weight: String = "",
        val updatedAt: String = "",
        val items: List<HealthTestItem> = emptyList(),
        val availableYears: List<String> = emptyList(),
    )

    data class PeCourseScore(
        val term: String,
        val courseName: String,
        val score: String,
        val level: String,
        val teacher: String,
    )

    data class LakeRunSummary(
        val terms: List<Pair<String, String>> = emptyList(),
        val ruleDate: String = "",
        val ruleTime: String = "",
        val ruleDistance: String = "",
    )

    data class NetworkDevice(
        val ip: String,
        val onlineTime: String,
        val usedTraffic: String,
    )

    data class NetworkOverview(
        val productName: String = "",
        val balance: String = "",
        val usedDuration: String = "",
        val settleDate: String = "",
        val usedTraffic: String = "",
        val devices: List<NetworkDevice> = emptyList(),
    )

    data class ExamEntry(
        val courseName: String,
        val examType: String,
        val rawTime: String,
        val dateStr: String,
        val startTime: String,
        val endTime: String,
        val room: String,
        val seat: String,
        val startAt: LocalDateTime?,
        val endAt: LocalDateTime?,
        val daysUntil: Long?,
    )

    data class ExamSplit(
        val upcoming: List<ExamEntry>,
        val finished: List<ExamEntry>,
    )

    fun formatRunCount(raw: String): String {
        val cleaned = raw.trim().replace(Regex("\\(.*?\\)"), "").trim()
        val num = cleaned.toDoubleOrNull() ?: return cleaned.ifBlank { "0" }
        return if (num % 1.0 == 0.0) num.toInt().toString() else "%.1f".format(num)
    }

    /**
     * 华农健康云（tygl.hzau.edu.cn）体测年度查询参数：
     * 实测页面链接为 `2026年 -> 2026-2027_1`、`2025年 -> 2025-2026_1`、`2024年 -> 2024-2025_1`。
     */
    fun fitnessYearParam(yearLabel: String): String {
        val y = yearLabel.filter { it.isDigit() }.toIntOrNull() ?: return ""
        return "$y-${y + 1}_1"
    }

    fun parseHealthTest(tables: List<List<List<String>>>): HealthTestSummary {
        val kv = linkedMapOf<String, String>()
        val items = mutableListOf<HealthTestItem>()
        val yearChips = linkedSetOf<String>()
        val yearCellRe = Regex("^(\\d{4})年$")
        tables.forEach { tbl ->
            if (tbl.isEmpty()) return@forEach
            val header = tbl[0]
            if (header.size >= 8 && header[0] == "项目" && header[1] == "成绩") {
                tbl.drop(1).forEach { row ->
                    for (offset in listOf(0, 4)) {
                        if (row.size >= offset + 4) {
                            val name = row[offset].trim()
                            val res = row[offset + 1].trim()
                            val score = row[offset + 2].trim()
                            val level = row[offset + 3].trim()
                            if (name.isNotBlank() && name != "加分" && score != "加分原因") {
                                items += HealthTestItem(name, res, score, level)
                            }
                        }
                    }
                }
            } else {
                tbl.forEach { row ->
                    row.forEach { cell ->
                        yearCellRe.matchEntire(cell.trim())?.groupValues?.getOrNull(1)?.let { yearChips += it }
                    }
                    var i = 0
                    while (i + 1 < row.size) {
                        val k = row[i].trim()
                        val v = row[i + 1].trim()
                        if (k.isNotBlank() && k.length <= 12) kv[k] = v
                        i += 2
                    }
                }
            }
        }
        val parsedYear = kv["测试年度"].orEmpty().trim()
        if (parsedYear.length == 4 && parsedYear.all { it.isDigit() }) {
            yearChips += parsedYear
        }
        val sortedYears = yearChips.sortedDescending()
        return HealthTestSummary(
            year = parsedYear,
            totalScore = kv["成绩"].orEmpty(),
            level = kv["等级"].orEmpty(),
            height = kv["身高"].orEmpty(),
            weight = kv["体重"].orEmpty(),
            updatedAt = kv["最后更新"].orEmpty(),
            items = items,
            availableYears = sortedYears,
        )
    }

    fun parsePeScores(tables: List<List<List<String>>>): List<PeCourseScore> {
        val out = mutableListOf<PeCourseScore>()
        tables.forEach { tbl ->
            if (tbl.size < 2) return@forEach
            val header = tbl[0]
            if (header.none { it.contains("体育课程") }) return@forEach
            tbl.drop(1).forEach { row ->
                if (row.size < 9) return@forEach
                val term = "${row[0]}-${row[1]}"
                val rawName = row[2].substringBefore("(").trim().ifBlank { row[2] }
                val score = row[5].ifBlank { row[3] }
                val level = row[6].ifBlank { row[4] }
                val teacher = row[8]
                out += PeCourseScore(term, rawName, score, level, teacher)
            }
        }
        return out
    }

    fun parseLakeRun(tables: List<List<List<String>>>): LakeRunSummary {
        val terms = mutableListOf<Pair<String, String>>()
        val kv = linkedMapOf<String, String>()
        tables.forEach { tbl ->
            if (tbl.isEmpty()) return@forEach
            val h = tbl[0]
            if (h.size >= 3 && h[0] == "学年" && h[2].contains("环湖跑")) {
                tbl.drop(1).forEach { row ->
                    if (row.size >= 3) {
                        terms += "${row[0]}-${row[1]}" to formatRunCount(row[2])
                    }
                }
            } else {
                tbl.forEach { row ->
                    var i = 0
                    while (i + 1 < row.size) {
                        val k = row[i].trim()
                        val v = row[i + 1].trim()
                        if (k.isNotBlank()) kv[k] = v
                        i += 2
                    }
                }
            }
        }
        return LakeRunSummary(
            terms = terms,
            ruleDate = kv["日期限制"].orEmpty(),
            ruleTime = kv["运动时间"].orEmpty(),
            ruleDistance = kv["距离限制"].orEmpty(),
        )
    }

    fun parseTestOrders(tables: List<List<List<String>>>): List<Pair<String, List<String>>> {
        val out = mutableListOf<Pair<String, List<String>>>()
        tables.forEach { tbl ->
            if (tbl.isEmpty()) return@forEach
            val title = tbl[0].firstOrNull().orEmpty()
            val bodyRows = tbl.drop(1).filter { row ->
                val joined = row.joinToString("")
                joined.isNotBlank() && !joined.contains("暂无数据") && row.firstOrNull() != "行号"
            }
            if (bodyRows.isNotEmpty()) {
                bodyRows.forEach { r ->
                    out += title to r
                }
            }
        }
        return out
    }

    fun parseNetworkOverview(tables: List<List<List<String>>>): NetworkOverview {
        var productName = ""
        var balance = ""
        var usedDuration = ""
        var settleDate = ""
        var usedTraffic = ""
        val devices = mutableListOf<NetworkDevice>()

        tables.forEach { tbl ->
            if (tbl.size < 2) return@forEach
            val header = tbl[0]
            if (header.any { it.contains("产品余额") }) {
                val r = tbl[1]
                productName = r.getOrNull(0).orEmpty()
                balance = r.getOrNull(1).orEmpty()
                usedDuration = r.getOrNull(2).orEmpty()
                settleDate = r.getOrNull(4).orEmpty().let {
                    if (it == "--" || it.isBlank()) r.getOrNull(5).orEmpty() else r.getOrNull(5).orEmpty()
                }
            } else if (header.any { it.contains("IP地址") }) {
                tbl.drop(1).forEach { r ->
                    val ip = r.getOrNull(1).orEmpty()
                    val online = r.getOrNull(2).orEmpty()
                    val traffic = r.getOrNull(3).orEmpty()
                    if (usedTraffic.isBlank() && traffic.isNotBlank()) usedTraffic = traffic
                    if (productName.isBlank()) productName = r.getOrNull(4).orEmpty()
                    if (ip.isNotBlank()) devices += NetworkDevice(ip, online, traffic)
                }
            }
        }
        return NetworkOverview(productName, balance, usedDuration, settleDate, usedTraffic, devices)
    }

    fun parseExamSchedule(arr: JSONArray, now: LocalDateTime = LocalDateTime.now()): ExamSplit {
        val upcoming = mutableListOf<ExamEntry>()
        val finished = mutableListOf<ExamEntry>()
        val timePattern = Regex("(\\d{4}-\\d{2}-\\d{2})\\s*\\((\\d{2}:\\d{2})-(\\d{2}:\\d{2})\\)")

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val rawTime = o.optString("kssj").trim()
            val m = timePattern.find(rawTime)
            val dateStr = m?.groupValues?.get(1).orEmpty()
            val startStr = m?.groupValues?.get(2).orEmpty()
            val endStr = m?.groupValues?.get(3).orEmpty()
            val startAt = runCatching {
                LocalDateTime.of(LocalDate.parse(dateStr), LocalTime.parse(startStr))
            }.getOrNull()
            val endAt = runCatching {
                LocalDateTime.of(LocalDate.parse(dateStr), LocalTime.parse(endStr))
            }.getOrNull()
            val daysUntil = startAt?.let { ChronoUnit.DAYS.between(now.toLocalDate(), it.toLocalDate()) }
            val entry = ExamEntry(
                courseName = o.optString("kcmc").trim(),
                examType = o.optString("ksmc").trim(),
                rawTime = rawTime,
                dateStr = dateStr,
                startTime = startStr,
                endTime = endStr,
                room = o.optString("cdmc").trim(),
                seat = o.optString("zwh").trim(),
                startAt = startAt,
                endAt = endAt,
                daysUntil = daysUntil,
            )
            val isEnded = endAt != null && endAt.isBefore(now)
            if (isEnded) finished += entry else upcoming += entry
        }
        upcoming.sortBy { it.startAt ?: LocalDateTime.MAX }
        finished.sortByDescending { it.startAt ?: LocalDateTime.MIN }
        return ExamSplit(upcoming = upcoming, finished = finished)
    }

    /** 裁剪充电桩返回体（去除庞大 ports 数组，防止超出 16 KB 单值缓存限制）。 */
    fun compactChargerPayload(raw: JSONObject): JSONObject {
        val devices = raw.optJSONArray("devices") ?: JSONArray()
        val slimDevices = JSONArray()
        for (i in 0 until devices.length()) {
            val d = devices.optJSONObject(i) ?: continue
            slimDevices.put(
                JSONObject()
                    .put("name", d.optString("name"))
                    .put("group", d.optString("group"))
                    .put("count", d.optInt("count", 0))
                    .put("free", d.optInt("free", 0)),
            )
        }
        return JSONObject()
            .put("device_count", raw.optInt("device_count", slimDevices.length()))
            .put("total_ports", raw.optInt("total_ports", 0))
            .put("free_ports", raw.optInt("free_ports", 0))
            .put("devices", slimDevices)
    }

    // ---- 智慧场馆（zhcg.hzau.edu.cn v2.0.0）结构化模型与解析 ----

    data class VenueScene(
        val uuid: String,
        val name: String,
        val groupName: String = "东体育馆",
        val relatedType: String = "DEV",
        val sceneUseTypeInt: Int = 2,
        val singleReserveNum: Int = 2,
        val sysNo: Int = 100,
        val introText: String = "",
    ) {
        val isPerPerson: Boolean get() = (sceneUseTypeInt and 4) != 0
        val useTypeParam: String get() = if (isPerPerson) "SPORT_PERSON" else "SPORT_GROUP"
    }

    enum class VenueSlotStatus { FREE, BOOKED, LOCKED, CLOSED }

    data class VenueSession(
        val uuid: String,
        val sessionId: String,
        val beginDate: Int,
        val endDate: Int,
        val beginTime: String,
        val endTime: String,
        val sceneUseType: String,
        val allowUserNum: Int,
        val resvUserNum: Int,
        val priceFen: Int,
        val status: VenueSlotStatus,
        val statusReason: String,
        val memo: String,
    ) {
        val isFree: Boolean get() = status == VenueSlotStatus.FREE
        val remainingQuota: Int get() = (allowUserNum - resvUserNum).coerceAtLeast(0)

        fun dateIso(): String {
            val s = beginDate.toString()
            return if (s.length == 8) "${s.substring(0, 4)}-${s.substring(4, 6)}-${s.substring(6, 8)}" else s
        }

        fun priceLabel(): String = when {
            priceFen <= 0 -> "免费"
            priceFen % 100 == 0 -> "¥${priceFen / 100}"
            else -> "¥%.2f".format(priceFen / 100.0).trimEnd('0').trimEnd('.')
        }
    }

    data class VenueCourt(
        val uuid: String,
        val siteName: String,
        val siteType: String,
        val sceneUuid: String,
        val location: String,
        val openState: Int,
        val formUuid: String,
        val sessions: List<VenueSession>,
    ) {
        val freeSessions: List<VenueSession> get() = sessions.filter { it.isFree }
        val freeCount: Int get() = freeSessions.size
    }

    data class VenueReserveRecord(
        val uuid: String,
        val title: String,
        val timeRange: String,
        val statusLabel: String,
        val priceLabel: String,
        val canCancel: Boolean,
        val needsPayment: Boolean,
    )

    fun stripHtmlNotice(html: String): String {
        if (html.isBlank()) return ""
        return html
            .replace(Regex("</p\\s*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    fun parseVenueCourts(arr: JSONArray, fallbackSceneUuid: String): List<VenueCourt> {
        val out = mutableListOf<VenueCourt>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val uuid = o.optString("resvUuid").trim().ifBlank { o.optString("uuid").trim() }
            val name = o.optString("siteName").trim().ifBlank { "场地 #${i + 1}" }
            val siteType = o.optString("siteType").trim().ifBlank { "DEV" }
            val sceneUuid = o.optString("sceneUuid").trim().ifBlank { fallbackSceneUuid }
            val openState = o.optInt("openState", 1)
            val locObj = o.optJSONObject("siteLocation")
            val loc = listOf(
                locObj?.optString("buildingName").orEmpty().trim(),
                locObj?.optString("floorName").orEmpty().trim(),
            ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            val formUuid = o.optJSONObject("formRuleVo")?.optString("formUuid").orEmpty().trim()
                .ifBlank { o.optString("formUuid").trim() }

            val sessArr = o.optJSONArray("sessionVo") ?: JSONArray()
            val sessions = mutableListOf<VenueSession>()
            for (j in 0 until sessArr.length()) {
                val s = sessArr.optJSONObject(j) ?: continue
                val rs = s.optJSONObject("reserveStatus")
                val rsFlag = rs?.optString("reserveStatus").orEmpty().trim()
                val rsCode = rs?.optInt("code", 0) ?: 0
                val rsReason = rs?.optString("reserveStatusReason").orEmpty().trim()
                val memo = s.optString("memo").trim()
                val status = when {
                    rsFlag.equals("Y", ignoreCase = true) -> VenueSlotStatus.FREE
                    rsCode == 401000141 -> VenueSlotStatus.LOCKED
                    rsCode == 401000136 -> VenueSlotStatus.BOOKED
                    else -> VenueSlotStatus.CLOSED
                }
                val feeObj = s.optJSONObject("userFeeDetails")
                val priceFen = feeObj?.optInt("chargingUnitPrice", 0)
                    ?: s.optJSONArray("ruleFeeDetailList")?.optJSONObject(0)?.optInt("chargingUnitPrice", 0)
                    ?: 0
                sessions += VenueSession(
                    uuid = s.optString("uuid").trim(),
                    sessionId = s.optString("sessionId").trim(),
                    beginDate = s.optInt("beginDate", 0),
                    endDate = s.optInt("endDate", 0),
                    beginTime = s.optString("beginTime").trim(),
                    endTime = s.optString("endTime").trim(),
                    sceneUseType = s.optString("sceneUseType").trim().ifBlank { "SPORT_GROUP" },
                    allowUserNum = s.optInt("allowUserNum", 1),
                    resvUserNum = s.optInt("resvUserNum", 0),
                    priceFen = priceFen,
                    status = status,
                    statusReason = rsReason.ifBlank { memo },
                    memo = memo,
                )
            }
            out += VenueCourt(
                uuid = uuid,
                siteName = name,
                siteType = siteType,
                sceneUuid = sceneUuid,
                location = loc,
                openState = openState,
                formUuid = formUuid,
                sessions = sessions,
            )
        }
        return out
    }

    fun parseVenueRecords(arr: JSONArray, isHistory: Boolean): List<VenueReserveRecord> {
        val out = mutableListOf<VenueReserveRecord>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val uuid = o.optString("resvUuid").trim().ifBlank { o.optString("uuid").trim() }
            val sceneName = o.optString("sceneName").trim()
            val siteVo = o.optJSONArray("siteVoList")?.optJSONObject(0)
            val siteName = o.optString("siteName").trim()
                .ifBlank { siteVo?.optString("siteName").orEmpty().trim() }
                .ifBlank { sceneName }
                .ifBlank { "场馆预约" }
            val title = if (sceneName.isNotBlank() && !siteName.contains(sceneName)) {
                "$sceneName · $siteName"
            } else {
                siteName
            }

            // 兼容 resvTime 为数组/对象或平铺字段
            val timeRange = buildString {
                val rtArr = o.optJSONArray("resvTime")
                val rtObj = o.optJSONObject("resvTime")
                when {
                    rtArr != null && rtArr.length() > 0 -> {
                        val first = rtArr.optJSONObject(0)
                        val st = first?.optString("startTime").orEmpty().trim()
                        val et = first?.optString("endTime").orEmpty().trim()
                        append(formatVenueTimePair(st, et))
                    }
                    rtObj != null -> {
                        append(formatVenueTimePair(rtObj.optString("startTime"), rtObj.optString("endTime")))
                    }
                    else -> {
                        val begin = o.optString("resvBeginTime").trim()
                        val end = o.optString("resvEndTime").trim()
                        if (begin.isNotBlank()) {
                            append(formatVenueTimePair(begin, end))
                        } else {
                            append(
                                listOf(
                                    o.optString("reserveDate").trim(),
                                    o.optString("reserveTime").trim().ifBlank { o.optString("timePeriod").trim() },
                                ).filter { it.isNotBlank() }.joinToString(" "),
                            )
                        }
                    }
                }
            }

            val extStatus = o.optInt("resvExtendStatus", 0)
            val statusCode = o.optString("resvStatus").trim().ifBlank { o.optString("resvRecStatus").trim() }
            val rawStatus = o.optString("statusName").trim()
                .ifBlank { o.optString("resvRecStatusName").trim() }
                .ifBlank {
                    when {
                        !isHistory && extStatus == 1 -> "待支付"
                        statusCode == "RESV_UNEFFECT" -> "待使用"
                        statusCode == "RESV_EFFECT" -> "使用中"
                        statusCode == "RESV_FINISH" -> "已完成"
                        statusCode == "RESV_CANCEL" -> "已取消"
                        else -> if (isHistory) "已完成" else "进行中"
                    }
                }
            val payStatus = o.optString("payStatus").trim()
            val needsPay = (!isHistory && extStatus == 1) ||
                payStatus.equals("UNPAID", ignoreCase = true) ||
                rawStatus.contains("待支付") ||
                rawStatus.contains("未支付")
            val fen = o.optInt("resvMoney", o.optInt("orderMoney", o.optInt("payMoney", 0)))
            val priceLabel = when {
                fen <= 0 -> ""
                fen % 100 == 0 -> "¥${fen / 100}"
                else -> "¥%.2f".format(fen / 100.0).trimEnd('0').trimEnd('.')
            }
            val canCancel = !isHistory && uuid.isNotBlank() &&
                !rawStatus.contains("取消") && !rawStatus.contains("完成")

            out += VenueReserveRecord(
                uuid = uuid,
                title = title,
                timeRange = timeRange,
                statusLabel = rawStatus,
                priceLabel = priceLabel,
                canCancel = canCancel,
                needsPayment = needsPay,
            )
        }
        return out
    }

    private fun formatVenueTimePair(start: String, end: String): String {
        val s = start.trim().removeSuffix(":00")
        val e = end.trim().removeSuffix(":00")
        if (s.isBlank()) return e
        if (e.isBlank()) return s
        val sDate = s.substringBefore(" ")
        val eDate = e.substringBefore(" ")
        val eTime = e.substringAfter(" ", e)
        return if (sDate == eDate && s.contains(" ")) "$s - $eTime" else "$s ~ $e"
    }

    // ---- 图书馆座位预约 / 信息空间 / 宿舍报修解析 ----

    data class LibSeatEntry(
        val id: String,
        val seatNo: String,
        val roomName: String,
        val hasPower: Boolean = false,
        val hasWindow: Boolean = false,
    )

    data class LibSeatRecord(
        val title: String,
        val timeText: String,
        val status: String,
    )

    data class LibRoomEntry(
        val title: String,
        val labName: String,
        val openRange: String,
        val bookedRanges: List<String>,
    )

    data class RepairTicket(
        val orderNo: String,
        val location: String,
        val content: String,
        val statusLabel: String,
        val submitTime: String,
    )

    private val htmlTagRe = Regex("<[^>]+>")
    private val seatLiRe = Regex("<li[^>]*id=[\"']seat_(\\d+)[\"'][^>]*>([\\s\\S]*?)</li>", RegexOption.IGNORE_CASE)

    fun parseLibSeatFree(rawJson: String): List<LibSeatEntry> {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
        val html = obj.optString("seatStr").ifBlank { rawJson }
        val out = mutableListOf<LibSeatEntry>()
        seatLiRe.findAll(html).forEach { m ->
            val id = m.groupValues[1]
            val inner = m.groupValues[2]
            val plain = inner
                .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
                .replace(htmlTagRe, " ")
                .replace("&nbsp;", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            val parts = plain.split(" ", limit = 2)
            val seatNo = parts.firstOrNull().orEmpty()
            val roomName = parts.getOrNull(1).orEmpty().ifBlank { "阅览区" }
            val hasPower = inner.contains("power", ignoreCase = true) || plain.contains("电源")
            val hasWindow = inner.contains("window", ignoreCase = true) || plain.contains("靠窗")
            if (seatNo.isNotBlank()) {
                out += LibSeatEntry(id, seatNo, roomName, hasPower, hasWindow)
            }
        }
        return out
    }

    fun parseLibSeatRecords(html: String): List<LibSeatRecord> {
        val tables = HtmlTables.parse(html)
        val out = mutableListOf<LibSeatRecord>()
        tables.forEach { rows ->
            rows.drop(1).forEach { cells ->
                if (cells.size >= 2) {
                    val title = cells.getOrNull(0).orEmpty()
                    val time = cells.getOrNull(1).orEmpty()
                    val status = cells.lastOrNull().orEmpty()
                    if (title.isNotBlank() && !title.contains("预约记录")) {
                        out += LibSeatRecord(title, time, status)
                    }
                }
            }
        }
        if (out.isEmpty()) {
            val blockRe = Regex("<(?:dl|div)[^>]*class=[\"'][^\"']*(?:history|item|record)[^\"']*[\"'][^>]*>([\\s\\S]*?)</(?:dl|div)>", RegexOption.IGNORE_CASE)
            blockRe.findAll(html).take(20).forEach { m ->
                val text = m.groupValues[1]
                    .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " · ")
                    .replace(htmlTagRe, " ")
                    .replace("&nbsp;", " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (text.length in 6..180) {
                    out += LibSeatRecord(text, "", "")
                }
            }
        }
        return out
    }

    fun parseLibRoomStatus(rawJson: String): List<LibRoomEntry> {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
        val arr = obj.optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<LibRoomEntry>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val title = item.optString("title").ifBlank { item.optString("name") }.trim()
            if (title.isBlank()) continue
            val labName = item.optString("labName").trim()
            val openStart = item.optString("openStart").trim()
            val openEnd = item.optString("openEnd").trim()
            val openRange = if (openStart.isNotBlank() && openEnd.isNotBlank()) "$openStart-$openEnd" else "08:00-21:00"
            val tsArr = item.optJSONArray("ts")
            val booked = mutableListOf<String>()
            if (tsArr != null) {
                for (j in 0 until tsArr.length()) {
                    val slot = tsArr.optJSONObject(j) ?: continue
                    val s = slot.optString("start").substringAfter(" ").take(5)
                    val e = slot.optString("end").substringAfter(" ").take(5)
                    if (s.isNotBlank() && e.isNotBlank()) booked += "$s-$e"
                }
            }
            out += LibRoomEntry(title, labName, openRange, booked)
        }
        return out
    }

    fun parseLibRoomHistory(rawJson: String): List<LibSeatRecord> {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<LibSeatRecord>()
        val arr = obj.optJSONArray("data")
        if (arr != null && arr.length() > 0) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val title = item.optString("devName").ifBlank { item.optString("title") }.trim()
                val time = listOf(item.optString("begin"), item.optString("end"))
                    .filter { it.isNotBlank() }
                    .joinToString(" - ")
                val status = item.optString("states").ifBlank { item.optString("state") }
                    .replace(htmlTagRe, "")
                    .trim()
                if (title.isNotBlank() || time.isNotBlank()) {
                    out += LibSeatRecord(title.ifBlank { "研讨间预约" }, time, status)
                }
            }
            return out
        }
        val msgHtml = obj.optString("msg").trim()
        if (msgHtml.contains("<tr", ignoreCase = true)) {
            HtmlTables.parse("<table>$msgHtml</table>").forEach { rows ->
                rows.forEach { cells ->
                    val joined = cells.joinToString(" ").trim()
                    if (joined.isBlank() || joined.contains("没有数据")) return@forEach
                    val title = cells.getOrNull(0).orEmpty().ifBlank { "研讨间预约" }
                    val time = cells.getOrNull(2).orEmpty().ifBlank { cells.getOrNull(1).orEmpty() }
                    val status = if (cells.size >= 4) cells.getOrNull(3).orEmpty() else cells.lastOrNull().orEmpty()
                    out += LibSeatRecord(title, time, if (status == title || status == time) "" else status)
                }
            }
        }
        return out
    }

    fun parseRepairTickets(rawJson: String): List<RepairTicket> {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
        val data = obj.opt("data")
        val arr = when (data) {
            is JSONArray -> data
            is JSONObject -> data.optJSONArray("records")
                ?: data.optJSONArray("list")
                ?: data.optJSONArray("rows")
                ?: JSONArray()
            else -> obj.optJSONArray("rows") ?: JSONArray()
        }
        val out = mutableListOf<RepairTicket>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val orderNo = o.optString("repairNo").ifBlank { o.optString("orderNo") }.ifBlank { o.optString("id") }
            val loc = listOf(
                o.optString("campusName"),
                o.optString("buildingName"),
                o.optString("address").ifBlank { o.optString("detailedAddress") },
            ).filter { it.isNotBlank() && it != "null" }.joinToString(" · ")
            val content = o.optString("repairContent")
                .ifBlank { o.optString("description") }
                .ifBlank { o.optString("maintenanceItemName") }
                .ifBlank { "宿舍报修" }
            val status = o.optString("statusName")
                .ifBlank { o.optString("stateName") }
                .ifBlank { o.optString("repairState") }
                .ifBlank { "处理中" }
            val time = o.optString("createTime").ifBlank { o.optString("applyTime") }
            out += RepairTicket(orderNo, loc, content, status, time)
        }
        return out
    }
}

/** 官方缴费入口（严格遵守 Leobuddy 安全边界：仅返回/跳转官方渠道，不提交订单、不代扣款）。 */
object HzauPayments {

    data class Entry(
        val key: String,
        val name: String,
        val channel: String,
        val url: String,
        val note: String,
    )

    fun buildWeComDormPowerUrl(): String {
        val redirect = HzauHttp.encode("https://sdgl.hzau.edu.cn/mobile/pages/preposition")
        return "https://open.weixin.qq.com/connect/oauth2/authorize" +
            "?appid=wxc0d5e05946cff6e1&redirect_uri=$redirect" +
            "&response_type=code&scope=snsapi_base&agentid=1000143&state=qywx#wechat_redirect"
    }

    val allEntries: List<Entry> = listOf(
        Entry(
            key = "electricity",
            name = "宿舍电费充值",
            channel = "企业微信 · 微信支付",
            url = buildWeComDormPowerUrl(),
            note = "电控移动端（sdgl.hzau.edu.cn/mobile/）经企业微信 OAuth 鉴权后充值，不自动下单",
        ),
        Entry(
            key = "network_alipay",
            name = "校园网费（支付宝）",
            channel = "支付宝直链",
            url = "https://zizhu.hzau.edu.cn/pays",
            note = "CAS 登录后跳转 /pay/alipay 完成网络自助充值",
        ),
        Entry(
            key = "tuition",
            name = "学费与财务缴费",
            channel = "统一支付平台",
            url = "http://jccpay.hzau.edu.cn/",
            note = "财务统一支付平台（需学号密码及图形验证码），支持收银台微信/支付宝",
        ),
    )
}
