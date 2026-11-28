package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.NativeScheduled
import io.github.bickworld555.hiddenchat.R
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings › Chats › Scheduled messages (migration W5) — the native manager for the messages waiting to send. Loads
 * from the audited server (NativeScheduled.list → GET /api/v1/scheduled) and cancels one from the trailing trash
 * (DELETE /api/v1/scheduled/<id>). Creation stays in the conversation (long-press Send → NativeSend.scheduleText); the
 * server has no reschedule/edit endpoint, so a queued time is changed by cancelling and scheduling again. [nameFor]
 * resolves a recipient id to a display name. The body stays E2E-sealed (shown as a lock), like the server stores it.
 */
@Composable
fun ScheduledScreen(nameFor: (String) -> String, onBack: () -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<NativeScheduled.ScheduledItem>?>(null) }
    val timeFormat = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
    LaunchedEffect(Unit) {
        items = withContext(Dispatchers.IO) { NativeScheduled.list(context) ?: emptyList() }
    }

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader(stringResource(R.string.scheduled_title), onBack)
        val list = items
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("…", color = waSub(), fontSize = 15.sp)
            }
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.scheduled_empty), color = waSub(), fontSize = 15.sp)
            }
            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { item ->
                    ScheduledRow(
                        name = nameFor(item.receiverId),
                        time = timeFormat.format(java.util.Date(item.sendAt)),
                        sealed = stringResource(R.string.scheduled_sealed),
                        onCancel = {
                            val id = item.id
                            Thread({ NativeScheduled.cancel(context, id) }, "native-sched-cancel").start()
                            items = list.filterNot { it.id == id }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduledRow(name: String, time: String, sealed: String, onCancel: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Schedule, contentDescription = null, tint = waSub(), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text("$name · $time", color = waText(), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sealed, color = waSub(), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onCancel) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Cancel", tint = waSub(), modifier = Modifier.size(22.dp))
        }
    }
}
