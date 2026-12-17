// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.core.profile.Gender
import io.matita.core.profile.ModePolicy
import io.matita.core.profile.Profile
import kotlinx.coroutines.launch

/**
 * First launch: alias, age and (optional) gender, stored only on the device.
 * No e-mail, phone, password or birth date is ever asked. The interface mode
 * is derived from the age silently: no recommendation, no question.
 */
@Composable
fun OnboardingScreen(vm: AppViewModel) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var alias by rememberSaveable { mutableStateOf("") }
    var age by rememberSaveable { mutableIntStateOf(30) }
    var ageTouched by rememberSaveable { mutableStateOf(false) }
    var gender by rememberSaveable { mutableStateOf(Gender.UNSPECIFIED) }

    val finish: (Profile?) -> Unit = { p -> scope.launch { vm.settingsRepo.completeOnboarding(p) } }
    androidx.activity.compose.BackHandler(enabled = step == 1) { step = 0 }
    val textScale = vm.settings.collectAsState().value?.textScale ?: 1f

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
            if (step == 0) {
                // Text size first: someone who cannot read the screen comfortably should not have to find Settings.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.text_size_short), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(8.dp))
                    FilledTonalIconButton(onClick = { scope.launch { vm.settingsRepo.setTextScale(textScale - 0.15f) } }, enabled = textScale > 0.9f, modifier = Modifier.size(52.dp)) {
                        Text("A−", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.size(8.dp))
                    FilledTonalIconButton(onClick = { scope.launch { vm.settingsRepo.setTextScale(textScale + 0.15f) } }, enabled = textScale < 1.9f, modifier = Modifier.size(52.dp)) {
                        Text("A+", style = MaterialTheme.typography.titleLarge)
                    }
                }
                Spacer(Modifier.size(24.dp))
                Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.size(16.dp))
                Text(stringResource(R.string.welcome_body), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(24.dp))
                listOf(R.string.welcome_point_free, R.string.welcome_point_offline, R.string.welcome_point_private).forEach {
                    Row(Modifier.padding(vertical = 6.dp)) {
                        Text("•  ", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(it), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Spacer(Modifier.size(40.dp))
                Button(onClick = { step = 1 }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.welcome_start), style = MaterialTheme.typography.titleMedium)
                }
                TextButton(onClick = { finish(null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.welcome_skip))
                }
            } else {
                TextButton(onClick = { step = 0 }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.back))
                }
                Text(stringResource(R.string.profile_title), style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.profile_local_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(24.dp))
                ProfileFields(
                    alias = alias, onAlias = { alias = it },
                    age = age, onAge = { age = it; ageTouched = true },
                    gender = gender, onGender = { gender = it },
                )
                Spacer(Modifier.size(32.dp))
                Button(
                    onClick = { finish(Profile(alias, if (ageTouched) age else null, gender)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.profile_continue), style = MaterialTheme.typography.titleMedium) }
                TextButton(onClick = { finish(null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.welcome_skip))
                }
            }
        }
    }
}

/** Shared by onboarding and Settings › Profile. */
@Composable
fun ProfileFields(alias: String, onAlias: (String) -> Unit, age: Int, onAge: (Int) -> Unit, gender: Gender, onGender: (Gender) -> Unit) {
    OutlinedTextField(
        value = alias, onValueChange = { onAlias(it.take(40)) },
        label = { Text(stringResource(R.string.profile_alias)) },
        supportingText = { Text(stringResource(R.string.optional)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.size(24.dp))
    Text(stringResource(R.string.profile_age), style = MaterialTheme.typography.titleMedium)
    AgePicker(age, onAge)
    Spacer(Modifier.size(24.dp))
    Text(stringResource(R.string.profile_gender), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.profile_gender_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.size(8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Gender.MALE to R.string.gender_male,
            Gender.FEMALE to R.string.gender_female,
            Gender.UNSPECIFIED to R.string.gender_none,
        ).forEach { (g, label) ->
            FilterChip(
                selected = gender == g, onClick = { onGender(g) },
                label = { Text(stringResource(label), style = MaterialTheme.typography.bodyLarge) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            )
        }
    }
}

/** Big number, slider, and − / + buttons for exact values (easier than dragging for many people). */
@Composable
fun AgePicker(age: Int, onAge: (Int) -> Unit) {
    val min = ModePolicy.MIN_AGE; val max = ModePolicy.MAX_AGE
    val yearsLabel = stringResource(R.string.profile_years, age)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        RepeatButton(onStep = { onAge((age - 1).coerceAtLeast(min)) }) {
            Icon(Icons.Outlined.Remove, stringResource(R.string.profile_age_less), Modifier.size(32.dp))
        }
        // The number itself can be typed: "72" is two taps, not 42.
        var text by remember(age) { mutableStateOf(age.toString()) }
        androidx.compose.foundation.text.BasicTextField(
            value = text,
            onValueChange = { v -> val d = v.filter { it.isDigit() }.take(3); text = d; d.toIntOrNull()?.takeIf { it in min..max }?.let(onAge) },
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 64.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number, imeAction = ImeAction.Done),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.width(150.dp).semantics { liveRegion = LiveRegionMode.Polite; contentDescription = yearsLabel },
        )
        RepeatButton(onStep = { onAge((age + 1).coerceAtMost(max)) }) {
            Icon(Icons.Outlined.Add, stringResource(R.string.profile_age_more), Modifier.size(32.dp))
        }
    }
    Slider(
        value = age.toFloat(), onValueChange = { onAge(it.toInt()) },
        valueRange = min.toFloat()..max.toFloat(),
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = yearsLabel },
    )
}


/** A − / + button that keeps counting while held down, faster the longer it is held. */
@Composable
private fun RepeatButton(onStep: () -> Unit, content: @Composable () -> Unit) {
    val step by androidx.compose.runtime.rememberUpdatedState(onStep)
    val scope = rememberCoroutineScope()
    androidx.compose.material3.Surface(
        shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.size(64.dp).semantics { role = androidx.compose.ui.semantics.Role.Button }.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                step()
                val job = scope.launch {
                    kotlinx.coroutines.delay(450)
                    var wait = 120L
                    while (true) { step(); kotlinx.coroutines.delay(wait); wait = (wait - 8).coerceAtLeast(40) }
                }
                waitForUpOrCancellation()
                job.cancel()
            }
        },
    ) { Box(contentAlignment = Alignment.Center) { content() } }
}
