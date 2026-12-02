# MiniLauncher

A minimal game launcher for Android handhelds, inspired by [MinUI](https://github.com/shauninman/MinUI).
Your games play in RetroArch from the Play Store, but you never see RetroArch: one button
mid-game brings up a small menu to save, load or quit.

## What makes it different

### Minimal by design

MinUI showed that a handheld needs very little: a list of consoles, a list of games, and a
button that starts one. MiniLauncher follows that idea on Android. Every screen is a plain
list on black, the highlighted row is a pill, and the bar at the bottom says what each
button does. There are no themes, grids, carousels or animations to set up, and nothing
needs the touchscreen: the D-pad, A and B reach everything.

### One button in-game

Press the menu button during a game and the game pauses under a small menu:

- **Continue** returns to the game.
- **Save** and **Load** use eight save slots. Left and right pick a slot, and each slot shows
  a picture of the moment it was saved.
- **Settings** opens RetroArch's own menu, for the picture, shaders, core options and
  controls.
- **Quit** goes back to MiniLauncher. The game is saved on the way out: press **X** on it
  later to carry on from where you quit.

There are no hotkey combinations to learn, and RetroArch's own menu stays out of the way
until you ask for it. The menu button is **Back** by default, a button games never use, so
opening the menu never also presses something in the game. L2, R2, L3 or R3 work too:
**Options > Menu Button**.

MiniLauncher works with RetroArch as it comes from the Play Store, with nothing to patch
or root. It starts RetroArch with a settings file of its own, so RetroArch opened on its
own keeps its settings and knows nothing of MiniLauncher.

## Also a complete home screen

- **Your home app.** MiniLauncher replaces the Android home screen, and the Home button
  always brings you back to it.
- **Over 100 consoles** to pick from, each with its own ROM folder, emulator core and
  RetroArch build. A multi-disc game in an `.m3u` playlist, or a CD image with a `.cue`
  sheet, shows as one game.
- **Game pages** with box art, region, year, genre, developer and publisher, how many times
  you've played and for how long, and the game's files.
- **Recently Played**, the games you played last, first.
- **Your Android apps**, split into **Games** and **Apps**. Press **SELECT** on one to move
  it to the other list or to delete it.
- **Metadata and box art** from libretro's game databases, downloaded once, with no account
  needed.
- **Web Source**: a download page for each console, opened in your browser. Games you
  download there are listed when you come back, for you to pick which move into the
  console's ROM folder.

## Requirements

- An Android handheld with gamepad controls, running Android 9 or later. Developed on a
  Retroid handheld with Android 14.
- RetroArch from the Play Store. **RetroArch Plus** is the default; the other Play Store
  build, **RetroArch**, and the 32-bit build from [retroarch.com](https://www.retroarch.com)
  can be picked per console. Tested with RetroArch 1.22.2.
- Your own games. MiniLauncher does not come with any.

## Install

1. Download the APK from the [latest release](../../releases/latest).
2. Open it on the handheld and allow installing from that app when Android asks.
3. Open MiniLauncher. **Read Me** on its home screen lists the setup below.

## Setup

**SELECT** on the home screen opens **Options**. Each step points to the screen that
does it; the screen itself says the rest.

1. **Grant permissions**: **Options > Permissions**, and set every item:
   - **Home App** makes MiniLauncher the home screen.
   - **Overlay** lets the in-game menu draw over RetroArch.
   - **Storage** lets MiniLauncher read your ROM folders and write RetroArch's settings.
2. **Add your consoles**: **Options > Consoles**. **A** on a console adds it and opens its
   settings, where you set its **ROM Folder**. The core and the RetroArch build already have
   sensible defaults.
3. **Install RetroArch**: **Options > Setup RetroArch > RetroArch** opens the Play Store.
4. **Install cores**: **Options > Setup RetroArch > Cores** lists the cores your consoles
   need. Press **Y** to open RetroArch, then go to **Main Menu > Online Updater > Core
   Downloader** and install each one.
5. **Install shaders** (optional): **Options > Setup RetroArch > Shaders**, then **Y** and
   **Main Menu > Online Updater > Update GLSL Shaders**.
6. **Recommended configuration** (optional): **Options > Setup RetroArch > Configuration**
   writes MiniLauncher's suggested RetroArch settings: integer scaling, no on-screen touch
   controls, a CRT or LCD shader to suit each added console, and Game Boy and Game Boy
   Advance colours closer to the real screen. It replaces the files it lists, so any
   RetroArch settings saved for MiniLauncher before are reset. Do this after adding your
   consoles and installing shaders, and again whenever you add a console.

Once you're set up, **Options > Hide Read Me** takes the Read Me off the home screen.

## Buttons

In MiniLauncher:

| Button | Does |
|---|---|
| Up / Down | Move; hold to keep moving |
| A | Open, or start a game |
| B | Back |
| X | Resume a game from where you quit; shown when there is something to resume |
| L1 / R1 | Jump to the previous or next letter in a game list, Apps or the console list; switch tabs on a game's page |
| SELECT | **Options** on the home screen, the console's settings on a game list, an app's menu on a Games or Apps row (move it to the other list, or delete it); press again to close |
| Home | Back to the home screen |

In a game, with the menu open:

| Button | Does |
|---|---|
| Up / Down | Move |
| Left / Right | Pick a save slot, on **Save** or **Load** |
| A | Choose |
| B | Close the menu and continue |

## In-game settings

**Settings** in the in-game menu is the way into RetroArch's own menu: leave it with
**Resume**, or **B** at its top level. What you change there lasts until RetroArch closes
unless you save it:

- Settings: **Main Menu > Configuration File > Save Current Configuration**. They then apply
  to every game started from MiniLauncher.
- A shader: **Quick Menu > Shaders > Save > Save Core Preset**.
- Core options are saved by RetroArch on its own.

A few settings are MiniLauncher's and are set again every time a game starts: the menu
button, how quitting works, and where saves go. The Read Me lists them.

## Your files

Everything MiniLauncher keeps for RetroArch is in one folder in your storage, which stays
when MiniLauncher is uninstalled:

```
MiniLauncher/
├── retroarch.cfg   RetroArch's settings when started from MiniLauncher
├── config/         core options and shader presets
├── saves/          in-game saves
└── states/         save states and resume points, a folder per core
```

A state belongs to the core that made it, so after switching a console to another core,
its old save slots show as empty. Switch back and they're there.

## Metadata and box art

**Options > Metadata > Download** looks up every game in libretro's databases, by its
contents or by its file name, and downloads its details and box art. Games already looked
up are skipped, so run it again after adding games. **Reset** removes everything it
downloaded.

## Web Source

Each console can have a **Web Source**: the address of a page you download its games
from, set in the console's settings (**SELECT** on its game list). **Open Web Source**
opens that page in your browser. When you come back to MiniLauncher, a **Downloads** screen
lists what you downloaded there. **A** ticks or unticks a file, **START** moves the ticked
ones into the console's ROM folder, and **B** leaves them all in `Download`.

- A file the console can open starts ticked.
- A file whose name the ROM folder already has starts unticked: moved, it replaces that
  file.
- A browser's numbered copy, such as `game (1).zip`, of a file you already have or just
  downloaded starts unticked too.
- A file the console can't open is greyed out. An archive such as `.zip` counts only for a
  console that opens it.
- A file still downloading is greyed out too, and is listed again the next time you come
  back.

Each file is listed once; what you leave stays in `Download`. If Android closes
MiniLauncher while you're in the browser, the downloads stay in `Download` too.

MiniLauncher does not suggest any sources. Download only games you have the right to.

## Troubleshooting

- **The menu button does nothing in a game.** RetroArch was already running and kept its
  old settings, for example after you changed the menu button. Close RetroArch from the
  recent apps screen and start the game again.
- **A game doesn't start, or RetroArch shows an error.** Its core is probably not
  installed: see **Options > Setup RetroArch > Cores**.
- **RetroArch's touch controls cover the game.** Take the recommended configuration step,
  or turn them off in RetroArch: **Settings > On-Screen Display > On-Screen Overlay >
  Display Overlay**, then save the configuration.
- **"That folder has no path" when picking a ROM folder.** Pick a folder under Internal
  storage or the SD card.

## Building from source

Open the project in Android Studio, or run `./gradlew assembleDebug` with a JDK installed.
[AGENTS.md](AGENTS.md) explains how the app is put together, and
[doc/retroarch-overlay-launcher.md](doc/retroarch-overlay-launcher.md) how it works with
RetroArch.

## Acknowledgements

- [MinUI](https://github.com/shauninman/MinUI) by Shaun Inman, the design this follows.
- [RetroArch](https://www.retroarch.com) and the libretro cores, which run the games.
- [libretro-database](https://github.com/libretro/libretro-database) and
  [libretro-thumbnails](https://github.com/libretro/libretro-thumbnails), for game details
  and box art.
- [Daijishō](https://github.com/TapiocaFox/Daijishou), whose platform definitions the
  console list comes from.

MiniLauncher is not affiliated with any of them.

## License

MiniLauncher is released under the [MIT License](LICENSE). The font and the console list
come under their own licenses: see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
