package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waSub

/**
 * The native group-creation picker (Stage 1): a group name plus a multi-select of the known people. Create (enabled once
 * a name and at least one member are chosen) calls NativeGroupCreate (POST /api/v1/groups) and opens the new group.
 * Styled to mirror the web (.wa-info-header with a Create action, .wa-row member rows with a check marker).
 */
@Composable
fun NewGroupScreen(contacts: List<ContactRowData>, onCreate: (String, List<String>) -> Unit, onBack: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val selected = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    val canCreate = name.trim().isNotEmpty() && selected.isNotEmpty() && !busy

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("New group", onBack, trailing = {
            TextButton(enabled = canCreate, onClick = { busy = true; onCreate(name.trim(), selected.toList()) }) {
                Text("Create", color = waGreen(), fontWeight = FontWeight.SemiBold)
            }
        })
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(100) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Group name") },
        )
        Text(
            if (selected.isEmpty()) "Add members" else "${selected.size} selected",
            color = waSub(), fontSize = 13.sp,
            modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 4.dp),
        )
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(contacts) { contact ->
                val checked = selected.contains(contact.id)
                PickerRow(
                    contact.name, contact.avatar,
                    onClick = { if (checked) selected.remove(contact.id) else selected.add(contact.id) },
                    trailing = {
                        Icon(
                            if (checked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            contentDescription = if (checked) "Selected" else "Not selected",
                            tint = if (checked) waGreen() else waSub(),
                            modifier = Modifier.size(24.dp),
                        )
                    },
                )
            }
            if (contacts.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("No contacts yet", color = waSub(), fontSize = 15.sp)
                    }
                }
            }
        }
    }
}
