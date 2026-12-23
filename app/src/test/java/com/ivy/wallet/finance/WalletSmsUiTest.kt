package com.ivy.wallet.finance

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.ivy.base.legacy.Theme
import com.ivy.data.db.entity.AccountEntity
import com.ivy.data.db.entity.SettingsEntity
import com.ivy.design.l0_system.IvyTheme
import com.ivy.legacy.IvyWalletCtx
import com.ivy.legacy.appDesign
import com.ivy.ui.LocalWalletSms
import com.ivy.wallet.IvyAndroidApp
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = IvyAndroidApp::class)
class WalletSmsUiTest {
    private fun View.rootForTests(): RootForTest? {
        if (this is RootForTest) return this
        if (this is ViewGroup) for (i in 0 until childCount) {
            getChildAt(i).rootForTests()?.let { return it }
        }
        return null
    }

    private fun SemanticsNode.nodes(): List<SemanticsNode> = listOf(this) + children.flatMap { it.nodes() }

    @Test fun connectManualSenderFromSelectedAccountAndReview() = confirmPayments(false)

    @Test
    @Config(qualifiers = "ar-rEG")
    fun arabicSenderReviewInDarkMode() = confirmPayments(true)

    private fun confirmPayments(arabic: Boolean) {
        fun label(en: String, ar: String) = if (arabic) ar else en
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val app = activity.application as IvyAndroidApp
        val key = id()
        app.vault.prefs.edit().putBoolean("asked", true).commit()
        runBlocking {
            app.ledger.db.writeSettingsDao.save(SettingsEntity(Theme.LIGHT, "EGP", 0.0, "test"))
            app.ledger.db.writeAccountDao.save(AccountEntity("Cash", "EGP", 0, id = id().uuid()))
            app.ledger.db.writeAccountDao.save(AccountEntity("Bank card", "EGP", 0, id = key.uuid()))
        }
        // Give each Robolectric activity a frame clock independent of the previous test's looper.
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Main.immediate + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        val root = ComposeView(activity)
        root.setParentCompositionContext(recomposer)
        activity.setContentView(root)
        root.setContent {
            IvyTheme(if (arabic) Theme.DARK else Theme.LIGHT, appDesign(IvyWalletCtx())) {
                FinanceHost(app, true) {
                    LocalWalletSms.current(key, androidx.compose.ui.graphics.Color.Black, false)
                }
            }
        }
        val main = shadowOf(Looper.getMainLooper())
        var time = 0L
        fun waitFor(label: String, test: (SemanticsNode) -> Boolean): SemanticsNode {
            var all = emptyList<SemanticsNode>()
            repeat(100) {
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                time += 32_000_000L
                clock.sendFrame(time)
                main.idleFor(Duration.ofMillis(32))
                all = activity.window.decorView.rootForTests()?.semanticsOwner?.rootSemanticsNode?.nodes().orEmpty()
                all.firstOrNull(test)?.let { return it }
                Thread.sleep(10)
            }
            error("Missing $label in " + all.mapNotNull { it.config.getOrNull(SemanticsProperties.Text) })
        }
        fun click(label: String) {
            val node = waitFor(label) { n ->
                n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true &&
                    n.config.getOrNull(SemanticsActions.OnClick)?.action != null
            }
            assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
        }
        click(label("Link SMS", "ربط الرسائل"))
        val field = waitFor("Sender") { it.config.getOrNull(SemanticsActions.SetText) != null }
        field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("Bank-EG"))
        click(label("Link Bank-EG", "ربط Bank-EG"))
        waitFor("Monitoring") { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == label("Watch new messages", "متابعة الرسائل الجديدة") } == true }
        runBlocking {
            assertEquals(key, app.ledger.load<SenderLink>("link", "Bank-EG")?.wallet)
            app.ledger.receive(Notice("Bank-EG", label("Paid 30 EGP", "تم خصم ٣٠ جنيه"), System.currentTimeMillis()))
        }
        click(label("Review", "مراجعة"))
        click(label("Confirm & remember", "تأكيد وحفظ القالب"))
        waitFor("All reviewed") { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == label("All messages reviewed", "تمت مراجعة جميع الرسائل") } == true }
        runBlocking { assertEquals(-3000L, app.ledger.balance(key, Long.MAX_VALUE)) }
        runBlocking {
            app.ledger.receive(Notice("Bank-EG", label("Paid 35 EGP", "تم خصم ٣٥ جنيه"), System.currentTimeMillis()))
            assertEquals(-3000L, app.ledger.balance(key, Long.MAX_VALUE))
        }
        click(label("Confirm", "تأكيد"))
        waitFor("Confirmed") { it.config.getOrNull(SemanticsProperties.Text)?.any { t ->
            t.text == label("All messages reviewed", "تمت مراجعة جميع الرسائل")
        } == true }
        runBlocking { assertEquals(-6500L, app.ledger.balance(key, Long.MAX_VALUE)) }

        val monitor = label("Watch new messages", "متابعة الرسائل الجديدة")
        fun waitForToggle(text: String, enabled: Boolean) {
            waitFor(text) { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true &&
                    node.config.getOrNull(SemanticsProperties.ToggleableState) ==
                    if (enabled) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off
            }
        }
        click(monitor)
        waitForToggle(monitor, false)
        runBlocking { assertEquals(null, app.ledger.load<Long>("sender", "Bank-EG")) }
        click(monitor)
        waitForToggle(monitor, true)
        runBlocking { assertTrue(app.ledger.load<Long>("sender", "Bank-EG") != null) }

        val automatic = label("Auto-post learned messages", "تسجيل الرسائل المعروفة تلقائياً")
        click(automatic)
        waitForToggle(automatic, true)
        runBlocking {
            app.ledger.receive(Notice("Bank-EG", label("Paid 40 EGP", "تم خصم ٤٠ جنيه"), System.currentTimeMillis()))
            assertEquals(-10500L, app.ledger.balance(key, Long.MAX_VALUE))
        }
        controller.pause().stop().destroy()
        recomposer.cancel()
        scope.cancel()
    }
}
