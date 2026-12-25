package com.ivy.wallet.finance

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.room.withTransaction
import androidx.work.*
import com.ivy.base.model.TransactionType
import com.ivy.wallet.IvyAndroidApp
import java.time.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object ActiveBill {
    @Volatile var id: String? = null
}

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION) scheduleScan(context, true)
    }
}

internal fun scheduleScan(context: Context, incoming: Boolean = false) {
    if (context.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return
    val work = OneTimeWorkRequestBuilder<InboxWorker>()
        .setInputData(workDataOf("group" to ActiveBill.id))
        .setInitialDelay(if (incoming) 3 else 0, java.util.concurrent.TimeUnit.SECONDS).build()
    WorkManager.getInstance(context).enqueueUniqueWork("inbox",
        ExistingWorkPolicy.APPEND_OR_REPLACE, work)
}

internal suspend fun inbox(
    context: Context,
    sender: String,
    since: Long,
    historical: Boolean,
    group: String? = null,
    addresses: List<String>? = null
): List<Notice> = withContext(Dispatchers.IO) {
    val key = sender.senderKey()
    val variants = (addresses ?: recentSenders(context, since)).filter { it.senderKey() == key }
    val result = mutableListOf<Notice>()
    for (address in (variants + sender).distinct()) {
        val cursor = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf("address", "body", "date"),
            "address = ? AND date >= ?",
            arrayOf(address, since.toString()),
            "date ASC"
        )
        checkNotNull(cursor).use {
            while (it.moveToNext()) {
                // Some providers compare address case-insensitively. Keep the actual identity
                // and timestamp so an old import cannot appear again under another spelling.
                if (it.getString(0) != address) continue
                val body = it.getString(1) ?: continue
                val at = it.getLong(2)
                if (at >= since && !blocked(body)) result += Notice(address, body, at, historical, group = group)
            }
        }
    }
    result.distinct().sortedBy { it.at }
}

class InboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ledger = (applicationContext as IvyAndroidApp).ledger
        return try {
            val watched = ledger.rows.list("sender")
            if (watched.isEmpty()) return Result.success()
            val addresses = recentSenders(applicationContext, watched.minOf { it.read<Long>() })
            val links = ledger.rows.list("link").of<SenderLink>("link")
            for (row in watched) {
                if (row.id in links && links.walletFor(row.id) == null) continue
                val since = row.read<Long>()
                val started = System.currentTimeMillis()
                val messages = inbox(applicationContext, row.id, since, false, inputData.getString("group"), addresses)
                for (message in messages) {
                    val stillWatching = ledger.db.withTransaction {
                        if (ledger.rows.get("sender", row.id) != row) return@withTransaction false
                        // A visually similar address never inherits an automatic posting rule.
                        if (message.sender == row.id) ledger.receive(message)
                        else ledger.queue(message)
                        true
                    }
                    if (!stillWatching) break
                }
                ledger.db.withTransaction {
                    if (ledger.rows.get("sender", row.id) == row) {
                        ledger.save("scan", row.id, started)
                        messages.lastOrNull()?.let {
                            ledger.save("sender", row.id, maxOf(since, it.at - 60000L))
                        }
                    }
                }
            }
            Result.success()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            Result.failure()
        } catch (_: Exception) {
            if (runAttemptCount < 4) Result.retry() else Result.failure()
        }
    }
}

internal suspend fun Ledger.balance(wallet: String, at: Long): Long {
    val currency = code(wallet)
    val source = wallet.uuid()
    return (db.transactionDao.findAllByAccount(source) +
        db.transactionDao.findAllTransfersToAccount(source))
        .filter { it.dateTime?.toEpochMilli()?.let { t -> t <= at } == true }
        .map {
            when {
                it.accountId != source -> (it.toAmount ?: it.amount).units(currency)
                it.type == TransactionType.INCOME -> it.amount.units(currency)
                else -> -it.amount.units(currency)
            }
        }.total()
}

internal suspend fun Ledger.calibrate(check: Checkpoint, approve: Boolean, auto: Boolean = false) {
    db.withTransaction {
        val last = load<Checkpoint>("check", check.source)
        require(last == null || last.state == "pending")
        val gap = Math.subtractExact(check.target, balance(check.wallet, check.time))
        val currentWeek = week(LocalDate.now())
        val isCurrent = week(Instant.ofEpochMilli(check.time).atZone(ZoneId.systemDefault()).toLocalDate()) == currentWeek
        val allowed = if (auto) isCurrent && load<String>("week", check.wallet) == currentWeek
            else approve && gap == check.delta
        val tx = if (gap != 0L && allowed) {
            if (!auto && isCurrent) save("week", check.wallet, currentWeek)
            post(check.wallet, gap, "Balance adjustment · تسوية الرصيد", Instant.ofEpochMilli(check.time)).also {
                save("used", it, check.source)
                save("adjustment", it, check.source)
            }
        } else null
        save("check", check.source, check.copy(delta = gap, transaction = tx,
            state = if (gap == 0L) "balanced" else if (tx != null) "applied" else "pending"))
    }
}

internal suspend fun Ledger.reverse(check: Checkpoint) = db.withTransaction {
    require(load<Checkpoint>("check", check.source) == check)
    check.transaction?.let {
        db.writeTransactionDao.deleteById(it.uuid())
        rows.remove("used", it)
        rows.remove("adjustment", it)
    }
    save("check", check.source, check.copy(state = "dismissed", transaction = null))
    rows.remove("week", check.wallet)
}

internal suspend fun Ledger.receive(sms: Notice, selected: Rule? = null, retry: Boolean = false) {
    if (blocked(sms.body)) return
    db.withTransaction {
        val old = load<Notice>("sms", sms.key)
        if (old != null && (!(retry || selected != null) || old.status != "review")) return@withTransaction
        val link = load<SenderLink>("link", sms.sender)
        // A sender can be moved while a message is still awaiting approval.
        // Only an explicit confirmation can post that message to its original account.
        val target = old?.wallet ?: link?.wallet ?: sms.wallet
        if (retry && selected == null && (link == null || link.wallet != target)) return@withTransaction
        if (selected != null && link != null) require(selected.wallet == target)
        val session = if (sms.historical) null else sms.group ?: ActiveBill.id
        val rules = selected?.let { listOf(it) } ?: rows.list("rule").map { it.read<Rule>() }
        val candidates = rules.filter { it.sender == sms.sender &&
            (selected != null || link == null || it.wallet == link.wallet && target == link.wallet) }.mapNotNull { rule ->
            val code = db.accountDao.findById(rule.wallet.uuid())?.takeUnless { it.isDeleted }
                ?.let { it.currency ?: db.settingsDao.findFirst().currency } ?: return@mapNotNull null
            rule.parse(sms.body, code)?.let { rule to it }
        }
        suspend fun review(reason: String) = save("sms", sms.key, sms.copy(reason = reason, group = session, wallet = target))
        if (candidates.size != 1) return@withTransaction review(if (candidates.isEmpty()) "unknown" else "ambiguous")
        val (rule, data) = candidates.single()
        val wallet = rule.wallet
        val currency = code(wallet)
        val time = Instant.ofEpochMilli(sms.at)
        if (rule.kind == Kind.IGNORE) {
            save("sms", sms.key, sms.copy(wallet = wallet, status = "ignored"))
            return@withTransaction
        }
        val destination = if (rule.kind == Kind.TRANSFER) rule.destination else null
        if (rule.kind == Kind.TRANSFER && (destination == null || destination == wallet ||
                runCatching { code(destination) }.getOrNull() != currency)) return@withTransaction review("wallet")
        val fee = if (rule.kind == Kind.FEE) maxOf(data.fee, data.amount) else data.fee
        val value = when (rule.kind) {
            Kind.INCOME, Kind.REFUND -> data.amount
            Kind.EXPENSE, Kind.TRANSFER -> -data.amount
            else -> 0L
        }
        val ref = data.reference
        val refKey = (wallet + "|" + ref).toByteArray().digest()
        val refKind = if (rule.kind == Kind.REFUND) "refund" else if (rule.kind == Kind.FEE) "fee" else "ref"
        val previous = if (ref.isEmpty()) null else load<String>(refKind, refKey)
        if (previous != null && rule.kind != Kind.BALANCE) {
            val prior = load<Notice>("sms", previous)
            if (prior != null) {
                val transaction = prior.transactions.mapNotNull { db.transactionDao.findById(it.uuid()) }
                val mirror = transaction.any { it.type == TransactionType.TRANSFER &&
                    it.toAccountId == wallet.uuid() && it.amount.units(currency) == value }
                if (!mirror && prior.body.normalized() != sms.body.normalized()) return@withTransaction review("reference")
                save("sms", sms.key, sms.copy(wallet = wallet, status = "linked", transactions = prior.transactions,
                    reference = ref, rule = rule.id))
                if (mirror) reconcile(sms, rule, data)
                return@withTransaction
            }
        }
        val nearby = if (value != 0L || fee > 0L) db.transactionDao.findAllBetween(
            time.minusSeconds(180), time.plusSeconds(180)) else emptyList()
        if (selected == null && nearby.any { t ->
                (t.accountId == wallet.uuid() || t.toAccountId == wallet.uuid() ||
                    destination != null && t.accountId == destination.uuid()) &&
                    t.amount.units(currency) == (if (value == 0L) fee else kotlin.math.abs(value))
            }) return@withTransaction review("duplicate")
        if (selected == null && link?.automatic == false) {
            save("sms", sms.key, sms.copy(reason = "confirm", wallet = wallet, rule = rule.id, group = session))
            return@withTransaction
        }
        val txs = mutableListOf<String>()
        val label = listOf(data.merchant, data.date, ref).filter { it.isNotBlank() }.joinToString(" · ")
        if (value != 0L) txs += post(wallet, value, label, time, destination)
        if (fee > 0) {
            val already = ref.isNotEmpty() && rows.get("fee", refKey) != null
            if (!already) {
                txs += post(wallet, -fee, "Fee · رسوم · " + label, time)
                if (ref.isNotEmpty()) save("fee", refKey, sms.key)
                // Replace a provisional debit when its separate fee arrives.
                val provisional = rows.list("check").map { it.read<Checkpoint>() }.filter {
                    it.state == "applied" && it.wallet == wallet && it.delta == -fee &&
                        sms.at - it.time in 0..86400000 && (ref.isBlank() ||
                        load<Notice>("sms", it.source)?.reference == ref)
                }.singleOrNull()
                if (provisional != null && (ref.isNotBlank() ||
                        data.balance == balance(wallet, sms.at) + fee)) {
                    val key = requireNotNull(provisional.transaction)
                    db.writeTransactionDao.deleteById(key.uuid())
                    rows.remove("used", key)
                    rows.remove("adjustment", key)
                    save("check", provisional.source, provisional.copy(state = "fee", transaction = null))
                }
            }
        }
        if (ref.isNotEmpty() && value != 0L) {
            save(refKind, refKey, sms.key)
            if (destination != null) save("ref", (destination + "|" + ref).toByteArray().digest(), sms.key)
        }
        val group = session?.takeIf { load<Bill>("bill", it)?.closed == false }
        save("sms", sms.key, sms.copy(wallet = wallet, status = "posted", transactions = txs,
            reference = ref, rule = rule.id, reason = "", group = group))
        if (group != null) for (tx in txs) save("prompt", tx, group)
        reconcile(sms, rule, data)
    }
}

// Recompute at the SMS timestamp, not against today's cash after a historical import.
// A newer trusted closing balance supersedes any unapproved earlier proposal.
private suspend fun Ledger.reconcile(sms: Notice, rule: Rule, data: Parsed) {
    val target = data.balance ?: return
    if (!rule.trustedBalance) return
    val wallet = rule.wallet
    val latest = load<Long>("lastBalance", wallet) ?: Long.MIN_VALUE
    if (sms.at < latest) return
    save("lastBalance", wallet, sms.at)
    val outstanding = rows.list("check").map { it.read<Checkpoint>() }.filter {
        it.wallet == wallet && it.state == "pending"
    }
    for (item in outstanding) {
        save("check", item.source, item.copy(state = "superseded"))
    }
    val gap = Math.subtractExact(target, balance(wallet, sms.at))
    if (gap != 0L) {
        calibrate(Checkpoint(wallet, target, gap, sms.at, sms.key), approve = false,
            auto = !sms.historical && outstanding.isEmpty())
    }
}

internal suspend fun Ledger.linkExisting(sms: Notice, tx: String) = db.withTransaction {
    require(load<Notice>("sms", sms.key)?.status == "review")
    val transaction = requireNotNull(db.transactionDao.findById(tx.uuid()))
    require(!transaction.isDeleted && transaction.dateTime != null)
    save("sms", sms.key, sms.copy(wallet = transaction.accountId.toString(), status = "linked", transactions = listOf(tx)))
    val group = sms.group ?: ActiveBill.id
    if (group != null && load<Bill>("bill", group)?.closed == false) {
        save("prompt", tx, group)
    }
}
