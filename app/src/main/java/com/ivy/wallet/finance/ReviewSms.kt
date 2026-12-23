package com.ivy.wallet.finance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.components.IvyButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun Panel.label(kind: Kind) = when (kind) {
    Kind.EXPENSE -> t("Expense", "مصروف")
    Kind.INCOME -> t("Income", "إيداع")
    Kind.TRANSFER -> t("Transfer", "تحويل")
    Kind.FEE -> t("Fee", "رسوم")
    Kind.REFUND -> t("Refund", "استرداد")
    Kind.BALANCE -> t("Balance", "رصيد")
    Kind.IGNORE -> t("Ignore", "تجاهل")
}

private fun Panel.summary(rule: Rule, data: Parsed): String {
    val currency = code(rule.wallet)
    return listOfNotNull(
        label(rule.kind),
        if (data.amount > 0) data.amount.show(currency) + " " + currency else null,
        if (rule.kind == Kind.TRANSFER) walletName(rule.destination.orEmpty()) else null,
        if (data.fee > 0) label(Kind.FEE) + " " + data.fee.show(currency) else null,
        data.balance?.let { label(Kind.BALANCE) + " " + it.show(currency) }
    ).joinToString(" · ")
}

@Composable
internal fun Panel.InboxMessages(messages: List<Notice>, checks: List<Checkpoint>) {
    val pending = remember(messages) { messages.filter { it.status == "review" } }
    val rules = remember(rows) { rows.of<Rule>("rule") }
    var tab by rememberSaveable { mutableStateOf("review") }
    var limit by rememberSaveable(tab) { mutableIntStateOf(12) }
    val adjustments = checks.count { it.state == "pending" }
    Choices(listOf(
        "review" to (t("Review", "مراجعة") + " · " + pending.size),
        "all" to t("All SMS", "كل الرسائل"),
        "balance" to (t("Balance", "الرصيد") + if (adjustments > 0) " · $adjustments" else "")
    ), tab) { tab = it }
    if (tab == "balance") {
        if (checks.isEmpty()) Caption(t("No balance adjustments", "لا توجد تسويات للرصيد"))
        checks.take(limit).forEach { Adjustment(it) }
    } else {
        if (tab == "review") checks.filter { it.state == "pending" }.forEach { Adjustment(it) }
        val list = if (tab == "review") pending else messages
        if (list.isEmpty()) {
            Caption(if (messages.isEmpty()) t("New messages will appear here.", "ستظهر الرسائل الجديدة هنا.")
                else t("All messages reviewed", "تمت مراجعة جميع الرسائل"))
        }
        list.take(limit).forEach { msg ->
            key(msg.key) {
                val rule = rules[msg.rule]?.takeIf { it.wallet == msg.wallet && it.sender == msg.sender &&
                    links[msg.sender]?.wallet == it.wallet && msg.reason == "confirm" }
                val parsed = rule?.parse(msg.body, code(rule.wallet))
                val state = when (msg.status) {
                    "posted" -> t("Recorded", "تم التسجيل")
                    "ignored" -> t("Ignored", "تم التجاهل")
                    "linked" -> t("Linked", "مرتبطة")
                    else -> t("Review", "للمراجعة")
                }
                Column(Modifier.fillMaxWidth().clip(UI.shapes.r4).background(UI.colors.medium)
                    .clickable { go("teach/" + msg.key) }.animateContentSize().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row {
                        Text(msg.sender, Modifier.weight(1f), style = UI.typo.b2.style(fontWeight = FontWeight.ExtraBold))
                        Text(state, style = UI.typo.c.style())
                    }
                    Text(listOfNotNull(msg.wallet?.let(::walletName), dateText(msg.at)).joinToString(" · "),
                        style = UI.typo.c.style(color = UI.colors.pureInverse.copy(alpha = .75f)))
                    Text(msg.body, style = UI.typo.b2.style(fontWeight = FontWeight.Normal))
                    if (msg.status == "review") {
                        if (parsed != null) Text(summary(rule, parsed), style = UI.typo.b2.style())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton({ runTask { ledger.ignore(msg) } }) { Text(label(Kind.IGNORE)) }
                            if (parsed != null && rule.kind != Kind.IGNORE) {
                                TextButton({ go("teach/" + msg.key) }) { Text(t("Edit", "تعديل")) }
                                IvyButton(text = t("Confirm", "تأكيد"), enabled = !busy, hasGlow = false) {
                                    runTask { ledger.receive(msg, rule) }
                                }
                            } else {
                                IvyButton(text = t("Review", "مراجعة"), hasGlow = false) { go("teach/" + msg.key) }
                            }
                        }
                    }
                }
            }
        }
        if (tab == "review" && pending.any { sms ->
                sms.reason != "confirm" && rules.values.any { rule ->
                    rule.sender == sms.sender && links[sms.sender]?.wallet == rule.wallet
                }
            }) {
            TextButton({ runTask { withContext(Dispatchers.IO) {
                pending.asReversed().forEach { ledger.receive(it, retry = true) }
            } } }) { Text(t("Apply saved rules to pending SMS", "تطبيق القوالب على الرسائل المعلقة")) }
        }
    }
    if (limit < when (tab) { "balance" -> checks.size; "all" -> messages.size; else -> pending.size })
        TextButton({ limit += 20 }) { Text(t("More", "المزيد")) }
}

@Composable
private fun Panel.Adjustment(c: Checkpoint) {
    val currency = code(c.wallet)
    Section(walletName(c.wallet) + " · " + c.target.show(currency) + " " + currency)
    Caption(dateText(c.time) + " · " + t("Difference ", "الفرق ") + c.delta.show(currency))
    when (c.state) {
        "pending" -> {
            Action(t("Adjust balance for this week", "تسوية الرصيد لهذا الأسبوع")) {
                runTask { ledger.calibrate(c, true) }
            }
            TextButton({ runTask { ledger.reverse(c) } }) { Text(t("Dismiss", "تجاهل")) }
        }
        "applied" -> TextButton({ runTask { ledger.reverse(c) } }) { Text(t("Reverse adjustment", "التراجع عن التسوية")) }
        "fee" -> Caption(t("Replaced by actual fee", "استُبدل بالرسم الفعلي"))
        else -> Caption(t("No adjustment", "بدون تسوية"))
    }
}

@Composable
internal fun Panel.TeachScreen(path: String) {
    val editing = path.startsWith("rule/")
    val sms = remember(notices, path) { notices.find { it.key == path } }
    val source = rows.of<Rule>("rule")[if (editing) path.substringAfter("/") else sms?.rule]
    if (sms == null && source == null) return
    val sender = sms?.sender ?: source!!.sender
    Section(sender)
    sms?.let { Text(dateText(it.at) + "\n" + it.body) }
    if (sms != null && sms.status != "review") {
        sms.transactions.forEach { tx ->
            val transaction = txs.firstOrNull { it.id.toString() == tx }
            if (transaction != null) TextButton({ go("receipt/" + tx) }) { Text(txText(transaction)) }
        }
        if (sms.status != "linked" && sms.transactions.none { tx -> rows.any { it.kind == "used" && it.id == tx } }) {
            Action(t("Undo posting and review again", "إلغاء التسجيل وإعادة المراجعة")) {
                runTask {
                    db.withTransaction {
                        require(ledger.load<Notice>("sms", path) == sms)
                        sms.transactions.forEach { tx ->
                            require(ledger.rows.get("used", tx) == null)
                            db.writeTransactionDao.deleteById(tx.uuid())
                            ledger.rows.remove("prompt", tx)
                        }
                        ledger.load<Checkpoint>("check", path)?.let { ledger.reverse(it); ledger.rows.remove("check", path) }
                        rows.filter { it.kind in listOf("ref", "fee", "refund") && it.read<String>() == path }
                            .forEach { ledger.rows.remove(it.kind, it.id) }
                        ledger.save("sms", path, sms.copy(status = "review", transactions = emptyList()))
                    }
                }
            }
        }
        return
    }
    val linked = links[sender]
    val assigned = sms?.wallet ?: linked?.wallet
    val original = source?.takeIf { editing || assigned == null || it.wallet == assigned }
    val suggestion = remember(sms) { sms?.let { suggestedPattern(it.body) }.orEmpty() }
    var pattern by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(original?.pattern ?: suggestion))
    }
    var wallet by rememberSaveable {
        mutableStateOf(original?.wallet ?: assigned ?: accounts.singleOrNull()?.id?.toString().orEmpty())
    }
    var destination by rememberSaveable { mutableStateOf(original?.destination.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf(original?.kind ?: when {
        "{amount}" in suggestion -> suggestedKind(sms?.body.orEmpty())
        "{fee}" in suggestion -> Kind.FEE
        "{balance}" in suggestion -> Kind.BALANCE
        else -> suggestedKind(sms?.body.orEmpty())
    }) }
    var trust by rememberSaveable { mutableStateOf(original?.trustedBalance == true) }
    val ruleId = rememberSaveable { original?.id ?: id() }
    val rule = Rule(sender, pattern.text, kind, wallet, destination.ifBlank { null },
        trust && "{balance}" in pattern.text, ruleId)
    val parsed = sms?.let { rule.parse(it.body, code(wallet)) }
    var details by rememberSaveable { mutableStateOf(editing || parsed == null) }
    if (sms?.reason in listOf("duplicate", "reference")) {
        Text(t("Possible duplicate. Check the wallet first.", "تكرار محتمل. راجع المحفظة أولاً."),
            color = MaterialTheme.colorScheme.error)
    }
    if (linked == null || editing) Wallet(wallet) { wallet = it }
    else if (wallet != linked.wallet) {
        Caption(t("Received before the sender moved · ", "وصلت قبل نقل المرسل · ") + walletName(wallet))
    } else Caption(t("Wallet · ", "المحفظة · ") + walletName(wallet))
    Choices(Kind.entries.map { it.name to label(it) }, kind.name) { kind = Kind.valueOf(it) }
    AnimatedVisibility(kind == Kind.TRANSFER) {
        Column {
            Section(t("To wallet", "إلى محفظة"))
            Wallet(destination) { destination = it }
        }
    }
    if (parsed != null) {
        Text(summary(rule, parsed), Modifier.fillMaxWidth().background(UI.colors.medium, UI.shapes.r3).padding(16.dp),
            style = UI.typo.b1.style(fontWeight = FontWeight.ExtraBold))
    }
    if (!editing) TextButton({ details = !details }) { Text(t("Edit amounts and fields", "تعديل المبالغ والحقول")) }
    AnimatedVisibility(details || parsed == null && kind != Kind.IGNORE) {
        Column {
            Caption(t("Select a value, then choose its label below.", "حدّد قيمة ثم اختر نوعها أدناه."))
            MessageField(pattern, hint = null) { pattern = it }
            val roles = listOf(t("Amount", "المبلغ"), label(Kind.FEE), label(Kind.BALANCE),
                t("Reference", "المرجع"), t("Merchant", "التاجر"), t("Date", "تاريخ"), t("Other", "متغير"))
            Choices(fields.mapIndexed { i, role -> role to roles[i] }, "") { role ->
                val sel = pattern.selection
                if (!sel.collapsed) {
                    val name = "{$role}"
                    pattern = TextFieldValue(pattern.text.replaceRange(sel.min, sel.max, name), TextRange(sel.min + name.length))
                } else notify(t("Select text first", "حدّد النص أولاً"))
            }
            if (sms != null) TextButton({ pattern = TextFieldValue(sms.body) }) { Text(t("Reset", "إعادة ضبط")) }
        }
    }
    if ("{balance}" in pattern.text) {
        Toggle(t("Use final balance for reconciliation", "اعتماد الرصيد النهائي للتسوية"), trust) { trust = it }
    }
    val valid = accounts.any { it.id.toString() == wallet } && (editing || parsed != null) &&
        (kind != Kind.TRANSFER || destination.isNotEmpty() && destination != wallet && code(wallet) == code(destination))
    if (kind == Kind.TRANSFER && destination.isNotEmpty() && !valid) Caption(t(
        "Select a different wallet in the same currency.", "اختر محفظة أخرى بنفس العملة."))
    Action(when {
        editing -> t("Save rule", "حفظ القالب")
        original != null && original == rule -> t("Confirm", "تأكيد")
        else -> t("Confirm & remember", "تأكيد وحفظ القالب")
    }, valid && !busy) {
        runTask(done = back) {
            db.withTransaction {
                if (sms != null && linked == null && ledger.rows.get("sender", sender) != null)
                    ledger.connect(sender, wallet, true)
                val identical = ledger.rows.list("rule").map { it.read<Rule>() }.firstOrNull {
                    it.sender == rule.sender && it.wallet == wallet && it.pattern == rule.pattern
                }
                val saved = if (original == null && identical != null) rule.copy(id = identical.id) else rule
                ledger.save("rule", saved.id, saved)
                if (sms != null) ledger.receive(sms, saved)
            }
        }
    }
    if (editing) TextButton({ runTask(done = back) { ledger.rows.remove("rule", rule.id) } }) {
        Text(t("Delete rule", "حذف القالب"), color = MaterialTheme.colorScheme.error)
    }
    if (sms != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ runTask(done = back) { ledger.ignore(sms) } }) { Text(label(Kind.IGNORE)) }
            if (original != rule) TextButton({ runTask(done = back) { ledger.receive(sms, rule) } }, enabled = valid) {
                Text(t("Apply once", "تطبيق مرة واحدة"))
            }
        }
        Expand(t("Link existing transaction", "ربط معاملة موجودة"), R.drawable.ic_vue_type_link) {
            SelectTransaction(txs.filter {
                it.accountId.toString() == wallet || it.toAccountId.toString() == wallet
            }, null) { tx -> if (tx != null) runTask(done = back) { ledger.linkExisting(sms, tx) } }
        }
    }
}
