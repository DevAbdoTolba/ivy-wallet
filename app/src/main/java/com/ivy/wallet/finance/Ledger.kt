package com.ivy.wallet.finance

import androidx.room.withTransaction
import com.ivy.base.model.LoanRecordType
import com.ivy.base.model.TransactionType
import com.ivy.data.db.FinanceRow
import com.ivy.data.db.IvyRoomDatabase
import com.ivy.data.db.entity.*
import com.ivy.data.model.LoanType
import java.time.Instant
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
internal inline fun <reified T> FinanceRow.read(): T = codec.decodeFromString(body)
internal inline fun <reified T> List<FinanceRow>.of(kind: String) =
    filter { it.kind == kind }.associate { it.id to it.read<T>() }

internal fun remaining(
    loan: LoanEntity, records: List<LoanRecordEntity>, code: String
): Long = records.filter { it.loanId == loan.id && !it.interest && !it.isDeleted }
    .fold(loan.amount.units(code)) { balance, r ->
        val amount = (r.convertedAmount ?: r.amount).units(code)
        Math.addExact(balance, if (r.loanRecordType == LoanRecordType.INCREASE) amount else -amount)
    }

@Singleton
internal class Ledger @Inject constructor(val db: IvyRoomDatabase) {
    val rows get() = db.finance
    suspend inline fun <reified T> save(kind: String, key: String, value: T) {
        rows.put(FinanceRow(kind, key, codec.encodeToString(value)))
    }
    suspend inline fun <reified T> load(kind: String, key: String) = rows.get(kind, key)?.read<T>()

    suspend fun code(wallet: String): String {
        val account = requireNotNull(db.accountDao.findById(wallet.uuid()))
        require(!account.isDeleted)
        return account.currency ?: db.settingsDao.findFirst().currency
    }

    suspend fun post(
        wallet: String, signed: Long, label: String, time: Instant = Instant.now(),
        destination: String? = null, tx: String = id()
    ): String {
        val currency = code(wallet)
        require(signed != 0L && signed != Long.MIN_VALUE)
        if (destination != null) require(destination != wallet && code(destination) == currency && signed < 0)
        val value = kotlin.math.abs(signed).legacy(currency)
        db.writeTransactionDao.save(TransactionEntity(
            accountId = wallet.uuid(), id = tx.uuid(), dateTime = time, amount = value,
            title = label, toAccountId = destination?.uuid(), toAmount = destination?.let { value },
            type = when {
                destination != null -> TransactionType.TRANSFER
                signed > 0 -> TransactionType.INCOME
                else -> TransactionType.EXPENSE
            }
        ))
        return tx
    }

    suspend fun match(tx: String, wallet: String, signed: Long) {
        val value = requireNotNull(db.transactionDao.findById(tx.uuid()))
        require(value.accountId == wallet.uuid() && value.dateTime != null && !value.isDeleted)
        require(value.loanId == null && value.loanRecordId == null && rows.get("used", tx) == null)
        require(value.type == if (signed > 0) TransactionType.INCOME else TransactionType.EXPENSE)
        require(value.amount.units(code(wallet)) == kotlin.math.abs(signed))
    }

    suspend fun createLoan(
        who: String, wallet: String, title: String, parts: List<Part>,
        lend: Boolean, group: String? = null, advance: Boolean = true
    ) = db.withTransaction {
        require(rows.get("person", who) != null && title.isNotBlank())
        require(parts.isNotEmpty() && parts.all { it.amount > 0 && it.title.isNotBlank() })
        val amount = parts.map { it.amount }.total()
        val currency = code(wallet)
        val loan = LoanEntity(
            name = title, amount = amount.legacy(currency), accountId = wallet.uuid(),
            type = if (lend) LoanType.LEND else LoanType.BORROW, dateTime = LocalDateTime.now()
        )
        val key = loan.id.toString()
        db.writeLoanDao.save(loan)
        save("debt", key, Debt(who, currency, parts, group))
        if (advance && group == null) {
            val tx = post(wallet, if (lend) -amount else amount, title)
            save("used", tx, key)
        }
        key
    }

    suspend fun assign(loan: LoanEntity, who: String) = db.withTransaction {
        val key = loan.id.toString()
        val currency = loan.accountId?.let { code(it.toString()) } ?: db.settingsDao.findFirst().currency
        val old = load<Debt>("debt", key)
        val open = remaining(loan, db.loanRecordDao.findAllByLoanId(loan.id), currency)
        val parts = if (open > 0) listOf(Part(loan.name, open)) else emptyList()
        save("debt", key, old?.copy(person = who) ?: Debt(who, currency, parts))
    }

    suspend fun pay(
        wallet: String, who: String, amounts: List<Allocation>, linked: String? = null,
        replacing: String? = null
    ) = db.withTransaction {
        if (replacing != null) undo(replacing)
        require(amounts.isNotEmpty() && amounts.all { it.amount > 0 })
        require(amounts.distinctBy { it.part }.size == amounts.size)
        val currency = code(wallet)
        val paid = rows.list("payment").flatMap { it.read<Payment>().allocations }
        val loans = amounts.groupBy { it.loan }.map { (key, batch) ->
            val loan = requireNotNull(db.loanDao.findById(key.uuid()))
            val debt = requireNotNull(load<Debt>("debt", key))
            require(!loan.isDeleted && debt.person == who && debt.currency == currency)
            require(batch.map { it.amount }.total() <= remaining(loan,
                db.loanRecordDao.findAllByLoanId(loan.id), currency))
            for (a in batch) {
                val part = debt.parts.single { it.id == a.part }
                val already = paid.filter { it.part == part.id }.map { it.amount }.total()
                require(a.amount <= part.amount - already)
            }
            loan
        }
        val lend = loans.map { it.type }.distinct().single() == LoanType.LEND
        val total = amounts.map { it.amount }.total()
        val signed = if (lend) total else -total
        val name = requireNotNull(load<Person>("person", who)).name
        if (linked != null) match(linked, wallet, signed)
        val tx = linked ?: post(wallet, signed, name)
        val time = requireNotNull(db.transactionDao.findById(tx.uuid())?.dateTime)
        for (a in amounts) {
            db.writeLoanRecordDao.save(LoanRecordEntity(
                id = a.record.uuid(), loanId = a.loan.uuid(), amount = a.amount.legacy(currency),
                accountId = wallet.uuid(), dateTime = time, note = name
            ))
        }
        save("payment", tx, Payment(tx, amounts, linked == null))
        save("used", tx, who)
    }

    suspend fun undo(tx: String) = db.withTransaction {
        val payment = requireNotNull(load<Payment>("payment", tx))
        payment.allocations.forEach { db.writeLoanRecordDao.deleteById(it.record.uuid()) }
        if (payment.created) db.writeTransactionDao.deleteById(tx.uuid())
        rows.remove("payment", tx)
        rows.remove("used", tx)
    }

    suspend fun update(bill: Bill) = db.withTransaction {
        val last = load<Bill>("bill", bill.id)
        require(last == null || (!last.closed && last.updated == bill.updated))
        save("bill", bill.id, bill.copy(updated = maxOf(bill.updated + 1, System.currentTimeMillis())))
    }

    suspend fun close(bill: Bill) = db.withTransaction {
        require(!bill.closed && load<Bill>("bill", bill.id) == bill)
        val settlement = bill.settle()
        val committed = bill.paid.map { p ->
            if (p.from != ME && p.to != ME) {
                require(p.tx == null)
                p
            } else {
                val wallet = p.wallet ?: bill.wallet
                require(code(wallet) == bill.currency)
                val signed = if (p.from == ME) -p.amount else p.amount
                if (p.tx != null) match(p.tx, wallet, signed)
                val tx = p.tx ?: post(wallet, signed, bill.title)
                save("used", tx, bill.id)
                p.copy(tx = tx)
            }
        }
        val personal = settlement.filter { it.from == ME || it.to == ME }
        for (movement in personal) {
            val lend = movement.to == ME
            val person = if (lend) movement.from else movement.to
            createLoan(person, bill.wallet, bill.title, listOf(Part(bill.title, movement.amount)),
                lend, group = bill.id)
        }
        if (personal.isEmpty()) {
            // Reports see only the organizer's consumption. Wallet balances retain every movement.
            var share = bill.shares().getValue(ME)
            for (p in committed) {
                val tx = p.tx ?: continue
                val expense = if (p.from == ME) minOf(share, p.amount) else 0L
                save("reported", tx, expense.legacy(bill.currency))
                share -= expense
            }
            check(share == 0L)
        }
        save("bill", bill.id, bill.copy(closed = true, paid = committed, settlement = settlement))
    }
}
