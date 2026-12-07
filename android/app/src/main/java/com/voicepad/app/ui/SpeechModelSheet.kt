package com.voicepad.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voicepad.app.R
import com.voicepad.app.transcription.EngineChoice

/**
 * The speech model list, shared by first-run setup and conversation settings:
 * the recommended model first, then everything else, with what's already on
 * the phone marked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeechModelSheet(
    selected: EngineChoice,
    recommended: EngineChoice,
    installed: Set<EngineChoice>,
    onSelect: (EngineChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    // Recommended first; the rest stay in the order the app knows them.
    val entries = remember(recommended) {
        listOf(recommended) + EngineChoice.entries.filterNot { it == recommended }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text(stringResource(R.string.settings_speech_model), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.speech_model_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            entries.forEach { engine ->
                ModelRow(
                    engine = engine,
                    selected = engine == selected,
                    recommended = engine == recommended,
                    installed = engine in installed,
                    onClick = { onSelect(engine) },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ModelRow(
    engine: EngineChoice,
    selected: Boolean,
    recommended: Boolean,
    installed: Boolean,
    onClick: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                engine.displayName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = stringResource(R.string.cd_in_use),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (recommended) {
                Text(
                    stringResource(R.string.label_recommended),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (installed) {
                Text(
                    stringResource(R.string.label_on_this_phone),
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                )
            }
        }
        Text(
            stringResource(R.string.model_row_detail, engine.sizeMb, engine.languages),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
    }
}
