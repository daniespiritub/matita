// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Call first inside a full-screen Dialog: its window fills the screen exactly (also beside a
 * camera cutout in landscape). Without it the window can be taller or wider than the screen and
 * whatever sits at an edge (a bar, a button) is never seen.
 *
 * Returns the room the system takes on each side (status bar, navigation bar, cutout), read from
 * the app's own window: inside a dialog these are not reported, and in landscape the navigation
 * bar sits on the side, not at the bottom. Padding a dialog with decorFitsSystemWindows = false by
 * it keeps everything clear of the bars.
 */
@Composable
fun FillScreenWindow(): PaddingValues {
    val v = LocalView.current
    LaunchedEffect(Unit) {
        (v.parent as? DialogWindowProvider)?.window?.let { w ->
            w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) w.attributes = w.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }
    val activity = LocalContext.current.findActivity()
    val ins = activity?.window?.decorView?.let { ViewCompat.getRootWindowInsets(it) }
        ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        ?: return PaddingValues(0.dp)
    return with(LocalDensity.current) {
        // Absolute sides: the bars are where they are, whatever the reading direction.
        PaddingValues.Absolute(ins.left.toDp(), ins.top.toDp(), ins.right.toDp(), ins.bottom.toDp())
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
