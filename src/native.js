// Bridge to the Android shell's "HiddenNative" plugin (runtime permissions, background connection,
// channel notifications and the incoming-call notification). Everything here is a no-op in a browser
// and in older APKs that do not ship the plugin, so callers can use it unconditionally.
let pluginPromise = null;
let notificationsEnabled = false;

export function nativeShell(win = globalThis) {
  const capacitor = win?.Capacitor;
  return Boolean(capacitor?.isNativePlatform?.() && capacitor.isPluginAvailable?.('HiddenNative'));
}

// registerPlugin() returns a Proxy that answers every property, including `then`; resolving a promise with it
// would call the non-existent HiddenNative.then(), so the plugin travels wrapped in a plain
// object and callers unwrap it only after awaiting.
function plugin() {
  if (!nativeShell()) return Promise.resolve(null);
  pluginPromise ??= import('@capacitor/core').then(({ registerPlugin }) => ({ native: registerPlugin('HiddenNative') }));
  return pluginPromise;
}

async function invoke(method, options) {
  const native = (await plugin())?.native;
  if (!native) return null;
  try {
    return await native[method](options);
  } catch (error) {
    console.warn(`HiddenNative.${method} failed`, error);
    return null;
  }
}

function remember(state) {
  if (state && typeof state.notificationsEnabled === 'boolean') notificationsEnabled = state.notificationsEnabled;
  return state;
}

export const nativeState = async () => remember(await invoke('getState'));
// "wifi", "mobile", "roaming", "none" or "unknown" (HiddenNativePlugin.networkState), or null outside the app.
export const nativeNetworkKind = async () => (await invoke('networkState'))?.kind ?? null;
// Settings › Appearance › App icon (HiddenNativePlugin.getAppIcon / setAppIcon): 'default', 'midnight' or 'teal'.
export const nativeGetAppIcon = async () => (await invoke('getAppIcon'))?.id ?? null;
export const nativeSetAppIcon = async (id) => (await invoke('setAppIcon', { id }))?.id ?? null;
// Settings › Storage and data › Proxy (HiddenNativePlugin.getProxy / setProxy, AppProxy.java). setProxy throws the
// phone's reason when it refuses (bad host or port, a web view without proxy support).
export const nativeGetProxy = () => invoke('getProxy');
export async function nativeSetProxy(host, port) {
  const native = (await plugin())?.native;
  if (!native) throw new Error('A proxy can be set in the Android app.');
  return native.setProxy({ host, port: Number(port) || 0 });
}
// Status and navigation bar icons follow the app's theme (dark icons on the light theme).
export const nativeSetSystemBarsTheme = (theme) => invoke('setSystemBarsTheme', { theme });
export const nativeRequestStartupPermissions = async () => remember(await invoke('requestStartupPermissions'));
// The service needs the account before it starts (it stops itself without one), so starting waits for any
// session hand-over still in flight.
let sessionSaved = Promise.resolve(null);
// The *Sound values come from phoneSoundSession(): '' (the app's tone), 'default' or a phone sound URI.
// `names` (src/notificationNames.js) lets notifications name chats: pushes carry ids only.
// deviceId / lockedChats: for the background page (android BackgroundHost), which opens this device's keys and never
// shows a locked chat's name or text.
export function nativeSetSession({ origin, token, userId, deviceId = '', lockedChats = [], mutedChats = [], mutedGroups = [], messageSound = '', groupSound = '', ringtoneSound = '', names = null }) {
  sessionSaved = invoke('setSession', { origin, token, userId, deviceId, lockedChats, mutedChats, mutedGroups, messageSound, groupSound, ringtoneSound, ...(names ? { names } : {}) });
  return sessionSaved;
}
export const nativeClearSession = () => invoke('clearSession');
// Explicit sign-out only (not the transient userId-null on startup): wipe this device's native end-to-end keys.
export const nativeWipeE2e = () => invoke('wipeE2e');
// Turn the native end-to-end path on for this account (the server's rollout says it is eligible). A forward-only
// migration: it takes effect on the next launch (the WebView path stays live this session). Idempotent.
export const nativeEnableE2e = (userId) => invoke('enableNativeE2e', { userId });

// Native WebRTC call media (NativeCallBridge). The web app runs the signaling + Telecom; these drive the native peer
// connection's SDP/ICE and microphone. The engine hands its locally produced SDP/ICE and state back as the events
// callLocalDescription / callLocalIce / callState / callRemoteAudio (subscribe with onNative). Reached only when the
// native path is on for the account; otherwise the WebView's own WebRTC stack runs the call.
export const nativeCallStart = (callId, video = false) => invoke('callStart', { callId, video: Boolean(video) });
export const nativeCallAcceptOffer = (callId, sdp, video = false) => invoke('callAcceptOffer', { callId, sdp, video: Boolean(video) });
export const nativeCallAcceptAnswer = (callId, sdp) => invoke('callAcceptAnswer', { callId, sdp });
export const nativeCallRemoteIce = (callId, candidate) => invoke('callRemoteIce', {
  callId,
  sdpMid: candidate?.sdpMid ?? null,
  sdpMLineIndex: typeof candidate?.sdpMLineIndex === 'number' ? candidate.sdpMLineIndex : 0,
  candidate: candidate?.candidate ?? '',
});
export const nativeCallMic = (callId, enabled) => invoke('callMic', { callId, enabled: Boolean(enabled) });
export const nativeCallEnd = (callId) => invoke('callEnd', { callId });
// Native video: show/hide the SurfaceViewRenderer overlay (remote full-screen + local corner) over the WebView, flip
// the camera, and turn the local camera off/on. The remote picture arriving is reported as the event callRemoteVideo.
export const nativeCallVideoShow = (callId, show) => invoke('callVideoShow', { callId, show: Boolean(show) });
export const nativeCallSwitchCamera = (callId) => invoke('callSwitchCamera', { callId });
export const nativeCallCamera = (callId, enabled) => invoke('callCamera', { callId, enabled: Boolean(enabled) });
export const nativeCallTorch = (callId, on) => invoke('callTorch', { callId, on: Boolean(on) });
// Voice→video upgrade (publish a camera track), a later offer on the same connection (ICE restart / upgrade), and
// glare rollback — the native equivalents of callEngine's addVideo / negotiate(iceRestart) / setLocalDescription(rollback).
export const nativeCallAddVideo = (callId) => invoke('callAddVideo', { callId });
export const nativeCallRenegotiate = (callId, iceRestart = false) => invoke('callRenegotiate', { callId, iceRestart: Boolean(iceRestart) });
export const nativeCallRollback = (callId) => invoke('callRollback', { callId });
// A WebRTC stats snapshot for the call-quality monitor / telemetry: { stats: [ { id, type, kind, ... } ] }.
export const nativeCallStats = (callId) => invoke('callStats', { callId });
// Per-account rollout gate: whether the native call path is enabled for the signed-in account (native path active AND
// native calls switched on for this install — default off). A rollout driver / device test flips the switch.
export async function nativeCallsAllowed() { const result = await invoke('nativeCallsAllowed'); return Boolean(result?.allowed); }
export const nativeSetCallsRollout = (enabled) => invoke('setNativeCallsRollout', { enabled: Boolean(enabled) });
// Step 5 native-UI rollout gate: whether the native Compose UI is enabled for this install, a setter, and a launcher
// (opens the native UI only when the switch is on). Default off — the WebView UI is used until a rollout turns it on.
export async function nativeUiAllowed() { const result = await invoke('nativeUiAllowed'); return Boolean(result?.allowed); }
export const nativeSetUiRollout = (enabled) => invoke('setNativeUiRollout', { enabled: Boolean(enabled) });
export const nativeOpenUi = () => invoke('openNativeUi');
// Phase 1 native onboarding: pull a pending auth result the native AuthScreen handed over (durable across a frozen
// WebView). Returns the exact /api/v1/auth/register|login body as a string, once, then the native side clears it.
export async function nativeTakePendingAuth() { const result = await invoke('takePendingAuth'); return typeof result?.raw === 'string' ? result.raw : ''; }
// Phase 4 native call buttons: pull a voice/video call the native conversation asked to start (durable across a frozen
// WebView). Returns { peerId, mode } with peerId '' when none; the web runs its normal initiateCall on it.
export async function nativeTakePendingUiCall() { const result = await invoke('takePendingUiCall'); return (result && typeof result.peerId === 'string' && result.peerId) ? { peerId: result.peerId, mode: result.mode === 'video' ? 'video' : 'audio' } : null; }
// Phase 1 native self sign-out: pull a sign-out the native Settings asked for (durable across a frozen WebView).
// Returns true once when one is pending; the web then runs its audited logout for the current account.
export async function nativeTakePendingSignOut() { const result = await invoke('takePendingSignOut'); return Boolean(result && result.pending); }
// Native home nav: the native UI mirrors the web bottom tabs, but Calls/Updates/Tools are the rich web views — tapping
// one asks the WebView to switch to that tab and come forward. Returns the pending tab id once (durable), or ''.
export async function nativeTakePendingUiTab() { const result = await invoke('takePendingUiTab'); return (result && typeof result.tab === 'string') ? result.tab : ''; }
// Whether the user is viewing a web tab (Calls/Updates/Tools) handed off from the native home — while true the web app
// must NOT cover itself with the native UI (the WebView is showing the real view), the same guard callBusy() provides.
export async function nativeWebTabMode() { const result = await invoke('nativeWebTabMode'); return Boolean(result && result.active); }
// Checklist item 1: whether native owns the single foreground relay socket for this install (socket_owner sub-flag AND
// a native E2E core); a setter; the handover callback the WebView calls once it has suspended its own socket (so native
// opens the one online connection); and the route for a frame the suspended WebView sends. Default off — a crypto path
// (native receive/decrypt/ack), verified on two real devices before enabling.
export async function nativeSocketOwnerActive() { const result = await invoke('nativeSocketOwnerAllowed'); return Boolean(result?.active); }
export const nativeSetSocketOwner = (on) => invoke('setNativeSocketOwner', { on: Boolean(on) });
export const nativeWebViewSocketReleased = () => invoke('webViewSocketReleased');
export const nativeRelaySend = (frame) => invoke('nativeRelaySend', { frame: String(frame) });
// Step 5 data seam: mirror the web app's chat list into the native store so the native (Compose) UI can show it.
// `chats` is a lightweight projection: [{ id, name, preview, time, unread }].
export const nativeSaveChats = (chats) => invoke('saveNativeChats', { chats: Array.isArray(chats) ? chats : [] });
// Step 5: mirror the people the native new-chat picker shows (chats + known contacts): [{ id, name }].
export const nativeSaveContacts = (contacts) => invoke('saveNativeContacts', { contacts: Array.isArray(contacts) ? contacts : [] });
// Calls tab: mirror the engine's call log + favourites so the native Calls screen can show them.
export const nativeSaveCallLogs = (logs) => invoke('saveNativeCallLogs', { logs: Array.isArray(logs) ? logs : [] });
export const nativeSaveFavourites = (favourites) => invoke('saveNativeFavourites', { favourites: Array.isArray(favourites) ? favourites : [] });
// Calls tab: the native Calls screen asked to toggle a chat's favourite; the web runs the audited toggle.
export async function nativeTakePendingFavourite() { const result = await invoke('takePendingFavourite'); return (result && typeof result.chatId === 'string') ? result.chatId : ''; }
// Step 5 data seam: mirror one chat's recent messages for the native conversation screen: [{ mine, text, time }].
export const nativeSaveMessages = (chatId, messages) => invoke('saveNativeMessages', { chatId: String(chatId || ''), messages: Array.isArray(messages) ? messages : [] });
// Step 5 read independence: mirror many chats' messages in one call: { [chatId]: [{ id, mine, text, time, ts }] }.
export const nativeSaveMessagesBatch = (batch) => invoke('saveNativeMessagesBatch', { batch: batch && typeof batch === 'object' ? batch : {} });
// Checklist item 2: the native authoritative message store (the WebView's messageStore backend). `json` is the full
// serialized message, opaque to native (round-tripped). Rejects (not resolves 0) on a write failure so the caller
// treats the message as not-yet-saved. See src/nativeMessageStore.js for the messageStore-interface wrapper.
export const nativeApplyFullMessages = ({ puts = [], deletes = [], clearChats = [] } = {}) => invoke('applyFullMessages', { puts, deletes, clearChats });
export const nativeLoadFullRecent = (limit) => invoke('loadFullRecent', { limit: Number(limit) || 500 });
export const nativeLoadFullOlder = (chat, beforeTs, limit) => invoke('loadFullOlder', { chat: String(chat || ''), beforeTs: Number(beforeTs) || 0, limit: Number(limit) || 500 });
export const nativeLoadFullAll = () => invoke('loadFullAll', {});
export const nativeCountFullMessages = async () => { const r = await invoke('countFullMessages', {}); return Number(r?.count) || 0; };
// Checklist item 2 (native full-text search): search the native store (returns [{ id, chat }] newest-first), and the
// one-time index backfill for messages stored before the index existed (entries = [{ id, text }]).
export const nativeSearchFullMessages = async (query, limit) => { const r = await invoke('searchFullMessages', { query: String(query ?? ''), limit: Number(limit) || 200 }); return Array.isArray(r?.results) ? r.results : []; };
export const nativeReindexFullMessages = async (entries) => { const r = await invoke('reindexFullMessagesSearch', { entries: Array.isArray(entries) ? entries : [] }); return Number(r?.updated) || 0; };
// Uploads in progress: { count, label, progress (0-100) }; count 0 ends the "Sending…" foreground service.
export const nativeSetUploads = (state) => invoke('setUploads', state);
// Android Keystore sealing for the local data key (src/secureStorage.js): { sealed } / { value }, null outside the app.
export const nativeSealSecret = (value) => invoke('sealSecret', { value });
export const nativeOpenSecret = (sealed) => invoke('openSecret', { sealed });
// While a call is live the service also holds the microphone/camera, so the call keeps working in the background,
// and shows "<name> · Ongoing call" with a Hang up button (which arrives as callAction "hangup").
// The call is over: the native side clears the call state, Android's call, audio and notifications at once.
export const nativeEndCall = () => invoke('endCall');
export const nativeCallHeartbeat = () => invoke('callHeartbeat');
export const nativeSetCallActive = (active, video = false, name = '', callId = '') => invoke('setCallActive', { active: Boolean(active), video: Boolean(video), name: String(name || ''), callId: String(callId || '') });
// Loudspeaker on/off during a call (off = earpiece, or a headset when one is connected). Resolves { speaker }.
export const nativeSetSpeaker = (on) => invoke('setSpeaker', { on: Boolean(on) });
// Video call with both cameras off: the phone goes to the ear (earpiece + proximity sensor); a camera back on → loudspeaker.
export const nativeSetCallVideoShown = (shown) => invoke('setCallVideoShown', { shown: Boolean(shown) });
// The phone's own sounds: `sound` is 'default' or a URI from nativeListSystemSounds; `ringtone` picks the call stream.
export const nativePlaySystemSound = ({ key, sound = 'default', ringtone = false, loop = false }) => invoke('playSystemSound', { key, sound, ringtone, loop });
// The phone's ringtones (ringtone true) or notification sounds: [{ uri, title }], empty outside the app.
export const nativeListSystemSounds = async (ringtone) => (await invoke('listSystemSounds', { ringtone: Boolean(ringtone) }))?.sounds ?? [];
export const nativeStopSystemSound = (key) => invoke('stopSystemSound', { key });
// Outgoing-call ringback on the phone's call stream: earpiece for voice calls, following the Speaker button.
export const nativeStartRingback = async () => Boolean((await invoke('startRingback'))?.played);
export const nativeStopRingback = () => invoke('stopRingback');
// A chat was read: drop its notification and its share of the app icon badge (no tag: every chat).
export const nativeClearMessageNotifications = (tag) => invoke('clearMessageNotifications', tag ? { tag } : {});
// Saves into Download/Hidden Messenger/<Images|Video|Audio|Documents>; resolves { saved, path }.
// Unlike the other calls this one rejects with the reason, so the user can be told why a save failed.
export async function nativeSaveMedia({ id, url, filename, mimeType = '' }) {
  const native = (await plugin())?.native;
  if (!native) return null;
  return native.saveMedia({ id, url, filename, mimeType });
}
export const nativeMoveToBackground = () => invoke('moveToBackground');
// Link previews made on the phone (LinkFetcher.java): { html, url, contentType } and { data (base64), contentType }.
export const nativeFetchPage = (url) => invoke('fetchPage', { url });
export const nativeFetchImage = (url) => invoke('fetchImage', { url });
// A document opened with Android's "Open with" chooser; rejects with the reason (e.g. no app opens this type).
// `data` (base64) opens bytes the app already has, e.g. an end-to-end encrypted file decrypted on the phone.
export async function nativeOpenMedia({ url, data, filename, mimeType = '' }) {
  const native = (await plugin())?.native;
  if (!native) return null;
  return native.openMedia(data ? { data, filename, mimeType } : { url, filename, mimeType });
}
// A call the background service rang while the app was closed: { event, ice[] } or null.
export const nativeTakePendingCall = async () => (await invoke('takePendingCall'))?.pending ?? null;
export const nativeStartBackground = async () => {
  await sessionSaved;
  return invoke('startBackground');
};
export const nativeStopBackground = () => invoke('stopBackground');
export const nativeNotify = (options) => invoke('notify', options);
export const nativeShowIncomingCall = (options) => invoke('showIncomingCall', options);
// "Reply" / "Mark as read" taken on a notification while the app's screen was gone: [{ action, open, text }].
// Missed-call notifications: all of them (Calls tab opened) or one person's (their chat was opened).
export const nativeClearMissedCalls = (peerId) => invoke('clearMissedCalls', peerId ? { peerId } : {});
export const nativeTakeMessageActions = async () => (await invoke('takeMessageActions'))?.actions ?? [];
// Calls the phone handled while the app's screen was gone (missed, declined, missed while offline): emptied on read.
export const nativeTakeCallEvents = async () => (await invoke('takeCallEvents'))?.events ?? [];
// The app's own background fetch has ended (how: offline-done | quiet | limit | kept): Android lets the CPU sleep
// again and, for a completed fetch, the hourly check knows nothing is waiting.
export const nativeBackgroundFetchDone = (reason) => invoke('backgroundFetchDone', { reason: String(reason ?? '') });
// P6: messages are left in the outbox as the app leaves the screen: Android sends them once there is a network
// (UnsentMessagesJob), app closed. `pending: false` cancels it (the outbox is empty).
export const nativeScheduleUnsent = (pending = true) => invoke('scheduleUnsent', { pending: Boolean(pending) });
// P5: Settings › Notifications › Always connected; `enabled` sets it. Resolves { enabled }.
export const nativeAlwaysConnected = async (enabled) => (await invoke('alwaysConnected', typeof enabled === 'boolean' ? { enabled } : {})) ?? null;
// P7: { since, received, demoted, lastDemotedAt, lastDemotedType }: pushes Android delivered at lower priority.
export const nativePushDiagnostics = async () => (await invoke('pushDiagnostics')) ?? null;
// Stops the ringing notification; `missed`: the caller hung up first, so a "Missed call" notification takes its place.
export const nativeCancelIncomingCall = ({ missed = false } = {}) => invoke('cancelIncomingCall', { missed: Boolean(missed) });
export const nativeEndCallWindow = () => invoke('endCallWindow');
// An incoming call rings inside the app: keeps it over the lock screen after the call notification is withdrawn.
export const nativeSetCallRinging = (ringing) => invoke('setCallRinging', { ringing: Boolean(ringing) });
// System settings page for 'fullScreen' (ringing calls on the lock screen, Android 14+) or 'pictureInPicture'.
export const nativeOpenCallSettings = (which) => invoke('openCallSettings', { which });
// Over-the-air web updates (OtaUpdates.java, src/otaUpdates.js): check prepares a newer signed bundle for the next start
// ('ready', 'current', 'none', 'needs-app-update', 'older-than-app', 'failed-before'; null on error or outside the app); ready confirms
// that this copy started properly.
// Sync phone contacts (DeviceContacts.java, src/deviceContacts.js). Outside the Android app: null.
export const nativeContactsPermission = async () => (await invoke('contactsPermission'))?.state ?? null;
export const nativeRequestContacts = async () => (await invoke('requestContacts'))?.state ?? null;
/** The phone's contacts ([{ id, name, fields }]), or null outside the app or without permission. */
export const nativeReadDeviceContacts = async () => {
  const result = await invoke('readDeviceContacts');
  return Array.isArray(result?.contacts) ? result.contacts : null;
};
/** Invite: the SMS app opens to the phone number with the text filled in (the person sends it). False outside the app. */
export const nativeInviteSms = async (phone, text) => (await invoke('inviteSms', { phone, text })) !== null;
/** Android's share sheet with this text (WhatsApp, Telegram, SMS…). False outside the app and in APKs without it. */
export const nativeShareText = async (text, title = '') => (await invoke('shareText', { text, title })) !== null;
export const nativeOtaCheck =async (origin) => (await invoke('otaCheck', { origin }))?.result ?? null;
export const nativeOtaReady = () => invoke('otaReady');
export const nativeOtaStatus = () => invoke('otaStatus');
// Opens a link in the app that handles it (YouTube, Facebook, the browser); Back returns to Hidden Messenger.
// Resolves true when Android took it, false outside the app (the caller then opens it in a new tab).
export async function nativeOpenExternal(url) {
  if (!nativeShell()) return false;
  return (await invoke('openExternal', { url })) !== null;
}
export const nativeClearShare = () => invoke('clearShare');
// Recent chats for the top row of Android's share sheet: [{ kind, id, name, initials, color, avatar (base64) }].
export const nativeSetShareTargets = (targets) => invoke('setShareTargets', { targets });

function base64Bytes(data) {
  const binary = atob(data);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index += 1) bytes[index] = binary.charCodeAt(index);
  return bytes;
}

// A file shared to the app from Android's share sheet, read in 512 KB parts into a File for uploading.
export async function nativeReadSharedFile({ index, name, mimeType }, onProgress) {
  const native = (await plugin())?.native;
  if (!native) throw new Error('Shared files can only be read in the Android app.');
  const parts = [];
  let offset = 0;
  for (;;) {
    const chunk = await native.readSharedChunk({ index, offset });
    if (chunk?.data) {
      const bytes = base64Bytes(chunk.data);
      parts.push(bytes);
      offset += bytes.length;
      onProgress?.(offset);
    }
    if (!chunk || chunk.done) break;
  }
  return new File(parts, name || 'shared-file', { type: mimeType || 'application/octet-stream' });
}

// While the app is in the background inside the Android shell with notifications allowed, the native
// channel (its own sound) is what alerts; the web app stays quiet so nothing plays twice.
export function nativeAlertsActive(doc = globalThis.document) {
  return nativeShell() && notificationsEnabled && doc?.visibilityState === 'hidden';
}

async function listen(eventName, handler) {
  const native = (await plugin())?.native;
  return native ? native.addListener(eventName, handler) : null;
}

// Returns an unsubscribe function; safe to call before the listener is attached.
export function onNative(eventName, handler) {
  let handle = null;
  let removed = false;
  listen(eventName, handler).then((result) => {
    handle = result;
    if (removed) handle?.remove();
  });
  return () => {
    removed = true;
    handle?.remove();
  };
}

export function resetNativeStateForTests() {
  pluginPromise = null;
  sessionSaved = Promise.resolve(null);
  notificationsEnabled = false;
}
// App lock and screen security (AppSecurity.java): { biometric: 'available'|'none'|'unsupported', secureScreen, transcription }.
export const nativeSecurityStatus = () => invoke('securityStatus');
// This phone's notification preview public key (PreviewKey.java; base64), or '' (browsers, older APKs).
export const nativePreviewKey = async () => { const result = await invoke('previewKey'); return typeof result?.key === 'string' ? result.key : ''; };
// The chat list's picture for the next cold start (LaunchSnapshot.java; src/launchSnapshot.js decides the state).
export const nativeSetLaunchSnapshot = (state) => invoke('setLaunchSnapshot', state);
export const nativeLaunchReady = () => invoke('launchReady');

// The native end-to-end core (NativeBridge): every crypto op for the native app runs here. Resolves the reply
// ({ result } / { ok } / { error }) or null outside the app; src/e2e/bridgeProtocol.js wraps it.
export const nativeCrypto = (method, args = {}) => invoke('crypto', { method, args });
// Whether the native path is active (flag on + core installed); false in a browser / older app.
export async function nativeE2eActive() { const result = await invoke('nativeE2eActive'); return Boolean(result?.active); }
// Publishes this device's native keys + signed device list (NativeRegistration); the native path's key publishing.
export const nativeRegister = () => invoke('nativeRegister');
// Opened event JSON strings the native background fetch decrypted while the app was closed (for the web app to apply).
export async function nativeTakeInbox() { const result = await invoke('takeNativeInbox'); return Array.isArray(result?.events) ? result.events : []; }
// The phone's own unlock (fingerprint / face / screen-lock PIN): resolves { ok, error? } (null outside the app).
export const nativeAuthenticate = (title, subtitle = '') => invoke('authenticate', { title, subtitle });
export const nativeSetSecureScreen = (enabled) => invoke('setSecureScreen', { enabled: Boolean(enabled) });
// Saves bytes made on the phone into Download/Hidden Messenger: resolves { saved, path }; rejects with the reason.
export async function nativeSaveBytes({ data, filename, mimeType = '' }) {
  const native = (await plugin())?.native;
  if (!native) return null;
  return native.saveBytes({ data, filename, mimeType });
}
// A voice message transcript made on the phone (Android 13+, VoiceTranscriber.java): { text } or { error }.
export const nativeTranscribeAudio = (data, language = '') => invoke('transcribeAudio', { data, language });
// The on-device speech pack for a language (Android's own speech service downloads it; nothing else is sent).
export const nativeDownloadSpeechLanguage = (language) => invoke('downloadSpeechLanguage', { language });
// Voice message translation, all on the phone (VoiceLanguages/VoiceTranslator/VoiceSpeaker/WhisperEngine.java).
export const nativeVoiceLanguageStatus = (languages) => invoke('voiceLanguageStatus', { languages });
export const nativeDownloadWhisperModel = () => invoke('downloadWhisperModel');
export const nativeDeleteWhisperModel = () => invoke('deleteWhisperModel');
export const nativeDownloadTranslationModel = (language) => invoke('downloadTranslationModel', { language });
export const nativeDeleteTranslationModel = (language) => invoke('deleteTranslationModel', { language });
export const nativeOpenVoiceInstaller = () => invoke('openVoiceInstaller');
export const nativeTranslateVoice = (audio, from, to) => invoke('translateVoice', { audio, from, to });
export const nativeSpeakText = (text, language) => invoke('speakText', { text, language });
export const nativeStopSpeaking = () => invoke('stopSpeaking');
