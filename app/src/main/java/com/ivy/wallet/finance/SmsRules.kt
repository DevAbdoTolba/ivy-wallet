package com.ivy.wallet.finance

import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlinx.serialization.Serializable

internal fun ByteArray.digest() = MessageDigest.getInstance("SHA-256").digest(this)
    .joinToString("") { "%02x".format(java.util.Locale.ROOT, it.toInt() and 255) }

internal fun week(day: LocalDate) =
    day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()

internal enum class Kind { EXPENSE, INCOME, TRANSFER, FEE, REFUND, BALANCE, IGNORE }

@Serializable
internal data class Notice(
    val sender: String, val body: String, val at: Long, val historical: Boolean = false,
    val status: String = "review", val transactions: List<String> = emptyList(),
    val reference: String = "", val rule: String? = null, val reason: String = "",
    val group: String? = null, val wallet: String? = null
) {
    val key get() = "$sender|$at|$body".toByteArray().digest()
}

@Serializable
internal data class Rule(
    val sender: String, val pattern: String, val kind: Kind, val wallet: String,
    val destination: String? = null, val trustedBalance: Boolean = false, val id: String = id()
)

internal data class Parsed(
    val amount: Long, val fee: Long, val balance: Long?, val reference: String,
    val merchant: String, val date: String
)
internal val fields = listOf("amount", "fee", "balance", "ref", "merchant", "date", "other")
// Android uses ICU, which rejects an unmatched closing brace even though the JDK accepts it.
// Keep template parsing out of the startup path for inbox filtering and manual paste.
private val marker by lazy { Regex("\\{([a-z]+)\\}") }
private const val NUMBER = "(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\\.[0-9]+)?"
private fun clean(s: String) = s.normalized().replace(Regex("\\s+"), " ")
internal fun Rule.parse(body: String, currency: String): Parsed? = runCatching {
    val patternText = clean(pattern)
    val slots = marker.findAll(patternText).toList()
    require(slots.size <= 12 && body.length <= 4096)
    require(marker.replace(patternText, "").any { it.isLetter() })
    val names = slots.map { it.groupValues[1] }
    require(names.all { it in fields } && names.filter { it != "other" }.groupingBy { it }
        .eachCount().values.all { it == 1 })
    val parts = marker.split(patternText)
    // Match literals in order. Ambiguous boundaries require human review.
    var rest = clean(body)
    require(rest.startsWith(parts.first(), true))
    rest = rest.drop(parts.first().length)
    val values = mutableMapOf<String, String>()
    for ((i, name) in names.withIndex()) {
        val next = parts[i + 1]
        val length = when {
            next.isEmpty() -> { require(i == names.lastIndex); rest.length }
            name in listOf("amount", "balance", "fee") ->
                requireNotNull(Regex("^[+-]?$NUMBER").find(rest)).value.length
            else -> rest.indexOf(next, ignoreCase = true)
        }
        require(length > 0 && rest.drop(length).startsWith(next, true))
        values[name] = rest.take(length).trim()
        rest = rest.drop(length + next.length)
    }
    require(rest.isEmpty())
    val amount = values["amount"]?.minor(currency) ?: 0L
    val fee = values["fee"]?.minor(currency) ?: 0L
    val balance = values["balance"]?.minor(currency)
    require(fee >= 0 && amount >= 0)
    when (kind) {
        Kind.BALANCE -> require(balance != null && amount == 0L && fee == 0L)
        Kind.IGNORE -> Unit
        Kind.FEE -> require((fee > 0) xor (amount > 0))
        else -> require(amount > 0)
    }
    Parsed(amount, fee, balance, values["ref"].orEmpty(),
        values["merchant"] ?: sender, values["date"].orEmpty())
}.getOrNull()

@Serializable
internal data class Checkpoint(
    val wallet: String, val target: Long, val delta: Long, val time: Long, val source: String,
    val state: String = "pending", val transaction: String? = null
)

private val securityCode = Regex(
    "(?i)\\b(OTP|PIN|passcode|password)\\b|verification code|one.time (code|password)|رمز (التحقق|الدخول|التأكيد)|كلمة (السر|المرور)|رقم سري"
)

internal fun blocked(body: String) = securityCode.containsMatchIn(body)
