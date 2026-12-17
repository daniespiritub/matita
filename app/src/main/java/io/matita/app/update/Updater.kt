// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import io.matita.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext

/** A newer version announced by the update channel. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val notes: String,
    val url: String,
    val sha256: String,
    val size: Long,
)

class UpdateException(val reason: Reason) : Exception(reason.name) {
    enum class Reason { NETWORK, BAD_MANIFEST, CHECKSUM, NOT_SAME_APP, NOT_NEWER, INSTALL_FAILED }
}

/**
 * Self-update from the project's public release channel.
 *
 * Privacy: one plain GET of a static JSON file (no identifiers, cookies or
 * analytics are sent) at most once a day, only when enabled in Settings.
 *
 * Safety: the downloaded APK must match the SHA-256 in the manifest, have
 * this app's package name, a higher version code and the SAME signing
 * certificate as the installed app; Android itself also refuses an update
 * signed by another key. Installation always shows the system confirmation.
 *
 * Manifest (update.json):
 * {"versionCode":2,"versionName":"0.1.1","notes":{"es":"…","en":"…","it":"…"},
 *  "apks":{"arm64-v8a":{"url":"…","sha256":"…","size":123},"universal":{…}}}
 */
object Updater {
    val enabled: Boolean get() = BuildConfig.UPDATE_URL.isNotEmpty()
    private const val TIMEOUT_MS = 15_000

    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext null
        val json = try {
            http(BuildConfig.UPDATE_URL).use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (e: IOException) {
            throw UpdateException(UpdateException.Reason.NETWORK)
        }
        val info = try { parse(JSONObject(json)) } catch (e: Exception) { throw UpdateException(UpdateException.Reason.BAD_MANIFEST) }
        info?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
    }

    /** Plain GET without cookies or identifying headers beyond the default user agent. */
    private fun http(url: String): java.io.InputStream {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS; readTimeout = TIMEOUT_MS; instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("Accept", "application/json")
        }
        if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
        return c.inputStream
    }

    internal fun parse(o: JSONObject): UpdateInfo? {
        val apks = o.getJSONObject("apks")
        // Most specific package for this phone first, the universal one as fallback.
        val key = (Build.SUPPORTED_ABIS.toList() + "universal").firstOrNull { apks.has(it) } ?: return null
        val a = apks.getJSONObject(key)
        val notes = o.optJSONObject("notes")
        val lang = Locale.getDefault().language
        val url = a.getString("url")
        // Only HTTPS (or the loopback test server in debug builds) is accepted.
        require(url.startsWith("https://") || (BuildConfig.DEBUG && url.startsWith("http://127.0.0.1")))
        return UpdateInfo(
            versionCode = o.getInt("versionCode"),
            versionName = o.getString("versionName"),
            notes = notes?.optString(lang)?.ifEmpty { null } ?: notes?.optString("en").orEmpty(),
            url = url,
            sha256 = a.getString("sha256").lowercase(),
            size = a.optLong("size", -1),
        )
    }

    /** Downloads to private cache, verifying checksum and signer. Cancellable. */
    suspend fun download(ctx: Context, info: UpdateInfo, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "update-${info.versionCode}.apk")
        val md = MessageDigest.getInstance("SHA-256")
        try {
            val conn = (URL(info.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS; readTimeout = TIMEOUT_MS; instanceFollowRedirects = true
            }
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.size
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024); var done = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); md.update(buf, 0, n); done += n
                        if (total > 0) progress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        } catch (e: IOException) {
            file.delete(); throw UpdateException(UpdateException.Reason.NETWORK)
        }
        val hash = md.digest().joinToString("") { "%02x".format(it) }
        if (hash != info.sha256) { file.delete(); throw UpdateException(UpdateException.Reason.CHECKSUM) }
        verifySameApp(ctx, file)
        file
    }

    private fun verifySameApp(ctx: Context, apk: File) {
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(apk.path, flags) ?: throw UpdateException(UpdateException.Reason.NOT_SAME_APP)
        val installed = pm.getPackageInfo(ctx.packageName, flags)
        if (archive.packageName != ctx.packageName) { apk.delete(); throw UpdateException(UpdateException.Reason.NOT_SAME_APP) }
        if (versionCode(archive) <= versionCode(installed)) { apk.delete(); throw UpdateException(UpdateException.Reason.NOT_NEWER) }
        // Android 9–12 often return no signing info for a downloaded APK; then read the old field,
        // and if it is still empty let Android decide: it refuses an update signed by someone else anyway.
        var fromApk = signers(archive)
        if (fromApk.isEmpty() && Build.VERSION.SDK_INT in 28..32) {
            @Suppress("DEPRECATION")
            fromApk = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES)?.signatures?.map { sig ->
                MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }.orEmpty().toSet()
        }
        if (fromApk.isNotEmpty() && fromApk != signers(installed)) { apk.delete(); throw UpdateException(UpdateException.Reason.NOT_SAME_APP) }
    }

    private fun versionCode(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()

    private fun signers(p: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners?.toList().orEmpty() else @Suppress("DEPRECATION") p.signatures?.toList().orEmpty()
        return sigs.map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    /** Whether Android lets this app install packages; if not, [installPermissionIntent] explains how. */
    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(ctx: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))

    /** Hands the verified APK to Android's package installer (the system asks the user to confirm). */
    fun install(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; session.fsync(out) }
            val intent = Intent(ctx, InstallReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(ctx, id, intent, flags).intentSender)
        }
    }
}

/** Receives the installer status and shows the system confirmation screen when needed. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { context.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> File(context.cacheDir, "updates").deleteRecursively()
            PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateState.installResult = InstallResult.CANCELLED
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                android.util.Log.w("Matita", "update install failed: $msg")
                // Certified Android devices may refuse installs from apps of developers not
                // registered with Google's developer verification ("Install not allowed").
                UpdateState.installResult = if (msg.contains("VERIFICATION", true) || msg.contains("not allowed", true))
                    InstallResult.BLOCKED_BY_SYSTEM else InstallResult.FAILED
            }
        }
    }
}
