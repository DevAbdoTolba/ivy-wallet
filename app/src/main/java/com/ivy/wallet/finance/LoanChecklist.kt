package com.ivy.wallet.finance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.ivy.data.db.entity.LoanEntity
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.Ivy
import com.ivy.wallet.ui.theme.components.IvyCheckbox
import com.ivy.wallet.ui.theme.components.IvyIcon
import com.ivy.wallet.ui.theme.components.IvyOutlinedButton

@Composable
internal fun Panel.AssignExisting(loan: LoanEntity) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Expand(t("Link to a person", "ربط بشخص"), R.drawable.ic_vue_people_person) {
            Choices(people.values.map { it.id to it.name }, "") { who -> runTask { ledger.assign(loan, who) } }
            AddPerson { who -> runTask { ledger.assign(loan, who) } }
        }
    }
}

@Composable
internal fun Panel.Checklist(book: LoanBook, select: (String) -> Unit) {
    val loan = book.first
    val debt = debts.getValue(loan.id.toString())
    val byPart = remember(payments) { payments.values.flatMap { it.allocations }.groupBy { it.part } }
    val remaining = debt.unassigned()
    val free = remaining?.let { it.amount - byPart[it.id].orEmpty().map { a -> a.amount }.total() } ?: 0L
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (debt.itemized || debt.parts.size > 1) {
            debt.parts.filterNot { it == remaining }.forEach { item ->
                key(item.id) { ChecklistItem(book, item, byPart[item.id].orEmpty(), select) }
            }
        }
        if (free > 0L) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IvyOutlinedButton(
                    text = t("Add item", "إضافة بند"),
                    iconStart = R.drawable.ic_add,
                    onClick = { select("items") }
                )
                if (debt.itemized) Caption(t("Unassigned", "غير موزع") + " · " + free.show(book.currency))
            }
        }
        debt.group?.let { bill ->
            TextButton({ go("bill/$bill") }) { Text(t("Group details", "تفاصيل المجموعة"), style = UI.typo.b2.style()) }
        }
        if (debt.group == null && loan.accountId != null && advanceFor(loan.id) == null) {
            TextButton({ select("link") }) { Text(t("Link a transaction", "ربط معاملة"), style = UI.typo.b2.style()) }
        }
    }
}

@Composable
private fun Panel.ChecklistItem(book: LoanBook, item: Part, allocations: List<Allocation>, select: (String) -> Unit) {
    val paid = allocations.map { it.amount }.total()
    val done = paid == item.amount
    var expanded by rememberSaveable { mutableStateOf(false) }
    val background by animateColorAsState(
        if (done) Ivy.copy(alpha = .16f) else UI.colors.medium,
        label = "Paid item"
    )
    val treatment = if (done) TextDecoration.LineThrough else TextDecoration.None
    fun open() {
        if (done) expanded = !expanded else select("pay/" + item.id)
    }
    Column(
        Modifier.fillMaxWidth().clip(UI.shapes.r4).background(background)
            .clickable { open() }.animateContentSize().padding(vertical = 8.dp, horizontal = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IvyCheckbox(checked = done) { open() }
            Column(Modifier.weight(1f)) {
                Text(
                    item.title,
                    textDecoration = treatment,
                    style = UI.typo.b1.style(fontWeight = FontWeight.ExtraBold)
                )
                val amount = if (paid > 0 && !done) paid.show(book.currency) + " / " else ""
                Text(
                    amount + item.amount.show(book.currency) + " " + book.currency,
                    textDecoration = treatment,
                    style = UI.typo.b2.style().copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr)
                )
            }
            if (allocations.isNotEmpty()) {
                TextButton({ expanded = !expanded }) {
                    val count = allocations.size
                    val label = if (count == 1) {
                        t(
                            "1 payment",
                            "دفعة واحدة"
                        )
                    } else {
                        t("$count payments", "الدفعات · $count")
                    }
                    Text(
                        label + if (expanded) " ▴" else " ▾",
                        style = UI.typo.c.style(color = UI.colors.pureInverse.copy(alpha = .72f))
                    )
                }
            }
            if (!done) {
                IvyIcon(
                    modifier = Modifier.size(44.dp).clip(UI.shapes.rFull)
                        .clickable { select("items/" + item.id) }.padding(12.dp),
                    icon = R.drawable.ic_edit,
                    contentDescription = t("Edit item", "تعديل البند")
                )
            }
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(horizontal = 12.dp)) {
                allocations.forEach { part ->
                    val time = book.records.find { it.id.toString() == part.record }?.dateTime ?: return@forEach
                    TextButton({ select("record/" + part.record) }) {
                        Text(
                            dateText(time.toEpochMilli()) + " · " + part.amount.show(book.currency),
                            style = UI.typo.b2.style()
                        )
                    }
                }
            }
        }
    }
}
