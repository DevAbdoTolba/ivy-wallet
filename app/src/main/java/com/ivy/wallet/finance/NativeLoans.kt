package com.ivy.wallet.finance

import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.withTransaction
import com.ivy.data.model.LoanType
import com.ivy.legacy.datamodel.temp.toLegacyDomain
import com.ivy.loans.loan.LoanItem
import com.ivy.loans.loan.LoanScreenEvent
import com.ivy.loans.loan.LoanScreenState
import com.ivy.loans.loan.LoanViewModel
import com.ivy.loans.loan.LoansContent
import com.ivy.loans.loan.data.DisplayLoanRecord
import com.ivy.loans.loandetails.LoanDetailsContent
import com.ivy.loans.loandetails.LoanDetailsScreenState
import com.ivy.loans.loandetails.events.DeleteLoanModalEvent
import com.ivy.loans.loandetails.events.LoanDetailsScreenEvent
import com.ivy.loans.loandetails.events.LoanRecordModalEvent
import com.ivy.navigation.LoanAccountScreen
import com.ivy.navigation.LoanDetailsScreen
import com.ivy.navigation.navigation
import com.ivy.ui.LocalLedgerRevision
import kotlinx.collections.immutable.toImmutableList
import java.time.Instant
import com.ivy.loans.loandetails.LoanDetailsScreen as OriginalLoanDetails

internal val LocalLoanPanel = staticCompositionLocalOf<Panel> { error("Missing wallet data") }

@Composable
internal fun Panel.books(): List<LoanBook> {
    LaunchedEffect(this, LocalLedgerRevision.current) { refresh() }
    return remember(loans, records, debts, people, accounts, base) {
        loanBooks(loans, records, debts, people, ::code)
    }
}

@Composable
internal fun BoxWithConstraintsScope.WalletLoans() {
    val model: LoanViewModel = viewModel()
    WalletLoanList(model.editorState(), model::onEvent)
}

@Composable
internal fun BoxWithConstraintsScope.WalletLoanList(state: LoanScreenState, dispatch: (LoanScreenEvent) -> Unit) {
    val panel = LocalLoanPanel.current
    val nav = navigation()
    val books = panel.books()
    if (!panel.ready) return
    val accounts = remember(books) { books.accountsByPerson().associateBy { it.anchor } }
    val cards = remember(accounts) {
        accounts.values.partition { it.open }.let { (pending, completed) ->
            pending.map { it.books.first().display() }.toImmutableList() to
                completed.map { it.books.first().display() }.toImmutableList()
        }
    }
    LoansContent(
        state = state.copy(
            pendingLoans = cards.first,
            completedLoans = cards.second,
            totalOweAmount = books.outstanding(LoanType.BORROW),
            totalOwedAmount = books.outstanding(LoanType.LEND),
            loanModalData = state.loanModalData?.copy(createLoanTransaction = true)
        ),
        personNames = panel.people.values.map { it.name }.sorted(),
        accountCard = { display ->
            val account = accounts.getValue(display.loan.id)
            val person = account.person
            if (person == null) {
                LoanItem(display) { nav.navigateTo(LoanDetailsScreen(display.loan.id)) }
            } else {
                panel.PersonCard(account) { nav.navigateTo(LoanAccountScreen(person)) }
            }
        }
    ) { event ->
        when (event) {
            is LoanScreenEvent.OnLoanCreate -> {
                var created: java.util.UUID? = null
                panel.runTask(done = { nav.navigateTo(LoanDetailsScreen(requireNotNull(created))) }) {
                    created = panel.ledger.addFromIvy(event.createLoanData)
                }
            }
            is LoanScreenEvent.OnReordered -> panel.runTask {
                // The card amount may represent many loans. Persist only order numbers.
                val ids = event.reorderedList.flatMap { display ->
                    accounts.getValue(display.loan.id).loans.map { it.id }
                }
                panel.db.withTransaction {
                    ids.forEachIndexed { index, id ->
                        val row = requireNotNull(panel.db.loanDao.findById(id))
                        panel.db.writeLoanDao.save(row.copy(orderNum = index.toDouble()))
                    }
                }
            }
            else -> dispatch(event)
        }
    }
}

private fun Panel.details(book: LoanBook): LoanDetailsScreenState {
    val wallets = accounts.map { it.toLegacyDomain() }.toImmutableList()
    val paidBy = payments.values.flatMap { it.allocations }.associateBy { it.record }
    val records = book.records.map { row ->
        val account = wallets.find { it.id == row.accountId }
        val allocation = paidBy[row.id.toString()]
        val part = debts[row.loanId.toString()]?.parts?.find { it.id == allocation?.part }
        DisplayLoanRecord(
            loanRecord = row.toLegacyDomain().copy(note = part?.title ?: row.note),
            account = account,
            loanRecordCurrencyCode = account?.currency ?: base,
            loanCurrencyCode = book.currency
        )
    }.toImmutableList()
    return LoanDetailsScreenState(
        baseCurrency = book.currency,
        loan = book.display().loan.copy(note = book.first.purpose(debts[book.first.id.toString()], book.name)),
        displayLoanRecords = records,
        loanTotalAmount = book.principal.legacy(book.currency),
        amountPaid = book.paid.legacy(book.currency),
        loanAmountPaid = book.records.filter { it.interest }.sumOf { it.convertedAmount ?: it.amount },
        accounts = wallets,
        selectedLoanAccount = wallets.find { account -> book.loans.all { it.accountId == account.id } },
        createLoanTransaction = false,
        loanModalData = null,
        loanRecordModalData = null,
        waitModalVisible = false,
        isDeleteModalVisible = false,
        dateTime = Instant.now()
    )
}

@Composable
internal fun BoxWithConstraintsScope.WalletLoanDetails(screen: LoanDetailsScreen) {
    val panel = LocalLoanPanel.current
    val group = panel.books().firstOrNull { it.loans.any { loan -> loan.id == screen.loanId } } ?: return
    val book = remember(group, screen.loanId) { group.singleLoan(screen.loanId) }
    var sheet by rememberSaveable(screen.loanId) { mutableStateOf("") }
    if (book.key.person == null) {
        OriginalLoanDetails(screen) {
            panel.AssignExisting(book.first)
        }
        return
    }
    val state = remember(book, panel.payments, panel.debts, panel.accounts) { panel.details(book) }
    val advance = panel.advanceFor(book.first.id)
    val canLink = panel.debts[book.first.id.toString()]?.group == null && book.first.accountId != null
    LoanDetailsContent(
        state = state,
        managed = true,
        onStartingRecord = when {
            advance != null -> { { sheet = "transaction/$advance" } }
            canLink -> { { sheet = "link" } }
            else -> null
        },
        extras = { panel.Checklist(book) { sheet = it } }
    ) { event ->
        sheet = when (event) {
            LoanDetailsScreenEvent.OnAddRecord -> "pay"
            LoanDetailsScreenEvent.OnAmountClick, LoanDetailsScreenEvent.OnEditLoanClick -> "edit"
            is DeleteLoanModalEvent.OnDismissDeleteLoan -> "delete"
            is LoanRecordModalEvent.OnClickLoanRecord -> "record/" + event.displayLoanRecord.loanRecord.id
            else -> ""
        }
    }
    // Editing a split payment must retain allocations outside the currently displayed loan.
    val scope = if (sheet.startsWith("amend/") || sheet.startsWith("record/")) group else book
    LoanSheets(panel, scope, sheet) { sheet = it }
}
