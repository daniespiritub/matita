// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.text

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.matita.app.R

/**
 * The document's headings, as Word's navigation pane: tap one to go there. From here a table of
 * contents can be added where the cursor is (Word fills in its page numbers).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutlineSheet(entries: List<TextEditorController.OutlineEntry>, current: Pair<Int, Int>?, onGo: (TextEditorController.OutlineEntry) -> Unit,
                 onInsertToc: (() -> Unit)?, onDismiss: () -> Unit) {
    // The heading the cursor is under: the last one before it.
    val here = current?.let { (b, p) -> entries.lastOrNull { it.block < b || (it.block == b && it.para <= p) } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = entries.size > 8)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.outline), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            if (entries.isEmpty()) Text(stringResource(R.string.outline_empty), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else LazyColumn(Modifier.weight(1f, fill = false)) {
                items(entries) { e ->
                    val on = e == here
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onGo(e); onDismiss() }.padding(start = (16 * (e.level - 1).coerceIn(0, 4)).dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // The current place is marked by a bar, as a bookmark ribbon.
                        androidx.compose.foundation.layout.Box(Modifier.width(3.dp).height(24.dp)
                            .background(if (on) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent))
                        Text(e.title, Modifier.padding(start = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = if (e.level == 1) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                            fontWeight = if (on) FontWeight.Bold else null,
                            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            if (onInsertToc != null && entries.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { onInsertToc(); onDismiss() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, null)
                    Text(stringResource(R.string.toc_insert), Modifier.padding(start = 8.dp))
                }
                Text(stringResource(R.string.toc_insert_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}
