package com.ivy.wallet.finance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.ivy.design.l0_system.UI
import com.ivy.design.l0_system.style

internal fun List<Notice>.exampleFor(rule: Rule): Notice? {
    rule.sampleText?.takeUnless(::blocked)?.let { return Notice(rule.sender, it, 0L) }
    val matching = asSequence().filter { it.sender == rule.sender && !it.authorization && !blocked(it.body) }
    return matching.firstOrNull { it.key == rule.example && rule.pattern.ranges(it.body) != null }
        ?: matching.firstOrNull { it.rule == rule.id && rule.pattern.ranges(it.body) != null }
        ?: matching.firstOrNull { it.wallet == rule.wallet && rule.pattern.ranges(it.body) != null }
}

internal fun String.reassign(pattern: String, start: Int, end: Int, role: String): String {
    require(start in 0 until end && end <= length && (role in fields || role == "fixed"))
    val keep = pattern.ranges(this).orEmpty().filter {
        (it.end <= start || it.start >= end) && (role == "other" || it.role != role)
    }
    return template(if (role == "fixed") keep else keep + FieldRange(role, start, end))
}

@Composable
internal fun Panel.TemplateFields(sample: String, pattern: String, update: (String) -> Unit) {
    val ranges = remember(pattern, sample) { pattern.ranges(sample).orEmpty() }
    val roles = listOf(t("Amount", "المبلغ"), label(Kind.FEE), label(Kind.BALANCE),
        t("Reference", "المرجع"), t("Merchant", "التاجر"), t("Date", "تاريخ"), t("Other", "متغير"))
    val labels = fields.zip(roles).toMap()
    val highlight = UI.colors.primary.copy(alpha = .28f)
    val message = buildAnnotatedString {
        append(sample)
        for (range in ranges) addStyle(SpanStyle(background = highlight), range.start, range.end)
    }
    var selection by remember(sample, pattern) { mutableStateOf(TextRange.Zero) }
    Caption(t("Tap a field or select text to change its role.", "اضغط على حقل أو حدد النص لتغيير نوعه."))
    BasicTextField(
        value = TextFieldValue(message, selection),
        onValueChange = { selection = it.selection },
        readOnly = true,
        textStyle = UI.typo.b2.style(),
        modifier = Modifier.fillMaxWidth().background(UI.colors.medium, UI.shapes.r3).padding(16.dp)
    )
    if (ranges.isNotEmpty()) {
        Choices(ranges.mapIndexed { i, range ->
            i.toString() to (labels[range.role] + " · " + sample.substring(range.start, range.end))
        }, ranges.indexOfFirst { it.start == selection.min && it.end == selection.max }.toString()) {
            val slot = ranges[it.toInt()]
            selection = TextRange(slot.start, slot.end)
        }
    }
    if (!selection.collapsed) {
        val text = sample.substring(selection.min, selection.max)
        val start = selection.min + text.takeWhile { it.isWhitespace() }.length
        val end = start + text.trim().length
        if (end > start) {
            Text(text.trim(), style = UI.typo.b1.style())
            Choices(labels.toList() + ("fixed" to t("Fixed text", "نص ثابت")), "") { role ->
                update(sample.reassign(pattern, start, end, role))
            }
        }
    }
    TextButton({ update(suggestedPattern(sample)) }) { Text(t("Detect fields again", "إعادة تحديد الحقول")) }
}
