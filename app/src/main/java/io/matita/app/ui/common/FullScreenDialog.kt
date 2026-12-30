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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    // Where the dialog's window really is on the screen: some devices keep it below the status
    // bar or beside the cutout anyway, and then that bar must not be counted twice.
    var gaps by remember { mutableStateOf(IntArray(4)) }
    DisposableEffect(v) {
        val l = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            val root = v.rootView; val screen = activity?.window?.decorView ?: return@OnGlobalLayoutListener
            val at = IntArray(2); root.getLocationOnScreen(at)
            val g = intArrayOf(at[0], at[1], (screen.width - at[0] - root.width).coerceAtLeast(0), (screen.height - at[1] - root.height).coerceAtLeast(0))
            if (!g.contentEquals(gaps)) gaps = g
        }
        v.viewTreeObserver.addOnGlobalLayoutListener(l)
        onDispose { v.viewTreeObserver.removeOnGlobalLayoutListener(l) }
    }
    val ins = activity?.window?.decorView?.let { ViewCompat.getRootWindowInsets(it) }
        ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        ?: return PaddingValues(0.dp)
    return with(LocalDensity.current) {
        // Absolute sides: the bars are where they are, whatever the reading direction.
        PaddingValues.Absolute((ins.left - gaps[0]).coerceAtLeast(0).toDp(), (ins.top - gaps[1]).coerceAtLeast(0).toDp(),
            (ins.right - gaps[2]).coerceAtLeast(0).toDp(), (ins.bottom - gaps[3]).coerceAtLeast(0).toDp())
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
