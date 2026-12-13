package com.openschedule.plugin.hzau.shared

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.openschedule.plugin.sdk.PluginHost

/**
 * Apple Liquid Glass (液态玻璃) Android 原生视图工具集。
 *
 * 高对比度双层磨砂玻璃基底 + 左上高光折射渐变 + 暗色自动提亮强调色，
 * 兼容深浅色主题与各类自定义壁纸。
 */
object LiquidGlass {

    val mainHandler = Handler(Looper.getMainLooper())

    fun isDark(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun dpF(context: Context, value: Float): Float =
        value * context.resources.displayMetrics.density

    fun textPrimary(context: Context): Int =
        if (isDark(context)) Color.parseColor("#F5F7FA") else Color.parseColor("#1D1D1F")

    fun textSecondary(context: Context): Int =
        if (isDark(context)) Color.parseColor("#CBD5E1") else Color.parseColor("#475569")

    fun textMuted(context: Context): Int =
        if (isDark(context)) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")

    fun dividerColor(context: Context): Int =
        if (isDark(context)) Color.parseColor("#2AFFFFFF") else Color.parseColor("#180F172A")

    /** 暗色模式下自动将强调色提亮为高可读亮色，避免在深色磨砂底上发暗。 */
    fun readableAccent(context: Context, accentColor: Int): Int {
        if (!isDark(context)) return accentColor
        val hsv = FloatArray(3)
        Color.colorToHSV(accentColor, hsv)
        hsv[1] = (hsv[1] * 0.72f).coerceAtLeast(0.45f)
        hsv[2] = hsv[2].coerceAtLeast(0.95f)
        return Color.HSVToColor(hsv)
    }

    /** 为原生 Android 视图添加 Material 水波纹反馈。 */
    fun rippleWrap(
        context: Context,
        contentDrawable: Drawable,
        rippleColor: Int? = null,
    ): Drawable {
        val color = rippleColor ?: if (isDark(context)) {
            Color.parseColor("#33FFFFFF")
        } else {
            Color.parseColor("#240F172A")
        }
        return RippleDrawable(ColorStateList.valueOf(color), contentDrawable, contentDrawable)
    }

    /**
     * 高辨识度亚克力（Acrylic）背景：
     * 1. 高不透明度磨砂亚克力基底，在绿色/深色/花色壁纸上文字与矩阵清晰锐利；
     * 2. 克制的色调叠加（避免把壁纸绿或暗色渗进文字区）；
     * 3. 1dp 亚克力高光描边 + 柔和顶部光泽。
     */
    fun glassBackground(
        context: Context,
        radiusDp: Float = 16f,
        tintColor: Int? = null,
    ): Drawable {
        val dark = isDark(context)
        val radius = dpF(context, radiusDp)
        val strokePx = dp(context, 1).coerceAtLeast(1)

        val baseTop = if (dark) Color.parseColor("#F0171B24") else Color.parseColor("#F5FFFFFF")
        val baseBottom = if (dark) Color.parseColor("#EB131720") else Color.parseColor("#EFF3F7FC")
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(baseTop, baseBottom)).apply {
            cornerRadius = radius
            val defaultStroke = if (dark) Color.parseColor("#42FFFFFF") else Color.parseColor("#38475569")
            setStroke(strokePx, defaultStroke)
        }

        val layers = mutableListOf<Drawable>(base)
        if (tintColor != null) {
            val r = Color.red(tintColor)
            val g = Color.green(tintColor)
            val b = Color.blue(tintColor)
            val tintLayer = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.argb(if (dark) 28 else 18, r, g, b),
                    Color.argb(if (dark) 10 else 6, r, g, b),
                ),
            ).apply {
                cornerRadius = radius
                setStroke(strokePx, Color.argb(if (dark) 115 else 75, r, g, b))
            }
            layers += tintLayer
        }

        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                if (dark) Color.parseColor("#12FFFFFF") else Color.parseColor("#2AFFFFFF"),
                Color.TRANSPARENT,
            ),
        ).apply {
            cornerRadius = radius
        }
        layers += sheen
        return LayerDrawable(layers.toTypedArray())
    }

    /** 统一交给宿主 LiquidGlassSurface 绘制外框，内部保持透明以免双重边框割裂感。 */
    fun widgetBackground(context: Context, tintColor: Int? = null): Drawable =
        GradientDrawable().apply { setColor(Color.TRANSPARENT) }

    /** 安卓 Material 3 按钮/筛选标签背景。 */
    fun pillBackground(
        context: Context,
        selected: Boolean,
        accentColor: Int,
        radiusDp: Float = 10f,
    ): Drawable {
        val dark = isDark(context)
        val radius = dpF(context, radiusDp)
        val strokePx = dp(context, 1).coerceAtLeast(1)
        val r = Color.red(accentColor)
        val g = Color.green(accentColor)
        val b = Color.blue(accentColor)
        return if (selected) {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.argb(245, r, g, b),
                    Color.argb(228, (r * 0.88f).toInt(), (g * 0.88f).toInt(), (b * 0.94f).toInt()),
                ),
            ).apply {
                cornerRadius = radius
                setStroke(strokePx, Color.argb(95, 255, 255, 255))
            }
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    if (dark) Color.parseColor("#E0232834") else Color.parseColor("#F0F4F7FC"),
                    if (dark) Color.parseColor("#DA1B1F2A") else Color.parseColor("#E8EAEFF6"),
                ),
            ).apply {
                cornerRadius = radius
                setStroke(
                    strokePx,
                    if (dark) Color.parseColor("#38FFFFFF") else Color.parseColor("#3864748B"),
                )
            }
        }
    }

    fun attachSpringPress(view: View) {
        view.isClickable = true
        view.isFocusable = true
    }

    fun pageRoot(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(context, 2), 0, dp(context, 16))
    }

    fun card(
        context: Context,
        tintColor: Int? = null,
        radiusDp: Float = 16f,
        padH: Int = 16,
        padV: Int = 14,
        bottomMarginDp: Int = 12,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = glassBackground(context, radiusDp, tintColor)
        elevation = dpF(context, if (tintColor != null) 4f else 3f)
        setPadding(dp(context, padH), dp(context, padV), dp(context, padH), dp(context, padV))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomMargin = dp(context, bottomMarginDp)
        }
    }

    fun widgetCard(
        context: Context,
        accentColor: Int,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
    }

    /**
     * 与首页原生内置组件（今日课程/热水/GPA）完全统一的外观结构：
     * 顶部：彩色圆点 + 标题；中间弹性留白；底部：大号关键数值 + 副行状态。
     */
    fun unifiedWidget(
        context: Context,
        title: String,
        value: String,
        subtitle: String = "",
        accentColor: Int,
        valueColor: Int? = null,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))

        val fg = readableAccent(context, accentColor)
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dotSize = dp(context, 8)
        topRow.addView(
            View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dotSize, dotSize)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(fg)
                }
            },
        )
        topRow.addView(
            text(context, title, 13.5f, textPrimary(context), bold = true, maxLines = 1).apply {
                setPadding(dp(context, 6), 0, 0, 0)
            },
        )
        addView(topRow)

        addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1f) })

        addView(
            text(
                context,
                value,
                21f,
                valueColor ?: textPrimary(context),
                bold = true,
                maxLines = 1,
            ),
        )
        if (subtitle.isNotBlank()) {
            addView(
                text(context, subtitle, 12f, textSecondary(context), maxLines = 1).apply {
                    setPadding(0, dp(context, 2), 0, 0)
                },
            )
        }
    }

    fun text(
        context: Context,
        value: String,
        sizeSp: Float,
        color: Int? = null,
        bold: Boolean = false,
        maxLines: Int = Int.MAX_VALUE,
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(color ?: textPrimary(context))
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        if (maxLines != Int.MAX_VALUE) {
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
        }
        setLineSpacing(dpF(context, 2.5f), 1f)
    }

    fun sectionTitle(context: Context, title: String): TextView =
        text(context, title, 12.5f, textPrimary(context), bold = true).apply {
            val dark = isDark(context)
            background = GradientDrawable().apply {
                cornerRadius = dpF(context, 8f)
                setColor(if (dark) Color.parseColor("#DB171B24") else Color.parseColor("#EBFFFFFF"))
                setStroke(
                    dp(context, 1).coerceAtLeast(1),
                    if (dark) Color.parseColor("#32FFFFFF") else Color.parseColor("#30475569"),
                )
            }
            setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(context, 6)
                bottomMargin = dp(context, 8)
            }
        }

    fun badge(
        context: Context,
        label: String,
        accentColor: Int,
    ): TextView {
        val fg = readableAccent(context, accentColor)
        val dark = isDark(context)
        val r = Color.red(fg)
        val g = Color.green(fg)
        val b = Color.blue(fg)
        return TextView(context).apply {
            text = label
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(fg)
            background = GradientDrawable().apply {
                cornerRadius = dpF(context, 8f)
                setColor(Color.argb(if (dark) 56 else 30, r, g, b))
                setStroke(dp(context, 1).coerceAtLeast(1), Color.argb(if (dark) 125 else 75, r, g, b))
            }
            setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4))
        }
    }

    fun pillButton(
        context: Context,
        label: String,
        accentColor: Int,
        primary: Boolean = true,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        text = label
        textSize = 13.5f
        gravity = Gravity.CENTER
        minHeight = dp(context, 42)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(if (primary) Color.WHITE else textPrimary(context))
        val baseBg = pillBackground(context, selected = primary, accentColor = accentColor, radiusDp = 12f)
        background = rippleWrap(context, baseBg, if (primary) Color.parseColor("#44FFFFFF") else null)
        setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10))
        attachSpringPress(this)
        setOnClickListener { onClick() }
    }

    fun chipRow(
        context: Context,
        items: List<String>,
        selectedIndex: Int,
        accentColor: Int,
        onSelect: (Int) -> Unit,
    ): HorizontalScrollView {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(context, 2), 0, dp(context, 6))
        }
        items.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            val chip = TextView(context).apply {
                text = label
                textSize = 12.5f
                typeface = Typeface.create(
                    Typeface.DEFAULT,
                    if (selected) Typeface.BOLD else Typeface.NORMAL,
                )
                setTextColor(if (selected) Color.WHITE else textPrimary(context))
                val baseBg = pillBackground(context, selected = selected, accentColor = accentColor, radiusDp = 10f)
                background = rippleWrap(context, baseBg, if (selected) Color.parseColor("#44FFFFFF") else null)
                setPadding(dp(context, 13), dp(context, 7), dp(context, 13), dp(context, 7))
                attachSpringPress(this)
                setOnClickListener { onSelect(idx) }
            }
            row.addView(
                chip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginEnd = dp(context, 8)
                },
            )
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    /** 原生液态玻璃下拉框（适配楼栋/楼层/房间等大量选项选择）。 */
    fun dropdown(
        context: Context,
        items: List<String>,
        selectedIndex: Int,
        onSelected: (Int) -> Unit,
    ): View {
        val box = FrameLayout(context).apply {
            background = glassBackground(context, radiusDp = 14f)
            setPadding(dp(context, 6), dp(context, 2), dp(context, 6), dp(context, 2))
        }
        val safeItems = items.ifEmpty { listOf("暂无可选项") }
        val spinner = Spinner(context, Spinner.MODE_DROPDOWN)
        val dark = isDark(context)
        val adapter = object : ArrayAdapter<String>(
            context,
            android.R.layout.simple_spinner_item,
            safeItems,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = super.getView(position, convertView, parent) as TextView
                tv.setTextColor(textPrimary(context))
                tv.textSize = 14f
                tv.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8))
                return tv
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = super.getDropDownView(position, convertView, parent) as TextView
                tv.setTextColor(if (dark) Color.parseColor("#F5F7FA") else Color.parseColor("#1D1D1F"))
                tv.setBackgroundColor(if (dark) Color.parseColor("#1E2430") else Color.WHITE)
                tv.textSize = 14f
                tv.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                return tv
            }
        }
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        val clamped = selectedIndex.coerceIn(0, safeItems.lastIndex)
        spinner.setSelection(clamped, false)
        var initialized = false
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (!initialized) {
                    initialized = true
                    return
                }
                if (items.isNotEmpty() && pos in items.indices) {
                    onSelected(pos)
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        box.addView(
            spinner,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        return box
    }

    fun input(
        context: Context,
        hint: String,
        initial: String = "",
        password: Boolean = false,
    ): EditText = EditText(context).apply {
        this.hint = hint
        setText(initial)
        textSize = 14f
        setTextColor(textPrimary(context))
        setHintTextColor(textMuted(context))
        background = glassBackground(context, radiusDp = 14f)
        setPadding(dp(context, 13), dp(context, 10), dp(context, 13), dp(context, 10))
        if (password) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            isSingleLine = true
        }
    }

    fun metricGrid(
        context: Context,
        metrics: List<Triple<String, String, Int>>,
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        metrics.forEachIndexed { idx, (label, value, rawColor) ->
            val color = readableAccent(context, rawColor)
            val dark = isDark(context)
            val tile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = dpF(context, 12f)
                    setColor(if (dark) Color.parseColor("#FF222836") else Color.parseColor("#FFEBF0F7"))
                    setStroke(
                        dp(context, 1).coerceAtLeast(1),
                        Color.argb(if (dark) 115 else 80, Color.red(rawColor), Color.green(rawColor), Color.blue(rawColor)),
                    )
                }
                setPadding(dp(context, 11), dp(context, 10), dp(context, 11), dp(context, 10))
            }
            tile.addView(text(context, label, 11.5f, textSecondary(context), maxLines = 1))
            tile.addView(
                text(context, value, 18f, color, bold = true, maxLines = 1).apply {
                    setPadding(0, dp(context, 3), 0, 0)
                },
            )
            row.addView(
                tile,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(context, 8)
                },
            )
        }
        return row
    }

    fun progressBar(
        context: Context,
        progress: Float,
        accentColor: Int,
    ): View {
        val clamped = progress.coerceIn(0f, 1f)
        val heightPx = dp(context, 10)
        val track = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                heightPx,
            )
            background = GradientDrawable().apply {
                cornerRadius = heightPx / 2f
                setColor(if (isDark(context)) Color.parseColor("#32FFFFFF") else Color.parseColor("#1E0F172A"))
            }
        }
        val fg = readableAccent(context, accentColor)
        val fill = View(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(accentColor, fg),
            ).apply {
                cornerRadius = heightPx / 2f
            }
        }
        track.addView(fill, FrameLayout.LayoutParams(0, heightPx))
        track.post {
            val w = (track.width * clamped).toInt().coerceAtLeast(if (clamped > 0f) heightPx else 0)
            fill.layoutParams = FrameLayout.LayoutParams(w, heightPx)
        }
        return track
    }

    fun divider(context: Context): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(context, 1).coerceAtLeast(1),
        ).apply {
            topMargin = dp(context, 8)
            bottomMargin = dp(context, 8)
        }
        setBackgroundColor(dividerColor(context))
    }

    fun spacer(context: Context, dpHeight: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(context, dpHeight),
        )
    }

    /** 跳转至宿主「设置」统一登录（不在插件内放登录框）。 */
    fun openSettingsLogin(context: Context, host: PluginHost?) {
        host?.emit("host.open_settings", "{}")
        Toast.makeText(context, "请在设置登录华农统一账号", Toast.LENGTH_SHORT).show()
    }

    /** 未登录统一账号提示卡（带一键跳转设置按钮，无多余文字）。 */
    fun accountMissingCard(
        context: Context,
        accentColor: Int,
        host: PluginHost? = null,
    ): LinearLayout {
        val c = card(context, tintColor = accentColor)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            text(context, "需登录校园账号", 14.5f, readableAccent(context, accentColor), bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (host != null) {
            row.addView(
                pillButton(context, "前往设置登录", accentColor) {
                    openSettingsLogin(context, host)
                },
            )
        }
        c.addView(row)
        return c
    }

    /** 富文本 HTML + 图片展示器（用于生活指南等含图内容）。 */
    fun richHtmlView(
        context: Context,
        rawHtml: String,
        baseUrl: String = "https://lion.hzau.edu.cn/",
        heightDp: Int = 440,
    ): WebView {
        val dark = isDark(context)
        val bgHex = if (dark) "#171B24" else "#F8FAFD"
        val fgHex = if (dark) "#F1F5F9" else "#1D1D1F"
        val linkHex = if (dark) "#60A5FA" else "#1F5EFF"
        val htmlDoc = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <style>
                * { box-sizing: border-box; }
                body { background: $bgHex; color: $fgHex; font-size: 14.5px; line-height: 1.65; margin: 0; padding: 6px 4px; word-break: break-word; }
                img { max-width: 100% !important; height: auto !important; border-radius: 10px; display: block; margin: 10px 0; }
                a { color: $linkHex; }
                table { width: 100% !important; border-collapse: collapse; margin: 8px 0; font-size: 13px; }
                th, td { border: 1px solid rgba(148,163,184,0.35); padding: 6px; text-align: left; }
              </style>
            </head>
            <body>$rawHtml</body>
            </html>
        """.trimIndent()
        return WebView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, heightDp),
            )
            setBackgroundColor(Color.parseColor(bgHex))
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.blockNetworkImage = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            loadDataWithBaseURL(baseUrl, htmlDoc, "text/html", "UTF-8", null)
        }
    }

    /** 安全持久化（避免超过宿主 PluginDataStore 16 KB 单值限制引发异常）。 */
    fun safePut(host: PluginHost?, key: String, value: String) {
        if (host == null || value.length > 15_000) return
        runCatching { host.putString(key, value) }
    }

    /** 应用内嵌入式官方 WebView，自动注入 CAS Cookie 并拦截支付宝/微信/企微调起链接。 */
    @SuppressLint("SetJavaScriptEnabled")
    fun embeddedWebView(
        context: Context,
        url: String,
        cookiesByDomain: Map<String, List<String>> = emptyMap(),
        heightDp: Int = 460,
    ): WebView {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cookiesByDomain.forEach { (domain, cookieList) ->
            cookieList.forEach { cookie ->
                cm.setCookie(domain, cookie)
            }
        }
        cm.flush()

        return WebView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, heightDp),
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setGeolocationEnabled(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {
                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?,
                ) {
                    callback?.invoke(origin, true, false)
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val target = request?.url?.toString().orEmpty()
                    if (target.isNotBlank() && !target.startsWith("http://") && !target.startsWith("https://")) {
                        openUrl(context, target)
                        return true
                    }
                    return false
                }
            }
            loadUrl(url)
        }
    }

    fun copyText(context: Context, label: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "已复制 $label", Toast.LENGTH_SHORT).show()
    }

    fun openUrl(context: Context, url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            copyText(context, "链接", url)
        }
    }

    fun <T> runAsync(
        work: () -> T,
        onSuccess: (T) -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        Thread {
            try {
                val res = work()
                mainHandler.post { onSuccess(res) }
            } catch (t: Throwable) {
                mainHandler.post { onError(t) }
            }
        }.start()
    }
}
