# Lumen Home - Handoff Guide (2026-12-27)

Read this first, then agent.md, tasks/todo.md, tasks/lessons.md, tasks/planning.md, UI_TOKENS.md, docs/LumenHomeElements.md.
Where they conflict, this file and agent.md win (no RenderScript; keep cached box blur and wallpaper copy; agent.md environment and build notes are old).
The code is the truth: verify before assuming.

## Project
OriginOS 7-inspired Android launcher, package dev.orogin.lumenhome.
Kotlin, Android Views and Canvas. No Compose, WebView, AppWidgetHost or RenderScript.
Target: Redmi 9i, Android 10, MIUI 12, 32-bit armeabi-v7a, 720x1600, not rooted.
minSdk 29, targetSdk 28. Original assets and names only.

## State: 0.6.5-phase5 (versionCode 24)
Seen working on device: home, drawer, search, swipe up, crash recovery, grid, dock,
folders, drag from drawer, wallpaper, glass, reboot persistence,
clock/battery/weather cards, widget resize outline and drag-after-long-press (0.4.2),
drawer Apps/Widgets tabs and widget gallery drag-and-drop (0.4.3),
Task 3 look and two independent photo cards (0.4.4),
raw xxhdpi squircle icon filling across drawer/home/dock/folders (0.4.5),
Island Steps A & B: pill stability, pull strip, landscape hide, Liquid Glass capsule, expanded card with art/progress/controls/glow (0.5.1–0.5.2),
Control Center Step A visuals & layout (0.6.1).
Not verified on device: 0.6.2–0.6.5 Control Center changes (direct Wi-Fi via targetSdk 28 + CHANGE_WIFI_STATE, direct BT w/ BUSY guard + live receiver, live dual-SIM Mobile Data via TelephonyManager.isDataEnabled + ACCESS_NETWORK_STATE, swipe-up from Airplane/BT tiles, AccessibilityService completely removed so Google Pay / UPI apps are not blocked, normal overlay backdrop extended behind status bar w/ FLAG_LAYOUT_IN_SCREEN + SHORT_EDGES + screen-offset aligned blur crop, live header time, Row 4 tiles Alarm / Battery saver / Camera / Calculator, ACTION_CLOSE_SYSTEM_DIALOGS close, 600ms close safety timeout, Home swipe-down open w/ Toast when off/missing overlay, 72x40dp trigger strip, `"Lumen Control Center"` QS tile w/ transparent trampoline).

## Code map (app/src/main/java/dev/orogin/lumenhome)
- launcher/HomeActivity: home (swipe-up drawer, swipe-down Control Center w/ Toast when off/missing overlay), drawer, menus, image pickers (`pending_photo_id` in prefs), legacy photo migration, recovery screen (disables Island & Control Center on crash-loop), `onResume`/`onPause` syncState & `IslandBackdrop` foreground/blur updates
- launcher/Board.kt, HomeSwipe.kt: Grid, HomeBoard (vertical-dominant swipe up/down across empty space/icons/folders/cards, drag/drop, card long-press resize / move-past-slop drag, squircle folder thumbnail)
- launcher/Resize.kt: ResizeFrame
- launcher/HomeBoard.kt: appItem (label shadow, 6dp gap), FolderView
- launcher/Cards.kt, Widgets.kt: restyled cards, per-card photo file helper, Open-Meteo weather
- launcher/DrawerView, AppList.kt, AppLoader.kt: drawer Apps/Widgets tabs, search, live card gallery, adapter (6dp gap), raw xxhdpi squircle icon loader & `_sq2` cache
- launcher/SlotLayout.kt: layout model; launcher/Glass.kt: wallpaper, cached box blur, 3-stop rim & inner sheen GlassDrawable
- launcher/MiuiSetupActivity: Autostart, battery, gesture notice, Island toggle, Control Center toggle, overlay, background pop-up, notification access, WRITE_SETTINGS, DND access, and last 5 Island hide reasons (no accessibility row)
- island/: IslandMath, IslandPrefs, IslandBackdrop, MediaState, MediaArt, MediaTracker (shared with Control Center), IslandNotificationListener (media sessions only), IslandPillView (`isForceDarkAllowed=false`), IslandOverlayService (`pullHandleView` `isForceDarkAllowed=false`)
- controlcenter/: ControlCenterMath (`backdropCrop`, `estimatedMinPanelHeightDp`, `shouldCloseOnSystemDialog`, `72x40dp` trigger), ControlCenterPrefs, SystemControls (`targetSdk 28` direct Wi-Fi + BT `ToggleResult` + dual-SIM `TelephonyManager.isDataEnabled` + Alarm/Battery saver/Camera/Calculator intents + live radio/network/data callbacks while open), ControlGlass (`BackdropBlurView` screen-offset aligned, Alarm/Battery saver/Camera/Calculator icons), ControlCenterPanelView (`fitsSystemWindows=false`, header time/date/battery/Settings, compact 184dp Row 2 w/ 118dp media card, Row 3 + Row 4 fitting 720x1600), ControlCenterService (`TYPE_APPLICATION_OVERLAY` w/ `FLAG_LAYOUT_IN_SCREEN` + `SHORT_EDGES`, `72x40dp` below-status-bar strip, `openPanel(context, delayMs)`, `ACTION_TIME_TICK`, `ACTION_CLOSE_SYSTEM_DIALOGS`, 600ms close timeout), ControlCenterTileService + ControlCenterLaunchActivity (QS tile `"Lumen Control Center"` w/ transparent `startActivityAndCollapse()` trampoline)

## Data (do not break existing saves)
SharedPreferences lumen_layout, key "slots", one "slot value" per line.
Slots 0-19 grid (4x5), 20-23 dock. App = flattened component.
Folder = components joined by '|', max 9. Card = #type#w#h (or #photo#w#h#id for photo cards; clock, battery, weather, photo).
Weather prefs: lumen_weather. Pending picker id: lumen_layout key "pending_photo_id".
Island prefs: lumen_island keys "enabled" (default false; turned off on crash-loop recovery) and "hide_reasons" (last 5 timestamped technical codes).
Control Center prefs: lumen_control_center key "enabled" (default false; turned off on crash-loop recovery).
Images: filesDir/wallpaper.jpg, filesDir/photo_<id>.jpg (legacy photo.jpg migrated and removed once copied).

## Build and release
Bump versionCode and versionName, commit, push an annotated v* tag.
GitHub Actions runs tests, lint and assembleDebug, then publishes the APK release.
Check `gh run list`; if no run started: `gh workflow run build.yml --ref <tag>`.
Keep the committed debug keystore so updates install over the app.

## Rules
- One task at a time. Small diffs. Do not rewrite working code.
- Keep existing features working; add unit tests for SlotLayout changes.
- Never say something works on device until the user confirms it.
- Ask before adding dependencies, permissions or scope.
- After each task update tasks/todo.md, lessons.md (Problem/Cause/Fix/Rule),
  planning.md and this file, then STOP with the APK link and a test checklist.
- Swipe gestures, not on-screen buttons.

## Next tasks, in order
1. Fix resize. Long-press and release on a card must show an outline with 4 drag
   handles (like Android's Google search widget); long-press and move drags it.
   Snap to cells, min 2x1, no overlap. Unconfirmed suspect: the "still" check in
   Board.kt compares ACTION_DRAG_STARTED and DROP coordinates. Consider showing the
   outline on long-press and starting drag only after movement past touch slop.
2. Drawer gets two tabs, (Apps) (Widgets). Widgets tab: searchable gallery with live
   previews and names of our cards; long-press a preview and drag it onto home.
   Then remove "Add widget" from the home menu. Own widgets only for now.
3. Restyle cards toward OriginOS: big stacked clock, battery ring, large temperature.
4. Phase 4 Island: compact pill below the status bar, expands to a rounded card with
   album art, title, progress, prev/play/next and art-colored glow; timers from
   notification actions.
5. Phase 5 Control Center: side swipe; two-column rounded tiles, media card, tall
   volume and brightness sliders, square toggles. No root: system panels for Wi-Fi,
   data, hotspot, airplane, location. Shizuku optional only.
6. Phase 6 live wallpaper, Phase 7 polish (see planning.md).
