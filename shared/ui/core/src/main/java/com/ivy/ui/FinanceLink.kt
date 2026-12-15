package com.ivy.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

val LocalFinanceLink = staticCompositionLocalOf<@Composable (String, String?) -> Unit> {
    { _, _ -> }
}

@Composable
fun FinanceLink(section: String, transaction: String? = null) {
    LocalFinanceLink.current(section, transaction)
}

// Refresh summary screens after background postings without recreating forms or navigation.
val LocalLedgerRevision = staticCompositionLocalOf { 0L }

val LocalOpenPeople = staticCompositionLocalOf<(() -> Unit)?> { null }
