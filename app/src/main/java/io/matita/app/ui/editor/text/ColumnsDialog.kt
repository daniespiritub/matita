// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.text

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.matita.app.R

/** Text columns, as Word's Layout ▸ Columns: a small page for each choice shows what it does. */
@Composable
fun ColumnsDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.columns)) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (n in 1..3) {
                        val on = n == current
                        Column(Modifier.weight(1f).selectable(on, role = Role.RadioButton) { onPick(n) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(shape = RoundedCornerShape(6.dp), color = Color.White,
                                border = BorderStroke(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth().aspectRatio(0.72f)) {
                                val ink = Color(0xFF9AA0A6)
                                Canvas(Modifier.padding(10.dp)) {
                                    val gap = size.width * 0.08f
                                    val w = (size.width - gap * (n - 1)) / n
                                    val step = size.height / 11f
                                    for (c in 0 until n) for (l in 0 until 11) {
                                        val x = c * (w + gap)
                                        val len = if (l % 4 == 3) w * 0.6f else w
                                        drawLine(ink, Offset(x, l * step + step / 2), Offset(x + len, l * step + step / 2), strokeWidth = 2.dp.toPx())
                                    }
                                }
                            }
                            Text(pluralStringResource(R.plurals.columns_n, n, n), Modifier.padding(top = 6.dp),
                                fontWeight = if (on) FontWeight.Bold else null, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Text(stringResource(R.string.columns_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } })
}
