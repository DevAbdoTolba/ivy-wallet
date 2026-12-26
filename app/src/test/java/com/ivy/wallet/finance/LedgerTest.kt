package com.ivy.wallet.finance

import android.app.Application
import androidx.room.Room
import com.ivy.base.legacy.Theme
import androidx.compose.ui.graphics.Color
import com.ivy.data.db.entity.LoanRecordEntity
import com.ivy.legacy.datamodel.temp.toLegacyDomain
import com.ivy.wallet.domain.deprecated.logic.model.CreateLoanData
import java.time.LocalDateTime
import java.time.Instant
import com.ivy.data.db.IvyRoomDatabase
import com.ivy.data.db.entity.AccountEntity
import com.ivy.data.db.entity.SettingsEntity
import com.ivy.data.model.LoanType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, manifest = Config.NONE)
class LedgerTest {
    private lateinit var ledger: Ledger
    private val db get() = ledger.db
    private val wallet = id()
    private val other = id()
    private val who = Person("علي")
    private val now = System.currentTimeMillis()

    @Before fun setup() = runBlocking {
        ledger = Ledger(
            Room.inMemoryDatabaseBuilder(
                RuntimeEnvironment.getApplication(),
                IvyRoomDatabase::class.java
            ).allowMainThreadQueries().build()
        )
        db.writeSettingsDao.save(SettingsEntity(Theme.LIGHT, "EGP", 0.0, "test"))
        db.writeAccountDao.save(AccountEntity("Wallet", "EGP", 0, id = wallet.uuid()))
        db.writeAccountDao.save(AccountEntity("Cash", "EGP", 0, id = other.uuid()))
        ledger.save("person", who.id, who)
    }

    @After fun close() { db.close() }

    @Test fun bilingualReceiptWalkthroughPreservesCashAndRemainingDebt() = runBlocking {
        val messages = listOf(
            "Paid 120.00 EGP. Fee 2.00 EGP. Balance 878.00 EGP." to
                "Paid {amount} EGP. Fee {fee} EGP. Balance {balance} EGP.",
            "تم خصم ١٢٠٫٠٠ جنيه. رسوم ٢٫٠٠ جنيه. الرصيد ٨٧٨٫٠٠ جنيه." to
                "تم خصم {amount} جنيه. رسوم {fee} جنيه. الرصيد {balance} جنيه."
        )
        for ((index, example) in messages.withIndex()) {
            val account = listOf(wallet, other)[index]
            val rule = Rule("Demo", example.second, Kind.EXPENSE, account, trustedBalance = true)
            val message = Notice("Demo", example.first, now)
            ledger.post(account, 100000, "Opening", java.time.Instant.ofEpochMilli(now - 1000))
            ledger.receive(message, rule)
            val debits = requireNotNull(ledger.load<Notice>("sms", message.key)).transactions
            assertEquals(2, debits.size)
            assertEquals(87800L, ledger.balance(account, Long.MAX_VALUE))
            assertNull(ledger.load<Checkpoint>("check", message.key))
            val bill = Bill(
                "Dinner",
                account,
                "EGP",
                people = listOf(ME, who.id),
                items = listOf(Line("Dinner", 12000)),
                paid = listOf(Movement(ME, SHOP, 12000, debits.first()), Movement(who.id, ME, 4000))
            )
            ledger.update(bill)
            ledger.close(requireNotNull(ledger.load<Bill>("bill", bill.id)))
            assertEquals(91800L, ledger.balance(account, Long.MAX_VALUE))
            val loan = db.loanDao.findAll().single { it.accountId.toString() == account }
            assertEquals(2000L, loan.amount.units("EGP"))
            val key = loan.id.toString()
            val item = requireNotNull(ledger.load<Debt>("debt", key)).parts.single()
            ledger.pay(account, who.id, listOf(Allocation(key, item.id, 500)))
            assertEquals(92300L, ledger.balance(account, Long.MAX_VALUE))
            assertEquals(1500L, remaining(loan, db.loanRecordDao.findAllByLoanId(loan.id), "EGP"))
        }
    }

    @Test fun onePaymentMultipleLoansAndRollback() = runBlocking {
        val a = Part("Books", 90000)
        val b = Part("Food", 10000)
        val x = ledger.createLoan(who.id, wallet, a.title, listOf(a), true)
        val y = ledger.createLoan(who.id, wallet, b.title, listOf(b), true)
        val tx = ledger.post(wallet, 15000, "Bank")
        val amounts = listOf(Allocation(x, a.id, 5000), Allocation(y, b.id, 10000))
        ledger.pay(wallet, who.id, amounts, tx)
        assertEquals(3, db.transactionDao.findAll().size)
        assertEquals(2, db.loanRecordDao.findAll().size)
        assertEquals(-85000L, ledger.balance(wallet, Long.MAX_VALUE))
        assertTrue(runCatching { ledger.pay(wallet, who.id, amounts, tx) }.isFailure)
        assertTrue(
            runCatching { ledger.pay(wallet, who.id, listOf(Allocation(x, a.id, 95000)), replacing = tx) }.isFailure
        )
        assertEquals(2, db.loanRecordDao.findAll().size)
        ledger.undo(tx)
        assertTrue(db.loanRecordDao.findAll().isEmpty())
        assertEquals(3, db.transactionDao.findAll().size)
    }

    private suspend fun newLoan(name: String, amount: Double, account: String = wallet) = CreateLoanData(
        name = name,
        amount = amount,
        type = LoanType.BORROW,
        color = Color.Blue,
        icon = null,
        account = requireNotNull(db.accountDao.findById(account.uuid())).toLegacyDomain(),
        note = null,
        dateTime = LocalDateTime.now()
    )

    private suspend fun cards(): List<LoanBook> {
        val rows = ledger.rows.all()
        return loanBooks(db.loanDao.findAll(), db.loanRecordDao.findAll(), rows.of("debt"), rows.of("person")) { "EGP" }
    }

    @Test fun optionalPurposeAndPersonAreSavedAtomically() = runBlocking {
        val loan = newLoan("Mona", 900.50)
        assertTrue(runCatching { ledger.addFromIvy(loan.copy(amount = 0.001)) }.isFailure)
        assertEquals(listOf(who), ledger.rows.list("person").map { it.read<Person>() })
        val key = ledger.addFromIvy(loan).toString()
        val debt = requireNotNull(ledger.load<Debt>("debt", key))
        assertEquals("Mona", ledger.load<Person>("person", debt.person)?.name)
        assertEquals("Mona", db.loanDao.findAll().single().name)
        assertEquals("٩٠٠٫٥٠".minor("EGP"), debt.parts.single().amount)
        assertEquals(0L, ledger.balance(wallet, Long.MAX_VALUE))
    }

    @Test fun olderOverpaymentsCannotOffsetAnotherLoanCurrencyOrDirection() = runBlocking {
        val loan = newLoan("  Mona  ", 400.0)
        val first = ledger.addFromIvy(loan)
        db.writeLoanRecordDao.save(LoanRecordEntity(first, 1500.0, dateTime = Instant.now()))
        ledger.addFromIvy(loan.copy(name = "mona", amount = 30.0))
        ledger.addFromIvy(loan.copy(type = LoanType.LEND))
        db.writeAccountDao.save(AccountEntity("Euro", "EUR", 0, id = other.uuid()))
        ledger.addFromIvy(newLoan("Mona", 10.0, other))
        val list = cards()
        assertEquals(3, list.size)
        assertEquals(1, list.map { it.key.person }.distinct().size)
        assertEquals(3000L, list.single { it.loans.size == 2 }.left)
        assertEquals(setOf("30.00 EGP", "10.00 EUR"), list.outstanding(LoanType.BORROW).split(" · ").toSet())
        assertEquals("400.00 EGP", list.outstanding(LoanType.LEND))
    }

    @Test fun splitPreservesTheLoanAndCannotEraseMoneyAlreadyPaid() = runBlocking {
        val key = ledger.addFromIvy(newLoan("مازن", 400.0).copy(createLoanTransaction = true)).toString()
        suspend fun current() = requireNotNull(ledger.load<Debt>("debt", key))
        val before = current()
        val rice = Part("رز", 15000)
        val sandwich = Part("سندوتش", 25000)
        assertTrue(runCatching { ledger.saveItems(key, before, listOf(sandwich)) }.isFailure)
        ledger.saveItems(key, before, listOf(rice, sandwich))
        assertTrue(runCatching { ledger.saveItems(key, before, before.parts) }.isFailure)
        ledger.pay(wallet, before.person, listOf(Allocation(key, rice.id, 15000)))
        assertEquals(0.375, cards().single().display().percentPaid, 0.0001)
        assertEquals(25000L, ledger.balance(wallet, Long.MAX_VALUE))
        val saved = current()
        assertTrue(saved.itemized)
        assertTrue(runCatching { ledger.saveItems(key, saved, before.parts) }.isFailure)
        assertTrue(runCatching { ledger.deleteUnpaidLoan(key, saved) }.isFailure)
        assertEquals(saved, current())
        assertEquals(25000L, cards().single().left)
    }

    @Test fun deletingOneUnpaidLoanKeepsWalletAndOtherLoans() = runBlocking {
        val loan = newLoan("Salma", 80.0)
        val first = ledger.addFromIvy(loan.copy(createLoanTransaction = true))
        ledger.addFromIvy(loan)
        val key = first.toString()
        ledger.deleteUnpaidLoan(key, requireNotNull(ledger.load<Debt>("debt", key)))
        assertEquals(8000L, ledger.balance(wallet, Long.MAX_VALUE))
        assertTrue(ledger.rows.list("used").isEmpty())
        assertEquals(8000L, cards().single().left)
        assertNull(ledger.load<Debt>("debt", key))
    }

    @Test fun personShowsBothBalancesAndEachTransactionOnlyOnce() = runBlocking {
        val data = newLoan("Mazen", 300.0).copy(type = LoanType.LEND, note = "Lunch")
        val first = ledger.addFromIvy(data)
        val second = ledger.addFromIvy(data.copy(amount = 60.0, note = "Taxi"))
        ledger.addFromIvy(data.copy(type = LoanType.BORROW, amount = 600.0, note = "Books"))
        val bank = ledger.post(wallet, -30000, "SMS")
        ledger.linkAdvance(first, bank)
        assertTrue(runCatching { ledger.linkAdvance(first, bank) }.isFailure)
        assertTrue(runCatching { ledger.linkAdvance(second, bank) }.isFailure)
        val debts = ledger.rows.all().of<Debt>("debt")
        val person = debts.getValue(first.toString()).person
        val payment = ledger.post(wallet, 600, "Payment")
        val parts = listOf(first, second).map {
            val key = it.toString()
            Allocation(key, debts.getValue(key).parts.single().id, 300)
        }
        ledger.pay(wallet, person, parts, payment)
        val account = cards().accountsByPerson().single()
        val lent = account.books.single { it.collect }
        assertEquals(35400L, lent.left)
        assertEquals(60000L, account.books.single { !it.collect }.left)
        assertEquals(29700L, lent.singleLoan(first).left)
        assertEquals(5700L, lent.singleLoan(second).left)
        val history = account.activity(
            debts,
            ledger.rows.all().of<Payment>("payment").values,
            mapOf(first.toString() to bank)
        )
        assertEquals(4, history.size)
        assertEquals(600L, history.single { it.transaction == payment }.amount)
        assertEquals("Lunch", history.single { it.transaction == bank }.reason)
        assertEquals(-29400L, ledger.balance(wallet, Long.MAX_VALUE))
    }

    @Test fun oneItemCanBeSavedWithoutListingTheEntireLoan() = runBlocking {
        val key = ledger.addFromIvy(newLoan("منى", 500.0)).toString()
        suspend fun debt() = requireNotNull(ledger.load<Debt>("debt", key))
        val before = debt()
        val (items, rest) = ItemBudget(before, emptyMap(), null, "منى").update("كتب", 42000)
        ledger.saveItems(key, before, items, rest)
        val partial = debt()
        assertEquals(8000L, partial.unassigned()?.amount)
        assertEquals(50000L, cards().single().left)
        ledger.pay(wallet, partial.person, listOf(Allocation(key, items.first().id, 10000)))
        val paid = mapOf(items.first().id to 10000L)
        val edit = ItemBudget(partial, paid, items.first(), "منى")
        assertTrue(runCatching { edit.update("كتب", 9999) }.isFailure)
        val next = ItemBudget(partial, paid, null, "منى")
        assertTrue(runCatching { next.update("غداء", 8001) }.isFailure)
        val (full, unused) = next.update("غداء", 8000)
        ledger.saveItems(key, partial, full, unused)
        val complete = debt()
        assertNull(complete.unassigned())
        val (smaller, remainder) = ItemBudget(complete, paid, full.first(), "منى").update("كتب", 40000)
        ledger.saveItems(key, complete, smaller, remainder)
        assertEquals("منى", debt().unassigned()?.title)
        ledger.updateLoanTitle(cards().single().first, "الدراسة", "الدراسة")
        assertEquals("الدراسة", debt().unassigned()?.title)
        assertEquals("كتب", debt().parts.first().title)
        assertEquals(items.first().id, debt().parts.first().id)
        assertEquals(40000L, cards().single().left)
    }

    @Test fun simplePaymentsRespectOrderCurrencyAndDirection() = runBlocking {
        val books = Part("Books", 5000)
        val lunch = Part("Lunch", 3500)
        val fare = Part("Fare", 6000)
        val first = ledger.createLoan(who.id, wallet, "School", listOf(books, lunch), true)
        val second = ledger.createLoan(who.id, wallet, "Taxi", listOf(fare), true)
        ledger.createLoan(who.id, wallet, "Loan", listOf(Part("Other", 300)), false)
        db.writeAccountDao.save(AccountEntity("Euro", "EUR", 0, id = other.uuid()))
        ledger.createLoan(who.id, other, "Euro", listOf(Part("Euro", 1000)), true)
        val group = LoanBalance(LoanType.LEND, "EGP")
        suspend fun open(replacing: String? = null) = openItems(
            who.id,
            db.loanDao.findAll().reversed(),
            ledger.rows.all().of("debt"),
            ledger.rows.all().of<Payment>("payment").values,
            replacing
        )
        assertEquals(3, open().size)
        val items = open().getValue(group)
        val split = items.distribute(9000)
        assertEquals(listOf(first, first, second), split.map { it.loan })
        assertEquals(listOf(5000L, 3500L, 500L), split.map { it.amount })
        assertTrue(items.distribute(14501).isEmpty())
        assertTrue(items.manualSplit(mapOf(fare.id to "61"), "EGP").isEmpty())
        val tx = ledger.post(wallet, 9000, "SMS")
        ledger.pay(wallet, who.id, split, tx)
        assertEquals(5500L, open().getValue(group).single().left)
        val custom = open(tx).getValue(group).manualSplit(
            mapOf(
                fare.id to "٦٠",
                books.id to "30.00"
            ),
            "EGP"
        )
        ledger.pay(wallet, who.id, custom, tx, tx)
        assertEquals(listOf(2000L, 3500L), open().getValue(group).map { it.left })
        assertEquals(5, db.transactionDao.findAll().size)
    }

    @Test fun groupClosureIsAtomicAndIdempotent() = runBlocking {
        val bill = Bill(
            "Lunch",
            wallet,
            "EGP",
            people = listOf(ME, who.id),
            items = listOf(Line("Lunch", 90000)),
            paid = listOf(Movement(ME, SHOP, 90000))
        )
        ledger.update(bill)
        val saved = requireNotNull(ledger.load<Bill>("bill", bill.id))
        ledger.close(saved)
        assertEquals(450.0, db.loanDao.findAll().single().amount, 0.0)
        assertTrue(runCatching { ledger.close(saved) }.isFailure)
        assertEquals(-90000L, ledger.balance(wallet, Long.MAX_VALUE))
        val closed = requireNotNull(ledger.load<Bill>("bill", bill.id))
        assertTrue(closed.closed)
        assertNotNull(closed.paid.single().tx)
    }

    @Test fun settledShareDoesNotDuplicateSms() = runBlocking {
        val tx = ledger.post(wallet, 45000, "Payment")
        val bill = Bill(
            "Lunch",
            wallet,
            "EGP",
            people = listOf(ME, who.id),
            items = listOf(Line("Lunch", 90000)),
            paid = listOf(
                Movement(ME, SHOP, 90000),
                Movement(who.id, ME, 45000, tx)
            )
        )
        ledger.update(bill)
        ledger.close(requireNotNull(ledger.load<Bill>("bill", bill.id)))
        assertTrue(db.loanDao.findAll().isEmpty())
        assertEquals(-45000L, ledger.balance(wallet, Long.MAX_VALUE))
        assertEquals(2, db.transactionDao.findAll().size)
        assertEquals("0.0", db.finance.get("reported", tx)?.body)
        assertTrue(db.finance.list("reported").any { it.body == "450.0" })
    }

    @Test fun balanceCheckFeeAndHistory() = runBlocking {
        val rule =
            Rule("Bank", "Paid {amount} balance {balance} ref {ref}", Kind.EXPENSE, wallet, trustedBalance = true)
        val fee = Rule("Bank", "Fee {fee} ref {ref}", Kind.FEE, wallet)
        ledger.save("rule", rule.id, rule)
        ledger.save("rule", fee.id, fee)
        ledger.post(wallet, 100000, "Opening", java.time.Instant.ofEpochMilli(now - 2000))
        val first = Notice("Bank", "Paid 100 balance 899 ref 1", now)
        ledger.receive(first)
        ledger.receive(first.copy(historical = true))
        assertEquals(2, db.transactionDao.findAll().size)
        val check = requireNotNull(ledger.load<Checkpoint>("check", first.key))
        assertEquals("pending", check.state)
        ledger.calibrate(check, true)
        assertEquals(89900L, ledger.balance(wallet, Long.MAX_VALUE))
        ledger.receive(Notice("Bank", "Fee 1 ref 1", now + 1))
        assertEquals(89900L, ledger.balance(wallet, Long.MAX_VALUE))
        ledger.receive(Notice("Bank", "Paid 50 balance 847 ref 2", now + 2))
        assertEquals(84700L, ledger.balance(wallet, Long.MAX_VALUE))
        assertEquals(1, db.finance.list("week").size)
    }

    @Test fun transferMirrorAndBackupRoundTrip() = runBlocking {
        val r = Rule("A", "Sent {amount} id {ref}", Kind.TRANSFER, wallet, other)
        val alias = Rule("B", "Received {amount} id {ref}", Kind.INCOME, other)
        ledger.receive(Notice("A", "Sent 47 id ABC", now), r)
        ledger.receive(Notice("B", "Received 47 id ABC", now + 10), alias)
        assertEquals(1, db.transactionDao.findAll().size)
        assertEquals(-4700L, ledger.balance(wallet, Long.MAX_VALUE))
        assertEquals(4700L, ledger.balance(other, Long.MAX_VALUE))
        val snapshot = db.snapshot(RuntimeEnvironment.getApplication(), true)
        db.finance.clear()
        db.writeTransactionDao.deleteAll()
        db.replace(codec.decodeFromString<Snapshot>(codec.encodeToString(snapshot)))
        assertEquals(2, db.finance.list("sms").size)
        assertEquals(4700L, ledger.balance(other, Long.MAX_VALUE))
    }

    @Test fun conflictingSenderVariantsRequireOneConfirmedWallet() = runBlocking {
        val bank = "Bank-AlAhly"
        val variant = "\u200fBANK\u2011ALAHLY"
        assertEquals(listOf(bank, "Bank"), listOf(bank, variant, " $bank ", "Bank").senderChoices())
        ledger.connect(bank, wallet, true, now)
        val past = Notice(bank, "Paid 10 EGP", now)
        ledger.queue(past)
        ledger.post(wallet, -1000, bank)
        // Simulate a backup from a version that accepted both raw sender strings.
        ledger.save("link", variant, SenderLink(other, automatic = true))
        ledger.save("sender", variant, now)
        ledger.save("scan", variant, now)
        assertEquals(0, smsStatus(ledger.rows.all())[wallet]?.watching)
        assertEquals(0, smsStatus(ledger.rows.all())[other]?.watching)
        assertTrue(runCatching { ledger.connect(variant, other, true) }.isFailure)
        ledger.connect(variant, other, true, now + 1, confirmMove = true)
        assertEquals(1, ledger.rows.list("link").size)
        assertEquals(SenderLink(other), ledger.load<SenderLink>("link", variant))
        assertEquals(variant, ledger.rows.list("sender").single().id)
        assertNull(ledger.load<Long>("scan", variant))
        assertEquals(wallet, ledger.load<Notice>("sms", past.key)?.wallet)
        val next = past.copy(at = now + 2)
        ledger.queue(next)
        assertEquals(other, ledger.load<Notice>("sms", next.key)?.wallet)
        assertEquals("review", ledger.load<Notice>("sms", next.key)?.status)
        assertEquals(-1000L, ledger.balance(wallet, Long.MAX_VALUE))
        assertEquals(0L, ledger.balance(other, Long.MAX_VALUE))
    }

    @Test fun explicitReviewRequiresApprovalThenPostsOnlyToItsWallet() = runBlocking {
        ledger.connect("Bank", other, true, now)
        ledger.save("link", "Bank", SenderLink(other, automatic = false))
        val rule = Rule("Bank", "Paid {amount} EGP", Kind.EXPENSE, other)
        ledger.save("rule", rule.id, rule)
        val first = Notice("Bank", "Paid 35 EGP", now)
        ledger.receive(first)
        val draft = requireNotNull(ledger.load<Notice>("sms", first.key))
        assertEquals("confirm", draft.reason)
        assertEquals(other, draft.wallet)
        assertEquals(1, smsStatus(ledger.rows.all())[other]?.pending)
        assertEquals(0L, ledger.balance(other, Long.MAX_VALUE))
        ledger.receive(draft, rule)
        ledger.receive(draft, rule)
        assertEquals(-3500L, ledger.balance(other, Long.MAX_VALUE))
        assertEquals(0, smsStatus(ledger.rows.all())[other]?.pending)
        ledger.save("link", "Bank", SenderLink(other, automatic = true))
        ledger.receive(first.copy(body = "Paid 42 EGP", at = now + 100))
        assertEquals(-7700L, ledger.balance(other, Long.MAX_VALUE))
        ledger.connect("Bank", wallet, true, now + 500)
        ledger.save("link", "Bank", SenderLink(wallet, automatic = false))
        val third = first.copy(body = "Paid 99 EGP", at = now + 600)
        ledger.receive(third)
        val pending = requireNotNull(ledger.load<Notice>("sms", third.key))
        assertEquals(wallet, pending.wallet)
        assertEquals("review", pending.status)
        assertTrue(runCatching { ledger.receive(pending, rule) }.isFailure)
        assertEquals(0L, ledger.balance(wallet, Long.MAX_VALUE))
        assertEquals(-7700L, ledger.balance(other, Long.MAX_VALUE))
        ledger.ignore(pending)
        assertEquals("ignored", ledger.load<Notice>("sms", third.key)?.status)
    }

    @Test fun movingSenderKeepsPendingApprovalWithOriginalWallet() = runBlocking {
        ledger.connect("Bank", wallet, true, now)
        ledger.save("link", "Bank", SenderLink(wallet, automatic = false))
        val expense = Rule("Bank", "Paid {amount} EGP", Kind.EXPENSE, wallet)
        ledger.save("rule", expense.id, expense)
        val message = Notice("Bank", "Paid 60 EGP", now + 1)
        ledger.receive(message)
        val pending = requireNotNull(ledger.load<Notice>("sms", message.key))
        ledger.connect("Bank", other, true, now + 2)
        assertEquals(1, smsStatus(ledger.rows.all())[wallet]?.pending)
        assertEquals(0, smsStatus(ledger.rows.all())[other]?.pending)
        ledger.receive(pending, retry = true)
        assertTrue(runCatching { ledger.receive(pending, expense.copy(wallet = other)) }.isFailure)
        assertEquals(0L, ledger.balance(wallet, Long.MAX_VALUE))
        ledger.receive(pending, expense)
        assertEquals(-6000L, ledger.balance(wallet, Long.MAX_VALUE))
        assertEquals(0L, ledger.balance(other, Long.MAX_VALUE))
    }

    @Test fun pauseResumeHistoryAndUnlinkLeaveBalancesAlone() = runBlocking {
        ledger.connect("Bank-A", wallet, true, now)
        ledger.connect("Bank-B", wallet, true, now)
        ledger.connect("Bank-A", wallet, false)
        assertNull(ledger.load<Long>("sender", "Bank-A"))
        assertEquals(1, smsStatus(ledger.rows.all())[wallet]?.watching)
        ledger.connect("Bank-A", wallet, true, now + 3000)
        assertEquals(now + 3000, ledger.load<Long>("sender", "Bank-A"))
        val old = Notice("Bank-A", "تم خصم ١٢ جنيه", now - 3000, true)
        ledger.queue(old)
        ledger.queue(old)
        assertEquals(1, ledger.rows.list("sms").size)
        val saved = db.snapshot(RuntimeEnvironment.getApplication(), false)
        ledger.disconnect("Bank-A")
        assertNull(ledger.load<SenderLink>("link", "Bank-A"))
        assertNotNull(ledger.load<Notice>("sms", old.key))
        db.replace(saved)
        assertEquals(wallet, ledger.load<SenderLink>("link", "Bank-A")?.wallet)
        assertEquals(0L, ledger.balance(wallet, Long.MAX_VALUE))
    }
    @Test fun clearArabicTransfersVaryNameReferenceTimeAndAmountWithoutReview() = runBlocking {
        ledger.connect("Bank", wallet, true, now)
        val one = Notice("Bank", "تم إضافة تحويل لحظي لبطاقتكم مسبقة الدفع بمبلغ 223.00 جم من Ali Karim رقم مرجعي 12345 يوم 16-12 الساعة 17:20 للمزيد اتصل ب 19623", now)
        val two = one.copy(body = one.body.replace("Ali Karim", "أحمد محمد علي").replace("12345", "76543")
            .replace("223.00", "٥١٫٢٥").replace("16-12", "20-12").replace("17:20", "14:18"), at = now + 1000)
        ledger.receive(one)
        ledger.receive(two)
        ledger.receive(two.copy(historical = true))
        val rule = ledger.rows.list("rule").single().read<Rule>()
        assertEquals("أحمد محمد علي", rule.parse(two.body, "EGP")?.merchant)
        assertEquals("76543", rule.parse(two.body, "EGP")?.reference)
        assertEquals(27425L, ledger.balance(wallet, Long.MAX_VALUE))
        assertEquals(0, smsStatus(ledger.rows.all())[wallet]?.pending)
    }

    @Test fun automaticImportRejectsUncertainCurrencyDeclinesAndDuplicates() = runBlocking {
        ledger.connect("Bank", wallet, true, now)
        val payment = Notice("Bank", "Paid 50 EGP. Fee 1 EGP.", now, historical = true)
        ledger.receive(payment)
        for (text in listOf("Paid 50 EGP. Fee 1 EGP.", "Paid 30 USD", "Paid 12 EGP 400 EGP",
            "لم يتم خصم ١١ جنيه", "Payment pending 123 EGP", "Paid 80 EGP declined", "Balance 933 EGP")) {
            val next = payment.copy(body = text, at = now + 1)
            ledger.receive(next)
            assertEquals(text, "review", ledger.load<Notice>("sms", next.key)?.status)
        }
        assertEquals(-5100L, ledger.balance(wallet, Long.MAX_VALUE))
    }

    @Test fun codesCannotPostOrBecomeTemplatesAndOnlyPendingPaymentsRemind() = runBlocking {
        ledger.connect("Bank", wallet, true, now)
        val raw = Notice("Bank", "هذا الكود سرى 234567 يرجى عدم مشاركته مع أي شخص وهو مخصص لعملية الشراء بمبلغ EGP 321.50 عند التاجر Example", now)
        val bad = Rule("Bank", raw.body.replace("321.50", "{amount}"), Kind.EXPENSE, wallet)
        ledger.save("rule", bad.id, bad)
        ledger.receive(raw)
        ledger.upgradeMessages()
        val pending = requireNotNull(ledger.load<Notice>("sms", raw.key))
        assertTrue(pending.authorization)
        assertEquals(32150L, pending.authorizationAmount("EGP"))
        assertTrue(ledger.rows.all().none { "234567" in it.body })
        assertEquals(0L, ledger.balance(wallet, Long.MAX_VALUE))
        assertEquals(false, ledger.needsReminder(raw.key, now + 179999))
        assertTrue(ledger.needsReminder(raw.key, now + 180000))
        assertNull(pending.copy(historical = true).reminderDelay(now))
        assertEquals(false, ledger.needsReminder(raw.key, now + PAYMENT_WINDOW + 1))
        ledger.ignore(pending)
        assertEquals(false, ledger.needsReminder(raw.key, now + 180000))
        assertEquals(0L, ledger.balance(wallet, Long.MAX_VALUE))
    }

    @Test fun paymentConfirmationSuppressesReminderAndLaterDebitCannotDoubleCharge() = runBlocking {
        ledger.connect("Bank", wallet, true, now)
        val raw = Notice("Bank", "Your OTP is 221144 for purchase of 45 EGP", now)
        ledger.receive(raw)
        val pending = requireNotNull(ledger.load<Notice>("sms", raw.key))
        val rule = Rule("Bank", "", Kind.EXPENSE, wallet)
        val corrected = Parsed(4500L, 0, null, "", "Shop", "")
        ledger.receive(pending, rule, corrected = corrected)
        ledger.receive(pending, rule, corrected = corrected)
        assertEquals(false, ledger.needsReminder(raw.key, now + REMINDER_DELAY))
        ledger.receive(Notice("Bank", "Paid 45 EGP", now + 240000))
        assertEquals(-4500L, ledger.balance(wallet, Long.MAX_VALUE))
        assertTrue(ledger.rows.list("rule").isEmpty())
    }

    @Test fun completedDebitResolvesUniquePendingAuthorization() = runBlocking {
        ledger.connect("Bank", wallet, true, now)
        val msg = Notice("Bank", "OTP 222333 for payment of EGP 55", now)
        ledger.receive(msg)
        ledger.receive(Notice("Bank", "Paid 55 EGP", now + 10000))
        assertEquals("linked", ledger.load<Notice>("sms", msg.key)?.status)
        assertEquals(false, ledger.needsReminder(msg.key, now + REMINDER_DELAY))
        assertEquals(-5500L, ledger.balance(wallet, Long.MAX_VALUE))
    }

    @Test fun upgradeAutoProcessesEligibleBacklogAndHonorsNewReviewPreference() = runBlocking {
        ledger.connect("Bank", wallet, true, now)
        val legacy = codec.decodeFromString<SenderLink>("""{"wallet":"$wallet","automatic":false}""")
        assertTrue(legacy.automatic)
        ledger.save("link", "Bank", legacy)
        val pending = Notice("Bank", "Paid 100 EGP", now, wallet = wallet, reason = "confirm")
        val undone = pending.copy(body = "Paid 200 EGP", reason = "undone")
        val old = pending.copy(body = "Received 40 EGP", historical = true, reason = "")
        listOf(pending, old, undone).forEach { ledger.save("sms", it.key, it) }
        ledger.upgradeMessages()
        ledger.upgradeMessages()
        assertEquals(-6000L, ledger.balance(wallet, Long.MAX_VALUE))
        assertEquals("review", ledger.load<Notice>("sms", undone.key)?.status)
        ledger.save("link", "Bank", SenderLink(wallet, automatic = false))
        assertEquals(false, ledger.load<SenderLink>("link", "Bank")?.automatic)
        ledger.receive(Notice("Bank", "Paid 150 EGP", now + 10))
        assertEquals(-6000L, ledger.balance(wallet, Long.MAX_VALUE))
    }

    @Test fun newTemplateAutomaticallyHandlesPendingUnknownFormats() = runBlocking {
        ledger.connect("Store", wallet, true, now)
        val msg = Notice("Store", "Done EGP 50 at West", now)
        ledger.receive(msg)
        assertEquals("unknown", ledger.load<Notice>("sms", msg.key)?.reason)
        val draft = Rule("Store", "Done EGP {amount} at {merchant}", Kind.EXPENSE, wallet)
        ledger.save("rule", draft.id, draft)
        ledger.retryPending("Store")
        ledger.retryPending("Store")
        assertEquals(-5000L, ledger.balance(wallet, Long.MAX_VALUE))
    }
}
