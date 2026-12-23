package com.ivy.wallet.finance

import android.net.Uri
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.ivy.ui.R
import kotlinx.serialization.encodeToString

internal fun Panel.loanHeading(path: String): String {
    val target = path.substringAfter("/")
    val name = if (target.startsWith("new/")) Uri.decode(target.substringAfter("/")) else person(target)
    return if (path.substringBefore("/").toBoolean()) t("Lent to ", "أقرضت ") + name
    else t("Borrowed from ", "اقترضت من ") + name
}

@Composable
internal fun Panel.LoanScreen(path: String) {
    if (accounts.isEmpty()) {
        Caption(t("Create a wallet in Accounts first.", "أضف محفظة من الحسابات أولاً."))
        return
    }
    val lend = path.substringBefore("/").toBoolean()
    val target = path.substringAfter("/")
    val fresh = target.startsWith("new/")
    val newId = rememberSaveable { id() }
    val borrower = if (fresh) Person(Uri.decode(target.substringAfter("/")), newId) else people[target] ?: return
    val previous = loans.filter { debts[it.id.toString()]?.person == borrower.id }.maxByOrNull { it.dateTime ?: java.time.LocalDateTime.MIN }
    var wallet by rememberSaveable {
        mutableStateOf((accounts.find { it.id == previous?.accountId } ?: accounts.first()).id.toString())
    }
    var purpose by rememberSaveable { mutableStateOf("") }
    var total by rememberSaveable { mutableStateOf("") }
    var totalFromItems by rememberSaveable { mutableStateOf(true) }
    var advance by rememberSaveable { mutableStateOf(true) }
    var item by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var partsText by rememberSaveable { mutableStateOf("[]") }
    val parts = remember(partsText) { codec.decodeFromString<List<Part>>(partsText) }
    val currency = code(wallet)
    val sum = total.toMinorOrZero(currency)
    val allocated = parts.map { it.amount }.total()
    val draft = item.isNotBlank() || price.isNotBlank()
    LoanEntry(
        wallet = wallet,
        amount = total,
        onWallet = {
            if (currency != code(it) && (parts.isNotEmpty() || draft)) {
                notify(t("Remove items before changing currency.", "احذف البنود أولاً لتغيير العملة."))
            } else {
                if (currency != code(it)) {
                    total = ""
                    totalFromItems = true
                }
                wallet = it
            }
        },
        onAmount = {
            total = it
            totalFromItems = it.isEmpty()
        },
        summary = {
            if (!advance) Caption(t("Loan only · Wallet unchanged", "دين فقط · لن يتغير رصيد المحفظة"))
            if (parts.isNotEmpty()) {
                Caption(t("Items", "البنود") + " · " + allocated.show(currency) + " / " + sum.show(currency) + " " + currency)
            }
            if (draft) Caption(t("Finish the item or clear its fields.", "أكمل البند أو امسح بياناته."))
        }
    ) {
        Field(t("Purpose (optional)", "الغرض (اختياري)"), purpose) { purpose = it }
        Toggle(t("Record in wallet", "تسجيل في المحفظة"), advance) { advance = it }
        Expand(t("Itemize loan", "تقسيم المبلغ إلى بنود"), R.drawable.ic_checklist, parts.isNotEmpty() || draft) {
            parts.forEach { part ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(part.title + " · " + part.amount.show(currency), Modifier.weight(1f))
                    TextButton({
                        partsText = codec.encodeToString(parts - part)
                        if (totalFromItems) total = (allocated - part.amount).takeIf { it > 0 }?.show(currency).orEmpty()
                    }) { Text(t("Remove", "حذف")) }
                }
            }
            Field(t("Item", "البند"), item) { item = it }
            Field(t("Item price", "قيمة البند"), price, keyboardType = KeyboardType.Decimal) { price = it }
            val value = price.toMinorOrZero(currency)
            val fits = value in 1..(Long.MAX_VALUE - allocated)
            TextButton({
                val updated = parts + Part(item.trim(), value)
                partsText = codec.encodeToString(updated)
                if (totalFromItems) total = (allocated + value).show(currency)
                item = ""
                price = ""
            }, enabled = fits && item.isNotBlank()) { Text(t("Add item", "إضافة بند")) }
        }
    }
    val ready = sum > 0 && (parts.isEmpty() || allocated == sum) && !draft && accounts.any { it.id.toString() == wallet }
    Action(t("Save loan", "حفظ الدين"), ready && !busy) {
        runTask(done = {
            clearLoanSearch()
            back()
        }) {
            ledger.startLoan(borrower, fresh, wallet, currency, sum, purpose, parts, lend, advance)
        }
    }
}

internal fun String.toMinorOrZero(currency: String): Long =
    runCatching { removeSuffix(".").minor(currency) }.getOrDefault(0L)
