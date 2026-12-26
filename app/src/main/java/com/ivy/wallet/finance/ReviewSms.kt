package com.ivy.wallet.finance

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.components.IvyButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun Panel.label(kind: Kind) = when (kind) {
    Kind.EXPENSE -> t("Expense", "مصروف")
    Kind.INCOME -> t("Income", "إيداع")
    Kind.TRANSFER -> t("Transfer", "تحويل")
    Kind.FEE -> t("Fee", "رسوم")
    Kind.REFUND -> t("Refund", "استرداد")
    Kind.BALANCE -> t("Balance", "رصيد")
    Kind.IGNORE -> t("Ignore", "تجاهل")
}

internal fun Panel.summary(rule: Rule, data: Parsed): String {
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
                    else -> if (msg.authorization) t("Awaiting payment", "بانتظار الدفع") else t("Review", "للمراجعة")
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
                    Text(msg.safeNotice()?.body.orEmpty(), style = UI.typo.b2.style(fontWeight = FontWeight.Normal))
                    if (msg.status == "review") {
                        if (parsed != null) Text(summary(rule, parsed), style = UI.typo.b2.style())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton({ runTask(done = { app.dismissReminder(msg.key) }) { ledger.ignore(msg) } }) { Text(label(Kind.IGNORE)) }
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
                sms.reason in setOf("unknown", "ambiguous") && links[sms.sender]?.automatic == true && rules.values.any { rule ->
                    rule.sender == sms.sender && links[sms.sender]?.wallet == rule.wallet
                }
            }) {
            TextButton({ runTask { withContext(Dispatchers.IO) {
                pending.map { it.sender }.distinct().forEach { ledger.retryPending(it) }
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
    val sms = remember(notices, path) { notices.find { it.key == path }?.safeNotice() }
    val source = rows.of<Rule>("rule")[if (editing) path.substringAfter("/") else sms?.rule]
    if (sms == null && source == null) return
    val sender = sms?.sender ?: source!!.sender
    Section(sender)
    sms?.let { Caption(dateText(it.at)) }
    if (sms?.authorization == true) {
        Caption(t("A code only requests payment. Confirm if the purchase went through.",
            "الكود طلب دفع فقط. أكّد إذا تمت عملية الشراء."))
    }
    if (sms != null && sms.status != "review") {
        Text(sms.body)
        if (source != null) {
            if (sms.transactions.isEmpty()) {
                source.parse(sms.body, code(source.wallet))?.let { Section(summary(source, it)) }
            }
            TextButton({ go("teach/rule/" + source.id) }) { Text(t("Edit template", "تعديل القالب")) }
        }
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
                        ledger.save("sms", path, sms.copy(status = "review", reason = "undone", transactions = emptyList()))
                    }
                }
            }
        }
        return
    }
    val linked = links[sender]
    val assigned = sms?.wallet ?: linked?.wallet
    val original = source?.takeIf { editing || assigned == null || it.wallet == assigned }
    val example = sms ?: original?.let { notices.exampleFor(it) }
    val auth = sms?.authorization == true
    var wallet by rememberSaveable {
        mutableStateOf(original?.wallet ?: assigned ?: accounts.singleOrNull()?.id?.toString().orEmpty())
    }
    var destination by rememberSaveable { mutableStateOf(original?.destination.orEmpty()) }
    val currency = code(wallet)
    var sample by rememberSaveable { mutableStateOf(clean(example?.body.orEmpty())) }
    val guess = remember(sample, currency) { detect(sample, currency) }
    var pattern by rememberSaveable(sample) {
        mutableStateOf(original?.pattern?.takeIf { it.ranges(sample) != null } ?: guess.pattern)
    }
    var kind by rememberSaveable { mutableStateOf(if (auth) Kind.EXPENSE else original?.kind ?: guess.kind) }
    var trust by rememberSaveable { mutableStateOf(original?.trustedBalance == true) }
    val ruleId = rememberSaveable { original?.id ?: id() }
    val rule = Rule(sender, pattern, kind, wallet, destination.ifBlank { null },
        trust && "{balance}" in pattern, ruleId, sms?.key ?: original?.example,
        sample.takeIf { editing && (original?.sampleText != null || it != clean(example?.body.orEmpty())) })
    val parsed = rule.parse(sample, currency)
    var details by rememberSaveable { mutableStateOf(editing || parsed == null && !auth) }
    if (sms?.reason in listOf("duplicate", "reference")) {
        Text(t("Possible duplicate. Check the wallet first.", "تكرار محتمل. راجع المحفظة أولاً."),
            color = MaterialTheme.colorScheme.error)
    }
    if (sms != null && !auth && !currencyMatches(sample, currency)) {
        Text(t("Check the currency before recording this amount in ", "راجع العملة قبل تسجيل المبلغ بعملة ") + currency,
            color = MaterialTheme.colorScheme.error)
    }
    if (sms != null && !auth && pendingPayment(sample)) {
        Caption(t("No completed payment detected.", "لم يتم تأكيد اكتمال الدفع."))
    }
    if (linked == null || editing) Wallet(wallet) { wallet = it }
    else Caption(t("Wallet · ", "المحفظة · ") + walletName(wallet))
    if (!auth) {
        Choices(Kind.entries.map { it.name to label(it) }, kind.name) { kind = Kind.valueOf(it) }
        if (kind == Kind.TRANSFER) {
            Section(t("To wallet", "إلى محفظة"))
            Wallet(destination) { destination = it }
        }
    }
    if (editing) {
        Expand(t("Edit sample values", "تعديل قيم المثال"), R.drawable.ic_edit, expanded = example == null) {
            Caption(t("Sample only. Saved payments stay unchanged.", "للتجربة فقط. لن تتغيّر المعاملات المسجّلة."))
            var input by remember { mutableStateOf(sample) }
            Field(t("Paste a sample SMS", "الصق رسالة مثال"), input, multiline = true) {
                if (!blocked(it)) {
                    input = it
                    sample = clean(it)
                } else notify(t("Security codes are excluded", "لا تُسجل رموز الأمان"))
            }
        }
    }
    if (!details || auth) Text(sms?.body ?: sample)
    if (!auth && !editing) TextButton({ details = !details }) {
        Text(t("Edit template", "تعديل القالب"))
    }
    if (!auth && details && sample.isNotEmpty()) {
        TemplateFields(sample, pattern) { pattern = it }
        if ("{balance}" in pattern) {
            Toggle(t("Use final balance for reconciliation", "اعتماد الرصيد النهائي للتسوية"), trust) { trust = it }
        }
    }
    val monetary = kind !in listOf(Kind.BALANCE, Kind.IGNORE)
    val extracted = if (auth) sms?.authorizationAmount(currency) else parsed?.let {
        if (kind == Kind.FEE) maxOf(it.fee, it.amount) else it.amount
    }
    var amount by rememberSaveable(pattern, currency, kind) {
        mutableStateOf(extracted?.editPrice(currency).orEmpty())
    }
    var fee by rememberSaveable(pattern, currency, kind) {
        mutableStateOf(parsed?.fee?.takeIf { it > 0L }?.editPrice(currency).orEmpty())
    }
    var balance by rememberSaveable(pattern, currency, kind) {
        mutableStateOf(parsed?.balance?.show(currency).orEmpty())
    }
    var reference by rememberSaveable(pattern) { mutableStateOf(parsed?.reference.orEmpty()) }
    var merchant by rememberSaveable(pattern) { mutableStateOf(parsed?.merchant ?: sender) }
    val extraFee = monetary && !auth && kind != Kind.FEE
    if (!editing && kind != Kind.IGNORE) {
        if (monetary) Field(t("Amount", "المبلغ") + " · " + currency, amount,
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal) { amount = it }
        if (!auth) {
            if (extraFee && (details || fee.isNotBlank())) Field(label(Kind.FEE), fee,
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal) { fee = it }
            if (details || kind == Kind.BALANCE || balance.isNotBlank()) Field(label(Kind.BALANCE), balance) { balance = it }
            if (details) {
                Field(t("Reference", "المرجع"), reference) { reference = it }
                Field(t("Merchant", "التاجر"), merchant) { merchant = it }
            }
        }
    }
    val value = if (editing || kind == Kind.IGNORE) parsed else runCatching {
        Parsed(
            if (monetary) requireNotNull(amount.itemPrice(currency)) else 0,
            if (extraFee && fee.isNotBlank()) fee.minor(currency).also { require(it >= 0L) } else 0,
            if (balance.isNotBlank() || kind == Kind.BALANCE) balance.minor(currency) else null,
            reference.trim(), merchant.trim().ifBlank { sender }, parsed?.date.orEmpty()
        )
    }.getOrNull()
    if (value != null && !auth) {
        Text(summary(rule, value), Modifier.fillMaxWidth().background(UI.colors.medium, UI.shapes.r3).padding(16.dp),
            style = UI.typo.b1.style(fontWeight = FontWeight.ExtraBold))
    }
    if (editing) {
        var test by remember { mutableStateOf("") }
        Field(t("Test another message", "جرّب رسالة أخرى"), test, multiline = true) {
            if (!blocked(it)) test = it
        }
        if (test.isNotBlank()) {
            Caption(rule.parse(test, currency)?.let { summary(rule, it) } ?: t("No match", "لا يطابق القالب"))
        }
    }
    val valid = accounts.any { it.id.toString() == wallet } && value != null &&
        (kind != Kind.TRANSFER || destination.isNotEmpty() && destination != wallet && code(wallet) == code(destination))
    if (kind == Kind.TRANSFER && destination.isNotEmpty() && !valid) Caption(t(
        "Select a different wallet in the same currency.", "اختر محفظة أخرى بنفس العملة."))
    val sameValues = value == parsed || (kind == Kind.FEE && parsed != null &&
        value == parsed.copy(amount = parsed.fee, fee = 0L))
    val learn = !auth && parsed != null && !pendingPayment(sample) && (editing || sameValues)
    if (!editing && !auth && !learn && valid) Caption(t(
        "This correction applies once. Map the right fields to reuse a template.",
        "التصحيح لهذه العملية فقط. حدّد الحقول الصحيحة لإعادة استخدام القالب."))
    fun apply(rememberRule: Boolean) {
        runTask(done = { sms?.let { app.dismissReminder(it.key) }; back() }) {
            db.withTransaction {
                if (sms != null && linked == null && ledger.rows.get("sender", sender) != null)
                    ledger.connect(sender, wallet, true)
                val identical = ledger.rows.list("rule").map { it.read<Rule>() }.firstOrNull {
                    it.sender == sender && it.wallet == wallet && it.pattern == pattern && it.id != ruleId
                }
                val saved = if (identical != null) rule.copy(id = identical.id) else rule
                if (rememberRule) {
                    require(learn)
                    if (original != null && saved.id != original.id) ledger.rows.remove("rule", original.id)
                    ledger.save("rule", saved.id, saved)
                }
                if (sms != null) {
                    if (rememberRule) ledger.receive(sms, saved)
                    else ledger.receive(sms, rule, corrected = value)
                }
            }
            if (rememberRule) ledger.retryPending(sender)
        }
    }
    Action(when {
        editing -> t("Save rule", "حفظ القالب")
        auth -> t("Yes, I paid", "نعم، دفعت")
        !learn -> t("Apply once", "تطبيق مرة واحدة")
        original != null && original.pattern == rule.pattern && kind == original.kind -> t("Confirm", "تأكيد")
        else -> t("Confirm & remember", "تأكيد وحفظ القالب")
    }, valid && !busy && (!editing || learn)) { apply(learn) }
    if (editing && example != null && example.at > 0L) {
        TextButton({ go("teach/" + example.key) }) {
            Text(t("View original message", "عرض الرسالة الأصلية"))
        }
    }
    if (editing) TextButton({ runTask(done = back) { ledger.rows.remove("rule", rule.id) } }) {
        Text(t("Delete rule", "حذف القالب"), color = MaterialTheme.colorScheme.error)
    }
    if (sms != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ runTask(done = { app.dismissReminder(sms.key); back() }) { ledger.ignore(sms) } }) {
                Text(if (auth) t("Not paid", "لم أدفع") else label(Kind.IGNORE))
            }
            if (learn) TextButton({ apply(false) }, enabled = valid) {
                Text(t("Apply once", "تطبيق مرة واحدة"))
            }
        }
        Expand(t("Link existing transaction", "ربط معاملة موجودة"), R.drawable.ic_vue_type_link) {
            SelectTransaction(txs.filter {
                it.accountId.toString() == wallet || it.toAccountId.toString() == wallet
            }, null) { tx -> if (tx != null) runTask(done = { app.dismissReminder(sms.key); back() }) {
                ledger.linkExisting(sms, tx)
            } }
        }
    }
}
