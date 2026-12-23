package com.ivy.wallet.finance

import androidx.room.withTransaction
import com.ivy.data.db.entity.LoanEntity
import com.ivy.data.model.LoanType

/** One repayment can only move money in one direction and one currency. */
internal data class LoanBalance(val type: LoanType, val currency: String)

internal data class OpenItem(
    val loan: String,
    val title: String,
    val part: Part,
    val left: Long,
    val wallet: String?
)

internal fun openItems(
    who: String,
    loans: List<LoanEntity>,
    debts: Map<String, Debt>,
    payments: Collection<Payment>,
    replacing: String? = null
): Map<LoanBalance, List<OpenItem>> {
    val paid = payments.asSequence().filter { it.tx != replacing }
        .flatMap { it.allocations }.groupingBy { it.part }
        .fold(0L) { sum, item -> Math.addExact(sum, item.amount) }
    val result = linkedMapOf<LoanBalance, MutableList<OpenItem>>()
    for (loan in loans.sortedWith(compareBy({ it.dateTime }, { it.id }))) {
        if (loan.isDeleted) continue
        val key = loan.id.toString()
        val debt = debts[key]?.takeIf { it.person == who } ?: continue
        val group = LoanBalance(loan.type, debt.currency)
        for (part in debt.parts) {
            val left = part.amount - (paid[part.id] ?: 0L)
            if (left > 0) result.getOrPut(group) { mutableListOf() }
                .add(OpenItem(key, loan.name, part, left, loan.accountId?.toString()))
        }
    }
    return result
}

/** Default to the oldest loan, preserving the order of its items. Never truncate a payment. */
internal fun List<OpenItem>.distribute(amount: Long): List<Allocation> {
    if (amount <= 0L) return emptyList()
    var rest = amount
    val allocations = mutableListOf<Allocation>()
    for (item in this) {
        val applied = minOf(rest, item.left)
        allocations.add(Allocation(item.loan, item.part.id, applied))
        rest -= applied
        if (rest == 0L) return allocations
    }
    return emptyList()
}

internal suspend fun Ledger.startLoan(
    person: Person,
    newPerson: Boolean,
    wallet: String,
    currency: String,
    total: Long,
    purpose: String,
    parts: List<Part>,
    lend: Boolean,
    advance: Boolean
) = db.withTransaction {
    require(total > 0 && currency == code(wallet))
    if (newPerson) {
        require(person.name.isNotBlank() && rows.get("person", person.id) == null)
        require(rows.list("person").none { it.read<Person>().name.trim().equals(person.name, true) })
        save("person", person.id, person)
    }
    val title = purpose.trim().ifEmpty { person.name }
    val items = parts.ifEmpty { listOf(Part(title, total)) }
    require(items.map { it.amount }.total() == total)
    createLoan(person.id, wallet, title, items, lend, advance = advance)
}
