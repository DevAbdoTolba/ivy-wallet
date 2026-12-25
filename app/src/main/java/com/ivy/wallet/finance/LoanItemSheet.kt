package com.ivy.wallet.finance

import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.wallet.ui.theme.Red
import com.ivy.wallet.ui.theme.modal.ModalAddSave
import com.ivy.wallet.ui.theme.modal.ModalSave

/** Only the unassigned share can shrink. Paid item IDs and the original principal never change. */
internal class ItemBudget(
    private val debt: Debt,
    private val paid: Map<String, Long>,
    private val current: Part?,
    private val loanTitle: String
) {
    private val remainder = debt.unassigned()
    private val assigned = debt.parts.filterNot { it.id == remainder?.id || it.id == current?.id }
    private val pool = (remainder?.amount ?: 0L) + (current?.amount ?: 0L)
    val minimum = paid[current?.id] ?: 0L
    val maximum = pool - (paid[remainder?.id] ?: 0L)

    fun update(name: String, amount: Long): Pair<List<Part>, String?> {
        require(amount in minimum..maximum)
        require(amount > 0 || current != null)
        val item = if (amount == 0L) null else Part(name.trim(), amount, current?.id ?: id())
        val result = assigned.toMutableList()
        if (item != null) {
            val index = if (current == null) result.size else debt.parts.indexOf(current)
            result.add(index, item)
        }
        val left = pool - amount
        if (left == 0L) return result to null
        val rest = remainder?.copy(amount = left) ?: Part(loanTitle, left)
        result.add(rest)
        return result to rest.id
    }
}

internal fun Debt.unassigned(): Part? = when {
    remainderId != null -> parts.find { it.id == remainderId }
    !itemized -> parts.singleOrNull()
    else -> null
}

@Composable
internal fun BoxWithConstraintsScope.ItemSheet(panel: Panel, book: LoanBook, itemId: String, close: () -> Unit) {
    val loan = book.first.id.toString()
    val before = remember(loan) { panel.debts.getValue(loan) }
    val current = before.parts.find { it.id == itemId }
    val paid = panel.payments.values.flatMap { it.allocations }.filter { it.loan == loan }
        .groupBy { it.part }.mapValues { (_, values) -> values.map { it.amount }.total() }
    val budget = ItemBudget(before, paid, current, book.first.name)
    val name = rememberItemText(current?.title.orEmpty())
    val price = rememberItemText(current?.amount?.editPrice(book.currency).orEmpty())
    val amount = price.value.text.itemPrice(book.currency) ?: 0L
    fun validPrice(value: Long) = name.value.text.isNotBlank() && !panel.busy &&
        value in budget.minimum.coerceAtLeast(1L)..budget.maximum
    fun save(value: Long) {
        val (items, rest) = budget.update(name.value.text, value)
        panel.runTask(done = close) { panel.ledger.saveItems(loan, before, items, rest) }
    }
    val submit: () -> Unit = {
        price.value.text.itemPrice(book.currency)?.takeIf { validPrice(it) }?.let { save(it) }
    }
    LoanSheet(
        title = if (current == null) panel.t("Add item", "إضافة بند") else panel.t("Edit item", "تعديل البند"),
        close = close,
        primary = { ModalAddSave(item = current, enabled = validPrice(amount)) { submit() } }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            if (price.value.text.isNotBlank()) {
                when {
                    amount == 0L -> Text(panel.t("Check the price", "راجع السعر"), style = UI.typo.c.style(Red))
                    amount < budget.minimum -> Text(
                        panel.t("Below paid amount", "أقل من المدفوع"),
                        style = UI.typo.c.style(Red)
                    )
                    else -> panel.Remaining(budget.maximum - amount, book.currency)
                }
            }
            ItemFields(panel, book.currency, name, price, submit)
            Row(Modifier.fillMaxWidth()) {
                TextButton({
                    val max = budget.maximum.editPrice(book.currency)
                    price.value = TextFieldValue(max, TextRange(max.length))
                }) {
                    val available = panel.t("Available", "المتاح") + " · " + budget.maximum.show(book.currency)
                    Text(
                        available,
                        style = UI.typo.b2.style(if (amount > budget.maximum) Red else UI.colors.pureInverse)
                    )
                }
                Spacer(Modifier.weight(1f))
                if (current != null && budget.minimum == 0L) {
                    TextButton({ save(0) }, enabled = !panel.busy) {
                        Text(panel.t("Remove", "حذف"), style = UI.typo.b2.style(Red))
                    }
                }
            }
            if (budget.minimum > 0L) {
                Caption(panel.t("Paid", "المدفوع") + " · " + budget.minimum.show(book.currency))
            }
        }
    }
}

@Composable
internal fun BoxWithConstraintsScope.EditBookSheet(
    panel: Panel,
    book: LoanBook,
    personOnly: Boolean,
    close: () -> Unit
) {
    val who = requireNotNull(book.key.person)
    var name by rememberSaveable { mutableStateOf(book.name) }
    val reason = book.first.note ?: book.first.name.takeUnless { it.equals(book.name, true) }.orEmpty()
    var purpose by rememberSaveable { mutableStateOf(reason) }
    val unique = panel.people.values.none { it.id != who && it.name.trim().equals(name.trim(), true) }
    LoanSheet(
        title = if (personOnly) panel.t("Edit name", "تعديل الاسم") else panel.t("Edit loan", "تعديل القرض"),
        close = close,
        primary = {
            ModalSave(enabled = name.isNotBlank() && unique && !panel.busy) {
                panel.runTask(done = close) {
                    panel.db.withTransaction {
                        val original = requireNotNull(panel.ledger.load<Person>("person", who))
                        if (personOnly) {
                            panel.ledger.save("person", who, original.copy(name = name.trim()))
                            val ids = panel.debts.filterValues { it.person == who }.keys
                            panel.db.loanDao.findAll().filter { it.id.toString() in ids }.forEach { old ->
                                if (old.name == original.name && old.note.isNullOrBlank()) {
                                    panel.ledger.updateLoanTitle(old, name.trim(), null)
                                }
                            }
                        } else {
                            val loan = requireNotNull(panel.db.loanDao.findById(book.first.id))
                            val note = purpose.trim().ifEmpty { null }
                            panel.ledger.updateLoanTitle(loan, note ?: original.name, note)
                        }
                    }
                }
            }
        }
    ) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            if (personOnly) {
                Field(panel.t("Name", "الاسم"), name) { name = it }
                if (!unique) Caption(panel.t("Name already in use", "الاسم مستخدم بالفعل"))
            } else {
                Field(panel.t("What was it for?", "ما سبب القرض؟"), purpose) { purpose = it }
                val tx = panel.advanceFor(book.first.id)
                if (tx != null) {
                    TextButton({
                        close()
                        panel.go("receipt/$tx")
                    }) {
                        Text(panel.t("Linked transaction", "المعاملة المرتبطة"), style = UI.typo.b2.style())
                    }
                }
            }
        }
    }
}
