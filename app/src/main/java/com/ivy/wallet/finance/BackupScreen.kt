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
import android.content.Intent
import com.ivy.ui.R
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun Panel.BackupSummary() {
    val status by app.vault.status.collectAsState()
    Section(t("Latest verified backup", "آخر نسخة احتياطية تم التحقق منها"))
    if (status.time == 0L) Text(t("No verified copy yet", "لا توجد نسخة مؤكدة حتى الآن"))
    else Text(dateText(status.time) + " · " + if (status.manual) t("Manual", "يدوية") else t("Automatic", "تلقائية"))
    Text(when {
        status.error -> t("Backup failed. Check space and folder access.", "تعذر النسخ. تحقق من المساحة وإذن المجلد.")
        status.current -> t("All saved changes included", "تشمل آخر التغييرات المحفوظة")
        app.vault.enabled -> t("Changes waiting for backup", "تغييرات في انتظار النسخ")
        else -> t("Automatic backup is off", "النسخ التلقائي متوقف")
    })
}

@Composable
internal fun Panel.BackupScreen() {
    val vault = app.vault
    val ctx = LocalContext.current
    var folder by remember { mutableStateOf(vault.prefs.getString("folder", null)?.let(Uri::parse)) }
    var pass by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var copies by remember { mutableStateOf(emptyList<Copy>()) }
    var chosen by remember { mutableStateOf<Copy?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runTask {
            ctx.contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            folder = uri
            chosen = null
        }
    }
    val state by vault.status.collectAsState()
    LaunchedEffect(folder, state.time) {
        copies = emptyList()
        folder?.let { uri -> runCatching { withContext(Dispatchers.IO) { vault.copies(uri) } }
            .onSuccess { copies = it }.onFailure { notify(t("Select the folder again", "اختر المجلد مرة أخرى")) } }
    }
    BackupSummary()
    val configured = vault.enabled && folder?.toString() == vault.prefs.getString("folder", "")
    if (configured) {
        Action(t("Back up now", "نسخ احتياطي الآن"), !busy) {
            runTask(t("Check folder access and free space", "تحقق من الإذن والمساحة")) { vault.backup(true) }
        }
    }
    if (!configured) Caption(t("Choose Documents / Ivy Wallet on this phone. Keep the whole folder, including Pictures. After reinstall, select it again and enter your passphrase.",
        "اختر مجلد Documents / Ivy Wallet على هاتفك. احتفظ بالمجلد كاملاً مع الصور. بعد إعادة التثبيت اختره وأدخل عبارة المرور."))
    OptionRow(R.drawable.ic_vue_files_folder_cloud, t("Backup folder", "مجلد النسخ"),
        folder?.lastPathSegment ?: t("Choose folder", "اختيار مجلد")) {
        picker.launch(folder ?: Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADocuments"))
    }
    val uri = folder ?: return
    var restoring by rememberSaveable { mutableStateOf(false) }
    if (configured && !restoring) {
        TextButton({ restoring = true }) {
            Text(t("Restore a backup", "استعادة نسخة احتياطية") + " · " + copies.size)
        }
        return
    }
    Text(t("An unrecoverable passphrase means unrecoverable data. Save it outside this app.",
        "فقدان عبارة المرور يعني تعذر الاستعادة. احفظها خارج التطبيق."))
    Field(t("Passphrase", "عبارة المرور"), pass, true) { pass = it }
    if (!vault.enabled || uri.toString() != vault.prefs.getString("folder", "")) {
        Field(t("Repeat for new backups", "تأكيد العبارة للنسخ الجديدة"), repeat, true) { repeat = it }
        Action(t("Enable encrypted backups", "تفعيل النسخ المشفرة"), pass.length >= 8 && pass == repeat) {
            runTask(done = { repeat = ""; pass = "" }) { vault.configure(uri, pass) }
        }
    }
    Section(t("Recovery points", "نقاط الاستعادة") + " · " + copies.size)
    copies.forEachIndexed { i, copy ->
        OutlinedButton({ chosen = copy }) {
            Text((if (i == 0) "★ " else "") + dateText(copy.time) +
                if (copy.manual) t(" · Manual", " · يدوية") else t(" · Automatic", " · تلقائية"))
        }
    }
    chosen?.let { copy ->
        AlertDialog(onDismissRequest = { chosen = null },
            title = { Text(t("Replace current wallet data?", "استبدال بيانات المحفظة الحالية؟")) },
            text = { Text(dateText(copy.time) + "\n" + t("Current records and settings will be replaced.", "سيتم استبدال السجلات والإعدادات الحالية.")) },
            dismissButton = { TextButton({ chosen = null }) { Text(t("Cancel", "إلغاء")) } },
            confirmButton = { Button({
                chosen = null
                runTask(t("Restore failed. Check passphrase and file integrity.", "تعذرت الاستعادة. تحقق من العبارة وسلامة الملفات."), done = {
                    ctx.startActivity(Intent.makeRestartActivityTask(android.content.ComponentName(ctx,
                        com.ivy.wallet.RootActivity::class.java)))
                }) { vault.restore(uri, copy, pass) }
            }, enabled = pass.isNotEmpty()) { Text(t("Restore", "استعادة")) } })
    }
}
