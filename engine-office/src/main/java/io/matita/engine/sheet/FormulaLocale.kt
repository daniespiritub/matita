// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.sheet

import java.text.DecimalFormatSymbols
import java.util.Locale

/** A function offered in the picker and in the formula bar's suggestions. */
data class FunctionInfo(val en: String, val es: String, val it: String, val argsEn: String) {
    fun name(locale: Locale) = when (locale.language) { "es" -> es; "it" -> it; else -> en }
}

/**
 * Formulas written the way a Spanish or Italian spreadsheet writes them:
 * "=SUMA(A1:A3;2,5)" or "=SOMMA(A1:A3;2,5)". The engine only understands the English
 * form ("=SUM(A1:A3,2.5)"), so formulas are translated on the way in and back on
 * the way out. English names are always accepted too.
 *
 * Where the decimal separator is a comma, arguments are separated by ';' (as Excel
 * does in those languages); where it is a point, by ','.
 */
object FormulaLocale {

    val FUNCTIONS = listOf(
        FunctionInfo("SUM", "SUMA", "SOMMA", "number1, [number2], …"),
        FunctionInfo("AVERAGE", "PROMEDIO", "MEDIA", "number1, [number2], …"),
        FunctionInfo("MIN", "MIN", "MIN", "number1, [number2], …"),
        FunctionInfo("MAX", "MAX", "MAX", "number1, [number2], …"),
        FunctionInfo("COUNT", "CONTAR", "CONTA.NUMERI", "value1, [value2], …"),
        FunctionInfo("COUNTA", "CONTARA", "CONTA.VALORI", "value1, [value2], …"),
        FunctionInfo("COUNTBLANK", "CONTAR.BLANCO", "CONTA.VUOTE", "range"),
        FunctionInfo("IF", "SI", "SE", "test, value_if_true, [value_if_false]"),
        FunctionInfo("IFERROR", "SI.ERROR", "SE.ERRORE", "value, value_if_error"),
        FunctionInfo("AND", "Y", "E", "test1, [test2], …"),
        FunctionInfo("OR", "O", "O", "test1, [test2], …"),
        FunctionInfo("NOT", "NO", "NON", "test"),
        FunctionInfo("ROUND", "REDONDEAR", "ARROTONDA", "number, digits"),
        FunctionInfo("ROUNDUP", "REDONDEAR.MAS", "ARROTONDA.PER.ECC", "number, digits"),
        FunctionInfo("ROUNDDOWN", "REDONDEAR.MENOS", "ARROTONDA.PER.DIF", "number, digits"),
        FunctionInfo("SUMIF", "SUMAR.SI", "SOMMA.SE", "range, criteria, [sum_range]"),
        FunctionInfo("SUMIFS", "SUMAR.SI.CONJUNTO", "SOMMA.PIÙ.SE", "sum_range, range1, criteria1, …"),
        FunctionInfo("COUNTIF", "CONTAR.SI", "CONTA.SE", "range, criteria"),
        FunctionInfo("COUNTIFS", "CONTAR.SI.CONJUNTO", "CONTA.PIÙ.SE", "range1, criteria1, …"),
        FunctionInfo("AVERAGEIF", "PROMEDIO.SI", "MEDIA.SE", "range, criteria, [average_range]"),
        FunctionInfo("VLOOKUP", "BUSCARV", "CERCA.VERT", "value, table, column, [approximate]"),
        FunctionInfo("HLOOKUP", "BUSCARH", "CERCA.ORIZZ", "value, table, row, [approximate]"),
        FunctionInfo("INDEX", "INDICE", "INDICE", "range, row, [column]"),
        FunctionInfo("MATCH", "COINCIDIR", "CONFRONTA", "value, range, [type]"),
        FunctionInfo("TODAY", "HOY", "OGGI", ""),
        FunctionInfo("NOW", "AHORA", "ADESSO", ""),
        FunctionInfo("DATE", "FECHA", "DATA", "year, month, day"),
        FunctionInfo("YEAR", "AÑO", "ANNO", "date"),
        FunctionInfo("MONTH", "MES", "MESE", "date"),
        FunctionInfo("DAY", "DIA", "GIORNO", "date"),
        FunctionInfo("WEEKDAY", "DIASEM", "GIORNO.SETTIMANA", "date, [type]"),
        FunctionInfo("DATEDIF", "SIFECHA", "DATA.DIFF", "start, end, unit"),
        FunctionInfo("CONCATENATE", "CONCATENAR", "CONCATENA", "text1, [text2], …"),
        FunctionInfo("LEN", "LARGO", "LUNGHEZZA", "text"),
        FunctionInfo("UPPER", "MAYUSC", "MAIUSC", "text"),
        FunctionInfo("LOWER", "MINUSC", "MINUSC", "text"),
        FunctionInfo("PROPER", "NOMPROPIO", "MAIUSC.INIZ", "text"),
        FunctionInfo("TRIM", "ESPACIOS", "ANNULLA.SPAZI", "text"),
        FunctionInfo("LEFT", "IZQUIERDA", "SINISTRA", "text, [count]"),
        FunctionInfo("RIGHT", "DERECHA", "DESTRA", "text, [count]"),
        FunctionInfo("MID", "EXTRAE", "STRINGA.ESTRAI", "text, start, count"),
        FunctionInfo("TEXT", "TEXTO", "TESTO", "value, format"),
        FunctionInfo("VALUE", "VALOR", "VALORE", "text"),
        FunctionInfo("ABS", "ABS", "ASS", "number"),
        FunctionInfo("SQRT", "RAIZ", "RADQ", "number"),
        FunctionInfo("POWER", "POTENCIA", "POTENZA", "number, power"),
        FunctionInfo("MOD", "RESIDUO", "RESTO", "number, divisor"),
        FunctionInfo("INT", "ENTERO", "INT", "number"),
        FunctionInfo("PRODUCT", "PRODUCTO", "PRODOTTO", "number1, [number2], …"),
        FunctionInfo("MEDIAN", "MEDIANA", "MEDIANA", "number1, [number2], …"),
        FunctionInfo("PMT", "PAGO", "RATA", "rate, periods, present_value"),
        FunctionInfo("ISBLANK", "ESBLANCO", "VAL.VUOTO", "value"),
        FunctionInfo("ISNUMBER", "ESNUMERO", "VAL.NUMERO", "value"),
        FunctionInfo("RAND", "ALEATORIO", "CASUALE", ""),
    )
    private val CONSTANTS = listOf(Triple("TRUE", "VERDADERO", "VERO"), Triple("FALSE", "FALSO", "FALSO"))

    private fun fold(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").uppercase(Locale.ROOT)

    private val toEnglish: Map<String, String> = buildMap {
        FUNCTIONS.forEach { f -> put(fold(f.es), f.en); put(fold(f.it), f.en); put(f.en, f.en) }
        CONSTANTS.forEach { (en, es, it) -> put(fold(es), en); put(fold(it), en) }
    }

    /** Where ',' is the decimal mark, arguments are separated by ';'. */
    fun commaDecimal(locale: Locale) = DecimalFormatSymbols.getInstance(locale).decimalSeparator == ','

    /** The engine's (English) formula for what the person typed, without the leading '='. */
    fun toEngine(f: String, locale: Locale): String = translate(f, locale, toEngine = true)

    /** The formula as the person should see it, without the leading '='. */
    fun fromEngine(f: String, locale: Locale): String = translate(f, locale, toEngine = false)

    private fun translate(f: String, locale: Locale, toEngine: Boolean): String {
        val comma = commaDecimal(locale)
        val out = StringBuilder()
        var i = 0
        while (i < f.length) {
            val ch = f[i]
            when {
                ch == '"' || ch == '\'' -> { // text and quoted sheet names are copied untouched
                    val end = run {
                        var j = i + 1
                        while (j < f.length) { if (f[j] == ch) { if (j + 1 < f.length && f[j + 1] == ch) j += 2 else break } else j++ }
                        j
                    }
                    out.append(f, i, (end + 1).coerceAtMost(f.length)); i = end + 1
                }
                ch.isLetter() || ch == '_' -> {
                    var j = i
                    while (j < f.length && (f[j].isLetterOrDigit() || f[j] == '_' || f[j] == '.' || f[j] == '$')) j++
                    val word = f.substring(i, j)
                    var k = j; while (k < f.length && f[k] == ' ') k++
                    val call = k < f.length && f[k] == '('
                    out.append(if (call || fold(word) in setOf("TRUE", "FALSE", "VERDADERO", "FALSO", "VERO")) rename(word, locale, toEngine) else word)
                    i = j
                }
                ch.isDigit() -> { // a number: its decimal mark follows the language
                    var j = i
                    while (j < f.length && (f[j].isDigit() || f[j] == '.' || f[j] == ',' || ((f[j] == 'E' || f[j] == 'e') && j + 1 < f.length && (f[j + 1].isDigit() || f[j + 1] == '-' || f[j + 1] == '+')) ||
                            ((f[j] == '-' || f[j] == '+') && j > i && (f[j - 1] == 'E' || f[j - 1] == 'e')))) {
                        // In English a ',' after a number separates arguments; in Spanish it is the decimal mark (only when a digit follows).
                        if (f[j] == ',' && (!comma || !toEngine || j + 1 >= f.length || !f[j + 1].isDigit())) break
                        if (f[j] == '.' && comma && toEngine && (j + 1 >= f.length || !f[j + 1].isDigit())) break
                        j++
                    }
                    val num = f.substring(i, j)
                    out.append(if (!comma) num else if (toEngine) num.replace(',', '.') else num.replace('.', ','))
                    i = j
                }
                comma && toEngine && ch == ';' -> { out.append(','); i++ }
                comma && !toEngine && ch == ',' -> { out.append(';'); i++ }
                else -> { out.append(ch); i++ }
            }
        }
        return out.toString()
    }

    private fun rename(word: String, locale: Locale, toEngine: Boolean): String {
        val en = toEnglish[fold(word)] ?: return word
        if (toEngine) return en
        FUNCTIONS.firstOrNull { it.en == en }?.let { return it.name(locale) }
        CONSTANTS.firstOrNull { it.first == en }?.let { (e, es, it2) -> return when (locale.language) { "es" -> es; "it" -> it2; else -> e } }
        return word
    }

    /** Functions whose local or English name starts with [prefix] (for the suggestions while typing). */
    fun matching(prefix: String, locale: Locale): List<FunctionInfo> {
        if (prefix.isEmpty()) return emptyList()
        val p = fold(prefix)
        return FUNCTIONS.filter { fold(it.name(locale)).startsWith(p) || it.en.startsWith(p) }.take(6)
    }

    /** "SUMA(número1; [número2]; …)" style help for a function, with the language's separator. */
    fun signature(f: FunctionInfo, locale: Locale): String {
        val words = ARGS[locale.language]
        val args = if (words == null) f.argsEn else Regex("[a-z_]+").replace(f.argsEn) { m -> words[m.value] ?: m.value }
        return f.name(locale) + "(" + (if (commaDecimal(locale)) args.replace(", ", "; ") else args) + ")"
    }

    private val ARGS = mapOf(
        "es" to mapOf("number" to "número", "value" to "valor", "test" to "condición", "value_if_true" to "si_verdadero", "value_if_false" to "si_falso",
            "value_if_error" to "si_error", "digits" to "decimales", "range" to "rango", "criteria" to "criterio", "sum_range" to "rango_suma",
            "average_range" to "rango_promedio", "table" to "tabla", "column" to "columna", "row" to "fila", "approximate" to "aproximado", "type" to "tipo",
            "year" to "año", "month" to "mes", "day" to "día", "date" to "fecha", "start" to "inicio", "end" to "fin", "unit" to "unidad",
            "text" to "texto", "count" to "cantidad", "format" to "formato", "power" to "potencia", "divisor" to "divisor", "rate" to "tasa",
            "periods" to "periodos", "present_value" to "valor_actual"),
        "it" to mapOf("number" to "numero", "value" to "valore", "test" to "condizione", "value_if_true" to "se_vero", "value_if_false" to "se_falso",
            "value_if_error" to "se_errore", "digits" to "cifre", "range" to "intervallo", "criteria" to "criterio", "sum_range" to "int_somma",
            "average_range" to "int_media", "table" to "tabella", "column" to "colonna", "row" to "riga", "approximate" to "approssimato", "type" to "tipo",
            "year" to "anno", "month" to "mese", "day" to "giorno", "date" to "data", "start" to "inizio", "end" to "fine", "unit" to "unità",
            "text" to "testo", "count" to "quanti", "format" to "formato", "power" to "potenza", "divisor" to "divisore", "rate" to "tasso",
            "periods" to "periodi", "present_value" to "val_attuale"),
    )
}
