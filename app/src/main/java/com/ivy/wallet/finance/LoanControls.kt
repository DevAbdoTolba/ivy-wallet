package com.ivy.wallet.finance

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.GradientIvy
import com.ivy.wallet.ui.theme.White
import com.ivy.wallet.ui.theme.components.CircleButtonFilledGradient
import com.ivy.wallet.ui.theme.components.CloseButton
import com.ivy.wallet.ui.theme.components.IvyNameTextField
import com.ivy.wallet.ui.theme.components.IvyOutlinedButton
import com.ivy.wallet.ui.theme.modal.edit.AmountCurrency
import com.ivy.wallet.ui.theme.modal.edit.AmountKeyboard

@Composable
internal fun BorrowerName(value: TextFieldValue, hint: String, focus: Boolean, change: (TextFieldValue) -> Unit) {
    val requester = remember { FocusRequester() }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CircleButtonFilledGradient(
            modifier = Modifier.size(48.dp),
            icon = R.drawable.ic_vue_people_person,
            tint = White,
            backgroundGradient = GradientIvy,
            contentDescription = hint
        ) { requester.requestFocus() }
        Column(Modifier.weight(1f)) {
            IvyNameTextField(
                value = value,
                hint = hint,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .clickable { requester.requestFocus() }.padding(horizontal = 8.dp),
                focusRequester = requester,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                onValueChanged = change
            )
        }
        if (value.text.isNotEmpty()) {
            CloseButton {
                change(TextFieldValue())
                requester.requestFocus()
            }
        }
    }
    LaunchedEffect(Unit) {
        if (focus) requester.requestFocus()
    }
}

@Composable
internal fun Panel.LoanDirections(start: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (lend in listOf(true, false)) {
            IvyOutlinedButton(
                text = direction(lend),
                iconStart = null,
                modifier = Modifier.weight(1f),
                minHeight = 56.dp,
                horizontalPadding = 8.dp,
                onClick = { start(lend) }
            )
        }
    }
}

internal fun Panel.direction(lend: Boolean) =
    if (lend) t("I lent", "أقرضت") else t("I borrowed", "اقترضت")

internal fun Panel.paymentLabel(collect: Boolean) =
    if (collect) t("Collect", "تحصيل") else t("Repay", "سداد")

@Composable
internal fun LoanAmount(amount: String, currency: String) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).animateContentSize()) {
            AmountCurrency(amount = amount, currency = currency)
        }
    }
}

@Composable
internal fun Panel.LoanEntry(
    wallet: String,
    amount: String,
    onWallet: (String) -> Unit,
    onAmount: (String) -> Unit,
    locked: Boolean = false,
    fixedCurrency: String? = null,
    initiallyOpen: Boolean = false,
    summary: @Composable () -> Unit = {},
    options: @Composable () -> Unit
) {
    val currency = fixedCurrency ?: code(wallet)
    // Keep taps in the same frame in order, even before Compose updates the amount display.
    var input by remember(amount) { mutableStateOf(amount) }
    var replaceFirst by rememberSaveable { mutableStateOf(amount.isNotEmpty()) }
    fun update(next: String) {
        replaceFirst = false
        input = next
        onAmount(next)
    }
    var details by rememberSaveable { mutableStateOf(initiallyOpen) }
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Wallet(wallet, fixedCurrency, onWallet)
        }
        TextButton(onClick = {
            focus.clearFocus()
            details = !details
        }) { Text(if (details) t("Done", "تم") else t("Options", "خيارات")) }
    }
    LoanAmount(amount, currency)
    summary()
    AnimatedContent(
        targetState = details,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "Loan options"
    ) { open ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (open) {
                options()
            } else if (!locked) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    AmountKeyboard(
                        forCalculator = false,
                        onNumberPressed = { digit ->
                            val next = if (replaceFirst || input == "0") digit else input + digit
                            if (next.length <= 15 && next.substringAfter('.', "").length <= scale(currency)) {
                                update(next)
                            }
                        },
                        onDecimalPoint = {
                            val current = if (replaceFirst) "" else input
                            if ('.' !in current && scale(currency) > 0) update(current.ifEmpty { "0" } + ".")
                        },
                        onBackspace = { update(input.dropLast(1)) }
                    )
                }
            }
        }
    }
}
