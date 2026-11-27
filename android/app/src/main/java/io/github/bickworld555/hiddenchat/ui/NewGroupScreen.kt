package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The native group-creation picker (Stage 1): a group name plus a multi-select of the people the app already knows
 * (the same contacts the native new-chat picker lists). Create (enabled once a name and at least one member are chosen)
 * calls [io.github.bickworld555.hiddenchat.NativeGroupCreate] (POST /api/v1/groups) and opens the new group's
 * conversation, whose sends go through [io.github.bickworld555.hiddenchat.NativeGroupSend].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewGroupScreen(contacts: List<ContactRowData>, onCreate: (String, List<String>) -> Unit, onBack: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val selected = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    val canCreate = name.trim().isNotEmpty() && selected.isNotEmpty() && !busy

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("New group", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Text("←", color = MaterialTheme.colorScheme.onSurface, fontSize = 22.sp)
                    }
                },
                actions = {
                    TextButton(enabled = canCreate, onClick = { busy = true; onCreate(name.trim(), selected.toList()) }) {
                        Text("Create", fontWeight = FontWeight.SemiBold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(100) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Group name") },
            )
            Text(
                if (selected.isEmpty()) "Add members" else "${selected.size} selected",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(contacts) { contact ->
                    MemberRow(contact, checked = selected.contains(contact.id), onToggle = {
                        if (selected.contains(contact.id)) selected.remove(contact.id) else selected.add(contact.id)
                    })
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
                }
                if (contacts.isEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text("No contacts yet", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemberRow(contact: ContactRowData, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(contact.name, contact.avatar)
        Spacer(Modifier.width(14.dp))
        Text(
            contact.name,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Medium,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        // A simple selected/unselected marker, themed, no extra Material dependency.
        Text(
            if (checked) "☑" else "☐",
            color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 22.sp,
        )
    }
}
