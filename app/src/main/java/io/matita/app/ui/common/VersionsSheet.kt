// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.data.Versions
import io.matita.app.ui.nav.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * «Earlier versions»: the document as it was before recent saves. Each can be opened as a copy
 * (nothing changes) or brought back (the current state is kept as a version first).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VersionsSheet(vm: AppViewModel, ref: DocRef, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val versions = remember(ref) { Versions.list(ctx, ref.uri) }
    var restore by remember { mutableStateOf<Versions.Version?>(null) }
    val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.versions), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.versions_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(12.dp))
            if (versions.isEmpty()) Text(stringResource(R.string.versions_none), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp))
            else LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(versions, key = { it.time }) { v ->
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(relativeTime(v.time), style = MaterialTheme.typography.titleSmall)
                                Text(fmt.format(java.util.Date(v.time)) + " · " + humanSize(v.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = {
                                // A separate copy to look at: the document itself is not touched.
                                scope.launch {
                                    val stamp = java.text.SimpleDateFormat("d MMM HH.mm", java.util.Locale.getDefault()).format(java.util.Date(v.time))
                                    val base = ref.name.substringBeforeLast('.'); val ext = ref.name.substringAfterLast('.', "")
                                    val e = withContext(Dispatchers.IO) { vm.library.import("", "$base (" + ctx.getString(R.string.version_of, stamp) + ").$ext", v.file.inputStream()) }
                                    onDismiss(); vm.openDocument(DocRef(e.uri, e.name))
                                }
                            }) { Text(stringResource(R.string.version_open)) }
                            OutlinedButton(onClick = { restore = v }, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.version_restore)) }
                        }
                    }
                }
            }
        }
    }
    restore?.let { v ->
        AlertDialog(onDismissRequest = { restore = null },
            title = { Text(stringResource(R.string.version_restore_q)) },
            text = { Text(stringResource(R.string.version_restore_body, relativeTime(v.time).replaceFirstChar { it.lowercase() })) },
            confirmButton = { Button(onClick = {
                restore = null
                scope.launch {
                    // What is there now becomes a version too: nothing is lost by going back.
                    withContext(Dispatchers.IO) {
                        Versions.keep(ctx, ref.uri, ref.name, force = true) { runCatching { vm.io.open(ref) }.getOrNull() }
                        vm.io.save(ref, keepVersion = false) { out -> v.file.inputStream().use { it.copyTo(out) } }
                    }
                    onDismiss()
                    vm.say(ctx.getString(R.string.version_restored))
                    vm.replace(Screen.Editor(ref, reload = System.currentTimeMillis()))
                }
            }) { Text(stringResource(R.string.version_restore)) } },
            dismissButton = { TextButton(onClick = { restore = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
