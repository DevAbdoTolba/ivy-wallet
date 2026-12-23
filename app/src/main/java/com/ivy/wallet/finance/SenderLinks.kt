package com.ivy.wallet.finance

import android.content.Context
import android.provider.Telephony
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** The address is the key. The independent sender cursor exists only while watching. */
@Serializable
internal data class SenderLink(val wallet: String, val automatic: Boolean = false)

internal suspend fun Ledger.connect(
    sender: String,
    wallet: String,
    watching: Boolean,
    now: Long = System.currentTimeMillis()
) = db.withTransaction {
    require(sender.isNotBlank() && sender == sender.trim())
    code(wallet)
    val old = load<SenderLink>("link", sender)
    if (old?.wallet != wallet) {
        save("link", sender, SenderLink(wallet))
        rows.remove("sender", sender)
        rows.remove("scan", sender)
    }
    if (!watching) rows.remove("sender", sender)
    else if (rows.get("sender", sender) == null) save("sender", sender, now)
}

internal suspend fun Ledger.disconnect(sender: String) = db.withTransaction {
    rows.remove("sender", sender)
    rows.remove("link", sender)
    rows.remove("scan", sender)
    // Keep old rules and transactions. Unlinked senders are never scanned.
}

internal suspend fun Ledger.ignore(sms: Notice) = db.withTransaction {
    val current = requireNotNull(load<Notice>("sms", sms.key))
    require(current.status == "review")
    save("sms", sms.key, current.copy(status = "ignored"))
}

/** Only sender names are read here. Text is queried separately for an exact selected address. */
internal suspend fun recentSenders(context: Context): List<String> = withContext(Dispatchers.IO) {
    val addresses = linkedSetOf<String>()
    context.contentResolver.query(
        Telephony.Sms.Inbox.CONTENT_URI, arrayOf("address"), null, null, "date DESC"
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            cursor.getString(0)?.takeIf { it.isNotBlank() }?.let(addresses::add)
        }
    }
    addresses.toList()
}

internal fun List<Notice>.forWallet(wallet: String, links: Map<String, SenderLink>) =
    filter { wallet.isEmpty() || (it.wallet ?: links[it.sender]?.wallet) == wallet }

// Suggestions are used only in a review screen. Saving a rule is an explicit decision.
internal fun suggestedKind(body: String): Kind {
    val text = body.lowercase()
    return when {
        Regex("received|credited|deposited|استلمت|إيداع|ايداع|تم إضافة|تم اضافة|وارد").containsMatchIn(text) -> Kind.INCOME
        Regex("refund|استرداد").containsMatchIn(text) -> Kind.REFUND
        else -> Kind.EXPENSE
    }
}

internal fun suggestedPattern(body: String): String {
    val used = mutableSetOf<String>()
    val money = Regex("""(?<![\d.,])(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?(?!\d)""")
    val text = body.normalized()
    return money.replace(text) { match ->
        val before = text.take(match.range.first).takeLast(55).lowercase()
        val after = text.drop(match.range.last + 1).lowercase()
        val label = before.replace(Regex("""(?:egp|usd|sar|aed|جنيه|ج\.م)?[\s:=]*$"""), "").trimEnd()
        val role = when {
            Regex("""(balance|رصيدك|رصيد|المتاح|الحالي|المتبقي|الجديد)$""").containsMatchIn(label) -> "balance"
            Regex("""(fees?|tax|رسوم|ضريبة|عمولة)$""").containsMatchIn(label) -> "fee"
            Regex("""(ref(?:erence)?|مرجع|العملية)\s*#?$""").containsMatchIn(label) -> "ref"
            Regex("""(paid|credited|debited|received|withdrawn|spent|amount|خصم|سحب|إيداع|ايداع|دفع|مبلغ|بقيمة|استلمت)$""").containsMatchIn(label) ||
                Regex("""^\s*(egp|usd|sar|aed|جنيه|ج\.م|ريال|درهم)""").containsMatchIn(after) ||
                Regex("""(egp|usd|sar|aed)\s*$""").containsMatchIn(before) -> "amount"
            else -> null
        }
        if (role != null && used.add(role)) "{$role}" else match.value
    }
}
