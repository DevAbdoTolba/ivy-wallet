package com.ivy.wallet.finance

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.Green
import com.ivy.wallet.ui.theme.Red
import com.ivy.wallet.ui.theme.components.IvyCircleButton
import com.ivy.wallet.ui.theme.components.IvyNameTextField
import com.ivy.wallet.ui.theme.components.IvyOutlinedButton
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun rememberItemText(initial: String): MutableState<TextFieldValue> =
    rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
    }

@Composable
private fun ItemField(
    field: TextFieldValue,
    hint: String,
    focus: FocusRequester,
    isPrice: Boolean,
    update: (TextFieldValue) -> Unit,
    advance: () -> Unit
) {
    IvyNameTextField(
        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
        value = field,
        singleLine = true,
        hint = hint,
        focusRequester = focus,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPrice) KeyboardType.Decimal else KeyboardType.Text,
            imeAction = if (isPrice) ImeAction.Done else ImeAction.Next
        ),
        keyboardActions = KeyboardActions(onNext = { advance() }, onDone = { advance() }),
        onValueChanged = update
    )
}

@Composable
internal fun ItemFields(
    panel: Panel,
    currency: String,
    name: TextFieldValue,
    price: TextFieldValue,
    onName: (TextFieldValue) -> Unit,
    onPrice: (TextFieldValue) -> Unit,
    save: () -> Unit
) {
    val title = remember { FocusRequester() }
    val amount = remember { FocusRequester() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1.4f)) {
            ItemField(name, panel.t("Item", "البند"), title, false, onName) { amount.requestFocus() }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            ItemField(price, panel.t("Price", "السعر"), amount, true, onPrice, save)
        }
        Spacer(Modifier.width(6.dp))
        Text(currency, style = UI.typo.c.style())
    }
    LaunchedEffect(Unit) { title.requestFocus() }
}

@Composable
internal fun Panel.Remaining(amount: Long, currency: String) {
    val (label, color) = when {
        amount < 0 -> t("Over · ", "زيادة · ") + amount.show(currency).removePrefix("-") to Red
        amount > 0 -> t("Left · ", "المتبقي · ") + amount.show(currency) to UI.colors.pureInverse
        else -> t("Matched", "متطابق") to Green
    }
    Text(label, style = UI.typo.b2.style(color))
}

@Composable
private fun Panel.ShowTotals(totals: ItemTotals, currency: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            t("Total · ", "الإجمالي · ") + totals.total.show(currency) + " " + currency,
            modifier = Modifier.weight(1f),
            style = UI.typo.b2.style(fontWeight = FontWeight.ExtraBold)
        )
        totals.remaining?.let { Remaining(it, currency) }
    }
}

@Composable
internal fun Panel.ItemEditor(
    currency: String,
    lines: ImmutableList<Line>,
    current: Line?,
    target: Long?,
    cancel: () -> Unit,
    showSavedTotal: Boolean = true,
    save: (Line, () -> Unit) -> Unit
) {
    var adding by rememberSaveable(current?.id) { mutableStateOf(false) }
    val open = adding || current != null
    val focus = LocalFocusManager.current
    fun finish() {
        focus.clearFocus()
        adding = false
        cancel()
    }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        if (!open) {
            if (lines.isNotEmpty() && showSavedTotal) {
                itemTotals(lines, null, 0, 1, target)?.let { ShowTotals(it, currency) }
            }
            IvyOutlinedButton(t("Add item", "إضافة بند"), R.drawable.ic_add) { adding = true }
            return@Column
        }
        key(current?.id) {
            var name by rememberItemText(current?.title.orEmpty())
            var price by rememberItemText(current?.price?.editPrice(currency).orEmpty())
            var quantity by rememberSaveable { mutableIntStateOf(current?.quantity ?: 1) }
            var discount by rememberSaveable { mutableStateOf((current?.price ?: 0L) < 0L) }
            var options by rememberSaveable { mutableStateOf(false) }
            fun unitPrice() = price.text.itemPrice(currency)?.let { if (discount) -it else it }
            val unit = unitPrice()
            val totals = unit?.let { itemTotals(lines, current, it, quantity, target) }
            val valid = !busy && name.text.isNotBlank() && totals != null
            // Read the editor state on click. A remembered callback must never save an earlier keystroke.
            val submit: () -> Unit = submit@{
                val latest = unitPrice() ?: return@submit
                if (busy || name.text.isBlank()) return@submit
                if (itemTotals(lines, current, latest, quantity, target) == null) return@submit
                val line = Line(
                    name.text.trim(),
                    latest,
                    quantity,
                    current?.owners.orEmpty(),
                    false,
                    current?.id ?: id()
                )
                save(line) { finish() }
            }
            if (unit != null && totals != null) {
                if (quantity > 1 || discount) {
                    Caption("$quantity × " + unit.show(currency) + " = " + totals.line.show(currency) + " " + currency)
                }
                ShowTotals(totals, currency)
            } else if (price.text.isNotBlank()) {
                Text(t("Check the price", "راجع السعر"), style = UI.typo.c.style(Red))
            }
            ItemFields(this@ItemEditor, currency, name, price, { name = it }, { price = it }, submit)
            AnimatedVisibility(options) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val less = t("Decrease quantity", "تقليل العدد")
                    val more = t("Increase quantity", "زيادة العدد")
                    TextButton(
                        { quantity-- },
                        modifier = Modifier.semantics { contentDescription = less },
                        enabled = quantity > 1
                    ) { Text("−", style = UI.typo.b1.style()) }
                    AnimatedContent(quantity, label = "Quantity") { Text(it.toString(), style = UI.typo.b1.style()) }
                    TextButton(
                        { quantity++ },
                        modifier = Modifier.semantics { contentDescription = more },
                        enabled = quantity < Int.MAX_VALUE
                    ) { Text("+", style = UI.typo.b1.style()) }
                    TextButton({ discount = !discount }) {
                        Text(
                            t("Discount", "خصم"),
                            style = UI.typo.b2.style(if (discount) Red else UI.colors.pureInverse)
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(::finish) { Text(t("Cancel", "إلغاء"), style = UI.typo.b2.style()) }
                Spacer(Modifier.weight(1f))
                TextButton({ options = !options }) {
                    val qty = if (discount) t("Discount", "خصم") else t("Qty", "العدد")
                    Text("$qty × $quantity", style = UI.typo.b2.style())
                }
                val confirm = t("Save item", "حفظ البند")
                IvyCircleButton(
                    modifier = Modifier.size(44.dp).testTag("save_item").semantics { contentDescription = confirm },
                    backgroundPadding = 10.dp,
                    icon = R.drawable.ic_check,
                    enabled = valid,
                    onClick = submit
                )
            }
        }
    }
}

@Composable
internal fun Panel.ItemRow(line: Line, currency: String, edit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(UI.shapes.r4).background(UI.colors.medium).clickable(onClick = edit)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val prefix = if (line.uncertain) "? " else ""
        Column(Modifier.weight(1f)) {
            Text(prefix + line.title, style = UI.typo.b2.style(fontWeight = FontWeight.ExtraBold))
            if (line.quantity != 1) {
                Text(
                    line.quantity.toString() + " × " + line.price.show(currency),
                    style = UI.typo.c.style()
                )
            }
        }
        Text(line.amount.show(currency) + " " + currency, style = UI.typo.b2.style())
    }
}
