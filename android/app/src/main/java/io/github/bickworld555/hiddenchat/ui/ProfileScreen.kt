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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import io.github.bickworld555.hiddenchat.ui.theme.waBg
import io.github.bickworld555.hiddenchat.ui.theme.waDanger
import io.github.bickworld555.hiddenchat.ui.theme.waGreen
import io.github.bickworld555.hiddenchat.ui.theme.waSub
import io.github.bickworld555.hiddenchat.ui.theme.waText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.NativeImage
import io.github.bickworld555.hiddenchat.NativeProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The native Profile screen (Phase 1). Shows the signed-in account — name, @username, account number, device and photo
 * — from an authenticated GET /api/v1/me ([NativeProfile]), and EDITS the display name (PATCH /api/v1/me) and photo
 * (the Activity's picker → PUT /api/v1/me/avatar, or DELETE to remove) through the same audited endpoints the WebView
 * uses. The server broadcasts the change to every device, so the WebView engine updates itself; this screen does no
 * crypto and never touches the E2E identity. `reloadKey` is bumped by the Activity after a photo change to re-fetch.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    accountId: String,
    reloadKey: Int,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<NativeProfile.Info?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableStateOf(0) }
    var editingName by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf("") }
    var savingName by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(reloadKey, reload) {
        loading = true
        info = withContext(Dispatchers.IO) { runCatching { NativeProfile.load(context) }.getOrNull() }
        loading = false
    }

    val displayName = info?.name?.takeIf { it.isNotBlank() } ?: "Your account"

    Column(modifier = Modifier.fillMaxSize().background(waBg())) {
        InfoHeader("Profile", onBack)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top,
        ) {
            ProfileAvatar(displayName, info?.avatar, onClick = onPickPhoto)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = onPickPhoto) { Text("Change photo", color = waGreen(), fontSize = 13.sp) }
                if (!info?.avatar.isNullOrBlank()) {
                    TextButton(onClick = onRemovePhoto) {
                        Text("Remove", color = waDanger(), fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            // Display name: a static label with an Edit affordance, or the inline editor while editing.
            if (editingName) {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { if (it.length <= NativeProfile.MAX_DISPLAY_NAME + 10) { nameDraft = it; error = "" } },
                    singleLine = true,
                    label = { Text("Display name") },
                    isError = error.isNotEmpty(),
                    enabled = !savingName,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = { editingName = false; error = "" }, enabled = !savingName) { Text("Cancel") }
                    Spacer(Modifier.size(8.dp))
                    Button(
                        enabled = !savingName,
                        onClick = {
                            val candidate = nameDraft
                            val problem = NativeProfile.displayNameError(candidate)
                            if (problem.isNotEmpty()) { error = problem; return@Button }
                            savingName = true
                            scope.launch {
                                val saved = withContext(Dispatchers.IO) { runCatching { NativeProfile.updateName(context, candidate) }.getOrNull() }
                                savingName = false
                                if (saved != null) { editingName = false; reload++ } else { error = "Couldn't save your name. Check your connection." }
                            }
                        },
                    ) { Text(if (savingName) "Saving…" else "Save") }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(displayName, color = waText(), fontWeight = FontWeight.SemiBold, fontSize = 22.sp)
                    IconButton(onClick = { nameDraft = info?.name ?: ""; error = ""; editingName = true }) {
                        Text("✎", color = waGreen(), fontSize = 18.sp)
                    }
                }
            }

            info?.username?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(4.dp))
                Text("@$it", color = waSub(), fontSize = 15.sp)
            }
            val number = info?.number?.takeIf { it.isNotBlank() }
            if (number != null) {
                Spacer(Modifier.height(10.dp))
                Text(formatAccountNumber(number), color = waText(), fontSize = 17.sp)
                Text("Account ID", color = waSub(), fontSize = 12.sp)
            } else if (accountId.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(accountId, color = waText(), fontSize = 15.sp)
                Text("Account", color = waSub(), fontSize = 12.sp)
            }
            info?.deviceName?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(10.dp))
                Text("This device: $it", color = waSub(), fontSize = 13.sp)
            }
            if (error.isNotEmpty() && !editingName) {
                Spacer(Modifier.height(12.dp))
                Text(error, color = waDanger(), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            if (loading) {
                Spacer(Modifier.height(20.dp))
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
}

/** A large (96dp) circular avatar for the profile: initials under the photo (when there is one), tappable to change. */
@Composable
private fun ProfileAvatar(name: String, avatar: String?, onClick: () -> Unit) {
    val context = LocalContext.current
    val url = remember(avatar) { NativeImage.url(context, avatar) }
    val initials = name.trim().split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("").uppercase()
    Box(contentAlignment = Alignment.BottomEnd) {
        Box(
            modifier = Modifier.size(96.dp).clip(CircleShape).background(waGreen()).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials.ifEmpty { "?" }, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 30.sp)
            if (url != null) {
                coil.compose.AsyncImage(
                    model = url,
                    imageLoader = NativeImage.loader(context),
                    contentDescription = null,
                    modifier = Modifier.size(96.dp).clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        // The web .profile-photo-edit badge: a small accent circle with a camera, bottom-right.
        Box(
            modifier = Modifier.size(30.dp).clip(CircleShape).background(waBg()).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(modifier = Modifier.size(26.dp).clip(CircleShape).background(waGreen()), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = "Change photo", tint = Color.White, modifier = Modifier.size(15.dp))
            }
        }
    }
}

/** 10-digit account id as "123 456 7890"; anything else is shown unchanged. */
private fun formatAccountNumber(raw: String): String {
    val digits = raw.filter { it.isDigit() }
    return if (digits.length == 10) "${digits.substring(0, 3)} ${digits.substring(3, 6)} ${digits.substring(6)}" else raw
}
