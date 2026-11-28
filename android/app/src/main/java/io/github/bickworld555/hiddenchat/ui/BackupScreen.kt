package io.github.bickworld555.hiddenchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.NativeBackup
import io.github.bickworld555.hiddenchat.R
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText

/**
 * Chat backup / restore / export (migration W1–W3) — a native port of the web BackupView. A hub (Back up now / Restore
 * / Export a chat) and the three sub-flows. The crypto + the gather/merge live in [NativeBackup]; the actual file is
 * written/read through the Storage Access Framework by the activity (the [onCreateBackup] / [onRestore] / [onExportChat]
 * callbacks launch the picker with the entered password / chosen chat, and do the I/O off the main thread).
 */
@Composable
fun BackupScreen(
    chats: List<ChatRowData>,
    onCreateBackup: (String) -> Unit,
    onRestore: (String) -> Unit,
    onExportChat: (String, String) -> Unit,
    onBack: () -> Unit,
) {
    var mode by remember { mutableStateOf("hub") } // hub | backup | restore | export
    BackHandler(enabled = mode != "hub") { mode = "hub" }

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader(
            when (mode) {
                "backup" -> stringResource(R.string.backup_do)
                "restore" -> stringResource(R.string.backup_restore)
                "export" -> stringResource(R.string.backup_export)
                else -> stringResource(R.string.chats_backup)
            },
            onBack = { if (mode == "hub") onBack() else mode = "hub" },
        )
        when (mode) {
            "backup" -> BackupCreateView(onCreateBackup)
            "restore" -> BackupRestoreView(onRestore)
            "export" -> BackupExportView(chats, onExportChat)
            else -> Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.backup_summary),
                    color = waSub(), fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
                BackupHubRow(Icons.Outlined.Backup, stringResource(R.string.backup_do), stringResource(R.string.backup_do_sub)) { mode = "backup" }
                BackupHubRow(Icons.Outlined.Restore, stringResource(R.string.backup_restore), stringResource(R.string.backup_restore_sub)) { mode = "restore" }
                BackupHubRow(Icons.Outlined.Description, stringResource(R.string.backup_export), stringResource(R.string.backup_export_sub)) { mode = "export" }
            }
        }
    }
}

@Composable
private fun BackupHubRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = waGreen(), modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = waText(), fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = waSub(), fontSize = 13.sp)
        }
    }
}

@Composable
private fun BackupCreateView(onCreateBackup: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val canCreate = password.length >= NativeBackup.MIN_PASSWORD_LENGTH && password == confirm
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        PasswordField(password, { password = it }, stringResource(R.string.backup_password))
        Spacer(Modifier.size(10.dp))
        PasswordField(confirm, { confirm = it }, stringResource(R.string.backup_confirm))
        Text(stringResource(R.string.backup_password_note), color = waSub(), fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp))
        PrimaryButton(stringResource(R.string.backup_create), enabled = canCreate) { onCreateBackup(password) }
    }
}

@Composable
private fun BackupRestoreView(onRestore: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.backup_restore_note), color = waSub(), fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
        PasswordField(password, { password = it }, stringResource(R.string.backup_password))
        Spacer(Modifier.size(14.dp))
        PrimaryButton(stringResource(R.string.backup_choose_restore), enabled = password.length >= NativeBackup.MIN_PASSWORD_LENGTH) { onRestore(password) }
    }
}

@Composable
private fun BackupExportView(chats: List<ChatRowData>, onExportChat: (String, String) -> Unit) {
    val direct = remember(chats) { chats.filterNot { it.id.startsWith("group:") } }
    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        Text(stringResource(R.string.backup_export_pick), color = waSub(), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(direct, key = { it.id }) { chat ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onExportChat(chat.id, chat.name) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ContactAvatar(chat.name, chat.avatar, size = 44)
                    Spacer(Modifier.width(14.dp))
                    Text(chat.name, color = waText(), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = waSub(), modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = waGreen(), contentColor = Color.White),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(text, fontSize = 15.sp) }
}
