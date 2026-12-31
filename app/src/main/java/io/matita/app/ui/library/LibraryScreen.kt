// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.library

import android.content.Intent
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.MatitaApp
import io.matita.app.data.DocRef
import io.matita.app.ui.common.ConfirmDialog
import io.matita.app.ui.common.MatitaTopBar
import io.matita.app.ui.common.TextInputDialog
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.common.humanSize
import io.matita.app.ui.home.DocRow
import io.matita.app.ui.home.FormatBadge
import io.matita.app.ui.nav.Screen
import io.matita.app.ui.theme.Brand
import io.matita.core.files.LibEntry
import io.matita.core.files.LibraryRepository
import io.matita.engine.format.DocFamily
import io.matita.engine.format.DocFormat
import kotlinx.coroutines.launch

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(vm: AppViewModel, screen: Screen.Library) {
    val app = MatitaApp.instance
    val repo = if (screen.privateDocs) app.privateLibrary else app.library
    val prefix = if (screen.privateDocs) DocRef.PRIV else DocRef.LIB
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val version by repo.version.collectAsState()
    val recents by vm.library.recents.collectAsState()
    val settings by vm.settings.collectAsState()
    var family by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(screen.family) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var entries by remember { mutableStateOf(emptyList<LibEntry>()) }
    // Search inside documents: the line where the words appear, by file; and whether it is still looking.
    var snippets by remember { mutableStateOf(emptyMap<String, String>()) }
    var lookingInside by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<LibDialog?>(null) }

    fun refOf(e: LibEntry) = DocRef(prefix + e.path, e.name)
    val sortBy = settings?.librarySort ?: "DATE"
    val shown = remember(entries, sortBy) { sortEntries(entries, sortBy) }
    var sortMenu by remember { mutableStateOf(false) }
    // Selection mode: a long press starts it, taps add or remove, back leaves it.
    val picked = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val selecting = picked.isNotEmpty()
    androidx.activity.compose.BackHandler(enabled = selecting) { picked.clear() }
    LaunchedEffect(shown) { picked.retainAll(shown.map { it.path }.toSet()) }
    fun pickedEntries() = shown.filter { it.path in picked }
    /** Library changes report failures in plain words instead of failing silently. */
    fun guarded(block: suspend () -> Unit) = scope.launch { runCatching { block() }.onFailure { snack.showSnackbar(friendlyError(ctx, it)) } }
    val backup = io.matita.app.ui.settings.rememberBackup(vm)
    var totalFiles by remember { mutableStateOf(0) }
    LaunchedEffect(version) { if (!screen.privateDocs) totalFiles = repo.allFiles().size }

    LaunchedEffect(version, family, query, screen.folder) {
        snippets = emptyMap()
        val inside = query.isNotBlank() && !screen.privateDocs
        lookingInside = inside
        entries = when {
            query.isNotBlank() -> repo.search(query)
            family != null -> repo.allFiles().filter { DocFormat.fromName(it.name).family == family }
            else -> repo.list(screen.folder)
        }
        // Then inside the documents (names first: they show at once), each one shown as it is found.
        if (inside) {
            kotlinx.coroutines.delay(250)
            val byName = entries.map { it.path }.toSet()
            for (e in repo.allFiles()) {
                val line = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { io.matita.app.data.ContentIndex.lineIn(ctx, e, query) } ?: continue
                snippets = snippets + (e.path to line)
                if (e.path !in byName) entries = entries + e
            }
            lookingInside = false
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            runCatching { uris.forEach { u -> repo.import(screen.folder, vm.io.displayName(u), ctx.contentResolver.openInputStream(u)!!) } }
                .onSuccess { if (uris.isNotEmpty()) snack.showSnackbar(ctx.resources.getQuantityString(R.plurals.imported_n, uris.size, uris.size)) }
                .onFailure { snack.showSnackbar(friendlyError(ctx, it)) }
        }
    }
    var exporting by remember { mutableStateOf<LibEntry?>(null) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val e = exporting ?: return@rememberLauncherForActivityResult
        exporting = null
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { out -> e.file.inputStream().use { it.copyTo(out) } }
            } }.onSuccess { snack.showSnackbar(ctx.getString(R.string.exported)) }.onFailure { snack.showSnackbar(friendlyError(ctx, it)) }
        }
    }

    val title = when {
        screen.favorites -> stringResource(R.string.tool_favorites)
        screen.privateDocs -> stringResource(R.string.tool_private)
        screen.folder.isNotEmpty() -> screen.folder.substringAfterLast('/')
        else -> stringResource(R.string.tool_my_docs)
    }

    Scaffold(
        topBar = {
            if (selecting) MatitaTopBar(pluralStringResource(R.plurals.n_selected, picked.size, picked.size), onBack = { picked.clear() }) {
                val chosen = pickedEntries()
                IconButton(onClick = { picked.clear(); picked.addAll(shown.map { it.path }) }) { Icon(Icons.Outlined.SelectAll, stringResource(R.string.select_all)) }
                if (chosen.none { it.isFolder }) IconButton(onClick = {
                    ctx.startActivity(Intent.createChooser(vm.io.shareIntent(chosen.map { refOf(it) }), ctx.getString(R.string.share_with)))
                }) { Icon(Icons.Outlined.Share, stringResource(R.string.share)) }
                IconButton(onClick = { dialog = LibDialog.MoveMany(chosen) }) { Icon(Icons.Outlined.DriveFileMove, stringResource(R.string.move_to)) }
                IconButton(onClick = { dialog = LibDialog.DeleteMany(chosen) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete)) }
            } else MatitaTopBar(title, onBack = { vm.back() }) {
                Box {
                    IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, stringResource(R.string.sort_by)) }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        listOf("DATE" to R.string.sort_date, "NAME" to R.string.sort_name, "SIZE" to R.string.sort_size, "TYPE" to R.string.sort_type).forEach { (k, l) ->
                            DropdownMenuItem(text = { Text(stringResource(l)) }, onClick = { sortMenu = false; scope.launch { vm.settingsRepo.setLibrarySort(k) } },
                                trailingIcon = { if (sortBy == k) Icon(Icons.Outlined.Check, null) })
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snack) },
        floatingActionButton = {
            if (!screen.favorites && !selecting) ExtendedFloatingActionButton(
                onClick = { importer.launch(arrayOf("*/*")) },
                icon = { Icon(Icons.Outlined.Upload, null) },
                text = { Text(stringResource(R.string.import_files)) },
                elevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
            )
        },
    ) { pad ->
        if (screen.favorites) {
            val favs = recents.filter { it.favorite }
            LazyColumn(contentPadding = pad, modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                if (favs.isEmpty()) item { Empty(stringResource(R.string.favorites_empty)) }
                items(favs, key = { it.uri }) { DocRow(vm, it) }
            }
            return@Scaffold
        }
        LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 96.dp),
            modifier = Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 840.dp)) {
            item {
                val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
                LaunchedEffect(Unit) { if (screen.focusSearch) runCatching { searchFocus.requestFocus() } }
                androidx.compose.material3.TextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    placeholder = { Text(stringResource(R.string.search_docs)) },
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(searchFocus),
                    colors = androidx.compose.material3.TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(family == null, { family = null }, { Text(stringResource(R.string.filter_all)) })
                    listOf(DocFamily.TEXT to R.string.filter_text, DocFamily.SPREADSHEET to R.string.filter_sheets,
                        DocFamily.PRESENTATION to R.string.filter_slides, DocFamily.PDF to R.string.filter_pdf, DocFamily.IMAGE to R.string.filter_images,
                    ).forEach { (f, label) -> FilterChip(family == f, { family = if (family == f) null else f }, { Text(stringResource(label)) }) }
                }
            }
            if (family == null && query.isBlank()) item {
                // Wraps instead of cutting off with large text or a narrow screen.
                androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 8.dp)) {
                    TextButton(onClick = { dialog = LibDialog.NewFolder }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.CreateNewFolder, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.new_folder))
                    }
                    if (screen.folder.isEmpty()) TextButton(onClick = { vm.go(Screen.Trash(screen.privateDocs)) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.Delete, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.tool_trash))
                    }
                    // The way back to protected documents, in every interface mode.
                    if (!screen.privateDocs && screen.folder.isEmpty()) TextButton(onClick = { io.matita.app.ui.home.openProtected(ctx, vm) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.Shield, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.protected_short))
                    }
                }
            }
            val st = settings
            if (!screen.privateDocs && screen.folder.isEmpty() && family == null && query.isBlank() && st != null &&
                io.matita.app.ui.settings.shouldNudgeBackup(st.lastBackup, st.backupNudgeDismissed, totalFiles)) item(key = "backup-nudge") {
                io.matita.app.ui.settings.BackupNudge(
                    onBackup = backup.backup,
                    onLater = { scope.launch { vm.settingsRepo.dismissBackupNudge() } },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (lookingInside) item(key = "looking-inside") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.looking_inside), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (entries.isEmpty() && !lookingInside) item {
                Empty(stringResource(when {
                    query.isNotBlank() -> R.string.search_none
                    family != null -> R.string.filter_empty
                    screen.privateDocs -> R.string.private_empty
                    screen.folder.isNotEmpty() -> R.string.folder_empty
                    else -> R.string.library_empty
                }))
            }
            items(shown, key = { it.path }) { e ->
                EntryRow(e, snippet = snippets[e.path], query = query,
                    selected = e.path in picked, selecting = selecting,
                    onLongPress = { if (e.path in picked) picked.remove(e.path) else picked.add(e.path) },
                    onOpen = {
                        when {
                            selecting -> if (e.path in picked) picked.remove(e.path) else picked.add(e.path)
                            e.isFolder -> vm.go(screen.copy(folder = e.path, family = null))
                            else -> vm.openDocument(refOf(e))
                        }
                    },
                    onAction = { action ->
                        when (action) {
                            EntryAction.RENAME -> dialog = LibDialog.Rename(e)
                            EntryAction.DUPLICATE -> guarded { repo.duplicate(e.path) }
                            EntryAction.MOVE -> dialog = LibDialog.Move(e)
                            EntryAction.SHARE -> ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(refOf(e))), ctx.getString(R.string.share_with)))
                            EntryAction.EXPORT -> { exporting = e; exporter.launch(e.name) }
                            EntryAction.FAVORITE -> vm.library.setFavorite(refOf(e).uri, e.name, null, true)
                            EntryAction.PROTECT -> if (!screen.privateDocs && !(ctx as io.matita.app.MainActivity).deviceSecure()) vm.needScreenLock.value = true else scope.launch {
                                // Move between normal and protected storage without leaving a copy in the trash.
                                val other = if (screen.privateDocs) app.library else app.privateLibrary
                                runCatching { other.import("", e.name, e.file.inputStream()); repo.deleteNow(e.path) }
                                    .onSuccess { snack.showSnackbar(ctx.getString(if (screen.privateDocs) R.string.moved_out_private else R.string.moved_private)) }
                                    .onFailure { snack.showSnackbar(friendlyError(ctx, it)) }
                            }
                            EntryAction.DELETE -> if (settings?.confirmDestructive != false) dialog = LibDialog.Delete(e) else scope.launch { deleteWithUndo(repo, e, snack, ctx) }
                        }
                    },
                    privateArea = screen.privateDocs,
                )
            }
        }
    }

    when (val d = dialog) {
        null -> {}
        LibDialog.NewFolder -> TextInputDialog(stringResource(R.string.new_folder), "", stringResource(R.string.name), stringResource(R.string.create),
            onConfirm = { n -> guarded { repo.createFolder(screen.folder, n) } }, onDismiss = { dialog = null })
        is LibDialog.Rename -> TextInputDialog(stringResource(R.string.rename),
            // Only the name is edited; the extension stays (as in Android's Files app).
            if (d.e.isFolder) d.e.name else d.e.name.substringBeforeLast('.', d.e.name), stringResource(R.string.name), stringResource(R.string.rename),
            onConfirm = { n ->
                // "Carta a la Sra. López" keeps ".docx": a dot inside the name is not an extension.
                val ext = d.e.name.substringAfterLast('.', "")
                val name = if (!d.e.isFolder && ext.isNotEmpty() && !n.trim().endsWith(".$ext", ignoreCase = true)) "${n.trim()}.$ext" else n.trim()
                scope.launch { runCatching { repo.rename(d.e.path, name) }.onFailure { snack.showSnackbar(friendlyError(ctx, it)) } }
            }, onDismiss = { dialog = null })
        is LibDialog.Delete -> ConfirmDialog(
            stringResource(R.string.delete_q, d.e.name), stringResource(R.string.delete_to_trash_body, LibraryRepository.TRASH_DAYS),
            stringResource(R.string.move_to_trash), onConfirm = { scope.launch { deleteWithUndo(repo, d.e, snack, ctx) } }, onDismiss = { dialog = null })
        is LibDialog.Move -> MoveDialog(repo, listOf(d.e), onMove = { to -> guarded { repo.move(d.e.path, to) } }, onDismiss = { dialog = null })
        is LibDialog.MoveMany -> MoveDialog(repo, d.list, onMove = { to -> guarded { d.list.forEach { repo.move(it.path, to) }; picked.clear() } }, onDismiss = { dialog = null })
        is LibDialog.DeleteMany -> ConfirmDialog(
            pluralStringResource(R.plurals.delete_many_q, d.list.size, d.list.size), stringResource(R.string.delete_to_trash_body, LibraryRepository.TRASH_DAYS),
            stringResource(R.string.move_to_trash), onConfirm = {
                picked.clear()
                scope.launch {
                    runCatching { d.list.forEach { repo.delete(it.path) } }.onFailure { snack.showSnackbar(friendlyError(ctx, it)); return@launch }
                    val r = snack.showSnackbar(ctx.resources.getQuantityString(R.plurals.moved_many_to_trash, d.list.size, d.list.size), ctx.getString(R.string.undo), duration = SnackbarDuration.Long)
                    if (r == SnackbarResult.ActionPerformed) d.list.forEach { e -> repo.trash().firstOrNull { it.originalPath == e.path }?.let { repo.restore(it.id) } }
                }
            }, onDismiss = { dialog = null })
    }
}

private suspend fun deleteWithUndo(repo: LibraryRepository, e: LibEntry, snack: SnackbarHostState, ctx: android.content.Context) {
    repo.delete(e.path)
    val r = snack.showSnackbar(ctx.getString(R.string.moved_to_trash, e.name), ctx.getString(R.string.undo), duration = SnackbarDuration.Long)
    if (r == SnackbarResult.ActionPerformed) repo.trash().firstOrNull { it.originalPath == e.path }?.let { repo.restore(it.id) }
}

private sealed interface LibDialog {
    data object NewFolder : LibDialog
    data class Rename(val e: LibEntry) : LibDialog
    data class Delete(val e: LibEntry) : LibDialog
    data class Move(val e: LibEntry) : LibDialog
    data class MoveMany(val list: List<LibEntry>) : LibDialog
    data class DeleteMany(val list: List<LibEntry>) : LibDialog
}

/** Folders first, then the chosen order; names compared like a person would (accents, numbers). */
private fun sortEntries(list: List<LibEntry>, by: String): List<LibEntry> {
    val collator = java.text.Collator.getInstance().apply { strength = java.text.Collator.SECONDARY }
    val byName = Comparator<LibEntry> { a, b -> collator.compare(a.name, b.name) }
    val order: Comparator<LibEntry> = when (by) {
        "NAME" -> byName
        "SIZE" -> compareByDescending<LibEntry> { it.size }.then(byName)
        "TYPE" -> compareBy<LibEntry> { it.name.substringAfterLast('.', "").lowercase() }.then(byName)
        else -> compareByDescending<LibEntry> { it.modified }
    }
    return list.sortedWith(compareByDescending<LibEntry> { it.isFolder }.then(order))
}

enum class EntryAction { RENAME, DUPLICATE, MOVE, SHARE, EXPORT, FAVORITE, PROTECT, DELETE }

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun EntryRow(e: LibEntry, snippet: String? = null, query: String = "", onOpen: () -> Unit, onAction: (EntryAction) -> Unit, privateArea: Boolean,
                     selected: Boolean = false, selecting: Boolean = false, onLongPress: () -> Unit = {}) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp).clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress, onLongClickLabel = stringResource(R.string.select))
            .heightIn(min = 64.dp),
        colors = ListItemDefaults.colors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
        leadingContent = {
            when {
                selected -> Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
                e.isFolder -> Icon(Icons.Outlined.Folder, null, tint = Brand.Files, modifier = Modifier.size(44.dp))
                else -> FormatBadge(DocFormat.fromName(e.name))
            }
        },
        headlineContent = { Text(e.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(listOfNotNull(if (e.isFolder) null else humanSize(e.size), io.matita.app.ui.common.relativeTime(e.modified)).joinToString(" · "))
                // Found inside: the line, with the words picked out.
                if (snippet != null) {
                    val accent = MaterialTheme.colorScheme.primary
                    val shown = androidx.compose.ui.text.buildAnnotatedString {
                        append(snippet)
                        val f = io.matita.app.data.ContentIndex.fold(snippet); val q = io.matita.app.data.ContentIndex.fold(query).trim()
                        var i = if (q.isEmpty()) -1 else f.indexOf(q)
                        while (i >= 0 && f.length == snippet.length) {
                            addStyle(androidx.compose.ui.text.SpanStyle(color = accent, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), i, i + q.length)
                            i = f.indexOf(q, i + q.length)
                        }
                    }
                    Text(shown, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
                }
            }
        },
        trailingContent = {
            if (!selecting) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options)) }
                DropdownMenu(menu, { menu = false }) {
                    val items = buildList {
                        add(EntryAction.RENAME to R.string.rename)
                        if (!e.isFolder) {
                            add(EntryAction.SHARE to R.string.share)
                            add(EntryAction.EXPORT to R.string.save_copy_outside)
                            add(EntryAction.DUPLICATE to R.string.duplicate)
                            if (!privateArea) add(EntryAction.FAVORITE to R.string.favorite)
                            add(EntryAction.PROTECT to if (privateArea) R.string.move_out_private else R.string.move_private)
                        }
                        add(EntryAction.MOVE to R.string.move_to)
                        add(EntryAction.DELETE to R.string.delete)
                    }
                    items.forEach { (a, label) -> DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { menu = false; onAction(a) }) }
                }
            }
        },
    )
}

@Composable
private fun MoveDialog(repo: LibraryRepository, moving: List<LibEntry>, onMove: (String) -> Unit, onDismiss: () -> Unit) {
    var folders by remember { mutableStateOf(emptyList<String>()) }
    // A folder cannot go inside itself.
    LaunchedEffect(Unit) { folders = repo.folders().filter { f -> moving.none { e -> e.isFolder && (f == e.path || f.startsWith(e.path + "/")) } } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.move_to)) },
        text = {
            LazyColumn {
                items(folders) { f ->
                    ListItem(
                        headlineContent = { Text(if (f.isEmpty()) stringResource(R.string.tool_my_docs) else f) },
                        leadingContent = { Icon(Icons.Outlined.Folder, null) },
                        modifier = Modifier.clickable { onDismiss(); onMove(f) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Empty(text: String) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
fun TrashScreen(vm: AppViewModel, privateDocs: Boolean = false) {
    val repo = if (privateDocs) MatitaApp.instance.privateLibrary else vm.library
    val scope = rememberCoroutineScope()
    val version by repo.version.collectAsState()
    var items by remember { mutableStateOf(repo.trash()) }
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmOne by remember { mutableStateOf<io.matita.core.files.TrashEntry?>(null) }
    LaunchedEffect(version) { items = repo.trash() }
    Scaffold(topBar = {
        MatitaTopBar(stringResource(R.string.tool_trash), onBack = { vm.back() }) {
            if (items.isNotEmpty()) TextButton(onClick = { confirmEmpty = true }) { Text(stringResource(R.string.empty_trash)) }
        }
    }) { pad ->
        LazyColumn(contentPadding = pad, modifier = Modifier.fillMaxSize()) {
            item {
                Text(stringResource(R.string.trash_note, LibraryRepository.TRASH_DAYS), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
            if (items.isEmpty()) item { Empty(stringResource(R.string.trash_empty)) }
            items(items, key = { it.id }) { t ->
                ListItem(
                    leadingContent = { if (t.isFolder) Icon(Icons.Outlined.Folder, null, Modifier.size(44.dp)) else FormatBadge(DocFormat.fromName(t.name)) },
                    headlineContent = { Text(t.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(stringResource(R.string.deleted_ago, io.matita.app.ui.common.relativeTime(t.deletedAt))) },
                    trailingContent = {
                        Row {
                            TextButton(onClick = { scope.launch { repo.restore(t.id) } }) { Text(stringResource(R.string.restore)) }
                            TextButton(onClick = { confirmOne = t }) { Text(stringResource(R.string.delete_forever)) }
                        }
                    },
                )
            }
        }
    }
    if (confirmEmpty) ConfirmDialog(stringResource(R.string.empty_trash_q), stringResource(R.string.cannot_undo), stringResource(R.string.empty_trash),
        onConfirm = { scope.launch { repo.emptyTrash() } }, onDismiss = { confirmEmpty = false })
    confirmOne?.let { t ->
        ConfirmDialog(stringResource(R.string.delete_forever_q, t.name), stringResource(R.string.cannot_undo), stringResource(R.string.delete_forever),
            onConfirm = { scope.launch { repo.purge(t.id) } }, onDismiss = { confirmOne = null })
    }
}
