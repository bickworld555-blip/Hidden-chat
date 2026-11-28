package io.github.bickworld555.hiddenchat;

import android.Manifest;
import android.app.AppOpsManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import androidx.core.app.NotificationManagerCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import com.getcapacitor.JSArray;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;

import io.github.bickworld555.hiddenchat.core.Json;
import io.github.bickworld555.hiddenchat.core.NativeBackground;
import io.github.bickworld555.hiddenchat.core.NativeBridge;
import io.github.bickworld555.hiddenchat.core.crypto.CryptoCore;
import io.github.bickworld555.hiddenchat.core.crypto.CryptoCores;
import java.util.HashMap;
import java.util.Map;

/**
 * Native side of the Hidden Messenger shell: runtime permissions, the background connection service,
 * channel notifications for direct and group messages, and the incoming-call notification with
 * Accept / Reject actions. The web app calls it through Capacitor as "HiddenNative".
 */
@CapacitorPlugin(
    name = "HiddenNative",
    permissions = {
        @Permission(alias = "notifications", strings = { Manifest.permission.POST_NOTIFICATIONS }),
        @Permission(alias = "microphone", strings = { Manifest.permission.RECORD_AUDIO }),
        @Permission(alias = "camera", strings = { Manifest.permission.CAMERA }),
        // Only Android 9 and older need this to save into Download/Hidden Messenger.
        @Permission(alias = "storage", strings = { Manifest.permission.WRITE_EXTERNAL_STORAGE }),
        // Asked only when a feature needs it: location for sharing it, Bluetooth to route call audio to a headset,
        // contacts when the person taps "Sync phone contacts" (DeviceContacts: only Hidden Messenger IDs found in
        // them leave the phone, never names or phone numbers). No phone number or SMS permission (No Email. No Number.).
        @Permission(alias = "location", strings = { Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION }),
        @Permission(alias = "contacts", strings = { Manifest.permission.READ_CONTACTS }),
        @Permission(alias = "bluetooth", strings = { Manifest.permission.BLUETOOTH_CONNECT })
    }
)
public class HiddenNativePlugin extends Plugin {
    static final String EXTRA_OPEN = Alerts.EXTRA_OPEN;
    static final String EXTRA_CALL_ID = Alerts.EXTRA_CALL_ID;
    static final String ACTION_ACCEPT = Alerts.ACTION_ACCEPT;

    private static HiddenNativePlugin instance;

    // Native video overlays (SurfaceViewRenderer over the WebView), one per live video call. UI-thread only.
    private final Map<String, io.github.bickworld555.hiddenchat.call.NativeCallVideoView> callVideoViews = new HashMap<>();

    @Override
    public void load() {
        instance = this;
        NotificationChannels.ensure(getContext());
        // The native call media engine (NativeCallBridge) hands its SDP/ICE and state back to the web app as events.
        NativeCallBridge.INSTANCE.setEmitter((event, data) -> {
            try {
                notifyListeners(event, JSObject.fromJSONObject(new JSONObject(Json.INSTANCE.stringify(data))), true);
            } catch (Exception ignored) {
                // The web app is gone or the payload would not serialize: the call event is simply not delivered.
            }
        });
        // The native (Compose) UI asks the web app to send messages through its audited E2E path (Step 5 interim).
        NativeUiBridge.INSTANCE.setEmitter((event, data) -> {
            try {
                notifyListeners(event, JSObject.fromJSONObject(new JSONObject(Json.INSTANCE.stringify(data))), true);
            } catch (Exception ignored) {
                // The web app is gone: the send request is dropped (the native UI's send needs the live WebView for now).
            }
        });
        // When native owns the one foreground socket (socket_owner, checklist item 1), every non-message frame it
        // receives is handed to the WebView, which still owns those features (calls, receipts, typing, reactions, …).
        NativeForegroundSocket.INSTANCE.setSink((frame) -> {
            try {
                notifyListeners("nativeRelayFrame", new JSObject().put("frame", frame), true);
            } catch (Exception ignored) {
                // The web app is gone: the frame is dropped (native owns the socket only while the native UI is up).
            }
        });
        // A page that (re)loads starts without a call: one still marked live belonged to the page that went away.
        getBridge().addWebViewListener(new com.getcapacitor.WebViewListener() {
            @Override
            public void onPageStarted(android.webkit.WebView webView) {
                MessagingService.endOrphanedCall(getContext(), "page reloaded");
            }
        });
        handleIntent(getActivity().getIntent());
    }

    @Override
    protected void handleOnDestroy() {
        // The WebView is going away; events must not be queued for a bridge that no longer exists.
        if (instance == this) instance = null;
        super.handleOnDestroy();
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void handleOnStop() {
        super.handleOnStop();
        // Only a ringing or ongoing call may show over the lock screen; leaving the app otherwise ends that.
        if (!AppActivity.wantsCallWindow()) setCallWindow(false);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String open = intent.getStringExtra(EXTRA_OPEN);
        if (open != null) {
            JSObject data = new JSObject();
            data.put("open", open);
            notifyListeners("notificationOpen", data, true);
            intent.removeExtra(EXTRA_OPEN);
        }
        String callBack = intent.getStringExtra(Alerts.EXTRA_CALL_BACK);
        if (callBack != null && !callBack.isEmpty()) {
            // "Call back" on a missed-call notification: the app places the call (retained until it listens).
            JSObject data = new JSObject();
            data.put("peerId", callBack);
            data.put("mode", "video".equals(intent.getStringExtra(Alerts.EXTRA_CALL_BACK_MODE)) ? "video" : "audio");
            notifyListeners("callBack", data, true);
            Alerts.clearMissedCalls(getContext(), callBack);
            intent.removeExtra(Alerts.EXTRA_CALL_BACK);
        }
        // A link opened from the website ("Open in the app"): an invite (hiddenmessenger://c#<token>), redeemed by the
        // web app, or someone's ID (hiddenmessenger://u/<number>), whose chat it opens. Retained until it listens.
        Uri link = intent.getData();
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && link != null && "hiddenmessenger".equals(link.getScheme())
                && ("c".equals(link.getHost()) || "u".equals(link.getHost()))) {
            JSObject data = new JSObject();
            data.put("url", link.toString());
            notifyListeners("connectLink", data, true);
            intent.setData(null);
        }
        if (SharedContent.isShare(intent)) {
            // Shared from another app's share sheet: the web app shows a chat picker. Retained until it listens.
            notifyListeners("shareReceived", SharedContent.read(getContext(), intent), true);
            intent.setAction(null);
        }
        if (ACTION_ACCEPT.equals(intent.getAction())) {
            TelecomCalls.answered();
            cancelCallNotification(getContext());
            JSObject extra = new JSObject();
            extra.put("cameraOff", intent.getBooleanExtra(IncomingCallActivity.EXTRA_CAMERA_OFF, false));
            emitCallAction("accept", intent.getStringExtra(EXTRA_CALL_ID), extra);
            intent.setAction(null);
        }
    }

    /** An XMPP wake-up push arrived (PushService): the app reconnects to collect what waits; false when it is not running. */
    static boolean emitXmppWake() {
        HiddenNativePlugin plugin = instance;
        if (plugin == null) return false;
        plugin.notifyListeners("xmppWake", new JSObject(), true);
        return true;
    }

    /** "reply" (with `text`) or "read" from a message notification; false when the app's screen is gone. */
    static boolean emitMessageAction(String action, String open, String text) {
        HiddenNativePlugin plugin = instance;
        if (plugin == null) return false;
        JSObject data = new JSObject();
        data.put("action", action);
        data.put("open", open);
        data.put("text", text);
        plugin.notifyListeners("messageAction", data, true);
        return true;
    }

    /** Notification actions taken while the app's screen was gone: { actions: [{ action, open, text }] }. */
    @PluginMethod
    public void takeMessageActions(PluginCall call) {
        JSObject result = new JSObject();
        try {
            result.put("actions", new JSArray(MessageActionReceiver.take(getContext()).toString()));
        } catch (JSONException broken) {
            result.put("actions", new JSArray());
        }
        call.resolve(result);
    }

    /**
     * The app's own background fetch has ended (src/App.jsx): the CPU may sleep again (FetchWake, P3); "offline-done"
     * or "quiet" also counts as a completed fetch for the hourly check (HeartbeatJob, P4).
     */
    /** Publishes this device's native keys and signed device list (NativeRegistration): the web app's key publishing on the native path. */
    @PluginMethod
    public void nativeRegister(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.crypto.CryptoCore core = CryptoCores.INSTANCE.current();
        if (core == null) { call.reject("native-core-missing"); return; }
        new Thread(() -> {
            try {
                io.github.bickworld555.hiddenchat.core.store.NativeStore store = io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
                NativeServer server = NativeServer.Companion.from(getContext());
                RelaySession session = RelaySession.read(getContext());
                String deviceId = RelaySession.deviceId(getContext());
                if (store == null || server == null || session == null || session.userId == null || deviceId == null) { call.reject("native-register-unavailable"); return; }
                io.github.bickworld555.hiddenchat.core.NativeRegistration.INSTANCE.register(core, store, session.userId, deviceId, server, System.currentTimeMillis());
                // Publish this device's notification preview key on the native path too, so a push can carry a sealed
                // preview opened without the WebView. No-op when this phone keeps no preview key (empty), idempotent.
                io.github.bickworld555.hiddenchat.core.NativeRegistration.INSTANCE.publishPreviewKey(core, store, session.userId, deviceId, PreviewKey.publicKey(getContext()), server);
                JSObject result = new JSObject();
                result.put("ok", true);
                call.resolve(result);
            } catch (Exception failed) {
                call.reject("native-register-failed");
            }
        }, "native-register").start();
    }

    /** Whether the native end-to-end path is active (flag on and the core installed): the web app then uses the bridge. */
    @PluginMethod
    public void nativeE2eActive(PluginCall call) {
        JSObject result = new JSObject();
        result.put("active", NativeFlag.active(getContext()) && CryptoCores.INSTANCE.current() != null);
        call.resolve(result);
    }

    /**
     * Every end-to-end crypto operation for the native app runs in the native core (NativeBridge): the web app's
     * protocol is bridged here so there is one identity and one ratchet per device, shared with background delivery.
     * Request { method, args }; reply { result } / { ok } / { error: <code> }. Rejected when the native path is not
     * installed (flag off), so the web app keeps its own protocol.
     */
    @PluginMethod
    public void crypto(PluginCall call) {
        CryptoCore core = CryptoCores.INSTANCE.current();
        if (core == null) {
            call.reject("native-core-missing");
            return;
        }
        String method = call.getString("method", "");
        JSObject argsObject = call.getObject("args");
        try {
            Object parsed = Json.INSTANCE.parse(argsObject == null ? "{}" : argsObject.toString());
            @SuppressWarnings("unchecked")
            Map<String, Object> args = (Map<String, Object>) (Map<?, ?>) Json.INSTANCE.map(parsed);
            @SuppressWarnings("unchecked")
            Map<String, Object> reply = (Map<String, Object>) (Map<?, ?>) NativeBridge.INSTANCE.call(core, method, args == null ? new HashMap<>() : args);
            call.resolve(JSObject.fromJSONObject(new JSONObject(Json.INSTANCE.stringify(reply))));
        } catch (Exception failed) {
            call.reject("bridge-failed");
        }
    }

    /**
     * What the native background fetch decrypted while the app had no screen: opened event JSON strings for the web
     * app to apply through its normal handler (like importInbox), taken once and cleared. Empty when the native path
     * is off or there is nothing.
     */
    @PluginMethod
    public void takeNativeInbox(PluginCall call) {
        JSObject result = new JSObject();
        JSArray events = new JSArray();
        io.github.bickworld555.hiddenchat.core.store.NativeStore store = io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store != null) {
            for (String sealed : new io.github.bickworld555.hiddenchat.core.NativeBackgroundInbox(store).takeAll()) {
                try {
                    events.put(SecureStore.open(sealed));
                } catch (Exception unreadable) {
                    // A record this phone can no longer open (Keystore key changed): dropped.
                }
            }
        }
        result.put("events", events);
        call.resolve(result);
    }

    /** This phone's notification preview public key (PreviewKey), for the web app to sign and publish. */
    @PluginMethod
    public void previewKey(PluginCall call) {
        JSObject result = new JSObject();
        result.put("key", PreviewKey.publicKey(getContext()));
        call.resolve(result);
    }

    /**
     * The picture of the chat list for the next cold start (LaunchSnapshot): { onShow: the plain chat list is on
     * show, allowed: a picture may be kept (no app lock) }.
     */
    @PluginMethod
    public void setLaunchSnapshot(PluginCall call) {
        LaunchSnapshot.setState(getContext(), Boolean.TRUE.equals(call.getBoolean("onShow", false)), Boolean.TRUE.equals(call.getBoolean("allowed", false)));
        call.resolve();
    }

    /** The live screen has drawn: the saved picture shown since the cold start goes away. */
    @PluginMethod
    public void launchReady(PluginCall call) {
        LaunchSnapshot.ready();
        call.resolve();
    }

    /** Before the web app opens its database: the one-time switch to a raw SQLCipher key (DatabaseKey). */
    @PluginMethod
    public void prepareDatabase(PluginCall call) {
        DatabaseKey.ensureRaw(getContext());
        call.resolve();
    }

    @PluginMethod
    public void backgroundFetchDone(PluginCall call) {
        String reason = call.getString("reason", "");
        FetchWake.finished(getContext(), "offline-done".equals(reason) || "quiet".equals(reason));
        call.resolve();
    }

    /**
     * P6: the app leaves the screen with messages in its outbox: they go out once there is a network, with the app
     * closed (UnsentMessagesJob). `pending: false`: the outbox is empty again, nothing to send.
     */
    @PluginMethod
    public void scheduleUnsent(PluginCall call) {
        if (Boolean.FALSE.equals(call.getBoolean("pending", true))) UnsentMessagesJob.cancel(getContext());
        else UnsentMessagesJob.schedule(getContext());
        call.resolve();
    }

    /** P5: Settings › Notifications › Always connected: { enabled } sets it (when given); returns { enabled }. */
    @PluginMethod
    public void alwaysConnected(PluginCall call) {
        Boolean enabled = call.getBoolean("enabled");
        if (enabled != null) {
            AlwaysConnected.set(getContext(), enabled);
            MessagingService.applyMode(getContext());
            if (!enabled && !MessagingService.isLegacy(getContext()) && !AppActivity.isAlive()) NativeRelay.stopUnlessLegacy();
        }
        JSObject result = new JSObject();
        result.put("enabled", AlwaysConnected.enabled(getContext()));
        call.resolve(result);
    }

    /** P7: how Android delivered this phone's pushes this week (PushStats). */
    @PluginMethod
    public void pushDiagnostics(PluginCall call) {
        try {
            call.resolve(JSObject.fromJSONObject(PushStats.snapshot(getContext())));
        } catch (JSONException broken) {
            call.resolve(new JSObject());
        }
    }

    /** Calls handled without the app's screen (CallEvents): { events: [{ callId, peerId, mode, status, direction, at }] }. */
    @PluginMethod
    public void takeCallEvents(PluginCall call) {
        JSObject result = new JSObject();
        try {
            result.put("events", new JSArray(CallEvents.take(getContext()).toString()));
        } catch (JSONException broken) {
            result.put("events", new JSArray());
        }
        call.resolve(result);
    }

    /** Returns false when no WebView is listening (the app's screen is gone). */
    static boolean emitCallAction(String action, String callId) {
        return emitCallAction(action, callId, null);
    }

    /** `extra`: e.g. { cameraOff } for an accept, { text } for a quick reply. */
    static boolean emitCallAction(String action, String callId, JSObject extra) {
        JSObject data = new JSObject();
        data.put("action", action);
        data.put("callId", callId);
        // When it was asked for: the event is kept until a call screen listens, and one kept from an earlier call must
        // not answer or end the next one (the web app drops old ones, CallOverlay).
        data.put("at", System.currentTimeMillis());
        if (extra != null) for (java.util.Iterator<String> keys = extra.keys(); keys.hasNext();) {
            String key = keys.next();
            data.put(key, extra.opt(key));
        }
        HiddenNativePlugin plugin = instance;
        if (plugin == null) return false;
        plugin.notifyListeners("callAction", data, true);
        return true;
    }

    static void cancelCallNotification(Context context) {
        Alerts.cancelIncomingCall(context);
    }

    private void setCallWindow(boolean visibleOverLock) {
        if (!(getActivity() instanceof AppActivity)) return;
        AppActivity activity = (AppActivity) getActivity();
        // Never drop the lock-screen window while a call still rings or is in progress.
        activity.runOnUiThread(() -> activity.applyCallWindow(visibleOverLock || AppActivity.wantsCallWindow()));
    }

    private boolean granted(String alias) {
        return getPermissionState(alias) == PermissionState.GRANTED;
    }

    private JSObject state() {
        Context context = getContext();
        JSObject result = new JSObject();
        result.put("notificationsEnabled", NotificationManagerCompat.from(context).areNotificationsEnabled());
        result.put("microphone", getPermissionState("microphone") == PermissionState.GRANTED);
        result.put("camera", getPermissionState("camera") == PermissionState.GRANTED);
        // "Approximate" is enough to share a location.
        result.put("location", getContext().checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED);
        result.put("sdk", Build.VERSION.SDK_INT);
        // Android 14+ lets only allowed apps show ringing calls full screen on the lock screen (off by default for
        // apps not installed from the Play Store).
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        result.put("fullScreenCalls", Build.VERSION.SDK_INT < 34 || (notifications != null && notifications.canUseFullScreenIntent()));
        result.put("pictureInPicture", pictureInPictureAllowed(context));
        // What can stop calls ringing while the app is closed (WakeSettings: the "Make calls ring" guide).
        result.put("batteryUnrestricted", WakeSettings.batteryUnrestricted(context));
        result.put("maker", WakeSettings.maker());
        result.put("autostartPage", WakeSettings.hasAutostartPage(context));
        result.put("sleepingPage", WakeSettings.hasSleepingPage(context));
        // Firebase push carries messages and calls (no always-on "Connected" service needed).
        result.put("push", PushRegistration.isActive(context));
        return result;
    }

    static boolean pictureInPictureAllowed(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        if (ops == null) return true;
        int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE, android.os.Process.myUid(), context.getPackageName())
            : ops.checkOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE, android.os.Process.myUid(), context.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT;
    }

    /** Opens the system page for "show calls full screen" (Android 14+) or picture-in-picture for this app. */
    @PluginMethod
    public void openCallSettings(PluginCall call) {
        String which = call.getString("which", "");
        Context context = getContext();
        if ("battery".equals(which) || "autostart".equals(which) || "sleeping".equals(which)) {
            WakeSettings.open(context, which);
            call.resolve();
            return;
        }
        Uri pkg = Uri.parse("package:" + context.getPackageName());
        Intent intent;
        if ("fullScreen".equals(which) && Build.VERSION.SDK_INT >= 34) intent = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg);
        else if ("pictureInPicture".equals(which)) intent = new Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS", pkg);
        else intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (android.content.ActivityNotFoundException missing) {
            context.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        call.resolve();
    }

    /**
     * How the phone is online, for Storage and data › Media auto-download: "wifi" (Wi-Fi or Ethernet), "mobile",
     * "roaming" (mobile data abroad) or "none". Needs only ACCESS_NETWORK_STATE (granted at install).
     */
    // Settings › Appearance › App icon: each icon is a launcher alias of AppActivity (AndroidManifest.xml).
    private static final String[][] APP_ICONS = { { "default", "MainActivity" }, { "midnight", "IconMidnight" }, { "teal", "IconTeal" } };

    private android.content.ComponentName iconComponent(String alias) {
        return new android.content.ComponentName(getContext().getPackageName(), AppActivity.class.getPackage().getName() + "." + alias);
    }

    /** The icon whose launcher entry is enabled ("default" when only the manifest's choice applies). */
    @PluginMethod
    public void getAppIcon(PluginCall call) {
        android.content.pm.PackageManager manager = getContext().getPackageManager();
        String current = "default";
        for (String[] icon : APP_ICONS) {
            int state = manager.getComponentEnabledSetting(iconComponent(icon[1]));
            if (state == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED && !"default".equals(icon[0])) current = icon[0];
        }
        JSObject result = new JSObject();
        result.put("id", current);
        call.resolve(result);
    }

    /** Switches the launcher icon: the chosen alias is enabled first, then the others disabled, so one always shows. */
    @PluginMethod
    public void setAppIcon(PluginCall call) {
        String id = call.getString("id", "default");
        String chosen = null;
        for (String[] icon : APP_ICONS) if (icon[0].equals(id)) chosen = icon[1];
        if (chosen == null) {
            call.reject("Unknown app icon.");
            return;
        }
        android.content.pm.PackageManager manager = getContext().getPackageManager();
        manager.setComponentEnabledSetting(iconComponent(chosen), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP);
        for (String[] icon : APP_ICONS) {
            if (icon[1].equals(chosen)) continue;
            manager.setComponentEnabledSetting(iconComponent(icon[1]), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP);
        }
        JSObject result = new JSObject();
        result.put("id", id);
        call.resolve(result);
    }

    /** Settings › Storage and data › Proxy: { supported, host, port } as saved on this phone. */
    @PluginMethod
    public void getProxy(PluginCall call) {
        JSObject result = new JSObject();
        result.put("supported", AppProxy.supported());
        result.put("host", AppProxy.host(getContext()));
        result.put("port", AppProxy.port(getContext()));
        call.resolve(result);
    }

    /** Saves and applies a proxy ({ host, port }), or removes it ({ host: "" }). The background connection picks it up when it reconnects. */
    @PluginMethod
    public void setProxy(PluginCall call) {
        String host = call.getString("host", "").trim();
        int port = call.getInt("port", 0);
        if (host.isEmpty()) {
            AppProxy.clear(getContext());
        } else if (!AppProxy.valid(host, port)) {
            call.reject("Enter a host name and a port between 1 and 65535.");
            return;
        } else if (!AppProxy.supported()) {
            call.reject("This phone's web view can't use a proxy. Update Android System WebView and try again.");
            return;
        } else {
            AppProxy.save(getContext(), host, port);
        }
        JSObject result = new JSObject();
        result.put("host", AppProxy.host(getContext()));
        result.put("port", AppProxy.port(getContext()));
        call.resolve(result);
    }

    /**
     * Media upload quality › Standard for videos: { path } (relative to the app's cache folder, written by the web
     * side) is re-encoded to { path, bytes } next to it. The input stays; the caller deletes both when done.
     */
    @PluginMethod
    public void compressVideo(PluginCall call) {
        String path = call.getString("path", "");
        java.io.File cache = getContext().getCacheDir();
        java.io.File input = new java.io.File(cache, path);
        try {
            if (path.isEmpty() || path.contains("..") || !input.getCanonicalPath().startsWith(cache.getCanonicalPath()) || !input.isFile()) {
                call.reject("No such video.");
                return;
            }
        } catch (java.io.IOException unreadable) {
            call.reject("No such video.");
            return;
        }
        java.io.File output = new java.io.File(input.getParentFile(), input.getName() + ".standard.mp4");
        VideoCompressor.compress(getContext(), input, output, call.getInt("shortSide", 720), call.getInt("bitrate", 2_000_000), new VideoCompressor.Done() {
            @Override
            public void ok(java.io.File file) {
                JSObject result = new JSObject();
                result.put("path", path + ".standard.mp4");
                result.put("bytes", file.length());
                call.resolve(result);
            }

            @Override
            public void fail(String reason) {
                call.reject(reason);
            }
        });
    }

    /**
     * Like compressVideo, for a video the user just picked (PickedFiles): the encoder reads its content:// URI
     * directly, so nothing is copied through the web view as base64. Rejects with "not-picked" when this phone does
     * not know the file (the web app then falls back to copying it).
     */
    @PluginMethod
    public void compressPickedVideo(PluginCall call) {
        String name = call.getString("name", "");
        long size = call.getLong("size", -1L);
        android.net.Uri uri = name.isEmpty() || size < 0 ? null : PickedFiles.find(name, size);
        if (uri == null) {
            call.reject("not-picked");
            return;
        }
        java.io.File folder = new java.io.File(getContext().getCacheDir(), "upload");
        if (!folder.isDirectory() && !folder.mkdirs()) {
            call.reject("not-picked");
            return;
        }
        String outputName = java.util.UUID.randomUUID() + ".standard.mp4";
        java.io.File output = new java.io.File(folder, outputName);
        // Media3 reads the picked content:// URI itself: no copy at all before the encoder starts.
        VideoCompressor.compress(getContext(), uri, output, call.getInt("shortSide", 720), call.getInt("bitrate", 2_000_000), new VideoCompressor.Done() {
            @Override
            public void ok(java.io.File file) {
                JSObject result = new JSObject();
                result.put("path", "upload/" + outputName);
                result.put("bytes", file.length());
                call.resolve(result);
            }

            @Override
            public void fail(String reason) {
                call.reject(reason);
            }
        });
    }

    // --- Sync phone contacts (DeviceContacts, src/deviceContacts.js) ---

    /** "granted", "denied" or "prompt" for reading the phone's contacts. */
    @PluginMethod
    public void contactsPermission(PluginCall call) {
        JSObject result = new JSObject();
        result.put("state", getPermissionState("contacts").toString().toLowerCase(java.util.Locale.ROOT));
        call.resolve(result);
    }

    /** Asks for READ_CONTACTS (the person tapped Sync), then answers like contactsPermission. */
    @PluginMethod
    public void requestContacts(PluginCall call) {
        if (getPermissionState("contacts") == PermissionState.GRANTED) { contactsPermission(call); return; }
        requestPermissionForAlias("contacts", call, "contactsAnswered");
    }

    @PermissionCallback
    private void contactsAnswered(PluginCall call) {
        contactsPermission(call);
    }

    /** The phone's contacts ({ contacts: [...] }, DeviceContacts.read), off the main thread; rejected without permission. */
    @PluginMethod
    public void readDeviceContacts(PluginCall call) {
        if (getPermissionState("contacts") != PermissionState.GRANTED) { call.reject("Contacts permission is off."); return; }
        Context context = getContext().getApplicationContext();
        new Thread(() -> {
            try {
                JSObject result = new JSObject();
                result.put("contacts", DeviceContacts.read(context));
                call.resolve(result);
            } catch (Exception failure) {
                call.reject(failure.getMessage() == null ? "Could not read contacts." : failure.getMessage());
            }
        }, "device-contacts").start();
    }

    // --- Over-the-air web updates (OtaUpdates, src/otaUpdates.js) ---

    /** Looks for a newer signed web bundle and prepares it for the next start (off the main thread). */
    @PluginMethod
    public void otaCheck(PluginCall call) {
        String origin = call.getString("origin", "");
        Context context = getContext().getApplicationContext();
        new Thread(() -> {
            try {
                JSObject result = new JSObject();
                result.put("result", OtaUpdates.check(context, origin));
                call.resolve(result);
            } catch (Exception failure) {
                call.reject(failure.getMessage() == null ? "Update check failed." : failure.getMessage());
            }
        }, "ota-check").start();
    }

    /** The web app started properly: an update on trial becomes the confirmed copy. */
    @PluginMethod
    public void otaReady(PluginCall call) {
        OtaUpdates.confirm(getContext());
        call.resolve(otaStatusObject());
    }

    @PluginMethod
    public void otaStatus(PluginCall call) {
        call.resolve(otaStatusObject());
    }

    private JSObject otaStatusObject() {
        try {
            return JSObject.fromJSONObject(OtaUpdates.status(getContext()));
        } catch (JSONException e) {
            return new JSObject();
        }
    }

    @PluginMethod
    public void networkState(PluginCall call) {
        JSObject result = new JSObject();
        String kind = "none";
        try {
            android.net.ConnectivityManager manager = (android.net.ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities caps = manager == null ? null : manager.getNetworkCapabilities(manager.getActiveNetwork());
            if (caps != null) {
                if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) kind = "wifi";
                else if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    kind = caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING) ? "mobile" : "roaming";
                } else kind = "wifi"; // VPN over an unknown link, Bluetooth tethering…: treated like Wi-Fi
            }
        } catch (RuntimeException unavailable) {
            kind = "unknown";
        }
        result.put("kind", kind);
        call.resolve(result);
    }

    @PluginMethod
    public void getState(PluginCall call) {
        call.resolve(state());
    }

    /** The app's theme: dark icons on the status and navigation bars for the light theme, light icons for dark. */
    @PluginMethod
    public void setSystemBarsTheme(PluginCall call) {
        boolean light = "light".equals(call.getString("theme", "dark"));
        getActivity().runOnUiThread(() -> {
            android.view.Window window = getActivity().getWindow();
            androidx.core.view.WindowInsetsControllerCompat controller =
                androidx.core.view.WindowCompat.getInsetsController(window, window.getDecorView());
            controller.setAppearanceLightStatusBars(light);
            controller.setAppearanceLightNavigationBars(light);
            call.resolve();
        });
    }

    @PluginMethod
    public void requestStartupPermissions(PluginCall call) {
        // Only the notification prompt (Android 13+), as WhatsApp asks on first launch; the rest come when used.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !granted("notifications")) {
            requestPermissionForAlias("notifications", call, "startupPermissionsDone");
        } else {
            call.resolve(state());
        }
    }

    @PermissionCallback
    private void startupPermissionsDone(PluginCall call) {
        call.resolve(state());
    }

    @PluginMethod
    public void startBackground(PluginCall call) {
        // With push the phone needs no always-on service; without it (yet) the "Connected" service keeps it reachable.
        MessagingService.applyMode(getContext());
        PushRegistration.ensure(getContext());
        call.resolve();
    }

    @PluginMethod
    public void stopBackground(PluginCall call) {
        MessagingService.stop(getContext());
        call.resolve();
    }

    /**
     * The signed-in account for the service's own connection (used once the app is swiped away), with the
     * muted chats and groups so a closed app stays as quiet as an open one. Called on sign-in and whenever
     * the app goes to the background.
     */
    @PluginMethod
    public void setSession(PluginCall call) {
        Set<String> mutedChats = new HashSet<>(stringList(call.getArray("mutedChats")));
        Set<String> mutedGroups = new HashSet<>(stringList(call.getArray("mutedGroups")));
        boolean saved = RelaySession.save(getContext(), call.getString("origin"), call.getString("token"), call.getString("userId"), mutedChats, mutedGroups,
            call.getString("messageSound", ""), call.getString("groupSound", ""), call.getString("ringtoneSound", ""));
        if (saved) {
            JSObject names = call.getObject("names");
            if (names != null) RelaySession.saveNames(getContext(), names.toString());
            JSArray locked = call.getArray("lockedChats");
            RelaySession.saveBackground(getContext(), call.getString("deviceId"), locked == null ? null : new HashSet<>(stringList(locked)));
            // P4: the hourly check (HeartbeatJob) while signed in.
            HeartbeatJob.schedule(getContext());
            PushRegistration.ensure(getContext());
        }
        JSObject result = new JSObject();
        result.put("saved", saved);
        call.resolve(result);
    }

    /** A call started or ended: while active the service keeps the microphone (and camera) working in the background. */
    @PluginMethod
    public void setCallActive(PluginCall call) {
        boolean active = Boolean.TRUE.equals(call.getBoolean("active", false));
        boolean video = Boolean.TRUE.equals(call.getBoolean("video", false));
        MessagingService.setCall(getContext(), active, video, call.getString("name"));
        CallActionReceiver.activeCallId = active ? call.getString("callId") : null;
        // Voice calls start on the earpiece (or a headset), video calls on the loudspeaker.
        if (active) CallAudio.start(getContext(), video);
        else CallAudio.stop(getContext());
        JSObject result = new JSObject();
        result.put("speaker", CallAudio.isSpeaker());
        call.resolve(result);
    }

    /**
     * Seals a secret with the Android Keystore (SecureStore) — used by the web app to protect its local data key:
     * { value } → { sealed }. The Keystore key never leaves Android, so the sealed value is useless off the phone.
     */
    @PluginMethod
    public void sealSecret(PluginCall call) {
        try {
            JSObject result = new JSObject();
            result.put("sealed", SecureStore.seal(call.getString("value")));
            call.resolve(result);
        } catch (Exception broken) {
            call.reject("The Android Keystore is not available.");
        }
    }

    /** App lock and screen security state: { biometric: available|none|unsupported, secureScreen, transcription }. */
    @PluginMethod
    public void securityStatus(PluginCall call) {
        JSObject result = new JSObject();
        result.put("biometric", AppSecurity.status(getContext()));
        result.put("secureScreen", AppSecurity.secureScreen(getContext()));
        result.put("transcription", VoiceTranscriber.available(getContext()));
        call.resolve(result);
    }

    /** The phone's own unlock (fingerprint, face, or its PIN / pattern / password): { ok, error? }. */
    @PluginMethod
    public void authenticate(PluginCall call) {
        AppSecurity.authenticate(getActivity(), call.getString("title"), call.getString("subtitle"), (ok, error) -> {
            JSObject result = new JSObject();
            result.put("ok", ok);
            if (error != null) result.put("error", error);
            call.resolve(result);
        });
    }

    /** Screen security (FLAG_SECURE): no screenshots or recordings, blank in recent apps. */
    @PluginMethod
    public void setSecureScreen(PluginCall call) {
        boolean enabled = Boolean.TRUE.equals(call.getBoolean("enabled", false));
        AppSecurity.setSecureScreen(getActivity(), enabled);
        JSObject result = new JSObject();
        result.put("secureScreen", enabled);
        call.resolve(result);
    }

    /** Saves bytes made on the phone (a chat backup or export, base64) into Download/Hidden Messenger. */
    @PluginMethod
    public void saveBytes(PluginCall call) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && getPermissionState("storage") != PermissionState.GRANTED) {
            requestPermissionForAlias("storage", call, "saveBytesPermissionDone");
            return;
        }
        startSaveBytes(call);
    }

    @PermissionCallback
    private void saveBytesPermissionDone(PluginCall call) {
        if (getPermissionState("storage") == PermissionState.GRANTED) startSaveBytes(call);
        else call.reject("Allow storage access to save files.");
    }

    private void startSaveBytes(PluginCall call) {
        byte[] bytes;
        try {
            bytes = android.util.Base64.decode(call.getString("data", ""), android.util.Base64.DEFAULT);
        } catch (IllegalArgumentException broken) {
            call.reject("Nothing to save.");
            return;
        }
        MediaSaver.saveBytes(getContext(), bytes, call.getString("filename", "file"), call.getString("mimeType", ""), (saved) -> {
            JSObject result = new JSObject();
            result.put("saved", true);
            result.put("path", saved.path);
            call.resolve(result);
        }, call::reject);
    }

    /** A voice message transcript made on the phone (Android 13+): { text } or { error }. */
    @PluginMethod
    public void transcribeAudio(PluginCall call) {
        byte[] audio;
        try {
            audio = android.util.Base64.decode(call.getString("data", ""), android.util.Base64.DEFAULT);
        } catch (IllegalArgumentException broken) {
            call.reject("No audio.");
            return;
        }
        VoiceTranscriber.transcribe(getContext(), audio, call.getString("language"), (text, error, code) -> {
            JSObject result = new JSObject();
            if (text != null) result.put("text", text);
            // The offline speech model writes English, whatever language was spoken (WhisperEngine).
            if (text != null && VoiceTranscriber.ENGINE_WHISPER.equals(code)) result.put("textLanguage", WhisperEngine.OUTPUT_LANGUAGE);
            if (error != null) result.put("error", error);
            if (code != null) result.put("code", code);
            call.resolve(result);
        });
    }

    /** Asks the on-device speech service for a language pack: { language } → { started } or { error, code }. */
    @PluginMethod
    public void downloadSpeechLanguage(PluginCall call) {
        VoiceTranscriber.downloadLanguage(getContext(), call.getString("language", ""), (text, error, code) -> {
            JSObject result = new JSObject();
            result.put("started", text != null);
            if (error != null) result.put("error", error);
            if (code != null) result.put("code", code);
            call.resolve(result);
        });
    }

    // --- Voice message translation (Settings › Chats › Voice message translation) -----------------------------
    // Everything runs on the phone: on-device speech-to-text (Android's pack, or whisper.cpp), ML Kit translation and
    // an offline voice. Models are downloaded only by the methods named download*, which the person starts.

    private static String[] languagesOf(PluginCall call) {
        com.getcapacitor.JSArray list = call.getArray("languages");
        java.util.List<String> tags = new java.util.ArrayList<>();
        try {
            if (list != null) for (Object item : list.toList()) if (item instanceof String) tags.add((String) item);
        } catch (org.json.JSONException ignored) { }
        if (tags.isEmpty()) java.util.Collections.addAll(tags, "bn-BD", "en-US", "hi-IN", "ar-SA");
        return tags.toArray(new String[0]);
    }

    /** { languages? } → { whisper: { supported, installed, downloading, sizeBytes }, languages: { tag: { speech, translation, voice } } }. */
    @PluginMethod
    public void voiceLanguageStatus(PluginCall call) {
        VoiceLanguages.status(getContext(), languagesOf(call), call::resolve);
    }

    /** Downloads the offline speech model (190 MB); "whisperDownload" events report { received, total }. */
    @PluginMethod
    public void downloadWhisperModel(PluginCall call) {
        WhisperModels.download(getContext(), (received, total) -> {
            JSObject progress = new JSObject();
            progress.put("received", received);
            progress.put("total", total);
            notifyListeners("whisperDownload", progress);
        }, (ok, error) -> {
            JSObject result = new JSObject();
            result.put("ok", ok);
            if (error != null) result.put("error", error);
            call.resolve(result);
        });
    }

    @PluginMethod
    public void deleteWhisperModel(PluginCall call) {
        WhisperModels.delete(getContext());
        call.resolve();
    }

    private static JSObject reply(String text, String error, String code) {
        JSObject result = new JSObject();
        result.put("ok", text != null);
        if (error != null) result.put("error", error);
        if (code != null) result.put("code", code);
        return result;
    }

    @PluginMethod
    public void downloadTranslationModel(PluginCall call) {
        VoiceTranslator.download(call.getString("language", ""), (text, error, code) -> call.resolve(reply(text, error, code)));
    }

    @PluginMethod
    public void deleteTranslationModel(PluginCall call) {
        VoiceTranslator.delete(call.getString("language", ""), (text, error, code) -> call.resolve(reply(text, error, code)));
    }

    /** Opens Android's offline voice installer (for Hindi, Arabic… voices). */
    @PluginMethod
    public void openVoiceInstaller(PluginCall call) {
        JSObject result = new JSObject();
        result.put("opened", VoiceSpeaker.openInstaller(getContext()));
        call.resolve(result);
    }

    /** { audio (base64, decrypted), from, to } → { transcript?, translation?, engine?, error?, code? }. */
    @PluginMethod
    public void translateVoice(PluginCall call) {
        byte[] audio;
        try {
            audio = android.util.Base64.decode(call.getString("audio", ""), android.util.Base64.DEFAULT);
        } catch (IllegalArgumentException broken) {
            call.reject("No audio.");
            return;
        }
        VoiceLanguages.translate(getContext(), audio, call.getString("from", ""), call.getString("to", "en-US"), (transcript, translation, engine, error, code) -> {
            JSObject result = new JSObject();
            if (transcript != null) result.put("transcript", transcript);
            if (translation != null) result.put("translation", translation);
            if (engine != null) result.put("engine", engine);
            if (error != null) result.put("error", error);
            if (code != null) result.put("code", code);
            call.resolve(result);
        });
    }

    /** { text, language } → speaks it with an offline voice; resolves { ok, error?, code? } when it ends. */
    @PluginMethod
    public void speakText(PluginCall call) {
        VoiceSpeaker.speak(getContext(), call.getString("text", ""), call.getString("language", "en-US"), (ok, error, code) -> {
            JSObject result = new JSObject();
            result.put("ok", ok);
            if (error != null) result.put("error", error);
            if (code != null) result.put("code", code);
            call.resolve(result);
        });
    }

    @PluginMethod
    public void stopSpeaking(PluginCall call) {
        VoiceSpeaker.stop();
        call.resolve();
    }

    /** A translation lab run's report (TranslationLab, debug builds only). */
    interface LabReport {
        void done(JSObject report);
    }

    /**
     * The measurement lab, DEBUG BUILDS ONLY ("HM Lab"): { audio (base64), from, to, download?, speak? } → per-stage
     * timings, transcript, translation, voice, memory and network. Release builds don't contain it and refuse.
     */
    @PluginMethod
    public void translationLab(PluginCall call) {
        if ((getContext().getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) {
            call.reject("The translation lab is only in the lab build.", "unavailable");
            return;
        }
        byte[] audio;
        try {
            audio = android.util.Base64.decode(call.getString("audio", ""), android.util.Base64.DEFAULT);
        } catch (IllegalArgumentException broken) {
            call.reject("No audio.");
            return;
        }
        try {
            Class<?> lab = Class.forName("io.github.bickworld555.hiddenchat.TranslationLab");
            java.lang.reflect.Method run = lab.getDeclaredMethod("run", Context.class, byte[].class, String.class, String.class, boolean.class, boolean.class, LabReport.class);
            run.setAccessible(true);
            run.invoke(null, getContext(), audio, call.getString("from", ""), call.getString("to", "en-US"),
                Boolean.TRUE.equals(call.getBoolean("download", false)), Boolean.TRUE.equals(call.getBoolean("speak", false)), (LabReport) call::resolve);
        } catch (ReflectiveOperationException missing) {
            call.reject("The translation lab is not in this build.", "unavailable");
        }
    }

    /** Opens what sealSecret produced: { sealed } → { value }. */
    @PluginMethod
    public void openSecret(PluginCall call) {
        try {
            JSObject result = new JSObject();
            result.put("value", SecureStore.open(call.getString("sealed")));
            call.resolve(result);
        } catch (Exception broken) {
            call.reject("This secret cannot be opened on this phone (the Keystore key changed).");
        }
    }

    /** The web app's upload queue: { count, label, progress } — keeps a "Sending…" foreground service while count > 0. */
    @PluginMethod
    public void setUploads(PluginCall call) {
        UploadService.update(getContext(), call.getInt("count", 0), call.getString("label", ""), call.getInt("progress", 0));
        call.resolve();
    }

    /** The call ended in the app: clear every trace of it at once (see MessagingService.hardReset). */
    @PluginMethod
    public void endCall(PluginCall call) {
        Context context = getContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            MessagingService.hardReset(context, "ended in the app");
            setCallWindow(false);
            call.resolve();
        });
    }

    /** The web app's call is still live (sent every few seconds while it lasts). */
    @PluginMethod
    public void callHeartbeat(PluginCall call) {
        MessagingService.heartbeat();
        call.resolve();
    }

    /** Outgoing-call ringback on the call stream (earpiece by default for voice calls). Resolves { played }. */
    @PluginMethod
    public void startRingback(PluginCall call) {
        JSObject result = new JSObject();
        result.put("played", CallAudio.startRingback());
        call.resolve(result);
    }

    @PluginMethod
    public void stopRingback(PluginCall call) {
        CallAudio.stopRingback();
        call.resolve();
    }

    /** Video call: whether any camera is on. Both off → earpiece like a voice call; one back on → loudspeaker. */
    @PluginMethod
    public void setCallVideoShown(PluginCall call) {
        CallAudio.setVideoShown(getContext(), Boolean.TRUE.equals(call.getBoolean("shown", true)));
        JSObject result = new JSObject();
        result.put("speaker", CallAudio.isSpeaker());
        call.resolve(result);
    }

    /** The in-call speaker button: loudspeaker on/off (off = earpiece or headset). */
    @PluginMethod
    public void setSpeaker(PluginCall call) {
        CallAudio.setSpeaker(getContext(), Boolean.TRUE.equals(call.getBoolean("on", false)));
        JSObject result = new JSObject();
        result.put("speaker", CallAudio.isSpeaker());
        call.resolve(result);
    }

    /**
     * A phone sound: `sound` is a SoundChoice ("default" or a URI from listSystemSounds); `ringtone` says which
     * default and which audio stream (ringtone for calls, notification sound otherwise).
     */
    @PluginMethod
    public void playSystemSound(PluginCall call) {
        String sound = SoundChoice.parse(call.getString("sound", SoundChoice.PHONE_DEFAULT));
        boolean played = SystemSounds.play(getContext(), call.getString("key", "default"), sound.isEmpty() ? SoundChoice.PHONE_DEFAULT : sound,
            Boolean.TRUE.equals(call.getBoolean("ringtone", false)), Boolean.TRUE.equals(call.getBoolean("loop", false)));
        JSObject result = new JSObject();
        result.put("played", played);
        call.resolve(result);
    }

    /** The phone's own ringtones (`ringtone`) or notification sounds, as { sounds: [{ uri, title }] }. */
    @PluginMethod
    public void listSystemSounds(PluginCall call) {
        boolean ringtone = Boolean.TRUE.equals(call.getBoolean("ringtone", false));
        // Plugin methods run on Capacitor's plugin thread, so the media query does not block the UI.
        JSArray sounds = new JSArray();
        for (SystemSounds.Sound sound : SystemSounds.list(getContext(), ringtone)) {
            JSObject item = new JSObject();
            item.put("uri", sound.uri);
            item.put("title", sound.title);
            sounds.put(item);
        }
        JSObject result = new JSObject();
        result.put("sounds", sounds);
        call.resolve(result);
    }

    @PluginMethod
    public void stopSystemSound(PluginCall call) {
        SystemSounds.stop(call.getString("key", "default"));
        call.resolve();
    }

    /** A chat was read: remove its notification (and its part of the icon badge); no tag clears every chat. */
    @PluginMethod
    public void clearMessageNotifications(PluginCall call) {
        String tag = call.getString("tag");
        if (tag == null || tag.isEmpty()) Alerts.cancelAllMessages(getContext());
        else Alerts.cancelMessage(getContext(), tag);
        // Reading someone's chat also clears their missed-call notification, like WhatsApp.
        if (tag != null && tag.startsWith("chat:")) Alerts.clearMissedCalls(getContext(), tag.substring(5));
        call.resolve();
    }

    /** Missed-call notifications: one person's ({ peerId }) or all of them (the Calls tab was opened). */
    @PluginMethod
    public void clearMissedCalls(PluginCall call) {
        String peerId = call.getString("peerId");
        if (peerId == null || peerId.isEmpty()) Alerts.clearAllMissedCalls(getContext());
        else Alerts.clearMissedCalls(getContext(), peerId);
        call.resolve();
    }

    /** Saves a file into Download/Hidden Messenger/<Images|Video|Audio|Documents>; progress arrives as "mediaSaveProgress". */
    @PluginMethod
    public void saveMedia(PluginCall call) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && getPermissionState("storage") != PermissionState.GRANTED) {
            requestPermissionForAlias("storage", call, "storagePermissionDone");
            return;
        }
        startSave(call);
    }

    @PermissionCallback
    private void storagePermissionDone(PluginCall call) {
        if (getPermissionState("storage") == PermissionState.GRANTED) startSave(call);
        else call.reject("Allow storage access to save files.");
    }

    private void startSave(PluginCall call) {
        String url = call.getString("url");
        String id = call.getString("id", "");
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            call.reject("Nothing to save.");
            return;
        }
        MediaSaver.save(getContext(), url, call.getString("filename", "file"), call.getString("mimeType", ""),
            (received, total) -> {
                JSObject progress = new JSObject();
                progress.put("id", id);
                progress.put("received", received);
                progress.put("total", total);
                notifyListeners("mediaSaveProgress", progress);
            },
            (result) -> {
                JSObject saved = new JSObject();
                saved.put("saved", true);
                saved.put("path", result.path);
                call.resolve(saved);
            },
            call::reject);
    }

    /**
     * Tapping a document: Android's "Open with" (Drive, a PDF reader, WPS…), like WhatsApp. Resolves { opened }, or
     * rejects with the reason (no app on the phone opens this type, or the download failed).
     */
    @PluginMethod
    public void openMedia(PluginCall call) {
        String url = call.getString("url");
        String data = call.getString("data");
        if (data == null && (url == null || !(url.startsWith("https://") || url.startsWith("http://")))) {
            call.reject("Nothing to open.");
            return;
        }
        String filename = call.getString("filename", "file");
        String mimeType = call.getString("mimeType", "");
        java.util.function.Consumer<java.io.File> open = (file) -> {
            android.app.Activity activity = getActivity();
            if (activity == null) {
                call.reject("Could not open the file.");
                return;
            }
            activity.runOnUiThread(() -> {
                try {
                    android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", file);
                    String type = mimeType == null || mimeType.isEmpty() ? activity.getContentResolver().getType(uri) : mimeType;
                    Intent view = new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, type == null || type.isEmpty() ? "*/*" : type)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    if (view.resolveActivity(activity.getPackageManager()) == null) {
                        call.reject("No app on this phone can open " + filename + ".");
                        return;
                    }
                    activity.startActivity(Intent.createChooser(view, "Open with").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                    JSObject result = new JSObject();
                    result.put("opened", true);
                    call.resolve(result);
                } catch (RuntimeException error) {
                    call.reject("Could not open the file.");
                }
            });
        };
        // End-to-end encrypted files arrive as bytes the app decrypted (data, base64); others are downloaded.
        if (data != null) {
            byte[] bytes;
            try {
                bytes = android.util.Base64.decode(data, android.util.Base64.DEFAULT);
            } catch (IllegalArgumentException error) {
                call.reject("Nothing to open.");
                return;
            }
            MediaSaver.writeForOpening(getContext(), bytes, filename, open, call::reject);
        } else {
            MediaSaver.downloadForOpening(getContext(), url, filename, open, call::reject);
        }
    }

    /** Nothing left to close on Back: leave the app running in the background, like WhatsApp. */
    @PluginMethod
    public void moveToBackground(PluginCall call) {
        if (getActivity() instanceof AppActivity) {
            AppActivity activity = (AppActivity) getActivity();
            activity.runOnUiThread(activity::leaveApp);
        } else if (getActivity() != null) {
            getActivity().runOnUiThread(() -> getActivity().moveTaskToBack(true));
        }
        call.resolve();
    }

    /** Back gesture/button: the web app closes its top screen; false when it is not listening yet. */
    static boolean emitBack() {
        HiddenNativePlugin plugin = instance;
        if (plugin == null || !plugin.hasListeners("backButton")) return false;
        plugin.notifyListeners("backButton", new JSObject());
        return true;
    }

    static void emitPictureInPicture(boolean active) {
        HiddenNativePlugin plugin = instance;
        if (plugin == null) return;
        JSObject data = new JSObject();
        data.put("active", active);
        plugin.notifyListeners("pictureInPicture", data, true);
    }

    /**
     * Explicit sign-out of an account (not the transient userId-null on startup): wipe this phone's native end-to-end
     * keys — identity, account key, prekeys, ratchet sessions — so nothing decryptable is left, and a later sign-in
     * re-registers a fresh identity (the cleared store resets NativeRegistration's "published" flags). Kept separate
     * from clearSession, which also runs before the session has loaded and must not destroy keys.
     */
    @PluginMethod
    public void wipeE2e(PluginCall call) {
        try {
            io.github.bickworld555.hiddenchat.core.store.NativeStore store = io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
            if (store != null) store.clear();
        } catch (Throwable ignored) { /* the goal is to leave nothing decryptable; a failure here is non-fatal */ }
        CryptoCores.INSTANCE.install(null);
        call.resolve();
    }

    /**
     * Turn the native end-to-end path on for this account (the server's rollout said it is eligible). Sets the gate
     * only; it takes effect on the next launch (AppActivity installs the native core when NativeFlag is active), so
     * the WebView path stays the live path for the rest of this session. Idempotent — naming the same account again
     * does nothing new. A forward-only migration: turning the rollout down later does not un-set an account already on.
     */
    @PluginMethod
    public void enableNativeE2e(PluginCall call) {
        String userId = call.getString("userId", "");
        if (userId == null || userId.isEmpty()) { call.reject("no-user"); return; }
        io.github.bickworld555.hiddenchat.core.NativeBackground.setEnabledForAccount(getContext(), userId);
        call.resolve();
    }

    // ---- Native WebRTC call media (NativeCallBridge). The web app runs the signaling + Telecom; this owns the media.
    // Reached only when the native path is on for this account; otherwise the WebView's own WebRTC stack is used. ----

    private boolean nativeCallsOff(PluginCall call) {
        if (NativeFlag.active(getContext())) return false;
        call.reject("native-calls-off");
        return true;
    }

    /** Outgoing call: build the native peer connection and make the offer (returned later as the callLocalDescription event). */
    @PluginMethod
    public void callStart(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        NativeCallBridge.INSTANCE.start(getContext(), callId, Boolean.TRUE.equals(call.getBoolean("video", false)));
        call.resolve();
    }

    /** Incoming call: apply the remote offer and answer it (returned as the callLocalDescription event). */
    @PluginMethod
    public void callAcceptOffer(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        String sdp = call.getString("sdp", "");
        if (callId == null || callId.isEmpty() || sdp == null || sdp.isEmpty()) { call.reject("bad-args"); return; }
        NativeCallBridge.INSTANCE.acceptOffer(getContext(), callId, Boolean.TRUE.equals(call.getBoolean("video", false)), sdp);
        call.resolve();
    }

    /** The other side answered our offer. */
    @PluginMethod
    public void callAcceptAnswer(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        String sdp = call.getString("sdp", "");
        if (callId == null || callId.isEmpty() || sdp == null || sdp.isEmpty()) { call.reject("bad-args"); return; }
        NativeCallBridge.INSTANCE.acceptAnswer(callId, sdp);
        call.resolve();
    }

    /** A remote ICE candidate from the other side. */
    @PluginMethod
    public void callRemoteIce(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        String candidate = call.getString("candidate", "");
        if (callId == null || callId.isEmpty() || candidate == null || candidate.isEmpty()) { call.reject("bad-args"); return; }
        Integer index = call.getInt("sdpMLineIndex", 0);
        NativeCallBridge.INSTANCE.remoteIce(callId, call.getString("sdpMid"), index == null ? 0 : index, candidate);
        call.resolve();
    }

    /** Mute or unmute the microphone. */
    @PluginMethod
    public void callMic(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        NativeCallBridge.INSTANCE.mic(callId, Boolean.TRUE.equals(call.getBoolean("enabled", true)));
        call.resolve();
    }

    /** End the call and release the native peer connection. */
    @PluginMethod
    public void callEnd(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        NativeCallBridge.INSTANCE.end(getContext(), callId);
        hideCallVideo(callId);
        call.resolve();
    }

    // Takes down a call's native video overlay (if any), on the UI thread. Safe to call for an audio call or twice.
    private void hideCallVideo(String callId) {
        if (callId == null) return;
        io.github.bickworld555.hiddenchat.call.NativeCall nativeCall = NativeCallBridge.INSTANCE.call(callId);
        if (nativeCall != null) nativeCall.setRemoteVideoSink(null);
        io.github.bickworld555.hiddenchat.call.NativeCallVideoView view;
        boolean none;
        synchronized (callVideoViews) { view = callVideoViews.remove(callId); none = callVideoViews.isEmpty(); }
        if (view == null) return;
        view.detach();
        // The last overlay is gone: give the WebView its opaque background back (it was made transparent to reveal the
        // native surface). Harmless if it was already opaque; the HTML stays opaque outside a native video call.
        final android.app.Activity activity = getActivity();
        if (none && activity != null) {
            activity.runOnUiThread(() -> {
                if (getBridge() != null && getBridge().getWebView() != null) {
                    getBridge().getWebView().setBackgroundColor(android.graphics.Color.WHITE);
                }
            });
        }
    }

    /** Show or hide the native video overlay (remote full-screen + local corner preview) over the WebView. */
    @PluginMethod
    public void callVideoShow(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        boolean show = Boolean.TRUE.equals(call.getBoolean("show", true));
        android.app.Activity activity = getActivity();
        if (!show || activity == null) { hideCallVideo(callId); call.resolve(); return; }
        io.github.bickworld555.hiddenchat.call.NativeCall nativeCall = NativeCallBridge.INSTANCE.call(callId);
        if (nativeCall == null) { call.reject("no-call"); return; }
        activity.runOnUiThread(() -> {
            io.github.bickworld555.hiddenchat.call.NativeCallVideoView existing;
            synchronized (callVideoViews) { existing = callVideoViews.get(callId); }
            if (existing != null) return; // already shown
            io.github.bickworld555.hiddenchat.call.NativeCallVideoView view =
                io.github.bickworld555.hiddenchat.call.NativeCallVideoView.Companion.attach(activity);
            synchronized (callVideoViews) { callVideoViews.put(callId, view); }
            nativeCall.setRemoteVideoSink(view.remoteSink()); // binds the remote track, now or when it arrives
            view.showLocal(nativeCall.localVideoTrack());
            // The native surface is behind the WebView; make the WebView transparent so the call screen's transparent
            // regions (gated .native-video-call CSS) reveal it. Harmless otherwise — the HTML stays opaque elsewhere.
            if (getBridge() != null && getBridge().getWebView() != null) {
                getBridge().getWebView().setBackgroundColor(android.graphics.Color.TRANSPARENT);
            }
        });
        call.resolve();
    }

    /** Front/back camera flip for a native video call; mirrors the self preview for the front camera only. */
    @PluginMethod
    public void callSwitchCamera(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        NativeCallBridge.INSTANCE.switchCamera(callId, (isFront) -> {
            io.github.bickworld555.hiddenchat.call.NativeCallVideoView view;
            synchronized (callVideoViews) { view = callVideoViews.get(callId); }
            if (view != null) view.setLocalMirror(Boolean.TRUE.equals(isFront));
            return kotlin.Unit.INSTANCE;
        });
        call.resolve();
    }

    /** Turn the local camera off/on (the camera button) without renegotiating. */
    @PluginMethod
    public void callCamera(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        NativeCallBridge.INSTANCE.setCamera(callId, Boolean.TRUE.equals(call.getBoolean("enabled", true)));
        call.resolve();
    }

    /** Flash/torch toggle for a native video call (best-effort; usually the back camera only). */
    @PluginMethod
    public void callTorch(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        boolean applied = NativeCallBridge.INSTANCE.setTorch(callId, Boolean.TRUE.equals(call.getBoolean("on", false)));
        call.resolve(new JSObject().put("applied", applied));
    }

    /** Voice → video upgrade: publish a camera track on the existing native call (JS then renegotiates). */
    @PluginMethod
    public void callAddVideo(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        NativeCallBridge.INSTANCE.addVideo(callId);
        call.resolve();
    }

    /** A later offer on the same connection: ICE restart (network switch) or a voice→video upgrade's new m-line. */
    @PluginMethod
    public void callRenegotiate(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        NativeCallBridge.INSTANCE.renegotiate(callId, Boolean.TRUE.equals(call.getBoolean("iceRestart", false)));
        call.resolve();
    }

    /** Glare: roll back our just-made local offer so the other side's crossing offer can be applied. */
    @PluginMethod
    public void callRollback(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        NativeCallBridge.INSTANCE.rollback(callId);
        call.resolve();
    }

    /** A WebRTC stats snapshot for the call-quality monitor / telemetry (flattened rows). */
    @PluginMethod
    public void callStats(PluginCall call) {
        if (nativeCallsOff(call)) return;
        String callId = call.getString("callId", "");
        if (callId == null || callId.isEmpty()) { call.reject("no-call"); return; }
        NativeCallBridge.INSTANCE.stats(callId, (rows) -> {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (Object row : rows) {
                try { arr.put(new org.json.JSONObject((java.util.Map) row)); } catch (Exception ignored) { /* skip a bad row */ }
            }
            call.resolve(new JSObject().put("stats", arr));
            return kotlin.Unit.INSTANCE;
        });
    }

    /**
     * Step 5 data seam: the web app mirrors its chat list into the native store so the native (Compose) UI can show
     * real conversations. A lightweight projection (id, name, preview, time, unread); the chat data stays owned by the
     * web app. Not gated by the call/E2E flags — it is local display data, and does nothing if there is no native store.
     */
    @PluginMethod
    public void saveNativeChats(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.resolve(); return; }
        JSArray arr = call.getArray("chats");
        java.util.List<io.github.bickworld555.hiddenchat.core.store.ChatRecord> rows = new java.util.ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                try {
                    org.json.JSONObject o = arr.getJSONObject(i);
                    String id = o.optString("id", "");
                    if (id.isEmpty()) continue;
                    rows.add(new io.github.bickworld555.hiddenchat.core.store.ChatRecord(
                        id, o.optString("name", ""), o.optString("preview", ""), o.optString("time", ""), o.optInt("unread", 0), o.optString("avatar", "")));
                } catch (org.json.JSONException ignored) { /* skip a malformed row */ }
            }
        }
        store.saveChats(rows);
        call.resolve();
    }

    /** Step 5: mirror the people (chats + known contacts) the native new-chat picker shows. */
    @PluginMethod
    public void saveNativeContacts(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.resolve(); return; }
        JSArray arr = call.getArray("contacts");
        java.util.List<io.github.bickworld555.hiddenchat.core.store.ContactRecord> rows = new java.util.ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                try {
                    org.json.JSONObject o = arr.getJSONObject(i);
                    String id = o.optString("id", "");
                    if (id.isEmpty()) continue;
                    rows.add(new io.github.bickworld555.hiddenchat.core.store.ContactRecord(id, o.optString("name", ""), o.optString("avatar", "")));
                } catch (org.json.JSONException ignored) { /* skip a malformed row */ }
            }
        }
        store.saveContacts(rows);
        call.resolve();
    }

    /** Calls tab: mirror the engine's call log (an array) into the native store so the native Calls screen can show it. */
    @PluginMethod
    public void saveNativeCallLogs(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.resolve(); return; }
        JSArray arr = call.getArray("logs");
        store.saveCallLogs(arr != null ? arr.toString() : "[]");
        call.resolve();
    }

    /** Calls tab: mirror the engine's favourites (an array of {id,name,avatar}) into the native store. */
    @PluginMethod
    public void saveNativeFavourites(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.resolve(); return; }
        JSArray arr = call.getArray("favourites");
        store.saveFavourites(arr != null ? arr.toString() : "[]");
        call.resolve();
    }

    /** Calls tab: the web consumes a favourite toggle the native Calls screen asked for (NativeUiBridge.requestFavourite). */
    @PluginMethod
    public void takePendingFavourite(PluginCall call) {
        String id = io.github.bickworld555.hiddenchat.NativeUiBridge.INSTANCE.takePendingFavourite();
        JSObject ret = new JSObject();
        ret.put("chatId", id == null ? "" : id);
        call.resolve(ret);
    }

    /** Step 5 data seam: mirror one chat's recent messages into the native store for the native conversation screen. */
    @PluginMethod
    public void saveNativeMessages(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.resolve(); return; }
        String chatId = call.getString("chatId", "");
        if (chatId == null || chatId.isEmpty()) { call.reject("no-chat"); return; }
        JSArray arr = call.getArray("messages");
        java.util.List<io.github.bickworld555.hiddenchat.core.store.MessageRecord> rows = new java.util.ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                try {
                    org.json.JSONObject o = arr.getJSONObject(i);
                    String mid = o.optString("id", "");
                    if (mid.isEmpty()) continue;
                    rows.add(mirrorMessageRecord(mid, o));
                } catch (org.json.JSONException ignored) { /* skip a malformed row */ }
            }
        }
        store.saveMessages(chatId, rows);
        call.resolve();
    }

    /** One mirrored message row from the WebView projection (App.jsx nativeMessageProjection). Carries the disappearing
     *  `expiresAt` (ms; 0 = never) so a swept message re-mirrored on relaunch keeps its expiry, and the item-5 media
     *  preview (kind + thumb/poster data URL + length) so the native bubble shows the real photo/video preview. */
    private static io.github.bickworld555.hiddenchat.core.store.MessageRecord mirrorMessageRecord(String mid, org.json.JSONObject o) {
        return new io.github.bickworld555.hiddenchat.core.store.MessageRecord(
            mid, o.optBoolean("mine", false), o.optString("text", ""), o.optString("time", ""), o.optLong("ts", 0L),
            "", "", "", java.util.Collections.<kotlin.Pair<String, String>>emptyList(), false, false, false,
            o.optLong("expiresAt", 0L), "",
            o.optString("mediaKind", ""), o.optString("mediaPreview", ""), o.optInt("mediaDuration", 0), o.optString("mediaSource", ""),
            o.optString("caption", ""), o.optString("albumId", ""), o.optInt("albumIndex", 0), o.optInt("albumCount", 0));
    }

    /** Step 5 read independence: mirror many chats' messages at once ({ chatId: [ {id,mine,text,time,ts} ] }). */
    @PluginMethod
    public void saveNativeMessagesBatch(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.resolve(); return; }
        JSObject batch = call.getObject("batch");
        if (batch == null) { call.resolve(); return; }
        java.util.Iterator<String> keys = batch.keys();
        while (keys.hasNext()) {
            String chatId = keys.next();
            if (chatId == null || chatId.isEmpty()) continue;
            org.json.JSONArray arr = batch.optJSONArray(chatId);
            if (arr == null) continue;
            java.util.List<io.github.bickworld555.hiddenchat.core.store.MessageRecord> rows = new java.util.ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                try {
                    org.json.JSONObject o = arr.getJSONObject(i);
                    String mid = o.optString("id", "");
                    if (mid.isEmpty()) continue;
                    rows.add(mirrorMessageRecord(mid, o));
                } catch (org.json.JSONException ignored) { /* skip a malformed row */ }
            }
            store.saveMessages(chatId, rows);
        }
        call.resolve();
    }

    // --- checklist item 2: authoritative full-message store (the WebView's messageStore backend) ----------------------
    // `json` crosses the bridge as an opaque string (the serialized message), never re-parsed here, so native round-trips
    // the exact bytes and stays decoupled from the message shape. Dual-write: the WebView also writes sqliteMessageDb.

    /** Applies one messageStore diff to the native authoritative store: { puts:[{chat,id,ts,json}], deletes:[id], clearChats:[chat] }. */
    @PluginMethod
    public void applyFullMessages(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.reject("no-store"); return; }
        java.util.List<io.github.bickworld555.hiddenchat.core.store.FullMessage> puts = new java.util.ArrayList<>();
        JSArray putArr = call.getArray("puts");
        if (putArr != null) {
            for (int i = 0; i < putArr.length(); i++) {
                try {
                    org.json.JSONObject o = putArr.getJSONObject(i);
                    String chat = o.optString("chat", "");
                    String mid = o.optString("id", "");
                    String json = o.optString("json", "");
                    if (chat.isEmpty() || mid.isEmpty() || json.isEmpty()) continue;
                    // `text` is the JS-computed searchable words for the FTS index ("" when nothing is searchable).
                    puts.add(new io.github.bickworld555.hiddenchat.core.store.FullMessage(chat, mid, o.optLong("ts", 0L), json, o.optString("text", "")));
                } catch (org.json.JSONException ignored) { /* skip a malformed row */ }
            }
        }
        java.util.List<String> deletes = new java.util.ArrayList<>();
        JSArray delArr = call.getArray("deletes");
        if (delArr != null) {
            for (int i = 0; i < delArr.length(); i++) { String id = delArr.optString(i, ""); if (!id.isEmpty()) deletes.add(id); }
        }
        java.util.List<String> clears = new java.util.ArrayList<>();
        JSArray clearArr = call.getArray("clearChats");
        if (clearArr != null) {
            for (int i = 0; i < clearArr.length(); i++) { String c = clearArr.optString(i, ""); if (!c.isEmpty()) clears.add(c); }
        }
        try {
            store.applyFullMessages(puts, deletes, clears);
            call.resolve();
        } catch (Exception failed) {
            // Reject so the WebView treats the message as not-yet-saved (it keeps it in memory, retries, does not ack).
            call.reject("apply-failed", failed);
        }
    }

    /** The newest `limit` messages of every chat: { messages: { chat: [json…] }, more: [chat…] } (oldest-first per chat). */
    @PluginMethod
    public void loadFullRecent(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.reject("no-store"); return; }
        int limit = call.getInt("limit", 500);
        kotlin.Pair<java.util.Map<String, java.util.List<String>>, java.util.Set<String>> res = store.fullMessagesRecent(limit);
        JSObject messages = new JSObject();
        for (java.util.Map.Entry<String, java.util.List<String>> e : res.getFirst().entrySet()) {
            JSArray arr = new JSArray();
            for (String json : e.getValue()) arr.put(json);
            messages.put(e.getKey(), arr);
        }
        JSArray more = new JSArray();
        for (String chat : res.getSecond()) more.put(chat);
        JSObject result = new JSObject();
        result.put("messages", messages);
        result.put("more", more);
        call.resolve(result);
    }

    /** Up to `limit` of one chat's messages older than `beforeTs` (ms): { messages: [json…], more: bool } (oldest-first). */
    @PluginMethod
    public void loadFullOlder(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.reject("no-store"); return; }
        String chat = call.getString("chat", "");
        if (chat == null || chat.isEmpty()) { call.reject("no-chat"); return; }
        long beforeTs = call.getLong("beforeTs", Long.MAX_VALUE);
        int limit = call.getInt("limit", 500);
        kotlin.Pair<java.util.List<String>, Boolean> res = store.fullMessagesOlder(chat, beforeTs, limit);
        JSArray arr = new JSArray();
        for (String json : res.getFirst()) arr.put(json);
        JSObject result = new JSObject();
        result.put("messages", arr);
        result.put("more", res.getSecond());
        call.resolve(result);
    }

    /** Every stored message for a full backup/migration dump: { chats: { chat: [json…] } } (oldest-first per chat). */
    @PluginMethod
    public void loadFullAll(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.reject("no-store"); return; }
        java.util.Map<String, java.util.List<String>> all = store.fullMessagesAll();
        JSObject chats = new JSObject();
        for (java.util.Map.Entry<String, java.util.List<String>> e : all.entrySet()) {
            JSArray arr = new JSArray();
            for (String json : e.getValue()) arr.put(json);
            chats.put(e.getKey(), arr);
        }
        JSObject result = new JSObject();
        result.put("chats", chats);
        call.resolve(result);
    }

    /** Item 4 disappearing (TEST HOOK, native-UI builds): force a message's expiry into the past so the filter/sweep
     * can be verified without waiting out the real 24h/7d/90d timers. Harmless (sets one column). */
    @PluginMethod
    public void debugExpireMessage(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        String id = call.getString("messageId", "");
        if (store != null && id != null && !id.isEmpty()) store.setExpiry(id, 1L);
        call.resolve();
    }

    /** Item 4 disappearing: run the expiry sweep now and report how many messages it removed. */
    @PluginMethod
    public void sweepExpiredMessages(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        JSObject result = new JSObject();
        result.put("swept", store != null ? store.sweepExpired() : 0);
        call.resolve(result);
    }

    /** How many messages the native authoritative store holds. */
    @PluginMethod
    public void countFullMessages(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.reject("no-store"); return; }
        JSObject result = new JSObject();
        result.put("count", store.fullMessageCount());
        call.resolve(result);
    }

    /** Full-text search over the native store: { query, limit } -> { results: [{ id, chat }] } newest-first (item 2). */
    @PluginMethod
    public void searchFullMessages(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.reject("no-store"); return; }
        String query = call.getString("query", "");
        int limit = call.getInt("limit", 200);
        java.util.List<kotlin.Pair<String, String>> hits = store.searchFullMessages(query, limit);
        JSArray results = new JSArray();
        for (kotlin.Pair<String, String> hit : hits) {
            JSObject row = new JSObject();
            row.put("id", hit.getFirst());
            row.put("chat", hit.getSecond());
            results.put(row);
        }
        JSObject result = new JSObject();
        result.put("results", results);
        call.resolve(result);
    }

    /** Backfills the native search index for already-stored messages: { entries: [{ id, text }] } -> { updated }. The
     *  WebView supplies each id's searchable text (native keeps json opaque); run once per account before native search. */
    @PluginMethod
    public void reindexFullMessagesSearch(PluginCall call) {
        io.github.bickworld555.hiddenchat.core.store.NativeStore store =
            io.github.bickworld555.hiddenchat.core.store.NativeStore.Companion.get(getContext());
        if (store == null) { call.reject("no-store"); return; }
        java.util.List<kotlin.Pair<String, String>> entries = new java.util.ArrayList<>();
        JSArray arr = call.getArray("entries");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                try {
                    org.json.JSONObject o = arr.getJSONObject(i);
                    String id = o.optString("id", "");
                    if (id.isEmpty()) continue;
                    entries.add(new kotlin.Pair<>(id, o.optString("text", "")));
                } catch (org.json.JSONException ignored) { /* skip a malformed row */ }
            }
        }
        try {
            int updated = store.reindexSearchText(entries);
            JSObject result = new JSObject();
            result.put("updated", updated);
            call.resolve(result);
        } catch (Exception failed) {
            call.reject("reindex-failed", failed);
        }
    }

    /**
     * The per-account rollout gate for native call media: the native path must be active for this account AND native
     * calls must be switched on for this install. Default OFF (separate from the E2E native flag), so an account on the
     * native E2E path does not silently get the still-unverified native call path — the WebView call stack runs until a
     * rollout (or a device test) turns native calls on with {@link #setNativeCallsRollout}.
     */
    @PluginMethod
    public void nativeCallsAllowed(PluginCall call) {
        boolean on = getContext().getSharedPreferences("hm_native_calls", Context.MODE_PRIVATE).getBoolean("enabled", false);
        call.resolve(new JSObject().put("allowed", NativeFlag.active(getContext()) && on));
    }

    /** Turn the native call path on/off for this install (a server rollout driver or a device test sets it). Default off. */
    @PluginMethod
    public void setNativeCallsRollout(PluginCall call) {
        boolean enabled = Boolean.TRUE.equals(call.getBoolean("enabled", false));
        getContext().getSharedPreferences("hm_native_calls", Context.MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply();
        call.resolve();
    }

    /**
     * The rollout gate for the native (Compose) UI — Step 5. Default OFF; when on, the app may open the native UI in
     * place of the WebView for this account. Separate from the call/E2E flags; the native UI is still incomplete
     * (e.g. sending), so it ships behind this switch until it is ready and verified.
     */
    /**
     * Phase 1 native onboarding: the web pulls a pending auth result the native AuthScreen handed over (durable so a
     * frozen WebView never loses it). Returns { raw } once (the exact /api/v1/auth/register|login body) then clears it,
     * or { raw: "" } when there is none. The web runs the audited acceptSession on it.
     */
    @PluginMethod
    public void takePendingAuth(PluginCall call) {
        String raw = NativeUiBridge.INSTANCE.takePendingAuth();
        call.resolve(new JSObject().put("raw", raw == null ? "" : raw));
    }

    /**
     * The web pulls a call the native conversation asked to start (durable so a frozen WebView never loses it). Returns
     * { peerId, mode } once then clears it, or { peerId: "" } when there is none. The web runs its normal initiateCall.
     */
    @PluginMethod
    public void takePendingUiCall(PluginCall call) {
        java.util.Map<String, Object> pending = NativeUiBridge.INSTANCE.takePendingCall();
        JSObject result = new JSObject();
        if (pending == null) {
            result.put("peerId", "");
        } else {
            Object peerId = pending.get("peerId");
            Object mode = pending.get("mode");
            result.put("peerId", peerId == null ? "" : peerId.toString());
            result.put("mode", mode == null ? "audio" : mode.toString());
        }
        call.resolve(result);
    }

    /**
     * The web pulls a sign-out the native Settings asked for (durable so a frozen WebView never loses it). Returns
     * { pending: true } once then clears it; the web then runs its audited logout for the current account.
     */
    @PluginMethod
    public void takePendingSignOut(PluginCall call) {
        boolean pending = NativeUiBridge.INSTANCE.takePendingSignOut();
        call.resolve(new JSObject().put("pending", pending));
    }

    /** The web pulls a pending native-UI tab switch (Calls/Updates/Tools) on becoming visible; returns it once. */
    @PluginMethod
    public void takePendingUiTab(PluginCall call) {
        String tab = NativeUiBridge.INSTANCE.takePendingTab();
        call.resolve(new JSObject().put("tab", tab == null ? "" : tab));
    }

    /** Whether the user is in a web tab handed off from the native home — the web app then does NOT cover with native. */
    @PluginMethod
    public void nativeWebTabMode(PluginCall call) {
        call.resolve(new JSObject().put("active", NativeUiBridge.INSTANCE.getWebTabMode()));
    }

    @PluginMethod
    public void nativeUiAllowed(PluginCall call) {
        // Native-first build: the Compose UI is ON by default. The send/receive path still bridges through the WebView's
        // audited E2E (nativeUiSend), so this does not touch the native crypto core (NativeFlag) or socket ownership,
        // which stay off until verified on two real devices. A rollout driver or device test can still set it false.
        boolean on = getContext().getSharedPreferences("hm_native_ui", Context.MODE_PRIVATE).getBoolean("enabled", true);
        call.resolve(new JSObject().put("allowed", on));
    }

    /** Turn the native UI on/off for this install (a rollout driver or a device test sets it). Default off. */
    @PluginMethod
    public void setNativeUiRollout(PluginCall call) {
        boolean enabled = Boolean.TRUE.equals(call.getBoolean("enabled", false));
        getContext().getSharedPreferences("hm_native_ui", Context.MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply();
        call.resolve();
    }

    /**
     * Whether this install lets native own the single foreground relay socket (checklist item 1): `on` is the
     * socket_owner sub-flag, `active` also requires the native E2E core (NativeFlag). Default OFF, separate from the
     * native-UI switch. This is a crypto path (native receive/decrypt/ack) — verify on two real devices before enabling.
     */
    @PluginMethod
    public void nativeSocketOwnerAllowed(PluginCall call) {
        boolean on = getContext().getSharedPreferences("hm_native_ui", Context.MODE_PRIVATE).getBoolean("socket_owner", false);
        call.resolve(new JSObject().put("on", on).put("active", NativeForegroundSocket.INSTANCE.owns(getContext())));
    }

    /** Turn native foreground-socket ownership on/off for this install (a device test sets it). Default off. */
    @PluginMethod
    public void setNativeSocketOwner(PluginCall call) {
        boolean on = Boolean.TRUE.equals(call.getBoolean("on", false));
        getContext().getSharedPreferences("hm_native_ui", Context.MODE_PRIVATE).edit().putBoolean("socket_owner", on).apply();
        call.resolve();
    }

    /** The WebView has suspended its own socket; native may now open the single online socket (handover step). */
    @PluginMethod
    public void webViewSocketReleased(PluginCall call) {
        android.util.Log.i("NFS", "webViewSocketReleased: WebView suspended, starting native socket");
        NativeForegroundSocket.INSTANCE.start(getContext());
        call.resolve();
    }

    /** Put a frame the (suspended) WebView produced onto the native-owned socket; `sent` says whether it went out. */
    @PluginMethod
    public void nativeRelaySend(PluginCall call) {
        String frame = call.getString("frame", "");
        boolean sent = frame != null && !frame.isEmpty() && NativeForegroundSocket.INSTANCE.sendRawFrame(frame);
        call.resolve(new JSObject().put("sent", sent));
    }

    /** Open the native (Compose) UI, only when the native-UI switch is on (so it can never appear unless enabled). */
    @PluginMethod
    public void openNativeUi(PluginCall call) {
        // Native-first build: default ON, matching nativeUiAllowed(). A rollout driver or device test can set it false.
        boolean on = getContext().getSharedPreferences("hm_native_ui", Context.MODE_PRIVATE).getBoolean("enabled", true);
        if (!on) { call.resolve(new JSObject().put("opened", false)); return; }
        Intent intent = new Intent(getContext(), io.github.bickworld555.hiddenchat.ui.NativeUiActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivity(intent);
        call.resolve(new JSObject().put("opened", true));
    }

    /** Signing out: forget the account and stop the background connection. */
    @PluginMethod
    public void clearSession(PluginCall call) {
        // The server forgets this phone's push token (needs the session, so before it is cleared).
        PushRegistration.unregister(getContext());
        RelaySession.clear(getContext());
        HeartbeatJob.cancel(getContext());
        UnsentMessagesJob.cancel(getContext());
        AlwaysConnected.set(getContext(), false);
        // Signed out: this account's chats must not stay in the share sheet or on the app icon.
        ShareShortcuts.clear(getContext());
        // Nor a picture of its chat list.
        LaunchSnapshot.delete(getContext());
        NativeRelay.stop();
        call.resolve();
    }

    /** A call rung by the service's connection while the app was closed, for the web app to answer. */
    @PluginMethod
    public void takePendingCall(PluginCall call) {
        JSONObject pending = NativeRelay.takePendingCall();
        JSObject result = new JSObject();
        if (pending != null) {
            try {
                result.put("pending", JSObject.fromJSONObject(pending));
            } catch (JSONException ignored) {
                // Nothing usable to hand over.
            }
        }
        call.resolve(result);
    }

    private static List<String> stringList(JSArray array) {
        List<String> values = new ArrayList<>();
        if (array == null) return values;
        for (int index = 0; index < array.length(); index += 1) {
            String value = array.optString(index, null);
            if (value != null && !value.isEmpty()) values.add(value);
        }
        return values;
    }

    /**
     * A message notification: `group` picks group or direct messages, `sound` (a SoundChoice) the channel and so
     * the sound it plays.
     */
    @PluginMethod
    public void notify(PluginCall call) {
        // `failure`: "Message not sent" on its own channel; otherwise a message on the channel for its sound.
        String channel = Boolean.TRUE.equals(call.getBoolean("failure", false)) ? NotificationChannels.FAILURES
            : NotificationChannels.messageChannel(getContext(), Boolean.TRUE.equals(call.getBoolean("group", false)),
                SoundChoice.parse(call.getString("sound", "")));
        String open = call.getString("open", "");
        String avatar = call.getString("avatar");
        if ((avatar == null || avatar.isEmpty()) && open.startsWith("chat:")) avatar = Avatars.pathFor(open.substring(5));
        boolean shown = Alerts.showMessage(getContext(), channel, call.getString("title", "Hidden Messenger"), call.getString("body", ""),
            call.getString("tag", channel), open, call.getInt("count", 0), call.getString("messageId"), call.getString("sender"), avatar);
        JSObject result = new JSObject();
        result.put("shown", shown);
        call.resolve(result);
    }

    /** Heads-up / full-screen incoming call with Accept and Reject; the ringtone repeats until it is handled. */
    @PluginMethod
    public void showIncomingCall(PluginCall call) {
        boolean shown = Alerts.showIncomingCall(getContext(), call.getString("callId", ""), call.getString("callerId", ""), call.getString("callerName", "Hidden Messenger"),
            "video".equals(call.getString("mode")), call.getString("ringtoneSound", ""), call.getString("callerAvatar"));
        if (shown) setCallWindow(true);
        JSObject result = new JSObject();
        result.put("shown", shown);
        call.resolve(result);
    }

    @PluginMethod
    public void cancelIncomingCall(PluginCall call) {
        // Still ringing when the caller hung up: Alerts turns it into a missed-call notification.
        if (Boolean.TRUE.equals(call.getBoolean("missed", false))) Alerts.missedCall(getContext());
        else cancelCallNotification(getContext());
        call.resolve();
    }

    /** Reads the next part of a file shared from another app (see SharedContent). */
    @PluginMethod
    public void readSharedChunk(PluginCall call) {
        Integer index = call.getInt("index");
        Double offset = call.getDouble("offset", 0.0);
        if (index == null) {
            call.reject("Give the shared file's index.");
            return;
        }
        try {
            call.resolve(SharedContent.readChunk(getContext(), index, offset == null ? 0 : offset.longValue()));
        } catch (java.io.IOException | RuntimeException failure) {
            call.reject(failure.getMessage() != null ? failure.getMessage() : "The shared file could not be read.");
        }
    }

    /** Recent chats for the share sheet's top row: [{ kind, id, name, initials, color, avatar }]. */
    @PluginMethod
    public void setShareTargets(PluginCall call) {
        JSArray targets = call.getArray("targets", new JSArray());
        JSObject result = new JSObject();
        result.put("published", ShareShortcuts.publish(getContext(), targets));
        call.resolve(result);
    }

    /** The share was sent or dismissed: release the shared files. */
    @PluginMethod
    public void clearShare(PluginCall call) {
        SharedContent.clear();
        call.resolve();
    }

    /**
     * Opens a link in the app that handles it (YouTube, Facebook, the browser…). It opens on top of Hidden Messenger,
     * so Back returns here.
     */
    /** Link preview on the sender's phone: the page's HTML (src/linkPreviewSender.js parses it). */
    @PluginMethod
    public void fetchPage(PluginCall call) {
        LinkFetcher.fetchPage(call.getString("url"), (text, finalUrl, type) -> {
            JSObject result = new JSObject();
            result.put("html", text);
            result.put("url", finalUrl);
            result.put("contentType", type);
            call.resolve(result);
        }, call::reject);
    }

    /** The preview's image, fetched by the phone (base64), to become a small thumbnail inside the message. */
    @PluginMethod
    public void fetchImage(PluginCall call) {
        LinkFetcher.fetchImage(call.getString("url"), (data, finalUrl, type) -> {
            JSObject result = new JSObject();
            result.put("data", data);
            result.put("contentType", type);
            call.resolve(result);
        }, call::reject);
    }

    /** Invite to Hidden Messenger: opens the phone's SMS app to this number with the text filled in; the person sends it. */
    @PluginMethod
    public void inviteSms(PluginCall call) {
        String phone = call.getString("phone", "").replaceAll("[^0-9+]", "");
        String text = call.getString("text", "");
        if (phone.isEmpty() || getActivity() == null) { call.reject("No phone number."); return; }
        Intent sms = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + phone)).putExtra("sms_body", text);
        getActivity().runOnUiThread(() -> {
            try {
                getActivity().startActivity(sms);
                call.resolve();
            } catch (android.content.ActivityNotFoundException none) {
                call.reject("No messaging app on this phone.");
            }
        });
    }

    /** The system share sheet with plain text (an ID, a link): the WebView has no navigator.share. */
    @PluginMethod
    public void shareText(PluginCall call) {
        String text = call.getString("text", "");
        String title = call.getString("title", "");
        if (text.isEmpty() || getActivity() == null) { call.reject("Nothing to share."); return; }
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        if (!title.isEmpty()) send.putExtra(Intent.EXTRA_SUBJECT, title);
        Intent chooser = Intent.createChooser(send, title.isEmpty() ? null : title);
        getActivity().runOnUiThread(() -> {
            try {
                getActivity().startActivity(chooser);
                call.resolve();
            } catch (android.content.ActivityNotFoundException none) {
                call.reject("No app on this phone can share text.");
            }
        });
    }

    @PluginMethod
    public void openExternal(PluginCall call) {
        String url = call.getString("url", "");
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            call.reject("Only web links can be opened.");
            return;
        }
        if (getActivity() == null) {
            call.reject("The app is not on screen.");
            return;
        }
        Intent view = new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE);
        getActivity().runOnUiThread(() -> {
            try {
                getActivity().startActivity(view);
                call.resolve();
            } catch (android.content.ActivityNotFoundException none) {
                call.reject("No app on this phone can open this link.");
            }
        });
    }

    /** The app shows an incoming call ringing (true) or it stopped ringing (false). */
    @PluginMethod
    public void setCallRinging(PluginCall call) {
        Alerts.setAppRinging(Boolean.TRUE.equals(call.getBoolean("ringing", false)));
        call.resolve();
    }

    /** Called by the web app once a call is no longer ringing or has ended. */
    @PluginMethod
    public void endCallWindow(PluginCall call) {
        setCallWindow(false);
        call.resolve();
    }
}
