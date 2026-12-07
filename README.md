# OpenLauncher

An open-source Android home-screen launcher with the feature set of a full-featured launcher and none of the AI, ads, tracking or subscriptions. Everything is local, deterministic and exportable.

- **Home screen:** paged desktop grid with half-cell placement, dock with multiple pages, page indicator, 14 page transitions, infinite scroll, wallpaper scrolling, edit mode (add, remove, reorder pages), drag and drop with push-aside reordering, folders, widgets with resizing, lock layout.
- **App drawer:** vertical, list or paged styles, live filtering, frequently used apps and shortcuts (local launch counter, no prediction model), fast scrollbar, hidden apps, work-profile tab, custom tabs, drawer folders and category folders from each app's declared category.
- **Search:** local search window with top hit and inline completion, apps, folders, contacts, app shortcuts, calendar events, calculator, unit conversions, package tracking numbers, "Search with" providers (including custom URL templates) and optional web suggestions.
- **Popups and editing:** long-press popups with app shortcuts and notifications, per-icon label, icon and swipe-up/down actions, icon packs (ADW `appfilter.xml`), icon shapes, a built-in icon set.
- **Gestures:** 14 bindable inputs (swipes, double tap, two-finger swipes, pinch, rotation, Home button) mapped to apps, shortcuts or launcher actions.
- **Feed page:** frequently used apps and shortcuts plus rule-based cards (media controls, games, photos, screenshots, map locations) shown on schedules you set.
- **Notification badges:** dynamic, dot or numeric badges, rolled up onto folders.
- **Style:** Material You, wallpaper or custom palettes; light, dark, auto and scheduled modes; per-surface colours and transparency.
- **Backup:** export/import settings and layout, full local backups, share, restore, reset; first-run import from Nova, Lawnchair and Launcher3-style backup files.

See [DESIGN.md](DESIGN.md) for the full specification.

## Privacy

- No AI features, no analytics, no ad or tracking SDKs.
- The only network access is optional search web suggestions (Google or DuckDuckGo, or turn them off).
- Contacts, calendar, photos and notification access are requested only when you turn on the feature that needs them.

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

Kotlin, Android Views, AGP 9 (built-in Kotlin), minSdk 26, targetSdk 36. Dependencies: AndroidX core/appcompat/recyclerview, Material Components, kotlinx-coroutines.

## Optional permissions

| Feature | Permission / access |
| --- | --- |
| Screen lock, recent apps, quick settings gestures | Accessibility service (device admin as a screen-lock fallback) |
| Notification badges, media card | Notification access |
| Contact search | Contacts |
| Calendar integration | Calendar |
| Photos / Screenshots cards | Photos and videos |

## License

[MIT](LICENSE)
