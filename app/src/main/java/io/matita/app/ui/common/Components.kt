// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.matita.app.R
import io.matita.app.ui.theme.LocalUiMode
import io.matita.core.profile.UiMode

/** Brand tints are tuned for light backgrounds; on dark ones they are lightened to stay legible. */
@Composable
fun readable(tint: Color): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) androidx.compose.ui.graphics.lerp(tint, Color.White, 0.45f) else tint

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatitaTopBar(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
            }
        },
        actions = { actions() },
    )
}

/**
 * Soft square holding an outlined icon: the one recurring mark of the
 * interface. Document types keep a faint family tint; every other tool is
 * neutral, so colour stays rare and meaningful.
 */
@Composable
fun IconSquare(icon: ImageVector, tint0: Color, size: androidx.compose.ui.unit.Dp = 48.dp, selected: Boolean = false) {
    val neutral = tint0 == io.matita.app.ui.theme.Brand.Neutral
    // Neutral tools stay neutral; a document family gets its colour solid with a white icon,
    // the same language as the format badges.
    val tint = if (neutral) MaterialTheme.colorScheme.onSurfaceVariant else Color.White
    val bg = if (neutral) MaterialTheme.colorScheme.surfaceContainerHigh else tint0
    val shape = RoundedCornerShape(size * 0.3f)
    Box(
        Modifier.size(size).clip(shape).background(bg)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.5f)) }
}

/** One row of a grouped action list (simple mode, guides): icon square, title, hint, chevron. */
@Composable
fun BigActionRow(icon: ImageVector, title: String, hint: String?, tint0: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 80.dp).clickable(onClick = onClick).semantics(mergeDescendants = true) { role = Role.Button }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconSquare(icon, tint0, 52.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

/** A set of rows on one white surface with inset hairline dividers, like a settings group. */
@Composable
fun ActionGroup(modifier: Modifier = Modifier, dividerInset: androidx.compose.ui.unit.Dp = 84.dp, rows: List<@Composable () -> Unit>) {
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = modifier.fillMaxWidth()) {
        Column {
            rows.forEachIndexed { i, row ->
                row()
                if (i < rows.lastIndex) androidx.compose.material3.HorizontalDivider(Modifier.padding(start = dividerInset), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

/** Single action card (kept for places that show one action alone). */
@Composable
fun BigAction(icon: ImageVector, title: String, hint: String?, tint0: Color, onClick: () -> Unit, modifier: Modifier = Modifier) =
    ActionGroup(modifier, rows = listOf { BigActionRow(icon, title, hint, tint0, onClick) })

/** Quick tool in balanced/advanced grids: tinted icon square with the label underneath. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun ToolTile(icon: ImageVector, title: String, tint0: Color, onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, pinned: Boolean = false) {
    val pinnedLabel = stringResource(R.string.pinned_state)
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick).heightIn(min = 104.dp)
            .semantics(mergeDescendants = true) { role = Role.Button; if (pinned) stateDescription = pinnedLabel }.padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconSquare(icon, tint0, 56.dp, selected = pinned)
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** "Create" button: white card with a tinted icon square and a label. */
@Composable
fun CreateCard(icon: ImageVector, title: String, tint0: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier.heightIn(min = 100.dp).semantics { role = Role.Button }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            IconSquare(icon, tint0, 40.dp)
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The last document as one row: badge, name, when it was opened, chevron. No label above it. */
@Composable
fun ContinueCard(badge: @Composable () -> Unit, name: String, supporting: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier.fillMaxWidth().heightIn(min = 84.dp).semantics(mergeDescendants = true) { role = Role.Button }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            badge()
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
            }
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 20.dp, bottom = 8.dp).semantics { heading() },
    )
}

/**
 * Confirmation before anything destructive. In simple mode the wording is
 * longer and the destructive button is spelled out, never just "OK".
 */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, destructive: Boolean = true) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = {
            Button(onClick = { onDismiss(); onConfirm() },
                colors = if (destructive) androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else androidx.compose.material3.ButtonDefaults.buttonColors()) {
                Text(confirm)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun TextInputDialog(title: String, initial: String, label: String, confirm: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit, password: Boolean = false,
                    validate: ((String) -> String?)? = null) {
    // Opens ready to type: the field has the focus and the old text is selected, so typing replaces it.
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(0, initial.length))) }
    val value = field.text
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // Problems are shown under the field while typing, instead of failing after pressing the button.
    val problem = validate?.invoke(value)
    val ok = value.isNotBlank() && problem == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = field, onValueChange = { field = it }, label = { Text(label) }, singleLine = true,
                visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (password) androidx.compose.ui.text.input.KeyboardType.Password else androidx.compose.ui.text.input.KeyboardType.Text,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (ok) { onDismiss(); onConfirm(value) } }),
                isError = problem != null, supportingText = problem?.let { { Text(it) } },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { Button(onClick = { onDismiss(); onConfirm(value) }, enabled = ok) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Blocking progress with an optional cancel (heavy operations run off the main thread). */
@Composable
fun BusyOverlay(text: String, onCancel: (() -> Unit)? = null) {
    AlertDialog(
        onDismissRequest = {},
        title = null,
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(32.dp))
                Spacer(Modifier.width(16.dp))
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
        },
        confirmButton = { if (onCancel != null) TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The phone has no screen lock: protection would be pretend. Explains it and offers the phone's settings. */
@Composable
fun ScreenLockNeededDialog(onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Lock, null) },
        title = { Text(stringResource(R.string.lock_needed_title)) },
        text = { Text(stringResource(R.string.lock_needed_body)) },
        confirmButton = {
            Button(onClick = {
                onDismiss()
                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)) }
                    .onFailure { runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) } }
            }) { Text(stringResource(R.string.lock_needed_open)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { onUnlock() }
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Outlined.Lock, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.size(16.dp))
        Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.size(24.dp))
        Button(onClick = onUnlock, modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.lock_unlock)) }
    }
}

/** True when the current interface mode is the simplified one. */
@Composable
fun isSimple() = LocalUiMode.current == UiMode.SIMPLE

/** Human-readable size: "1,2 MB". */
fun humanSize(bytes: Long): String = when {
    bytes < 0 -> ""
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
}

/** Turns technical failures into plain language. */
@Composable
fun friendlyError(t: Throwable): String = when (t.also { android.util.Log.w("Matita", "operation failed", it) }) {
    is io.matita.pdf.WrongPasswordException -> stringResource(R.string.err_password)
    is OutOfMemoryError -> stringResource(R.string.err_memory)
    is SecurityException -> stringResource(R.string.err_permission)
    is java.io.FileNotFoundException -> stringResource(R.string.err_not_found)
    is org.apache.poi.EmptyFileException -> stringResource(R.string.err_empty)
    is org.apache.poi.EncryptedDocumentException -> stringResource(R.string.err_office_encrypted)
    else -> stringResource(R.string.err_generic)
}

fun friendlyError(ctx: android.content.Context, t: Throwable): String = ctx.getString(when (t.also { android.util.Log.w("Matita", "operation failed", it) }) {
    is io.matita.pdf.WrongPasswordException -> R.string.err_password
    is OutOfMemoryError -> R.string.err_memory
    is SecurityException -> R.string.err_permission
    is java.io.FileNotFoundException -> R.string.err_not_found
    is org.apache.poi.EmptyFileException -> R.string.err_empty
    is org.apache.poi.EncryptedDocumentException -> R.string.err_office_encrypted
    else -> R.string.err_generic
})

/** "5 minutes ago"-style time; under a minute it says "just now" instead of "0 minutes ago". */
@Composable
fun relativeTime(time: Long): String =
    if (System.currentTimeMillis() - time in 0 until 60_000) stringResource(R.string.just_now)
    else android.text.format.DateUtils.getRelativeTimeSpanString(time).toString()

/**
 * First state of a tool that needs a file: what the tool does, in one sentence, and
 * the one button that starts it. Centred, never wider than a comfortable reading line.
 */
@Composable
fun ToolStart(icon: ImageVector, title: String, body: String, action: String, onAction: () -> Unit, secondary: (@Composable () -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconSquare(icon, io.matita.app.ui.theme.Brand.Neutral, 72.dp)
            Spacer(Modifier.height(20.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(8.dp))
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            Button(onClick = onAction, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(action) }
            if (secondary != null) { Spacer(Modifier.height(8.dp)); secondary() }
        }
    }
}

/** Photos shared to Matita: scan them, put them in a PDF as they are, or read their text. */
@Composable
fun SharedImagesDialog(count: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val opts = listOf(
        Triple(io.matita.app.ui.home.Tool.SCAN.icon, R.string.shared_scan, R.string.shared_scan_body),
        Triple(io.matita.app.ui.home.Tool.IMAGES_TO_PDF.icon, R.string.tool_images_to_pdf, R.string.shared_pdf_body),
        Triple(io.matita.app.ui.home.Tool.OCR.icon, R.string.tool_ocr, R.string.shared_ocr_body),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.shared_images_title, count, count)) },
        text = {
            Column {
                opts.forEachIndexed { i, (icon, title, body) ->
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text(stringResource(title)) },
                        supportingContent = { Text(stringResource(body)) },
                        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        modifier = Modifier.clickable { onPick(i) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Whether an accessibility service is on (TalkBack, Voice Access, Switch Access…), updated live.
 * Screens drawn by hand use it to add one item per element, with actions instead of dragging.
 */
@Composable
fun rememberAccessibilityOn(): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val am = remember { ctx.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager }
    var on by remember { mutableStateOf(am.isEnabled) }
    androidx.compose.runtime.DisposableEffect(am) {
        val l = android.view.accessibility.AccessibilityManager.AccessibilityStateChangeListener { on = it }
        am.addAccessibilityStateChangeListener(l)
        onDispose { am.removeAccessibilityStateChangeListener(l) }
    }
    return on
}


/**
 * An editor's toolbar as a floating capsule: inset from the edges, rounded, lifted by a soft
 * shadow over the document's backdrop. White on light grounds, a raised grey on dark ones.
 */
@Composable
fun FloatingBar(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Box(modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 6.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = floatingBarColor(),
            shadowElevation = 6.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (dark) 0.8f else 0.6f)),
            modifier = Modifier.widthIn(max = 1200.dp).fillMaxWidth(),
        ) { Box(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) { content() } }
    }
}

/** The floating toolbar's own colour (for fades drawn over its edge). */
@Composable
fun floatingBarColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest
