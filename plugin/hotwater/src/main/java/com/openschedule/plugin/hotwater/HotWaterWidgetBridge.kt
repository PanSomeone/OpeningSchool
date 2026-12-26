package com.openschedule.plugin.hotwater

import android.content.Context

data class HotWaterWidgetSnapshot(
    val signedIn: Boolean,
    val accountName: String,
    val deviceId: String,
    val deviceName: String,
    val deviceCount: Int,
    val isRunning: Boolean,
)

data class HotWaterWidgetActionResult(
    val snapshot: HotWaterWidgetSnapshot,
    val ok: Boolean,
    val message: String,
)

/**
 * Lightweight bridge allowing Android home-screen AppWidgets to inspect, refresh,
 * and toggle the user's selected HotWater device directly without launching the UI.
 */
object HotWaterWidgetBridge {

    private val actionLock = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var lastActionDoneAtMs: Long = 0L
    private const val WIDGET_COOLDOWN_MS = 1_500L

    fun readSnapshot(context: Context): HotWaterWidgetSnapshot {
        val session = HotWaterSession(context.applicationContext)
        val signedIn = !session.token.isNullOrBlank()
        return HotWaterWidgetSnapshot(
            signedIn = signedIn,
            accountName = session.accountName.orEmpty(),
            deviceId = session.selectedDeviceId.orEmpty(),
            deviceName = session.selectedDeviceName.orEmpty(),
            deviceCount = session.deviceCount,
            isRunning = signedIn && session.selectedDeviceRunning,
        )
    }

    suspend fun syncStatus(context: Context): HotWaterWidgetActionResult {
        val appContext = context.applicationContext
        val session = HotWaterSession(appContext)
        if (session.token.isNullOrBlank()) {
            return HotWaterWidgetActionResult(
                snapshot = readSnapshot(appContext),
                ok = false,
                message = "请先在应用内登录热水账号",
            )
        }
        val repo = HotWaterRepository(HotWaterGateway(session), session)
        return when (val res = repo.loadDevices()) {
            is Outcome.Success -> {
                val devices = res.value
                val selected = pickDevice(devices, session.selectedDeviceId)
                session.selectedDeviceId = selected?.deviceId
                session.selectedDeviceName = selected?.displayName
                session.selectedDeviceRunning = selected?.isRunning == true
                session.deviceCount = devices.size
                val snap = readSnapshot(appContext)
                HotWaterWidgetActionResult(
                    snapshot = snap,
                    ok = true,
                    message = if (selected == null) "尚未绑定热水设备" else if (selected.isRunning) "热水已开" else "热水已关",
                )
            }
            is Outcome.Failure -> {
                if (res.error is AppError.Unauthorized) session.clear()
                HotWaterWidgetActionResult(
                    snapshot = readSnapshot(appContext),
                    ok = false,
                    message = res.error.toChinese(),
                )
            }
        }
    }

    suspend fun toggleWater(context: Context): HotWaterWidgetActionResult {
        val appContext = context.applicationContext
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastActionDoneAtMs < WIDGET_COOLDOWN_MS || !actionLock.compareAndSet(false, true)) {
            return HotWaterWidgetActionResult(
                snapshot = readSnapshot(appContext),
                ok = true,
                message = "",
            )
        }
        try {
            val session = HotWaterSession(appContext)
            if (session.token.isNullOrBlank()) {
                return HotWaterWidgetActionResult(
                    snapshot = readSnapshot(appContext),
                    ok = false,
                    message = "请先登录热水账号",
                )
            }
            val repo = HotWaterRepository(HotWaterGateway(session), session)
            val devicesRes = repo.loadDevices()
            val device = when (devicesRes) {
                is Outcome.Success -> {
                    val selected = pickDevice(devicesRes.value, session.selectedDeviceId)
                    session.selectedDeviceId = selected?.deviceId
                    session.selectedDeviceName = selected?.displayName
                    session.selectedDeviceRunning = selected?.isRunning == true
                    session.deviceCount = devicesRes.value.size
                    selected ?: return HotWaterWidgetActionResult(
                        snapshot = readSnapshot(appContext),
                        ok = false,
                        message = "请先在热水页绑定设备",
                    )
                }
                is Outcome.Failure -> {
                    if (devicesRes.error is AppError.Unauthorized) session.clear()
                    return HotWaterWidgetActionResult(
                        snapshot = readSnapshot(appContext),
                        ok = false,
                        message = devicesRes.error.toChinese(),
                    )
                }
            }

            return if (device.isRunning) {
                when (val res = repo.closeWater(device)) {
                    is Outcome.Success -> {
                        session.selectedDeviceRunning = false
                        val msg = if (res.value.settleRequired) "已关水，请在设备上点一下结算" else "已关闭热水"
                        HotWaterWidgetActionResult(readSnapshot(appContext), ok = true, message = msg)
                    }
                    is Outcome.Failure -> {
                        if (res.error is AppError.Unauthorized) session.clear()
                        HotWaterWidgetActionResult(readSnapshot(appContext), ok = false, message = res.error.toChinese())
                    }
                }
            } else {
                when (val res = repo.openWater(device)) {
                    is Outcome.Success -> {
                        session.selectedDeviceRunning = true
                        HotWaterWidgetActionResult(readSnapshot(appContext), ok = true, message = "已开启热水")
                    }
                    is Outcome.Failure -> {
                        if (res.error is AppError.Refused && res.error.code == ApiConstants.CODE_DEVICE_IN_USE) {
                            session.selectedDeviceRunning = true
                            HotWaterWidgetActionResult(readSnapshot(appContext), ok = true, message = "设备正在运行，再点可关闭")
                        } else {
                            if (res.error is AppError.Unauthorized) session.clear()
                            if (res.error is AppError.Refused && res.error.code == ApiConstants.CODE_SETTLE_ON_DEVICE) {
                                session.selectedDeviceRunning = false
                            }
                            HotWaterWidgetActionResult(readSnapshot(appContext), ok = false, message = res.error.toChinese())
                        }
                    }
                }
            }
        } finally {
            lastActionDoneAtMs = System.currentTimeMillis()
            actionLock.set(false)
        }
    }

    private fun pickDevice(devices: List<Device>, rememberedId: String?): Device? {
        if (devices.isEmpty()) return null
        return devices.firstOrNull { it.deviceId == rememberedId }
            ?: devices.singleOrNull()
            ?: devices.firstOrNull { it.isRunning }
            ?: devices.first()
    }
}
