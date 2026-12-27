# Roadmap & Checklist — Lumen Home

> Work on **one phase only**. Keep checkboxes current. Each phase ends with a clean APK build (`app/build/outputs/apk/debug/app-debug.apk`), an increasing `versionCode`, a GitHub Release uploaded via `gh` with a new tag, the download link, a manual Redmi 9i test checklist, and **STOP** awaiting user confirmation. Never mark on-device items passed until the user confirms them.

---

## Handoff Notes (2026-12-26)

- **State**: Phase 0, version `0.1.1-phase0` (versionCode 2). Phase 1 NOT started.
- **Changed**: overlay 0 FPS fix (`FrameStats` + test), frame colour thresholds, `UI_TOKENS.md` added and trimmed, GitHub Actions APK workflow.
- **Workflow**: Codespace out of quota. Commit from Termux, push a `v*` tag, download the APK from Releases.
- **Confirmed on device (0.1.0)**: APK installs, device info correct, test crash is logged and the report can be exported, overlay shows PSS 22.0M.
- **Verified on device (0.1.1)**: 61 FPS, 16.5 ms, PSS 30.9M, installed over 0.1.0 with crash log kept. Phase 0 done.

### 0.1.1 checks
- [x] Actions run is green (tests, lint, assembleDebug)
- [x] Installs over 0.1.0 without uninstalling; old crash log still listed
- [x] Overlay shows about 60 FPS with mostly green bars while scrolling

---

## Pre-Code Gate

- [x] Create `agent.md`
- [x] Create `tasks/planning.md`
- [x] Create `tasks/todo.md`
- [x] Create `tasks/lessons.md`
- [x] **User approval** to begin Phase 0 (with 3 doc fixes applied)

---

## Phase 0 — Docs, Skeleton, Fixed Keystore, Crash Log & Perf Overlay

**Goal**: Working Gradle CLI build producing a sideloadable APK with fixed signature, crash logging + share, and live FPS/memory overlay.

### Tasks
- [x] Verify Codespace Android SDK (`platforms;android-34`, `build-tools`), pin JDK 17, establish working Gradle wrapper (`./gradlew`) (diagnose `libnative-platform.so` issue observed earlier)
- [x] Scaffold single `:app` Kotlin project (`minSdk = 29`, `targetSdk = 29`, `compileSdk = 34`, minimal deps, View-only, zero Compose/WebView/AppWidgetHost/RenderScript)
- [x] Generate and commit fixed debug keystore at `keystore/debug.keystore` (private repo) and configure `signingConfigs.debug`
- [x] Implement `core/concurrent` (`AppExecutors`, `MainDispatch`) and `core/prefs` (`PrefsStore`, `AtomicJsonStore`)
- [x] Implement `core/diag`:
  - [x] `CrashHandler` writing timestamped crash logs (stacktrace, device/MIUI version, memory snapshot) to `filesDir/crashes/` + synchronous `commit()` crash-loop timestamps
  - [x] `CrashLogActivity` listing saved logs with copy & share (`Intent.ACTION_SEND` via `FileProvider`) and clear button + "Trigger test crash" button (clearly labeled debug action)
  - [x] `PerfOverlayView`: zero-alloc-in-draw FPS (`Choreographer.FrameCallback`), worst frame time (ms), PSS/Java heap/native heap summary (sampled ~1Hz off hot draw path), toggleable on/off, paused when invisible
- [x] Implement `core/miui` stub + basic MIUI 12 detection & minimal `MainActivity` shell showing build/device/MIUI info, perf overlay toggle, crash log button, and placeholder launcher setup preview
- [x] Add unit tests for `CrashLoopGuard` timestamp window and `AtomicJsonStore`
- [x] Set `versionCode = 1`, `versionName = "0.1.0-phase0"` and run `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest lintDebug assembleDebug`
- [x] Upload `app/build/outputs/apk/debug/app-debug.apk` to GitHub Release `v0.1.0-phase0` via `gh` and share the download link

### Acceptance Criteria
- Clean `assembleDebug` produces `app/build/outputs/apk/debug/app-debug.apk` signed by committed `keystore/debug.keystore` (`versionCode = 1`, verifiable via `keytool` / `apksigner`).
- Rebuilding produces identical signing certificate SHA-256.
- Zero Compose / WebView / AppWidgetHost / RenderScript dependencies in Gradle dependency tree.
- Unit tests & lint pass.
- APK is uploaded to GitHub Release `v0.1.0-phase0` and download URL returned.

### Manual Test Checklist (Redmi 9i / Android 10 / MIUI 12)
- [ ] Install APK via sideload (no Play Protect / parsing errors).
- [ ] Open app; verify device info reports Redmi 9i, Android 10 (API 29), MIUI 12.
- [ ] Toggle FPS/memory overlay ON; scroll test list / tap animations; confirm FPS ~60, frame time, and memory readout appear smoothly without flicker.
- [ ] Tap "Trigger test crash"; app crashes cleanly; reopen app → open Crash Logs → verify latest crash entry has full stacktrace & memory snapshot.
- [ ] Tap Share on crash log; confirm Android share sheet opens with readable text/file.
- [ ] Reinstall a second build over the first without uninstalling; confirm update succeeds (fixed keystore verified) and prior crash log persists.

---

## Phase 1 — Core Launcher, Icon Cache, Search & Crash-Loop Recovery

**Goal**: Reliable daily-usable default launcher (`HOME` intent) with workspace grid, dock, app drawer, search, icon cache, persisted layout, MIUI 12 setup screen, and crash-loop recovery.

### Tasks
- [ ] Declare `HOME` / `DEFAULT` intent filter on `HomeActivity` (`launchMode="singleTask"`, `clearTaskOnLaunch="true"`)
- [ ] Implement `AppRepository` querying launchable activities + `LauncherApps.Callback` for live install/uninstall/update events on `ioExecutor`
- [ ] Implement `IconCache` (memory LRU + disk PNG cache sized to exact rendered px, rendered off-thread, adaptive icon safe handling, `onTrimMemory` eviction)
- [ ] Implement `LayoutStore` (versioned atomic JSON schema for pages, grid rows/cols, dock items, drag-drop moves, orphan cleanup when apps uninstall)
- [ ] Implement `WorkspaceView` (multi-page horizontal snap pager, 4×5 or 4×6 grid, drag-and-drop reorder across slots/pages, page indicator dots, `SpringAnimation` settles, zero allocs in `onDraw`)
- [ ] Implement `DockView` (4–5 pinned slots persisted in `LayoutStore`)
- [ ] Implement `AppDrawerSheet` (`RecyclerView`, `DiffUtil`, `setHasFixedSize`, recycled pool, swipe-up open with spring, A–Z fast scroller, instant local search bar filtering pre-normalized names)
- [ ] Implement `CrashLoopRecoveryActivity` (minimal theme, no heavy views/sensors): auto-routed if ≥3 crashes within 60s; buttons for Change Default Launcher (`ACTION_HOME_SETTINGS` / `RoleManager`), View/Share Crash Logs, Reset Layout, Safe Mode launch
- [ ] Implement initial `MiuiSetupActivity` showing **only** Autostart, Battery saver ("No restrictions"), and the honest MIUI 12 gesture-navigation limitation notice (do **not** show Overlay, Background pop-up, or Notification access rows yet — those are added in Phase 4 when the manifest declares them)
- [ ] Bump `versionCode` (monotonically) and `versionName` (`0.2.0-phase1`), upload APK to new GitHub Release via `gh`, and share download link
- [ ] Add unit tests for layout serialization/migration, search matching/sorting, and crash-loop recovery routing

### Acceptance Criteria
- Clean `assembleDebug` + unit tests + lint pass.
- No icon/bitmap/disk loading on main thread.
- Launcher handles app uninstall/install without crashing or leaving dangling icons.
- Crash-loop guard triggers reliably in unit tests and can be tested manually.
- MIUI setup screen contains only Autostart, Battery saver, and the gesture navigation notice.
- APK uploaded to new GitHub Release with higher `versionCode`.

### Manual Test Checklist (Redmi 9i / Android 10 / MIUI 12)
- [ ] Set Lumen Home as default launcher; press Home key from another app; confirm Lumen Home opens quickly.
- [ ] Check Perf Overlay idle PSS (`< 100MB` target) and swipe between pages / open drawer (`< 16.6ms` / smooth ~60Hz).
- [ ] Drag icons across grid and dock, close/reopen or reboot phone; confirm layout persisted.
- [ ] Scroll app drawer fast from A–Z and type in search; confirm instant filtering and zero jank.
- [ ] Install or uninstall a small app; confirm icon appears/disappears automatically.
- [ ] Open MIUI Setup screen; confirm **only** Autostart, Battery saver, and the gesture navigation notice appear, and verify settings links open cleanly (note any MIUI intent that falls back to App Info).
- [ ] Verify gesture navigation notice accurately matches MIUI 12 behavior (3-button nav required on 3rd-party launchers).
- [ ] Trigger 3 rapid test crashes; confirm Crash-Loop Recovery screen appears and "Change default launcher" opens system picker.

---

## Phase 2 — Liquid Glass, In-App Wallpaper Picker & Folders

**Goal**: Original Liquid Glass visual layer using downscaled cached StackBlur crops, tint + 1dp gradient border, in-app wallpaper picker, and launcher folders.

### Tasks
- [ ] Implement `WallpaperSourceStore` using SAF `Intent.ACTION_OPEN_DOCUMENT` (zero storage permission), copying selected image into `filesDir/wallpaper/` with immutable version hash + original procedural default wallpaper
- [ ] Implement single-downscale loader (~180px wide preserving aspect ratio) off-thread
- [ ] Implement pure-Kotlin integer `StackBlur` off-thread reusing preallocated `IntArray` buffers (zero RenderScript!)
- [ ] Implement `GlassBlurCache` (memory + disk cache keyed by `(wallpaperVersion, blurRadius, scaleFactor)`) and `WallpaperCropMapper` (viewport-aware crop rect math ready for Phase 6 parallax offset!)
- [ ] Implement `GlassBackdropView` / `GlassDrawable` drawing cropped blurred region + translucent tint + preallocated `1dp` directional gradient border (zero allocs in `onDraw`)
- [ ] Have `HomeActivity` itself draw the same copied wallpaper image (or the procedural default) using the exact same `WallpaperCropMapper` crop mapping as `GlassBlurCache` so blur crops always align regardless of the system wallpaper
- [ ] Apply Liquid Glass crops behind **app drawer**, **dock** (optional toggle), and **folders**; respect `onTrimMemory`
- [ ] Implement **Folders** in workspace & drawer/drop merge: drag icon onto icon to create, tap to expand centered glass folder overlay with `SpringAnimation`, rename folder, drag out to dissolve single-item folder, persist in `LayoutStore`
- [ ] Bump `versionCode` and `versionName` (`0.3.0-phase2`), upload APK to new GitHub Release via `gh`, and share download link
- [ ] Add unit tests for `StackBlur` bounds/invariance, `WallpaperCropMapper` coordinate math, and folder layout persistence/dissolution

### Acceptance Criteria
- Clean `assembleDebug` + unit tests + lint pass.
- No `RenderScript` usage; all decode/blur runs off-thread.
- `HomeActivity` renders the same copied/default wallpaper via `WallpaperCropMapper` as `GlassBlurCache`.
- Folder & drawer glass crops line up accurately with the underlying wallpaper.
- Single blurred bitmap reused across surfaces (low RAM).
- APK uploaded to new GitHub Release with higher `versionCode`.

### Manual Test Checklist (Redmi 9i / Android 10 / MIUI 12)
- [ ] Confirm built-in procedural default wallpaper renders cleanly at 720×1600 with no banding or stretching.
- [ ] Pick a photo via in-app wallpaper picker; confirm glass surfaces update off-thread without UI freeze.
- [ ] Open app drawer and inspect alignment of blurred background crop vs wallpaper behind it; confirm 1dp gradient border & tint look crisp.
- [ ] Drag icon onto icon to create folder; expand/collapse folder; rename; drag icons in/out; restart phone and verify folder persists.
- [ ] Check Perf Overlay during drawer & folder animations: target `< 16.6ms` frames and `< 100MB` idle PSS.

---

## Phase 3 — Native Widgets (Clock, Battery, Weather, Media)

**Goal**: Zero-`AppWidgetHost` native custom-View widgets directly inside the launcher grid with Liquid Glass styling.

### Tasks
- [ ] Add widget item type & span sizes (e.g., `2×1`, `2×2`, `4×2`) to `LayoutStore` + widget picker sheet + drag/remove support
- [ ] **Clock Widget** (`ClockWidgetView`): custom `Canvas` analog & digital modes, preallocated paints, updates only while visible (`onVisibilityChanged` / `onStart`/`onStop`), minute-aligned timer or `ACTION_TIME_TICK`
- [ ] **Battery Widget** (`BatteryWidgetView`): percentage, charging state, ring/bar custom `Canvas`, registers `ACTION_BATTERY_CHANGED` only while visible
- [ ] **Weather Widget** (`WeatherWidgetView` + `OpenMeteoClient`): add `INTERNET` & `ACCESS_NETWORK_STATE`; manual city search via Open-Meteo Geocoding API; forecast fetch via `HttpURLConnection` (8s timeouts, `org.json`); cached JSON (30 min TTL, stale-while-revalidate, offline indicator, manual refresh tap); zero location permissions
- [ ] **Media Widget** (`MediaWidgetView`): clean `MediaStateProvider` interface (shows graceful prompt to enable Notification Access before Phase 4 or when denied; artwork LRU-capped & downscaled; play/pause/prev/next buttons)
- [ ] Pause all widget timers/receivers/animations when launcher is not visible or screen is off
- [ ] Bump `versionCode` and `versionName` (`0.4.0-phase3`), upload APK to new GitHub Release via `gh`, and share download link
- [ ] Add unit tests for Open-Meteo JSON parsing, cache TTL expiry, and widget grid placement collision checks

### Acceptance Criteria
- Clean `assembleDebug` + unit tests + lint pass.
- No `AppWidgetHost`, no location permissions, no Retrofit/OkHttp.
- Weather widget works offline using cached data after first successful fetch.
- APK uploaded to new GitHub Release with higher `versionCode`.

### Manual Test Checklist (Redmi 9i / Android 10 / MIUI 12)
- [ ] Add Clock, Battery, Weather, and Media widgets to home grid; move and remove each; verify persistence after reboot.
- [ ] Confirm Clock updates accurately on minute boundary without wasting CPU while launcher is backgrounded.
- [ ] Plug/unplug charger; verify Battery widget reflects level & charging status immediately.
- [ ] Search and select a city in Weather widget; confirm current temp/condition loads; enable Airplane mode and reopen launcher to verify cached weather + stale/offline indicator.
- [ ] Confirm Media widget gracefully shows notification-access guidance (or live metadata once Phase 4/access is enabled).
- [ ] Check Perf Overlay idle PSS (`< 100MB`) and frame time (`< 16.6ms`) on widget page.

---

## Phase 4 — Origin Island (Overlay Pill, Notifications & Media)

**Goal**: Original floating pill (`TYPE_APPLICATION_OVERLAY`) below the status bar respecting the waterdrop display cutout, fed by `NotificationListenerService` and `MediaSessionManager`.

### Tasks
- [ ] Add permissions: `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `RECEIVE_BOOT_COMPLETED` (optional auto-start) and declare `IslandNotificationListener` (`BIND_NOTIFICATION_LISTENER_SERVICE`)
- [ ] Implement `IslandNotificationListener` + `MediaTracker` (`MediaSessionManager.getActiveSessions`), sharing `MediaStateProvider` with Phase 3 Media widget
- [ ] Implement `IslandOverlayService` (`IMPORTANCE_MIN` foreground notification, clean teardown when disabled, handles denied overlay/notification permissions without crashing)
- [ ] Implement `IslandPillView`: positioned strictly **below** `max(statusBarHeight, cutout.safeInsetTop) + margin` (explicitly respecting Android's overlay-below-status-bar rule and MIUI notch-hide mode via insets listener)
- [ ] Implement compact pill ↔ expanded card states (`SpringAnimation`), media controls + progress bar (paused when invisible/paused/screen off), notification summary peek, tap-to-open `PendingIntent`, swipe-to-dismiss
- [ ] Pause updates/animations on `ACTION_SCREEN_OFF` and optional auto-hide in fullscreen landscape apps
- [ ] Add **Overlay**, **Background pop-up**, and **Notification access** rows (with accurate probes/honest MIUI guidance and settings links) to `MiuiSetupActivity` now that the manifest declares them, plus in-app preview mode if overlay permission is denied
- [ ] Bump `versionCode` and `versionName` (`0.5.0-phase4`), upload APK to new GitHub Release via `gh`, and share download link
- [ ] Add unit tests for island priority queue / state transitions and cutout-safe Y-offset calculation

### Acceptance Criteria
- Clean `assembleDebug` + unit tests + lint pass.
- Pill never overlaps status bar icons or Redmi 9i waterdrop cutout.
- Revoking overlay or notification access mid-run never crashes; launcher shows recovery prompt.
- `MiuiSetupActivity` now displays Autostart, Battery saver, gesture navigation notice, Overlay, Background pop-up, and Notification access.
- APK uploaded to new GitHub Release with higher `versionCode`.

### Manual Test Checklist (Redmi 9i / Android 10 / MIUI 12)
- [ ] Open MIUI Setup screen; confirm Overlay, Background pop-up, and Notification access rows now appear with working settings links (and test denying each first to confirm graceful fallback).
- [ ] Grant Overlay, Background pop-up, and Notification access via MIUI Setup screen.
- [ ] Play music (e.g., Spotify/YouTube Music/local player); confirm compact pill appears **below** status bar centered below waterdrop notch.
- [ ] Tap pill to expand; test Play/Pause/Next; confirm Phase 3 Media widget stays in sync.
- [ ] Send a test notification; confirm pill briefly shows notification & opens target app on tap; swipe dismisses cleanly.
- [ ] Toggle MIUI "Hide notch" setting (if available); confirm pill repositions cleanly.
- [ ] Turn screen off for 1 min and back on; confirm no runaway timers/battery spike and pill resumes cleanly.
- [ ] Test rotating to landscape fullscreen (video/game); confirm pill stays out of the way / behaves as configured.

---

## Phase 5 — Control Center (Edge Swipe, Public APIs, Optional Shizuku)

**Goal**: OriginOS-inspired glass Control Center accessible from a configurable side-edge swipe, using public APIs and Android 10 Settings Panels by default, with optional Shizuku backend.

### Tasks
- [ ] Implement `ControlEdgeService` / edge handle (`TYPE_APPLICATION_OVERLAY`, configurable left/right edge, vertical position, width, opacity; hides/disables cleanly if overlay denied or in landscape fullscreen option)
- [ ] Implement `ControlCenterOverlay` glass shade (cropped glass backdrop + spring slide/expand, tap-outside/back-button/swipe dismiss, zero allocs in draw)
- [ ] Define `SystemControlBackend` interface isolating control operations
- [ ] Implement **`PublicApiBackend`** (default — 100% functional without Shizuku):
  - [ ] Torch (`CameraManager.setTorchMode`, handle `CameraAccessException`)
  - [ ] Brightness slider + auto toggle (`WRITE_SETTINGS`, fallback prompt)
  - [ ] Rotation lock toggle (`WRITE_SETTINGS`, fallback prompt)
  - [ ] Volume slider (`AudioManager.setStreamVolume` + `Settings.Panel.ACTION_VOLUME` link)
  - [ ] Bluetooth tile (API 29 toggle with fallback to `ACTION_BLUETOOTH_SETTINGS`)
  - [ ] DND tile (`ACCESS_NOTIFICATION_POLICY`, fallback prompt)
  - [ ] Wi-Fi tile (`Settings.Panel.ACTION_WIFI`)
  - [ ] Mobile Data tile (`Settings.Panel.ACTION_INTERNET_CONNECTIVITY` / Data settings)
  - [ ] Embedded quick media mini-card wired to `MediaTracker`
- [ ] Implement optional **`ShizukuBackend`** adapter (checked safely at runtime; never required, zero crash or nag if Shizuku is absent or denied; only add Shizuku dep after confirming minimal footprint)
- [ ] Expose backend status + edge settings + `WRITE_SETTINGS` / DND setup links in settings / `MiuiSetupActivity`
- [ ] Bump `versionCode` and `versionName` (`0.6.0-phase5`), upload APK to new GitHub Release via `gh`, and share download link
- [ ] Add unit tests for capability matrix fallback rules and edge-swipe gesture threshold logic

### Acceptance Criteria
- Clean `assembleDebug` + unit tests + lint pass.
- App compiles and runs fully with zero Shizuku installed.
- Every denied special permission (`WRITE_SETTINGS`, `ACCESS_NOTIFICATION_POLICY`, `SYSTEM_ALERT_WINDOW`) degrades cleanly to informative Settings links.
- APK uploaded to new GitHub Release with higher `versionCode`.

### Manual Test Checklist (Redmi 9i / Android 10 / MIUI 12)
- [ ] Swipe from configured side edge over home screen and inside another app; confirm Control Center opens smoothly without conflicting harshly with app scrolling.
- [ ] Test Torch on/off (and while Camera app is open to verify graceful error state).
- [ ] Test Brightness & Auto-rotate before and after granting `WRITE_SETTINGS`.
- [ ] Test Volume slider and DND toggle before and after granting DND access.
- [ ] Test Bluetooth tile, Wi-Fi Settings Panel, and Mobile Data Settings Panel.
- [ ] Verify Control Center works cleanly **without** Shizuku installed (and if user has Shizuku, optionally verify Shizuku toggle path).
- [ ] Rotate to landscape and open keyboard in a chat app; verify edge handle doesn't block typing or gameplay.

---

## Phase 6 — Live Parallax Wallpaper Service

**Goal**: `WallpaperService` using accelerometer parallax on `Canvas` (OpenGL ES 2.0 **only** if Canvas misses the 16.6ms budget on Redmi 9i), sharing the source wallpaper with the glass cache and keeping crops pixel-aligned.

### Tasks
- [ ] Declare `ParallaxWallpaperService` (`BIND_WALLPAPER`) + XML metadata + wallpaper settings activity
- [ ] Implement `ParallaxSensorController` (`TYPE_ACCELEROMETER`, low-pass filter, configurable intensity/invert/off) — **immediately unregisters on `onVisibilityChanged(false)` and `onSurfaceDestroyed`**
- [ ] Implement `CanvasWallpaperRenderer` drawing overscanned shared wallpaper source (`RGB_565` display-sized copy to save RAM) shifted by filtered parallax offset with frame pacing capped appropriately and zero draw-loop allocations
- [ ] Implement `WallpaperOffsetBus` synchronizing normalized `(offsetX, offsetY, scale)` in-process with `WallpaperCropMapper` so Liquid Glass crops behind dock/folders/drawer remain aligned with live parallax shift without re-blurring
- [ ] When `ParallaxWallpaperService` is the active live wallpaper (`WallpaperManager.wallpaperInfo`), switch `HomeActivity` to a **transparent window** (`FLAG_SHOW_WALLPAPER` / skipping `HomeActivity`'s own wallpaper draw) so it shows the live wallpaper without double-drawing; revert to `HomeActivity`'s direct wallpaper draw when another wallpaper is active
- [ ] Expose "Set as Live Wallpaper" action (`ACTION_CHANGE_LIVE_WALLPAPER`) with honest best-effort lock screen note (MIUI 12 may restrict third-party live wallpapers on lock screen; **no** custom lock screen)
- [ ] **Conditional task** (only if user reports Canvas misses 16.6ms on Redmi 9i): implement OpenGL ES 2.0 textured-quad fallback renderer sharing the exact same `WallpaperOffsetBus` & sensor controller
- [ ] Bump `versionCode` and `versionName` (`0.7.0-phase6`), upload APK to new GitHub Release via `gh`, and share download link
- [ ] Add unit tests for low-pass filter smoothing, parallax clamping/overscan math, and `WallpaperCropMapper` alignment

### Acceptance Criteria
- Clean `assembleDebug` + unit tests + lint pass.
- Sensors unregister immediately when launcher/wallpaper is not visible.
- `HomeActivity` uses a transparent window when our live wallpaper is active (no double draw) and falls back to its own wallpaper draw otherwise.
- Glass crops align mathematically with wallpaper offset in unit tests.
- APK uploaded to new GitHub Release with higher `versionCode`.

### Manual Test Checklist (Redmi 9i / Android 10 / MIUI 12)
- [ ] Apply Lumen Home Live Wallpaper via picker; confirm `HomeActivity` switches cleanly to transparent window showing the live wallpaper; tilt phone left/right/up/down and verify smooth subtle parallax.
- [ ] Switch back to a different system wallpaper; confirm `HomeActivity` reverts to drawing its own copied/default wallpaper so glass crops stay aligned.
- [ ] Open folder and app drawer while tilting; verify blurred glass background stays aligned with wallpaper motion.
- [ ] Open Perf Overlay while tilting; record FPS and frame time (if `> 16.6ms`, report back to trigger GL ES 2.0 fallback decision!).
- [ ] Check whether MIUI 12 allows applying live wallpaper to lock screen; verify honest note matches device reality.
- [ ] Lock phone / switch to heavy app for 2 min; confirm no noticeable battery drain or stuck sensor behavior.
- [ ] Change wallpaper via in-app picker; confirm both live wallpaper and glass surfaces update cleanly to the new image.

---

## Phase 7 — Optimisation, Stability & Polish

**Goal**: Hit performance budgets cleanly across all modules, tighten APK/RAM footprint, refine original visuals/motion, and complete final MIUI 12 regression testing.

### Tasks
- [ ] Profile memory & `onTrimMemory` paths (audit `IconCache`, `GlassBlurCache`, wallpaper copies, media artwork) targeting `< 100MB` idle PSS (aim `<= 65MB`)
- [ ] Audit every custom `View` / `WallpaperService` draw path for zero allocations, minimal overdraw, and GPU friendliness on PowerVR GE8320
- [ ] Audit every sensor, `BroadcastReceiver`, `Choreographer`, `ValueAnimator`, and `Handler` callback for strict pause/unregister when invisible or screen off
- [ ] Enable & verify R8/ProGuard shrinking rules if safe on debug/release verification (keeping `debug` fast and verifiable)
- [ ] Polish original animations (`SpringAnimation` damping/stiffness consistency), dark/light contrast over busy wallpapers, touch targets, haptics, and accessibility content descriptions
- [ ] Review all strings, icons, and assets to confirm 100% original (zero Vivo/OriginOS icons, wallpapers, fonts, or branding)
- [ ] Bump `versionCode` and `versionName` (`1.0.0-phase7`), final full build, unit tests, lint pass, GitHub Release upload via `gh`, and documentation update

### Acceptance Criteria
- Clean `assembleDebug` (+ optional `assembleRelease` if requested) + unit tests + lint pass.
- Zero known lint `NewApi` issues for `minSdk = 29` / `targetSdk = 29`.
- APK uploaded to new GitHub Release with higher `versionCode`.
- User confirms budgets & regressions across Redmi 9i checklist.

### Manual Test Checklist (Redmi 9i / Android 10 / MIUI 12)
- [ ] Full 15-minute daily-use smoke test across launcher, folders, drawer, search, widgets, Island, Control Center, and live wallpaper.
- [ ] Verify Perf Overlay idle PSS `< 100MB` and frame time `< 16.6ms` across all primary transitions.
- [ ] Reboot phone and verify launcher, layout, glass cache, cached weather, and (with Autostart on) Island/Control Center recover gracefully.
- [ ] Revoke each optional permission once to verify zero crashes and clear MIUI setup recovery.
- [ ] Check battery stats over a normal day for abnormal background drain from Lumen Home.

## Phase 1a (0.2.0-phase1a, versionCode 3)
Phase 1 split (user approved): 1a home, drawer, recovery; 1b grid, dock, drag and drop, saved layout; 1c search, icon cache, MIUI setup.
Recovery screen lives inside HomeActivity to avoid a HOME relaunch loop.
- [ ] CI green
- [ ] Set as default; Home button returns and closes drawer
- [ ] Apps open; install/uninstall updates the list
- [ ] 3 crashes within 60s show recovery; Change default launcher works
Verified on device (1a): APK from CI installs, home screen and drawer load apps, recovery screen appears after 3 crashes.

## Phase 1b (0.2.1-phase1b)
Single page 4x5 grid, 4-slot dock, drag and drop, layout in SharedPreferences.
- [ ] CI green
- [ ] Add, move, dock, remove; layout survives reboot
- [ ] No Apps button; swipe up opens drawer, also when started on an icon
Verified on device (1b): home grid, dock and swipe gestures work.

## Phase 1c (0.2.3-phase1c)
- [ ] CI green
- [ ] Search filters; keyboard Go opens first result
- [ ] Icons load after reboot
- [ ] MIUI setup links open
Phase 1 complete: 1c build (0.2.3-phase1c) confirmed working on Redmi 9i.

## Phase 2 (0.3.0-phase2)
Three-pass box blur used in place of StackBlur.
- [ ] CI green
- [ ] Wallpaper change; dock and search glass align
- [ ] Make, open and empty a folder; survives reboot

## 0.3.1
- [ ] CI green
- [ ] Drag from drawer to grid, dock and folder
