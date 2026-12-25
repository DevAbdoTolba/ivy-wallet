package com.ivy.wallet.finance

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, manifest = Config.NONE)
class SmsInboxTest {
    private val sender = "Bank-AlAhly"
    private val alias = "bank-alahly\u200e"
    private var denied = false

    // A provider that returns extra rows even for a filtered query.
    private val provider = object : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
        override fun query(
            uri: Uri,
            columns: Array<out String>?,
            selection: String?,
            args: Array<out String>?,
            sortOrder: String?
        ): MatrixCursor {
            if (denied) throw SecurityException()
            val cursor = MatrixCursor(requireNotNull(columns))
            if (columns.size == 1) {
                listOf(sender, alias, "Unknown").forEach { cursor.addRow(arrayOf(it)) }
            } else {
                cursor.addRow(arrayOf(sender, "Paid 10 EGP", 200L))
                cursor.addRow(arrayOf(alias, "تم خصم ١٢ جنيه", 100L))
                cursor.addRow(arrayOf(sender, "OTP 1234", 150L))
                cursor.addRow(arrayOf("Unknown", "Paid 99 EGP", 120L))
                cursor.addRow(arrayOf(sender, "Paid 1 EGP", 10L))
            }
            return cursor
        }
    }

    @Test fun historicalMessagesKeepOriginalKeysAndExcludeOtherSendersAndCodes() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        provider.attachInfo(app, null)
        ShadowContentResolver.registerProviderInternal("sms", provider)
        val batch = inbox(app, sender, 100L, true)
        assertEquals(listOf(alias, sender), batch.map { it.sender })
        assertEquals(Notice(alias, "تم خصم ١٢ جنيه", 100L).key, batch.first().key)
        assertTrue(batch.all { it.historical })
        assertEquals(batch.map { it.key }, inbox(app, alias, 100L, false).map { it.key })
        denied = true
        assertTrue(runCatching { inbox(app, sender, 0L, true) }.exceptionOrNull() is SecurityException)
    }
}
