# LumenHome Launcher — Liquid Glass UI Improvement Spec (Android 10 / API 29)

This document outlines visual, layout, and rendering upgrades to transition the launcher UI from basic **frosted glass** to a crisp, high-contrast **Liquid Glass** aesthetic while maintaining smooth 60fps performance on Android 10 (API 29) hardware (e.g., MediaTek Helio G25 / PowerVR GE8320).

---

## 1. Android 10 (API 29) Rendering Strategy

Android 10 does not natively include `RenderEffect` (API 31), `Window.setBackgroundBlurRadius()` (API 31), or AGSL `RuntimeShader` (API 33). To achieve a convincing Liquid Glass look without dropping frames:

* **Cached Blurred Wallpaper (Recommended for 60fps):**
  1. Fetch the active wallpaper bitmap once (and refresh only on wallpaper change).
  2. Downscale the bitmap to `1/4` or `1/8` resolution to minimise memory and GPU overhead.
  3. Apply a single-pass blur using **RenderScript** (`ScriptIntrinsicBlur`) or a fast **StackBlur** implementation.
  4. Cache the resulting blurred bitmap in memory and clip/draw the corresponding region behind glass surfaces (clock widget, folders, dock).
* **Layered Optical Styling:** Simulate thick, curved glass using multi-layer `Canvas` drawing (base tint + inner surface sheen + directional specular rim stroke).
* **Avoid Live GLSL Refraction Behind Scrolling UI:** While OpenGL ES 2.0/3.0 fragment shaders are available on API 29, running live multi-pass refraction shaders behind scrolling home screen elements will cause frame drops on low-end GPUs.

---

## 2. Core UI & Visual Improvements

### 2.1 Add a Specular Rim Border (Highest Priority)
**Current issue:** The clock widget, folder container, and bottom dock have flat edges that blend into dark wallpapers, making the dock appear nearly solid black.

**Fix:** Draw a `1dp` to `1.5dp` **linear gradient stroke** around every glass container (clock, folders, dock) to simulate light catching a bevelled glass edge.

| Property | Recommended Value |
| :--- | :--- |
| Stroke Width | `1dp` – `1.5dp` |
| Gradient Direction | Top-Left `(0, 0)` → Bottom-Right `(width, height)` |
| Top-Left Stop (0%) | `#55FFFFFF` (bright specular highlight) |
| Mid Stop (50%) | `#08FFFFFF` (near-transparent falloff) |
| Bottom-Right Stop (100%) | `#25FFFFFF` (subtle secondary rim reflection) |

---

### 2.2 Add a Subtle Inner Surface Sheen & Lift Dock Separation
**Current issue:** Glass panels currently read as a uniform dark tint over blur, and the bottom dock disappears into dark wallpaper regions.

**Fix:**
* Layer a soft vertical gradient **inside** every glass panel:
  * **Top edge:** `10%–14%` white (`#1AFFFFFF` to `#24FFFFFF`)
  * **Bottom edge:** `2%` white (`#05FFFFFF`)
* **Bottom Dock Tint:** Lift the dock's base overlay tint to `#1FFFFFFF` (instead of near-black) so the dock capsule maintains clear visual separation over dark wallpapers.

---

### 2.3 Improve Home Screen Label Readability
**Current issue:** App and folder labels (e.g., *Folder*, *BGMI Air*) lose legibility when positioned over bright metallic/white streaks in the wallpaper.

**Fix:** Apply a subtle drop shadow to all home screen icon and folder text labels so they remain crisp across both bright and dark wallpaper areas without adding heavy background pills.

```kotlin
labelTextView.setShadowLayer(
    4f,          // radius
    0f,          // dx
    2f,          // dy
    0x99000000.toInt() // 60% black shadow
)
```

---

### 2.4 Unify Icon Shapes & Folder Padding
**Current issue:** App icons are circular while folder containers are rounded squares, and mini-icons inside folders sit too close to the top edge of the container.

**Fix:**
* **Standardise on Squircles:** Apply a consistent rounded-square / squircle mask (~24% corner radius) across both app icons and folder containers. Squircles align much more naturally with glassmorphic cards than plain circles.
* **Increase Folder Inner Padding:** Add slightly more internal padding to the folder preview grid so the mini-icons have even breathing room away from the glass rim.

---

### 2.5 Refine Clock Widget Proportions & Typography
**Current issue:** The clock card feels slightly boxy relative to the two lines of text inside it.

**Fix:**
* Either **reduce the vertical height** of the card slightly or **widen it** to span more of the horizontal grid width for better visual balance.
* Increase the font weight and tighten letter-spacing/tracking slightly on the time display (e.g., `12:46`) for stronger hierarchy against the date subtitle.
* Add a faint text shadow or subtle `1dp` inner glow behind the time digits so the typography feels elevated above the frosted surface.

---

## 3. Quick Reference: Glass Surface Token Spec

| Component | Base Tint | Inner Sheen (Top → Bottom) | Specular Rim (TL → Mid → BR) | Corner Radius |
| :--- | :--- | :--- | :--- | :--- |
| **Clock Widget** | `#18FFFFFF` (or `#33000000` dark glass) | `#20FFFFFF` → `#05FFFFFF` | `#55FFFFFF` → `#08FFFFFF` → `#25FFFFFF` | `24dp` – `28dp` |
| **Folder Container** | `#1FFFFFFF` | `#1CFFFFFF` → `#05FFFFFF` | `#55FFFFFF` → `#08FFFFFF` → `#25FFFFFF` | `~24%` (Squircle) |
| **Bottom Dock** | `#1FFFFFFF` | `#1AFFFFFF` → `#05FFFFFF` | `#50FFFFFF` → `#08FFFFFF` → `#22FFFFFF` | `28dp` – `32dp` (Capsule) |

---

## 4. Implementation Checklist

- [ ] Implement cached downscaled wallpaper blur (`1/4` or `1/8` scale) clipped per glass view.
- [ ] Add `1dp–1.5dp` diagonal specular gradient border to Clock, Folders, and Dock.
- [ ] Add vertical inner sheen gradient (`10–14%` → `2%` white) inside glass panels.
- [ ] Brighten Dock base tint to `#1FFFFFFF` for separation on dark wallpapers.
- [ ] Add `setShadowLayer(4f, 0f, 2f, 0x99000000)` to all home screen labels.
- [ ] Standardise app icons and folders to ~24% radius squircles and increase folder inner padding.
- [ ] Rebalance Clock widget aspect ratio, strengthen time typography, and add subtle text shadow.