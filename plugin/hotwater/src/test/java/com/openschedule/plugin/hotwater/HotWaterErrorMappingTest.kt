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
            ApiConstants.APPLICATION_TYPE_ACCOUNT,
            ApiConstants.applicationTypeFor(ApiConstants.PATH_DEVICE_START),
        )
        assertEquals(
            ApiConstants.APPLICATION_TYPE_ACCOUNT,
            ApiConstants.applicationTypeFor(ApiConstants.PATH_DEVICE_END),
        )
    }

    @Test
    fun deviceStartCodeMinus2StillToleratesAlreadyOpen() {
        val resp = Response.success(
            Envelope<JsonElement>(
                code = ApiConstants.CODE_SETTLE_ON_DEVICE,
                msg = "未结算",
                data = null,
            ),
        )
        val outcome = mapStartAction(resp)
        assertTrue(outcome is Outcome.Success)
    }
}
