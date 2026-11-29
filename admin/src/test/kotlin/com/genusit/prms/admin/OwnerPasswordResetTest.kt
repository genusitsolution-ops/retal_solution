package com.genusit.prms.admin

import com.genusit.prms.admin.net.AdminApi
import com.genusit.prms.admin.net.AdminJson
import com.genusit.prms.admin.net.ApiException
import com.genusit.prms.admin.ui.ownerResetMessage
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Owner password reset (admin app 1.2.0): what is sent and what is read back. */
class OwnerPasswordResetTest {
    private lateinit var server: MockWebServer
    private lateinit var api: AdminApi
    @BeforeTest fun up() { server = MockWebServer(); server.start(); api = AdminApi(server.url("/api/v1/").toString(), { "t0ken" }) }
    @AfterTest fun down() { server.shutdown() }
    private fun sent() = AdminJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject

    @Test fun generatedPasswordIsReadOnce() = runTest {
        server.enqueue(MockResponse().setBody("""{"status":"success","message":"Password reset.","data":{"id":4,"phone":"9000000004","generated":true,"password":"ABCD@1234"}}"""))
        val (_, r) = api.resetOwnerPassword(4, "")
        assertEquals("ABCD@1234", r.password); assertEquals("9000000004", r.phone); assertTrue(r.generated)
        val b = sent()
        assertEquals("reset_password", b["action"]!!.jsonPrimitive.content); assertEquals("4", b["id"]!!.jsonPrimitive.content)
        assertFalse("password" in b)   // the server generates it
    }

    @Test fun typedPasswordIsSentAndNotEchoed() = runTest {
        server.enqueue(MockResponse().setBody("""{"status":"success","message":"Password reset.","data":{"id":4,"phone":"9000000004","generated":false}}"""))
        val (_, r) = api.resetOwnerPassword(4, "Owner2026x")
        assertNull(r.password); assertFalse(r.generated)
        assertEquals("Owner2026x", sent()["password"]!!.jsonPrimitive.content)
    }

    @Test fun serverRefusalsReachTheAdmin() = runTest {
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"status":"error","code":"VALIDATION","message":"Use 8 to 64 characters with letters and numbers, without spaces."}"""))
        try { api.resetOwnerPassword(4, "abc"); fail("expected an error") } catch (e: ApiException) { assertEquals("VALIDATION", e.code) }
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"status":"error","code":"MIGRATION_NEEDED","message":"Run database migration 2026_11_017 first."}"""))
        try { api.resetOwnerPassword(4, ""); fail("expected an error") } catch (e: ApiException) { assertEquals("MIGRATION_NEEDED", e.code) }
    }

    @Test fun messageHasThePasswordAndTheInstruction() {
        val m = ownerResetMessage("ABCD@1234")
        assertTrue(m.startsWith("Dear Owner, your Rental Solution account password has been reset by the administrator."))
        assertTrue("Your temporary password is: ABCD@1234." in m); assertTrue("change it immediately after your first login" in m)
    }
}
