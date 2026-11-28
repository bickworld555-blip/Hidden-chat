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
 * The native home, mirroring the web app's own layout (src/components/MobileBottomNav.jsx): the same bottom navigation
 * (Chats · Calls · Updates · Tools) and a Chats top bar with a search field + a ⋮ overflow. The native UI owns the
 * CHATS experience natively (the list + the conversation + the composer). The other three tabs are rich web views
 * (CallsView / UpdatesView / ToolsView — call history, status, the business hub); rather than re-invent them, selecting
 * one hands off to the real WebView on that tab ([onShowWebTab]), so nothing the WebView has is changed or dropped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    chats: List<ChatRowData> = emptyList(),
    onOpenChat: (ChatRowData) -> Unit = {},
    onNewChat: () -> Unit = {},
    onNewGroup: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onShowWebTab: (String) -> Unit = {},
    onOpenCalls: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    val filtered = remember(chats, query) {
        val q = query.trim()
        if (q.isEmpty()) chats else chats.filter { it.name.contains(q, ignoreCase = true) || it.lastMessage.contains(q, ignoreCase = true) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Hidden Messenger", fontWeight = FontWeight.SemiBold) },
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
                // Chats is the native tab (always selected here); the others open the real WebView view on that tab,
                // matching src/components/MobileBottomNav.jsx (ids chats / calls / updates / business[=Tools]).
                HomeTab(selected = true, icon = "💬", label = "Chats", onClick = {})
                HomeTab(selected = false, icon = "📞", label = "Calls", onClick = onOpenCalls)
                HomeTab(selected = false, icon = "◌", label = "Updates", onClick = { onShowWebTab("updates") })
                HomeTab(selected = false, icon = "🏪", label = "Tools", onClick = { onShowWebTab("business") })
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNewChat,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Text("+", fontSize = 26.sp) }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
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
}

@Composable
internal fun androidx.compose.foundation.layout.RowScope.HomeTab(selected: Boolean, icon: String, label: String, onClick: () -> Unit) {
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
    // Soft pastel avatars with dark ink, matching the web (.avatar-blue/green/coral/yellow/violet in src/styles.css)
    // same-to-same, rather than bold saturated fills.
    val palette = listOf(
        Color(0xFFDFE6F3) to Color(0xFF4B5C82), // blue
        Color(0xFFDEE4EB) to Color(0xFF43546B), // green
        Color(0xFFF4E3DD) to Color(0xFF995D4C), // coral
        Color(0xFFF0EAD8) to Color(0xFF7D6938), // yellow
        Color(0xFFE9E3ED) to Color(0xFF6A587B), // violet
    )
    val (bg, ink) = palette[(name.hashCode() and 0x7FFFFFFF) % palette.size]
    Box(
        modifier = Modifier.clip(CircleShape).background(bg).size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Initials show while the photo loads or if there is none; the photo (when it loads) draws over them.
        Text(initials.ifEmpty { "?" }, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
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
