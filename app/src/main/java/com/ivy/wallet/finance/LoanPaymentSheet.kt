package com.ivy.wallet.finance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import com.ivy.base.model.TransactionType
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.legacy.datamodel.temp.toLegacyDomain
import com.ivy.wallet.ui.theme.components.IvyCheckboxWithText
import com.ivy.wallet.ui.theme.modal.AccountsRow
import com.ivy.wallet.ui.theme.modal.ModalAmountSection
import com.ivy.wallet.ui.theme.modal.ModalCheck
import com.ivy.wallet.ui.theme.modal.edit.AmountModal
import java.util.UUID
import kotlinx.serialization.encodeToString

internal fun Panel.paymentLabel(collect: Boolean): String =
    if (collect) t("Collect", "تحصيل") else t("Repay", "سداد")

@Composable
internal fun BoxWithConstraintsScope.PaymentSheet(
    panel: Panel,
    book: LoanBook,
    part: String,
    prior: Payment?,
    close: () -> Unit
) {
    val person = requireNotNull(book.key.person)
    val currency = book.currency
    val wallets = panel.accounts.filter { panel.code(it.id.toString()) == currency }.map { it.toLegacyDomain() }
    val items = remember(book, panel.payments, panel.debts, prior, part) {
        openItems(person, book.loans, panel.debts, panel.payments.values, prior?.tx)[book.key.group].orEmpty()
            .filter { part.isEmpty() || it.part.id == part }
    }
    val left = items.map { it.left }.total()
    val first = items.firstOrNull()
    var wallet by rememberSaveable {
        val original = prior?.let { old -> panel.txs.find { it.id.toString() == old.tx }?.accountId }
        mutableStateOf(original ?: wallets.find { it.id.toString() == first?.wallet }?.id ?: wallets.firstOrNull()?.id)
    }
    var amount by rememberSaveable { mutableStateOf(prior?.allocations?.map { it.amount }?.total() ?: left) }
    var changing by rememberSaveable { mutableStateOf(false) }
    var existing by rememberSaveable { mutableStateOf(prior?.created == false) }
    var link by rememberSaveable { mutableStateOf(prior?.takeIf { !it.created }?.tx) }
    var custom by rememberSaveable { mutableStateOf(prior != null && items.size > 1) }
    var options by rememberSaveable { mutableStateOf(existing || custom) }
    var draft by rememberSaveable {
        mutableStateOf(
            codec.encodeToString(prior?.allocations.orEmpty().associate { it.part to it.amount.show(currency) })
        )
    }
    val inputs = remember(draft) { codec.decodeFromString<Map<String, String>>(draft) }
    val splits = remember(custom, amount, inputs, items) {
        if (custom) items.manualSplit(inputs, currency) else items.distribute(amount)
    }
    val total = splits.map { it.amount }.total()
    val eligible = remember(existing, wallet, panel.rows, panel.txs, left, prior) {
        if (!existing) {
            emptyList()
        } else {
            val used = panel.rows.filter { it.kind == "used" }.map { it.id }.toSet()
            val type = if (book.collect) TransactionType.INCOME else TransactionType.EXPENSE
            panel.txs.filter {
                it.accountId == wallet && it.type == type && !it.isDeleted &&
                    it.loanId == null && it.loanRecordId == null && it.amount.units(currency) in 1..left &&
                    (it.id.toString() !in used || prior?.created == false && it.id.toString() == prior.tx)
            }
        }
    }
    val selected = eligible.find { it.id.toString() == link }
    val matches = !existing || selected?.amount?.units(currency) == total
    val ready = !panel.busy && total in 1..left && matches && wallets.any { it.id == wallet }
    val verb = if (prior == null) panel.paymentLabel(book.collect) else panel.t("Save", "حفظ")
    val label = if (part.isEmpty()) book.name else first?.part?.title.orEmpty()
    val title = if (prior == null) "$verb · $label" else panel.t("Edit payment", "تعديل الدفعة")
    val linkLabel = panel.t("Link a transaction", "ربط معاملة")
    LoanSheet(
        title = title,
        close = close,
        primary = {
            ModalCheck(label = verb + " " + total.show(currency) + " " + currency, enabled = ready) {
                panel.runTask(done = close) {
                    panel.ledger.pay(wallet.toString(), person, splits, if (existing) link else null, prior?.tx)
                }
            }
        }
    ) {
        Column(Modifier.padding(horizontal = 26.dp)) {
            Caption(panel.t("Remaining · ", "المتبقي · ") + left.show(currency) + " " + currency)
            if (wallets.isEmpty()) Caption(panel.t("Add a wallet in ", "أضف محفظة بعملة ") + currency)
        }
        Spacer(Modifier.height(16.dp))
        AccountsRow(
            accounts = wallets,
            selectedAccount = wallets.find { it.id == wallet },
            onSelectedAccountChanged = {
                if (wallet != it.id) link = null
                wallet = it.id
            }
        )
        Spacer(Modifier.height(18.dp))
        if (!custom && !existing) {
            ModalAmountSection(
                label = panel.t("TAP TO CHANGE AMOUNT", "اضغط لتعديل المبلغ"),
                currency = currency,
                amount = amount.legacy(currency),
                amountPaddingTop = 24.dp,
                amountPaddingBottom = 18.dp
            ) { changing = true }
        }
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (items.size > 1 && !custom) Caption(panel.t("Oldest items first", "البنود الأقدم أولاً"))
            if (!options) {
                TextButton({
                    options = true
                    if (items.size == 1) existing = true
                }) {
                    Text(
                        if (items.size > 1) panel.t(
                                "Split or link a transaction",
                                "توزيع الدفعة أو ربط معاملة"
                            ) else linkLabel,
                        style = UI.typo.b2.style()
                    )
                }
            }
            AnimatedVisibility(options) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (items.size > 1) {
                        IvyCheckboxWithText(
                            text = panel.t("Split by item", "توزيع حسب البنود"),
                            checked = custom
                        ) { enable ->
                            if (enable) {
                                draft = codec.encodeToString(splits.associate { it.part to it.amount.show(currency) })
                            } else {
                                amount = if (existing) selected?.amount?.units(currency) ?: 0L else total
                            }
                            custom = enable
                        }
                    }
                    if (custom) {
                        items.forEach { item ->
                            val name = listOf(item.title, item.part.title).distinct().joinToString(" · ")
                            Field(
                                name + " / " + item.left.show(currency),
                                inputs[item.part.id].orEmpty(),
                                keyboardType = KeyboardType.Decimal
                            ) { input ->
                                draft = codec.encodeToString(inputs + (item.part.id to input))
                            }
                        }
                        if (splits.isEmpty()) Caption(
                                panel.t("Check each item’s remaining balance.", "راجع المبلغ المتبقي لكل بند.")
                            )
                    }
                    IvyCheckboxWithText(text = linkLabel, checked = existing) {
                        existing = it
                        link = null
                        if (!existing && !custom) options = false
                    }
                    if (existing) {
                        if (eligible.isEmpty()) {
                            Caption(panel.t("No matching transactions", "لا توجد معاملات مناسبة"))
                        } else {
                            panel.SelectTransaction(eligible, link) { tx ->
                            link = tx
                            val match = eligible.find { it.id.toString() == tx }
                            if (match != null) amount = match.amount.units(currency)
                        }
                        }
                        if (!matches && selected != null) {
                            Caption(
                            panel.t(
                            "The split must match the transaction.",
                                "يجب أن يساوي مجموع البنود قيمة المعاملة."
                        )
                        )
                        }
                    }
                }
            }
        }
    }
    AmountModal(
        id = remember(amount) { UUID.randomUUID() },
        visible = changing,
        currency = currency,
        initialAmount = amount.legacy(currency),
        dismiss = { changing = false },
        decimalCountMax = scale(currency)
    ) { value ->
        val units = runCatching { value.units(currency) }.getOrNull()
        amount = units?.takeIf { it in 1..left } ?: 0L
        if (amount == 0L) panel.notify(panel.t("Enter up to ", "أقصى مبلغ ") + left.show(currency))
    }
}
