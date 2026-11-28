package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.StarBorder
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.R
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waDanger
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waLine
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText

/**
 * The native Settings hub — a same-to-same port of the web Settings (ToolsView, src/components/ToolsView.jsx) in the
 * WhatsApp-Business layout. All user-facing text is bound to string resources (res/values/strings_settings.xml + the
 * bn/hi translations) so the App language switcher re-localises it. The simple, local items are handled natively; the
 * data-heavy, backend-coupled flows hand off to the audited WebView ([onHandoff] → the engine's Settings/sheet).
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
        InfoHeader(stringResource(R.string.set_title), onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection(null) {
                InfoRow(Icons.Outlined.Person, stringResource(R.string.set_profile), stringResource(R.string.set_profile_sub), onClick = onOpenProfile)
            }
            // The main WhatsApp-Business Settings list, in the web's order. Native items open native sub-screens; the
            // rest hand off to the audited WebView Settings/sheet (onHandoff → requestShowTab deep-link).
            InfoSection(null) {
                InfoRow(Icons.Outlined.WorkspacePremium, stringResource(R.string.set_subscription), stringResource(R.string.set_subscription_sub), onClick = { onHandoff("tools#verified") })
                InfoRow(Icons.Outlined.Devices, stringResource(R.string.set_linked_devices), stringResource(R.string.set_linked_devices_sub), onClick = onOpenDevices)
                InfoRow(Icons.Outlined.Password, stringResource(R.string.set_account), stringResource(R.string.set_account_sub), onClick = onOpenAccount)
                InfoRow(Icons.Outlined.Lock, stringResource(R.string.set_privacy), stringResource(R.string.set_privacy_sub), onClick = onOpenPrivacy)
                InfoRow(Icons.Outlined.Checklist, stringResource(R.string.set_lists), stringResource(R.string.set_lists_sub), onClick = { onHandoff("tools#lists") })
                InfoRow(Icons.Outlined.ChatBubbleOutline, stringResource(R.string.set_chats), stringResource(R.string.set_chats_sub), onClick = onOpenChats)
                InfoRow(Icons.Outlined.Notifications, stringResource(R.string.set_notifications), stringResource(R.string.set_notifications_sub), onClick = { onHandoff("tools#notifications") })
                InfoRow(Icons.Outlined.Storage, stringResource(R.string.set_storage), stringResource(R.string.set_storage_sub), onClick = { onHandoff("tools#storage") })
                InfoRow(Icons.Outlined.AlternateEmail, stringResource(R.string.set_fb_ig), stringResource(R.string.set_fb_ig_sub), onClick = { onHandoff("tools#businessprofile") })
                InfoRow(Icons.Outlined.Accessibility, stringResource(R.string.set_accessibility), stringResource(R.string.set_accessibility_sub), onClick = onOpenAccessibility)
                InfoRow(Icons.Outlined.Language, stringResource(R.string.set_language), stringResource(R.string.set_language_sub), onClick = onOpenLanguage)
                InfoRow(Icons.AutoMirrored.Outlined.HelpOutline, stringResource(R.string.set_help), stringResource(R.string.set_help_sub), onClick = { onHandoff("tools#help") })
                InfoRow(Icons.Outlined.Feedback, stringResource(R.string.set_feedback), stringResource(R.string.set_feedback_sub), onClick = { onHandoff("tools#support") })
                InfoRow(Icons.Outlined.PersonAddAlt, stringResource(R.string.set_invite), stringResource(R.string.set_invite_sub), onClick = { onHandoff("tools#invite") })
            }
            InfoSection(stringResource(R.string.set_about)) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
                    if (accountId.isNotBlank()) Text(stringResource(R.string.set_account_line, accountId), color = waSub(), fontSize = 13.sp)
                    Text("Hidden Messenger${if (version.isNotBlank()) " · v$version" else ""}", color = waSub(), fontSize = 13.sp)
                }
            }
            // Sign out of THIS device: hands off to the engine's audited logout, after a confirmation.
            InfoSection(null) {
                InfoRow(Icons.AutoMirrored.Outlined.Logout, stringResource(R.string.set_sign_out), null, danger = true, onClick = { confirmSignOut = true })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text(stringResource(R.string.set_sign_out_title)) },
            text = { Text(stringResource(R.string.set_sign_out_body)) },
            confirmButton = { TextButton(onClick = { confirmSignOut = false; onSignOut() }) { Text(stringResource(R.string.set_sign_out), color = waDanger()) } },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text(stringResource(R.string.common_cancel)) } },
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
        InfoHeader(stringResource(R.string.set_account), onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection(stringResource(R.string.acc_security)) {
                InfoRow(
                    Icons.Outlined.Lock, stringResource(R.string.acc_app_lock),
                    if (unlockAvailable) stringResource(R.string.acc_app_lock_on) else stringResource(R.string.acc_app_lock_off),
                    trailing = { Switch(checked = appLock, onCheckedChange = onToggleAppLock, enabled = unlockAvailable, colors = accentSwitch()) },
                )
                InfoRow(Icons.Outlined.Password, stringResource(R.string.acc_change_pw), stringResource(R.string.acc_change_pw_sub), onClick = { onHandoff("tools#account") })
            }
            InfoSection(stringResource(R.string.acc_section)) {
                InfoRow(Icons.Outlined.AlternateEmail, stringResource(R.string.acc_username), stringResource(R.string.acc_username_sub), onClick = { onHandoff("tools#account") })
                InfoRow(Icons.Outlined.Contacts, stringResource(R.string.acc_contacts), stringResource(R.string.acc_contacts_sub), onClick = onOpenContacts)
            }
            InfoSection(null) {
                InfoRow(Icons.Outlined.DeleteForever, stringResource(R.string.acc_delete), stringResource(R.string.acc_delete_sub), danger = true, onClick = { onHandoff("tools#account") })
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
        InfoHeader(stringResource(R.string.set_privacy), onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection(stringResource(R.string.priv_on_device)) {
                InfoRow(
                    Icons.Outlined.VisibilityOff, stringResource(R.string.priv_hide),
                    stringResource(R.string.priv_hide_sub),
                    trailing = { Switch(checked = secureScreen, onCheckedChange = onToggleSecureScreen, colors = accentSwitch()) },
                )
                InfoRow(
                    Icons.Outlined.Lock, stringResource(R.string.priv_require_unlock),
                    if (unlockAvailable) stringResource(R.string.priv_require_unlock_on) else stringResource(R.string.priv_require_unlock_off),
                    trailing = { Switch(checked = appLock, onCheckedChange = onToggleAppLock, enabled = unlockAvailable, colors = accentSwitch()) },
                )
            }
            InfoSection(stringResource(R.string.priv_account)) {
                InfoRow(Icons.Outlined.Block, stringResource(R.string.priv_blocked), stringResource(R.string.priv_blocked_sub), onClick = { onHandoff("tools#privacy") })
                InfoRow(Icons.Outlined.Timer, stringResource(R.string.priv_disappearing), stringResource(R.string.priv_disappearing_sub), onClick = { onHandoff("tools#privacy") })
                InfoRow(Icons.Outlined.Visibility, stringResource(R.string.priv_last_seen), stringResource(R.string.priv_last_seen_sub), onClick = { onHandoff("tools#privacy") })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * Settings › Chats — Theme (System / Light / Dark) and the chat wallpaper are both fully native, live choices applied by
 * HiddenTheme / the conversation surface; the data flows (backup, transfer, chat history) hand off to the audited web.
 */
@Composable
fun ChatsSettingsScreen(
    themeMode: String,
    onChangeTheme: (String) -> Unit,
    wallpaper: String,
    onChangeWallpaper: (String) -> Unit,
    onOpenStarred: () -> Unit,
    onOpenScheduled: () -> Unit,
    onHandoff: (String) -> Unit,
    onBack: () -> Unit,
) {
    var themeDialog by remember { mutableStateOf(false) }
    var wallpaperDialog by remember { mutableStateOf(false) }
    val themeLabel = when (themeMode) {
        "light" -> stringResource(R.string.theme_light)
        "dark" -> stringResource(R.string.theme_dark)
        else -> stringResource(R.string.theme_system)
    }
    val themeIcon = when (themeMode) { "light" -> Icons.Outlined.LightMode; "dark" -> Icons.Outlined.DarkMode; else -> Icons.Outlined.BrightnessAuto }
    val wallpaperLabel = wallpaperLabel(wallpaper)

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader(stringResource(R.string.set_chats), onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection(stringResource(R.string.chats_display)) {
                InfoRow(themeIcon, stringResource(R.string.chats_theme), themeLabel, onClick = { themeDialog = true })
                InfoRow(
                    Icons.Outlined.Palette, stringResource(R.string.chats_default_theme), wallpaperLabel,
                    trailing = { WallpaperSwatch(wallpaper) },
                    onClick = { wallpaperDialog = true },
                )
            }
            InfoSection(stringResource(R.string.chats_backup_section)) {
                InfoRow(Icons.Outlined.StarBorder, stringResource(R.string.chats_starred), stringResource(R.string.chats_starred_sub), onClick = onOpenStarred)
                InfoRow(Icons.Outlined.Schedule, stringResource(R.string.chats_scheduled), stringResource(R.string.chats_scheduled_sub), onClick = onOpenScheduled)
                InfoRow(Icons.Outlined.Backup, stringResource(R.string.chats_backup), stringResource(R.string.chats_backup_sub), onClick = { onHandoff("tools#backup") })
                InfoRow(Icons.Outlined.ImportExport, stringResource(R.string.chats_transfer), stringResource(R.string.chats_transfer_sub), onClick = { onHandoff("tools#backup") })
                InfoRow(Icons.Outlined.History, stringResource(R.string.chats_history), stringResource(R.string.chats_history_sub), onClick = { onHandoff("tools#backup") })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (themeDialog) {
        ChoiceDialog(
            title = stringResource(R.string.theme_dialog_title),
            options = listOf(
                "system" to stringResource(R.string.theme_system),
                "light" to stringResource(R.string.theme_light),
                "dark" to stringResource(R.string.theme_dark),
            ),
            selected = themeMode,
            onPick = onChangeTheme,
            onDismiss = { themeDialog = false },
        )
    }
    if (wallpaperDialog) {
        WallpaperDialog(selected = wallpaper, onPick = onChangeWallpaper, onDismiss = { wallpaperDialog = false })
    }
}

/**
 * Settings › Accessibility — Font size (live, via HiddenTheme) and Increase contrast (live, repaints the muted text and
 * dividers) are applied immediately; Reduce motion is a persisted native preference.
 */
@Composable
fun AccessibilityScreen(
    fontSize: String,
    onChangeFontSize: (String) -> Unit,
    increaseContrast: Boolean,
    onToggleContrast: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var reduceMotion by remember { mutableStateOf(NativeAppSettings.reduceMotion(context)) }
    var fontDialog by remember { mutableStateOf(false) }
    val fontLabel = when (fontSize) {
        "small" -> stringResource(R.string.font_small)
        "large" -> stringResource(R.string.font_large)
        "xlarge" -> stringResource(R.string.font_xlarge)
        else -> stringResource(R.string.font_default)
    }

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader(stringResource(R.string.set_accessibility), onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection(null) {
                InfoRow(
                    Icons.Outlined.Contrast, stringResource(R.string.acc_increase_contrast),
                    if (increaseContrast) stringResource(R.string.acc_contrast_on) else stringResource(R.string.acc_contrast_off),
                    trailing = { Switch(checked = increaseContrast, onCheckedChange = onToggleContrast, colors = accentSwitch()) },
                )
                InfoRow(
                    Icons.Outlined.Animation, stringResource(R.string.acc_reduce_motion),
                    if (reduceMotion) stringResource(R.string.acc_motion_on) else stringResource(R.string.acc_motion_off),
                    trailing = {
                        Switch(checked = reduceMotion, onCheckedChange = { on -> reduceMotion = on; NativeAppSettings.setReduceMotion(context, on) }, colors = accentSwitch())
                    },
                )
                InfoRow(Icons.Outlined.FormatSize, stringResource(R.string.acc_font_size), fontLabel, onClick = { fontDialog = true })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (fontDialog) {
        ChoiceDialog(
            title = stringResource(R.string.font_dialog_title),
            options = listOf(
                "small" to stringResource(R.string.font_small),
                "normal" to stringResource(R.string.font_default),
                "large" to stringResource(R.string.font_large),
                "xlarge" to stringResource(R.string.font_xlarge),
            ),
            selected = fontSize,
            onPick = onChangeFontSize,
            onDismiss = { fontDialog = false },
        )
    }
}

/**
 * Settings › App language — the WhatsApp-Business language choices (English, বাংলা, हिन्दी). Selecting one persists it
 * and re-creates the activity so the native string resources re-localise (kept on English by default).
 */
@Composable
fun AppLanguageScreen(language: String, onChangeLanguage: (String) -> Unit, onBack: () -> Unit) {
    val options = listOf(
        "en" to stringResource(R.string.lang_english),
        "bn" to stringResource(R.string.lang_bengali),
        "hi" to stringResource(R.string.lang_hindi),
    )
    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader(stringResource(R.string.set_language), onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            InfoSection(null) {
                options.forEach { (code, label) ->
                    ChoiceRow(label, selected = language == code, onClick = { if (language != code) onChangeLanguage(code) })
                }
            }
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
                Text(stringResource(R.string.lang_note), color = waSub(), fontSize = 13.sp)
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
        if (selected) Icon(Icons.Outlined.Check, contentDescription = stringResource(R.string.common_selected), tint = waGreen(), modifier = Modifier.size(20.dp))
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
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_done)) } },
    )
}

// The chat wallpaper options (src/wallpaper.js WALLPAPERS), id → label resource. The patterns and "plain" keep the base
// chat background natively (the SVG patterns are web-only); the solids paint their own colour (see chatWallpaperColor).
private val WALLPAPER_IDS = listOf("doodle", "dots", "grid", "waves", "plain", "navy", "harbour", "slate", "dawn")

@Composable
private fun wallpaperLabel(id: String): String = when (id) {
    "dots" -> stringResource(R.string.wp_dots)
    "grid" -> stringResource(R.string.wp_grid)
    "waves" -> stringResource(R.string.wp_waves)
    "plain" -> stringResource(R.string.wp_plain)
    "navy" -> stringResource(R.string.wp_navy)
    "harbour" -> stringResource(R.string.wp_harbour)
    "slate" -> stringResource(R.string.wp_slate)
    "dawn" -> stringResource(R.string.wp_dawn)
    else -> stringResource(R.string.wp_doodle)
}

/** A small round colour swatch previewing a wallpaper (its solid colour, or the base chat background for patterns). */
@Composable
private fun WallpaperSwatch(id: String) {
    val color = io.github.bickworld555.hiddenchat.ui.theme.chatWallpaperColorFor(id)
    Box(modifier = Modifier.size(22.dp).clip(CircleShape).background(color).border(1.dp, waLine(), CircleShape))
}

/** The wallpaper picker — the 9 WALLPAPERS as rows with a colour swatch, label and a trailing check on the current one. */
@Composable
internal fun WallpaperDialog(selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wp_dialog_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                WALLPAPER_IDS.forEach { id ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onPick(id); onDismiss() }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WallpaperSwatch(id)
                        Spacer(Modifier.width(14.dp))
                        Text(wallpaperLabel(id), color = waText(), fontSize = 16.sp, modifier = Modifier.weight(1f))
                        if (id == selected) Icon(Icons.Outlined.Check, contentDescription = null, tint = waGreen(), modifier = Modifier.size(20.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_done)) } },
    )
}

@Composable
private fun accentSwitch() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = waGreen(),
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = waSub().copy(alpha = 0.5f),
)
