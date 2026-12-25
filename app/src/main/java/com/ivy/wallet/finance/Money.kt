package com.ivy.wallet.finance

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency
import java.util.UUID
import kotlinx.serialization.Serializable

internal fun id() = UUID.randomUUID().toString()
internal fun String.uuid(): UUID = UUID.fromString(this)
internal fun scale(code: String) = runCatching {
    Currency.getInstance(code).defaultFractionDigits.coerceAtLeast(0)
}.getOrDefault(2)

internal fun String.normalized() = map {
    when (it) {
        '٫' -> '.'
        '٬' -> ','
        else -> it.digitToIntOrNull()?.digitToChar() ?: it
    }
}.joinToString("").replace(Regex("[\\u200e\\u200f\\u061c]"), "").trim()

internal fun String.minor(code: String): Long {
    val n = normalized()
    require(n.matches(Regex("[+-]?(?:\\d+|\\d{1,3}(?:,\\d{3})+)(?:\\.\\d+)?")))
    return n.replace(",", "").toBigDecimal().movePointRight(scale(code)).longValueExact()
}
internal fun Double.units(code: String) = BigDecimal.valueOf(this)
    .movePointRight(scale(code)).setScale(0, RoundingMode.HALF_UP).longValueExact()
internal fun Long.show(code: String) = BigDecimal.valueOf(this, scale(code)).toPlainString()
internal fun Long.legacy(code: String): Double = show(code).toDouble().also {
    require(it.units(code) == this)
}
internal fun Iterable<Long>.total() = fold(0L, Math::addExact)

@Serializable
internal data class Person(val name: String, val id: String = id())

@Serializable
internal data class Part(val title: String, val amount: Long, val id: String = id())

@Serializable
internal data class Debt(
    val person: String, val currency: String, val parts: List<Part>,
    val group: String? = null,
    val itemized: Boolean = false,
    val remainderId: String? = null
)

@Serializable
internal data class Allocation(
    val loan: String, val part: String, val amount: Long, val record: String = id()
)

@Serializable
internal data class Payment(
    val tx: String, val allocations: List<Allocation>, val created: Boolean,
    val previous: String? = null
)

@Serializable
internal data class Line(
    val title: String, val price: Long, val quantity: Int = 1,
    val owners: List<String> = emptyList(), val uncertain: Boolean = false,
    val id: String = id()
) {
    val amount get() = Math.multiplyExact(price, quantity.toLong())
}

@Serializable
internal data class Receipt(
    val currency: String, val photos: List<String> = emptyList(),
    val merchant: String = "", val date: String = "", val lines: List<Line> = emptyList(),
    val printedTotal: Long? = null, val text: String = ""
)

internal const val ME = "me"
internal const val SHOP = "shop"

@Serializable
internal data class Movement(
    val from: String, val to: String, val amount: Long, val tx: String? = null,
    val id: String = id(), val wallet: String? = null
)

@Serializable
internal data class Bill(
    val title: String, val wallet: String, val currency: String, val id: String = id(),
    val people: List<String> = listOf(ME), val items: List<Line> = emptyList(),
    val paid: List<Movement> = emptyList(), val closed: Boolean = false,
    val receipt: String? = null, val settlement: List<Movement> = emptyList(),
    val updated: Long = System.currentTimeMillis()
) {
    val total get() = items.map { it.amount }.total()
    fun shares(): Map<String, Long> {
        val due = people.associateWith { 0L }.toMutableMap()
        items.forEach { item ->
            val owners = item.owners.ifEmpty { people }.distinct()
            val base = item.amount / owners.size
            val extra = (item.amount % owners.size).toInt()
            // Stable tie breaking keeps every minor unit, including negative discounts.
            owners.forEachIndexed { index, who ->
                val correction = if (index < kotlin.math.abs(extra)) extra.compareTo(0) else 0
                due[who] = Math.addExact(due.getValue(who), base + correction)
            }
        }
        return due
    }
    fun net(): Map<String, Long> {
        val balance = shares().mapValues { Math.negateExact(it.value) }.toMutableMap()
        for (p in paid) {
            require(p.amount > 0 && p.from != p.to)
            balance[p.from] = Math.addExact(balance.getValue(p.from), p.amount)
            if (p.to != SHOP) balance[p.to] = Math.subtractExact(balance.getValue(p.to), p.amount)
        }
        return balance
    }
    fun settle(): List<Movement> {
        require(total > 0 && shares().values.all { it >= 0 })
        require(paid.filter { it.to == SHOP }.map { it.amount }.total() == total)
        val left = net().toMutableMap()
        val transfers = mutableListOf<Movement>()
        for (debtor in people.filter { left.getValue(it) < 0 }) {
            for (creditor in people.filter { left.getValue(it) > 0 }) {
                val amount = minOf(-left.getValue(debtor), left.getValue(creditor))
                if (amount <= 0) break
                transfers += Movement(debtor, creditor, amount)
                left[debtor] = left.getValue(debtor) + amount
                left[creditor] = left.getValue(creditor) - amount
            }
        }
        check(left.values.all { it == 0L })
        return transfers
    }
}

internal fun String.toMinorOrZero(currency: String): Long =
    runCatching { removeSuffix(".").minor(currency) }.getOrDefault(0L)
