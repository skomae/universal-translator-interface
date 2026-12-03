package com.voicepad.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.voicepad.app.R
import com.voicepad.app.conversation.ConversationMode
import com.voicepad.app.conversation.LanguageNames
import com.voicepad.app.transcription.EngineChoice

/**
 * First run: who is being read to, which language they speak, and which model
 * will hear it. Nothing downloads and nothing listens until Start is tapped.
 *
 * One column on a phone. On a short screen — a phone on its side, or a
 * handheld like this one — the two cards sit side by side so the button stays
 * in view.
 */
@Composable
fun OnboardingScreen(
    installedEngines: Set<EngineChoice>,
    onStart: (theirLanguage: String, engine: EngineChoice, mode: ConversationMode) -> Unit,
) {
    // This fork translates into English, so the reader's side is fixed.
    val myLanguage = "en"
    var theirLanguage by rememberSaveable { mutableStateOf("zh") }
    var modeName by rememberSaveable { mutableStateOf(ConversationMode.UNIVERSAL.name) }
    val mode = runCatching { ConversationMode.valueOf(modeName) }.getOrDefault(ConversationMode.UNIVERSAL)
    // Null until the user picks one outright: until then the card follows the recommendation.
    var chosenName by rememberSaveable { mutableStateOf<String?>(null) }
    val chosen = chosenName?.let { name -> runCatching { EngineChoice.valueOf(name) }.getOrNull() }
    var picking by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }

    val recommended = remember(theirLanguage, installedEngines, mode) {
        if (mode == ConversationMode.UNIVERSAL) EngineChoice.WHISPER_TURBO
        else EngineChoice.recommendedFor(myLanguage, theirLanguage, installedEngines)
    }
    val engine = chosen ?: recommended
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val short = maxHeight < 560.dp
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp)
                    .padding(top = if (short) 16.dp else 32.dp, bottom = 24.dp),
            ) {
                Text(
                    "Universal",
                    style = MaterialTheme.typography.displaySmall.copy(fontSize = 40.sp, fontWeight = FontWeight.SemiBold),
                )
                Text(
                    stringResource(R.string.app_tagline),
                    style = MaterialTheme.typography.bodyMedium,
                    color = muted,
                    letterSpacing = 0.06.em,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(if (short) 10.dp else 20.dp))
                Text("Live speech translation, on this phone.", style = MaterialTheme.typography.bodyLarge)

                ModeCard(
                    selected = mode,
                    onSelect = { picked ->
                        if (picked != mode) {
                            modeName = picked.name
                            // The recommendation changes with the mode; start following it again.
                            chosenName = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = if (short) 10.dp else 20.dp),
                )

                val warn = chosen != null && if (mode == ConversationMode.UNIVERSAL) {
                    chosen !in setOf(EngineChoice.WHISPER_SMALL, EngineChoice.WHISPER_TURBO)
                } else {
                    !engine.understands(theirLanguage)
                }

                if (short) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max).padding(top = 14.dp),
                    ) {
                        LanguageCard(myLanguage, theirLanguage, Modifier.weight(1f).fillMaxHeight()) { picking = true }
                        ModelCard(
                            engine = engine,
                            warn = warn,
                            theirLanguage = theirLanguage,
                            mode = mode,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onChange = { showModels = true },
                        )
                    }
                } else {
                    LanguageCard(
                        myLanguage, theirLanguage,
                        Modifier.fillMaxWidth().padding(top = 16.dp),
                    ) { picking = true }
                    ModelCard(
                        engine = engine,
                        warn = warn,
                        theirLanguage = theirLanguage,
                        mode = mode,
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        onChange = { showModels = true },
                    )
                }

                Spacer(Modifier.height(if (short) 12.dp else 18.dp))
                Button(
                    onClick = { onStart(theirLanguage, engine, mode) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text("Start translating", style = MaterialTheme.typography.titleMedium)
                }

                Spacer(Modifier.height(if (short) 10.dp else 20.dp))
                Text(
                    "Speech recognition and translation stay on this phone. The model downloads once; " +
                        "after that it works in airplane mode.",
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    color = muted.copy(alpha = 0.8f),
                )
            }
        }
    }

    if (picking) {
        LanguagePickerDialog(
            title = "They speak",
            selected = theirLanguage,
            exclude = setOf(myLanguage),
            onPick = { code ->
                theirLanguage = code
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
    if (showModels) {
        SpeechModelSheet(
            selected = engine,
            recommended = recommended,
            installed = installedEngines,
            onSelect = { picked ->
                chosenName = picked.name
                showModels = false
            },
            onDismiss = { showModels = false },
        )
    }
}

/** The two ways to translate, above the language and model cards. */
@Composable
private fun ModeCard(
    selected: ConversationMode,
    onSelect: (ConversationMode) -> Unit,
    modifier: Modifier,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Mode", style = MaterialTheme.typography.labelMedium, color = muted)
            ConversationMode.entries.forEach { mode ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .then(
                            if (mode == selected) {
                                Modifier.background(MaterialTheme.colorScheme.secondaryContainer)
                            } else Modifier
                        )
                        .clickable { onSelect(mode) }
                        .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            mode.label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (mode == selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        Text(mode.description, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    RadioButton(selected = mode == selected, onClick = { onSelect(mode) })
                }
            }
        }
    }
}

/** 'You read' and 'They speak', in one rounded surface. */
@Composable
private fun LanguageCard(
    myLanguage: String,
    theirLanguage: String,
    modifier: Modifier,
    onPickTheir: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PairRow("You read", LanguageNames.english(myLanguage), onClick = null)
            PairRow(
                "They speak",
                "${LanguageNames.native(theirLanguage)} (${LanguageNames.english(theirLanguage)})",
                onClick = onPickTheir,
            )
        }
    }
}

/** The model that will hear them: what it is, how big, and how to change it. */
@Composable
private fun ModelCard(
    engine: EngineChoice,
    warn: Boolean,
    theirLanguage: String,
    mode: ConversationMode,
    modifier: Modifier,
    onChange: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier,
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("Speech model", style = MaterialTheme.typography.labelMedium, color = muted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    engine.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(top = 2.dp),
                )
                TextButton(onClick = onChange) { Text("Change") }
            }
            Text(
                "~${engine.sizeMb} MB · downloaded once, then works offline",
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
            )
            if (warn) {
                Text(
                    if (mode == ConversationMode.UNIVERSAL) {
                        "${engine.shortName} only hears ${engine.languages}. Universal needs a multilingual model."
                    } else {
                        "${engine.shortName} doesn't understand ${LanguageNames.english(theirLanguage)}. " +
                            "Choose a model that does, or their speech won't come through."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/** One line of the language pair: what it is called, and what it is in the other tongue. */
@Composable
private fun PairRow(label: String, value: String, onClick: (() -> Unit)?) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 2.dp))
    }
}
