// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.about

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.BuildConfig
import io.matita.app.R
import io.matita.app.ui.common.SectionTitle
import io.matita.app.ui.common.MatitaTopBar

/** Version, privacy, an honest list of what works and what does not yet, and third-party licences. */
@Composable
fun AboutScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    var showLicences by remember { mutableStateOf(false) }
    Scaffold(topBar = { MatitaTopBar(stringResource(R.string.about), onBack = { vm.back() }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.version_x, BuildConfig.VERSION_NAME), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(12.dp))
            Text(stringResource(R.string.about_body), style = MaterialTheme.typography.bodyLarge)
            SectionTitle(stringResource(R.string.app_licence_title))
            Text(stringResource(R.string.app_licence), style = MaterialTheme.typography.bodyMedium)
            SectionTitle(stringResource(R.string.privacy))
            Text(stringResource(R.string.privacy_full), style = MaterialTheme.typography.bodyMedium)
            SectionTitle(stringResource(R.string.status_done_title))
            stringArrayResource(R.array.status_done).forEach { StatusRow(it, done = true) }
            SectionTitle(stringResource(R.string.status_pending_title))
            stringArrayResource(R.array.status_pending).forEach { StatusRow(it, done = false) }
            SectionTitle(stringResource(R.string.licences))
            Text(stringResource(R.string.licences_body), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { showLicences = !showLicences }, modifier = Modifier.padding(vertical = 8.dp)) {
                Text(stringResource(if (showLicences) R.string.hide else R.string.licences_show))
            }
            if (showLicences) {
                val text = remember { runCatching { ctx.assets.open("THIRD_PARTY_NOTICES.md").bufferedReader().readText() }.getOrDefault("") }
                Notices(text)
            }
        }
    }
}

@Composable
private fun StatusRow(text: String, done: Boolean) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Icon(if (done) Icons.Outlined.CheckCircle else Icons.Outlined.Schedule, null,
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * The notices file is Markdown (headings, paragraphs and one table): shown as readable
 * entries, one per component, instead of raw symbols.
 */
@Composable
private fun Notices(md: String) {
    val clean = { t: String -> t.replace("**", "").replace("`", "").replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1").trim() }
    Column {
        md.lines().forEach { line ->
            val l = line.trim()
            when {
                l.isEmpty() || l.startsWith("|---") || l.startsWith("| Component") -> {}
                l.startsWith("#") -> Text(clean(l.trimStart('#')), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                l.startsWith("|") -> {
                    val cells = l.trim('|').split("|").map { clean(it) }
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(cells.getOrElse(0) { "" }, style = MaterialTheme.typography.titleSmall)
                        Text(listOf(cells.getOrElse(1) { "" }, cells.getOrElse(2) { "" }).filter { it.isNotBlank() && it != "see build" }.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        cells.getOrNull(3)?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                else -> Text(clean(l.removePrefix("- ")), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}
