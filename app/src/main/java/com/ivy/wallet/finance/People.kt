package com.ivy.wallet.finance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp

@Composable
internal fun Panel.AddPerson(onAdd: (String) -> Unit = {}) {
    var name by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(people.isEmpty()) }
    if (!adding) {
        TextButton({ adding = true }) { Text(t("+ Add person", "+ إضافة شخص")) }
    }
    AnimatedVisibility(adding) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(t("Person’s name", "اسم الشخص"), name) { name = it }
            Action(t("Add person", "إضافة شخص"), name.isNotBlank()) {
                val person = Person(name.trim())
                runTask(done = { name = ""; adding = false; onAdd(person.id) }) {
                    ledger.save("person", person.id, person)
                }
            }
        }
    }
}
