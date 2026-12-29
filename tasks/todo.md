# Roadmap & Checklist - Lumen Home

## Status (2026-12-29): 0.6.5-phase5, versionCode 24
Accessibility stays removed (UPI / Google Pay safety). `0.6.5-phase5` makes Control Center easier to open via: (1) swipe down on empty space or icons on Lumen Home (Toast when off or missing overlay permission; drawer swipe-up and drag-and-drop preserved), (2) taller `72x40dp` top-right below-status-bar strip (10dp clear of compact Island pill, 48dp clear of pull strip), and (3) `"Lumen Control Center"` Quick Settings tile launching a transparent no-animation trampoline with `startActivityAndCollapse()` (no `ACTION_CLOSE_SYSTEM_DIALOGS` broadcast, no runtime permissions, no accessibility). Step B waits for confirmation.
Build: push a v* tag, GitHub Actions releases the APK. Git runs from Termux.

### Done and seen working on device
- [x] Crash log, crash recovery, FPS overlay (61 FPS)
- [x] HOME launcher, drawer, swipe up, search, icon cache, MIUI setup
- [x] 4x5 grid, 4-slot dock, drag and drop
- [x] Wallpaper picker, glass dock, folders
- [x] Drag from drawer to home (0.3.2)
- [x] Widget resize outline, handles, and drag-after-long-press (0.4.2)
- [x] Drawer Apps/Widgets tabs and live card gallery drag-and-drop (0.4.3)
- [x] Task 3 card restyle/glass and two independent photo cards (0.4.4)
- [x] Raw xxhdpi squircle icon filling (0.4.5)

### Not yet verified
- [x] Layout and wallpaper survive a reboot
- [ ] Layout and wallpaper survive an APK update (missing in one 0.3.1 recording, cause unknown)
- [ ] Take an app out of a folder; install/uninstall updates home
- [ ] Both MIUI setup links; keyboard Go opens first result

### Backlog from Phases 1 and 2
- [ ] Multiple home pages with indicator
- [ ] Folder rename, spring animations, A-Z scroller, DiffUtil
- [ ] Trim icon and blur memory in onTrimMemory

### Phase 3 changes
Clock, battery and weather only (weather city needed). Media widget moves to Phase 4, which has notification access.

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


## 0.4.0-phase3
- [ ] CI green
- [ ] Add, move, resize, remove cards; survives reboot
- [ ] Battery updates on charger; weather city loads

## 0.4.1
- [ ] CI green
- [ ] Resize handles, restyled cards, photo card
- [ ] Next: widget gallery

## 0.4.2-phase3
- [x] Verified on API 29 emulator (720x1600): long-press outline, 4 handles, left/right/bottom resize, min 2x1, no overlap, tap inside/outside dismiss, drag-to-move after slop, short-tap widget menu, swipe-up drawer, drawer drag-and-drop, force-stop persistence
- [x] CI green (`v0.4.2-phase3`)
- [x] Confirmed on Redmi 9i (Task 1)

## 0.4.3-phase3
- [x] Verified on API 29 emulator (720x1600): upgrade keeps saved layout, "Add widget" removed from home menu, Apps/Widgets tabs, live 2-column previews (Clock/Battery/Weather/Photo), preview taps do nothing, vertical scroll stays in gallery, widget search `"wea"` filters cleanly, drag Weather to free slot 13, reopen lands on Apps, app search `"cam"` + drag Camera to slot 4, Photo drop on occupied slot 2 blocked, Photo drop on free slot 16 accepted
- [x] CI green (`v0.4.3-phase3`)
- [x] Confirmed on Redmi 9i (Task 2)

## 0.4.4-phase3
- [x] CI green (`v0.4.4-phase3`)
- [x] Confirmed on Redmi 9i (Task 3 look + two independent photo cards)

## 0.4.5-phase3
- [x] CI green (`v0.4.5-phase3`)
- [x] Confirmed on Redmi 9i: icons fill squircle across drawer/home/dock/folders
- [ ] Not yet confirmed on Redmi 9i: dock rim on dark wallpaper, 6dp icon-to-label gap polish (included in `0.5.0-phase4`)

## 0.5.0-phase4 (Island Step 1)
- [x] CI green (`v0.5.0-phase4`)
- [x] Basic Island works on Redmi 9i (reported bug: pill appeared ~1s with Spotify, addressed in `0.5.1-phase4`)
- [ ] Not yet confirmed on Redmi 9i: 6dp icon/label gap (drawer, home, folders), dock rim on dark wallpaper

## 0.5.1-phase4 (Island Step A)
- [x] CI green (`v0.5.1-phase4`)
- [x] Confirmed on Redmi 9i: pill stays visible, swipe-down restores it, hides in landscape

## 0.5.2-phase4 (Island Step B)
- [x] CI green (`v0.5.2-phase4`)
- [x] Confirmed on Redmi 9i: Island Steps A and B working

## 0.6.0-phase5 (Control Center)
- [x] CI green (`v0.6.0-phase5`)
- [ ] Tested on Redmi 9i: looked too dark and far from OriginOS reference (dark slider fills/circles likely MIUI Force Dark; addressed in `0.6.1-phase5`)

## 0.6.1-phase5 (Control Center Step A — Visuals & Layout)
- [x] CI green (`v0.6.1-phase5`)
- [x] Confirmed good on Redmi 9i

## 0.6.2-phase5 (Control Center Fixes + Optional Accessibility Strip)
- [x] CI green (`v0.6.2-phase5`)
- [ ] Awaiting Redmi 9i confirmation: Bluetooth direct toggle (and no Settings jump mid-transition), swipe-up starting on Airplane and Bluetooth tiles closes panel, live dual-SIM Mobile Data state (on/off with Wi-Fi on and off, and off in Airplane mode), live Wi-Fi & Airplane state, direct Wi-Fi toggle (`targetSdk 28` + `CHANGE_WIFI_STATE`, fallback if refused), shorter Volume/Brightness sliders and Media card, optional Accessibility override strip over top-right 35% of status bar opens Lumen Control Center instead of MIUI's (and existing `72x24dp` strip stays active too), removed in landscape/screen off/recovery/disabled

## 0.6.3-phase5 (Control Center Accessibility Panel, Diagnostics, Row 4 & Safe Close)
- [x] CI green (`v0.6.3-phase5`)
- [ ] Tested on Redmi 9i: Google Pay blocked payments while AccessibilityService was enabled (removed completely in `0.6.4-phase5`)

## 0.6.4-phase5 (Remove AccessibilityService for UPI/GPay, SHORT_EDGES Backdrop & 4-Tile Row 4)
- [x] CI green (`v0.6.4-phase5`)
- [ ] Awaiting Redmi 9i confirmation on remaining 0.6.4 checks (Google Pay unblocked, SHORT_EDGES backdrop behind status bar, Row 4 Alarm/Battery saver/Camera/Calculator)

## 0.6.5-phase5 (Easier Control Center Open: Home Swipe-Down, 72x40dp Strip & QS Tile)
- [ ] CI green (`v0.6.5-phase5`)
- [ ] Awaiting Redmi 9i confirmation: clean update over `0.6.4-phase5`, swipe down on empty space AND on app icons/folders opens Control Center (short Toast when off or missing overlay permission), swipe up still opens drawer and long-press drag-and-drop/card resize still work, taller `72x40dp` top-right below-status-bar strip opens Control Center cleanly with no overlap against compact Island pill/pull strip, `"Lumen Control Center"` Quick Settings tile collapses MIUI shade cleanly via transparent no-animation trampoline and opens panel (incl. from inside another app, without self-closing), Accessibility stays absent and Google Pay works, Step B NOT started yet
