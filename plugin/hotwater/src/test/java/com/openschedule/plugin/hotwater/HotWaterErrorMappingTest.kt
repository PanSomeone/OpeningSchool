package com.openschedule.plugin.hotwater

import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class HotWaterErrorMappingTest {

    @Test
    fun authEndpointCodeMinus2ReportsServerMessageInsteadOfSettleMessage() {
        val resp = Response.success(
            Envelope<JsonElement>(
                code = ApiConstants.CODE_SETTLE_ON_DEVICE,
                msg = "图片验证码错误",
                data = null,
            ),
        )
        val outcome = mapAction(resp, mapDeviceRefusals = false)
        assertTrue(outcome is Outcome.Failure)
        val error = (outcome as Outcome.Failure).error
        assertTrue(error is AppError.Server)
        val text = error.toChinese()
        assertTrue("Expected captcha error message, got: $text", text.contains("图片验证码错误"))
        assertFalse("Auth error must not mention device settlement: $text", text.contains("结算"))
    }

    @Test
    fun loginEndpointCodeMinus2ReportsServerMessageInsteadOfSettleMessage() {
        val resp = Response.success(
            Envelope<LoginData>(
                code = ApiConstants.CODE_SETTLE_ON_DEVICE,
                msg = "短信验证码错误",
                data = null,
            ),
        )
        val outcome = map(resp, mapDeviceRefusals = false)
        assertTrue(outcome is Outcome.Failure)
        val text = (outcome as Outcome.Failure).error.toChinese()
        assertTrue(text.contains("短信验证码错误"))
        assertFalse(text.contains("结算"))
    }

    @Test
    fun deviceStopCodeMinus2StillReportsSettleRequired() {
        val resp = Response.success(
            Envelope<JsonElement>(
                code = ApiConstants.CODE_SETTLE_ON_DEVICE,
                msg = "未结算",
                data = null,
            ),
        )
        val outcome = mapCloseAction(resp)
        assertTrue(outcome is Outcome.Success)
        assertEquals(CloseResult(settleRequired = true), (outcome as Outcome.Success).value)
    }

    @Test
    fun smsCodeAndLoginShareSameApplicationTypeScope() {
        assertEquals(
            ApiConstants.applicationTypeFor(ApiConstants.PATH_SMS_CODE),
            ApiConstants.applicationTypeFor(ApiConstants.PATH_LOGIN),
        )
        assertEquals(
            ApiConstants.APPLICATION_TYPE_DEVICE,
            ApiConstants.applicationTypeFor(ApiConstants.PATH_LOGIN),
        )
        assertEquals(
            ApiConstants.APPLICATION_TYPE_DEVICE,
            ApiConstants.applicationTypeFor(ApiConstants.PATH_DEVICE_START),
        )
        assertEquals(
            ApiConstants.APPLICATION_TYPE_DEVICE,
            ApiConstants.applicationTypeFor(ApiConstants.PATH_DEVICE_END),
        )
        assertEquals("3.1.11", ApiConstants.APP_VERSION_CODE)
    }

    @Test
    fun loginSignerMatchesOfficial3110Vector() {
        assertEquals(1793849880L, HotWaterLoginSigner.windowValue(1793849886000L))
        assertEquals(1793849880L, HotWaterLoginSigner.windowValue(1793849880000L))
        assertEquals(1793849850L, HotWaterLoginSigner.windowValue(1793849879999L))
        assertEquals("acclogin", HotWaterLoginSigner.pathToken())
        assertEquals(
            "1e8502705cab835610587ecddbf5600e",
            HotWaterLoginSigner.sign(
                phone = "13800138000",
                smsCode = "123456",
                nowMs = 1793849886000L,
            ),
        )
    }

    @Test
    fun loginRequestSerializesExact3110BodyOrderWithoutExtraFields() {
        val encoded = hotWaterJson.encodeToString(
            LoginRequest.serializer(),
            LoginRequest(smsCode = "123456", phone = "13800138000"),
        )
        assertEquals("""{"authCode":"123456","un":"13800138000"}""", encoded)
    }

    @Test
    fun serverClockParsesRfc1123DateHeader() {
        HotWaterServerClock.resetForTest()
        val parsed = HotWaterServerClock.parseHttpDateMs("Mon, 14 Dec 2026 08:16:46 GMT")
        assertEquals(1797236206000L, parsed)
        assertTrue(HotWaterServerClock.syncFromDateHeader("Mon, 14 Dec 2026 08:16:46 GMT", localNowMs = 1797236100000L))
        assertTrue(HotWaterServerClock.isSynced)
        HotWaterServerClock.resetForTest()
    }

    @Test
    fun deviceStartCodeMinus2ReportsSettleRefusalInsteadOfAlreadyOpen() {
        val resp = Response.success(
            Envelope<JsonElement>(
                code = ApiConstants.CODE_SETTLE_ON_DEVICE,
                msg = "未结算",
                data = null,
            ),
        )
        val outcome = mapStartAction(resp)
        assertTrue(outcome is Outcome.Failure)
        val error = (outcome as Outcome.Failure).error
        assertTrue(error is AppError.Refused)
        assertEquals(ApiConstants.CODE_SETTLE_ON_DEVICE, (error as AppError.Refused).code)
    }

    @Test
    fun deviceStartAlreadyRunningMessageStillToleratesAlreadyOpen() {
        val resp = Response.success(
            Envelope<JsonElement>(
                code = -1,
                msg = "设备正在运行",
                data = null,
            ),
        )
        val outcome = mapStartAction(resp)
        assertTrue(outcome is Outcome.Success)
    }
}
