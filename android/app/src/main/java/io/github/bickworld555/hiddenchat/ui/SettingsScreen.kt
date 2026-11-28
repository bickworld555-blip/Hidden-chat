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
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.Accessibility
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ImportExport
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
 * The native Settings hub — a same-to-same port of the web Settings (ToolsView, src/components/ToolsView.jsx) in the
 * WhatsApp-Business layout. The full item tree renders natively; the simple, local items (app lock, screen security,
 * Theme, Accessibility, App language) are handled natively, while the data-heavy, backend-coupled flows (Subscription,
 * Lists, Notifications, Storage, Facebook & Instagram, Chat backup, Help, Feedback, Invite, change-password, username,
 * delete-account) hand off to the audited WebView where they already work ([onHandoff] → the engine's Settings/sheet).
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
    onOpenDevices: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenChats: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenLanguage: () -> Unit,
    onHandoff: (String) -> Unit,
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
            InfoSection(null) {
                InfoRow(Icons.Outlined.Person, "Profile", "Your name, username and account ID", onClick = onOpenProfile)
            }
            // The main WhatsApp-Business Settings list, in the web's order. Native items open native sub-screens; the
            // rest hand off to the audited WebView Settings/sheet (onHandoff → requestShowTab deep-link).
            InfoSection(null) {
                InfoRow(Icons.Outlined.WorkspacePremium, "Subscription", "Verified badge and premium business features", onClick = { onHandoff("tools#verified") })
                InfoRow(Icons.Outlined.Devices, "Linked devices", "Use your account on a computer", onClick = onOpenDevices)
                InfoRow(Icons.Outlined.Password, "Account", "App lock, password, username, delete account", onClick = onOpenAccount)
                InfoRow(Icons.Outlined.Lock, "Privacy", "Screen security, blocked accounts, disappearing messages", onClick = onOpenPrivacy)
                InfoRow(Icons.Outlined.Checklist, "Lists", "Organise people and groups", onClick = { onHandoff("tools#lists") })
                InfoRow(Icons.Outlined.ChatBubbleOutline, "Chats", "Theme, wallpaper, backup, chat history", onClick = onOpenChats)
                InfoRow(Icons.Outlined.Notifications, "Notifications", "Message, group and call tones", onClick = { onHandoff("tools#notifications") })
                InfoRow(Icons.Outlined.Storage, "Storage and data", "Network usage, auto-download", onClick = { onHandoff("tools#storage") })
                InfoRow(Icons.Outlined.AlternateEmail, "Facebook & Instagram", "Your links on your business profile", onClick = { onHandoff("tools#businessprofile") })
                InfoRow(Icons.Outlined.Accessibility, "Accessibility", "Increase contrast, reduce motion, font size", onClick = onOpenAccessibility)
                InfoRow(Icons.Outlined.Language, "App language", "English, বাংলা, हिन्दी", onClick = onOpenLanguage)
                InfoRow(Icons.AutoMirrored.Outlined.HelpOutline, "Help", "Help Centre, contact us, privacy policy", onClick = { onHandoff("tools#help") })
                InfoRow(Icons.Outlined.Feedback, "Feedback", "Report a technical issue or suggest an idea", onClick = { onHandoff("tools#support") })
                InfoRow(Icons.Outlined.PersonAddAlt, "Invite a contact", "Invite someone to Hidden Messenger", onClick = { onHandoff("tools#invite") })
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

/**
 * Settings › Account — the WhatsApp-Business Account section, limited to the items this product has: the biometric /
 * device-credential app lock (native, the real working lock), change password, username and delete account (the audited
 * web flows), and a native entry to your contacts. Phone number and two-step verification are intentionally absent —
 * Hidden Messenger has no phone numbers.
 */
@Composable
fun AccountScreen(
    appLock: Boolean,
    onToggleAppLock: (Boolean) -> Unit,
    unlockAvailable: Boolean,
    onOpenContacts: () -> Unit,
    onHandoff: (String) -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("Account", onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection("Security") {
                InfoRow(
                    Icons.Outlined.Lock, "App lock",
                    if (unlockAvailable) "Unlock with fingerprint, face, passkey or screen lock" else "Set up a screen lock on this phone to use this",
                    trailing = { Switch(checked = appLock, onCheckedChange = onToggleAppLock, enabled = unlockAvailable, colors = accentSwitch()) },
                )
                InfoRow(Icons.Outlined.Password, "Change password", "Update the password you sign in with", onClick = { onHandoff("tools#account") })
            }
            InfoSection("Account") {
                InfoRow(Icons.Outlined.AlternateEmail, "Username", "Change your @username", onClick = { onHandoff("tools#account") })
                InfoRow(Icons.Outlined.Contacts, "Your contacts", "People you can message", onClick = onOpenContacts)
            }
            InfoSection(null) {
                InfoRow(Icons.Outlined.DeleteForever, "Delete account", "Permanently delete your account and data", danger = true, onClick = { onHandoff("tools#account") })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * Settings › Privacy — the native, on-device privacy controls (hide screen contents + require unlock) plus the
 * account-level privacy flows (blocked accounts, disappearing messages, last seen) which hand off to the audited web
 * Privacy screen.
 */
@Composable
fun PrivacyScreen(
    secureScreen: Boolean,
    onToggleSecureScreen: (Boolean) -> Unit,
    appLock: Boolean,
    onToggleAppLock: (Boolean) -> Unit,
    unlockAvailable: Boolean,
    onHandoff: (String) -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("Privacy", onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection("On this device") {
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
            InfoSection("Account privacy") {
                InfoRow(Icons.Outlined.Block, "Blocked accounts", "People you've blocked", onClick = { onHandoff("tools#privacy") })
                InfoRow(Icons.Outlined.Timer, "Disappearing messages", "Default timer for new chats", onClick = { onHandoff("tools#privacy") })
                InfoRow(Icons.Outlined.Visibility, "Last seen, photo and about", "Who can see your details", onClick = { onHandoff("tools#privacy") })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * Settings › Chats — Theme is a fully native, live choice (System / Light / Dark, applied by HiddenTheme); the data
 * flows (chat theme/wallpaper assets, backup, transfer, chat history) hand off to the audited web Chats/Backup screens.
 */
@Composable
fun ChatsSettingsScreen(
    themeMode: String,
    onChangeTheme: (String) -> Unit,
    onHandoff: (String) -> Unit,
    onBack: () -> Unit,
) {
    var themeDialog by remember { mutableStateOf(false) }
    val themeLabel = when (themeMode) { "light" -> "Light"; "dark" -> "Dark"; else -> "System default" }
    val themeIcon = when (themeMode) { "light" -> Icons.Outlined.LightMode; "dark" -> Icons.Outlined.DarkMode; else -> Icons.Outlined.BrightnessAuto }

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("Chats", onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection("Display") {
                InfoRow(themeIcon, "Theme", themeLabel, onClick = { themeDialog = true })
                InfoRow(Icons.Outlined.Palette, "Default chat theme", "Wallpaper shown behind your chats", onClick = { onHandoff("tools") })
            }
            InfoSection("Backup") {
                InfoRow(Icons.Outlined.Backup, "Chat backup", "Encrypted backup, restore and chat export", onClick = { onHandoff("tools#backup") })
                InfoRow(Icons.Outlined.ImportExport, "Transfer chats", "Move your chats to another device", onClick = { onHandoff("tools#backup") })
                InfoRow(Icons.Outlined.History, "Chat history", "Export or clear your chat history", onClick = { onHandoff("tools#backup") })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (themeDialog) {
        ChoiceDialog(
            title = "Theme",
            options = listOf("system" to "System default", "light" to "Light", "dark" to "Dark"),
            selected = themeMode,
            onPick = onChangeTheme,
            onDismiss = { themeDialog = false },
        )
    }
}

/**
 * Settings › Accessibility — Font size is applied live (HiddenTheme scales every text size); Increase contrast and
 * Reduce motion are persisted native preferences (NativeAppSettings), kept in sync here.
 */
@Composable
fun AccessibilityScreen(
    fontSize: String,
    onChangeFontSize: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var contrast by remember { mutableStateOf(NativeAppSettings.increaseContrast(context)) }
    var reduceMotion by remember { mutableStateOf(NativeAppSettings.reduceMotion(context)) }
    var fontDialog by remember { mutableStateOf(false) }
    val fontLabel = when (fontSize) { "small" -> "Small"; "large" -> "Large"; "xlarge" -> "Extra large"; else -> "Default" }

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("Accessibility", onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection(null) {
                InfoRow(
                    Icons.Outlined.Contrast, "Increase contrast",
                    if (contrast) "Stronger text and borders" else "Standard colours",
                    trailing = {
                        Switch(checked = contrast, onCheckedChange = { on -> contrast = on; NativeAppSettings.setIncreaseContrast(context, on) }, colors = accentSwitch())
                    },
                )
                InfoRow(
                    Icons.Outlined.Animation, "Reduce motion",
                    if (reduceMotion) "Screens switch without animation" else "Transitions and motion effects are on",
                    trailing = {
                        Switch(checked = reduceMotion, onCheckedChange = { on -> reduceMotion = on; NativeAppSettings.setReduceMotion(context, on) }, colors = accentSwitch())
                    },
                )
                InfoRow(Icons.Outlined.FormatSize, "Font size", fontLabel, onClick = { fontDialog = true })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (fontDialog) {
        ChoiceDialog(
            title = "Font size",
            options = listOf("small" to "Small", "normal" to "Default", "large" to "Large", "xlarge" to "Extra large"),
            selected = fontSize,
            onPick = onChangeFontSize,
            onDismiss = { fontDialog = false },
        )
    }
}

/**
 * Settings › App language — the WhatsApp-Business language choices (English, বাংলা, हिन्दी). The choice is recorded
 * (NativeAppSettings), but the native strings stay English for now until localized resources ship.
 */
@Composable
fun AppLanguageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var language by remember { mutableStateOf(NativeAppSettings.language(context)) }
    val options = listOf("en" to "English", "bn" to "বাংলা (Bengali)", "hi" to "हिन्दी (Hindi)")

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("App language", onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection(null) {
                options.forEach { (code, label) ->
                    ChoiceRow(label, selected = language == code, onClick = {
                        language = code
                        NativeAppSettings.setLanguage(context, code)
                    })
                }
            }
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
                Text("Hidden Messenger is in English for now. More languages are on the way.", color = waSub(), fontSize = 13.sp)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Shared building blocks (web .wa-info-header / .wa-info-section / .wa-info-row, same-to-same).
// ---------------------------------------------------------------------------------------------------------------------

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

/** A single-choice row (radio) — a title with a trailing accent check when selected. Used by the language picker. */
@Composable
internal fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = waText(), fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Outlined.Check, contentDescription = "Selected", tint = waGreen(), modifier = Modifier.size(20.dp))
    }
}

/** A small single-choice dialog (Theme, Font size): a list of options with a trailing accent check on the current one. */
@Composable
internal fun ChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (id, label) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onPick(id); onDismiss() }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, color = waText(), fontSize = 16.sp, modifier = Modifier.weight(1f))
                        if (id == selected) Icon(Icons.Outlined.Check, contentDescription = null, tint = waGreen(), modifier = Modifier.size(20.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun accentSwitch() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = waGreen(),
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = waSub().copy(alpha = 0.5f),
)
