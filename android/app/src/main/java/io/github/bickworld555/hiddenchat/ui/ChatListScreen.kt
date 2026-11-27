package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.bickworld555.hiddenchat.NativeImage
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One chat row's data the native UI shows (Step 5 data seam), mirrored from the web app's chat list. */
data class ChatRowData(val id: String, val name: String, val lastMessage: String, val time: String, val unread: Int = 0, val avatar: String = "")

/**
 * The native home shell — the WhatsApp Business-style layout the web app already uses: a bottom navigation bar
 * (Chats · Calls · Updates · Tools), a top bar with a search affordance and a ⋮ overflow (New group, Settings), and a
 * compose FAB on the Chats tab. Chats is the live conversation list (from [NativeStore.chats]); Calls lists contacts
 * with one-tap voice/video (the same requestCall flow the conversation header uses); Updates and Tools are the
 * remaining sections. The conversation, attachment and call flows are unchanged — this only restructures the home list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    chats: List<ChatRowData> = emptyList(),
    contacts: List<ContactRowData> = emptyList(),
    onOpenChat: (ChatRowData) -> Unit = {},
    onNewChat: () -> Unit = {},
    onNewGroup: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenDevices: () -> Unit = {},
    onStartCall: (String, Boolean) -> Unit = { _, _ -> },
) {
    var tab by remember { mutableStateOf("chats") }
    var query by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    val title = when (tab) { "calls" -> "Calls"; "updates" -> "Updates"; "tools" -> "Tools"; else -> "Hidden Messenger" }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = { menuOpen = true }) {
                        Text("⋮", color = MaterialTheme.colorScheme.onSurface, fontSize = 22.sp)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("New group") }, onClick = { menuOpen = false; onNewGroup() })
                        DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false; onOpenSettings() })
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                HomeTab(tab == "chats", "💬", "Chats") { tab = "chats" }
                HomeTab(tab == "calls", "📞", "Calls") { tab = "calls" }
                HomeTab(tab == "updates", "🟢", "Updates") { tab = "updates" }
                HomeTab(tab == "tools", "🧰", "Tools") { tab = "tools" }
            }
        },
        floatingActionButton = {
            if (tab == "chats") {
                FloatingActionButton(
                    onClick = onNewChat,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) { Text("+", fontSize = 26.sp) }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                "calls" -> CallsTab(contacts, onStartCall)
                "updates" -> UpdatesTab()
                "tools" -> ToolsTab(onNewGroup = onNewGroup, onOpenProfile = onOpenProfile, onOpenDevices = onOpenDevices, onOpenSettings = onOpenSettings)
                else -> ChatsTab(chats, query, onQuery = { query = it }, onOpenChat = onOpenChat)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.HomeTab(selected: Boolean, icon: String, label: String, onClick: () -> Unit) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Text(icon, fontSize = 18.sp) },
        label = { Text(label, fontSize = 11.sp) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatsTab(chats: List<ChatRowData>, query: String, onQuery: (String) -> Unit, onOpenChat: (ChatRowData) -> Unit) {
    val filtered = remember(chats, query) {
        val q = query.trim()
        if (q.isEmpty()) chats else chats.filter { it.name.contains(q, ignoreCase = true) || it.lastMessage.contains(q, ignoreCase = true) }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            placeholder = { Text("Search") },
        )
        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (query.isBlank()) "No chats yet" else "No chats found", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(filtered) { chat ->
                    ChatRow(chat, onClick = { onOpenChat(chat) })
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
                }
            }
        }
    }
}

@Composable
private fun CallsTab(contacts: List<ContactRowData>, onStartCall: (String, Boolean) -> Unit) {
    if (contacts.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No one to call yet", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(contacts) { contact ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ContactAvatar(contact.name, contact.avatar)
                Spacer(Modifier.width(14.dp))
                Text(contact.name, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = { onStartCall(contact.id, false) }) { Text("📞", fontSize = 20.sp) }
                IconButton(onClick = { onStartCall(contact.id, true) }) { Text("🎥", fontSize = 20.sp) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
        }
    }
}

@Composable
private fun UpdatesTab() {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("🟢", fontSize = 40.sp)
            Spacer(Modifier.size(12.dp))
            Text("No updates", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            Spacer(Modifier.size(6.dp))
            Text(
                "Status updates aren't part of Hidden Messenger — no public feeds, by design.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ToolsTab(onNewGroup: () -> Unit, onOpenProfile: () -> Unit, onOpenDevices: () -> Unit, onOpenSettings: () -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item { ToolRow("👥", "New group", "Start a group conversation", onNewGroup) }
        item { ToolRow("🙂", "Profile", "Your name, username and photo", onOpenProfile) }
        item { ToolRow("💻", "Linked devices", "Where you're signed in", onOpenDevices) }
        item { ToolRow("⚙", "Settings", "Privacy, security and account", onOpenSettings) }
    }
}

@Composable
private fun ToolRow(icon: String, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(icon, fontSize = 22.sp)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Medium, fontSize = 16.sp)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
}

@Composable
private fun ChatRow(chat: ChatRowData, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(chat.name, chat.avatar)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                chat.name,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Medium,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                chat.lastMessage,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(chat.time, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            if (chat.unread > 0) {
                Spacer(Modifier.size(6.dp))
                Box(
                    modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary).size(20.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("${chat.unread}", color = MaterialTheme.colorScheme.onPrimary, fontSize = 11.sp) }
            }
        }
    }
}

@Composable
internal fun ContactAvatar(name: String, avatar: String? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val url = remember(avatar) { NativeImage.url(context, avatar) }
    val initials = name.trim().split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("").uppercase()
    val palette = listOf(Color(0xFF2674D9), Color(0xFF1B8A6B), Color(0xFFB8641B), Color(0xFF8A1B6B), Color(0xFF1B6B8A))
    val color = palette[(name.hashCode() and 0x7FFFFFFF) % palette.size]
    Box(
        modifier = Modifier.clip(CircleShape).background(color).size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Initials show while the photo loads or if there is none; the photo (when it loads) draws over them.
        Text(initials.ifEmpty { "?" }, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        if (url != null) {
            coil.compose.AsyncImage(
                model = url,
                imageLoader = NativeImage.loader(context),
                contentDescription = null,
                modifier = Modifier.size(48.dp).clip(CircleShape),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        }
    }
}
