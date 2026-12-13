<p align="center">
  <img src="assets/banner.svg" alt="NyxLock: pixel snowfall banner" width="100%">
</p>

<p align="center">
  <img src="assets/icon.png" alt="NyxLock app icon" width="128">
</p>

<h1 align="center">NyxLock</h1>

<p align="center">Lock screen customization for HyperOS 3, built as an LSPosed module.</p>

## What it does

NyxLock adds more freedom to Xiaomi's own lock screen editor. The goal is full customization in the style of One UI, plus an iOS-style Liquid Glass clock.

**In the current build** (early, still being fixed):

- Move and resize the lock screen clock
- Pick from your phone's fonts
- Adjust the clock's width and height

**Planned:**

- iOS-style Liquid Glass
- Movable and resizable support for every clock style

## Compatibility

| System | Status |
| --- | --- |
| HyperOS 3 (Android 15+) | Targeted |
| HyperOS 4 | Not supported yet |

HyperOS 4 isn't supported because there's no device or port ROM available for my device to test it on.

**Test device:** Redmi Note 13 5G, Project Eclipse OS (modded ROM), Android 16, HyperOS 3.0.306.0

Other devices and ROMs are untested.

## Installation

You need root and LSPosed (or Vector).

1. Install the APK.
2. Enable the module and tick **System UI** and the lock screen editor (`com.miui.aod`).
3. Reboot.
4. Open the lock screen editor and customize your clock.

## Known issues

- Changes may not show on the real lock screen after tapping **Apply**
- Some clock styles can't be moved
- Stretching the height changes the shape of the digits

Modifying System UI carries a risk of crashes or boot loops. Back up your data and know how to disable modules before installing.
