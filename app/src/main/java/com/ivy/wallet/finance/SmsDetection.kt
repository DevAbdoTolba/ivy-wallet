package com.ivy.wallet.finance

// Keep the matched text intact. Normalization is only for matching and for editor offsets.
private val secret = Regex(
    """(?i)\b(otp|pin|passcode|password|cvv)\b|(?:verification|security|one.time|confirmation|purchase|payment|authentication|authori[sz]ation|access) (?:code|password)|do not share|never share|(?:كود|رمز|رقم) (?:ال)?(?:تحقق|دخول|تأكيد|تاكيد|تفعيل|مصادقة|شراء|دفع|سري|سرى|مرور|أمان)|(?:الكود|الرمز|الرقم) (?:ال)?سر[يى]|كلمة (?:السر|المرور)|عدم مشاركته|لا تشارك|(?:code|كود|رمز)\s*(?:is|هو|:)?\s*[0-9]{4,8}\b"""
)
private val purchase = Regex("""(?i)purchase|payment|transaction|pay\b|shop|شراء|الشرائية|دفع|سداد|التاجر""")
private val incomplete = Regex(
    """(?i)declin|cancel|reject|fail|unsuccessful|insufficient|pending|request|attempt|not (?:yet )?(?:paid|completed|debited|processed|charged|credited)|to (?:pay|complete|confirm)|authori[sz]ation|would be|could be|if you pay|will be|scheduled|due\b|reversed|expiry|expir(?:es|ed)|لم يتم|لم يكتمل|لم تخصم|لم تتم|لإتمام|لاتمام|لتأكيد|لتاكيد|رفض|مرفوض|غير ناجح|فشل|تعذر|إلغاء|الغاء|طلب |قيد|معلق|سيتم|الرصيد غير|غير كاف|انتهت صلاحية"""
)
private val incoming = Regex("""(?i)\b(?:received|credited|deposited)\b|استلمت|(?:تم |تمت )(?:إيداع|ايداع|إضافة|اضافة)|تحويل وارد""")
private val outgoing = Regex("""(?i)\b(?:paid|charged|debited|withdrawn|spent|purchased)\b|(?:تم |تمت )(?:خصم|سحب|دفع|شراء|سداد)|قمت (?:بسحب|بشراء|بدفع)""")
private val refunded = Regex("""(?i)\brefunded\b|تم (?:رد|استرداد)""")
private val feeWord = Regex("""(?i)\b(?:fees?|tax|commission)\b|رسوم|ضريبة|عمولة""")
private val money = Regex("""(?<![0-9.,])(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\.[0-9]+)?(?![0-9])""")
private val currencyWord = Regex("""(?i)(?<![a-z])(?:egp|usd|sar|aed|eur|gbp|kwd|qar|bhd|omr|jod|cad|inr|chf|jpy)(?![a-z])|جنيه(?:اً|ا)?|ج\.م|جم\b|ريال|درهم|[$€£]""")
private fun String.currencyCode() = when (lowercase()) {
    "جنيه", "جنيها", "جنيهاً", "ج.م", "جم" -> "EGP"
    "ريال" -> "SAR"
    "درهم" -> "AED"
    "€" -> "EUR"
    "£" -> "GBP"
    else -> uppercase()
}

internal fun blocked(body: String) = secret.containsMatchIn(clean(body))
internal fun pendingPayment(body: String) = incomplete.containsMatchIn(clean(body))

// Never persist or pass an authentication code to the template editor, backup or WorkManager.
// Keep only a currency-adjacent purchase amount, even when an old version already ingested the SMS.
internal fun Notice.safeNotice(): Notice? {
    if (!blocked(body)) return this
    val text = clean(body)
    if (!purchase.containsMatchIn(text) || historical && status == "review" && wallet == null) return null
    val price = money.findAll(text).mapNotNull { m ->
        val left = text.take(m.range.first).trimEnd()
        val right = text.drop(m.range.last + 1).trimStart()
        val currency = currencyWord.findAll(left).lastOrNull()?.takeIf { it.range.last == left.lastIndex }
            ?: currencyWord.find(right)?.takeIf { it.range.first == 0 }
        if (currency == null || Regex("""(?i)(?:otp|code|كود|سري|سرى|رمز)\s*(?:is|هو|:)?$""").containsMatchIn(left)) null
        else m.value + " " + currency.value.currencyCode()
    }.singleOrNull()
    return copy(
        body = "Payment authorization · طلب دفع" + (price?.let { " · $it" } ?: ""),
        authorization = true, originalKey = key, rule = null, reason = "authorization"
    )
}

internal fun suggestedKind(body: String): Kind {
    val text = clean(body)
    return when {
        blocked(text) || pendingPayment(text) -> Kind.IGNORE
        refunded.containsMatchIn(text) || text.contains("refund", true) -> Kind.REFUND
        incoming.containsMatchIn(text) || Regex("إيداع|ايداع|وارد").containsMatchIn(text) -> Kind.INCOME
        else -> Kind.EXPENSE
    }
}

private val dateOrTime = Regex("""(?<![0-9])(?:[0-9]{1,4}[-/.][0-9]{1,2}(?:[-/.][0-9]{2,4})?|[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)(?![0-9])""")
private val reference = Regex("""(?i)(?:\bref(?:erence)?(?: no\.?)?|\bid|رقم مرجعي|مرجع[ىي]?|رقم العملية)\s*[:#-]?\s*([a-z0-9][a-z0-9_-]*)""")
private val party = Regex("""(?i)(?:\bfrom |\bat | من | لدى | عند )(.*?)(?=\s+(?:رقم مرجع|يوم |الساعة |ref\b|reference\b|on [0-9]|balance\b|fees?\b|[0-9]{1,2}[:/-]))""")
private val balanceLabel = Regex("""(?:balance|رصيدك|رصيد|المتاح|الحالي|المتبقي|الجديد)$""")
private val feeLabel = Regex("""(?:fees?|tax|commission|رسوم|ضريبة|عمولة)$""")
private val amountLabel = Regex("""(?:paid|credited|debited|received|withdrawn|spent|charged|amount|خصم|سحب|إيداع|ايداع|دفع|مبلغ|بقيمة|استلمت)$""")

internal data class Detection(val pattern: String, val kind: Kind, val certain: Boolean)
internal fun detect(body: String, currency: String): Detection {
    val text = clean(body)
    if (text.length > 4096 || blocked(text)) return Detection("", Kind.IGNORE, false)
    val ranges = mutableListOf<FieldRange>()
    var ambiguous = false
    fun mark(role: String, range: IntRange) {
        if (ranges.any { it.start <= range.last && it.end > range.first }) return
        if (role != "other" && ranges.any { it.role == role }) {
            ambiguous = true
            return
        }
        ranges += FieldRange(role, range.first, range.last + 1)
    }
    reference.findAll(text).forEach { mark("ref", it.groups[1]!!.range) }
    money.findAll(text).forEach { match ->
        val before = text.take(match.range.first).lowercase().trimEnd()
        val after = text.drop(match.range.last + 1).trimStart()
        val prefix = currencyWord.findAll(before).lastOrNull()?.takeIf { it.range.last == before.lastIndex }
        val label = before.dropLast(prefix?.value?.length ?: 0).trimEnd(' ', ':', '=')
        val role = when {
            balanceLabel.containsMatchIn(label) -> "balance"
            feeLabel.containsMatchIn(label) -> "fee"
            amountLabel.containsMatchIn(label) || prefix != null ||
                currencyWord.find(after)?.range?.first == 0 -> "amount"
            else -> null
        }
        if (role != null) mark(role, match.range)
    }
    dateOrTime.findAll(text).forEach {
        mark(if (':' in it.value) "other" else "date", it.range)
    }
    party.find(text)?.groups?.get(1)?.let {
        if (it.value.any(Char::isLetter) && it.value.none(Char::isDigit)) mark("merchant", it.range)
    }
    val roles = ranges.map { it.role }
    val debit = outgoing.containsMatchIn(text)
    val credit = incoming.containsMatchIn(text)
    val refund = refunded.containsMatchIn(text)
    val kind = when {
        "amount" in roles -> suggestedKind(text)
        "fee" in roles -> Kind.FEE
        "balance" in roles -> Kind.BALANCE
        else -> suggestedKind(text)
    }
    val known = when (kind) {
        Kind.EXPENSE -> debit && !credit && !refund
        Kind.INCOME -> credit && !debit && !refund
        Kind.REFUND -> refund && !debit
        Kind.FEE -> debit && !credit
        else -> false
    }
    val certain = known && !ambiguous && !pendingPayment(text) &&
        currencyWord.findAll(text).any() && currencyMatches(text, currency) &&
        (!feeWord.containsMatchIn(text) || "fee" in roles)
    return Detection(text.template(ranges), kind, certain)
}

internal fun currencyMatches(body: String, code: String) =
    currencyWord.findAll(clean(body)).all { it.value.currencyCode() == code }

internal fun suggestedPattern(body: String) = detect(body, "EGP").pattern
