# AGENTS.md

For anyone changing the code, people and coding agents alike: how the app is put together,
how to build it, and the rules the code alone does not show. Setup and use are in the
[README](README.md).

## What this project is

MiniLauncher is an Android app (Kotlin + Jetpack Compose) that recreates a MinUI-style
handheld experience on top of stock Play Store RetroArch: a minimal launcher starts ROMs in
RetroArch, and one physical button mid-game opens a custom overlay menu (save/load/quit)
without ever showing RetroArch's own UI. Target device: Retroid handheld, Android 14,
RetroArch 1.22.2 (`com.retroarch.aarch64`).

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
- Release: `./gradlew assembleRelease` (the APK for GitHub) and `./gradlew bundleRelease`
  (the bundle for Play), both in `app/build/outputs/`. They are signed only when a
  `keystore.properties` in the project root names the key: `storeFile` (its path, absolute
  or from the project root), `storePassword`, `keyAlias` and `keyPassword`. That file and the
  keystore stay out of git; without them the release builds unsigned. One key signs both, so
  a Play install and a GitHub APK can update each other: on Play, upload it as the app
  signing key rather than let Google make one.
- A release build runs R8. Install one on the Retroid and play a game through the overlay
  before shipping: a debug build never shows what R8 removed.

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
  `mutableStateOf`: `Menu` (home, a game list, Recently Played, Games and Apps), `Table` (every
  settings screen and choice list, drawn by `OptionsScreen`), `Message` (confirmations,
  setup instructions, the Read Me and the Privacy Policy), `Game` and `Download`. A row
  screen's `rows` lambda is called by both the draw and the key handler, so the two never
  disagree about what row 3 is. `open()` sets a screen's `parent`, which B returns to; a `Menu` built from the database
  has a `refresh` that rebuilds it once stale (a folder changed, a console removed, a new
  play).
- **RetroArch launch** — [RetroArchLaunch.kt](app/src/main/java/com/galikhanov/minilauncher/RetroArchLaunch.kt):
  the essential config keys re-asserted on every launch, and the intent. The Read Me
  ([ReadMeScreen.kt](app/src/main/java/com/galikhanov/minilauncher/ReadMeScreen.kt)) lists the
  same keys by hand: change both together. The README's Setup copies the Read Me's steps in
  the same way, and the Privacy Policy screen
  ([PrivacyPolicyScreen.kt](app/src/main/java/com/galikhanov/minilauncher/PrivacyPolicyScreen.kt))
  copies [PRIVACY.md](PRIVACY.md). A key is essential only when a launcher feature needs it;
  a preference, however strong, goes in the setup's one-time recommended files,
  [RecommendedConfig.kt](app/src/main/java/com/galikhanov/minilauncher/RecommendedConfig.kt) (doc §8.2).
- **Overlay** — [OverlayService.kt](app/src/main/java/com/galikhanov/minilauncher/OverlayService.kt)
  (window, trigger server, a receiver for play time and for the launcher's return, which hides
  the overlay, doc §6.4, and stops the service once RetroArch is gone, doc §6.5),
  [AiServiceHttpServer.kt](app/src/main/java/com/galikhanov/minilauncher/AiServiceHttpServer.kt) (trigger in),
  [NciClient.kt](app/src/main/java/com/galikhanov/minilauncher/NciClient.kt) (commands out),
  [SaveStates.kt](app/src/main/java/com/galikhanov/minilauncher/SaveStates.kt) (slot and resume files).
- **Data** — [LauncherDatabase.kt](app/src/main/java/com/galikhanov/minilauncher/LauncherDatabase.kt)
  (schema), [Consoles.kt](app/src/main/java/com/galikhanov/minilauncher/Consoles.kt) (added
  consoles), [GameLibrary.kt](app/src/main/java/com/galikhanov/minilauncher/GameLibrary.kt)
  (games, metadata, plays), [Apps.kt](app/src/main/java/com/galikhanov/minilauncher/Apps.kt)
  (Android apps and the Games/Apps category picked for them), [ConsoleTypes.kt](app/src/main/java/com/galikhanov/minilauncher/ConsoleTypes.kt)
  (the catalogue, in code), [Options.kt](app/src/main/java/com/galikhanov/minilauncher/Options.kt)
  (the menu button, the Read Me's visibility, RetroArch's folder and whether RetroArch was
  opened once for it, in SharedPreferences).
- **Metadata** — [MetadataScraper.kt](app/src/main/java/com/galikhanov/minilauncher/MetadataScraper.kt),
  [LibretroDatabase.kt](app/src/main/java/com/galikhanov/minilauncher/LibretroDatabase.kt),
  [DiscSets.kt](app/src/main/java/com/galikhanov/minilauncher/DiscSets.kt).
- **Storage** — [RomFolder.kt](app/src/main/java/com/galikhanov/minilauncher/RomFolder.kt)
  (a console's ROM folder, through its grant),
  [RetroArchStorage.kt](app/src/main/java/com/galikhanov/minilauncher/RetroArchStorage.kt)
  (the launcher's folder in RetroArch's folder),
  [ZipDirectory.kt](app/src/main/java/com/galikhanov/minilauncher/ZipDirectory.kt) (a zip's
  CRCs, for the scraper). No storage permission; see Storage below.
- **UI kit** — [MenuStyle.kt](app/src/main/java/com/galikhanov/minilauncher/MenuStyle.kt)
  (sizes, colours, text, pills; no MaterialTheme and no material dependency),
  [MenuList.kt](app/src/main/java/com/galikhanov/minilauncher/MenuList.kt) (`MenuEntry`,
  `Selection`, `MenuBody`), [MenuScreen.kt](app/src/main/java/com/galikhanov/minilauncher/MenuScreen.kt)
  (`MenuScaffold`, hint bars), [OptionsMenu.kt](app/src/main/java/com/galikhanov/minilauncher/OptionsMenu.kt)
  (the settings table).

### Which screen to use

- **`Menu`** is for things to open: consoles, games and apps. Its rows are full width and
  show a label and at most a checkbox, never a value or a description. A hint bar at the
  bottom says what the buttons do.
- **`Table`** is for settings and the choices behind them. Each row has its current value
  on the right, and the highlighted row's description fills the footer. A row opens a
  choice list (another `Table`), a `Message` or a system screen. A `Table` never has a hint
  bar. A screen that needs choices and hints both is a `Menu` with checkboxes.
- **`Message`** is for text to read before acting:
  - a confirmation, where A does it and B backs out;
  - instructions ahead of another app, where A continues to it and Y opens RetroArch;
  - the Read Me and the Privacy Policy.

  Its hints name what A and Y do there.
- A system screen that explains itself (the home role, the overlay permission) opens
  straight from its row. One where the user has to find something, such as RetroArch's
  folder in the picker, gets a `Message` first that says what to choose.
- `Game` (a game's tabs) and `Download` (the metadata download's progress) each serve one
  screen only. Don't reuse them for anything else.

### The loop that makes it work (doc §3)

1. Launch: write config → start `OverlayService` and bind to it → once connected (its
   `onCreate` has added the hidden overlay window and started the HTTP server), start
   RetroArch with `ROM`/`LIBRETRO`/`CONFIGFILE`/`DATADIR` extras and open a `plays` row.
   `ROM` is a content:// document under the console's folder, whose grant RetroArch is lent.
2. Trigger: RetroArch's **AI Service hotkey** (its only hotkey that calls out to a URL)
   POSTs to our server on `127.0.0.1:53716`; the server replies `200 {}` and shows the overlay.
3. Pause: the overlay becoming focusable makes RetroArch lose window focus, and on Android
   **window focus is the pause system** — no pause command is sent; one races (doc §6.3).
4. Menu actions go over **NCI** (UDP to `127.0.0.1:53715`). While the overlay is up
   RetroArch is idle and only `QUIT`, `MENU_TOGGLE` and the argument-taking forms
   (`SAVE_STATE_SLOT <n>`, `LOAD_STATE_SLOT <n>`) get through (doc §7.1).
5. Close: hide the overlay, send nothing — focus returns, the game resumes.
6. End: the launcher is back in front and RetroArch no longer holds the NCI port → the
   service stops itself (doc §6.5). After Home the port is still held, and the service stays.

### Navigation and keys

Navigation is a selection index, not focus (a deliberate choice; do not move it back to
Compose focus). Each window has one key reader — `MainActivity.dispatchKeyEvent`,
`OverlayService.onKey` — and nothing in either composition is focusable or handles a key.
Rows and button hints must not become focusable (`Modifier.clickable` would make them so).
`menuRowTap` is the touch half of a row. A tapped hint presses the button it names on its
window's key reader, through `LocalButtonPress`, so touch and gamepad always do the same.

- A and B act on the key **down**; every stock path acts on the release.
- Gamepad buttons also arrive through Android's fallback keymap (BUTTON_A → DPAD_CENTER,
  BUTTON_B → BACK), so both codes are handled. The launcher consumes every gamepad and
  D-pad key, so an unused press never becomes another key (BUTTON_X → DEL).
- SELECT opens the settings of what is in front of you: Options on home, a console's on its
  game list, an app's (category, delete) on a Games or Apps row; pressed again, it closes
  them.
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
when the scan comes back off the main thread: listing a folder through its grant takes about
2 s for 1,500 files on the Retroid (`ls -l` takes 1 s), and from the database ~50 ms. An
unchanged folder costs one query for its modification time, 5–8 ms. The resume hint's
listing of a core's states is likewise read off the main thread, once per return to the
launcher; until it comes back the game shows no resume.

No composable paints a screen background: the launcher's black is the activity theme's,
and the overlay's scrim is on its window root, which `show()`/`hide()` toggle.

### Database

A plain `SQLiteOpenHelper`, one per process (`LauncherDatabase.get()`). Enums are tables
(`app_categories`); the console catalogue
stays in code, referred to by its stable type id. A console owns its games, and a game its
metadata and plays, through `ON DELETE CASCADE`.

A schema change is a version step in `onUpgrade` (`if (oldVersion < N)`, oldest first) that
keeps the rows; version 1 is the first public release's schema, with no step yet. Until that
release there are no installs to keep: change the version 1 schema in place. Foreign
keys are switched on in `onOpen`, after the upgrade, so a step runs without them.
- **A new column** is `ALTER TABLE … ADD COLUMN`. Below API 30 (minSdk is 28) anything else
  rebuilds the table: create, copy, drop, rename.
- **A new `game_metadata` column** also deletes every `game_metadata` row: the scraper only
  fills games with no entry, and a NULL reads as "libretro has no value".
- **A change to what a scrape stores** (`displayTitle()`, `discSetName()`, the merge of
  same-named records) deletes the `game_metadata` rows too.
- **A change to what the folder scan lists** (`romFiles()`, the disc-set members it hides)
  clears every console's `roms_tree_modified`, so each folder is scanned again.

### Storage

The launcher holds no storage permission, not even All Files Access off Play. Each piece
reaches only what the user granted in the system's folder picker:

- **A console's ROM folder** is a tree of the external storage provider (internal storage
  and SD cards), kept as `roms_tree`, which is also the folder's identity. The path shown
  for it is derived from the document id `<volume>:<relative/path>`. Listing, reading an
  m3u and hashing a ROM all go through that grant.
- **A ROM reaches RetroArch** as a document under that tree, with the tree's grant lent
  through the intent's ClipData (RetroArch PR #18805: not in the 1.22.2 tag, but in the
  Play build of 2026-10-30 and the nightlies). RetroArch names the
  content, and so its states, after the percent-encoded document id
  (`primary%3AROMs%2Fgba%2FGame.zip`), on the Play build of 2026-10-30 and the nightly of
  2026-12-08; `SaveStates.contentNames` also tries the plain file name, should a later
  build decode it.
- **Config, saves and states** live in `MiniLauncher/` inside RetroArch's folder, through
  a grant on that folder (`RetroArchStorage.kt`), whichever folder the user picked; its
  tree is kept in the options. The default is RetroArch's media folder,
  `Android/media/<package>` on internal storage. RetroArch writes there by path with no
  storage permission, which the Play build does not even declare, and it may use files
  there that another app created. RetroArch creates the folder at its first start, so
  before then the picker cannot open in it; the launcher checks for it by path, which needs
  no grant. Without it, once the user has been sent to open RetroArch for this install,
  the picker opens on `RetroArch` at the top of storage, where the retroarch.com build
  keeps its files when it holds All Files Access (doc §8). The media folder goes when
  RetroArch is uninstalled; a grant on it holds again once RetroArch makes it anew.

Checked on the Retroid and a stock Android 14 emulator:
- `java.util.zip.ZipFile` cannot read a ROM through its grant: it opens only a path, and
  the app may not open a provider descriptor's file by any path, its `/proc/self/fd` link
  included. `ZipDirectory.kt` reads the central directory from the descriptor instead.
- The folder picker refuses a volume's top folder and `Download` ("Can't use this folder").
- The picker takes its start as a document uri; given a tree uri it opens wherever it was
  last used. For a folder that does not exist it opens at the volume's top instead.
- With no permission, an app sees by path every folder of shared storage, another app's
  `Android/media/<package>` included, and a folder another app creates shows up at once.
  Listing a folder hides the other apps' files in it.
- RetroArch's own documents provider (`<package>.documents`: "Core Data", its private data
  folder, and on the Play build "User Data") was the launcher's first home for its folder.
  It was dropped for the media folder: the picker cannot open in that provider (DocumentsUI
  fails to build its document stack), so the user had to find it in the picker's menu, and
  nothing in it could be reached from outside RetroArch.

### Rejected: Web source

A console had a download page, opened in the browser as a Custom Tab, whose downloads the
launcher listed on return and moved into the ROM folder. It was removed with All Files
Access, which was what let the launcher see the browser's `MediaStore.Downloads` rows:
without it a query returns only the caller's own rows, `Download` cannot be granted as a
tree, and no browser lets an app choose its download folder. What remains without the
permission is the system picker opened on Downloads after the tab closes: touch only (on
the Retroid, A in the picker jumped to another folder instead of picking), with no
pre-ticking or greying of running downloads, and a copy plus delete in place of a rename.
A file manager does the same. Downloading inside the launcher was rejected earlier: a
WebView hands over a URL to fetch again, which fails behind a captcha, a form POST or a
one-time link, and GeckoView, which hands over the response, is tens of MB.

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
- The generated config lives in the launcher's folder in RetroArch's folder
  (`<RetroArch storage>/MiniLauncher/retroarch.cfg`); the user's own RetroArch config is never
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
