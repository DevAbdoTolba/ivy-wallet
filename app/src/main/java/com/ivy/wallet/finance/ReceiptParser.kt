package com.ivy.wallet.finance

// Arabic CTC emits visual left-to-right tokens. Restore logical word order while
// keeping digits, decimal points and Latin codes in their original order.
internal fun logicalText(raw: String): String {
    if (raw.none { it.isLetter() && it in '\u0600'..'\u06ff' }) return raw
    return Regex("[a-zA-Z0-9٠-٩۰-۹.,٫٬/+-]+|.").findAll(raw).map { it.value }
        .toList().asReversed().joinToString("")
}

internal data class Reading(val text: String, val score: Float)

internal fun Receipt.extract(readings: List<Reading>): Receipt {
    val price = Regex("-?\\d[\\d,]*(?:\\.\\d+)?")
    val dateField = Regex("\\d{1,4}[-/]\\d{1,2}[-/]\\d{1,4}")
    val totalField = Regex("(?i)\\b(?:grand\\s+)?total\\b|[اإ]جمالي|المجموع")
    val discount = Regex("(?i)discount|خصم")
    var printed = printedTotal
    var whenText = date
    val found = mutableListOf<Line>()
    for (reading in readings) {
        val s = reading.text.normalized()
        val day = dateField.find(s)
        if (day != null) { whenText = day.value; continue }
        if (Regex("(?i)subtotal|sub total|cash|change|الباقي|المجموع الفرعي").containsMatchIn(s)) continue
        val numbers = price.findAll(s).toList()
        val last = numbers.lastOrNull() ?: continue
        val amount = runCatching { last.value.minor(currency) }.getOrNull() ?: continue
        if (totalField.containsMatchIn(s)) { printed = amount; continue }
        val title = price.replace(s, "").replace("×", "").trim(' ', ':', '-', 'x')
        if (title.isEmpty() || amount == 0L) continue
        val count = numbers.first().value.toIntOrNull()?.takeIf { it in 1..999 } ?: 1
        val unit = numbers.getOrNull(numbers.size - 2)?.value?.let { runCatching { it.minor(currency) }.getOrNull() }
        val multi = numbers.size >= 3 && unit != null && unit * count == amount
        found += Line(title, when {
            discount.containsMatchIn(s) && amount > 0 -> -amount
            multi -> unit!!
            else -> amount
        }, if (multi) count else 1, uncertain = reading.score < .86f || numbers.size > 1 && !multi)
    }
    return copy(merchant = merchant.ifBlank { readings.firstOrNull()?.text.orEmpty() },
        date = whenText, lines = lines + found, printedTotal = printed,
        text = (text + "\n" + readings.joinToString("\n") { it.text }).trim())
}
