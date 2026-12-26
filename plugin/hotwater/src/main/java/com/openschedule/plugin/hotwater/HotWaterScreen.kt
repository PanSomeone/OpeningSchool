package com.openschedule.plugin.hotwater

import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.ScreenHeader
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun HotWaterScreen(modifier: Modifier = Modifier) {
    val viewModel = rememberHotWaterViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()

    Box(modifier = modifier.fillMaxSize()) {
        HotWaterAtmosphereBackdrop(
            running = state.signedIn && state.isRunning,
            modifier = Modifier.fillMaxSize(),
        )
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenHeader(title = "热水") {
                if (state.signedIn) {
                    IconButton(onClick = viewModel::refreshDevices) {
                        Icon(Icons.Filled.Refresh, contentDescription = "刷新设备")
                    }
                    IconButton(onClick = viewModel::signOut) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "退出登录")
                    }
                }
            }

            if (state.signedIn) {
                WaterPanel(state = state, viewModel = viewModel)
            } else {
                LoginPanel(state = state, viewModel = viewModel)
            }
        }
    }
}

@Composable
internal fun rememberHotWaterViewModel(): HotWaterViewModel {
    val context = LocalContext.current.applicationContext
    val factory = remember(context) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val session = HotWaterSession(context)
                return HotWaterViewModel(
                    repository = HotWaterRepository(HotWaterGateway(session), session),
                    session = session,
                ) as T
            }
        }
    }
    return viewModel(factory = factory)
}

@Composable
private fun LoginPanel(state: HotWaterUiState, viewModel: HotWaterViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = LocalFloatingNavSpace.current + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "登录惠生活账号",
            style = MaterialTheme.typography.titleMedium,
        )

        OutlinedTextField(
            value = state.phoneInput,
            onValueChange = viewModel::onPhoneChange,
            label = { Text("手机号") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.captchaText,
                onValueChange = viewModel::onCaptchaTextChange,
                label = { Text("验证码") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            CaptchaImage(
                captcha = state.captcha,
                loading = state.isLoadingCaptcha,
                onRefresh = { viewModel.refreshCaptcha() },
            )
        }

        Button(
            onClick = viewModel::sendSmsCode,
            enabled = if (state.isSmsSent) state.canResendSms else state.canSendSms,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(if (state.isSmsSent) "重新发送" else "发送验证码", fontWeight = FontWeight.Medium)
        }
        if (state.resendSeconds > 0) {
            Text(
                text = "${state.resendSeconds} 秒后可重新发送",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.isSmsSent) {
            OutlinedTextField(
                value = state.smsCodeInput,
                onValueChange = viewModel::onSmsCodeChange,
                label = { Text("短信验证码") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = viewModel::submitSmsCode,
                enabled = state.canSubmitSms,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                if (state.isAuthBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text("登录", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        state.authError?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        TextButton(onClick = viewModel::toggleTokenLogin) {
            Text(if (state.showTokenLogin) "用短信验证码登录" else "用 token 登录")
        }

        if (state.showTokenLogin) {
            OutlinedTextField(
                value = state.tokenInput,
                onValueChange = viewModel::onTokenChange,
                label = { Text("Authorization token") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = viewModel::submitToken,
                enabled = state.canSubmitToken,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isAuthBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text("登录")
                }
            }
        }
    }
}

@Composable
private fun CaptchaImage(
    captcha: CaptchaChallenge?,
    loading: Boolean,
    onRefresh: () -> Unit,
) {
    val image: ImageBitmap? = remember(captcha) {
        captcha?.jpegBytes?.let { bytes ->
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .size(width = 112.dp, height = 56.dp)
            .clickable(onClick = onRefresh),
    ) {
        Box(contentAlignment = Alignment.Center) {
            when {
                loading -> CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )

                image != null -> Image(
                    bitmap = image,
                    contentDescription = "验证码，点击刷新",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )

                else -> Text(
                    text = "刷新",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaterPanel(state: HotWaterUiState, viewModel: HotWaterViewModel) {
    var showBind by remember { mutableStateOf(false) }
    var bindCode by remember { mutableStateOf("") }

    var startBlocked by remember { mutableStateOf(false) }
    LaunchedEffect(state.startBlockedUntilMillis) {
        val remaining = state.startBlockedUntilMillis - System.currentTimeMillis()
        startBlocked = remaining > 0
        if (remaining > 0) {
            delay(remaining)
            startBlocked = false
        }
    }
    var actionCoolingDown by remember { mutableStateOf(false) }
    LaunchedEffect(state.actionCooldownUntilMillis) {
        val remaining = state.actionCooldownUntilMillis - System.currentTimeMillis()
        actionCoolingDown = remaining > 0
        if (remaining > 0) {
            delay(remaining)
            actionCoolingDown = false
        }
    }
    val gateShut = actionCoolingDown || (startBlocked && !state.isRunning)

    LaunchedEffect(state.bindMessage, state.bindFailed) {
        if (!state.bindFailed && state.bindMessage != null) {
            showBind = false
            bindCode = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state.devices.size > 1) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                state.devices.forEach { device ->
                    FilterChip(
                        selected = state.selected?.deviceId == device.deviceId,
                        onClick = { viewModel.selectDevice(device) },
                        label = { Text(device.displayName) },
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))

        if (state.isLoadingDevices && state.devices.isEmpty()) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
        } else {
            HotWaterDropEmblem(running = state.isRunning)
            Spacer(Modifier.height(14.dp))
            Text(
                text = state.selected?.displayName.orEmpty(),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            val isDark = LocalIsDarkTheme.current
            val statusColor by animateColorAsState(
                targetValue = when {
                    state.isRunning -> if (isDark) Color(0xFFFFB48A) else Color(0xFFEA580C)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = tween(durationMillis = 450),
                label = "hotwater_status_color",
            )
            Text(
                text = state.statusLine,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (state.isRunning) FontWeight.Medium else FontWeight.Normal,
                color = statusColor,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(28.dp))

        val isDark = LocalIsDarkTheme.current
        val activeStopColor = if (isDark) Color(0xFFEF4444) else Color(0xFFDC2626)
        val btnContainer by animateColorAsState(
            targetValue = if (state.isRunning) activeStopColor else MaterialTheme.colorScheme.primary,
            animationSpec = tween(durationMillis = 400),
            label = "hotwater_btn_container",
        )
        val btnContent by animateColorAsState(
            targetValue = if (state.isRunning) Color.White else MaterialTheme.colorScheme.onPrimary,
            animationSpec = tween(durationMillis = 400),
            label = "hotwater_btn_content",
        )

        Button(
            onClick = {
                if (state.needsSetup) {
                    showBind = true
                } else {
                    viewModel.toggleWater()
                }
            },
            enabled = !state.isBusy && !gateShut,
            shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = btnContainer,
                contentColor = btnContent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp),
        ) {
            if (state.isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 3.dp,
                    color = btnContent,
                )
            } else {
                Text(
                    text = state.buttonLabel,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
            }
        }

        state.errorMessage?.let { message ->
            Spacer(Modifier.height(14.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (state.bindMessage != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = state.bindMessage,
                style = MaterialTheme.typography.bodySmall,
                color = if (state.bindFailed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
                textAlign = TextAlign.Center,
            )
        }

        if (state.deviceLoadFailed) {
            TextButton(onClick = viewModel::refreshDevices) { Text("重试") }
        }

        Spacer(Modifier.weight(0.7f))

        Row(verticalAlignment = Alignment.CenterVertically) {
            state.accountName?.let { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.devices.isNotEmpty()) {
                TextButton(onClick = { showBind = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加设备")
                }
            }
        }
        Spacer(Modifier.height(LocalFloatingNavSpace.current + 8.dp))
    }

    if (showBind) {
        AlertDialog(
            onDismissRequest = {
                if (!state.isBinding) {
                    showBind = false
                    viewModel.dismissBindMessage()
                }
            },
            icon = { Icon(Icons.Filled.WaterDrop, contentDescription = null) },
            title = { Text("添加设备") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = bindCode,
                        onValueChange = { bindCode = it },
                        label = { Text("设备号 / 二维码内容") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.bindMessage?.takeIf { state.bindFailed }?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.bindDevice(bindCode) },
                    enabled = bindCode.isNotBlank() && !state.isBinding,
                ) {
                    if (state.isBinding) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("添加")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBind = false
                        viewModel.dismissBindMessage()
                    },
                    enabled = !state.isBinding,
                ) { Text("取消") }
            },
        )
    }
}

private data class SteamRibbonSpec(
    val xFraction: Float,
    val widthDp: Float,
    val amplitudeDp: Float,
    val speed: Float,
    val phaseOffset: Float,
    val alphaScale: Float,
)

private data class MistParticleSpec(
    val xFraction: Float,
    val radiusDp: Float,
    val speed: Float,
    val seed: Float,
    val swayDp: Float,
    val alphaScale: Float,
)

private val STEAM_RIBBONS = listOf(
    SteamRibbonSpec(0.14f, 18f, 18f, 1.0f, 0.0f, 0.24f),
    SteamRibbonSpec(0.30f, 24f, 22f, 1.2f, 1.1f, 0.20f),
    SteamRibbonSpec(0.47f, 20f, 16f, 0.9f, 2.3f, 0.26f),
    SteamRibbonSpec(0.63f, 26f, 20f, 1.15f, 3.6f, 0.22f),
    SteamRibbonSpec(0.79f, 19f, 18f, 0.95f, 4.9f, 0.24f),
    SteamRibbonSpec(0.91f, 15f, 14f, 1.3f, 5.7f, 0.18f),
)

private val MIST_PARTICLES = listOf(
    MistParticleSpec(0.08f, 2.5f, 1.10f, 0.05f, 10f, 0.42f),
    MistParticleSpec(0.16f, 4.0f, 0.85f, 0.22f, 14f, 0.30f),
    MistParticleSpec(0.23f, 2.0f, 1.35f, 0.48f, 8f, 0.46f),
    MistParticleSpec(0.31f, 5.0f, 0.72f, 0.71f, 16f, 0.26f),
    MistParticleSpec(0.38f, 3.0f, 1.02f, 0.14f, 12f, 0.38f),
    MistParticleSpec(0.45f, 2.2f, 1.42f, 0.86f, 9f, 0.44f),
    MistParticleSpec(0.52f, 4.5f, 0.80f, 0.33f, 15f, 0.28f),
    MistParticleSpec(0.59f, 2.8f, 1.18f, 0.59f, 11f, 0.40f),
    MistParticleSpec(0.66f, 3.6f, 0.92f, 0.02f, 13f, 0.34f),
    MistParticleSpec(0.73f, 2.0f, 1.28f, 0.41f, 10f, 0.45f),
    MistParticleSpec(0.80f, 4.8f, 0.76f, 0.78f, 15f, 0.25f),
    MistParticleSpec(0.86f, 2.6f, 1.08f, 0.27f, 11f, 0.38f),
    MistParticleSpec(0.92f, 3.4f, 0.88f, 0.64f, 12f, 0.32f),
    MistParticleSpec(0.42f, 3.2f, 1.22f, 0.93f, 14f, 0.35f),
)

@Composable
private fun HotWaterAtmosphereBackdrop(
    running: Boolean,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val steamIntensity by animateFloatAsState(
        targetValue = if (running) 1f else 0f,
        animationSpec = tween(durationMillis = 850),
        label = "hotwater_steam_intensity",
    )
    if (steamIntensity <= 0.01f) return

    val infiniteTransition = rememberInfiniteTransition(label = "hotwater_steam")
    val driftPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "hotwater_drift",
    )
    val swayPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI.toFloat()),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "hotwater_sway",
    )
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hotwater_pulse",
    )

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur((20f * steamIntensity).dp)
    } else {
        Modifier
    }

    Box(modifier = modifier) {
        // Layer 1: Blurred warm mist & condensation veil
        Box(modifier = Modifier.fillMaxSize().then(blurModifier)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                // Frosted condensation scrim
                drawRect(
                    color = Color.White.copy(
                        alpha = (if (isDark) 0.08f else 0.32f) * steamIntensity,
                    ),
                )

                // Pulsing warm radial glow from the bottom
                val glowRadius = maxOf(w, h) * 0.72f * pulse
                val glowColor = if (isDark) Color(0xFFFB923C) else Color(0xFFFF7A45)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = (if (isDark) 0.28f else 0.24f) * steamIntensity),
                            glowColor.copy(alpha = (if (isDark) 0.10f else 0.08f) * steamIntensity),
                            Color.Transparent,
                        ),
                        center = Offset(w * 0.5f, h * 0.96f),
                        radius = glowRadius,
                    ),
                    radius = glowRadius,
                    center = Offset(w * 0.5f, h * 0.96f),
                )

                // 3 large slowly drifting cloud-like mist orbs
                val orbColor = if (isDark) Color(0xFFE2E8F0) else Color.White
                for (i in 0 until 3) {
                    val orbProgress = (driftPhase + i * 0.33f) % 1f
                    val orbY = h * (1.12f - orbProgress * 1.24f)
                    val orbX = w * (0.25f + i * 0.26f) + sin(swayPhase + i * 2.1f) * (w * 0.08f)
                    val orbR = w * (0.38f + (i % 2) * 0.08f)
                    val orbFade = sin(orbProgress * PI.toFloat()).coerceIn(0f, 1f)
                    val orbAlpha = (if (isDark) 0.12f else 0.38f) * orbFade * steamIntensity
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                orbColor.copy(alpha = orbAlpha),
                                orbColor.copy(alpha = orbAlpha * 0.35f),
                                Color.Transparent,
                            ),
                            center = Offset(orbX, orbY),
                            radius = orbR,
                        ),
                        radius = orbR,
                        center = Offset(orbX, orbY),
                    )
                }
            }
        }

        // Layer 2: Rising steam wisps & soft mist droplets
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val wispBaseColor = if (isDark) Color(0xFFF8FAFC) else Color.White

            // 6 undulating vertical steam ribbons
            STEAM_RIBBONS.forEach { spec ->
                val baseX = w * spec.xFraction
                val ampPx = spec.amplitudeDp.dp.toPx()
                val strokePx = spec.widthDp.dp.toPx()
                val scrollShift = (driftPhase * spec.speed) % 1f
                val path = Path()
                val segments = 18
                for (s in 0..segments) {
                    val t = s.toFloat() / segments
                    val y = h * (1.02f - t * 0.96f)
                    val wave = sin(
                        (t * 2.6f - scrollShift * 2f) * PI.toFloat() + swayPhase + spec.phaseOffset,
                    )
                    val x = baseX + wave * ampPx * (0.45f + 0.55f * t)
                    if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val peakAlpha = spec.alphaScale * (if (isDark) 0.72f else 1.0f) * steamIntensity
                drawPath(
                    path = path,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            wispBaseColor.copy(alpha = peakAlpha * 0.6f),
                            wispBaseColor.copy(alpha = peakAlpha),
                            wispBaseColor.copy(alpha = peakAlpha * 0.45f),
                            Color.Transparent,
                        ),
                        startY = h * 0.04f,
                        endY = h,
                    ),
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }

            // 14 drifting mist/condensation droplets
            MIST_PARTICLES.forEach { p ->
                val progress = (driftPhase * p.speed + p.seed) % 1f
                val fade = sin(progress * PI.toFloat()).coerceIn(0f, 1f)
                val y = h * (1.04f - progress * 1.08f)
                val x = w * p.xFraction + sin(swayPhase + p.seed * 6.28f) * p.swayDp.dp.toPx()
                val r = p.radiusDp.dp.toPx()
                val alpha = p.alphaScale * fade * (if (isDark) 0.75f else 1.0f) * steamIntensity
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            wispBaseColor.copy(alpha = alpha),
                            Color.Transparent,
                        ),
                        center = Offset(x, y),
                        radius = r * 1.8f,
                    ),
                    radius = r * 1.8f,
                    center = Offset(x, y),
                )
            }
        }
    }
}

@Composable
private fun HotWaterDropEmblem(running: Boolean) {
    val isDark = LocalIsDarkTheme.current
    val breathingScale = if (running) {
        val transition = rememberInfiniteTransition(label = "hotwater_emblem_pulse")
        val scale by transition.animateFloat(
            initialValue = 1f,
            targetValue = 1.07f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "hotwater_emblem_scale",
        )
        scale
    } else {
        1f
    }
    val containerColor by animateColorAsState(
        targetValue = when {
            running && isDark -> Color(0xFFFB923C).copy(alpha = 0.28f)
            running -> Color(0xFFFF7A45).copy(alpha = 0.20f)
            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        },
        animationSpec = tween(durationMillis = 450),
        label = "hotwater_emblem_bg",
    )
    val tintColor by animateColorAsState(
        targetValue = when {
            running && isDark -> Color(0xFFFFB48A)
            running -> Color(0xFFEA580C)
            else -> MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(durationMillis = 450),
        label = "hotwater_emblem_tint",
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(72.dp)
            .graphicsLayer {
                scaleX = breathingScale
                scaleY = breathingScale
            }
            .background(containerColor, CircleShape),
    ) {
        Icon(
            imageVector = Icons.Filled.WaterDrop,
            contentDescription = null,
            tint = tintColor,
            modifier = Modifier.size(36.dp),
        )
    }
}
