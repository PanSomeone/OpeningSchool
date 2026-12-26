package com.openschedule.plugin.hzau.library

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.openschedule.plugin.hzau.shared.HzauCasSession
import com.openschedule.plugin.hzau.shared.HzauLionClient
import com.openschedule.plugin.hzau.shared.HzauParsers
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 华农「图书馆与预约」原生液态玻璃插件：
 * - 馆藏检索（免登录 OPAC）
 * - 座位预约查询与我的预约（CAS SSO 直连 libseat.hzau.edu.cn）
 * - 信息空间 / 研讨间实时状态（CAS SSO 直连 libroom.hzau.edu.cn）
 */
class LibraryPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentPurple = Color.parseColor("#7C3AED")
    private val accentBlue = Color.parseColor("#0071E3")
    private val accentGreen = Color.parseColor("#16A34A")
    private val accentAmber = Color.parseColor("#D97706")

    private val typeLabels = listOf("全部", "书名", "作者")
    private val typeCodes = listOf("wrd", "wti", "wau")

    private val roomKinds = listOf(
        "小组研究室" to "100455313",
        "学术讨论间" to "100455315",
        "影音鉴赏间" to "100455317",
        "数字悦读研讨区" to "101391976",
        "课程学习专用" to "103299473",
        "求职面试专用" to "107874291",
    )

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("search", "馆藏检索", "book") { ctx -> buildSearchScreen(ctx) },
        NativeScreen("seat", "座位预约", "grid") { ctx -> buildSeatScreen(ctx) },
        NativeScreen("room", "研讨间", "star") { ctx -> buildRoomScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("library_quick", "图书馆", "book", columns = 1, rows = 1) { ctx ->
            buildWidget(ctx)
        },
    )

    private fun credentials(): Pair<String, String> =
        host?.getString("campus.username", "").orEmpty() to host?.getString("campus.password", "").orEmpty()

    private fun casTgc(): String = host?.getString("campus.cas_tgc", "").orEmpty()

    private fun hasCasAuth(): Boolean {
        val (u, p) = credentials()
        return casTgc().isNotBlank() || (u.isNotBlank() && p.isNotBlank())
    }

    private fun openExternalUrl(context: Context, url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }.onFailure {
            Toast.makeText(context, "无法打开浏览器", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------------------------------------------------------- 页面 1：馆藏检索

    private fun buildSearchScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val resultBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val purpleFg = LiquidGlass.readableAccent(context, accentPurple)

        var selectedTypeIdx = 0
        val kwInput = LiquidGlass.input(context, "输入书名或作者", host?.getString(KEY_LAST_KW, "").orEmpty())
        val statusText = LiquidGlass.text(context, "", 12.5f, LiquidGlass.textSecondary(context))
        val chipHolder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        fun rebuildChips() {
            chipHolder.removeAllViews()
            chipHolder.addView(
                LiquidGlass.chipRow(context, typeLabels, selectedTypeIdx, accentPurple) { idx ->
                    selectedTypeIdx = idx
                    rebuildChips()
                },
            )
        }

        fun renderResults(data: JSONObject) {
            resultBox.removeAllViews()
            val total = data.optInt("totalCnt", 0)
            val list = data.optJSONArray("bookList") ?: JSONArray()
            resultBox.addView(LiquidGlass.sectionTitle(context, "共命中 $total 册"))
            if (list.length() == 0) {
                val empty = LiquidGlass.card(context)
                empty.addView(LiquidGlass.text(context, "未检索到匹配书目", 13.5f, LiquidGlass.textSecondary(context)))
                resultBox.addView(empty)
                return
            }
            for (i in 0 until list.length()) {
                val book = list.optJSONObject(i) ?: continue
                val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                card.addView(LiquidGlass.text(context, book.optString("name"), 15f, bold = true))
                val pub = book.optString("publish").replace("/", "").trim()
                val meta = listOf(book.optString("author").trim(), pub).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    card.addView(
                        LiquidGlass.text(context, meta, 12.5f, LiquidGlass.textSecondary(context))
                            .apply { setPadding(0, LiquidGlass.dp(context, 3), 0, LiquidGlass.dp(context, 8)) },
                    )
                } else {
                    card.addView(LiquidGlass.spacer(context, 6))
                }
                val detailBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                val rd = book.optString("rd")
                val no = book.optString("no")
                val detailBtn = LiquidGlass.pillButton(context, "馆藏分布", accentPurple, primary = false) {
                    if (rd.isBlank() && no.isBlank()) return@pillButton
                    detailBox.removeAllViews()
                    detailBox.addView(LiquidGlass.text(context, "查询中...", 12f, LiquidGlass.textMuted(context)))
                    LiquidGlass.runAsync(
                        work = { HzauLionClient.getBookDetail(rd, no) },
                        onSuccess = { detail ->
                            detailBox.removeAllViews()
                            detailBox.addView(LiquidGlass.divider(context))
                            val cls = detail.optString("classification")
                            val isbn = detail.optString("isbn")
                            if (cls.isNotBlank() || isbn.isNotBlank()) {
                                detailBox.addView(LiquidGlass.text(context, "索书分类：$cls  ISBN：$isbn", 12.5f, purpleFg, bold = true))
                            }
                            val sites = detail.optJSONArray("siteList")
                            if (sites != null && sites.length() > 0) {
                                for (sIdx in 0 until sites.length()) {
                                    val s = sites.optJSONObject(sIdx) ?: continue
                                    val row = LinearLayout(context).apply {
                                        orientation = LinearLayout.HORIZONTAL
                                        setPadding(0, LiquidGlass.dp(context, 6), 0, 0)
                                    }
                                    val loc = listOf(s.optString("location"), s.optString("room"), s.optString("number"))
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · ")
                                    row.addView(
                                        LiquidGlass.text(context, loc, 12.5f),
                                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                                    )
                                    val st = s.optString("status").ifBlank { "未知" }
                                    row.addView(
                                        LiquidGlass.badge(
                                            context,
                                            st,
                                            if (st.contains("在馆") || st.contains("可借")) accentGreen else accentPurple,
                                        ),
                                    )
                                    detailBox.addView(row)
                                }
                            } else {
                                detailBox.addView(LiquidGlass.text(context, "暂无借阅区明细", 12f, LiquidGlass.textSecondary(context)))
                            }
                        },
                        onError = { err ->
                            detailBox.removeAllViews()
                            detailBox.addView(LiquidGlass.text(context, "加载失败：${err.message}", 12f, Color.parseColor("#FF3B30")))
                        },
                    )
                }
                card.addView(detailBtn)
                card.addView(detailBox)
                resultBox.addView(card)
            }
        }

        val searchCard = LiquidGlass.card(context, tintColor = accentPurple)
        searchCard.addView(LiquidGlass.text(context, "华农图书馆", 15.5f, purpleFg, bold = true))
        searchCard.addView(LiquidGlass.spacer(context, 8))
        searchCard.addView(kwInput)
        searchCard.addView(LiquidGlass.spacer(context, 8))
        rebuildChips()
        searchCard.addView(chipHolder)
        searchCard.addView(
            LiquidGlass.pillButton(context, "检索馆藏", accentPurple) {
                val kw = kwInput.text.toString().trim()
                if (kw.isBlank()) {
                    Toast.makeText(context, "请输入搜索关键词", Toast.LENGTH_SHORT).show()
                    return@pillButton
                }
                statusText.text = "检索中..."
                val st = typeCodes[selectedTypeIdx]
                LiquidGlass.runAsync(
                    work = { HzauLionClient.searchBooks(kw, st, 1) },
                    onSuccess = { data ->
                        host?.putString(KEY_LAST_KW, kw)
                        host?.putString(KEY_LAST_TOTAL, data.optInt("totalCnt", 0).toString())
                        LiquidGlass.safePut(host, KEY_CACHE_RESULT, data.toString())
                        statusText.text = ""
                        renderResults(data)
                    },
                    onError = { err -> statusText.text = "检索失败：${err.message}" },
                )
            },
        )
        searchCard.addView(statusText.apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) })

        root.addView(searchCard)
        root.addView(resultBox)

        host?.getString(KEY_CACHE_RESULT, null)
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?.let { renderResults(it) }

        return root
    }

    // ---------------------------------------------------------------- 页面 2：座位预约 (libseat.hzau.edu.cn)

    private fun buildSeatScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val resultBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val blueFg = LiquidGlass.readableAccent(context, accentBlue)

        if (!hasCasAuth()) {
            root.addView(LiquidGlass.accountMissingCard(context, accentBlue, host))
        }

        val hero = LiquidGlass.card(context, tintColor = accentBlue)
        hero.addView(LiquidGlass.text(context, "图书馆座位预约", 15.5f, blueFg, bold = true))
        hero.addView(LiquidGlass.spacer(context, 8))
        val status = LiquidGlass.text(context, "", 12.5f, LiquidGlass.textSecondary(context))

        val row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(
            LiquidGlass.pillButton(context, "查询空座", accentBlue) {
                val (u, p) = credentials()
                val tgc = casTgc()
                if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                    LiquidGlass.openSettingsLogin(context, host)
                    return@pillButton
                }
                status.text = "查询空闲座位..."
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        HzauParsers.parseLibSeatFree(cas.fetchLibSeatFree(LocalDate.now().toString()))
                    },
                    onSuccess = { seats ->
                        host?.putString(KEY_LAST_FREE_SEATS, seats.size.toString())
                        status.text = "当前可约空座 ${seats.size} 个"
                        resultBox.removeAllViews()
                        if (seats.isEmpty()) {
                            val empty = LiquidGlass.card(context)
                            empty.addView(LiquidGlass.text(context, "当前时段暂无空闲座位", 13.5f, LiquidGlass.textSecondary(context)))
                            resultBox.addView(empty)
                            return@runAsync
                        }
                        val byRoom = seats.groupBy { it.roomName }
                            .entries
                            .sortedByDescending { it.value.size }
                        byRoom.forEach { (room, list) ->
                            val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                            val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                            top.addView(
                                LiquidGlass.text(context, room, 14.5f, bold = true),
                                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                            )
                            top.addView(LiquidGlass.badge(context, "${list.size} 空座", accentGreen))
                            card.addView(top)
                            val sample = list.take(10).joinToString(" · ") { it.seatNo }
                            card.addView(
                                LiquidGlass.text(context, sample, 12.5f, LiquidGlass.textSecondary(context))
                                    .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                            )
                            resultBox.addView(card)
                        }
                    },
                    onError = { err -> status.text = "查询失败：${err.message}" },
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        row1.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
        row1.addView(
            LiquidGlass.pillButton(context, "我的预约", accentPurple, primary = false) {
                val (u, p) = credentials()
                val tgc = casTgc()
                if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                    LiquidGlass.openSettingsLogin(context, host)
                    return@pillButton
                }
                status.text = "拉取预约记录..."
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        HzauParsers.parseLibSeatRecords(cas.fetchLibSeatHistoryHtml())
                    },
                    onSuccess = { records ->
                        status.text = "近 30 天记录 ${records.size} 条"
                        resultBox.removeAllViews()
                        val card = LiquidGlass.card(context)
                        if (records.isEmpty()) {
                            card.addView(LiquidGlass.text(context, "暂无座位预约记录", 13.5f, LiquidGlass.textSecondary(context)))
                        } else {
                            records.take(15).forEachIndexed { idx, rec ->
                                if (idx > 0) card.addView(LiquidGlass.divider(context))
                                val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                                r.addView(
                                    LiquidGlass.text(context, rec.title, 14f, bold = true),
                                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                                )
                                if (rec.status.isNotBlank()) {
                                    r.addView(LiquidGlass.badge(context, rec.status, accentBlue))
                                }
                                card.addView(r)
                                if (rec.timeText.isNotBlank()) {
                                    card.addView(LiquidGlass.text(context, rec.timeText, 12.5f, LiquidGlass.textSecondary(context)))
                                }
                            }
                        }
                        resultBox.addView(card)
                    },
                    onError = { err -> status.text = "拉取失败：${err.message}" },
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        hero.addView(row1)
        hero.addView(LiquidGlass.spacer(context, 8))
        hero.addView(
            LiquidGlass.pillButton(context, "打开选座预约页", accentGreen, primary = false) {
                openExternalUrl(context, "https://libseat.hzau.edu.cn/login?targetUri=%2F")
            },
        )
        hero.addView(status.apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) })

        root.addView(hero)
        root.addView(resultBox)
        return root
    }

    // ---------------------------------------------------------------- 页面 3：研讨间 / 信息空间预约

    private fun buildRoomScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val resultBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val amberFg = LiquidGlass.readableAccent(context, accentAmber)

        if (!hasCasAuth()) {
            root.addView(LiquidGlass.accountMissingCard(context, accentAmber, host))
        }

        var selectedKindIdx = 0
        var dayOffset = 0
        val kindHolder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val dayHolder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val status = LiquidGlass.text(context, "", 12.5f, LiquidGlass.textSecondary(context))

        fun rebuildSelectors() {
            kindHolder.removeAllViews()
            kindHolder.addView(
                LiquidGlass.chipRow(context, roomKinds.map { it.first }, selectedKindIdx, accentAmber) { idx ->
                    selectedKindIdx = idx
                    rebuildSelectors()
                },
            )
            dayHolder.removeAllViews()
            dayHolder.addView(
                LiquidGlass.chipRow(context, listOf("今天", "明天"), dayOffset, accentBlue) { idx ->
                    dayOffset = idx
                    rebuildSelectors()
                },
            )
        }

        val hero = LiquidGlass.card(context, tintColor = accentAmber)
        hero.addView(LiquidGlass.text(context, "研讨间与信息空间", 15.5f, amberFg, bold = true))
        hero.addView(LiquidGlass.spacer(context, 8))
        rebuildSelectors()
        hero.addView(kindHolder)
        hero.addView(dayHolder)

        val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            LiquidGlass.pillButton(context, "查询房间状态", accentAmber) {
                val (u, p) = credentials()
                val tgc = casTgc()
                if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                    LiquidGlass.openSettingsLogin(context, host)
                    return@pillButton
                }
                val (kindLabel, kindId) = roomKinds[selectedKindIdx]
                val dateYmd = LocalDate.now().plusDays(dayOffset.toLong())
                    .format(DateTimeFormatter.BASIC_ISO_DATE)
                status.text = "查询 $kindLabel..."
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        HzauParsers.parseLibRoomStatus(cas.fetchLibRoomStatus(kindId, dateYmd))
                    },
                    onSuccess = { rooms ->
                        status.text = "$kindLabel 共 ${rooms.size} 间"
                        resultBox.removeAllViews()
                        if (rooms.isEmpty()) {
                            val empty = LiquidGlass.card(context)
                            empty.addView(LiquidGlass.text(context, "暂无空间数据", 13.5f, LiquidGlass.textSecondary(context)))
                            resultBox.addView(empty)
                            return@runAsync
                        }
                        rooms.forEach { room ->
                            val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                            val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                            top.addView(
                                LiquidGlass.text(context, room.title, 14.5f, bold = true),
                                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                            )
                            val badgeLabel = if (room.bookedRanges.isEmpty()) "全天可约" else "已占 ${room.bookedRanges.size} 段"
                            top.addView(
                                LiquidGlass.badge(
                                    context,
                                    badgeLabel,
                                    if (room.bookedRanges.isEmpty()) accentGreen else accentAmber,
                                ),
                            )
                            card.addView(top)
                            val meta = listOf(room.labName, "开放 ${room.openRange}")
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                            card.addView(
                                LiquidGlass.text(context, meta, 12.5f, LiquidGlass.textSecondary(context))
                                    .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                            )
                            if (room.bookedRanges.isNotEmpty()) {
                                card.addView(
                                    LiquidGlass.text(
                                        context,
                                        "已预约：${room.bookedRanges.joinToString("、")}",
                                        12f,
                                        LiquidGlass.textMuted(context),
                                    ).apply { setPadding(0, LiquidGlass.dp(context, 3), 0, 0) },
                                )
                            }
                            resultBox.addView(card)
                        }
                    },
                    onError = { err -> status.text = "查询失败：${err.message}" },
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
        btnRow.addView(
            LiquidGlass.pillButton(context, "我的空间预约", accentBlue, primary = false) {
                val (u, p) = credentials()
                val tgc = casTgc()
                if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                    LiquidGlass.openSettingsLogin(context, host)
                    return@pillButton
                }
                status.text = "查询空间预约..."
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        HzauParsers.parseLibRoomHistory(cas.fetchLibRoomHistory())
                    },
                    onSuccess = { list ->
                        status.text = "空间预约 ${list.size} 条"
                        resultBox.removeAllViews()
                        val card = LiquidGlass.card(context)
                        if (list.isEmpty()) {
                            card.addView(LiquidGlass.text(context, "暂无研讨间预约记录", 13.5f, LiquidGlass.textSecondary(context)))
                        } else {
                            list.forEachIndexed { idx, rec ->
                                if (idx > 0) card.addView(LiquidGlass.divider(context))
                                val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                                r.addView(
                                    LiquidGlass.text(context, rec.title, 14f, bold = true),
                                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                                )
                                if (rec.status.isNotBlank()) r.addView(LiquidGlass.badge(context, rec.status, accentAmber))
                                card.addView(r)
                                if (rec.timeText.isNotBlank()) {
                                    card.addView(LiquidGlass.text(context, rec.timeText, 12.5f, LiquidGlass.textSecondary(context)))
                                }
                            }
                        }
                        resultBox.addView(card)
                    },
                    onError = { err -> status.text = "查询失败：${err.message}" },
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        hero.addView(btnRow)
        hero.addView(LiquidGlass.spacer(context, 8))
        hero.addView(
            LiquidGlass.pillButton(context, "打开研讨间预约页", accentGreen, primary = false) {
                openExternalUrl(context, "http://libroom.hzau.edu.cn/loginall.aspx?page=center")
            },
        )
        hero.addView(status.apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) })

        root.addView(hero)
        root.addView(resultBox)
        return root
    }

    private fun buildWidget(context: Context): View {
        val seats = host?.getString(KEY_LAST_FREE_SEATS, "").orEmpty()
        val kw = host?.getString(KEY_LAST_KW, "").orEmpty()
        val total = host?.getString(KEY_LAST_TOTAL, "").orEmpty()
        val value = when {
            seats.isNotBlank() -> "${seats} 空座"
            kw.isNotBlank() -> kw
            else -> "馆藏与预约"
        }
        val sub = when {
            seats.isNotBlank() -> "座位预约"
            total.isNotBlank() -> "$total 册"
            else -> ""
        }
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "图书馆",
            value = value,
            subtitle = sub,
            accentColor = accentPurple,
            valueColor = LiquidGlass.readableAccent(context, accentPurple),
        )
    }

    companion object {
        private const val KEY_LAST_KW = "last_kw"
        private const val KEY_LAST_TOTAL = "last_total"
        private const val KEY_LAST_FREE_SEATS = "last_free_seats"
        private const val KEY_CACHE_RESULT = "cache_result"
    }
}
