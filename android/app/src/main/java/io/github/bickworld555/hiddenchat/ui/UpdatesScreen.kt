package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.NativeStatus
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waLine
import io.github.bickworld555.hiddenchat.ui.theme.waPanel
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText

private val RingNew = Color(0xFF2674D9)
private val RingSeen = Color(0xFF8696A0)

/**
 * The native Updates tab — a faithful port of the web UpdatesView (src/components/UpdatesView.jsx): a "Status" row of
 * tall status cards (My status + contacts', new ones with a blue ring, seen ones grey), then a "Channels" section, with
 * the text/camera status FABs, and the shared bottom nav. The feed metadata (who / when / seen, channel names) is read
 * natively (NativeStatus → GET /api/v1/statuses, /api/v1/channels); the status CONTENT is end-to-end encrypted, so
 * viewing a story, posting one, or opening a channel hands off to the audited WebView engine ([onOpenWeb]).
 */
@Composable
fun UpdatesScreen(
    feed: NativeStatus.Feed?,
    channels: List<NativeStatus.Channel>,
    onOpenWeb: () -> Unit,
    onChats: () -> Unit,
    onCalls: () -> Unit,
    onOpenTools: () -> Unit = {},
    onShowWebTab: (String) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        // Header (.updates-header): "Updates" 22/700 + the ⋮ menu. A top-level tab, so no back arrow.
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Updates", color = waText(), fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, modifier = Modifier.weight(1f))
            Box {
                Box(modifier = Modifier.size(40.dp).clip(CircleShape).clickable { menuOpen = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Menu", tint = waSub(), modifier = Modifier.size(22.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Status privacy") }, onClick = { menuOpen = false; onOpenWeb() })
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Text("Status", color = waText(), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 4.dp))
                LazyRow(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { StatusCard("You", "", ring = if (feed?.hasMine == true) RingNew else null, add = feed?.hasMine != true, name = if (feed?.hasMine == true) "My status" else "Add status", onClick = onOpenWeb) }
                    items(feed?.recent ?: emptyList()) { e -> StatusCard(e.name, e.avatar, ring = RingNew, add = false, name = e.name, onClick = onOpenWeb) }
                    items(feed?.seen ?: emptyList()) { e -> StatusCard(e.name, e.avatar, ring = RingSeen, add = false, name = e.name, onClick = onOpenWeb) }
                }
                if (feed != null && feed.recent.isEmpty() && feed.seen.isEmpty()) {
                    Text("Status updates from your contacts appear here for 24 hours.", color = waSub(), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                }

                // Channels (.updates-channels).
                Text("Channels", color = waText(), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 4.dp))
                if (channels.isEmpty()) {
                    Text("Stay up to date on topics that matter to you. Find channels to follow below.", color = waSub(), fontSize = 13.5.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                } else {
                    channels.forEach { ch -> ChannelRow(ch, onClick = onOpenWeb) }
                }
                ChannelsButton("Explore more", quiet = false, onClick = onOpenWeb)
                ChannelsButton("Create channel", quiet = true, onClick = onOpenWeb)
                Spacer(Modifier.height(90.dp))
            }

            // Status FABs (.status-fabs): a small text-status button above the camera button, bottom-right.
            Column(modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(waPanel()).clickable(onClick = onOpenWeb), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Write a text status", tint = waText(), modifier = Modifier.size(20.dp))
                }
                Box(modifier = Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(waGreen()).clickable(onClick = onOpenWeb), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.PhotoCamera, contentDescription = "Post a photo or video status", tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
        }

        HomeBottomNav(selected = "updates", onChats = onChats, onCalls = onCalls, onUpdates = {}, onTools = onOpenTools)
    }
}

/** A tall 92×148 status card (.status-card): the ringed avatar with the name at the bottom, and a + badge for Add. */
@Composable
private fun StatusCard(avatarName: String, avatar: String, ring: Color?, add: Boolean, name: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.width(92.dp).height(148.dp).clip(RoundedCornerShape(14.dp)).background(waPanel()).clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp)) {
            if (ring != null) {
                Box(modifier = Modifier.size(58.dp).clip(CircleShape).background(ring).padding(3.dp), contentAlignment = Alignment.Center) {
                    ContactAvatar(avatarName, avatar, size = 50)
                }
            } else {
                ContactAvatar(avatarName, avatar, size = 54)
            }
            if (add) {
                Box(
                    modifier = Modifier.align(Alignment.BottomEnd).size(26.dp).clip(CircleShape).background(waBg()).padding(2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(modifier = Modifier.size(22.dp).clip(CircleShape).background(waGreen()), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
        Text(
            name, color = waText(), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        )
    }
}

/** A channel row (.status-row-main .updates-channel): a gradient monogram icon + name + subtitle + time. */
@Composable
private fun ChannelRow(channel: NativeStatus.Channel, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1A73E8)), contentAlignment = Alignment.Center) {
            Text(channel.name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(channel.name, color = waText(), fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(channel.subtitle, color = waSub(), fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (channel.time.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(channel.time, color = waSub(), fontSize = 12.sp)
        }
    }
}

/** A channels action button (.updates-channels-button): an accent pill, outlined or quiet. */
@Composable
private fun ChannelsButton(label: String, quiet: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(22.dp))
            .then(if (quiet) Modifier else Modifier.border(1.dp, waLine(), RoundedCornerShape(22.dp)))
            .clickable(onClick = onClick).padding(vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = waGreen(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}
