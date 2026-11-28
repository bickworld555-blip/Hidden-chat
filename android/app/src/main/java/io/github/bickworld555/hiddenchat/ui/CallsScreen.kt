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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallMade
import androidx.compose.material.icons.outlined.CallReceived
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.PhoneMissed
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray

/** A call-log row parsed from the native mirror (see App.jsx callLogs projection). */
data class NativeCallLog(
    val id: String, val peerId: String, val name: String, val avatar: String,
    val video: Boolean, val incoming: Boolean, val status: String, val duration: Int, val ts: Long,
    val group: Boolean, val groupName: String, val participants: Int, val silenceReason: String,
)

/** A favourite contact parsed from the native mirror. */
data class NativeFav(val id: String, val name: String, val avatar: String, val online: Boolean)

private fun parseCallLogs(json: String?): List<NativeCallLog> {
    if (json.isNullOrBlank()) return emptyList()
    val out = ArrayList<NativeCallLog>()
    runCatching {
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", ""); val peer = o.optString("peerId", "")
            if (id.isEmpty() || peer.isEmpty()) continue
            out.add(
                NativeCallLog(
                    id = id, peerId = peer, name = o.optString("name", peer), avatar = o.optString("avatar", ""),
                    video = o.optString("mode", "audio") == "video", incoming = o.optString("direction", "outgoing") == "incoming",
                    status = o.optString("status", ""), duration = o.optInt("duration", 0), ts = o.optLong("ts", 0L),
                    group = o.optBoolean("group", false), groupName = o.optString("groupName", ""),
                    participants = o.optInt("participants", 0), silenceReason = o.optString("silenceReason", ""),
                ),
            )
        }
    }
    // Newest first (the projection is already ordered, but sort defensively).
    return out.sortedByDescending { it.ts }
}

private fun parseFavourites(json: String?): List<NativeFav> {
    if (json.isNullOrBlank()) return emptyList()
    val out = ArrayList<NativeFav>()
    runCatching {
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", ""); if (id.isEmpty()) continue
            out.add(NativeFav(id, o.optString("name", id), o.optString("avatar", ""), o.optBoolean("online", false)))
        }
    }
    return out
}

/** Whether a log row is a missed incoming call (declined/silenced/answered-elsewhere are not missed). Port of
 *  callLogRows.missed (src/callLogRows.js). */
private fun isMissed(log: NativeCallLog): Boolean {
    val answered = log.status == "completed" && log.duration > 0
    return log.incoming && !answered && log.status != "declined" && log.status != "silenced" && log.status != "answered-elsewhere"
}

/** Port of callRowLabel (src/callLogRows.js): "Missed voice call", "Outgoing video call · Busy"… */
private fun callRowLabel(log: NativeCallLog): String {
    val kind = if (log.video) "video call" else "voice call"
    val answered = log.status == "completed" && log.duration > 0
    val missed = isMissed(log)
    val outgoingDetail = mapOf("declined" to "Declined", "busy" to "Busy", "unavailable" to "Unavailable", "cancelled" to "Cancelled", "failed" to "Failed")
    if (log.status == "silenced") return if (log.silenceReason == "unknown-caller") "Silenced $kind · Unknown caller" else "Silenced $kind"
    if (missed && log.silenceReason == "dnd") return "Missed $kind · Do Not Disturb"
    if (log.status == "answered-elsewhere") return "Incoming $kind · Answered on another device"
    if (log.incoming) {
        if (log.status == "declined") return "Declined $kind"
        if (missed) return "Missed $kind"
        return if (log.status == "busy" || log.status == "failed") "Incoming $kind · ${outgoingDetail[log.status]}" else "Incoming $kind"
    }
    if (answered) return "Outgoing $kind"
    return "Outgoing $kind · ${outgoingDetail[log.status] ?: "No answer"}"
}

private fun describeDuration(seconds: Int): String {
    if (seconds <= 0) return ""
    val m = seconds / 60; val s = seconds % 60
    return if (m > 0) "${m}m ${s}s" else "${s}s"
}

private fun shortTime(ts: Long): String {
    if (ts <= 0L) return ""
    val now = System.currentTimeMillis()
    val sameDay = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
    return if (sameDay.format(java.util.Date(ts)) == sameDay.format(java.util.Date(now)))
        java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(java.util.Date(ts)).lowercase(java.util.Locale.US)
    else java.text.SimpleDateFormat("MMM d", java.util.Locale.US).format(java.util.Date(ts))
}

private val MissedRed = Color(0xFFD85D56)

/**
 * The native Calls tab — a faithful port of the web CallsView (src/components/CallsView.jsx): quick actions
 * (Call / Keypad / Favourites), the Favourites section with one-tap voice/video, and the Recent call log (every call
 * its own row: voice/video, incoming/outgoing/missed, time and length), plus a new-call FAB. Reads the call log +
 * favourites the web app mirrored into the native store; calls run through the same native call path the conversation
 * header uses (onCall). Keypad dials a @username via the native lookup. The bottom nav mirrors the home shell.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CallsScreen(
    callLogsJson: String?,
    favouritesJson: String?,
    contacts: List<ContactRowData>,
    onCall: (peerId: String, video: Boolean) -> Unit,
    onToggleFavourite: (chatId: String) -> Unit,
    onKeypadCall: (query: String, video: Boolean, onResult: (Boolean) -> Unit) -> Unit,
    onOpenSettings: () -> Unit,
    onChats: () -> Unit,
    onOpenUpdates: () -> Unit = {},
    onOpenTools: () -> Unit = {},
    onShowWebTab: (String) -> Unit,
) {
    val logs = remember(callLogsJson) { parseCallLogs(callLogsJson) }
    val favourites = remember(favouritesJson) { parseFavourites(favouritesJson) }
    var menuOpen by remember { mutableStateOf(false) }
    // null = no sheet; "call" = new-call picker; "keypad"; "favourite" = add-favourite picker.
    var sheet by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Calls", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Text("⋮", color = MaterialTheme.colorScheme.onSurface, fontSize = 22.sp) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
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
            HomeBottomNav(selected = "calls", onChats = onChats, onCalls = {}, onUpdates = onOpenUpdates, onTools = onOpenTools)
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { sheet = "call" },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Icon(Icons.Outlined.Call, contentDescription = "New call", modifier = Modifier.size(24.dp)) }
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Quick actions row: Call / Keypad / Favourites (matching the web's round shortcut buttons).
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    QuickAction(Icons.Outlined.Call, "Call") { sheet = "call" }
                    QuickAction(Icons.Outlined.Dialpad, "Keypad") { sheet = "keypad" }
                    QuickAction(Icons.Outlined.FavoriteBorder, "Favourites") { sheet = "favourite" }
                }
            }
            if (favourites.isNotEmpty()) {
                item { SectionHeader("Favourites") }
                items(favourites) { fav ->
                    CallContactRow(fav.name, fav.avatar, fav.online, onCall = { v -> onCall(fav.id, v) })
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
                }
            }
            item { SectionHeader("Recent") }
            if (logs.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "Your call history will appear here.\nTap the call button to start one.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            } else {
                items(logs) { log ->
                    CallLogRow(log, onCall = { onCall(log.peerId, log.video) })
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
                }
            }
        }
    }

    when (sheet) {
        "call" -> CallContactPicker("New call", contacts, onClose = { sheet = null }, onCall = { id, v -> sheet = null; onCall(id, v) })
        "favourite" -> CallContactPicker(
            "Add favourite",
            contacts.filter { c -> favourites.none { it.id == c.id } },
            onClose = { sheet = null }, onPick = { id -> onToggleFavourite(id); sheet = null },
        )
        "keypad" -> KeypadSheet(onClose = { sheet = null }, onDial = { q, v, cb -> onKeypadCall(q, v) { ok -> if (ok) sheet = null; cb(ok) } })
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick).padding(8.dp)) {
        Box(
            modifier = Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp)) }
        Spacer(Modifier.size(6.dp))
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun CallContactRow(name: String, avatar: String, online: Boolean, onCall: (video: Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(name, avatar)
        Spacer(Modifier.width(14.dp))
        Text(name, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        CallButton(Icons.Outlined.Call) { onCall(false) }
        Spacer(Modifier.width(8.dp))
        CallButton(Icons.Outlined.Videocam) { onCall(true) }
    }
}

@Composable
private fun CallLogRow(log: NativeCallLog, onCall: () -> Unit) {
    val missed = isMissed(log)
    val metaColor = if (missed) MissedRed else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (log.group) {
            Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Group, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            }
        } else {
            ContactAvatar(log.name, log.avatar)
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                log.name + if (log.group && log.participants > 0) " (${log.participants})" else "",
                color = if (missed) MissedRed else MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Web: an in/out direction arrow + the call-kind icon (crossed-out when missed), then the label.
                Icon(if (log.incoming) Icons.Outlined.CallReceived else Icons.Outlined.CallMade, contentDescription = null, tint = metaColor, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(2.dp))
                Icon(
                    if (missed) (if (log.video) Icons.Outlined.VideocamOff else Icons.Outlined.PhoneMissed) else if (log.video) Icons.Outlined.Videocam else Icons.Outlined.Call,
                    contentDescription = null, tint = metaColor, modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    callRowLabel(log) + " · " + shortTime(log.ts) + if (log.status == "completed" && log.duration > 0) " · ${describeDuration(log.duration)}" else "",
                    fontSize = 12.sp, color = if (missed) MissedRed else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        CallButton(if (log.video) Icons.Outlined.Videocam else Icons.Outlined.Call, onClick = onCall)
    }
}

@Composable
private fun CallButton(icon: ImageVector, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
}

/** The new-call / add-favourite picker: a searchable contact list. [onCall] shows per-row voice/video buttons;
 *  [onPick] picks a single contact (add-favourite). */
@Composable
private fun CallContactPicker(
    title: String,
    contacts: List<ContactRowData>,
    onClose: () -> Unit,
    onCall: ((id: String, video: Boolean) -> Unit)? = null,
    onPick: ((id: String) -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(contacts, query) {
        val q = query.trim()
        if (q.isEmpty()) contacts else contacts.filter { it.name.contains(q, ignoreCase = true) || it.id.contains(q, ignoreCase = true) }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).padding(vertical = 12.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Search name or @username") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
            LazyColumn(modifier = Modifier.fillMaxWidth().height(360.dp)) {
                if (filtered.isEmpty()) item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Text("No contacts yet.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp) } }
                items(filtered) { c ->
                    Row(
                        modifier = Modifier.fillMaxWidth().then(if (onPick != null) Modifier.clickable { onPick(c.id) } else Modifier).padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ContactAvatar(c.name, c.avatar)
                        Spacer(Modifier.width(14.dp))
                        Text(c.name, color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (onCall != null) {
                            CallButton(Icons.Outlined.Call) { onCall(c.id, false) }
                            Spacer(Modifier.width(8.dp))
                            CallButton(Icons.Outlined.Videocam) { onCall(c.id, true) }
                        }
                    }
                }
            }
        }
    }
}

/** Calls › Keypad: Hidden Messenger has no phone numbers, so the keypad takes a @username and calls it (web KeypadSheet). */
@Composable
private fun KeypadSheet(onClose: () -> Unit, onDial: (query: String, video: Boolean, onResult: (Boolean) -> Unit) -> Unit) {
    var handle by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    fun dial(video: Boolean) {
        if (handle.isBlank() || busy) return
        busy = true; error = ""
        onDial(handle.trim(), video) { ok -> busy = false; if (!ok) error = "No one found with that username." }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Keypad", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
            }
            OutlinedTextField(
                value = handle, onValueChange = { handle = it }, singleLine = true,
                placeholder = { Text("@username") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            Text("Hidden Messenger has no phone numbers: type the person's username.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (error.isNotEmpty()) { Spacer(Modifier.size(4.dp)); Text(error, fontSize = 12.sp, color = MissedRed) }
            Spacer(Modifier.size(14.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Box(modifier = Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = if (handle.isBlank() || busy) 0.3f else 1f)).clickable { dial(false) }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Call, contentDescription = "Voice call", tint = Color.White, modifier = Modifier.size(26.dp)) }
                Spacer(Modifier.width(24.dp))
                Box(modifier = Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = if (handle.isBlank() || busy) 0.3f else 1f)).clickable { dial(true) }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Videocam, contentDescription = "Video call", tint = Color.White, modifier = Modifier.size(26.dp)) }
            }
        }
    }
}
