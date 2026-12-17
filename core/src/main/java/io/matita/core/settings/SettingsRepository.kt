// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.matita.core.profile.Gender
import io.matita.core.profile.ModePolicy
import io.matita.core.profile.Profile
import io.matita.core.profile.UiMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemePref { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val onboardingDone: Boolean = false,
    val mode: UiMode = UiMode.BALANCED,
    /** Multiplier on top of the system font scale. */
    val textScale: Float = 1f,
    val highContrast: Boolean = false,
    val theme: ThemePref = ThemePref.SYSTEM,
    /** null = follow the system "remove animations" setting. */
    val reduceMotion: Boolean? = null,
    val appLock: Boolean = false,
    val autosave: Boolean = true,
    val confirmDestructive: Boolean = true,
    /** Shows the short help line under each big button in simple mode. */
    val showHints: Boolean = true,
    /** Check the release channel for a new version at most once a day. */
    val autoUpdate: Boolean = true,
    val lastUpdateCheck: Long = 0,
    /** Version code the user chose to skip. */
    val skippedVersion: Int = 0,
    /** When the user last saved a backup of their documents (0 = never). */
    val lastBackup: Long = 0,
    /** When the user last answered "Not now" to the backup reminder. */
    val backupNudgeDismissed: Long = 0,
    /** Order of My documents: DATE, NAME, SIZE or TYPE (folders always first). */
    val librarySort: String = "DATE",
    /** Zoom of the text editor's page (pinch or View › Zoom), kept between documents. */
    val docZoom: Float = 1f,
)

private val Context.store: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Profile, settings and local usage counts. Stored in app-private storage;
 * excluded from cloud backup (see backup rules in the app manifest), never sent anywhere.
 */
class SettingsRepository(context: Context) {
    private val ds = context.applicationContext.store

    private object K {
        val onboarding = booleanPreferencesKey("onboarding_done")
        val mode = stringPreferencesKey("mode")
        val textScale = floatPreferencesKey("text_scale")
        val contrast = booleanPreferencesKey("high_contrast")
        val theme = stringPreferencesKey("theme")
        val motion = stringPreferencesKey("reduce_motion")
        val lock = booleanPreferencesKey("app_lock")
        val autosave = booleanPreferencesKey("autosave")
        val confirm = booleanPreferencesKey("confirm_destructive")
        val hints = booleanPreferencesKey("hints")
        val autoUpdate = booleanPreferencesKey("auto_update")
        val lastCheck = androidx.datastore.preferences.core.longPreferencesKey("last_update_check")
        val skipped = intPreferencesKey("skipped_version")
        val lastBackup = androidx.datastore.preferences.core.longPreferencesKey("last_backup")
        val nudge = androidx.datastore.preferences.core.longPreferencesKey("backup_nudge_dismissed")
        val alias = stringPreferencesKey("profile_alias")
        val age = intPreferencesKey("profile_age")
        val gender = stringPreferencesKey("profile_gender")
        val pinned = stringPreferencesKey("pinned_tools")
        val librarySort = stringPreferencesKey("library_sort")
        val docZoom = floatPreferencesKey("doc_zoom")
        const val USE_PREFIX = "use_"
    }

    val settings: Flow<AppSettings> = ds.data.map { p ->
        AppSettings(
            onboardingDone = p[K.onboarding] ?: false,
            mode = p[K.mode]?.let { runCatching { UiMode.valueOf(it) }.getOrNull() } ?: UiMode.BALANCED,
            textScale = p[K.textScale] ?: 1f,
            highContrast = p[K.contrast] ?: false,
            theme = p[K.theme]?.let { runCatching { ThemePref.valueOf(it) }.getOrNull() } ?: ThemePref.SYSTEM,
            reduceMotion = when (p[K.motion]) { "on" -> true; "off" -> false; else -> null },
            appLock = p[K.lock] ?: false,
            autosave = p[K.autosave] ?: true,
            confirmDestructive = p[K.confirm] ?: true,
            showHints = p[K.hints] ?: true,
            autoUpdate = p[K.autoUpdate] ?: true,
            lastUpdateCheck = p[K.lastCheck] ?: 0,
            skippedVersion = p[K.skipped] ?: 0,
            lastBackup = p[K.lastBackup] ?: 0,
            backupNudgeDismissed = p[K.nudge] ?: 0,
            librarySort = p[K.librarySort] ?: "DATE",
            docZoom = p[K.docZoom] ?: 1f,
        )
    }

    val profile: Flow<Profile> = ds.data.map { p ->
        Profile(
            alias = p[K.alias].orEmpty(),
            age = p[K.age],
            gender = p[K.gender]?.let { runCatching { Gender.valueOf(it) }.getOrNull() } ?: Gender.UNSPECIFIED,
        )
    }

    /** Local-only usage counts per tool id, for "frequently used" shortcuts. */
    val usage: Flow<Map<String, Int>> = ds.data.map { p ->
        p.asMap().filterKeys { it.name.startsWith(K.USE_PREFIX) }
            .map { (k, v) -> k.name.removePrefix(K.USE_PREFIX) to (v as? Int ?: 0) }.toMap()
    }

    /** Tools the user pinned as quick shortcuts, in the user's order. */
    val pinnedTools: Flow<List<String>> = ds.data.map { p -> p[K.pinned]?.split(',')?.filter { it.isNotBlank() } ?: emptyList() }

    /**
     * Finishes first-run setup. The mode is chosen silently from the age;
     * [profile] null means the user skipped setup (balanced mode).
     */
    suspend fun completeOnboarding(profile: Profile?, policy: ModePolicy = ModePolicy.DEFAULT) {
        ds.edit { p ->
            if (profile != null) writeProfile(p, profile)
            p[K.mode] = policy.initialMode(profile?.age).name
            p[K.onboarding] = true
        }
    }

    /** Edits the profile. Never changes the interface mode (only the user does that). */
    suspend fun updateProfile(profile: Profile) = ds.edit { writeProfile(it, profile) }

    suspend fun deleteProfile() = ds.edit { p ->
        p.remove(K.alias); p.remove(K.age); p.remove(K.gender)
    }

    private fun writeProfile(p: androidx.datastore.preferences.core.MutablePreferences, profile: Profile) {
        if (profile.alias.isBlank()) p.remove(K.alias) else p[K.alias] = profile.alias.trim().take(40)
        if (profile.age == null) p.remove(K.age) else p[K.age] = profile.age.coerceIn(ModePolicy.MIN_AGE, ModePolicy.MAX_AGE)
        if (profile.gender == Gender.UNSPECIFIED) p.remove(K.gender) else p[K.gender] = profile.gender.name
    }

    suspend fun setMode(mode: UiMode) = ds.edit { it[K.mode] = mode.name }
    suspend fun setTextScale(v: Float) = ds.edit { it[K.textScale] = v.coerceIn(0.85f, 2f) }
    suspend fun setHighContrast(v: Boolean) = ds.edit { it[K.contrast] = v }
    suspend fun setTheme(v: ThemePref) = ds.edit { it[K.theme] = v.name }
    suspend fun setReduceMotion(v: Boolean?) = ds.edit { if (v == null) it.remove(K.motion) else it[K.motion] = if (v) "on" else "off" }
    suspend fun setAppLock(v: Boolean) = ds.edit { it[K.lock] = v }
    suspend fun setAutosave(v: Boolean) = ds.edit { it[K.autosave] = v }
    suspend fun setConfirmDestructive(v: Boolean) = ds.edit { it[K.confirm] = v }
    suspend fun setShowHints(v: Boolean) = ds.edit { it[K.hints] = v }
    suspend fun setAutoUpdate(v: Boolean) = ds.edit { it[K.autoUpdate] = v }
    suspend fun markUpdateChecked(time: Long = System.currentTimeMillis()) = ds.edit { it[K.lastCheck] = time }
    suspend fun skipVersion(code: Int) = ds.edit { it[K.skipped] = code }
    suspend fun markBackup(time: Long = System.currentTimeMillis()) = ds.edit { it[K.lastBackup] = time }
    suspend fun dismissBackupNudge(time: Long = System.currentTimeMillis()) = ds.edit { it[K.nudge] = time }
    suspend fun setLibrarySort(v: String) = ds.edit { it[K.librarySort] = v }
    suspend fun setDocZoom(v: Float) = ds.edit { it[K.docZoom] = v.coerceIn(0.6f, 2.5f) }
    suspend fun setPinned(ids: List<String>) = ds.edit { it[K.pinned] = ids.joinToString(",") }

    suspend fun recordUse(toolId: String) = ds.edit { p ->
        val key = intPreferencesKey(K.USE_PREFIX + toolId)
        p[key] = (p[key] ?: 0) + 1
    }

    suspend fun clearUsage() = ds.edit { p ->
        p.asMap().keys.filter { it.name.startsWith(K.USE_PREFIX) }.forEach { p.remove(it) }
    }

    /** Erases profile, settings and usage: the app starts as on first launch. */
    suspend fun clearAll() = ds.edit { it.clear() }

    suspend fun current(): AppSettings = settings.first()
}
