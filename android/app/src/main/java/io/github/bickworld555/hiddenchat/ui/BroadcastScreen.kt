package io.github.bickworld555.hiddenchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.NativeBroadcasts
import io.github.bickworld555.hiddenchat.R
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Broadcast lists (migration W6) — native management + fan-out. Reached from the chat-list ⋮ menu. Three views in one
 * screen: the lists, an open list (members + compose → NativeBroadcasts.send fans the message out as a normal direct
 * message to each recipient who saved you), and the editor (name + a contact checklist → create/update). All server
 * calls are the audited /api/v1/broadcasts REST; the send reuses the proven native 1:1 send.
 */
@Composable
fun BroadcastScreen(contacts: List<ContactRowData>, onBack: () -> Unit) {
    val context = LocalContext.current
    var lists by remember { mutableStateOf<List<NativeBroadcasts.BroadcastList>?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(reload) {
        lists = withContext(Dispatchers.IO) { NativeBroadcasts.list(context) ?: emptyList() }
    }

    // "list" | "open" | "edit"
    var mode by remember { mutableStateOf("list") }
    var openList by remember { mutableStateOf<NativeBroadcasts.BroadcastList?>(null) }
    var editId by remember { mutableStateOf<String?>(null) }
    var editName by remember { mutableStateOf("") }
    var editMembers by remember { mutableStateOf(setOf<String>()) }
    // An open list returns to the lists; the editor returns to where it was opened from.
    BackHandler(enabled = mode != "list") { mode = if (mode == "edit" && openList != null) "open" else "list" }

    when (mode) {
        "edit" -> BroadcastEditView(
            titleNew = editId == null,
            name = editName,
            onName = { editName = it },
            contacts = contacts,
            selected = editMembers,
            onToggle = { id -> editMembers = if (id in editMembers) editMembers - id else editMembers + id },
            onBack = { mode = if (openList != null && editId != null) "open" else "list" },
            onSave = {
                val id = editId; val name = editName.trim(); val ids = editMembers.toList()
                Thread({
                    if (id == null) NativeBroadcasts.create(context, name, ids) else NativeBroadcasts.update(context, id, name, ids)
                }, "native-broadcast-save").start()
                mode = "list"; openList = null; reload++
            },
        )
        "open" -> {
            val list = openList
            if (list == null) { mode = "list" } else BroadcastOpenView(
                list = list,
                onBack = { mode = "list" },
                onEdit = { editId = list.id; editName = list.name; editMembers = list.members.map { it.id }.toSet(); mode = "edit" },
                onSend = { text ->
                    Thread({
                        val n = NativeBroadcasts.send(context, list, text)
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            android.widget.Toast.makeText(context, context.getString(R.string.broadcast_sent, n), android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }, "native-broadcast-send").start()
                },
            )
        }
        else -> BroadcastListView(
            lists = lists,
            onBack = onBack,
            onNew = { editId = null; editName = ""; editMembers = emptySet(); mode = "edit" },
            onOpen = { openList = it; mode = "open" },
            onDelete = { id ->
                Thread({ NativeBroadcasts.delete(context, id) }, "native-broadcast-del").start()
                lists = lists?.filterNot { it.id == id }
            },
        )
    }
}

@Composable
private fun BroadcastListView(
    lists: List<NativeBroadcasts.BroadcastList>?,
    onBack: () -> Unit,
    onNew: () -> Unit,
    onOpen: (NativeBroadcasts.BroadcastList) -> Unit,
    onDelete: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader(stringResource(R.string.broadcast_title), onBack)
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onNew).heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(waGreen()), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.broadcast_new), color = waText(), fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
        val items = lists
        when {
            items == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Text("…", color = waSub()) }
            items.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.broadcast_empty), color = waSub(), fontSize = 15.sp)
            }
            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(items, key = { it.id }) { list ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onOpen(list) }.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Campaign, contentDescription = null, tint = waSub(), modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(list.name, color = waText(), fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(list.members.joinToString(", ") { it.name }, color = waSub(), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { onDelete(list.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = waSub(), modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BroadcastOpenView(
    list: NativeBroadcasts.BroadcastList,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onSend: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader(list.name, onBack, trailing = {
            IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, contentDescription = "Edit", tint = waSub(), modifier = Modifier.size(22.dp)) }
        })
        Text(
            stringResource(R.string.broadcast_note),
            color = waSub(), fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(list.members, key = { it.id }) { member ->
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ContactAvatar(member.name, null, size = 40)
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(member.name, color = waText(), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = "@${member.username}" + if (!member.canReceive) " · " + stringResource(R.string.broadcast_not_saved) else ""
                        Text(sub, color = waSub(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.broadcast_compose_hint)) },
                modifier = Modifier.weight(1f),
                maxLines = 4,
            )
            IconButton(onClick = { if (text.isNotBlank()) { onSend(text.trim()); text = "" } }, enabled = text.isNotBlank()) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send", tint = if (text.isNotBlank()) waGreen() else waSub(), modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
private fun BroadcastEditView(
    titleNew: Boolean,
    name: String,
    onName: (String) -> Unit,
    contacts: List<ContactRowData>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
) {
    val canSave = name.trim().isNotEmpty() && selected.isNotEmpty()
    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader(stringResource(if (titleNew) R.string.broadcast_new else R.string.broadcast_edit), onBack, trailing = {
            IconButton(onClick = { if (canSave) onSave() }, enabled = canSave) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = stringResource(R.string.broadcast_save), tint = if (canSave) waGreen() else waSub(), modifier = Modifier.size(22.dp))
            }
        })
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            OutlinedTextField(
                value = name,
                onValueChange = onName,
                placeholder = { Text(stringResource(R.string.broadcast_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            contacts.forEach { contact ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onToggle(contact.id) }.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ContactAvatar(contact.name, contact.avatar, size = 40)
                    Spacer(Modifier.width(14.dp))
                    Text(contact.name, color = waText(), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Checkbox(
                        checked = contact.id in selected,
                        onCheckedChange = { onToggle(contact.id) },
                        colors = CheckboxDefaults.colors(checkedColor = waGreen()),
                    )
                }
            }
            Spacer(Modifier.size(16.dp))
        }
    }
}
