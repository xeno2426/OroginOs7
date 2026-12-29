# Lessons Learned — Lumen Home

> Read this file at the start of every session.
> Append every bug, build failure, performance regression, MIUI quirk, or user correction using the exact structure below.

## Entry Template

```markdown
### YYYY-MM-DD — Short Title
- **Problem**: What went wrong (exact error or symptom).
- **Cause**: Verified root cause (do not speculate; mark `Unverified` until proven).
- **Fix**: What resolved it.
- **Rule**: Preventive rule to follow going forward.
```

---

## Logged Lessons

### 2026-12-24 — Codespace Default JDK 25 & Gradle Native Init Failure
- **Problem**: Default `java` is OpenJDK 25, and running `gradle -v` failed with `Failed to load native library 'libnative-platform.so' for Linux amd64`.
- **Cause**: Unwritable default `~/.gradle` inside restricted execution environment prevented Gradle from extracting `libnative-platform.so`, and SDKMAN's default symlink points to JDK 25 instead of JDK 17.
- **Fix**: Pin `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64`, generate a Gradle 8.10.2 wrapper (`./gradlew`) compatible with AGP 8.7.3 and Kotlin 2.0.21, and use a writable `GRADLE_USER_HOME` when needed.
- **Rule**: Always invoke `./gradlew` with `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64` (never bare `java` / system Gradle 9.x).

### 2026-12-24 — AGP 8.7 Lint `ExpiredTargetSdkVersion` & `kotlinOptions` Deprecation
- **Problem**: Targeting API 29 (`targetSdk = 29`) triggers lint error `ExpiredTargetSdkVersion` under AGP 8.7+, and `kotlinOptions { jvmTarget = "17" }` emits a Kotlin 2.0 deprecation warning.
- **Cause**: Play-focused lint rules expect newer `targetSdk`; Kotlin 2.0 migrated DSL configuration to `kotlin { compilerOptions { ... } }`.
- **Fix**: Disabled `ExpiredTargetSdkVersion` in `app/build.gradle.kts` with an inline comment explaining the sideloaded Android 10 target, and migrated to `kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }`.
- **Rule**: Keep `minSdk = 29` and `targetSdk = 29` with `ExpiredTargetSdkVersion` disabled, and use `compilerOptions` DSL in Gradle Kotlin scripts.

### 2026-12-26 — Perf Overlay Stuck at 0 FPS
- **Problem**: On Redmi 9i the overlay showed `0 FPS 0.0ms max 0.0` while memory values updated.
- **Cause**: From code review: the stats window started from `SystemClock.elapsedRealtimeNanos()` (counts deep sleep) but was compared with `Choreographer` frame times (`System.nanoTime` base), so the elapsed time stayed negative.
- **Fix**: Moved the math to `FrameStats`, which starts the window from the first frame timestamp. Added `FrameStatsTest`. Confirmed on device: 61 FPS.
- **Rule**: Never mix clock bases. Keep timing math in pure Kotlin with unit tests.

### 2026-12-26 — Frame Colours Wrong for Vsync Intervals
- **Problem**: A steady 60Hz phone showed amber bars.
- **Cause**: Thresholds (12.0 / 16.6 ms) were render-time budgets, but the overlay measures vsync intervals (about 16.7 ms).
- **Fix**: Green up to 17.5 ms, amber up to 25 ms, red above.
- **Rule**: Match thresholds to what is actually measured.

### 2026-12-26 — Codespace Quota Exhausted
- **Problem**: No Codespace available to build. The assistant's sandbox had no Android SDK, Kotlin compiler or network, so 0.1.1 was not compiled before delivery.
- **Cause**: Codespace usage limit reached.
- **Fix**: Added a GitHub Actions build and release workflow.
- **Rule**: Do not mark tests, lint or build as passed until the Actions run is green.

### 2026-12-26 - MIUI gesture warning did not apply
- **Problem**: Plan expected MIUI 12 to disable gestures with a third-party launcher.
- **Cause**: Assumed, not verified on this device.
- **Fix**: Setup screen now reflects the device test.
- **Rule**: Confirm MIUI behavior on the phone before documenting it as certain.

### 2026-12-26 - Duplicate activity broke lint
- **Problem**: CI failed with DuplicateActivity.
- **Cause**: MiuiSetupActivity was inserted into the manifest twice.
- **Fix**: Removed both, added one.
- **Rule**: Make patch commands safe to run twice.

### 2026-12-27 - Drawer long-press auto-placed apps
- **Problem**: Apps jumped to the first free slot; a repeat showed "Already on home".
- **Cause**: Long-press added the app instead of starting a drag.
- **Fix**: Drag from drawer to any slot; existing apps move.
- **Rule**: Home placement is drag and drop.

### 2026-12-27 - Drop from drawer ignored
- **Problem**: Dragged drawer apps disappeared on drop.
- **Cause**: Likely: drag started with the drawer visible, so the hidden drawer still received the drop.
- **Fix**: Close the drawer before starting the drag. Confirmed on device in 0.3.2.
- **Rule**: Hide overlays before starting a drag meant for views below.

### 2026-12-26 - Tag push started no build
- **Problem**: The first v0.1.1 tag push created no Actions run.
- **Cause**: Unverified (the workflow was added in the same push).
- **Fix**: `gh workflow run build.yml --ref <tag>`.
- **Rule**: After every tag push, check `gh run list`.

### 2026-12-27 - Widget Resize Outline Never Appeared
- **Problem**: Long-pressing a card never displayed `ResizeFrame` or allowed resizing on device.
- **Cause**: Verified in `Board.kt`: `listen(grid, 0)` and `listen(dock, SlotLayout.GRID)` shared the same `startX`/`startY` fields. Both listeners received `ACTION_DRAG_STARTED`, so `dock`'s dock-relative coordinates overwrote `grid`'s coordinates, causing the `still` check on grid drops to fail. In addition, `Resize.kt` lacked `requestDisallowInterceptTouchEvent(true)`, bounded hit zones, and `ACTION_CANCEL` revert.
- **Fix**: Removed the shared `startX`/`startY`/`still` heuristic in `Board.kt`. Cards now open `ResizeFrame` on long-press (`requestDisallowInterceptTouchEvent(true)`) and only clear it / start drag-and-drop after moving past `scaledTouchSlop`. Hardened `Resize.kt` with `requestDisallowInterceptTouchEvent(true)`, bounded edge hit zones, zero-size guard, and `ACTION_CANCEL` preview revert. Verified in API 29 emulator (`720x1600`); awaiting Redmi 9i confirmation.
- **Rule**: Do not infer stationary long-press from shared drag-event coordinates across multiple drop targets; show selection/resize state on long-press and escalate to drag only after exceeding `scaledTouchSlop`.

### 2026-12-27 - Drawer Widget Preview Drag Lifecycle and Touch Isolation
- **Problem**: Live widget previews inside a scrollable drawer tab can lose their drag shadow if cleared before `startDragAndDrop`, handle their own taps/long-presses, or leak touches to home underneath.
- **Cause**: Clearing previews inside `closeDrawer()` before `startDragAndDrop` removes the shadow source view too early; non-clickable drawer areas or interactive preview children can compete with scrolling and long-press drag.
- **Fix**: Created `DragShadowBuilder`, hid the drawer (`View.GONE`), called `board?.startDragAndDrop(...)`, and deferred `drawer?.reset()` (which clears previews and switches back to `Apps`) until after `startDragAndDrop`. Wrapped each preview in `PreviewBox` (`onInterceptTouchEvent = true`), set `DrawerView.isClickable = true`, and kept gallery vertical scrolling inside `ScrollView`. Also noted a minor 6dp right-column spacer margin mismatch when a single widget matches search (cosmetic only).
- **Rule**: When dragging a view out of a closing overlay, hide the overlay first, call `startDragAndDrop` while the source view is still attached, and defer clearing child views until after the drag starts. Intercept child touches inside drag previews.

### 2026-12-27 - Shared Photo File & `stateNotNeeded` Image Picker
- **Problem**: Every photo card read and wrote the same `filesDir/photo.jpg`, so changing one changed all. Using `onSaveInstanceState` to remember which card opened the picker would also fail because `HomeActivity` is declared with `android:stateNotNeeded="true"`.
- **Cause**: Card encoding `#photo#w#h` had no unique per-card ID, and `HomeActivity` skips saved instance state restoration when killed/recreated by the system.
- **Fix**: Gave photo cards `#photo#w#h#id` and `filesDir/photo_<id>.jpg`, preserved `id` across move/resize/setBounds/placeWidget/encode/decode, migrated legacy `#photo#w#h` cards by copying `photo.jpg` atomically, deleted the card's file on removal (menu or bin), and persisted `pending_photo_id` in `SharedPreferences` with `commit()` before launching the picker (clearing it on result or cancel).
- **Rule**: Check `AndroidManifest.xml` flags (`stateNotNeeded="true"`) before relying on `onSaveInstanceState`; give per-instance widget media files stable unique IDs with cleanup on removal.

### 2026-12-27 - Squircle Adaptive Icons and Spec Precedence
- **Problem**: `LumenHomeElements.md` mentions RenderScript and clipping icons to rounded shapes, which conflicts with `agent.md` (no RenderScript) and would clip circular legacy icons awkwardly.
- **Cause**: Spec describes general API 29 options without project constraints.
- **Fix**: Kept cached 3-pass box blur and wallpaper copy, upgraded `GlassDrawable` with preallocated 3-stop rim + vertical inner sheen (zero draw allocations), rendered `AdaptiveIconDrawable` layers separately at `108/72` inset bounds masked to a continuous squircle off-thread, placed legacy icons centered on a squircle plate, and bumped the icon disk cache key with `_sq1`.
- **Rule**: `guide.md` and `agent.md` always override visual specs; bump icon cache keys whenever changing icon rendering.

### 2026-12-27 - Circular Icons Inside Squircle Plate & Barely Visible Dock Rim
- **Problem**: On Redmi 9i / MIUI 12, app icons appeared as circles sitting inside the squircle plate, and the dock rim was barely visible against dark wallpapers.
- **Cause**: (1) `ResolveInfo.loadIcon(pm)` can return MIUI's pre-masked circular bitmap instead of the raw `AdaptiveIconDrawable`, which then hit the legacy `0.74f` plate branch. (2) In `GlassDrawable`, a corner-to-corner diagonal `LinearGradient` on a wide `4.3:1` dock capsule placed the `0x08FFFFFF` (3%) mid-stop right across the middle of both top and bottom edges, fading >80% of the rim out on dark wallpapers.
- **Fix**: Loaded `ActivityInfo.getIconResource()` at `DisplayMetrics.DENSITY_XXHIGH` with safe fallback to `loadIcon(pm)`, added pure-Kotlin `analyzeIconPixels()` (full-bleed `MaskOnly`, solid-edge `SolidFill`, multi-color circle `ScaleToCover`, floating glyph `Plate`), bumped cache key to `_sq2`, and in `GlassDrawable` tightened diagonal gradient `endX` on wide bars (`width > height * 1.6f`) while lifting dock rim stops to `0x73 / 0x24 / 0x40` at `1.4dp`.
- **Rule**: Bypass launcher/theme icon wrappers by reading raw `iconResource` first with fallback, analyze legacy circular bitmaps in pure Kotlin with unit tests, and account for aspect ratio when projecting diagonal gradients onto wide capsules.

### 2026-12-27 - Island Overlay Window, Stale Callbacks & Crash-Loop Safety
- **Problem**: An overlay view updated in-place across track changes can act on a stale `MediaState` if its tap/dismiss lambdas capture the initial parameter; leaving an invisible overlay attached in landscape can block game touches; an overlay/media crash in the launcher process could crash-loop Home.
- **Cause**: Reusing `IslandPillView` via `bind(media)` without updating captured lambdas; Android `TYPE_APPLICATION_OVERLAY` windows can consume touches when merely hidden with `View.GONE`/`INVISIBLE`.
- **Fix**: Read `currentState` dynamically inside `onOpen`/`onDismiss`, call `removeViewImmediate` whenever hidden (landscape, screen off, paused >30s, dismissed, or permission loss), use `overlayMarginTop` so status bar height is not doubled, wrap all overlay/media calls in `runCatching`, and synchronously disable/stop Island in `HomeActivity` when `CrashLoopGuard` trips. Also kept `IslandNotificationListener` strictly for `MediaSessionManager` without reading notification content.
- **Rule**: Remove overlay windows completely when hidden, read live state in reused view callbacks, and always provide a crash-loop kill switch for in-process overlay services.

### 2026-12-27 - Island Media Pill Brief Disappearance & Diagnostics
- **Problem**: On Redmi 9i, the compact Island pill appeared for only ~1s while Spotify was playing; there was no hide reason log or way to pull the pill back after dismissal/auto-hide.
- **Cause**: Device-side trigger is `Unverified` until MIUI setup shows recorded hide reasons. Code inspection proved three gaps: (1) `MediaTracker` only accepted `{PLAYING, BUFFERING, PAUSED, CONNECTING}`, treated `CONNECTING` as paused, and never re-scanned `getActiveSessions()` when an active controller went inactive; (2) `IslandOverlayService` recorded no hide/stop reasons; (3) `HomeActivity.onResume()` did not call `IslandOverlayService.syncState(this)`.
- **Fix**: Expanded `IslandMath` playing/active `PlaybackState` classification, added session re-scan + 1.5s `stopGrace` debounce in `MediaTracker`, recorded the last 5 timestamped technical hide codes (no notification/track content) in `IslandPrefs` shown in `MiuiSetupActivity`, added `HomeActivity.onResume()` `syncState` (skipped in recovery), and added an invisible `120dp x 24dp` swipe-down pull strip removed after 10 min paused, in landscape, screen off, or with no media.
- **Rule**: Do not guess transient overlay disappearance causes without timestamped technical reason logs; treat transient `PlaybackState` transitions defensively and remove pull strips after prolonged pause.

### 2026-12-27 - Overlay Glass Alignment, Spring Overshoot & Bitmap Recycling
- **Problem**: Reusing `GlassDrawable` in an overlay window misaligns blurred wallpaper crops, calling `updateViewLayout()` every morph frame can jank on MIUI/PowerVR, recreating gradients per frame allocates during spring morphs, and recycling album art bitmaps risks `Canvas: trying to use a recycled bitmap` crashes while views are drawing.
- **Cause**: `getLocationInWindow()` returns `(0, 0)` inside an overlay window positioned below the status bar instead of screen coordinates; fixed expanded bounds clip `SpringAnimation` overshoot (`damping 0.75`); recycled bitmaps may still be referenced by `ImageView` or media metadata.
- **Fix**: Used `getLocationOnScreen()` + capsule rect offset with `WeakReference<Bitmap>` from `IslandBackdrop`, sized shaders in normalized `0..1` space updated only via preallocated `Matrix` (`setLocalMatrix`) with zero draw allocations, kept the overlay window at expanded size (plus `12dp`/`8dp` overshoot headroom) until collapse settles, and never called `recycle()` on album art or metadata bitmaps.
- **Rule**: Always align overlay backdrop crops with `getLocationOnScreen()`, keep shaders normalized with matrix transforms during animated resizes, reserve headroom for spring overshoot, and never call `recycle()` on bitmaps that a view may still draw.

### 2026-12-27 - Xiaomi Brightness Range & MIUI Background Popup Shortcut Blocks
- **Problem**: Hardcoding `SCREEN_BRIGHTNESS` max to `255` breaks slider range on Xiaomi phones that use larger integer ranges (e.g. `2047`/`4095`), and MIUI can silently swallow `Settings.Panel` / `Settings` launches from a background overlay `Service` when "Display pop-up windows while running in background" is disabled.
- **Cause**: Some MIUI builds extend `config_screenBrightnessSettingMaximum` above `255`; MIUI's background-popup restriction intercepts `Service.startActivity` without always throwing an exception, and apps cannot query another app's foreground activity without `PACKAGE_USAGE_STATS`.
- **Fix**: Read `config_screenBrightnessSettingMaximum` / `Minimum` from `Resources.getSystem()` with safe `255` fallback and a visible minimum floor (`ControlCenterMath`). Close Control Center before launching shortcuts, catch exceptions with a MIUI background-popup Toast, detect silent blocks when launched from Home via `IslandBackdrop.isHomeForeground` after 900ms, and document testing every shortcut from inside another app.
- **Rule**: Never hardcode brightness max to `255` on Xiaomi devices, never rely on `startActivity` throwing to detect MIUI background-popup blocks, and keep Control Center services/prefs independent of the Island with crash-loop shutdown for both.

### 2026-12-28 - MIUI Force Dark Inverting Slider Fills & Overlay Glass + ScrollView Swipe-Up
- **Problem**: On Redmi 9i in Dark Mode, white slider fills (`#E6FFFFFF`) and `Data`/`Hotspot` circles rendered dark gray/black while `Ringer` stayed green, and a 65% black backdrop hid the blurred wallpaper. Adding a `ScrollView` for short-screen safety also risks swallowing upward close swipes.
- **Cause**: Device-side Force Dark behavior is `Unverified` until tested on Redmi 9i, but `Theme.LumenHome` lacked `android:forceDarkAllowed="false"` and overlay root views lacked `isForceDarkAllowed = false`, allowing Android 10 / MIUI 12 Force Dark heuristics to invert bright fills/circles. `ScrollView` consumes vertical drags unless parent intercepts when `!canScrollVertically(1)`.
- **Fix**: Set `android:forceDarkAllowed="false"` in `styles.xml` and `isForceDarkAllowed = false` on every overlay view (`ControlCenterPanelView`, `triggerView`, `BackdropBlurView`, `ControlGlyphView`, `VerticalSliderView`, `IslandPillView`, `pullHandleView`), switched to ~18% glass with superellipse paths, crisp `1dp` rim, white active state w/ dark icons, and ~35% backdrop veil (`dimAmount = 0.08f`). Intercepted swipe-up in `ControlCenterPanelView.onInterceptTouchEvent` whenever `!scrollView.canScrollVertically(1)` while sliders still call `requestDisallowInterceptTouchEvent(true)`.
- **Rule**: Always disable `forceDarkAllowed` in both theme and custom `TYPE_APPLICATION_OVERLAY` roots when rendering translucent white glass on Android 10 / MIUI 12; guard parent swipe-to-dismiss with `!scrollView.canScrollVertically(1)`.

### 2026-12-29 - Dual-SIM Data State, Direct Wi-Fi/BT Toggles & Status-Bar Override
- **Problem**: On Redmi 9i, Mobile Data tile always appeared off, Bluetooth needed direct toggle reliability without kicking into Settings mid-transition, swipe-up from Airplane/BT pills needed fixing, Wi-Fi required direct toggle, and users wanted an optional status-bar swipe override over MIUI's Control Center.
- **Cause**: `dataCircleBtn` was hardcoded `false` without `ACCESS_NETWORK_STATE`; `Settings.Global "mobile_data"` can be inaccurate on dual-SIM phones; `toggleBluetooth()` treated `STATE_TURNING_ON/OFF` as failure and lacked a live `ACTION_STATE_CHANGED` receiver; Android 10 blocks `WifiManager.setWifiEnabled()` when `targetSdk >= 29`; `row2H = 260dp` left tight height margin for `ScrollView.canScrollVertically(1)` and `closeSwipeThreshold = 36dp` was slightly long for top-row upward swipes.
- **Fix**: Added `ACCESS_NETWORK_STATE` + `CHANGE_WIFI_STATE`, set `targetSdk = 28` for direct `setWifiEnabled()` (with Settings fallback), read Mobile Data from `TelephonyManager.createForSubscriptionId(defaultDataSubId).isDataEnabled` (with fallback), added live panel-scoped `BroadcastReceiver`/`NetworkCallback`/`ContentObserver`, guarded BT `BUSY` state, shortened Row 2 to `196dp` (124dp media card), recorded `downX/downY` in `dispatchTouchEvent` (`24dp` threshold), and added optional zero-event `ControlCenterAccessibilityService` (`TYPE_ACCESSIBILITY_OVERLAY`, top-right 35% of status bar, `canRetrieveWindowContent=false`) while keeping the below-status-bar strip active until confirmed.
- **Rule**: On dual-SIM devices read `TelephonyManager.isDataEnabled` for the default data subscription ID; never open fallback Settings when a radio is merely mid-transition; keep Accessibility overlays strictly minimal (`canRetrieveWindowContent=false`, zero events) and remove them in landscape, screen off, and crash-loop recovery.

### 2026-12-29 - Status Bar Over Control Center, Strip Diagnostics & Stuck-Close Safety
- **Problem**: On Redmi 9i, MIUI's status bar rendered above the `TYPE_APPLICATION_OVERLAY` Control Center panel, swiping from the very top-right edge still opened MIUI's panel (cause unverified), shortcuts were cramped below a tall panel, and Home/Recents or an unfinished spring close animation could leave the overlay open or stuck.
- **Cause**: `TYPE_APPLICATION_OVERLAY` cannot cover the system status bar on Android 10. Top-edge swipe failure cause on MIUI 12 is **Unverified** until diagnostics (`enabled`, `connected`, `stripAttached`, `stripBounds`, `lastTouch`, `lastAddViewError`) are collected on device. `ControlCenterService` did not listen for `ACTION_CLOSE_SYSTEM_DIALOGS` or enforce a close timeout.
- **Fix**: Hosted `ControlCenterPanelView` as a full-screen `TYPE_ACCESSIBILITY_OVERLAY` (`FLAG_LAYOUT_IN_SCREEN | FLAG_DIM_BEHIND`, `SHORT_EDGES`, header time via `ACTION_TIME_TICK`) when Accessibility is connected, hiding the top strip while open and falling back to `TYPE_APPLICATION_OVERLAY` otherwise. Added `SHORT_EDGES` and live screen-bounds/touch/error diagnostics in `MiuiSetupActivity`. Compacted Row 1–4 (`estimatedMinPanelHeightDp = 634dp`) to fit `720x1600` without scrolling, adding Row 4 (`Screenshot`/`Lock screen` when connected, `Camera`/`Calculator` centered when off). Closed immediately on `ACTION_CLOSE_SYSTEM_DIALOGS` for both window types and added a `600ms` `removeViewImmediate` safety timeout.
- **Rule**: Never guess why an OEM system shade beats an Accessibility strip without logging real bounds, touch events, and `addView` errors; always pair overlay close animations with a bounded `removeViewImmediate` timeout and close on `ACTION_CLOSE_SYSTEM_DIALOGS`.

### 2026-12-29 - Sideloaded AccessibilityService Blocked Google Pay Payments
- **Problem**: Google Pay blocked payments on Redmi 9i while Lumen Home's `ControlCenterAccessibilityService` was enabled, even though `canRetrieveWindowContent` was `false` and the service subscribed to zero events.
- **Cause**: Payment/UPI apps treat an active AccessibilityService belonging to a sideloaded app as a screen-overlay/fraud risk regardless of its event mask.
- **Fix**: Removed `ControlCenterAccessibilityService` completely (service class, manifest declaration, XML config, string, setup row/diagnostics, top status-bar strip, Screenshot & Lock screen tiles). Kept the `72x24dp` below-status-bar `TYPE_APPLICATION_OVERLAY` trigger, extended the normal overlay panel behind the status bar (`FLAG_LAYOUT_IN_SCREEN`, `SHORT_EDGES`, `fitsSystemWindows=false`, screen-offset aligned `BackdropBlurView`), kept header live time, and filled Row 4 with `Alarm`, `Battery saver`, `Camera`, and `Calculator` (zero new permissions, safe missing-app handling).
- **Rule**: Sideloaded accessibility services can block UPI/banking apps (such as Google Pay) even when minimal — do not ship an `AccessibilityService` in Lumen Home.

### 2026-12-29 - Home Empty-Space Swipe Dispatch & QS Tile Shade Collapse
- **Problem**: Adding `onSwipeDown` only in `HomeBoard.onInterceptTouchEvent` would miss slow downward swipes on empty space; broadcasting `ACTION_CLOSE_SYSTEM_DIALOGS` from a Quick Settings tile risks MIUI ignoring it or closing our own panel.
- **Cause**: Android's `ViewGroup.dispatchTouchEvent` skips `onInterceptTouchEvent` for `ACTION_MOVE` when no child consumes `ACTION_DOWN` (`mFirstTouchTarget == null`), so empty-space moves go straight to `onTouchEvent`/`GestureDetector`. `ControlCenterService` also listens to `ACTION_CLOSE_SYSTEM_DIALOGS` to close itself on Home/Recents.
- **Fix**: Shared pure-Kotlin `HomeSwipe.classify` across both `HomeBoard.onInterceptTouchEvent` (icons/folders/cards) and `HomeActivity`'s empty-space `GestureDetector` listener (slow drag + fling, single-fire `swipeHandled` flag, vertical-dominant `48dp` threshold). Raised trigger strip height to `72x40dp` (still `10dp` clear of the `196dp` compact Island pill). Added `ControlCenterTileService` calling `startActivityAndCollapse()` with a transparent no-animation `ControlCenterLaunchActivity` (`singleInstance`, `taskAffinity=""`, `excludeFromRecents="true"`) that schedules `ControlCenterService.openPanel(app, 120L)` and finishes immediately.
- **Rule**: Handle Home empty-space drags in `onTouchEvent` (not only `onInterceptTouchEvent`), and use a transparent no-animation `startActivityAndCollapse()` trampoline from `TileService` instead of `ACTION_CLOSE_SYSTEM_DIALOGS` when the overlay itself closes on system-dialog broadcasts.



