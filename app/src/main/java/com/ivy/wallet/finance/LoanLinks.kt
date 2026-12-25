package com.ivy.wallet.finance

import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.ivy.base.model.TransactionType
import com.ivy.data.model.Category
import com.ivy.data.model.LoanType
import com.ivy.data.repository.mapper.CategoryMapper
import com.ivy.legacy.data.AppBaseData
import com.ivy.legacy.datamodel.temp.toLegacyDomain
import com.ivy.legacy.ui.component.transaction.TransactionCard
import com.ivy.wallet.ui.theme.modal.ModalCheck
import kotlinx.collections.immutable.toImmutableList
import java.util.UUID

internal fun Panel.advances(): Map<String, String> = buildMap {
    for (row in rows) {
        if (row.kind == "used") {
            val destination = row.read<String>()
            if (destination in debts) put(destination, row.id)
        }
    }
    txs.forEach { tx ->
        if (tx.loanRecordId == null) tx.loanId?.let { put(it.toString(), tx.id.toString()) }
    }
}

internal fun Panel.advanceFor(loan: UUID): String? = advances()[loan.toString()]

internal suspend fun Ledger.linkAdvance(loan: UUID, tx: String): Unit = db.withTransaction {
    val key = loan.toString()
    val original = requireNotNull(db.loanDao.findById(loan))
    val debt = requireNotNull(load<Debt>("debt", key))
    require(!original.isDeleted && debt.group == null)
    val wallet = requireNotNull(original.accountId).toString()
    require(code(wallet) == debt.currency)
    require(rows.list("used").none { it.read<String>() == key })
    require(db.transactionDao.findAll().none { it.loanId == loan && it.loanRecordId == null })
    val amount = original.amount.units(debt.currency)
    match(tx, wallet, if (original.type == LoanType.LEND) -amount else amount)
    save("used", tx, key)
}

@Composable
internal fun BoxWithConstraintsScope.AdvancePicker(panel: Panel, book: LoanBook, close: () -> Unit) {
    val loan = book.first
    val amount = loan.amount.units(book.currency)
    val direction = if (book.collect) TransactionType.EXPENSE else TransactionType.INCOME
    val used = panel.rows.filter { it.kind == "used" }.mapTo(mutableSetOf()) { it.id }
    val matches = panel.txs.filter {
        it.accountId == loan.accountId && it.type == direction && it.id.toString() !in used &&
            it.loanId == null && it.loanRecordId == null && it.amount.units(book.currency) == amount
    }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val label = panel.t("Link a transaction", "ربط معاملة")
    LoanSheet(label, close, primary = {
        ModalCheck(label = label, enabled = !panel.busy && matches.any { it.id.toString() == selected }) {
            panel.runTask(done = close) { panel.ledger.linkAdvance(loan.id, requireNotNull(selected)) }
        }
    }) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Section(
                panel.walletName(loan.accountId.toString()) + " · " + amount.show(book.currency) + " " + book.currency
            )
            if (matches.isEmpty()) {
                Caption(panel.t("No matching transactions", "لا توجد معاملات مطابقة"))
            } else {
                panel.SelectTransaction(matches, selected) { selected = it }
            }
        }
    }
}

@Composable
internal fun Panel.MovementCard(tx: String, open: () -> Unit) {
    val source = txs.find { it.id.toString() == tx }
    if (source == null) {
        Caption(t("Transaction unavailable", "المعاملة غير متاحة"))
        return
    }
    val categoryId = source.categoryId
    var category by remember(categoryId) { mutableStateOf<Category?>(null) }
    LaunchedEffect(categoryId) {
        if (categoryId != null) {
            val row = db.categoryDao.findById(categoryId)
            category = with(CategoryMapper()) { row?.toDomain()?.getOrNull() }
        }
    }
    TransactionCard(
        baseData = AppBaseData(
            base,
            accounts.map { it.toLegacyDomain() }.toImmutableList(),
            listOfNotNull(category).toImmutableList()
        ),
        transaction = source.toLegacyDomain(),
        shouldShowAccountSpecificColorInTransactions = true,
        onPayOrGet = {},
        onClick = { open() }
    )
}

@Composable
internal fun BoxWithConstraintsScope.MovementSheet(panel: Panel, tx: String, close: () -> Unit) {
    val time = panel.txs.find { it.id.toString() == tx }?.dateTime
    fun photos() {
        close()
        panel.go("receipt/$tx")
    }
    LoanSheet(
        title = time?.let { dateText(it.toEpochMilli()) } ?: panel.t("Transaction", "المعاملة"),
        close = close,
        primary = { ModalCheck(label = panel.title("receipt"), onClick = ::photos) }
    ) { panel.MovementCard(tx, ::photos) }
}
