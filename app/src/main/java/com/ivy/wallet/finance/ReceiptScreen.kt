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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import com.ivy.ui.R
import java.io.File

@Composable
internal fun Panel.ReceiptScreen(tx: String) {
    val source = txs.find { it.id.toString() == tx }
    val currency = source?.let { code(it.accountId.toString()) } ?: base
    val receipt = rows.of<Receipt>("receipt")[tx] ?: Receipt(currency)
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var scan by rememberSaveable { mutableStateOf(true) }
    var merchant by rememberSaveable(receipt.merchant) { mutableStateOf(receipt.merchant) }
    var day by rememberSaveable(receipt.date) { mutableStateOf(receipt.date) }
    var printed by rememberSaveable(receipt.printedTotal) { mutableStateOf(receipt.printedTotal?.show(currency).orEmpty()) }
    fun store(next: Receipt) = runTask { ledger.save("receipt", tx, next) }
    fun attach(uri: Uri) {
        runTask(t("Could not read the image. Check attached photos and enter missing lines manually.",
            "تعذرت قراءة الصورة. راجع المرفقات وأدخل البنود الناقصة يدوياً.")) {
            withContext(Dispatchers.IO) {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) + 2499) / 2500)
                }
                val bytes = ByteArrayOutputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it))
                    it.toByteArray()
                }
                val hash = bytes.digest()
                require(hash !in receipt.photos)
                app.photo(hash).writeBytes(bytes)
                val next = receipt.copy(photos = receipt.photos + hash)
                ledger.save("receipt", tx, next)
                try {
                    if (scan) {
                        val lines = ReceiptOcr(app).read(bitmap)
                        ledger.save("receipt", tx, next.extract(lines))
                    }
                } finally { bitmap.recycle() }
            }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(::attach) }
    val cameraPath = rememberSaveable { id() + ".jpg" }
    fun cameraUri() = FileProvider.getUriForFile(app, app.packageName + ".files",
        File(app.cacheDir, "finance").apply { mkdirs() }.resolve(cameraPath))
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { if (it) attach(cameraUri()) }
    source?.let { Section(txText(it)) }
    val linked = rows.firstOrNull { it.kind == "used" && it.id == tx }?.read<String>()
    (debts[linked]?.person ?: linked?.takeIf { it in people })?.let { who ->
        Action(title("person") + " · " + person(who)) { go("person/" + who) }
    }
    if (rows.any { it.kind == "adjustment" && it.id == tx }) {
        Action(t("Review balance adjustment", "مراجعة تسوية الرصيد")) { go("sms") }
    }
    bills.values.filter { it.receipt == tx || it.paid.any { p -> p.tx == tx } }.forEach { b ->
        Action(t("Group details · ", "تفاصيل المجموعة · ") + b.title) { go("bill/" + b.id) }
    }
    rows.of<Notice>("sms").values.filter { tx in it.transactions }.forEach { n ->
        TextButton({ go("teach/" + n.key) }) { Text(n.sender + " · " + n.body) }
    }
    Toggle(t("Read receipts offline", "قراءة الفواتير دون إنترنت"), scan) { scan = it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            OptionRow(R.drawable.ic_vue_media_camera, t("Camera", "الكاميرا")) {
                if (!busy) runCatching { camera.launch(cameraUri()) }.onFailure {
                    notify(t("Camera unavailable", "الكاميرا غير متاحة"))
                }
            }
        }
        Box(Modifier.weight(1f)) {
            OptionRow(R.drawable.ic_add_attachment, t("Gallery", "الصور")) {
                if (!busy) gallery.launch("image/*")
            }
        }
    }
    receipt.photos.forEach { hash ->
        var large by rememberSaveable(hash) { mutableStateOf(false) }
        val bitmap by produceState<Bitmap?>(null, hash, large) {
            value = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(app.photo(hash).path, BitmapFactory.Options().apply { inSampleSize = if (large) 1 else 4 })
            }
        }
        bitmap?.let {
            Image(it.asImageBitmap(), t("Attached photo", "الصورة المرفقة"),
                Modifier.fillMaxWidth().heightIn(max = if (large) 900.dp else 220.dp).clickable { large = !large })
        }
        TextButton({ store(receipt.copy(photos = receipt.photos - hash)) }) { Text(t("Remove photo", "إزالة الصورة")) }
    }
    if (receipt.text.isNotBlank()) {
        Text(t("Check handwriting and lines marked ? before using these amounts.", "راجع الكتابة اليدوية والبنود بعلامة ؟ قبل اعتماد المبالغ."))
        var show by rememberSaveable { mutableStateOf(false) }
        TextButton({ show = !show }) { Text(t("Recognized text", "النص المستخرج")) }
        if (show) Text(receipt.text)
    }
    Expand(t("Receipt details", "تفاصيل الفاتورة"), R.drawable.ic_vue_money_receipt_items) {
        Field(t("Merchant", "التاجر"), merchant) { merchant = it }
        Field(t("Receipt date", "تاريخ الفاتورة"), day) { day = it }
        Field(t("Printed total", "الإجمالي المكتوب"), printed) { printed = it }
        OutlinedButton({
            runTask { ledger.save("receipt", tx, receipt.copy(merchant = merchant, date = day,
                printedTotal = printed.takeIf { it.isNotBlank() }?.minor(currency))) }
        }) { Text(t("Save receipt details", "حفظ تفاصيل الفاتورة")) }
    }
    receipt.lines.forEach { line ->
        Row {
            TextButton({ editing = line.id }, Modifier.weight(1f)) {
                Text((if (line.uncertain) "? " else "") + line.title + " × " + line.quantity + " · " + line.amount.show(currency))
            }
            TextButton({ store(receipt.copy(lines = receipt.lines - line)) }) { Text("×") }
        }
    }
    ItemEditor(currency, receipt.lines.find { it.id == editing }) { line ->
        store(receipt.copy(lines = if (editing == null) receipt.lines + line else receipt.lines.map { if (it.id == editing) line else it }))
        editing = null
    }
    val total = receipt.lines.sumOf { it.amount }
    Section(t("Items total · ", "إجمالي البنود · ") + total.show(currency) + " " + currency)
    if (receipt.printedTotal != null && receipt.printedTotal != total)
        Text(t("Difference ", "الفرق ") + (receipt.printedTotal - total).show(currency), color = MaterialTheme.colorScheme.error)
    if (linked == null) {
        if (source == null) Text(t("Save the transaction before starting a group to avoid a second wallet payment.",
            "احفظ المعاملة أولاً قبل بدء المجموعة لتجنب تكرار الدفع."))
        else Action(t("Split this bill", "تقسيم الفاتورة")) { go("groups/" + tx) }
    }
}
