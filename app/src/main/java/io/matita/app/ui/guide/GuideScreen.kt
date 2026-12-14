// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.guide

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.BigAction
import io.matita.app.ui.common.Printing
import io.matita.app.ui.common.MatitaTopBar
import io.matita.app.ui.nav.GuideKind
import io.matita.app.ui.nav.PdfToolKind
import io.matita.app.ui.nav.Screen
import io.matita.app.ui.theme.Brand
import io.matita.engine.format.DocFormat

private data class GuideInfo(val kind: GuideKind, val title: Int, val steps: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector, val color: androidx.compose.ui.graphics.Color)

private val GUIDES = listOf(
    GuideInfo(GuideKind.SIGN_AND_SEND, R.string.guide_sign_send, R.array.guide_sign_send_steps, Icons.Outlined.Draw, Brand.Pdf),
    GuideInfo(GuideKind.SCAN_AND_SEND, R.string.guide_scan_send, R.array.guide_scan_send_steps, Icons.Outlined.CropFree, Brand.Scan),
    GuideInfo(GuideKind.PHOTOS_TO_PDF, R.string.guide_photos_pdf, R.array.guide_photos_pdf_steps, Icons.Outlined.PhotoLibrary, Brand.Scan),
    GuideInfo(GuideKind.MERGE_PDFS, R.string.guide_merge, R.array.guide_merge_steps, Icons.AutoMirrored.Outlined.MergeType, Brand.Pdf),
    GuideInfo(GuideKind.PRINT, R.string.guide_print, R.array.guide_print_steps, Icons.Outlined.Print, Brand.Files),
    GuideInfo(GuideKind.SEND_FILE, R.string.guide_send, R.array.guide_send_steps, Icons.AutoMirrored.Outlined.Send, Brand.Accent),
)

/** "What do you want to do?" — guided tasks for people who prefer step-by-step help. No AI, no server. */
@Composable
fun GuideListScreen(vm: AppViewModel) {
    Scaffold(topBar = { MatitaTopBar(stringResource(R.string.tool_guides_simple), onBack = { vm.back() }) }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text(stringResource(R.string.guides_intro), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp)) }
            item {
                io.matita.app.ui.common.ActionGroup(rows = GUIDES.map { g ->
                    @Composable { io.matita.app.ui.common.BigActionRow(g.icon, stringResource(g.title), null, Brand.Neutral, { vm.go(Screen.Guide(g.kind)) }) }
                })
            }
        }
    }
}

@Composable
fun GuideScreen(vm: AppViewModel, kind: GuideKind) {
    val ctx = LocalContext.current
    val g = GUIDES.first { it.kind == kind }
    val steps = stringArrayResource(g.steps)
    var picked by remember { mutableStateOf<DocRef?>(null) }

    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val ref = vm.io.refFor(uri)
        when (kind) {
            GuideKind.SIGN_AND_SEND -> vm.go(Screen.Sign(ref, guided = true))
            GuideKind.PRINT -> Printing.printPdf(ctx, ref, vm.io)
            else -> {}
        }
    }
    val pickAny = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { picked = vm.io.refFor(it) } }

    Scaffold(topBar = { MatitaTopBar(stringResource(g.title), onBack = { vm.back() }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.guide_how), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            steps.forEachIndexed { i, s ->
                Row(verticalAlignment = Alignment.Top) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp)) {
                        Box(contentAlignment = Alignment.Center) { Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary) }
                    }
                    Spacer(Modifier.size(12.dp))
                    Text(s, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
                }
            }
            Spacer(Modifier.size(8.dp))
            val pdf = arrayOf(DocFormat.PDF.mime)
            when (kind) {
                GuideKind.SIGN_AND_SEND -> Primary(R.string.guide_choose_pdf) { pickPdf.launch(pdf) }
                GuideKind.SCAN_AND_SEND -> Primary(R.string.guide_start_scan) { vm.go(Screen.Scanner(sendAfter = true)) }
                GuideKind.PHOTOS_TO_PDF -> Primary(R.string.guide_choose_photos) { vm.go(Screen.PdfTool(PdfToolKind.IMAGES_TO_PDF)) }
                GuideKind.MERGE_PDFS -> Primary(R.string.guide_choose_pdfs) { vm.go(Screen.PdfTool(PdfToolKind.MERGE)) }
                GuideKind.PRINT -> {
                    Primary(R.string.guide_choose_pdf) { pickPdf.launch(pdf) }
                    Text(stringResource(R.string.guide_print_other), style = MaterialTheme.typography.bodyMedium)
                }
                GuideKind.SEND_FILE -> {
                    val p = picked
                    if (p == null) Primary(R.string.guide_choose_file) { pickAny.launch(arrayOf("*/*")) }
                    else {
                        Text(p.name, style = MaterialTheme.typography.titleMedium)
                        vm.io.whatsappPackage()?.let { wa -> Primary(R.string.send_whatsapp) { ctx.startActivity(vm.io.shareIntent(listOf(p), wa)) } }
                        OutlinedButton(onClick = { ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(p)), ctx.getString(R.string.share_with))) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) { Text(stringResource(R.string.send_other)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Primary(label: Int, onClick: () -> Unit) =
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) { Text(stringResource(label), style = MaterialTheme.typography.titleMedium) }
