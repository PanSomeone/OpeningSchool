# 开源大学（OpeningSchool）原生插件开发与发布规范

> 本文档面向开发者与 AI 辅助编码工具。任何新插件（包括由轻量级模型生成的小型功能插件）均须严格遵守本规范，确保代码结构、UI 风格、数据安全、稳定性与云端上架流程保持一致。

---

## 1. 硬性红线（必须遵守）

1. **纯 Android 原生 View 开发**：插件只允许依赖 Android Framework（`android.*`、`org.json.*`、`java.*`）及 `compileOnly(project(":core:plugin-sdk"))`。
   - **禁止**引入 Jetpack Compose、Material 组件库、Retrofit/OkHttp 等第三方依赖（保持 `.osplugin` 轻量、免冲突）。
   - **禁止**反射调用宿主内部类或引用 `com.openschedule.app.*` / `core:data` / `core:ui`。
   - **禁止**用 `WebView` 套壳替代原生页面；必须拉取接口数据并做结构化解析与原生展示。
2. **禁止插件内单独做登录框**：校园统一身份认证已收口至宿主「设置」页。插件直接读取宿主注入的 `campus.*` 共享键；缺少登录时仅展示 `LiquidGlass.accountMissingCard(context, accentColor, host)` 引导跳转设置。
3. **严禁解释性小字与原始数据堆砌**：
   - 禁止在卡片、页头或页尾写“本机估算”“点击此处可……”“每 15 秒自动刷新”等解释性微文案。
   - 禁止将接口返回的原始 JSON、HTML 标签或未清洗的表格文本直接输出到界面。
4. **严禁超出存储单值上限（防闪退）**：`PluginDataStore` 单值上限 **16 KB**、单键最长 **64 字符**、单插件总容量 **256 KB**。写入缓存前必须裁剪冗余字段并通过 `LiquidGlass.safePut(...)` 写入；超过几 KB 的大文件请存到 `host.dataDir()`。
5. **严禁内置 `.osplugin` 到 APK**：所有插件均通过云端仓库按需下载，`feature/plugins/src/main/assets/` 目录下**不得**存放任何 `.osplugin` 二进制包。
6. **严禁硬编码任何密钥、令牌或账号**：代码中不得出现个人学号、密码、第三方 API Key 或仓库 PAT/Token；上传脚本仅通过环境变量或本机凭据管理器读取凭据，且不得写入 `.git/config`。

---

## 2. 插件工程结构与接入清单

每新增一个原生插件，按以下固定位置创建或登记文件：

| 序号 | 文件路径 | 说明 |
| --- | --- | --- |
| 1 | `plugin/<dir>/build.gradle.kts` | Gradle 模块构建脚本（共享 `hzau-shared` 与 `plugin-sdk`） |
| 2 | `plugin/<dir>/src/main/AndroidManifest.xml` | 最小清单文件（仅声明 `<manifest />`） |
| 3 | `plugin/<dir>/src/main/java/com/openschedule/plugin/<pkg>/<Name>Plugin.kt` | 插件入口类，实现 `HostPlugin` |
| 4 | `market/samples/<dir>/plugin.json` | 插件清单（会被打进 `.osplugin` 根目录） |
| 5 | `settings.gradle.kts` | 追加 `include(":plugin:<dir>")` |
| 6 | `scripts/package_hzau_plugins.ps1` | 在 `$PluginSpecs` 数组中登记模块与分类 |
| 7 | `core/data/src/test/java/com/openschedule/core/data/HzauPluginsPackageTest.kt` | 在 `expectedPlugins` 中登记插件 ID、版本号与入口类名 |

### 2.1 `build.gradle.kts` 标准模板

```kotlin
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.openschedule.plugin.<pkg>"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.openschedule.plugin.<pkg>"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }

    sourceSets {
        getByName("main") {
            // 复用公共 LiquidGlass 液态玻璃组件与校园网络工具
            kotlin.directories.add("../hzau-shared/src/main/java")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    compileOnly(project(":core:plugin-sdk"))
}
```

### 2.2 `AndroidManifest.xml` 标准模板

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest />
```

### 2.3 `plugin.json` 标准模板与校验规则

```json
{
  "id": "hzau.example",
  "name": "示例功能",
  "description": "一句话说明核心功能，不超过 40 字。",
  "version": "1.0.0",
  "apiVersion": 2,
  "type": "native",
  "entry": "classes.dex",
  "entryClass": "com.openschedule.plugin.example.ExamplePlugin",
  "iconKey": "widgets",
  "author": "OpeningSchool"
}
```

`ModuleManifestValidator` 强制校验以下规则，违反任意一条均无法安装或通过测试：

- `id`：匹配 `^[a-z0-9][a-z0-9._-]{1,63}$`；**禁止**以 `demo.` 开头（市场会自动过滤 `demo.*`）。
- `version`：标准三段 SemVer（`major.minor.patch`，如 `1.0.0`），每次更新必须严格递增，否则客户端自动更新不会触发。
- `apiVersion`：固定为整数 `2`。
- `type`：固定为 `"native"`。
- `entry`：固定为 `"classes.dex"`（不得含 `/` 开头或 `..`）。
- `entryClass`：完整类名，匹配 `^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)+$`，且必须存在无参公开构造函数。
- `iconKey`：必须从宿主图标库中选取以下之一：
  `calendar`、`water`、`settings`、`extension`、`school`、`grid`、`date`、`book`、`star`、`home`、`apps`、`bell`、`widgets`、`timer`、`coffee`、`music`、`science`、`brush`、`code`、`cloud`、`bolt`、`heart`、`flag`、`explore`、`list`、`tune`、`palette`、`sun`。

---

## 3. SDK 契约、共享账号与事件通信

### 3.1 核心接口（`com.openschedule.plugin.sdk`）

```kotlin
interface HostPlugin {
    fun onCreate(host: PluginHost)
    fun onDestroy() {}
    fun screens(): List<NativeScreen> = emptyList()
    fun widgets(): List<NativeWidget> = emptyList()
}
```

- `onCreate`、`onDestroy`、所有 `createView(Context)` 均在**主线程**执行：
  - `onCreate` 只保存 `host` 与注册事件监听，**禁止**执行网络或耗时 I/O。
  - 每次 `createView(ctx)` **必须返回全新的 `View` 实例**，禁止缓存并复用同一个 `View`。
  - 所有网络请求必须放到后台线程（直接使用 `LiquidGlass.runAsync(work = { ... }, onSuccess = { ... }, onError = { ... })`）。
- `NativeScreen(id, title, iconKey, createView)`：
  - 单页插件只需返回 1 个 `NativeScreen`；多页插件返回多个 `NativeScreen` 时，宿主会自动渲染顶部液态玻璃分页栏。
  - 插件页面可由用户固定到宿主底部导航栏（此时宿主隐藏返回箭头，插件内容需自行做好底部留白；`LiquidGlass.pageRoot(context)` 已自动处理）。
- `NativeWidget(id, title, iconKey, columns = 1, rows = 1, createView)`：
  - 主页小组件推荐使用 `LiquidGlass.unifiedWidget(...)` 统一风格，直接展示核心数值（如“空余 12”“3 门待考”），不要塞长文本。

### 3.2 `PluginHost` 服务与存储限制

| 方法 | 用途与注意事项 |
| --- | --- |
| `host.getString(key, fallback)` | 读取插件私有键值，或读取宿主只读共享键（`campus.*`） |
| `host.putString(key, value)` | 写入插件私有键值（**键 ≤ 64 字符，值 ≤ 16 KB，插件总量 ≤ 256 KB**；优先用 `LiquidGlass.safePut`） |
| `host.remove(key)` | 删除插件私有键 |
| `host.dataDir()` | 获取插件专属本地目录，适合存放图片/大 JSON 缓存 |
| `host.log(message)` | 写入应用日志（用户可在「设置 → 导出日志」排查问题；**禁止打印密码/Token**） |
| `host.onEvent(channel) { payloadJson -> }` | 订阅宿主或其他插件事件（主线程回调） |
| `host.emit(channel, payloadJson)` | 向宿主或其他插件发送 JSON 事件 |

### 3.3 宿主共享账号键与标准事件

**只读共享键（通过 `host.getString(key, "")` 读取）**：

- `campus.username`：校园统一认证学号
- `campus.password`：校园统一认证密码（若用户采用手机验证码登录则可能为空）
- `campus.cas_tgc`：CAS 统一认证 TGC 会话票据（**优先支持** `cas_tgc` 免密直通，再回退学号密码）
- `campus.portal_token` / `campus.jwxt_token`：狮山有你 / 教务系统令牌
- `campus.display_name`：学生姓名
- `campus.exams_json`：已同步的个人考试 JSON 数组

**常用事件频道**：

- 订阅 `campus.account.updated`：用户在「设置」切换或重新登录账号时触发，插件应清空本地业务 Token 缓存。
- 订阅 `timetable.updated`：课表变更时触发。
- 发送 `host.open_settings`：跳转至宿主「设置」页登录。
- 发送 `timetable.add_course`：向课表添加单条日程/考试（JSON 字段：`name`, `date`, `startTime`, `endTime`, `location`, `teacher`, `note`）。

---

## 4. UI 与交互规范（Android 原生 + 液态玻璃风）

为了保证所有插件在浅色、深色以及自定义图片壁纸下都具备统一的高对比度与清晰层次，**优先复用 `plugin/hzau-shared/.../LiquidGlassUi.kt` 中的 `LiquidGlass` 工具类**：

| 组件/方法 | 用途 |
| --- | --- |
| `LiquidGlass.pageRoot(context)` | 可滚动页面根容器（含标准内边距与透明底） |
| `LiquidGlass.card(context, tintColor?, padH, padV, bottomMarginDp)` | 高对比度亚克力玻璃卡片（自动适配深浅色与壁纸区分度） |
| `LiquidGlass.unifiedWidget(context, title, value, subtitle, accentColor, valueColor)` | 主页统一风格小组件 |
| `LiquidGlass.text(context, text, sizeSp, color?, bold)` | 标准文本（字号建议：标题 `16–17sp`、正文 `14–15sp`、副信息 `12–13sp`） |
| `LiquidGlass.sectionTitle(context, title)` | 分区标题 |
| `LiquidGlass.badge(context, text, color)` | 状态胶囊标签（如「可约」「空闲 8」） |
| `LiquidGlass.pillButton(context, text, color, primary)` | 胶囊按钮（带弹簧按压反馈） |
| `LiquidGlass.chipRow(context, items, selectedIdx, accentColor, onSelect)` | 横向可滚切换标签行（选项少于 6 个时适用） |
| `LiquidGlass.dropdown(context, items, selectedIdx, onSelect)` | 原生下拉选择框（选项超过 6 个如楼栋/站点时**必须用下拉框**，禁止让用户长距离横滑） |
| `LiquidGlass.metricGrid(context, listOf(Triple(label, value, color)))` | 三列关键指标卡片 |
| `LiquidGlass.progressBar(context, ratio, color)` | 圆角进度条 |
| `LiquidGlass.richHtmlView(context, html, baseUrl)` | 图文混排正文（自动加载图片，禁止只抓纯文字） |
| `LiquidGlass.accountMissingCard(context, accentColor, host)` | 未登录占位卡（一键跳转设置） |
| `LiquidGlass.safePut(host, key, value)` | 安全缓存写入（自动拦截超 16 KB 数据防崩溃） |
| `LiquidGlass.runAsync(work, onSuccess, onError)` | 后台线程执行 + 主线程回调 |

### 交互防坑要点

1. **防止并发请求乱序覆盖**：在 `buildScreen` 内维护递增序号 `var activeSeq = 0`，每次发起请求先 `val mySeq = ++activeSeq`，回调中若 `mySeq != activeSeq` 直接 `return@runAsync`。
2. **防止视图销毁后定时任务泄漏**：如有自动刷新 `Handler`，必须挂 `addOnAttachStateChangeListener` 在 `onViewDetachedFromWindow` 移除全部回调。
3. **无意义的日期/选项直接去掉**：例如仅允许预约今明两天时，只展示「今天 / 明天」，不放不可用的多余选项。
4. **首屏优先展示核心内容**：顶部控制区尽量紧凑，把核心数据/表格/矩阵放在首屏可见区域。

---

## 5. 标准最小插件模板（可直接照抄改造）

```kotlin
package com.openschedule.plugin.example

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost

class ExamplePlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accent = Color.parseColor("#0284C7")

    override fun onCreate(host: PluginHost) {
        this.host = host
        host.onEvent("campus.account.updated") {
            host.putString(KEY_CACHE, "")
        }
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("main", "示例插件", "widgets") { ctx -> buildMainScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("quick", "示例", "widgets", columns = 1, rows = 1) { ctx -> buildWidget(ctx) },
    )

    private fun buildMainScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val accentFg = LiquidGlass.readableAccent(context, accent)

        var items = emptyList<Pair<String, String>>()
        var status = ""
        var isLoading = false
        var activeSeq = 0

        lateinit var render: () -> Unit

        fun load() {
            val mySeq = ++activeSeq
            isLoading = true
            status = "加载中..."
            render()
            LiquidGlass.runAsync(
                work = {
                    // TODO: 在此执行网络请求并解析为结构化数据
                    listOf("示例项 A" to "正常", "示例项 B" to "12")
                },
                onSuccess = { list ->
                    if (mySeq != activeSeq) return@runAsync
                    isLoading = false
                    items = list
                    status = ""
                    LiquidGlass.safePut(host, KEY_CACHE, "${list.size} 项")
                    render()
                },
                onError = { err ->
                    if (mySeq != activeSeq) return@runAsync
                    isLoading = false
                    status = err.message ?: "加载失败"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val headerCard = LiquidGlass.card(context, tintColor = accent, padV = 12, bottomMarginDp = 10)
            val top = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(
                LiquidGlass.text(context, "示例插件", 16.5f, accentFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            top.addView(
                LiquidGlass.badge(context, if (isLoading) "加载中" else "刷新", accent).apply {
                    setOnClickListener { if (!isLoading) load() }
                },
            )
            headerCard.addView(top)
            if (status.isNotBlank()) {
                headerCard.addView(
                    LiquidGlass.text(context, status, 13f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) },
                )
            }
            holder.addView(headerCard)

            if (items.isNotEmpty()) {
                val listCard = LiquidGlass.card(context, padV = 10)
                items.forEachIndexed { idx, (k, v) ->
                    if (idx > 0) listCard.addView(LiquidGlass.divider(context))
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, LiquidGlass.dp(context, 6), 0, LiquidGlass.dp(context, 6))
                    }
                    row.addView(
                        LiquidGlass.text(context, k, 14.5f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    row.addView(LiquidGlass.badge(context, v, accent))
                    listCard.addView(row)
                }
                holder.addView(listCard)
            }
        }

        render()
        load()
        root.addView(holder)
        return root
    }

    private fun buildWidget(context: Context): View {
        val summary = host?.getString(KEY_CACHE, "").orEmpty().ifBlank { "--" }
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "示例",
            value = summary,
            subtitle = "实时状态",
            accentColor = accent,
            valueColor = LiquidGlass.readableAccent(context, accent),
        )
    }

    companion object {
        private const val KEY_CACHE = "cache_summary"
    }
}
```

---

## 6. 本地编译、打包与自动化校验

在项目根目录（Windows PowerShell）执行以下三步：

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"

# 1. 编译目标插件 Debug APK（生成 mergeProjectDexDebug/classes.dex）
.\gradlew.bat :plugin:<dir>:assembleDebug --offline

# 2. 打包全部 .osplugin 并自动刷新 market/catalog.json 与 assets/market_catalog.json
powershell -ExecutionPolicy Bypass -File scripts\package_hzau_plugins.ps1

# 3. 运行强校验单测（校验 plugin.json 合法性、DEX 入口类、SHA-256、大小、无 demo/无内置包）
.\gradlew.bat :core:data:testDebugUnitTest --tests "com.openschedule.core.data.HzauPluginsPackageTest" --rerun-tasks --offline
```

> 打包脚本会自动把 `.osplugin` 输出到 `plugins/<id>-<version>.osplugin`（同时清理同名旧版本包），并写入精确的 `sha256`、`sizeBytes`、Gitee `url` 与 GitHub `fallbackUrl`。

---

## 7. 云端仓库与插件上传发布规范（不含任何密钥）

应用内置插件市场与自动更新机制采用**双云端仓库托管**，**只更新插件时无需重新发布 App APK**。

### 7.1 仓库地址与职责

| 角色 | 仓库地址 | 分支 | 需同步的文件 |
| --- | --- | --- | --- |
| **主下载源（国内优先）** | `https://gitee.com/PanSomeone/OpeningSchool` | `main` | `plugins/<id>-<version>.osplugin`、`market/catalog.json` |
| **源码主仓 & 备用下载源** | `https://github.com/PanSomeone/OpeningSchool` | `main` | 全部插件源码、`market/samples/`、`plugins/<id>-<version>.osplugin`、`market/catalog.json`、`feature/plugins/src/main/assets/market_catalog.json`、测试文件 |

### 7.2 `market/catalog.json` 条目结构

由 `scripts/package_hzau_plugins.ps1` 自动生成，每条插件格式如下：

```json
{
  "id": "hzau.example",
  "name": "示例功能",
  "description": "一句话说明核心功能。",
  "category": "校园服务",
  "version": "1.0.0",
  "url": "https://gitee.com/PanSomeone/OpeningSchool/raw/main/plugins/hzau.example-1.0.0.osplugin",
  "fallbackUrl": "https://raw.githubusercontent.com/PanSomeone/OpeningSchool/main/plugins/hzau.example-1.0.0.osplugin",
  "sha256": "<64位小写SHA-256>",
  "sizeBytes": 12345,
  "iconKey": "widgets",
  "type": "module"
}
```

- **客户端自动更新逻辑**：只要云端 `catalog.json` 中某已安装插件的 `version` 按 SemVer 大于本地版本，客户端在启动（默认开启「自动更新插件」）或打开「插件市场」时即自动从 Gitee 下载并做 SHA-256 校验安装；Gitee 不可达时自动回退至 GitHub `fallbackUrl`。
- **更新插件必须清理旧包**：上传 `<id>-<new>.osplugin` 时，应从仓库 `plugins/` 目录删除 `<id>-<old>.osplugin`，避免仓库膨胀。

### 7.3 安全上传步骤（凭据严禁落盘）

1. **推送到 GitHub（源码 + 备用插件源）**：
   - 使用本机 Git Credential Manager（如 GitHub Desktop 登录态）直接推送，不要在远程 URL 拼接 Token：
     ```powershell
     git add plugin/<dir> market/samples/<dir> plugins/ market/catalog.json feature/plugins/src/main/assets/market_catalog.json settings.gradle.kts scripts/package_hzau_plugins.ps1 core/data/src/test/java/com/openschedule/core/data/HzauPluginsPackageTest.kt
     git commit -m "feat(plugins): add/update <id> v<version>"
     git push origin main
     ```
2. **同步到 Gitee（主插件源）**：
   - 认证凭据**只能**通过临时环境变量传入（例如 `$env:GITEE_TOKEN`），严禁写入脚本文件、文档或 `.git/config`：
     - **方式 A（Git 推送）**：在临时目录浅克隆 Gitee `main`，更新 `plugins/` 与 `market/catalog.json` 后提交推送，结束后删除临时目录。
     - **方式 B（Gitee OpenAPI v5）**：当 Gitee Git 通道超时时，可调用 `https://gitee.com/api/v5/repos/PanSomeone/OpeningSchool/contents/{path}`（`DELETE` 删除旧包、`POST`/`PUT` 上传 Base64 内容），从 `$env:GITEE_TOKEN` 读取 `access_token`。
3. **上线后必做三项验证**：
   - 请求 `https://gitee.com/PanSomeone/OpeningSchool/raw/main/market/catalog.json`，确认新版本号与 `sha256` 生效。
   - `HEAD` 请求新包的 Gitee `url` 与 GitHub `fallbackUrl`，确认均返回 `HTTP 200` 且字节数与 `sizeBytes` 一致。
   - 检查 `.git/config` 确认未残留任何明文 Token，且未误提交本地文件（如 `keystore.properties`、`gradle/gradle-daemon-jvm.properties`）。

---

## 8. 交付前自检清单（AI 必须逐项核对）

- [ ] 无任何 Compose / 第三方库 / WebView 壳依赖，仅使用 Android 原生 View + `core:plugin-sdk` + `hzau-shared`
- [ ] 使用 `LiquidGlass` 组件构建卡片、按钮与主页小组件，深浅色和壁纸下对比度清晰
- [ ] 界面无任何解释性小字、无原始 JSON/HTML 文本、无独立登录框
- [ ] 所有持久化写入均经过裁剪并使用 `LiquidGlass.safePut`，单值远小于 16 KB
- [ ] 网络请求全部在 `LiquidGlass.runAsync` 执行，并带有 `activeSeq` 防乱序保护
- [ ] `plugin.json`、`build.gradle.kts`、`settings.gradle.kts`、`package_hzau_plugins.ps1`、`HzauPluginsPackageTest.kt` 五处版本与类名完全一致
- [ ] `HzauPluginsPackageTest` 离线测试通过，`feature/plugins/src/main/assets/` 下无 `.osplugin`
- [ ] 代码、清单、提交记录中不含任何 Token、API Key、账号密码

---

## 9. 可直接发给其他 AI 的提示词模板

```text
请严格按照项目内 docs/AI_PLUGIN_SPEC.md 的规范，为 OpeningSchool 开发一个名为「<插件名称>」（id: hzau.<英文标识>）的原生插件。

功能需求：
1. <核心功能与数据来源>
2. <需要的页面与主页小组件内容>

硬性要求：
- 只用 Android 原生 View + core:plugin-sdk + plugin/hzau-shared 里的 LiquidGlass 组件，不要用 Compose 或 WebView。
- 不要写任何解释性小字，不要在插件里做登录框（需要校园账号时直接读 host.getString("campus.*") 并用 LiquidGlass.accountMissingCard 跳转设置）。
- 写入缓存必须裁剪并用 LiquidGlass.safePut，单值不超过 16 KB。
- 完成后按规范登记到 settings.gradle.kts、scripts/package_hzau_plugins.ps1 和 HzauPluginsPackageTest.kt，执行编译打包并跑通 HzauPluginsPackageTest。
- 不要在任何文件里写入密钥、令牌或测试账号，上传仓库按规范文档第 7 节执行。
```
