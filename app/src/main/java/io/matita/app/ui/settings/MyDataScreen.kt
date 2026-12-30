// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.MyData
import io.matita.app.ui.common.MatitaTopBar

/** «My details»: typed once, offered whenever a form asks for them. Saved as you leave. */
@Composable
fun MyDataScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val values = remember { mutableStateMapOf<MyData.Field, String>().apply { putAll(MyData.load(ctx)) } }
    fun leave() { MyData.save(ctx, values.toMap()); vm.back() }
    BackHandler { leave() }
    Scaffold(topBar = {
        MatitaTopBar(stringResource(R.string.my_data), onBack = { leave() }) {
            if (values.values.any { it.isNotBlank() }) TextButton(onClick = { values.clear(); MyData.save(ctx, emptyMap()) }) { Text(stringResource(R.string.my_data_clear)) }
        }
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).wrapContentWidth().widthIn(max = 720.dp).padding(horizontal = 16.dp)) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text(stringResource(R.string.my_data_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            val fields = MyData.Field.values()
            fields.forEachIndexed { i, f ->
                OutlinedTextField(values[f].orEmpty(), { values[f] = it }, Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 56.dp),
                    label = { Text(stringResource(f.label)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = if (f.keyboard == 0) KeyboardCapitalization.Words else KeyboardCapitalization.None,
                        keyboardType = when (f.keyboard) { 1 -> KeyboardType.Number; 3 -> KeyboardType.Phone; 4 -> KeyboardType.Email; else -> KeyboardType.Text },
                        imeAction = if (i == fields.lastIndex) ImeAction.Done else ImeAction.Next))
            }
            Text(stringResource(R.string.my_data_signature_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp))
        }
    }
}
