# MeshChatX Android Remote — Implementation Plan

## Guiding Principle: Non-Destructive, Maximum Reuse

**This is an additive project.** The existing full Android app must remain fully functional. The "Remote" variant is a **Gradle product flavor** within the same `android/` project — not a separate directory. Both apps share the same codebase; flavor-specific code lives in `android/app/src/remote/` alongside the existing `main/` source set.

- **No breaking changes** to the existing ("full") build
- **Shared codebase** — JS bridge, WebView setup, permissions, notifications, layouts are all reused from `main/`
- **Same `applicationId`** (`com.meshchatx`) — users install one or the other, not both
- **Flavor-only differences** are isolated to `src/remote/java/` and `src/remote/res/`
- **One `android/` project, two APKs** — no duplicate maintenance

## Goal

Create a lightweight Android app ("MeshChatX Remote") that reuses the existing MeshChatX web frontend but connects to a **remote backend** running headlessly (e.g., on a Raspberry Pi 3B), instead of embedding the Python backend locally via Chaquopy.

## Why

The current Android app bundles the full Python runtime (~100+ MB APK) and runs its own backend. The Remote variant offers an alternative for users who already have a backend running elsewhere:
- Dramatically smaller APK (~5-10 MB vs ~100+ MB)
- Connect to a backend running 24/7 on a server/Pi (always-on mesh presence)
- Let any phone on the LAN connect without running Reticulum locally
- Does NOT replace the full app — users choose which fits their setup

## Backend Setup (Raspberry Pi 3B)

MeshChatX already supports this out of the box:

```bash
# Install on Pi (official script exists)
bash scripts/rpi/install_meshchatx.sh

# Run headless, accessible on network, with auth
meshchatx --headless --host 0.0.0.0 --auth
```

**Pi 3B Notes:**
- 1GB RAM is tight but viable — the codebase has bounded buffers and no heavy ML libs
- Python 3.11+ required — Raspberry Pi OS Bookworm ships 3.11
- `py3-none-any` wheels are architecture-independent, work on armv7l
- Some native deps (cryptography, numpy) may need compilation — increase swap to 1GB
- Docs already exist: `docs/meshchatx_on_raspberry_pi.md`
- systemd service template included for auto-start

---

## Android App Implementation

### Approach: Gradle Product Flavors (single `android/` project)

Use Android's [product flavors](https://developer.android.com/build/build-variants) to produce two APKs from one codebase. Shared code stays in `src/main/`, flavor-specific overrides go in `src/full/` and `src/remote/`.

### Step 1: Configure Gradle flavors

**File:** `android/app/build.gradle`

```groovy
flavorDimensions "mode"
productFlavors {
    full {
        dimension "mode"
        applicationId "com.meshchatx"
        // Chaquopy plugin applies only to this flavor
    }
    remote {
        dimension "mode"
        // Same applicationId — users install one or the other
    }
}
```

- The Chaquopy plugin and `python { }` block should be conditionally applied only for the `full` flavor (use `if (variant.flavorName == "full")` guards or move Chaquopy config into a `full`-only block)
- Build commands: `./gradlew assembleFullDebug` (current app), `./gradlew assembleRemoteDebug` (thin client)

### Step 2: Refactor `MainActivity` for flavor polymorphism

Move the **server connection strategy** behind an abstraction so each flavor provides its own implementation.

**`src/main/java/.../ServerConnectionStrategy.java`** (new interface):
```java
public interface ServerConnectionStrategy {
    String getServerUrl(Context context);
    void onBeforeWebViewLoad(AppCompatActivity activity);
    boolean requiresLocalBackend();
}
```

**`src/full/java/.../FullConnectionStrategy.java`** (current behavior):
```java
public class FullConnectionStrategy implements ServerConnectionStrategy {
    public String getServerUrl(Context ctx) { return "https://127.0.0.1:8000"; }
    public void onBeforeWebViewLoad(AppCompatActivity a) {
        // Start Chaquopy Python backend (existing startMeshChatServer() logic)
    }
    public boolean requiresLocalBackend() { return true; }
}
```

**`src/remote/java/.../RemoteConnectionStrategy.java`** (new):
```java
public class RemoteConnectionStrategy implements ServerConnectionStrategy {
    public String getServerUrl(Context ctx) {
        return ctx.getSharedPreferences("meshchatx", MODE_PRIVATE)
            .getString("remote_server_url", null);
    }
    public void onBeforeWebViewLoad(AppCompatActivity a) {
        // If no URL configured, launch ServerConfigActivity
    }
    public boolean requiresLocalBackend() { return false; }
}
```

**`src/main/java/.../MainActivity.java`** changes:
- Replace `private static final String SERVER_URL = "https://127.0.0.1:8000"` with `strategy.getServerUrl(this)`
- Replace `startMeshChatServer()` call with `strategy.onBeforeWebViewLoad(this)`
- Guard `MeshChatForegroundService` start/stop behind `strategy.requiresLocalBackend()`
- Guard `Python.start()` imports behind the `full` flavor (move to `FullConnectionStrategy`)
- Make `isAllowedWebViewNavigationUri()` accept the configured server host dynamically

This way `MainActivity` stays in `src/main/` and both flavors share all the WebView, JS bridge, permissions, and notification code.

### Step 3: Add server configuration screen (remote flavor only)

**`src/remote/java/.../ServerConfigActivity.java`** (new):
- Shows on first launch (or when no server URL is saved)
- Fields: **Server URL** (e.g., `https://192.168.1.50:8000`)
- Stores in `SharedPreferences` under key `"remote_server_url"`
- "Test Connection" button hits `GET /api/v1/config/get`
- "Change Server" accessible from the reconnection error screen

**`src/remote/res/layout/activity_server_config.xml`** (new):
- URL input, test button, save button

### Step 4: Keep the JS bridge (shared, with flavor guards)

The `MeshChatXAndroidBridge` stays in `src/main/` — all methods are shared. For BT/USB methods that only make sense in the `full` flavor, the bridge can check `requiresLocalBackend()` and return no-ops in the remote build. This avoids duplicating the bridge class.

| Method | Shared? | Remote behavior |
|--------|---------|-----------------|
| `saveDownload()` | Yes | Same |
| `exitApp()` | Yes | Same |
| `getPlatform()` | Yes | Returns "android" |
| `shareApk()` | Yes | Same |
| `hasBluetoothPermissions()` | Yes | Returns `false` (no local RNode) |
| `requestBluetoothPermissions()` | Yes | No-op |
| `hasUsbPermissions()` | Yes | Returns `false` |
| `isNativePcmAudioAvailable()` | Yes | Same (mic for voice calls) |
| `startTelephoneNativeAudio()` | Yes | Same (audio via WebSocket) |
| `showNotification()` | Yes | Same |
| All other notification methods | Yes | Same |

### Step 5: Handle SSL for remote connections

**Current:** `onReceivedSslError` blindly proceeds (fine for localhost self-signed cert).

**For remote:** The `onReceivedSslError` handler in `MainActivity` should check `strategy.requiresLocalBackend()`:
- If `true` (full flavor): proceed as before (localhost cert)
- If `false` (remote flavor): implement trust-on-first-use (TOFU) — show cert fingerprint, ask user to accept, store in SharedPreferences, reject if it changes later

### Step 6: Add offline/reconnection UX (remote flavor only)

**`src/remote/res/layout/overlay_reconnecting.xml`** (new):
- Lightweight overlay: "Reconnecting to server..." + spinner + "Change Server" button
- Shown when `onReceivedError` fires for the main frame in the remote flavor
- The frontend already handles WebSocket reconnection internally

---

## Directory Structure (after changes)

```
android/
  app/
    build.gradle                     ← add productFlavors { full, remote }
    src/
      main/                          ← shared code (unchanged files stay here)
        java/com/meshchatx/
          MainActivity.java          ← refactored to use ServerConnectionStrategy
          MeshChatXAndroidBridge.java ← shared, no changes
          ServerConnectionStrategy.java (new interface)
          ...all other existing files
        res/                         ← shared layouts, drawables, strings
      full/                          ← full flavor overrides (new directory)
        java/com/meshchatx/
          FullConnectionStrategy.java ← wraps existing Chaquopy startup logic
      remote/                        ← remote flavor overrides (new directory)
        java/com/meshchatx/
          RemoteConnectionStrategy.java
          ServerConfigActivity.java
        res/
          layout/activity_server_config.xml
          layout/overlay_reconnecting.xml
          values/strings.xml          ← app_name = "MeshChatX Remote"
```

---

## Build Commands

```bash
# Existing full app (unchanged behavior)
./gradlew assembleFullDebug
./gradlew assembleFullRelease

# New remote thin client
./gradlew assembleRemoteDebug
./gradlew assembleRemoteRelease
```

---

## Verification Plan

1. **Build both:** `./gradlew assembleFullDebug` (existing, must still work) + `./gradlew assembleRemoteDebug` (new, should be <10 MB)
2. **Config screen:** Launch remote APK → should show server URL input on first run
3. **Connection:** Enter Pi's IP → app should load the MeshChatX frontend
4. **Messaging:** Send and receive an LXMF message through the remote backend
5. **WebSocket:** Verify real-time updates (new messages appear without refresh)
6. **File download:** Download an attachment → should save to device Downloads
7. **Voice call:** Start an LXST call → native audio bridge should capture mic
8. **Notifications:** Receive a message while app is in background → Android notification should appear
9. **Reconnection:** Kill the Pi backend → app should show reconnection overlay → restart backend → app recovers
10. **SSL:** Test with self-signed cert → TOFU dialog should appear

---

## Risks

| Risk | Mitigation |
|------|------------|
| **Latency on voice calls** | Audio is streamed via WebSocket; LAN latency is <5ms, should be fine. Over internet/VPN may have quality issues. |
| **Backend version mismatch** | Not a risk — the frontend is served by the backend, so they're always in sync. |
| **Pi 3B resource limits** | 1GB RAM is sufficient for the backend; test with multiple concurrent clients. |
| **Self-signed cert UX** | TOFU flow handles this; document how to set up Let's Encrypt for advanced users. |
| **WebView feature gaps** | Some Electron features (file system access, native menus) won't be available — these already degrade gracefully. |
