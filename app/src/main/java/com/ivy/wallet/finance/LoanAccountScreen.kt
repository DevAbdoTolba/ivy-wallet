package com.ivy.wallet.finance

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ivy.accounts.IncomeExpensesRow
import com.ivy.base.model.LoanRecordType
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.legacy.ui.component.ItemStatisticToolbar
import com.ivy.legacy.utils.setStatusBarDarkTextCompat
import com.ivy.loans.loan.LoanScreenEvent
import com.ivy.loans.loan.LoanScreenState
import com.ivy.loans.loan.LoanViewModel
import com.ivy.navigation.LoanAccountScreen
import com.ivy.navigation.LoanDetailsScreen
import com.ivy.navigation.navigation
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.Gradient
import com.ivy.wallet.ui.theme.GradientPurple
import com.ivy.wallet.ui.theme.Green
import com.ivy.wallet.ui.theme.Ivy
import com.ivy.wallet.ui.theme.Red
import com.ivy.wallet.ui.theme.components.BalanceRow
import com.ivy.wallet.ui.theme.components.IvyButton
import com.ivy.wallet.ui.theme.components.IvyCircleButton
import com.ivy.wallet.ui.theme.components.IvyIcon
import com.ivy.wallet.ui.theme.findContrastTextColor
import com.ivy.wallet.ui.theme.isDarkColor
import com.ivy.wallet.ui.theme.modal.LoanModal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val LoanAccount.tint: Color
    get() = books.first().first.color.takeIf { it != 0 }?.let { Color(it) } ?: Ivy

private fun LocalDate?.dayLabel(): String =
    this?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)).orEmpty()

private fun Panel.directionLabel(collect: Boolean): String =
    if (collect) t("Owed to me", "لي") else t("I owe", "عليّ")

@Composable
internal fun Panel.PersonCard(account: LoanAccount, open: () -> Unit) {
    val foreground = findContrastTextColor(account.tint)
    val last = account.latest
    val caption = listOfNotNull(
        last.purpose(debts[last.id.toString()], account.name),
        last.dateTime?.toLocalDate()?.dayLabel()
    ).joinToString(" · ")
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth()
            .clip(UI.shapes.r4).border(2.dp, UI.colors.medium, UI.shapes.r4)
            .testTag("loan_account").clickable(onClick = open)
    ) {
        Row(
            Modifier.fillMaxWidth().background(account.tint).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IvyIcon(icon = R.drawable.ic_vue_people_person, tint = foreground)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(account.name, style = UI.typo.b1.style(foreground, FontWeight.ExtraBold))
                if (caption.isNotBlank()) {
                    Text(caption, style = UI.typo.c.style(foreground), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (!account.open) {
            Text(t("Settled", "تم السداد"), Modifier.padding(16.dp), style = UI.typo.b2.style())
        }
        account.books.filter { it.left > 0 }.groupBy { it.currency }.forEach { (currency, balances) ->
            if (balances.size == 2 && balances.all { it.left.show(currency).length <= 9 }) {
                IncomeExpensesRow(
                    income = balances.first { it.collect }.left.legacy(currency),
                    expenses = balances.first { !it.collect }.left.legacy(currency),
                    currency = currency,
                    modifier = Modifier.padding(vertical = 14.dp),
                    incomeLabel = directionLabel(true),
                    expensesLabel = directionLabel(false)
                )
            } else {
                balances.forEach { book ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(directionLabel(book.collect), Modifier.weight(1f), style = UI.typo.b2.style())
                        BalanceRow(
                            currency = currency,
                            balance = book.left.legacy(currency),
                            currencyUpfront = false,
                            balanceFontSize = 24.sp,
                            currencyFontSize = 16.sp,
                            spacerCurrency = 6.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BoxWithConstraintsScope.WalletLoanAccount(screen: LoanAccountScreen) {
    val model: LoanViewModel = viewModel()
    PersonStatement(screen, model.editorState(), model::onEvent)
}

@Composable
internal fun BoxWithConstraintsScope.PersonStatement(
    screen: LoanAccountScreen,
    state: LoanScreenState,
    dispatch: (LoanScreenEvent) -> Unit
) {
    val panel = LocalLoanPanel.current
    val nav = navigation()
    val books = panel.books().filter { it.key.person == screen.personId }
    if (books.isEmpty()) {
        if (panel.ready) LaunchedEffect(screen) { nav.back() }
        return
    }
    val account = remember(books) { LoanAccount(books) }
    val history = remember(account, panel.rows, panel.txs) {
        account.activity(panel.debts, panel.payments.values, panel.advances())
    }
    var target by rememberSaveable(screen) { mutableStateOf("") }
    var sheet by rememberSaveable(screen) { mutableStateOf("") }
    val foreground = findContrastTextColor(account.tint)
    setStatusBarDarkTextCompat(!isDarkColor(account.tint))
    fun show(book: LoanBook, action: String) {
        target = book.first.id.toString()
        sheet = action
    }
    LazyColumn(
        Modifier.fillMaxSize().background(account.tint).statusBarsPadding().background(UI.colors.pure)
            .navigationBarsPadding().padding(bottom = 84.dp)
    ) {
        item {
            Column(Modifier.fillMaxWidth().background(account.tint).padding(top = 16.dp)) {
                ItemStatisticToolbar(
                    contrastColor = foreground,
                    onEdit = { show(books.first(), "person") },
                    showDeleteButton = false,
                    onDelete = {}
                )
                Text(
                    account.name,
                    Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
                    style = UI.typo.h2.style(foreground, FontWeight.ExtraBold)
                )
                books.filter { it.left > 0 }.forEach { book ->
                    panel.PersonBalance(book, foreground) { show(book, "pay") }
                }
                if (!account.open) {
                    Text(
                        panel.t("Settled", "تم السداد"),
                        Modifier.padding(start = 28.dp),
                        style = UI.typo.b1.style(foreground)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Spacer(Modifier.fillMaxWidth().height(20.dp).background(UI.colors.pure, UI.shapes.r1Top))
            }
        }
        history.groupBy { it.date?.toLocalDate() }.forEach { (day, rows) ->
            if (day != null) {
                item {
                    Text(
                        day.dayLabel(),
                        Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp),
                        style = UI.typo.b2.style(UI.colors.pureInverse.copy(alpha = .70f))
                    )
                }
            }
            items(rows, key = { it.record?.id ?: it.loan.id }) { event ->
                panel.ActivityRow(event, { tx -> show(event.book, "transaction/$tx") }) {
                    if (event.record == null) {
                        nav.navigateTo(LoanDetailsScreen(event.loan.id))
                    } else {
                        show(event.book, "record/" + event.record.id)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
    val add = panel.t("New loan", "قرض جديد")
    IvyCircleButton(
        modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding()
            .padding(24.dp).size(56.dp).semantics { contentDescription = add }.testTag("add_for_person"),
        icon = R.drawable.ic_add,
        backgroundGradient = GradientPurple,
        backgroundPadding = 8.dp
    ) { dispatch(LoanScreenEvent.OnAddLoan) }
    val active = books.find { it.first.id.toString() == target }
    if (active != null) LoanSheets(panel, active, sheet) { sheet = it }
    if (state.loanModalData != null) {
        LoanModal(
            modal = state.loanModalData?.copy(createLoanTransaction = true),
            person = account.name,
            personNames = emptyList(),
            accounts = state.accounts,
            dateTime = state.dateTime,
            onSetDate = { dispatch(LoanScreenEvent.OnChangeDate) },
            onSetTime = { dispatch(LoanScreenEvent.OnChangeTime) },
            onCreateAccount = { dispatch(LoanScreenEvent.OnCreateAccount(it)) },
            onCreateLoan = { data ->
                panel.runTask { panel.ledger.addFromIvy(data, screen.personId) }
            },
            onEditLoan = { _, _ -> },
            dismiss = { dispatch(LoanScreenEvent.OnLoanModalDismiss) }
        )
    }
}

@Composable
private fun Panel.PersonBalance(book: LoanBook, foreground: Color, pay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(directionLabel(book.collect), style = UI.typo.b2.style(foreground))
            BalanceRow(
                currency = book.currency,
                balance = book.left.legacy(book.currency),
                textColor = foreground,
                currencyUpfront = false,
                spacerCurrency = 6.dp,
                balanceFontSize = if (book.left.show(book.currency).length > 8) 22.sp else 30.sp,
                currencyFontSize = 16.sp
            )
        }
        IvyButton(
            text = paymentLabel(book.collect),
            backgroundGradient = Gradient.solid(foreground),
            textStyle = UI.typo.b2.style(findContrastTextColor(foreground), FontWeight.ExtraBold),
            hasGlow = false,
            onClick = pay
        )
    }
}

@Composable
private fun Panel.ActivityRow(event: LoanActivity, linked: (String) -> Unit, open: () -> Unit) {
    val entry = event.record
    val book = event.book
    val increase = entry?.loanRecordType == LoanRecordType.INCREASE
    val incoming = book.collect == (entry != null && !increase)
    val label = when {
        entry?.interest == true -> t("Interest", "فائدة")
        entry == null || increase -> if (book.collect) t("Lent", "أقرضت") else t("Borrowed", "اقترضت")
        book.collect -> t("Collected", "تحصيل")
        else -> t("Repaid", "سداد")
    }
    val details = listOfNotNull(
        if (event.reason == null) null else label,
        event.date?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    ).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(UI.shapes.r4).background(UI.colors.medium).clickable(onClick = open)
            .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IvyIcon(
            modifier = Modifier.size(24.dp),
            icon = if (incoming) R.drawable.ic_income else R.drawable.ic_expense,
            tint = if (incoming) Green else Red,
            contentDescription = label
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(event.reason ?: label, style = UI.typo.b1.style(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (details.isNotBlank()) Text(details, style = UI.typo.c.style(UI.colors.pureInverse.copy(alpha = .7f)))
        }
        Spacer(Modifier.width(6.dp))
        Text(event.amount.show(book.currency) + " " + book.currency, style = UI.typo.b2.style())
        event.transaction?.let { tx ->
            IvyIcon(
                modifier = Modifier.size(42.dp).clip(UI.shapes.rFull).clickable { linked(tx) }.padding(10.dp),
                icon = R.drawable.ic_vue_type_link,
                contentDescription = t("Linked transaction", "المعاملة المرتبطة")
            )
        }
    }
}
