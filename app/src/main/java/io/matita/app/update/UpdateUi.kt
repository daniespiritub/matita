// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.ui.common.humanSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Shared state so both the daily automatic check and "Check now" use the same dialog. */
object UpdateState {
    var available by mutableStateOf<UpdateInfo?>(null)
    /** Set by [InstallReceiver] when Android reports how the installation ended. */
    var installResult by mutableStateOf<InstallResult?>(null)
}

enum class InstallResult { CANCELLED, FAILED, BLOCKED_BY_SYSTEM }

/** Daily background check when the app comes to the foreground (only if enabled). */
@Composable
fun AutoUpdateCheck(vm: AppViewModel) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val s = vm.settings.value ?: return@repeatOnLifecycle
            if (!Updater.enabled || !s.autoUpdate) return@repeatOnLifecycle
            if (System.currentTimeMillis() - s.lastUpdateCheck < 24 * 3600_000L) return@repeatOnLifecycle
            val info = runCatching { Updater.check() }.getOrNull()
            vm.settingsRepo.markUpdateChecked()
            if (info != null && info.versionCode != s.skippedVersion) UpdateState.available = info
        }
    }
    // Never on top of a document being written: the offer waits for the start screen or Settings.
    val calm = vm.current == io.matita.app.ui.nav.Screen.Home || vm.current == io.matita.app.ui.nav.Screen.Settings
    UpdateState.available?.takeIf { calm }?.let { info -> UpdateDialog(vm, info) { UpdateState.available = null } }
}

private enum class Phase { ASK, NEED_PERMISSION, DOWNLOADING, INSTALLING }

@Composable
fun UpdateDialog(vm: AppViewModel, info: UpdateInfo, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf(Phase.ASK) }
    var progress by remember { mutableFloatStateOf(0f) }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    // Android answered the installation (only failures arrive here: on success the app restarts).
    val result = UpdateState.installResult
    LaunchedEffect(result) {
        if (result != null && phase == Phase.INSTALLING) {
            error = ctx.getString(when (result) {
                InstallResult.CANCELLED -> R.string.update_cancelled
                InstallResult.BLOCKED_BY_SYSTEM -> R.string.update_blocked
                InstallResult.FAILED -> R.string.update_err_generic
            })
            phase = Phase.ASK; UpdateState.installResult = null
        }
    }

    fun start() {
        UpdateState.installResult = null
        if (!Updater.canInstall(ctx)) { phase = Phase.NEED_PERMISSION; return }
        phase = Phase.DOWNLOADING; error = null
        job = scope.launch {
            try {
                val apk = Updater.download(ctx, info) { progress = it }
                phase = Phase.INSTALLING
                Updater.install(ctx, apk)
            } catch (e: UpdateException) {
                error = updateErrorText(ctx, e); phase = Phase.ASK
            }
        }
    }

    // Coming back from the "install unknown apps" screen: continue if it was allowed.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(phase) {
        if (phase == Phase.NEED_PERMISSION) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (Updater.canInstall(ctx)) start()
        }
    }

    AlertDialog(
        onDismissRequest = { if (phase == Phase.ASK) onClose() },
        title = { Text(stringResource(R.string.update_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.update_version, info.versionName), style = MaterialTheme.typography.titleMedium)
                if (info.size > 0) Text(humanSize(info.size), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.size(8.dp))
                when (phase) {
                    Phase.ASK -> {
                        if (info.notes.isNotBlank()) Text(info.notes, style = MaterialTheme.typography.bodyMedium)
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
                        if (error != null && io.matita.app.BuildConfig.GITHUB_REPO.isNotEmpty()) TextButton(
                            onClick = { openLink(ctx, "https://github.com/${io.matita.app.BuildConfig.GITHUB_REPO}/releases/latest") },
                        ) { Text(stringResource(R.string.update_manual)) }
                    }
                    Phase.NEED_PERMISSION -> Text(stringResource(R.string.update_need_permission), style = MaterialTheme.typography.bodyLarge)
                    Phase.DOWNLOADING -> {
                        Text(stringResource(R.string.update_downloading))
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                    Phase.INSTALLING -> Text(stringResource(R.string.update_installing), style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {
            when (phase) {
                Phase.ASK -> Button(onClick = { start() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.update_now)) }
                Phase.NEED_PERMISSION -> Button(onClick = { ctx.startActivity(Updater.installPermissionIntent(ctx)) }) { Text(stringResource(R.string.update_open_settings)) }
                Phase.DOWNLOADING -> TextButton(onClick = { job?.cancel(); phase = Phase.ASK }) { Text(stringResource(R.string.cancel)) }
                Phase.INSTALLING -> TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
            }
        },
        dismissButton = {
            if (phase == Phase.ASK || phase == Phase.NEED_PERMISSION) Row {
                TextButton(onClick = { scope.launch { vm.settingsRepo.skipVersion(info.versionCode) }; onClose() }) { Text(stringResource(R.string.update_skip)) }
                TextButton(onClick = onClose) { Text(stringResource(R.string.update_later)) }
            }
        },
    )
}

fun updateErrorText(ctx: Context, e: UpdateException) = ctx.getString(when (e.reason) {
    UpdateException.Reason.NETWORK -> R.string.update_err_network
    UpdateException.Reason.CHECKSUM, UpdateException.Reason.NOT_SAME_APP -> R.string.update_err_untrusted
    UpdateException.Reason.NOT_NEWER -> R.string.update_none
    else -> R.string.update_err_generic
})

/** Opens a web page in the user's browser (the app itself does not load web content). */
fun openLink(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
