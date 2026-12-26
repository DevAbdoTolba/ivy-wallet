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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import android.widget.Toast
import android.net.Uri
import androidx.compose.ui.text.style.TextOverflow
import com.ivy.design.system.colors.IvyColors
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.wallet.ui.theme.components.IvyToolbar
import androidx.compose.ui.platform.LocalConfiguration
import androidx.room.InvalidationTracker
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.ivy.data.db.FinanceRow
import com.ivy.data.db.entity.*
import com.ivy.wallet.IvyAndroidApp
import java.text.DateFormat
import java.util.Date

internal fun dateText(millis: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

internal class Panel(
    val app: IvyAndroidApp, val ar: Boolean, val scope: CoroutineScope,
    val go: (String) -> Unit, val back: () -> Unit, val openLoan: (java.util.UUID) -> Unit
) {
    val ledger = app.ledger
    val db = ledger.db
    val walletStatus = db.finance.observe().map(::smsStatus).flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyMap())
    var busy by mutableStateOf(false)
    var rows by mutableStateOf<List<FinanceRow>>(emptyList())
    var accounts by mutableStateOf<List<AccountEntity>>(emptyList())
    var loans by mutableStateOf<List<LoanEntity>>(emptyList())
    var records by mutableStateOf<List<LoanRecordEntity>>(emptyList())
    var txs by mutableStateOf<List<TransactionEntity>>(emptyList())
    var base by mutableStateOf("")
    var notices by mutableStateOf<List<Notice>>(emptyList())
    var ready by mutableStateOf(false)
    private var refreshJob: Job? = null
    fun requestRefresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(160)
            refresh()
        }
    }
    val links by derivedStateOf { rows.of<SenderLink>("link") }
    val people by derivedStateOf { rows.of<Person>("person") }
    val bills by derivedStateOf { rows.of<Bill>("bill") }
    val debts by derivedStateOf { rows.of<Debt>("debt") }
    val payments by derivedStateOf { rows.of<Payment>("payment") }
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

    private val refreshLock = Mutex()

    // Publish loans, allocations and wallet movements together, even if a write triggers two refreshes.
    suspend fun refresh() = refreshLock.withLock {
        val publish = db.withTransaction {
            val currency = db.settingsDao.findFirstOrNull()?.currency.orEmpty()
            val wallets = db.accountDao.findAll()
            val currentLoans = db.loanDao.findAll()
            val history = db.loanRecordDao.findAll()
            val transactions = db.transactionDao.findAll().filter { it.dateTime != null }
            val next = db.finance.all()
            val messages = if (rows == next) notices else next.of<Notice>("sms").values.sortedByDescending { it.at }
            val apply: () -> Unit = {
                base = currency
                accounts = wallets
                loans = currentLoans
                records = history
                txs = transactions
                notices = messages
                rows = next
                ready = true
            }
            apply
        }
        publish()
    }

    fun title(section: String): String = when (section) {
        "receipt" -> t("Photos & receipt", "الصور والفاتورة")
        "bill", "groups" -> t("Group bills", "الفواتير الجماعية")
        "sms" -> t("SMS", "الرسائل")
        "sender" -> t("Link a sender", "ربط مرسل")
        "history" -> t("Older messages", "الرسائل السابقة")
        "paste" -> t("Paste SMS", "لصق رسالة")
        "vendor" -> t("Sender settings", "إعدادات المرسل")
        "teach" -> t("Review message", "مراجعة الرسالة")
        "backup" -> t("Local backups", "النسخ الاحتياطية المحلية")
        else -> t("Wallet tools", "أدوات المحفظة")
    }
}

@Composable
internal fun FinanceHost(app: IvyAndroidApp, unlocked: Boolean, content: @Composable () -> Unit) {
    val ar = LocalConfiguration.current.locales[0].language == "ar"
    val scope = rememberCoroutineScope()
    var stack by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val holder = rememberSaveableStateHolder()
    val focus = LocalFocusManager.current
    val p = remember(app, ar, holder, focus) { Panel(app, ar, scope, {
        if (stack.lastOrNull() != it) {
            focus.clearFocus()
            stack = ArrayList(stack + it)
        }
    }, {
        focus.clearFocus()
        stack.lastOrNull()?.let { holder.removeState(it) }
        stack = ArrayList(stack.dropLast(1))
    }, { id ->
        focus.clearFocus()
        stack.forEach { holder.removeState(it) }
        stack = arrayListOf()
        val destination = com.ivy.navigation.LoanDetailsScreen(id)
        if (app.nav.currentScreen != destination) app.nav.navigateTo(destination)
    }) }
    val review by app.paymentReview
    LaunchedEffect(review, unlocked) {
        val key = review ?: return@LaunchedEffect
        if (!unlocked) return@LaunchedEffect
        val message = app.ledger.load<Notice>("sms", key)
        if (message?.authorization == true && message.status == "review") p.go("teach/$key")
        app.paymentReview.value = null
    }
    val route = stack.lastOrNull().orEmpty()
    val recovery = app.vault.prefs
    var welcome by rememberSaveable { mutableStateOf(!recovery.getBoolean("asked", false)
        && !app.legacyPrefs.getBoolean("onboarding_completed", false)) }
    var revision by remember { mutableLongStateOf(0) }
    DisposableEffect(app) {
        val updates = object : InvalidationTracker.Observer("transactions", "loans", "loan_records", "finance") {
            override fun onInvalidated(tables: Set<String>) {
                scope.launch { revision++ }
            }
        }
        p.db.invalidationTracker.addObserver(updates)
        onDispose { p.db.invalidationTracker.removeObserver(updates) }
    }
    CompositionLocalProvider(com.ivy.ui.LocalLedgerRevision provides revision,
        LocalLoanPanel provides p,
        com.ivy.ui.LocalOpenFinance provides p.go,
        com.ivy.ui.LocalWalletSms provides { wallet, tint, small -> p.WalletSms(wallet, tint, small) }) {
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
    }
    val lastRoute = remember { mutableStateOf(route) }
    if (route.isNotEmpty()) lastRoute.value = route
    AnimatedVisibility(
        visible = route.isNotEmpty(),
        enter = fadeIn(tween(150)) + slideInVertically(tween(210)) { it / 12 },
        exit = fadeOut(tween(135)) + slideOutVertically(tween(165)) { it / 14 }
    ) {
        val page = route.ifEmpty { lastRoute.value }
        WalletPage(p, page, stack.size.coerceAtLeast(1), unlocked, holder)
    }
}

@Composable
private fun WalletPage(
    p: Panel,
    route: String,
    depth: Int,
    unlocked: Boolean,
    holder: androidx.compose.runtime.saveable.SaveableStateHolder
) {
    val section = route.substringBefore("/")
    val key = route.substringAfter("/", "")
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
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val typography = MaterialTheme.typography.copy(
        bodyLarge = UI.typo.b2, bodyMedium = UI.typo.b2, bodySmall = UI.typo.c,
        titleLarge = UI.typo.b1, titleMedium = UI.typo.b2,
        labelLarge = UI.typo.b2.copy(fontWeight = FontWeight.Bold)
    )
    val colors = MaterialTheme.colorScheme
    MaterialTheme(
        typography = typography,
        colorScheme = if (UI.colors.isLight) colors else colors.copy(
            primary = IvyColors.Purple.extraLight,
            onPrimary = UI.colors.pure
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = UI.colors.pure, contentColor = UI.colors.pureInverse) {
            Column(Modifier.systemBarsPadding().imePadding()) {
                IvyToolbar(onBack = { if (!p.busy && unlocked) p.back() }) {
                    Spacer(Modifier.width(16.dp))
                    Text(
                        text = when (section) {
                            "vendor" -> Uri.decode(key)
                            else -> p.title(section)
                        },
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = UI.typo.b1.style(fontWeight = FontWeight.ExtraBold)
                    )
                    if (p.busy || !p.ready) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(20.dp))
                }
                if (p.ready) AnimatedContent(
                    targetState = route to depth,
                    transitionSpec = {
                        val sign = if ((targetState.second > initialState.second) != rtl) 1 else -1
                        (slideInHorizontally(tween(210)) { sign * it / 6 } + fadeIn(tween(180))) togetherWith
                            (slideOutHorizontally(tween(170)) { -sign * it / 8 } + fadeOut(tween(125)))
                    },
                    label = "Wallet navigation"
                ) { (page, _) ->
                    val id = page.substringAfter("/", "")
                    holder.SaveableStateProvider(page) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 36.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            with(p) {
                                when (page.substringBefore("/")) {
                                    "backup" -> BackupScreen()
                                    "sms" -> SmsScreen(id)
                                    "sender" -> SenderPicker(id)
                                    "vendor" -> SenderScreen(id)
                                    "history" -> HistoryScreen(id)
                                    "paste" -> PasteScreen(id)
                                    "teach" -> TeachScreen(id)
                                    "groups" -> GroupsScreen(id)
                                    "bill" -> BillScreen(id)
                                    "receipt" -> ReceiptScreen(id)
                                    else -> SmsScreen("")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Linked amounts must be edited through the allocation or bill, never as a detached transaction. */
@Composable
internal fun LinkedEntry(id: String, legacy: @Composable () -> Unit) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as IvyAndroidApp
    val revision = com.ivy.ui.LocalLedgerRevision.current
    var target by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id, revision) {
        val link = app.ledger.load<String>("used", id)
        val loan = link?.takeIf { app.ledger.rows.get("debt", it) != null }
            ?: app.ledger.load<Payment>("payment", id)?.allocations?.map { it.loan }?.distinct()?.singleOrNull()
        target = when {
            loan != null -> "loan/$loan"
            link != null -> "receipt/$id"
            else -> ""
        }
    }
    when (target) {
        null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        "" -> legacy()
        else -> {
            val open = com.ivy.ui.LocalOpenFinance.current
            LaunchedEffect(target, id) {
                if (open != null) {
                    app.nav.back()
                    val destination = requireNotNull(target)
                    if (destination.startsWith("loan/")) {
                        val screen = com.ivy.navigation.LoanDetailsScreen(destination.substringAfter('/').uuid())
                        if (app.nav.currentScreen != screen) app.nav.navigateTo(screen)
                    } else open(destination)
                }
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
