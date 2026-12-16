package com.openschedule.plugin.hzau.venues

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.openschedule.plugin.hzau.shared.HzauApiException
import com.openschedule.plugin.hzau.shared.HzauParsers
import com.openschedule.plugin.hzau.shared.HzauPublicClient
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 华农「智慧场馆预约」原生插件（zhcg.hzau.edu.cn v2.0.0）。
 * 复刻官网二维「时段 × 场地」矩阵选场界面（并支持切换列表视图），
 * 完整解析各场馆实时空位、学生单价与锁场状态，支持连选最多 2 场一键提交预约。
 */
class VenuesPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentCyan = Color.parseColor("#0284C7")
    private val accentGreen = Color.parseColor("#16A34A")
    private val accentAmber = Color.parseColor("#D97706")
    private val accentRed = Color.parseColor("#DC2626")

    override fun onCreate(host: PluginHost) {
        this.host = host
        host.onEvent("campus.account.updated") {
            host.putString(KEY_VENUE_TOKEN, "")
            host.putString(KEY_VENUE_USER_ID, "")
        }
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("venues", "场地预约", "star") { ctx -> buildVenuesScreen(ctx) },
        NativeScreen("my_reserves", "我的预约", "history") { ctx -> buildReservesScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("venues_quick", "智慧场馆", "star", columns = 1, rows = 1) { ctx ->
            buildWidget(ctx)
        },
    )

    private fun credentials(): Triple<String, String, String> = Triple(
        host?.getString("campus.username", "").orEmpty(),
        host?.getString("campus.password", "").orEmpty(),
        host?.getString("campus.cas_tgc", "").orEmpty(),
    )

    private fun hasCampusAuth(): Boolean {
        val (u, p, tgc) = credentials()
        return tgc.isNotBlank() || (u.isNotBlank() && p.isNotBlank())
    }

    private fun ensureVenueToken(forceRelogin: Boolean = false): String {
        val (u, p, tgc) = credentials()
        if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
            error("请先在「设置」登录华农统一账号")
        }
        val cached = if (!forceRelogin) host?.getString(KEY_VENUE_TOKEN, "").orEmpty() else ""
        if (cached.isNotBlank()) return cached
        val data = HzauPublicClient.loginVenueWithCas(u, p, tgc)
        val token = data.optString("token").trim()
        if (token.isBlank()) error("未能获取智慧场馆令牌")
        host?.putString(KEY_VENUE_TOKEN, token)
        val uid = data.optString("userId").trim()
        if (uid.isNotBlank()) host?.putString(KEY_VENUE_USER_ID, uid)
        return token
    }

    private fun resolveVenueUserId(token: String): String {
        val username = host?.getString("campus.username", "").orEmpty().trim()
        val cached = host?.getString(KEY_VENUE_USER_ID, "").orEmpty().trim()
        if (cached.isNotBlank() && cached != username && cached.length < 10) {
            return cached
        }
        val fetched = HzauPublicClient.getVenueLoginUser(token).optString("id").trim()
        if (fetched.isBlank()) error("未能获取场馆用户编号，请重新登录后重试")
        host?.putString(KEY_VENUE_USER_ID, fetched)
        return fetched
    }

    private fun isAuthError(err: Throwable): Boolean {
        val code = (err as? HzauApiException)?.code
        if (code != null && code in AUTH_ERROR_CODES) return true
        val msg = err.message.orEmpty()
        return msg.contains("过期") || msg.contains("失效") || msg.contains("重新登录") ||
            msg.contains("未登录") || msg.contains("401") || msg.contains("token", ignoreCase = true)
    }

    private fun <T> withVenueToken(block: (String) -> T): T {
        val first = ensureVenueToken(forceRelogin = false)
        return try {
            block(first)
        } catch (err: Exception) {
            if (!isAuthError(err)) throw err
            val fresh = ensureVenueToken(forceRelogin = true)
            block(fresh)
        }
    }

    // ---------------------------------------------------------------- 页面 1：官网同款二维矩阵选场 + 列表视图

    private fun buildVenuesScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val cyanFg = LiquidGlass.readableAccent(context, accentCyan)
        val greenFg = LiquidGlass.readableAccent(context, accentGreen)

        val today = LocalDate.now()
        val dates = (0L..1L).map { offset ->
            val d = today.plusDays(offset)
            val md = d.format(DateTimeFormatter.ofPattern("M/d"))
            val label = if (offset == 0L) "今天 $md" else "明天 $md"
            d.format(DateTimeFormatter.ISO_LOCAL_DATE) to label
        }

        var scenes = emptyList<HzauParsers.VenueScene>()
        val devKindCache = mutableMapOf<String, String>()
        var selectedSceneIdx = 0
        var selectedDateIdx = 0
        var viewMode = 0 // 0 = 矩阵选场（官网同款）, 1 = 列表视图
        var onlyFree = false
        var courts = emptyList<HzauParsers.VenueCourt>()
        // 已选中的 (courtUuid + "|" + sessionUuid) -> Pair(court, session)
        val selectedMap = linkedMapOf<String, Pair<HzauParsers.VenueCourt, HzauParsers.VenueSession>>()
        var statusMsg = ""
        var isLoading = false
        var activeSeq = 0

        lateinit var render: () -> Unit

        fun loadCourts(sceneIdx: Int, dateIdx: Int) {
            if (scenes.isEmpty()) return
            val scene = scenes[sceneIdx.coerceIn(0, scenes.lastIndex)]
            val reserveDate = dates[dateIdx.coerceIn(0, dates.lastIndex)].first
            val mySeq = ++activeSeq
            isLoading = true
            selectedMap.clear()
            statusMsg = "正在查询场次..."
            render()
            LiquidGlass.runAsync(
                work = {
                    withVenueToken { tok ->
                        val dk = devKindCache[scene.uuid]
                            ?: HzauPublicClient.getVenueDevKindUuid(tok, scene.uuid).also {
                                if (it.isNotBlank()) devKindCache[scene.uuid] = it
                            }
                        HzauPublicClient.getVenueSessionCourts(tok, scene, reserveDate, dk)
                    }
                },
                onSuccess = { list ->
                    if (mySeq != activeSeq) return@runAsync
                    isLoading = false
                    courts = list
                    val freeSlots = list.sumOf { it.freeCount }
                    host?.putString(KEY_LAST_SUMMARY, "${scene.name} · $freeSlots 空闲")
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    if (mySeq != activeSeq) return@runAsync
                    isLoading = false
                    statusMsg = err.message ?: "查询失败"
                    render()
                },
            )
        }

        fun bootstrapScenes() {
            if (!hasCampusAuth()) {
                statusMsg = "请先在「设置」登录华农统一账号"
                render()
                return
            }
            val mySeq = ++activeSeq
            isLoading = true
            selectedMap.clear()
            statusMsg = "正在连接智慧场馆..."
            render()
            LiquidGlass.runAsync(
                work = {
                    val sceneList = withVenueToken { tok -> HzauPublicClient.getVenueMenuScenes(tok) }
                    val firstCourts = if (sceneList.isNotEmpty()) {
                        val s0 = sceneList[0]
                        withVenueToken { tok ->
                            val dk = HzauPublicClient.getVenueDevKindUuid(tok, s0.uuid)
                            if (dk.isNotBlank()) devKindCache[s0.uuid] = dk
                            HzauPublicClient.getVenueSessionCourts(tok, s0, dates[selectedDateIdx].first, dk)
                        }
                    } else {
                        emptyList()
                    }
                    sceneList to firstCourts
                },
                onSuccess = { (list, firstCourts) ->
                    if (mySeq != activeSeq) return@runAsync
                    isLoading = false
                    scenes = list
                    selectedSceneIdx = 0
                    courts = firstCourts
                    host?.putString(KEY_LAST_SCENE_COUNT, list.size.toString())
                    if (list.isNotEmpty()) {
                        val freeSlots = firstCourts.sumOf { it.freeCount }
                        host?.putString(KEY_LAST_SUMMARY, "${list[0].name} · $freeSlots 空闲")
                    }
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    if (mySeq != activeSeq) return@runAsync
                    isLoading = false
                    statusMsg = err.message ?: "连接失败"
                    render()
                },
            )
        }

        fun toggleSlotSelection(
            scene: HzauParsers.VenueScene,
            court: HzauParsers.VenueCourt,
            slot: HzauParsers.VenueSession,
        ) {
            if (!slot.isFree) {
                val reason = slot.statusReason.ifBlank {
                    when (slot.status) {
                        HzauParsers.VenueSlotStatus.BOOKED -> "已被预约"
                        HzauParsers.VenueSlotStatus.LOCKED -> "已锁场"
                        else -> "暂未开放"
                    }
                }
                Toast.makeText(
                    context,
                    "${court.siteName} ${slot.beginTime}-${slot.endTime}：$reason",
                    Toast.LENGTH_SHORT,
                ).show()
                return
            }
            val key = "${court.uuid}|${slot.uuid}"
            if (selectedMap.containsKey(key)) {
                selectedMap.remove(key)
            } else {
                val maxSelect = scene.singleReserveNum.takeIf { it > 0 } ?: 2
                if (selectedMap.size >= maxSelect) {
                    Toast.makeText(context, "单次最多选择 $maxSelect 个场次", Toast.LENGTH_SHORT).show()
                    return
                }
                selectedMap[key] = court to slot
            }
            render()
        }

        fun submitSelected(scene: HzauParsers.VenueScene) {
            val picks = selectedMap.values.toList()
            if (picks.isEmpty()) return
            val totalFen = picks.sumOf { it.second.priceFen }
            val lines = picks.joinToString("\n") { (c, s) ->
                "· ${c.siteName}  ${s.beginTime}-${s.endTime}  ${s.priceLabel()}"
            }
            val detail = buildString {
                append("${scene.name} · ${picks.first().second.dateIso()}\n")
                append("$lines\n")
                append("合计：${formatFen(totalFen)}")
            }
            AlertDialog.Builder(context)
                .setTitle("确认预约（${picks.size} 场）")
                .setMessage(detail)
                .setPositiveButton("确认预约") { _, _ ->
                    statusMsg = "正在提交预约..."
                    render()
                    LiquidGlass.runAsync(
                        work = {
                            withVenueToken { tok ->
                                val uid = resolveVenueUserId(tok)
                                HzauPublicClient.addVenueMultiReserve(
                                    token = tok,
                                    userId = uid,
                                    selections = picks,
                                    singleReserveNum = scene.singleReserveNum,
                                    sysNo = scene.sysNo,
                                )
                            }
                        },
                        onSuccess = {
                            selectedMap.clear()
                            statusMsg = ""
                            if (totalFen > 0) {
                                AlertDialog.Builder(context)
                                    .setTitle("预约已锁定")
                                    .setMessage("合计 ${formatFen(totalFen)}，请在 5 分钟内前往个人中心支付。")
                                    .setPositiveButton("去支付") { _, _ ->
                                        LiquidGlass.openUrl(context, "https://zhcg.hzau.edu.cn/#/personal")
                                    }
                                    .setNegativeButton("稍后", null)
                                    .show()
                            } else {
                                Toast.makeText(context, "预约成功", Toast.LENGTH_SHORT).show()
                            }
                            loadCourts(selectedSceneIdx, selectedDateIdx)
                        },
                        onError = { err ->
                            statusMsg = ""
                            render()
                            AlertDialog.Builder(context)
                                .setTitle("预约失败")
                                .setMessage(err.message ?: "未能完成提交")
                                .setPositiveButton("官方网页") { _, _ ->
                                    LiquidGlass.openUrl(context, "https://zhcg.hzau.edu.cn/#/home")
                                }
                                .setNegativeButton("关闭", null)
                                .show()
                        },
                    )
                }
                .setNegativeButton("取消", null)
                .show()
        }

        render = {
            holder.removeAllViews()
            if (!hasCampusAuth()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentCyan, host))
            }

            val currentScene = scenes.getOrNull(selectedSceneIdx)
            val hero = LiquidGlass.card(context, tintColor = accentCyan, padV = 12, bottomMarginDp = 10)
            val head = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            titleCol.addView(
                LiquidGlass.text(
                    context,
                    currentScene?.name ?: "智慧场馆",
                    17f,
                    cyanFg,
                    bold = true,
                ),
            )
            if (courts.isNotEmpty()) {
                val freeCourts = courts.count { it.freeCount > 0 }
                val freeSlots = courts.sumOf { it.freeCount }
                titleCol.addView(
                    LiquidGlass.text(
                        context,
                        "$freeCourts/${courts.size} 场地可约 · $freeSlots 场空闲",
                        12.5f,
                        LiquidGlass.textSecondary(context),
                    ),
                )
            }
            head.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (currentScene != null && currentScene.introText.isNotBlank()) {
                head.addView(
                    LiquidGlass.badge(context, "须知", accentCyan).apply {
                        setOnClickListener {
                            AlertDialog.Builder(context)
                                .setTitle("${currentScene.name} 须知")
                                .setMessage(currentScene.introText)
                                .setPositiveButton("确定", null)
                                .show()
                        }
                    },
                )
                head.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 6), 1) })
            }
            head.addView(
                LiquidGlass.badge(context, if (isLoading) "加载中" else "刷新", accentGreen).apply {
                    setOnClickListener {
                        if (!isLoading) {
                            if (scenes.isEmpty()) bootstrapScenes() else loadCourts(selectedSceneIdx, selectedDateIdx)
                        }
                    }
                },
            )
            hero.addView(head)

            if (scenes.isNotEmpty()) {
                hero.addView(LiquidGlass.spacer(context, 10))
                hero.addView(
                    LiquidGlass.chipRow(context, scenes.map { it.name }, selectedSceneIdx, accentCyan) { idx ->
                        if (selectedSceneIdx != idx) {
                            selectedSceneIdx = idx
                            loadCourts(idx, selectedDateIdx)
                        }
                    },
                )
            }
            hero.addView(LiquidGlass.spacer(context, 8))
            val dateAndMode = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            dateAndMode.addView(
                LiquidGlass.chipRow(context, dates.map { it.second }, selectedDateIdx, accentGreen) { idx ->
                    if (selectedDateIdx != idx) {
                        selectedDateIdx = idx
                        loadCourts(selectedSceneIdx, idx)
                    }
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (courts.isNotEmpty()) {
                dateAndMode.addView(
                    LiquidGlass.badge(
                        context,
                        if (viewMode == 0) "切列表" else "切矩阵",
                        accentCyan,
                    ).apply {
                        setOnClickListener {
                            viewMode = if (viewMode == 0) 1 else 0
                            render()
                        }
                    },
                )
                if (viewMode == 1) {
                    dateAndMode.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 6), 1) })
                    dateAndMode.addView(
                        LiquidGlass.badge(
                            context,
                            if (onlyFree) "✓仅可约" else "仅可约",
                            if (onlyFree) accentGreen else accentAmber,
                        ).apply {
                            setOnClickListener {
                                onlyFree = !onlyFree
                                render()
                            }
                        },
                    )
                }
            }
            hero.addView(dateAndMode)

            if (statusMsg.isNotBlank()) {
                hero.addView(
                    LiquidGlass.text(context, statusMsg, 13f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) },
                )
            }
            holder.addView(hero)

            // 已选场次汇总与一键预约栏（与官网一致，最多连选 2 场）
            if (selectedMap.isNotEmpty() && currentScene != null) {
                val maxSelect = currentScene.singleReserveNum.takeIf { it > 0 } ?: 2
                val totalFen = selectedMap.values.sumOf { it.second.priceFen }
                val bar = LiquidGlass.card(context, tintColor = accentGreen, padV = 12, bottomMarginDp = 10)
                val topBar = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                topBar.addView(
                    LiquidGlass.text(context, "已选 ${selectedMap.size}/$maxSelect 场", 14.5f, greenFg, bold = true),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                topBar.addView(LiquidGlass.badge(context, "合计 ${formatFen(totalFen)}", accentGreen))
                bar.addView(topBar)
                val summaryLines = selectedMap.values.joinToString("、") { (c, s) ->
                    "${shortCourtName(c.siteName, currentScene.name)} ${s.beginTime}-${s.endTime}"
                }
                bar.addView(
                    LiquidGlass.text(context, summaryLines, 12.5f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, LiquidGlass.dp(context, 8)) },
                )
                val barBtns = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                barBtns.addView(
                    LiquidGlass.pillButton(context, "立即预约 (${formatFen(totalFen)})", accentGreen) {
                        submitSelected(currentScene)
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                barBtns.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
                barBtns.addView(
                    LiquidGlass.pillButton(context, "清空", accentRed, primary = false) {
                        selectedMap.clear()
                        render()
                    },
                )
                bar.addView(barBtns)
                holder.addView(bar)
            }

            if (courts.isNotEmpty() && currentScene != null) {
                if (viewMode == 0) {
                    holder.addView(
                        buildMatrixCard(
                            context = context,
                            scene = currentScene,
                            courts = courts,
                            selectedKeys = selectedMap.keys,
                            greenFg = greenFg,
                            onSlotClick = { court, slot -> toggleSlotSelection(currentScene, court, slot) },
                        ),
                    )
                } else {
                    val listItems = if (onlyFree) courts.filter { it.freeCount > 0 } else courts
                    if (listItems.isEmpty()) {
                        val emptyCard = LiquidGlass.card(context)
                        emptyCard.addView(
                            LiquidGlass.text(context, "当天暂无可约场次", 13.5f, LiquidGlass.textSecondary(context)),
                        )
                        holder.addView(emptyCard)
                    } else {
                        listItems.forEach { court ->
                            val visibleSlots = if (onlyFree) court.freeSessions else court.sessions
                            val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                            val topRow = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                            }
                            val leftCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                            leftCol.addView(LiquidGlass.text(context, court.siteName, 15f, bold = true))
                            if (court.location.isNotBlank()) {
                                leftCol.addView(
                                    LiquidGlass.text(context, court.location, 12f, LiquidGlass.textSecondary(context)),
                                )
                            }
                            topRow.addView(leftCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                            val (bTxt, bClr) = when {
                                court.openState != 1 -> "未开放" to accentRed
                                court.freeCount > 0 -> "可约 ${court.freeCount} 场" to accentGreen
                                else -> "已约满" to accentAmber
                            }
                            topRow.addView(LiquidGlass.badge(context, bTxt, bClr))
                            card.addView(topRow)

                            if (visibleSlots.isNotEmpty()) {
                                card.addView(LiquidGlass.spacer(context, 8))
                                val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
                                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                                visibleSlots.forEach { slot ->
                                    val isSel = selectedMap.containsKey("${court.uuid}|${slot.uuid}")
                                    row.addView(
                                        buildMatrixCell(
                                            context = context,
                                            slot = slot,
                                            selected = isSel,
                                            widthDp = if (currentScene.isPerPerson) 108 else 68,
                                            heightDp = 46,
                                            showTime = true,
                                            greenFg = greenFg,
                                        ) { toggleSlotSelection(currentScene, court, slot) },
                                    )
                                }
                                scroll.addView(row)
                                card.addView(scroll)
                            }
                            holder.addView(card)
                        }
                    }
                }
            }
        }

        render()
        bootstrapScenes()
        root.addView(holder)
        return root
    }

    /**
     * 官网同款二维「时段 × 场地」矩阵网格：
     * 左侧固定时间轴（08:00-09:00 ... 21:00-22:00），右侧横向滑动查看每块场地的实时空位与价格。
     */
    private fun buildMatrixCard(
        context: Context,
        scene: HzauParsers.VenueScene,
        courts: List<HzauParsers.VenueCourt>,
        selectedKeys: Set<String>,
        greenFg: Int,
        onSlotClick: (HzauParsers.VenueCourt, HzauParsers.VenueSession) -> Unit,
    ): View {
        val card = LiquidGlass.card(context, padH = 10, padV = 12, bottomMarginDp = 10)
        // 图例栏
        val legend = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        legend.addView(
            LiquidGlass.text(context, "${scene.name} · 选场矩阵", 13.5f, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        legend.addView(legendDot(context, accentGreen, "可约"))
        legend.addView(legendDot(context, accentCyan, "已选"))
        legend.addView(legendDot(context, accentAmber, "锁场"))
        legend.addView(legendDot(context, Color.parseColor("#64748B"), "已约"))
        card.addView(legend)
        card.addView(LiquidGlass.spacer(context, 8))

        // 收集去重排序后的全部时段行 (beginTime to endTime)
        val timeRows = courts.flatMap { it.sessions }
            .map { it.beginTime to it.endTime }
            .filter { it.first.isNotBlank() }
            .distinct()
            .sortedBy { it.first }

        if (timeRows.isEmpty()) {
            card.addView(LiquidGlass.text(context, "当天暂无开放场次", 13.5f, LiquidGlass.textSecondary(context)))
            return card
        }

        val headerHeightDp = 34
        val rowHeightDp = 46
        val gapDp = 5
        val timeColWidthDp = 60
        val cellWidthDp = if (scene.isPerPerson) 114 else 68

        // 外层：固定时间列 + 横向可滚场地列
        val matrixRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

        // 1. 左侧固定时间轴列
        val leftCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LiquidGlass.dp(context, timeColWidthDp),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        leftCol.addView(
            TextView(context).apply {
                text = "时段"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(LiquidGlass.textSecondary(context))
                setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    LiquidGlass.dp(context, headerHeightDp),
                ).apply { bottomMargin = LiquidGlass.dp(context, gapDp) }
            },
        )
        timeRows.forEach { (start, end) ->
            val timeCell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    LiquidGlass.dp(context, rowHeightDp),
                ).apply { bottomMargin = LiquidGlass.dp(context, gapDp) }
            }
            timeCell.addView(
                TextView(context).apply {
                    text = start
                    textSize = 12.5f
                    gravity = Gravity.CENTER
                    setTextColor(LiquidGlass.textPrimary(context))
                    setTypeface(typeface, Typeface.BOLD)
                },
            )
            timeCell.addView(
                TextView(context).apply {
                    text = end
                    textSize = 10.5f
                    gravity = Gravity.CENTER
                    setTextColor(LiquidGlass.textSecondary(context))
                },
            )
            leftCol.addView(timeCell)
        }
        matrixRow.addView(leftCol)

        // 2. 右侧横向滚动矩阵（场地列 × 时段行）
        val hScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val gridCols = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        courts.forEach { court ->
            val slotByStart = court.sessions.associateBy { it.beginTime }
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LiquidGlass.dp(context, cellWidthDp),
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = LiquidGlass.dp(context, gapDp) }
            }
            // 场地表头
            col.addView(
                TextView(context).apply {
                    text = shortCourtName(court.siteName, scene.name)
                    textSize = 13f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(LiquidGlass.textPrimary(context))
                    setTypeface(typeface, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        LiquidGlass.dp(context, headerHeightDp),
                    ).apply { bottomMargin = LiquidGlass.dp(context, gapDp) }
                },
            )
            // 每个时段单元格
            timeRows.forEach { (start, _) ->
                val slot = slotByStart[start]
                val isSel = slot != null && selectedKeys.contains("${court.uuid}|${slot.uuid}")
                col.addView(
                    buildMatrixCell(
                        context = context,
                        slot = slot,
                        selected = isSel,
                        widthDp = ViewGroup.LayoutParams.MATCH_PARENT,
                        heightDp = rowHeightDp,
                        showTime = false,
                        greenFg = greenFg,
                        bottomMarginDp = gapDp,
                    ) {
                        if (slot != null) onSlotClick(court, slot)
                    },
                )
            }
            gridCols.addView(col)
        }
        hScroll.addView(gridCols)
        matrixRow.addView(hScroll)
        card.addView(matrixRow)
        return card
    }

    private fun buildMatrixCell(
        context: Context,
        slot: HzauParsers.VenueSession?,
        selected: Boolean,
        widthDp: Int,
        heightDp: Int,
        showTime: Boolean,
        greenFg: Int,
        bottomMarginDp: Int = 0,
        onClick: () -> Unit,
    ): View {
        val isDark = LiquidGlass.isDark(context)
        val isFree = slot?.isFree == true
        val bgColor = when {
            slot == null -> if (isDark) Color.argb(20, 255, 255, 255) else Color.argb(12, 15, 23, 42)
            selected -> accentCyan
            isFree -> if (isDark) Color.argb(66, 22, 163, 74) else Color.argb(34, 22, 163, 74)
            slot.status == HzauParsers.VenueSlotStatus.LOCKED ->
                if (isDark) Color.argb(52, 217, 119, 6) else Color.argb(26, 217, 119, 6)
            else -> if (isDark) Color.argb(34, 255, 255, 255) else Color.argb(18, 15, 23, 42)
        }
        val strokeColor = when {
            slot == null -> Color.TRANSPARENT
            selected -> accentCyan
            isFree -> Color.argb(if (isDark) 160 else 130, 22, 163, 74)
            slot.status == HzauParsers.VenueSlotStatus.LOCKED -> Color.argb(95, 217, 119, 6)
            else -> Color.argb(if (isDark) 42 else 30, 148, 163, 184)
        }
        val lpWidth = if (widthDp == ViewGroup.LayoutParams.MATCH_PARENT) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            LiquidGlass.dp(context, widthDp)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = LiquidGlass.dp(context, 8).toFloat()
                setColor(bgColor)
                if (strokeColor != Color.TRANSPARENT) {
                    setStroke(LiquidGlass.dp(context, 1), strokeColor)
                }
            }
            layoutParams = LinearLayout.LayoutParams(lpWidth, LiquidGlass.dp(context, heightDp)).apply {
                if (bottomMarginDp > 0) bottomMargin = LiquidGlass.dp(context, bottomMarginDp)
                if (widthDp != ViewGroup.LayoutParams.MATCH_PARENT) marginEnd = LiquidGlass.dp(context, 6)
            }
            if (slot != null) setOnClickListener { onClick() }
        }
        if (slot == null) {
            box.addView(
                TextView(context).apply {
                    text = "—"
                    textSize = 11f
                    setTextColor(LiquidGlass.textSecondary(context))
                },
            )
            return box
        }

        if (showTime) {
            val tLabel = if (slot.sceneUseType == "SPORT_PERSON") "${slot.beginTime}-${slot.endTime}" else slot.beginTime
            box.addView(
                TextView(context).apply {
                    text = tLabel
                    textSize = 11.5f
                    setTextColor(if (selected) Color.WHITE else if (isFree) greenFg else LiquidGlass.textSecondary(context))
                    setTypeface(typeface, Typeface.BOLD)
                },
            )
        }

        val mainLabel = when {
            selected -> "✓ ${slot.priceLabel()}"
            isFree && slot.sceneUseType == "SPORT_PERSON" -> "${slot.priceLabel()} 余${slot.remainingQuota}"
            isFree -> slot.priceLabel()
            slot.memo.isNotBlank() -> slot.memo.take(3)
            slot.status == HzauParsers.VenueSlotStatus.BOOKED -> "已约"
            slot.status == HzauParsers.VenueSlotStatus.LOCKED -> "锁场"
            else -> "未开"
        }
        val textColor = when {
            selected -> Color.WHITE
            isFree -> greenFg
            slot.status == HzauParsers.VenueSlotStatus.LOCKED -> LiquidGlass.readableAccent(context, accentAmber)
            else -> LiquidGlass.textSecondary(context)
        }
        box.addView(
            TextView(context).apply {
                text = mainLabel
                textSize = if (showTime) 11.5f else if (isFree || selected) 13f else 11.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(textColor)
                if (selected || isFree) setTypeface(typeface, Typeface.BOLD)
            },
        )
        return box
    }

    private fun legendDot(context: Context, color: Int, label: String): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = LiquidGlass.dp(context, 8) }
        }
        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
            layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 7), LiquidGlass.dp(context, 7)).apply {
                marginEnd = LiquidGlass.dp(context, 3)
            }
        }
        row.addView(dot)
        row.addView(
            TextView(context).apply {
                text = label
                textSize = 10.5f
                setTextColor(LiquidGlass.textSecondary(context))
            },
        )
        return row
    }

    private fun shortCourtName(siteName: String, sceneName: String): String {
        val prefix = sceneName.removeSuffix("馆").removeSuffix("场")
        val trimmed = if (prefix.isNotBlank() && siteName.startsWith(prefix)) {
            siteName.removePrefix(prefix).removePrefix("-")
        } else {
            siteName
        }.trim()
        return when {
            trimmed.all { it.isDigit() } && trimmed.isNotBlank() -> "${trimmed}号"
            trimmed.isNotBlank() -> trimmed
            else -> siteName
        }
    }

    // ---------------------------------------------------------------- 页面 2：我的预约与取消

    private fun buildReservesScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val cyanFg = LiquidGlass.readableAccent(context, accentCyan)
        var records = emptyList<HzauParsers.VenueReserveRecord>()
        var history = emptyList<HzauParsers.VenueReserveRecord>()
        var statusMsg = ""

        lateinit var render: () -> Unit

        fun load() {
            if (!hasCampusAuth()) {
                statusMsg = "请先在「设置」登录华农统一账号"
                render()
                return
            }
            statusMsg = "正在加载预约记录..."
            render()
            LiquidGlass.runAsync(
                work = {
                    withVenueToken { tok ->
                        val activeRaw = HzauPublicClient.getVenueRecords(tok)
                        val histRaw = HzauPublicClient.getVenueHistory(tok)
                        HzauParsers.parseVenueRecords(activeRaw, isHistory = false) to
                            HzauParsers.parseVenueRecords(histRaw, isHistory = true)
                    }
                },
                onSuccess = { (r, h) ->
                    records = r
                    history = h
                    host?.putString(KEY_ACTIVE_RESERVES, r.size.toString())
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    statusMsg = "加载失败：${err.message}"
                    render()
                },
            )
        }

        fun cancelItem(rec: HzauParsers.VenueReserveRecord) {
            AlertDialog.Builder(context)
                .setTitle("取消预约")
                .setMessage("确认取消「${rec.title}」（${rec.timeRange}）？")
                .setPositiveButton("确认取消") { _, _ ->
                    LiquidGlass.runAsync(
                        work = {
                            withVenueToken { tok -> HzauPublicClient.cancelVenueReserve(tok, rec.uuid) }
                        },
                        onSuccess = {
                            Toast.makeText(context, "已取消预约", Toast.LENGTH_SHORT).show()
                            load()
                        },
                        onError = { err ->
                            Toast.makeText(context, "取消失败：${err.message}", Toast.LENGTH_LONG).show()
                        },
                    )
                }
                .setNegativeButton("返回", null)
                .show()
        }

        render = {
            holder.removeAllViews()
            if (!hasCampusAuth()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentCyan, host))
            }
            val hero = LiquidGlass.card(context, tintColor = accentCyan)
            val head = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(
                LiquidGlass.text(context, "我的场馆预约", 15.5f, cyanFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            head.addView(LiquidGlass.badge(context, "当前 ${records.size}", accentCyan))
            hero.addView(head)
            if (statusMsg.isNotBlank()) {
                hero.addView(LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context)))
            }
            hero.addView(LiquidGlass.spacer(context, 8))
            val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(
                LiquidGlass.pillButton(context, "刷新记录", accentCyan) { load() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
            btnRow.addView(
                LiquidGlass.pillButton(context, "支付/核销码", accentCyan, primary = false) {
                    LiquidGlass.openUrl(context, "https://zhcg.hzau.edu.cn/#/personal")
                },
            )
            hero.addView(btnRow)
            holder.addView(hero)

            if (records.isNotEmpty()) {
                holder.addView(LiquidGlass.sectionTitle(context, "进行中 (${records.size})"))
                records.forEach { rec ->
                    val card = LiquidGlass.card(context, bottomMarginDp = 8)
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    row.addView(
                        LiquidGlass.text(context, rec.title, 15f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    row.addView(
                        LiquidGlass.badge(
                            context,
                            rec.statusLabel,
                            if (rec.needsPayment) accentAmber else accentGreen,
                        ),
                    )
                    card.addView(row)
                    val meta = listOf(rec.timeRange, rec.priceLabel).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        card.addView(
                            LiquidGlass.text(context, meta, 12.5f, LiquidGlass.textSecondary(context))
                                .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                        )
                    }
                    if (rec.needsPayment || rec.canCancel) {
                        card.addView(LiquidGlass.spacer(context, 8))
                        val acts = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                        if (rec.needsPayment) {
                            acts.addView(
                                LiquidGlass.pillButton(context, "去支付", accentAmber) {
                                    LiquidGlass.openUrl(context, "https://zhcg.hzau.edu.cn/#/personal")
                                },
                                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                            )
                            if (rec.canCancel) {
                                acts.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
                            }
                        }
                        if (rec.canCancel) {
                            acts.addView(
                                LiquidGlass.pillButton(context, "取消预约", accentRed, primary = false) {
                                    cancelItem(rec)
                                },
                                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                            )
                        }
                        card.addView(acts)
                    }
                    holder.addView(card)
                }
            }

            if (history.isNotEmpty()) {
                holder.addView(LiquidGlass.sectionTitle(context, "历史记录 (${history.size})"))
                history.take(10).forEach { rec ->
                    val card = LiquidGlass.card(context, padV = 10, bottomMarginDp = 8)
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    row.addView(
                        LiquidGlass.text(context, rec.title, 14f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    row.addView(LiquidGlass.badge(context, rec.statusLabel, accentCyan))
                    card.addView(row)
                    val meta = listOf(rec.timeRange, rec.priceLabel).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        card.addView(LiquidGlass.text(context, meta, 12f, LiquidGlass.textSecondary(context)))
                    }
                    holder.addView(card)
                }
            } else if (statusMsg.isBlank() && records.isEmpty()) {
                val empty = LiquidGlass.card(context)
                empty.addView(LiquidGlass.text(context, "暂无场馆预约记录", 13.5f, LiquidGlass.textSecondary(context)))
                holder.addView(empty)
            }
        }

        render()
        load()
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 主页直观组件

    private fun buildWidget(context: Context): View {
        val reserves = host?.getString(KEY_ACTIVE_RESERVES, "").orEmpty().toIntOrNull()
        val lastSummary = host?.getString(KEY_LAST_SUMMARY, "").orEmpty()
        val scenes = host?.getString(KEY_LAST_SCENE_COUNT, "").orEmpty().toIntOrNull()
        val value = when {
            reserves != null && reserves > 0 -> "$reserves 待赴约"
            lastSummary.isNotBlank() -> lastSummary
            scenes != null && scenes > 0 -> "$scenes 个场馆"
            else -> "东体育馆"
        }
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "智慧场馆",
            value = value,
            subtitle = "羽 / 乒 / 网 / 泳",
            accentColor = accentCyan,
            valueColor = LiquidGlass.readableAccent(context, accentCyan),
        )
    }

    private fun formatFen(fen: Int): String = when {
        fen <= 0 -> "免费"
        fen % 100 == 0 -> "¥${fen / 100}"
        else -> "¥%.2f".format(fen / 100.0).trimEnd('0').trimEnd('.')
    }

    companion object {
        private val AUTH_ERROR_CODES = setOf(
            300, 301, 401, 1030002,
            1130001, 1130002, 1130008, 1130009, 11300011, 11300012, 11300013,
        )
        private const val KEY_VENUE_TOKEN = "venue_token"
        private const val KEY_VENUE_USER_ID = "venue_user_id"
        private const val KEY_LAST_SCENE_COUNT = "venue_scene_count"
        private const val KEY_LAST_SUMMARY = "venue_last_summary"
        private const val KEY_ACTIVE_RESERVES = "venue_active_reserves"
    }
}
