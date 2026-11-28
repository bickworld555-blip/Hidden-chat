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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One person in the native new-chat picker (Step 5), mirrored from the web app's chats + known people. */
data class ContactRowData(val id: String, val name: String, val avatar: String = "")

/**
 * The native new-chat picker (Step 5): the people the user can start or continue a conversation with. Lists the known
 * people (chats + contacts, mirrored to the native store), filters as the user types, and looks up someone brand-new by
 * exact @username or 10-digit account id (NativeLookup). Picking anyone opens its conversation. Styled to mirror the
 * web contact picker (.wa-info-header + .wa-search + .wa-row rows).
 */
@Composable
fun NewChatScreen(contacts: List<ContactRowData>, onPick: (ContactRowData) -> Unit, onBack: () -> Unit, onNewGroup: (() -> Unit)? = null) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<ContactRowData?>(null) }
    var searching by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // Debounced account lookup: only for a whole username/id, off the main thread, and never a duplicate of someone known.
    LaunchedEffect(query) {
        found = null
        val handle = NativeLookup.handleFrom(query)
        if (handle.isEmpty()) { searching = false; return@LaunchedEffect }
        searching = true
        delay(400)
        val person = withContext(Dispatchers.IO) { runCatching { NativeLookup.account(context, query) }.getOrNull() }
        found = person?.takeIf { p -> contacts.none { it.id == p.id } }
        searching = false
    }

    val filtered = remember(contacts, query) {
        val q = query.trim()
        if (q.isEmpty()) contacts
        else contacts.filter { it.name.contains(q, ignoreCase = true) || it.id.contains(q, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("New chat", onBack)
        SearchPill(query, onChange = { query = it }, placeholder = "Search name, @username or 10-digit ID")
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            // Start a native group (Stage 1): shown at the top when allowed and not mid-lookup.
            if (onNewGroup != null && query.isBlank()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onNewGroup).padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(waGreen()), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Group, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Text("New group", color = waGreen(), fontWeight = FontWeight.Medium, fontSize = 16.sp)
                    }
                }
            }
            found?.let { person -> item { PickerRow(person.name, person.avatar, onClick = { onPick(person) }) } }
            items(filtered) { contact -> PickerRow(contact.name, contact.avatar, onClick = { onPick(contact) }) }
            if (found == null && filtered.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            when {
                                searching -> "Searching…"
                                query.isBlank() -> "No contacts yet"
                                NativeLookup.handleFrom(query).isEmpty() -> "Type a full @username or 10-digit ID"
                                else -> "No one found"
                            },
                            color = waSub(), fontSize = 15.sp,
                        )
                    }
                }
            }
        }
    }
}
