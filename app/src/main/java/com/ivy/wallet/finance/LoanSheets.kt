package com.ivy.wallet.finance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.navigation.navigation
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.modal.IvyModal
import com.ivy.wallet.ui.theme.modal.ModalCheck
import com.ivy.wallet.ui.theme.modal.ModalNegativeButton
import com.ivy.wallet.ui.theme.modal.ModalTitle
import java.util.UUID

@Composable
internal fun BoxWithConstraintsScope.LoanSheets(
    panel: Panel,
    book: LoanBook,
    sheet: String,
    select: (String) -> Unit
) {
    if (sheet.isBlank()) return
    val mode = sheet.substringBefore("/")
    val id = sheet.substringAfter("/", "")
    key(sheet) {
        val close = { select("") }
        when (mode) {
            "pay" -> PaymentSheet(panel, book, id, null, close)
            "amend" -> panel.payments[id]?.let { PaymentSheet(panel, book, "", it, close) }
            "items" -> ItemSheet(panel, book, id, close)
            "edit", "person" -> EditBookSheet(panel, book, mode == "person", close)
            "transaction" -> MovementSheet(panel, id, close)
            "link" -> AdvancePicker(panel, book, close)
            "record" -> RecordSheet(panel, book, id, select)
            "delete" -> DeleteSheet(panel, book, id, select)
        }
    }
}

@Composable
internal fun BoxWithConstraintsScope.LoanSheet(
    title: String,
    close: () -> Unit,
    primary: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val id = remember { UUID.randomUUID() }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    IvyModal(id = id, visible = visible, dismiss = close, PrimaryAction = primary) {
        Spacer(Modifier.height(36.dp))
        ModalTitle(title)
        Spacer(Modifier.height(18.dp))
        content()
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun BoxWithConstraintsScope.RecordSheet(panel: Panel, book: LoanBook, id: String, select: (String) -> Unit) {
    val close = { select("") }
    val payment = panel.payments.values.firstOrNull { it.allocations.any { part -> part.record == id } }
    var reverse by rememberSaveable { mutableStateOf(false) }
    LoanSheet(
        title = if (reverse) panel.t("Reverse this payment?", "عكس هذه الدفعة؟") else book.name,
        close = close,
        primary = {
            when {
                payment == null -> ModalCheck(label = panel.t("Close", "إغلاق"), onClick = close)
                reverse -> ModalNegativeButton(panel.t("Reverse", "عكس الدفعة"), R.drawable.ic_delete, !panel.busy) {
                    panel.runTask(done = close) { panel.ledger.undo(payment.tx) }
                }
                else -> ModalCheck(label = panel.t("Edit payment", "تعديل الدفعة")) {
                    select("amend/" + payment.tx)
                }
            }
        }
    ) {
        if (payment != null && !reverse) {
            panel.MovementCard(payment.tx) {
                close()
                panel.go("receipt/" + payment.tx)
            }
        }
        Column(Modifier.padding(horizontal = 26.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (payment != null) {
                payment.allocations.forEach { allocation ->
                    val item = panel.debts[allocation.loan]?.parts?.find { it.id == allocation.part }
                    Text(item?.title.orEmpty() + " · " + allocation.amount.show(book.currency) + " " + book.currency)
                }
                if (reverse) {
                    Caption(
                        if (payment.created) {
                            panel.t(
                                "Reverse the whole payment and remove its wallet entry?",
                                "هل تريد عكس الدفعة كاملة وحذف حركتها من المحفظة؟"
                            )
                        } else {
                            panel.t(
                                "The linked bank transaction stays in your wallet.",
                                "ستبقى المعاملة البنكية في محفظتك."
                            )
                        }
                    )
                } else {
                    TextButton({ reverse = true }) {
                        Text(panel.t("Reverse payment", "عكس الدفعة"), style = UI.typo.b2.style())
                    }
                }
            } else {
                Caption(panel.t("Original record · read only", "سجل سابق للعرض فقط"))
            }
        }
    }
}

@Composable
private fun BoxWithConstraintsScope.DeleteSheet(panel: Panel, book: LoanBook, key: String, select: (String) -> Unit) {
    val loan = book.loans.find { it.id.toString() == key } ?: book.loans.singleOrNull()
    val debt = loan?.let { panel.debts[it.id.toString()] }
    val linked = loan != null && panel.txs.any { it.loanId == loan.id }
    val allowed = !linked && debt != null && debt.group == null && book.records.none { it.loanId == loan?.id }
    val nav = navigation()
    val close = { select("") }
    LoanSheet(
        title = panel.t("Delete loan?", "حذف الدين؟"),
        close = close,
        primary = {
            if (allowed && debt != null) {
                ModalNegativeButton(panel.t("Delete", "حذف"), R.drawable.ic_delete, !panel.busy) {
                    panel.runTask(done = {
                        close()
                        nav.back()
                    }) {
                        panel.ledger.deleteUnpaidLoan(requireNotNull(loan).id.toString(), debt)
                    }
                }
            } else {
                ModalCheck(label = panel.t("Close", "إغلاق"), onClick = close)
            }
        }
    ) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            if (loan == null) {
                book.loans.forEach {
                    TextButton(
                        { select("delete/" + it.id) }
                    ) { Text(it.name + " · " + it.amount + " " + book.currency) }
                }
            } else {
                Text(loan.name + " · " + loan.amount + " " + book.currency)
                Caption(
                    when {
                    debt?.group != null -> panel.t("Linked to a closed bill.", "مرتبط بفاتورة مغلقة.")
                    linked -> panel.t("Linked to an original Ivy transaction.", "مرتبط بمعاملة آيفي أصلية.")
                    !allowed -> panel.t("Reverse its payments before deleting.", "اعكس دفعات هذا الدين قبل حذفه.")
                    else -> panel.t("Wallet transactions will be kept.", "ستبقى المعاملات في المحفظة.")
                }
                )
            }
        }
    }
}
