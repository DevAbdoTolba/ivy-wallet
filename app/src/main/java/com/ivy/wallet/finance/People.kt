package com.ivy.wallet.finance

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.ivy.data.model.LoanType
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.components.IvyDividerLineRounded

@Composable
internal fun Panel.AddPerson(onAdd: (String) -> Unit = {}) {
    var name by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(people.isEmpty()) }
    if (!adding) {
        TextButton({ adding = true }) { Text(t("+ Add person", "+ إضافة شخص")) }
    }
    AnimatedVisibility(adding) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(t("Person’s name", "اسم الشخص"), name) { name = it }
            Action(t("Add person", "إضافة شخص"), name.isNotBlank()) {
                val person = Person(name.trim())
                runTask(done = { name = ""; adding = false; onAdd(person.id) }) {
                    ledger.save("person", person.id, person)
                }
            }
        }
    }
}

@Composable
internal fun Panel.PeopleScreen() {
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val name = query.text.trim()
    val persons = people.values.sortedBy { it.name }
    val matches = persons.filter { it.name.contains(name, ignoreCase = true) }
    val exact = matches.filter { it.name.trim().equals(name, ignoreCase = true) }
    val byPerson = loans.groupBy { debts[it.id.toString()]?.person }

    if (persons.isEmpty()) Section(t("Who is the loan with?", "مع من؟"))
    BorrowerName(query, t("Person’s name", "اسم الشخص"), persons.isEmpty()) { query = it }
    AnimatedVisibility(name.isNotEmpty() && exact.size <= 1) {
        LoanDirections { lend ->
            val target = exact.singleOrNull()?.id ?: "new/" + Uri.encode(name)
            go("loan/$lend/$target")
        }
    }
    matches.forEach { who ->
        val balances = byPerson[who.id].orEmpty().groupBy { loan ->
            LoanBalance(loan.type, debts.getValue(loan.id.toString()).currency)
        }.mapNotNull { (group, entries) ->
            val currency = group.currency
            val left = entries.map { remaining(it, records, currency) }.total()
            if (left <= 0) null else balanceLabel(group) + " · " + left.show(currency) + " " + currency
        }
        OptionRow(
            R.drawable.ic_vue_people_person,
            who.name,
            balances.joinToString("\n").ifEmpty {
                if (byPerson[who.id].isNullOrEmpty()) t("No loans", "لا توجد ديون")
                else t("Settled", "لا يوجد مبلغ مستحق")
            }
        ) {
            go("person/" + who.id)
        }
    }
    val unassigned = byPerson[null].orEmpty()
    if (unassigned.isNotEmpty()) {
        Expand(t("Assign existing loans", "ربط ديون سابقة"), R.drawable.home_more_menu_loans) {
            AddPerson()
            unassigned.forEach { loan ->
                Section(loan.name)
                Choices(persons.map { it.id to it.name }, "") { who ->
                    runTask { ledger.assign(loan, who) }
                }
            }
        }
    }
    if (loans.isNotEmpty()) {
        TextButton({ back(); app.nav.navigateTo(com.ivy.navigation.LoansScreen) }) {
            Text(t("All loans", "كل الديون"))
        }
    }
}

private fun Panel.balanceLabel(group: LoanBalance) =
    if (group.type == LoanType.LEND) t("Owed to me", "لي") else t("I owe", "عليّ")

@Composable
internal fun Panel.PersonScreen(who: String) {
    val history = payments.values.filter { payment ->
        payment.allocations.any { debts[it.loan]?.person == who }
    }
    val statement = loans.filter { debts[it.id.toString()]?.person == who }
    val open = remember(who, loans, debts, payments) { openItems(who, loans, debts, payments.values) }
    open.forEach { (group, items) ->
        val amount = items.map { it.left }.total()
        val collect = group.type == LoanType.LEND
        Section(balanceLabel(group))
        LoanAmount(amount.show(group.currency), group.currency)
        Action(paymentLabel(collect)) { go("pay/$who/${group.type}/${group.currency}") }
        IvyDividerLineRounded(Modifier.padding(vertical = 10.dp))
    }
    if (open.isEmpty() && statement.isNotEmpty()) Caption(t("Settled", "لا يوجد مبلغ مستحق"))
    Section(title("loan"))
    LoanDirections { go("loan/$it/$who") }
    if (statement.isNotEmpty()) {
        Expand(t("Loan details", "تفاصيل الديون"), R.drawable.ic_checklist) {
            val paid = history.flatMap { it.allocations }
            statement.forEach { loan ->
                val debt = debts.getValue(loan.id.toString())
                val currency = debt.currency
                Section(loan.name + " · " + direction(loan.type == LoanType.LEND))
                Caption(t("Remaining ", "المتبقي ") + remaining(loan, records, currency).show(currency) +
                    " / " + loan.amount.units(currency).show(currency) + " " + currency)
                if (debt.parts.size > 1 || debt.parts.singleOrNull()?.title != loan.name) {
                    debt.parts.forEach { part ->
                        val done = paid.filter { it.part == part.id }.map { it.amount }.total()
                        Text((if (done == part.amount) "✓ " else "○ ") + part.title + " · " +
                            done.show(currency) + " / " + part.amount.show(currency))
                    }
                }
                debt.group?.let { TextButton({ go("bill/$it") }) { Text(t("Group details", "تفاصيل المجموعة")) } }
                records.filter { row ->
                    row.loanId == loan.id && paid.none { it.record == row.id.toString() }
                }.forEach { Text(dateText(it.dateTime.toEpochMilli()) + " · " + it.amount + " " + currency) }
            }
        }
    }
    if (history.isNotEmpty()) {
        Expand(t("Payments", "الدفعات"), R.drawable.home_more_menu_loans) { PaymentHistory(who, history) }
    }
}

@Composable
private fun Panel.PaymentHistory(who: String, history: List<Payment>) {
    var undo by remember { mutableStateOf<String?>(null) }
    history.forEach { payment ->
        val first = payment.allocations.first()
        val loan = loans.firstOrNull { it.id.toString() == first.loan } ?: return@forEach
        val currency = debts.getValue(first.loan).currency
        val tx = txs.firstOrNull { it.id.toString() == payment.tx }
        Section(payment.allocations.map { it.amount }.total().show(currency) + " " + currency)
        tx?.dateTime?.let { Caption(dateText(it.toEpochMilli())) }
        payment.allocations.forEach { allocation ->
            val item = debts[allocation.loan]?.parts?.firstOrNull { it.id == allocation.part }
            Text(item?.title.orEmpty() + " · " + allocation.amount.show(currency))
        }
        Row {
            TextButton({ go("pay/$who/${loan.type}/$currency/${payment.tx}") }) { Text(t("Edit", "تعديل")) }
            TextButton({ undo = payment.tx }) { Text(t("Reverse", "عكس الدفعة")) }
        }
    }
    undo?.let { tx ->
        AlertDialog(onDismissRequest = { undo = null },
            title = { Text(t("Reverse all allocations of this payment?", "عكس جميع حصص هذه الدفعة؟")) },
            text = { Text(t("A linked bank transaction stays in your wallet.", "ستبقى المعاملة البنكية المرتبطة في محفظتك.")) },
            confirmButton = { Button({ runTask(done = { undo = null }) { ledger.undo(tx) } }) { Text(t("Reverse", "عكس")) } },
            dismissButton = { TextButton({ undo = null }) { Text(t("Cancel", "إلغاء")) } })
    }
}
