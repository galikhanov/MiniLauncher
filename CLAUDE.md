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
  launcher home screen (Recently Played once anything has been played, the added consoles,
  then Apps — nothing else: permissions, setup and adding consoles are all reached through
  Options), a console's game list
  (`GameLibrary`: the console's game rows, titled from the scraped metadata where a game
  has an entry), the recently played list, a game's own
  screen, the options screen, the console catalogue, a console's own settings and the metadata
  download. In a game list A opens the game's screen; on that screen A starts the game. X
  resumes a game that has a resume state, from either (`SaveStates.kt` below). START is no
  screen's. `launchGame()` writes the config, starts `OverlayService` and
  binds to it, and starts RetroArch from `onServiceConnected` — the service's `onCreate`
  has added the overlay window and started the trigger server by then, and the binding is
  dropped right there; it is only a readiness signal. A launch also opens a `plays` row,
  taken back if RetroArch is never started, and `onResume` ends it (`GameLibrary` below).
  Screens are a `Screen` sealed
  interface swapped in one `mutableStateOf`, each one naming its `parent` so B leaves to
  where it came from.

  **Recently Played** is a game list across the consoles: the games with a play, by the
  latest one, capped at 1 000 (`GameLibrary.RECENT_LIMIT`), no headings, no console named
  on a row. Its rows are a game list's (`gameEntry()`): A opens the game's screen, X
  resumes; it has no `consoleId`, so SELECT and L1/R1 mean nothing there. It is built like
  a game list — from the database in the opening frame unless a folder among its games
  changed since its scan, which is scanned first off the main thread, so a game deleted
  since is not offered; a console with no folder to read lists none of its games here, as
  its own list lists none. `Screen.Menu.lastPlay` is when the latest play it lists started:
  `upToDate()`, run on B and in `onResume`, rebuilds it when a play has started since, and
  the rebuilt list opens on its first row — the game just played. The home row comes and
  goes with `anyPlayed`, and `refreshAnyPlayed()` moves home's highlight with it so it
  stays on the row it was on.

  The ROM folder is the one setting a picker sets rather than the form: its row hands A to
  the system folder dialog (`ACTION_OPEN_DOCUMENT_TREE`), and `RomFolder.kt` turns what comes
  back into a path; the game list is built when it opens, so the next one opened lists the
  new folder. Reaching those folders at
  all is what the Permissions screen's Storage row is for: All Files Access, requested rather than
  assumed (doc §8) — and below Android 11, where there is no such grant, the legacy
  read/write pair through the runtime dialog instead.

  Options → Consoles is the one place consoles are managed: the catalogue, every system in
  one stable order, a filled circle (`OptionEntry.checked`) on each one already on the home
  screen and an empty one on the rest. A on a system opens its settings, and on one not yet
  added saves it first with the default build and core — adding a console *is* choosing it.
  The catalogue is the settings screen's parent either way, so B goes back to it. There is
  deliberately no separate add form to keep in step with the edit one, and no draft state
  anywhere — every row writes through to the store on the press, and a value picked from
  its list (`Screen.Choice`, below) on the pick. The one other way into a
  console's settings is SELECT on its game list (unhinted there), with that list
  as their parent. A game list is built when it opens, so B back to one goes through
  `upToDate()`: a list whose console's folder is no longer the one it was built from
  (`Screen.Menu.romsDir`) is built again, and one whose console is gone gives way to home.
  The form's Remove Console row opens a question screen (`Screen.RemoveConsole`) rather than
  removing on the press; A there removes and lands back where the settings were opened
  from — the catalogue, or home in place of the removed console's list — B leaves.

  **Setup** is the first-run wizard, and deliberately a checklist rather than a flow: one
  `OptionsScreen` (`setupEntries()`) whose rows are the steps — RetroArch, Cores, Shaders,
  Configuration — with the state as the value where there is one (`Installed`, `3 cores`).
  A step is skipped by not entering it, and the same screen serves
  the first run and every later visit (Options → Setup RetroArch),
  so nothing records where a user got to: every value is derived, from the system (the
  grants and the installed RetroArch builds — `SystemState`, re-read in `onResume` since
  each changes on another activity) or the console store. Adding consoles is Options' own
  row and deliberately not a step, so the same row is never on two screens. Every row stays
  a live link to its step whatever its value says — a granted permission row still opens its
  settings screen, the RetroArch row always opens the build's store page, `Installed` or
  not; a disabled row would mean "cannot be chosen", never "already done". Permissions is
  not a setup step but Options' own row (value `2/3`), since the grants are the launcher's
  rather than RetroArch's: a second `OptionsScreen` with the three grants and their state.
  Cores, Shaders and Configuration are message screens (`SetupScreens.kt`): a
  bulleted list and a line of text, with no rows — the added consoles' cores by their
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
  name beside the set. The folder scan (`GameLibrary.kt`) hides those members, so a two-disc game is one row
  (the m3u) and a Redump cue is not followed by its bins; the scraper looks an m3u up
  through its first disc (libretro's databases have records for discs, none for playlists)
  and stores it under that record's name with the `(Disc N)` tag removed (`discSetName()`),
  since the playlist stands for every disc. A disc shown on its own row — no m3u beside it —
  keeps its disc tag in `displayTitle()`, the one tag that survives, so two discs can be
  told apart. Pure Kotlin, covered by the JVM unit tests.
- **[LauncherDatabase.kt](app/src/main/java/com/example/minilauncher/LauncherDatabase.kt)** —
  the launcher's SQLite database, in private storage (`databases/launcher.db`, a plain
  `SQLiteOpenHelper`, no Room): `retroarch_builds` (the three builds, seeded in `onCreate`
  — an enum kept as a table, which `consoles` references), `consoles`, `games` (one row per
  ROM file, by `console_type_id` and `file_name`; a title for a game with no entry is the
  file name less its extension, made in Kotlin), `plays` (one row per launch, in epoch
  milliseconds: `started_at`, `ended_at` — NULL while it is open — `screen_off_since` while
  the screen is off and `screen_off_ms` added up; last played, play count and total time
  are all aggregates over it) and `game_metadata` (at most one row per
  game, present only for a game the scraper found: libretro's record, one field a column —
  `display_title`, `region`, `year`, `month`, `developer`, `publisher`, `genre`, `players`,
  `esrb_rating`, `franchise`, `description` — `display_title` being `NOT NULL` and the
  other NULLs meaning "libretro has no value"). The columns are the fields libretro's
  databases fill for a real share of games; `rumble`, `analog`, `enhancement_hw`,
  `edge_rating`, `origin` and the like are on a few percent or fewer, and the hashes,
  serial and ROM name describe a dump rather than the game. A console owns its games and
  a game its metadata and plays through `ON DELETE CASCADE`, so Remove Console is one
  delete and takes the console's games, metadata, plays and all, with it — as a rescan
  that drops a renamed or deleted file's row takes its plays. One helper per process
  (`LauncherDatabase.get()`), shared by the activity and the overlay service. A schema change is a version step
  in `onUpgrade` (`if (oldVersion < N)`, oldest first) that keeps the rows: version 6 is
  the oldest migrated from, and anything older is dropped whole and made again by
  `onCreate`. Foreign keys are switched on in `onOpen`, after the upgrade, so a step runs
  without them. Writing a step:
  - **A new column** is `ALTER TABLE … ADD COLUMN`. Below API 30 (minSdk is 28) that is
    all SQLite's `ALTER TABLE` can do besides renaming a table; anything else — dropping or
    renaming a column, changing a constraint — rebuilds the table: create the new one,
    copy the rows across, drop the old one, rename. With foreign keys on, that drop
    would delete every row through `ON DELETE CASCADE`, and they cannot be switched off
    inside `onUpgrade`'s transaction — hence `onOpen`.
  - **A new `game_metadata` column** also deletes every `game_metadata` row. The scraper
    only fills games with no entry, so old entries would keep a NULL there for good, and a
    NULL reads as "libretro has no value". The games, box art and downloaded `.rdb` files
    stay; the next Download makes the entries again from the local databases.
  - **A change to what a scrape stores** — `displayTitle()`, `discSetName()`, the merge of
    same-named records — needs a version step deleting the `game_metadata` rows too, though
    the schema is unchanged: the stored titles were made by the old rules.
  - **A change to what the folder scan lists** (`romFiles()`, the disc-set members it
    hides) needs a step clearing every console's `roms_dir_modified`, which has each folder
    scanned again when its list next opens; the metadata of a game still listed stays.
  The console catalogue
  (`ConsoleTypes.kt`) deliberately stays in code: it is reference data that ships with the
  app, referred to by its stable type id. Write-ahead logging, so a game list read on the
  main thread does not wait for the scraper's writes. Nothing is migrated from the
  SharedPreferences entry the console list was once kept in.
- **[Consoles.kt](app/src/main/java/com/example/minilauncher/Consoles.kt)** — the consoles
  the user added: a catalogue entry plus the choices it cannot make — the RetroArch build
  (a `retroarch_builds` row: `com.retroarch` / `com.retroarch.ra32` /
  `com.retroarch.aarch64`, shown as Universal/AArch32/AArch64 and kept in sync with the
  manifest's `<queries>`; `ConsoleStore.builds` is the table as loaded), the
  core, and `romsDir`, the folder its games are scanned from — empty until picked, since no
  folder is right by default. The list is kept in name order — sorted on load, inserted in place on
  save — which is the order home lists it in. Picture settings (scaling, shaders, core options) are not the launcher's:
  the user sets them in RetroArch's own menu and RetroArch saves them into our config and
  beside it (doc §8, §8.1). A stored core the catalogue has dropped reads as the type's
  default; a console whose type it has dropped keeps its row but is not listed.
  Compose state *and* `consoles` rows, every change written through. A changed `romsDir`
  clears the console's `roms_dir_modified`, which is what makes the next game list scan
  the new folder.
  A console is looked up by its type id at the moment it is used, never captured — a game
  list outlives an edit made from it, so a held `Console` would launch the core it had
  before, and two presses inside one frame would both step from the same value.
- **[Options.kt](app/src/main/java/com/example/minilauncher/Options.kt)** — the launcher's
  own settings, as opposed to one console's: the values behind the global options screen.
  `MenuButton` — which gamepad button opens the in-game menu (Back, L2, R2, L3,
  R3), written into the generated config as `input_ai_service_btn`. The ids it carries are
  Android keycodes, because that is how RetroArch's Android joypad driver names buttons
  (doc §5). Compose state and a SharedPreferences entry: a setting, not a row anything
  refers to, so it stays out of the database.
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
- **[MessageScreen.kt](app/src/main/java/com/example/minilauncher/MessageScreen.kt)** —
  `MessageScreen`, the secondary screen with no rows (see *Screen shapes* below):
  `MenuScaffold` with a centred title, a `ScrollingBody` set in by
  `MenuDimens.SecondaryInset` holding `BulletList` and a caption line of text (under the
  list where the list is the point, above it where it introduces the list), and
  `HintBars`. Every confirmation is one — B BACK, A naming the act — and so are the setup's
  instructions. The `RemoveConsoleScreen` question lives here;
  **[SetupScreens.kt](app/src/main/java/com/example/minilauncher/SetupScreens.kt)** has
  `CoresScreen`, `ShadersScreen` and `ConfigurationScreen`. Their keys are
  `MainActivity.dispatchKeyEvent`'s.
- **[GameLibrary.kt](app/src/main/java/com/example/minilauncher/GameLibrary.kt)** — every
  added console's games as `games` rows, and what the scraper found about them
  (`GameMetadata`: libretro's record, a `game_metadata` row). The rows follow the ROM folder by its modification time, which
  changes whenever a file in it is added, removed or renamed (verified on the Retroid's
  exFAT SD card through FUSE): `consoles.roms_dir_modified` holds the time read *before*
  the last scan's listing, and a folder whose time still matches is listed from the
  database alone. That is the whole point of the table — listing a folder through Android's
  storage FUSE daemon costs about 0.4 ms per entry, so a GBA folder of 1 489 ROMs (plus
  1 489 macOS `._` files) took ~1 s per open, every open, the shell's `ls` included; from
  the database the same list opens in ~50 ms. A rescan adds and removes rows rather than
  rewriting them, so a game still in the folder keeps its metadata. A folder that is not
  there or cannot be listed (`listFiles()` null — an SD card taken out) leaves the rows
  alone instead of being taken for an empty one, which would drop every game's metadata.
  `cachedGames()` is the main thread's cheap path (a stat and a query) and answers null
  when a scan is due; `games()`/`refresh()` scan, block, and are serialised. The list is
  ordered in SQL by `COALESCE(display_title, file_name) COLLATE NOCASE`, the
  `display_title` stored with the entry since `displayTitle()` is Kotlin; a game with no
  entry sorts by its file name, extension included, which moves it only among names alike
  up to the dot — SQLite has no plain way to strip an extension. Box art
  and the downloaded databases are files in private storage beside the database:
  `files/boxart/<typeId>/<rom file name without extension>.png` — derived from the ROM's
  name, never stored, and not keyed on the game's row id, which a file removed and re-added
  would change — and `files/rdb/<system>.rdb`. A rescan that drops a game's row deletes its
  box art after the commit — unless a file still in the folder shares the name under
  another extension — and Remove Console deletes the console's box-art folder. Only a found
  game gets a row: a miss is retried on the next run, which costs nothing once the database
  is local.

  **Play time** is the span from a launch to the launcher's return, less the time the
  screen was off — the overlay and RetroArch's own menu count as play. `startPlay()` opens
  the row at launch (ending any play still open first); the overlay service's receiver
  marks `screen_off_since` on screen off and adds the span to `screen_off_ms` on screen on;
  `endPlays()` closes it from `MainActivity.onResume`, which is where every exit lands —
  the overlay's Quit, RetroArch's own, a crash, the home button — and on an orderly
  shutdown. The open play is the row with no `ended_at`, so every step is one `UPDATE` and
  a killed process loses nothing. A play ended while still marked off ends at
  `screen_off_since` (the device went down with the screen off); one started before the
  current boot with no such mark was cut off at an unknown moment and ends where it began
  — counted, with no time. Not seen: a switch to another app through Recents counts as play
  until the next screen off or launcher return, and a return to RetroArch through Recents
  after the launcher was shown is not counted. A poll of RetroArch's `GET_STATUS` was built
  first and dropped (doc §7.3).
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
  one a ROM's CRC lands on. It works through the
  `game_metadata`-less rows of the consoles whose folder can be read, after
  `GameLibrary.refresh()` has brought them in step, and saves a match as one row. One job on
  `lifecycleScope` + IO; `progress`, `stats` and `error` are Compose state read by the
  metadata screens alone. Options → Metadata is an options table (`metadataEntries()`):
  Download, whose value is the count (`10/20` — games with an entry over the games a
  download can reach, those on a console libretro has no data for named in the help line
  instead), and Reset. Download opens the download's own screen
  (`Screen.MetadataDownload`, `MetadataScreen.kt`): an empty title, the progress centred, B
  to cancel — the job stops at the next game and everything written stays. The screen is
  the download: leaving it by B or the home button cancels it, and once the run ends
  `startDownload()` puts Metadata back with its new count — unless the run failed, which
  stays up with the reason until B. Reset opens a confirmation (`Screen.ResetMetadata`)
  whose A removes every entry, box art and database (`GameLibrary.clearMetadata()` — the
  game rows stay), after which Download looks everything up again, against fresh
  databases. Every job — a count, a download, a reset — is queued behind the one before
  rather than refused while it runs, since the one before may be the count opening the
  screen started or a cancelled download still inside a file, and two side by side would
  write the same files; `running` is "not completed" rather than "active" for the same
  reason.

  **ScreenScraper was tried and rejected** (built and verified on the Retroid). Its one gain over libretro was a rating — libretro's only critic score,
  `edge_rating`, is on 34 of 7 595 SNES titles and no GBA one — and for that it needs
  developer credentials kept out of the source, one HTTP request per game plus one per box
  art against a daily quota (10 000 anonymous), a record of misses so they are not paid for
  twice, and handling for its busy, quota and closed-to-anonymous answers. Its names also
  need cleaning (French spacing before colons, a leading "The" moved to the end in its own
  names). Not worth it for a launcher whose point is to be small; libretro's databases are
  downloaded once and matched locally, with no account. If ratings are wanted again, the
  cheaper route found was LaunchBox's full metadata dump (one download, no key,
  `CommunityRating` on most games, but matched by title only).
- **[LibretroDatabase.kt](app/src/main/java/com/example/minilauncher/LibretroDatabase.kt)** —
  the `.rdb` reader (`RARCHDB\0`, an index offset, then msgpack maps until a nil; only the
  forms libretro's writer emits are decoded; a record's `region` field, "USA", is the one
  the game screen shows, not a tag read off a name), plus `displayTitle()` — the database name
  without its trailing `(USA) (Rev 1)` groups, a `(Disc N)` group excepted, article left
  where No-Intro puts it so the list keeps the order the file names have — and
  `thumbnailFileName()`, libretro's rule of
  replacing `` &*/:`<>?\| `` with `_`. Pure Kotlin, covered by the JVM unit tests.
- **[MetadataScreen.kt](app/src/main/java/com/example/minilauncher/MetadataScreen.kt)** and
  **[GameScreen.kt](app/src/main/java/com/example/minilauncher/GameScreen.kt)** — the
  screens with no rows beyond the message screens: the download's progress and the reset
  question, and one game in two tabs (`GameTab`), whose
  names take the title row (`MenuTabs`, below) — Info, the game's box art beside its
  details (region and year on one line, then genre, developer, publisher — the entry's
  other columns are not shown — and, for any game launched, Played: the count and total
  time, `playedSummary()` (JVM-tested), read again on every `onResume`), and Files, the bulleted list of the files a game is made of (`gameFiles()` in
  `DiscSets.kt`: the ROM, then a set's members and theirs, an m3u of cues of bins, read on
  the tab's first showing rather than with the screen). The tab is `Screen.Game.tab`,
  snapshot state, with a `ScrollState` per tab so each keeps its own scroll. Their keys are
  all `MainActivity.dispatchKeyEvent`'s (`rowlessAction()`): A/B, and the game screen's X
  and its left/right and L1/R1, which step the tab and stop at the ends. Every rowless
  screen's body but the download's is a
  **[ScrollingBody.kt](app/src/main/java/com/example/minilauncher/ScrollingBody.kt)**
  `ScrollingBody`, most with a `BulletList` in it — the setup's screens too.
  Up and down scroll a `ScrollingBody` a quarter of its viewport per press, a held key
  repeating, so a body longer than the screen (the Configuration confirmation grows with
  the consoles) can be read through. The `ScrollState` belongs to the screen
  (`Screen.scroll`), so it is the host that moves it and nothing in the body takes a key;
  the step is an animation, launched on `AndroidUiDispatcher.Main`, the one context that
  carries the frame clock an animation needs. The box art is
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
  shown beside it whenever Save or Load is the highlighted row — read off the overlay's
  `Selection` index rather than reported by the rows. Every key is the service's `onKey`:
  up and down walk the menu, left/right on Save and Load step the slot, A runs the
  highlighted row (on those two, the confirm), B hides the overlay. `show()` puts the
  highlight back on Continue at every open, as MinUI reopens on Resume. Which slots are taken is read
  once per open, and the taken slots' pictures are decoded right after on a worker thread
  (`readSlots()`), a batch overtaken by the next open being dropped. The launch intent tells
  the service which ROM is running, which titles the overlay and locates its slot files.
  The service also holds the screen-off, screen-on and shutdown receiver behind play time
  (`GameLibrary.startPlay`): those broadcasts reach only a receiver registered at run time,
  and the service runs for the whole game.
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
  X hint (`ResumeHint`) at the footer's left end of its list row and of its screen, and X
  launches it with `resume = true` from either; for a game without one, X does nothing.
  Which game is in front — the list's highlighted row
  (`MenuEntry.onSelected`) or the open game screen, set by the screen setter — is
  `MainActivity.frontGame`, and its resumability is re-read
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
the secondary screens (`titleAlignment`); its other overload takes the title row's content
whole (`header`), which is how the game screen puts `MenuTabs` there — the tab names in the
title's style, the current one white and the rest `MenuColors.ContentDisabled`, a pill per
tab so the first lines up with the rows and the pills' insets make the gap. The scrolling body, `MenuEntry` and the shared
row-height cache (`MenuRowHeight` / `LocalMenuRowHeight`) live in
[MenuList.kt](app/src/main/java/com/example/minilauncher/MenuList.kt); `MenuList` is the
`MenuEntry` list, `MenuBody` the lazy scroller under it, taken directly by any screen whose
rows are not `MenuEntry` rows. A body that does not fill its viewport is only as tall as its
rows (which is what lets the overlay stack its slot panel right under the menu), unless it is
`centred`, when it holds the viewport to centre in it. A `MenuEntry` with
`enabled = false` is more than a grey paint job: the row
is skipped by `Selection.step`, so the D-pad steps over it in one press, and it reports
itself disabled to accessibility. `MenuColors.ContentDisabled` is the matching colour, opaque
rather than white-at-an-alpha so a game cannot show through the glyphs on the overlay.
`OptionEntry.enabled` is the same thing on an options row.
A body opens on a row rather than on nothing: `Selection`, which each row-bearing `Screen`
owns, holds the highlighted row (snapshot state — it is what the rows paint from) and the
row at the top of the viewport (a plain field, written on dispose). A `MenuBody` built from
it starts scrolled there, and follows the highlight after that by scrolling only far enough
to bring the selected row back inside the viewport. A screen never shown starts on its first
row; one returned to with B lands where it was left, `Selection.settle` moving the highlight
to the nearest enabled row when the one it remembers has since been disabled or dropped (a
removed console's row, on home).
**Screen shapes.** Every screen is `MenuScaffold`, and falls on one side of one rule:
- *Primary* — home, Apps, a game list, the game screen and the overlay: the title
  left-aligned, the body the full width, `HintBars` at the foot.
- *Secondary* — everything reached from Options or the setup: the title centred, the body
  set in from the sides by `MenuDimens.SecondaryInset`. Two kinds: the options table below,
  with a help line at the foot and no hints; and `MessageScreen` (text and a bulleted list,
  with `HintBars`), which every confirmation and instruction is. The one secondary screen
  with a body of its own is the metadata download's progress, centred under an empty title.

[OptionsMenu.kt](app/src/main/java/com/example/minilauncher/OptionsMenu.kt) is the table: it
reuses `MenuScaffold` but fills it with a label/value table and a help line for the
highlighted option instead of a hint bar. It serves every settings screen — Options, a
console's own settings, the console catalogue, the setup, Metadata — and the list of values
an option is picked from (`Screen.Choice`). Where the rows' names say enough (the catalogue, a
choice list) it passes no descriptions and that line stays blank (it still holds its space, so
the table sits at the same height on every screen). Its value column is a mark instead of a
value (`OptionEntry.checked`, drawn by `CheckMark`): a Canvas circle, filled or outlined,
rather than the ● and ○ glyphs, which the menu font would hand to a fallback font of another
size — a system already added, in the catalogue; the value in force, in a choice list.
A is a row's one key (`OptionEntry.onSelect`), and no key steps a value in place: a row with
a fixed set of values (Menu Button, a console's RetroArch build and core) opens a
`Screen.Choice` of them, which opens on the value in force (`Selection.openOn`) and whose A
picks and returns; ROM Folder, which has no list of folders to show, opens the system picker;
an action row (Consoles, Remove Console, the catalogue's systems) opens its screen. A choice
list reads its values and the one in force through lambdas each time its rows are built, so a
console is looked up at the pick, not captured when the list opened.
The table is `MenuBody(centred = true)`: a short list
gathers around the middle of the screen, a long one scrolls exactly as a game list does. Its
rows span the screen and carry `MenuDimens.SecondaryInset` themselves rather than being inset as a
block, which is what keeps the list measuring at the same width as every other screen's — the
row-height cache is keyed on that width.
The value column is not a width chosen anywhere: the label takes what it needs and the value
is weighted, so it is the screen and the option's own name that decide how much room a value
gets. Values end on the row's right edge, which is what lines them up down the screen
however much of it each row hands them. `OptionValue` covers the rest: a value that still
overruns its column is walked to its far end and back while its row is highlighted — holding at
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
`Modifier.menuRowTap`, `RowKeys`. `MenuDimens.PillInsets` is applied in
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

Navigation is a selection index. The highlighted row is `Selection.index`, and the host
reads every key and decides what it means: `MainActivity` for the launcher, `OverlayService`
for the overlay. Nothing in either composition is focusable or listens for a key, so each
window has one key reader and each screen one highlight. Gamepad buttons arrive via
Android's fallback keymap as well as themselves (BUTTON_A → DPAD_CENTER, BUTTON_B → BACK),
which is why both codes of each are handled.

The launcher's `dispatchKeyEvent` takes keys in this order: SELECT and B first, being every
screen's; then up and down, which walk the screen's `Selection`; then the rest, which belong
to the highlighted row and are looked up as its `RowKeys` (`MenuEntry.keys()`,
`OptionEntry.keys()`). A screen with no rows — `Screen.selection` null: the game screen,
the message screens and the metadata download — scrolls its body on up and down
(`Screen.scroll`, none on the download) and sends A/X/Y, left/right and L1/R1 to
`rowlessAction()`, which swallows those a screen gives no meaning.
`OverlayService.onKey` is the same shape for the overlay's five rows.

Worth knowing about the keys themselves:

- **A and B fire on the key *down*.** Every stock Android path for them fires on the
  release, which on a handheld means sitting out the whole ~100ms hold. B also has to be
  taken before ViewRootImpl hands BACK to the back dispatcher, and BUTTON_B has to be
  caught before the fallback keymap turns it into BACK, so only one of the two codes
  arrives per press. `BackHandler` stays for the *gesture* back, which never becomes a key
  event: it keeps an edge swipe landing on home instead of finishing the launcher.
- **Up and down act on key repeats** as well as the first press, so a held key walks a
  long list. A and X fire once per press and swallow the repeats and the release with
  them. Left and right mean nothing on a row — no value is stepped in place — and are
  swallowed with the rest.
- **Every row key is consumed** whether or not the row gives it a meaning, so the fallback
  keymap never turns an unhandled press into something else (BUTTON_X's fallback is DEL).
  START is in both key sets for that alone — no screen gives it a meaning.
- **SELECT** opens the options screen from home, and a console's own settings from its
  game list (`Screen.Menu.consoleId`); it is consumed everywhere else.
- **L1 and R1** on a game list jump to the first game of the previous or next first letter
  (`letterJump()`, JVM-tested), repeating while held: a letter's games are one run, the list
  being in title order with case ignored, and a digit or sign counts as a letter of its own.
  A jump scrolls the row it lands on to the top of the viewport (`Selection.jumpTo`) rather
  than only just inside it, so the letter's games show below it. Elsewhere L1/R1 step the
  game screen's tabs, and mean nothing on any other screen with rows.
- **Rows are not focusable**, and must not become so: `Modifier.clickable` would make them
  focusable, and the focused row and the highlighted one would then be two different things
  — a key the host passes on (a keyboard's Enter) would activate whichever row held the
  focus. `Modifier.menuRowTap` is a `pointerInput` tap plus semantics for exactly that
  reason.

Two rendering details exist purely to keep a screen swap down to one heavy frame; verify
with `dumpsys gfxinfo <pkg> framestats` before changing either. A swap is the one frame that
composes the whole screen, at most followed by a cheap one — what must not happen is a
second *full* composition. The key that opens a game list is handled inside that frame, so
its duration includes the folder's stat and the game query, not just the composition — and
a list whose folder changed opens empty ("Scanning the ROM folder") and is filled by a
second full composition when the scan comes back off the main thread
(`MainActivity.fillGameList`, which is why `Screen.Menu`'s rows are snapshot state): a
one-second frame is the worse trade. `MenuText`'s clip flag is written
from `onTextLayout` and read *only* in the layer and draw blocks, never in composition —
reading it in composition made the game list take 3 full frames instead of 1. And `MenuList`'s
probe-row height is cached in a `MenuRowHeight` provided through `LocalMenuRowHeight`
**above** MainActivity's `key(current)`, so a screen swap reuses it rather than re-measuring
on the frame that swap makes most expensive.

What the index does for itself: `MenuBody` keeps the highlighted row inside the viewport
in the frame that paints it — `requestScrollToItem` from a `SideEffect`, which the next
remeasure applies; a suspending `scrollToItem` would land a frame later, and the row would
blink out at every step of a held key. `Selection.step` skips disabled rows and stops at the
ends (no wrap-around); `Selection.settle` lands a screen returned to on its remembered row,
or the nearest enabled one; and `OverlayService.show()` puts the highlight on the first row,
MinUI's "reopen on Resume".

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
- **One key reader per window**: `MainActivity.dispatchKeyEvent` for the launcher,
  `OverlayService.onKey` for the overlay, and nothing in either composition focusable or
  handling a key. The overlay's `KeyInterceptingFrameLayout` must stay its window's root —
  that is what hands `onKey` every key before any child (doc §6.2).
- The AI Service hook is a side door, not an API — when bumping the supported RetroArch
  version, re-verify the findings in doc §5–§7.

## Code comments

Comment only what would be **misread** without it. If a reader reaches the right conclusion
from the code alone, say nothing — the running commentary costs more than the occasional
re-read.

Worth a comment:

- A line that looks redundant or removable but is load-bearing: `MenuDimens.PillInsets`
  applied in exactly one place, `MenuBody` reading `selection.index` though only its rows
  paint from it.
- A constraint an obvious "cleanup" would violate: the rows staying non-focusable,
  `clipped` never being read during composition, `MenuRowHeight` holding plain fields
  instead of snapshot state.
- A choice made *against* the obvious alternative — name the alternative and why it lost
  ("requestScrollToItem rather than scrollToItem: …", "Plain fields rather than snapshot
  state: …").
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
