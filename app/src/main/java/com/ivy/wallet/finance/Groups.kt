package com.ivy.wallet.finance

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.ivy.base.model.TransactionType
import com.ivy.data.db.entity.TransactionEntity
import com.ivy.design.l0_system.UI
import com.ivy.domain.legacy.ui.theme.components.ListItem
import com.ivy.ui.R
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun Panel.GroupsScreen(tx: String) {
    val receipt = rows.of<Receipt>("receipt")[tx]
    val source = txs.find { it.id.toString() == tx }
    var wallet by rememberSaveable { mutableStateOf((source?.accountId ?: accounts.firstOrNull()?.id)?.toString().orEmpty()) }
    var label by rememberSaveable { mutableStateOf(receipt?.merchant?.ifBlank { null } ?: source?.title.orEmpty()) }
    var creating by rememberSaveable { mutableStateOf(bills.isEmpty() || tx.isNotEmpty()) }
    if (!creating) Action(t("New bill", "فاتورة جديدة")) { creating = true }
    AnimatedVisibility(creating) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(t("Bill name", "اسم الفاتورة"), label) { label = it }
            Wallet(wallet) { wallet = it }
            Action(t("Start group", "بدء مجموعة"), label.isNotBlank() && wallet.isNotEmpty()) {
                val currency = code(wallet)
                val initial = Bill(label, wallet, currency, receipt = tx.ifEmpty { null },
                    items = receipt?.lines.orEmpty().ifEmpty {
                        if (source != null) listOf(Line(label, source.amount.units(currency))) else emptyList()
                    },
                    paid = if (source != null && source.type == TransactionType.EXPENSE)
                        listOf(Movement(ME, SHOP, source.amount.units(currency), tx, wallet = source.accountId.toString()))
                    else emptyList())
                runTask(done = { creating = false; label = ""; go("bill/" + initial.id) }) {
                    require(receipt == null || receipt.currency == currency)
                    require(source == null || code(source.accountId.toString()) == currency)
                    ledger.update(initial)
                }
            }
        }
    }
    if (bills.isNotEmpty()) Section(t("Recent bills", "الفواتير الأخيرة"))
    bills.values.sortedByDescending { it.updated }.forEach { b ->
        OptionRow(R.drawable.ic_vue_money_receipt_items, b.title,
            (if (b.closed) t("Closed", "مغلقة") else t("Open", "مفتوحة")) + " · " + walletName(b.wallet),
            b.total.show(b.currency) + " " + b.currency) { go("bill/" + b.id) }
    }
}

internal fun Panel.statement(b: Bill): String = buildString {
    fun money(n: Long) = n.show(b.currency) + " " + b.currency
    appendLine(b.title)
    appendLine(t("Bill total ", "الإجمالي ") + money(b.total))
    val net = b.net()
    b.shares().forEach { (id, share) ->
        appendLine()
        appendLine(person(id) + " · " + t("Share ", "حصته ") + money(share))
        appendLine(t("Paid ", "دفع ") + money(b.paid.filter { it.from == id }.sumOf { it.amount }) +
            t(" · Received ", " · استلم ") + money(b.paid.filter { it.to == id }.sumOf { it.amount }))
        val left = net.getValue(id)
        if (left != 0L) appendLine((if (left > 0) t("Change due ", "له ") else t("Still owes ", "عليه ")) + money(kotlin.math.abs(left)))
    }
    appendLine()
    appendLine(t("Settlement", "التسوية"))
    if (b.settlement.isEmpty()) appendLine(t("All settled", "تمت التسوية بالكامل"))
    b.settlement.forEach {
        appendLine(person(it.from) + t(" pays ", " يدفع إلى ") + person(it.to) + " · " + money(it.amount))
    }
}

internal fun Panel.share(b: Bill) {
    val text = statement(b)
    val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 36f; color = Color.rgb(16, 63, 58) }
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 960)
        .setLineSpacing(10f, 1f).build()
    val bitmap = Bitmap.createBitmap(1080, layout.height + 176, Bitmap.Config.ARGB_8888)
    Canvas(bitmap).apply {
        drawColor(Color.rgb(238, 248, 243))
        drawText("IVY WALLET", 60f, 78f, paint)
        translate(60f, 116f)
        layout.draw(this)
    }
    val file = File(app.cacheDir, "finance").apply { mkdirs() }.resolve(b.id + ".png")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
    val uri = FileProvider.getUriForFile(app, app.packageName + ".files", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    app.startActivity(Intent.createChooser(intent, b.title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
internal fun Panel.ItemEditor(currency: String, current: Line?, save: (Line) -> Unit) {
    var name by rememberSaveable(current?.id) { mutableStateOf(current?.title.orEmpty()) }
    var price by rememberSaveable(current?.id) { mutableStateOf(current?.price?.show(currency).orEmpty()) }
    var qty by rememberSaveable(current?.id) { mutableStateOf(current?.quantity?.toString() ?: "1") }
    var adding by rememberSaveable(current?.id) { mutableStateOf(current != null) }
    if (!adding) TextButton({ adding = true }) { Text(t("+ Add item", "+ إضافة بند")) }
    AnimatedVisibility(adding) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(t("Item, tax, service or discount", "بند أو ضريبة أو خدمة أو خصم"), name) { name = it }
            Field(t("Unit price · negative for discount", "سعر الوحدة · سالب للخصم"), price) { price = it }
            Field(t("Quantity", "الكمية"), qty) { qty = it }
            val amount = runCatching { price.minor(currency) }.getOrNull()
            val count = qty.normalized().toIntOrNull() ?: 0
            Action(
                if (current == null) t("Add line", "إضافة بند") else t("Update line", "حفظ البند"),
                enabled = name.isNotBlank() && count > 0 && amount != null &&
                    runCatching { Math.multiplyExact(amount, count.toLong()) }.isSuccess
            ) {
                save(Line(name, requireNotNull(amount), count, current?.owners.orEmpty(), false, current?.id ?: id()))
                name = ""; price = ""; qty = "1"; adding = false
            }
        }
    }
}

@Composable
internal fun Panel.BillScreen(key: String) {
    val b = bills[key] ?: return
    val currency = b.currency
    val peopleOptions = b.people.map { it to person(it) }
    var edit by rememberSaveable { mutableStateOf<String?>(null) }
    var closing by rememberSaveable { mutableStateOf(false) }
    fun update(next: Bill) = runTask { ledger.update(next) }
    Section(b.title + " · " + b.total.show(currency) + " " + currency)
    if (b.closed) {
        Text(statement(b))
        Action(t("Share settlement image", "مشاركة صورة التسوية")) { runTask { share(b) } }
        Section(t("Bill details", "تفاصيل الفاتورة"))
        b.items.forEach { line ->
            Text(line.title + " × " + line.quantity + " · " + line.amount.show(currency) +
                " · " + line.owners.ifEmpty { b.people }.joinToString { person(it) })
        }
        b.paid.forEach { Text(person(it.from) + t(" paid ", " دفع إلى ") + person(it.to) + " · " + it.amount.show(currency)) }
        return
    }
    val prompts = rows.of<String>("prompt").filterValues { it == b.id }
    var linked by rememberSaveable { mutableStateOf<String?>(null) }
    var from by rememberSaveable { mutableStateOf(ME) }
    var to by rememberSaveable { mutableStateOf(SHOP) }
    var amount by rememberSaveable { mutableStateOf("") }
    var wallet by rememberSaveable { mutableStateOf(b.wallet) }
    var manual by rememberSaveable { mutableStateOf(false) }
    fun attach(tx: TransactionEntity) {
        linked = tx.id.toString()
        wallet = tx.accountId.toString()
        amount = tx.amount.units(code(wallet)).show(currency)
        from = if (tx.type == TransactionType.INCOME) b.people.getOrNull(1).orEmpty() else ME
        to = if (tx.type == TransactionType.INCOME) ME else SHOP
    }
    val incoming = txs.firstOrNull { it.id.toString() in prompts && it.id.toString() != linked }
    val unknown = rows.of<Notice>("sms").values.firstOrNull { it.group == b.id && it.status == "review" }
    if (unknown != null && incoming == null && linked == null) {
        AlertDialog(onDismissRequest = {},
            title = { Text(t("Review this SMS for the group?", "مراجعة هذه الرسالة للمجموعة؟")) },
            text = { Text(unknown.sender + "\n" + unknown.body) },
            confirmButton = { Button({ go("teach/" + unknown.key) }) { Text(t("Review", "مراجعة")) } },
            dismissButton = { TextButton({ runTask {
                ledger.save("sms", unknown.key, unknown.copy(group = null))
            } }) { Text(t("Independent", "مستقلة")) } })
    }
    if (incoming != null && linked == null) {
        AlertDialog(onDismissRequest = {}, title = { Text(t("Part of this group?", "هل هذه العملية تخص المجموعة؟")) },
            text = { Text(txText(incoming)) },
            confirmButton = { Button({ attach(incoming) }, enabled = incoming.type != TransactionType.TRANSFER &&
                code(incoming.accountId.toString()) == currency) { Text(t("Connect", "ربط")) } },
            dismissButton = { TextButton({ runTask { ledger.rows.remove("prompt", incoming.id.toString()) } }) {
                Text(t("Independent", "مستقلة"))
            } })
    }
    Section(t("Participants", "المشاركون"))
    Text(b.people.joinToString(" · ") { person(it) })
    Choices(people.values.filter { it.id !in b.people }.map { it.id to ("+ " + it.name) }, "") {
        update(b.copy(people = b.people + it))
    }
    AddPerson { update(b.copy(people = b.people + it)) }
    Section(t("Choose who shares each item", "حدد المشاركين في كل بند"))
    Caption(t("No selection splits a line equally among everyone.", "بدون تحديد يتم تقسيم البند بالتساوي على الجميع."))
    b.items.forEach { line ->
        Text(line.title + " × " + line.quantity + " · " + line.amount.show(currency))
        Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
            b.people.forEach { who ->
                ListItem(
                    icon = null,
                    defaultIcon = R.drawable.ic_vue_people_person,
                    text = person(who),
                    selectedColor = if (who in line.owners) UI.colors.primary else null
                ) {
                    val owners = if (who in line.owners) line.owners - who else line.owners + who
                    update(b.copy(items = b.items.map { if (it == line) line.copy(owners = owners) else it }))
                }
            }
            TextButton({ edit = line.id }) { Text(t("Edit", "تعديل")) }
            TextButton({ update(b.copy(items = b.items - line)) }) { Text("×") }
        }
    }
    ItemEditor(currency, b.items.find { it.id == edit }) { line ->
        update(b.copy(items = if (edit == null) b.items + line else b.items.map { if (it.id == edit) line else it }))
        edit = null
    }
    Section(t("Payments and change", "المدفوعات والباقي"))
    b.paid.forEach { p ->
        TextButton({ update(b.copy(paid = b.paid - p)) }) {
            Text("× " + person(p.from) + " → " + person(p.to) + " · " + p.amount.show(currency))
        }
    }
    var paying by rememberSaveable { mutableStateOf(false) }
    if (linked == null && !paying) TextButton({ paying = true }) { Text(t("+ Add payment", "+ إضافة دفعة")) }
    AnimatedVisibility(paying || linked != null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Caption(t("From", "من"))
            Choices(peopleOptions, from) { from = it }
            Caption(t("To", "إلى"))
            Choices(peopleOptions + (SHOP to person(SHOP)), to) { to = it }
            if (from == ME || to == ME) Wallet(wallet) { wallet = it; linked = null }
            Field(t("Amount", "المبلغ"), amount) { amount = it }
            TextButton({ manual = !manual }) { Text(t("Link an existing transaction", "ربط معاملة موجودة")) }
            if (manual) SelectTransaction(txs.filter { tx -> code(tx.accountId.toString()) == currency &&
                tx.type != TransactionType.TRANSFER && b.paid.none { it.tx == tx.id.toString() } }, linked) { tx ->
                if (tx != null) attach(txs.first { it.id.toString() == tx }) else linked = null
            }
            if (linked != null) TextButton({ linked = null }) { Text(t("Unlink payment", "إلغاء ربط الدفعة")) }
            val value = runCatching { amount.minor(currency) }.getOrNull() ?: 0L
            Action(t("Record payment", "تسجيل الدفعة"), value > 0 && from != to && from in b.people &&
                (to == SHOP || to in b.people) && code(wallet) == currency) {
                val tx = linked
                val movement = Movement(from, to, value, tx, wallet = wallet)
                runTask(done = { linked = null; manual = false; amount = ""; paying = false }) {
                    db.withTransaction {
                        if (tx != null) {
                            require(from == ME || to == ME)
                            ledger.match(tx, wallet, if (from == ME) -value else value)
                            ledger.rows.remove("prompt", tx)
                        }
                        ledger.update(b.copy(paid = b.paid + movement))
                    }
                }
            }
        }
    }
    val due = b.total - b.paid.filter { it.to == SHOP }.sumOf { it.amount }
    Text(t("Merchant remaining ", "المتبقي للمتجر ") + due.show(currency))
    val plan = runCatching { b.settle() }.getOrNull()
    if (plan != null) Text(statement(b.copy(settlement = plan)))
    else b.shares().forEach { (who, share) -> Text(person(who) + " · " + share.show(currency)) }
    Action(t("Close group", "إغلاق المجموعة"), plan != null && prompts.isEmpty() && b.people.size > 1) { closing = true }
    if (closing) AlertDialog(onDismissRequest = { closing = false },
        title = { Text(t("Confirm settlement", "تأكيد التسوية")) },
        text = { Text(t("Only unpaid balances involving you become loans. Closing records all unlinked wallet payments.",
            "ستتحول الديون المتبقية الخاصة بك فقط إلى قروض. عند الإغلاق يتم تسجيل مدفوعات محفظتك غير المرتبطة.")) },
        confirmButton = { Button({ closing = false; runTask { ledger.close(b) } }) { Text(t("Close", "إغلاق")) } },
        dismissButton = { TextButton({ closing = false }) { Text(t("Cancel", "إلغاء")) } })
}
