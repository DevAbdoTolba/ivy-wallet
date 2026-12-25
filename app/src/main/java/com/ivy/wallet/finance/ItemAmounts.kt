package com.ivy.wallet.finance

import java.math.BigDecimal

private const val THOUSANDS_GROUP_SIZE = 3

// Formatting for display adds trailing zeroes. In the editor, 6 must still accept another digit.
internal fun Long.editPrice(currency: String): String =
    BigDecimal.valueOf(this, scale(currency)).abs().stripTrailingZeros().toPlainString()

internal fun String.itemPrice(currency: String): Long? {
    val text = normalized()
    // Only accept a decimal comma when it cannot also be a thousands group.
    val decimal = when {
        text.startsWith(".") -> "0$text"
        '٬' !in this && ',' in text && '.' !in text && scale(currency) >= THOUSANDS_GROUP_SIZE &&
            text.matches(Regex("[0-9]+,[0-9]{3}")) -> return null
        '٬' !in this && text.matches(Regex("[0-9]+,[0-9]{0,2}")) -> text.replace(',', '.')
        else -> text
    }
    return runCatching { decimal.removeSuffix(".").minor(currency) }.getOrNull()?.takeIf { it > 0L }
}

internal data class ItemTotals(val line: Long, val total: Long, val remaining: Long?)

internal fun itemTotals(
    lines: List<Line>,
    editing: Line?,
    unit: Long,
    quantity: Int,
    target: Long?
): ItemTotals? = try {
    val amount = Math.multiplyExact(unit, quantity.toLong())
    // Substitute in place, in the same order that will be written to the receipt.
    val subtotal = lines.fold(0L) { sum, line ->
        Math.addExact(sum, if (line.id == editing?.id) amount else line.amount)
    }
    val total = if (editing == null) Math.addExact(subtotal, amount) else subtotal
    ItemTotals(amount, total, target?.let { Math.subtractExact(it, total) })
} catch (_: ArithmeticException) {
    null
}
