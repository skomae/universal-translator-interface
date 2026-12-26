package com.voicepad.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.annotation.StringRes
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.voicepad.app.conversation.ConversationLayout
import com.voicepad.app.conversation.ConversationMode
import com.voicepad.app.transcription.EngineChoice

/**
 * First run: two questions. How you translate — two-way Chinese and English,
 * or everything into English — and how the conversation is laid out: across
 * the phone for a face-to-face talk, or the transcript for following along
 * yourself. Both stay changeable in settings; nothing downloads and nothing
 * listens until Start is tapped.
 */
@Composable
fun OnboardingScreen(
    installedEngines: Set<EngineChoice>,
    onStart: (theirLanguage: String, engine: EngineChoice, mode: ConversationMode, layout: ConversationLayout) -> Unit,
) {
    var choiceName by rememberSaveable { mutableStateOf(SetupChoice.UNIVERSAL.name) }
    val choice = runCatching { SetupChoice.valueOf(choiceName) }.getOrDefault(SetupChoice.UNIVERSAL)
    var layoutName by rememberSaveable { mutableStateOf(ConversationLayout.TRANSCRIPT.name) }
    val layoutChoice = runCatching { ConversationLayout.valueOf(layoutName) }.getOrDefault(ConversationLayout.TRANSCRIPT)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(top = 24.dp, bottom = 24.dp),
        ) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 40.sp, fontWeight = FontWeight.SemiBold),
            )
            Text(
                stringResource(R.string.app_tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
                letterSpacing = 0.06.em,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.onboarding_question), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.onboarding_question_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
            )

            Spacer(Modifier.height(14.dp))
            SetupChoice.entries.forEach { option ->
                SetupCard(
                    option = option,
                    selected = option == choice,
                    installed = option.engine in installedEngines,
                    onSelect = { choiceName = option.name },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.onboarding_layout_question), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.onboarding_layout_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ConversationLayout.entries.forEach { layout ->
                    FilterChip(
                        selected = layout == layoutChoice,
                        onClick = { layoutName = layout.name },
                        label = { Text(stringResource(layoutLabel(layout))) },
                    )
                }
            }
            Text(
                stringResource(layoutHint(layoutChoice)),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                modifier = Modifier.padding(top = 8.dp),
            )

            Spacer(Modifier.height(14.dp))
            Button(
                onClick = { onStart(choice.theirLanguage, choice.engine, choice.mode, layoutChoice) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(stringResource(R.string.onboarding_start), style = MaterialTheme.typography.titleMedium)
            }

            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.onboarding_note),
                fontSize = 13.sp,
                lineHeight = 17.sp,
                color = muted.copy(alpha = 0.8f),
            )
        }
    }
}

/** The two whole setups, not just two toggles: each picks the mode, the pair and the model. */
private enum class SetupChoice(
    val mode: ConversationMode,
    val theirLanguage: String,
    val engine: EngineChoice,
    @StringRes val title: Int,
    @StringRes val subtitle: Int,
) {
    PAIRED(
        mode = ConversationMode.PAIRED,
        theirLanguage = "zh",
        engine = EngineChoice.AUTO_ASIAN,
        title = R.string.picker_pair_title,
        subtitle = R.string.onboarding_paired_subtitle,
    ),
    UNIVERSAL(
        mode = ConversationMode.UNIVERSAL,
        theirLanguage = "zh",
        engine = EngineChoice.AUTO_ASIAN,
        title = R.string.onboarding_universal_title,
        subtitle = R.string.onboarding_universal_subtitle,
    ),
}

@Composable
private fun SetupCard(
    option: SetupChoice,
    selected: Boolean,
    installed: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onSelect),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(start = 14.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
        ) {
            RadioButton(selected = selected, onClick = onSelect, modifier = Modifier.padding(top = 2.dp))
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(
                    stringResource(option.title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                )
                Text(
                    stringResource(option.subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = muted,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    stringResource(
                        R.string.onboarding_model_line,
                        option.engine.shortName,
                        option.engine.sizeMb,
                        stringResource(if (installed) R.string.label_on_this_phone else R.string.label_one_download)
                            .let { " · $it" },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = muted.copy(alpha = 0.8f),
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}
