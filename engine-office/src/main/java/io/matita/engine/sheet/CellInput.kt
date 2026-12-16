// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.sheet

import java.math.BigDecimal
import java.math.MathContext
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * What a person types into a cell, understood the way a spreadsheet would in their
 * language: "1.234,5" is a number in Spanish, "15/03/2025" a date, "15 %" a percentage,
 * "12,50 €" money, "007" a code that keeps its zeros, "'123" text on purpose.
 */
sealed interface Parsed {
    data object Blank : Parsed
    data class Formula(val text: String) : Parsed
    data class Bool(val value: Boolean) : Parsed
    /** [format] is the Excel number format to apply, or null to keep the cell's own. */
    data class Number(val value: Double, val format: String? = null) : Parsed
    /** Excel serial date/time and the format it should be shown with. */
    data class DateTime(val serial: Double, val format: String) : Parsed
    /** [forced]: typed with a leading apostrophe, which Excel keeps as "quote prefix". */
    data class Text(val value: String, val forced: Boolean = false) : Parsed
}

object CellInput {

    fun parse(raw: String, locale: Locale): Parsed {
        val t = raw.trim()
        if (raw.isEmpty()) return Parsed.Blank
        if (raw.startsWith("'")) return Parsed.Text(raw.substring(1), forced = true)
        if (t.startsWith("=") && t.length > 1) return Parsed.Formula(t.substring(1))
        if (t.isEmpty()) return Parsed.Text(raw)
        when (t.uppercase(locale)) {
            "TRUE", "VERDADERO", "VERO" -> return Parsed.Bool(true)
            "FALSE", "FALSO" -> return Parsed.Bool(false)
        }
        // Percentages: "15%", "15 %", "12,5 %".
        if (t.endsWith("%")) {
            val n = number(t.dropLast(1).trim(), locale)
            if (n != null) return Parsed.Number(n / 100, if (n % 1.0 == 0.0) "0%" else "0.00%")
        }
        // Money with a symbol before or after: "€12", "12,50 €", "$1,200.00".
        val money = Regex("""^([€$£])\s*(.+)$""").find(t)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: Regex("""^(.+?)\s*([€$£])$""").find(t)?.let { it.groupValues[2] to it.groupValues[1] }
        if (money != null) {
            val n = number(money.second, locale)
            if (n != null) return Parsed.Number(n, currencyFormat(money.first))
        }
        number(t, locale)?.let { return Parsed.Number(it) }
        date(t, locale)?.let { return it }
        return Parsed.Text(raw)
    }

    /**
     * A plain number in the person's language, or null. Codes such as "007" or "0034 600…"
     * and numbers longer than a spreadsheet can hold exactly (IDs, card numbers) are not
     * numbers: turning them into one would lose digits.
     */
    fun number(s0: String, locale: Locale): Double? {
        val s = s0.replace(' ', ' ').replace(' ', ' ').trim()
        if (s.isEmpty() || s.none { it.isDigit() }) return null
        val sym = DecimalFormatSymbols.getInstance(locale)
        val dec = sym.decimalSeparator
        val grp = if (sym.groupingSeparator == ' ' || sym.groupingSeparator == ' ') ' ' else sym.groupingSeparator
        val digits = s.count { it.isDigit() }
        if (Regex("""^[+-]?0\d+$""").matches(s)) return null // leading zero: a code, keep it as typed
        if (digits > 15 && Regex("""^[+-]?\d+$""").matches(s)) return null
        val g = Regex.escape(grp.toString()); val d = Regex.escape(dec.toString())
        val normal = when {
            // 1.234 · 1.234.567,89 (es) — 1,234 · 1,234,567.89 (en)
            Regex("""^[+-]?\d{1,3}($g\d{3})+($d\d+)?$""").matches(s) -> s.replace(grp.toString(), "").replace(dec, '.')
            Regex("""^[+-]?\d*$d\d+$|^[+-]?\d+$d?$|^[+-]?\d+$""").matches(s) -> s.replace(dec, '.')
            // Phone keyboards often only offer '.', so "2.5" is accepted as a decimal where ',' is the separator.
            dec == ',' && Regex("""^[+-]?\d*\.\d+$""").matches(s) -> s
            Regex("""^[+-]?\d+([.,]\d+)?[eE][+-]?\d+$""").matches(s) -> s.replace(',', '.')
            else -> return null
        }
        return normal.toDoubleOrNull()
    }

    /** "15/03/2025", "3/15/25" (US), "2025-03-15", "15.03.2025", "14:30", "15/03/2025 9:05". */
    fun date(s: String, locale: Locale): Parsed.DateTime? {
        val parts = s.split(Regex("""\s+"""))
        val timeOnly = parts.size == 1 && time(parts[0]) != null
        if (timeOnly) return Parsed.DateTime(time(parts[0])!!, if (parts[0].count { it == ':' } == 2) "h:mm:ss" else "h:mm")
        val day = dateOnly(parts[0], locale) ?: return null
        val tm = if (parts.size == 2) time(parts[1]) ?: return null else if (parts.size > 2) return null else null
        val serial = serialOf(day.first) + (tm ?: 0.0)
        return Parsed.DateTime(serial, if (tm != null) day.second + " h:mm" else day.second)
    }

    private fun time(s: String): Double? {
        val m = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""").find(s) ?: return null
        val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt(); val sec = m.groupValues[3].ifEmpty { "0" }.toInt()
        if (h > 23 || min > 59 || sec > 59) return null
        return (h * 3600 + min * 60 + sec) / 86400.0
    }

    private fun dateOnly(s: String, locale: Locale): Pair<LocalDate, String>? {
        Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})$""").find(s)?.let { m ->
            return safeDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let { it to "yyyy-mm-dd" }
        }
        val m = Regex("""^(\d{1,2})([/.\-])(\d{1,2})(?:\2(\d{2}|\d{4}))?$""").find(s) ?: return null
        val a = m.groupValues[1].toInt(); val b = m.groupValues[3].toInt()
        val y = m.groupValues[4].let { if (it.isEmpty()) LocalDate.now().year else if (it.length == 2) (if (it.toInt() < 50) 2000 else 1900) + it.toInt() else it.toInt() }
        // Without a year, "1.5" or "1-5" would be read as dates: only '/' may omit it.
        if (m.groupValues[4].isEmpty() && m.groupValues[2] != "/") return null
        val us = monthFirst(locale)
        val (day, month) = if (us) b to a else a to b
        return safeDate(y, month, day)?.let { it to datePattern(locale) }
    }

    private fun safeDate(y: Int, m: Int, d: Int): LocalDate? = runCatching { LocalDate.of(y, m, d) }.getOrNull()

    /**
     * Whether the language writes the month before the day, read from its own short date
     * format: English (US) "3/15/25", but Spanish (US) "15/3/25" and English (UK) "15/03/2025".
     */
    private fun monthFirst(locale: Locale): Boolean {
        val pattern = (java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, locale) as? java.text.SimpleDateFormat)?.toPattern()
            ?: return locale.country == "US" && locale.language == "en"
        val m = pattern.indexOf('M'); val d = pattern.indexOf('d')
        return m in 0 until d
    }

    /** The way dates are written in this language, as an Excel format. */
    fun datePattern(locale: Locale): String = if (monthFirst(locale)) "m/d/yyyy" else "dd/mm/yyyy"

    private val EPOCH = LocalDate.of(1899, 12, 30) // Excel's day zero (with its 1900 leap-year quirk folded in)

    fun serialOf(d: LocalDate): Double = ChronoUnit.DAYS.between(EPOCH, d).toDouble()

    fun dateOf(serial: Double): LocalDateTime {
        val day = Math.floor(serial).toLong()
        val secs = Math.round((serial - day) * 86400)
        return EPOCH.plusDays(day).atTime(LocalTime.ofSecondOfDay(secs.coerceIn(0, 86399)))
    }

    private fun currencyFormat(symbol: String) = when (symbol) {
        "€" -> "#,##0.00\\ \"€\""
        else -> "\"$symbol\"#,##0.00"
    }

    // ------------------------------------------------------------ back to text, for editing

    /**
     * How a stored number is shown for editing, so that typing it back gives the same value:
     * the person's decimal separator, no grouping, no floating-point noise (0.30000000000000004).
     */
    fun numberText(d: Double, locale: Locale): String {
        if (d.isNaN() || d.isInfinite()) return d.toString()
        val big = BigDecimal(d).round(MathContext(15)).stripTrailingZeros()
        // Huge or tiny values stay in scientific notation: written out they would read back as a code.
        val plain = if (kotlin.math.abs(d) >= 1e15 || (d != 0.0 && kotlin.math.abs(d) < 1e-9)) big.toString() else big.toPlainString()
        val dec = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return if (dec == '.') plain else plain.replace('.', dec)
    }

    fun percentText(d: Double, locale: Locale): String = numberText(d * 100, locale) + "%"

    /** A date (and time, when it has one) written so that [parse] reads it back the same. */
    fun dateText(serial: Double, locale: Locale, timeOnly: Boolean = false): String {
        val dt = dateOf(serial)
        val time = if (dt.second != 0) "%d:%02d:%02d".format(dt.hour, dt.minute, dt.second) else "%d:%02d".format(dt.hour, dt.minute)
        if (timeOnly) return time
        val date = if (monthFirst(locale)) "${dt.monthValue}/${dt.dayOfMonth}/${dt.year}" else "%02d/%02d/%d".format(dt.dayOfMonth, dt.monthValue, dt.year)
        return if (serial % 1.0 != 0.0) "$date $time" else date
    }
}
