// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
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
                val away = SystemClock.elapsedRealtime() - vm.lastBackground > 30_000
                if (s.appLock && away) vm.locked.value = true
                // Protected documents on screen: after a while away, unlocking is needed again to see them.
                else if (away && vm.stack.any { isProtected(it) } && deviceSecure()) vm.locked.value = true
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

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val code = event.keyCode
        if (code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN || code == android.view.KeyEvent.KEYCODE_VOLUME_UP) {
            val h = vm.volumeKeys
            if (h != null) {
                if (event.action == android.view.KeyEvent.ACTION_DOWN) h(code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Files opened or shared from other apps (WhatsApp, Gmail, file managers...). */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        // Text shared from another app (a note, a message, a web page): a new document with it.
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true && !intent.hasExtra(Intent.EXTRA_STREAM)) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            lifecycleScope.launch { runCatching { newDocumentFromText(text, subject) }.onFailure { vm.say(io.matita.app.ui.common.friendlyError(this@MainActivity, it)) } }
            return
        }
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
        lifecycleScope.launch {
            var copied = false
            val refs = uris.map { u ->
                vm.io.persist(u, write = true)
                // Some apps share an address with no file name ("…/media/19462"): the type they send says what it is.
                val r0 = vm.io.refFor(u).let { r ->
                    val sent = intent.type?.takeIf { it.contains('/') && !it.endsWith("/*") }
                    if (r.format == io.matita.engine.format.DocFormat.UNKNOWN && sent != null) r.copy(mime = sent) else r
                }
                // Photos only pass through (they become a PDF); documents are kept so they reopen later.
                if (vm.io.hasLastingAccess(u) || r0.format.family == io.matita.engine.format.DocFamily.IMAGE) r0
                else runCatching { vm.io.keepReceived(u, getString(R.string.received_folder)).also { copied = true } }.getOrElse { vm.io.refFor(u) }
            }
            if (copied) vm.say(getString(R.string.received_copied))
            openShared(refs)
        }
    }

    private fun openShared(refs: List<io.matita.app.data.DocRef>) {
        val images = refs.filter { it.format.family == io.matita.engine.format.DocFamily.IMAGE }
        when {
            // Photos: scan them (crop and clean up), put them in a PDF as they are, or read their text.
            images.size == refs.size -> vm.sharedImages.value = refs
            refs.size > 1 && refs.all { it.format == io.matita.engine.format.DocFormat.PDF } -> vm.go(Screen.PdfTool(PdfToolKind.MERGE, refs))
            else -> vm.openDocument(refs.first())
        }
    }

    private suspend fun newDocumentFromText(text: String, subject: String?) {
        val first = (subject?.takeIf { it.isNotBlank() } ?: text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()).trim().take(40)
        val name = (first.ifBlank { getString(R.string.default_doc_name) }) + ".docx"
        val e = vm.library.createFile("", name) { out ->
            io.matita.engine.word.WordSession.createNew().use { s ->
                val c = s.read()
                val paras = text.replace("\r\n", "\n").split('\n').map { io.matita.engine.word.WordParagraph(-1, listOf(io.matita.engine.word.TextRun(it))) }
                s.apply(c.copy(blocks = c.blocks.map { b -> if (b is io.matita.engine.word.WordBlock.Text) io.matita.engine.word.WordBlock.Text(paras) else b }))
                s.save(out)
            }
        }
        vm.openDocument(io.matita.app.data.DocRef(e.uri, e.name))
    }

    private fun isProtected(sc: Screen) = when (sc) {
        is Screen.Library -> sc.privateDocs
        is Screen.Trash -> sc.privateDocs
        is Screen.Editor -> sc.ref.isPrivate
        else -> false
    }

    /** Protected documents never appear in the recent-apps preview or in screenshots. */
    fun updateSecureFlag() {
        if (vm.stack.any { isProtected(it) }) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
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
    val activity = androidx.compose.ui.platform.LocalContext.current as MainActivity
    LaunchedEffect(vm.stack.toList()) { activity.updateSecureFlag() }
    BackHandler(enabled = vm.stack.size > 1) { vm.back() }
    val snack = remember { SnackbarHostState() }
    val msg = vm.message.value
    LaunchedEffect(msg) {
        if (msg != null) {
            val act = vm.messageAction.value
            val r = snack.showSnackbar(msg, actionLabel = act?.first, withDismissAction = act != null,
                duration = if (act != null) androidx.compose.material3.SnackbarDuration.Long else androidx.compose.material3.SnackbarDuration.Short)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) act?.second?.invoke()
            vm.message.value = null; vm.messageAction.value = null
        }
    }
    val reduce = LocalReduceMotion.current
    // Each screen in the back stack keeps its own state (search, filter, scroll position), so going
    // back returns you exactly where you were; a screen that is closed forgets it.
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val keys = vm.stack.mapIndexed { i, sc -> "$i:$sc" }
    val known = remember { mutableSetOf<String>() }
    LaunchedEffect(keys) { (known - keys.toSet()).forEach { holder.removeState(it) }; known.retainAll(keys.toSet()); known.addAll(keys) }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        AnimatedContent(
            targetState = vm.current,
            transitionSpec = { if (reduce) fadeIn(androidx.compose.animation.core.snap()) togetherWith fadeOut(androidx.compose.animation.core.snap()) else fadeIn() togetherWith fadeOut() },
            label = "screen",
        ) { screen ->
          holder.SaveableStateProvider("${vm.stack.lastIndexOf(screen).coerceAtLeast(0)}:$screen") {
            when (screen) {
                Screen.Home -> HomeScreen(vm)
                is Screen.Library -> LibraryScreen(vm, screen)
                is Screen.Trash -> TrashScreen(vm, screen.privateDocs)
                Screen.Settings -> SettingsScreen(vm)
                Screen.About -> AboutScreen(vm)
                is Screen.Editor -> EditorRouter(vm, screen.ref, screen.page)
                is Screen.PdfTool -> PdfToolScreen(vm, screen)
                is Screen.Sign -> SignScreen(vm, screen.ref, screen.guided)
                is Screen.Scanner -> ScannerScreen(vm, screen.sendAfter, screen.images)
                is Screen.Ocr -> io.matita.app.ui.ocr.OcrScreen(vm, screen.refs)
                is Screen.Templates -> io.matita.app.ui.home.TemplateGalleryScreen(vm, screen.family)
                Screen.MyData -> io.matita.app.ui.settings.MyDataScreen(vm)
                Screen.Guides -> io.matita.app.ui.guide.GuideListScreen(vm)
                is Screen.Guide -> GuideScreen(vm, screen.kind)
            }
          }
        }
        // Above the navigation bar and the keyboard, never under them.
        if (vm.needScreenLock.value) io.matita.app.ui.common.ScreenLockNeededDialog { vm.needScreenLock.value = false }
        vm.sharedImages.value?.let { imgs ->
            io.matita.app.ui.common.SharedImagesDialog(imgs.size, onDismiss = { vm.sharedImages.value = null }) { choice ->
                vm.sharedImages.value = null
                when (choice) {
                    0 -> vm.go(Screen.Scanner(images = imgs))
                    1 -> vm.go(Screen.PdfTool(PdfToolKind.IMAGES_TO_PDF, imgs))
                    else -> vm.go(Screen.Ocr(imgs))
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)))
        io.matita.app.update.AutoUpdateCheck(vm)
    }
}

/** Helper for screens that need the hosting activity. */
val androidx.compose.runtime.ProvidableCompositionLocal<android.content.Context>.activity: MainActivity
    @Composable get() = current as MainActivity

