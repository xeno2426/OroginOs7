# OriginOS 7 — UI Design Tokens & Engineering Specification (`UI_TOKENS.md`)

> **Version:** 1.0 (OriginOS 7 Reference)
> **Source Alignment:** Derived from official vivo OriginOS 7 design language (*Dynamic Translucent Material*, *Dynamic Glow*, *Origin Animation*, *Origin Island*, *Immersive Home*, *Control Center*, *StickIt*, *Wiggle/Glint/Pet Pals*, *Origin Workbench*) and direct UI reference captures.
> **Target Stack:** Native Android (Kotlin, Android Views / Custom Canvas, `androidx.dynamicanimation`, API 29+ / 60fps mobile target).

---

## 0. AI Agent Directives (Anti-Hallucination Contract)

> **Precedence:** `agent.md` (platform, permission, performance and branding rules) overrides this file. This file is the visual spec only. It does not add features to any phase. User-facing names and assets must be original (use "Island", never vivo names).

When generating UI code, XML layouts, or custom `View` / `Drawable` classes for this launcher, **strictly obey these rules**:

1. **Tokens Over Guesses:** Treat attached screenshots as *aesthetic and spatial references*, and this file (`UI_TOKENS.md`) as the **visual source of truth** for all dimensions (`dp`/`sp`), corner radii, alpha values, colors, and spring physics.
2. **Never Use Flat Gray for Glass:** OriginOS 7 "Liquid Glass" is **never** a flat semi-transparent rectangle. Every glass surface MUST combine:
   - A blurred/frosted backdrop layer (or sampled cached wallpaper blur),
   - A subtle tinted translucent fill, AND
   - A directional **1dp specular rim border** (bright top-left → soft transparent middle → subtle bottom-right edge).
3. **Never Substitute Linear/Ease Curves for Springs:** All interactive motions (app open/close, folder expand, Control Center pull, Origin Island morph, page snap) MUST use physics-based `SpringAnimation` with the exact stiffness and damping tokens in Section 7.
4. **Strict Interruptibility:** Never lock touch input during an animation. Every transition must be immediately interruptible and redirectable mid-flight (*Seamless Interaction*).
5. **No Unsupported API Hallucinations:** Do NOT assume Android 12+ `RenderEffect` is universally available. Always provide a fast **downsampled cached bitmap blur** fallback for Android 10–11 (API 29–30) so the launcher holds a locked 60fps.

---

## 1. Visual Texture & Dynamic Translucent Material ("Liquid Glass")

OriginOS 7 defines three official interface material presets under **Visual Texture**: `Realistic`, `Natural`, and `Soft`. Implement a global `MaterialPreset` enum so every surface reads from a single theme controller.

### 1.1 Material Preset Tokens

| Token | `REALISTIC` (High Refraction) | `NATURAL` (Default Balanced) | `SOFT` (Mist / Matte) |
| :--- | :--- | :--- | :--- |
| `glass.blur.radius` | `24dp` | `18dp` | `12dp` |
| `glass.blur.downsample` | `4x` (1/4 res) | `6x` (1/6 res) | `8x` (1/8 res) |
| `glass.fill.light` | `#33FFFFFF` (20% white) | `#29FFFFFF` (16% white) | `#40F4F6FA` (25% mist) |
| `glass.fill.dark` | `#4D141820` (30% slate) | `#5912151C` (35% slate) | `#73181C24` (45% matte) |
| `glass.border.width` | `1.2dp` | `1.0dp` | `0.8dp` |
| `glass.border.topLeft` | `#73FFFFFF` (45% white) | `#59FFFFFF` (35% white) | `#38FFFFFF` (22% white) |
| `glass.border.mid` | `#0DFFFFFF` (5% white) | `#08FFFFFF` (3% white) | `#00FFFFFF` (0%) |
| `glass.border.bottomRight` | `#33FFFFFF` (20% white) | `#1FFFFFFF` (12% white) | `#14FFFFFF` (8% white) |
| `glass.innerShadow.alpha` | `0.18` | `0.12` | `0.06` |
| `glass.elevation.shadow` | `0dp 8dp 24dp #26000000` | `0dp 6dp 18dp #1F000000` | `0dp 4dp 12dp #14000000` |

### 1.2 Specular Border Gradient Direction
- **Angle:** `135°` (Top-Left to Bottom-Right) by default.
- **Gradient Stops (3-point `LinearGradient`):**
  - `0.0f` → `glass.border.topLeft`
  - `0.48f` → `glass.border.mid`
  - `1.0f` → `glass.border.bottomRight`

### 1.3 Dynamic Glow (Touch & Motion-Reactive Lighting)
Light follows taps, swipes, and switches in real time.
- `glow.tap.color`: `#4DFFFFFF` (Light wallpaper) / `#66A8D1FF` (Dark/tinted mode)
- `glow.tap.radius`: `1.35 × view.width` (radial gradient centered on touch `(x, y)`)
- `glow.tap.duration.in`: `120ms` (fast bloom on `ACTION_DOWN`)
- `glow.tap.duration.out`: `320ms` (smooth exponential decay on `ACTION_UP`)
- `glow.edge.swipeAlpha`: `0.28f` max rim boost on the leading edge of a folder, dock, or Control Center tile during active drag.
- `glow.toggle.activeFill`: `#FF2E7CF6` (Origin Blue) with soft outer halo `#4D2E7CF6` (`blur = 10dp`).

---

## 2. Color System & Semantic Tokens

| Semantic Token | Light / Bright Wallpaper | Dark / Night Wallpaper | Usage |
| :--- | :--- | :--- | :--- |
| `color.accent.primary` | `#007AFF` / `#2E7CF6` | `#4D9BFF` | Active toggles, sliders, Origin Island highlights |
| `color.accent.warm` | `#FF9500` | `#FFB340` | Sunrise arc, battery warnings, media accents |
| `color.accent.success` | `#34C759` | `#4CD964` | Charging pill, headset connected, health steps |
| `color.accent.danger` | `#FF3B30` | `#FF5E57` | Edit mode minus badges, recording dot, alerts |
| `color.text.primary` | `#FFFFFFFF` (with shadow) | `#F5FFFFFF` | Icon labels, clock digits, active card titles |
| `color.text.secondary` | `#CCFFFFFF` | `#A6FFFFFF` | Weather subtitle, media artist, widget captions |
| `color.text.tertiary` | `#8CFFFFFF` | `#73FFFFFF` | Inactive hints, search placeholder |
| `color.scrim.backdrop` | `#40000000` (25%) | `#66000000` (40%) | Control Center / open folder background dim |
| `color.island.bg` | `#F20A0C10` (95% obsidian) | `#F5080A0E` (96% obsidian) | Origin Island core pill surface |
| `color.island.border` | `#2EFFFFFF` (18% white) | `#26FFFFFF` (15% white) | 0.8dp hairline around Origin Island |

> **Legibility Rule:** When `color.text.primary` sits directly over a wallpaper (icon labels, home clock), apply a subtle drop shadow: `dx=0dp, dy=1dp, radius=3dp, color=#59000000`.

---

## 3. Typography Scale

Use the system `sans-serif` (Roboto) family. Do not bundle fonts. Enable `fontFeatureSettings = "tnum"` (tabular numerals) on all clocks, timers, battery percentages, and Origin Island counters to prevent horizontal jitter.

| Token | Size (`sp`) | Weight | Line Height | Letter Spacing | Usage |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `type.clock.lockscreen` | `84sp` | `600–800` (customizable) | `88sp` | `-0.04em` | Lock screen Glass Clock (depth-masked) |
| `type.clock.home` | `52sp` | `500` | `56sp` | `-0.03em` | Global home screen hero clock |
| `type.widget.metric` | `28sp` | `600` | `32sp` | `-0.02em` | Weather temp, steps count, battery % |
| `type.title.card` | `16sp` | `600` | `20sp` | `-0.01em` | Folder title, Control Center media title |
| `type.body.regular` | `14sp` | `500` | `18sp` | `0em` | Origin Island expanded body, settings row |
| `type.label.icon` | `11.5sp` | `500` | `14sp` | `0.01em` | Home screen app icon labels (max 1 line, ellipsize end) |
| `type.label.micro` | `10sp` | `600` | `12sp` | `0.02em` | Control Center toggle labels, status badges |

---

## 4. Layout Grid, Spacing & Shape Geometry

### 4.1 Home Screen Grid Tokens
- `grid.columns.default`: `4` (optional `5` in launcher settings)
- `grid.rows.default`: `6` (excluding floating dock)
- `grid.padding.horizontal`: `16dp`
- `grid.padding.top`: `statusBarHeight + 12dp`
- `grid.gutter.horizontal`: `12dp`
- `grid.gutter.vertical`: `14dp`
- `grid.pageIndicator.height`: `18dp`
- `grid.pageIndicator.dotSize`: `5dp` (inactive `#59FFFFFF`), active pill `14dp × 5dp` (`#FFFFFFFF`)

### 4.2 Shape & Corner Radius Tokens
OriginOS 7 avoids sharp corners and basic circular arcs where possible—prefer **continuous squircle curves** (superellipse `n ≈ 4.5` or smooth Bezier approximation) on icons and large cards.

| Token | Value | Applies To |
| :--- | :--- | :--- |
| `radius.icon.squircle` | `24%` of icon width (e.g., `13.5dp` for `56dp` icon) | All home screen & drawer app icons |
| `radius.card.large` | `26dp` | 2×2 widgets, 2×2 enlarged folders, Control Center 2×2 blocks |
| `radius.card.medium` | `20dp` | 4×1 / 4×2 media cards, Origin Island expanded card, Workbench cards |
| `radius.pill.full` | `999dp` (`height / 2`) | Floating dock, search pill, 1×3 pill folders, vertical sliders, Origin Island compact pill |
| `radius.toggle.circle` | `50%` | Control Center 4-column quick toggles |

---

## 5. Core Component Specifications

### 5.1 Origin Island (Dynamic Pill & Live Activities)
Horizontally centered, strictly **below** `max(statusBarHeight, cutout.safeInsetTop)`. Top margins below are measured from that line (overlays cannot draw over the status bar).

| State | Width | Height | Corner Radius | Top Margin | Behavior |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `IDLE` (Hidden) | `0dp` | `0dp` | `0dp` | `8dp` | Invisible when no live activity is active |
| `COMPACT_PILL` | `124dp – 196dp` (wrap content) | `34dp` | `17dp` (full pill) | `8dp` | Left: app/device icon (`20dp`); Right: waveform, timer, or audio device ring |
| `DUAL_SPLIT` | Primary `136dp` + `8dp` gap + Secondary `34dp` circle | `34dp` | `17dp` | `8dp` | Two concurrent activities; separates/merges via *Fluid Motion* droplet bridge |
| `EXPANDED_CARD` | `screenWidth - 24dp` (max `360dp`) | `104dp – 164dp` (wrap) | `28dp` | `8dp` | Triggered on tap/long-press; reveals media scrubber, Snap & Go ticket card, or quick actions |

- **Audio Status:** Original vector earbud icon on connection. Battery arc only if a public API provides the level.
- **Gestures:** Tap → open source app; Long-press → toggle `EXPANDED_CARD`; Swipe left/right → cycle/dismiss active pill.

### 5.2 Immersive Home & Icon Styling Engine
- **Icon Size:** `56dp × 56dp` (4-column grid) or `50dp × 50dp` (5-column grid).
- **Icon Label Gap:** `6dp` below icon.

### 5.3 Floating Glass Dock & Search Pill
- **Floating Dock:**
  - Margin Bottom: `navigationBarHeight + 10dp`
  - Horizontal Margin: `14dp`
  - Height: `76dp`
  - Corner Radius: `38dp` (full capsule)
  - Capacity: `4` or `5` icons (`52dp × 52dp`, no text labels)
  - Surface: Active `MaterialPreset` glass + `1dp` specular rim.
- **Floating Search Pill:**
  - Position: Centered `12dp` above the top edge of the Floating Dock.
  - Size: `86dp × 28dp` (compact) or `112dp × 30dp` (with mic/lens icon).
  - Corner Radius: `15dp` (full pill).
  - Content: `13dp` magnifying glass icon + `"Search"` (`11.5sp`, `#D9FFFFFF`).

### 5.4 Folders
- Standard glass folder (Phase 2), corner radius `26dp`, internal padding `12dp`.
- **Folder Lighting:** Tapping inside triggers a *Dynamic Glow* ripple clipped to the folder's rounded outline.

### 5.5 Liquid Glass Widgets
- **Standard Widget Grid Sizes:** `2×2` (Weather, Clock, Steps, Circular Battery), `4×1` (Sunrise Arc / Compact Media), `4×2` (Full Media Player + Controls), `2×1` (Compact Dark-Glass Spotify/Status Pill).
- **Widget Internal Padding:** `14dp` for `2×2` and `4×2`; `10dp` horizontal / `8dp` vertical for `2×1` and `4×1`.
- **Interactive Controls:** Widgets support inline touch targets (play/pause, toggle switches) without launching the host app.

### 5.6 Control Center Overlay
Opened by a configurable **side-edge swipe**.
- **Backdrop:** Cached blurred wallpaper (never a screen snapshot) + `color.scrim.backdrop`.
- **Layout Grid (4-column modular architecture, `12dp` gutter, `16dp` outer horizontal margin):**
  1. **Header Bar (`44dp`):** Date/time on left; Edit pencil icon + Settings gear icon (`36dp` circular glass buttons) on right.
  2. **Top Row (2×2 Hero Cards, height `148dp`):**
     - Left (`2 cols`): **Connectivity 2×2 Card** (Wi-Fi and Mobile Data open Settings Panels; Bluetooth toggles; Hotspot opens Settings) or two stacked `2×1` wide pill toggles (`height = 68dp`).
     - Right (`2 cols`): **Resizable Media Player Card** (album art thumbnail `44dp` radius `10dp`, track title, prev/play/next buttons, expandable output switcher).
  3. **Middle Row (Sliders + Utility Block, height `148dp`):**
     - Left (`2 cols`): Two tall **Vertical Capsule Sliders** side-by-side (`width = 68dp`, `height = 148dp`, `radius = 34dp`, `12dp` gap) for **Brightness** and **Volume**. Filled progress rises smoothly from the bottom with an icon anchored `16dp` from bottom.
     - Right (`2 cols`): Stacked utility pills (e.g., **Device Battery Bar**, **Rotation**, **Dark Mode** shortcut to Display Settings).
  4. **Quick Toggle Grid:** 4-column rows of circular glass buttons (`64dp × 64dp`, `radius = 32dp`), with `10sp` label `6dp` below (optional).
- **Edit Mode:** Long-press any card or tap the header pencil icon → all cards gently jiggle (`±1.2°` oscillation), show a top-left `20dp` red/gray minus (`−`) badge to remove, and support drag-and-drop reordering with spring displacement.

---

## 6. Origin Animation & Physics Tokens

Use `androidx.dynamicanimation.animation.SpringAnimation` and `SpringForce`. **Never use `LinearInterpolator` for UI movement.**

### 6.1 Spring Physics Presets

| Preset Token | Stiffness (`STIFFNESS`) | Damping Ratio (`DAMPING_RATIO`) | Use Case |
| :--- | :--- | :--- | :--- |
| `spring.snappy` | `650f` | `0.82f` | Icon tap rebound, toggle switch, Origin Island compact pop |
| `spring.fluid` | `380f` | `0.78f` | App launch/close, folder open/close, Origin Island expand |
| `spring.bouncy` | `280f` | `0.62f` | Wiggle wallpaper, StickIt drop settle, overscroll rubber-band |
| `spring.gentle` | `220f` | `0.90f` | Control Center pull settle, page swipe settle, Workbench stack |

### 6.2 Velocity-Sensitive Scaling (Official OriginOS 7 Feel)
- Pass actual `VelocityTracker` px/sec directly into `SpringAnimation.setStartVelocity(vx / vy)`.
- **Fast swipe (`|v| > 2400 px/s`):** Temporarily boost stiffness by `+20%` and damping to `0.88f` for a crisp, zero-wobble snap.
- **Slow drag (`|v| < 600 px/s`):** Use base `spring.fluid` or `spring.bouncy` so the element settles with a soft, tactile bounce.

### 6.3 Fluid Motion (Droplet Morphing & One-Shot Transitions)
- **App Launch:** Use `ActivityOptions.makeClipRevealAnimation` from the icon bounds. The close animation is system-controlled.
- **Droplet Merge / Separate (Origin Island & Folders):**
  - When a secondary pill splits from Origin Island, stretch `scaleX = 1.12f` and `scaleY = 0.92f` during separation (`0–40%` progress), then snap back to `1.0f` via `spring.snappy`.
- **Seamless Interaction (Gesture Routing):**
  - Horizontal vs. Vertical touch slop: `8dp`.
  - Allow mid-gesture axis handoff: if the user begins a home page horizontal swipe and immediately pulls down, cancel the horizontal spring and hand off `y` displacement smoothly to the Search sheet.
- **Blur Transition Timing:**
  - Animate backdrop blur intensity from `0% → 100%` tied directly to gesture progress `p ∈ [0f, 1f]` (no delayed post-drop blur pop-in).

---

## 7. Android 10+ (API 29) 60fps Implementation Guardrails

To maintain a locked **60fps (16.6ms frame budget)** on mid-range/entry-level Android 10 hardware without `RenderEffect`:

1. **Cached Downsampled Wallpaper Blur (Zero Per-Frame Blur Cost):**
   - On wallpaper change (or launcher startup), capture the wallpaper bitmap once, downsample it by `6x–8x` (e.g., `120×260px`), apply a pure-Kotlin **StackBlur** pass once (no RenderScript) on a background thread, and cache the resulting `Bitmap` in memory (active material preset only).
   - Each glass `View` (dock, widget, folder, Control Center tile) draws only its exact screen-coordinate crop (`Canvas.drawBitmap(blurredBg, srcRect, dstRect, paint)`) clipped to its rounded `Path`, then overlays the translucent fill and `1dp` specular `LinearGradient` stroke.
2. **Pre-Allocate `Paint`, `Path`, and `RectF`:**
   - **NEVER** allocate `Paint`, `Path`, `RectF`, or `LinearGradient` inside `onDraw()`. Recompute shaders only in `onSizeChanged()` or when `MaterialPreset` / time-of-day changes.
3. **Layer Hygiene:**
   - Use `View.LAYER_TYPE_HARDWARE` *only* during active spring transitions (e.g., opening a folder or dragging Control Center), then reset to `View.LAYER_TYPE_NONE` on `OnAnimationEndListener` to conserve GPU texture memory.
4. **Clip-Path Optimization:**
   - Prefer `ViewOutlineProvider` + `clipToOutline = true` for standard rounded rectangles/pills (hardware-accelerated without alpha-mask overhead); reserve `Canvas.clipPath()` strictly for custom squircle curves if needed.
5. **Strict View Hierarchy:**
   - Keep home screen page layouts flat (`FrameLayout` / custom `CellLayout` with direct absolute positioning) — avoid nested `LinearLayout` or `ConstraintLayout` chains inside scrolling pages.

---

## 8. Deferred / Not Supported
Do not build these unless the user adds them to a phase:
- **Not realistic for a normal sideloaded app:** multitasking workbench, custom lock screen themes, screenshot or clipboard detection, full app close morphing, flashlight intensity on API 29.
- **Extra scope:** time-of-day icon lighting, icon packs, tinted icon styles, enlarged folders, stickers, Control Center separate/combined modes.
