package com.ivy.wallet.finance

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.wallet.ui.theme.Ivy
import com.ivy.wallet.ui.theme.Red
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.ivy.domain.legacy.ui.IvyColorPicker
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.components.IvyOutlinedButton
import com.ivy.wallet.ui.theme.modal.ModalSave
import kotlinx.serialization.encodeToString

@Composable
internal fun BoxWithConstraintsScope.ItemSheet(panel: Panel, book: LoanBook, loan: String, close: () -> Unit) {
    val before = remember(loan) { panel.debts.getValue(loan) }
    val currency = before.currency
    val total = before.parts.map { it.amount }.total()
    val paid = panel.payments.values.flatMap { it.allocations }.filter { it.loan == loan }.groupBy { it.part }
    var draft by rememberSaveable {
        val items = when {
            before.itemized || before.parts.size > 1 -> before.parts
            paid.isEmpty() -> emptyList()
            else -> listOf(before.parts.single().copy(amount = paid.values.flatten().map { it.amount }.total()))
        }
        mutableStateOf(codec.encodeToString(items))
    }
    val items = remember(draft) { codec.decodeFromString<List<Part>>(draft) }
    val left = total - items.map { it.amount }.total()
    var edit by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    val current = items.find { it.id == edit }
    val value = price.toMinorOrZero(currency)
    val minimum = paid[edit].orEmpty().map { it.amount }.total().coerceAtLeast(1)
    val maximum = left + (current?.amount ?: 0)
    val valid = title.isNotBlank() && value in minimum..maximum
    val remainder = if (valid) maximum - value else left
    fun updated(): List<Part> {
        val part = Part(title.trim(), value, current?.id ?: id())
        return if (current == null) items + part else items.map { if (it.id == edit) part else it }
    }
    fun reset() {
        edit = null
        title = ""
        price = ""
    }
    val filled = title.isNotBlank() || price.isNotBlank() || edit != null
    LoanSheet(
        title = panel.t("Break down into items", "تقسيم الدين إلى بنود"),
        close = close,
        primary = {
            ModalSave(enabled = !panel.busy && remainder == 0L && (!filled || valid)) {
                val result = if (filled) updated() else items
                panel.runTask(done = close) { panel.ledger.saveItems(loan, before, result) }
            }
        }
    ) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Section(book.name + " · " + total.show(currency) + " " + currency)
            items.forEach { item ->
                Row(
                    Modifier.fillMaxWidth().clip(UI.shapes.r4).background(UI.colors.medium),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        Modifier.weight(1f).clickable {
                        title = item.title
                        price = item.amount.show(currency)
                        edit = item.id
                    }.padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(item.title, style = UI.typo.b1.style())
                        Text(item.amount.show(currency) + " " + currency, style = UI.typo.b2.style())
                    }
                    if (item.id !in paid) {
                        TextButton({
                        draft = codec.encodeToString(items - item)
                        if (edit == item.id) reset()
                    }) { Text(panel.t("Remove", "حذف"), style = UI.typo.b2.style(color = Red)) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().background(Ivy.copy(alpha = .16f), UI.shapes.r4).padding(14.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(panel.t("Items total", "مجموع البنود"), style = UI.typo.c.style())
                    Text(
                        (total - remainder).show(currency),
                        style = UI.typo.b1.style(fontWeight = FontWeight.ExtraBold)
                    )
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text(panel.t("Remaining", "المتبقي"), style = UI.typo.c.style())
                    Text(
                        remainder.show(currency) + " " + currency,
                        style = UI.typo.b1.style(fontWeight = FontWeight.ExtraBold)
                    )
                }
            }
            if (left > 0 || current != null) {
                Field(panel.t("Item", "البند"), title) { title = it }
                Field(panel.t("Amount", "المبلغ"), price, keyboardType = KeyboardType.Decimal) { price = it }
                if (price.isNotEmpty() && value !in minimum..maximum) {
                    Caption(minimum.show(currency) + " – " + maximum.show(currency) + " " + currency)
                }
                if (valid && remainder > 0) {
                    IvyOutlinedButton(
                    text = if (current == null) panel.t("Add item", "إضافة بند") else panel.t("Update", "تعديل"),
                    iconStart = R.drawable.ic_plus
                ) {
                    draft = codec.encodeToString(updated())
                    reset()
                }
                }
                if (current != null) {
                    TextButton(
                        { reset() }
                    ) { Text(panel.t("Cancel edit", "إلغاء التعديل"), style = UI.typo.b2.style()) }
                }
            }
        }
    }
}

@Composable
internal fun BoxWithConstraintsScope.EditBookSheet(panel: Panel, book: LoanBook, close: () -> Unit) {
    val who = requireNotNull(book.key.person)
    var name by rememberSaveable { mutableStateOf(book.name) }
    var color by rememberSaveable { mutableStateOf(book.display().loan.color) }
    val unique = panel.people.values.none { it.id != who && it.name.trim().equals(name.trim(), true) }
    LoanSheet(
        title = panel.t("Edit loans", "تعديل الديون"),
        close = close,
        primary = {
            ModalSave(enabled = name.isNotBlank() && unique && !panel.busy) {
                panel.runTask(done = close) {
                    panel.db.withTransaction {
                        val original = requireNotNull(panel.ledger.load<Person>("person", who))
                        panel.ledger.save("person", who, original.copy(name = name.trim()))
                        book.loans.forEach { member ->
                            val loan = requireNotNull(panel.db.loanDao.findById(member.id))
                            val title = if (loan.name == original.name) name.trim() else loan.name
                            panel.db.writeLoanDao.save(loan.copy(color = color, name = title))
                        }
                    }
                }
            }
        }
    ) {
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(panel.t("Person’s name", "اسم الشخص"), name) { name = it }
            Caption(
                if (unique) {
                    panel.t("Renaming updates this person everywhere.", "سيتغير اسم الشخص في كل السجلات.")
                } else {
                    panel.t("That name is already in use.", "هذا الاسم مستخدم بالفعل.")
                }
            )
        }
        IvyColorPicker(selectedColor = Color(color)) { color = it.toArgb() }
    }
}
