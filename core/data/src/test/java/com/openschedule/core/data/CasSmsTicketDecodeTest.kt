package com.openschedule.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class CasSmsTicketDecodeTest {

    private fun fakeJwt(payloadJson: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val header = enc.encodeToString("""{"alg":"HS512"}""".toByteArray(StandardCharsets.UTF_8))
        val body = enc.encodeToString(payloadJson.toByteArray(StandardCharsets.UTF_8))
        return "$header.$body.sig"
    }

    @Test
    fun decodesNestedIdTokenFromCasPortalTicket() {
        val inner = fakeJwt(
            """{"ATTR_userNo":"2024317220706","ATTR_name":"测试同学","ATTR_organizationName":"信息学院","sub":"2024317220706"}""",
        )
        val outer = fakeJwt("""{"sub":"2024317220706","idToken":"$inner"}""")

        val id = CampusAccountStore.decodeCasPortalTicket(outer)
        assertNotNull(id)
        assertEquals("2024317220706", id!!.username)
        assertEquals("测试同学 · 信息学院", id.displayName)
        assertEquals(inner, id.idToken)
    }

    @Test
    fun rejectsBlankOrMalformedTicket() {
        assertNull(CampusAccountStore.decodeCasPortalTicket(""))
        assertNull(CampusAccountStore.decodeCasPortalTicket("not-a-jwt"))
    }

    @Test
    fun campusAccountRecognizesSmsTgcSessionWithoutPassword() {
        val smsAcc = CampusAccount(
            username = "2024317220706",
            password = "",
            casTgc = "TGT-123456-abc",
            displayName = "测试同学 · 信息学院",
            phone = "13800138000",
        )
        assertTrue(smsAcc.isConfigured)
        assertTrue(smsAcc.isAuthorized)
        assertTrue(smsAcc.isSmsLoginOnly)

        val emptyAcc = CampusAccount(username = "2024317220706")
        assertFalse(emptyAcc.isConfigured)
        assertFalse(emptyAcc.isAuthorized)
    }
}
