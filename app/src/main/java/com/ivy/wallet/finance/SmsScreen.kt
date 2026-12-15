package com.ivy.wallet.finance

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.*
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.room.withTransaction
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun Panel.SmsScreen() {
    var sender by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(LocalDate.now().minusMonths(1).toString()) }
    var preview by remember { mutableStateOf<List<Notice>>(emptyList()) }
    var limit by rememberSaveable { mutableIntStateOf(20) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it[Manifest.permission.READ_SMS] != true) notify(t("Access unavailable. Paste a message below.", "الإذن غير متاح. الصق الرسالة أدناه."))
        else scheduleScan(app)
    }
    Text(t("Only senders you enable are scanned. Messages and templates stay on this phone and in your encrypted backups.",
        "تتم قراءة رسائل المرسلين الذين تختارهم فقط. الرسائل والقوالب محفوظة على الجهاز وفي النسخ المشفرة."))
    OutlinedButton({ permission.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)) }) {
        Text(t("Allow SMS access", "السماح بقراءة الرسائل"))
    }
    rows.filter { it.kind == "sender" }.forEach { row ->
        Row {
            TextButton({ sender = row.id }) { Text("✓ " + row.id) }
            TextButton({ runTask { ledger.rows.remove("sender", row.id) } }) { Text(t("Stop", "إيقاف")) }
        }
    }
    Field(t("Exact sender name or number", "اسم المرسل أو رقمه كما يظهر"), sender) { sender = it; preview = emptyList() }
    Action(t("Watch new messages", "متابعة الرسائل الجديدة"), sender.isNotBlank()) {
        runTask {
            if (ledger.rows.get("sender", sender.trim()) == null) ledger.save("sender", sender.trim(), System.currentTimeMillis())
            scheduleScan(app)
        }
    }
    Field(t("History from YYYY-MM-DD", "بداية السجل YYYY-MM-DD"), date) { date = it; preview = emptyList() }
    OutlinedButton({
        runTask(t("Check SMS access, date and sender.", "تحقق من الإذن والتاريخ والمرسل.")) {
            val from = LocalDate.parse(date.normalized()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val seen = rows.filter { it.kind == "sms" }.map { it.id }.toSet()
            preview = inbox(app, sender.trim(), from, true).filter { it.key !in seen }
            if (preview.isEmpty()) notify(t("No new messages", "لا توجد رسائل جديدة"))
        }
    }, enabled = sender.isNotBlank()) { Text(t("Preview history", "معاينة السجل")) }
    if (preview.isNotEmpty()) {
        preview.take(5).forEach { Text(dateText(it.at) + " · " + it.body) }
        Action(t("Import all", "استيراد الكل") + " · " + preview.size) {
            val batch = preview
            runTask(done = { preview = emptyList() }) {
                withContext(Dispatchers.IO) { batch.forEach { ledger.receive(it) } }
            }
        }
    }
    Field(t("Or paste a financial SMS", "أو الصق رسالة مالية"), body) { body = it }
    OutlinedButton({
        val msg = Notice(sender.trim(), body, System.currentTimeMillis())
        runTask(done = { body = ""; go("teach/" + msg.key) }) { ledger.save("sms", msg.key, msg) }
    }, enabled = body.isNotBlank() && sender.isNotBlank() && !blocked(body)) { Text(t("Review", "مراجعة")) }
    val checks = rows.of<Checkpoint>("check").values.sortedByDescending { it.time }
    if (checks.isNotEmpty()) Section(t("Balance history", "سجل تسويات الرصيد"))
    checks.take(limit).forEach { c ->
        val currency = code(c.wallet)
        Text(walletName(c.wallet) + " · " + dateText(c.time) + "\n" +
            t("SMS balance ", "رصيد الرسالة ") + c.target.show(currency) +
            t(" · Difference ", " · الفرق ") + c.delta.show(currency))
        when (c.state) {
            "pending" -> {
                Action(t("Approve & calibrate this wallet this week", "موافقة وتسوية هذه المحفظة لهذا الأسبوع")) {
                    runTask { ledger.calibrate(c, true) }
                }
                TextButton({ runTask { ledger.reverse(c) } }) { Text(t("Dismiss", "تجاهل")) }
            }
            "applied" -> TextButton({ runTask { ledger.reverse(c) } }) { Text(t("Reverse adjustment", "التراجع عن التسوية")) }
            "fee" -> Text(t("Replaced by actual fee", "استُبدل بالرسم الفعلي"))
            else -> Text(t("No adjustment", "بدون تسوية"))
        }
    }
    val messages = rows.of<Notice>("sms").values.sortedByDescending { it.at }
    val pending = messages.filter { it.status == "review" }
    Section(t("Review queue", "بانتظار المراجعة") + " · " + pending.size)
    pending.take(limit).forEach { msg ->
        OutlinedButton({ go("teach/" + msg.key) }) { Text(msg.sender + " · " + dateText(msg.at) + "\n" + msg.body.take(180)) }
    }
    Section(t("Learned templates", "القوالب المحفوظة"))
    rows.of<Rule>("rule").values.forEach { rule ->
        Text(rule.sender + " · " + walletName(rule.wallet) + "\n" + rule.pattern)
        Row {
            TextButton({ go("teach/rule/" + rule.id) }) { Text(t("Edit", "تعديل")) }
            TextButton({ runTask { ledger.rows.remove("rule", rule.id) } }) { Text(t("Remove", "إزالة")) }
        }
    }
    Action(t("Retry unresolved messages", "إعادة معالجة الرسائل المعلقة"), pending.isNotEmpty()) {
        runTask { withContext(Dispatchers.IO) { pending.asReversed().forEach { ledger.receive(it, retry = true) } } }
    }
    Section(t("Processed messages", "الرسائل المعالجة"))
    messages.filter { it.status != "review" }.take(limit).forEach { msg ->
        TextButton({ go("teach/" + msg.key) }) { Text(msg.sender + " · " + msg.body.take(90)) }
    }
    if (limit < maxOf(checks.size, messages.size)) TextButton({ limit += 30 }) { Text(t("More", "المزيد")) }
}

@Composable
internal fun Panel.TeachScreen(path: String) {
    val editing = path.startsWith("rule/")
    val sms = rows.of<Notice>("sms")[path]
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
    var pattern by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(source?.pattern ?: sms!!.body))
    }
    var wallet by rememberSaveable { mutableStateOf(source?.wallet ?: accounts.firstOrNull()?.id?.toString().orEmpty()) }
    var destination by rememberSaveable { mutableStateOf(source?.destination.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf(source?.kind ?: Kind.EXPENSE) }
    var trust by rememberSaveable { mutableStateOf(source?.trustedBalance == true) }
    if (sms?.reason in listOf("duplicate", "reference")) Text(t("Possible duplicate. Check the wallet before posting.",
        "معاملة مكررة محتملة. راجع المحفظة قبل التسجيل."))
    Wallet(wallet) { wallet = it }
    val labels = listOf(t("Expense", "مصروف"), t("Income", "إيداع"), t("Transfer", "تحويل"),
        t("Fee", "رسوم"), t("Refund", "استرداد"), t("Balance", "رصيد"), t("Ignore", "تجاهل"))
    Choices(Kind.entries.map { it.name to labels[it.ordinal] }, kind.name) { kind = Kind.valueOf(it) }
    if (kind == Kind.TRANSFER) {
        Section(t("Destination wallet", "محفظة الاستلام"))
        Wallet(destination) { destination = it }
    }
    Text(t("Select a value in the message, then tap its role. Keep account digits and transaction words fixed.",
        "حدد قيمة داخل الرسالة ثم اضغط على نوعها. اترك أرقام الحساب وكلمات نوع العملية ثابتة."))
    OutlinedTextField(pattern, { pattern = it }, Modifier.fillMaxWidth())
    val roles = listOf(t("Amount", "المبلغ"), t("Fee", "رسوم"), t("Balance", "الرصيد"), t("Reference", "المرجع"),
        t("Merchant", "التاجر"), t("Date", "تاريخ"), t("Other", "متغير"))
    Choices(fields.mapIndexed { i, role -> role to roles[i] }, "") { role ->
        val sel = pattern.selection
        if (!sel.collapsed) {
            val name = "{" + role + "}"
            pattern = TextFieldValue(pattern.text.replaceRange(sel.min, sel.max, name), TextRange(sel.min + name.length))
        }
    }
    Row { Checkbox(trust, { trust = it }); Text(t("Balance is the final wallet balance", "الرصيد المذكور هو الرصيد النهائي للمحفظة")) }
    val rule = Rule(sender, pattern.text, kind, wallet, destination.ifBlank { null }, trust, source?.id ?: id())
    val parsed = sms?.let { rule.parse(it.body, code(wallet)) }
    if (parsed != null) Text(t("Amount · fee · balance", "المبلغ · الرسم · الرصيد") + "\n" +
        listOf(parsed.amount, parsed.fee, parsed.balance).joinToString(" · ") { it?.show(code(wallet)) ?: "—" })
    val valid = wallet.isNotBlank() && (editing || parsed != null) &&
        (kind != Kind.TRANSFER || destination.isNotEmpty() && destination != wallet)
    Action(t("Save template and apply", "حفظ القالب وتطبيقه"), valid) {
        runTask(done = back) {
            db.withTransaction {
                ledger.save("rule", rule.id, rule)
                if (sms != null) ledger.receive(sms, rule)
            }
        }
    }
    if (sms != null) {
        OutlinedButton({ runTask(done = back) { ledger.receive(sms, rule) } }, enabled = valid) {
            Text(t("Apply once", "تطبيق مرة واحدة"))
        }
        var link by rememberSaveable { mutableStateOf(false) }
        TextButton({ link = !link }) {
            Text(t("Already recorded? Match to wallet", "مسجلة بالفعل؟ اربطها بمعاملة موجودة"))
        }
        if (link) SelectTransaction(txs.filter {
            it.accountId.toString() == wallet || it.toAccountId.toString() == wallet
        }, null) { tx -> if (tx != null) runTask(done = back) { ledger.linkExisting(sms, tx) } }
        TextButton({ runTask(done = back) { ledger.save("sms", path, sms.copy(status = "ignored")) } }) {
            Text(t("Ignore this message", "تجاهل هذه الرسالة"))
        }
    }
}
