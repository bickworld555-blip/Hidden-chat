package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.MapsUgc
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.bickworld555.hiddenchat.NativeImage
import io.github.bickworld555.hiddenchat.ui.theme.waBadgeBg
import io.github.bickworld555.hiddenchat.ui.theme.waBadgeInk
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waLine
import io.github.bickworld555.hiddenchat.ui.theme.waNavActive
import io.github.bickworld555.hiddenchat.ui.theme.waNavBg
import io.github.bickworld555.hiddenchat.ui.theme.waNavInactive
import io.github.bickworld555.hiddenchat.ui.theme.waPanel
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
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
@Composable
fun ChatListScreen(
    chats: List<ChatRowData> = emptyList(),
    onOpenChat: (ChatRowData) -> Unit = {},
    onNewChat: () -> Unit = {},
    onNewGroup: () -> Unit = {},
    onOpenBroadcasts: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onShowWebTab: (String) -> Unit = {},
    onOpenCalls: () -> Unit = {},
    onOpenUpdates: () -> Unit = {},
    onOpenTools: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    val filtered = remember(chats, query) {
        val q = query.trim()
        if (q.isEmpty()) chats else chats.filter { it.name.contains(q, ignoreCase = true) || it.lastMessage.contains(q, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        // Header (.wa-list-header): the brand mark + the accent-coloured title (22px/700, --wa-green), then the ⋮ menu.
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark()
            Spacer(Modifier.width(10.dp))
            Text(
                "Hidden Messenger",
                color = waGreen(), fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Box {
                Box(modifier = Modifier.size(40.dp).clip(CircleShape).clickable { menuOpen = true }, contentAlignment = Alignment.Center) {
                    Text("⋮", color = waSub(), fontSize = 22.sp)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("New group") }, onClick = { menuOpen = false; onNewGroup() })
                    DropdownMenuItem(text = { Text(stringResource(io.github.bickworld555.hiddenchat.R.string.broadcast_menu)) }, onClick = { menuOpen = false; onOpenBroadcasts() })
                    DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false; onOpenSettings() })
                }
            }
        }
        // Search pill (.wa-search): rounded 22, --wa-panel background, 44 high, 15px text.
        SearchPill(query, onChange = { query = it })
        // The list (.wa-rows) — no dividers between rows, just the row content; with the FAB overlaid bottom-right.
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (query.isBlank()) "No chats yet" else "No chats found", color = waSub(), fontSize = 15.sp)
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filtered) { chat -> ChatRow(chat) { onOpenChat(chat) } }
                }
            }
            FloatingActionButton(
                onClick = onNewChat,
                containerColor = waGreen(), contentColor = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            ) { Icon(Icons.Outlined.MapsUgc, contentDescription = "New chat", modifier = Modifier.size(24.dp)) }
        }
        // Bottom nav (.mobile-bottom-nav).
        HomeBottomNav(selected = "chats", onChats = {}, onCalls = onOpenCalls, onUpdates = onOpenUpdates, onTools = onOpenTools)
    }
}

/** The app's brand mark — a small rounded accent square with the "H" monogram (the web BrandMark, src/components/BrandMark.jsx). */
@Composable
internal fun BrandMark() {
    Box(
        modifier = Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(waGreen()),
        contentAlignment = Alignment.Center,
    ) { Text("H", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
}

/** The search pill (.wa-search): a --wa-panel rounded field with a search glyph and 15px text — not an outlined box. */
@Composable
internal fun SearchPill(value: String, onChange: (String) -> Unit, placeholder: String = "Search") {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, top = 6.dp, end = 14.dp, bottom = 8.dp)
            .height(44.dp).clip(RoundedCornerShape(22.dp)).background(waPanel()).padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, contentDescription = null, tint = waSub(), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, color = waSub(), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = true,
                textStyle = TextStyle(color = waText(), fontSize = 15.sp),
                cursorBrush = SolidColor(waGreen()),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** The bottom tab bar (.mobile-bottom-nav): --wa-bg/panel background, a hairline top border, four tabs whose label turns
 *  the active accent colour. Shared by the Chats and Calls screens. */
@Composable
fun HomeBottomNav(selected: String, onChats: () -> Unit, onCalls: () -> Unit, onUpdates: () -> Unit, onTools: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().background(waNavBg())) {
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(waLine()))
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The web's lucide icons (MobileBottomNav.jsx): MessageCircle / Phone / CircleDashed / Store.
            HomeTab(Icons.Outlined.ChatBubbleOutline, "Chats", selected == "chats", onChats)
            HomeTab(Icons.Outlined.Call, "Calls", selected == "calls", onCalls)
            HomeTab(Icons.Outlined.RadioButtonUnchecked, "Updates", selected == "updates", onUpdates)
            HomeTab(Icons.Outlined.Storefront, "Tools", selected == "tools", onTools)
        }
    }
}

@Composable
private fun RowScope.HomeTab(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) waNavActive() else waNavInactive()
    Column(
        modifier = Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp, color = tint)
    }
}

/** A chat row (.wa-row): 52px avatar, a two-line body — name (16.5/500) + time on top, preview (14/--wa-sub) + unread
 *  badge below — exactly as the web lays it out, with no divider between rows. */
@Composable
private fun ChatRow(chat: ChatRowData, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(chat.name, chat.avatar, size = 52)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    chat.name, color = waText(), fontWeight = FontWeight.Medium, fontSize = 16.5.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(chat.time, color = if (chat.unread > 0) waGreen() else waSub(), fontSize = 12.sp, maxLines = 1)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    chat.lastMessage, color = waSub(), fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (chat.unread > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier.heightIn(min = 20.dp).widthIn(min = 20.dp).clip(RoundedCornerShape(10.dp)).background(waBadgeBg()).padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("${chat.unread}", color = waBadgeInk(), fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
internal fun ContactAvatar(name: String, avatar: String? = null, size: Int = 48) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val url = remember(avatar) { NativeImage.url(context, avatar) }
    val initials = name.trim().split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("").uppercase()
    // Soft pastel avatars with dark ink, matching the web (.avatar-blue/green/coral/yellow/violet in src/styles.css).
    val palette = listOf(
        Color(0xFFDFE6F3) to Color(0xFF4B5C82), // blue
        Color(0xFFDEE4EB) to Color(0xFF43546B), // green
        Color(0xFFF4E3DD) to Color(0xFF995D4C), // coral
        Color(0xFFF0EAD8) to Color(0xFF7D6938), // yellow
        Color(0xFFE9E3ED) to Color(0xFF6A587B), // violet
    )
    val (bg, ink) = palette[(name.hashCode() and 0x7FFFFFFF) % palette.size]
    Box(
        modifier = Modifier.clip(CircleShape).background(bg).size(size.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials.ifEmpty { "?" }, color = ink, fontWeight = FontWeight.SemiBold, fontSize = (size * 0.29f).sp)
        if (url != null) {
            coil.compose.AsyncImage(
                model = url,
                imageLoader = NativeImage.loader(context),
                contentDescription = null,
                modifier = Modifier.size(size.dp).clip(CircleShape),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        }
    }
}
