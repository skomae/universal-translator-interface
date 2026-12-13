package com.voicepad.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voicepad.app.R
import com.voicepad.app.TranslatorHost
import com.voicepad.app.trip.TripCheck
import com.voicepad.app.trip.TripCheck.Item
import com.voicepad.app.trip.TripCheck.Status
import kotlinx.coroutines.delay

private val READY_GREEN = Color(0xFF2E7D32)

/**
 * The trip check: is everything here to translate Chinese ↔ English with no
 * network? One button gets what's missing, one tests it all for real.
 */
@Composable
fun TripCheckScreen(check: TripCheck, host: TranslatorHost, onClose: () -> Unit) {
    val state by check.state.collectAsStateWithLifecycle()
    val hostState by host.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var optional by rememberSaveable { mutableStateOf(true) }
    var online by remember { mutableStateOf(check.online()) }
    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        check.refresh()
        // Airplane mode can be switched on while this screen is open.
        while (true) {
            online = check.online()
            delay(2_000)
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(horizontal = 4.dp),
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
                Text(stringResource(R.string.trip_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp))
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item { Verdict(state, online) }
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { check.getEverything(optional) },
                                enabled = !state.busy,
                                modifier = Modifier.weight(1f).height(52.dp),
                            ) { Text(stringResource(R.string.trip_get_everything)) }
                            OutlinedButton(
                                onClick = { check.testEverything() },
                                enabled = !state.busy,
                                modifier = Modifier.weight(1f).height(52.dp),
                            ) { Text(stringResource(R.string.trip_test_everything)) }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { optional = !optional }.padding(top = 4.dp),
                        ) {
                            Checkbox(checked = optional, onCheckedChange = { optional = it })
                            Text(stringResource(R.string.trip_include_optional), style = MaterialTheme.typography.bodyMedium)
                        }
                        state.doing?.let { doing ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(doing, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(
                                    stringResource(R.string.action_cancel),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { check.cancel() }.padding(8.dp),
                                )
                            }
                        }
                    }
                }
                items(Item.entries.toList()) { item -> ItemRow(item, state.items[item] ?: Status.Unknown) }
                item {
                    val turns = hostState.recentTurnMs
                    if (turns.isNotEmpty()) {
                        Text(
                            stringResource(R.string.trip_speed, turns.average().toLong(), hostState.lastTurnEngine ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                    Text(
                        stringResource(R.string.trip_tips),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Verdict(state: TripCheck.State, online: Boolean) {
    val context = LocalContext.current
    val ready = state.ready
    val missing = state.missing.size
    val failed = state.items.count { (item, s) -> item.required && s is Status.Failed }
    val (title, color) = when {
        ready -> stringResource(R.string.trip_ready) to READY_GREEN
        failed > 0 -> stringResource(R.string.trip_failed, failed) to MaterialTheme.colorScheme.error
        missing > 0 -> stringResource(R.string.trip_missing, missing) to MaterialTheme.colorScheme.error
        else -> stringResource(R.string.trip_not_tested) to MaterialTheme.colorScheme.onSurface
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(color.copy(alpha = 0.10f), RoundedCornerShape(20.dp))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (ready) Icons.Default.FlightTakeoff else Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = color)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(if (online) R.string.trip_online else R.string.trip_offline),
            style = MaterialTheme.typography.bodyMedium,
        )
        state.lastPassedAt?.let { at ->
            Text(
                stringResource(
                    if (state.lastPassedOffline) R.string.trip_last_passed_offline else R.string.trip_last_passed_online,
                    historyDate(context, at),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (ready && online) {
            Text(
                stringResource(R.string.trip_airplane_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun ItemRow(item: Item, status: Status) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val (icon, tint) = when (status) {
        is Status.Passed -> Icons.Default.CheckCircle to READY_GREEN
        is Status.Failed -> Icons.Default.ErrorOutline to MaterialTheme.colorScheme.error
        is Status.Missing -> Icons.Default.CloudDownload to (if (item.required) MaterialTheme.colorScheme.error else muted)
        is Status.NotNeeded -> Icons.Default.RemoveCircleOutline to muted.copy(alpha = 0.6f)
        else -> Icons.Default.RadioButtonUnchecked to muted
    }
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (status is Status.Testing || (status is Status.Installing && status.progress == null)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                TripCheck.label(item) + if (item.required) "" else " · " + stringResource(R.string.trip_optional),
                style = MaterialTheme.typography.bodyLarge,
            )
            val detail = when (status) {
                Status.Unknown -> null
                is Status.NotNeeded -> status.why
                is Status.Missing -> stringResource(R.string.trip_status_missing, status.size ?: "")
                Status.Present -> stringResource(R.string.trip_status_present)
                is Status.Installing -> stringResource(R.string.trip_status_installing)
                Status.Testing -> stringResource(R.string.trip_status_testing)
                is Status.Passed -> status.detail
                is Status.Failed -> status.message
            }
            detail?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status is Status.Failed) MaterialTheme.colorScheme.error else muted,
                )
            }
            if (status is Status.Installing && status.progress != null) {
                LinearProgressIndicator(
                    progress = { status.progress.toFloat() },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
        }
    }
}

/** The settings sheet's way into the trip check, with its verdict. */
@Composable
internal fun TripCheckRowInSettings(check: TripCheck, onOpen: () -> Unit) {
    val state by check.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { check.refresh() }
    val ready = state.ready
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 10.dp),
    ) {
        Icon(
            if (ready) Icons.Default.FlightTakeoff else Icons.Default.CloudDownload,
            contentDescription = null,
            tint = if (ready) READY_GREEN else MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.trip_title))
            Text(
                stringResource(if (ready) R.string.trip_ready else R.string.trip_settings_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}
