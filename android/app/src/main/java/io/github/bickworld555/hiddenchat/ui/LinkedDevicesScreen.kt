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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waDanger
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText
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

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("Linked devices", onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val list = devices
            InfoSection("Signed in on") {
                when {
                    list == null -> Text("Loading…", color = waSub(), modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp), fontSize = 14.sp)
                    list.isEmpty() && error.isNotEmpty() -> Text(error, color = waDanger(), modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp), fontSize = 14.sp)
                    list.isEmpty() -> Text("No other devices.", color = waSub(), modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp), fontSize = 14.sp)
                    else -> list.forEach { device ->
                        // The web .wa-info-row.account-device: a device icon, the name + status, and a red "Log out" pill.
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 24.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Smartphone, contentDescription = null, tint = waSub(), modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(22.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(device.name, color = waText(), fontSize = 16.sp, maxLines = 1)
                                Text(
                                    if (device.current) "This device" else if (device.online) "Active now" else "Signed in",
                                    color = if (device.current || device.online) waGreen() else waSub(),
                                    fontSize = 13.sp,
                                )
                            }
                            if (!device.current) {
                                Box(
                                    modifier = Modifier.clip(RoundedCornerShape(18.dp))
                                        .border(1.dp, waDanger().copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                                        .clickable(enabled = busyId != device.id) {
                                            busyId = device.id
                                            scope.launch {
                                                val status = withContext(Dispatchers.IO) {
                                                    NativeServer.from(context)?.deletePath("/api/v1/me/sessions/" + java.net.URLEncoder.encode(device.id, "UTF-8")) ?: 0
                                                }
                                                busyId = ""
                                                if (status in 200..299) refresh++ else error = "Couldn't log out that device."
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                ) { Text(if (busyId == device.id) "…" else "Log out", color = waDanger(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
