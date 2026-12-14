// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.core.profile

enum class Gender { MALE, FEMALE, UNSPECIFIED }

/** How tools are presented. All modes reach the same engines and capabilities. */
enum class UiMode { SIMPLE, BALANCED, ADVANCED }

/** Stored only on the device. Every field is optional. */
data class Profile(
    val alias: String = "",
    val age: Int? = null,
    val gender: Gender = Gender.UNSPECIFIED,
) {
    val isEmpty: Boolean get() = alias.isBlank() && age == null && gender == Gender.UNSPECIFIED
}

/**
 * Picks the *initial* interface mode from the age the user typed.
 * Age says nothing about real ability: this only sets a starting point, the
 * user can switch freely in Settings, and the app never changes the mode on
 * its own afterwards. The ranges are configurable defaults to be validated
 * with usability testing (see docs/03-arquitectura.md).
 */
data class ModePolicy(
    val childMax: Int = 12,
    val adultMax: Int = 49,
    val balancedMax: Int = 64,
) {
    fun initialMode(age: Int?): UiMode = when {
        age == null -> UiMode.BALANCED
        age <= childMax -> UiMode.SIMPLE
        age <= adultMax -> UiMode.ADVANCED
        age <= balancedMax -> UiMode.BALANCED
        else -> UiMode.SIMPLE
    }

    companion object {
        const val MIN_AGE = 5
        const val MAX_AGE = 110
        val DEFAULT = ModePolicy()
    }
}
