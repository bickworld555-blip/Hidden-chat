package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.NativeServer
import io.github.bickworld555.hiddenchat.core.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One signed-in session (device) of the account, from GET /api/v1/me/sessions. */
private data class DeviceRow(val id: String, val name: String, val current: Boolean, val online: Boolean)

/**
 * The native "Linked devices" screen (Phase 1): the account's signed-in sessions (GET /api/v1/me/sessions) with a
 * Log out action for every device except this one (DELETE /api/v1/me/sessions/<id>). Same endpoints the WebView account
 * settings use; no crypto. All network is off the main thread via the authenticated [NativeServer].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkedDevicesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf<List<DeviceRow>?>(null) } // null = loading
    var error by remember { mutableStateOf("") }
    var busyId by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(refresh) {
        error = ""
        val rows = withContext(Dispatchers.IO) {
            val server = NativeServer.from(context) ?: return@withContext null
            server.getArray("/api/v1/me/sessions")?.mapNotNull { item ->
                val m = Json.map(item) ?: return@mapNotNull null
                val id = Json.string(m["id"]) ?: return@mapNotNull null
                DeviceRow(id, Json.string(m["deviceName"]) ?: "Device", m["current"] == true, m["online"] == true)
            }
        }
        if (rows == null) error = "Couldn't load your devices. Check your connection."
        devices = rows ?: emptyList()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Linked devices", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = onBack) { Text("←", color = MaterialTheme.colorScheme.onSurface, fontSize = 22.sp) } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            val list = devices
            Text("SIGNED IN ON", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 6.dp))
            when {
                list == null -> Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                list.isEmpty() && error.isNotEmpty() -> Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                list.isEmpty() -> Text("No other devices.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                else -> list.forEach { device ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(device.name, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                            Text(
                                if (device.current) "This device" else if (device.online) "Active now" else "Signed in",
                                color = if (device.current || device.online) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                            )
                        }
                        if (!device.current) {
                            TextButton(
                                enabled = busyId != device.id,
                                onClick = {
                                    busyId = device.id
                                    scope.launch {
                                        val status = withContext(Dispatchers.IO) {
                                            NativeServer.from(context)?.deletePath("/api/v1/me/sessions/" + java.net.URLEncoder.encode(device.id, "UTF-8")) ?: 0
                                        }
                                        busyId = ""
                                        if (status in 200..299) refresh++ else error = "Couldn't log out that device."
                                    }
                                },
                            ) { Text("Log out", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
