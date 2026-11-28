package io.github.bickworld555.hiddenchat.ui

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.bickworld555.hiddenchat.NativeCallManager
import io.github.bickworld555.hiddenchat.R
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.bickworld555.hiddenchat.NativeForegroundSocket
import io.github.bickworld555.hiddenchat.NativeGroupSend
import io.github.bickworld555.hiddenchat.NativeMediaSend
import io.github.bickworld555.hiddenchat.NativeSecurity
import io.github.bickworld555.hiddenchat.NativeSend
import io.github.bickworld555.hiddenchat.NativeSendSocket
import io.github.bickworld555.hiddenchat.NativeTyping
import io.github.bickworld555.hiddenchat.NativeLinkPreview
import io.github.bickworld555.hiddenchat.NativeTypingSender
import io.github.bickworld555.hiddenchat.NativeUiBridge
import io.github.bickworld555.hiddenchat.core.store.NativeStore
import io.github.bickworld555.hiddenchat.ui.theme.HiddenTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * The entry point for the native (Compose) UI — Step 5. Hosts the chat list and the conversation screen, read from the
 * native store (the projections the web app mirrors there) and kept in step through the store's change Flow, with every
 * database read done off the main thread. Registered in the manifest exported=false with no launcher intent, so the app
 * still launches straight into the WebView; reachable only for a device test or behind the native-UI flag.
 */
class NativeUiActivity : FragmentActivity() {
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    // Starting the native-owned socket is deferred ~600ms after the UI becomes visible, so the WebView (which suspends
    // its own socket on the same visibility change) closes first and the two never both decrypt the same message.
    private val startSocket = Runnable { NativeForegroundSocket.start(applicationContext) }
    // Phase 1 native-first: whether an account session exists. Signed out → the native AuthScreen; signed in → the UI.
    // The WebView engine still owns the session (it writes RelaySession); this only reflects its presence. Set true
    // optimistically when the native AuthScreen hands a successful auth result to the engine, and re-read on start.
    private val signedIn = kotlinx.coroutines.flow.MutableStateFlow(false)

    // App language (Settings › App language): wrap the base context in the chosen locale so the native UI's string
    // resources (res/values-bn, values-hi) resolve to it. Default "en" keeps English. Changing the language calls
    // recreate(), which re-runs this with the new locale. Brand strings stay English in every locale.
    override fun attachBaseContext(newBase: android.content.Context) {
        val lang = io.github.bickworld555.hiddenchat.ui.NativeAppSettings.language(newBase)
        val locale = java.util.Locale.forLanguageTag(lang)
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        signedIn.value = io.github.bickworld555.hiddenchat.NativeSession.exists(applicationContext)
        // The messaging engine is the WebView (auth, socket, E2E). As the launcher, make sure it is running underneath.
        io.github.bickworld555.hiddenchat.AppActivity.ensureEngine(this)
        setContent {
            // Native display settings (Settings › Chats › Theme and Settings › Accessibility › Font size), applied live:
            // the Theme override repaints every token and the font-size multiplier scales all text through HiddenTheme.
            // Held at the composition root so the settings sub-screens below can change them and the whole UI reflows.
            var themeMode by remember { mutableStateOf(io.github.bickworld555.hiddenchat.ui.NativeAppSettings.themeMode(applicationContext)) }
            var fontSizeId by remember { mutableStateOf(io.github.bickworld555.hiddenchat.ui.NativeAppSettings.fontSize(applicationContext)) }
            var highContrast by remember { mutableStateOf(io.github.bickworld555.hiddenchat.ui.NativeAppSettings.increaseContrast(applicationContext)) }
            var wallpaper by remember { mutableStateOf(io.github.bickworld555.hiddenchat.ui.NativeAppSettings.wallpaper(applicationContext)) }
            val themeOverride = when (themeMode) { "light" -> false; "dark" -> true; else -> null }
            val fontScale = when (fontSizeId) { "small" -> 0.85f; "large" -> 1.15f; "xlarge" -> 1.3f; else -> 1f }
            HiddenTheme(override = themeOverride, fontScale = fontScale, highContrast = highContrast, wallpaper = wallpaper) {
                val authed by signedIn.collectAsState()
                // After a native sign-in the session (RelaySession) is written by the engine a moment later; poll for it
                // while signed out so the UI switches from onboarding to the chat list as soon as the sign-in is
                // confirmed — robust whether the engine brought us forward before or after it wrote the session. Declared
                // at the top level (not inside the early-return branch, where it would be dropped) and keyed on `authed`
                // so it stops once signed in.
                LaunchedEffect(authed) {
                    while (!authed) {
                        if (io.github.bickworld555.hiddenchat.NativeSession.exists(applicationContext)) { signedIn.value = true; break }
                        kotlinx.coroutines.delay(400)
                    }
                }
                if (!authed) {
                    // Native onboarding: collects credentials, calls /api/v1/auth/* natively, hands the server's exact
                    // result to the WebView engine (which runs the audited key/device-list registration + session).
                    AuthScreen(onAuthenticated = { raw ->
                        // Native acceptSession is PRIMARY: NativeOnboard writes the session, makes native the key owner,
                        // installs the native core and registers this device's E2E keys + device list + preview key, then
                        // the session poll above flips signedIn to the chat list. It also hands the SAME result to the
                        // WebView (requestAuth → pendingAuth); bringing the engine forward lets it consume that and run its
                        // own acceptSession, so the WebView is signed in too — otherwise its `!userId → nativeClearSession`
                        // effect would clear the native session on the next launch, and the Tools/Updates hand-off tabs
                        // would show signed-out. The engine returns to the native UI itself (nativeOpenUi) when done.
                        Thread({
                            val ok = io.github.bickworld555.hiddenchat.NativeOnboard.accept(applicationContext, raw)
                            mainHandler.post {
                                if (ok) io.github.bickworld555.hiddenchat.AppActivity.bringToFront(this@NativeUiActivity)
                                else toast("Couldn't complete sign-in. Try again.")
                            }
                        }, "native-onboard").start()
                        true
                    })
                    return@HiddenTheme
                }
                val store = remember { NativeStore.get(applicationContext) }
                // Re-read whenever the store changes (the web app mirrors new chats/messages in); never on the main thread.
                val version by (store?.changes ?: remember { MutableStateFlow(0L) }).collectAsState()

                var chats by remember { mutableStateOf(emptyList<ChatRowData>()) }
                var contacts by remember { mutableStateOf(emptyList<ContactRowData>()) }
                var openChat by remember { mutableStateOf<ChatRowData?>(null) }
                // Calls tab (native): whether the native Calls screen is showing, plus the mirrored call log + favourites
                // JSON it renders (read on the version/changes flow, like chats/contacts).
                var showCalls by remember { mutableStateOf(false) }
                var callLogsJson by remember { mutableStateOf<String?>(null) }
                var favouritesJson by remember { mutableStateOf<String?>(null) }
                // Updates tab (native): whether the native Updates screen is showing, plus the status feed + channels it
                // renders (fetched from the server when the tab opens; the status content stays in the audited engine).
                var showUpdates by remember { mutableStateOf(false) }
                var statusFeed by remember { mutableStateOf<io.github.bickworld555.hiddenchat.NativeStatus.Feed?>(null) }
                var channels by remember { mutableStateOf<List<io.github.bickworld555.hiddenchat.NativeStatus.Channel>>(emptyList()) }
                LaunchedEffect(showUpdates) {
                    if (showUpdates) {
                        statusFeed = withContext(Dispatchers.IO) { runCatching { io.github.bickworld555.hiddenchat.NativeStatus.feed(applicationContext) }.getOrNull() }
                        channels = withContext(Dispatchers.IO) { runCatching { io.github.bickworld555.hiddenchat.NativeStatus.channels(applicationContext) }.getOrDefault(emptyList()) }
                    }
                }
                var showTools by remember { mutableStateOf(false) }
                var showNewChat by remember { mutableStateOf(false) }
                // Stage 1 native groups: the group-creation picker (reached from the new-chat picker's "New group").
                var showNewGroup by remember { mutableStateOf(false) }
                var messages by remember { mutableStateOf(emptyList<MessageRowData>()) }
                var loadingMessages by remember { mutableStateOf(false) }
                // Item 4 forwarding + multi-select: the message(s) being forwarded; while non-empty, the chat picker
                // (NewChatScreen) is shown to choose the target, then each is sent there with the forwarded flag (in
                // chat order). A single Forward and a multi-select Forward both populate this list.
                var forwardingMessages by remember { mutableStateOf<List<MessageRowData>>(emptyList()) }
                // Item 4 disappearing: the open chat's timer in seconds (0 = off), read in the effect below.
                var disappear by remember { mutableStateOf(0L) }
                // Phase 1 native shell: the top-level native screen ("chats"/"settings"/"profile"/"contacts"), the
                // native-UI app-lock gate, and the signed-in account id. None of this touches the crypto core,
                // the socket owner, or the launcher — it only adds native screens reachable from the chat list.
                var screen by remember { mutableStateOf("chats") }
                var locked by remember { mutableStateOf(NativeSecurity.appLockOn(applicationContext)) }
                var accountId by remember { mutableStateOf("") }
                // Phase 1 self sign-out: set true after asking the engine to log out; the effect below waits for the
                // session to disappear, then reflects it (signed out → onboarding; an account-switch keeps us in).
                var signingOut by remember { mutableStateOf(false) }
                LaunchedEffect(signingOut) {
                    if (!signingOut) return@LaunchedEffect
                    var waited = 0
                    while (io.github.bickworld555.hiddenchat.NativeSession.exists(applicationContext) && waited < 8000) {
                        kotlinx.coroutines.delay(300); waited += 300
                    }
                    signedIn.value = io.github.bickworld555.hiddenchat.NativeSession.exists(applicationContext)
                    signingOut = false
                }
                var secureScreen by remember { mutableStateOf(NativeSecurity.secureScreenOn(applicationContext)) }
                var appLock by remember { mutableStateOf(NativeSecurity.appLockOn(applicationContext)) }
                // Phase 5: the system photo picker (no runtime permission). The picked photo is encrypted, uploaded and
                // sent to the open chat off the main thread (NativeMediaSend).
                var pendingViewOnce by remember { mutableStateOf(false) }
                // Group parity (item 4): a structured attachment (location/contact) seals with the group Sender Keys for a
                // "group:<id>" chat, else the 1:1 ratchet — the native-first send either way, with the WebView fallback.
                fun sendStructuredTo(chatId: String, content: String): Boolean =
                    if (chatId.startsWith("group:")) NativeGroupSend.sendGroupStructured(applicationContext, chatId, content)
                    else NativeSend.sendStructured(applicationContext, chatId, content)
                val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
                    val chatId = openChat?.id
                    val viewOnce = pendingViewOnce
                    if (picked != null && chatId != null) {
                        Thread({ NativeMediaSend.sendPhoto(applicationContext, chatId, picked, viewOnce = viewOnce) }, "native-photo").start()
                    }
                }
                // W1–W3 chat backup / restore / export via the Storage Access Framework: the entered password (or chosen
                // chat) is held here while the system picker returns a content Uri, then the seal/open + file I/O runs off
                // the main thread (NativeBackup). No backend involvement — the file lives wherever the user picks.
                var backupPassword by remember { mutableStateOf("") }
                var restorePassword by remember { mutableStateOf("") }
                var exportChat by remember { mutableStateOf<Pair<String, String>?>(null) }
                val backupSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                    val pw = backupPassword
                    if (uri != null && pw.isNotEmpty()) Thread({
                        val ok = runCatching {
                            val text = io.github.bickworld555.hiddenchat.NativeBackup.seal(io.github.bickworld555.hiddenchat.NativeBackup.buildData(applicationContext), pw)
                            val out = applicationContext.contentResolver.openOutputStream(uri) ?: return@runCatching false
                            out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                            true
                        }.getOrDefault(false)
                        mainHandler.post { toast(getString(if (ok) R.string.backup_created else R.string.backup_failed)) }
                    }, "native-backup").start()
                }
                val restoreOpenLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    val pw = restorePassword
                    if (uri != null && pw.isNotEmpty()) Thread({
                        val result = runCatching {
                            val text = applicationContext.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                            val data = io.github.bickworld555.hiddenchat.NativeBackup.open(text, pw)
                            io.github.bickworld555.hiddenchat.NativeBackup.restore(applicationContext, data)
                        }
                        mainHandler.post {
                            result.fold(
                                { added -> toast(getString(R.string.backup_restored, added.second)) },
                                { toast(getString(R.string.backup_failed)) },
                            )
                        }
                    }, "native-restore").start()
                }
                val exportSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
                    val target = exportChat
                    if (uri != null && target != null) Thread({
                        val ok = runCatching {
                            val names = contacts.associate { it.id to it.name }
                            val text = io.github.bickworld555.hiddenchat.NativeBackup.exportChatText(applicationContext, target.first, target.second) { id -> names[id] ?: target.second }
                            applicationContext.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                            true
                        }.getOrDefault(false)
                        mainHandler.post { toast(getString(if (ok) R.string.backup_exported else R.string.backup_failed)) }
                    }, "native-export").start()
                }
                // Phase 1 profile photo: the picked image is downscaled and uploaded (PUT /api/v1/me/avatar) off the main
                // thread; bumping profileReload re-fetches the Profile screen so the new photo shows. No crypto.
                var profileReload by remember { mutableStateOf(0) }
                val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
                    if (picked != null) Thread({
                        val bytes = io.github.bickworld555.hiddenchat.NativeAvatar.readScaled(applicationContext, picked)
                        val saved = bytes != null && io.github.bickworld555.hiddenchat.NativeProfile.updateAvatar(applicationContext, bytes, "image/jpeg") != null
                        mainHandler.post { if (saved) profileReload++ else toast("Couldn't update your photo.") }
                    }, "native-avatar").start()
                }
                // Stage 3 attachments. All reuse the proven native media send (NativeMediaSend.sendPhoto handles any file
                // — its thumbnail is simply null for non-images) or a structured send; direct chats only (the menu is
                // gated there). The chat id is read from openChat when the result returns, the same pattern as photoPicker.
                var showContactShare by remember { mutableStateOf(false) }
                var cameraUri by remember { mutableStateOf<android.net.Uri?>(null) }
                val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
                    val uri = cameraUri; val chatId = openChat?.id
                    if (ok && uri != null && chatId != null) Thread({ NativeMediaSend.sendPhoto(applicationContext, chatId, uri) }, "native-camera").start()
                }
                val launchCamera = {
                    try {
                        val file = java.io.File(applicationContext.cacheDir, "cam_${System.currentTimeMillis()}.jpg")
                        val uri = androidx.core.content.FileProvider.getUriForFile(applicationContext, applicationContext.packageName + ".fileprovider", file)
                        cameraUri = uri
                        cameraLauncher.launch(uri)
                    } catch (failed: Throwable) { toast("Camera unavailable.") }
                }
                val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    if (granted) launchCamera() else toast("Camera permission is needed.")
                }
                val gifPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { picked ->
                    val chatId = openChat?.id
                    if (picked != null && chatId != null) Thread({ NativeMediaSend.sendPhoto(applicationContext, chatId, picked) }, "native-gif").start()
                }
                val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { picked ->
                    val chatId = openChat?.id
                    if (picked != null && chatId != null) Thread({ NativeMediaSend.sendPhoto(applicationContext, chatId, picked) }, "native-audio").start()
                }
                val sendLocation = {
                    val chatId = openChat?.id
                    if (chatId != null) Thread({
                        val content = io.github.bickworld555.hiddenchat.NativeLocation.current(applicationContext)
                        if (content == null) mainHandler.post { toast("Couldn't get your location — try again outdoors.") }
                        else if (!sendStructuredTo(chatId, content)) NativeUiBridge.requestSend(chatId, content, null)
                    }, "native-location").start() else Unit
                }
                val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
                    if (grants.values.any { it }) sendLocation() else toast("Location permission is needed.")
                }

                // Native calls (gated behind hm_native_calls): the mic — and the camera for a video call — must be
                // granted before the native WebRTC engine opens the device, so a call start/accept runs through this.
                // Item 6 native voice notes: one recorder for the open conversation + the mic-permission request (the
                // first press asks; the user presses again once granted). The recorder opens the mic only on a press.
                val voiceRecorder = remember { io.github.bickworld555.hiddenchat.NativeVoiceRecorder() }
                val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    if (!granted) toast("Microphone permission is needed to record a voice note.")
                }
                var pendingCallAction by remember { mutableStateOf<(() -> Unit)?>(null) }
                val callPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
                    val action = pendingCallAction; pendingCallAction = null
                    if (grants.values.all { it }) action?.invoke() else toast("Microphone permission is needed for calls.")
                }
                fun ensureCallPermsThen(video: Boolean, action: () -> Unit) {
                    val needed = buildList {
                        add(android.Manifest.permission.RECORD_AUDIO)
                        if (video) add(android.Manifest.permission.CAMERA)
                    }
                    val missing = needed.filter {
                        androidx.core.content.ContextCompat.checkSelfPermission(this@NativeUiActivity, it) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    }
                    if (missing.isEmpty()) action() else { pendingCallAction = action; callPermission.launch(missing.toTypedArray()) }
                }
                // A call button: native (ring + signaling + screen, no WebView) when hm_native_calls is on, else the
                // existing WebView call path (ask the engine to place it and bring the WebView forward).
                fun startNativeOrWebCall(peerId: String, name: String, avatar: String, video: Boolean) {
                    if (NativeCallManager.enabled(applicationContext)) {
                        ensureCallPermsThen(video) { NativeCallManager.startOutgoing(applicationContext, peerId, name, avatar, video) }
                    } else {
                        NativeUiBridge.requestCall(peerId, video)
                        io.github.bickworld555.hiddenchat.AppActivity.bringToFront(this@NativeUiActivity)
                    }
                }
                fun resolvePeer(peerId: String): Pair<String, String> {
                    contacts.firstOrNull { it.id == peerId }?.let { return it.name to it.avatar }
                    chats.firstOrNull { it.id == peerId }?.let { return it.name to it.avatar }
                    return peerId to ""
                }

                LaunchedEffect(Unit) {
                    accountId = withContext(Dispatchers.IO) { runCatching { store?.owner() }.getOrNull() ?: "" }
                }

                LaunchedEffect(version) {
                    chats = withContext(Dispatchers.IO) { readChats(store) }
                    contacts = withContext(Dispatchers.IO) { readContacts(store) }
                    callLogsJson = withContext(Dispatchers.IO) { runCatching { store?.callLogsJson() }.getOrNull() }
                    favouritesJson = withContext(Dispatchers.IO) { runCatching { store?.favouritesJson() }.getOrNull() }
                }
                // Opening a chat asks the web app to load + mirror its message window (the start-up window may not have
                // reached it), so the conversation shows messages rather than "No messages". The spinner clears when
                // messages arrive or after a grace period (a genuinely empty chat).
                LaunchedEffect(openChat) {
                    val current = openChat
                    if (current == null) {
                        loadingMessages = false
                    } else {
                        loadingMessages = true
                        NativeUiBridge.requestMessages(current.id)
                        // Checklist item 4: opening a chat sends read receipts for its new incoming messages (so the peer
                        // sees "read") and clears the unread badge — only when native owns the online socket (otherwise
                        // the WebView owns receipts). Off the main thread (DB + socket write).
                        if (NativeForegroundSocket.isOnline()) {
                            withContext(Dispatchers.IO) {
                                val ids = try { store?.markChatRead(current.id) ?: emptyList() } catch (ignored: Throwable) { emptyList() }
                                for (id in ids) NativeForegroundSocket.sendRawFrame(org.json.JSONObject().put("type", "message:read").put("messageId", id).toString())
                            }
                        }
                        kotlinx.coroutines.delay(4000)
                        loadingMessages = false
                    }
                }
                LaunchedEffect(openChat, version) {
                    val current = openChat
                    val loaded = if (current == null) emptyList() else withContext(Dispatchers.IO) { readMessages(store, current.id) }
                    messages = loaded
                    if (loaded.isNotEmpty()) loadingMessages = false
                }
                // Item 4 disappearing: the open chat's current timer (re-read on change), and a 30s expiry sweep while open.
                LaunchedEffect(openChat, version) {
                    val c = openChat
                    disappear = if (c == null) 0L else withContext(Dispatchers.IO) { runCatching { store?.disappearSeconds(c.id) }.getOrNull() ?: 0L }
                }
                LaunchedEffect(openChat) {
                    while (openChat != null) {
                        withContext(Dispatchers.IO) { runCatching { store?.sweepExpired() } }
                        kotlinx.coroutines.delay(30_000)
                    }
                }

                // Android back from a sub-screen returns to the list rather than leaving the app.
                BackHandler(enabled = openChat != null) { openChat = null }
                BackHandler(enabled = showCalls && openChat == null) { showCalls = false }
                BackHandler(enabled = showUpdates && openChat == null) { showUpdates = false }
                BackHandler(enabled = showTools && openChat == null) { showTools = false }
                BackHandler(enabled = showNewChat) { showNewChat = false }
                BackHandler(enabled = showNewGroup) { showNewGroup = false }
                BackHandler(enabled = showContactShare) { showContactShare = false }
                BackHandler(enabled = forwardingMessages.isNotEmpty()) { forwardingMessages = emptyList() }
                // Native shell: a sub-screen returns to Settings; Settings returns to the chat list.
                BackHandler(enabled = !locked && (screen == "profile" || screen == "devices" ||
                    screen == "account" || screen == "privacy" || screen == "chats_settings" || screen == "accessibility" || screen == "language")) {
                    screen = "settings"
                }
                // Contacts is reached from the Account sub-screen, so it steps back there.
                BackHandler(enabled = !locked && screen == "contacts") { screen = "account" }
                // Starred + Scheduled + Backup are reached from the Chats settings sub-screen (BackupScreen handles its
                // own inner back first).
                BackHandler(enabled = !locked && (screen == "starred" || screen == "scheduled" || screen == "backup")) { screen = "chats_settings" }
                // Broadcast lists are reached from the chat-list ⋮ menu (BroadcastScreen handles its own inner back first).
                BackHandler(enabled = !locked && screen == "broadcasts") { screen = "chats" }
                BackHandler(enabled = !locked && screen == "settings") { screen = "chats" }

                val current = openChat
                // Settings hand-off: the data-heavy, backend-coupled Settings items (Subscription, Lists, Notifications,
                // Storage, Facebook & Instagram, backup, Help, Feedback, Invite, change-password, username, delete) open
                // the audited WebView flow. The target is a deep-link token "<tab>#<sheet>" (e.g. "tools#backup"); the web
                // consumes it on becoming visible (App.jsx) — switch to the tab and open the sheet. Bring the engine forward.
                val settingsHandoff: (String) -> Unit = { target ->
                    NativeUiBridge.requestShowTab(target)
                    io.github.bickworld555.hiddenchat.AppActivity.bringToFront(this@NativeUiActivity)
                }
                Box(Modifier.fillMaxSize()) {
                when {
                    // Phase 1 self sign-out in progress: a brief gate while the engine runs the audited logout; once the
                    // session is cleared, signedIn flips and the whole signed-in tree unmounts to the onboarding screen.
                    signingOut -> SigningOutScreen()
                    // Native app-lock gate (Phase 1): nothing shows until the phone's biometrics / device credential
                    // confirm. Prompts AppSecurity through NativeSecurity; a success clears the lock for this session.
                    locked -> UnlockScreen(onPrompt = {
                        NativeSecurity.authenticate(this@NativeUiActivity, "Unlock Hidden Messenger", "") { ok, _ ->
                            if (ok) locked = false
                        }
                    })
                    screen == "devices" -> LinkedDevicesScreen(onBack = { screen = "settings" })
                    screen == "profile" -> ProfileScreen(
                        accountId = accountId,
                        reloadKey = profileReload,
                        onPickPhoto = { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        onRemovePhoto = {
                            Thread({
                                val removed = io.github.bickworld555.hiddenchat.NativeProfile.removeAvatar(applicationContext)
                                mainHandler.post { if (removed) profileReload++ else toast("Couldn't remove your photo.") }
                            }, "native-avatar-rm").start()
                        },
                        onBack = { screen = "settings" },
                    )
                    screen == "contacts" -> ContactsScreen(
                        contacts,
                        onOpen = { contact ->
                            screen = "chats"
                            openChat = ChatRowData(contact.id, contact.name, "", "", 0, contact.avatar)
                        },
                        onBack = { screen = "account" },
                    )
                    screen == "settings" -> SettingsScreen(
                        accountId = accountId,
                        secureScreen = secureScreen,
                        onToggleSecureScreen = { on -> NativeSecurity.setSecureScreen(this@NativeUiActivity, on); secureScreen = on },
                        appLock = appLock,
                        onToggleAppLock = { on -> NativeSecurity.setAppLock(applicationContext, on); appLock = on },
                        unlockAvailable = NativeSecurity.unlockStatus(applicationContext) == "available",
                        onOpenProfile = { screen = "profile" },
                        onOpenDevices = { screen = "devices" },
                        onOpenAccount = { screen = "account" },
                        onOpenPrivacy = { screen = "privacy" },
                        onOpenChats = { screen = "chats_settings" },
                        onOpenAccessibility = { screen = "accessibility" },
                        onOpenLanguage = { screen = "language" },
                        onHandoff = settingsHandoff,
                        // Native sign-out (no WebView hand-off): server logout + native E2E key wipe + session clear
                        // (NativeSignOut), off the main thread. signingOut shows the gate; the session poll above then
                        // sees RelaySession gone and returns to onboarding.
                        onSignOut = {
                            signingOut = true
                            Thread({ io.github.bickworld555.hiddenchat.NativeSignOut.signOut(applicationContext) }, "native-signout").start()
                        },
                        onBack = { screen = "chats" },
                    )
                    screen == "account" -> AccountScreen(
                        appLock = appLock,
                        onToggleAppLock = { on -> NativeSecurity.setAppLock(applicationContext, on); appLock = on },
                        unlockAvailable = NativeSecurity.unlockStatus(applicationContext) == "available",
                        onOpenContacts = { screen = "contacts" },
                        onHandoff = settingsHandoff,
                        onBack = { screen = "settings" },
                    )
                    screen == "privacy" -> PrivacyScreen(
                        secureScreen = secureScreen,
                        onToggleSecureScreen = { on -> NativeSecurity.setSecureScreen(this@NativeUiActivity, on); secureScreen = on },
                        appLock = appLock,
                        onToggleAppLock = { on -> NativeSecurity.setAppLock(applicationContext, on); appLock = on },
                        unlockAvailable = NativeSecurity.unlockStatus(applicationContext) == "available",
                        onHandoff = settingsHandoff,
                        onBack = { screen = "settings" },
                    )
                    screen == "chats_settings" -> ChatsSettingsScreen(
                        themeMode = themeMode,
                        onChangeTheme = { mode -> themeMode = mode; io.github.bickworld555.hiddenchat.ui.NativeAppSettings.setThemeMode(applicationContext, mode) },
                        wallpaper = wallpaper,
                        onChangeWallpaper = { id -> wallpaper = id; io.github.bickworld555.hiddenchat.ui.NativeAppSettings.setWallpaper(applicationContext, id) },
                        onOpenStarred = { screen = "starred" },
                        onOpenScheduled = { screen = "scheduled" },
                        onOpenBackup = { screen = "backup" },
                        onHandoff = settingsHandoff,
                        onBack = { screen = "settings" },
                    )
                    screen == "backup" -> BackupScreen(
                        chats = chats,
                        onCreateBackup = { pw ->
                            backupPassword = pw
                            val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                            runCatching { backupSaveLauncher.launch("hidden-messenger-backup-$date.hmbackup") }
                        },
                        onRestore = { pw -> restorePassword = pw; runCatching { restoreOpenLauncher.launch(arrayOf("*/*")) } },
                        onExportChat = { id, title ->
                            exportChat = id to title
                            runCatching { exportSaveLauncher.launch("chat-${title.replace(Regex("[^A-Za-z0-9._-]"), "_")}.txt") }
                        },
                        onBack = { screen = "chats_settings" },
                    )
                    screen == "scheduled" -> ScheduledScreen(
                        nameFor = { id -> resolvePeer(id).first.ifBlank { id } },
                        onBack = { screen = "chats_settings" },
                    )
                    screen == "starred" -> StarredScreen(
                        reloadKey = 0,
                        onOpen = { chatKey, _ ->
                            // Open the starred message's chat (native opens at the newest message; scroll-to is a later add).
                            openChat = chats.find { it.id == chatKey } ?: run {
                                val (name, avatar) = resolvePeer(chatKey)
                                ChatRowData(chatKey, name.ifBlank { chatKey }, "", "", 0, avatar)
                            }
                            screen = "chats"
                        },
                        onBack = { screen = "chats_settings" },
                    )
                    screen == "accessibility" -> AccessibilityScreen(
                        fontSize = fontSizeId,
                        onChangeFontSize = { id -> fontSizeId = id; io.github.bickworld555.hiddenchat.ui.NativeAppSettings.setFontSize(applicationContext, id) },
                        increaseContrast = highContrast,
                        onToggleContrast = { on -> highContrast = on; io.github.bickworld555.hiddenchat.ui.NativeAppSettings.setIncreaseContrast(applicationContext, on) },
                        onBack = { screen = "settings" },
                    )
                    screen == "language" -> AppLanguageScreen(
                        language = io.github.bickworld555.hiddenchat.ui.NativeAppSettings.language(applicationContext),
                        onChangeLanguage = { code ->
                            io.github.bickworld555.hiddenchat.ui.NativeAppSettings.setLanguage(applicationContext, code)
                            // Re-create the activity so attachBaseContext applies the new locale to the string resources.
                            recreate()
                        },
                        onBack = { screen = "settings" },
                    )
                    // W6 broadcast lists: native management + fan-out, reached from the chat-list ⋮ menu. The member
                    // picker uses the mirrored native contacts; sending reuses the proven native 1:1 send per recipient.
                    screen == "broadcasts" -> BroadcastScreen(contacts = contacts, onBack = { screen = "chats" })
                    // Item 4 forwarding + multi-select: pick a target chat, then send each chosen message there with the
                    // forwarded flag, oldest-first (the list is already in chat order).
                    forwardingMessages.isNotEmpty() -> NewChatScreen(
                        contacts,
                        onPick = { contact ->
                            val msgs = forwardingMessages
                            forwardingMessages = emptyList()
                            Thread({
                                for (msg in msgs) {
                                    if (msg.text.isNotEmpty()) try { NativeSend.sendText(applicationContext, contact.id, msg.text, null, true) } catch (ignored: Throwable) { /* best-effort */ }
                                }
                            }, "native-forward").start()
                        },
                        onBack = { forwardingMessages = emptyList() },
                    )
                    // Stage 3 contact share: pick a Hidden Messenger contact to send as a card to the open chat (reuses
                    // the contacts picker). openChat stays set underneath, so the card goes to the conversation we came from.
                    showContactShare -> NewChatScreen(
                        contacts,
                        onPick = { contact ->
                            val chatId = openChat?.id
                            showContactShare = false
                            if (chatId != null) Thread({
                                val card = io.github.bickworld555.hiddenchat.NativeContactCard.contentFor(contact.id, contact.name, contact.avatar)
                                if (!sendStructuredTo(chatId, card)) NativeUiBridge.requestSend(chatId, card, null)
                            }, "native-contact-share").start()
                        },
                        onBack = { showContactShare = false },
                    )
                    showNewGroup -> NewGroupScreen(
                        contacts,
                        onCreate = { groupName, memberIds ->
                            Thread({
                                val id = try { io.github.bickworld555.hiddenchat.NativeGroupCreate.create(applicationContext, groupName, memberIds) } catch (ignored: Throwable) { null }
                                mainHandler.post {
                                    if (id != null) { showNewGroup = false; openChat = ChatRowData("group:$id", groupName, "", "", 0, "") }
                                    else toast("Couldn't create the group.")
                                }
                            }, "native-group-create").start()
                        },
                        onBack = { showNewGroup = false },
                    )
                    showNewChat -> NewChatScreen(
                        contacts,
                        onPick = { contact ->
                            showNewChat = false
                            openChat = ChatRowData(contact.id, contact.name, "", "", 0, contact.avatar)
                        },
                        onBack = { showNewChat = false },
                        onNewGroup = { showNewChat = false; showNewGroup = true },
                    )
                    // Native Tools tab: a faithful native port of the web phone Tools menu (the inline BusinessTools groups).
                    // Every inner option (catalogue, labels, greeting/away auto-messages, short link, broadcasts, lists) reads
                    // or writes business data behind the audited engine and its forms, so each row hands off to the WebView
                    // Tools tab (onOpenWeb → requestShowTab("business")).
                    showTools && current == null -> ToolsScreen(
                        onOpenWeb = {
                            NativeUiBridge.requestShowTab("business")
                            io.github.bickworld555.hiddenchat.AppActivity.bringToFront(this@NativeUiActivity)
                        },
                        onChats = { showTools = false },
                        onCalls = { showTools = false; showCalls = true },
                        onUpdates = { showTools = false; showUpdates = true },
                    )
                    // Native Updates tab: a faithful native port of the web UpdatesView (status feed + channels). Viewing a
                    // story, posting a status, or opening a channel hands off to the audited engine (the status content is
                    // E2E; onOpenWeb shows the WebView Updates tab).
                    showUpdates && current == null -> UpdatesScreen(
                        feed = statusFeed,
                        channels = channels,
                        onOpenWeb = {
                            NativeUiBridge.requestShowTab("updates")
                            io.github.bickworld555.hiddenchat.AppActivity.bringToFront(this@NativeUiActivity)
                        },
                        onChats = { showUpdates = false },
                        onCalls = { showUpdates = false; showCalls = true },
                        onOpenTools = { showUpdates = false; showTools = true },
                        onShowWebTab = { tab ->
                            NativeUiBridge.requestShowTab(tab)
                            io.github.bickworld555.hiddenchat.AppActivity.bringToFront(this@NativeUiActivity)
                        },
                    )
                    // Native Calls tab: a faithful native port of the web CallsView (call history + favourites + keypad).
                    // Calls themselves still run through the native call path (requestCall); Updates is now native too.
                    showCalls && current == null -> CallsScreen(
                        callLogsJson = callLogsJson,
                        favouritesJson = favouritesJson,
                        // The call pickers list people the way the web CallsView does — derived from the chat list
                        // (always populated natively) merged with the mirrored contacts, groups excluded.
                        contacts = (contacts + chats.filter { !it.id.startsWith("group:") }.map { ContactRowData(it.id, it.name, it.avatar) }).distinctBy { it.id },
                        onCall = { peerId, video ->
                            val (name, avatar) = resolvePeer(peerId)
                            startNativeOrWebCall(peerId, name, avatar, video)
                        },
                        onToggleFavourite = { chatId -> NativeUiBridge.requestFavourite(chatId) },
                        onKeypadCall = { query, video, onResult ->
                            Thread({
                                val found = runCatching { NativeLookup.account(applicationContext, query) }.getOrNull()
                                mainHandler.post {
                                    if (found != null) {
                                        val (name, avatar) = resolvePeer(found.id)
                                        startNativeOrWebCall(found.id, name.ifBlank { found.id }, avatar, video)
                                        onResult(true)
                                    } else onResult(false)
                                }
                            }, "native-keypad-call").start()
                        },
                        onOpenSettings = { showCalls = false; screen = "settings" },
                        onChats = { showCalls = false },
                        onOpenUpdates = { showCalls = false; showUpdates = true },
                        onOpenTools = { showCalls = false; showTools = true },
                        onShowWebTab = { tab ->
                            NativeUiBridge.requestShowTab(tab)
                            io.github.bickworld555.hiddenchat.AppActivity.bringToFront(this@NativeUiActivity)
                        },
                    )
                    current == null -> ChatListScreen(
                        chats = chats,
                        onOpenChat = { openChat = it },
                        onNewChat = { showNewChat = true },
                        onNewGroup = { showNewGroup = true },
                        onOpenBroadcasts = { screen = "broadcasts" },
                        onOpenSettings = { screen = "settings" },
                        onOpenCalls = { showCalls = true },
                        onOpenUpdates = { showUpdates = true },
                        onOpenTools = { showTools = true },
                        // Calls, Updates and Tools are now native (onOpenCalls / onOpenUpdates / onOpenTools). onShowWebTab
                        // remains for any other hand-off a row still needs to make to the WebView.
                        onShowWebTab = { tab ->
                            NativeUiBridge.requestShowTab(tab)
                            io.github.bickworld555.hiddenchat.AppActivity.bringToFront(this@NativeUiActivity)
                        },
                    )
                    else -> {
                        // Checklist item 4 typing indicators: the peer's / group members' live "typing…" (receive) and
                        // announcing our own (send). Group parity: a group shows "Alice is typing…" from groupActivity.
                        // Both flow over the native-owned socket, so they are inert unless native owns it.
                        val typing by NativeTyping.activity.collectAsState()
                        val groupTyping by NativeTyping.groupActivity.collectAsState()
                        val isGroup = current.id.startsWith("group:")
                        // Phase 1 contact management: whether this peer is currently blocked, read from the server block
                        // list (drives the ⋮ menu's block/unblock label). Direct chats only; re-read on chat change.
                        var blockedPeer by remember(current.id) { mutableStateOf(false) }
                        LaunchedEffect(current.id) {
                            blockedPeer = if (isGroup) false else withContext(Dispatchers.IO) {
                                runCatching { io.github.bickworld555.hiddenchat.NativeContacts.isBlocked(applicationContext, current.id) }.getOrDefault(false)
                            }
                        }
                        // W4 starred messages: the account's starred message ids (NativeStars → GET /api/v1/stars), loaded
                        // off the main thread when the chat opens, so each bubble can show the ★ and the menu can toggle it.
                        var starredIds by remember(current.id) { mutableStateOf(emptySet<String>()) }
                        LaunchedEffect(current.id) {
                            starredIds = withContext(Dispatchers.IO) {
                                runCatching { io.github.bickworld555.hiddenchat.NativeStars.ids(applicationContext) }.getOrDefault(emptySet())
                            }
                        }
                        val typingSender = remember(current.id) {
                            NativeTypingSender(current.id) { frame -> NativeForegroundSocket.sendRawFrame(frame.toString()) }
                        }
                        androidx.compose.runtime.DisposableEffect(current.id) { onDispose { typingSender.stop() } }
                        ConversationScreen(
                            current.name,
                            messages,
                            loading = loadingMessages && messages.isEmpty(),
                            onBack = { openChat = null },
                            // Fully-native send (native device-list trust + sealing + native socket) when possible; falls
                            // back to the web app's E2E relay when the native socket is closed (foreground) or the native
                            // core is unavailable. Off the main thread (it fetches device lists + encrypts).
                            onSend = { text, replyToId ->
                                val chatId = current.id
                                Thread({
                                    // Item 4 replies: replyToId (or null) rides in the inner `r` field. Groups seal with the
                                    // native Sender Keys core (NativeGroupSend); direct chats with the 1:1 ratchet (NativeSend).
                                    val sent = try {
                                        if (isGroup) NativeGroupSend.sendGroupText(applicationContext, chatId, text, replyToId)
                                        else NativeSend.sendText(applicationContext, chatId, text, replyToId)
                                    } catch (ignored: Throwable) { false }
                                    if (!sent) NativeUiBridge.requestSend(chatId, text, replyToId) // WebView fallback now carries the reply target
                                }, "native-send").start()
                            },
                            // Stage 3: the 📎 attachment menu. Direct chats only (the photo/structured send paths are 1:1).
                            onAttachment = { type ->
                                // Group parity (item 4): attachments work in groups too — the pickers send through
                                // NativeMediaSend / sendStructuredTo, which seal with the group Sender Keys for a group chat.
                                when (type) {
                                    "camera" ->
                                        if (androidx.core.content.ContextCompat.checkSelfPermission(this@NativeUiActivity, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) launchCamera()
                                        else cameraPermission.launch(android.Manifest.permission.CAMERA)
                                    "photo" -> { pendingViewOnce = false; photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                                    "viewonce" -> { pendingViewOnce = true; photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                                    "gif" -> gifPicker.launch("image/gif")
                                    "audio" -> audioPicker.launch("audio/*")
                                    "location" ->
                                        if (androidx.core.content.ContextCompat.checkSelfPermission(this@NativeUiActivity, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) sendLocation()
                                        else locationPermission.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
                                    "contact" -> showContactShare = true
                                    else -> {}
                                }
                            },
                            // Phase 5 view-once: consume a received view-once on the server + decrypt it off the main thread,
                            // then hand the plaintext bytes back to show it full-screen once.
                            onViewOnce = { messageId, content, cb ->
                                Thread({
                                    val bytes = try { io.github.bickworld555.hiddenchat.NativeViewOnce.open(applicationContext, messageId, content) } catch (ignored: Throwable) { null }
                                    runOnUiThread { cb(bytes) }
                                }, "native-viewonce").start()
                            },
                            // Phase 5 scheduled messages: long-press Send → pick a date + time → the web app seals it now and
                            // the server delivers it then (POST /api/v1/scheduled). Direct chats only.
                            onSchedule = { text ->
                                if (!isGroup) {
                                    val chatId = current.id
                                    val cal = java.util.Calendar.getInstance()
                                    android.app.DatePickerDialog(this@NativeUiActivity, { _, y, m, d ->
                                        android.app.TimePickerDialog(this@NativeUiActivity, { _, h, min ->
                                            val c = java.util.Calendar.getInstance()
                                            c.set(y, m, d, h, min, 0); c.set(java.util.Calendar.MILLISECOND, 0)
                                            val sendAt = c.timeInMillis
                                            if (sendAt > System.currentTimeMillis() + 30_000) {
                                                // Native-first: seal + POST /api/v1/scheduled natively (off the main thread
                                                // for the network); fall back to the audited WebView schedule path only when
                                                // the native core/server is unavailable or the server rejected it.
                                                Thread({
                                                    val ok = try { NativeSend.scheduleText(applicationContext, chatId, text, sendAt) } catch (ignored: Throwable) { false }
                                                    if (!ok) NativeUiBridge.requestSchedule(chatId, text, sendAt)
                                                }, "native-schedule").start()
                                                android.widget.Toast.makeText(applicationContext, "Scheduled", android.widget.Toast.LENGTH_SHORT).show()
                                            } else {
                                                android.widget.Toast.makeText(applicationContext, "Pick a future time", android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), false).show()
                                    }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)).apply {
                                        datePicker.minDate = System.currentTimeMillis()
                                    }.show()
                                }
                            },
                            // Item 6 native voice notes: press-and-hold the mic → NativeVoiceRecorder opens the mic (after
                            // the RECORD_AUDIO grant); release → stop + encrypt/upload/send the voice: note off the main
                            // thread (NativeVoiceSend, group-aware); slide-to-cancel → discard. The audio never leaves the
                            // device unencrypted.
                            onVoiceStart = {
                                if (androidx.core.content.ContextCompat.checkSelfPermission(this@NativeUiActivity, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                    micPermission.launch(android.Manifest.permission.RECORD_AUDIO); false
                                } else voiceRecorder.start(applicationContext)
                            },
                            onVoiceStop = { send ->
                                if (send) {
                                    val chatId = current.id
                                    val clip = voiceRecorder.stop()
                                    if (clip != null) Thread({
                                        try { io.github.bickworld555.hiddenchat.NativeVoiceSend.sendVoice(applicationContext, chatId, clip.file, clip.mime, clip.seconds) }
                                        finally { clip.file.delete() }
                                    }, "native-voice-send").start()
                                } else voiceRecorder.cancel()
                            },
                            typingLabel = if (isGroup) NativeTyping.groupLabelFrom(groupTyping[current.id]) else NativeTyping.labelFor(typing[current.id]),
                            onDraft = { text ->
                                // Group parity: the typingSender announces typing in a group (groupId frame) or 1:1 (peerId).
                                if (text.isBlank()) typingSender.stop() else typingSender.typed()
                                // Item 4 link previews: start fetching the preview for a link as it is typed, so Send
                                // can attach it without waiting (NativeLinkPreview.takeForSend).
                                NativeLinkPreview.prefetchFromText(text)
                            },
                            // Item 4 reactions: seal + send over the native socket, off the main thread (direct chats only).
                            onReact = { messageId, emoji ->
                                // "" means toggle-off / remove (null emoji). Group parity (item 4): a group reaction travels
                                // as a sealed ctl: control (NativeGroupSend.sendGroupReaction); a direct one as message:reaction.
                                val e = emoji.ifEmpty { null }
                                Thread({
                                    try {
                                        if (isGroup) NativeGroupSend.sendGroupReaction(applicationContext, current.id, messageId, e)
                                        else NativeSend.sendReaction(applicationContext, current.id, messageId, e)
                                    } catch (ignored: Throwable) { /* best-effort */ }
                                }, "native-react").start()
                            },
                            // Item 4 edit/delete: seal+PUT the edit, or send the delete-for-everyone, off the main thread.
                            // Group parity: edits PUT the group message endpoint, deletes DELETE it (NativeGroupSend).
                            onEdit = { messageId, newText ->
                                Thread({
                                    try {
                                        if (isGroup) NativeGroupSend.editGroupMessage(applicationContext, current.id, messageId, newText)
                                        else NativeSend.editMessage(applicationContext, current.id, messageId, newText)
                                    } catch (ignored: Throwable) { /* best-effort */ }
                                }, "native-edit").start()
                            },
                            onDelete = { messageId ->
                                Thread({
                                    try {
                                        if (isGroup) NativeGroupSend.deleteGroupMessage(applicationContext, current.id, messageId)
                                        else NativeSend.deleteForEveryone(applicationContext, messageId)
                                    } catch (ignored: Throwable) { /* best-effort */ }
                                }, "native-delete").start()
                            },
                            // Item 4 forwarding: open the chat picker for this message.
                            onForward = { message -> forwardingMessages = listOf(message) },
                            // W4 starred: optimistically toggle the ★ then PUT/DELETE /api/v1/stars off the main thread.
                            starredIds = starredIds,
                            onStar = { messageId, starNow ->
                                starredIds = if (starNow) starredIds + messageId else starredIds - messageId
                                Thread({
                                    if (starNow) io.github.bickworld555.hiddenchat.NativeStars.star(applicationContext, messageId)
                                    else io.github.bickworld555.hiddenchat.NativeStars.unstar(applicationContext, messageId)
                                }, "native-star").start()
                            },
                            // Item 4 multi-select: forward every selected message (chat order), or delete-for-everyone each
                            // (the server enforces sender-only + the 24h window, so a non-deletable one is simply ignored).
                            onForwardMany = { list -> if (list.isNotEmpty()) forwardingMessages = list },
                            onDeleteMany = { ids ->
                                if (ids.isNotEmpty()) Thread({
                                    for (id in ids) try {
                                        if (isGroup) NativeGroupSend.deleteGroupMessage(applicationContext, current.id, id)
                                        else NativeSend.deleteForEveryone(applicationContext, id)
                                    } catch (ignored: Throwable) { /* best-effort */ }
                                }, "native-delete-many").start()
                            },
                            // Item 4 + W7 disappearing: set this chat's timer. A DIRECT chat tells the peer over
                            // chat:disappearing (the server shares the per-contact timer). A GROUP has no server-shared
                            // timer (chat:disappearing is direct-only, and the backend stays untouched), so it is recorded
                            // locally on this device: from here on, this device's group sends carry `ex` inside the
                            // envelope (NativeGroupSend), so each message disappears for the whole group (native + web
                            // honour `ex`) with no server/protocol change — the timer rides with the message.
                            disappearSeconds = disappear,
                            onSetDisappear = { seconds ->
                                disappear = seconds
                                val groupChat = isGroup
                                Thread({
                                    try {
                                        store?.setDisappearSeconds(current.id, seconds)
                                        if (!groupChat) NativeForegroundSocket.sendRawFrame(org.json.JSONObject().put("type", "chat:disappearing").put("peerId", current.id).put("seconds", seconds).toString())
                                    } catch (ignored: Throwable) { /* best-effort */ }
                                }, "native-disappear").start()
                            },
                            // Phase 4 calls: voice/video for a direct chat. When hm_native_calls is on this places a FULLY
                            // native call (native ring/signaling/screen, no WebView); otherwise it falls back to asking the
                            // WebView engine to place the call and bringing it forward. Same button either way.
                            canCall = !isGroup,
                            onVoiceCall = { startNativeOrWebCall(current.id, current.name, current.avatar, false) },
                            onVideoCall = { startNativeOrWebCall(current.id, current.name, current.avatar, true) },
                            // Phase 1 contact management: block/unblock/report/delete this direct chat through the
                            // engine's audited owner (store.blockChat/unblockChat/deleteChat + the report endpoint). The
                            // UI updates optimistically; the authoritative state reflects on the next mirror.
                            canManage = !isGroup,
                            isBlocked = blockedPeer,
                            // Phase 1 contact management is now NATIVE-first: the server (the single source of truth —
                            // it enforces blocks and broadcasts deletes to every device) is mutated directly via
                            // NativeContacts, so the engine converges on its next reconcile and there is no split-brain.
                            // The UI updates optimistically; each falls back to the audited WebView owner only if the
                            // native server call fails. Off the main thread (network).
                            onBlock = {
                                val id = current.id; blockedPeer = true; toast("Contact blocked")
                                Thread({ if (!io.github.bickworld555.hiddenchat.NativeContacts.block(applicationContext, id)) NativeUiBridge.requestContactAction(id, "block", null) }, "native-block").start()
                            },
                            onUnblock = {
                                val id = current.id; blockedPeer = false; toast("Contact unblocked")
                                Thread({ if (!io.github.bickworld555.hiddenchat.NativeContacts.unblock(applicationContext, id)) NativeUiBridge.requestContactAction(id, "unblock", null) }, "native-unblock").start()
                            },
                            onReport = {
                                val id = current.id; blockedPeer = true; toast("Report sent · contact blocked")
                                Thread({ if (!io.github.bickworld555.hiddenchat.NativeContacts.report(applicationContext, id, null)) NativeUiBridge.requestContactAction(id, "report", null) }, "native-report").start()
                            },
                            onDeleteChat = {
                                val id = current.id; openChat = null; toast("Chat deleted")
                                Thread({ if (!io.github.bickworld555.hiddenchat.NativeContacts.delete(applicationContext, id)) NativeUiBridge.requestContactAction(id, "delete", null) }, "native-delete-chat").start()
                            },
                        )
                    }
                }
                // Native call overlay — drawn above every screen, driven only by NativeCallManager (no WebView): the
                // incoming ring (accept/decline), the outgoing "Ringing…", and the in-call controls. Accepting an
                // incoming call first ensures the mic/camera permission.
                val callState by NativeCallManager.state.collectAsState()
                callState?.let { cs ->
                    NativeCallScreen(cs, onAccept = { ensureCallPermsThen(cs.video) { NativeCallManager.accept(applicationContext) } })
                }
                }
            }
        }
    }

    // The native UI's own relay connection, open only while this screen is visible. When this device owns the one
    // foreground socket (socket_owner sub-flag), ask the WebView to release its socket first (it then calls back
    // webViewSocketReleased, which starts NativeForegroundSocket) so there is never a second online connection; the
    // WebView takes the socket back when the native UI is hidden. Otherwise the legacy write-only NativeSendSocket.
    override fun onStart() {
        super.onStart()
        // Keep the WebView engine alive underneath, and reflect the REAL session both ways — a session that appeared
        // (right after native auth) signs us in, and one that is gone (after a native sign-out, even if the app was only
        // backgrounded + resumed rather than restarted) returns to onboarding, so a stale signed-in flag cannot linger.
        io.github.bickworld555.hiddenchat.AppActivity.ensureEngine(this)
        signedIn.value = io.github.bickworld555.hiddenchat.NativeSession.exists(applicationContext)
        val owns = NativeForegroundSocket.owns(applicationContext)
        android.util.Log.i("NFS", "NativeUiActivity.onStart owns=$owns")
        if (owns) {
            // Ask the WebView to release its socket (a backup — it also self-suspends on its own visibility-hidden),
            // then start the native socket ourselves after a short delay, so we do not depend on the (possibly frozen)
            // WebView calling back, and the WebView's socket closes first.
            NativeUiBridge.requestSocketHandover(true)
            mainHandler.removeCallbacks(startSocket)
            mainHandler.postDelayed(startSocket, 600)
        } else {
            NativeSendSocket.start(applicationContext)
        }
    }

    override fun onResume() {
        super.onResume()
        // Reflect the REAL session both ways on resume: a session written while we were covered puts us on the chat
        // list; a session cleared by a sign-out (app only backgrounded + resumed, not restarted) returns to onboarding,
        // so a stale signed-in flag cannot linger after sign-out.
        signedIn.value = io.github.bickworld555.hiddenchat.NativeSession.exists(applicationContext)
    }

    override fun onStop() {
        super.onStop()
        mainHandler.removeCallbacks(startSocket)
        if (NativeForegroundSocket.owns(applicationContext)) {
            NativeForegroundSocket.stop()
            NativeUiBridge.requestSocketHandover(false)
        } else {
            NativeSendSocket.stop()
        }
    }

    /** A short confirmation toast for a native-UI action (profile photo, contact management). Main thread only. */
    private fun toast(message: String) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun readChats(store: NativeStore?): List<ChatRowData> = try {
        store?.chats()?.map { ChatRowData(it.id, it.name, it.preview, it.time, it.unread, it.avatar) } ?: emptyList()
    } catch (ignored: Throwable) {
        emptyList()
    }

    private fun readMessages(store: NativeStore?, chatId: String): List<MessageRowData> = try {
        store?.messages(chatId)?.let { rows ->
            val me = store.owner() ?: ""
            rows.map {
                MessageRowData(
                    it.id, it.mine, it.text, it.time, it.status, it.replyText,
                    it.reactions.map { pair -> pair.second },
                    it.reactions.firstOrNull { pair -> pair.first == me }?.second ?: "",
                    it.edited, it.deleted, it.forwarded, it.expiresAt,
                    parseLinkPreview(it.linkPreview),
                    if (it.mediaKind.isNotEmpty()) MediaData(it.mediaKind, it.mediaPreview, it.mediaDuration, it.mediaSource) else null,
                    it.caption, it.albumId, it.albumIndex, it.albumCount,
                )
            }
        } ?: emptyList()
    } catch (ignored: Throwable) {
        emptyList()
    }

    /** Parses a stored link-preview card (item 4) from its JSON into the UI row, or null when absent/malformed. */
    private fun parseLinkPreview(json: String): LinkPreviewData? {
        if (json.isBlank()) return null
        val lp = runCatching { io.github.bickworld555.hiddenchat.core.Json.map(io.github.bickworld555.hiddenchat.core.Json.parse(json)) }.getOrNull() ?: return null
        val url = io.github.bickworld555.hiddenchat.core.Json.string(lp["url"]) ?: return null
        val host = runCatching { java.net.URI(url).host?.replace(Regex("^(?:www\\.|m\\.|web\\.)"), "") ?: "" }.getOrDefault("")
        return LinkPreviewData(
            url = url,
            title = io.github.bickworld555.hiddenchat.core.Json.string(lp["title"]) ?: "",
            description = io.github.bickworld555.hiddenchat.core.Json.string(lp["description"]) ?: "",
            siteName = io.github.bickworld555.hiddenchat.core.Json.string(lp["siteName"]) ?: "",
            host = host,
            video = lp["video"] == true,
            thumbnail = io.github.bickworld555.hiddenchat.core.Json.string(lp["thumbnail"]) ?: "",
        )
    }

    private fun readContacts(store: NativeStore?): List<ContactRowData> = try {
        store?.contacts()?.map { ContactRowData(it.id, it.name, it.avatar) } ?: emptyList()
    } catch (ignored: Throwable) {
        emptyList()
    }
}
