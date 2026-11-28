package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.NativeStars
import io.github.bickworld555.hiddenchat.R
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings › Chats › Starred messages (migration W4) — the account's starred messages, native. Loads from the audited
 * server (NativeStars.list → GET /api/v1/stars), opens a starred message's chat on tap, and unstars from the trailing
 * ★. Mirrors the web StarredMessages.jsx. [reloadKey] re-fetches (e.g. after a message is starred elsewhere).
 */
@Composable
fun StarredScreen(reloadKey: Int, onOpen: (String, String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<NativeStars.StarItem>?>(null) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(reloadKey, refresh) {
        items = withContext(Dispatchers.IO) { NativeStars.list(context) ?: emptyList() }
    }

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader(stringResource(R.string.starred_title), onBack)
        val list = items
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("…", color = waSub(), fontSize = 15.sp)
            }
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.starred_empty), color = waSub(), fontSize = 15.sp)
            }
            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(list, key = { it.messageId }) { item ->
                    StarredRow(
                        item = item,
                        onOpen = { onOpen(item.chatKey, item.messageId) },
                        onUnstar = {
                            Thread({ NativeStars.unstar(context, item.messageId) }, "native-unstar").start()
                            // Drop it locally at once; the server broadcast keeps the other devices in sync.
                            items = list.filterNot { it.messageId == item.messageId }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun StarredRow(item: NativeStars.StarItem, onOpen: () -> Unit, onUnstar: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Star, contentDescription = null, tint = waGreen(), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            val head = if (!item.groupName.isNullOrBlank()) "${item.senderName} · ${item.groupName}" else item.senderName
            if (head.isNotBlank()) Text(head, color = waText(), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.preview, color = waSub(), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onUnstar) {
            Icon(Icons.Filled.Star, contentDescription = "Unstar", tint = waSub(), modifier = Modifier.size(20.dp))
        }
    }
}
