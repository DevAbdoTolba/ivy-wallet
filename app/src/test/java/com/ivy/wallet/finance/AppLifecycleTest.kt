package com.ivy.wallet.finance

import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import com.ivy.base.legacy.SharedPrefs
import com.ivy.wallet.IvyAndroidApp
import com.ivy.wallet.RootActivity
import com.ivy.wallet.RootViewModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = IvyAndroidApp::class)
class AppLifecycleTest {
    @Test fun firstLaunchAndLockKeepTheSameScreen() {
        val activity = Robolectric.buildActivity(RootActivity::class.java).setup()
        val root = activity.get()
        val vm = ViewModelProvider(root)[RootViewModel::class.java]
        val main = shadowOf(Looper.getMainLooper())
        for (iteration in 1..300) {
            main.idleFor(Duration.ofMillis(32))
            if (root.navigation.currentScreen != null && !vm.isAppLocked()) break
            Thread.sleep(10)
        }
        val screen = requireNotNull(root.navigation.currentScreen)
        assertFalse(vm.isAppLocked())
        root.legacyPrefs.edit().putBoolean(SharedPrefs.APP_LOCK_ENABLED, true).commit()
        // A transient focus change or a pause alone is not a background transition.
        root.onWindowFocusChanged(false)
        activity.pause()
        assertFalse(vm.isAppLocked())
        activity.stop()
        assertTrue(vm.isAppLocked())
        vm.unlockApp()
        activity.restart().resume()
        assertSame(screen, root.navigation.currentScreen)
        activity.pause().stop().destroy()
    }

    @Test fun reminderWorkerNotifiesOnceWithoutTheCodeAndSkipsResolvedPayments() = kotlinx.coroutines.runBlocking {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as IvyAndroidApp
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(android.app.NotificationManager::class.java)
        val sender = "Test Bank"
        val wallet = id()
        val now = System.currentTimeMillis()
        app.ledger.save("link", sender, SenderLink(wallet))
        app.ledger.save("sender", sender, now - 300000L)
        suspend fun runWorker(msg: Notice) {
            val worker = androidx.work.testing.TestListenableWorkerBuilder<PaymentReminderWorker>(app)
                .setInputData(androidx.work.workDataOf(REVIEW_PAYMENT to msg.key)).build()
            assertEquals(androidx.work.ListenableWorker.Result.success(), worker.doWork())
        }
        val raw = Notice(sender, "OTP 112233 for payment of 60 EGP", now - REMINDER_DELAY - 1000)
        app.ledger.receive(raw)
        runWorker(raw)
        val reminder = manager.activeNotifications.single { it.tag == raw.key }.notification
        assertNotNull(reminder.contentIntent)
        assertFalse(reminder.extras.toString().contains("112233"))
        app.dismissReminder(raw.key)
        runWorker(raw)
        val other = raw.copy(at = raw.at - 1)
        app.ledger.receive(other)
        app.ledger.ignore(other)
        runWorker(other)
        assertTrue(manager.activeNotifications.none { it.tag == other.key || it.tag == raw.key })
    }
}
