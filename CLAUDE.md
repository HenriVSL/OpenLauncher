# OpenLauncher

Open-source Android home-screen launcher. **DESIGN.md is the spec**: every feature, option and default comes from it. Read the sections for your area before coding.

## Build

```bash
export JAVA_HOME=~/android-studio-quail2-linux/android-studio/jbr   # system Java 27 is too new for Gradle
./gradlew assembleDebug testDebugUnitTest
```

- `local.properties` (sdk.dir) is gitignored. In a fresh worktree copy it from the main checkout: `cp /home/hene/Documents/OpenLauncher/local.properties .`
- Kotlin + Android Views (no Compose). AGP 9 with built-in Kotlin. minSdk 26, targetSdk 36, compileSdk 37.
- Dependencies are in `gradle/libs.versions.toml`: core-ktx, appcompat, recyclerview, material, coroutines. Prefer the platform and these; adding a dependency needs a strong reason (and no ad/analytics/tracking SDKs, ever).
- Devices: virtual devices preferred over the real phone (Ulefone Armor 29 Pro, serial 5012BF3010002611). Emulator AVDs: `Final_Phone`, `Large_Phone`.
- **The emulator crashes (KVM hardware error) while the SailfishOS SDK VirtualBox VMs run.** Ask the user, then `VBoxManage controlvm <vm> savestate` them before starting the emulator. See `~/Documents/ANDROID-EMULATOR-VS-VIRTUALBOX.md`.

## Architecture

Package `org.openlauncher`:

| Path | Role |
| --- | --- |
| `Launcher.kt` | HOME activity. Stacks four layers (home, drawer, search, overlay) and wires feature controllers. Home-button and Back routing. `touchInterceptor` hook for cross-surface drags, `startForResult` helper. |
| `Controllers.kt` | Interfaces between features: Home/Drag, Drawer, Search, Popup, Folder, Widget, Action controllers, `DragPayload`, `Surface`. Features talk to each other only through `launcher.<controller>`. |
| `LauncherApp.kt` | Singletons via `context.app`: `prefs`, `apps`, `layout`, `usage`, `hiddenApps`, `icons`. |
| `data/Prefs.kt` | Every setting as a typed `Pref` with its DESIGN.md default. Read with `app.prefs[Prefs.X]`, write with `app.prefs.set(Prefs.X, v)`. |
| `data/AppRepository.kt` | All launchable apps across profiles (LauncherApps), `apps: StateFlow`, package `changes`. |
| `data/LayoutRepository.kt` + `LayoutDatabase.kt` | Desktop/dock/folder/widget items (`LayoutItem`) in SQLite, `items: StateFlow`. |
| `data/UsageStore.kt` | Launch counter with recency decay (frequent apps/shortcuts) and `HiddenApps`. |
| `icons/IconCache.kt` | Icon loading; use `getForItem(item)` for layout items. |
| `ui/IconView.kt`, `ui/SearchBarView.kt` | Shared icon+label view and search-bar pill. |
| `util/AppActions.kt` | Launch apps (records usage), app info, uninstall, Play Store, start intents. |
| `actions/LauncherAction.kt` | Action ids and `Gesture` enum. |

Feature packages: `home/`, `drawer/`, `search/`, `popup/`, `folder/`, `widgets/`, `actions/`, `settings/`.

## Rules for parallel work

Several agents build features at the same time in separate git worktrees. To keep merges clean:

- **Stay in your own packages.** Only edit files in the packages you were assigned. Each starts with a `*ControllerImpl` placeholder; replace it.
- **Shared files** (`Launcher.kt`, `Controllers.kt`, `LauncherApp.kt`, `data/*`, `model/*`, `ui/*`, `util/*`, `icons/*`, build files): don't edit unless unavoidable. If you must, keep the change minimal and additive and list it in your final report. Need an extra setting? Put it in `<yourpackage>/<Area>ExtraPrefs.kt` using the `Pref` types, keys prefixed with your area.
- **Resources:** name files and resources with your area prefix: `res/layout/drawer_*.xml`, `res/values/strings_drawer.xml`, `res/drawable/drawer_*.xml`. Don't edit `strings.xml`/`themes.xml`.
- **Manifest:** add your components in a single block with a comment naming your area, just above the closing `</application>`.
- **Don't install on or drive the emulator/phone** from a feature worktree; several agents would overwrite each other's builds. Compile and unit-test; integration testing happens after merge.
- Commit your work on your worktree branch when done (small commits are fine).

## Code style

- Views built in code or XML, whichever is clearer; match surrounding code. Comments explain why, not what.
- Put pure logic (grid math, search ranking, expression parsing, backup serialization) in plain Kotlin classes with JUnit tests under `app/src/test`.
- No AI features, no network except search web suggestions, no analytics. Everything deterministic.
- Respect `Prefs.LF_DISABLE_ANIMATIONS` in animations. Handle window insets (edge-to-edge).
