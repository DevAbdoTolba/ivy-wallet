package com.ivy.wallet.finance

import com.ivy.base.model.LoanRecordType
import com.ivy.data.db.entity.LoanEntity
import com.ivy.data.db.entity.LoanRecordEntity
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/** A person's balance is always separate from cash accounts, and never nets opposing debts. */
internal data class LoanAccount(val books: List<LoanBook>) {
    val anchor get() = books.first().first.id
    val person get() = books.first().key.person
    val name get() = books.first().name
    val open get() = books.any { it.left > 0 }
    val loans get() = books.flatMap { it.loans }
    val latest get() = loans.maxBy { it.dateTime ?: LocalDateTime.MIN }
}

internal fun List<LoanBook>.accountsByPerson(): List<LoanAccount> =
    groupBy { it.key.person to it.key.standalone }.values.map { LoanAccount(it) }

internal fun LoanBook.singleLoan(id: UUID): LoanBook {
    if (loans.size == 1) return this
    val loan = loans.single { it.id == id }
    val history = records.filter { it.loanId == id }
    val increases = history.filter { !it.interest && it.loanRecordType == LoanRecordType.INCREASE }
        .map { (it.convertedAmount ?: it.amount).units(currency) }.total()
    val original = Math.addExact(loan.amount.units(currency), increases)
    val left = remaining(loan, history, currency).coerceIn(0L, original)
    return copy(loans = listOf(loan), records = history, principal = original, paid = original - left)
}

internal data class LoanActivity(
    val book: LoanBook,
    val loan: LoanEntity,
    val record: LoanRecordEntity?,
    val date: LocalDateTime?,
    val amount: Long,
    val reason: String?,
    val transaction: String?
)

internal fun LoanEntity.purpose(debt: Debt?, person: String): String? {
    val reason = note?.trim()?.takeIf { it.isNotEmpty() }
        ?: name.takeUnless { it.equals(person, ignoreCase = true) }
    val items = debt?.parts?.filterNot { it.id == debt.remainderId }
        ?.takeIf { debt.itemized || it.size > 1 }
        ?.joinToString(" + ") { it.title }
    return reason ?: items?.takeIf { it.isNotBlank() }
}

/** One bank movement can cover several items and loans. Show it only once in the account. */
internal fun LoanAccount.activity(
    debts: Map<String, Debt>,
    payments: Collection<Payment>,
    advances: Map<String, String>
): List<LoanActivity> {
    val paymentByRecord = payments.flatMap { p -> p.allocations.map { it.record to p } }.toMap()
    val seen = mutableSetOf<String>()
    val events = mutableListOf<LoanActivity>()
    val zone = ZoneId.systemDefault()
    for (book in books) {
        val members = book.loans.associateBy { it.id }
        for (loan in book.loans) {
            val key = loan.id.toString()
            events += LoanActivity(
                book, loan, null, loan.dateTime, loan.amount.units(book.currency),
                loan.purpose(debts[key], name), advances[key]
            )
        }
        for (record in book.records) {
            val payment = paymentByRecord[record.id.toString()]
            if (payment != null && !seen.add(payment.tx)) continue
            val loan = members.getValue(record.loanId)
            val parts = payment?.allocations?.mapNotNull { a ->
                debts[a.loan]?.parts?.find { it.id == a.part }?.title?.takeUnless { it == name }
            }?.distinct()
            val amount = payment?.allocations?.map { it.amount }?.total()
                ?: (record.convertedAmount ?: record.amount).units(book.currency)
            events += LoanActivity(
                book, loan, record, record.dateTime.atZone(zone).toLocalDateTime(), amount,
                parts?.takeIf { it.isNotEmpty() }?.joinToString(" + ")
                    ?: record.note?.takeIf { it.isNotBlank() && it != name }
                    ?: loan.purpose(debts[loan.id.toString()], name),
                payment?.tx
            )
        }
    }
    return events.sortedByDescending { it.date }
}
