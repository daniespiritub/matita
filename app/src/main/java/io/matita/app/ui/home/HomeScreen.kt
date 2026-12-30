// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.home

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.BigAction
import io.matita.app.ui.common.SectionTitle
import io.matita.app.ui.common.ToolTile
import io.matita.app.ui.nav.Screen
import io.matita.app.ui.theme.Brand
import io.matita.app.ui.theme.LocalUiMode
import io.matita.core.files.LibraryRepository
import io.matita.core.files.RecentDoc
import io.matita.core.profile.UiMode
import io.matita.engine.format.DocFormat
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(vm: AppViewModel) {
    val runner = rememberToolRunner(vm)
    when (LocalUiMode.current) {
        UiMode.SIMPLE -> SimpleHome(vm, runner)
        UiMode.BALANCED -> RichHome(vm, runner, advanced = false)
        UiMode.ADVANCED -> RichHome(vm, runner, advanced = true)
    }
    if (runner.newSlides) SlideTemplateDialog(onPick = runner.createSlides, onDismiss = runner.dismissSlides)
}

/**
 * Simple mode: a fixed list of large, labelled actions in plain language.
 * The order never changes on its own (muscle memory matters most here);
 * only the "continue with" card reflects recent use.
 */
@Composable
private fun SimpleHome(vm: AppViewModel, runner: ToolRunner) {
    val profile by vm.profile.collectAsState()
    val recents by vm.library.recents.collectAsState()
    val settings by vm.settings.collectAsState()
    val hints = settings?.showHints ?: true
    val last = recents.firstOrNull { it.lastOpened > 0 }
    val main = listOf(Tool.OPEN, Tool.NEW_TEXT, Tool.SCAN, Tool.SIGN, Tool.READ_PDF, Tool.SEND, Tool.MY_DOCS)

    Scaffold(topBar = { HomeBar(vm, greeting(profile.alias)) }) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 720.dp),
        ) {
            if (last != null) item {
                val fmt = DocFormat.fromName(last.name).takeIf { it != DocFormat.UNKNOWN } ?: DocFormat.fromMime(last.mime)
                io.matita.app.ui.common.ContinueCard(
                    badge = { FormatBadge(fmt) }, name = last.name,
                    // "Abierto hace 28 minutos": the relative phrase is lower-cased after the verb.
                    supporting = stringResource(R.string.opened_ago, io.matita.app.ui.common.relativeTime(last.lastOpened).replaceFirstChar { it.lowercase() }),
                    onClick = { vm.openDocument(DocRef(last.uri, last.name, last.mime)) },
                )
            }
            // Search in simple mode too: one big, clear entry that opens My documents with the search ready.
            item {
                androidx.compose.material3.Surface(onClick = { vm.go(Screen.Library(focusSearch = true)) }, shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Search, null); Spacer(Modifier.size(12.dp))
                        Text(stringResource(R.string.search_docs), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                io.matita.app.ui.common.ActionGroup(rows = main.map { t ->
                    @Composable { io.matita.app.ui.common.BigActionRow(t.icon, stringResource(t.simpleTitle), if (hints) stringResource(t.hint) else null, t.color, { runner.run(t) }) }
                })
            }
            item {
                OutlinedButton(onClick = { runner.run(Tool.GUIDES) }, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp), shape = RoundedCornerShape(20.dp)) {
                    Icon(Tool.GUIDES.icon, null); Spacer(Modifier.size(12.dp))
                    Text(stringResource(R.string.tool_guides_simple), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/**
 * Balanced and advanced modes share one layout. Advanced adds the full,
 * categorised tool catalogue and pinning; balanced keeps a curated set.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RichHome(vm: AppViewModel, runner: ToolRunner, advanced: Boolean) {
    val profile by vm.profile.collectAsState()
    val recents by vm.library.recents.collectAsState()
    val usage by vm.usage.collectAsState()
    val pinned by vm.pinned.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var libraryHits by remember { mutableStateOf(emptyList<io.matita.core.files.LibEntry>()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(query) { libraryHits = if (query.isBlank()) emptyList() else vm.library.search(query) }

    val quick = if (advanced) emptyList() else listOf(Tool.OPEN, Tool.SCAN, Tool.SIGN, Tool.MERGE_PDF, Tool.TO_PDF, Tool.OCR, Tool.SEND, Tool.PRINT)
    // Frequently used: local counts only, shown in a separate row so the main grid never moves.
    val frequent = usage.entries.filter { it.value >= 3 }.sortedByDescending { it.value }
        .mapNotNull { e -> Tool.entries.firstOrNull { it.name == e.key } }
        .filter { it !in setOf(Tool.NEW_TEXT, Tool.NEW_SHEET, Tool.NEW_SLIDES) }.take(4)
    val pinnedTools = pinned.mapNotNull { id -> Tool.entries.firstOrNull { it.name == id } }

    Scaffold(topBar = { HomeBar(vm, greeting(profile.alias)) }) { pad ->
        val contentPad = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp)
        val recentList = recents.filter { it.lastOpened > 0 }.take(if (advanced) 12 else 6)
        // Favourites already listed in Recent are not repeated.
        val favs = recents.filter { it.favorite && recentList.none { r -> r.uri == it.uri } }

        fun LazyListScope.searchField() = item {
            androidx.compose.material3.TextField(
                value = query, onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, stringResource(R.string.clear)) } },
                placeholder = { Text(stringResource(R.string.search_docs)) }, singleLine = true,
                shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                colors = androidx.compose.material3.TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        }
        fun LazyListScope.searchResults() {
            val q = LibraryRepository.fold(query)
            val recentHits = recents.filter { LibraryRepository.fold(it.name).contains(q) }
            val all = recentHits.map { DocRef(it.uri, it.name, it.mime) } +
                libraryHits.filter { h -> recentHits.none { it.uri == h.uri } }.map { DocRef(it.uri, it.name) }
            item { SectionTitle(androidx.compose.ui.res.pluralStringResource(R.plurals.search_results, all.size, all.size)) }
            if (all.isEmpty()) item { Text(stringResource(R.string.search_none), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(all, key = { "s" + it.uri }) { ref -> DocRow(vm, RecentDoc(ref.uri, ref.name, ref.mime, 0, false)) }
        }
        fun LazyListScope.createAndQuick() {
            item { SectionTitle(stringResource(R.string.cat_create)) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(Tool.NEW_TEXT, Tool.NEW_SHEET, Tool.NEW_SLIDES).forEach { t ->
                        io.matita.app.ui.common.CreateCard(t.icon, stringResource(t.title), t.color, { runner.run(t) }, Modifier.weight(1f))
                    }
                }
            }
            if (pinnedTools.isNotEmpty() || frequent.isNotEmpty()) {
                item { SectionTitle(stringResource(if (pinnedTools.isNotEmpty()) R.string.pinned else R.string.frequent)) }
                item { ToolGrid(pinnedTools.ifEmpty { frequent }, runner) }
            }
            if (!advanced) {
                item { SectionTitle(stringResource(R.string.quick_tools)) }
                item { ToolGrid(quick, runner) }
            }
        }
        fun LazyListScope.documents() {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(stringResource(R.string.recent), Modifier.weight(1f))
                    TextButton(onClick = { vm.go(Screen.Library()) }) { Text(stringResource(R.string.tool_my_docs)) }
                }
            }
            if (recentList.isEmpty()) item { Text(stringResource(R.string.recent_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp)) }
            items(recentList, key = { "r" + it.uri }) { DocRow(vm, it) }
            if (favs.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.tool_favorites)) }
                items(favs, key = { "f" + it.uri }) { DocRow(vm, it) }
            }
        }
        fun LazyListScope.catalogue() {
            if (advanced) {
                item { Text(stringResource(R.string.pin_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp)) }
                ToolCategory.entries.filter { it != ToolCategory.CREATE }.forEach { cat ->
                    item { SectionTitle(stringResource(cat.title)) }
                    item { ToolGrid(Tool.entries.filter { it.category == cat }, runner, pinnable = true, pinned = pinned, onPin = { t ->
                        scope.launch { vm.settingsRepo.setPinned(if (t.name in pinned) pinned - t.name else (pinned + t.name).take(8)) }
                    }) }
                }
            } else {
                item {
                    TextButton(onClick = { runner.run(Tool.GUIDES) }, modifier = Modifier.padding(top = 12.dp)) {
                        Icon(Tool.GUIDES.icon, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.tool_guides))
                    }
                }
            }
        }

        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            // Landscape and tablets: tools on the left, your documents on the right, both visible at once.
            if (maxWidth >= 700.dp && query.isBlank()) Row(Modifier.fillMaxSize()) {
                LazyColumn(contentPadding = contentPad, modifier = Modifier.weight(1f).fillMaxSize()) { searchField(); createAndQuick(); catalogue() }
                LazyColumn(contentPadding = contentPad, modifier = Modifier.weight(1f).fillMaxSize()) { documents() }
            } else LazyColumn(
                contentPadding = contentPad,
                // On wide windows the content keeps a comfortable measure.
                modifier = Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 840.dp),
            ) {
                searchField()
                if (query.isNotBlank()) searchResults()
                else { createAndQuick(); documents(); catalogue() }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolGrid(tools: List<Tool>, runner: ToolRunner, pinnable: Boolean = false, pinned: List<String> = emptyList(), onPin: (Tool) -> Unit = {}) =
    androidx.compose.foundation.layout.BoxWithConstraints {
    // As many columns as fit comfortably (4 on a phone, more on wide screens), never cramped.
    val cols = (maxWidth / 104.dp).toInt().coerceIn(3, 8)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = cols) {
        tools.forEach { t ->
            // Advanced mode: long-press pins a tool to the top of the start screen.
            ToolTile(t.icon, stringResource(t.title), t.color, { runner.run(t) }, Modifier.weight(1f),
                onLongClick = if (pinnable) ({ onPin(t) }) else null, pinned = pinnable && t.name in pinned)
        }
        // Keep the last row aligned to the grid.
        repeat((cols - tools.size % cols) % cols) { Spacer(Modifier.weight(1f)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeBar(vm: AppViewModel, title: String) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineMedium) },
        actions = {
            TextButton(onClick = { vm.go(Screen.Settings) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.Settings, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.settings))
            }
        },
    )
}

@Composable
private fun greeting(alias: String) =
    if (alias.isBlank()) stringResource(R.string.hello_anon) else stringResource(R.string.hello_name, alias)

@Composable
fun DocRow(vm: AppViewModel, doc: RecentDoc) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val fmt = DocFormat.fromName(doc.name).takeIf { it != DocFormat.UNKNOWN } ?: DocFormat.fromMime(doc.mime)
    val ref = DocRef(doc.uri, doc.name, doc.mime)
    ListItem(
        modifier = Modifier.padding(vertical = 2.dp).heightIn(min = 64.dp)
            .clip(RoundedCornerShape(14.dp)).clickable { vm.openDocument(ref) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { FormatBadge(fmt) },
        headlineContent = { Text(doc.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            if (doc.lastOpened > 0) Text(io.matita.app.ui.common.relativeTime(doc.lastOpened))
        },
        trailingContent = {
            Row {
                IconButton(onClick = { vm.library.setFavorite(doc.uri, doc.name, doc.mime, !doc.favorite) }) {
                    Icon(if (doc.favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                        stringResource(if (doc.favorite) R.string.unfavorite else R.string.favorite),
                        tint = if (doc.favorite) Brand.Amber else MaterialTheme.colorScheme.outline)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options)) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, onClick = {
                            menu = false
                            runCatching { ctx.startActivity(android.content.Intent.createChooser(vm.io.shareIntent(listOf(ref)), ctx.getString(R.string.share_with))) }
                                .onFailure { vm.say(ctx.getString(R.string.err_not_found)) }
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.remove_from_recent)) }, onClick = { menu = false; vm.library.removeRecent(doc.uri) })
                    }
                }
            }
        },
    )
}

/** Small badge with the format name (text, not only colour, for colour-blind users); ink ≥ 4.5:1. */
@Composable
fun FormatBadge(fmt: DocFormat) {
    val base = Brand.family(fmt.family)
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // A solid, saturated tile with white letters: the type reads at a glance, crisp on light and dark.
    // (Every family colour keeps white text at ≥ 4.5:1.)
    val fill = if (dark) androidx.compose.ui.graphics.lerp(base, Color.White, 0.06f) else base
    Surface(shape = RoundedCornerShape(12.dp), color = fill, modifier = Modifier.size(48.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text(fmt.extension.uppercase().ifEmpty { "?" }.take(4), style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = 0.3.sp), color = Color.White)
        }
    }
}

@Composable
fun SlideTemplateDialog(onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.choose_template)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SLIDE_TEMPLATES.forEach { (name, bg) ->
                    Surface(
                        onClick = { onPick(bg) }, shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF000000.toInt() or (bg ?: 0xFFFFFF)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) {
                        Box(Modifier.padding(16.dp), contentAlignment = Alignment.CenterStart) {
                            Text(stringResource(name), color = Color(0xFF1B1D1B), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
