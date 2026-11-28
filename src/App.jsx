import { acknowledgeEvents, acknowledgeSaved } from './deliveryAck.js';
import { getContactDisplayName } from './contactNames.js';
import { apiFetch, apiUrl, isNetworkFailure } from './api.js';
import { pushTuning, refreshPushTuning } from './pushTuning.js';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { cachedGroups, prefetchGroupDetails, saveGroups } from './groupCache.js';
import { activateAccount, addOrActivateAccount, getAccountsState, loadAccounts, removeAccount, sessionFromAccount, updateAccountUser } from './accounts.js';
import { Bell, ChevronRight, MessageSquarePlus, Moon, Sun } from 'lucide-react';
import { flushPersistedMessages, loadAllSavedMessages, notificationPreview, onContactAccepted, previewFor, savedMessageCount, useChatStore } from './store.js';
import { e2eLockReady } from './e2eLock.js';
import { importInbox } from './backgroundInbox.js';
import { runScheduledBackup, shouldOfferRestore } from './cloudBackup.js';
import RestoreBackupSheet from './components/RestoreBackupSheet.jsx';
import { fetchStatuses } from './statusApi.js';
import { clearMediaCache } from './media.js';
import { clearAvatarCache } from './avatar.js';
import { RealtimeClient } from './realtime.js';
import { initialTabFromUrl } from './pwa.js';
import { countUnreadConversations, groupRow, withLocalPreview } from './groupRows.js';
import { getViewingGroup, readMutedGroups, setGroupMuted, useMutedGroups } from './groupPrefs.js';
import { classifyIncoming, groupNotificationText, parseConversationOpenParam, shouldAlertGroup } from './notificationChannels.js';
import { companionOnly } from './companion.js';
import { applyGroupChange, GROUP_CHANGE_EVENTS } from './groupChanges.js';
import { cachedGroupDetails } from './groupCache.js';
import { applyGroupCall, withRunningCall } from './groupCalls.js';
import { notificationNames } from './notificationNames.js';
import { nativeClearSession, nativeWipeE2e, nativeEnableE2e, nativeRequestStartupPermissions, nativeSetSession, nativeShell, nativeStartBackground, nativeState, nativeStopBackground, nativeTakePendingCall, nativeMoveToBackground, nativeClearShare, nativeSetCallActive, nativeClearMessageNotifications, nativeClearMissedCalls, nativeTakeMessageActions, nativeTakeCallEvents, nativeSetSystemBarsTheme, nativeOpenSecret, nativePreviewKey, nativeBackgroundFetchDone, nativeScheduleUnsent, nativeE2eActive, nativeCallsAllowed, nativeSaveChats, nativeSaveContacts, nativeSaveCallLogs, nativeSaveFavourites, nativeSaveMessages, nativeSaveMessagesBatch, nativeUiAllowed, nativeOpenUi, nativeTakePendingAuth, nativeTakePendingUiCall, nativeTakePendingSignOut, nativeTakePendingUiTab, nativeTakePendingFavourite, nativeWebTabMode, nativeTakeInbox, nativeWebViewSocketReleased, nativeRelaySend, nativeSocketOwnerActive, onNative } from './native.js';
import { setNativeCallsEnabled } from './nativeRtc.js';
import { nativeMediaKind } from './nativeMediaKind.js';

// Step 5 data seam: the projection of a chat's messages the native conversation screen shows (last 60, { mine, text,
// time }). Shared by the active-chat mirror and the native-UI send handler.
function nativeMessageProjection(list, userId, cap = 60) {
  return (Array.isArray(list) ? list : []).filter((message) => message?.id).slice(-cap).map((message) => {
    const at = typeof message.createdAt === 'number' ? message.createdAt : Date.parse(message.timestamp);
    // Carry the disappearing expiry (ms) so the native projection never treats it as absent: without this a message
    // the native side already swept (chat_messages row deleted) resurrects with no expiry when the WebView mirror
    // re-inserts it on relaunch. 0 = never. (src/e2e/lifecycle.js expiryOf/expiredIds set message.expiresAt.)
    const expiresAt = typeof message.expiresAt === 'number' ? message.expiresAt : Date.parse(message.expiresAt ?? '');
    // Item 5 media: carry the small preview image that travels inside the message (a photo's 48px `thumb` or a video's
    // 320px `poster`, a JPEG data URL — never the ciphertext file) so the native bubble shows the real preview. A poster
    // means a video (its length is `duration`); a thumb-only means a photo. Deleted messages carry no media.
    const content = typeof message.content === 'string' ? message.content : '';
    const poster = !message.deleted && typeof message.poster === 'string' ? message.poster : '';
    const thumb = !message.deleted && typeof message.thumb === 'string' ? message.thumb : '';
    // Classify EVERY media kind (not just photo/video) so the native bubble can render a voice note, document, audio
    // file, GIF, photo or video — mirrors the native MessagePreview.kindOf. Voice notes and documents have no preview
    // image; the native bubble derives their details (duration/waveform, filename/size) from mediaSource (the ref).
    const mediaKind = message.deleted ? '' : nativeMediaKind(content);
    // Item 6 album (the inner `al` = {id,i,n}): a run of same-album media from one sender draws as one bubble natively.
    const album = (!message.deleted && message.album && typeof message.album.id === 'string') ? message.album : null;
    return {
      id: String(message.id),
      mine: message.senderId === userId,
      text: message.deleted ? '🚫 Message deleted' : previewFor(message.content ?? ''),
      time: Number.isFinite(at) ? new Date(at).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit', hour12: true }).toLowerCase() : '',
      ts: Number.isFinite(at) ? at : 0,
      expiresAt: Number.isFinite(expiresAt) ? expiresAt : 0,
      ...(mediaKind ? {
        mediaKind,
        mediaPreview: poster || thumb,
        mediaDuration: Number.isFinite(message.duration) ? Math.round(message.duration) : 0,
        mediaSource: content,
        // Item 6 caption (the inner `cp`): shown beneath the media/album/document bubble.
        caption: (!message.deleted && typeof message.caption === 'string') ? message.caption : '',
        ...(album ? { albumId: album.id, albumIndex: album.i | 0, albumCount: album.n | 0 } : {}),
      } : {}),
    };
  });
}
import { parseShare } from './shareTarget.js';
import { e2eDeviceId, onE2eEvent, importNativeInbox, publishPreviewKey, replayE2eEvent, sealDirect, sealToOwnDevices, startE2e, stopE2e, userForXmppAddress, xmppGroupTargetsFor, xmppTargetsFor } from './e2e/client.js';
import { createControlBuffer, expiredIds, resolveControl, roleIn } from './e2e/lifecycle.js';
import { startXmppSession } from './xmpp/session.js';
import { setXmppSession } from './xmpp/active.js';
import { fetchGroupMessages } from './groupHistory.js';
import { SECURITY_NOTICE } from './e2e/notices.js';
import { LOCKED_NOTIFICATION } from './chatLock.js';
import { answerResendRequest, applyResealed, handleReactionError, handleRejected, needsOpening, openEvent, openHistory, openRows, requestResend, storedMessage, transmitDirect } from './e2e/messaging.js';
import { appLockDelayMs, appSettings, connectAccountSettings, useSetting } from './settings.js';
import { getPrivacy, setPrivacy } from './accountApi.js';
import ShareSheet from './components/ShareSheet.jsx';
import { publishShareShortcuts } from './shareShortcuts.js';
import { permissionsAskedKey } from './permissionsKey.js';
import Sidebar from './components/Sidebar.jsx';
import ChatWindow from './components/ChatWindow.jsx';
import UsernameGate from './components/UsernameGate.jsx';
import CallOverlay, { prefetchIceServers } from './components/CallOverlay.jsx';
import { syncMissedMessages } from './messageSync.js';
import { HISTORY_CONCURRENCY, forEachLimited } from './concurrency.js';
import MobileBottomNav from './components/MobileBottomNav.jsx';
import DesktopRail from './components/DesktopRail.jsx';
import { takePendingHistory } from './linking.js';
import { validateBackupData } from './backup.js';
import { SIGNED_IN_HINT } from './site/links.js';
import ChatsList from './components/ChatsList.jsx';
import { lazyComponent, preloadLazyScreens } from './lazy.js';
import { handleBack, useBackHandler } from './backStack.js';
import { phoneSoundSession } from './phoneSounds.js';
import { autoSaveIncoming } from './mediaSave.js';
// The phone app off screen this long ends its XMPP session cleanly (see the effect using it); Android freezes a
// backgrounded app about 10 s after it leaves the screen.
const XMPP_SUSPEND_MS = 3000;
const AccountSwitcher = lazyComponent(() => import('./components/AccountSwitcher.jsx'));
const AvatarStudio = lazyComponent(() => import('./components/AvatarStudio.jsx'));
const PermissionsSheet = lazyComponent(() => import('./components/PermissionsSheet.jsx'));
const NotificationSettings = lazyComponent(() => import('./components/NotificationSettings.jsx'));
const StatusQuickView = lazyComponent(() => import('./components/UpdatesView.jsx'), (module) => module.StatusQuickView);
const AccountSettings = lazyComponent(() => import('./components/AccountSettings.jsx'));
const CallsView = lazyComponent(() => import('./components/CallsView.jsx'));
const UpdatesView = lazyComponent(() => import('./components/UpdatesView.jsx'));
const ToolsView = lazyComponent(() => import('./components/ToolsView.jsx'));
const GroupsView = lazyComponent(() => import('./components/GroupsView.jsx'));
// WhatsApp (Business) parity screens.
const CommunitiesView = lazyComponent(() => import('./components/parity/CommunitiesView.jsx'));
const BusinessTools = lazyComponent(() => import('./components/parity/BusinessTools.jsx'));
const VerifiedPanel = lazyComponent(() => import('./components/parity/VerifiedPanel.jsx'));
const StarredMessages = lazyComponent(() => import('./components/parity/StarredMessages.jsx'));
const extrasPanels = () => import('./components/extras/ExtrasPanels.jsx');
const BroadcastLists = lazyComponent(extrasPanels, (module) => module.BroadcastLists);
const Channels = lazyComponent(extrasPanels, (module) => module.Channels);
const ScheduledMessages = lazyComponent(extrasPanels, (module) => module.ScheduledMessages);
const CallLinks = lazyComponent(extrasPanels, (module) => module.CallLinks);
const InviteFriend = lazyComponent(() => import('./components/parity/InviteFriend.jsx'));
import { SUPPORT_EVENT, SUPPORT_READ_EVENT } from './supportApi.js';
import { CHANNEL_EVENT } from './parityApi.js';
const HelpCenter = lazyComponent(() => import('./components/HelpCenter.jsx'));
const ListsManager = lazyComponent(() => import('./components/ChatLists.jsx'), (module) => module.ListsManager);
const JoinCallLink = lazyComponent(extrasPanels, (module) => module.JoinCallLink);
const StatusPrivacy = lazyComponent(extrasPanels, (module) => module.StatusPrivacy);
const LanguageSettings = lazyComponent(() => import('./components/extras/LanguageSettings.jsx'));
const BackupView = lazyComponent(() => import('./components/parity/BackupView.jsx'));
const StorageView = lazyComponent(() => import('./components/parity/StorageView.jsx'));
const JoinGroupSheet = lazyComponent(() => import('./components/parity/GroupAdmin.jsx'), (module) => module.JoinGroupSheet);
const TwoStepReminder = lazyComponent(() => import('./components/parity/SecurityViews.jsx'), (module) => module.TwoStepReminder);
import { AppLockGate } from './components/parity/SecurityViews.jsx';
import { connectAccountData, groupChatKey, handleAccountEvent, unarchiveOnMessage } from './accountData.js';
import { applyScreenSecurity, startAppLock, useAppLock } from './appLock.js';
import { launchScreenReady, reportLaunchSnapshotApp } from './launchSnapshot.js';
import { mentionsUser } from './mentions.js';

// A call link opened in the app: /call/<code>.
function callLinkFromLocation(location = globalThis.location) {
  const match = /^\/call\/([A-Za-z0-9_-]{16})\/?$/.exec(location?.pathname ?? '');
  return match ? match[1] : '';
}

// A business short link opened in the app: /u/<username>[?text=...] (Business tools › Short link).
export function shortLinkFromLocation(location = globalThis.location) {
  const match = /^\/u\/([A-Za-z0-9_]{3,24})\/?$/.exec(location?.pathname ?? '');
  if (!match) return null;
  const text = new URLSearchParams(location?.search ?? '').get('text') ?? '';
  return { username: match[1].toLowerCase(), text: text.slice(0, 1000) };
}

// A group invite link opened in the app: /join/<code>.
function inviteCodeFromLocation(location = globalThis.location) {
  const match = /^\/join\/([A-Za-z0-9_-]{16,64})\/?$/.exec(location?.pathname ?? '');
  return match ? match[1] : '';
}
import { playNotificationTone, stopAllTones } from './sounds.js';
import { applyAppBadge, maybeRemind, showSendFailure, showSystemNotification, vibrateFor } from './notify.js';
import { badgeCount, unseenMissedCalls, useNotificationSettings } from './notificationSettings.js';
import { hiddenByBlock, isBlocked } from './blocking.js';
import { fetchBlocks } from './blocksApi.js';
import { deleteChatOnServer } from './chatApi.js';
import { activityFromEvent } from './typing.js';
import { SIGNALING_RESTORED, TERMINAL_STATUSES } from './callEngine.js';
import { callOutcome } from './callLogRows.js';
import { callSyncContent } from './callLogSync.js';
import { noteCallEvent } from './callDiagnostics.js';

// A signaling connection (the server's or XMPP) is back after a drop: an active call that was reconnecting restarts ICE.
const signalingRestored = () => { try { window.dispatchEvent(new CustomEvent(SIGNALING_RESTORED)); } catch { /* no window */ } };
import { isRoomOffer } from './callRoom.js';
import { animationsAttribute, callAnimationsAttribute, resolveDark, startsDark, THEME_KEY, themeChoice, useAppearance, watchSystemTheme } from './appearance.js';
import { useFontSize, useHighContrast } from './displayPrefs.js';
import { inviteTokenFrom, linkContact, lookupUsername, redeemInviteLink } from './contactsApi.js';
import { accountNumberFromLink } from './accountNumber.js';
import { deviceStorage } from './deviceStorage.js';
import { storageProblemText, useStorageProblem } from './storageHealth.js';
import { startOtaUpdates } from './otaUpdates.js';
import { holdsReceipts } from './messageRequests.js';

function useIsMobile() {
  const query = '(max-width: 768px)';
  const [matches, setMatches] = useState(() => window.matchMedia(query).matches);
  useEffect(() => {
    const media = window.matchMedia(query);
    const update = () => setMatches(media.matches);
    update();
    media.addEventListener('change', update);
    return () => media.removeEventListener('change', update);
  }, []);
  return matches;
}

// Confirms a stored account's token still works and refreshes its profile from the server.
async function validateAccount(account) {
  const response = await apiFetch('/api/v1/me', { headers: { Authorization: 'Bearer ' + account.token } });
  if (response.status === 401 || response.status === 403) return null;
  if (!response.ok) throw new Error('Could not reach the server.');
  const profile = await response.json();
  return { token: account.token, deviceId: profile.device?.id ?? account.deviceId, deviceName: profile.device?.name ?? account.deviceName, user: profile.user, device: profile.device };
}

// A relay wake-up in the background: the app tells Android it is done once nothing has arrived for relayWakeQuietMs
// after reconnecting (at most relayWakeMaxMs; both tuned on the server, src/pushTuning.js). Android's sealed notice
// stands in only if no notification was posted for that chat meanwhile, and not while the fetch is still running.

export default function App() {
  const isMobile = useIsMobile();
  const fontSize = useFontSize();
  const highContrast = useHighContrast();
  const userId = useChatStore((state) => state.userId);
  const user = useChatStore((state) => state.user);
  const sessionToken = useChatStore((state) => state.sessionToken);
  const chats = useChatStore((state) => state.chats);
  const activeChatId = useChatStore((state) => state.activeChatId);
  const setSession = useChatStore((state) => state.setSession);
  const addMessage = useChatStore((state) => state.addMessage);
  const updateMessage = useChatStore((state) => state.updateMessage);
  const setPresence = useChatStore((state) => state.setPresence);
  const setTyping = useChatStore((state) => state.setTyping);
  const acknowledgeMessage = useChatStore((state) => state.acknowledgeMessage);
  const getOutbox = useChatStore((state) => state.getOutbox);
  const waitingTimerRef = useRef(null);
  useEffect(() => () => clearInterval(waitingTimerRef.current), []);
  const setConnection = useChatStore((state) => state.setConnection);
  const hydrateMessages = useChatStore((state) => state.hydrateMessages);
  const hydrateCallLogs = useChatStore((state) => state.hydrateCallLogs);
  const persistMessages = useChatStore((state) => state.persistMessages);
  const mergeHistory = useChatStore((state) => state.mergeHistory);
  const setContacts = useChatStore((state) => state.setContacts);
  const hydrateContacts = useChatStore((state) => state.hydrateContacts);
  const persistContacts = useChatStore((state) => state.persistContacts);
  const hydratePreferences = useChatStore((state) => state.hydratePreferences);
  const logCall = useChatStore((state) => state.logCall);
  const messages = useChatStore((state) => state.messages);
  const [client, setClient] = useState(null);
  const [notificationsOpen, setNotificationsOpen] = useState(false);
  const [accountSettingsOpen, setAccountSettingsOpen] = useState(false);
  const [accountsOpen, setAccountsOpen] = useState(false);
  const [avatarStudioOpen, setAvatarStudioOpen] = useState(false);
  const [groupsOpen, setGroupsOpen] = useState(false);
  const [groupsCreate, setGroupsCreate] = useState(false);
  const [groupRevision, setGroupRevision] = useState(0);
  const [groupsInitialId, setGroupsInitialId] = useState('');
  // Business tools, communities, starred messages, backup and storage open as full-screen panels.
  const [paritySheet, setParitySheet] = useState(null);
  const [inviteCode, setInviteCode] = useState(() => inviteCodeFromLocation());
  const [shortLink, setShortLink] = useState(() => shortLinkFromLocation());
  // An invite link opened from the website in the Android app (hiddenmessenger://c#<token>), redeemed once signed in.
  const [pendingInvite, setPendingInvite] = useState('');
  const [callLinkCode, setCallLinkCode] = useState(() => callLinkFromLocation());
  useEffect(() => {
    if (callLinkCode && globalThis.history?.replaceState) globalThis.history.replaceState(null, '', '/');
  }, [callLinkCode]);
  const [groupSummaries, setGroupSummaries] = useState([]);
  // Read when the session is handed to the Android service (notification names), without re-running that effect.
  const groupSummariesRef = useRef(groupSummaries);
  groupSummariesRef.current = groupSummaries;
  const [permissionsOpen, setPermissionsOpen] = useState(false);
  // Something shared to Hidden Messenger from another app's share sheet, waiting for the user to pick chats.
  const [incomingShare, setIncomingShare] = useState(null);
  // Android blocks lock-screen calls or the floating video window for this app: the native state, to ask once.
  const [switchingId, setSwitchingId] = useState(null);
  const [callsSeenAt, setCallsSeenAt] = useState(() => Number(deviceStorage.getItem('relay:calls-seen-at')) || 0);
  const openChatRef = useRef(null);
  const openGroupRef = useRef(null);
  const revokedRef = useRef(null);
  // The XMPP session for accounts moved over (src/xmpp/session.js); null for everyone else.
  const xmppRef = useRef(null);
  // The relay settings a call needs, fetched ahead so placing or answering a call does not wait for them.
  useEffect(() => { prefetchIceServers(sessionToken); }, [sessionToken]);
  // Step 5 data seam: mirror the chat list into the native store (debounced) so the native Compose UI can show real
  // conversations. The web app owns the chat data; this pushes a lightweight projection. Native shell only.
  useEffect(() => {
    if (!nativeShell()) return undefined;
    const timer = setTimeout(() => {
      const projection = (chats || []).slice(0, 200).map((chat) => ({
        id: String(chat.id ?? ''),
        name: String(chat.name ?? ''),
        preview: typeof chat.preview === 'string' ? chat.preview : '',
        time: String(chat.time ?? ''),
        unread: Number(chat.unread) || 0,
        avatar: typeof chat.avatar === 'string' ? chat.avatar : '',
      })).filter((chat) => chat.id);
      nativeSaveChats(projection).catch(() => {});
    }, 400);
    return () => clearTimeout(timer);
  }, [chats]);
  // Step 5: mirror the people the native new-chat picker shows — the union of existing chats and known people.
  const knownPeople = useChatStore((state) => state.knownPeople);
  useEffect(() => {
    if (!nativeShell()) return undefined;
    const timer = setTimeout(() => {
      const byId = new Map();
      for (const chat of chats || []) {
        if (chat?.id && chat.id !== userId && !byId.has(chat.id)) byId.set(chat.id, { id: String(chat.id), name: String(chat.name || chat.username || chat.id), avatar: typeof chat.avatar === 'string' ? chat.avatar : '' });
      }
      for (const person of Object.values(knownPeople || {})) {
        if (person?.id && person.id !== userId && !byId.has(person.id)) byId.set(person.id, { id: String(person.id), name: String(person.name || person.profileName || person.username || person.id), avatar: typeof person.avatar === 'string' ? person.avatar : '' });
      }
      nativeSaveContacts([...byId.values()].slice(0, 500)).catch(() => {});
    }, 500);
    return () => clearTimeout(timer);
  }, [chats, knownPeople]);
  // Calls tab: mirror the call log + favourites into the native store so the native Calls screen renders the same
  // content as the web CallsView. The engine owns this state (callLogs + favouriteChatIds); this pushes a lightweight
  // projection (names resolved as this user saved them, src/contactNames.js). Native shell only.
  const callLogsForNative = useChatStore((state) => state.callLogs);
  const favouriteChatIdsForNative = useChatStore((state) => state.favouriteChatIds);
  useEffect(() => {
    if (!nativeShell()) return undefined;
    const timer = setTimeout(() => {
      const state = useChatStore.getState();
      const chatById = new Map((state.chats || []).map((chat) => [chat.id, chat]));
      const logs = (state.callLogs || []).slice(0, 200).map((entry) => {
        const chat = chatById.get(entry.peerId);
        const group = Boolean(entry.groupId || (Array.isArray(entry.participants) && entry.participants.length > 1));
        const name = group
          ? (entry.groupName || (entry.participants || []).slice(0, 3).map((id) => getContactDisplayName(id, state)).join(', ') || 'Group call')
          : (chat ? String(chat.name || chat.username || entry.peerId) : getContactDisplayName(entry.peerId, state));
        return {
          id: String(entry.id || ''), peerId: String(entry.peerId || ''), name: String(name || ''),
          avatar: typeof chat?.avatar === 'string' ? chat.avatar : '',
          mode: entry.mode === 'video' ? 'video' : 'audio', direction: entry.direction === 'incoming' ? 'incoming' : 'outgoing',
          status: String(entry.status || ''), duration: Number(entry.duration) || 0, ts: Date.parse(entry.timestamp) || Date.now(),
          group, groupName: group ? String(entry.groupName || '') : '', participants: group ? (entry.participants || []).length : 0,
          silenceReason: typeof entry.silenceReason === 'string' ? entry.silenceReason : '',
        };
      }).filter((row) => row.id && row.peerId);
      const favIds = state.favouriteChatIds || [];
      const favourites = favIds.map((id) => {
        const chat = chatById.get(id);
        if (!chat || chat.isGroup || chat.group) return null;
        return { id: String(id), name: String(chat.name || chat.username || id), avatar: typeof chat.avatar === 'string' ? chat.avatar : '', online: !!chat.online };
      }).filter(Boolean);
      nativeSaveCallLogs(logs).catch(() => {});
      nativeSaveFavourites(favourites).catch(() => {});
    }, 400);
    return () => clearTimeout(timer);
  }, [callLogsForNative, favouriteChatIdsForNative, chats]);
  // Step 5 read independence: mirror ALL loaded chats' messages into the native store — only the chats whose message
  // list changed since the last push — so the native UI reads conversations entirely from NativeStore (history +
  // outgoing included) without a per-open round-trip to the WebView. Seeds every loaded chat on first run, then
  // incremental. (Chats the web app has not loaded yet still need an on-open load; see nativeUiOpenChat.)
  const allMessages = useChatStore((state) => state.messages);
  const mirroredMsgRefs = useRef({});
  useEffect(() => {
    if (!nativeShell()) return undefined;
    const timer = setTimeout(() => {
      const me = useChatStore.getState().userId;
      const batch = {};
      const seen = {};
      for (const [chatId, list] of Object.entries(allMessages || {})) {
        seen[chatId] = list;
        if (mirroredMsgRefs.current[chatId] !== list) batch[chatId] = nativeMessageProjection(list, me);
      }
      if (Object.keys(batch).length) {
        nativeSaveMessagesBatch(batch).catch(() => {});
        mirroredMsgRefs.current = { ...mirroredMsgRefs.current, ...seen };
      }
    }, 800);
    return () => clearTimeout(timer);
  }, [allMessages]);
  // Item 2 (history → NativeStore as source of truth): a ONE-TIME full-history migration. The bulk mirror above only
  // covers chats the WebView has LOADED (recent window); this copies the COMPLETE local history — every chat, deep —
  // from this device's encrypted store (loadAllSavedMessages) into NativeStore once, so the native UI reads the whole
  // history from NativeStore and no longer depends on what the WebView happens to have loaded. Idempotent
  // (nativeSaveMessagesBatch upserts), batched to bound the bridge payload, run once per account (a deviceStorage
  // flag), and gated on the native-UI flag so WebView-only installs skip the work.
  useEffect(() => {
    if (!nativeShell() || !sessionToken) return undefined;
    let cancelled = false;
    (async () => {
      const me = useChatStore.getState().userId;
      if (!me) return;
      if (!(await nativeUiAllowed().catch(() => false))) return;
      const flag = `native-history-migrated:${me}`;
      if (deviceStorage.getItem(flag)) return;
      const all = await loadAllSavedMessages(me).catch(() => null);
      if (!all || cancelled) return;
      let batch = {};
      let pending = 0;
      let chats = 0;
      let total = 0;
      const flush = async () => {
        if (cancelled || !Object.keys(batch).length) return;
        await nativeSaveMessagesBatch(batch).catch(() => {});
        batch = {};
        pending = 0;
      };
      for (const [chatId, list] of Object.entries(all)) {
        if (cancelled) return;
        const projection = nativeMessageProjection(list, me, 2000); // deep history per chat; bounded
        if (!projection.length) continue;
        batch[chatId] = projection;
        pending += projection.length;
        chats += 1;
        total += projection.length;
        if (pending >= 1500) await flush();
      }
      await flush();
      if (!cancelled) {
        deviceStorage.setItem(flag, '1');
        console.log(`[hm-migrate] native history migrated: chats=${chats} messages=${total}`);
      }
    })();
    return () => { cancelled = true; };
  }, [sessionToken]);
  // Step 5 interim send: the native UI hands plaintext here (NativeUiBridge → nativeUiSend); the web app's audited E2E
  // path seals + relays it, then that chat's messages are mirrored back so the native conversation updates.
  useEffect(() => {
    if (!nativeShell()) return undefined;
    const offSend = onNative('nativeUiSend', async ({ chatId, text, content, thumb, replyToId }) => {
      if (!chatId) return;
      // Phase 5: a reply carries `replyToId` (inner `r`); native media carries a pre-built `content` ref + `thumb`.
      const extras = { ...(thumb ? { thumb } : {}), ...(replyToId ? { replyToId } : {}) };
      try {
        if (typeof content === 'string' && content) {
          // Native media: the native side already encrypted + uploaded the file; seal the "emedia:" ref and relay it
          // (with its preview thumbnail and any reply target), with no re-upload, through the same audited E2E send.
          await useChatStore.getState().sendMessage(chatId, content, extras);
        } else {
          if (typeof text !== 'string' || !text.trim()) return;
          await useChatStore.getState().sendMessage(chatId, text.trim(), replyToId ? { replyToId } : {});
        }
      } catch { /* send failed; nothing to mirror */ }
      const store = useChatStore.getState();
      nativeSaveMessages(chatId, nativeMessageProjection(store.messages[chatId], store.userId)).catch(() => {});
    });
    // Phase 5 scheduled messages: seal now for the contact's current devices and store it on the server for delivery
    // at sendAt (POST /api/v1/scheduled), the same path the WebView's Scheduled messages panel uses.
    const offSchedule = onNative('nativeUiSchedule', async ({ chatId, text, sendAt }) => {
      if (!chatId || typeof text !== 'string' || !text.trim() || !Number.isFinite(sendAt) || !sessionToken) return;
      try {
        const sealed = await sealDirect(chatId, text.trim());
        await apiFetch('/api/v1/scheduled', { method: 'POST', headers: { Authorization: 'Bearer ' + sessionToken }, body: JSON.stringify({ receiverId: chatId, content: sealed, sendAt }) });
      } catch { /* scheduling failed; surfaced on the next list fetch */ }
    });
    // Phase 1 native self sign-out: run the SAME audited logout the WebView uses for the current account (server
    // logout + native E2E key wipe + session clear). The native UI polls for the cleared session and returns to its
    // onboarding screen; the engine stays headless behind it.
    const offSignOut = onNative('nativeUiSignOut', () => { logoutRef.current?.(); });
    // Phase 1 native contact management: block/unblock/report/delete a direct chat through the audited owner (the web
    // store + the report endpoint), so the server block list, local block periods, delete and reconcile stay in one
    // place and mirror back to the native UI.
    const offContact = onNative('nativeUiContact', async ({ chatId, action, reason } = {}) => {
      if (!chatId) return;
      const store = useChatStore.getState();
      try {
        if (action === 'block') await store.blockChat(chatId);
        else if (action === 'unblock') await store.unblockChat(chatId);
        else if (action === 'report') {
          if (sessionToken) {
            await apiFetch(`/api/v1/users/${encodeURIComponent(chatId)}/report`, { method: 'POST', headers: { Authorization: 'Bearer ' + sessionToken }, body: JSON.stringify({ reason: typeof reason === 'string' ? reason : '' }) });
          }
          await store.blockChat(chatId); // reporting also blocks, mirroring the WebView's report flow
        } else if (action === 'delete') {
          const { kept } = await deleteChatOnServer(sessionToken, chatId);
          store.deleteChat(chatId, { kept });
        }
      } catch { /* action failed; the native UI reflects the unchanged state on its next mirror */ }
    });
    // Calls tab: the native Calls screen asked to toggle a chat's Favourites membership; run the engine's audited
    // toggle (the favourites projection then mirrors the new state back to the native store).
    const offFavourite = onNative('nativeUiFavourite', ({ chatId } = {}) => {
      if (chatId) useChatStore.getState().toggleFavouriteChat(chatId);
    });
    return () => { offSend?.(); offSchedule?.(); offSignOut?.(); offContact?.(); offFavourite?.(); };
  }, [sessionToken]);
  // Step 5 data seam: the native UI opened a chat — load its message window from this device's store (if the start-up
  // window did not reach it) and mirror it, so the native conversation shows messages instead of "No messages".
  useEffect(() => {
    if (!nativeShell()) return undefined;
    return onNative('nativeUiOpenChat', async ({ chatId }) => {
      if (!chatId) return;
      try { await useChatStore.getState().loadChatWindow(chatId); } catch { /* nothing loaded */ }
      const store = useChatStore.getState();
      nativeSaveMessages(chatId, nativeMessageProjection(store.messages[chatId], store.userId)).catch(() => {});
    });
  }, []);
  // Checklist item 1 (single foreground socket): when native owns the socket it tells us here. `active` → suspend our
  // RealtimeClient (it stops holding a socket and routes outgoing frames to the native socket) and tell native it may
  // open the one online connection; `!active` → resume ours. `nativeRelayFrame` carries a non-message frame native
  // received (calls, receipts, typing, …) for us to handle as our own. All inert unless the socket_owner sub-flag is on
  // (default off) — the native side only ever emits these then. The store's `client` is the live RealtimeClient.
  useEffect(() => {
    if (!nativeShell()) return undefined;
    // Checklist item 2 (native-first for the native-owned window): while native owned the socket it decrypted and
    // persisted every incoming message into its OWN inbox (NativeDelivery → NativeBackgroundInbox); the WebView socket
    // was suspended and never saw them, and the server already dropped them (native acked delivered + queue:ack), so
    // the WebView cannot re-fetch them. On the way back (handover !active), drain that inbox through the SAME lossless
    // path startup uses: importNativeInbox seeds the remembered-plaintext cache from each entry's `inner`, so the event
    // is applied WITHOUT decrypting again (the native ratchet already advanced — re-decrypting would desync it). For
    // that window native is the writer of record and the WebView imports native's inbox. Drain BEFORE resuming our
    // socket so the gap is closed before live delivery resumes. Guarded against overlap; a no-op when the inbox is
    // empty or the native core is not active.
    let draining = false;
    const drainNativeInbox = async (client) => {
      if (draining || !(await nativeE2eActive().catch(() => false))) return;
      draining = true;
      try {
        const applyOpened = async (event) => {
          if (event?.type === 'identity-changed') { replayE2eEvent(event); return; }
          client.inject(event); // routes through the client's own event handler (onRealtimeEvent), same as startup
        };
        const imported = await importNativeInbox(await nativeTakeInbox(), applyOpened).catch(() => 0);
        if (imported) { await flushPersistedMessages(); console.log('[NFS] drained native inbox on resume: ' + imported); }
      } finally {
        draining = false;
      }
    };
    const stopHandover = onNative('nativeSocketHandover', async ({ active } = {}) => {
      const client = useChatStore.getState().client;
      console.log('[NFS] nativeSocketHandover active=' + active + ' hasClient=' + !!client);
      if (!client) return; // not connected yet: native never starts its socket, so the WebView keeps ours (fail-safe)
      if (active) {
        client.suspend((frame) => { nativeRelaySend(frame).catch(() => {}); });
        await nativeWebViewSocketReleased().catch(() => {});
        console.log('[NFS] suspended + released');
      } else {
        await drainNativeInbox(client);
        client.resume();
        console.log('[NFS] resumed');
      }
    });
    const stopFrame = onNative('nativeRelayFrame', ({ frame } = {}) => {
      const client = useChatStore.getState().client;
      if (!client || typeof frame !== 'string') return;
      let event;
      try { event = JSON.parse(frame); } catch { return; }
      client.inject(event);
    });
    return () => { stopHandover(); stopFrame(); };
  }, []);
  // Step 5 native-UI rollout: when enabled for this install (default off), open the native Compose UI in place of the
  // WebView once signed in. Off by default, so every account keeps the WebView UI until a rollout turns it on.
  useEffect(() => {
    if (!nativeShell() || !sessionToken) return;
    if (callBusy()) return; // a call (placed from the native UI) owns the WebView screen — don't cover it with the native UI
    (async () => {
      // A web tab (Calls/Updates/Tools) handed off from the native home owns the WebView screen too — don't cover it.
      if (await nativeWebTabMode().catch(() => false)) return;
      if (await nativeUiAllowed().catch(() => false)) nativeOpenUi().catch(() => {});
    })();
  }, [sessionToken]);
  // A message request accepted (here or on another device): the XMPP receipts held for that person go out.
  useEffect(() => onContactAccepted((peerId) => xmppRef.current?.releaseReceipts?.(peerId)), []);
  // The latest link of the chain that opens and handles incoming events in order (a background fetch waits for it).
  // When the relay connection last brought anything (a relay wake-up waits until it goes quiet).
  const lastRealtimeEventRef = useRef(0);
  // The relay wake-up fetch in progress (one at a time), and when a push last asked for it.
  const relayWakeRef = useRef({ running: false, extendedAt: 0 });
  const pendingEventsRef = useRef(Promise.resolve());
  const removingRef = useRef(new Set());
  const [authOpen, setAuthOpen] = useState(false);
  // Light unless this device chose dark (src/appearance.js).
  // App theme: Light, Dark or System default (src/appearance.js); dark when chosen or when the phone is dark.
  const [themePref, setThemePref] = useState(() => themeChoice(deviceStorage));
  const [systemDark, setSystemDark] = useState(() => startsDark({ getItem: () => 'system' }));
  useEffect(() => watchSystemTheme(setSystemDark), []);
  const darkMode = resolveDark(themePref, systemDark);
  const [fatalError, setFatalError] = useState('');
  const [mobileListOpen, setMobileListOpen] = useState(true);
  const [authReady, setAuthReady] = useState(false);
  // Phase 1 native-first entry: the native UI is the launcher, so when this (headless) engine becomes visible we first
  // consume any auth result the native AuthScreen handed over — BEFORE bringing the native UI forward — so a native
  // sign-in is never lost to a frozen WebView, and the engine (not native) runs the audited acceptSession → E2E
  // key/device-list registration + session (nativeSetSession writes RelaySession, which flips the native UI to the
  // chat list). With no pending auth, bring the native UI forward: it shows onboarding when signed out, chats when in.
  useEffect(() => {
    if (!nativeShell()) return undefined;
    const handoffOrShowNative = async () => {
      try {
        const raw = await nativeTakePendingAuth();
        if (raw) {
          let result; try { result = JSON.parse(raw); } catch { result = null; }
          if (result && result.user && result.token) { acceptSession(result); return; } // engine does the crypto; no bounce
        }
      } catch { /* fall through to showing the native UI */ }
      // Phase 4: a voice/video call the native conversation asked to start — place it through the normal call flow and
      // stay in the WebView (the call screen is the WebView's); do NOT bounce back to the native UI.
      try {
        const pendingCall = await nativeTakePendingUiCall();
        if (pendingCall) { callStartingRef.current = Date.now(); initiateCallRef.current?.(pendingCall.peerId, pendingCall.mode); return; }
      } catch { /* fall through */ }
      // Phase 1: a sign-out the native Settings asked for — run the audited logout (backstop to the live handler, in
      // case a frozen WebView dropped the emit). The native UI returns to onboarding once the session is cleared.
      try {
        if (await nativeTakePendingSignOut()) { logoutRef.current?.(); return; }
      } catch { /* fall through */ }
      // Native home nav: the native UI mirrors the web bottom tabs, but Calls/Updates/Tools are the rich web views.
      // Selecting one asks the WebView to show that tab — switch to it here and STAY in the WebView (do not bring the
      // native UI back over it), the same durable backstop the call/sign-out handoffs use against a frozen WebView.
      try {
        const tab = await nativeTakePendingUiTab();
        if (tab) {
          // The native Settings tree hands data-heavy items off as a deep-link token "<tab>#<sheet>" (e.g. "tools#backup",
          // "tools#privacy", "tools#notifications"): switch to the base tab and open that exact sheet/screen here, so the
          // audited web flow lands directly on the item the native row named rather than just its tab.
          const [base, deep] = String(tab).split('#');
          if (base) setMobileActiveTab(base);
          if (deep === 'notifications') setNotificationsOpen(true);
          else if (deep === 'account' || deep === 'privacy' || deep === 'devices') setAccountSettingsOpen(deep);
          else if (deep) setParitySheet(deep);
          return;
        }
      } catch { /* fall through */ }
      // Calls tab: a favourite toggle the native Calls screen asked for while the WebView was frozen (backstop to the
      // live nativeUiFavourite handler). Apply it and keep going — this does not change navigation.
      try {
        const favId = await nativeTakePendingFavourite();
        if (favId) useChatStore.getState().toggleFavouriteChat(favId);
      } catch { /* fall through */ }
      // Don't cover the WebView while a call is live or being placed — the call screen is the WebView's; bringing the
      // native UI forward would hide it (and backgrounding the WebView stalls the call). Native returns once it ends.
      if (callBusy()) return;
      // A web tab opened from the native home keeps the WebView on screen for the session; don't re-cover with native.
      try { if (await nativeWebTabMode()) return; } catch { /* fall through */ }
      if (!authReady) return;
      try { if (await nativeUiAllowed()) await nativeOpenUi(); } catch { /* native UI off or unavailable */ }
    };
    handoffOrShowNative();
    const onVisible = () => { if (document.visibilityState === 'visible') handoffOrShowNative(); };
    document.addEventListener('visibilitychange', onVisible);
    return () => document.removeEventListener('visibilitychange', onVisible);
  }, [authReady, sessionToken]);
  const [mobileActiveTab, setMobileActiveTab] = useState(initialTabFromUrl);
  const [call, setCall] = useState(null);
  // End-to-end encryption (src/e2e/): this device's keys are created and published once signed in; every message
  // to and from it is sealed per device. A contact's security code change shows as a notice.
  const deviceId = useChatStore((state) => state.device?.id ?? null);
  useEffect(() => {
    if (!sessionToken || !userId || !deviceId) {
      stopE2e();
      return;
    }
    // In the phone app, only once this app holds the end-to-end lock (a background page may be finishing a message).
    let live = true;
    e2eLockReady().then(async () => {
      if (!live) return;
      // The native app runs encryption in the native core (one identity/ratchet per device); the browser/web path otherwise.
      const useNativeCore = await nativeE2eActive().catch(() => false);
      // Per-account rollout gate for native call media: enable the native libwebrtc call path only for an account the
      // server put on the native path (NativeFlag). Off for everyone else, so calls keep running on the WebView stack.
      nativeCallsAllowed().then(setNativeCallsEnabled).catch(() => {});
      startE2e({ token: sessionToken, userId, deviceId, useNativeCore })
        // The phone's notification preview key, signed by this device and published once (src/e2e/preview.js).
        .then(() => nativePreviewKey()).then((key) => (live && key ? publishPreviewKey(key) : false))
        .catch(() => { /* retried on the next refresh */ });
    });
    return () => { live = false; };
  }, [sessionToken, userId, deviceId]);
  // Another phone set up this account (signed device lists, option B): this device no longer receives new messages.
  const [deviceExcluded, setDeviceExcluded] = useState(false);
  useEffect(() => { setDeviceExcluded(false); }, [userId, deviceId]);
  useEffect(() => onE2eEvent((event) => {
    if (event.type === 'device-list-excluded') { setDeviceExcluded(true); return; }
    if (event.type !== 'identity-changed') return;
    const state = useChatStore.getState();
    if (!state.userId || !state.chats.some((chat) => chat.id === event.userId)) return;
    // Account › Security notifications switched off: no notice (the code still changes; Contact info shows it).
    if (!appSettings().get('security.notifications')) return;
    // A notice in the conversation, kept on this device only (never sent).
    state.addMessage({ id: crypto.randomUUID(), senderId: state.userId, receiverId: event.userId, timestamp: new Date().toISOString(), content: SECURITY_NOTICE, status: 'read' });
  }), []);
  // Starred messages, archived chats, labels, quick replies and two-step status follow the account (accountData.js).
  useEffect(() => {
    connectAccountData(sessionToken && userId ? sessionToken : null).catch(() => {});
  }, [sessionToken, userId]);
  // App lock (after the chosen time away) and screen security apply to this device whoever is signed in.
  useEffect(() => {
    applyScreenSecurity();
    return startAppLock();
  }, []);
  // An invite link was opened: forget the path once the sheet is shown, so a reload doesn't reopen it.
  useEffect(() => {
    if (inviteCode && globalThis.history?.replaceState) globalThis.history.replaceState(null, '', '/');
  }, [inviteCode]);
  // Account settings (privacy) live on the server and follow the signed-in account (src/settings.js).
  useEffect(() => {
    if (!sessionToken || !userId) {
      connectAccountSettings(null);
      return;
    }
    connectAccountSettings({ load: () => getPrivacy(sessionToken), save: (patch) => setPrivacy(sessionToken, patch) });
  }, [sessionToken, userId]);
  // No call on screen means no call: if Android still shows one (its timer on the lock screen), end it there too.
  useEffect(() => {
    if (!nativeShell() || call) return undefined;
    const sync = () => { if (document.visibilityState === 'visible') nativeSetCallActive(false); };
    sync();
    document.addEventListener('visibilitychange', sync);
    return () => document.removeEventListener('visibilitychange', sync);
  }, [call]);
  // Opening the app clears its message notifications (as WhatsApp Business does, seen on the S23 2026-11-20): the chat
  // list shows what is new. Missed calls and call notices stay (only message notifications are removed).
  useEffect(() => {
    if (!nativeShell()) return undefined;
    const clear = () => { if (document.visibilityState === 'visible') Promise.resolve(nativeClearMessageNotifications()).catch(() => {}); };
    clear();
    document.addEventListener('visibilitychange', clear);
    return () => document.removeEventListener('visibilitychange', clear);
  }, []);
  const [callSignals, setCallSignals] = useState([]);
  // L2: the calls running in my groups (groupId -> { roomId, mode, startedAt, participants }), from "group:call".
  const [groupCalls, setGroupCalls] = useState({});
  const groupCallJoinRef = useRef(new Map());
  const callStartTimeRef = useState(() => ({ current: null }))[0];
  const callRef = useRef(null);
  // Phase 4 native call buttons: set the moment the native UI hands off a call, BEFORE the async initiateCall sets
  // callRef, so the native-first auto-open never covers the WebView call screen in the gap while the call is set up.
  const callStartingRef = useRef(0);
  // Phase 1 native self sign-out: lets the native-UI bridge handler (registered in an early effect) call the audited
  // logout, which is defined further down. Kept in a ref so the handler always calls the current closure.
  const logoutRef = useRef(null);
  // True while a call is live or being placed — used to keep the native-first UI from covering the WebView call screen.
  function callBusy() {
    return (callRef.current && !TERMINAL_STATUSES.includes(callRef.current.status)) || (Date.now() - callStartingRef.current < 15000);
  }
  callRef.current = call;
  // Over-the-air web updates (src/otaUpdates.js): confirm this copy started properly, then look for a newer signed
  // bundle for the next start, never during a call.
  useEffect(() => startOtaUpdates({ busy: () => Boolean(callRef.current && !TERMINAL_STATUSES.includes(callRef.current.status)) }), []);

  useEffect(() => {
    let active = true;
    async function restoreSession() {
      try {
        const { accounts, activeId } = await loadAccounts();
        const account = accounts.find((item) => item.id === activeId);
        if (!account) return;
        // Local-first: the saved account opens with its chats from this device at once, and the server check runs
        // alongside instead of in front (its round trip held the chat list back on every cold start). A token the
        // server refuses signs out as a revoked one does; a fresh profile replaces the saved one.
        const saved = account.user?.id && account.token ? sessionFromAccount(account) : null;
        if (saved) {
          useChatStore.getState().setUserId(saved.user.id);
          setSession(saved);
          validateAccount(account).then((fresh) => {
            if (!active) return;
            if (fresh === null) { revokedRef.current?.(); return; }
            if (fresh && useChatStore.getState().sessionToken === fresh.token) setSession(fresh);
          }).catch(() => { /* offline: the saved account stays; checked again when the connection is back */ });
          return;
        }
        let session;
        try {
          session = await validateAccount(account);
        } catch {
          // Offline (or the server is unreachable): local-first, so the saved account opens with its chats from this
          // device; the token is checked again once the connection is back.
          session = account.user?.id ? sessionFromAccount(account) : undefined;
          if (!session) throw new Error('offline without a saved profile');
        }
        if (!active) return;
        if (!session) {
          await removeAccount(account.id);
          return;
        }
        useChatStore.getState().setUserId(session.user.id);
        setSession(session);
      } catch {
        if (active) setFatalError('Could not restore your saved session. Check your connection.');
      } finally {
        if (active) setAuthReady(true);
      }
    }
    restoreSession();
    return () => { active = false; };
  }, [setSession]);

  useEffect(() => {
    if (!activeChatId) setMobileListOpen(true);
  }, [activeChatId]);

  useEffect(() => {
    let cancelled = false;
    let realtime;
    let waitingAskTimer = null;
    async function boot() {
      if (!authReady) return;
      if (!userId || !sessionToken) {
        setConnection('offline');
        // Nobody signed in: the sign-in screen is the live screen.
        launchScreenReady();
        return;
      }
      setFatalError('');
      setConnection('connecting');
      try {
        // The chat list draws from the contacts (each with its last message) and the list preferences, read together;
        // the saved messages and the call log follow together. One after another they added up on every cold start.
        await Promise.all([hydrateContacts(userId), hydratePreferences(userId)]);
        // The chat list has its rows: the picture shown since the cold start (src/launchSnapshot.js) can go.
        launchScreenReady();
        await Promise.all([hydrateMessages(userId), hydrateCallLogs(userId)]);
        if (cancelled) return;
        if (cancelled) return;
        let connectedBefore = false;
        // Changes to messages that travelled over XMPP (src/e2e/lifecycle.js): checked, then handled like the server's
        // own events; one that arrives before its message waits for it.
        const heldControls = createControlBuffer();
        const reactionTimes = new Map();
        // Group controls: the same buffer (message ids are unique), the group rules, roles from this device's copy of
        // the group details. What they change is applied locally (local: true), so the group screen is not refetched.
        const applyGroupControl = async ({ control, senderId, groupId }) => {
          if (!control || !groupId) return;
          const details = await cachedGroupDetails(userId, groupId).catch(() => null);
          const outcome = resolveControl(control, {
            senderId, target: useChatStore.getState().groupMessage(groupId, control.target), me: userId, groupId,
            roleOf: (memberId) => roleIn(details, memberId),
            reactedAt: (messageId, reactorId) => reactionTimes.get(`${messageId}:${reactorId}`) ?? null,
          });
          if (outcome.action === 'hold') heldControls.hold(control, senderId);
          if (outcome.action !== 'apply') return;
          if (outcome.event.type === 'group:message-reaction') reactionTimes.set(`${outcome.event.messageId}:${outcome.event.userId}`, outcome.event.at);
          handleEvent({ ...outcome.event, local: true });
        };
        const applyControl = ({ control, senderId }) => {
          if (!control) return;
          if (control.groupId) { applyGroupControl({ control, senderId, groupId: control.groupId }).catch(() => {}); return; }
          const outcome = resolveControl(control, {
            senderId, target: storedMessage(control.target), me: userId,
            reactedAt: (messageId, reactorId) => reactionTimes.get(`${messageId}:${reactorId}`) ?? null,
          });
          if (outcome.action === 'hold') heldControls.hold(control, senderId);
          if (outcome.action !== 'apply') return;
          if (outcome.event.type === 'message:reaction') reactionTimes.set(`${outcome.event.messageId}:${outcome.event.userId}`, outcome.event.at);
          handleEvent(outcome.event);
        };
        const handleEvent = (event) => {
          if (event.type === 'message:control') { applyControl(event); return; }
          // A call log entry from another of my devices (src/callLogSync.js).
          if (event.type === 'call:synced') { if (event.entry) useChatStore.getState().mergeSyncedCall(event.entry); return; }
          if (event.type === 'ignored') return;
          if (event.type === 'group:control') { applyGroupControl(event).catch(() => {}); return; }
          // Deletes, edits, reactions and "played" on group messages: applied to this device's copy, from the server's
          // events and from group controls alike (src/groupChanges.js).
          if (GROUP_CHANGE_EVENTS.has(event.type)) applyGroupChange(useChatStore.getState(), event);
          // "Waiting for this message": another device asks for a copy it can open, or answers this device's request.
          if (event.type === 'e2e:retry') { answerResendRequest(realtime, event, { deviceId: e2eDeviceId() }).catch(() => {}); return; }
          if (event.type === 'message:resealed') { applyResealed(event).catch(() => {}); return; }
          // A change applied locally from a group control needs no refetch; the server's group events still trigger one.
          if (event.type === 'connection:ready' || event.type === 'community:changed' || (typeof event.type === 'string' && event.type.startsWith('group:') && !event.local)) setGroupRevision((current) => current + 1);
          handleAccountEvent(event);
          // Blocked or unblocked on another of this account's devices; a contact deleted their account.
          if (event.type === 'block:changed' && typeof event.userId === 'string') {
            const store = useChatStore.getState();
            const others = Object.entries(store.blockedChats).filter(([id, periods]) => id !== event.userId && isBlocked(periods)).map(([id]) => id);
            store.applyServerBlocks(event.blocked ? [...others, event.userId] : others);
          }
          if (event.type === 'account:deleted' && typeof event.userId === 'string') useChatStore.getState().markAccountDeleted(event.userId);
          // Someone opened this account's invite link: they are now a saved contact here too.
          if (event.type === 'contact:invited' && event.user?.id) useChatStore.getState().addContact(event.user);
          // Hidden Messenger Support answered (or this account wrote from another device): the open support chat shows it.
          if (event.type === 'support:message' && event.message?.id) window.dispatchEvent(new CustomEvent(SUPPORT_EVENT, { detail: event.message }));
          // The Hidden Messenger chat was deleted on another device: the chat list drops it here too.
          if (event.type === 'support:cleared') window.dispatchEvent(new Event(SUPPORT_READ_EVENT));
          // A channel's updates changed: the open channel and the Updates tab refresh.
          if (typeof event.type === 'string' && event.type.startsWith('channel:') && event.channelId) window.dispatchEvent(new CustomEvent(CHANNEL_EVENT, { detail: event }));
          if (event.type === 'message:edited') updateMessage(event.messageId, { content: event.content, editedAt: event.editedAt, ...(event.e2eError ? { e2eError: event.e2eError } : {}) });
          // Reconnected after a drop: catch up on anything that changed meanwhile (the first connect already loaded history).
          if (event.type === 'connection:ready') {
            if (!connectedBefore) {
              // Accept was tapped on a call the background service rang while the app was closed: replay that
              // offer (and the caller's candidates) as if it had just arrived; the retained "accept" then answers.
              nativeTakePendingCall().then((pending) => {
                if (!pending?.event) return;
                realtime?.onEvent(pending.event);
                for (const ice of pending.ice ?? []) realtime?.onEvent(ice);
              }).catch(() => {});
              // The server's rollout says this account should use the native end-to-end path: flip it on once
              // (forward-only migration; it takes effect next launch). Off by default, so normally a no-op.
              if (event.nativeE2e === true && nativeShell() && userId) nativeEnableE2e(userId).catch(() => {});
            }
            if (connectedBefore) {
              syncMissedMessages({ sessionToken, userId, open: openRows, acknowledge: (ids) => realtime?.send({ type: 'message:delivered', messageIds: ids }) })
                .catch(() => { /* the next reconnect retries */ });
            }
            connectedBefore = true;
          }
          // Group messages use their own channel: the group tone, vibration and a "<group>" / "<sender>: text" notification.
          if (event.type === 'group:message') {
            // Kept on this device as it arrives (opened above), like a one-to-one message; saving acknowledges it.
            if (typeof event.message?.groupId === 'string') useChatStore.getState().mergeGroupMessages(event.message.groupId, [event.message]);
            // Group controls that overtook this message on the way are applied now.
            if (typeof event.message?.id === 'string') for (const held of heldControls.take(event.message.id)) applyControl(held);
            const alert = classifyIncoming(event, userId);
            if (event.message?.senderId !== userId) autoSaveIncoming(event.message?.content, sessionToken);
            if (event.message?.senderId !== userId && typeof event.message?.groupId === 'string') unarchiveOnMessage(groupChatKey(event.message.groupId));
            const mentioned = mentionsUser(event.message?.content, useChatStore.getState().user?.username);
            const mutedGroupIds = readMutedGroups(userId).filter((id) => !(mentioned && id === alert?.conversation.id));
            if (alert && shouldAlertGroup({ groupId: alert.conversation.id, mutedGroupIds, viewingGroupId: getViewingGroup(), pageVisible: document.visibilityState === 'visible' })) {
              playNotificationTone('group');
              vibrateFor('group');
              showSystemNotification('group', { ...groupNotificationText(event), messageId: event.message?.id, conversation: alert.conversation, onClick: () => openGroupRef.current?.(alert.conversation.id) });
            }
          }
          if (event.type === 'connection:ready') event.presence.forEach((item) => setPresence(item.userId, item.status, item.lastSeenAt));
          if (event.type === 'presence:update') setPresence(event.userId, event.status, event.lastSeenAt);
          if (event.type === 'presence:typing' && typeof event.groupId === 'string') useChatStore.getState().setGroupTyping(event.groupId, event.userId, activityFromEvent(event), event.name);
          else if (event.type === 'presence:typing') setTyping(event.userId, activityFromEvent(event));
          if (event.type === 'group:message' && event.message?.senderId !== userId) useChatStore.getState().setGroupTyping(event.message?.groupId, event.message?.senderId, null);
          // Their message arrived: they stopped typing (or recording) it.
          if (event.type === 'message:new' && event.message?.senderId !== userId && !event.message?.groupId) setTyping(event.message?.senderId, null);
          if (event.type === 'message:new' || event.type === 'message:ack') {
            const { blockedChats, mutedChatIds } = useChatStore.getState();
            const incoming = event.type === 'message:new' && event.message.senderId !== userId;
            if (incoming && !event.message.groupId) unarchiveOnMessage(event.message.senderId);
            const silenced = mutedChatIds.includes(event.message.senderId)
              || hiddenByBlock(event.message, blockedChats[event.message.senderId], userId);
            addMessage(event.message);
            if (event.type === 'message:ack') acknowledgeMessage(event.message);
            // Unreadable here: ask the device that sealed it for a copy this device can open.
            if (event.message.e2eError) requestResend(realtime, event.message);
            // Changes that overtook this message on the way are applied now.
            for (const held of heldControls.take(event.message.id)) applyControl(held);
            // This device has it: tell the sender (one tick → two). Reading it is a separate, explicit step.
            if (incoming) autoSaveIncoming(event.message.content, sessionToken);
            if (incoming && event.message.receiverId === userId && event.message.status === 'sent') {
              realtime?.send({ type: 'message:delivered', messageIds: [event.message.id] });
            }
            if (incoming && !silenced) {
              playNotificationTone('message');
              vibrateFor('message');
              const sender = useChatStore.getState().chats.find((chat) => chat.id === event.message.senderId);
              // A locked chat's notification names no one and shows no text (src/chatLock.js).
              const locked = (useChatStore.getState().lockedChatIds ?? []).includes(event.message.senderId);
              showSystemNotification('message', {
                title: locked ? LOCKED_NOTIFICATION.title : sender?.name ?? 'New message',
                body: locked ? LOCKED_NOTIFICATION.body : notificationPreview(event.message.content),
                messageId: event.message.id,
                tag: `relay-message-${event.message.senderId}`,
                conversation: { kind: 'chat', id: event.message.senderId },
                onClick: () => openChatRef.current?.(event.message.senderId),
                count: sender?.unread ?? 0,
              });
            }
          }
          if (event.type === 'chat:disappearing') useChatStore.getState().setDisappearing(event.peerId, event.seconds);
          if (event.type === 'chat:cleared') useChatStore.getState().clearChat(event.peerId, event.keepIds);
          if (event.type === 'chat:deleted') useChatStore.getState().deleteChat(event.peerId, { kept: event.kept });
          // A message request was accepted on another device of this account.
          if (event.type === 'contact:accepted' && typeof event.userId === 'string') useChatStore.getState().applyContactAccepted(event.userId);
          // A contact's saved name changed on another device of this account (Edit contact): shown here at once.
          if (event.type === 'contact:alias' && typeof event.userId === 'string') useChatStore.getState().applyContactAlias(event.userId, typeof event.alias === 'string' ? event.alias : '', event.user ?? null);
          if (event.type === 'user:updated') {
            useChatStore.getState().updateUserProfile(event.user);
            updateAccountUser(event.user).catch(() => {});
          }
          if (event.type === 'location:live') useChatStore.getState().applyLiveEvent(event, (payload) => realtime.send(payload));
          // Applied now, or kept until the message arrives (a receipt can overtake it: store.applyReceipt).
          if (event.type === 'message:status') useChatStore.getState().applyReceipt(event.messageId, { status: event.status, upTo: event.upTo === true, from: event.from ?? null, device: event.device ?? null, at: event.at ?? null });
          if (event.type === 'message:played') useChatStore.getState().applyReceipt(event.messageId, { played: true, from: event.from ?? event.userId ?? null, at: event.at ?? null });
          // A member read a group (R1/R4): my messages in it record their read time; ticks follow (GroupsView).
          if (event.type === 'group:read-mark') useChatStore.getState().applyGroupReadMark(event.groupId, event.userId, Number(event.readAt));
          if (event.type === 'status:changed' || event.type === 'status:viewed') useChatStore.getState().bumpStatusRevision();
          if (event.type === 'message:updated') updateMessage(event.messageId, { content: event.content });
          if (event.type === 'poll:votes') useChatStore.getState().setPollVotes(event.messageId, { votes: event.votes ?? {}, sealedVotes: event.sealedVotes ?? [] });
          if (event.type === 'message:deleted') {
            // Deleted for everyone leaves WhatsApp's placeholder; deleted for me, or disappeared on a timer, goes away.
            if (event.scope === 'everyone' && event.reason !== 'expired') useChatStore.getState().markMessageDeleted(event.messageId);
            else useChatStore.getState().removeMessageById(event.messageId);
          }
          if (event.type === 'message:reaction') {
            // An encrypted reaction this device could not open changes nothing.
            if (event.emoji === null && event.sealed) return;
            const state = useChatStore.getState();
            state.applyReaction(event.messageId, event.userId, event.emoji);
            // A reaction to something I sent, from someone else, is a "like" worth a sound and a notice.
            // The server says whose message it was; older servers did not, so fall back to the messages we have.
            const mine = event.userId !== userId && (event.messageSenderId === userId
              || Object.values(state.messages).flat().some((message) => message.id === event.messageId && message.senderId === userId));
            if (mine && event.emoji && !state.mutedChatIds.includes(event.userId)) {
              playNotificationTone('reaction');
              vibrateFor('reaction');
              const reactor = state.chats.find((chat) => chat.id === event.userId);
              showSystemNotification('reaction', {
                title: reactor?.name ?? event.reactorName ?? 'Reaction',
                body: event.messageContent ? `Reacted ${event.emoji} to: “${notificationPreview(event.messageContent)}”` : `Reacted ${event.emoji} to your message`,
                tag: `relay-reaction-${event.messageId}`,
                messageId: `react:${event.messageId}:${event.emoji}`,
                conversation: { kind: 'chat', id: event.userId },
                onClick: () => openChatRef.current?.(event.userId),
              });
            }
          }
          if (event.type === 'message:delete:error') setFatalError(event.message);
          // A fresh connection lists the running calls again (server/index.mjs, after connection:ready).
          if (event.type === 'connection:ready') setGroupCalls({});
          if (event.type === 'group:call') setGroupCalls((current) => applyGroupCall(current, event));
          if (event.type === 'group:call-join') {
            const waiting = groupCallJoinRef.current.get(event.groupId);
            groupCallJoinRef.current.delete(event.groupId);
            waiting?.(event);
          }
          if (event.type === 'call:signal') {
            const active = callRef.current;
            // A pair offer for the room we are in is a participant joining: hand it to the overlay, no ringing.
            if (isRoomOffer(event, active) && !TERMINAL_STATUSES.includes(active.status)) {
              // Someone joining the group call: their name for the call, not a new chat.
              if (event.fromUser) useChatStore.getState().rememberPerson(event.fromUser);
              setCallSignals((current) => [...current, event]);
              return;
            }
            if (event.signal.type === 'offer' && (!active || active.id !== event.callId)) {
              // A blocked contact's call never rings on this device.
              if (isBlocked(useChatStore.getState().blockedChats[event.from])) return;
              // Privacy › Silence unknown callers (the server decides): no ringing, a silenced call in Calls instead.
              if (event.silenced) {
                if (event.fromUser && !useChatStore.getState().chats.some((c) => c.id === event.from)) useChatStore.getState().addContact(event.fromUser);
                syncCallLog(useChatStore.getState().logCall(event.from, { mode: event.mode, status: 'silenced', direction: 'incoming', callId: event.callId, silenceReason: 'unknown-caller' }));
                return;
              }
              if (active && !TERMINAL_STATUSES.includes(active.status)) {
                // Already on a call: the caller hears busy instead of ringing forever.
                realtime.send({ type: 'call:signal', targetId: event.from, callId: event.callId, mode: event.mode, signalId: crypto.randomUUID(), signal: { type: 'end', reason: 'busy' } });
                return;
              }
              // A call still showing its "ended" screen is finished; log it and let the new one ring.
              if (active) recordCallEnd(active);
              if (event.fromUser && !useChatStore.getState().chats.some((c) => c.id === event.from)) {
                useChatStore.getState().addContact(event.fromUser);
              }
              const incomingCall = { id: event.callId, roomId: event.roomId ?? event.callId, peerId: event.from, mode: event.mode, direction: 'incoming', status: 'idle', offer: event.signal, peerInfo: event.fromUser, ...(event.groupId ? { groupId: event.groupId } : {}) };
              callRef.current = incomingCall;
              setCall(incomingCall);
              setCallSignals([]);
              return;
            }
            // The active call consumes its own pair signals and those of the room's other pairs.
            if (active && (active.id === event.callId || (event.roomId && event.roomId === active.roomId))) setCallSignals((current) => [...current, event]);
          }
          if (event.type === 'call:invite') {
            const active = callRef.current;
            if (isBlocked(useChatStore.getState().blockedChats[event.from])) return;
            if (active && !TERMINAL_STATUSES.includes(active.status)) {
              if (active.roomId === event.roomId) return;
              realtime.send({ type: 'call:invite-reply', roomId: event.roomId, targetId: event.from, accepted: false, reason: 'busy' });
              return;
            }
            if (active) recordCallEnd(active);
            // Invited into a group call: the inviter's name for the call, not a new chat.
            if (event.fromUser) useChatStore.getState().rememberPerson(event.fromUser);
            // And everyone else already in it (the server sends their profiles), so no tile shows a bare id.
            for (const person of Array.isArray(event.people) ? event.people : []) useChatStore.getState().rememberPerson(person);
            // The invitee rings like a normal incoming call; accepting places pair calls to everyone listed.
            // Its own pair id, like every other pair (crypto.randomUUID, 36 characters). The id built from the room, my id and
            // the inviter's id was 110 characters: the server refuses call ids over 80, so every invitee's pair with the person
            // who invited them never connected (in a group call of three, two of the people could not hear each other).
            const invited = { id: crypto.randomUUID(), roomId: event.roomId, peerId: event.from, mode: event.mode, direction: 'incoming', status: 'idle', invite: { participants: event.participants ?? [event.from] }, peerInfo: event.fromUser, ...(event.groupId ? { groupId: event.groupId } : {}) };
            callRef.current = invited;
            setCall(invited);
            setCallSignals([]);
          }
          if (event.type === 'call:invite-reply') {
            const active = callRef.current;
            if (active && active.roomId === event.roomId) setCallSignals((current) => [...current, event]);
          }
          if (event.type === 'error') {
            setFatalError(event.message);
            playNotificationTone('alert');
          }
        };
        // Events that may carry ciphertext are opened in arrival order before they are handled (src/e2e/messaging.js).
        let openChain = Promise.resolve();
        const onRealtimeEvent = (event) => {
          lastRealtimeEventRef.current = Date.now();
          // A call's other device announces its XMPP address with the server-relayed offer/answer (src/xmpp/session.js).
          if (event?.type === 'call:signal') xmppRef.current?.observe(event);
          if (event?.type === 'message:reaction:error' && handleReactionError(event, realtime)) return;
          if (event?.type === 'message:rejected') {
            handleRejected(event, realtime).catch(() => {});
            return;
          }
          // Opened already (the background page's inbox): in order with the rest, never opened twice (it would
          // read as "not encrypted").
          if (event?.opened) {
            openChain = openChain.then(() => handleEvent(event)).catch((error) => console.error('Could not handle a message:', error));
            pendingEventsRef.current = openChain;
            return;
          }
          if (!needsOpening(event)) {
            handleEvent(event);
            return;
          }
          openChain = openChain.then(() => openEvent(event)).then(handleEvent).catch((error) => console.error('Could not handle a message:', error));
          pendingEventsRef.current = openChain;
        };
        realtime = new RealtimeClient(sessionToken, onRealtimeEvent, (state) => { noteCallEvent('relay', state); setConnection(state); });
        realtime.onRevoked = () => revokedRef.current?.();
        // socket_owner (checklist item 1): when native owns the one foreground socket, this client suspends itself
        // whenever the page is hidden (native UI in front) and routes its outgoing frames to the native socket. Set from
        // the page's own visibility, so it does not depend on a native event a frozen WebView might miss. onForward is
        // harmless until suspended; the flag is set once the native socket-owner state is known (a fast local call).
        realtime.onForward = (frame) => { nativeRelaySend(frame).catch(() => {}); };
        if (nativeShell()) nativeSocketOwnerActive().then((on) => { realtime.suspendWhenHidden = Boolean(on); }).catch(() => {});
        // This phone's app opens messages in the background (src/background/relayFetch.js): from now on a new message
        // wakes it to notify with the real text, instead of the sealed "🔒 Message" (server/index.mjs pushToUser).
        if (nativeShell()) {
          refreshPushTuning(sessionToken);
          apiFetch('/api/v1/push/relay-wake', { method: 'POST', headers: { Authorization: `Bearer ${sessionToken}`, 'Content-Type': 'application/json' }, body: JSON.stringify({ on: true }) })
            .catch(() => {});
        }
        // Accounts moved over to the XMPP core (src/xmpp/session.js; the server decides, 0% by default) carry device-to-
        // device traffic over XMPP; anything it cannot carry goes on this connection as before. Others never open it.
        const legacySend = realtime.send.bind(realtime);
        // Until the XMPP session is known, receipts and read markers for messages that came over XMPP (they carry the
        // sender's address) wait for it: the server never saw those messages (an app opened from a notification
        // reads the chat before XMPP is up). Without a session they go to the server as before.
        let xmppStarting = true;
        const heldForXmpp = [];
        const forXmpp = (event) => (event?.type === 'message:read' && typeof event.origin === 'string')
          || (event?.type === 'queue:ack' && event.origins && Object.keys(event.origins).length > 0);
        const releaseHeld = () => { xmppStarting = false; for (const event of heldForXmpp.splice(0)) realtime.send(event); };
        realtime.send = (event) => {
          if (xmppRef.current) return xmppRef.current.route(event) ? true : legacySend(event);
          if (xmppStarting && forXmpp(event) && heldForXmpp.length < 2000) { heldForXmpp.push(event); return true; }
          return legacySend(event);
        };
        // What the background page opened while the app was closed (src/background/main.js), under the end-to-end
        // lock and before XMPP connects: through the usual handler, saved, then removed from its inbox.
        await e2eLockReady();
        if (nativeShell() && !cancelled) {
          const applyOpened = async (event) => {
            if (event?.type === 'identity-changed') { replayE2eEvent(event); return; }
            onRealtimeEvent(event);
            await openChain;
          };
          // The native path (NativeRelayFetch) keeps its own inbox; otherwise the WebView background page's inbox.
          if (await nativeE2eActive().catch(() => false)) {
            await importNativeInbox(await nativeTakeInbox(), applyOpened).catch((error) => console.error('Native inbox import failed:', error));
            await flushPersistedMessages();
          } else {
            await importInbox({
              open: async (sealed) => (await nativeOpenSecret(sealed))?.value,
              handle: applyOpened,
              commit: () => flushPersistedMessages(),
            }).catch((error) => console.error('Background inbox import failed:', error));
          }
        }
        if (cancelled) return;
        startXmppSession({ sessionToken, userId, deliver: onRealtimeEvent, legacySend, targetsFor: xmppTargetsFor, holdReceiptsFor: (peerId) => holdsReceipts(peerId, useChatStore.getState().chats), groupTargetsFor: xmppGroupTargetsFor, userForAddress: userForXmppAddress, fetchImpl: apiFetch, seal: (peerId, content) => (peerId === userId ? sealToOwnDevices(content) : sealDirect(peerId, content)), signalingRestored, onTransportState: (state) => noteCallEvent('xmpp', state) })
          .then((session) => {
            if (!session) return;
            if (cancelled) { session.close(); return; }
            xmppRef.current = session;
            setXmppSession(session);
            session.setActive(document.visibilityState === 'visible');
            // Started off screen in the phone app: stays disconnected until it is opened (pushes wake it meanwhile).
            if (nativeShell() && document.visibilityState !== 'visible') session.suspend();
            else session.transport.connect();
          })
          .catch(() => {})
          .finally(() => { if (!cancelled) releaseHeld(); });
        let contactsLoaded = false;
        const loadContacts = async () => {
          const contactResponse = await apiFetch('/api/v1/contacts', { headers: { Authorization: `Bearer ${sessionToken}` } });
          if (!contactResponse.ok) throw new Error('Could not load your Hidden Messenger contacts.');
          const contacts = await contactResponse.json();
          if (cancelled) return [];
          setContacts(contacts);
          // The block list follows the account (server/blocks.mjs): blocks made or lifted on another device apply here.
          fetchBlocks(sessionToken).then((list) => { if (!cancelled) useChatStore.getState().applyServerBlocks(list.map((user) => user.id)); }).catch(() => {});
          persistContacts(userId).catch(() => {});
          contactsLoaded = true;
          return contacts;
        };
        // Messages this device could not open (history, or kept from before): newest first, within the request limits.
        const askForWaiting = () => {
          const waiting = Object.values(useChatStore.getState().messages).flat()
            .filter((message) => message?.e2eError && message.sealedBy && !message.groupId)
            .sort((left, right) => String(right.timestamp ?? '').localeCompare(String(left.timestamp ?? '')));
          for (const message of waiting.slice(0, 60)) requestResend(realtime, message);
        };
        clearInterval(waitingAskTimer);
        waitingAskTimer = setInterval(() => { if (useChatStore.getState().connection === 'online') askForWaiting(); }, 5 * 60 * 1000);
        realtime.onReady = async () => {
          setTimeout(askForWaiting, 5000);
          // A call that was reconnecting restarts ICE now: signals sent into the dead connection were lost.
          noteCallEvent('relay', 'socket-ready');
          signalingRestored();
          const outbox = await getOutbox(userId);
          for (const message of outbox) await transmitDirect(realtime, message);
          // What waited on the server for this device while it was away (src/deliveryAck.js): messages are opened
          // and saved like history (then acknowledged once saved); receipts and other changes are applied.
          try {
            const response = await apiFetch('/api/v1/queue', { headers: { Authorization: `Bearer ${sessionToken}` } });
            if (!response.ok || cancelled) return;
            const queued = await response.json();
            const byChat = new Map();
            for (const message of queued.messages ?? []) {
              const chatId = message.senderId === userId ? message.receiverId : message.senderId;
              if (!byChat.has(chatId)) byChat.set(chatId, []);
              byChat.get(chatId).push(message);
            }
            // Started offline (the contact list never loaded), or someone new wrote meanwhile: their chat row comes
            // from the contact list, so it is loaded first; otherwise the message is saved but has no row to show in.
            const known = new Set(useChatStore.getState().chats.map((chat) => chat.id));
            if (!contactsLoaded || [...byChat.keys()].some((chatId) => !known.has(chatId))) await loadContacts().catch(() => {});
            const waiting = [];
            for (const [chatId, rows] of byChat) {
              const opened = await openHistory(chatId, rows);
              mergeHistory(chatId, opened);
              waiting.push(...opened);
            }
            // Saved before but never acknowledged (a big attachment waiting for Wi-Fi, a save that failed): saved now if
            // they are not on disk yet, then acknowledged, each attachment fetched first. Only after a successful save.
            if (waiting.length) {
              useChatStore.getState().persistMessages(userId);
              if (await flushPersistedMessages()) acknowledgeSaved(waiting, { client: realtime, sessionToken }).catch(() => {});
            }
            // Group messages that waited for this device: each group's history is fetched, opened and saved here (then
            // acknowledged once saved), whether or not the group is opened; the server keeps them until then.
            const waitingGroups = [...new Set((queued.groupMessages ?? []).map((row) => row?.groupId).filter((id) => typeof id === 'string'))];
            for (const groupId of waitingGroups) {
              if (cancelled) return;
              try {
                useChatStore.getState().mergeGroupMessages(groupId, await fetchGroupMessages(sessionToken, groupId));
              } catch (error) {
                console.error('Could not save a group’s waiting messages:', error);
              }
            }
            const events = (queued.events ?? []).filter((event) => event?.id && event.type);
            for (const event of events) handleEvent(needsOpening(event) ? await openEvent(event) : event);
            if (events.length) await acknowledgeEvents(events.map((event) => event.id), { client: realtime, sessionToken });
          } catch (error) {
            console.error('Could not read the delivery queue:', error);
          }
        };
        // Messages waiting for a contact's keys (strict end-to-end encryption) are retried every 30 s.
        clearInterval(waitingTimerRef.current);
        waitingTimerRef.current = setInterval(async () => {
          const state = useChatStore.getState();
          if (state.connection !== 'online') return;
          const outbox = await state.getOutbox(userId);
          const waiting = new Set(Object.values(state.messages).flat().filter((message) => message.awaitingKeys).map((message) => message.id));
          for (const message of outbox) if (waiting.has(message.id)) await transmitDirect(realtime, { ...message, awaitingKeys: true });
        }, 30_000);
        setClient(realtime);
        useChatStore.getState().setClient(realtime);
        // Connect first: messages, ticks and calls must not wait for history. The cached chats are already on
        // screen; the contact list and every chat's history then load in parallel (they used to load one chat at a
        // time before connecting, which kept a 30-chat account offline for ~8 s on mobile data).
        realtime.connect();
        preloadLazyScreens();
        const contacts = await loadContacts();
        if (cancelled) return;
        // The open chat first, then the rest, a few at a time.
        const active = useChatStore.getState().activeChatId;
        const ordered = [...contacts].sort((a, b) => Number(b.id === active) - Number(a.id === active));
        await forEachLimited(ordered, HISTORY_CONCURRENCY, async (contact) => {
          const response = await apiFetch(`/api/v1/messages?peerId=${contact.id}`, { headers: { Authorization: `Bearer ${sessionToken}` } });
          if (!cancelled && response.ok) mergeHistory(contact.id, await openHistory(contact.id, await response.json()));
        });
      } catch (error) {
        if (cancelled) return;
        setConnection('offline');
        // No network: everything shown comes from this device, and the connection status already says offline, so a
        // raw "Failed to fetch" adds nothing. Other failures (a refused request) are still reported.
        if (!isNetworkFailure(error)) setFatalError(error.message);
      }
    }
    boot();
    return () => { cancelled = true; clearInterval(waitingAskTimer); realtime?.close(); xmppRef.current?.close(); xmppRef.current = null; setXmppSession(null); setClient(null); useChatStore.getState().setClient(null); };
  }, [authReady, userId, sessionToken]);
  // The XMPP session (when this account uses it) is told when the app goes to the background and back (XEP-0352), and
  // reconnects at once when the phone gets a wake-up push for a message waiting on the XMPP core (PushService.java).
  // Disappearing messages: each device removes its own copy when the timer runs out (src/e2e/lifecycle.js). The server
  // still removes those it stored; a copy that came over XMPP is only ever on the devices.
  useEffect(() => {
    const sweep = () => {
      const { messages, deleteMessage } = useChatStore.getState();
      const now = Date.now();
      for (const [chatId, list] of Object.entries(messages)) {
        for (const messageId of expiredIds(list, now)) deleteMessage(chatId, messageId);
      }
    };
    sweep();
    const timer = setInterval(sweep, 30_000);
    const onVisible = () => { if (document.visibilityState === 'visible') sweep(); };
    document.addEventListener('visibilitychange', onVisible);
    return () => { clearInterval(timer); document.removeEventListener('visibilitychange', onVisible); };
  }, []);
  // A network change (Wi-Fi <-> mobile data), coming back online or returning to screen checks the connection at once.
  // In the phone app, off screen for XMPP_SUSPEND_MS ends the XMPP session cleanly (src/xmpp/transport.js suspend):
  // messages then wait on ejabberd and wake the phone by push, with an immediate delivery receipt, rather than
  // sitting in a connection Android froze. Never during a call (its signals may travel there).
  useEffect(() => {
    const wake = () => xmppRef.current?.wake();
    let suspendTimer = null;
    const inCall = () => { const active = callRef.current; return Boolean(active && !TERMINAL_STATUSES.includes(active.status)); };
    const suspendLater = () => {
      clearTimeout(suspendTimer);
      suspendTimer = setTimeout(() => {
        suspendTimer = null;
        if (document.visibilityState === 'visible') return;
        if (inCall()) { suspendLater(); return; }
        xmppRef.current?.suspend?.();
      }, XMPP_SUSPEND_MS);
    };
    const sync = () => {
      const visible = document.visibilityState === 'visible';
      xmppRef.current?.setActive(visible);
      if (visible) {
        clearTimeout(suspendTimer);
        suspendTimer = null;
        xmppRef.current?.resume?.();
        wake();
      } else if (nativeShell()) {
        suspendLater();
      }
    };
    document.addEventListener('visibilitychange', sync);
    window.addEventListener('online', wake);
    navigator.connection?.addEventListener?.('change', wake);
    // A push while off screen in the phone app: fetch now, in the background, like WhatsApp (decrypted, stored,
    // receipts from this phone, notification with the real text), then go quiet again. On screen: the usual check.
    const stopWake = onNative('xmppWake', () => {
      // On this server's relay (no XMPP session): Android may have frozen the connection while the app was in the
      // background. Check it now (a dead one reconnects and the server sends what waited); each message is opened and
      // notified with its real text as usual. Android's sealed notice stands in only if none was posted in time.
      if (nativeShell() && document.visibilityState !== 'visible' && !xmppRef.current) {
        // Pushes in quick succession (five messages in a row): one fetch, which each later push keeps going. A second
        // reconnect would cut the first mid-delivery, and the first finishing would let Android freeze the app while
        // the second was still connecting (seen on the S23: only the first message showed its text).
        relayWakeRef.current.extendedAt = Date.now();
        if (relayWakeRef.current.running) return;
        relayWakeRef.current.running = true;
        const client = useChatStore.getState().client;
        const started = Date.now();
        // A fresh connection (the server sends what waited as it opens), then done once nothing has arrived for
        // relayWakeQuietMs and everything received has been opened and notified, at most relayWakeMaxMs later.
        const { relayWakeQuietMs, relayWakeMaxMs } = pushTuning();
        let connected = false;
        Promise.resolve(client?.reconnectNow?.() ?? client?.wake?.()).then(async (opened) => {
          connected = opened === true;
          while (Date.now() - started < relayWakeMaxMs && Date.now() - Math.max(lastRealtimeEventRef.current, relayWakeRef.current.extendedAt, started) < relayWakeQuietMs) {
            await new Promise((resolve) => setTimeout(resolve, 250));
          }
          await Promise.resolve(pendingEventsRef.current).catch(() => {});
        }).catch(() => {}).finally(() => {
          relayWakeRef.current.running = false;
          // "quiet": a fresh connection brought everything that waited and it was handled (Android then skips its sealed
          // notice, which otherwise covered a real notification posted before the push arrived). Otherwise "relay".
          nativeBackgroundFetchDone(connected ? 'quiet' : 'relay').catch(() => {});
        });
        return;
      }
      if (nativeShell() && document.visibilityState !== 'visible') {
        // settle: the opening and handling of what arrived (decrypted, stored, notified) finishes before it goes quiet.
        Promise.resolve(xmppRef.current?.backgroundFetch?.({ stayOffline: () => document.visibilityState !== 'visible' && !inCall(), settle: () => pendingEventsRef.current }))
          .then((reason) => nativeBackgroundFetchDone(reason ?? 'none')).catch(() => {});
      } else {
        wake();
      }
    });
    return () => {
      clearTimeout(suspendTimer);
      document.removeEventListener('visibilitychange', sync);
      window.removeEventListener('online', wake);
      navigator.connection?.removeEventListener?.('change', wake);
      stopWake();
    };
  }, []);

  useEffect(() => { if (sessionToken) persistMessages(userId); }, [messages, sessionToken, userId]);
  useEffect(() => {
    if (!sessionToken || !activeChatId) return;
    const controller = new AbortController();
    apiFetch(`/api/v1/messages?peerId=${encodeURIComponent(activeChatId)}`, {
      headers: { Authorization: `Bearer ${sessionToken}` },
      signal: controller.signal,
    }).then(async (response) => {
      if (response.ok) mergeHistory(activeChatId, await openHistory(activeChatId, await response.json()));
    }).catch((error) => {
      // Offline the conversation shows from this device; only a refused request is worth a notice.
      if (error.name !== 'AbortError' && !isNetworkFailure(error)) setFatalError('Could not load this conversation.');
    });
    return () => controller.abort();
  }, [activeChatId, mergeHistory, sessionToken]);
  
  useEffect(() => {
    if (call?.status === 'connected' && !callStartTimeRef.current) {
      callStartTimeRef.current = Date.now();
    }
  }, [call?.status, callStartTimeRef]);

  const chat = useMemo(() => chats.find((item) => item.id === activeChatId) ?? chats.find((item) => item.id !== userId), [activeChatId, chats, userId]);
  const callPeer = useMemo(() => {
    if (!call?.peerId) return null;
    const found = chats.find((item) => item.id === call.peerId || item.username === call.peerId);
    if (found) return found;
    const known = call.peerInfo ?? { id: call.peerId, initials: '??', color: 'blue' };
    return { ...known, name: getContactDisplayName(call.peerId, useChatStore.getState(), call.peerInfo) };
  }, [chats, call?.peerId, call?.peerInfo]);
  const connection = useChatStore((state) => state.connection);

  // A call this device logged goes to my other devices too (src/callLogSync.js), over XMPP, sealed for them only.
  function syncCallLog(entry) {
    if (!entry) return;
    xmppRef.current?.sendControl?.(userId, callSyncContent(entry))?.catch?.(() => {});
  }

  // Writes the call-log entry for a finished call and resets the duration clock.
  function recordCallEnd(finished) {
    const startedAt = callStartTimeRef.current;
    const duration = startedAt ? Math.floor((Date.now() - startedAt) / 1000) : 0;
    const status = callOutcome({ answered: Boolean(startedAt), direction: finished.direction, reason: finished.endReason ?? 'ended', byPeer: Boolean(finished.endedByPeer) });
    // The call's own id (`id`), shared with the phone's background records (CallEvents) so a call is logged once.
    // A group call keeps its group and everyone in it (Calls tab).
    const participants = Array.isArray(finished.members) ? finished.members.map((member) => member.id).filter(Boolean) : finished.invite?.participants;
    syncCallLog(logCall(finished.peerId, {
      duration, mode: finished.mode, status, direction: finished.direction, callId: finished.id,
      ...(finished.groupId || (participants?.length ?? 0) > 1 ? { groupId: finished.groupId || null, groupName: finished.groupName || null, participants } : {}),
    }));
    callStartTimeRef.current = null;
  }

  function handleCallEnd() {
    if (call) recordCallEnd(call);
    callRef.current = null;
    setCall(null);
    setCallSignals([]);
    stopAllTones();
  }

  // "Call back" on Android's missed-call notification.
  const initiateCallRef = useRef(null);
  // "Message not sent": one of my messages turning failed while the app is off screen (src/notify.js showSendFailure).
  useEffect(() => {
    if (!userId) return undefined;
    const failed = new Set();
    for (const list of Object.values(useChatStore.getState().messages)) for (const message of list ?? []) if (message?.status === 'failed') failed.add(message.id);
    return useChatStore.subscribe((state) => {
      for (const [chatId, list] of Object.entries(state.messages)) {
        for (const message of list ?? []) {
          if (message?.status !== 'failed' || message.senderId !== userId || failed.has(message.id)) continue;
          failed.add(message.id);
          const chat = state.chats.find((item) => item.id === chatId);
          showSendFailure({ chatId, name: chat?.name }).catch(() => {});
        }
      }
    });
  }, [userId]);

  // Calls the phone handled while the app's screen was gone (rung by push and missed or declined, or missed while
  // offline): into the call log and the chat when the app opens or returns to screen, one entry per call.
  useEffect(() => {
    if (!nativeShell() || !userId) return undefined;
    let live = true;
    const take = () => nativeTakeCallEvents().then((events) => {
      if (!live) return;
      for (const event of events) {
        if (!event?.peerId) continue;
        // The missed-call notification was dismissed (C2): seen, so the chat row's missed-call mark goes.
        if (event.status === 'seen') { useChatStore.getState().clearMissedCalls(event.peerId); continue; }
        syncCallLog(useChatStore.getState().logCall(event.peerId, {
          callId: event.callId || null, mode: event.mode === 'video' ? 'video' : 'audio', direction: 'incoming',
          status: event.status === 'declined' ? 'declined' : 'missed', timestamp: Number.isFinite(event.at) ? new Date(event.at).toISOString() : null,
          silenceReason: event.reason === 'dnd' ? 'dnd' : null,
        }));
      }
    }).catch(() => {});
    take();
    const onVisible = () => { if (document.visibilityState === 'visible') take(); };
    document.addEventListener('visibilitychange', onVisible);
    return () => { live = false; document.removeEventListener('visibilitychange', onVisible); };
  }, [userId]);

  // P6: leaving the screen with messages still unsent (no network, or swiped away mid-send): Android sends them as
  // soon as there is a network, with the app closed (UnsentMessagesJob → the background page). Nothing left: cancelled.
  useEffect(() => {
    if (!userId || !nativeShell()) return undefined;
    const onHide = () => {
      if (document.visibilityState !== 'hidden') return;
      getOutbox(userId).then((outbox) => nativeScheduleUnsent(outbox.some((message) => !message?.awaitingKeys))).catch(() => {});
    };
    document.addEventListener('visibilitychange', onHide);
    return () => document.removeEventListener('visibilitychange', onHide);
  }, [userId]);

  useEffect(() => onNative('callBack', ({ peerId, mode } = {}) => {
    if (typeof peerId === 'string' && peerId) { callStartingRef.current = Date.now(); initiateCallRef.current?.(peerId, mode === 'video' ? 'video' : 'audio'); }
  }), []);

  async function initiateCall(peerId, mode) {
    if (!peerId) return;
    const active = callRef.current;
    if (active && !TERMINAL_STATUSES.includes(active.status)) return;
    const targetChat = chats.find((c) => c.id === peerId || c.username === peerId);
    const resolvedId = targetChat?.id || peerId;
    // Calling links the two of you so signalling is allowed; it does not add them to the contact book.
    // Someone already in the chat list is linked: no request waits before the call starts (it rings ~0.5 s sooner).
    if (sessionToken && !targetChat) {
      try {
        await linkContact(sessionToken, resolvedId, { save: false });
      } catch {}
    }
    // An incoming call may have arrived while the contact request was in flight.
    if (callRef.current !== active) return;
    if (active) recordCallEnd(active);
    const callId = crypto.randomUUID();
    const outgoing = { id: callId, roomId: callId, peerId: resolvedId, mode, direction: 'outgoing', status: 'idle', peerInfo: targetChat };
    callRef.current = outgoing;
    setCall(outgoing);
    setCallSignals([]);
  }

  // A group call: the first chosen member is rung directly; the rest are invited into the room once connected.
  function initiateGroupCall({ mode, members, groupName, groupId = '' }) {
    const active = callRef.current;
    if (active && !TERMINAL_STATUSES.includes(active.status)) return;
    const [first, ...rest] = members.filter((member) => member.id !== userId);
    if (!first) return;
    if (active) recordCallEnd(active);
    const callId = crypto.randomUUID();
    const outgoing = {
      id: callId, roomId: callId, peerId: first.id, mode, direction: 'outgoing', status: 'idle', peerInfo: first,
      members, groupName, groupId, pendingInvites: rest.map((member) => member.id),
    };
    callRef.current = outgoing;
    setCall(outgoing);
    setCallSignals([]);
    setGroupsOpen(false);
  }

  // L2: joins the call running in a group (after a missed or declined invite, or never rung): the server lists who is
  // in it, and this phone places a pair call to each of them, as an accepted invite does. Their apps take the offers
  // (same room) without ringing.
  function joinGroupCall({ groupId, groupName = '', members = [] }) {
    const active = callRef.current;
    if (active && !TERMINAL_STATUSES.includes(active.status)) return Promise.resolve({ ok: false, reason: 'busy' });
    if (!client || client.send({ type: 'group:call-join', groupId }) === false) return Promise.resolve({ ok: false, reason: 'offline' });
    return new Promise((resolve) => {
      const timer = setTimeout(() => { groupCallJoinRef.current.delete(groupId); resolve({ ok: false, reason: 'offline' }); }, 10_000);
      groupCallJoinRef.current.set(groupId, (reply) => {
        clearTimeout(timer);
        const now = callRef.current;
        if (!reply.ok || (now && !TERMINAL_STATUSES.includes(now.status))) { resolve(reply.ok ? { ok: false, reason: 'busy' } : reply); return; }
        if (now) recordCallEnd(now);
        for (const person of Array.isArray(reply.people) ? reply.people : []) useChatStore.getState().rememberPerson(person);
        const [first] = reply.participants;
        const joined = {
          id: crypto.randomUUID(), roomId: reply.roomId, peerId: first, mode: reply.mode, direction: 'outgoing', status: 'idle',
          invite: { participants: reply.participants }, join: true, groupId, groupName, members,
          peerInfo: members.find((member) => member.id === first) ?? null,
        };
        callRef.current = joined;
        setCall(joined);
        setCallSignals([]);
        resolve({ ok: true });
      });
    });
  }

  // The phone's status and navigation bar icons follow the theme (white icons vanish on the light theme).
  useEffect(() => { nativeSetSystemBarsTheme(darkMode ? 'dark' : 'light'); }, [darkMode]);

  function toggleTheme() {
    chooseTheme(darkMode ? 'light' : 'dark');
  }

  function chooseTheme(choice) {
    setThemePref(choice);
    deviceStorage.setItem(THEME_KEY, choice);
  }

  // Activates a session in the store and remembers it in the device's account list.
  function activateSession(session) {
    clearMediaCache();
    clearAvatarCache();
    useChatStore.getState().setUserId(session.user.id);
    setSession(session);
    setAuthOpen(false);
    setMobileListOpen(true);
    setAccountsOpen(false);
  }

  function acceptSession(session) {
    activateSession(session);
    addOrActivateAccount(session).catch(() => {});
  }

  async function switchAccount(id) {
    if (id === userId || switchingId) return;
    setSwitchingId(id);
    try {
      const account = getAccountsState().accounts.find((item) => item.id === id);
      const session = account ? await validateAccount(account) : null;
      if (!session) {
        await removeAccount(id);
        setFatalError('That account’s session has expired. Sign in to it again.');
        return;
      }
      await activateAccount(id);
      activateSession(session);
    } finally {
      setSwitchingId(null);
    }
  }

  function clearActiveSession() {
    clearMediaCache();
    clearAvatarCache();
    useChatStore.getState().setUserId('');
    useChatStore.getState().setSession({ user: null, deviceId: null, deviceName: null, token: null });
    setAuthOpen(false);
    setMobileListOpen(true);
    setGroupsOpen(false);
  }

  // Signs one account out of the server and forgets it here; logging out the active account moves to the next one.
  // Signing out closes that session's socket (code 4001), which reports "signed out" for the same account again;
  // `removingRef` makes that echo a no-op instead of a second switch that would empty the next account's chats.
  async function removeAccountFromDevice(id) {
    if (removingRef.current.has(id)) return;
    removingRef.current.add(id);
    try {
      const account = getAccountsState().accounts.find((item) => item.id === id);
      try {
        if (account?.token) await apiFetch('/api/v1/auth/logout', { method: 'POST', headers: { Authorization: 'Bearer ' + account.token } });
      } catch { /* already invalid server-side */ }
      const next = await removeAccount(id);
      if (id !== userId) return;
      // Explicit sign-out of the active account: wipe its native end-to-end keys from this device (identity, account
      // key, prekeys, ratchet sessions). Not done in clearSession, which also runs before the session has loaded.
      if (nativeShell()) await nativeWipeE2e().catch(() => {});
      const following = next.accounts.find((item) => item.id === next.activeId);
      if (!following) { clearActiveSession(); setAccountsOpen(false); return; }
      const session = await validateAccount(following);
      if (session) activateSession(session);
      else { await removeAccount(following.id); clearActiveSession(); }
    } finally {
      removingRef.current.delete(id);
    }
  }

  const logout = () => removeAccountFromDevice(userId);
  logoutRef.current = logout; // the native-UI sign-out bridge handler calls this

  // Signed out from another device: drop this account here too (its token no longer works).
  revokedRef.current = () => removeAccountFromDevice(userId);

  // The web app's left rail picks a section too (Chats, Updates, Communities, Calls, Settings).
  const [desktopTab, setDesktopTab] = useState('chats');
  // The public site sends signed-in visitors straight here (src/main.jsx reads this hint).
  useEffect(() => {
    try {
      if (sessionToken) deviceStorage.setItem(SIGNED_IN_HINT, '1');
      else deviceStorage.removeItem(SIGNED_IN_HINT);
    } catch { /* the hint is a convenience only */ }
  }, [sessionToken]);
  // A browser linked by QR code: the phone sent recent chats end to end; merge them once (src/linking.js).
  useEffect(() => {
    if (!sessionToken || !userId) return undefined;
    let cancelled = false;
    const timer = setTimeout(() => {
      // Parts arrive newest first; each is merged as it comes (a damaged or foreign part is skipped).
      takePendingHistory(async (data) => {
        if (cancelled) return;
        try {
          validateBackupData(data, userId);
          useChatStore.getState().restoreBackup(data);
        } catch { /* skip this part */ }
      }).catch(() => { /* the chats still arrive as new messages come in */ });
    }, 1500);
    return () => { cancelled = true; clearTimeout(timer); };
  }, [sessionToken, userId]);
  // The admin console is its own page at /admin (admin.html, src/admin/), not part of the chat app.
  // Approximate country for aggregate statistics: the device's time zone, at most once a day (server/regions.mjs).
  useEffect(() => {
    if (!sessionToken || !userId) return;
    const key = `hm:region-sent:${userId}`;
    const today = new Date().toISOString().slice(0, 10);
    try { if (deviceStorage.getItem(key) === today) return; } catch { /* send anyway */ }
    const timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone;
    if (!timeZone) return;
    apiFetch('/api/v1/me/region', { method: 'POST', headers: { Authorization: `Bearer ${sessionToken}`, 'Content-Type': 'application/json' }, body: JSON.stringify({ timeZone }) })
      .then((response) => { if (response.ok) try { deviceStorage.setItem(key, today); } catch { /* next time */ } })
      .catch(() => {});
  }, [sessionToken, userId]);
  const activeTab = isMobile ? mobileActiveTab : desktopTab;
  const setActiveTab = isMobile ? setMobileActiveTab : setDesktopTab;
  const [channelToOpen, setChannelToOpen] = useState('');
  const showMobileList = isMobile && activeTab === 'chats' && (mobileListOpen || !chat);
  const chatOpenOnMobile = isMobile && activeTab === 'chats' && !showMobileList;
  // The chat list's picture for the next cold start (src/launchSnapshot.js): kept only of the plain list, never
  // with app lock or screen security on.
  const appLocked = useAppLock((state) => state.locked);
  const appLockSetting = useSetting('security.appLock');
  const screenSecuritySetting = useSetting('security.screenSecurity');
  useEffect(() => {
    if (!authReady) return;
    reportLaunchSnapshotApp({
      signedIn: Boolean(userId && sessionToken) && !authOpen,
      listScreen: showMobileList,
      inCall: Boolean(call),
      locked: appLocked,
      appLock: appLockDelayMs(appLockSetting) !== null,
      screenSecurity: Boolean(screenSecuritySetting),
    });
  }, [authReady, userId, sessionToken, authOpen, showMobileList, call, appLocked, appLockSetting, screenSecuritySetting]);
  // Android Back: close the top screen (newest registered first); a chat goes back to the list, another tab to
  // Chats; with nothing left the app goes to the background instead of quitting.
  useBackHandler(isMobile && activeTab !== 'chats', () => setMobileActiveTab('chats'));
  useBackHandler(chatOpenOnMobile, () => setMobileListOpen(true));
  useBackHandler(notificationsOpen, () => setNotificationsOpen(false));
  useBackHandler(accountSettingsOpen, () => setAccountSettingsOpen(false));
  useBackHandler(accountsOpen, () => setAccountsOpen(false));
  useBackHandler(avatarStudioOpen, () => setAvatarStudioOpen(false));
  useEffect(() => onNative('backButton', () => { if (!handleBack()) nativeMoveToBackground(); }), []);
  // Shared from another app (Android share sheet): pick chats to send it to.
  useEffect(() => onNative('shareReceived', (raw) => setIncomingShare(parseShare(raw))), []);
  const closeShare = () => {
    setIncomingShare(null);
    nativeClearShare();
  };
  // Android picture-in-picture during a video call: only the call shows in the small window.
  // Status rings in the chat list: loaded at sign-in and again whenever someone posts, views or deletes a status.
  const statusRevision = useChatStore((state) => state.statusRevision ?? 0);
  useEffect(() => {
    if (!sessionToken) return undefined;
    let cancelled = false;
    fetchStatuses(sessionToken).then((feed) => { if (!cancelled) useChatStore.getState().setStatusRings(feed); }).catch(() => {});
    return () => { cancelled = true; };
  }, [sessionToken, statusRevision]);
  // A ring goes when its last status expires (24 hours), even with no other change: reload the rings at that moment.
  const statusRingsUntil = useChatStore((state) => state.statusRingsUntil ?? null);
  useEffect(() => {
    if (!sessionToken || !statusRingsUntil) return undefined;
    const timer = setTimeout(() => useChatStore.getState().bumpStatusRevision(), Math.min(Math.max(0, statusRingsUntil - Date.now()) + 1000, 2 ** 31 - 1));
    return () => clearTimeout(timer);
  }, [sessionToken, statusRingsUntil]);
  const statusViewerFor = useChatStore((state) => state.statusViewerFor);
  // Phone storage full (or failing): said at the top until saving works again (src/storageHealth.js).
  const storageProblem = useStorageProblem();
  const closeStatusViewer = useCallback(() => useChatStore.getState().openStatusOf(null), []);
  useEffect(() => onNative('pictureInPicture', ({ active }) => document.documentElement.classList.toggle('native-pip', Boolean(active))), []);
  // Group rows in the chat list come from the server listing, refreshed on every group:* socket event and reconnect.
  // The last listing is kept on this device (src/groupCache.js), so groups show at once and stay when offline.
  useEffect(() => {
    if (!sessionToken || !userId) { setGroupSummaries([]); return undefined; }
    const controller = new AbortController();
    let fresh = false;
    cachedGroups(userId).then((list) => { if (list && !fresh && !controller.signal.aborted) setGroupSummaries(list); }).catch(() => {});
    apiFetch('/api/v1/groups', { headers: { Authorization: `Bearer ${sessionToken}` }, signal: controller.signal })
      .then((response) => (response.ok ? response.json() : null))
      .then((list) => {
        if (!Array.isArray(list) || controller.signal.aborted) return;
        fresh = true;
        setGroupSummaries(list);
        saveGroups(userId, list).catch(() => {});
        // Each group's members and settings too (once per session), so any group opens offline.
        const headers = { Authorization: `Bearer ${sessionToken}` };
        prefetchGroupDetails(userId, list, async (groupId) => {
          const response = await apiFetch(`/api/v1/groups/${encodeURIComponent(groupId)}`, { headers });
          if (!response.ok) return null;
          const details = await response.json();
          // And its history: messages from before the delivery queue are not queued for this device, and the server
          // drops them at 30 days, so they are saved here even if the group is never opened.
          useChatStore.getState().mergeGroupMessages(groupId, await fetchGroupMessages(sessionToken, groupId));
          return details;
        }).catch(() => {});
      })
      .catch(() => {});
    return () => controller.abort();
  }, [sessionToken, userId, groupRevision]);
  const mutedGroupIds = useMutedGroups(userId);
  // The chat-list group preview uses the newest locally decrypted message (the server's copy is sealed), so a group
  // row reads like a direct chat instead of "🔒 Message" / "No messages yet".
  const groupMessagesMap = useChatStore((state) => state.messages);
  const groupRows = useMemo(() => groupSummaries.map((group) => {
    const list = groupMessagesMap[groupChatKey(group.id)] ?? [];
    let lastLocal = null;
    for (let i = list.length - 1; i >= 0; i--) {
      const message = list[i];
      if (message && !message.e2eError && !message.pending && typeof message.content === 'string' && message.content) { lastLocal = message; break; }
    }
    return withRunningCall(groupRow(withLocalPreview(group, lastLocal), userId, mutedGroupIds), groupCalls, userId);
  }), [groupSummaries, userId, mutedGroupIds, groupCalls, groupMessagesMap]);
  const unreadChats = countUnreadConversations(chats, groupRows);
  const callLogs = useChatStore((state) => state.callLogs);
  const notificationSettings = useNotificationSettings();

  // Opening the Calls tab counts missed calls as viewed: the tab badge and the missed-call notifications clear, and
  // the next missed call counts from 1 again.
  const missedCallsUnseen = unseenMissedCalls(callLogs, callsSeenAt);
  useEffect(() => {
    if (activeTab !== 'calls') return;
    const now = Date.now();
    setCallsSeenAt(now);
    deviceStorage.setItem('relay:calls-seen-at', String(now));
    if (nativeShell()) nativeClearMissedCalls();
  }, [activeTab, callLogs]);

  useEffect(() => {
    applyAppBadge({ chats: [...chats, ...groupRows.filter((row) => !row.muted)], callLogs, callsSeenAt });
  }, [chats, groupRows, callLogs, callsSeenAt, notificationSettings.appBadge]);

  // Reminder sweep while the app stays open in the background.
  useEffect(() => {
    const unseen = () => badgeCount({ enabled: true, chats: useChatStore.getState().chats, callLogs: useChatStore.getState().callLogs, callsSeenAt });
    const timer = setInterval(() => maybeRemind({ unseenCount: unseen() }), 60_000);
    const onVisibility = () => { if (document.visibilityState === 'hidden') maybeRemind({ unseenCount: unseen() }); };
    document.addEventListener('visibilitychange', onVisibility);
    return () => { clearInterval(timer); document.removeEventListener('visibilitychange', onVisibility); };
  }, [callsSeenAt]);

  // A short link: find that person, open the chat with them and put the suggested message in the box (not sent).
  useEffect(() => {
    if (!sessionToken || !shortLink) return undefined;
    let cancelled = false;
    (async () => {
      const person = await lookupUsername(sessionToken, shortLink.username).catch(() => null);
      if (cancelled) return;
      if (!person) { setShortLink(null); return; }
      const existing = useChatStore.getState().chats.find((chat) => chat.id === person.id);
      const contact = existing ?? await linkContact(sessionToken, person.id, { save: false });
      if (!existing) await useChatStore.getState().addContact(contact);
      if (shortLink.text) useChatStore.getState().setComposerDraft(contact.id, shortLink.text);
      openChat(contact);
      setShortLink(null);
      globalThis.history?.replaceState?.(null, '', '/app');
    })().catch(() => setShortLink(null));
    return () => { cancelled = true; };
  }, [sessionToken, shortLink]); // eslint-disable-line react-hooks/exhaustive-deps

  // From the website's "Open in the app": an invite link, or someone's shared ID (opens the chat like a short link).
  useEffect(() => onNative('connectLink', ({ url } = {}) => {
    const token = inviteTokenFrom(url);
    if (token) { setPendingInvite(token); return; }
    const number = accountNumberFromLink(url);
    if (number) setShortLink({ username: number, text: '' });
  }), []);
  useEffect(() => {
    if (!sessionToken || !pendingInvite) return undefined;
    let cancelled = false;
    (async () => {
      try {
        const person = await redeemInviteLink(sessionToken, pendingInvite);
        if (cancelled) return;
        const contact = await linkContact(sessionToken, person.id, { save: true });
        await useChatStore.getState().addContact(contact);
        openChat(contact);
      } catch (error) {
        if (!cancelled) setFatalError(error.message || 'This invite link could not be opened.');
      } finally {
        if (!cancelled) setPendingInvite('');
      }
    })();
    return () => { cancelled = true; };
  }, [sessionToken, pendingInvite]); // eslint-disable-line react-hooks/exhaustive-deps

  function openChat(contact) {
    useChatStore.getState().setActiveChat(contact.id);
    setMobileListOpen(false);
    setMobileActiveTab('chats');
  }
  function openGroups(create = false, groupId = '') {
    setGroupsCreate(create);
    setGroupsInitialId(typeof groupId === 'string' ? groupId : '');
    setGroupsOpen(true);
  }
  // A person met in a group (WhatsApp: tap a member → Message): opens a one-to-one chat even when they are not a
  // saved contact; linking them allows the chat without adding them to the contact book.
  async function openPerson(person) {
    const existing = useChatStore.getState().chats.find((chat) => chat.id === person.id);
    const contact = existing ?? await linkContact(sessionToken, person.id, { save: false });
    if (!existing) await useChatStore.getState().addContact(contact);
    setGroupsOpen(false);
    openChat(contact);
  }
  openChatRef.current = (id) => openChat({ id });
  openGroupRef.current = (id) => openGroups(false, id);

  // Notification clicks: the service worker posts the conversation to open; a cold start passes ?open=.
  // A tap that launches the app arrives before the account is restored, and restoring it resets the open chat, so
  // the request waits until someone is signed in and is applied right after (instead of landing on the chat list).
  const pendingOpenRef = useRef(null);
  useEffect(() => {
    const open = (value) => {
      const target = parseConversationOpenParam(value);
      if (!target) return;
      if (!userId) {
        pendingOpenRef.current = target;
        return;
      }
      if (target.kind === 'group') openGroupRef.current?.(target.id);
      else openChatRef.current?.(target.id);
    };
    if (userId && pendingOpenRef.current) {
      const target = pendingOpenRef.current;
      pendingOpenRef.current = null;
      if (target.kind === 'group') openGroupRef.current?.(target.id);
      else openChatRef.current?.(target.id);
    }
    const onMessage = (event) => { if (event.data?.type === 'notification:open') open(event.data.open); };
    navigator.serviceWorker?.addEventListener?.('message', onMessage);
    const stopNative = onNative('notificationOpen', (event) => open(event?.open));
    const url = new URL(window.location.href);
    const pending = url.searchParams.get('open');
    if (pending) {
      url.searchParams.delete('open');
      window.history.replaceState(null, '', url.pathname + url.search + url.hash);
      open(pending);
    }
    return () => {
      navigator.serviceWorker?.removeEventListener?.('message', onMessage);
      stopNative();
    };
  }, [userId]);

  // "Reply", "Mark as read" and "Mute" on an Android message notification: the reply is sent (encrypted) like any message
  // and the chat counts as read; actions taken while the app was closed waited in a queue.
  useEffect(() => {
    if (!nativeShell() || !userId) return undefined;
    const handle = (event) => {
      const target = parseConversationOpenParam(event?.open);
      if (!target) return;
      if (event.action === 'mute') {
        // "Mute" on a notification: the same as muting from the chat (the background connection is already quiet).
        if (target.kind === 'group') setGroupMuted(userId, target.id, true);
        else useChatStore.getState().setPreference('mutedChatIds', (ids = []) => (ids.includes(target.id) ? ids : [...ids, target.id]));
        return;
      }
      if (target.kind !== 'chat') return;
      const store = useChatStore.getState();
      const text = typeof event.text === 'string' ? event.text.trim().slice(0, 4000) : '';
      if (event.action === 'reply' && text) store.sendMessage(target.id, text);
      store.readChat(target.id);
      nativeClearMessageNotifications(`chat:${target.id}`);
    };
    let live = true;
    nativeTakeMessageActions().then((queued) => { if (live) queued.forEach(handle); }).catch(() => {});
    const stop = onNative('messageAction', handle);
    return () => { live = false; stop(); };
  }, [userId]);

  // Android app: hand the account (and current mutes) to the background service, which keeps the phone reachable
  // after the app is swiped away. Refreshed whenever the app goes to the background so mute changes carry over.
  const mutedChatIds = useChatStore((state) => state.mutedChatIds);
  useEffect(() => {
    if (!nativeShell() || !userId || !sessionToken) return undefined;
    const origin = new URL(apiUrl('/api/v1/health'), window.location.href).origin;
    // deviceId and lockedChats: for the background page (BackgroundHost), which opens this device's keys and never
    // shows a locked chat's name or text.
    const sync = () => nativeSetSession({ origin, token: sessionToken, userId, deviceId: useChatStore.getState().device?.id ?? '', lockedChats: useChatStore.getState().lockedChatIds ?? [], mutedChats: useChatStore.getState().mutedChatIds ?? [], mutedGroups: readMutedGroups(userId), ...phoneSoundSession(),
      names: notificationNames(useChatStore.getState().chats, groupSummariesRef.current) });
    sync();
    const onHide = () => { if (document.visibilityState === 'hidden') sync(); };
    document.addEventListener('visibilitychange', onHide);
    return () => document.removeEventListener('visibilitychange', onHide);
  }, [userId, sessionToken, mutedChatIds, mutedGroupIds, notificationSettings]);

  // Signed in: like WhatsApp, the Android app asks only for notifications on first launch (Android's own prompt,
  // no list of its own); microphone, camera, location and contacts are asked by Android when a feature first needs
  // them. Browsers get a one-line notifications prompt. The background connection keeps running until sign-out.
  useEffect(() => {
    if (!userId) {
      nativeClearSession();
      nativeStopBackground();
      return undefined;
    }
    let asked = false;
    try { asked = deviceStorage.getItem(permissionsAskedKey()) === '1'; } catch { /* private mode */ }
    const needsWebPrompt = !nativeShell() && typeof Notification !== 'undefined' && Notification.permission === 'default';
    if (nativeShell()) {
      if (asked) nativeStartBackground();
      else {
        try { deviceStorage.setItem(permissionsAskedKey(), '1'); } catch { /* private mode */ }
        nativeRequestStartupPermissions().catch(() => null).finally(() => nativeStartBackground());
      }
    } else if (!asked && needsWebPrompt) setPermissionsOpen(true);
    nativeState();
    const refresh = () => { if (document.visibilityState === 'visible') nativeState(); };
    document.addEventListener('visibilitychange', refresh);
    return () => document.removeEventListener('visibilitychange', refresh);
  }, [userId]);

  // Android share sheet: keep its top row of recent chats in step with the chat list (debounced).
  useEffect(() => {
    if (!userId || !sessionToken || !nativeShell()) return undefined;
    const timer = setTimeout(() => publishShareShortcuts({ chats, groups: groupRows, userId, sessionToken }), 1500);
    return () => clearTimeout(timer);
  }, [chats, groupRows, userId, sessionToken]);

  initiateCallRef.current = initiateCall;

  // A new or reset device with no chats of its own, on an account that has a backup: offer to restore first. Then
  // the account backup runs when it is due (daily or weekly), checked at sign-in and every hour.
  const [restoreOffer, setRestoreOffer] = useState(null);
  useEffect(() => {
    if (!userId || !sessionToken) return undefined;
    let live = true;
    (async () => {
      const offer = await shouldOfferRestore(sessionToken, userId, await savedMessageCount(userId));
      if (live && offer) setRestoreOffer(offer);
    })().catch(() => {});
    const tick = () => { if (document.visibilityState === 'visible') runScheduledBackup(sessionToken).catch(() => {}); };
    const first = setTimeout(tick, 60_000);
    const hourly = setInterval(tick, 60 * 60 * 1000);
    return () => { live = false; clearTimeout(first); clearInterval(hourly); };
  }, [userId, sessionToken]);

  // Motion preference goes on <html> so overlays rendered outside the shell follow it too.
  const appearance = useAppearance();
  useEffect(() => {
    document.documentElement.dataset.animations = animationsAttribute(appearance);
    document.documentElement.dataset.callAnimations = callAnimationsAttribute(appearance);
  }, [appearance]);

  return (
    <main className={`app-shell ${darkMode ? 'dark-theme' : ''} ${isMobile ? 'is-mobile' : ''} ${chatOpenOnMobile ? 'chat-open' : ''}`} data-animations={animationsAttribute(appearance)} data-call-animations={callAnimationsAttribute(appearance)} data-font-size={fontSize} data-contrast={highContrast ? 'high' : undefined}>
      {storageProblem && <p className="storage-banner" role="alert">{storageProblemText(storageProblem)}</p>}
      {deviceExcluded && <p className="storage-banner" role="alert">{companionOnly()
        ? 'Hidden Messenger was set up on another phone, so this device no longer receives new messages. Sign out here, then link this device again from your phone.'
        : 'Your account is now active on another phone, so this phone no longer receives new messages. Sign out and sign in again here to move it back to this phone.'}</p>}
      {!isMobile && <DesktopRail activeTab={desktopTab} onTab={setDesktopTab} onSheet={setParitySheet} unreadCount={unreadChats} darkMode={darkMode} onToggleTheme={toggleTheme} />}
      <Sidebar onPair={() => setAccountSettingsOpen('devices')} onSounds={() => setNotificationsOpen(true)} onNotifications={() => setNotificationsOpen(true)} onAccountSettings={() => setAccountSettingsOpen('account')} onSelectChat={() => setMobileListOpen(false)} onOpenAuth={() => setAuthOpen(true)} onAuthenticated={acceptSession} onLogout={logout} onAccounts={() => setAccountsOpen(true)} onGroups={() => openGroups()} groups={groupRows} onOpenGroup={(id) => openGroups(false, id)} />
      <div className="workspace">
        {activeTab === 'chats' ? (
          showMobileList || !chat
            ? <ChatsList onOpenChat={openChat} onStartCall={initiateCall} onGroups={openGroups} groups={groupRows} onOpenGroup={(id) => openGroups(false, id)} onSettings={() => setActiveTab('tools')}
              onSheet={(id) => (id === 'linked' ? setAccountSettingsOpen('devices') : setParitySheet(id))} />
            : <ChatWindow key={chat.id} chat={chat} connection={connection} client={client} onPair={() => setAccountSettingsOpen('devices')} onBack={() => setMobileListOpen(true)} onStartCall={(mode) => initiateCall(chat.id, mode)} onGroups={openGroups} />
        ) : activeTab === 'calls' ? (
          <CallsView onCall={initiateCall} onSheet={setParitySheet} onSettings={() => setActiveTab('tools')} onOpenChat={(id) => openChat({ id })} />
        ) : activeTab === 'updates' ? (
          <UpdatesView onOpenChannels={(id) => { setChannelToOpen(id ?? ''); setParitySheet('channels'); }} onSheet={setParitySheet} onSettings={() => setActiveTab('tools')} />
        ) : activeTab === 'business' && sessionToken ? (
          <BusinessTools inline token={sessionToken} userId={userId} onSheet={setParitySheet} onSettings={() => setActiveTab('tools')} onClose={() => setActiveTab('chats')} />
        ) : activeTab === 'communities' && sessionToken ? (
          <CommunitiesView inline token={sessionToken} revision={groupRevision} onClose={() => setActiveTab('chats')} onOpenGroup={(id) => openGroups(false, id)} />
        ) : activeTab === 'tools' ? (
          <ToolsView darkMode={darkMode} themePref={themePref} onChooseTheme={chooseTheme} onToggleTheme={toggleTheme} onLogout={() => { logout(); }} onNotifications={() => setNotificationsOpen(true)} onAccountSettings={(section) => setAccountSettingsOpen(section === 'privacy' || section === 'devices' ? section : 'account')} onAccounts={() => setAccountsOpen(true)} onAvatarStudio={() => setAvatarStudioOpen(true)} onGroups={() => openGroups()}
            onCommunities={() => setParitySheet('communities')} onBusinessTools={() => setParitySheet('business')} onStarred={() => setParitySheet('starred')}
            onBackup={() => setParitySheet('backup')} onStorage={() => setParitySheet('storage')} onSheet={setParitySheet} onBack={isMobile ? () => setActiveTab('chats') : undefined} />
        ) : null}
        {activeTab === 'chats' && !isMobile && <footer className="workspace-footer"><span /><span className="workspace-footer-right"><button onClick={toggleTheme} title={`Switch to ${darkMode ? 'light' : 'dark'} theme`}>{darkMode ? <Sun size={14} /> : <Moon size={14} />}{darkMode ? 'Light' : 'Dark'}</button><ChevronRight size={13} /></span></footer>}
      </div>
      {/* Settings is its own full screen on the phone (back arrow, no tab bar), like the business messenger. */}
      {isMobile && !chatOpenOnMobile && activeTab !== 'tools' && <MobileBottomNav activeTab={mobileActiveTab} onTabChange={setMobileActiveTab} unreadCount={unreadChats} missedCalls={activeTab === 'calls' ? 0 : missedCallsUnseen} />}
      {fatalError && <div className="status-toast"><Bell size={15} /><span>{fatalError}</span><button onClick={() => setFatalError('')}>Dismiss</button></div>}
      {notificationsOpen && <NotificationSettings onClose={() => setNotificationsOpen(false)} />}
      {accountSettingsOpen && <AccountSettings onAccounts={() => { setAccountSettingsOpen(false); setAccountsOpen(true); }} section={accountSettingsOpen === 'privacy' ? 'privacy' : 'account'} initialView={accountSettingsOpen === 'devices' ? 'devices' : null} onClose={() => setAccountSettingsOpen(false)}
        onOpenSheet={(id) => { setAccountSettingsOpen(false); setParitySheet(id); }} onAccountDeleted={() => { setAccountSettingsOpen(false); logout(); }} />}
      {accountsOpen && <AccountSwitcher busyId={switchingId} onSwitch={switchAccount} onRemove={removeAccountFromDevice} onAdd={() => { setAccountsOpen(false); setAuthOpen(true); }} onClose={() => setAccountsOpen(false)} />}
      {avatarStudioOpen && <AvatarStudio onClose={() => setAvatarStudioOpen(false)} />}
      {sessionToken && paritySheet === 'communities' && <CommunitiesView token={sessionToken} revision={groupRevision} onClose={() => setParitySheet(null)} onOpenGroup={(id) => { setParitySheet(null); openGroups(false, id); }} />}
      {sessionToken && paritySheet === 'verified' && <VerifiedPanel token={sessionToken} onClose={() => setParitySheet(null)} onOpenBusinessProfile={() => setParitySheet('businessprofile')} />}
      {sessionToken && paritySheet === 'businessprofile' && <BusinessTools token={sessionToken} userId={userId} initialSection="profile" onClose={() => setParitySheet(null)} />}
      {sessionToken && paritySheet === 'shortlink' && <BusinessTools token={sessionToken} userId={userId} initialSection="link" onClose={() => setParitySheet(null)} />}
      {sessionToken && paritySheet === 'business' && <BusinessTools token={sessionToken} userId={userId} onSheet={setParitySheet} onClose={() => setParitySheet(null)} />}
      {sessionToken && paritySheet === 'starred' && <StarredMessages token={sessionToken} userId={userId} onClose={() => setParitySheet(null)}
        onOpenChat={(id) => { setParitySheet(null); openChat({ id }); }} onOpenGroup={(id) => { setParitySheet(null); openGroups(false, id); }} />}
      {sessionToken && paritySheet === 'backup' && <BackupView token={sessionToken} onClose={() => setParitySheet(null)} />}
      {sessionToken && paritySheet === 'storage' && <StorageView onClose={() => setParitySheet(null)} />}
      {sessionToken && paritySheet === 'broadcasts' && <BroadcastLists token={sessionToken} onClose={() => setParitySheet(null)} />}
      {sessionToken && paritySheet === 'channels' && <Channels token={sessionToken} initialChannelId={channelToOpen} onClose={() => { setParitySheet(null); setChannelToOpen(''); }} />}
      {sessionToken && paritySheet === 'scheduled' && <ScheduledMessages token={sessionToken} userId={userId} onClose={() => setParitySheet(null)} />}
      {sessionToken && paritySheet === 'lists' && <ListsManager groups={groupRows} onClose={() => setParitySheet(null)} />}
      {sessionToken && (paritySheet === 'help' || paritySheet === 'support' || paritySheet === 'official') && <HelpCenter token={sessionToken} initialView={paritySheet} onClose={() => setParitySheet(null)} />}
      {sessionToken && paritySheet === 'invite' && <InviteFriend sessionToken={sessionToken} onClose={() => setParitySheet(null)} />}
      {sessionToken && paritySheet === 'calllinks' && <CallLinks token={sessionToken} onClose={() => setParitySheet(null)} />}
      {sessionToken && paritySheet === 'statusprivacy' && <StatusPrivacy token={sessionToken} onClose={() => setParitySheet(null)} />}
      {paritySheet === 'language' && <LanguageSettings onClose={() => setParitySheet(null)} />}
      {sessionToken && callLinkCode && <JoinCallLink token={sessionToken} code={callLinkCode} onClose={() => setCallLinkCode('')}
        onCall={(owner, mode) => { setCallLinkCode(''); initiateCall(owner.id, mode === 'video' ? 'video' : 'audio'); }} />}
      {sessionToken && inviteCode && <JoinGroupSheet code={inviteCode} token={sessionToken} onClose={() => setInviteCode('')} onJoined={(groupId) => { setInviteCode(''); openGroups(false, groupId); }} />}
      {sessionToken && <TwoStepReminder token={sessionToken} />}
      <AppLockGate />
      {groupsOpen && sessionToken && <GroupsView key={userId} token={sessionToken} userId={userId} client={client} revision={groupRevision} initialCreate={groupsCreate} initialGroupId={groupsInitialId} onStartGroupCall={initiateGroupCall} groupCalls={groupCalls} onJoinGroupCall={joinGroupCall} onMessagePerson={openPerson} onCallPerson={(person, mode) => { setGroupsOpen(false); initiateCall(person.id, mode); }} onClose={() => setGroupsOpen(false)} />}
      {statusViewerFor && sessionToken && <StatusQuickView key={statusViewerFor} token={sessionToken} userId={userId} ownerId={statusViewerFor} onClose={closeStatusViewer} />}
      {incomingShare && userId && sessionToken && (
        <ShareSheet
          share={incomingShare}
          groups={groupRows}
          userId={userId}
          sessionToken={sessionToken}
          onClose={closeShare}
          onDone={(targets) => {
            closeShare();
            // Like WhatsApp, sharing to one chat opens it.
            if (targets.length !== 1) return;
            if (targets[0].kind === 'group') openGroups(false, targets[0].id);
            else openChatRef.current?.(targets[0].id);
          }}
        />
      )}
      {permissionsOpen && userId && <PermissionsSheet onDone={() => setPermissionsOpen(false)} />}
      {restoreOffer && userId && !permissionsOpen && <RestoreBackupSheet token={sessionToken} userId={userId} info={restoreOffer} onDone={() => setRestoreOffer(null)} />}
      {authReady && (!userId || authOpen) && <UsernameGate onAuthenticated={acceptSession} onClose={userId ? () => setAuthOpen(false) : undefined} />}
      {call && callPeer && <CallOverlay
        key={call.id}
        call={call}
        peer={callPeer}
        client={client}
        sessionToken={sessionToken}
        signals={callSignals}
        onSignalHandled={(signalId) => setCallSignals((current) => current.filter((event) => event.signalId !== signalId))}
        onCallChange={setCall}
        onClose={handleCallEnd}
        onOpenChat={(id) => openChatRef.current?.(id)}
        onOpenGroup={(id) => openGroupRef.current?.(id)}
      />}
    </main>
  );
}
