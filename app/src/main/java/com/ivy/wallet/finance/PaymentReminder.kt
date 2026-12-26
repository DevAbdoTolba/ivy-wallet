package com.ivy.wallet.finance

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ivy.ui.R
import com.ivy.wallet.IvyAndroidApp
import com.ivy.wallet.RootActivity
import java.util.concurrent.TimeUnit

internal const val REVIEW_PAYMENT = "ivy.review.payment"
internal const val PAYMENT_WINDOW = 10 * 60_000L
internal const val REMINDER_DELAY = 3 * 60_000L
private const val CHANNEL = "ivy-pending-payments"
private const val NOTIFICATION = 1007

internal fun Notice.authorizationAmount(currency: String): Long? =
    if (authorization && body.endsWith(" $currency")) {
        body.substringAfterLast(" · ").substringBefore(" ").itemPrice(currency)
    } else null

internal fun Notice.reminderDelay(now: Long): Long? {
    if (!authorization || historical || status != "review" || now - at > PAYMENT_WINDOW) return null
    return (at + REMINDER_DELAY - now).coerceIn(0L, REMINDER_DELAY)
}

internal fun scheduleReminder(context: Context, sms: Notice) {
    val delay = sms.reminderDelay(System.currentTimeMillis()) ?: return
    val work = OneTimeWorkRequestBuilder<PaymentReminderWorker>()
        .setInitialDelay(delay, TimeUnit.MILLISECONDS)
        .setInputData(workDataOf(REVIEW_PAYMENT to sms.key)).build()
    WorkManager.getInstance(context).enqueueUniqueWork("payment/" + sms.key, ExistingWorkPolicy.KEEP, work)
}

internal fun Context.dismissReminder(key: String) {
    getSystemService(NotificationManager::class.java).cancel(key, NOTIFICATION)
}

internal suspend fun Ledger.needsReminder(key: String, now: Long): Boolean {
    val msg = load<Notice>("sms", key) ?: return false
    return msg.reminderDelay(now) == 0L && msg.wallet != null &&
        rows.get("sender", msg.sender) != null && load<SenderLink>("link", msg.sender)?.wallet == msg.wallet &&
        rows.get("reminded", key) == null
}

class PaymentReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val key = inputData.getString(REVIEW_PAYMENT) ?: return Result.failure()
        val app = applicationContext as IvyAndroidApp
        val manager = app.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return Result.success()
        if (!manager.areNotificationsEnabled()) return Result.success()
        val ar = app.resources.configuration.locales[0].language == "ar"
        manager.createNotificationChannel(NotificationChannel(
            CHANNEL, if (ar) "تأكيد المدفوعات" else "Payment confirmations", NotificationManager.IMPORTANCE_DEFAULT
        ))
        val intent = Intent(app, RootActivity::class.java).apply {
            action = "$REVIEW_PAYMENT.$key"
            putExtra(REVIEW_PAYMENT, key)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val open = PendingIntent.getActivity(app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val alert = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (ar) "هل تمت عملية الدفع؟" else "Did the payment go through?")
            .setContentText(if (ar) "افتح آيفي للتأكيد أو التجاهل." else "Open Ivy to confirm or dismiss.")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true).setContentIntent(open).build()
        if (app.ledger.needsReminder(key, System.currentTimeMillis())) {
            manager.notify(key, NOTIFICATION, alert)
            app.ledger.save("reminded", key, true)
            if (app.ledger.load<Notice>("sms", key)?.status != "review") app.dismissReminder(key)
        }
        return Result.success()
    }
}
