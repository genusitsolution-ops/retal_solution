package com.genusit.prms

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Promo video (Rental Solution ad "Maine Diya Tha"): genuine screens of the real app with made-up demo data
 * (tools/promo-screens). Runs only with promoShots=true. Debug build pointed at a
 * replay server; skipped everywhere else.
 */
@RunWith(AndroidJUnit4::class)
class PromoScreensTest {
    @get:Rule val rule = createEmptyComposeRule()

    private fun shot(name: String) {
        rule.waitForIdle(); Thread.sleep(2000); rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("screencap -p /data/local/tmp/promo-$name.png").close()
        Thread.sleep(800)
    }
    private fun waitText(text: String, timeout: Long = 20_000) =
        rule.waitUntil(timeout) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun first(text: String): SemanticsNodeInteraction = rule.onAllNodesWithText(text, substring = true).onFirst()
    private fun has(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun tab(label: String) {
        val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        rule.onAllNodes(hasText(label) and isTab).onFirst().performClick(); rule.waitForIdle()
    }
    private fun scrollList(text: String) {
        runCatching { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, substring = true)); rule.waitForIdle() }
    }
    private fun slowSwipe(frac: Float) {
        rule.onRoot().performTouchInput { swipe(center.copy(y = center.y + height * frac / 2), center.copy(y = center.y - height * frac / 2), 1400) }
        rule.waitForIdle(); Thread.sleep(700)
    }

    @Test fun capturePromoScreens() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("promoShots") == "true")
        val ins = InstrumentationRegistry.getInstrumentation()
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.grantRuntimePermission(ins.targetContext.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        ActivityScenario.launch(MainActivity::class.java)
        waitText("Username or email"); shot("00-login")
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("rajesh")
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("demo-password")
        rule.onNode(hasText("Sign in") and hasClickAction()).performClick()
        Thread.sleep(3000); shot("00b-after-sign-in")
        waitText("Hello", 60_000); waitText("Collected", 60_000)
        shot("01-home")
        tab("Tenants"); waitText("Rohan Verma"); shot("02-tenants")
        // screen recording of opening Rohan's record and scrolling to his bills (a few seconds, real app)
        val rec = ins.uiAutomation.executeShellCommand("screenrecord --time-limit 25 --bit-rate 12000000 /data/local/tmp/promo-rec.mp4")
        Thread.sleep(1500)
        first("Rohan Verma").performClick(); waitText("A-101", 20_000); Thread.sleep(1500)
        shot("03-tenant-top")
        slowSwipe(0.45f); shot("04-tenant-mid")
        scrollList("April 2026"); Thread.sleep(800); shot("05-tenant-bills")
        slowSwipe(0.3f); shot("06-tenant-bills-low")
        Thread.sleep(1500)
        runCatching { ins.uiAutomation.executeShellCommand("pkill -INT screenrecord").close() }
        Thread.sleep(2500); rec.close()
        // full history: payment of 4 March (cash) and both bills
        scrollList("Full history"); runCatching { first("Full history").performClick() }
        waitText("Payment history", 20_000); shot("07-history-top")
        scrollList("All bills"); slowSwipe(0.2f); shot("08-history-bills")
        scrollList("April 2026"); shot("09-history-bills-end")
    }
}
