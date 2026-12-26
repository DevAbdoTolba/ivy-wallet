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
import androidx.compose.ui.state.ToggleableState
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
import com.ivy.navigation.LoanAccountScreen
import com.ivy.data.model.LoanType
import com.ivy.wallet.domain.deprecated.logic.model.CreateLoanData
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
        if (this is ViewGroup) {
            for (i in 0 until childCount) {
                getChildAt(i).rootForTests()?.let { return it }
            }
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

    @Test fun resolveDuplicateSenderBeforePasting() = exerciseWallet(arabic = false, loan = false, conflict = true)

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun exerciseWallet(arabic: Boolean, loan: Boolean, conflict: Boolean = false) {
        fun label(en: String, ar: String) = if (arabic) ar else en
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val app = activity.application as IvyAndroidApp
        val key = id()
        app.vault.prefs.edit().putBoolean("asked", true).commit()
        runBlocking {
            app.ledger.db.writeSettingsDao.save(SettingsEntity(Theme.LIGHT, "EGP", 0.0, "test"))
            val cash = id()
            app.ledger.db.writeAccountDao.save(AccountEntity("Cash", "EGP", 0, id = cash.uuid()))
            if (conflict) {
                app.ledger.save("link", "Bank-AlAhly", SenderLink(key))
                app.ledger.save("link", "Bank-AlAhly\u200e", SenderLink(cash))
            }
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
                                val dispatch: (LoanScreenEvent) -> Unit = {
                                    if (it == LoanScreenEvent.OnLoanModalDismiss) modal.value = null
                                    if (it == LoanScreenEvent.OnAddLoan) modal.value = LoanModalData(null, "EGP", bank)
                                }
                                if (screen is LoanAccountScreen) {
                                    PersonStatement(screen, state, dispatch)
                                } else {
                                    WalletLoanList(state, dispatch)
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
        if (conflict) {
            click("SMS paused")
            val vendor = waitFor("One sender with both wallets") { node ->
                val text = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                text.any { it.senderKey() == "bank-alahly" } && text.any { "Cash" in it && "Bank card" in it }
            }
            assertTrue(vendor.config[SemanticsActions.OnClick].action!!.invoke())
            click("Choose wallet")
            click("Bank card · EGP")
            click("Link to Bank card")
            click("Paste SMS")
            waitFor("Paste message") { it.config.getOrNull(SemanticsProperties.TestTag) == "base_input" }
            runBlocking {
                assertEquals(key, app.ledger.rows.list("link").single().read<SenderLink>().wallet)
                assertEquals(1, app.ledger.rows.list("sender").size)
            }
        } else if (loan) {
            val borrower = label("Mazen", "مازن")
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
            val reason = label("Lunch", "الغداء")
            item(borrower, reason)
            click(label("Lend money", "اقتراض مال"))
            enterAmount("400")
            click(label("Add", "أضافة"))
            val addItems = label("Add item", "إضافة بند")
            visible(addItems)
            val sign = if (arabic) 1L else -1L
            runBlocking {
                val created = app.ledger.db.loanDao.findAll().single()
                assertEquals(reason, created.name)
                assertEquals(borrower, app.ledger.rows.list("person").single().read<Person>().name)
                assertEquals(key.uuid(), created.accountId)
                assertEquals(sign * 40000, app.ledger.balance(key, Long.MAX_VALUE))
            }
            click(addItems)
            val rice = label("Rice", "رز")
            val sandwich = label("Sandwich", "سندوتش")
            item(rice, label("150", "١٥٠"))
            visible(label("Left · 250.00", "المتبقي · 250.00"))
            click(label("Add", "أضافة"))
            visible(rice)
            visible(label("Unassigned · 250.00", "غير موزع · 250.00"))
            click(addItems)
            item(sandwich, label("250", "٢٥٠"))
            click(label("Add", "أضافة"))
            visible(sandwich)
            click(rice)
            val verb = label("Collect", "سداد")
            visible("$verb 150.00 EGP")
            runBlocking { assertEquals(sign * 40000, app.ledger.balance(key, Long.MAX_VALUE)) }
            click("$verb 150.00 EGP")
            visible(label("1 payment ▾", "دفعة واحدة ▾"))
            settle()
            runBlocking { assertEquals(sign * 25000, app.ledger.balance(key, Long.MAX_VALUE)) }
            val fare = label("Taxi", "تاكسي")
            runBlocking {
                val type = if (arabic) LoanType.BORROW else LoanType.LEND
                val second = CreateLoanData(
                    name = borrower,
                    amount = 104.0,
                    type = type,
                    color = com.ivy.wallet.ui.theme.Ivy,
                    icon = null,
                    account = bank,
                    note = fare,
                    dateTime = java.time.LocalDateTime.now().minusDays(1).withHour(12)
                )
                app.ledger.addFromIvy(second)
                app.ledger.addFromIvy(
                    second.copy(
                        amount = 600.0,
                        type = if (arabic) LoanType.LEND else LoanType.BORROW,
                        note = label("Books", "كتب"),
                        dateTime = second.dateTime.minusHours(2)
                    )
                )
            }
            assertTrue(nav.back())
            visible(borrower)
            visible(label("I owe", "عليّ"))
            visible(label("Owed to me", "لي"))
            settle()
            val cards = activity.window.decorView.rootForTests()!!.semanticsOwner.rootSemanticsNode.nodes()
                .count { it.config.getOrNull(SemanticsProperties.TestTag) == "loan_account" }
            assertEquals(1, cards)
            click(borrower)
            visible(fare)
            visible("104.00 EGP")
            visible("600.00 EGP")
            click(reason)
            val addRecord = label("Add record", "إضافة سجل")
            click(addRecord)
            visible("$verb 250.00 EGP")
            enterAmount("50")
            click("$verb 50.00 EGP")
            visible("50.00 / 250.00 EGP")
            settle()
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
            assertTrue(nav.back())
            val linked = label("Linked transaction", "المعاملة المرتبطة")
            val icon = waitFor(linked) {
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(linked) == true &&
                    it.config.getOrNull(SemanticsActions.OnClick)?.action != null
            }
            assertTrue(icon.config[SemanticsActions.OnClick].action!!.invoke())
            val photos = label("Photos & receipt", "الصور والفاتورة")
            visible(photos)
            click(photos)
            visible(label("Gallery", "الصور"))
            settle()
            click(addItems)
            val tea = label("Tea", "شاي")
            item(tea, "")
            fun priceField() = waitFor("Editable price") {
                it.config.getOrNull(SemanticsProperties.ImeAction) == androidx.compose.ui.text.input.ImeAction.Done &&
                    it.config.getOrNull(SemanticsActions.InsertTextAtCursor) != null
            }
            fun nextField() = waitFor("Item name") {
                it.config.getOrNull(SemanticsProperties.ImeAction) == androidx.compose.ui.text.input.ImeAction.Next
            }
            assertTrue(nextField().config[SemanticsActions.OnImeAction].action!!.invoke())
            settle()
            val digits = label("12.50", "١٢٫٥٠")
            digits.forEachIndexed { index, digit ->
                assertTrue(priceField().config[SemanticsActions.InsertTextAtCursor].action!!(AnnotatedString("$digit")))
                val expected = digits.take(index + 1)
                waitFor(expected) { it.config.getOrNull(SemanticsProperties.EditableText)?.text == expected }
            }
            visible(label("Total · 12.50 EGP", "الإجمالي · 12.50 EGP"))
            runBlocking { assertTrue(app.ledger.rows.list("receipt").isEmpty()) }
            val confirm = waitFor("Save item") {
                it.config.getOrNull(SemanticsProperties.TestTag) == "save_item"
            }
            assertTrue(confirm.config[SemanticsActions.OnClick].action!!.invoke())
            visible(tea)
            visible(label("Total · 12.50 EGP", "الإجمالي · 12.50 EGP"))
            settle()
            click(tea)
            click(label("Qty × 1", "العدد × 1"))
            val more = label("Increase quantity", "زيادة العدد")
            val increase = waitFor(more) {
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(more) == true &&
                    it.config.getOrNull(SemanticsActions.OnClick)?.action != null
            }
            assertTrue(increase.config[SemanticsActions.OnClick].action!!.invoke())
            visible(label("Qty × 2", "العدد × 2"))
            visible("2 × 12.50 = 25.00 EGP")
            visible(label("Total · 25.00 EGP", "الإجمالي · 25.00 EGP"))
            runBlocking {
                val receipt = app.ledger.rows.list("receipt").single().read<Receipt>()
                assertEquals(1250L, receipt.lines.single().amount)
            }
            val update = waitFor("Update item") {
                it.config.getOrNull(SemanticsProperties.TestTag) == "save_item"
            }
            assertTrue(update.config[SemanticsActions.OnClick].action!!.invoke())
            visible(label("Total · 25.00 EGP", "الإجمالي · 25.00 EGP"))
            settle()
            visible(tea)
            runBlocking {
                val receipt = app.ledger.rows.list("receipt").single().read<Receipt>()
                assertEquals(2, receipt.lines.single().quantity)
                assertEquals(0L, app.ledger.balance(key, Long.MAX_VALUE))
                val tx = app.ledger.rows.list("receipt").single().id
                val fruit = Line(label("Bananas", "موز"), 600, 3)
                app.ledger.save("receipt", tx, receipt.copy(lines = listOf(fruit), printedTotal = 30000))
            }
            visible(label("Left · 282.00", "المتبقي · 282.00"))
            click(label("Bananas", "موز"))
            settle()
            assertTrue(nextField().config[SemanticsActions.OnImeAction].action!!.invoke())
            settle()
            assertEquals("6", priceField().config[SemanticsProperties.EditableText].text)
            val zero = label("0", "٠")
            assertTrue(priceField().config[SemanticsActions.InsertTextAtCursor].action!!(AnnotatedString(zero)))
            visible("3 × 60.00 = 180.00 EGP")
            visible(label("Left · 120.00", "المتبقي · 120.00"))
            assertTrue(priceField().config[SemanticsActions.SetText].action!!(AnnotatedString(label("101", "١٠١"))))
            visible(label("Over · 3.00", "زيادة · 3.00"))
            assertTrue(priceField().config[SemanticsActions.SetText].action!!(AnnotatedString(label("100", "١٠٠"))))
            visible(label("Matched", "متطابق"))
            assertTrue(priceField().config[SemanticsActions.OnImeAction].action!!.invoke())
            visible(label("Bananas", "موز"))
            runBlocking {
                assertEquals(30000L, app.ledger.rows.list("receipt").single().read<Receipt>().lines.single().amount)
                assertEquals(0L, app.ledger.balance(key, Long.MAX_VALUE))
            }
        } else {
            click(label("Link SMS", "ربط الرسائل"))
            val field = waitFor("Sender") { it.config.getOrNull(SemanticsActions.SetText) != null }
            field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("Bank-EG"))
            click(label("Link Bank-EG", "ربط Bank-EG"))
            waitFor("Monitoring") {
                it.config.getOrNull(SemanticsProperties.Text)?.any { t ->
                    t.text == label("Watch new messages", "متابعة الرسائل الجديدة")
                } == true
            }
            val automatic = label("Automatic payments", "تسجيل الدفعات تلقائيًا")
            runBlocking { assertTrue(app.ledger.load<SenderLink>("link", "Bank-EG")!!.automatic) }
            click(automatic)
            waitFor("Manual review enabled") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == automatic } == true &&
                    node.config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.Off
            }
            runBlocking {
                assertEquals(key, app.ledger.load<SenderLink>("link", "Bank-EG")?.wallet)
                app.ledger.receive(
                    Notice("Bank-EG", label("Paid 30 EGP", "تم خصم ٣٠ جنيه"), System.currentTimeMillis())
                )
            }
            click(label("Review", "مراجعة"))
            click(label("Confirm & remember", "تأكيد وحفظ القالب"))
            waitFor("All reviewed") {
                it.config.getOrNull(SemanticsProperties.Text)?.any { t ->
                    t.text == label("All messages reviewed", "تمت مراجعة جميع الرسائل")
                } == true
            }
            runBlocking { assertEquals(-3000L, app.ledger.balance(key, Long.MAX_VALUE)) }
            runBlocking {
                app.ledger.receive(
                    Notice("Bank-EG", label("Paid 35 EGP", "تم خصم ٣٥ جنيه"), System.currentTimeMillis())
                )
                assertEquals(-3000L, app.ledger.balance(key, Long.MAX_VALUE))
            }
            click(label("Confirm", "تأكيد"))
            waitFor("Confirmed") {
                it.config.getOrNull(SemanticsProperties.Text)?.any { t ->
                    t.text == label("All messages reviewed", "تمت مراجعة جميع الرسائل")
                } == true
            }
            runBlocking { assertEquals(-6500L, app.ledger.balance(key, Long.MAX_VALUE)) }

            val monitor = label("Watch new messages", "متابعة الرسائل الجديدة")
            fun waitForToggle(text: String, enabled: Boolean) {
                waitFor(text) { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true &&
                        node.config.getOrNull(SemanticsProperties.ToggleableState) ==
                        if (enabled) ToggleableState.On else ToggleableState.Off
                }
            }
            click(monitor)
            waitForToggle(monitor, false)
            runBlocking { assertEquals(null, app.ledger.load<Long>("sender", "Bank-EG")) }
            click(monitor)
            waitForToggle(monitor, true)
            runBlocking { assertTrue(app.ledger.load<Long>("sender", "Bank-EG") != null) }

            click(automatic)
            waitForToggle(automatic, true)
            runBlocking {
                app.ledger.receive(
                    Notice("Bank-EG", label("Paid 40 EGP", "تم خصم ٤٠ جنيه"), System.currentTimeMillis())
                )
                assertEquals(-10500L, app.ledger.balance(key, Long.MAX_VALUE))
            }
            click(label("Paste SMS", "لصق رسالة"))
            val paste = waitFor("Paste message") {
                it.config.getOrNull(SemanticsProperties.TestTag) == "base_input" &&
                    it.config.getOrNull(SemanticsActions.SetText)?.action != null
            }
            val body = label("Paid 45 EGP", "تم خصم ٤٥ جنيه")
            assertTrue(paste.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(body)))
            click(label("Review", "مراجعة"))
            waitFor("Pasted payment") {
                it.config.getOrNull(SemanticsProperties.Text)?.any { t -> body in t.text } == true
            }
            runBlocking {
                val pasted = app.ledger.rows.list("sms").map { it.read<Notice>() }.single { it.body == body }
                assertEquals("Bank-EG", pasted.sender)
                assertEquals(key, pasted.wallet)
                assertEquals("review", pasted.status)
                assertEquals(-10500L, app.ledger.balance(key, Long.MAX_VALUE))
            }
            click(label("Edit template", "تعديل القالب"))
            waitFor("Real amount") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label("Amount · 45", "المبلغ · 45") } == true
            }
            val amount = waitFor("Price") {
                it.config.getOrNull(SemanticsProperties.EditableText)?.text == "45"
            }
            assertTrue(amount.config[SemanticsActions.SetText].action!!(AnnotatedString(label("67.50", "٦٧٫٥٠"))))
            waitFor("Adjusted preview") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { "67.50 EGP" in it.text } == true
            }
            click(label("Apply once", "تطبيق مرة واحدة"))
            waitFor("Correction saved") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == automatic } == true
            }
            runBlocking {
                assertEquals(-17250L, app.ledger.balance(key, Long.MAX_VALUE))
                assertEquals(1, app.ledger.rows.list("rule").size)
            }
            click(label("Saved rules · 1", "القوالب المحفوظة · 1"))
            click(label("Expense · Bank card", "مصروف · Bank card"))
            val templateAmount = label("Amount · 30", "المبلغ · 30")
            waitFor("Saved sample") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == templateAmount } == true
            }
            click(templateAmount)
            click(label("Amount", "المبلغ"))
            click(label("Save rule", "حفظ القالب"))
            waitFor("Back to sender") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == automatic } == true
            }
            val auth = Notice("Bank-EG", "OTP 112233 for purchase of EGP 81", System.currentTimeMillis())
            runBlocking { app.ledger.receive(auth) }
            app.paymentReview.value = auth.key
            val pay = label("Yes, I paid", "نعم، دفعت")
            waitFor("Payment question") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == pay } == true
            }
            click(pay)
            waitFor("Back to sender after confirmation") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == automatic } == true
            }
            runBlocking {
                assertEquals(-25350L, app.ledger.balance(key, Long.MAX_VALUE))
                assertEquals("posted", app.ledger.load<Notice>("sms", auth.key)?.status)
                assertEquals(1, app.ledger.rows.list("rule").size)
            }
        }
        controller.pause().stop().destroy()
        recomposer.cancel()
        scope.cancel()
    }
}
