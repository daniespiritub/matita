// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.home

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.BrandingWatermark
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.ViewQuilt
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Transform
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.nav.PdfToolKind
import io.matita.app.ui.nav.Screen
import io.matita.app.ui.theme.Brand
import io.matita.engine.format.DocFormat
import io.matita.engine.sheet.SheetSession
import io.matita.engine.slides.SlidesSession
import io.matita.engine.word.WordSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ToolCategory(val title: Int) { CREATE(R.string.cat_create), DOCS(R.string.cat_docs), PDF(R.string.cat_pdf), CONVERT(R.string.cat_convert), FILES(R.string.cat_files) }

/**
 * Every tool, defined once. The three interface modes only differ in which
 * tools they show first and how (labels/size); they all run the same code.
 * [simpleTitle] is the plain-language label ("Extract text from a photo"
 * rather than "OCR").
 */
enum class Tool(val title: Int, val simpleTitle: Int, val hint: Int, val icon: ImageVector, val color: Color, val category: ToolCategory) {
    OPEN(R.string.tool_open, R.string.tool_open_simple, R.string.hint_open, Icons.Outlined.FileOpen, Brand.Neutral, ToolCategory.FILES),
    NEW_TEXT(R.string.tool_new_text, R.string.tool_new_text_simple, R.string.hint_new_text, Icons.Outlined.Description, Brand.Text, ToolCategory.CREATE),
    NEW_SHEET(R.string.tool_new_sheet, R.string.tool_new_sheet, R.string.hint_new_sheet, Icons.Outlined.GridOn, Brand.Sheet, ToolCategory.CREATE),
    NEW_SLIDES(R.string.tool_new_slides, R.string.tool_new_slides, R.string.hint_new_slides, Icons.Outlined.Slideshow, Brand.Slides, ToolCategory.CREATE),
    SCAN(R.string.tool_scan, R.string.tool_scan_simple, R.string.hint_scan, Icons.Outlined.CropFree, Brand.Neutral, ToolCategory.CONVERT),
    SIGN(R.string.tool_sign, R.string.tool_sign_simple, R.string.hint_sign, Icons.Outlined.Draw, Brand.Neutral, ToolCategory.PDF),
    READ_PDF(R.string.tool_read_pdf, R.string.tool_read_pdf_simple, R.string.hint_read_pdf, Icons.Outlined.AutoStories, Brand.Neutral, ToolCategory.PDF),
    SEND(R.string.tool_send, R.string.tool_send_simple, R.string.hint_send, Icons.AutoMirrored.Outlined.Send, Brand.Neutral, ToolCategory.FILES),
    MY_DOCS(R.string.tool_my_docs, R.string.tool_my_docs, R.string.hint_my_docs, Icons.Outlined.Folder, Brand.Neutral, ToolCategory.FILES),
    MERGE_PDF(R.string.tool_merge, R.string.tool_merge_simple, R.string.hint_merge, Icons.AutoMirrored.Outlined.MergeType, Brand.Neutral, ToolCategory.PDF),
    ORGANIZE_PDF(R.string.tool_organize, R.string.tool_organize_simple, R.string.hint_organize, Icons.Outlined.ViewQuilt, Brand.Neutral, ToolCategory.PDF),
    PROTECT_PDF(R.string.tool_protect, R.string.tool_protect_simple, R.string.hint_protect, Icons.Outlined.Lock, Brand.Neutral, ToolCategory.PDF),
    UNLOCK_PDF(R.string.tool_unlock, R.string.tool_unlock_simple, R.string.hint_unlock, Icons.Outlined.LockOpen, Brand.Neutral, ToolCategory.PDF),
    COMPRESS_PDF(R.string.tool_compress, R.string.tool_compress_simple, R.string.hint_compress, Icons.Outlined.Compress, Brand.Neutral, ToolCategory.PDF),
    WATERMARK_PDF(R.string.tool_watermark, R.string.tool_watermark_simple, R.string.hint_watermark, Icons.Outlined.BrandingWatermark, Brand.Neutral, ToolCategory.PDF),
    IMAGES_TO_PDF(R.string.tool_images_to_pdf, R.string.tool_images_to_pdf_simple, R.string.hint_images_to_pdf, Icons.Outlined.PhotoLibrary, Brand.Neutral, ToolCategory.CONVERT),
    TO_PDF(R.string.tool_to_pdf, R.string.tool_to_pdf_simple, R.string.hint_to_pdf, Icons.Outlined.Article, Brand.Neutral, ToolCategory.CONVERT),
    PDF_TO_IMAGES(R.string.tool_pdf_to_images, R.string.tool_pdf_to_images_simple, R.string.hint_pdf_to_images, Icons.Outlined.Image, Brand.Neutral, ToolCategory.CONVERT),
    OCR(R.string.tool_ocr, R.string.tool_ocr_simple, R.string.hint_ocr, Icons.Outlined.ImageSearch, Brand.Neutral, ToolCategory.CONVERT),
    PDF_TO_WORD(R.string.tool_pdf_to_word, R.string.tool_pdf_to_word_simple, R.string.hint_pdf_to_word, Icons.Outlined.Description, Brand.Neutral, ToolCategory.CONVERT),
    EXTRACT_TEXT(R.string.tool_extract_text, R.string.tool_extract_text_simple, R.string.hint_extract_text, Icons.AutoMirrored.Outlined.TextSnippet, Brand.Neutral, ToolCategory.CONVERT),
    EXTRACT_IMAGES(R.string.tool_extract_images, R.string.tool_extract_images, R.string.hint_extract_images, Icons.Outlined.Collections, Brand.Neutral, ToolCategory.CONVERT),
    PRINT(R.string.tool_print, R.string.tool_print_simple, R.string.hint_print, Icons.Outlined.Print, Brand.Neutral, ToolCategory.FILES),
    FAVORITES(R.string.tool_favorites, R.string.tool_favorites, R.string.hint_favorites, Icons.Outlined.Star, Brand.Neutral, ToolCategory.FILES),
    PRIVATE(R.string.tool_private, R.string.tool_private, R.string.hint_private, Icons.Outlined.Shield, Brand.Neutral, ToolCategory.FILES),
    TRASH(R.string.tool_trash, R.string.tool_trash, R.string.hint_trash, Icons.Outlined.Delete, Brand.Neutral, ToolCategory.FILES),
    GUIDES(R.string.tool_guides, R.string.tool_guides_simple, R.string.hint_guides, Icons.Outlined.HelpOutline, Brand.Neutral, ToolCategory.FILES),
}

val OPENABLE_MIMES = arrayOf(
    DocFormat.DOCX.mime, DocFormat.DOC.mime, DocFormat.TXT.mime, DocFormat.XLSX.mime, DocFormat.XLS.mime,
    DocFormat.CSV.mime, "text/comma-separated-values", DocFormat.PPTX.mime, DocFormat.PDF.mime,
    // ODF and others are listed so they can be picked and get an honest "not supported yet" screen.
    DocFormat.ODT.mime, DocFormat.ODS.mime, DocFormat.ODP.mime, DocFormat.RTF.mime, DocFormat.PPT.mime,
    "application/octet-stream",
)

/**
 * Holds the system file pickers and runs a tool. Pickers go through the
 * Storage Access Framework: the app never needs broad storage permissions.
 */
class ToolRunner(val run: (Tool) -> Unit, val newSlides: Boolean, val dismissSlides: () -> Unit, val createSlides: (Int?) -> Unit)

@Composable
fun rememberToolRunner(vm: AppViewModel): ToolRunner {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingSign by remember { mutableStateOf(false) }
    var showSlides by remember { mutableStateOf(false) }

    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        vm.io.persist(uri, write = true)
        val ref = vm.io.refFor(uri)
        if (pendingSign) vm.go(Screen.Sign(ref)) else vm.openDocument(ref)
        pendingSign = false
    }
    val pickToSend = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val refs = uris.map { vm.io.refFor(it) }
        ctx.startActivity(Intent.createChooser(vm.io.shareIntent(refs), ctx.getString(R.string.share_with)))
    }
    val pickToPrint = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        io.matita.app.ui.common.Printing.printPdf(ctx, vm.io.refFor(uri), vm.io)
    }

    fun create(tool: Tool, slidesBg: Int? = null) = scope.launch {
        val date = SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date())
        try {
            val entry = withContext(Dispatchers.IO) {
                when (tool) {
                    Tool.NEW_TEXT -> vm.library.createFile("", "${ctx.getString(R.string.default_doc_name)} $date.docx") { out ->
                        WordSession.createNew().use { it.save(out) }
                    }
                    Tool.NEW_SHEET -> vm.library.createFile("", "${ctx.getString(R.string.default_sheet_name)} $date.xlsx") { out ->
                        SheetSession.createNew(ctx.getString(R.string.default_sheet_tab)).use { it.save(out) }
                    }
                    else -> vm.library.createFile("", "${ctx.getString(R.string.default_slides_name)} $date.pptx") { out ->
                        SlidesSession.createNew(ctx.getString(R.string.default_slides_title), ctx.getString(R.string.default_slides_subtitle), slidesBg, deckTheme(slidesBg)).use { it.save(out) }
                    }
                }
            }
            vm.openDocument(DocRef(entry.uri, entry.name))
        } catch (t: Throwable) {
            vm.say(friendlyError(ctx, t))
        }
    }

    val run: (Tool) -> Unit = { tool ->
        vm.use(tool.name)
        when (tool) {
            Tool.OPEN -> { pendingSign = false; openDoc.launch(OPENABLE_MIMES) }
            // «New» opens the gallery: blank first, then Matita's own templates.
            Tool.NEW_TEXT -> vm.go(Screen.Templates(io.matita.engine.format.DocFamily.TEXT))
            Tool.NEW_SHEET -> vm.go(Screen.Templates(io.matita.engine.format.DocFamily.SPREADSHEET))
            Tool.NEW_SLIDES -> vm.go(Screen.Templates(io.matita.engine.format.DocFamily.PRESENTATION))
            Tool.SCAN -> vm.go(Screen.Scanner())
            Tool.SIGN -> { pendingSign = true; openDoc.launch(arrayOf(DocFormat.PDF.mime)) }
            Tool.READ_PDF -> { pendingSign = false; openDoc.launch(arrayOf(DocFormat.PDF.mime)) }
            Tool.SEND -> pickToSend.launch(arrayOf("*/*"))
            Tool.MY_DOCS -> vm.go(Screen.Library())
            Tool.FAVORITES -> vm.go(Screen.Library(favorites = true))
            Tool.PRIVATE -> openProtected(ctx, vm)
            Tool.TRASH -> vm.go(Screen.Trash())
            Tool.MERGE_PDF -> vm.go(Screen.PdfTool(PdfToolKind.MERGE))
            Tool.ORGANIZE_PDF -> vm.go(Screen.PdfTool(PdfToolKind.ORGANIZE))
            Tool.PROTECT_PDF -> vm.go(Screen.PdfTool(PdfToolKind.PROTECT))
            Tool.UNLOCK_PDF -> vm.go(Screen.PdfTool(PdfToolKind.UNLOCK))
            Tool.COMPRESS_PDF -> vm.go(Screen.PdfTool(PdfToolKind.COMPRESS))
            Tool.WATERMARK_PDF -> vm.go(Screen.PdfTool(PdfToolKind.WATERMARK))
            Tool.IMAGES_TO_PDF -> vm.go(Screen.PdfTool(PdfToolKind.IMAGES_TO_PDF))
            Tool.TO_PDF -> vm.go(Screen.PdfTool(PdfToolKind.TO_PDF))
            Tool.PDF_TO_IMAGES -> vm.go(Screen.PdfTool(PdfToolKind.PDF_TO_IMAGES))
            Tool.EXTRACT_TEXT -> vm.go(Screen.PdfTool(PdfToolKind.EXTRACT_TEXT))
            Tool.PDF_TO_WORD -> vm.go(Screen.PdfTool(PdfToolKind.PDF_TO_WORD))
            Tool.OCR -> vm.go(Screen.Ocr())
            Tool.EXTRACT_IMAGES -> vm.go(Screen.PdfTool(PdfToolKind.EXTRACT_IMAGES))
            Tool.PRINT -> pickToPrint.launch(arrayOf(DocFormat.PDF.mime))
            Tool.GUIDES -> vm.go(Screen.Guides)
        }
    }
    return ToolRunner(run, showSlides, { showSlides = false }, { bg -> showSlides = false; create(Tool.NEW_SLIDES, bg) })
}

/**
 * Opens the protected documents after the fingerprint/PIN check. If the phone has
 * no screen lock but documents are already in there, they are still reachable:
 * people must never be locked out of their own files.
 */
fun openProtected(ctx: android.content.Context, vm: AppViewModel) {
    val hasDocs = io.matita.app.MatitaApp.instance.privateLibrary.root.list()?.any { !it.startsWith(".") } == true
    (ctx as io.matita.app.MainActivity).authenticate(requireLock = !hasDocs) { vm.go(Screen.Library(privateDocs = true)) }
}

/**
 * Themes for new presentations: background, text and accent colours (shapes, charts and lines
 * follow them, as in PowerPoint). The second value is the background, shown in the picker.
 */
val SLIDE_TEMPLATES = listOf(
    R.string.tpl_white to null,
    R.string.tpl_sand to 0xF4EDE0,
    R.string.tpl_sky to 0xE3EEF8,
    R.string.tpl_mint to 0xE2F2EA,
    R.string.tpl_night to 0x1E2430,
)

/** The full theme behind each template's background colour. */
/**
 * A new presentation in one of Matita's styles: theme colours plus its own design on the master
 * (bands, circles), drawn behind every slide and kept by PowerPoint too.
 */
fun newDeck(title: String, subtitle: String, bg: Int?): io.matita.engine.slides.SlidesSession {
    val s = io.matita.engine.slides.SlidesSession.createNew(title, subtitle, bg, deckTheme(bg))
    val W = 12192000L; val H = 6858000L
    fun box(x: Double, y: Double, w: Double, h: Double) = io.matita.engine.slides.Box((x * W).toLong(), (y * H).toLong(), (w * W).toLong(), (h * H).toLong())
    fun round(x: Double, y: Double, d: Double) = io.matita.engine.slides.Box((x * W).toLong(), (y * H).toLong(), (d * W).toLong(), (d * W).toLong())
    when (bg) {
        null -> { s.addDesignShape(box(0.0, 0.94, 1.0, 0.06), "rect", 0x3451D1); s.addDesignShape(box(0.46, 0.505, 0.08, 0.010), "rect", 0x3451D1) }
        0xF4EDE0 -> { s.addDesignShape(round(0.76, 0.58, 0.36), "ellipse", 0xEADFCB); s.addDesignShape(box(0.0, 0.0, 0.03, 1.0), "rect", 0xC0622F) }
        0xE3EEF8 -> { s.addDesignShape(round(0.70, -0.38, 0.46), "ellipse", 0xC8DBF0); s.addDesignShape(round(0.07, 0.78, 0.045), "ellipse", 0x2F6DB5) }
        0xE2F2EA -> { s.addDesignShape(box(0.0, 0.87, 1.0, 0.03), "rect", 0xBFE3CF); s.addDesignShape(box(0.0, 0.90, 1.0, 0.10), "rect", 0x2E8B57) }
        0x1E2430 -> { s.addDesignShape(round(0.68, 0.50, 0.52), "ellipse", 0x283043); s.addDesignShape(box(0.08, 0.30, 0.006, 0.40), "rect", 0xE07A5F) }
    }
    // The design is read from the file: written out and opened again.
    val bytes = java.io.ByteArrayOutputStream().also { s.save(it) }.toByteArray()
    s.close()
    return io.matita.engine.slides.SlidesSession.open(bytes.inputStream())
}

fun deckTheme(bg: Int?): io.matita.engine.slides.DeckTheme? = when (bg) {
    0xF4EDE0 -> io.matita.engine.slides.DeckTheme(0xF4EDE0, 0x3B2F2A, listOf(0xC0622F, 0x8C6D46, 0x5B7553, 0xD4A35B, 0x7A5C8A, 0x3E6F8E))
    0xE3EEF8 -> io.matita.engine.slides.DeckTheme(0xE3EEF8, 0x1D2B3A, listOf(0x2F6DB5, 0x3AA6B9, 0x5A8F29, 0xF2A541, 0x8E5BA8, 0xD9534F))
    0xE2F2EA -> io.matita.engine.slides.DeckTheme(0xE2F2EA, 0x1F3A2E, listOf(0x2E8B57, 0x3C9D9B, 0x7BAE37, 0xE0A458, 0x5D6FB0, 0xC75D5D))
    0x1E2430 -> io.matita.engine.slides.DeckTheme(0x1E2430, 0xF2F2F2, listOf(0xE07A5F, 0x81B29A, 0xF2CC8F, 0x5E81AC, 0xB48EAD, 0x3D9DD3))
    else -> null
}
