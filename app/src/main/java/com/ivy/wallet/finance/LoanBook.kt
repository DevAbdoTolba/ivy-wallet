package com.ivy.wallet.finance

import androidx.compose.ui.graphics.toArgb
import androidx.room.withTransaction
import com.ivy.base.model.LoanRecordType
import com.ivy.data.db.entity.LoanEntity
import com.ivy.data.db.entity.LoanRecordEntity
import com.ivy.data.model.LoanType
import com.ivy.legacy.datamodel.temp.toLegacyDomain
import com.ivy.loans.loan.data.DisplayLoan
import com.ivy.wallet.domain.deprecated.logic.model.CreateLoanData
import com.ivy.wallet.ui.theme.Ivy
import java.time.ZoneId

/** Never net receivables against payables or add amounts in different currencies. */
internal data class BookKey(val person: String?, val group: LoanBalance, val standalone: String?)

internal data class LoanBook(
    val key: BookKey,
    val name: String,
    val loans: List<LoanEntity>,
    val records: List<LoanRecordEntity>,
    val principal: Long,
    val paid: Long
) {
    val currency get() = key.group.currency
    val left get() = (principal - paid).coerceAtLeast(0L)
    val first get() = loans.first()
    val collect get() = key.group.type == LoanType.LEND
}

internal fun LoanBook.display(): DisplayLoan {
    val progress = if (principal > 0) (paid.toDouble() / principal).coerceIn(0.0, 1.0) else 1.0
    val percent = java.lang.String.format(java.util.Locale.ROOT, "%.2f", progress * 100)
    val title = first.toLegacyDomain().copy(
        name = name,
        color = first.color.takeIf { it != 0 } ?: Ivy.toArgb()
    )
    return DisplayLoan(
        loan = title,
        loanTotalAmount = principal.legacy(currency),
        amountPaid = paid.coerceAtMost(principal).legacy(currency),
        currencyCode = currency,
        formattedDisplayText = "${paid.show(currency)} $currency / ${principal.show(currency)} $currency ($percent%)",
        percentPaid = progress
    )
}

internal fun loanBooks(
    loans: List<LoanEntity>,
    records: List<LoanRecordEntity>,
    debts: Map<String, Debt>,
    people: Map<String, Person>,
    currencyOf: (String) -> String
): List<LoanBook> {
    val byLoan = records.filterNot { it.isDeleted }.groupBy { it.loanId }
    return loans.filterNot { it.isDeleted }.groupBy { loan ->
        val id = loan.id.toString()
        val debt = debts[id]
        val currency = debt?.currency ?: currencyOf(loan.accountId?.toString().orEmpty())
        BookKey(debt?.person, LoanBalance(loan.type, currency), if (debt == null) id else null)
    }.map { (key, members) ->
        val currency = key.group.currency
        val entries = members.flatMap { byLoan[it.id].orEmpty() }.sortedByDescending { it.dateTime }
        var principal = 0L
        var paid = 0L
        for (loan in members) {
            val history = byLoan[loan.id].orEmpty()
            val increases = history.filter { !it.interest && it.loanRecordType == LoanRecordType.INCREASE }
                .map { (it.convertedAmount ?: it.amount).units(currency) }.total()
            val total = Math.addExact(loan.amount.units(currency), increases)
            // A legacy overpayment belongs to this loan only.
            val left = remaining(loan, history, currency).coerceIn(0L, total)
            principal = Math.addExact(principal, total)
            paid = Math.addExact(paid, total - left)
        }
        LoanBook(key, people[key.person]?.name ?: members.first().name, members, entries, principal, paid)
    }
}

internal fun List<LoanBook>.outstanding(type: LoanType): String =
    filter { it.key.group.type == type && it.left > 0 }.groupBy { it.currency }
        .map { (currency, books) -> books.map { it.left }.total().show(currency) + " " + currency }
        .joinToString(" · ")

internal suspend fun Ledger.addFromIvy(
    data: CreateLoanData,
    person: String? = null
): java.util.UUID = db.withTransaction {
    val name = data.name.trim()
    val wallet = requireNotNull(data.account).id.toString()
    val currency = code(wallet)
    val amount = data.amount.units(currency)
    require(amount > 0 && amount.legacy(currency) == data.amount && name.isNotEmpty())
    val who = if (person != null) {
        requireNotNull(load<Person>("person", person))
    } else {
        val matches = rows.list("person").map { it.read<Person>() }.filter { it.name.trim().equals(name, true) }
        require(matches.size <= 1)
        matches.singleOrNull() ?: Person(name).also { save("person", it.id, it) }
    }
    val title = data.note?.takeIf { it.isNotBlank() } ?: name
    val loan = LoanEntity(
        name = title,
        type = data.type,
        accountId = wallet.uuid(),
        amount = data.amount,
        dateTime = data.dateTime,
        note = data.note,
        color = data.color.toArgb(),
        icon = data.icon
    )
    db.writeLoanDao.save(loan)
    val key = loan.id.toString()
    save("debt", key, Debt(who.id, currency, listOf(Part(title, amount))))
    if (data.createLoanTransaction) {
        val signed = if (data.type == LoanType.LEND) -amount else amount
        val tx = post(wallet, signed, name, data.dateTime.atZone(ZoneId.systemDefault()).toInstant())
        save("used", tx, key)
    }
    loan.id
}

/** Keep the unnamed balance in sync without renaming any explicit items or changing allocation IDs. */
internal suspend fun Ledger.updateLoanTitle(loan: LoanEntity, title: String, note: String?): Unit = db.withTransaction {
    val key = loan.id.toString()
    val debt = requireNotNull(load<Debt>("debt", key))
    val rest = debt.unassigned()
    if (rest != null && rest.title == loan.name) {
        val parts = debt.parts.map { if (it.id == rest.id) it.copy(title = title) else it }
        save("debt", key, debt.copy(parts = parts))
    }
    db.writeLoanDao.save(loan.copy(name = title, note = note))
}

/** Editing a checklist never changes the principal, deletes a payment or detaches an allocation. */
internal suspend fun Ledger.saveItems(
    key: String,
    before: Debt,
    items: List<Part>,
    remainder: String? = null
): Unit = db.withTransaction {
    require(load<Debt>("debt", key) == before)
    require(items.isNotEmpty() && items.distinctBy { it.id }.size == items.size)
    require(items.all { it.title.isNotBlank() && it.amount > 0 })
    require(items.map { it.amount }.total() == before.parts.map { it.amount }.total())
    val applied = rows.list("payment").flatMap { it.read<Payment>().allocations }.filter { it.loan == key }
    for ((item, payments) in applied.groupBy { it.part }) {
        require(items.single { it.id == item }.amount >= payments.map { it.amount }.total())
    }
    require(remainder == null || items.last().id == remainder)
    save("debt", key, before.copy(parts = items, itemized = items.first().id != remainder, remainderId = remainder))
}

internal suspend fun Ledger.deleteUnpaidLoan(key: String, before: Debt): Unit = db.withTransaction {
    require(before.group == null && load<Debt>("debt", key) == before)
    require(db.loanRecordDao.findAllByLoanId(key.uuid()).isEmpty())
    require(db.transactionDao.findAll().none { it.loanId == key.uuid() })
    require(rows.list("payment").none { it.read<Payment>().allocations.any { part -> part.loan == key } })
    // An existing wallet movement is real money. Unlink it without changing that balance.
    rows.list("used").filter { it.read<String>() == key }.forEach { rows.remove("used", it.id) }
    rows.remove("debt", key)
    db.writeLoanDao.deleteById(key.uuid())
}
