# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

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

No system Java is installed; use Android Studio's bundled JDK:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
```

- Build: `./gradlew assembleDebug`
- Install on connected device: `./gradlew installDebug`
- Unit tests: `./gradlew test`
- Single test class: `./gradlew :app:testDebugUnitTest --tests "com.example.minilauncher.LibretroDatabaseTest"`

There is no emulator workflow — the app only makes sense against real RetroArch on a real
device (loopback HTTP/UDP, overlay windows, gamepad input). Verification is manual on the
Retroid over adb.

**Dev gotcha:** a running RetroArch keeps its already-loaded config. After changing
generated-config keys, restart it: `adb shell am force-stop com.retroarch.aarch64`.

## Architecture

One APK, a handful of loosely coupled pieces (doc §2):

- **[MainActivity.kt](app/src/main/java/com/example/minilauncher/MainActivity.kt)** —
  launcher home screen (the added consoles, then Apps, and a Setup row while a step the
  launcher cannot work without is still to do — the three grants, a console, RetroArch
  installed), a console's game list
  (`Console.games()`: scanned from that console's own ROM folder, filtered by its
  extensions, each row titled from the metadata store where it has an entry), a game's own
  screen, the options screen, the console picker, a console's own settings and the metadata
  download. In a game list A opens the game's screen and START launches it; on that screen
  A and START both launch. `launchGame()` writes the config, starts `OverlayService` and
  binds to it, and starts RetroArch from `onServiceConnected` — the service's `onCreate`
  has added the overlay window and started the trigger server by then, and the binding is
  dropped right there; it is only a readiness signal. Screens are a `Screen` sealed
  interface swapped in one `mutableStateOf`, each one naming its `parent` so B leaves to
  where it came from.

  The ROM folder is the one setting a picker sets rather than the form: its row hands A to
  the system folder dialog (`ACTION_OPEN_DOCUMENT_TREE`), and `RomFolder.kt` turns what comes
  back into a path. Since the list of games is built when a game list opens, a pick made from
  that list's settings replaces the form's `parent` with a freshly scanned one — which is why
  `Screen.ConsoleOptions.parent` is the one `var` among the screens. Reaching those folders at
  all is what the home screen's storage row is for: All Files Access, requested rather than
  assumed (doc §8) — and below Android 11, where there is no such grant, the legacy
  read/write pair through the runtime dialog instead.

  Adding a console *is* picking one: Options → Add Console opens the catalogue, and choosing
  a system saves it with the default build and core and drops straight into the same settings
  screen SELECT opens later, with the catalogue as its parent so B goes back for the next
  system. There is deliberately no separate add form to keep in step with
  the edit one, and no draft state anywhere — every row writes through to the store on the
  press. A system already on the home screen stays in the catalogue as a **disabled** row,
  so the list keeps one stable order to scroll through however much has been added. The
  form's Remove Console row opens a question screen (`Screen.RemoveConsole`) rather than
  removing on the press; A there removes and lands on home, B keeps.

  **Setup** is the first-run wizard, and deliberately a checklist rather than a flow: one
  `OptionsScreen` (`setupEntries()`) whose rows are the steps — Permissions, RetroArch,
  Cores, Shaders, Configuration — with the state as the value where there is one (`2 of 3`,
  `Installed`, `3 cores`). A step is skipped by not entering it, and the same screen serves
  the first run and every later visit (home's Setup row, and Options → Setup RetroArch at any time),
  so nothing records where a user got to: every value is derived, from the system (the
  grants and the installed RetroArch builds — `SystemState`, re-read in `onResume` since
  each changes on another activity) or the console store. Adding consoles is Options' own
  row and deliberately not a step, so the same row is never on two screens. Every row stays
  a live link to its step whatever its value says — a granted permission row still opens its
  settings screen, the RetroArch row always opens the build's store page, `Installed` or
  not; a disabled row means "cannot be chosen" (a system already in the catalogue), never
  "already done". Permissions is a second `OptionsScreen` with the three grants and their
  state; Cores, Shaders and Configuration are Files-style screens (`SetupScreens.kt`): a
  bulleted list and a line of text, nothing to focus — the added consoles' cores by their
  display names with the instruction under them, one per core; the shader instruction alone;
  and the confirmation naming the files a write would replace, where A writes them
  (`RecommendedConfig.kt`) and leaves. Y on the first two opens RetroArch's own menu through
  its launcher intent. The launcher cannot install cores or shaders itself (doc §4.4).

  The activity is also a **home app**: its intent filter carries `HOME`, so the home button
  and the home swipe land on it once the user makes it the default — the setup's Home App row asks
  through `RoleManager`'s dialog (the default-apps settings screen below Android 10);
  nothing an app does for itself can take the role. `launchMode="singleTask"` makes a home
  press reach the running instance as `onNewIntent`, which resets to `Screen.Home` the way
  a stock launcher returns to its first page. The Apps row is that home app's app list: every
  `MAIN`/`LAUNCHER` activity from `queryIntentActivities` (the manifest's `<queries>` names
  that intent, so Android 11+ package visibility lets it through), built when the screen opens
  like a game list is, one row per activity rather than per package.
- **[RetroArchLaunch.kt](app/src/main/java/com/example/minilauncher/RetroArchLaunch.kt)** —
  the RetroArch half of a launch, with no screen in it: `writeConfig()` re-asserts
  `requiredConfig(menuButton, resume)` — the launcher's essential keys — as a block at the
  end of the config file on every launch, keeping everything RetroArch has saved into it and
  stripping earlier copies of those keys first (RetroArch takes the *first* occurrence of a
  duplicate; doc §8) — `assertConfigKeys()` — then creates the folders those keys name. Built per launch rather than
  once, because the menu button is an option and `savestate_auto_load` is set on a resume
  launch only. `RETROARCH_DIRS` is the part of it that places RetroArch's user directories —
  config, saves, states — under `LAUNCHER_DIR` by key; `start()` fires the intent at
  `RetroActivityFuture` with `DATADIR` only, no `SDCARD`, and whatever is not in that map
  lands in RetroArch's private storage (doc §4.1). It answers with the message to show when
  RetroArch could not be started, and null when it was.
- **[ConsoleTypes.kt](app/src/main/java/com/example/minilauncher/ConsoleTypes.kt)** — the
  console catalogue: name, libretro cores and ROM extensions for the ~100 systems that have
  a RetroArch player. Transcribed from the [Daijishou platform
  definitions](https://github.com/TapiocaFox/Daijishou/tree/main/platforms); a type's `id`
  is what a stored console is keyed by, so entries may change but ids must not. A type's
  first core is its **default** — what a newly added console starts on and the only core
  the recommended config (`RecommendedConfig.kt`) has entries for — so the order is the
  launcher's own choice, not Daijishou's: Nestopia for NES, Gambatte for GB/GBC, PCSX
  ReARMed for PSX, and everywhere a core the Play Store build can install (its fixed list
  of 99, doc §4.4) ahead of one it cannot. A `Core`
  carries the three names RetroArch knows it by: `file` (the
  `<file>_libretro_android.so` id, and the half persisted in a console), `name` (`mGBA`
  against a file called `mgba`), which is the folder RetroArch saves a core's preset and
  options in (doc §8.1), and the folder it files save states under — which is how the
  overlay finds a slot's file (`SaveStates.kt`) — and `displayName` (`Nintendo - Game Boy
  Advance (mGBA)`), the row RetroArch's Core Downloader lists it as, which is what the
  setup's core list shows. The names come from a second source —
  `corename` and `display_name` in `assets/info/<file>_libretro.info` inside RetroArch's
  own APK, the same files as [libretro-core-info](https://github.com/libretro/libretro-core-info). A type's
  `libretroNames`
  are the `LIBRETRO:<name>` entries of the definition's `scraperSourceList` — the system as
  libretro-database and the thumbnail server name it, several where a system's games are
  split across databases, empty for the two dozen platforms libretro has no data for.
- **[DiscSets.kt](app/src/main/java/com/example/minilauncher/DiscSets.kt)** — games made of
  several files: an `.m3u` playlist standing for a set of discs, a `.cue` sheet standing for
  its track files. `discSetMembers()` reads the file names a set refers to, without any
  folder — a hand-written m3u's paths are not reliably right, so members are looked for by
  name beside the set. `Console.games()` hides those members, so a two-disc game is one row
  (the m3u) and a Redump cue is not followed by its bins; the scraper looks an m3u up
  through its first disc (libretro's databases have records for discs, none for playlists)
  and stores it under that record's name with the `(Disc N)` tag removed (`discSetName()`),
  since the playlist stands for every disc. A disc shown on its own row — no m3u beside it —
  keeps its disc tag in `displayTitle()`, the one tag that survives, so two discs can be
  told apart. Pure Kotlin, covered by the JVM unit tests.
- **[Consoles.kt](app/src/main/java/com/example/minilauncher/Consoles.kt)** — the consoles
  the user added: a catalogue entry plus the choices it cannot make — the RetroArch build
  (`RETROARCH_BUILDS`: `com.retroarch` / `com.retroarch.ra32` / `com.retroarch.aarch64`,
  shown as Universal/AArch32/AArch64 and kept in sync with the manifest's `<queries>`), the
  core, and `romsDir`, the folder its games are scanned from — empty until picked, since no
  folder is right by default, and empty is also what a console stored before the field
  existed reads as. The list is kept in name order — sorted on load, inserted in place on
  save — which is the order home lists it in. Picture settings (scaling, shaders, core options) are not the launcher's:
  the user sets them in RetroArch's own menu and RetroArch saves them into our config and
  beside it (doc §8, §8.1). Stored entries may still carry fields from settings the launcher
  no longer has; the reader ignores them.
  Compose state *and* a SharedPreferences entry, persisted as one JSON array.
  A console is looked up by its type id at the moment it is used, never captured — a game
  list outlives an edit made from it, so a held `Console` would launch the core it had
  before, and two presses inside one frame would both step from the same value.
- **[Options.kt](app/src/main/java/com/example/minilauncher/Options.kt)** — the launcher's
  own settings, as opposed to one console's: the values behind the global options screen.
  `MenuButton` — which gamepad button opens the in-game menu (Back, L2, R2, L3,
  R3), written into the generated config as `input_ai_service_btn`. The ids it carries are
  Android keycodes, because that is how RetroArch's Android joypad driver names buttons
  (doc §5). Same shape as `ConsoleStore`, and both stores read the one prefs file named by
  `LAUNCHER_PREFS`.
- **[RecommendedConfig.kt](app/src/main/java/com/example/minilauncher/RecommendedConfig.kt)** —
  the setup's Configuration step: tables of keys for the launcher's config and, per core
  (keyed by `Core.file`), core options and a shader preset, written into the folder
  RetroArch keeps that core's own under — `<config>/<core name>/<core name>.opt` and
  `.glslp`, the last a `#reference` to a preset under RetroArch's own `shaders_glsl`
  folder (doc §8.2). The per-core config override (`<core name>.cfg`) RetroArch reads
  from that same folder is deliberately not written: a setting worth recommending goes in
  the launcher's own config, and one the user wants for a single core is theirs to save
  from RetroArch's menu. One plan (`writes()`) serves both `files()`, what the
  confirmation lists, and `apply()`, so the two cannot disagree. A reset, not a merge: each
  file is replaced whole, so the config RetroArch saved — the user's own settings — goes
  with it, which the confirmation says. Written on the press and RetroArch's from then on —
  never re-asserted like the essentials are, so a value the user changes and saves in
  RetroArch's menu stays changed until the step is taken again. The `#reference` is an
  absolute path into RetroArch's private data dir, which RetroArch follows from our file;
  RetroArch rewrites the `.opt` as its full option list on core unload, our value kept
  (both verified, doc §8.2). Only the added consoles' cores get files, so a console added
  later needs the step taken again — one set of files per *core*, since that is what every
  one of them is named after, so two consoles on one core, on one RetroArch build or two,
  are written once (the preset then names the build of the first console using that core).
- **[SetupScreens.kt](app/src/main/java/com/example/minilauncher/SetupScreens.kt)** —
  `CoresScreen`, `ShadersScreen`, `ConfigurationScreen` and, sharing their shape, the
  `RemoveConsoleScreen` question — one `InstructionScreen` shape behind them:
  `MenuScaffold`, the Files screen's `BulletList`, a caption line of text (under the list
  where the list is the point, above it where it introduces the list) and a hint bar.
  Their keys are `MainActivity.dispatchKeyEvent`'s.
- **[Metadata.kt](app/src/main/java/com/example/minilauncher/Metadata.kt)** — what is known
  about a game beyond its file: `GameMetadata` (the libretro database name, year, developer,
  publisher, genre) and `MetadataStore`, which keeps it under
  `<shared>/MiniLauncher/metadata/` — one JSON per console keyed by ROM file name, the box
  art as `<typeId>/<rom name>.png`, and the downloaded databases in `rdb/`. Only a found game
  is written: a miss is retried on the next run, which costs nothing once the database is
  local. Synchronized, because the scraper writes from its thread while a list is built on
  the main one.
- **[MetadataScraper.kt](app/src/main/java/com/example/minilauncher/MetadataScraper.kt)** —
  the download behind Options → Metadata, from libretro's own data (no account, no
  key): the console type's `libretroNames` name an `.rdb` in libretro-database and a folder
  on thumbnails.libretro.com. A game is matched by CRC32 — read from a zip's central
  directory, streamed for a bare file up to 64 MB — and by file name otherwise, which is
  what finds a Redump-named disc image (their hashes are never in the database); an `.m3u`
  is looked up as its first disc (`DiscSets.kt`). Records
  sharing a name are merged before lookup: a database built from several DAT sources (NES
  has 30 000 records for 1 500 USA titles) lists a game once per dump, and libretro's year,
  developer and genre hang off particular dumps — rarely the first listed, and often not the
  one a ROM's CRC lands on. One job on
  `lifecycleScope` + IO; `progress`, `stats` and `error` are Compose state read by
  `MetadataScreen` alone. A downloads what is missing; Y asks to reset — the screen shows
  the question in place of its numbers (`MainActivity.confirmingReset`), A there removes
  the whole metadata folder (entries, box art, databases; `MetadataStore.clear()`) and B
  keeps it — after which START downloads everything again, against fresh databases. B
  during a download cancels; the job stops at the next game and everything written stays.
  `running` is "not completed" rather than "active" so a second A during that wind-down
  cannot start a job beside the first; the reset runs as that same job.
- **[LibretroDatabase.kt](app/src/main/java/com/example/minilauncher/LibretroDatabase.kt)** —
  the `.rdb` reader (`RARCHDB\0`, an index offset, then msgpack maps until a nil; only the
  forms libretro's writer emits are decoded), plus `displayTitle()` — the database name
  without its trailing `(USA) (Rev 1)` groups, a `(Disc N)` group excepted, article left
  where No-Intro puts it so the list keeps the order the file names have — and
  `thumbnailFileName()`, libretro's rule of
  replacing `` &*/:`<>?\| `` with `_`. Pure Kotlin, covered by the JVM unit tests.
- **[MetadataScreen.kt](app/src/main/java/com/example/minilauncher/MetadataScreen.kt)**,
  **[GameScreen.kt](app/src/main/java/com/example/minilauncher/GameScreen.kt)** and
  **[FilesScreen.kt](app/src/main/java/com/example/minilauncher/FilesScreen.kt)** — the
  screens with nothing to focus: the download's numbers, one game's box art beside its
  details (region and year on one line — the region read off the database name's tags,
  `region()` in `LibretroDatabase.kt`, not a stored field — then genre, developer,
  publisher), and the bulleted list of the files a game is made of (`gameFiles()` in
  `DiscSets.kt`: the ROM, then a set's members and theirs, an m3u of cues of bins), which the
  game screen's Y opens — its `BulletList` and `ScrollingBody` serve the setup's screens
  too. Their A/START/B — the game screen's X and Y and the metadata screen's Y — are taken
  in `MainActivity.dispatchKeyEvent`, since no row is there to receive a key. D-pad up and
  down on the list screens are the one exception: `ScrollingBody` is a focusable column
  that takes the focus on show and scrolls a quarter of its height per press, so a file
  list longer than the screen (the Configuration confirmation grows with the consoles)
  can be read through, and the focus search never runs on those keys. The box art is
  decoded from disk inside the screen (`produceState` on IO) so the screen swap does not
  wait on a file.
- **[RomFolder.kt](app/src/main/java/com/example/minilauncher/RomFolder.kt)** — the one place
  SAF appears: the system folder picker answers with a `content://` tree URI, and nothing
  downstream can use one (the scan is `File.listFiles()`, RetroArch's `ROM` extra is a path),
  so the URI is turned into a path the moment it is picked and only the path is stored. No
  persistable URI permission is taken — reading the folder later is All Files Access's job.
  A tree with no file behind it (Downloads, Drive, another app's provider) returns null and
  the pick is refused.
- **[OverlayService.kt](app/src/main/java/com/example/minilauncher/OverlayService.kt)** —
  foreground service owning the overlay window (`TYPE_APPLICATION_OVERLAY`, added hidden at
  launch) and the trigger HTTP server. Open/close only flips window focusability and
  visibility. The overlay is the menu (Continue, Save, Load, Settings, Quit) plus the slot panel,
  shown beside it whenever Save or Load is the highlighted row — the rows report their
  focus through `MenuEntry.onFocused`. Left/right on those rows step the slot (taken in the
  service's `onKey`, so the focus search never leaves the row); A on the row is the confirm,
  through the row's ordinary activation; B hides the overlay. Which slots are taken is read
  once per open, and the taken slots' pictures are decoded right after on a worker thread
  (`readSlots()`), a batch overtaken by the next open being dropped. The launch intent tells
  the service which ROM is running, which titles the overlay and locates its slot files.
- **[OverlayScreen.kt](app/src/main/java/com/example/minilauncher/OverlayScreen.kt)** — the
  overlay as drawn: `MenuScaffold` with the game's title and the B/A hints, and a body of
  two columns — `MenuList` of the service's entries on the left, and on the right the slot
  panel when the service hands it a `SlotPanel` (what the picker shows for the selected
  slot). The panel's column is reserved whether or not the panel is up, so the rows never
  reflow as the highlight moves. A body narrower than `MenuDimens.OverlayColumnsMinWidth`
  (500dp — a phone held upright) stacks the two instead, each block as tall as its content.
  A pure picture of the service's state, which is what lets it have a preview; the scrim
  stays on the window root.
- **[SlotPicker.kt](app/src/main/java/com/example/minilauncher/SlotPicker.kt)** — the
  slot panel itself, MinUI's framed preview box over a row of dots. The box shows the frame
  the slot was saved at, drawn nearest-neighbour, or "Empty Slot" / "Taken Slot" when
  there is no picture. Its shape is the caller's to give (`aspect`): the service passes
  the selected picture's own, so it fills the box exactly, and for a slot without one the
  shape of any picture the game has, `SlotPreviewAspect` (4:3) failing that — so the box
  holds still while stepping across the slots (doc §7.1). Its size is the most its room and
  `MenuDimens.SlotPanelMaxWidth`/`MaxHeight` allow in both directions — the caps in dp,
  so a savestate thumbnail is not blown up across a large phone — and the service's
  thumbnail decode is bounded by that same max width. A pure picture of the service's state: it is
  handed an `ImageBitmap`, does no file IO, is not focusable and handles no keys.
- **[SaveStates.kt](app/src/main/java/com/example/minilauncher/SaveStates.kt)** — the
  overlay's eight save slots: RetroArch slots 500–507, the file each one is —
  `<states>/<core name>/<rom>.state<n>`, per core because only the core that made a state
  can load it — and its picture. Nothing reports a slot back from RetroArch, so "Empty
  Slot" vs "Taken Slot" is a file-exists check against that path, which the generated
  config pins (doc §7.1, §8). The picture is RetroArch's own savestate thumbnail, `<state file>.png`, which
  `savestate_thumbnail_enable` in the generated config has it write beside every state —
  from the core's cached frame, so a save made while the overlay holds focus gets one too
  (doc §7.1). `loadThumbnail()` decodes one, bounded in width; it blocks, so it is the
  service's worker thread that calls it. Also the **resume state**, `<rom>.state.auto` —
  RetroArch's own auto-save, which `savestate_auto_save` in the generated config has it
  write on every exit, the overlay's Quit included, and `savestate_auto_load` has it read
  at content start on a resume launch only (doc §7.1, §8). A game whose file exists gets an
  X hint at the footer's left end of its list row, and X launches it with `resume = true`
  from that row and from its screen. Which game is in front — the list's highlighted row
  (`MenuEntry.onFocused`) or the open game screen, set by the screen setter so it survives
  a trip to Files and back — is `MainActivity.focusedGame`, and its resumability is re-read
  in `onResume`, because the game just quit has a state its list was built without.
- **[AiServiceHttpServer.kt](app/src/main/java/com/example/minilauncher/AiServiceHttpServer.kt)**
  (trigger in) + **[NciClient.kt](app/src/main/java/com/example/minilauncher/NciClient.kt)**
  (commands out) — the two loopback channels to RetroArch.

UI: [MenuScreen.kt](app/src/main/java/com/example/minilauncher/MenuScreen.kt) holds the
MinUI-style screen shape — `MenuScaffold` (title, body, footer) and, built on it,
`MenuScreen`, which serves *every* list screen: launcher home, game list and the in-game
overlay alike. It also owns the `HintBar`, where a one-letter button gets a circle and a
named one (SELECT) a pill; a screen's footer is two of them (`HintBars`), the row's own
hints at the right end and, on its own at the left, one that comes and goes with the
highlighted row (`ResumeHint`) or belongs to the screen rather than a row (home's SELECT). `MenuScaffold`'s title is left-aligned by default and centred by
the options screens (`titleAlignment`). The scrolling body, `MenuEntry` and the shared
row-height cache (`MenuRowHeight` / `LocalMenuRowHeight`) live in
[MenuList.kt](app/src/main/java/com/example/minilauncher/MenuList.kt); `MenuList` is the
`MenuEntry` list, `MenuBody` the lazy scroller under it, taken directly by any screen whose
rows are not `MenuEntry` rows. A body that does not fill its viewport is only as tall as its
rows (which is what lets the overlay stack its slot panel right under the menu), unless it is
`centred`, when it holds the viewport to centre in it. A `MenuEntry` with
`enabled = false` is `clickable`'s own disabled state rather than a grey paint job: the row
leaves the focus search, so the D-pad steps over it in one press, and it reports itself
disabled to accessibility. `MenuColors.ContentDisabled` is the matching colour, opaque
rather than white-at-an-alpha so a game cannot show through the glyphs on the overlay.
`OptionEntry.enabled` is the same thing on an options row.
A body also opens on a row rather than on nothing: `MenuPosition`, a plain-field holder each
row-bearing `Screen` owns, keeps the row at the top of the viewport and the highlighted one,
and a `MenuBody` built from it starts scrolled there (`rememberLazyListState`'s initial
index) and has that row ask for the focus (`Modifier.menuInitialFocus`). A screen never
shown starts on its first row; one returned to with B lands where it was left. The request
is made by the row, not the list, because a lazy row exists only once the list has measured
— a request from the list's own effect would throw. It lands a frame after the swap, so the
row paints itself highlighted from the first frame. `MenuPosition.target()` is what makes a
remembered row that has since been disabled (a system just added, in the catalogue) or
dropped (a done setup row, on home) fall to the nearest enabled one. The request is made
once per showing, not once per composition of that row: `MenuPosition.focusLanded` is set
by the first row to report the highlight and armed again by `target()`, since a lazy list
composes the opening row afresh every time it scrolls back into view — the prefetcher a row
before that — and a second request would drag the highlight back up the list.
[OptionsMenu.kt](app/src/main/java/com/example/minilauncher/OptionsMenu.kt) is the odd one
out: it reuses `MenuScaffold` but fills it with a label/value table and a help line for the
focused option instead of a hint bar. It serves the options screen, a console's own settings
*and* the console catalogue alike — the catalogue being a screenful of valueless rows whose
names say enough, so it passes no descriptions and that line stays blank (it still holds its
space, so the table sits at the same height on every screen). A row's A normally steps its value, unless the
row names an `onSelect` — which is what makes the action rows (Add Console, Remove Console,
and every row of the catalogue) work, and what lets ROM Folder show a value it does not step:
it has no list of folders to walk, so A opens the system picker instead. The table is `MenuBody(centred = true)`: a short list
gathers around the middle of the screen, a long one scrolls exactly as a game list does. Its
rows span the screen and carry `OptionTableInset` themselves rather than being inset as a
block, which is what keeps the list measuring at the same width as every other screen's — the
row-height cache is keyed on that width.
The value column is not a width chosen anywhere: the label takes what it needs and the value
is weighted, so it is the screen and the option's own name that decide how much room a value
gets. Values end on the row's right edge, which is what lines them up down the screen
however much of it each row hands them. `OptionValue` covers the rest: a value that still
overruns its column is walked to its far end and back while its row is focused — holding at
each end, both edges fading over what is still hidden — rather than being truncated, since
`mupen64plus_next_gles2` and `_gles3` are the same string until nearly the end. Its overflow
travels from the measure block to the animation in a plain field for the same reason
`MenuRowHeight` does. The game list still just clips.

[BatteryIcon.kt](app/src/main/java/com/example/minilauncher/BatteryIcon.kt) is the battery
indicator at the right end of every `MenuScaffold` title row — launcher and overlay alike,
since both hosts are plain Contexts to the sticky `ACTION_BATTERY_CHANGED` broadcast it
reads. A Canvas drawing, not an asset: an outline filled to the level from its base (terminal
on the left), a grey bolt over the fill while plugged in. The status is a `State` read in the draw block, so a
level change repaints the icon without recomposing anything. The title is single-line and
takes the width the icon leaves, fading like a row does; a centred title keeps the icon's
width free on its other side too, so it stays centred on the screen.

[MenuStyle.kt](app/src/main/java/com/example/minilauncher/MenuStyle.kt) is the design
system — there is no MaterialTheme in this app (no `compose-material*` dependency at all),
so it is plain objects: `MenuTextSize` (a scale derived from one base font size),
`MenuDimens`, `MenuColors`, and the primitives `MenuText`, `PillLabel`, `Modifier.pill`,
`Modifier.menuRowFocus`, `Modifier.menuRowKeys`. `MenuDimens.PillInsets` is applied in
exactly one place (`Modifier.pill`) and is what makes titles left-align with the rows
below them — do not inline it back. Sizes that genuinely depend on each other are written
as relations (the hint bar reuses the pill's insets; badge and clip-fade widths derive from
the font, so they track a non-default system font scale); `ScreenPadding`, `SectionGap` and
`RowGap` are deliberately *not* derived — they only look like multiples of the others.

No composable paints a screen background. The launcher gets black from the activity's
`android:windowBackground` (res/values/themes.xml) and the overlay gets its scrim from the
root view in `OverlayService.ensureOverlayView()` — it must stay on that root, because
that is the view `show()`/`hide()` toggle, and on the ComposeView the dim would linger over
the running game. The title pill is drawn unconditionally: invisible against the launcher's
black, legible against a game.

Navigation is Compose's stock focus traversal, not a custom selection model: rows are
focusable, the focused row is the highlighted one, and gamepad buttons arrive via
Android's fallback keymap (BUTTON_A → DPAD_CENTER, BUTTON_B → BACK). The overlay window
has no activity back-dispatch, so OverlayService intercepts B/BACK on its root view
and lets every other key flow to the focus system.

Six keys sit outside that model. **A and B are there for latency** — every stock Android
path for them fires on the button *release*, which on a handheld means sitting out the
whole ~100ms hold before anything starts. SELECT, START, X and D-pad left/right are there
for dispatch reasons instead.

A row states all of its own in one place: `RowKeys` names what A, START, X and left/right
do on it, and `Modifier.menuRowKeys` is the single `onPreviewKeyEvent` that runs them, with
`clickable` under it for touch. A null action there is a key the row does not take, left to
the focus search. So the rows differ in what they *draw* — a list row against an options
row — not in how they listen, and the keys below say what the one handler does with each:

- **A** activates the focused row on the key *down*. `Modifier.clickable` is still in the
  chain for touch, but it runs `onClick` from its **KeyUp** handler. It must be
  `onPreviewKeyEvent`, not `onKeyEvent`: preview handlers all run before any `onKeyEvent`,
  whereas key dispatch starts at the *last* key-input node in the row's chain —
  `clickable`'s — and bubbles outwards, so a plain `onKeyEvent` would lose to it.
- **B** leaves a sub-screen for its `Screen.parent` from `MainActivity.dispatchKeyEvent`,
  also on the down, because the back dispatch `BackHandler` listens on runs on the release.
  That works because
  `dispatchKeyEvent` sees the key before ViewRootImpl hands it to the back dispatcher, and
  because BUTTON_B is caught before the fallback keymap can turn it into BACK — so only one
  of the two keycodes arrives per press. `BackHandler` stays for the *gesture* back, which
  never becomes a key event: it is what keeps an edge swipe landing on home instead of
  finishing the launcher. The overlay has always done this, in `KeyInterceptingFrameLayout`.
- **SELECT** has no fallback mapping and can be pressed with nothing focused, so
  `MainActivity.dispatchKeyEvent` takes it directly. It opens whatever settings the current
  screen has — the options screen from home, a console's own settings from its game list —
  and is consumed everywhere else.
- **START** has no fallback mapping either, so it reaches the focused row as itself: a row
  with a `MenuEntry.onStart` takes it through its `RowKeys`, on the down like A. With
  nothing focused it does nothing, as stock. A screen without rows says so
  itself — `Screen.rowless`, true for Metadata, Game, Files, Remove Console and the setup's
  Cores, Shaders and Configuration — and `dispatchKeyEvent` takes A, DPAD_CENTER, START, X
  and Y for those screens only, so a list's DPAD_CENTER still reaches Compose. All five are
  consumed there whether or not the screen gives one a meaning, and what each one does is
  `rowlessAction()`: one branch per screen, not one per key, so a screen added to the
  family cannot be given half a keypad. Y on Cores and Shaders opens RetroArch's menu.
- **X** is START's twin: `MenuEntry.onX`, taken by the same handler (BUTTON_X's fallback is
  DEL, which only applies to a press nothing handled), and on the
  Game screen by `dispatchKeyEvent`. It resumes the game in front when it has a resume
  state (`SaveStates.kt`), and does nothing otherwise. The list row carries the X hint; the
  game screen keeps the shortcut but not the hint, its left hint being Y FILES.
- **D-pad left/right** are `RowKeys.onStep`, which only an options row with a value to walk
  names; they are consumed there so the focus search does not wander sideways out of the
  row, and a row without a value leaves them alone. They are the one pair that acts on key
  *repeats* as well as the first press, so a held key walks a long list of values — A,
  START and X fire once per press and swallow the repeats and the release with it.

Two rendering details exist purely to keep a screen swap down to one heavy frame; verify
with `dumpsys gfxinfo <pkg> framestats` before changing either. A swap is the one frame that
composes the whole screen, followed by one or two cheap ones (a few ms: the focus landing on
the opening row, and the X hint it brings) — what must not happen is a second *full*
composition. `MenuText`'s clip flag is written
from `onTextLayout` and read *only* in the layer and draw blocks, never in composition —
reading it in composition made the game list take 3 full frames instead of 1. And `MenuList`'s
probe-row height is cached in a `MenuRowHeight` provided through `LocalMenuRowHeight`
**above** MainActivity's `key(current)`, so a screen swap reuses it rather than re-measuring
on the frame that swap makes most expensive.

Focus consequences worth knowing before "fixing" them: a window gaining focus auto-focuses
the first row (launcher at start, overlay on open — the latter reproduces MinUI's "reopen
on Resume"). Moving to a sub-screen *within* a focused window would leave nothing focused,
which is what `MenuPosition` is for (above). The first press after entering touch mode is
swallowed. No wrap-around at list ends. Both accepted as stock behaviour.

### The loop that makes it work (doc §3)

1. Launch: write config → start overlay service (window attached hidden, HTTP server up) →
   intent at RetroArch with `ROM`/`LIBRETRO`/`CONFIGFILE` extras.
2. Trigger: RetroArch's **AI Service hotkey** (its only hotkey that calls out to a URL)
   POSTs to our server on `127.0.0.1:53716`; the server replies `200 {}` (which RetroArch
   silently discards) and signals the overlay to show.
3. Pause: the overlay becoming focusable makes RetroArch lose window focus, and on Android
   **window focus is the pause system** — no pause command exists in this design, and
   sending one introduces races (doc §6.3).
4. Menu actions go over **NCI** (UDP text to `127.0.0.1:53715`). While the overlay is
   visible RetroArch is idle and only what is checked before its idle early-out gets
   through: `QUIT`, `MENU_TOGGLE` and the argument-taking forms (`SAVE_STATE_SLOT <n>`,
   `LOAD_STATE_SLOT <n>`, …); the rest of the hotkey-injected forms (`PAUSE_TOGGLE`,
   argument-less `SAVE_STATE`, …) are dropped (doc §7.1). Settings is hide + `MENU_TOGGLE`
   with nothing waited for between — the toggle is honoured while idle, so there is no race
   to sequence around (doc §7.2). RetroArch's menu is left its own way; the trigger button
   is dead while it is up.
5. Close: hide the overlay, send nothing — focus returns, game resumes.

### Invariants to preserve

- Both ports are deliberately non-default (NCI 53715, AI service 53716) so a stock
  RetroArch instance is never triggered or commanded accidentally. The generated config
  derives from `NciClient.PORT` and `OverlayService.AI_SERVICE_PORT` — never let
  config and code drift apart.
- The generated config lives in launcher-owned shared storage
  (`<shared-storage>/MiniLauncher/retroarch.cfg`); the user's own RetroArch config is never
  touched. The user's own settings reach a launch by being saved into our file from
  RetroArch's menu (Save Current Configuration — `config_save_on_exit` is `false`), and
  `writeConfig()` re-asserts our keys over that save (doc §8).
- The HTTP server binds loopback only; keep it that way.
- The overlay window's root view must stay **non-focusable**. It fills the window, so if it
  takes the view focus a D-pad focus search finds no candidate below it and focus never
  enters the menu — the overlay renders but ignores the D-pad (doc §6.2).
- The AI Service hook is a side door, not an API — when bumping the supported RetroArch
  version, re-verify the findings in doc §5–§7.

## Code comments

Comment only what would be **misread** without it. If a reader reaches the right conclusion
from the code alone, say nothing — the running commentary costs more than the occasional
re-read.

Worth a comment:

- A line that looks redundant or removable but is load-bearing: `MenuDimens.PillInsets`
  applied in exactly one place, the `onPreviewKeyEvent` sitting next to a `clickable`.
- A constraint an obvious "cleanup" would violate: the overlay root staying non-focusable,
  `clipped` never being read during composition, `MenuRowHeight` holding plain fields
  instead of snapshot state.
- A choice made *against* the obvious alternative — name the alternative and why it lost
  ("Preview rather than onKeyEvent: …", "Plain fields rather than snapshot state: …").
- A fact that lives outside this repo: RetroArch behaviour, an Android dispatch order, a
  device quirk. Cite the design doc by section (`doc §6.3`) where it is written up.

Not worth a comment: what the code already says, type information, or a walkthrough of an
obvious block.

Two rules that matter more than the rest:

- **Write for someone who never saw the previous version.** No "used to", no "now", no
  "changed to", no before/after numbers. A comment that only parses as a diff is stale the
  day after it lands.
- **Keep the long rationale out of the code.** Measurements, alternatives explored and
  design history belong in this file or in
  [doc/retroarch-overlay-launcher.md](doc/retroarch-overlay-launcher.md). The comment at the
  call site is the short form whose only job is to stop a wrong edit.

File-header blocks are the deliberate exception: each UI file opens with a short `/* … */`
saying what the file owns and how it sits against its neighbours. Keep that habit — it is
what makes the per-line comments able to stay this sparse.
