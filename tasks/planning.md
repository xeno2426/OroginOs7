# Planning & Technical Design — Lumen Home

## 1. Module Design

The project uses a **single `:app` Gradle module** partitioned into strict logical packages with acyclic dependencies.

```mermaid
flowchart TD
    APP["app shell (App, MainSettings, Setup)"]
    L["launcher/ (Phases 1-2)"]
    W["widgets/ (Phase 3)"]
    I["island/ (Phase 4)"]
    CC["controlcenter/ (Phase 5)"]
    WP["wallpaper/ (Phase 6)"]

    UI["core/ui"]
    GL["core/glass"]
    MI["core/miui"]
    PR["core/prefs"]
    DI["core/diag"]
    CO["core/concurrent"]

    APP --> L & I & CC & WP & MI & DI
    L --> UI & GL & PR & DI & CO & MI
    L --> W
    W --> UI & GL & PR & CO
    W -. "optional media state interface" .-> I
    I --> UI & GL & PR & DI & CO & MI
    CC --> UI & GL & PR & DI & CO & MI
    WP --> GL & PR & DI & CO
    GL --> CO & PR
    MI --> PR & DI
```

### Package Responsibilities

| Package | Phase | Responsibility | Key Components |
|---|---|---|---|
| `core/concurrent` | 0 | Bounded worker pools (`io`, `icon`, `blur`) and main-thread `Handler` dispatch with generation/cancel tokens | `AppExecutors`, `MainDispatch` |
| `core/diag` | 0 | Crash capture (synchronous `commit()`), crash-loop tracking, in-app log viewer + `FileProvider` share, FPS/PSS overlay | `CrashHandler`, `CrashLoopGuard`, `CrashLogActivity`, `PerfOverlayView` |
| `core/prefs` | 0 | Versioned `SharedPreferences` keys and atomic temp-file-rename JSON storage | `PrefsStore`, `AtomicJsonStore` |
| `core/ui` | 0–1 | Design tokens, `SpringAnimation` presets, cutout/insets utilities, original vector/Canvas helpers | `Tokens`, `SpringPresets`, `InsetsHelper` |
| `core/miui` | 0–1, 4+ | MIUI 12 detection, permission probes, safe Settings `Intent` launchers, setup checklist screen (Phase 1: Autostart, Battery saver, gesture notice only; Phase 4+: add Overlay, Background pop-up, Notification access) | `MiuiDetector`, `PermissionStatus`, `MiuiIntents`, `MiuiSetupActivity` |
| `launcher` | 1–2 | `HOME` activity (Phase 2 draws copied/default wallpaper via shared crop mapping; Phase 6 switches to transparent window when live wallpaper is active), grid & dock layout, drag/drop, folders, app repository, LRU/disk icon cache, drawer, search, crash-loop recovery | `HomeActivity`, `WorkspaceView`, `DockView`, `AppDrawerSheet`, `AppRepository`, `IconCache`, `LayoutStore`, `FolderPopup`, `CrashLoopRecoveryActivity` |
| `core/glass` | 2 | Wallpaper source copy/versioning, single downscale, pure-Kotlin StackBlur off-thread, disk+memory cache, aligned crop rendering + 1dp gradient border | `WallpaperSourceStore`, `StackBlur`, `GlassBlurCache`, `GlassBackdropView`, `WallpaperCropMapper` |
| `widgets` | 3 | Native custom-View widgets embedded directly inside workspace grid (no `AppWidgetHost`) | `ClockWidgetView`, `BatteryWidgetView`, `WeatherWidgetView`, `OpenMeteoClient`, `MediaWidgetView` |
| `island` | 4 | Notification/media listener + `TYPE_APPLICATION_OVERLAY` pill positioned below status bar respecting cutout | `IslandNotificationListener`, `MediaTracker`, `IslandOverlayService`, `IslandPillView` |
| `controlcenter` | 5 | Side-edge swipe handle + glass shade; public APIs & Settings Panels by default; optional `ShizukuBackend` | `ControlEdgeService`, `ControlCenterOverlay`, `SystemControlBackend`, `PublicApiBackend`, `ShizukuBackend` |
| `wallpaper` | 6 | `WallpaperService` with accelerometer parallax on `Canvas` (GL ES 2.0 fallback only if over budget), shared source image & crop offset sync | `ParallaxWallpaperService`, `ParallaxSensorController`, `CanvasWallpaperRenderer`, `WallpaperOffsetBus` |

---

## 2. Permissions by Phase

Only declare permissions in the phase that actually uses them.

| Permission / Capability | Phase | Type | Why Needed | Graceful Fallback When Denied / Restricted |
|---|---|---|---|---|
| *(none)* | 0 | — | Crash logs stored in app-private `filesDir`; FPS overlay inside app window (or optional `SYSTEM_ALERT_WINDOW` added only when needed — Phase 0 uses in-activity overlay first) | Always available |
| `QUERY_ALL_PACKAGES` | — | **Not needed** | `targetSdk = 29` allows enumerating launchable apps without it | N/A |
| `ROLE_HOME` / `HOME` intent-filter | 1 | Default app role | Acts as device home screen | User can run launcher as normal app or switch back via `CrashLoopRecoveryActivity` / `ACTION_HOME_SETTINGS` |
| Wallpaper picker (`ACTION_OPEN_DOCUMENT`) | 2 | SAF picker | Select user image without `READ_EXTERNAL_STORAGE`; copy once to app-private `filesDir` | Built-in procedural original default wallpaper always works |
| `INTERNET`, `ACCESS_NETWORK_STATE` | 3 | Normal | Fetch Open-Meteo geocoding & forecast for manually entered city (no location permissions!) | Show cached weather with timestamp & offline badge; prompt manual retry |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | 4 | Special user toggle | Read active notifications & call `MediaSessionManager.getActiveSessions` | Island hides notification/media states cleanly; Media widget shows "Enable Notification Access" tap target |
| `SYSTEM_ALERT_WINDOW` | 4, 5 | Special user toggle | `TYPE_APPLICATION_OVERLAY` for Origin Island pill (P4) and Control Center edge/shade (P5) | Features remain accessible in-app (demo/preview inside launcher) with banner linking to MIUI Overlay setting |
| `FOREGROUND_SERVICE` | 4, 5 | Normal | Keep overlay controller service alive with `IMPORTANCE_MIN` notification | Warn MIUI user that background killing is likely without Autostart + "No restrictions" |
| `RECEIVE_BOOT_COMPLETED` | 4 | Normal | Optional restart of overlay services after reboot (when user enabled them) | Re-start cleanly when user opens launcher; MIUI may block boot broadcast unless Autostart is on |
| `WRITE_SETTINGS` | 5 | Special user toggle | Screen brightness (`SCREEN_BRIGHTNESS`, mode) and auto-rotate (`ACCELEROMETER_ROTATION`) | Slider/toggle opens Display Settings / `ACTION_MANAGE_WRITE_SETTINGS` instead of crashing |
| `ACCESS_NOTIFICATION_POLICY` | 5 | Special user toggle | Toggle Do Not Disturb (`setInterruptionFilter`) | Tile opens DND Settings / access grant screen |
| `BLUETOOTH`, `BLUETOOTH_ADMIN` | 5 | Normal (API 29) | Read state and toggle Bluetooth on API 29 | If MIUI prompts/blocks or fails, open `Settings.ACTION_BLUETOOTH_SETTINGS` |
| Camera / Flash (`CameraManager.setTorchMode`) | 5 | No runtime perm on API 29 | Toggle torch LED | Catch `CameraAccessException` (e.g., camera in use) and show disabled/busy state |
| Wi-Fi & Mobile Data | 5 | Public Settings Panels | On API 29 (`targetSdk = 29`), `WifiManager.setWifiEnabled` returns `false` and mobile data APIs are privileged | Open `Settings.Panel.ACTION_WIFI` / `ACTION_INTERNET_CONNECTIVITY` directly; optional Shizuku backend if installed & granted |
| `ACCESS_COARSE_LOCATION` / `FINE_LOCATION` | — | **Never requested** | Weather uses manual city search via Open-Meteo | N/A |
| Shizuku (`moe.shizuku.manager.permission.API_V23`) | 5 | Optional | Extra direct toggles only if user installs and authorizes Shizuku | App works 100% on `PublicApiBackend` with zero Shizuku errors |
| `BIND_WALLPAPER` (service decl.) | 6 | System-bound | Exposes `WallpaperService` to system wallpaper picker | Home screen still renders glass & static shared wallpaper copy cleanly |

### MIUI 12-Specific Manual Permissions (Setup Screen — Phased)
Cannot all be programmatically read accurately on MIUI 12 without hidden APIs — UI honestly shows **"Check manually"** rather than guessing "Granted". Rows are added only when their corresponding permissions/features exist in the manifest:

**Phase 1 (initial setup screen — ONLY these items + gesture nav notice):**
1. **Autostart** (Security → Permissions → Autostart, or MIUI `AutoStartManagementActivity`)
2. **Battery saver → "No restrictions"** (App info → Battery saver, fallback to `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` / app details)
3. **Gesture navigation limitation notice** (explaining MIUI 12 forces 3-button nav on third-party launchers)

**Phase 4 (added when `SYSTEM_ALERT_WINDOW` and `BIND_NOTIFICATION_LISTENER_SERVICE` are declared):**
4. **Display over other apps** (`Settings.canDrawOverlays` is reliable; link to `ACTION_MANAGE_OVERLAY_PERMISSION`)
5. **Display pop-up windows while running in the background** (MIUI `PermissionsEditorActivity`, best-effort guidance; fallback to App Details)
6. **Notification access** (`Settings.Secure` `enabled_notification_listeners` is reliable; link to `ACTION_NOTIFICATION_LISTENER_SETTINGS`)

---

## 3. Risks & Fallbacks

| Risk | Likelihood | Impact | Mitigation & Fallback |
|---|---|---|---|
| **Codespace build env mismatch**: Default JDK is 25; `ANDROID_HOME` not yet populated; `gradle -v` failed on `libnative-platform.so` | High | Blocks Phase 0 | Pin `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64`; check/install Android SDK platform 34 & build-tools in Phase 0; generate Gradle Wrapper (`./gradlew`) and verify native services or fallback flags |
| **Signature mismatch on sideload updates** | High (if ephemeral keystore) | User forced to uninstall & lose layout | Commit fixed `keystore/debug.keystore` to private repo; wire signingConfig in `app/build.gradle.kts` from Phase 0 |
| **Launcher crash-loop soft-bricking UX** | Medium | High | `CrashLoopGuard` commits timestamps synchronously; ≥3 crashes in 60s routes `HomeActivity` to ultra-minimal `CrashLoopRecoveryActivity` with button to switch default launcher, view/share crash log, or reset layout |
| **PowerVR GE8320 frame drops (>16.6ms)** | Medium | High | Downscale wallpaper once (~180px wide), StackBlur off-thread, crop-draw cached bitmap, zero allocs in `onDraw`, minimal overdraw, avoid `LAYER_TYPE_SOFTWARE` and `BlurMaskFilter`. Phase 6 falls back to OpenGL ES 2.0 quad renderer only if Canvas misses 16.6ms |
| **Idle memory > 100MB on 4GB Redmi 9i** | Medium | Medium | Cap LRU icon cache (e.g., max 60–90 icons sized to exact px), reuse single downscaled wallpaper (~288KB) and single blurred bitmap (~288KB), release drawer/preview caches on `onTrimMemory`, zero Compose/Glide/Room overhead |
| **MIUI 12 kills Island / Control Center services** | High | Medium | `IMPORTANCE_MIN` foreground service notification + honest MIUI 12 Setup screen guiding Autostart, "No restrictions", Background Pop-up; graceful restart on next launcher open |
| **MIUI 12 breaks gesture navigation for 3rd-party launchers** | Certain (known MIUI 12 limitation) | Medium | Flag explicitly in MIUI Setup screen and docs; do **not** attempt brittle Accessibility/overlay gesture hacks |
| **Overlay cannot draw over status bar / notch misalignment** | Certain (Android platform rule) | Medium | Place Origin Island strictly **below** `max(statusBarHeight, displayCutout.safeInsetTop) + gap`; re-measure on `OnApplyWindowInsetsListener` & `onConfigurationChanged` (handles MIUI notch-hide toggle) |
| **Android 10 blocks `WifiManager.setWifiEnabled` for `targetSdk = 29`** | Certain | Low | Default Control Center uses `Settings.Panel.ACTION_WIFI` / `ACTION_INTERNET_CONNECTIVITY`; optional Shizuku backend documented as opt-in |
| **Edge swipe conflicts with back gesture / app side drawers** | Medium | Medium | Configurable edge side, vertical position, width, and subtle visual handle; hide/disable edge strip inside landscape/fullscreen apps when configured; recommend 3-button nav note on MIUI 12 |
| **MIUI 12 locks/ignores 3rd-party live wallpaper on lock screen** | High | Low | Best-effort only via system picker (`WallpaperManager`); document limitation explicitly; **no** custom lock screen |
| **Open-Meteo API unreachable / slow / schema shift** | Low | Low | 8s connect/read timeouts, strict defensive JSON parsing (`org.json`), cached response with timestamp & TTL (30 min), manual city stored locally, graceful offline card |
| **No emulator/ADB in Codespace** | Certain | Medium | Pure-Kotlin unit tests (StackBlur math, grid/folder layout serialization, crash-loop window logic, weather parser, crop math) + strict lint + thorough manual test checklist per phase |

---

## 4. Key Decisions & Rationale

| Decision | Choice | Reason |
|---|---|---|
| **Module layout** | Single `:app` module with strict package boundaries | Fastest clean Gradle builds in Codespace CLI with minimal deps while preserving clean separation (`core/*` vs features). Easy to split later if repo grows. |
| **`compileSdk` vs `targetSdk`** | `compileSdk = 34`, `minSdk = 29`, `targetSdk = 29` | Modern stable AndroidX artifacts (`core-ktx`, `recyclerview`) require newer `compileSdk`, while `targetSdk = 29` preserves requested Android 10 runtime behavior. Guard against API 30+ calls via lint and review. |
| **JDK version** | JDK 17 (`/usr/lib/jvm/java-17-openjdk-amd64`) | Matches AGP 8.x compatibility; Codespace default JDK 25 is too new for current AGP/Gradle stacks. |
| **Async / concurrency** | Named `ExecutorService` pools + `Handler(Looper.getMainLooper())` | Zero coroutines runtime/dex/allocation overhead, tiny APK, deterministic thread pools (`io`, `icon`, `blur`), trivial to audit against main-thread rule. |
| **Networking & JSON** | `HttpURLConnection` + `org.json` | Zero third-party deps (only used for Open-Meteo in Phase 3); low memory and fast startup. |
| **Persistence** | `SharedPreferences` (flags/crash guard) + atomic temp-rename JSON files (layout, weather cache, metadata) | Zero Room/SQLite overhead, easy to inspect/reset from recovery screen, corruption-resistant atomic writes. |
| **Wallpaper picking** | SAF `Intent.ACTION_OPEN_DOCUMENT` → immediate copy to `filesDir/wallpaper/` | Avoids `READ_EXTERNAL_STORAGE` permission completely and creates one canonical image shared across Phase 2 glass cache and Phase 6 `WallpaperService`. |
| **Blur implementation** | Pure-Kotlin StackBlur on single downscaled image off-thread (`IntArray` reused) | No RenderScript (deprecated & forbidden), no WebView, avoids GPU shader stalls on PowerVR GE8320, ~288KB blurred bitmap yields cheap cropped region draws. |
| **Weather location** | Manual city search (Open-Meteo Geocoding + Forecast) | Zero location permissions, lower battery usage, reliable indoors, works without Google Play Services. |
| **Widgets** | Native custom `View` subclasses hosted in grid | Forbidden `AppWidgetHost` avoided; guarantees `<16.6ms` control, zero cross-process IPC stalls, consistent Liquid Glass visuals. |
| **Control Center defaults** | Public APIs + Android 10 Settings Panels | Respects `targetSdk = 29` platform restrictions honestly, works without root/Shizuku. Shizuku sits purely behind an optional interface. |
| **Phase 6 rendering** | `Canvas` first; OpenGL ES 2.0 **only if** Canvas misses 16.6ms on Redmi 9i | Simpler code, lower VRAM/PSS footprint, easier alignment with glass crops; EGL/shader complexity only paid if measured necessary. |
| **Distribution per phase** | GitHub Release via `gh` with new tag + increasing `versionCode` | Gives the user a direct phone-downloadable APK link each phase while ensuring sideload upgrades always replace the previous build cleanly (same committed keystore + higher `versionCode`). |
| **Wallpaper rendering & alignment** | `HomeActivity` draws the same copied/default wallpaper with `WallpaperCropMapper` in Phase 2; switches to a transparent window showing `ParallaxWallpaperService` in Phase 6 | Guarantees pixel-aligned Liquid Glass blur crops immediately in Phase 2 even when the system wallpaper differs, and avoids double-drawing the wallpaper once our live wallpaper is active in Phase 6. |
| **Debug keystore** | Fixed `keystore/debug.keystore` committed in private repo | Required so sideloaded APK updates across Codespace sessions keep the same signature and preserve user layout/permissions. Never use for public store distribution. |
| **User-facing branding** | Working name **Lumen Home**, package `dev.orogin.lumenhome`, original assets only | Zero Vivo/OriginOS icons, fonts, wallpapers, or trademarks. Name/package can be adjusted before Phase 0 code if preferred. |
| **Phase 0 perf overlay** | In-activity `PerfOverlayView` (no overlay permission yet) | Keeps Phase 0 minimal and zero-permission; optional cross-app toggle can attach to `SYSTEM_ALERT_WINDOW` when Phase 4 introduces overlay permission. |
## 5. Current Implementation (0.6.5-phase5) - overrides sections 1-4 where they differ

Package `launcher/`:
- HomeActivity: home (swipe-up drawer, swipe-down Control Center w/ Toast when off/missing overlay), drawer, menus, widget menu, wallpaper/photo pickers (`pending_photo_id` saved with `commit()` due to `stateNotNeeded="true"`), legacy photo migration, recovery screen (disables/stops Island & Control Center on crash-loop), `onResume`/`onPause` syncState & `IslandBackdrop` foreground/blur updates
- Board.kt, HomeSwipe.kt: Grid, HomeBoard (vertical-dominant swipe up/down across empty space/icons/folders/cards, drag/drop, card long-press resize / move-past-slop drag, squircle glass folder icon)
- Resize.kt: ResizeFrame (4 diamond edge handles, cell snap, min 2x1, no overlap, ACTION_CANCEL revert)
- HomeBoard.kt: appItem (drop shadow `4f, 0f, 2f, #99000000`, 6dp gap), FolderView
- Cards.kt, Widgets.kt: restyled cards, per-card photo file helper, Open-Meteo weather, photo cards (`filesDir/photo_<id>.jpg`)
- DrawerView.kt, AppList.kt: Apps/Widgets tabs, search field, 2-column live card preview gallery, 6dp drawer label gap
- AppLoader.kt: raw `iconResource` loader at xxhdpi with fallback, off-thread squircle masking (`_sq2` cache), search ranking
- SlotLayout.kt: slots 0-19 grid (4x5), 20-23 dock; folders joined by '|', max 9; cards `#type#w#h` or `#photo#w#h#id`
- Glass.kt: wallpaper copy, three-pass box blur, `GlassDrawable` with aspect-aware 3-stop diagonal rim and vertical inner sheen
- MiuiSetupActivity: Autostart, battery, gesture notice, Island toggle, Control Center toggle (w/ open-ways tip), overlay, background pop-up, notification access, `WRITE_SETTINGS`, DND access, and last 5 timestamped Island hide reasons (no accessibility service row)

Package `island/` (Phase 4 Steps 1, A, B — confirmed on Redmi 9i):
- IslandMath, IslandBackdrop, IslandPrefs, MediaState, MediaArt, MediaTracker (shared with Control Center; never calls `recycle()`), IslandNotificationListener (media sessions only), IslandPillView (`isForceDarkAllowed=false`, `6dp` Liquid Glass capsule), IslandOverlayService (`IMPORTANCE_MIN` channel `4101`, `120x24dp` pull strip w/ `isForceDarkAllowed=false`)

Package `controlcenter/` (Phase 5 + 0.6.2–0.6.5 — no AccessibilityService, no Shizuku, no root, no screen capture):
- ControlCenterMath: trigger clearance (`72x40dp`, 10dp clear of `196dp` compact Island pill), dynamic Xiaomi brightness range/visible floor, volume mapping, ringer cycle, `batteryPercent`, `superellipseCornerK`, `resolveMobileDataEnabled`, `backdropCrop`, `estimatedMinPanelHeightDp` (`634dp`), `shouldCloseOnSystemDialog`
- ControlCenterPrefs: independent `lumen_control_center` enabled flag (`commit()`) and safe probes (`canDrawOverlays`, `canWrite`, `isNotificationPolicyAccessGranted`, `hasNotificationAccess`)
- SystemControls: `targetSdk 28` direct `WifiManager.setWifiEnabled()` (with Settings fallback), `BluetoothAdapter` `ToggleResult` (`OK`/`BUSY`/`FAILED`), dual-SIM `TelephonyManager.createForSubscriptionId(defaultDataSubId).isDataEnabled` (with fallback), Airplane live state, dynamic Xiaomi brightness max, sticky battery, Alarm/Battery saver/Camera/Calculator intents, panel-scoped live radio/network/data callbacks
- ControlGlass, ControlCenterPanelView: Force Dark opt-out, `fitsSystemWindows=false`, ~35% veil over screen-offset aligned cached blurred wallpaper (`dimAmount=0.08f`), superellipse ~18% glass tiles, white active state w/ dark icons, header (live time/date/battery/settings), Wi-Fi/Data/Hotspot cluster + Airplane/Bluetooth pills, Ringer/DND pair (`56dp`) + compact 2x2 media card (`118dp`) beside `184dp` Volume/Brightness sliders, Row 3 (`Auto-rotate`, `Torch`, `Location`, `Display`), Row 4 (`Alarm`, `Battery saver`, `Camera`, `Calculator`), `dispatchTouchEvent` swipe start (`24dp` threshold) + `ScrollView(fillViewport=true)`
- ControlCenterService: independent `IMPORTANCE_MIN` service (`4102`), `TYPE_APPLICATION_OVERLAY` panel with `FLAG_LAYOUT_IN_SCREEN | FLAG_DIM_BEHIND` and `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`, `72x40dp` below-status-bar strip, `ACTION_OPEN_PANEL` / `openPanel(context, delayMs)`, panel-scoped `ACTION_TIME_TICK`, closes immediately on `ACTION_CLOSE_SYSTEM_DIALOGS`, `600ms` close safety timeout (`removeViewImmediate`)
- ControlCenterTileService + ControlCenterLaunchActivity: `"Lumen Control Center"` Quick Settings tile (`BIND_QUICK_SETTINGS_TILE`, zero runtime permissions, zero accessibility) launching a transparent no-animation trampoline (`singleInstance`, `excludeFromRecents`, `taskAffinity=""`) via `startActivityAndCollapse()` that schedules `ControlCenterService.openPanel(app, 120L)`

Decisions:
- Layout lives in SharedPreferences `lumen_layout`, not AtomicJsonStore.
- Three-pass box blur at 1/4 size instead of StackBlur/RenderScript; recomputed on each launcher start, no disk cache.
- HomeActivity draws the wallpaper itself; glass samples by window position (`getLocationOnScreen()` for Island and Control Center overlays).
- Recovery is inside HomeActivity to avoid a HOME relaunch loop and disables Island/Control Center automatically.
- Card long-press opens `ResizeFrame`; moving past `scaledTouchSlop` clears it and starts drag-and-drop.
- Drawer always reopens on `Apps`; dragging a widget preview hides the drawer first, starts drag while preview is attached, then clears previews via `reset()`.
- No `AccessibilityService` in Lumen Home (`ControlCenterAccessibilityService` removed in `0.6.4-phase5` because sideloaded accessibility services can block UPI apps such as Google Pay).
- `targetSdk = 28` (`minSdk = 29` unless Gradle requires lowering) enables direct `setWifiEnabled` on Android 10. Manifest declares `INTERNET`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `BIND_NOTIFICATION_LISTENER_SERVICE` (on service), `BIND_QUICK_SETTINGS_TILE` (on tile service), `WRITE_SETTINGS`, `ACCESS_NOTIFICATION_POLICY`, `BLUETOOTH`, `BLUETOOTH_ADMIN`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, and `ACCESS_NETWORK_STATE` (no `BIND_ACCESSIBILITY_SERVICE`, no `CAMERA`, no location permissions, no `RECEIVE_BOOT_COMPLETED`).
- Visual spec saved at `docs/LumenHomeElements.md`; `guide.md` and `agent.md` override on conflicts.


