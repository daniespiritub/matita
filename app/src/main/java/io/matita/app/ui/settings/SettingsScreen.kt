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
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Star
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
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
        ) {
            Column(Modifier.widthIn(max = 640.dp)) {
                // ---- Profile
                SectionTitle(stringResource(R.string.set_profile))
                Card {
                    Text(
                        if (profile.isEmpty) stringResource(R.string.profile_none)
                        else listOfNotNull(profile.alias.ifBlank { null }, profile.age?.let { stringResource(R.string.profile_years, it) }).joinToString(" · "),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(stringResource(R.string.profile_local_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = { editProfile = true }) { Text(stringResource(R.string.edit)) }
                        if (!profile.isEmpty) TextButton(onClick = { confirmDeleteProfile = true }) { Text(stringResource(R.string.profile_delete)) }
                    }
                }

                // ---- Interface mode
                SectionTitle(stringResource(R.string.set_mode))
                Text(stringResource(R.string.set_mode_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(8.dp))
                listOf(
                    Triple(UiMode.SIMPLE, R.string.mode_simple, R.string.mode_simple_desc),
                    Triple(UiMode.BALANCED, R.string.mode_balanced, R.string.mode_balanced_desc),
                    Triple(UiMode.ADVANCED, R.string.mode_advanced, R.string.mode_advanced_desc),
                ).forEach { (mode, title, desc) ->
                    Choice(s.mode == mode, stringResource(title), stringResource(desc)) { scope.launch { repo.setMode(mode) } }
                }

                // ---- Accessibility & appearance
                SectionTitle(stringResource(R.string.set_display))
                var scale by remember { mutableFloatStateOf(s.textScale) }
                Text(stringResource(R.string.text_size, (scale * 100).toInt()), style = MaterialTheme.typography.titleMedium)
                Slider(value = scale, onValueChange = { scale = it }, onValueChangeFinished = { scope.launch { repo.setTextScale(scale) } },
                    valueRange = 0.85f..2f, steps = 22)
                Text(stringResource(R.string.text_size_preview), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.size(8.dp))
                Toggle(stringResource(R.string.high_contrast), stringResource(R.string.high_contrast_desc), s.highContrast) { scope.launch { repo.setHighContrast(it) } }
                Toggle(stringResource(R.string.reduce_motion), stringResource(R.string.reduce_motion_desc), s.reduceMotion ?: false) { scope.launch { repo.setReduceMotion(it) } }
                Toggle(stringResource(R.string.show_hints), stringResource(R.string.show_hints_desc), s.showHints) { scope.launch { repo.setShowHints(it) } }
                Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                listOf(ThemePref.SYSTEM to R.string.theme_system, ThemePref.LIGHT to R.string.theme_light, ThemePref.DARK to R.string.theme_dark).forEach { (t, l) ->
                    Choice(s.theme == t, stringResource(l), null) { scope.launch { repo.setTheme(t) } }
                }

                // ---- Language
                SectionTitle(stringResource(R.string.language))
                val current = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-')
                listOf("" to R.string.lang_system, "es" to R.string.lang_es, "en" to R.string.lang_en, "it" to R.string.lang_it).forEach { (tag, l) ->
                    Choice(current == tag, stringResource(l), null) {
                        AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
                    }
                }

                // ---- Documents
                SectionTitle(stringResource(R.string.set_documents))
                Toggle(stringResource(R.string.autosave), stringResource(R.string.autosave_desc), s.autosave) { scope.launch { repo.setAutosave(it) } }
                Toggle(stringResource(R.string.confirm_delete), stringResource(R.string.confirm_delete_desc), s.confirmDestructive) { scope.launch { repo.setConfirmDestructive(it) } }

                // ---- Security
                SectionTitle(stringResource(R.string.set_security))
                Toggle(stringResource(R.string.app_lock), stringResource(R.string.app_lock_desc), s.appLock) { on ->
                    // Verify the user can actually unlock before turning the lock on.
                    if (on) (ctx as MainActivity).authenticate { scope.launch { repo.setAppLock(true) } } else scope.launch { repo.setAppLock(false) }
                }

                // ---- Data
                SectionTitle(stringResource(R.string.set_data))
                Text(stringResource(R.string.privacy_summary), style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { scope.launch { repo.clearUsage(); vm.say(ctx.getString(R.string.usage_cleared)) } }) { Text(stringResource(R.string.clear_usage)) }
                }
                Spacer(Modifier.size(8.dp))
                Button(onClick = { confirmWipe = true }, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.wipe_all))
                }

                // ---- Updates
                SectionTitle(stringResource(R.string.updates))
                Text(stringResource(R.string.version_x, io.matita.app.BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyLarge)
                if (io.matita.app.update.Updater.enabled) {
                    Toggle(stringResource(R.string.auto_update), stringResource(R.string.auto_update_desc), s.autoUpdate) { scope.launch { repo.setAutoUpdate(it) } }
                    var checking by remember { mutableStateOf(false) }
                    OutlinedButton(enabled = !checking, modifier = Modifier.heightIn(min = 48.dp), onClick = {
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
                    }) { Text(stringResource(if (checking) R.string.update_checking else R.string.update_check_now)) }
                } else Text(stringResource(R.string.update_channel_missing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                // ---- Support (links open in the browser; nothing inside the app changes)
                SectionTitle(stringResource(R.string.support))
                Text(stringResource(R.string.support_body), style = MaterialTheme.typography.bodyMedium)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { io.matita.app.update.openLink(ctx, io.matita.app.BuildConfig.KOFI_URL) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Icon(androidx.compose.material.icons.Icons.Filled.LocalCafe, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.support_kofi))
                    }
                    OutlinedButton(onClick = { io.matita.app.update.openLink(ctx, io.matita.app.BuildConfig.INSTAGRAM_URL) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Icon(androidx.compose.material.icons.Icons.Filled.PhotoCamera, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.support_instagram))
                    }
                    if (io.matita.app.BuildConfig.GITHUB_REPO.isNotEmpty()) OutlinedButton(
                        onClick = { io.matita.app.update.openLink(ctx, "https://github.com/" + io.matita.app.BuildConfig.GITHUB_REPO) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Icon(androidx.compose.material.icons.Icons.Filled.Star, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.support_star))
                    }
                }

                SectionTitle(stringResource(R.string.about))
                OutlinedButton(onClick = { vm.go(Screen.About) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.about_open)) }
            }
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
private fun Card(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, desc: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.size(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (desc != null) Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Toggle(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

