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
import com.ivy.design.utils.IvyPreview
import com.ivy.legacy.datamodel.temp.toLegacyDomain
import com.ivy.loans.loan.LoanScreenEvent
import com.ivy.loans.loan.LoanScreenState
import com.ivy.loans.loan.LoanTab
import com.ivy.navigation.LoanDetailsScreen
import com.ivy.navigation.LoansScreen
import com.ivy.navigation.Navigation
import com.ivy.navigation.NavigationRoot
import com.ivy.wallet.ui.theme.modal.LoanModalData
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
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
class WalletFlowUiTest {
    private fun View.rootForTests(): RootForTest? {
        if (this is RootForTest) return this
        if (this is ViewGroup) for (i in 0 until childCount) {
            getChildAt(i).rootForTests()?.let { return it }
        }
        return null
    }

    private fun SemanticsNode.nodes(): List<SemanticsNode> = listOf(this) + children.flatMap { it.nodes() }

    @Test fun connectManualSenderFromSelectedAccountAndReview() = exerciseWallet(arabic = false, loan = false)

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl")
    fun arabicSenderReviewInDarkMode() = exerciseWallet(arabic = true, loan = false)

    @Test
    @Config(qualifiers = "w390dp-h844dp")
    fun lendAndCollectWithoutCreatingAPersonFirst() = exerciseWallet(arabic = false, loan = true)

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w390dp-h844dp")
    fun borrowAndRepayInArabic() = exerciseWallet(arabic = true, loan = true)

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun exerciseWallet(arabic: Boolean, loan: Boolean) {
        fun label(en: String, ar: String) = if (arabic) ar else en
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val app = activity.application as IvyAndroidApp
        val key = id()
        app.vault.prefs.edit().putBoolean("asked", true).commit()
        runBlocking {
            app.ledger.db.writeSettingsDao.save(SettingsEntity(Theme.LIGHT, "EGP", 0.0, "test"))
            app.ledger.db.writeAccountDao.save(AccountEntity("Cash", "EGP", 0, id = id().uuid()))
            app.ledger.db.writeAccountDao.save(AccountEntity("Bank card", "EGP", 0xff684aff.toInt(), id = key.uuid()))
        }
        // Give each Robolectric activity a frame clock independent of the previous test's looper.
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Main.immediate + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        val root = ComposeView(activity)
        root.setParentCompositionContext(recomposer)
        activity.setContentView(root)
        val design = appDesign(IvyWalletCtx())
        val theme = if (arabic) Theme.DARK else Theme.LIGHT
        val nav = Navigation().apply { navigateTo(LoansScreen) }
        val wallets = runBlocking { app.ledger.db.accountDao.findAll().map { it.toLegacyDomain() }.toImmutableList() }
        val bank = wallets.single { it.id == key.uuid() }
        val modal = androidx.compose.runtime.mutableStateOf<LoanModalData?>(
            LoanModalData(null, "EGP", bank, autoFocusKeyboard = false)
        )
        root.setContent {
            if (loan) {
                IvyPreview(design, theme) {
                    NavigationRoot(nav) { screen ->
                        FinanceHost(app, true) {
                            if (screen is LoanDetailsScreen) {
                                WalletLoanDetails(screen)
                            } else {
                                val state = LoanScreenState(
                                    "EGP", persistentListOf(), persistentListOf(), wallets, bank,
                                    modal.value, false, "", "", false, java.time.Instant.now(), LoanTab.PENDING
                                )
                                WalletLoanList(state) {
                                    if (it == LoanScreenEvent.OnLoanModalDismiss) modal.value = null
                                }
                            }
                        }
                    }
                }
            } else {
                IvyTheme(theme, design) {
                    FinanceHost(app, true) {
                        LocalWalletSms.current(key, androidx.compose.ui.graphics.Color.Black, false)
                    }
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
                val owner = activity.window.decorView.rootForTests()
                owner?.measureAndLayoutForTest()
                all = owner?.semanticsOwner?.rootSemanticsNode?.nodes().orEmpty()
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
        if (loan) {
            val borrower = label("Mona", "منى")
            fun visible(text: String) = waitFor(text) {
                it.config.getOrNull(SemanticsProperties.Text)?.any { item -> item.text == text } == true
            }
            fun settle() {
                repeat(16) {
                    androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                    time += 32_000_000L
                    clock.sendFrame(time)
                    main.idleFor(Duration.ofMillis(32))
                }
            }
            fun enterAmount(digits: String) {
                settle()
                val node = waitFor("amount_balance") {
                    it.config.getOrNull(SemanticsProperties.TestTag) == "amount_balance" &&
                        it.config.getOrNull(SemanticsActions.OnClick)?.action != null
                }
                assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
                digits.forEach { click(it.toString()) }
                click(label("Enter", "إدخال"))
                settle()
            }
            fun item(name: String, amount: String) {
                waitFor("Item") { it.config.getOrNull(SemanticsActions.SetText) != null }
                settle()
                val fields = activity.window.decorView.rootForTests()!!.semanticsOwner.rootSemanticsNode.nodes()
                    .mapNotNull { it.config.getOrNull(SemanticsActions.SetText)?.action }
                assertTrue(fields[0](AnnotatedString(name)))
                assertTrue(fields[1](AnnotatedString(amount)))
            }
            val field = waitFor("Person") { it.config.getOrNull(SemanticsActions.SetText) != null }
            field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(borrower))
            click(label("Lend money", "اقتراض مال"))
            enterAmount("400")
            click(label("Add", "أضافة"))
            val addItems = label("Add items", "إضافة بنود")
            visible(addItems)
            val sign = if (arabic) 1L else -1L
            runBlocking {
                val created = app.ledger.db.loanDao.findAll().single()
                assertEquals(borrower, created.name)
                assertEquals(borrower, app.ledger.rows.list("person").single().read<Person>().name)
                assertEquals(key.uuid(), created.accountId)
                assertEquals(sign * 40000, app.ledger.balance(key, Long.MAX_VALUE))
            }
            click(addItems)
            val rice = label("Rice", "رز")
            val sandwich = label("Sandwich", "سندوتش")
            item(rice, label("150", "١٥٠"))
            click(label("Add item", "إضافة بند"))
            item(sandwich, label("250", "٢٥٠"))
            click(label("Save", "حفظ"))
            visible(label("Edit items", "تعديل البنود"))
            click(rice)
            val verb = label("Collect", "سداد")
            visible("$verb 150.00 EGP")
            runBlocking { assertEquals(sign * 40000, app.ledger.balance(key, Long.MAX_VALUE)) }
            click("$verb 150.00 EGP")
            visible(label("1 payment ▾", "دفعة واحدة ▾"))
            settle()
            runBlocking { assertEquals(sign * 25000, app.ledger.balance(key, Long.MAX_VALUE)) }
            assertTrue(nav.back())
            visible("150.00 EGP / 400.00 EGP (37.50%)")
            click(borrower)
            val addRecord = label("Add record", "إضافة سجل")
            click(addRecord)
            visible("$verb 250.00 EGP")
            enterAmount("50")
            click("$verb 50.00 EGP")
            visible("50.00 / 250.00 EGP")
            runBlocking { assertEquals(sign * 20000, app.ledger.balance(key, Long.MAX_VALUE)) }
            val existing = if (arabic) runBlocking { app.ledger.post(key, -20000, "Bank SMS") } else null
            click(addRecord)
            if (existing != null) {
                click("ربط معاملة")
                val bankPayment = waitFor("Bank SMS") { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { "Bank SMS" in it.text } == true &&
                        node.config.getOrNull(SemanticsActions.OnClick)?.action != null
                }
                assertTrue(bankPayment.config[SemanticsActions.OnClick].action!!.invoke())
                settle()
            }
            click("$verb 200.00 EGP")
            visible(label("2 payments ▾", "الدفعات · 2 ▾"))
            settle()
            runBlocking {
                assertEquals(0L, app.ledger.balance(key, Long.MAX_VALUE))
                if (existing != null) assertEquals(false, app.ledger.load<Payment>("payment", existing)?.created)
            }
        } else {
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
        }
        controller.pause().stop().destroy()
        recomposer.cancel()
        scope.cancel()
    }
}
