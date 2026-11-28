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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.WavingHand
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waLine
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText

/**
 * The native Tools tab — a faithful port of the web's phone Tools tab (the inline BusinessTools menu,
 * src/components/parity/BusinessTools.jsx GROUPS): three sections ("Grow your business", "Organise your chats",
 * "Manage your account") of .hm-menu-list rows (a 22dp icon, a strong label + muted detail, and a chevron), with the
 * shared bottom nav (Tools selected). Every inner option — catalogue, labels, greeting/away auto-messages, short link,
 * broadcasts, lists — reads or writes business data behind the audited E2E engine and its forms, so tapping any row
 * (or the ⋮ menu) hands off to the WebView Tools tab ([onOpenWeb]); this screen itself touches no business data.
 */
@Composable
fun ToolsScreen(
    onOpenWeb: () -> Unit,
    onChats: () -> Unit,
    onCalls: () -> Unit,
    onUpdates: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        // Header (Panel inline, title "Tools"): a top-level tab, so no back arrow, with the ⋮ TabMenu on the right.
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Tools", color = waText(), fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, modifier = Modifier.weight(1f))
            Box {
                Box(modifier = Modifier.size(40.dp).clip(CircleShape).clickable { menuOpen = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Menu", tint = waSub(), modifier = Modifier.size(22.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Short link") }, onClick = { menuOpen = false; onOpenWeb() })
                    DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false; onOpenWeb() })
                }
            }
        }

        Column(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            // GROUPS[0] — "Grow your business".
            ToolGroup("Grow your business") {
                ToolRow(Icons.Outlined.ShoppingBag, "Catalogue", "Show products and services", onOpenWeb)
                ToolRow(Icons.Outlined.Campaign, "Broadcast lists", "One message to many customers", onOpenWeb)
                ToolRow(Icons.Outlined.QrCode2, "Short link", "A link and QR code that open a chat with you", onOpenWeb)
            }
            // GROUPS[1] — "Organise your chats".
            ToolGroup("Organise your chats") {
                ToolRow(Icons.Outlined.Checklist, "Lists", "Manage people and groups", onOpenWeb)
                ToolRow(Icons.Outlined.LocalOffer, "Labels", "Organise chats and customers", onOpenWeb)
                ToolRow(Icons.Outlined.WavingHand, "Greeting message", "Welcome new customers automatically", onOpenWeb)
                ToolRow(Icons.Outlined.Schedule, "Away message", "Reply automatically when you’re away", onOpenWeb)
                ToolRow(Icons.Outlined.Bolt, "Quick replies", "Reuse frequent messages", onOpenWeb)
            }
            // GROUPS[2] — "Manage your account".
            ToolGroup("Manage your account") {
                ToolRow(Icons.Outlined.Storefront, "Profile", "Manage address, hours and websites", onOpenWeb)
                ToolRow(Icons.Outlined.AlternateEmail, "Instagram & Facebook", "Show your pages on your profile", onOpenWeb)
                ToolRow(Icons.AutoMirrored.Outlined.HelpOutline, "Help Centre", "Get help, contact us", onOpenWeb)
            }
            Spacer(Modifier.height(16.dp))
        }

        HomeBottomNav(selected = "tools", onChats = onChats, onCalls = onCalls, onUpdates = onUpdates, onTools = {})
    }
}

/** A .hm-menu-group: a --wa-bg block with a 13/600 muted heading (.hm-section), followed by its rows and an 8dp gap. */
@Composable
private fun ToolGroup(title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().background(waBg())) {
        Text(
            title, color = waSub(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        content()
    }
    Spacer(Modifier.height(8.dp))
}

/** A .hm-menu-list button: a 22dp icon, a 16dp gap, a strong label + muted detail, and a trailing chevron. 14×18 pad. */
@Composable
private fun ToolRow(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = waSub(), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = waText(), fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = waSub(), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = waSub(), modifier = Modifier.size(18.dp))
    }
}
