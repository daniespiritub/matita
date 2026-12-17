package io.matita.engine

import org.apache.poi.openxml4j.util.ZipSecureFile

/**
 * POI refuses files that unzip to more than 100 times their size ("zip bomb"). Real documents
 * made by programs (reports, exported spreadsheets, long repetitive texts) often pass that, and
 * then would not open at all. The guard stays, at 500 times, with a ceiling per part of the file.
 */
object PoiLimits {
    @Volatile private var done = false

    fun ensure() {
        if (done) return
        ZipSecureFile.setMinInflateRatio(0.002)
        // One part of a document may unzip to at most 1 GB: more would not fit in a phone anyway.
        ZipSecureFile.setMaxEntrySize(1L shl 30)
        done = true
    }
}
