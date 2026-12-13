package com.openschedule.plugin.hzau.library

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.openschedule.plugin.hzau.shared.HzauLionClient
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject

/**
 * 华农「图书馆馆藏检索」原生液态玻璃插件。
 */
class LibraryPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentPurple = Color.parseColor("#7C3AED")
    private val accentGreen = Color.parseColor("#16A34A")

    private val typeLabels = listOf("全部", "书名", "作者")
    private val typeCodes = listOf("wrd", "wti", "wau")

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("search", "馆藏检索", "book") { ctx -> buildScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("library_quick", "图书馆", "book", columns = 1, rows = 1) { ctx ->
            buildWidget(ctx)
        },
    )

    private fun buildScreen(context: Context): View {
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

    private fun buildWidget(context: Context): View {
        val kw = host?.getString(KEY_LAST_KW, "").orEmpty()
        val total = host?.getString(KEY_LAST_TOTAL, "").orEmpty()
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "图书馆",
            value = if (kw.isNotBlank()) kw else "馆藏检索",
            subtitle = if (total.isNotBlank()) "$total 册" else "",
            accentColor = accentPurple,
            valueColor = LiquidGlass.readableAccent(context, accentPurple),
        )
    }

    companion object {
        private const val KEY_LAST_KW = "last_kw"
        private const val KEY_LAST_TOTAL = "last_total"
        private const val KEY_CACHE_RESULT = "cache_result"
    }
}
