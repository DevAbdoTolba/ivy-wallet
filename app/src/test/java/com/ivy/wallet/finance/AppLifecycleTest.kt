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
}
