// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.templates

import io.matita.engine.word.Align
import io.matita.engine.word.ListKind
import io.matita.engine.word.RunStyle
import io.matita.engine.word.TextRun
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordParagraph
import io.matita.engine.word.WordSession
import io.matita.engine.sheet.SheetSession
import org.apache.poi.ss.usermodel.BorderStyle
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.ss.usermodel.VerticalAlignment
import org.apache.poi.ss.util.CellRangeAddress
import org.apache.poi.ss.util.CellRangeAddressList
import org.apache.poi.xssf.usermodel.XSSFCellStyle
import org.apache.poi.xssf.usermodel.XSSFColor
import org.apache.poi.xssf.usermodel.XSSFFont
import org.apache.poi.xssf.usermodel.XSSFSheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Matita's own starting documents, made by its engines (no downloads, no internet): real Word and
 * Excel files with example text in the person's language, ready to be written over. Sheets do
 * their sums with formulas, so they keep working in Excel too.
 */
object Templates {
    enum class Family { TEXT, SHEET }

    enum class Id(val family: Family) {
        LETTER(Family.TEXT), RESUME(Family.TEXT), REPORT(Family.TEXT), MINUTES(Family.TEXT),
        INVOICE(Family.SHEET), BUDGET(Family.SHEET), TIMETABLE(Family.SHEET), TASKS(Family.SHEET),
    }

    /** Builds template [id] with its example text in [locale]'s language (Spanish, Italian, otherwise English). */
    fun build(id: Id, locale: Locale = Locale.getDefault()): ByteArray {
        val t = Text(locale)
        return when (id.family) {
            Family.TEXT -> text(id, t)
            Family.SHEET -> sheet(id, t, locale)
        }
    }

    // ------------------------------------------------------------------ text documents

    private const val INK = 0x1F2A5C
    private const val ACCENT = 0x3451D1
    private const val GREY = 0x5F6368

    private fun run(s: String, bold: Boolean = false, italic: Boolean = false, size: Float? = null, color: Int? = null) =
        TextRun(s, RunStyle(bold = bold, italic = italic, sizePt = size, color = color))

    private fun p(vararg runs: TextRun, align: Align = Align.START, style: String? = null, level: Int = 0) =
        WordParagraph(-1, runs.toList(), align, styleId = style, headingLevel = level)

    private fun p(s: String, align: Align = Align.START) = p(run(s), align = align)
    private fun blank() = p(run(""))
    private fun h1(s: String) = p(run(s, color = ACCENT), style = "Heading1", level = 1)
    private fun h2(s: String) = p(run(s, color = INK), style = "Heading2", level = 2)
    private fun bullet(s: String, kind: ListKind = ListKind.BULLET, list: Int = -1) =
        WordParagraph(-1, listOf(run(s)), isList = true, listKind = kind, listId = list)

    private fun text(id: Id, t: Text): ByteArray {
        val paras: List<WordParagraph> = when (id) {
            Id.LETTER -> listOf(
                p(run(t["your_name"], bold = true, size = 16f, color = INK)),
                p(run(t["address"], color = GREY, size = 10f)),
                p(run(t["contact"], color = GREY, size = 10f)),
                blank(),
                p(t["letter_place_date"], Align.END),
                blank(),
                p(run(t["recipient"], bold = true)),
                p(t["recipient_org"]),
                p(t["recipient_address"]),
                blank(),
                p(run(t["subject_label"] + " ", bold = true), run(t["subject"])),
                blank(),
                p(t["salutation"]),
                p(t["letter_body1"], Align.JUSTIFY),
                p(t["letter_body2"], Align.JUSTIFY),
                p(t["closing"]),
                blank(), blank(),
                p(run(t["your_name"], bold = true)),
            )
            Id.RESUME -> listOf(
                p(run(t["your_name"], bold = true, size = 26f, color = INK)),
                p(run(t["role"], size = 13f, color = ACCENT)),
                p(run(t["contact_full"], size = 10f, color = GREY)),
                h1(t["profile"]),
                p(t["profile_text"], Align.JUSTIFY),
                h1(t["experience"]),
                p(run(t["job1"], bold = true)), p(run(t["job1_where"], italic = true, color = GREY, size = 10f)),
                bullet(t["job1_a"], list = -1), bullet(t["job1_b"], list = -1),
                p(run(t["job2"], bold = true)), p(run(t["job2_where"], italic = true, color = GREY, size = 10f)),
                bullet(t["job2_a"], list = -2),
                h1(t["education"]),
                p(run(t["degree"], bold = true)), p(run(t["degree_where"], italic = true, color = GREY, size = 10f)),
                h1(t["skills"]),
                bullet(t["skill1"], list = -3), bullet(t["skill2"], list = -3), bullet(t["skill3"], list = -3),
                h1(t["languages"]),
                p(t["languages_text"]),
            )
            Id.REPORT -> listOf(
                p(run(t["report_title"], color = INK), style = "Title", level = 1),
                p(run(t["report_subtitle"], size = 13f, color = GREY)),
                p(run(t["report_by"], size = 10f, color = GREY)),
                h1(t["introduction"]),
                p(t["intro_text"], Align.JUSTIFY),
                h1(t["development"]),
                h2(t["part1"]),
                p(t["part_text"], Align.JUSTIFY),
                h2(t["part2"]),
                p(t["part_text"], Align.JUSTIFY),
                h1(t["conclusion"]),
                p(t["conclusion_text"], Align.JUSTIFY),
                h1(t["sources"]),
                bullet(t["source1"], ListKind.DECIMAL, -4), bullet(t["source2"], ListKind.DECIMAL, -4),
            )
            Id.MINUTES -> listOf(
                p(run(t["minutes_title"], color = INK), style = "Title", level = 1),
                p(run(t["date_label"] + " ", bold = true), run(t["minutes_date"])),
                p(run(t["place_label"] + " ", bold = true), run(t["minutes_place"])),
                p(run(t["attendees_label"] + " ", bold = true), run(t["minutes_attendees"])),
                h1(t["agenda"]),
                bullet(t["agenda1"], ListKind.DECIMAL, -5), bullet(t["agenda2"], ListKind.DECIMAL, -5), bullet(t["agenda3"], ListKind.DECIMAL, -5),
                h1(t["decisions"]),
                bullet(t["decision1"], list = -6), bullet(t["decision2"], list = -6),
                h1(t["next_steps"]),
                bullet(t["step1"], list = -7), bullet(t["step2"], list = -7),
                blank(),
                p(run(t["next_meeting"], italic = true, color = GREY)),
            )
            else -> error("not a text template")
        }
        WordSession.createNew().use { s ->
            val c = s.read()
            s.apply(c.copy(blocks = listOf(WordBlock.Text(paras))))
            return ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        }
    }

    // ------------------------------------------------------------------ spreadsheets

    private class Kit(val wb: XSSFWorkbook, locale: Locale) {
        fun color(rgb: Int) = XSSFColor(byteArrayOf((rgb shr 16).toByte(), (rgb shr 8).toByte(), rgb.toByte()), null)
        fun font(bold: Boolean = false, size: Short? = null, rgb: Int? = null) = (wb.createFont() as XSSFFont).apply {
            this.bold = bold; size?.let { fontHeightInPoints = it }; rgb?.let { setColor(color(it)) }
        }
        /** Money as the person writes it: their currency symbol, two decimals. */
        val money: Short = wb.createDataFormat().getFormat(
            runCatching { java.util.Currency.getInstance(locale).getSymbol(locale) }.getOrNull()?.takeIf { it.isNotBlank() && it.length <= 4 }
                ?.let { sym -> "#,##0.00 \"" + sym.replace("\"", "") + "\"" } ?: "#,##0.00")
        val hair = 0xDDDEE3
        fun style(fill: Int? = null, f: XSSFFont? = null, align: HorizontalAlignment? = null, fmt: Short? = null,
                  bottom: Int? = null, top: Int? = null, strong: Boolean = false, box: Boolean = false, wrap: Boolean = false): XSSFCellStyle =
            (wb.createCellStyle() as XSSFCellStyle).apply {
                fill?.let { setFillForegroundColor(color(it)); fillPattern = FillPatternType.SOLID_FOREGROUND }
                f?.let { setFont(it) }
                align?.let { alignment = it }
                fmt?.let { dataFormat = it }
                verticalAlignment = VerticalAlignment.CENTER
                wrapText = wrap
                val line = if (strong) BorderStyle.MEDIUM else BorderStyle.THIN
                bottom?.let { borderBottom = line; setBottomBorderColor(color(it)) }
                top?.let { borderTop = line; setTopBorderColor(color(it)) }
                if (box) {
                    borderBottom = BorderStyle.THIN; setBottomBorderColor(color(hair)); borderTop = BorderStyle.THIN; setTopBorderColor(color(hair))
                    borderLeft = BorderStyle.THIN; setLeftBorderColor(color(hair)); borderRight = BorderStyle.THIN; setRightBorderColor(color(hair))
                }
            }
    }

    private fun XSSFSheet.put(r: Int, c: Int, v: Any?, st: XSSFCellStyle? = null, height: Float? = null) {
        val row = getRow(r) ?: createRow(r)
        height?.let { row.heightInPoints = it }
        val cell = row.getCell(c) ?: row.createCell(c)
        when (v) {
            null -> {}
            is Number -> cell.setCellValue(v.toDouble())
            is String -> if (v.startsWith("=")) cell.cellFormula = v.substring(1) else cell.setCellValue(v)
            is java.util.Date -> cell.setCellValue(v)
        }
        st?.let { cell.cellStyle = it }
    }

    private fun sheet(id: Id, t: Text, locale: Locale): ByteArray {
        SheetSession.createNew(t["sheet_" + id.name.lowercase()], locale).use { s ->
            val wb = s.workbook as XSSFWorkbook
            val sh = wb.getSheetAt(0)
            val k = Kit(wb, locale)
            val tint = 0xE2E7FF; val band = 0xF4F6FB
            val titleSt = k.style(f = k.font(true, 18, INK))
            val subSt = k.style(f = k.font(rgb = GREY))
            val head = k.style(tint, k.font(true, rgb = INK), bottom = ACCENT, strong = true)
            val headR = k.style(tint, k.font(true, rgb = INK), HorizontalAlignment.RIGHT, bottom = ACCENT, strong = true)
            when (id) {
                Id.INVOICE -> {
                    sh.put(0, 0, t["invoice"], titleSt, 30f)
                    sh.put(1, 0, t["your_business"], k.style(f = k.font(true)))
                    sh.put(2, 0, t["address"], subSt); sh.put(3, 0, t["contact"], subSt)
                    val lab = k.style(f = k.font(true, rgb = GREY), align = HorizontalAlignment.RIGHT)
                    sh.put(1, 3, t["invoice_no"], lab); sh.put(1, 4, "2027-001", k.style(align = HorizontalAlignment.RIGHT))
                    sh.put(2, 3, t["date"], lab); sh.put(2, 4, java.util.Date(), k.style(align = HorizontalAlignment.RIGHT, fmt = wb.createDataFormat().getFormat("dd/mm/yyyy")))
                    sh.put(5, 0, t["bill_to"], k.style(f = k.font(true, rgb = ACCENT)))
                    sh.put(6, 0, t["client"], k.style(f = k.font(true))); sh.put(7, 0, t["recipient_address"], subSt)
                    val hr = 9
                    listOf(t["item"], t["qty"], t["unit_price"], t["amount"]).forEachIndexed { i, h -> sh.put(hr, if (i == 0) 0 else i + 1, h, if (i == 0) head else headR, 22f) }
                    sh.put(hr, 1, null, head)
                    sh.addMergedRegion(CellRangeAddress(hr, hr, 0, 1))
                    val items = listOf(t["inv_item1"] to (2 to 45.0), t["inv_item2"] to (1 to 120.0), t["inv_item3"] to (3 to 15.5), "" to (0 to 0.0), "" to (0 to 0.0))
                    items.forEachIndexed { i, (name, qp) ->
                        val r = hr + 1 + i; val b = if (i % 2 == 1) band else null
                        val txt = k.style(b, box = true); val num = k.style(b, box = true, align = HorizontalAlignment.RIGHT); val mon = k.style(b, box = true, fmt = k.money)
                        sh.put(r, 0, name.ifEmpty { null }, txt, 20f); sh.put(r, 1, null, txt)
                        sh.addMergedRegion(CellRangeAddress(r, r, 0, 1))
                        sh.put(r, 2, if (qp.first > 0) qp.first else null, num)
                        sh.put(r, 3, if (qp.second > 0) qp.second else null, mon)
                        sh.put(r, 4, "=IF(C${r + 1}=\"\",\"\",C${r + 1}*D${r + 1})", mon)
                    }
                    val last = hr + items.size
                    val lbl = k.style(f = k.font(rgb = GREY), align = HorizontalAlignment.RIGHT)
                    val mon = k.style(fmt = k.money)
                    sh.put(last + 2, 3, t["subtotal"], lbl); sh.put(last + 2, 4, "=SUM(E${hr + 2}:E${last + 1})", mon)
                    sh.put(last + 3, 2, taxRate(locale), k.style(align = HorizontalAlignment.RIGHT, fmt = wb.createDataFormat().getFormat("0%")))
                    sh.put(last + 3, 3, t["tax"], lbl); sh.put(last + 3, 4, "=E${last + 3}*C${last + 4}", mon)
                    val tot = k.style(tint, k.font(true, 13, INK), fmt = k.money, top = ACCENT)
                    sh.put(last + 4, 3, t["total"], k.style(tint, k.font(true, 13, INK), HorizontalAlignment.RIGHT, top = ACCENT), 24f)
                    sh.put(last + 4, 4, "=E${last + 3}+E${last + 4}", tot)
                    sh.put(last + 6, 0, t["thanks"], k.style(f = k.font(rgb = GREY).apply { italic = true }))
                    sh.setColumnWidth(0, 26 * 256); sh.setColumnWidth(1, 10 * 256)
                    for (c in 2..4) sh.setColumnWidth(c, 15 * 256)
                }
                Id.BUDGET -> {
                    sh.put(0, 0, t["budget"], titleSt, 30f)
                    sh.put(1, 0, t["budget_hint"], subSt)
                    listOf(t["concept"], t["planned"], t["actual"], t["difference"]).forEachIndexed { i, h -> sh.put(3, i, h, if (i == 0) head else headR, 22f) }
                    var r = 4
                    fun section(title: String, rows: List<Pair<String, Double>>, income: Boolean): Int {
                        sh.put(r, 0, title, k.style(f = k.font(true, rgb = if (income) 0x1B8A57 else 0xC5221F)), 22f); r++
                        val first = r
                        rows.forEachIndexed { i, (n, v) ->
                            val b = if (i % 2 == 1) band else null
                            sh.put(r, 0, n, k.style(b, box = true), 20f)
                            sh.put(r, 1, v, k.style(b, box = true, fmt = k.money))
                            sh.put(r, 2, null, k.style(b, box = true, fmt = k.money))
                            sh.put(r, 3, "=IF(C${r + 1}=\"\",\"\",${if (income) "C${r + 1}-B${r + 1}" else "B${r + 1}-C${r + 1}"})", k.style(b, box = true, fmt = k.money))
                            r++
                        }
                        val tot = k.style(f = k.font(true, rgb = INK), fmt = k.money, top = ACCENT)
                        sh.put(r, 0, t["total"], k.style(f = k.font(true, rgb = INK), top = ACCENT), 22f)
                        for (c in 1..3) { val col = ('A' + c); sh.put(r, c, "=SUM($col${first + 1}:$col$r)", tot) }
                        r += 2
                        return r - 1
                    }
                    val inc = section(t["income"], listOf(t["salary"] to 1800.0, t["other_income"] to 150.0), true)
                    val exp = section(t["expenses"], listOf(t["housing"] to 600.0, t["food"] to 350.0, t["transport"] to 90.0, t["utilities"] to 120.0, t["leisure"] to 100.0, t["savings"] to 200.0), false)
                    sh.put(r, 0, t["balance"], k.style(tint, k.font(true, 13, INK), top = ACCENT), 24f)
                    sh.put(r, 1, "=B$inc-B$exp", k.style(tint, k.font(true, 13, INK), fmt = k.money, top = ACCENT))
                    sh.put(r, 2, "=C$inc-C$exp", k.style(tint, k.font(true, 13, INK), fmt = k.money, top = ACCENT))
                    sh.put(r, 3, null, k.style(tint, top = ACCENT))
                    sh.setColumnWidth(0, 24 * 256); for (c in 1..3) sh.setColumnWidth(c, 15 * 256)
                    sh.createFreezePane(0, 4)
                }
                Id.TIMETABLE -> {
                    sh.put(0, 0, t["timetable"], titleSt, 30f)
                    val days = t["weekdays"].split(',')
                    sh.put(2, 0, t["hour"], head, 24f)
                    days.forEachIndexed { i, d -> sh.put(2, i + 1, d, k.style(tint, k.font(true, rgb = INK), HorizontalAlignment.CENTER, bottom = ACCENT, strong = true)) }
                    val subjects = t["subjects"].split(',')
                    val colors = listOf(0xE3F2FD, 0xE8F5E9, 0xFFF3E0, 0xF3E5F5, 0xFFEBEE, 0xE0F7FA)
                    for (h in 0 until 6) {
                        val r = 3 + h
                        sh.put(r, 0, String.format(Locale.ROOT, "%02d:00", 8 + h), k.style(f = k.font(true, rgb = GREY), align = HorizontalAlignment.CENTER, box = true), 34f)
                        for (d in days.indices) {
                            val si = (h * 2 + d * 3) % subjects.size
                            val free = h == 3
                            sh.put(r, d + 1, if (free) t["break"] else subjects[si],
                                if (free) k.style(0xF1F3F4, k.font(rgb = GREY).apply { italic = true }, HorizontalAlignment.CENTER, box = true)
                                else k.style(colors[si % colors.size], align = HorizontalAlignment.CENTER, box = true, wrap = true))
                        }
                    }
                    sh.setColumnWidth(0, 9 * 256); for (c in 1..days.size) sh.setColumnWidth(c, 15 * 256)
                }
                Id.TASKS -> {
                    sh.put(0, 0, t["tasks"], titleSt, 30f)
                    sh.put(1, 0, t["tasks_hint"], subSt)
                    listOf(t["task"], t["owner"], t["due"], t["status"]).forEachIndexed { i, h -> sh.put(3, i, h, head, 22f) }
                    val statuses = t["statuses"].split(',')
                    val rows = listOf(
                        Triple(t["task1"], t["owner1"], statuses[2]), Triple(t["task2"], t["owner2"], statuses[1]),
                        Triple(t["task3"], t["owner1"], statuses[0]), Triple(t["task4"], t["owner2"], statuses[0]),
                    )
                    val dateFmt = wb.createDataFormat().getFormat("dd/mm/yyyy")
                    for (i in 0 until 12) {
                        val r = 4 + i; val b = if (i % 2 == 1) band else null
                        val row = rows.getOrNull(i)
                        sh.put(r, 0, row?.first, k.style(b, box = true), 20f)
                        sh.put(r, 1, row?.second, k.style(b, box = true))
                        sh.put(r, 2, if (row != null) java.util.Date(System.currentTimeMillis() + (i + 1) * 3L * 86_400_000L) else null, k.style(b, box = true, fmt = dateFmt, align = HorizontalAlignment.CENTER))
                        sh.put(r, 3, row?.third, k.style(b, box = true, align = HorizontalAlignment.CENTER))
                    }
                    // Status from a list, coloured by what it says.
                    val dv = sh.dataValidationHelper
                    sh.addValidationData(dv.createValidation(dv.createExplicitListConstraint(statuses.toTypedArray()), CellRangeAddressList(4, 15, 3, 3)).apply { showErrorBox = true })
                    val cf = sh.sheetConditionalFormatting
                    listOf(statuses[2] to 0xD5F2E2, statuses[1] to 0xFFF1CC, statuses[0] to 0xFDE7E7).forEach { (word, rgb) ->
                        val rule = cf.createConditionalFormattingRule("\$D5=\"" + word.replace("\"", "") + "\"")
                        rule.createPatternFormatting().apply { setFillBackgroundColor(k.color(rgb)); fillPattern = org.apache.poi.ss.usermodel.PatternFormatting.SOLID_FOREGROUND }
                        cf.addConditionalFormatting(arrayOf(CellRangeAddress(4, 15, 0, 3)), rule)
                    }
                    sh.setColumnWidth(0, 32 * 256); sh.setColumnWidth(1, 16 * 256); sh.setColumnWidth(2, 14 * 256); sh.setColumnWidth(3, 14 * 256)
                    sh.createFreezePane(0, 4)
                }
                else -> error("not a sheet template")
            }
            runCatching { wb.creationHelper.createFormulaEvaluator().evaluateAll() }
            return ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        }
    }

    /** The usual sales tax where the person lives (they change it in the cell if it differs). */
    private fun taxRate(locale: Locale): Double = when (locale.country) {
        "ES", "AR" -> 0.21; "IT", "UY" -> 0.22; "PE" -> 0.18; "MX" -> 0.16; "CO", "CL" -> 0.19
        "EC", "PY" -> 0.12; "BO" -> 0.13; "VE" -> 0.16; "GB", "FR", "AT" -> 0.20; "DE" -> 0.19; else -> 0.20
    }

    // ------------------------------------------------------------------ example text

    private class Text(locale: Locale) {
        private val lang = when (locale.language) { "es" -> 1; "it" -> 2; else -> 0 }
        operator fun get(key: String): String = (STRINGS[key] ?: error("no text $key"))[lang]
    }

    /** en, es, it. */
    private val STRINGS: Map<String, Array<String>> = mapOf(
        "your_name" to arrayOf("Your Name", "Tu Nombre", "Il tuo nome"),
        "address" to arrayOf("12 Example Street, Your City", "Calle Ejemplo 12, Tu ciudad", "Via Esempio 12, La tua città"),
        "contact" to arrayOf("name@example.com · +00 000 000 000", "nombre@ejemplo.com · +00 000 000 000", "nome@esempio.it · +00 000 000 000"),
        "contact_full" to arrayOf("name@example.com  ·  +00 000 000 000  ·  Your City", "nombre@ejemplo.com  ·  +00 000 000 000  ·  Tu ciudad", "nome@esempio.it  ·  +00 000 000 000  ·  La tua città"),
        "letter_place_date" to arrayOf("Your City, 15 January 2027", "Tu ciudad, 15 de enero de 2027", "La tua città, 15 gennaio 2027"),
        "recipient" to arrayOf("Recipient's name", "Nombre de quien recibe", "Nome del destinatario"),
        "recipient_org" to arrayOf("Company or office", "Empresa u oficina", "Azienda o ufficio"),
        "recipient_address" to arrayOf("Their address", "Su dirección", "Il suo indirizzo"),
        "subject_label" to arrayOf("Subject:", "Asunto:", "Oggetto:"),
        "subject" to arrayOf("What the letter is about", "De qué trata la carta", "Di cosa tratta la lettera"),
        "salutation" to arrayOf("Dear Sir or Madam,", "Estimada señora, estimado señor:", "Gentile Signora, Egregio Signore,"),
        "letter_body1" to arrayOf(
            "Write here the reason for your letter in one or two sentences. Say clearly what happened and what you are asking for, so that whoever reads it understands at once.",
            "Escribe aquí el motivo de tu carta en una o dos frases. Cuenta con claridad qué ha pasado y qué pides, para que quien la lea lo entienda a la primera.",
            "Scrivi qui il motivo della lettera in una o due frasi. Racconta con chiarezza cosa è successo e cosa chiedi, così chi legge capisce subito."),
        "letter_body2" to arrayOf(
            "Add any details that help: dates, reference numbers or documents you attach. Thank them for their time and say how they can reach you.",
            "Añade los detalles que ayuden: fechas, números de referencia o documentos que adjuntas. Agradece su atención y di cómo pueden contactarte.",
            "Aggiungi i dettagli utili: date, numeri di riferimento o documenti allegati. Ringrazia per l’attenzione e indica come contattarti."),
        "closing" to arrayOf("Yours faithfully,", "Atentamente,", "Cordiali saluti,"),
        "role" to arrayOf("What you do or the job you want", "Tu profesión o el puesto que buscas", "La tua professione o il ruolo che cerchi"),
        "profile" to arrayOf("Profile", "Perfil", "Profilo"),
        "profile_text" to arrayOf(
            "Two or three lines about you: what you are good at, what you have achieved and what you are looking for. Keep it short and concrete.",
            "Dos o tres líneas sobre ti: en qué eres bueno, qué has conseguido y qué buscas. Que sea breve y concreto.",
            "Due o tre righe su di te: in cosa sei bravo, cosa hai ottenuto e cosa cerchi. Breve e concreto."),
        "experience" to arrayOf("Experience", "Experiencia", "Esperienza"),
        "job1" to arrayOf("Job title", "Puesto", "Ruolo"),
        "job1_where" to arrayOf("Company · City · 2023 – today", "Empresa · Ciudad · 2023 – actualidad", "Azienda · Città · 2023 – oggi"),
        "job1_a" to arrayOf("An achievement, with a number if you can", "Un logro, con una cifra si puedes", "Un risultato, con un numero se puoi"),
        "job1_b" to arrayOf("A responsibility you had", "Una responsabilidad que tuviste", "Una responsabilità che avevi"),
        "job2" to arrayOf("Earlier job", "Puesto anterior", "Ruolo precedente"),
        "job2_where" to arrayOf("Company · City · 2020 – 2023", "Empresa · Ciudad · 2020 – 2023", "Azienda · Città · 2020 – 2023"),
        "job2_a" to arrayOf("What you did and learned there", "Qué hiciste y aprendiste allí", "Cosa hai fatto e imparato"),
        "education" to arrayOf("Education", "Formación", "Formazione"),
        "degree" to arrayOf("Degree or course", "Título o curso", "Titolo o corso"),
        "degree_where" to arrayOf("School or university · 2016 – 2020", "Centro o universidad · 2016 – 2020", "Scuola o università · 2016 – 2020"),
        "skills" to arrayOf("Skills", "Habilidades", "Competenze"),
        "skill1" to arrayOf("Teamwork and clear communication", "Trabajo en equipo y comunicación clara", "Lavoro di squadra e comunicazione chiara"),
        "skill2" to arrayOf("Office suite: documents, sheets, presentations", "Ofimática: documentos, hojas, presentaciones", "Office: documenti, fogli, presentazioni"),
        "skill3" to arrayOf("A skill specific to your field", "Una habilidad propia de tu sector", "Una competenza del tuo settore"),
        "languages" to arrayOf("Languages", "Idiomas", "Lingue"),
        "languages_text" to arrayOf("English (native) · Spanish (B2)", "Español (nativo) · Inglés (B2)", "Italiano (madrelingua) · Inglese (B2)"),
        "report_title" to arrayOf("Title of the work", "Título del trabajo", "Titolo del lavoro"),
        "report_subtitle" to arrayOf("Subject or course", "Asignatura o curso", "Materia o corso"),
        "report_by" to arrayOf("By: Your Name · Date", "Autor: Tu Nombre · Fecha", "Autore: Il tuo nome · Data"),
        "introduction" to arrayOf("Introduction", "Introducción", "Introduzione"),
        "intro_text" to arrayOf(
            "Say what the work is about, why it matters and how it is organised. A short paragraph is enough.",
            "Explica de qué trata el trabajo, por qué es importante y cómo está organizado. Basta con un párrafo breve.",
            "Spiega di cosa tratta il lavoro, perché è importante e come è organizzato. Basta un breve paragrafo."),
        "development" to arrayOf("Development", "Desarrollo", "Sviluppo"),
        "part1" to arrayOf("First part", "Primera parte", "Prima parte"),
        "part2" to arrayOf("Second part", "Segunda parte", "Seconda parte"),
        "part_text" to arrayOf(
            "Explain the main ideas with examples and data. Each heading appears in the index and in the list of headings.",
            "Desarrolla las ideas principales con ejemplos y datos. Cada título aparece en el índice y en la lista de títulos.",
            "Sviluppa le idee principali con esempi e dati. Ogni titolo compare nell’indice e nell’elenco dei titoli."),
        "conclusion" to arrayOf("Conclusion", "Conclusión", "Conclusione"),
        "conclusion_text" to arrayOf("Sum up what you found and what you learned.", "Resume lo que has descubierto y lo que has aprendido.", "Riassumi cosa hai scoperto e cosa hai imparato."),
        "sources" to arrayOf("Sources", "Bibliografía", "Bibliografia"),
        "source1" to arrayOf("Author, A. (2025). Title of the book. Publisher.", "Autor, A. (2025). Título del libro. Editorial.", "Autore, A. (2025). Titolo del libro. Editore."),
        "source2" to arrayOf("Website name. Title of the page. Date visited.", "Nombre del sitio. Título de la página. Fecha de consulta.", "Nome del sito. Titolo della pagina. Data di consultazione."),
        "minutes_title" to arrayOf("Meeting minutes", "Acta de reunión", "Verbale di riunione"),
        "date_label" to arrayOf("Date:", "Fecha:", "Data:"),
        "minutes_date" to arrayOf("15 January 2027, 10:00", "15 de enero de 2027, 10:00", "15 gennaio 2027, 10:00"),
        "place_label" to arrayOf("Place:", "Lugar:", "Luogo:"),
        "minutes_place" to arrayOf("Meeting room / video call", "Sala de reuniones / videollamada", "Sala riunioni / videochiamata"),
        "attendees_label" to arrayOf("Attendees:", "Asistentes:", "Partecipanti:"),
        "minutes_attendees" to arrayOf("Ana, Luis, Marta", "Ana, Luis, Marta", "Anna, Luca, Marta"),
        "agenda" to arrayOf("Agenda", "Orden del día", "Ordine del giorno"),
        "agenda1" to arrayOf("Review of the previous meeting", "Repaso de la reunión anterior", "Revisione della riunione precedente"),
        "agenda2" to arrayOf("Main topic", "Tema principal", "Argomento principale"),
        "agenda3" to arrayOf("Any other business", "Ruegos y preguntas", "Varie ed eventuali"),
        "decisions" to arrayOf("Decisions", "Acuerdos", "Decisioni"),
        "decision1" to arrayOf("What was agreed", "Lo que se acordó", "Cosa è stato deciso"),
        "decision2" to arrayOf("Another decision", "Otro acuerdo", "Un’altra decisione"),
        "next_steps" to arrayOf("Next steps", "Próximos pasos", "Prossimi passi"),
        "step1" to arrayOf("Task — who — by when", "Tarea — quién — para cuándo", "Compito — chi — entro quando"),
        "step2" to arrayOf("Task — who — by when", "Tarea — quién — para cuándo", "Compito — chi — entro quando"),
        "next_meeting" to arrayOf("Next meeting: date and time", "Próxima reunión: fecha y hora", "Prossima riunione: data e ora"),
        "sheet_invoice" to arrayOf("Invoice", "Factura", "Fattura"),
        "sheet_budget" to arrayOf("Budget", "Presupuesto", "Budget"),
        "sheet_timetable" to arrayOf("Timetable", "Horario", "Orario"),
        "sheet_tasks" to arrayOf("Tasks", "Tareas", "Attività"),
        "invoice" to arrayOf("INVOICE", "FACTURA", "FATTURA"),
        "your_business" to arrayOf("Your business name", "Nombre de tu negocio", "Nome della tua attività"),
        "invoice_no" to arrayOf("Invoice no.", "N.º factura", "Fattura n."),
        "date" to arrayOf("Date", "Fecha", "Data"),
        "bill_to" to arrayOf("Bill to", "Facturar a", "Intestata a"),
        "client" to arrayOf("Client's name", "Nombre del cliente", "Nome del cliente"),
        "item" to arrayOf("Description", "Concepto", "Descrizione"),
        "qty" to arrayOf("Qty", "Cantidad", "Quantità"),
        "unit_price" to arrayOf("Unit price", "Precio", "Prezzo"),
        "amount" to arrayOf("Amount", "Importe", "Importo"),
        "inv_item1" to arrayOf("Service or product", "Servicio o producto", "Servizio o prodotto"),
        "inv_item2" to arrayOf("Another item", "Otro concepto", "Altra voce"),
        "inv_item3" to arrayOf("Materials", "Materiales", "Materiali"),
        "subtotal" to arrayOf("Subtotal", "Subtotal", "Imponibile"),
        "tax" to arrayOf("Tax", "Impuesto", "IVA"),
        "total" to arrayOf("Total", "Total", "Totale"),
        "thanks" to arrayOf("Thank you for your business. Change the tax rate in the cell beside it.", "Gracias por su confianza. Cambia el porcentaje del impuesto en la celda de al lado.", "Grazie per la fiducia. Cambia l’aliquota nella cella accanto."),
        "budget" to arrayOf("Monthly budget", "Presupuesto mensual", "Budget mensile"),
        "budget_hint" to arrayOf("Write what you plan and, during the month, what you really spend: the differences and totals work themselves out.", "Escribe lo previsto y, durante el mes, lo real: las diferencias y los totales se calculan solos.", "Scrivi il previsto e, durante il mese, il reale: differenze e totali si calcolano da soli."),
        "concept" to arrayOf("Item", "Concepto", "Voce"),
        "planned" to arrayOf("Planned", "Previsto", "Previsto"),
        "actual" to arrayOf("Actual", "Real", "Reale"),
        "difference" to arrayOf("Difference", "Diferencia", "Differenza"),
        "income" to arrayOf("Income", "Ingresos", "Entrate"),
        "expenses" to arrayOf("Expenses", "Gastos", "Uscite"),
        "salary" to arrayOf("Salary", "Sueldo", "Stipendio"),
        "other_income" to arrayOf("Other income", "Otros ingresos", "Altre entrate"),
        "housing" to arrayOf("Housing", "Vivienda", "Casa"),
        "food" to arrayOf("Food", "Comida", "Spesa"),
        "transport" to arrayOf("Transport", "Transporte", "Trasporti"),
        "utilities" to arrayOf("Bills", "Servicios (luz, agua…)", "Bollette"),
        "leisure" to arrayOf("Leisure", "Ocio", "Tempo libero"),
        "savings" to arrayOf("Savings", "Ahorro", "Risparmio"),
        "balance" to arrayOf("What is left", "Lo que queda", "Cosa resta"),
        "timetable" to arrayOf("Weekly timetable", "Horario semanal", "Orario settimanale"),
        "hour" to arrayOf("Time", "Hora", "Ora"),
        "weekdays" to arrayOf("Monday,Tuesday,Wednesday,Thursday,Friday", "Lunes,Martes,Miércoles,Jueves,Viernes", "Lunedì,Martedì,Mercoledì,Giovedì,Venerdì"),
        "subjects" to arrayOf("Maths,Language,Science,History,Art,Sport", "Matemáticas,Lengua,Ciencias,Historia,Arte,Ed. física", "Matematica,Italiano,Scienze,Storia,Arte,Ed. fisica"),
        "break" to arrayOf("Break", "Recreo", "Intervallo"),
        "tasks" to arrayOf("Task list", "Lista de tareas", "Elenco attività"),
        "tasks_hint" to arrayOf("Choose the status from the list: each row takes its colour.", "Elige el estado de la lista: cada fila toma su color.", "Scegli lo stato dall’elenco: ogni riga prende il suo colore."),
        "task" to arrayOf("Task", "Tarea", "Attività"),
        "owner" to arrayOf("Who", "Responsable", "Chi"),
        "due" to arrayOf("Due", "Fecha límite", "Scadenza"),
        "status" to arrayOf("Status", "Estado", "Stato"),
        "statuses" to arrayOf("To do,In progress,Done", "Pendiente,En curso,Hecho", "Da fare,In corso,Fatto"),
        "task1" to arrayOf("Prepare the presentation", "Preparar la presentación", "Preparare la presentazione"),
        "task2" to arrayOf("Ask for quotes", "Pedir presupuestos", "Chiedere preventivi"),
        "task3" to arrayOf("Send the summary to everyone", "Enviar el resumen a todos", "Inviare il riepilogo a tutti"),
        "task4" to arrayOf("Book the room", "Reservar la sala", "Prenotare la sala"),
        "owner1" to arrayOf("Ana", "Ana", "Anna"),
        "owner2" to arrayOf("Luis", "Luis", "Luca"),
    )
}
