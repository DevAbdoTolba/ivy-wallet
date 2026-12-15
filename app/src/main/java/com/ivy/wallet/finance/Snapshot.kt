package com.ivy.wallet.finance

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.room.withTransaction
import com.ivy.data.backup.IvyWalletCompleteData
import com.ivy.data.datastore.dataStore
import com.ivy.data.db.FinanceRow
import com.ivy.data.db.IvyRoomDatabase
import com.ivy.data.db.entity.ExchangeRateEntity
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable
internal data class Setting(val name: String, val type: String, val values: List<String>)

private fun setting(key: String, value: Any?): Setting {
    val type = when (value) {
        is Int -> "i"
        is Long -> "l"
        is Boolean -> "b"
        is Float -> "f"
        is Double -> "d"
        is Set<*> -> "set"
        is String -> "s"
        else -> error("Unsupported setting")
    }
    return Setting(key, type, if (value is Set<*>) value.map { it.toString() } else listOf(value.toString()))
}

@Serializable
internal data class Snapshot(
    val format: Int, val time: Long, val manual: Boolean, val data: IvyWalletCompleteData,
    val rows: List<FinanceRow>, val rates: List<ExchangeRateEntity>,
    val prefs: List<Setting>, val store: List<Setting>
) {
    fun photos() = rows.of<Receipt>("receipt").values.flatMap { it.photos }.toSet()
}

internal val Context.legacyPrefs get() = getSharedPreferences("ivy_wallet_prefs", 0)
internal suspend fun IvyRoomDatabase.snapshot(context: Context, manual: Boolean): Snapshot {
    val prefs = context.legacyPrefs.all.map { setting(it.key, it.value) }
    val settings = context.dataStore.data.first().asMap().map { setting(it.key.name, it.value) }
    return withTransaction {
        Snapshot(1, System.currentTimeMillis(), manual, IvyWalletCompleteData(
            accounts = accountDao.findAll(), budgets = budgetDao.findAll(),
            categories = categoryDao.findAll(), loanRecords = loanRecordDao.findAll(),
            loans = loanDao.findAll(), plannedPaymentRules = plannedPaymentRuleDao.findAll(),
            settings = settingsDao.findAll(), transactions = transactionDao.findAll(),
            tags = tagDao.findAll(), tagAssociations = tagAssociationDao.findAll()
        ), finance.all(), exchangeRatesDao.findAllManuallyOverridden(), prefs, settings)
    }
}

internal suspend fun IvyRoomDatabase.replace(snapshot: Snapshot) = withTransaction {
    val data = snapshot.data
    require(snapshot.format == 1 && data.settings.isNotEmpty())
    finance.clear()
    writeTagAssociationDao.deleteAll()
    writeTagDao.deleteAll()
    writeTransactionDao.deleteAll()
    writeLoanRecordDao.deleteAll()
    writeLoanDao.deleteAll()
    writeBudgetDao.deleteAll()
    writePlannedPaymentRuleDao.deleteAll()
    writeAccountDao.deleteAll()
    writeCategoryDao.deleteAll()
    writeSettingsDao.deleteAll()
    writeExchangeRatesDao.deleteAll()
    writeSettingsDao.saveMany(data.settings)
    writeAccountDao.saveMany(data.accounts)
    writeCategoryDao.saveMany(data.categories)
    writeBudgetDao.saveMany(data.budgets)
    writePlannedPaymentRuleDao.saveMany(data.plannedPaymentRules)
    writeLoanDao.saveMany(data.loans)
    writeLoanRecordDao.saveMany(data.loanRecords)
    writeTransactionDao.saveMany(data.transactions)
    writeTagDao.save(data.tags)
    writeTagAssociationDao.save(data.tagAssociations)
    writeExchangeRatesDao.saveMany(snapshot.rates)
    finance.restore(snapshot.rows)
}

internal suspend fun Context.restorePrefs(snapshot: Snapshot) {
    dataStore.edit { prefs ->
        prefs.clear()
        snapshot.store.forEach {
            val key = it.name
            val v = it.values.firstOrNull().orEmpty()
            when (it.type) {
                "i" -> prefs[intPreferencesKey(key)] = v.toInt()
                "l" -> prefs[longPreferencesKey(key)] = v.toLong()
                "b" -> prefs[booleanPreferencesKey(key)] = v.toBooleanStrict()
                "f" -> prefs[floatPreferencesKey(key)] = v.toFloat()
                "d" -> prefs[doublePreferencesKey(key)] = v.toDouble()
                "set" -> prefs[stringSetPreferencesKey(key)] = it.values.toSet()
                "s" -> prefs[stringPreferencesKey(key)] = v
            }
        }
    }
    val editor = legacyPrefs.edit().clear()
    snapshot.prefs.forEach {
        val v = it.values.firstOrNull().orEmpty()
        when (it.type) {
            "i" -> editor.putInt(it.name, v.toInt())
            "l" -> editor.putLong(it.name, v.toLong())
            "b" -> editor.putBoolean(it.name, v.toBooleanStrict())
            "f" -> editor.putFloat(it.name, v.toFloat())
            "set" -> editor.putStringSet(it.name, it.values.toSet())
            "s" -> editor.putString(it.name, v)
        }
    }
    check(editor.commit())
}
