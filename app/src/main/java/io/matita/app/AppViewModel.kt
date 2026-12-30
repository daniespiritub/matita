// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app

import android.app.Application
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.matita.app.data.DocRef
import io.matita.app.ui.nav.Screen
import io.matita.core.profile.Profile
import io.matita.core.settings.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val suite = app as MatitaApp
    val settingsRepo = suite.settings
    val library = suite.library
    val io = suite.io

    /** null until DataStore has been read once (avoids flashing onboarding). */
    val settings: StateFlow<AppSettings?> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val profile: StateFlow<Profile> = settingsRepo.profile.stateIn(viewModelScope, SharingStarted.Eagerly, Profile())
    val usage = settingsRepo.usage.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val pinned = settingsRepo.pinnedTools.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()

    /** Transient message shown in a snackbar (plain language, never a stack trace). */
    val message = mutableStateOf<String?>(null)
    val locked = mutableStateOf(false)
    /** Set when something needs the phone's screen lock and there is none: explains how to add one. */
    val needScreenLock = mutableStateOf(false)
    /** Set by a screen that uses the volume keys (true = volume down); returns true when it used the key. */
    var volumeKeys: ((Boolean) -> Boolean)? = null
    /** Photos shared to Matita, waiting for the person to say what to do with them. */
    val sharedImages = mutableStateOf<List<io.matita.app.data.DocRef>?>(null)
    var lastBackground = 0L

    fun go(s: Screen) { stack.add(s) }
    fun replace(s: Screen) { if (stack.size > 1) stack.removeAt(stack.lastIndex); stack.add(s) }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }

    fun say(text: String) { message.value = text; messageAction.value = null }
    /** A message with one action (e.g. «Open» after saving a PDF); it stays longer on screen. */
    val messageAction = mutableStateOf<Pair<String, () -> Unit>?>(null)
    fun say(text: String, actionLabel: String, action: () -> Unit) { messageAction.value = actionLabel to action; message.value = text }

    fun use(toolId: String) = viewModelScope.launch { settingsRepo.recordUse(toolId) }

    fun openDocument(ref: DocRef) {
        // Protected documents are never listed in recents (their names stay private too).
        if (!ref.isPrivate) library.recordOpened(ref.uri, ref.name, ref.mime)
        go(Screen.Editor(ref))
    }
}
