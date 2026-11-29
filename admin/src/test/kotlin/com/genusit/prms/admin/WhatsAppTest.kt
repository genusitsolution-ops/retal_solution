package com.genusit.prms.admin

import com.genusit.prms.admin.net.AdminApi
import com.genusit.prms.admin.net.AdminJson
import com.genusit.prms.admin.net.ApiException
import com.genusit.prms.admin.ui.waExplain
import com.genusit.prms.admin.ui.waShort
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** WhatsApp messages (admin app 1.3.0): answers in the shape admin/whatsapp.php, signups.php and payments.php return. */
class WhatsAppTest {
    private lateinit var server: MockWebServer
    private lateinit var api: AdminApi
    @BeforeTest fun up() { server = MockWebServer(); server.start(); api = AdminApi(server.url("/api/v1/").toString(), { "t0ken" }) }
    @AfterTest fun down() { server.shutdown() }
    private fun sent() = server.takeRequest()
    private fun body(r: okhttp3.mockwebserver.RecordedRequest) = AdminJson.parseToJsonElement(r.body.readUtf8()).jsonObject

    private fun row(status: String, kind: String = "owner_approved", error: String? = null, canRetry: Boolean = status in setOf("pending", "failed")) =
        """{"id":7,"kind":"$kind","ref_id":12,"owner_id":12,"phone":"+919123400002","registered_status":null,"status":"$status","status_label":"x",""" +
            """"error":${error?.let { "\"$it\"" } ?: "null"},"attempts":1,"body":"Dear Owner,\nCongratulations!","created_at":"2026-11-29 06:32:40","sent_at":null,"can_retry":$canRetry}"""

    @Test fun approvalCarriesTheMessageStatus() = runTest {
        server.enqueue(MockResponse().setBody("""{"status":"success","message":"Owner approved and activated.","data":{"owner_id":12,"notes":[],"whatsapp":${row("failed", error = "[131026] Message undeliverable")}}}"""))
        val (msg, w) = api.approveSignupWithMessage(5)
        assertEquals("Owner approved and activated.", msg)
        assertNotNull(w); assertEquals("failed", w.status); assertTrue(w.canRetry); assertFalse(w.isSent)
        assertEquals("NOT sent: [131026] Message undeliverable", waExplain(w))
        assertTrue("FAILED" in waShort(w))
        assertEquals("approve", body(sent())["action"]!!.jsonPrimitive.content)
    }

    @Test fun approvalWithoutMessageIsStillAnApproval() = runTest {
        server.enqueue(MockResponse().setBody("""{"status":"success","message":"Payment approved. The plan is active.","data":{"id":3,"whatsapp":null}}"""))
        val (msg, w) = api.approvePaymentWithMessage(3, "", false)
        assertEquals("Payment approved. The plan is active.", msg); assertNull(w)
        assertEquals(" WhatsApp message not sent.", waShort(null))
        val b = body(sent()); assertEquals("true", b["verified"]!!.jsonPrimitive.content)
    }

    @Test fun neverClaimsSentWhenNotSent() {
        val pending = AdminJson.decodeFromString(com.genusit.prms.admin.net.WaMessage.serializer(), row("pending", error = "WhatsApp API is not set up yet (Super Admin → WhatsApp settings)."))
        assertTrue(waExplain(pending).startsWith("NOT sent yet")); assertFalse(pending.isSent)
        val manual = AdminJson.decodeFromString(com.genusit.prms.admin.net.WaMessage.serializer(), row("manual"))
        assertFalse(manual.isSent); assertTrue("only if you pressed Send" in waExplain(manual))
        val read = AdminJson.decodeFromString(com.genusit.prms.admin.net.WaMessage.serializer(), row("read"))
        assertTrue(read.isSent); assertFalse(read.canRetry)
    }

    @Test fun registrationCheckShowsOnlyNameAndStatus() = runTest {
        server.enqueue(MockResponse().setBody("""{"status":"success","message":"Success","data":{"result":"registered","phone":"+919000000004","opted_out":false,"owner":{"id":4,"name":"Fresh Owner","account_status":"active"}}}"""))
        val c = api.waCheck("9000000004", "91")
        assertEquals("registered", c.result); assertEquals("Fresh Owner", c.owner?.name); assertEquals("active", c.owner?.accountStatus)
        val r = sent(); assertEquals("9000000004", r.requestUrl?.queryParameter("check")); assertEquals("91", r.requestUrl?.queryParameter("cc"))
        server.enqueue(MockResponse().setBody("""{"status":"success","message":"Success","data":{"result":"invalid"}}"""))
        assertEquals("invalid", api.waCheck("12345", "91").result)
    }

    @Test fun promoSendsConsentAndRefusalsReachTheAdmin() = runTest {
        server.enqueue(MockResponse().setBody("""{"status":"success","message":"Promotional message sent.","data":${row("sent", kind = "promo")}}"""))
        val (m, r) = api.sendPromo("8899776655", "91", consent = true, confirmDuplicate = false)
        assertEquals("Promotional message sent.", m); assertEquals("promo", r.kind); assertEquals("Promotional", r.kindLabel)
        val b = body(sent())
        assertEquals("send_promo", b["action"]!!.jsonPrimitive.content); assertEquals("true", b["consent"]!!.jsonPrimitive.content)
        assertEquals("false", b["confirm_duplicate"]!!.jsonPrimitive.content); assertEquals("91", b["cc"]!!.jsonPrimitive.content)
        for ((code, http) in listOf("DUPLICATE" to 409, "OPTED_OUT" to 409, "CONSENT_REQUIRED" to 422, "INVALID_NUMBER" to 422)) {
            server.enqueue(MockResponse().setResponseCode(http).setBody("""{"status":"error","code":"$code","message":"m"}"""))
            try { api.sendPromo("8899776655", "91", true, false); fail("expected $code") } catch (e: ApiException) { assertEquals(code, e.code) }
        }
    }

    @Test fun retryAndManualAndSettings() = runTest {
        server.enqueue(MockResponse().setBody("""{"status":"success","message":"Sent.","data":${row("sent")}}"""))
        assertEquals("sent", api.waRetry(7).second.status)
        assertEquals("retry", body(sent())["action"]!!.jsonPrimitive.content)
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"status":"error","code":"ALREADY_SENT","message":"This message was already sent; it is not sent twice."}"""))
        try { api.waRetry(7); fail() } catch (e: ApiException) { assertEquals("ALREADY_SENT", e.code) }
        server.enqueue(MockResponse().setBody("""{"status":"success","message":"Recorded.","data":${row("manual")}}"""))
        assertEquals("manual", api.waManual(7).second.status)
        server.enqueue(MockResponse().setBody("""{"status":"success","message":"Success","data":{"configured":false,"provider":"none","country_code":"91","promo_message":"Hello {play_url}","promo_play_url":"https://play.google.com/store/apps/details?id=com.genusit.prms","promo_website_url":"https://rentalsolution.co.in","promo_image_url":"","support":"+91 9876500001","preview":"Hello https://play.google.com/store/apps/details?id=com.genusit.prms"}}"""))
        val s = api.waSettings()
        assertFalse(s.configured); assertEquals("91", s.countryCode); assertTrue(s.preview.contains("com.genusit.prms"))
        server.takeRequest(); server.takeRequest()
        val r = server.takeRequest(); assertEquals("1", r.requestUrl?.queryParameter("settings"))
    }

    @Test fun detailScreensReadTheMessage() {
        val p = AdminJson.decodeFromString(com.genusit.prms.admin.net.Payment.serializer(), """{"id":3,"status":"approved","utr":"412345678901","whatsapp":${row("delivered", kind = "payment_approved")}}""")
        assertEquals("delivered", p.whatsapp?.status)
        val o = AdminJson.decodeFromString(com.genusit.prms.admin.net.OwnerDetail.serializer(), """{"id":12,"full_name":"A","whatsapp_activation":null}""")
        assertNull(o.whatsappActivation)
    }
}
