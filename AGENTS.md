# AGENTS.md

For anyone changing the code, people and coding agents alike: how the app is put together,
how to build it, and the rules the code alone does not show. Setup and use are in the
[README](README.md).

## What this project is

MiniLauncher is an Android app (Kotlin + Jetpack Compose) that recreates a MinUI-style
handheld experience on top of stock Play Store RetroArch: a minimal launcher starts ROMs in
RetroArch, and one physical button mid-game opens a custom overlay menu (save/load/quit)
without ever showing RetroArch's own UI. Target device: Retroid handheld, Android 14,
RetroArch 1.22.2 (`com.retroarch.aarch64`). Currently a verified proof of concept.

**Read [doc/retroarch-overlay-launcher.md](doc/retroarch-overlay-launcher.md) before
changing anything that touches RetroArch integration.** It is the authoritative design
document: every non-obvious decision (trigger mechanism, pause model, which commands work
when, config keys) is explained there with on-device-verified findings, and code comments
reference its section numbers (e.g. "doc §6.3"). Keep it updated when behavior changes.

## Commands

Gradle needs a JDK. Without one installed, use Android Studio's bundled JDK, on macOS:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
```

- Build: `./gradlew assembleDebug`
- Install on connected device: `./gradlew installDebug`
- Unit tests: `./gradlew test`
- Single test class: `./gradlew :app:testDebugUnitTest --tests "com.galikhanov.minilauncher.LibretroDatabaseTest"`

There is no emulator workflow — the app only makes sense against real RetroArch on a real
device (loopback HTTP/UDP, overlay windows, gamepad input). Verification is manual on the
Retroid over adb.

**Dev gotcha:** a running RetroArch keeps its already-loaded config. After changing
generated-config keys, restart it: `adb shell am force-stop com.retroarch.aarch64`.

## Architecture

One APK, a handful of loosely coupled pieces (doc §2). Each file says what it owns; this is
the map and the rules that the code alone does not show.

- **Launcher** — [MainActivity.kt](app/src/main/java/com/galikhanov/minilauncher/MainActivity.kt):
  every screen, every key, and the launch. Screens are a `Screen` sealed class swapped in one
  `mutableStateOf`: `Menu` (home, a game list, Recently Played, Games and Apps, a web source's Downloads), `Table` (every
  settings screen and choice list, drawn by `OptionsScreen`), `Message` (confirmations,
  setup instructions and the Read Me), `Game` and `Download`. A row screen's `rows` lambda
  is called by both the draw and the key handler, so the two never disagree about what row 3
  is. `open()` sets a screen's `parent`, which B returns to; a `Menu` built from the database
  has a `refresh` that rebuilds it once stale (a folder changed, a console removed, a new
  play).
- **RetroArch launch** — [RetroArchLaunch.kt](app/src/main/java/com/galikhanov/minilauncher/RetroArchLaunch.kt):
  the essential config keys re-asserted on every launch, and the intent. The Read Me
  ([ReadMeScreen.kt](app/src/main/java/com/galikhanov/minilauncher/ReadMeScreen.kt)) lists the
  same keys by hand: change both together. The setup's one-time recommended files are
  [RecommendedConfig.kt](app/src/main/java/com/galikhanov/minilauncher/RecommendedConfig.kt) (doc §8.2).
- **Overlay** — [OverlayService.kt](app/src/main/java/com/galikhanov/minilauncher/OverlayService.kt)
  (window, trigger server, a receiver for play time and for the launcher's hide, doc §6.4),
  [AiServiceHttpServer.kt](app/src/main/java/com/galikhanov/minilauncher/AiServiceHttpServer.kt) (trigger in),
  [NciClient.kt](app/src/main/java/com/galikhanov/minilauncher/NciClient.kt) (commands out),
  [SaveStates.kt](app/src/main/java/com/galikhanov/minilauncher/SaveStates.kt) (slot and resume files).
- **Data** — [LauncherDatabase.kt](app/src/main/java/com/galikhanov/minilauncher/LauncherDatabase.kt)
  (schema), [Consoles.kt](app/src/main/java/com/galikhanov/minilauncher/Consoles.kt) (added
  consoles), [GameLibrary.kt](app/src/main/java/com/galikhanov/minilauncher/GameLibrary.kt)
  (games, metadata, plays), [Apps.kt](app/src/main/java/com/galikhanov/minilauncher/Apps.kt)
  (Android apps and the Games/Apps category picked for them), [ConsoleTypes.kt](app/src/main/java/com/galikhanov/minilauncher/ConsoleTypes.kt)
  (the catalogue, in code), [Options.kt](app/src/main/java/com/galikhanov/minilauncher/Options.kt)
  (the menu button and the Read Me's visibility, in SharedPreferences).
- **Metadata** — [MetadataScraper.kt](app/src/main/java/com/galikhanov/minilauncher/MetadataScraper.kt),
  [LibretroDatabase.kt](app/src/main/java/com/galikhanov/minilauncher/LibretroDatabase.kt),
  [DiscSets.kt](app/src/main/java/com/galikhanov/minilauncher/DiscSets.kt).
- **Web source** — [WebDownloads.kt](app/src/main/java/com/galikhanov/minilauncher/WebDownloads.kt):
  a console's download page, opened in the browser, and what it downloaded, listed for the
  move into the console's ROM folder (below).
- **UI kit** — [MenuStyle.kt](app/src/main/java/com/galikhanov/minilauncher/MenuStyle.kt)
  (sizes, colours, text, pills; no MaterialTheme and no material dependency),
  [MenuList.kt](app/src/main/java/com/galikhanov/minilauncher/MenuList.kt) (`MenuEntry`,
  `Selection`, `MenuBody`), [MenuScreen.kt](app/src/main/java/com/galikhanov/minilauncher/MenuScreen.kt)
  (`MenuScaffold`, hint bars), [OptionsMenu.kt](app/src/main/java/com/galikhanov/minilauncher/OptionsMenu.kt)
  (the settings table).

### The loop that makes it work (doc §3)

1. Launch: write config → start `OverlayService` and bind to it → once connected (its
   `onCreate` has added the hidden overlay window and started the HTTP server), start
   RetroArch with `ROM`/`LIBRETRO`/`CONFIGFILE`/`DATADIR` extras and open a `plays` row.
2. Trigger: RetroArch's **AI Service hotkey** (its only hotkey that calls out to a URL)
   POSTs to our server on `127.0.0.1:53716`; the server replies `200 {}` and shows the overlay.
3. Pause: the overlay becoming focusable makes RetroArch lose window focus, and on Android
   **window focus is the pause system** — no pause command is sent; one races (doc §6.3).
4. Menu actions go over **NCI** (UDP to `127.0.0.1:53715`). While the overlay is up
   RetroArch is idle and only `QUIT`, `MENU_TOGGLE` and the argument-taking forms
   (`SAVE_STATE_SLOT <n>`, `LOAD_STATE_SLOT <n>`) get through (doc §7.1).
5. Close: hide the overlay, send nothing — focus returns, the game resumes.

### Navigation and keys

Navigation is a selection index, not focus (a deliberate choice; do not move it back to
Compose focus). Each window has one key reader — `MainActivity.dispatchKeyEvent`,
`OverlayService.onKey` — and nothing in either composition is focusable or handles a key.
Rows must not become focusable (`Modifier.clickable` would make them so); `menuRowTap` is
the touch half.

- A and B act on the key **down**; every stock path acts on the release.
- Gamepad buttons also arrive through Android's fallback keymap (BUTTON_A → DPAD_CENTER,
  BUTTON_B → BACK), so both codes are handled. The launcher consumes every gamepad and
  D-pad key, so an unused press never becomes another key (BUTTON_X → DEL).
- SELECT opens the settings of what is in front of you: Options on home, a console's on its
  game list, an app's (category, delete) on a Games or Apps row; pressed again, it closes
  them. START moves the ticked files on the web source's Downloads screen.
- Up/down and L1/R1 (letter jump on a game list, Apps and the Consoles catalogue) repeat while held; the rest act once.
- `BackHandler` stays for the gesture back, which never becomes a key event.

### Rendering

A screen swap must stay one heavy frame; check with `dumpsys gfxinfo <pkg> framestats`
before changing anything on that path. `MenuText`'s clip flag is read only in draw and
layer blocks, never in composition (reading it there cost two extra full frames).
`MenuBody` scrolls with `requestScrollToItem` from a `SideEffect`, so the highlighted row
never blinks out on a held key. Every row is `MenuDimens.RowHeight` tall, worked out from
the font rather than measured, which lets `MenuBody` cut its viewport to whole rows so no
row is drawn in part at either edge. A game list whose folder changed opens empty and fills
when the scan comes back off the main thread: listing a large folder through FUSE takes
about a second, and from the database ~50 ms.

No composable paints a screen background: the launcher's black is the activity theme's,
and the overlay's scrim is on its window root, which `show()`/`hide()` toggle.

### Database

A plain `SQLiteOpenHelper`, one per process (`LauncherDatabase.get()`). Enums are tables
(`retroarch_builds`, kept in sync with the manifest's `<queries>`); the console catalogue
stays in code, referred to by its stable type id. A console owns its games, and a game its
metadata and plays, through `ON DELETE CASCADE`.

A schema change is a version step in `onUpgrade` (`if (oldVersion < N)`, oldest first) that
keeps the rows; version 1 is the first public release's schema, with no step yet. Foreign
keys are switched on in `onOpen`, after the upgrade, so a step runs without them.
- **A new column** is `ALTER TABLE … ADD COLUMN`. Below API 30 (minSdk is 28) anything else
  rebuilds the table: create, copy, drop, rename.
- **A new `game_metadata` column** also deletes every `game_metadata` row: the scraper only
  fills games with no entry, and a NULL reads as "libretro has no value".
- **A change to what a scrape stores** (`displayTitle()`, `discSetName()`, the merge of
  same-named records) deletes the `game_metadata` rows too.
- **A change to what the folder scan lists** (`romFiles()`, the disc-set members it hides)
  clears every console's `roms_dir_modified`, so each folder is scanned again.

### Web source

A console's Web Source URL opens in the default browser as a Custom Tab, not in a WebView.
A WebView never saves a file: it hands the app a URL to fetch again, and that second request
fails on sites that reach the file through a captcha, a form POST, a one-time link or a bot
check tied to the browser's connection. GeckoView, which does hand over the original
response, was rejected for its size (tens of MB against an app of about 20). No browser
lets an app choose its download folder, so the launcher finds the files afterwards.

Checked on the Retroid with Chrome 158:
- A download gets its `MediaStore.Downloads` row the moment it starts, with `IS_PENDING`
  set, its final name and a `DATE_ADDED` that never changes; the file is
  `Download/.pending-…` until it is renamed at the end. All Files Access sees Chrome's rows.
- Closing the tab does not stop a download.
- A row follows its file when the file is renamed out of `Download`.
- Chrome asks "Download file again?" for a URL in its own history, even once the file has
  been moved, and names the copy `name (1).ext`, `name (2).ext`.

On every resume the launcher takes the rows added while a tab was open (in memory only; a
killed process leaves its files in `Download`) that are still under `Download/`, and lists
them on a Downloads screen: A ticks, START moves the ticked ones, B leaves them all. Each
file is listed once; one still running is greyed and listed again on a later return. Only a
file with one of the console's own extensions (an archive only where the console lists it)
whose name the ROM folder lacks, with or without a trailing ` (N)`, starts ticked; a
` (N)` copy of another download from the same visit starts unticked too. A file
of another type cannot be ticked: moved, it would sit in the folder unlisted. A move to
another volume is a copy under a hidden `.part` name.

### Rejected: ScreenScraper

Built and verified on the Retroid, then dropped. Its one gain over libretro was a rating;
for that it needs developer credentials, a request per game and per box art against a
daily quota, a record of misses, and name cleanup. libretro's databases are downloaded
once and matched locally with no account. If ratings are wanted again, the cheaper route
is LaunchBox's metadata dump (one download, no key, matched by title only).

### Invariants to preserve

- Both ports are deliberately non-default (NCI 53715, AI service 53716) so a stock
  RetroArch instance is never triggered or commanded accidentally. The generated config
  derives from `NciClient.PORT` and `OverlayService.AI_SERVICE_PORT` — never let
  config and code drift apart.
- The generated config lives in launcher-owned shared storage
  (`<shared-storage>/MiniLauncher/retroarch.cfg`); the user's own RetroArch config is never
  touched. The user's own settings reach a launch by being saved into our file from
  RetroArch's menu (`config_save_on_exit` is `false`), and `writeConfig()` re-asserts our
  keys over that save (doc §8).
- The HTTP server binds loopback only; keep it that way.
- The overlay's `KeyInterceptingFrameLayout` must stay its window's root — that is what
  hands `onKey` every key before any child (doc §6.2).
- The AI Service hook is a side door, not an API — when bumping the supported RetroArch
  version, re-verify the findings in doc §5–§7.

## Code comments

Most code needs no comment. Comment only what the code cannot say:

- A fact from outside this repo: what a RetroArch setting does, an Android dispatch order,
  a device quirk. Cite the design doc by section (`doc §6.3`) where it is written up.
- A constraint an obvious cleanup would violate (rows staying non-focusable, `clipped`
  never read in composition), or a choice made against the obvious alternative, naming it.

Never restate what the code does, and never write a comment that only parses as a diff
("used to", "now", "changed to"). Keep the long rationale — measurements, alternatives,
history — in this file or the design doc, not in the code.
