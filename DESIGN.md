# OpenLauncher — Design Document

Dec 6, 2026 · @Henri · revised Dec 7, 2026 (1.1: feed becomes a widget page)

## Overview

OpenLauncher is an open-source Android home-screen launcher. It is not a clone of any existing launcher. Its starting point is the feature set of a launcher that was the industry standard for years, studied on a test phone; OpenLauncher keeps what works, drops all AI features, and makes its own choices from there. Every feature is specified so it can be built and tested independently.

| Item | Value |
| --- | --- |
| Test device | Ulefone Armor 29 Pro (GQ5012BF1\_EEA) |
| OS | Android 16, build BP4A.251205.006 |
| Display | 1080 × 2400 px, 480 dpi (xxhdpi) |
| OpenLauncher minimum SDK | 26 (Android 8.0) |

**Design principles**

- Cover everything a user expects to see, tap or configure in a full-featured launcher, minus the exclusions listed at the end.
- No AI: no agents, chat assistants, LLM search, generated content or AI-driven suggestions. Ranking and grouping use deterministic rules only (usage counts, alphabetical order, app-store category metadata).
- Offline by default: no ad, analytics or tracking SDKs.
- Every setting is local, exportable in a backup file, and reversible.

The settings app has two tabs, **Settings** (behaviour) and **Style** (appearance). Sections below follow the user-facing areas rather than the settings menu order; the settings map under Customization and settings links every settings screen to its section.

## Home screen

The home screen is a set of horizontally swiped pages laid on a fixed cell grid, with a dock and a search bar below. Default: 6 rows × 5 columns, icons at 125%, labels on, one page, dock of 5 icons, search bar below the dock.

### Grid and layout

| Setting | Options | Default |
| --- | --- | --- |
| Icon size | Slider in % with −/+ buttons; live preview row above | 125% |
| Label | On / off | On |
| Desktop grid | Rows × columns stepper dialog; Subgrid positioning toggle (places items on half-cells) | 6 × 5, subgrid on |
| Padding | Dialog with a horizontal and a vertical step slider over a live wallpaper preview; steps run from None upward, plus Auto | None × None |
| Search bar placement | None, Widget (a movable search widget), Dock (above icons), Dock (below icons), Persistent (pinned on every page) | Dock (below icons) |
| Widget corner radius | Slider in dp | 16 dp |
| Page indicator | None, Circle, Dot, Line; drawn above the dock | Line |

### Pages and scrolling

- **Wallpaper scrolling**: wallpaper pans as pages change: On, Off or Reverse.
- **Transition effect** when swiping pages: None, Simple, Cube, Card stack, Tablet, Revolving door, Flip, Flip vertical, In and out, Accordion, Glass, Wipe, Zoom fade, Throw.
- **Infinite scroll**: swiping past the last page wraps to the first.
- **Default page**: set from edit mode (house button above the page thumbnail); the Home button returns there.

### New apps

- **Add icons to home screen**: place newly installed apps on the first free cell automatically (off by default).

### Advanced

- **Lock layout**: blocks every move, add and remove on the desktop.
- **Show shadow**: gradient at the top and bottom edges so status and nav bar icons stay readable.
- **Widget overlap**: lets a widget be resized over or under other items.
- **Overlap when placing**: lets any item be dropped on an occupied cell.
- **Wallpaper zoom effects**: wallpaper zooms when entering the drawer, edit mode or an app.

### Edit mode

Long-pressing empty desktop space shrinks the current page into a card and shows:

- A house button above the page to make it the default page.
- **Wallpapers** (system wallpaper picker plus crop) and **Settings** buttons.
- The widget sheet at the bottom (see Widgets).
- Swiping left or right between page cards; past the last page a card with a large + button adds a new page. Long-pressing a page card opens a popup with Default page and Remove; Remove deletes the page and shows an "Item removed" bar with Undo. OpenLauncher also lets the user drag a page card sideways to reorder pages. The Desktop previews action (pinch in) opens this same edit mode.

### Desktop icons

Long-pressing a desktop or dock icon opens a popup whose layout depends on the app:

- **App with shortcuts** (for example a browser): a row of icon buttons on top (Remove, Widgets, App info, Edit), then the app's shortcuts as rows (for example Passwords, New tab, New private tab). Each shortcut row has a drag handle that pins it to the home screen. Widgets appears only when the app has widgets and opens a sheet of that app's widgets with their sizes.
- **App without shortcuts** (for example a gallery): a plain text list of Remove, App info and Edit.
- When badges are on, the app's notifications appear at the top of the popup.

Holding and dragging instead of releasing moves the icon; dropping it on another icon makes a folder.

The **Edit shortcut** dialog holds:

- **Icon**: tap to pick a replacement from an icon pack, the built-in set (Marshmallow-style system icons), any installed app's icon, or a gallery image. The caption shows the source (for example Adaptive).
- **App label**: free text; empty hides the label for this icon only.
- **Swipe up** and **Swipe down** actions per icon: any action from the gesture action list (section Gestures).

### Dock

| Setting | Options | Default |
| --- | --- | --- |
| Enable | On / off | On |
| Icon size | Slider or Match desktop size | Match desktop |
| Label | On / off | Off |
| Padding | Horizontal × vertical, as desktop | Auto × Medium |
| Dock background | Off, or a panel with colour and transparency, padding in %, per-corner radius (top left, top right, bottom left, bottom right), and Draw behind navigation bar | Off |
| Dock icons | Count per page | 5 |
| Dock pages | Number of swipeable dock pages | 1 |
| Infinite scroll | Wrap dock pages | Off |
| Display as overlay (advanced) | Draw dock above the page, for a toggle-dock gesture | Off |
| Automatically close (advanced) | Hide dock after launching an app | Off |
| Remember position (advanced) | Keep current dock page after leaving | Off |

## App drawer

The app drawer opens with a swipe up from the home screen and lists every launchable app alphabetically under a search bar. By default it shows, top to bottom: the search bar, a recent-shortcut chip (for example Launcher settings), a row of frequently used apps, a divider, then all apps in a 5-column vertical grid with a fast scrollbar on the right.

### Layout

| Setting | Options | Default |
| --- | --- | --- |
| Icon size | Slider in %, or Match desktop size | 125% |
| Label | On / off | On |
| Drawer app grid | Rows × columns | 6 × 5 |
| App drawer style | Vertical, List, Horizontal (paged) | Vertical |
| Transition animation | Zoom, Slide up, Fade | Slide up |
| Search bar placement | None, Top, Bottom | Top |
| Tab bar placement | None, Top, Bottom | None |
| Colors | Background, accent, surface and text colour; transparency % (see Style) | System palette, 0% |

### Content rows

- **Frequently used apps**: the top row holds the most-launched apps, ranked by a local launch counter with recency decay. No prediction model.
- **Frequently used shortcuts**: a row of chips for the most-used app shortcuts, ranked the same way.
- **Folders first**: drawer folders sort before apps.
- **Work apps in their own tab**: work-profile apps get a separate tab.

### Opening and navigation

- **Open App Drawer**: by Swipe (up from home), by an Icon (a drawer button placed on the dock or desktop), or Other (any gesture mapped to App drawer).
- **Pull to search**: overscrolling down at the bottom of the drawer opens the search window (off by default).
- **Show keyboard**: focus the search field and raise the keyboard as the drawer opens (on).
- **Fast scrollbar**: a draggable thumb with a letter bubble for alphabetical jumps (on).
- **Horizontal scroll** is available when the style is Horizontal (paged grid).
- **Automatically close** (advanced): close the drawer after launching an app.
- **Remember position** (advanced): keep the scroll position or page instead of returning to the top after a launch, screen off or Home press.

### Hiding apps

- **Hide apps** opens a checklist of all apps; checked apps disappear from the drawer and search but stay installable and launchable by gestures.
- **Hide** is also in each drawer icon's long-press popup.

### Drawer groups (tabs and folders)

- **Tabs**: named tabs above or below the grid. The default tab is Apps ("All apps, excluding hidden"). Users add tabs and choose which apps each contains.
- **Folders**: drawer-only folders that group apps without removing them from the alphabetical list.
- **Category folders**: default folders are Entertainment, Finance, Food, Games, Shopping, Social and Travel. OpenLauncher fills them deterministically from the category each app declares in its manifest (`android:appCategory`, API 26+), with manual override. Apps that declare no category land in an Other folder until the user moves them; there is no bundled category list. There is no cloud categorisation and no "Help improve folders" upload.

### Drawer icon popup and edit

Long-press on a drawer icon uses the same two popup layouts as the desktop. With shortcuts, the icon row is Uninstall, Widgets, App info, Hide, Edit, followed by the shortcuts with drag handles. Without shortcuts it is a list of App info, Hide and Edit. Optional extra items (Look & feel → Popup menu): Play Store, Close app, Relaunch, Save APK. Long-pressing empty drawer space does nothing.

The drawer's **Edit shortcut** dialog has the icon picker, the label field, and a checklist of drawer groups the app belongs to, with **New group** to create one in place.

## Search

OpenLauncher search is a local, keyword-matching search window opened from the search bars, the Home button or a gesture. By default the Home button (pressed while already home) opens it, and the drawer reuses the same window.

### Search window

Results appear as you type, in this order:

1. **Top hit card**: the best app match shown large, with a gear button that opens its settings. The query field autocompletes inline to the top hit (typing "cal" shows "cal|culator").
2. **App results**: a grid with matched letters in bold. **Limit apps to one row** keeps it to one row.
3. **Folders**: launcher folders whose names match.
4. **Contacts** (needs Contacts permission, searched locally): a list row with call and message buttons, or with **Contact card view** a card with Call and Message chips.
5. **App shortcuts**: matching shortcuts such as "OpenLauncher: Settings".
6. **Microresults**: instant on-device results. A calculation ("12\*7") shows "= 84" both as a result row and as ghost text in the field; unit conversions and package tracking numbers become direct links.
7. **Search with** row: one-tap hand-off of the query to a provider app or site. Default providers: Google, Play Store, Wikipedia, Google Maps, Spotify, YouTube.
8. **Web suggestions**: query completions from the chosen service, each with a fill-in arrow that copies it into the field.

The clear (×) button empties the query. Long-press on an app result shows App info, Hide and Edit.

### Search settings

| Setting | Options | OpenLauncher default |
| --- | --- | --- |
| Mode | Window, Immersive (full screen) | Immersive |
| Limit apps to one row | On / off | Off |
| Microresults | On / off | On |
| Folders | Include folders in results | On |
| Contact search | On / off; asks for Contacts permission | On |
| Contact card view | List row or card | Card |
| Web suggestions | None, DuckDuckGo, Google | Google |
| Search More providers | Reorderable list; built-in Google, Play Store, Wikipedia, Google Maps, YouTube, Google (web), DuckDuckGo, YouTube Music; **Add** for a custom URL template | 6 enabled |
| Make shortcuts from my recent searches | Past provider searches become reusable shortcuts | Off |
| Private keyboard | Sends IME\_FLAG\_NO\_PERSONALIZED\_LEARNING to the keyboard | On |

The settings screen shows a live preview of the window with the sample query "cal".

### Search bars

There are three independently styled bars: **Desktop**, **Drawer** and **Feed**. Each has:

- **Colors**: Surface, Text and Accent tabs, each choosing from the system palette (Material You) or a fixed 6 × N swatch grid, with **Custom color** (hex/HSV picker) and **Transparency** 0–100%.
- **Corner radius** in dp (default 22 dp).
- **Logo**: style of the left-hand search glyph, for example Monochrome or full colour.
- **Right-hand icon**: Voice search, Play Store, Google App, App drawer or Date.
- **Search interface**: OpenLauncher search window, or hand off to the Google app directly.

Long-pressing the desktop search bar shows **Replace**, which opens a picker ("Tap to select a widget") to swap the bar for any installed widget, and **Widget settings**, which opens the bar's style page.

## Folders

A folder groups icons behind one icon on the desktop, dock or drawer. It opens as a floating window or a full-screen panel, and its icon previews up to four contents.

### Behaviour

- **Create**: drag an icon onto another icon; the folder takes the target's cell. Drag more icons in to add them.
- **Open**: tap the folder icon. A rounded window opens next to the icon with the apps in a grid and a footer holding the name field ("Edit Name" placeholder when unnamed) and a ⋮ menu with Select apps and Sort.
- **Long-press the folder icon**: Remove, Select apps, Sort, Edit.
  - Select apps opens an "Edit folder" checklist of every installed app; checked apps are in the folder.
  - Sort orders the contents alphabetically at once.
  - Edit opens the Edit shortcut dialog: icon, name, **Swipe to open folder** (tap launches the first app, swipe opens the folder), and Swipe up / Swipe down actions.
- **Long-press an app inside the folder**: Remove, App info, Edit. Dragging it out of the window drops it on the desktop.
- **Last item**: when one app is left, the folder turns back into a plain icon in the same cell.
- Drawer folders use the same window and styling.

### Window settings

| Setting | Options | Default |
| --- | --- | --- |
| Icon size | Slider in %, or Match desktop size | Match desktop (125%) |
| Label | On / off | On |
| Colors | Background colour from system palette, fixed swatches or custom; transparency % | System palette, 0% |
| Mode | Window (floating card), Immersive (full screen, blurred backdrop) | Window |
| Shadow | Drop shadow under the window | On |
| Corner radius | Slider in dp | 24 dp |
| Show folder name | Title above the contents | On |
| Grid | Auto (fits item count) or fixed rows × columns | Auto |
| Scroll direction | Horizontal (paged), Vertical | Horizontal |

The settings screen shows a live preview folder with four sample apps labelled "Folder".

### Folder icon appearance

| Setting | Options |
| --- | --- |
| Icon layout (preview arrangement) | Grid, Radial, Fan, Line, Stack |
| Background shape | Adaptive (follows icon shape), Round, Rounded square, Squircle, Flower, More shapes, Platform (system folder look) |
| Clip to background | Clip preview icons to the background shape |
| Outline | Draw a ring around the background |
| Match folder window color | Folder icon background uses the window colour |

## Widgets

Widgets and shortcut-type items are added from a bottom sheet in edit mode and placed on the grid like icons.

### Widget sheet

- Opens at the bottom of edit mode (long-press empty desktop) as a draggable sheet; dragging the handle up makes it full screen.
- Header: **Widgets** title with a **Search** field that filters by app or widget name.
- One expandable row per app, with its icon, name and a count line ("1 widget, 3 shortcuts", "2 widgets").
- Expanding a row shows previews with name and size in cells (for example "Search bar 4 × 1").
- Long-press a preview and drag it onto a page to place it. Apps that need configuration open their setup activity, and bind permission is requested through the standard AppWidgetManager flow.

### Built-in OpenLauncher items

| Item | Type | Purpose |
| --- | --- | --- |
| Search bar | Widget, 4 × 1 | A movable search bar (used when search bar placement is Widget) |
| Launcher action | Shortcut | An icon that runs any launcher action (App drawer, Toggle dock, Screen lock and so on) |
| Activity | Shortcut | An icon that starts any exported activity of any app |
| Apps or folder | Shortcut | An icon that opens a chosen app or a folder |

### Placement and sizing

- Dropping a widget the launcher is not yet allowed to bind shows the system dialog "Create widget and allow access?" with an "Always allow" checkbox. Widgets with a configuration activity open it next.
- **Long-press a placed widget**: Custom color, App info, Remove, Padding, Resize.
  - Custom color: a sheet with a "Managed by launcher" switch (the widget follows the launcher's colour theme) and, when off, common and advanced colour overrides for widgets that support dynamic colours.
  - Padding: toggles the widget's built-in padding on or off.
  - Resize: draws a frame with handles on all four sides; dragging snaps to cells, or half-cells with subgrid on.
- **Widget corner radius** (Home screen settings, default 16 dp) clips every widget to rounded corners.
- **Widget overlap** and **Overlap when placing** (Home screen → Advanced) allow stacking widgets over other items.
- Widget IDs, sizes and positions are saved in the layout database and restored by backups; IDs are remapped after a device restore.

## Gestures and navigation

Every home-screen gesture and the Home button can be bound to one action from a shared action list. Per-icon and per-folder swipe-up/swipe-down actions use the same list.

### Bindings

| Input | Default binding |
| --- | --- |
| Home button (pressed while home) | Search window |
| Swipe up | App drawer |
| Swipe down | Expand notifications (gear: Haptic feedback on/off) |
| Swipe left | None |
| Swipe right | None |
| Double tap | None |
| Double tap + swipe up | None |
| Double tap + swipe down | None |
| Two finger swipe up | Launcher settings |
| Two finger swipe down | Search window |
| Pinch in | Desktop previews |
| Pinch out | Recent apps |
| Two finger rotation (counterclockwise) | None |
| Two finger rotation (clockwise) | None |

**Only on main home page** (Home button, on by default): when home but not on the default page, the first press returns to the default page and the second runs the action. Swipe left and right only fire where there is no page to scroll to.

### Action picker

A full-screen picker with three tabs:

- **Apps**: launch any installed app.
- **Launcher**: None, Icon (show a chosen icon, for dock/desktop drawer buttons), App drawer, Expand notifications, Expand quick settings, Recent apps, Screen lock, Search window, Feed, Toggle notification bar, Toggle dock, Default page, Jump to page (asks for a page number), Desktop previews, Launcher settings.
- **Shortcuts**: any app shortcut or legacy shortcut (direct dial, direct message, a browser bookmark, an activity).

Screen lock uses an accessibility service (preferred, keeps biometrics) or device admin as a fallback. Expand quick settings and Recent apps use the accessibility service's global actions.

## Customization and settings

Appearance is split between **Look & feel** (icons, animation, popups, system bars) and the **Style** tab (colour palette, light/dark mode, per-surface colours). The feed (widget page) completes the configurable surfaces.

### Settings map

| Settings screen | What it holds | Section |
| --- | --- | --- |
| Home screen | Grid, icons, dock, search bar placement, scrolling, page indicator, new apps, advanced | Home screen |
| App drawer | Layout, style, colours, rows, opening, hidden apps, groups | App drawer |
| Folders | Window and folder icon appearance | Folders |
| Search | Search window, providers, search bars | Search |
| Look & feel | Icon style, rotation, app animation, popup menu, drag and drop, notification bar | This section |
| Gestures & inputs | Home button and gesture bindings | Gestures and navigation |
| Feed page | Widget page layout and behaviour | This section |
| Integrations | Third-party shortcut sources | Badges and integrations |
| Notification badges | Badge style | Badges and integrations |
| Backup & restore | Export, import, backup, reset | Badges and integrations |
| About, FAQ, Contact support, Select default launcher | Static information and the system default-home chooser | — |

### Icon style

- **Icon theme**: System (no pack) or any installed icon pack (ADW-format `appfilter.xml`).
- **Icon shape**: Round (default), Rounded square, Squircle, Flower, Custom (corner-radius editor), More shapes.
- **Reshape legacy icons**: wraps non-adaptive icons in the chosen shape with a background.
- **Adaptive icon animations**: icons wiggle their foreground layer during drag and drop (on).
- **Shadow**: drop shadow behind icons (on).
- **Android 7.1 icons**: prefer the legacy icon when an app ships both (off).
- A live preview shows an adaptive and a legacy icon side by side.

### Look & feel

| Setting | Options | Default |
| --- | --- | --- |
| Allow home screen rotation | On / off; when on, the home screen follows the phone's rotation | Off |
| App animation | System, Adaptive icon, Circle, Reveal, Slide up, Zoom, Blink, Slide left | System |
| Drop targets | Zoom out desktop while dragging and show Remove, Uninstall, App info targets | Off |
| Show undo bar | Snackbar with Undo after removing a desktop item | On |
| Disable animations | Turns off launcher animations | Off |
| Show notification bar | Show or hide the status bar on the home screen | On |
| Transparent notification bar | Off makes it black on home | On |
| Transparent navigation bar | Off makes it black on home | On |
| Dark icons | Status bar icon tint on home: Auto (from wallpaper), On, Off | Auto |

### Popup menu

The long-press popup is configurable per surface (**Home** and **Drawer** tabs):

- Sections: Notifications (current notifications for the app), app shortcuts, and action items.
- Action items with toggles: Uninstall (on), Play Store (off), Close app (off), Relaunch (off), Save APK (off), Hide (on). Remove, App info and Edit are always present.
- Style: Colors, Card background (on), Visually group shortcuts (off), Corner radius (8 dp).

### Style tab

- **Palette**: System (Material You from Android), Local wallpaper (extracted by the launcher), or Custom (a user-picked seed colour).
- **Mode**: Follow system, Light, Dark, Auto (from wallpaper brightness), Schedule (times of day).
- Per-surface colour pages, each with Surface, Text and Accent colours plus Transparency: Settings, Home screen, App drawer, Folders, Popup menu, Feed, Desktop search bar, Drawer search bar, Feed search bar. Each page shows a live preview.
- **Colour picker**: system palette tones or fixed swatches (rows of hues × six shades), and Custom color with a hex and HSV editor.

### Feed page (widget page)

The feed is an optional page left of the first home page ("Show before first page", on). It is a dedicated widget page: a vertical, scrolling column of ordinary Android app widgets, with an optional search bar at the top. It holds no app icons, shortcut rows or launcher-made cards.

- **Add widget** (+ button at the bottom of the page, also shown on an empty feed): opens a widget picker grouped by app, with search and previews (the same catalogue as the desktop widget sheet). Tapping a widget adds it to the end of the feed; bind permission and the widget's configuration activity run as on the desktop.
- **Layout**: each widget spans the page width minus padding; its height starts from the widget's own default size and can be changed. Widgets stack in the order the user sets.
- **Long-press a widget**: Remove (with Undo), Resize (drag a bottom handle to change the height), Move up / Move down (or drag the widget to reorder), Padding, App info, Reconfigure (when the widget supports it).
- **Scrolling**: the page scrolls vertically; widgets that scroll themselves (lists, agendas) scroll first and hand the scroll back to the page at their ends.
- Feed widgets are stored in the layout database with the desktop, are part of backups, and have their IDs remapped after a restore.

| Setting | Options | Default |
| --- | --- | --- |
| Show before first page | On / off | On |
| Colors | Background colour and transparency | System, 50% |
| Search bar | On / off, plus style (see Search) | On |
| Show keyboard | Focus search on open (only with the search bar) | Off |
| Widget spacing | Gap between widgets in dp | 12 dp |
| Widget corner radius | Follows Home screen → Widget corner radius | 16 dp |
| Transition animation | Animation when swiping to the feed | Page |
| Theme | Follow launcher mode, or a fixed light or dark theme | Follow launcher mode |
| Edge swipe (advanced) | Swipe in from the left edge of any page to show the feed | Off |

## Badges, integrations, backup and system hooks

These features connect the launcher to Android services and to the user's data outside the home screen.

### Notification badges

Badges are off by default and need notification-listener access when turned on.

| Setting | Options |
| --- | --- |
| Notification badges | Master on/off; first enable sends the user to grant notification access |
| Style | Dynamic badges (built from notification content, for example the sender's avatar), Dots (Android 8.0+ style), Numeric dots (unread count) |
| Size | Large, Medium, Small |
| Notifications in popup menu | Show notification content in the long-press popup (on) |
| Test notification badge | Posts a test notification so a badge appears on the settings icon |

Badges roll up onto folder icons and the drawer button. Counts come from `StatusBarNotification` data, not from unread-count APIs of individual apps.

### Shortcut integrations

Integrations add searchable shortcuts from other apps. Each is off until the user connects it, and indexed data stays on the device.

- **Calendar**: upcoming events, read on the device through CalendarContract, with a Refresh action.
- **App-published shortcuts**: every shortcut installed apps publish through ShortcutManager, plus Sesame-protocol shortcuts, shown in search results and in the long-press menu.
- Account-based services (music, chat, cloud storage, code hosting) are out of scope: they would need OAuth logins and third-party servers.

### Backup and restore

| Action | Behaviour |
| --- | --- |
| Export home layout | Writes icons, folders and positions to a portable file; widgets and shortcuts stay device-specific |
| Export settings | Writes all supported settings to a portable file |
| Preview portable import | Shows what a layout or settings file would change before applying it |
| Backup | Saves the full configuration (layout database, settings, custom icons) to local storage |
| Share backup | Creates a backup and hands it to the share sheet without saving locally |
| Restore backup | Lists backups and rolls back to one; also opens backup files from file managers |
| Quick start | Re-runs first-run setup, which offers to import the home layout from the system launcher and from popular launchers' backup files |
| Reset to default | Clears all customisation |

OpenLauncher's Quick start has no paywall or subscription upsell.

### System integration points

| Android component | Purpose |
| --- | --- |
| HOME intent-filter activity | Main launcher, plus a "Select default launcher" shortcut to the system chooser |
| Secondary display launcher | Launcher on external or desktop displays |
| Notification listener service | Badges, notification content in popups |
| Accessibility service | Screen lock, recent apps and quick settings actions |
| Device admin receiver | Screen-lock fallback |
| LauncherApps and ShortcutManager | App list, work-profile apps, pinned shortcuts, shortcut popups |
| Pin-item activity | Accepts "Add to home screen" requests for shortcuts and widgets from apps |
| AppWidgetHost | Widgets, with ID remapping after restore |
| Wallpaper picker and crop | Set the wallpaper from edit mode |
| Package-change receivers | Update the drawer and icons on install, update and uninstall; optional auto-add to home |
| Icon pack provider support | Icon themes, icon-pack prompts and per-app icon overrides |
| Shortcut-create activity | Legacy shortcut and launcher-action creation for other apps |
| Home reset | Reapplies the launcher as default after a crash or OEM reset |

## Excluded features and decisions

OpenLauncher leaves out every AI feature found in the base launcher, along with the monetisation and tracking around them.

### Excluded: AI

| Feature in the base launcher | Where it appears | OpenLauncher |
| --- | --- | --- |
| AI agents app | Home-screen app icon, top of settings ("Sessions, automations, and settings"), agent OAuth and AgentOS link activities | Not built |
| Assistant button | Right-hand icon of the desktop search bar | Replaced by Voice search, Date or no icon |
| Ask the AI agent from drawer search | Offers the AI agent for question-like queries | Not built |
| Recent agent changes | Backup & restore, review or undo agent edits | Not built |
| Smart Folders cloud categorisation and "Help improve folders" | App drawer | Replaced by manifest-category folders (see App drawer) |
| Assistant gesture action | Action picker | Left out of the action list |
| Premium subscription: "Personalized AI insights daily", "AI assistant on your home screen" | Subscription paywall in Quick start | Not built |
| Bundled AI SDK (com.instabridge.ai) and Branch search | Package internals | Not included |
| AI agents upsell card | Top of the feed page | Not built |

### Excluded: monetisation and tracking

- Rewards programme (coins, Rewards card, Open Rewards).
- Subscriptions, paywalls and licence-key checks.
- Ad SDKs (Facebook Audience Network, Vungle) and Firebase messaging and analytics.

### Decisions

| Topic | Decision |
| --- | --- |
| Shortcut integrations | Version 1 ships Calendar and app-published shortcuts only; no account-based services |
| Category folders | Manifest category plus manual moves; no bundled category list |
| Additional feed | Dropped; the feed page is OpenLauncher's own only |
| Feed content (1.1) | The feed is a widget page; rule-driven cards (media controls, games, photos, screenshots, map locations) and the frequent app/shortcut rows were dropped in favour of standard app widgets |
| Layout import | First-run setup offers import from the system launcher and popular launchers |
| Weather | Left out entirely; users add any weather widget they like |
| Icon packs | ADW-format `appfilter.xml`, the common icon-pack standard |
