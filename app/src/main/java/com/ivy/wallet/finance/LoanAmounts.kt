package com.ivy.wallet.finance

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
            if (left > 0) {
                result.getOrPut(group) { mutableListOf() }
                .add(OpenItem(key, loan.name, part, left, loan.accountId?.toString()))
            }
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

internal fun List<OpenItem>.manualSplit(inputs: Map<String, String>, currency: String): List<Allocation> {
    val result = mutableListOf<Allocation>()
    for (item in this) {
        val value = inputs[item.part.id]?.takeIf { it.isNotBlank() } ?: continue
        val amount = value.toMinorOrZero(currency)
        if (amount !in 1..item.left) return emptyList()
        result += Allocation(item.loan, item.part.id, amount)
    }
    return result
}
