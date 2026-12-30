// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.text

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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import io.matita.app.R
import io.matita.engine.word.WordComment
import io.matita.engine.word.WordRevision

/**
 * Review, as Word's Review tab on a phone: the comments with the text each is about, and the
 * tracked changes to accept or reject one by one or all at once. Tapping an item shows it in the text.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewSheet(
    comments: List<WordComment>, revisions: List<WordRevision>, formatChanges: Int, canComment: Boolean, author: String,
    tracking: Boolean = false, onTracking: (Boolean) -> Unit = {},
    onGo: (id: String, comment: Boolean) -> Unit, onAdd: (text: String, author: String) -> Unit, onDelete: (String) -> Unit,
    onResolve: (ids: Set<String>?, accept: Boolean) -> Unit, onDismiss: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(if (comments.isEmpty() && (revisions.isNotEmpty() || formatChanges > 0)) 1 else 0) }
    var adding by remember { mutableStateOf(false) }
    // Added and deleted text keep their colours readable on a dark sheet too.
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val addColor = if (dark) Color(0xFF8AB4F8) else Color(0xFF1A73E8)
    val delColor = if (dark) Color(0xFFF28B82) else Color(0xFFC5221F)
    val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
    // Each person keeps one colour across comments and changes, as in Word (never the red of deleted text).
    @Composable fun avatar(name: String) {
        val palette = if (dark) listOf(0xFF8AB4F8, 0xFF81C995, 0xFFFCAD70, 0xFFC58AF9, 0xFF78D9EC, 0xFFFDD663, 0xFFFF8BCB)
            else listOf(0xFF3451D1, 0xFF1B8A57, 0xFFB4530F, 0xFF7A4DD6, 0xFF00796B, 0xFF8D6E00, 0xFFB0267A)
        val c = Color(palette[(name.trim().lowercase().hashCode() and 0x7fffffff) % palette.size])
        val initials = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" }
        androidx.compose.foundation.layout.Box(Modifier.padding(end = 12.dp).size(36.dp).background(c.copy(alpha = if (dark) 0.22f else 0.13f), CircleShape),
            contentAlignment = Alignment.Center) {
            Text(initials, color = c, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
    fun whenOf(t: Long?) = t?.let { fmt.format(java.util.Date(it)) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.review), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            // Matita's own edits as marked changes, like Word's «Track changes».
            Surface(onClick = { onTracking(!tracking) }, shape = MaterialTheme.shapes.medium, color = if (tracking) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.track_my_changes), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.track_my_changes_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    androidx.compose.material3.Switch(tracking, onCheckedChange = onTracking)
                }
            }
            Spacer(Modifier.height(12.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(tab == 0, { tab = 0 }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.review_comments, comments.size)) }
                SegmentedButton(tab == 1, { tab = 1 }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.review_changes, revisions.size + formatChanges)) }
            }
            Spacer(Modifier.height(12.dp))
            if (tab == 0) {
                Button(onClick = { adding = true }, enabled = canComment, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Icon(Icons.Outlined.AddComment, null); Text(stringResource(R.string.comment_add), Modifier.padding(start = 8.dp))
                }
                if (!canComment) Text(stringResource(R.string.comment_select_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(12.dp))
                if (comments.isEmpty()) Text(stringResource(R.string.comments_none), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(comments, key = { "c" + it.id }) { c ->
                        Surface(onClick = { onGo(c.id, true); onDismiss() }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Row(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.Top) {
                                avatar(c.author.ifBlank { "?" })
                                Column(Modifier.weight(1f)) {
                                    Text(listOfNotNull(c.author.ifBlank { null }, whenOf(c.date)).joinToString(" · "), style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (c.quote.isNotBlank()) Surface(color = Color(0xFFFFE8A3), shape = MaterialTheme.shapes.extraSmall, modifier = Modifier.padding(vertical = 4.dp)) {
                                        Text("«" + c.quote + "»", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = Color(0xFF3C3000), maxLines = 2,
                                            overflow = TextOverflow.Ellipsis, fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    Text(c.text, style = MaterialTheme.typography.bodyLarge)
                                }
                                IconButton(onClick = { onDelete(c.id) }) { Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.delete)) }
                            }
                        }
                    }
                }
            } else {
                if (revisions.isEmpty() && formatChanges == 0) Text(stringResource(R.string.changes_none), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { onResolve(null, true); onDismiss() }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.accept_all)) }
                        OutlinedButton(onClick = { onResolve(null, false); onDismiss() }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.reject_all)) }
                    }
                    if (formatChanges > 0) Text(stringResource(R.string.changes_format, formatChanges), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    Spacer(Modifier.height(12.dp))
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(revisions, key = { "r" + it.id + it.insert }) { r ->
                            Surface(onClick = { onGo(r.id, false); onDismiss() }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    avatar(r.author.ifBlank { "?" })
                                    Column(Modifier.weight(1f)) {
                                        val who = r.author.ifBlank { stringResource(R.string.someone) }
                                        Text(stringResource(if (r.insert) R.string.change_added_by else R.string.change_deleted_by, who) + (whenOf(r.date)?.let { " · $it" } ?: ""),
                                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(r.text.trim().ifEmpty { r.text }, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                                            color = if (r.insert) addColor else delColor,
                                            textDecoration = if (r.insert) TextDecoration.Underline else TextDecoration.LineThrough)
                                    }
                                    IconButton(onClick = { onResolve(setOf(r.id), true) }) { Icon(Icons.Outlined.Check, stringResource(R.string.accept)) }
                                    IconButton(onClick = { onResolve(setOf(r.id), false) }) { Icon(Icons.Outlined.Close, stringResource(R.string.reject)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (adding) {
        var text by remember { mutableStateOf("") }
        var name by remember { mutableStateOf(author) }
        AlertDialog(onDismissRequest = { adding = false }, title = { Text(stringResource(R.string.comment_new)) },
            text = {
                // With the keyboard open (landscape) the buttons can be hidden: its own key goes on
                // from the comment to the name, and from the name adds the comment.
                val submit = { if (text.isNotBlank()) { adding = false; onAdd(text.trim(), name.trim()); onDismiss() } }
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.comment_text)) }, minLines = 2, maxLines = 6,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next))
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.your_name)) },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }))
                }
            },
            confirmButton = { Button(onClick = { adding = false; onAdd(text.trim(), name.trim()); onDismiss() }, enabled = text.isNotBlank()) { Text(stringResource(R.string.add)) } },
            dismissButton = { TextButton(onClick = { adding = false }) { Text(stringResource(R.string.cancel)) } })
    }
}
