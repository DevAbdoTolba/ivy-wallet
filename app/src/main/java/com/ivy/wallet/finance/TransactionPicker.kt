package com.ivy.wallet.finance

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.ivy.base.model.TransactionType
import com.ivy.data.db.entity.TransactionEntity

internal fun Panel.txText(tx: TransactionEntity) = listOfNotNull(
    tx.dateTime?.let { dateText(it.toEpochMilli()) }, tx.title, walletName(tx.accountId.toString()),
    (if (tx.type == TransactionType.INCOME) "+" else "−") + tx.amount
).joinToString(" · ")

@Composable
internal fun Panel.SelectTransaction(options: List<TransactionEntity>, selected: String?, select: (String?) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var count by rememberSaveable { mutableIntStateOf(10) }
    Field(t("Search existing payments", "البحث في المعاملات"), search) { search = it }
    val filtered = options.filter { txText(it).contains(search, ignoreCase = true) }
    filtered.take(count).forEach { tx ->
        val key = tx.id.toString()
        TextButton({ select(if (key == selected) null else key) }) {
            Text((if (key == selected) "✓ " else "") + txText(tx))
        }
    }
    if (filtered.size > count) TextButton({ count += 20 }) { Text(t("More", "المزيد")) }
}
