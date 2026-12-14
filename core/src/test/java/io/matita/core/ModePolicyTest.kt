// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.core

import io.matita.core.profile.ModePolicy
import io.matita.core.profile.UiMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ModePolicyTest {
    private val p = ModePolicy.DEFAULT

    @Test fun boundaries() {
        assertEquals(UiMode.SIMPLE, p.initialMode(5))
        assertEquals(UiMode.SIMPLE, p.initialMode(12))
        assertEquals(UiMode.ADVANCED, p.initialMode(13))
        assertEquals(UiMode.ADVANCED, p.initialMode(49))
        assertEquals(UiMode.BALANCED, p.initialMode(50))
        assertEquals(UiMode.BALANCED, p.initialMode(64))
        assertEquals(UiMode.SIMPLE, p.initialMode(65))
        assertEquals(UiMode.SIMPLE, p.initialMode(110))
    }

    @Test fun skippedIsBalanced() = assertEquals(UiMode.BALANCED, p.initialMode(null))

    @Test fun configurable() = assertEquals(UiMode.ADVANCED, ModePolicy(adultMax = 70).initialMode(68))
}
