# OpenLauncher

OpenLauncher is a free, open-source home-screen launcher for Android. It replaces your phone's home screen, app drawer and search with a fully customisable set of your own: grid, dock, folders, widgets, gestures, icon packs and themes, all configurable and all exportable.

It has the feature set people expect from a full-featured launcher, and none of the AI, ads, tracking or subscriptions. Nothing is predicted or generated: "frequent apps" is a local launch counter, categories come from each app's own metadata, and search ranking follows fixed rules. Everything stays on the device.

## Install

1. On your phone, open the [latest release](../../releases/latest) and download `OpenLauncher-<version>.apk`.
2. Open the downloaded file. Android asks you to allow installs from your browser or file manager the first time; allow it and go back.
3. Tap **Install**.
4. Open OpenLauncher. The first launch runs a short **Quick start**: make it your home app, start from your current home screen or import a backup (Nova `.novabackup`, Lawnchair `.lawnchairbackup`, Launcher3/Pixel-style databases), and turn on notification badges. Every step can be skipped and changed later.
5. If you skipped the home-app step, press Home and pick **OpenLauncher** → **Always**, or go to Android **Settings → Apps → Default apps → Home app**.

Launcher settings: long-press an empty spot on the home screen → **Settings**.

Updates: download the newer APK from Releases and install it over the old one. Your layout and settings are kept.

To uninstall, pick another home app first, then uninstall OpenLauncher like any app. Export a backup first (launcher settings → Backup & restore) if you might come back.

Releases are signed with the OpenLauncher release key. Certificate SHA-256:

```
b7:c9:99:5a:00:7b:23:54:40:f2:fb:e2:b0:72:34:9d:c4:a7:35:6c:64:d0:17:3c:37:bf:72:09:3b:35:f2:90
```

## Features

- **Home screen:** paged desktop grid with half-cell placement, dock with multiple pages, page indicator, 14 page transitions, infinite scroll, wallpaper scrolling, edit mode (add, remove, reorder pages), drag and drop with push-aside reordering, folders, widgets with resizing, lock layout.
- **App drawer:** vertical, list or paged styles, live filtering, frequently used apps and shortcuts (local launch counter, no prediction model), fast scrollbar, hidden apps, work-profile tab, custom tabs, drawer folders and category folders from each app's declared category.
- **Search:** local search window with top hit and inline completion, apps, folders, contacts, app shortcuts, calendar events, calculator, unit conversions, package tracking numbers, "Search with" providers (including custom URL templates) and optional web suggestions.
- **Popups and editing:** long-press popups with app shortcuts and notifications, per-icon label, icon and swipe-up/down actions, icon packs (ADW `appfilter.xml`), icon shapes, a built-in icon set.
- **Gestures:** 14 bindable inputs (swipes, double tap, two-finger swipes, pinch, rotation, Home button) mapped to apps, shortcuts or launcher actions.
- **Feed page:** a widget page left of the first home page: a scrolling column of any app widgets, with an optional search bar, tap-to-add picker, resizing, reordering and nested scrolling for list widgets.
- **Notification badges:** dynamic, dot or numeric badges, rolled up onto folders.
- **Style:** Material You, wallpaper or custom palettes; light, dark, auto and scheduled modes; per-surface colours and transparency.
- **Backup:** export/import settings and layout, full local backups, share, restore, reset; first-run import from Nova, Lawnchair and Launcher3-style backup files.

See [DESIGN.md](DESIGN.md) for the full specification.

## Privacy

- No AI features, no analytics, no ad or tracking SDKs.
- The only network access is optional search web suggestions (Google or DuckDuckGo, or turn them off).
- Contacts, calendar and notification access are requested only when you turn on the feature that needs them.

## Requirements

Android 8.0 (API 26) or newer.

## Building

```bash
export JAVA_HOME=/path/to/jdk-21          # e.g. Android Studio's bundled JBR
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew assembleDebug testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then press Home and pick OpenLauncher, or use Launcher settings → Select default launcher.

A debug build is signed with your local debug key, so it can't be installed over a release APK (or the other way round) without uninstalling first.

### Signed release builds

Create `keystore.properties` in the project root (it is gitignored):

```properties
storeFile=/absolute/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

`./gradlew assembleRelease` then writes a signed `app/build/outputs/apk/release/app-release.apk`. Without the file the release APK is unsigned.

Kotlin, Android Views, AGP 9 (built-in Kotlin), minSdk 26, targetSdk 36. Dependencies: AndroidX core/appcompat/recyclerview, Material Components, kotlinx-coroutines.

## Optional permissions

| Feature | Permission / access |
| --- | --- |
| Screen lock, recent apps, quick settings gestures | Accessibility service (device admin as a screen-lock fallback) |
| Notification badges | Notification access |
| Contact search | Contacts |
| Calendar integration | Calendar |

## License

[MIT](LICENSE)
