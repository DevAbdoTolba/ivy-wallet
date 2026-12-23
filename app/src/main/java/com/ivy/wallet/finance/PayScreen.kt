package com.ivy.wallet.finance

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.ivy.base.model.TransactionType
import com.ivy.data.model.LoanType
import kotlinx.serialization.encodeToString

@Composable
internal fun Panel.PayScreen(path: String) {
    val keys = path.split('/')
    val who = keys.first()
    val group = LoanBalance(LoanType.valueOf(keys[1]), keys[2])
    val currency = group.currency
    val collect = group.type == LoanType.LEND
    val prior = keys.getOrNull(3)?.let { payments[it] ?: return }
    val old = txs.find { it.id.toString() == prior?.tx }
    val items = remember(who, group, loans, debts, payments) {
        openItems(who, loans, debts, payments.values, prior?.tx)[group].orEmpty()
    }
    if (items.isEmpty()) return
    val wallets = accounts.filter { code(it.id.toString()) == currency }
    if (wallets.isEmpty()) {
        Caption(t("Add a wallet in ", "أضف محفظة بعملة ") + currency)
        return
    }
    val previousWallet = old?.accountId?.toString() ?: items.first().wallet
    var wallet by rememberSaveable {
        mutableStateOf((wallets.find { it.id.toString() == previousWallet } ?: wallets.first()).id.toString())
    }
    val outstanding = items.map { it.left }.total()
    var amount by rememberSaveable {
        mutableStateOf(prior?.allocations?.map { it.amount }?.total()?.show(currency).orEmpty())
    }
    var existing by rememberSaveable { mutableStateOf(prior?.created == false) }
    var link by rememberSaveable { mutableStateOf(prior?.takeIf { !it.created }?.tx) }
    var custom by rememberSaveable { mutableStateOf(prior != null && items.size > 1) }
    var text by rememberSaveable {
        mutableStateOf(codec.encodeToString(prior?.allocations.orEmpty().associate { it.part to it.amount.show(currency) }))
    }
    val inputs = remember(text) { codec.decodeFromString<Map<String, String>>(text) }
    val splits = remember(custom, amount, inputs, items) {
        if (custom) items.manualSplit(inputs, currency) else items.distribute(amount.toMinorOrZero(currency))
    }
    val total = splits.map { it.amount }.total()
    val selected = if (existing) txs.find { it.id.toString() == link } else null
    val matches = selected?.let { it.accountId.toString() == wallet && it.amount.units(currency) == total } == true
    val valid = total in 1..outstanding && (!existing || matches) && wallets.any { it.id.toString() == wallet }
    LoanEntry(
        wallet = wallet,
        amount = if (custom) total.show(currency) else amount,
        onWallet = {
            if (code(it) == currency) {
                if (wallet != it) link = null
                wallet = it
            } else notify(t("Choose a wallet in ", "اختر محفظة بعملة ") + currency)
        },
        onAmount = { amount = it },
        locked = custom || existing,
        fixedCurrency = currency,
        initiallyOpen = prior != null && (custom || existing),
        summary = {
            if (!existing && !custom) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton({ amount = outstanding.show(currency) }) {
                        Text(t("Full amount", "المبلغ بالكامل") + " · " + outstanding.show(currency) + " " + currency)
                    }
                }
            }
            if (custom) Caption(t("Split by item", "توزيع حسب البنود"))
            else if (items.size > 1) Caption(t("Oldest first · Change in Options", "الأقدم أولاً · للتغيير افتح الخيارات"))
            if (!custom && amount.toMinorOrZero(currency) > outstanding)
                Caption(t("Amount exceeds the balance.", "المبلغ أكبر من المتبقي."))
            if (existing) Caption(when {
                selected == null -> t("Choose a transaction in Options.", "اختر معاملة من الخيارات.")
                !matches -> t("The split must match the transaction.", "يجب أن يساوي مجموع البنود قيمة المعاملة.")
                else -> txText(selected)
            })
        }
    ) {
        if (items.size > 1) {
            Toggle(t("Split by item", "توزيع حسب البنود"), custom) { enable ->
                if (enable) text = codec.encodeToString(splits.associate { it.part to it.amount.show(currency) })
                else if (!existing) amount = if (total == 0L) "" else total.show(currency)
                custom = enable
            }
            if (custom) {
                items.forEach { item ->
                    val name = listOf(item.title, item.part.title).distinct().joinToString(" · ")
                    val left = item.left.show(currency)
                    fun update(value: String) {
                        text = codec.encodeToString(inputs + (item.part.id to value))
                    }
                    Field("$name / $left", inputs[item.part.id].orEmpty(), keyboardType = KeyboardType.Decimal) { update(it) }
                    TextButton({ update(left) }) { Text(t("Pay in full", "دفع المتبقي")) }
                }
                if (splits.isEmpty() && inputs.values.any { it.isNotBlank() }) {
                    Caption(t("Check each item’s remaining balance.", "راجع المبلغ المتبقي لكل بند."))
                }
            }
        }
        Toggle(t("Link a transaction", "ربط معاملة"), existing) {
            existing = it
            if (!it) link = null
        }
        if (existing) {
            val eligible = remember(rows, txs, wallet, outstanding, prior) {
                val used = rows.filter { it.kind == "used" }.map { it.id }.toSet()
                val type = if (collect) TransactionType.INCOME else TransactionType.EXPENSE
                txs.filter {
                    it.accountId.toString() == wallet && it.type == type && !it.isDeleted &&
                        it.loanId == null && it.loanRecordId == null && it.amount.units(currency) in 1..outstanding &&
                        (it.id.toString() !in used || prior?.created == false && it.id.toString() == prior.tx)
                }
            }
            if (eligible.isEmpty()) Caption(t("No matching transactions", "لا توجد معاملات مناسبة"))
            else SelectTransaction(eligible, link) { tx ->
                link = tx
                val match = eligible.find { it.id.toString() == tx }
                if (match != null) amount = match.amount.units(currency).show(currency)
            }
        }
    }
    Action(t("Save payment", "حفظ الدفعة"), valid && !busy) {
        runTask(done = back) { ledger.pay(wallet, who, splits, if (existing) link else null, prior?.tx) }
    }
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
