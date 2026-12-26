package com.ivy.wallet.finance

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.components.IvyIcon
import com.ivy.wallet.ui.theme.components.IvySwitch
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class WalletStatus(val linked: List<String>, val watching: Int, val pending: Int)

internal fun smsStatus(data: List<com.ivy.data.db.FinanceRow>): Map<String, WalletStatus> {
    val links = data.of<SenderLink>("link")
    val active = data.filter { it.kind == "sender" }.map { it.id }.toSet()
    val pending = data.asSequence().filter { it.kind == "sms" && it.body.contains("\"status\":\"review\"") }
        .map { it.read<Notice>() }.groupingBy { it.wallet ?: links[it.sender]?.wallet }.eachCount()
    val linked = links.keys.groupBy { links.getValue(it).wallet }
    return (linked.keys + pending.keys.filterNotNull()).associateWith { id ->
        val names = linked[id].orEmpty().senderChoices()
        val watching = names.count { sender ->
            links.walletFor(sender) != null && active.any { it.senderKey() == sender.senderKey() }
        }
        WalletStatus(names, watching, pending[id] ?: 0)
    }
}

private fun Panel.canRead() = app.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
private fun Panel.live() = canRead() &&
    app.checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun Panel.WalletSms(wallet: String, tint: Color, compact: Boolean) {
    val status by walletStatus.collectAsState()
    val info = status[wallet]
    val text = when {
        info == null -> t("Link SMS", "ربط الرسائل")
        info.pending > 0 -> t("Review", "مراجعة") + " · " + info.pending
        info.watching == 0 -> t("SMS paused", "الرسائل متوقفة")
        !canRead() -> t("Allow SMS", "سماح بالرسائل")
        compact -> "SMS · " + info.watching
        else -> info.linked.joinToString(" · ")
    }
    Row(Modifier.clip(UI.shapes.rFull).background(tint.copy(alpha = .12f))
        .clickable(role = Role.Button) { go("sms/$wallet") }
        .animateContentSize().heightIn(min = 40.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IvyIcon(Modifier.size(18.dp), R.drawable.ic_vue_messages_msg_text, tint)
        Spacer(Modifier.width(6.dp))
        Text(text, style = UI.typo.c.style(color = tint, fontWeight = FontWeight.ExtraBold),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Panel.PermissionRow(onChange: () -> Unit = {}) {
    var denied by rememberSaveable { mutableStateOf(false) }
    val access = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        denied = !live()
        if (canRead()) scheduleScan(app)
        onChange()
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (canRead()) scheduleScan(app)
        onChange()
    }
    if (live()) return
    OptionRow(R.drawable.ic_vue_security_shield,
        if (denied) t("Open permissions", "فتح الأذونات") else t("Allow SMS access", "السماح بقراءة الرسائل"),
        if (canRead()) t("Inbox updates when Ivy opens. Allow incoming SMS for live updates.",
            "تتحدث الرسائل عند فتح التطبيق. فعّل استقبال الرسائل للتحديث الفوري.")
        else t("Pick a sender from your inbox or paste a message without access.",
            "اختر مرسلاً من رسائلك أو الصق رسالة بدون إذن.")) {
        if (denied) settings.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.packageName)))
        else access.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
    }
}

@Composable
internal fun Toggle(label: String, checked: Boolean, detail: String = "", change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(UI.shapes.r3).toggleable(checked, role = Role.Switch, onValueChange = change)
        .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = UI.typo.b2.style(fontWeight = FontWeight.Bold))
            if (detail.isNotBlank()) {
                Text(detail, style = UI.typo.c.style(color = UI.colors.pureInverse.copy(alpha = .75f)))
            }
        }
        IvySwitch(Modifier.clearAndSetSemantics {}, enabled = checked, onEnabledChange = change)
    }
}

@Composable
internal fun Panel.SenderPicker(initial: String) {
    var wallet by rememberSaveable { mutableStateOf(initial.ifBlank { accounts.singleOrNull()?.id?.toString().orEmpty() }) }
    var input by rememberSaveable { mutableStateOf("") }
    var names by remember { mutableStateOf<List<String>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var limit by rememberSaveable { mutableIntStateOf(12) }
    var moved by rememberSaveable { mutableStateOf("") }
    val linked = links
    val enabled = accounts.any { it.id.toString() == wallet }
    fun connect(address: String) {
        val sender = address.trim()
        if (!enabled) {
            notify(t("Choose a wallet first", "اختر محفظة أولاً"))
            return
        }
        if (linked.variants(sender).values.any { it.wallet != wallet } && moved != sender) {
            moved = sender
            return
        }
        val confirmed = moved == sender
        moved = ""
        runTask(done = {
            scheduleScan(app)
            back()
            go("vendor/" + Uri.encode(sender))
        }) { ledger.connect(sender, wallet, watching = true, confirmMove = confirmed) }
    }
    if (moved.isNotEmpty()) {
        AlertDialog(onDismissRequest = { moved = "" },
            title = { Text(t("Move sender?", "نقل المرسل؟")) },
            text = { Text(moved + " · " + senderWallets(moved) + " → " + walletName(wallet) +
                "\n" + t("Previous records stay in place. Clear payments go to the new wallet.",
                    "لن تتغير المعاملات السابقة. ستُسجّل الدفعات الواضحة في المحفظة الجديدة.")) },
            confirmButton = { TextButton({ connect(moved) }) { Text(t("Move", "نقل")) } },
            dismissButton = { TextButton({ moved = "" }) { Text(t("Cancel", "إلغاء")) } })
    }
    if (accounts.isEmpty()) {
        Caption(t("Create a wallet in Accounts first.", "أضف محفظة من الحسابات أولاً."))
        return
    }
    Wallet(wallet) { wallet = it }
    PermissionRow { attempt++ }
    Field(t("Find or enter a sender", "ابحث عن المرسل أو اكتب اسمه"), input) { input = it; limit = 12 }
    Caption(if (canRead()) t("Clear payments are recorded automatically.", "تُسجَّل المدفوعات الواضحة تلقائيًا.")
        else t("Enter the name exactly as it appears in SMS.", "اكتب اسم المرسل كما يظهر في الرسائل."))
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        failed = false
        names = try {
            if (canRead()) recentSenders(app) else emptyList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
            emptyList()
        }
    }
    if (failed) InboxError { attempt++ }
    if (!canRead() && input.isBlank()) {
        TextButton({ go("paste/") }) { Text(t("Paste a message instead", "لصق رسالة يدوياً")) }
    }
    val query = input.senderKey()
    val choices = remember(names, linked) { (linked.keys + names.orEmpty()).senderChoices() }
    val matches = remember(choices, query) { choices.filter { it.senderKey().contains(query) } }
    if (query.isNotEmpty() && matches.none { it.senderKey() == query }) {
        Action(t("Link ", "ربط ") + input.trim(), enabled) { connect(input) }
    }
    if (names == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    matches.take(limit).forEach { sender ->
        val old = linked.walletFor(sender)
        OptionRow(R.drawable.ic_vue_messages_device_msg, sender.trim(), senderWallets(sender),
            if (old == wallet) "✓" else "+") { connect(sender) }
    }
    if (matches.size > limit) TextButton({ limit += 20 }) { Text(t("More", "المزيد")) }
}

private fun Panel.senderWallets(sender: String) =
    links.variants(sender).values.map { walletName(it.wallet) }.distinct().joinToString(" · ")

@Composable
internal fun Panel.SmsScreen(wallet: String) {
    val linked = remember(rows) { links }
    val active = remember(rows) { rows.of<Long>("sender") }
    val messages = remember(rows, wallet) {
        notices.forWallet(wallet, linked)
    }
    val senders = (linked.keys + active.keys).senderChoices().filter { sender ->
        wallet.isBlank() || linked.variants(sender).values.any { it.wallet == wallet }
    }
    val checks = remember(rows, wallet) {
        rows.of<Checkpoint>("check").values.filter { wallet.isBlank() || it.wallet == wallet }.sortedByDescending { it.time }
    }
    if (senders.isEmpty() && messages.isEmpty() && checks.isEmpty()) {
        if (wallet.isBlank()) Section(t("Link a sender", "ربط مرسل"))
        SenderPicker(wallet)
        return
    }
    if (wallet.isNotEmpty()) Section(walletName(wallet))
    var permissions by remember { mutableIntStateOf(0) }
    PermissionRow { permissions++ }
    val canScan = remember(permissions) { canRead() }
    senders.forEach { sender ->
        val link = linked[sender]
        val count = messages.count { it.sender.senderKey() == sender.senderKey() && it.status == "review" }
        val status = when {
            link == null || linked.walletFor(sender) == null -> t("Choose wallet", "اختر المحفظة")
            sender !in active -> t("Paused", "متوقف")
            !canScan -> t("Permission needed", "يلزم الإذن")
            !live() -> t("On app open", "عند فتح التطبيق")
            link.automatic -> t("Automatic", "تلقائي")
            else -> t("Watching · Review first", "نشط · مراجعة أولاً")
        }
        OptionRow(R.drawable.ic_vue_messages_msg_text, sender,
            listOfNotNull(link?.let { senderWallets(sender) }, status).joinToString(" · "),
            if (count > 0) count.toString() else "") { go("vendor/" + Uri.encode(sender)) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton({ go("sender/$wallet") }) { Text(t("+ Link sender", "+ ربط مرسل")) }
        TextButton({ go("paste/") }) { Text(t("Paste SMS", "لصق رسالة")) }
    }
    InboxMessages(messages, checks)
}

@Composable
internal fun Panel.SenderScreen(id: String) {
    val address = Uri.decode(id)
    val key = address.senderKey()
    val variants = links.variants(address)
    val sender = variants.keys.firstOrNull() ?: address
    val conflict = variants.isNotEmpty() && variants.walletFor(sender) == null
    val link = variants[sender]?.takeUnless { conflict }
    val active = !conflict && rows.any { it.kind == "sender" && it.id.senderKey() == key }
    val scan = rows.find { it.kind == "scan" && it.id == sender }?.read<Long>()
    val rules = remember(rows, sender) { rows.of<Rule>("rule").values.filter { it.sender.senderKey() == key } }
    val messages = remember(rows, sender) { notices.filter { it.sender.senderKey() == key } }
    var wallet by rememberSaveable(link?.wallet) { mutableStateOf(link?.wallet.orEmpty()) }
    if (conflict) {
        Section(senderWallets(sender))
        Caption(t("Monitoring paused. Choose one wallet for future messages.",
            "توقفت المتابعة. اختر محفظة واحدة للرسائل الجديدة."))
    }
    Wallet(wallet) { wallet = it }
    if (wallet != link?.wallet && wallet.isNotEmpty()) {
        Action(t("Link to ", "ربط مع ") + walletName(wallet)) {
            runTask(done = { scheduleScan(app) }) { ledger.connect(sender, wallet, true, confirmMove = true) }
        }
        Caption(t("Only future messages will use this wallet.",
            "سيؤثر الربط على الرسائل الجديدة فقط."))
    }
    var refresh by remember { mutableIntStateOf(0) }
    PermissionRow { refresh++ }
    val read = remember(refresh, active, scan) { canRead() }
    val status = when {
        !active -> t("Paused", "متوقف")
        !read -> t("Waiting for SMS permission", "بانتظار إذن قراءة الرسائل")
        scan == null -> t("Waiting for the first scan", "بانتظار أول فحص")
        else -> t("Last checked · ", "آخر فحص · ") + dateText(scan)
    }
    if (!conflict) {
        Toggle(t("Watch new messages", "متابعة الرسائل الجديدة"), active, status) { enabled ->
            runTask(done = { if (enabled) scheduleScan(app) }) {
                when {
                    link != null -> ledger.connect(sender, link.wallet, enabled)
                    enabled -> ledger.save("sender", sender, System.currentTimeMillis())
                    else -> ledger.rows.remove("sender", sender)
                }
            }
        }
    }
    if (link != null) {
        if (active && read) ReminderPermission()
        val mode = if (link.automatic) t("Only uncertain payments need review.", "تراجع العمليات غير المؤكدة فقط.")
            else t("You approve each payment.", "تراجع كل دفعة قبل تسجيلها.")
        Toggle(t("Automatic payments", "تسجيل الدفعات تلقائيًا"), link.automatic, mode) { enabled ->
            runTask {
                ledger.save("link", sender, link.copy(automatic = enabled))
                if (enabled) ledger.retryPending(sender)
            }
        }
    }
    if (!conflict) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (read) TextButton({ go("history/$id") }) { Text(t("Older SMS", "رسائل سابقة")) }
            TextButton({ go("paste/$id") }) { Text(t("Paste SMS", "لصق رسالة")) }
            if (active && read) TextButton({ scheduleScan(app) }) { Text(t("Scan now", "فحص الآن")) }
        }
    }
    val keys = remember(messages) { messages.map { it.key }.toSet() }
    InboxMessages(messages, remember(rows, keys) { rows.of<Checkpoint>("check").values.filter { it.source in keys }.sortedByDescending { it.time } })
    if (rules.isNotEmpty()) Expand(t("Saved rules", "القوالب المحفوظة") + " · " + rules.size, R.drawable.ic_edit) {
        rules.forEach { rule ->
            val sample = messages.exampleFor(rule)
            val detail = sample?.let { rule.parse(it.body, code(rule.wallet)) }?.let { summary(rule, it) }
            OptionRow(R.drawable.ic_edit, label(rule.kind) + " · " + walletName(rule.wallet),
                detail ?: t("Choose a sample", "اختر رسالة مثال")) { go("teach/rule/" + rule.id) }
        }
    }
    var remove by remember { mutableStateOf(false) }
    TextButton({ remove = true }) { Text(t("Unlink sender", "إلغاء ربط المرسل"), color = MaterialTheme.colorScheme.error) }
    if (remove) AlertDialog(onDismissRequest = { remove = false },
        title = { Text(t("Unlink ", "إلغاء ربط ") + sender + t("?", "؟")) },
        text = { Text(t("Monitoring stops. Saved transactions and rules stay.", "ستتوقف المتابعة وتبقى المعاملات والقوالب.")) },
        confirmButton = { TextButton({ remove = false; runTask(done = back) { ledger.disconnect(sender) } }) { Text(t("Unlink", "إلغاء الربط")) } },
        dismissButton = { TextButton({ remove = false }) { Text(t("Cancel", "رجوع")) } })
}

@Composable
private fun Panel.InboxError(retry: () -> Unit) {
    Caption(t("Couldn’t load the SMS inbox.", "تعذر تحميل الرسائل."))
    TextButton(retry) { Text(t("Try again", "إعادة المحاولة")) }
}

@Composable
internal fun Panel.HistoryScreen(id: String) {
    val sender = Uri.decode(id)
    var period by rememberSaveable { mutableStateOf("30") }
    var date by rememberSaveable { mutableStateOf(LocalDate.now().minusMonths(1).toString()) }
    var preview by remember { mutableStateOf<List<Notice>?>(null) }
    var count by remember { mutableIntStateOf(10) }
    Section(sender)
    Choices(listOf("7" to t("7 days", "٧ أيام"), "30" to t("30 days", "٣٠ يوماً"),
        "all" to t("All", "الكل"), "date" to t("From date", "من تاريخ")), period) {
        period = it; preview = null
    }
    if (period == "date") Field("YYYY-MM-DD", date) { date = it; preview = null }
    var attempt by remember { mutableIntStateOf(0) }
    var denied by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var imported by remember { mutableIntStateOf(0) }
    PermissionRow { attempt++ }
    LaunchedEffect(sender, period, date, attempt) {
        preview = null
        denied = !canRead()
        failed = false
        if (denied) return@LaunchedEffect
        val since = when (period) {
            "all" -> 0L
            "date" -> runCatching { LocalDate.parse(date.normalized()) }.getOrNull()?.atStartOfDay(ZoneId.systemDefault())
                ?.toInstant()?.toEpochMilli() ?: return@LaunchedEffect
            else -> LocalDate.now().minusDays(period.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        val known = rows.filter { it.kind == "sms" }.map { it.id }.toSet()
        try {
            val batch = inbox(app, sender, since, true)
            val unseen = withContext(Dispatchers.Default) { batch.filterNot { it.key in known } }
            imported = batch.size - unseen.size
            preview = unseen
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            denied = true
        } catch (_: Exception) {
            failed = true
        }
    }
    when {
        denied -> {
            Caption(t("Android blocked inbox access.", "منع أندرويد الوصول إلى الرسائل."))
            TextButton({ attempt++ }) { Text(t("Try again", "إعادة المحاولة")) }
        }
        failed -> InboxError { attempt++ }
        preview == null && period != "date" -> LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (preview != null && imported > 0) {
        Caption(t("Already in Ivy", "موجودة في آيفي") + " · " + imported)
    }
    preview?.let { batch ->
        if (batch.isEmpty()) {
            if (imported == 0) Caption(t("No new messages in this period", "لا توجد رسائل جديدة في هذه الفترة"))
        } else {
            Action(t("Import messages", "استيراد الرسائل") + " · " + batch.size, !busy) {
                runTask(done = back) { withContext(Dispatchers.IO) { batch.forEach {
                    if (it.sender == sender) ledger.receive(it) else ledger.queue(it)
                } } }
            }
            batch.asReversed().take(count).forEach { msg ->
                OptionRow(R.drawable.ic_vue_messages_letter, dateText(msg.at), msg.body) {
                    runTask(done = { preview = batch - msg; go("teach/" + msg.key) }) { ledger.queue(msg) }
                }
            }
            if (count < batch.size) TextButton({ count += 20 }) { Text(t("More", "المزيد")) }
        }
    }
}

internal suspend fun Ledger.queue(message: Notice) = db.withTransaction {
    val msg = message.safeNotice() ?: return@withTransaction
    if (rows.get("sms", msg.key) == null) {
        val wallet = rows.list("link").of<SenderLink>("link").walletFor(msg.sender)
        save("sms", msg.key, msg.copy(wallet = wallet, reason = if (msg.authorization) "authorization" else "manual"))
    }
}

@Composable
internal fun Panel.PasteScreen(id: String) {
    var sender by rememberSaveable { mutableStateOf(Uri.decode(id)) }
    var body by remember { mutableStateOf("") }
    if (id.isEmpty()) Field(t("Sender", "المرسل"), sender) { sender = it }
    else Section(sender)
    Field(t("Paste a transaction message", "الصق رسالة معاملة"), body, multiline = true) { body = it }
    val excluded = remember(body) { Notice("", body, 0).safeNotice() == null }
    if (excluded) Caption(t("Security codes are excluded", "لا تُسجل رموز الأمان"))
    Action(t("Review", "مراجعة"), body.isNotBlank() && sender.senderKey().isNotEmpty() && !excluded) {
        val msg = Notice(sender.trim(), body, System.currentTimeMillis()).safeNotice() ?: return@Action
        runTask(done = { back(); go("teach/" + msg.key) }) { ledger.queue(msg) }
    }
}

@Composable
private fun Panel.ReminderPermission() {
    val manager = app.getSystemService(android.app.NotificationManager::class.java)
    var allowed by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    if (allowed) return
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allowed = manager.areNotificationsEnabled()
    }
    val prefs = app.vault.prefs
    if (android.os.Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("remindersAsked", false)) {
        LaunchedEffect(Unit) {
            prefs.edit().putBoolean("remindersAsked", true).apply()
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    TextButton({
        settings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName))
    }) { Text(t("Enable payment reminders", "تفعيل تذكيرات الدفع")) }
}
