package com.ivy.wallet.finance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style
import com.ivy.domain.legacy.ui.theme.components.ListItem
import com.ivy.ui.R
import com.ivy.wallet.ui.theme.components.AddPrimaryAttributeButton
import com.ivy.wallet.ui.theme.components.ItemIconSDefaultIcon
import com.ivy.wallet.ui.theme.components.IvyBasicTextField
import com.ivy.wallet.ui.theme.components.IvyButton
import com.ivy.wallet.ui.theme.components.IvyIcon
import com.ivy.wallet.ui.theme.components.IvyOutlinedButton
import com.ivy.wallet.ui.theme.components.IvyOutlinedTextField

@Composable
internal fun Field(
    label: String,
    value: String,
    secret: Boolean = false,
    multiline: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    change: (String) -> Unit
) {
    // The parent owns the text. Keep selection and IME composition locally, including Arabic input.
    var editing by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val current = if (value == editing.text) editing else TextFieldValue(value, TextRange(value.length))
    val update: (TextFieldValue) -> Unit = {
        editing = it
        if (it.text != value) change(it.text)
    }
    Column(Modifier.fillMaxWidth()) {
        if (value.isNotEmpty() && !multiline) Caption(label)
        if (multiline) {
            MessageField(current, label, update)
        } else {
            IvyOutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = current,
                hint = label,
                keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboardType),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                onValueChanged = update
            )
        }
    }
}

@Composable
internal fun MessageField(value: TextFieldValue, hint: String?, change: (TextFieldValue) -> Unit) {
    IvyBasicTextField(
        modifier = Modifier.fillMaxWidth().background(UI.colors.medium, UI.shapes.r4).padding(16.dp),
        inputModifier = Modifier.fillMaxWidth(),
        value = value,
        hint = hint,
        keyboardOptions = KeyboardOptions.Default,
        onValueChanged = change
    )
}

@Composable
internal fun Action(label: String, enabled: Boolean = true, click: () -> Unit) {
    IvyButton(text = label, modifier = Modifier.fillMaxWidth(), wrapContentMode = false,
        enabled = enabled, hasGlow = false, padding = 15.dp, onClick = click)
}

@Composable
internal fun Section(label: String) {
    Text(label, style = UI.typo.b1.style(fontWeight = FontWeight.ExtraBold, color = UI.colors.pureInverse),
        modifier = Modifier.padding(start = 6.dp, top = 12.dp, end = 6.dp))
}

@Composable
internal fun Caption(label: String) {
    Text(label, style = UI.typo.c.style(color = UI.colors.pureInverse.copy(alpha = .72f),
        fontWeight = FontWeight.Medium), modifier = Modifier.padding(horizontal = 6.dp))
}

@Composable
internal fun OptionRow(
    icon: Int,
    label: String,
    detail: String = "",
    badge: String = "",
    click: () -> Unit
) {
    AddPrimaryAttributeButton(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        icon = icon,
        onClick = click
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = UI.typo.b2.style(fontWeight = FontWeight.ExtraBold),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = UI.typo.c.style(color = UI.colors.pureInverse.copy(alpha = .75f)))
        }
        if (badge.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(badge, modifier = Modifier.background(UI.colors.pureInverse, UI.shapes.rFull)
                .padding(horizontal = 12.dp, vertical = 6.dp),
                style = UI.typo.c.style(color = UI.colors.pure, fontWeight = FontWeight.Bold))
        }
        Spacer(Modifier.width(16.dp))
    }
}

@Composable
internal fun Choices(options: List<Pair<String, String>>, selected: String, change: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (key, label) ->
            val active = key == selected
            val fill by animateColorAsState(if (active) UI.colors.pureInverse else UI.colors.medium, label = "choice")
            val ink by animateColorAsState(if (active) UI.colors.pure else UI.colors.pureInverse, label = "label")
            IvyOutlinedButton(
                modifier = Modifier.background(fill, UI.shapes.rFull).semantics {
                    this.selected = active
                    role = Role.RadioButton
                },
                text = label,
                iconStart = null,
                borderColor = fill,
                textColor = ink,
                minHeight = 44.dp,
                padding = 8.dp,
                horizontalPadding = 10.dp,
                onClick = { change(key) }
            )
        }
    }
}

@Composable
internal fun Panel.Wallet(selected: String, currency: String? = null, change: (String) -> Unit) {
    var show by rememberSaveable { mutableStateOf(false) }
    val account = accounts.find { it.id.toString() == selected }
    Row(Modifier.fillMaxWidth().clip(UI.shapes.r4).border(2.dp, UI.colors.medium, UI.shapes.r4)
        .clickable { show = !show }.padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ItemIconSDefaultIcon(
            iconName = account?.icon,
            defaultIcon = R.drawable.ic_custom_account_s,
            tint = account?.let { Color(it.color) }?.takeIf { it.alpha > 0f } ?: UI.colors.pureInverse
        )
        Spacer(Modifier.width(12.dp))
        Text(account?.name ?: t("Choose wallet", "اختر المحفظة"), Modifier.weight(1f),
            style = UI.typo.b1.style(fontWeight = FontWeight.ExtraBold))
        if (account != null) Caption(code(selected))
        IvyIcon(Modifier.size(20.dp), icon = R.drawable.ic_expandarrow)
    }
    AnimatedVisibility(show) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            accounts.filter { currency == null || (it.currency ?: base) == currency }.forEach { item ->
                ListItem(
                    icon = item.icon,
                    defaultIcon = R.drawable.ic_custom_account_s,
                    text = item.name + " · " + (item.currency ?: base),
                    selectedColor = if (item == account) Color(item.color) else null
                ) {
                    change(item.id.toString())
                    show = false
                }
            }
        }
    }
}

@Composable
internal fun Expand(label: String, icon: Int, expanded: Boolean = false, content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(expanded) }
    OptionRow(icon, label, badge = if (open) "−" else "+") { open = !open }
    AnimatedVisibility(open) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}
