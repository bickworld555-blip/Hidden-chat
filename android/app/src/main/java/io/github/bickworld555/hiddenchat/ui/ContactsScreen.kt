package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waSub

/**
 * The native Contacts screen (Phase 1): the people the app already knows, with a search box. Tapping one opens its
 * conversation. Read-only over the native store. Styled to mirror the web contact list (.wa-info-header + .wa-search +
 * .wa-row rows).
 */
@Composable
fun ContactsScreen(contacts: List<ContactRowData>, onOpen: (ContactRowData) -> Unit, onBack: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(contacts, query) {
        val q = query.trim()
        if (q.isEmpty()) contacts
        else contacts.filter { it.name.contains(q, ignoreCase = true) || it.id.contains(q, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("Contacts", onBack)
        SearchPill(query, onChange = { query = it }, placeholder = "Search contacts")
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(filtered) { contact -> PickerRow(contact.name, contact.avatar, onClick = { onOpen(contact) }) }
            if (filtered.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(if (query.isBlank()) "No contacts yet" else "No one found", color = waSub(), fontSize = 15.sp)
                    }
                }
            }
        }
    }
}
