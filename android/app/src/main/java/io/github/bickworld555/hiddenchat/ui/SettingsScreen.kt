package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waDanger
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waLine
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText

/**
 * The native Settings hub (Phase 1). Local, safe controls only — profile/contacts entry points, the shared
 * secure-screen toggle (AppSecurity, FLAG_SECURE) and a native-UI-only "require unlock" switch. Restyled to mirror the
 * web's Account/Privacy settings panel (src/styles.css .wa-info-header / .wa-info-section / .wa-info-row) same-to-same.
 */
@Composable
fun SettingsScreen(
    accountId: String,
    secureScreen: Boolean,
    onToggleSecureScreen: (Boolean) -> Unit,
    appLock: Boolean,
    onToggleAppLock: (Boolean) -> Unit,
    unlockAvailable: Boolean,
    onOpenProfile: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenDevices: () -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }
    var confirmSignOut by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("Settings", onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection("Account") {
                InfoRow(Icons.Outlined.Person, "Profile", "Your name, username and account ID", onClick = onOpenProfile)
                InfoRow(Icons.Outlined.Contacts, "Contacts", "People you can message", onClick = onOpenContacts)
                InfoRow(Icons.Outlined.Devices, "Linked devices", "Where you're signed in", onClick = onOpenDevices)
            }
            InfoSection("Privacy") {
                InfoRow(
                    Icons.Outlined.VisibilityOff, "Hide screen contents",
                    "Blocks screenshots and hides the app in Recents",
                    trailing = { Switch(checked = secureScreen, onCheckedChange = onToggleSecureScreen, colors = accentSwitch()) },
                )
                InfoRow(
                    Icons.Outlined.Lock, "Require unlock",
                    if (unlockAvailable) "Ask for fingerprint, face or screen lock to open the app" else "Set up a screen lock on this phone to use this",
                    trailing = { Switch(checked = appLock, onCheckedChange = onToggleAppLock, enabled = unlockAvailable, colors = accentSwitch()) },
                )
            }
            InfoSection("About") {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
                    if (accountId.isNotBlank()) Text("Account: $accountId", color = waSub(), fontSize = 13.sp)
                    Text("Hidden Messenger${if (version.isNotBlank()) " · v$version" else ""}", color = waSub(), fontSize = 13.sp)
                }
            }
            // Sign out of THIS device: hands off to the engine's audited logout, after a confirmation.
            InfoSection(null) {
                InfoRow(Icons.AutoMirrored.Outlined.Logout, "Sign out", null, danger = true, onClick = { confirmSignOut = true })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = { Text("You'll need your password to sign back in on this device. Your chats stay on your other devices.") },
            confirmButton = { TextButton(onClick = { confirmSignOut = false; onSignOut() }) { Text("Sign out", color = waDanger()) } },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
        )
    }
}

/** The web's .wa-info-header: a --wa-bg bar (min-height 60) with a muted back arrow and a 19/500 title, under a hairline.
 *  [trailing] renders an optional action (e.g. a "Create" button) at the right. */
@Composable
internal fun InfoHeader(title: String, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Column(modifier = Modifier.fillMaxWidth().background(waBg())) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = waSub(), modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(18.dp))
            Text(title, color = waText(), fontSize = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
            if (trailing != null) trailing()
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(waLine()))
    }
}

/** A contact list row for the pickers — a pastel avatar + the name, no divider, matching the chat-list .wa-row. An
 *  optional [trailing] holds a selection marker (new-group multi-select). */
@Composable
internal fun PickerRow(name: String, avatar: String, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(name, avatar)
        Spacer(Modifier.width(14.dp))
        Text(name, color = waText(), fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
    }
}

/** A .wa-info-section: a --wa-bg block with an optional muted 14/500 heading, followed by a 10dp gap to the next. */
@Composable
internal fun InfoSection(title: String?, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().background(waBg()).padding(vertical = 6.dp)) {
        if (title != null) {
            Text(title, color = waSub(), fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 24.dp, top = 6.dp, bottom = 6.dp))
        }
        content()
    }
    Spacer(Modifier.height(10.dp))
}

/** A .wa-info-row: a 52-high, 12×24-padded row — a muted (or danger) 22dp icon, a 22dp gap, a title (16) + optional
 *  subtitle (13 muted), and an optional trailing control. Tappable when [onClick] is given. */
@Composable
internal fun InfoRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    danger: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val titleColor = if (danger) waDanger() else waText()
    Row(
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 52.dp).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (danger) waDanger() else waSub(), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = titleColor, fontSize = 16.sp, maxLines = 1)
            if (subtitle != null) Text(subtitle, color = waSub(), fontSize = 13.sp, maxLines = 2)
        }
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
    }
}

@Composable
private fun accentSwitch() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = waGreen(),
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = waSub().copy(alpha = 0.5f),
)
