// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.SettingsBackupRestore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.wrapContentWidth
import io.matita.app.ui.common.ActionGroup
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import io.matita.app.AppViewModel
import io.matita.app.MainActivity
import io.matita.app.R
import io.matita.app.MatitaApp
import io.matita.app.ui.common.ConfirmDialog
import io.matita.app.ui.common.SectionTitle
import io.matita.app.ui.common.MatitaTopBar
import io.matita.app.ui.nav.Screen
import io.matita.app.ui.onboarding.ProfileFields
import io.matita.core.profile.Profile
import io.matita.core.profile.UiMode
import io.matita.core.settings.ThemePref
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val s = vm.settings.collectAsState().value ?: return
    val profile by vm.profile.collectAsState()
    val repo = vm.settingsRepo
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var editProfile by remember { mutableStateOf(false) }
    var confirmDeleteProfile by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }

    Scaffold(topBar = { MatitaTopBar(stringResource(R.string.settings), onBack = { vm.back() }) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).wrapContentWidth().widthIn(max = 720.dp)
                .padding(horizontal = 16.dp).padding(bottom = 32.dp),
        ) {
            // ---- Profile
            SectionTitle(stringResource(R.string.set_profile))
            Group(listOf({
                Column(Modifier.padding(16.dp)) {
                    Text(
                        if (profile.isEmpty) stringResource(R.string.profile_none)
                        else listOfNotNull(profile.alias.ifBlank { null }, profile.age?.let { stringResource(R.string.profile_years, it) }).joinToString(" · "),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(stringResource(R.string.profile_local_note_here), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                        FilledTonalButton(onClick = { editProfile = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.edit)) }
                        if (!profile.isEmpty) TextButton(onClick = { confirmDeleteProfile = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.profile_delete)) }
                    }
                }
            }, { LinkRow(Icons.Outlined.Badge, stringResource(R.string.my_data)) { vm.go(io.matita.app.ui.nav.Screen.MyData) } }))

            // ---- Interface mode
            SectionTitle(stringResource(R.string.set_mode))
            Group(listOf(
                Triple(UiMode.SIMPLE, R.string.mode_simple, R.string.mode_simple_desc),
                Triple(UiMode.BALANCED, R.string.mode_balanced, R.string.mode_balanced_desc),
                Triple(UiMode.ADVANCED, R.string.mode_advanced, R.string.mode_advanced_desc),
            ).map { (mode, title, desc) -> @Composable { Choice(s.mode == mode, stringResource(title), stringResource(desc)) { scope.launch { repo.setMode(mode) } } } })
            Note(stringResource(R.string.set_mode_note))

            // ---- Accessibility & appearance
            SectionTitle(stringResource(R.string.set_display))
            var scale by remember { mutableFloatStateOf(s.textScale) }
            Group(listOf(
                {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text(stringResource(R.string.text_size, (scale * 100).toInt()), style = MaterialTheme.typography.bodyLarge)
                        // 5 % steps; the step ticks are hidden, they only add noise.
                        Slider(value = scale, onValueChange = { scale = it }, onValueChangeFinished = { scope.launch { repo.setTextScale(scale) } },
                            valueRange = 0.85f..2f, steps = 22,
                            colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent))
                        Text(stringResource(R.string.text_size_preview), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                { Toggle(stringResource(R.string.high_contrast), stringResource(R.string.high_contrast_desc), s.highContrast) { scope.launch { repo.setHighContrast(it) } } },
                { Toggle(stringResource(R.string.reduce_motion), stringResource(R.string.reduce_motion_desc), s.reduceMotion ?: false) { scope.launch { repo.setReduceMotion(it) } } },
                { Toggle(stringResource(R.string.show_hints), stringResource(R.string.show_hints_desc), s.showHints) { scope.launch { repo.setShowHints(it) } } },
            ))

            SectionTitle(stringResource(R.string.theme))
            Group(listOf(ThemePref.SYSTEM to R.string.theme_system, ThemePref.LIGHT to R.string.theme_light, ThemePref.DARK to R.string.theme_dark).map { (t, l) ->
                @Composable { Choice(s.theme == t, stringResource(l), null) { scope.launch { repo.setTheme(t) } } }
            })

            // ---- Language
            SectionTitle(stringResource(R.string.language))
            val current = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-')
            Group(listOf("" to R.string.lang_system, "es" to R.string.lang_es, "en" to R.string.lang_en, "it" to R.string.lang_it).map { (tag, l) ->
                @Composable {
                    Choice(current == tag, stringResource(l), null) {
                        AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
                    }
                }
            })

            // ---- Documents and security
            SectionTitle(stringResource(R.string.set_documents))
            Group(listOf(
                { Toggle(stringResource(R.string.autosave), stringResource(R.string.autosave_desc), s.autosave) { scope.launch { repo.setAutosave(it) } } },
                { Toggle(stringResource(R.string.confirm_delete), stringResource(R.string.confirm_delete_desc), s.confirmDestructive) { scope.launch { repo.setConfirmDestructive(it) } } },
            ))
            SectionTitle(stringResource(R.string.set_security))
            Group(listOf {
                Toggle(stringResource(R.string.app_lock), stringResource(R.string.app_lock_desc), s.appLock) { on ->
                    // Verify the user can actually unlock before turning the lock on.
                    if (on) (ctx as MainActivity).authenticate { scope.launch { repo.setAppLock(true) } } else scope.launch { repo.setAppLock(false) }
                }
            })

            // ---- Backup: documents live only in the app; this is how they survive a new phone.
            SectionTitle(stringResource(R.string.set_backup))
            val backup = rememberBackup(vm)
            val libVersion by vm.library.version.collectAsState()
            var usage by remember { mutableStateOf<io.matita.core.files.Backup.Counts?>(null) }
            androidx.compose.runtime.LaunchedEffect(libVersion) {
                usage = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    io.matita.core.files.Backup.count(mapOf("d" to vm.library, "p" to MatitaApp.instance.privateLibrary))
                }
            }
            Group(listOf(
                { LinkRow(Icons.Outlined.Archive, stringResource(R.string.backup_make), onClick = backup.backup) },
                { LinkRow(Icons.Outlined.SettingsBackupRestore, stringResource(R.string.backup_restore), onClick = backup.restore) },
            ))
            Note(listOfNotNull(
                usage?.let { u -> if (u.files > 0) stringResource(R.string.library_usage, io.matita.app.ui.common.humanSize(u.bytes)) else null },
                if (s.lastBackup > 0) stringResource(R.string.backup_last, io.matita.app.ui.common.relativeTime(s.lastBackup).replaceFirstChar { it.lowercase() }) else stringResource(R.string.backup_never),
            ).joinToString(" · "))

            // ---- Data
            SectionTitle(stringResource(R.string.set_data))
            Group(listOf(
                { LinkRow(Icons.Outlined.History, stringResource(R.string.clear_usage)) { scope.launch { repo.clearUsage(); vm.say(ctx.getString(R.string.usage_cleared)) } } },
                { LinkRow(Icons.Outlined.History, stringResource(R.string.clear_recents)) { vm.library.clearRecents(keepFavorites = true); vm.say(ctx.getString(R.string.recents_cleared)) } },
                { LinkRow(Icons.Outlined.DeleteForever, stringResource(R.string.wipe_all), danger = true) { confirmWipe = true } },
            ))
            Note(stringResource(R.string.privacy_summary))

            // ---- Updates
            SectionTitle(stringResource(R.string.updates))
            val updateRows = mutableListOf<@Composable () -> Unit>({
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.version_x, io.matita.app.BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyLarge)
                }
            })
            if (io.matita.app.update.Updater.enabled) {
                updateRows += { Toggle(stringResource(R.string.auto_update), stringResource(R.string.auto_update_desc), s.autoUpdate) { scope.launch { repo.setAutoUpdate(it) } } }
                updateRows += {
                    var checking by remember { mutableStateOf(false) }
                    LinkRow(Icons.Outlined.Refresh, stringResource(if (checking) R.string.update_checking else R.string.update_check_now), enabled = !checking) {
                        checking = true
                        scope.launch {
                            try {
                                val info = io.matita.app.update.Updater.check()
                                repo.markUpdateChecked()
                                if (info == null) vm.say(ctx.getString(R.string.update_none)) else io.matita.app.update.UpdateState.available = info
                            } catch (e: io.matita.app.update.UpdateException) {
                                vm.say(io.matita.app.update.updateErrorText(ctx, e))
                            } finally { checking = false }
                        }
                    }
                }
            }
            Group(updateRows)
            if (!io.matita.app.update.Updater.enabled) Note(stringResource(R.string.update_channel_missing))

            // ---- Support (links open in the browser; nothing inside the app changes)
            SectionTitle(stringResource(R.string.support))
            val supportRows = mutableListOf<@Composable () -> Unit>()
            // Donations stay out of the Play version (Play's payment rules); the GitHub version keeps the link.
            if (io.matita.app.BuildConfig.FLAVOR != "play") supportRows += {
                LinkRow(Icons.Outlined.LocalCafe, stringResource(R.string.support_kofi), external = true) { io.matita.app.update.openLink(ctx, io.matita.app.BuildConfig.KOFI_URL) }
            }
            supportRows.addAll(listOf(
                { LinkRow(Icons.Outlined.PhotoCamera, stringResource(R.string.support_instagram), external = true) { io.matita.app.update.openLink(ctx, io.matita.app.BuildConfig.INSTAGRAM_URL) } },
            ))
            // Report a problem: opens a new issue with the version and phone model filled in (nothing personal).
            if (io.matita.app.BuildConfig.GITHUB_REPO.isNotEmpty()) supportRows += {
                LinkRow(Icons.Outlined.BugReport, stringResource(R.string.report_problem), external = true) {
                    val body = "\n\n---\nMatita ${io.matita.app.BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
                    io.matita.app.update.openLink(ctx, "https://github.com/" + io.matita.app.BuildConfig.GITHUB_REPO + "/issues/new?body=" + android.net.Uri.encode(body))
                }
            }
            if (io.matita.app.BuildConfig.GITHUB_REPO.isNotEmpty()) supportRows += {
                LinkRow(Icons.Outlined.StarOutline, stringResource(R.string.support_star), external = true) { io.matita.app.update.openLink(ctx, "https://github.com/" + io.matita.app.BuildConfig.GITHUB_REPO) }
            }
            Group(supportRows)
            Note(stringResource(R.string.support_body))

            Spacer(Modifier.size(12.dp))
            Group(listOf { LinkRow(Icons.Outlined.Info, stringResource(R.string.about_open)) { vm.go(Screen.About) } })
        }
    }

    if (editProfile) EditProfileDialog(profile, onSave = { p -> scope.launch { repo.updateProfile(p) } }, onDismiss = { editProfile = false })
    if (confirmDeleteProfile) ConfirmDialog(stringResource(R.string.profile_delete_q), stringResource(R.string.profile_delete_body), stringResource(R.string.profile_delete),
        onConfirm = { scope.launch { repo.deleteProfile() } }, onDismiss = { confirmDeleteProfile = false })
    if (confirmWipe) ConfirmDialog(stringResource(R.string.wipe_all_q), stringResource(R.string.wipe_all_body), stringResource(R.string.wipe_all),
        onConfirm = {
            scope.launch {
                val app = MatitaApp.instance
                app.library.wipe(); app.privateLibrary.wipe()
                app.filesDir.resolve("signatures").deleteRecursively()
                app.filesDir.resolve("recovery").deleteRecursively()
                app.filesDir.resolve("scan-draft").deleteRecursively()
                app.cacheDir.deleteRecursively()
                repo.clearAll() // returns to the welcome screen
                vm.home()
            }
        }, onDismiss = { confirmWipe = false })
}

@Composable
private fun EditProfileDialog(p: Profile, onSave: (Profile) -> Unit, onDismiss: () -> Unit) {
    var alias by remember { mutableStateOf(p.alias) }
    var age by remember { mutableIntStateOf(p.age ?: 30) }
    var ageSet by remember { mutableStateOf(p.age != null) }
    var gender by remember { mutableStateOf(p.gender) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.set_profile)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ProfileFields(alias, { alias = it }, age, { age = it; ageSet = true }, gender, { gender = it })
                Text(stringResource(R.string.profile_mode_unchanged), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(onClick = { onDismiss(); onSave(Profile(alias, if (ageSet) age else null, gender)) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Group(rows: List<@Composable () -> Unit>) = ActionGroup(dividerInset = 16.dp, rows = rows)

/** Small explanatory text under a group, like Android's settings footers. */
@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
}

/** A tappable row with a neutral icon; [external] marks links that open the browser. */
@Composable
private fun LinkRow(icon: ImageVector, title: String, danger: Boolean = false, external: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (danger) color else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(16.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) color else color.copy(alpha = 0.5f), modifier = Modifier.weight(1f))
        Icon(if (external) Icons.AutoMirrored.Outlined.OpenInNew else Icons.AutoMirrored.Outlined.KeyboardArrowRight, null,
            tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, desc: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected, onClick = onClick, role = Role.RadioButton).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.size(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (desc != null) Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Toggle(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

