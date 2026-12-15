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
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.room.InvalidationTracker
import com.ivy.data.db.FinanceRow
import com.ivy.data.db.entity.*
import com.ivy.ui.LocalFinanceLink
import com.ivy.wallet.IvyAndroidApp
import java.text.DateFormat
import java.util.Date

internal fun dateText(millis: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

internal class Panel(
    val app: IvyAndroidApp, val ar: Boolean, val scope: CoroutineScope,
    val go: (String) -> Unit, val back: () -> Unit
) {
    val ledger = app.ledger
    val db = ledger.db
    var busy by mutableStateOf(false)
    var rows by mutableStateOf<List<FinanceRow>>(emptyList())
    var accounts by mutableStateOf<List<AccountEntity>>(emptyList())
    var loans by mutableStateOf<List<LoanEntity>>(emptyList())
    var records by mutableStateOf<List<LoanRecordEntity>>(emptyList())
    var txs by mutableStateOf<List<TransactionEntity>>(emptyList())
    var base by mutableStateOf("")
    var ready by mutableStateOf(false)
    private var refreshJob: Job? = null
    fun requestRefresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(160)
            refresh()
        }
    }
    val people get() = rows.of<Person>("person")
    val bills get() = rows.of<Bill>("bill")
    val debts get() = rows.of<Debt>("debt")
    val payments get() = rows.of<Payment>("payment")
    fun t(en: String, arabic: String) = if (ar) arabic else en
    fun person(id: String) = when (id) {
        ME -> t("Me", "أنا")
        SHOP -> t("Merchant", "المتجر")
        else -> people[id]?.name ?: id.take(8)
    }
    fun code(id: String) = accounts.firstOrNull { it.id.toString() == id }?.currency ?: base
    fun walletName(id: String) = accounts.firstOrNull { it.id.toString() == id }?.name.orEmpty()
    fun notify(message: String) = Toast.makeText(app, message, Toast.LENGTH_LONG).show()

    fun runTask(error: String? = null, done: () -> Unit = {}, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
                refresh()
                busy = false
                done()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notify(error ?: t("Could not save. Check the values, currency and linked payments.",
                    "تعذر الحفظ. تحقق من القيم والعملة والمدفوعات المرتبطة."))
            } finally { busy = false }
        }
    }

    suspend fun refresh() {
        base = db.settingsDao.findFirstOrNull()?.currency.orEmpty()
        accounts = db.accountDao.findAll()
        loans = db.loanDao.findAll()
        records = db.loanRecordDao.findAll()
        txs = db.transactionDao.findAll().filter { it.dateTime != null }
        rows = db.finance.all()
        ready = true
    }

    fun title(section: String): String = when (section) {
        "receipt" -> t("Photos & receipt", "الصور والفاتورة")
        "people" -> t("People & loans", "الأشخاص والديون")
        "person" -> t("Account statement", "كشف حساب الشخص")
        "bill", "groups" -> t("Group bills", "الفواتير الجماعية")
        "sms" -> t("SMS inbox", "رسائل المعاملات")
        "teach" -> t("Review message", "مراجعة الرسالة")
        "backup" -> t("Local backups", "النسخ الاحتياطية المحلية")
        "pay" -> t("Allocate payment", "توزيع الدفعة")
        "loan" -> t("New loan", "دين جديد")
        else -> t("Wallet tools", "أدوات المحفظة")
    }
}

@Composable
internal fun Field(label: String, value: String, secret: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
}

@Composable
internal fun Action(label: String, enabled: Boolean = true, click: () -> Unit) {
    Button(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(label) }
}

@Composable
internal fun Section(label: String) {
    Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 10.dp))
}

@Composable
internal fun Choices(options: List<Pair<String,String>>, selected: String, change: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (key, label) ->
            FilterChip(selected == key, { change(key) }, { Text(label) })
        }
    }
}

@Composable
internal fun Panel.Wallet(selected: String, change: (String) -> Unit) {
    Choices(accounts.map { it.id.toString() to (it.name + " · " + (it.currency ?: base)) }, selected, change)
}

@Composable
internal fun FinanceHost(app: IvyAndroidApp, unlocked: Boolean, content: @Composable () -> Unit) {
    val ar = LocalConfiguration.current.locales[0].language == "ar"
    val scope = rememberCoroutineScope()
    var stack by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val p = remember(app, ar) { Panel(app, ar, scope,
        { stack = ArrayList(stack + it) }, { stack = ArrayList(stack.dropLast(1)) }) }
    val route = stack.lastOrNull().orEmpty()
    val section = route.substringBefore("/")
    val key = route.substringAfter("/", "")
    val recovery = app.vault.prefs
    var welcome by rememberSaveable { mutableStateOf(!recovery.getBoolean("asked", false)
        && !app.legacyPrefs.getBoolean("onboarding_completed", false)) }
    val link: @Composable (String, String?) -> Unit = { target, tx ->
        FilledTonalButton(onClick = { p.go(if (tx == null) target else target + "/" + tx) },
            modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(p.title(target))
        }
    }
    var revision by remember { mutableLongStateOf(0) }
    DisposableEffect(app) {
        val updates = object : InvalidationTracker.Observer("transactions", "loans", "loan_records") {
            override fun onInvalidated(tables: Set<String>) {
                scope.launch { revision++ }
            }
        }
        p.db.invalidationTracker.addObserver(updates)
        onDispose { p.db.invalidationTracker.removeObserver(updates) }
    }
    CompositionLocalProvider(LocalFinanceLink provides link, com.ivy.ui.LocalLedgerRevision provides revision,
        com.ivy.ui.LocalOpenPeople provides { p.go("people") }) {
        content()
    }
    if (unlocked && welcome) {
        fun dismiss() { welcome = false; recovery.edit().putBoolean("asked", true).apply() }
        AlertDialog(onDismissRequest = { dismiss() },
            title = { Text(p.t("Restore Ivy Wallet?", "استعادة محفظة آيفي؟")) },
            text = { Text(p.t("Choose your local Ivy Wallet folder to check for automatic and manual backups. Official Ivy files can be imported during onboarding.",
                "اختر مجلد آيفي للبحث عن النسخ التلقائية واليدوية. يمكن استيراد ملفات آيفي الأصلية أثناء الإعداد.")) },
            confirmButton = { TextButton({ dismiss(); p.go("backup") }) { Text(p.t("Find backups", "البحث عن النسخ")) } },
            dismissButton = { TextButton({ dismiss() }) { Text(p.t("Start setup", "بدء الإعداد")) } })
    }
    if (route.isEmpty()) {
        if (unlocked && !welcome && app.nav.currentScreen is com.ivy.navigation.MainScreen) p.WeeklyPrompt()
        return
    }
    BackHandler { if (!p.busy && unlocked) p.back() }
    DisposableEffect(p) {
        val watcher = object : InvalidationTracker.Observer("finance", "transactions", "accounts", "loans", "loan_records") {
            override fun onInvalidated(tables: Set<String>) { p.requestRefresh() }
        }
        p.db.invalidationTracker.addObserver(watcher)
        onDispose { p.db.invalidationTracker.removeObserver(watcher) }
    }
    LaunchedEffect(p) { p.refresh() }
    val openGroup = section == "bill" && unlocked && p.bills[key]?.closed == false
    DisposableEffect(route, openGroup) {
        ActiveBill.id = if (openGroup) key else null
        onDispose { ActiveBill.id = null }
    }
    val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF7BDAC6))
        else lightColorScheme(primary = Color(0xFF006B5D), secondaryContainer = Color(0xFFC3F2E8))
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.systemBarsPadding().imePadding().padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    TextButton({ if (!p.busy) p.back() }) { Text(p.t("Back", "رجوع")) }
                    Text(p.title(section), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                if (p.busy || !p.ready) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (p.ready) key(route) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        with(p) {
                            when (section) {
                                "backup" -> BackupScreen()
                                "sms" -> SmsScreen()
                                "teach" -> TeachScreen(key)
                                "people" -> PeopleScreen()
                                "person" -> PersonScreen(key)
                                "loan" -> LoanScreen(key)
                                "pay" -> PayScreen(key)
                                "groups" -> GroupsScreen(key)
                                "bill" -> BillScreen(key)
                                "receipt" -> ReceiptScreen(key)
                                else -> {
                                    val count = rows.of<Notice>("sms").values.count { it.status == "review" } +
                                        rows.of<Checkpoint>("check").values.count { it.state == "pending" }
                                    Section(t("Review and organize", "المراجعة والتنظيم"))
                                    listOf("sms", "people", "groups", "backup").forEach {
                                        Action(title(it) + if (it == "sms") " · " + count else "") { go(it) }
                                    }
                                    BackupSummary()
                                }
                            }
                        }
                        Spacer(Modifier.height(30.dp))
                    }
                }
            }
        }
    }
}

/** Linked amounts must be edited through the allocation or bill, never as a detached transaction. */
@Composable
internal fun LinkedEntry(kind: String, id: String, legacy: @Composable () -> Unit) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as IvyAndroidApp
    val revision = com.ivy.ui.LocalLedgerRevision.current
    val target by produceState<String?>(null, kind, id, revision) {
        value = if (kind == "loan") app.ledger.load<Debt>("debt", id)?.person.orEmpty()
        else app.ledger.load<String>("used", id).orEmpty()
    }
    when (target) {
        null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        "" -> legacy()
        else -> {
            val ar = LocalConfiguration.current.locales[0].language == "ar"
            val person = if (kind == "loan") target else null
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton({ app.nav.back() }) { Text(if (ar) "رجوع" else "Back") }
                Text(if (ar) "يرتبط هذا السجل بدفعات أخرى. افتح التفاصيل لمراجعتها معاً."
                    else "This entry belongs to a payment or group bill. Open its details to review the full history.")
                if (person != null) com.ivy.ui.FinanceLink("person", person)
                else com.ivy.ui.FinanceLink("receipt", id)
            }
        }
    }
}

@Composable
private fun Panel.WeeklyPrompt() {
    var pending by remember { mutableStateOf<Checkpoint?>(null) }
    var account by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("") }
    var skipped by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    DisposableEffect(db, skipped) {
        var job: Job? = null
        fun checkInbox() {
            job?.cancel()
            job = scope.launch {
                delay(450)
                val check = db.finance.list("check").map { it.read<Checkpoint>() }
                    .filter { it.state == "pending" && it.source !in skipped }.maxByOrNull { it.time }
                if (check != null) {
                    val wallet = db.accountDao.findById(check.wallet.uuid())
                    if (wallet == null || wallet.isDeleted) return@launch
                    account = wallet.name
                    currency = wallet.currency ?: db.settingsDao.findFirstOrNull()?.currency ?: return@launch
                }
                pending = check
            }
        }
        val observer = object : InvalidationTracker.Observer("finance") {
            override fun onInvalidated(tables: Set<String>) { scope.launch { checkInbox() } }
        }
        db.invalidationTracker.addObserver(observer)
        checkInbox()
        onDispose { job?.cancel(); db.invalidationTracker.removeObserver(observer) }
    }
    pending?.let { c ->
        AlertDialog(
            onDismissRequest = { skipped = ArrayList(skipped + c.source); pending = null },
            title = { Text(t("Check the balance of ", "مراجعة رصيد ") + account) },
            text = { Text(dateText(c.time) + "\n" +
                t("Wallet ", "المحفظة ") + (c.target - c.delta).show(currency) + " " + currency +
                "\n" + t("SMS ", "الرسالة ") + c.target.show(currency) + " " + currency +
                "\n" + t("Difference ", "الفرق ") + c.delta.show(currency) +
                "\n\n" + t("Review any missing fees before approving an adjustment.",
                    "راجع الرسوم المفقودة قبل الموافقة على تعديل الرصيد.")) },
            confirmButton = { Button({ go("sms") }) { Text(t("Review", "مراجعة")) } },
            dismissButton = { TextButton({ skipped = ArrayList(skipped + c.source); pending = null }) { Text(t("Later", "لاحقاً")) } }
        )
    }
}
