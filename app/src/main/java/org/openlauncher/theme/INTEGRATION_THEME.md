# Theming engine: integration guide

The `theme/` package implements DESIGN.md → Customization and settings → **Style tab** (palette, mode, per-surface
colours and transparency), Feed → **Theme**, and Look & feel → **Dark icons** / **Transparent bars**. It is applied
to every launcher surface (the per-surface notes below describe how); `settings/ThemeModeResolver` and
`settings/SettingsTheme` are gone.

Integration helpers added on top of the engine:

- `SystemBars.apply(launcher)`: bar icon tint for the topmost surface (immersive folder, immersive search, drawer,
  feed via `setExtraSurface`, else home with Dark icons) and the black bars when Transparent notification /
  navigation bar is off (`attachScrims`, views in the home layer). Surfaces call it on open/close instead of
  saving/restoring tints; `Launcher`'s theme observer calls it on every theme change. Pure part: `SystemBarLogic`.
- `ThemeActivities.attach(activity)`: settings app, action picker, quick start, feed settings, pin item.
- `ThemeContexts.forDialog(ctx)` (wraps the Launcher only), `ThemeContexts.dialogColors(ctx)` (content inside a
  wrapped dialog), `ThemeContexts.settingsDark(state)` (a custom Settings surface picks the light/dark theme).
- `ThemeViews.desktopLabel(iconView, home)`, `ThemeViews.snackbar(bar, c)`.

## API in one screen

```kotlin
val theme = LauncherTheme.get(context)          // process singleton (holds the application context)
theme.state: StateFlow<ThemeState>              // collect it; collecting arms all change listeners
theme.observe { state -> … }: AutoCloseable     // same, for view code without a coroutine scope
theme.current(): ThemeState                     // live value while observed, else recomputed now
theme.colors(ThemeSurface.DRAWER): SurfaceColors// = current().colors(surface)
theme.refresh()                                 // force recompute (rarely needed)

ThemeState: isDark, scheme (light|dark ColorScheme), light, dark, source, seed, wallpaperLight,
            darkStatusBarIcons, colors(surface)
SurfaceColors: surface (opaque), background (transparency applied), container, text (= onSurface),
               secondaryText, accent, onAccent, divider, ripple, alpha, transparency, isDark,
               customSurface/customText/customAccent, darkSystemBarIcons(overWallpaperLight)
ThemeSurface = settings.StyleSurface: SETTINGS, HOME, DRAWER, FOLDER, POPUP, FEED,
               SEARCHBAR_DESKTOP, SEARCHBAR_DRAWER, SEARCHBAR_FEED

ThemeViews.background(c, radiusPx) / rounded(color, r) / tint(drawable, color) / ripple(c, r)
ThemeViews.text(tv, c, secondary) / icon(iv, c, accent) / iconView(iconView, c) / editText(et, c)
ThemeViews.chip(chip, c) / button(materialButton, c, filled) / searchBar(searchBarView, c) / divider(v, c)
ThemeViews.systemBarIcons(window, darkIcons, navigationToo = true)

ThemeContexts.wrap(context[, themeRes, state, dark])  // Material components / dialogs
ThemeContexts.wrapFor(context, surface)               // e.g. feed with Feed → Theme forced
ThemeContexts.applyToActivity(activity): Any          // settings app; returns a key, recreate() when it changes
ThemeContexts.themeKey(context, state)
```

Recomputed on: any `style_*` pref, `settings_feed_theme`, `lf_dark_icons`; system configuration changes
(dark mode, Material You palette change); wallpaper colour changes (API 27+, `OnColorsChangedListener`);
`ACTION_TIME_CHANGED` / `ACTION_TIMEZONE_CHANGED`; and Schedule boundaries (one `Handler.postDelayed` to the next
boundary while observed). Listeners are registered only while `state` has collectors. All calls are main-thread.

**Recommended wiring** in `Launcher.kt` (shared file, additive):

```kotlin
private var themeHandle: AutoCloseable? = null
// onCreate, after the controllers are created:
themeHandle = LauncherTheme.get(this).observe { if (::home.isInitialized) { home.reloadSettings(); drawer.reloadSettings() } }
// onDestroy:
themeHandle?.close()
```

`observe` calls back once immediately with the current state (skip that first call if a rebuild at startup is
unwanted). The existing `prefsListener` already calls `reloadSettings()` on every pref change; the observer adds wallpaper,
dark-mode and schedule changes. Controllers then read `LauncherTheme.get(launcher).colors(…)` in their
reload/build code. `Launcher` declares `configChanges="uiMode"`, so `MaterialColors.getColor(launcher, …)` goes
stale after a dark-mode switch; the engine reads the application configuration and does not.

## Canonical preferences

| Setting | Canonical key / accessor | Notes |
| --- | --- | --- |
| Palette | `Prefs.STYLE_PALETTE` | SYSTEM: Material You `system_accent1/2/3`, `system_neutral1/2` on API 31+, else seed `CorePalette.DEFAULT_SEED` (#6750A4, the M3 baseline the app theme uses below 31). WALLPAPER: `WallpaperColors.primaryColor` (API 27+), else the default seed. CUSTOM: `Prefs.STYLE_SEED_COLOR`. |
| Mode | `Prefs.STYLE_MODE` | AUTO: light wallpaper → light; uses `HINT_SUPPORTS_DARK_TEXT` on 31+, primary-colour luminance > 0.5 on 27–30, follows the system when unknown. |
| Schedule | `SettingsExtraPrefs.STYLE_SCHEDULE_DARK_START/END` | Minutes after midnight; dark inside [start, end), may wrap midnight; start == end means never dark. |
| Surface/Text/Accent colour | `SettingsExtraPrefs.surfaceColor/textColor/accentColor(surface)` | `0` = palette. Custom colours win; missing pairs are derived for ≥ 4.5:1 text and ≥ 3:1 accent contrast. A custom surface colour's own alpha multiplies with the transparency. |
| Transparency | `SettingsExtraPrefs.transparency(surface)` | **Canonical accessor.** For DRAWER, FOLDER and FEED it returns `Prefs.DRAWER_TRANSPARENCY` / `FOLDER_TRANSPARENCY` / `FEED_TRANSPARENCY`, whose keys already are `style_drawer_transparency`, `style_folder_transparency`, `style_feed_transparency`: the "duplicates" are one stored value, so no migration is needed. Feature code should stop reading `Prefs.*_TRANSPARENCY` and paint `colors(surface).background`, which already has it. Defaults: feed 50 %, all others 0 %. |
| Feed theme | `SettingsExtraPrefs.FEED_THEME` | Applied to FEED and SEARCHBAR_FEED only. |
| Dark icons | `Prefs.LF_DARK_ICONS` | `ThemeState.darkStatusBarIcons` (AUTO = light wallpaper; unknown → light icons). |

`settings/ThemeModeResolver` is superseded by `theme/ThemeModeLogic` (same window rules, tested); delete it with
`SettingsTheme` once the settings app uses `ThemeContexts.applyToActivity`.

## Palette role defaults per surface

| Surface | `surface` | `container` |
| --- | --- | --- |
| SETTINGS, DRAWER, FEED | `colorSurface` (N98 / N6) | `colorSurfaceContainerHigh` |
| HOME, FOLDER, POPUP | `colorSurfaceContainer` | `colorSurfaceContainerHigh` |
| SEARCHBAR_* | `colorSurfaceContainerHigh` | `colorSurfaceContainerHighest` |

All: `text` = onSurface, `secondaryText` = onSurfaceVariant, `accent` = primary, `onAccent` = onPrimary,
`divider` = outlineVariant. These match what each surface used before, so with default prefs on Android 12+ the
launcher looks the same.

## Per-surface replacements

`T` below is `LauncherTheme.get(context)`.

### App drawer: `drawer/DrawerColors.kt`

Replace the body of `DrawerColors.resolve(context, transparencyPercent)` (keep the signature so
`DrawerControllerImpl` lines 83, 498, 604 stay as they are; the argument becomes unused):

```kotlin
fun resolve(context: Context, @Suppress("UNUSED_PARAMETER") transparencyPercent: Int): DrawerColors {
    val c = LauncherTheme.get(context).colors(ThemeSurface.DRAWER)
    val bar = LauncherTheme.get(context).colors(ThemeSurface.SEARCHBAR_DRAWER)
    return DrawerColors(
        background = c.background, surfaceOpaque = c.surface, text = c.text, textSecondary = c.secondaryText,
        accent = c.accent, field = bar.background, divider = c.divider,
    )
}
```

`wantsLightBars` can become `c.darkSystemBarIcons(state.wallpaperLight)`. Optionally make
`DrawerSearchField.applyColors` (`drawer/DrawerWidgets.kt:98`) take the SEARCHBAR_DRAWER `SurfaceColors`
so its text/hint/icons follow the Drawer search bar page: `edit` → `ThemeViews.editText(edit, bar)`,
`icon`/`clear` tint `bar.secondaryText`, `everywhere` tint `bar.accent`. `DrawerConfig.transparency` stays only as
a change trigger (or drop it: the engine's state changes instead).

### Popup menu: `popup/PopupStyle.kt`

Replace the six `MaterialColors.getColor` fields:

```kotlin
private val colors = LauncherTheme.get(context).colors(ThemeSurface.POPUP)
val surface = colors.background            // was colorSurfaceContainer; carries Popup transparency
val surfaceHigh = colors.container         // was colorSurfaceContainerHigh
val onSurface = colors.text
val onSurfaceVariant = colors.secondaryText
val primary = colors.accent
val outline = colors.divider
val onPrimary = colors.onAccent            // new, for filled buttons
```

`ripple()` can use `colors.ripple`. Note that `PopupStyle` is also used by `EditShortcutDialog`, `AppWidgetsSheet`
and `FolderWindow`; see Folders below for the folder window.

### Folders: `folder/FolderIcons.kt`, `folder/FolderWindow.kt`

- `FolderStyle.windowColor(context)` (`FolderIcons.kt:70`): body becomes
  `return LauncherTheme.get(context).colors(ThemeSurface.FOLDER).background`.
- `FolderIcons.kt:210` badge dot: `setColor(LauncherTheme.get(context).colors(ThemeSurface.FOLDER).accent)`.
- `FolderWindow.kt:80`: keep `style = PopupStyle(launcher)` for dp/radius helpers, add
  `private val colors = LauncherTheme.get(launcher).colors(ThemeSurface.FOLDER)`, then
  line 95 `textColor = colors.text`; lines 132–133 (`nameField` hint/text) → `ThemeViews.editText(nameField, colors)`;
  line 148 (`more` icon) tint `colors.secondaryText`; line 266 `v.useSurfaceStyle(colors.text)` (or `ThemeViews.iconView(v, colors)`).
- `FolderIconStyle.from` keeps `0x73FFFFFF` when "Match folder window" is off (DESIGN.md folder icon look, not a
  Style colour).

### Desktop search bar: `ui/SearchBarView.kt` via `search/SearchBarStyler.kt`

`SearchBarView` hard-codes a light pill (`0xE6FFFFFF`, icon `0xFF5F6368`, hint `0xFF444746`). In
`SearchBarStyler.apply(bar, launcher, …)` add, before `applyRightIcon`:

```kotlin
ThemeViews.searchBar(bar, LauncherTheme.get(launcher).colors(surface))
```

with a new parameter `surface: ThemeSurface = ThemeSurface.SEARCHBAR_DESKTOP` (feed passes `SEARCHBAR_FEED`).
`showDate` already reads `bar.hint.currentTextColor`, so call `ThemeViews.searchBar` first. The search *widget*
(`widgets/WidgetControllerImpl.kt:99`) builds its own `SearchBarView` and only sets the radius: add
`ThemeViews.searchBar(this, LauncherTheme.get(launcher).colors(ThemeSurface.SEARCHBAR_DESKTOP))` there (or call
`SearchBarStyler.apply`). Home's `HomeView.searchBar` is restyled from `HomeView.applyConfig` (line 97) the same way.

### Drawer search bar

The drawer uses its own `DrawerSearchField`, not `SearchBarView`: see App drawer above (`field = bar.background`).

### Feed search bar

Feed package: `SearchBarStyler.apply(bar, launcher, surface = ThemeSurface.SEARCHBAR_FEED)` (after adding the
parameter) or `ThemeViews.searchBar(bar, T.colors(ThemeSurface.SEARCHBAR_FEED))`. It follows Feed → Theme.

### Feed page (feed/ package, built in parallel)

```kotlin
val c = LauncherTheme.get(launcher).colors(ThemeSurface.FEED)
feedRoot.setBackgroundColor(c.background)          // Feed Colors: system palette, 50 % by default
// cards: ThemeViews.rounded(c.container, r); titles ThemeViews.text(tv, c); subtitles ThemeViews.text(tv, c, true)
// Material widgets in the feed: inflate with ThemeContexts.wrapFor(launcher, ThemeSurface.FEED)
// system bars while the feed is shown: ThemeViews.systemBarIcons(window, c.darkSystemBarIcons(state.wallpaperLight))
```

Do not read `Prefs.FEED_TRANSPARENCY` or `SettingsExtraPrefs.FEED_THEME` directly: both are already applied.

### Home screen: `home/HomeControllerImpl.kt`, `home/HomeView.kt`, `home/HomeBinder.kt`

- **Dark icons**: replace the body of `applyWindowFlags()`'s `val dark = when (prefs[Prefs.LF_DARK_ICONS]) { … }`
  (`HomeControllerImpl.kt:181–190`) and the two `isAppearanceLight…` lines with
  `ThemeViews.systemBarIcons(launcher.window, LauncherTheme.get(launcher).current().darkStatusBarIcons)`.
  (The old code returned light icons for Auto below API 31; the engine uses the primary-colour luminance on 27–30.)
  Call `applyWindowFlags()` from the Launcher theme observer too, so a wallpaper change updates the tint.
- **Labels**: `IconView.useDesktopStyle()` (white + shadow, `HomeBinder.kt:165`, `FolderIcons.kt:158`) stays the
  default. When the user picked a Home text colour, use it:
  `val h = T.colors(ThemeSurface.HOME); if (h.customText) iv.setTextColor(h.text) else iv.useDesktopStyle()`.
- **Home surface/accent**: use `colors(HOME).background`/`accent` for home-owned panels (edit-mode bar, page
  indicator active colour, desktop previews). The dock background stays on the Dock settings (`dockBgColor`).

### Search window: `search/SearchUi.kt`, `search/SearchWindow.kt`

Not a Style page of its own; it follows the launcher-wide scheme. In `SearchUi` replace `color(attr, fallback)`:

```kotlin
private val scheme = LauncherTheme.get(ctx).current().scheme
val surface = scheme.surface
val onSurface = scheme.onSurface
val onSurfaceVariant = scheme.onSurfaceVariant
val primary = scheme.primary
val container = scheme.surfaceContainerHigh
val containerHighest = scheme.surfaceContainerHighest
val secondaryContainer = scheme.secondaryContainer
val onSecondaryContainer = scheme.onSecondaryContainer
val outline = scheme.outlineVariant
```

`SearchWindow.matchSystemBarIcons()` (line 173): `ColorUtils.calculateLuminance(ui.surface) > 0.5` →
`!LauncherTheme.get(launcher).current().isDark` (the window paints `scheme.surface`).

### Settings app: `settings/SettingsTheme.kt`, `SettingsActivity.kt`, `actions/ActionPickerActivity.kt`

- Replace `SettingsTheme.applyTo(this)` (SettingsActivity.kt:67, 72; ActionPickerActivity.kt:70) with
  `themeKey = ThemeContexts.applyToActivity(this)` before `super.onCreate`.
- Replace `themeListener` with `LauncherTheme.get(this).observe { s -> if (ThemeContexts.themeKey(this, s) != themeKey) recreate() }`
  (close it in onDestroy). This also reacts to palette and wallpaper changes, which the current listener ignores.
- Palette on Material components: System on Android 12+ uses the stock DynamicColors theme (same system colours the
  engine reads). Otherwise a generated overlay (`res/values/theme_overlays.xml`, 24 hues × light/dark + grey,
  generated from the same palette code by `ThemeOverlayXmlTest`) is applied to the activity theme.
- Custom Settings surface colour is applied as the window background; rows read `?attr` colours, so for custom
  Settings text/accent colours the framework (`settings/framework/Rows.kt`, `Ui.kt` `themeColor(Attr.*)`) should
  read `T.colors(ThemeSurface.SETTINGS).text / secondaryText / accent` instead.
- **Live previews** (`settings/screens/Previews.kt:143–157`, `onBind`): replace the hand-rolled resolve with
  ```kotlin
  val c = LauncherTheme.get(ctx).colors(surface)
  card.background = GradientDrawable().apply { cornerRadius = ctx.dp(20).toFloat(); setColor(c.background) }
  title.setTextColor(c.text); body.setTextColor(c.secondaryText)
  accent.setTextColor(c.onAccent); accent.background = ThemeViews.rounded(c.accent, ctx.dp(18).toFloat())
  ```
  so the preview is exactly what the launcher paints (including derived contrast colours).

### Dialogs, Snackbars and sheets shown from the launcher

`Launcher` handles `uiMode` itself, so its theme does not follow Style → Mode. Build Material components on
`ThemeContexts.wrap(launcher)`:
`MaterialAlertDialogBuilder(ThemeContexts.wrap(launcher))` (e.g. `popup/EditShortcutDialog.kt`,
`popup/WidgetColorDialog.kt`, `popup/AppWidgetsSheet.kt`, folder rename). The wrapper keeps the Activity as base,
so window tokens work.

## Tests

`app/src/test/java/org/openlauncher/theme/`: `PaletteTest` (tones hit their L* and are strictly monotonic,
hue is kept, text/surface roles ≥ 4.5:1 in light and dark for 15 seeds), `ThemeLogicTest` (modes, schedule window
and next boundary, feed theme, dark icons, per-surface defaults, transparency, custom-colour contrast),
`ThemeOverlayXmlTest` (overlay XML is in sync with the generator; regenerate with
`OPENLAUNCHER_REGEN_THEME_OVERLAYS=1 ./gradlew testDebugUnitTest --tests 'org.openlauncher.theme.*'`).
