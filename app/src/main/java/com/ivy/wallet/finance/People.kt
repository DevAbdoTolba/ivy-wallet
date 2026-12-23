package com.ivy.wallet.finance

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.*
import com.ivy.data.model.LoanType
import com.ivy.data.db.entity.TransactionEntity
import com.ivy.base.model.TransactionType
import kotlinx.serialization.encodeToString
import com.ivy.ui.R
import androidx.compose.animation.AnimatedVisibility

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
    AddPerson { go("person/$it") }
    val linked = debts
    val persons = people
    persons.values.sortedBy { it.name }.forEach { who ->
        val list = loans.filter { linked[it.id.toString()]?.person == who.id }
        val balances = list.groupBy { linked.getValue(it.id.toString()).currency }.map { (code, entries) ->
            fun sum(type: LoanType) = entries.filter { it.type == type }
                .map { remaining(it, records, code) }.total().show(code)
            t("Owed to me ", "لي ") + sum(LoanType.LEND) + " · " + t("I owe ", "عليّ ") +
                sum(LoanType.BORROW) + " " + code
        }
        OptionRow(R.drawable.ic_vue_people_person, who.name,
            balances.joinToString("\n").ifBlank { t("No loans", "لا توجد ديون") }) {
            go("person/" + who.id)
        }
    }
    TextButton({ back(); app.nav.navigateTo(com.ivy.navigation.LoansScreen) }) {
        Text(t("All loans", "كل الديون"))
    }
    loans.filter { it.id.toString() !in linked }.forEach { loan ->
        Section(t("Assign existing loan", "ربط دين سابق") + " · " + loan.name)
        Choices(persons.values.map { it.id to it.name }, "") { who ->
            runTask { ledger.assign(loan, who) }
        }
    }
}

@Composable
internal fun Panel.PersonScreen(who: String) {
    Section(person(who))
    val linked = debts
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { Action(title("loan")) { go("loan/" + who) } }
        if (linked.values.any { it.person == who }) {
            Box(Modifier.weight(1f)) {
                Action(t("Payment", "دفعة")) { go("pay/" + who) }
            }
        }
    }
    val history = payments.values
    loans.filter { linked[it.id.toString()]?.person == who }.forEach { loan ->
        val key = loan.id.toString()
        val debt = linked.getValue(key)
        val code = debt.currency
        Section(loan.name + " · " + if (loan.type == LoanType.LEND) t("Lent", "أقرضت") else t("Borrowed", "اقترضت"))
        Text(t("Remaining ", "المتبقي ") + remaining(loan, records, code).show(code) + " / " +
            loan.amount.units(code).show(code) + " " + code)
        debt.parts.forEach { part ->
            val paid = history.flatMap { it.allocations }.filter { it.part == part.id }.map { it.amount }.total()
            Text((if (paid == part.amount) "✓ " else "○ ") + part.title + " · " +
                paid.show(code) + " / " + part.amount.show(code))
        }
        debt.group?.let { TextButton({ go("bill/" + it) }) { Text(t("Group details", "تفاصيل المجموعة")) } }
        records.filter { r -> r.loanId == loan.id && history.none { p ->
            p.allocations.any { it.record == r.id.toString() }
        } }.forEach { Text(dateText(it.dateTime.toEpochMilli()) + " · " + it.amount + " " + code) }
    }
    var undo by remember { mutableStateOf<String?>(null) }
    history.filter { linked[it.allocations.first().loan]?.person == who }.forEach { p ->
        val tx = txs.find { it.id.toString() == p.tx }
        Section((tx?.dateTime?.let { dateText(it.toEpochMilli()) } ?: "") + " · " + (tx?.amount ?: ""))
        p.allocations.forEach { a ->
            val debt = linked.getValue(a.loan)
            Text(debt.parts.first { it.id == a.part }.title + " · " + a.amount.show(debt.currency))
        }
        Row {
            TextButton({ go("pay/" + who + "/" + p.tx) }) { Text(t("Edit", "تعديل")) }
            TextButton({ undo = p.tx }) { Text(t("Reverse", "عكس الدفعة")) }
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

@Composable
internal fun Panel.LoanScreen(who: String) {
    var wallet by rememberSaveable { mutableStateOf(accounts.firstOrNull()?.id?.toString().orEmpty()) }
    var name by rememberSaveable { mutableStateOf("") }
    var total by rememberSaveable { mutableStateOf("") }
    var lend by rememberSaveable { mutableStateOf(true) }
    var advance by rememberSaveable { mutableStateOf(true) }
    var label by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var partsText by rememberSaveable { mutableStateOf("[]") }
    val parts = codec.decodeFromString<List<Part>>(partsText)
    val currency = code(wallet)
    Section(person(who))
    Choices(listOf("lend" to t("I lent", "أقرضت"), "borrow" to t("I borrowed", "اقترضت")),
        if (lend) "lend" else "borrow") { lend = it == "lend" }
    Wallet(wallet) { if (parts.isEmpty()) wallet = it }
    Field(t("Purpose", "الغرض"), name) { name = it }
    Field(t("Total", "الإجمالي") + " · " + currency, total) { total = it }
    val sum = runCatching { total.minor(currency) }.getOrNull() ?: 0L
    Expand(t("Itemize loan", "تقسيم المبلغ إلى بنود"), R.drawable.ic_checklist) {
        parts.forEach { p ->
            TextButton({ partsText = codec.encodeToString(parts - p) }) { Text("× " + p.title + " · " + p.amount.show(currency)) }
        }
        Field(t("Item", "البند"), label) { label = it }
        Field(t("Item price", "قيمة البند"), amount) { amount = it }
        val value = runCatching { amount.minor(currency) }.getOrNull() ?: 0L
        OutlinedButton({
            partsText = codec.encodeToString(parts + Part(label, value))
            label = ""; amount = ""
        }, enabled = value > 0 && label.isNotBlank()) { Text(t("Add item", "إضافة بند")) }
    }
    if (parts.isNotEmpty()) Text(t("Allocated ", "الموزع ") + parts.sumOf { it.amount }.show(currency))
    Toggle(t("Record in wallet", "تسجيل في المحفظة"), advance) { advance = it }
    Action(t("Save loan", "حفظ الدين"), sum > 0 && name.isNotBlank() &&
        (parts.isEmpty() || parts.sumOf { it.amount } == sum) && label.isBlank() && amount.isBlank()) {
        runTask(done = back) {
            ledger.createLoan(who, wallet, name, parts.ifEmpty { listOf(Part(name, sum)) }, lend, advance = advance)
        }
    }
}

internal fun Panel.txText(tx: TransactionEntity) = listOfNotNull(
    tx.dateTime?.let { dateText(it.toEpochMilli()) }, tx.title, walletName(tx.accountId.toString()),
    (if (tx.type == TransactionType.INCOME) "+" else "−") + tx.amount
).joinToString(" · ")

@Composable
internal fun Panel.SelectTransaction(options: List<TransactionEntity>, selected: String?, select: (String?) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var count by rememberSaveable { mutableIntStateOf(10) }
    Field(t("Search existing payments", "البحث في المعاملات"), search) { search = it }
    val filtered = options.filter { txText(it).contains(search, ignoreCase = true) }
    filtered.take(count).forEach { tx ->
        val key = tx.id.toString()
        TextButton({ select(if (key == selected) null else key) }) {
            Text((if (key == selected) "✓ " else "") + txText(tx))
        }
    }
    if (filtered.size > count) TextButton({ count += 20 }) { Text(t("More", "المزيد")) }
}

@Composable
internal fun Panel.PayScreen(path: String) {
    val who = path.substringBefore("/")
    val prior = payments[path.substringAfter("/", "")]
    val old = txs.find { it.id.toString() == prior?.tx }
    var wallet by rememberSaveable { mutableStateOf((old?.accountId ?: accounts.firstOrNull()?.id)?.toString().orEmpty()) }
    var existing by rememberSaveable { mutableStateOf(prior?.created == false) }
    var link by rememberSaveable { mutableStateOf(prior?.takeIf { !it.created }?.tx) }
    var text by rememberSaveable { mutableStateOf("{}") }
    val inputs = codec.decodeFromString<Map<String,String>>(text)
    val currency = code(wallet)
    val linked = debts
    val paid = payments.values.filter { it != prior }.flatMap { it.allocations }
    val allocations = mutableListOf<Allocation>()
    var valid = true
    Section(person(who))
    Wallet(wallet) { wallet = it; link = null; text = "{}" }
    loans.forEach { loan ->
        val loanKey = loan.id.toString()
        val d = linked[loanKey] ?: return@forEach
        if (d.person != who || d.currency != currency) return@forEach
        Section(loan.name + if (loan.type == LoanType.LEND) t(" · Collect", " · تحصيل") else t(" · Repay", " · سداد"))
        d.parts.forEach { part ->
            val remaining = part.amount - paid.filter { it.part == part.id }.sumOf { it.amount }
            if (remaining > 0) {
                val value = inputs[part.id] ?: prior?.allocations?.find { it.part == part.id }?.amount?.show(currency).orEmpty()
                fun set(s: String) { text = codec.encodeToString(inputs + (part.id to s)) }
                Field(part.title + " / " + remaining.show(currency), value) { set(it) }
                TextButton({ set(remaining.show(currency)) }) { Text(t("Pay in full", "دفع المتبقي")) }
                if (value.isNotBlank()) {
                    val amount = runCatching { value.minor(currency) }.getOrNull() ?: 0L
                    if (amount !in 1..remaining) valid = false else allocations += Allocation(loanKey, part.id, amount)
                }
            }
        }
    }
    Choices(listOf("new" to t("Cash / new", "نقدي / جديد"), "link" to t("Link transaction", "ربط معاملة")),
        if (existing) "link" else "new") { existing = it == "link" }
    val total = allocations.sumOf { it.amount }
    if (existing) {
        val used = rows.filter { it.kind == "used" }.map { it.id }.toSet()
        SelectTransaction(txs.filter { it.accountId.toString() == wallet &&
            (it.id.toString() !in used || prior?.created == false && it.id.toString() == prior.tx) &&
            it.amount.units(currency) == total }, link) { link = it }
    }
    Action(t("Save payment · ", "حفظ الدفعة · ") + total.show(currency), valid && total > 0 && (!existing || link != null)) {
        runTask(done = back) { ledger.pay(wallet, who, allocations, if (existing) link else null, prior?.tx) }
    }
}
