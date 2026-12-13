package com.voicepad.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voicepad.app.R
import com.voicepad.app.bump.BumpSession
import com.voicepad.app.conversation.LanguageNames

/**
 * Two phones, paired by knocking them together: no code to read out, nothing to
 * type. The sheet says what to do, whether this phone felt the knock, and gives
 * one way out at every stage.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun BumpSheet(
    state: BumpSession.State,
    /** This phone's wearer's language: the only one this dialog asks about. */
    myLanguage: String,
    onPickLanguage: (String) -> Unit,
    onRetry: () -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var picking by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.bump_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.bump_intro),
                style = MaterialTheme.typography.bodySmall, color = muted,
                modifier = Modifier.padding(top = 4.dp),
            )
            // The wearer's own language, and only that: the other phone's speech arrives
            // tagged with whatever language it was heard in.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.label_you_speak), Modifier.weight(1f))
                OutlinedButton(onClick = { picking = true }) { Text(LanguageNames.english(myLanguage)) }
            }

            when (state.phase) {
                // Opening the dialog is the start: the pool is joined from the moment it
                // appears, so this state is only the first few hundred milliseconds.
                BumpSession.Phase.IDLE, BumpSession.Phase.CLOSED, BumpSession.Phase.CONNECTING -> {
                    Line(stringResource(R.string.bump_connecting))
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.padding(top = 12.dp)) {
                        Text(stringResource(R.string.bump_cancel))
                    }
                }

                BumpSession.Phase.WAITING -> {
                    // The whole instruction, in the size a phone being knocked together
                    // can still be read at.
                    Text(
                        stringResource(R.string.bump_waiting),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                    Text(
                        stringResource(R.string.bump_waiting_hint),
                        style = MaterialTheme.typography.bodySmall, color = muted,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    if (state.bumpsSent > 0) {
                        Text(
                            stringResource(
                                if (state.bumpsSent == 1) R.string.bump_heard_one else R.string.bump_heard_many,
                                state.bumpsSent,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.padding(top = 12.dp)) {
                        Text(stringResource(R.string.bump_cancel))
                    }
                }

                BumpSession.Phase.PAIRED -> {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
                        Icon(
                            Icons.Default.CheckCircle, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp),
                        )
                        Text(
                            state.peerName?.let { stringResource(R.string.bump_paired, it) }
                                ?: stringResource(R.string.bump_paired_unnamed),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    OutlinedButton(onClick = onStop, modifier = Modifier.padding(top = 12.dp)) {
                        Text(stringResource(R.string.bump_stop))
                    }
                }

                BumpSession.Phase.PEER_LEFT, BumpSession.Phase.FAILED -> {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
                        Icon(
                            Icons.Default.LinkOff, contentDescription = null,
                            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp),
                        )
                        Text(
                            stringResource(
                                if (state.phase == BumpSession.Phase.PEER_LEFT) R.string.bump_peer_left else R.string.bump_failed,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    state.error?.takeIf { state.phase == BumpSession.Phase.FAILED && it != "room_full" }?.let { reason ->
                        Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                        Button(onClick = onRetry) { Text(stringResource(R.string.bump_try_again)) }
                        OutlinedButton(onClick = onStop) { Text(stringResource(R.string.bump_stop)) }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(top = 18.dp))
            Text(
                stringResource(R.string.bump_privacy),
                style = MaterialTheme.typography.bodySmall, color = muted,
                modifier = Modifier.padding(top = 10.dp, bottom = 28.dp),
            )
        }
    }
    if (picking) {
        LanguagePickerDialog(
            title = stringResource(R.string.label_you_speak),
            selected = myLanguage,
            onPick = { code -> onPickLanguage(code); picking = false },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun Line(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * The one line above the control strip while a two-phone session is running:
 * what state it's in, and the way out.
 */
@Composable
internal fun BumpStrip(
    state: BumpSession.State,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    onCancel: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = when (state.phase) {
        BumpSession.Phase.PAIRED -> MaterialTheme.colorScheme.primary
        BumpSession.Phase.PEER_LEFT, BumpSession.Phase.FAILED -> MaterialTheme.colorScheme.error
        else -> muted
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = buildString {
                append(stringResource(R.string.bump_title))
                append(" · ")
                append(
                    when (state.phase) {
                        BumpSession.Phase.CONNECTING -> stringResource(R.string.bump_connecting)
                        BumpSession.Phase.WAITING -> stringResource(R.string.bump_strip_waiting)
                        BumpSession.Phase.PAIRED -> state.peerName?.let { stringResource(R.string.bump_strip_paired, it) }
                            ?: stringResource(R.string.bump_paired_unnamed)
                        BumpSession.Phase.PEER_LEFT -> stringResource(R.string.bump_strip_peer_left)
                        BumpSession.Phase.FAILED -> stringResource(R.string.bump_strip_failed)
                        else -> stringResource(R.string.bump_waiting)
                    },
                )
            },
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onOpen) { Text(stringResource(R.string.action_change)) }
        if (state.paired) {
            TextButton(onClick = onStop) { Text(stringResource(R.string.bump_stop)) }
        } else {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.bump_cancel)) }
        }
    }
}
