# Agent Guide — Lumen Home (OriginOS 7-Inspired Launcher & UI Suite)

> Read `agent.md`, `tasks/todo.md`, and `tasks/lessons.md` at the start of **every** session before making changes.
> For any UI work also read `UI_TOKENS.md` (visual spec). This file overrides it on conflicts.

## Current Environment (2026-12-26)

- The Codespace is out of quota. The user runs git from **Termux** on the phone.
- APKs are built and released by GitHub Actions (`.github/workflows/build.yml`) when a `v*` tag is pushed. This replaces the Codespace steps in section 7 for now.
- The Redmi 9i runs a **32-bit** userspace (`armeabi-v7a`). Any native library must include that ABI.

## 1. Project Brief

Build **Lumen Home** (working name — original assets and branding only), an OriginOS 7-inspired Android launcher and modular UI suite engineered specifically for a budget Android 10 / MIUI 12 handset.

- **Target Device**: Redmi 9i (MediaTek Helio G25 / Cortex-A53 octa-core, PowerVR GE8320 GPU, 720×1600 HD+, 60Hz, waterdrop notch, non-rooted)
- **OS / Firmware**: Android 10 (API 29), MIUI 12
- **Distribution**: Sideloaded debug-signed APK from a private repository (fixed debug keystore committed to the repo so updates install cleanly over previous builds)
- **Development Environment**: GitHub Codespace using Gradle CLI only (no Android Studio, no emulator, no ADB). All on-device testing is performed manually by the user.

## 2. Architecture

Single `:app` Gradle module with strict package-level boundaries (acyclic dependency rule: `feature/*` → `core/*`; features do not reach into each other's internals except through explicit interfaces).

```text
app/src/main/java/dev/orogin/lumenhome/
├── core/
│   ├── concurrent/     # Bounded Executors (io, icon, blur) & main-thread Handler dispatch
│   ├── diag/           # UncaughtExceptionHandler, crash-loop counter, crash log viewer/share, FPS/PSS overlay
│   ├── glass/          # Wallpaper source store, downscale once, StackBlur, crop cache, GlassDrawable/View
│   ├── miui/           # MIUI 12 detection, permission probes, Settings intents, setup screen & disclaimers
│   ├── prefs/          # Versioned atomic JSON/SharedPreferences persistence
│   └── ui/             # Design tokens, SpringAnimation presets, insets/cutout helpers, original drawables
├── launcher/           # Phase 1 & 2: HOME Activity, workspace grid, dock, folders, drawer, search, icon cache, recovery
├── widgets/            # Phase 3: Native View widgets (clock, battery, Open-Meteo weather, media)
├── island/             # Phase 4: NotificationListenerService, MediaSessionManager, TYPE_APPLICATION_OVERLAY pill
├── controlcenter/      # Phase 5: Edge swipe handle, Control Center shade, public API/Panel backend, optional Shizuku
└── wallpaper/          # Phase 6: WallpaperService (Canvas parallax + optional GL ES 2.0 fallback), shared offset mapper
```

See [tasks/planning.md](tasks/planning.md) for module responsibilities, permissions by phase, risks, fallbacks, and architecture decisions.

## 3. Tech Stack & Dependency Policy

- **Language**: Kotlin
- **UI**: Android `View` system, `Canvas`, `ViewPropertyAnimator`, `SpringAnimation`, `RecyclerView`
- **Allowed Minimal Dependencies** (added only in the phase that needs them):
  - Kotlin stdlib
  - `androidx.core:core-ktx`
  - `androidx.recyclerview:recyclerview`
  - `androidx.dynamicanimation:dynamicanimation`
  - JUnit 4 (unit tests for pure Kotlin logic)
  - *Optional in Phase 5 only*: Shizuku API (behind an isolated interface; app must build/run fully without Shizuku installed)
- **Strictly Forbidden**:
  - Jetpack Compose
  - `WebView`
  - `AppWidgetHost`
  - `RenderScript`
  - Heavy frameworks/libraries by default (Retrofit, OkHttp, Glide/Coil, Room, Dagger/Hilt, RxJava, Lottie). Network uses `HttpURLConnection`; persistence uses atomic files + `SharedPreferences`; concurrency uses bounded `ExecutorService` + `Handler`.

## 4. Platform & Design Constraints

- `minSdk = 29`, `targetSdk = 29` (`compileSdk = 34` for modern stable AndroidX; strict API 29 runtime lint — never call API 30+ without guarding, and target Android 10 semantics).
- **No root assumed**. Handle every denied or MIUI-revoked permission gracefully with clear UI states and re-entry links to settings.
- **No Vivo/OriginOS IP**: Original vector icons, procedural/in-app wallpapers, system Roboto/sans-serif fonts, original copy and branding only. Do not copy Vivo icons, wallpapers, fonts, sounds, or trademarks.
- **MIUI 12 Transparency**: Introduce setup rows only when the manifest declares them — Phase 1 shows **only** Autostart, Battery saver ("No restrictions"), and the gesture navigation notice; Phase 4 adds Overlay, Background pop-up, and Notification access rows and tests. Flag MIUI 12 limitations honestly (e.g., third-party launcher gesture navigation restrictions, overlay cannot draw over the status bar, lock screen live wallpaper limits) instead of silently attempting brittle workarounds.

## 5. Performance Budgets (Redmi 9i — Helio G25 / PowerVR GE8320)

| Metric | Budget | Notes |
|---|---|---|
| Frame time | `< 16.6 ms` (60Hz) | Aim `<= 12 ms` p95 for headroom during fling/spring/drawer transitions |
| Idle memory (PSS) | `< 100 MB` | Aim `<= 65 MB` baseline (launcher + icon cache + glass cache + idle overlay) |
| Allocations in `onDraw` | `0` | Preallocate `Paint`, `Rect`, `RectF`, `Path`, `Matrix`, `IntArray`, shaders |
| Disk / bitmap / network on main thread | `0` | All I/O, decode, blur, icon rendering, JSON parsing, HTTP run on worker executors |
| Background sensors / animations / polling | `0` | Unregister listeners, cancel animators, stop ticks whenever invisible or screen off |
| Overdraw | Minimal | Avoid full-screen stacked alpha layers, large `BlurMaskFilter`, software layers on scrolling views |

### Graphics Rules for PowerVR GE8320 & 720×1600
- Downscale wallpaper **once** (e.g., ~180px wide preserving aspect ratio ≈ 180×400, ~288KB `ARGB_8888`).
- Run pure-Kotlin integer StackBlur **off-thread** and cache by `(wallpaperVersion, blurRadius, scaleFactor)`.
- Draw the wallpaper inside `HomeActivity` itself (Phase 2) using the same copied wallpaper image (or procedural default) and the exact same crop mapping as `GlassBlurCache` so blur crops always align; in Phase 6, when our live wallpaper is active, switch `HomeActivity` to a transparent window showing it.
- Draw glass behind folders, drawer, and panels as **cropped regions** of the cached blurred bitmap + translucent tint + preallocated `1dp` gradient border. Never blur live per frame.
- Avoid keeping full-resolution `ARGB_8888` wallpaper copies unnecessarily (720×1600 `ARGB_8888` ≈ 4.6MB each; `RGB_565` ≈ 2.3MB).

## 6. Coding Rules

1. **No allocations in `onDraw` / `draw`**: No `new`/`Paint()`/`Rect()`/`Path()`/`LinearGradient()`/string formatting/boxing loops/iterators creating garbage inside draw paths or `Choreographer` callbacks.
2. **Thread safety**: Guard all disk reads/writes, `BitmapFactory`, icon rendering, blur, and network work behind named executors. Post UI updates via main-thread `Handler` with lifecycle/generation checks to discard stale results.
3. **Recycle & cache carefully**: Never hold unbounded `Drawable` or `Bitmap` references; size icon caches explicitly (pixel dimensions + LRU cap) and handle `onTrimMemory`.
4. **Defensive Android 10 / MIUI calls**: Wrap optional system intents (`startActivity`), `CameraManager.setTorchMode`, `WallpaperManager`, `NotificationListenerService`, and `TYPE_APPLICATION_OVERLAY` operations in explicit exception handlers (`SecurityException`, `ActivityNotFoundException`, `IllegalStateException`, `CameraAccessException`). Never crash on denied permissions or MIUI firmware quirks.
5. **Synchronous crash recording**: Crash handler must persist crash state using `commit()` (never `apply()`) before delegating or exiting so crash-loop recovery reliably sees repeated crashes.
6. **Insets & cutout**: Never hardcode notch/status bar heights; read `WindowInsets` / `displayCutout` with safe resource fallback (`status_bar_height`) and re-read on `onConfigurationChanged` (handles MIUI notch-hide mode).
7. **Small, focused changes**: Keep commits and edits scoped strictly to the active phase. Do not speculatively build features belonging to later phases.
8. **Log mistakes**: Any build error, bug, performance regression, or user correction gets appended to [tasks/lessons.md](tasks/lessons.md) using `Problem / Cause / Fix / Rule`.
9. **Honesty about device verification**: Because there is no emulator or ADB in Codespaces, never claim a feature, animation, permission flow, or FPS budget "works on device" until the user explicitly confirms it after testing on the Redmi 9i.

## 7. Build Environment & Commands

> **Codespace Environment Notes (discovered 2026-12-24; verify in Phase 0)**:
> - Default `java` on `PATH` is OpenJDK 25 (`/usr/local/sdkman/candidates/java/25.0.5.0+2-ms`), which should **not** be used for AGP 8.x builds.
> - **JDK 17** is installed at `/usr/lib/jvm/java-17-openjdk-amd64` (recommended for Gradle/AGP).
> - **JDK 21** is installed at `/usr/local/sdkman/candidates/java/21.0.13.0+2-ms`.
> - `ANDROID_HOME` is `/home/codespace/android-sdk` (verify `platforms/` and `build-tools/` exist in Phase 0).
> - System `gradle -v` reported `libnative-platform.so` load failure in initial inspection; Phase 0 must establish a working Gradle wrapper (`./gradlew`).

Once Phase 0 generates the Gradle wrapper:

```bash
# Always pin JDK 17
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64

# Debug APK build (fixed committed keystore -> safe sideload upgrades)
./gradlew assembleDebug

# Unit tests & lint
./gradlew testDebugUnitTest lintDebug

# Clean build when diagnosing stale caches
./gradlew clean assembleDebug
```

- **Expected APK output path**: `app/build/outputs/apk/debug/app-debug.apk`
- **Fixed debug keystore**: `keystore/debug.keystore` (committed intentionally to this private repo; never reuse for public store release).

## 8. Session Workflow Rules

1. **Start of every session**: Read `agent.md`, `tasks/todo.md`, and `tasks/lessons.md`.
2. **One phase at a time**: Work strictly on the single active phase. Do not start the next phase early.
3. **Track progress**: Keep `tasks/todo.md` updated as tasks complete.
4. **End of every phase**:
   - Bump `versionCode` (monotonically increasing per release) and `versionName` (e.g., `0.1.0-phase0`, `0.2.0-phase1`, ...).
   - Complete a clean `./gradlew assembleDebug` (and relevant unit tests / lint).
   - Upload `app/build/outputs/apk/debug/app-debug.apk` to a new GitHub Release in this repo using `gh release create <tag> ...` with a new tag (e.g., `v0.1.0-phase0`) and include the release/download link in the final message.
   - Provide the exact **APK path** (`app/build/outputs/apk/debug/app-debug.apk`) and the **GitHub Release download link**.
   - Provide a concise **manual on-device test checklist** for Redmi 9i / MIUI 12.
   - Record any bugs/fixes/corrections in `tasks/lessons.md`.
   - **STOP** and wait for the user to reply before beginning the next phase.
5. **No unverified claims**: Mark automated build/test checks as verified; mark all on-device runtime, visual, gesture, MIUI, and FPS/memory behaviors as **awaiting user test on device**.
