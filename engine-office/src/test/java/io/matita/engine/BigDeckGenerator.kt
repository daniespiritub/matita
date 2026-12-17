// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine

import io.matita.engine.slides.Box
import io.matita.engine.slides.NewSlideLayout
import io.matita.engine.slides.SlidesSession
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Not a check: writes a heavy presentation (150 slides, each with a photo-sized picture) used to
 * measure the editor on a phone. Runs only with MATITA_BIGDECK=<output file>.
 */
class BigDeckGenerator {
    @Test fun generate() {
        val path = System.getenv("MATITA_BIGDECK")
        assumeTrue(path != null)
        // Photos made beforehand (Android's test classpath has no image encoder): MATITA_BIGDECK_PHOTOS/fNNN.jpg
        val photos = java.io.File(System.getenv("MATITA_BIGDECK_PHOTOS") ?: return)
        fun photo(i: Int): ByteArray = java.io.File(photos, "f%03d.jpg".format(i)).readBytes()
        SlidesSession.createNew("Presentación grande", "150 diapositivas con fotos").use { s ->
            for (i in 1..149) {
                val k = s.addSlide(NewSlideLayout.TITLE_AND_CONTENT)
                s.slide(k).shapes.firstOrNull()?.let { s.setText(k, it.id, "Diapositiva ${i + 1}") }
                s.addPicture(k, photo(i), false, Box(4_000_000, 1_600_000, 4_800_000, 3_600_000))
            }
            java.io.File(path).outputStream().use { s.save(it) }
        }
    }
}
