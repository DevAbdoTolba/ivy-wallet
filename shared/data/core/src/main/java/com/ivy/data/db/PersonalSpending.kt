package com.ivy.data.db

import com.ivy.data.model.Expense
import com.ivy.data.model.Transaction
import com.ivy.data.model.primitive.PositiveDouble
import javax.inject.Inject

/** Use only for spending reports. Account balance calculations need the original cash flows. */
class PersonalSpending @Inject constructor(private val db: IvyRoomDatabase) {
    suspend fun project(input: List<Transaction>): List<Transaction> {
        val overrides = db.finance.list("reported").associate { it.id to it.body.toDouble() }
        return input.mapNotNull { tx ->
            val amount = overrides[tx.id.value.toString()] ?: return@mapNotNull tx
            if (amount == 0.0) return@mapNotNull null
            if (tx is Expense) tx.copy(value = tx.value.copy(
                amount = requireNotNull(PositiveDouble.from(amount).getOrNull())
            )) else tx
        }
    }
}
