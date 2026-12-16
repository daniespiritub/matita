// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.settings

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.BuildConfig
import io.matita.app.MainActivity
import io.matita.app.MatitaApp
import io.matita.app.R
import io.matita.app.ui.common.BusyOverlay
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.common.humanSize
import io.matita.core.files.Backup
import io.matita.core.files.LibraryRepository
import io.matita.core.files.NotABackupException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Starts a backup or a restore; [BackupHost] shows the dialogs and progress they need. */
class BackupActions(val backup: () -> Unit, val restore: () -> Unit)

private sealed interface BackupStep {
    /** Protected documents exist: ask whether they go in the copy (it has no password). */
    data class AskPrivate(val normal: Backup.Counts, val private: Backup.Counts) : BackupStep
    data class Working(val text: Int, val done: Int, val total: Int) : BackupStep
    data class RestoreDone(val result: Backup.RestoreResult) : BackupStep
}

/**
 * Backup of "My documents" to a ZIP the user places wherever they like, and
 * restore from it. Used by Settings and by the reminder in My documents.
 */
@Composable
fun rememberBackup(vm: AppViewModel): BackupActions {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val app = MatitaApp.instance
    var step by remember { mutableStateOf<BackupStep?>(null) }
    var includePrivate by remember { mutableStateOf(false) }

    fun libs(withPrivate: Boolean): Map<String, LibraryRepository> =
        if (withPrivate) mapOf("documents" to app.library, "private" to app.privateLibrary) else mapOf("documents" to app.library)

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            step = BackupStep.Working(R.string.backup_saving, 0, 0)
            val r = runCatching {
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { out ->
                        Backup.write(out, libs(includePrivate), BuildConfig.VERSION_NAME) { done, total ->
                            step = BackupStep.Working(R.string.backup_saving, done, total)
                        }
                    }
                }
            }
            step = null
            r.onSuccess { c ->
                vm.settingsRepo.markBackup()
                vm.say(ctx.resources.getQuantityString(R.plurals.backup_saved, c.files, c.files, humanSize(c.bytes)))
            }.onFailure {
                // Never leave a broken, half-written backup behind: someone might trust it later.
                runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, uri) }
                vm.say(friendlyError(ctx, it))
            }
        }
    }

    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            step = BackupStep.Working(R.string.backup_restoring, 0, 0)
            val r = runCatching {
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)!!.use { input ->
                        Backup.restore(input, libs(true)) { n -> step = BackupStep.Working(R.string.backup_restoring, n, 0) }
                    }
                }
            }
            step = null
            r.onSuccess { step = BackupStep.RestoreDone(it) }
                .onFailure {
                    vm.say(if (it is NotABackupException || it is java.util.zip.ZipException) ctx.getString(R.string.backup_not_ours) else friendlyError(ctx, it))
                }
        }
    }

    fun launchSave(withPrivate: Boolean) {
        includePrivate = withPrivate
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        saver.launch(ctx.getString(R.string.backup_file_name, day) + ".zip")
    }

    val actions = remember {
        BackupActions(
            backup = {
                scope.launch {
                    val (normal, priv) = withContext(Dispatchers.IO) {
                        Backup.count(libs(false)) to Backup.count(mapOf("private" to app.privateLibrary))
                    }
                    when {
                        normal.files == 0 && priv.files == 0 -> vm.say(ctx.getString(R.string.backup_nothing))
                        priv.files > 0 -> step = BackupStep.AskPrivate(normal, priv)
                        else -> launchSave(false)
                    }
                }
            },
            restore = { opener.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
        )
    }

    when (val s = step) {
        null -> {}
        is BackupStep.Working -> BusyOverlay(
            when {
                s.total > 0 -> stringResource(R.string.backup_progress, stringResource(s.text), s.done, s.total)
                else -> stringResource(s.text)
            },
        )
        is BackupStep.AskPrivate -> AlertDialog(
            onDismissRequest = { step = null },
            title = { Text(stringResource(R.string.backup_private_q)) },
            text = { Text(stringResource(R.string.backup_private_body, s.private.files)) },
            confirmButton = {
                Button(onClick = {
                    step = null
                    // Same check as opening the protected area: nobody else can take them out this way.
                    (ctx as MainActivity).authenticate(requireLock = false) { launchSave(true) }
                }) { Text(stringResource(R.string.backup_private_yes)) }
            },
            dismissButton = { TextButton(onClick = { step = null; launchSave(false) }) { Text(stringResource(R.string.backup_private_no)) } },
        )
        is BackupStep.RestoreDone -> AlertDialog(
            onDismissRequest = { step = null },
            title = { Text(stringResource(R.string.backup_restored_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(pluralStringResource(R.plurals.backup_restored, s.result.added, s.result.added))
                    if (s.result.alreadyThere > 0) Text(pluralStringResource(R.plurals.backup_already, s.result.alreadyThere, s.result.alreadyThere),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { Button(onClick = { step = null }) { Text(stringResource(R.string.done)) } },
        )
    }
    return actions
}

/** True when it is worth reminding the user that their documents live only on this phone. */
fun shouldNudgeBackup(lastBackup: Long, dismissed: Long, files: Int, now: Long = System.currentTimeMillis()): Boolean {
    val month = 30L * 86_400_000L
    return files >= 3 && now - lastBackup > month && now - dismissed > month
}

/** The reminder card in My documents. */
@Composable
fun BackupNudge(onBackup: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(20.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.PhoneAndroid, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(top = 2.dp).size(24.dp))
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(stringResource(R.string.backup_nudge_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text(stringResource(R.string.backup_nudge_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onLater, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.update_later)) }
                TextButton(onClick = onBackup, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.backup_make)) }
            }
        }
    }
}
