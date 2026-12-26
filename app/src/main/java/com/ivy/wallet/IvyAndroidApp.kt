package com.ivy.wallet

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.ivy.base.legacy.appContext
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber
import timber.log.Timber.DebugTree
import javax.inject.Inject

/**
 * Created by iliyan on 24.02.18.
 */
@HiltAndroidApp
class IvyAndroidApp : Application(), Configuration.Provider {
    internal val paymentReview = androidx.compose.runtime.mutableStateOf<String?>(null)
    @Inject lateinit var nav: com.ivy.navigation.Navigation
    @Inject internal lateinit var ledger: com.ivy.wallet.finance.Ledger
    @Inject internal lateinit var vault: com.ivy.wallet.finance.Vault
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        appContext = this
        vault.start()

        if (BuildConfig.DEBUG) {
            Timber.plant(DebugTree())
        }
    }
}
