// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Call first inside a full-screen Dialog: its window fills the screen exactly. Without it the
 * window can be taller than the screen and whatever sits at the bottom (a bar) is never seen.
 */
@Composable
fun FillScreenWindow() {
    val v = LocalView.current
    LaunchedEffect(Unit) {
        (v.parent as? DialogWindowProvider)?.window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
    }
}
