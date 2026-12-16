// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.matita.app.data.DocRef
import io.matita.app.ui.about.AboutScreen
import io.matita.app.ui.common.LockScreen
import io.matita.app.ui.editor.EditorRouter
import io.matita.app.ui.guide.GuideScreen
import io.matita.app.ui.home.HomeScreen
import io.matita.app.ui.library.LibraryScreen
import io.matita.app.ui.library.TrashScreen
import io.matita.app.ui.nav.PdfToolKind
import io.matita.app.ui.nav.Screen
import io.matita.app.ui.onboarding.OnboardingScreen
import io.matita.app.ui.pdf.PdfToolScreen
import io.matita.app.ui.pdf.SignScreen
import io.matita.app.ui.scan.ScannerScreen
import io.matita.app.ui.settings.SettingsScreen
import io.matita.app.ui.theme.LocalReduceMotion
import io.matita.app.ui.theme.MatitaTheme

class MainActivity : AppCompatActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { vm.lastBackground = SystemClock.elapsedRealtime() }
            override fun onStart(owner: LifecycleOwner) {
                val s = vm.settings.value ?: return
                // Re-lock after 30 s in the background.
                if (s.appLock && SystemClock.elapsedRealtime() - vm.lastBackground > 30_000) vm.locked.value = true
            }
        })

        setContent {
            val settings by vm.settings.collectAsState()
            val s = settings ?: return@setContent // DataStore not read yet: show nothing for a few ms
            LaunchedEffect(Unit) { if (s.appLock) vm.locked.value = true }
            MatitaTheme(s) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    when {
                        !s.onboardingDone -> OnboardingScreen(vm)
                        // Without a screen lock there is nothing to check against: never lock people out of their documents.
                        vm.locked.value -> LockScreen(onUnlock = { authenticate(requireLock = false) { vm.locked.value = false } })
                        else -> AppContent(vm)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Files opened or shared from other apps (WhatsApp, Gmail, file managers...). */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM),
            )
            Intent.ACTION_SEND_MULTIPLE ->
                (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()
            else -> emptyList()
        }
        if (uris.isEmpty()) return
        val refs = uris.map { vm.io.refFor(it) }
        val images = refs.filter { it.format.family == io.matita.engine.format.DocFamily.IMAGE }
        when {
            images.size == refs.size -> vm.go(Screen.PdfTool(PdfToolKind.IMAGES_TO_PDF, refs))
            refs.size > 1 && refs.all { it.format == io.matita.engine.format.DocFormat.PDF } -> vm.go(Screen.PdfTool(PdfToolKind.MERGE, refs))
            else -> vm.openDocument(refs.first())
        }
    }

    /** True when the phone has a PIN, pattern, password or fingerprint lock. */
    fun deviceSecure(): Boolean = getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure == true

    /**
     * Fingerprint/face or the phone's own PIN/pattern. The app never stores a PIN itself.
     * Without a screen lock there is nothing to verify against: when [requireLock] is true
     * the user is told how to set one up; otherwise (unlocking what is already theirs) they go on.
     */
    fun authenticate(requireLock: Boolean = true, onOk: () -> Unit) {
        if (!deviceSecure()) {
            if (requireLock) vm.needScreenLock.value = true else onOk()
            return
        }
        val authenticators = if (Build.VERSION.SDK_INT >= 30)
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        else BiometricManager.Authenticators.BIOMETRIC_WEAK
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.lock_title))
            .setSubtitle(getString(R.string.lock_subtitle))
            .apply {
                if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(authenticators)
                else @Suppress("DEPRECATION") setDeviceCredentialAllowed(true)
            }
            .build()
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
        }).authenticate(info)
    }
}

@Composable
private fun AppContent(vm: AppViewModel) {
    BackHandler(enabled = vm.stack.size > 1) { vm.back() }
    val snack = remember { SnackbarHostState() }
    val msg = vm.message.value
    LaunchedEffect(msg) {
        if (msg != null) { snack.showSnackbar(msg); vm.message.value = null }
    }
    val reduce = LocalReduceMotion.current
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        AnimatedContent(
            targetState = vm.current,
            transitionSpec = { if (reduce) fadeIn(androidx.compose.animation.core.snap()) togetherWith fadeOut(androidx.compose.animation.core.snap()) else fadeIn() togetherWith fadeOut() },
            label = "screen",
        ) { screen ->
            when (screen) {
                Screen.Home -> HomeScreen(vm)
                is Screen.Library -> LibraryScreen(vm, screen)
                is Screen.Trash -> TrashScreen(vm, screen.privateDocs)
                Screen.Settings -> SettingsScreen(vm)
                Screen.About -> AboutScreen(vm)
                is Screen.Editor -> EditorRouter(vm, screen.ref)
                is Screen.PdfTool -> PdfToolScreen(vm, screen)
                is Screen.Sign -> SignScreen(vm, screen.ref, screen.guided)
                is Screen.Scanner -> ScannerScreen(vm, screen.sendAfter)
                is Screen.Ocr -> io.matita.app.ui.ocr.OcrScreen(vm, screen.refs)
                Screen.Guides -> io.matita.app.ui.guide.GuideListScreen(vm)
                is Screen.Guide -> GuideScreen(vm, screen.kind)
            }
        }
        // Above the navigation bar and the keyboard, never under them.
        if (vm.needScreenLock.value) io.matita.app.ui.common.ScreenLockNeededDialog { vm.needScreenLock.value = false }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)))
        io.matita.app.update.AutoUpdateCheck(vm)
    }
}

/** Helper for screens that need the hosting activity. */
val androidx.compose.runtime.ProvidableCompositionLocal<android.content.Context>.activity: MainActivity
    @Composable get() = current as MainActivity

