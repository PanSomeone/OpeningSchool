package com.openschedule.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.data.CampusLoginResult
import com.openschedule.core.ui.LiquidGlassSurface
import com.openschedule.core.ui.NavIcons
import com.openschedule.feature.plugins.MarketDownload
import com.openschedule.feature.plugins.MarketPlugin
import com.openschedule.feature.plugins.PluginMarketViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TOTAL_STEPS = 3

/**
 * 可随时跳过的三步新手引导：
 * 1. 功能总览文字介绍
 * 2. 华农统一账号登录（可选）
 * 3. 云端校园插件按需安装（可选）
 */
@Composable
fun OnboardingScreen(
    campusAccountStore: CampusAccountStore,
    marketViewModel: PluginMarketViewModel,
    onCampusAccountChanged: () -> Unit,
    onFinish: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val account by campusAccountStore.account.collectAsStateWithLifecycle()
    val marketPlugins by marketViewModel.plugins.collectAsStateWithLifecycle()
    val marketLoading by marketViewModel.loading.collectAsStateWithLifecycle()
    val marketError by marketViewModel.error.collectAsStateWithLifecycle()
    val installedIds by marketViewModel.installed.collectAsStateWithLifecycle()
    val downloads by marketViewModel.downloads.collectAsStateWithLifecycle()

    LaunchedEffect(step) {
        if (step == 2 && marketPlugins.isEmpty() && !marketLoading) {
            marketViewModel.refresh()
        }
    }

    BackHandler {
        if (step > 0) {
            step--
        } else {
            onFinish()
        }
    }

    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.background,
        ),
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 顶部进度指示 + 任意步骤可跳过
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    repeat(TOTAL_STEPS) { idx ->
                        val active = idx == step
                        val passed = idx < step
                        val width by animateDpAsState(
                            targetValue = if (active) 26.dp else 8.dp,
                            animationSpec = tween(220),
                            label = "stepDotW",
                        )
                        Box(
                            modifier = Modifier
                                .height(8.dp)
                                .width(width)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        active -> MaterialTheme.colorScheme.primary
                                        passed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                        else -> MaterialTheme.colorScheme.outlineVariant
                                    },
                                ),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${step + 1} / $TOTAL_STEPS",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                TextButton(onClick = onFinish) {
                    Text("跳过", fontWeight = FontWeight.Medium)
                }
            }

            // 中间步骤内容（平滑左右切换）
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState >= initialState
                    val slideIn = slideInHorizontally(tween(240)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(220))
                    val slideOut = slideOutHorizontally(tween(200)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(180))
                    slideIn togetherWith slideOut
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                label = "onboardingStep",
            ) { currentStep ->
                when (currentStep) {
                    0 -> WelcomeFeaturesStep()
                    1 -> LoginGuideStep(
                        campusAccountStore = campusAccountStore,
                        isLoggedIn = account.isConfigured && account.isAuthorized,
                        loggedInName = account.displayName.ifBlank { account.username },
                        loggedInUsername = account.username,
                        onLoggedIn = onCampusAccountChanged,
                    )
                    else -> PluginsGuideStep(
                        plugins = marketPlugins.filter { it.isModule },
                        loading = marketLoading,
                        error = marketError,
                        installedIds = installedIds,
                        downloads = downloads,
                        onRefresh = { marketViewModel.refresh() },
                        onInstallOne = { id -> marketViewModel.download(listOf(id)) },
                        onInstallAll = { ids -> marketViewModel.download(ids) },
                    )
                }
            }

            // 底部操作栏（全程无强制拦截）
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                tonalElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    when (step) {
                        0 -> {
                            Button(
                                onClick = { step = 1 },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                Text("开始设置", fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(
                                onClick = onFinish,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                            ) {
                                Text("直接进入")
                            }
                        }

                        1 -> {
                            val loggedIn = account.isConfigured && account.isAuthorized
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { step = 0 },
                                    modifier = Modifier.height(50.dp),
                                    shape = RoundedCornerShape(16.dp),
                                ) {
                                    Text("上一步")
                                }
                                Button(
                                    onClick = { step = 2 },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp),
                                    shape = RoundedCornerShape(16.dp),
                                ) {
                                    Text(
                                        text = if (loggedIn) "下一步" else "跳过此步",
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }

                        else -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { step = 1 },
                                    modifier = Modifier.height(50.dp),
                                    shape = RoundedCornerShape(16.dp),
                                ) {
                                    Text("上一步")
                                }
                                Button(
                                    onClick = onFinish,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp),
                                    shape = RoundedCornerShape(16.dp),
                                ) {
                                    Text(
                                        text = "进入主页",
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeFeaturesStep() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(56.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }

        Text(
            text = "开源大学",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "常用校园功能集中在这一处，可按需开启。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(4.dp))

        FeatureIntroCard(
            icon = Icons.Filled.CalendarMonth,
            title = "课表",
            summary = "导入 20 周课表，附带多种桌面小组件。",
        )
        FeatureIntroCard(
            icon = Icons.Filled.Extension,
            title = "校园插件",
            summary = "校巴地图、充电桩、电费、成绩、考试、校历等按需下载。",
        )
        FeatureIntroCard(
            icon = Icons.Filled.DashboardCustomize,
            title = "主页",
            summary = "卡片自由拖拽，支持多种主页样式与壁纸。",
        )
        FeatureIntroCard(
            icon = Icons.Filled.VerifiedUser,
            title = "统一账号",
            summary = "登录一次，课表、成绩、电费等直接同步。",
        )

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun FeatureIntroCard(
    icon: ImageVector,
    title: String,
    summary: String,
) {
    LiquidGlassSurface(
        cornerRadius = 20.dp,
        alpha = 0.96f,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LoginGuideStep(
    campusAccountStore: CampusAccountStore,
    isLoggedIn: Boolean,
    loggedInName: String,
    loggedInUsername: String,
    onLoggedIn: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loginTab by rememberSaveable { mutableIntStateOf(0) } // 0 = 学号密码, 1 = 手机验证码
    var username by rememberSaveable { mutableStateOf(loggedInUsername) }
    var password by remember { mutableStateOf("") }
    var casPhone by rememberSaveable { mutableStateOf("") }
    var casSmsCode by remember { mutableStateOf("") }
    var casSmsCooldown by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var mfaSessionId by remember { mutableStateOf<String?>(null) }
    var mfaPhone by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    var showSwitchForm by remember { mutableStateOf(false) }

    LaunchedEffect(casSmsCooldown) {
        if (casSmsCooldown > 0) {
            delay(1_000)
            casSmsCooldown -= 1
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(56.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }

        Text(
            text = "登录校园账号",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "用于同步课表、成绩、考试、电费和校园跑，可跳过。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (isLoggedIn && !showSwitchForm) {
            LiquidGlassSurface(
                cornerRadius = 20.dp,
                alpha = 0.96f,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "已登录",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (loggedInName != loggedInUsername) {
                                    "$loggedInName（$loggedInUsername）"
                                } else {
                                    loggedInUsername
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    TextButton(
                        onClick = { showSwitchForm = true },
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text("切换账号")
                    }
                }
            }
        } else {
            LiquidGlassSurface(
                cornerRadius = 20.dp,
                alpha = 0.96f,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = loginTab == 0,
                            onClick = { loginTab = 0; errorMsg = null; statusMsg = null },
                            label = { Text("学号密码") },
                        )
                        FilterChip(
                            selected = loginTab == 1,
                            onClick = { loginTab = 1; errorMsg = null; statusMsg = null },
                            label = { Text("手机验证码") },
                        )
                    }

                    if (loginTab == 0) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            errorMsg = null
                        },
                        label = { Text("学号") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            errorMsg = null
                        },
                        label = { Text("密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (mfaSessionId != null) {
                        Text(
                            text = "需要短信验证（手机号：$mfaPhone）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = smsCode,
                                onValueChange = { smsCode = it },
                                label = { Text("短信验证码") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            FilledTonalButton(
                                enabled = !loading,
                                onClick = {
                                    val sid = mfaSessionId ?: return@FilledTonalButton
                                    loading = true
                                    errorMsg = null
                                    scope.launch {
                                        val res = campusAccountStore.sendSmsCode(sid)
                                        loading = false
                                        res.fold(
                                            onSuccess = { statusMsg = "验证码已发送至 $mfaPhone" },
                                            onFailure = { errorMsg = it.message ?: "发送验证码失败" },
                                        )
                                    }
                                },
                            ) {
                                Text("发验证码")
                            }
                        }
                    }

                    errorMsg?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    statusMsg?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Button(
                        enabled = !loading && username.isNotBlank() && password.isNotBlank(),
                        onClick = {
                            loading = true
                            errorMsg = null
                            statusMsg = null
                            scope.launch {
                                val sid = mfaSessionId
                                val res = if (sid != null && smsCode.isNotBlank()) {
                                    campusAccountStore.submitSmsCode(username, password, sid, smsCode)
                                } else {
                                    campusAccountStore.loginAndVerify(username, password)
                                }
                                loading = false
                                when (res) {
                                    is CampusLoginResult.Success -> {
                                        mfaSessionId = null
                                        smsCode = ""
                                        showSwitchForm = false
                                        statusMsg = "登录成功：${res.displayName}"
                                        onLoggedIn()
                                    }
                                    is CampusLoginResult.MfaRequired -> {
                                        mfaSessionId = res.sessionId
                                        mfaPhone = res.phone
                                        statusMsg = "请先获取并填写短信验证码"
                                    }
                                    is CampusLoginResult.Error -> {
                                        errorMsg = res.message
                                    }
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("验证中...")
                        } else {
                            Text(
                                text = if (mfaSessionId != null) "验证并登录" else "登录",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    } else {
                        OutlinedTextField(
                            value = casPhone,
                            onValueChange = {
                                casPhone = it.filter(Char::isDigit).take(11)
                                errorMsg = null
                            },
                            label = { Text("手机号") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = casSmsCode,
                                onValueChange = {
                                    casSmsCode = it.filter(Char::isDigit).take(8)
                                    errorMsg = null
                                },
                                label = { Text("短信验证码") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            FilledTonalButton(
                                enabled = !loading && casPhone.length == 11 && casSmsCooldown == 0,
                                onClick = {
                                    loading = true
                                    errorMsg = null
                                    statusMsg = null
                                    scope.launch {
                                        val res = campusAccountStore.sendCasSmsCode(casPhone)
                                        loading = false
                                        res.fold(
                                            onSuccess = {
                                                casSmsCooldown = 60
                                                statusMsg = it
                                            },
                                            onFailure = { errorMsg = it.message ?: "发送验证码失败" },
                                        )
                                    }
                                },
                            ) {
                                Text(if (casSmsCooldown > 0) "${casSmsCooldown}s" else "获取验证码")
                            }
                        }

                        errorMsg?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        statusMsg?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }

                        Button(
                            enabled = !loading && casPhone.length == 11 && casSmsCode.isNotBlank(),
                            onClick = {
                                loading = true
                                errorMsg = null
                                statusMsg = null
                                scope.launch {
                                    val res = campusAccountStore.loginWithCasSms(casPhone, casSmsCode)
                                    loading = false
                                    when (res) {
                                        is CampusLoginResult.Success -> {
                                            casSmsCode = ""
                                            showSwitchForm = false
                                            statusMsg = "登录成功：${res.displayName}"
                                            onLoggedIn()
                                        }
                                        is CampusLoginResult.MfaRequired -> {
                                            errorMsg = "请重新获取验证码"
                                        }
                                        is CampusLoginResult.Error -> {
                                            errorMsg = res.message
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            if (loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("验证中...")
                            } else {
                                Text("验证码登录", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginsGuideStep(
    plugins: List<MarketPlugin>,
    loading: Boolean,
    error: String?,
    installedIds: Set<String>,
    downloads: Map<String, MarketDownload>,
    onRefresh: () -> Unit,
    onInstallOne: (String) -> Unit,
    onInstallAll: (List<String>) -> Unit,
) {
    val uninstalledIds = plugins.filter { it.id !in installedIds }.map { it.id }
    val installedCount = plugins.count { it.id in installedIds }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(56.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.CloudDownload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }

        Text(
            text = "安装插件",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "按需下载，之后也可在「插件」页增删。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (plugins.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "已安装 $installedCount / ${plugins.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                if (uninstalledIds.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = { onInstallAll(uninstalledIds) },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("全部安装 (${uninstalledIds.size})")
                    }
                }
            }
        }

        when {
            loading && plugins.isEmpty() -> {
                LiquidGlassSurface(
                    cornerRadius = 18.dp,
                    alpha = 0.96f,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("加载插件列表...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            error != null && plugins.isEmpty() -> {
                LiquidGlassSurface(
                    cornerRadius = 18.dp,
                    alpha = 0.96f,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        FilledTonalButton(onClick = onRefresh) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("重试")
                        }
                    }
                }
            }

            else -> {
                plugins.forEach { plugin ->
                    OnboardingPluginCard(
                        plugin = plugin,
                        installed = plugin.id in installedIds,
                        download = downloads[plugin.id] ?: MarketDownload.Idle,
                        onInstall = { onInstallOne(plugin.id) },
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun OnboardingPluginCard(
    plugin: MarketPlugin,
    installed: Boolean,
    download: MarketDownload,
    onInstall: () -> Unit,
) {
    LiquidGlassSurface(
        cornerRadius = 18.dp,
        alpha = 0.96f,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = NavIcons.icon(plugin.iconKey),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = plugin.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (plugin.description.isNotBlank()) {
                    Text(
                        text = plugin.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (download is MarketDownload.Failed) {
                    Text(
                        text = download.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            when {
                installed -> {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "已安装",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                download is MarketDownload.Queued || download is MarketDownload.Downloading -> {
                    val pct = (download as? MarketDownload.Downloading)?.progress
                        ?.let { "${(it * 100).toInt().coerceIn(0, 100)}%" }
                        ?: "等待"
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = pct,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                else -> {
                    FilledTonalButton(
                        onClick = onInstall,
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Text(if (download is MarketDownload.Failed) "重试" else "安装")
                    }
                }
            }
        }
    }
}
