# MiniLauncher

A minimal game launcher for Android handhelds, inspired by [MinUI](https://github.com/shauninman/MinUI).
Your games play in RetroArch from the Play Store, but you never see RetroArch: one button
mid-game brings up a small menu to save, load or quit.

<p align="center">
  <img src="doc/media/demo.gif" width="620" alt="Starting Old Towers from MiniLauncher, saving from the in-game menu, and quitting back to the game's page">
</p>

<p align="center">
  <img src="doc/media/screenshots/home.png" width="32%" alt="The home screen: Recently Played, two consoles, Games, Apps and Read Me">
  <img src="doc/media/screenshots/game-page.png" width="32%" alt="Old Towers' page: box art, year, genre, developer, publisher and play time">
  <img src="doc/media/screenshots/load.png" width="32%" alt="The in-game menu on Load, showing a picture of the saved moment">
</p>

<p align="center"><sub>The games shown are free homebrew: Old Towers by RetroSouls, CC BY-NC-SA 4.0.</sub></p>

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
- **Over 100 consoles** to pick from, each with its own ROM folder and emulator core.
  A multi-disc game in an `.m3u` playlist, or a CD image with a `.cue` sheet, shows as one
  game.
- **Game pages** with box art, region, year, genre, developer and publisher, how many times
  you've played and for how long, and the game's files.
- **Recently Played**, the games you played last, first.
- **Your Android apps**, split into **Games** and **Apps**. Press **SELECT** on one to move
  it to the other list or to delete it.
- **Metadata and box art** from libretro's game databases, downloaded once, with no account
  needed.
- **No storage permission.** MiniLauncher reads only the ROM folders you pick, and keeps
  RetroArch's settings and saves in RetroArch's own folder.

## How it works

MiniLauncher starts RetroArch with the game and a settings file of its own. In that file
the menu button is bound to RetroArch's AI Service hotkey, the one hotkey that calls out to
a web address, and the address is a small server inside MiniLauncher that only the device
itself can reach. When you press the button, MiniLauncher draws its menu over RetroArch.
That takes the focus from RetroArch, and RetroArch on Android pauses whenever it loses
focus. Save, Load and Quit are RetroArch's own network commands, sent within the device.
Closing the menu hands the focus back, and the game carries on.

That's why MiniLauncher asks to draw over other apps, and why Android lists it as running
once you start a game. The [design document](doc/retroarch-overlay-launcher.md) has the
details.

## Requirements

- An Android handheld with gamepad controls, running Android 9 or later.
- RetroArch from the Play Store: the listing named **RetroArch Plus**, the 64-bit build,
  version 1.22.2 (2026-10-30) or later. Earlier builds can't open games the way
  MiniLauncher hands them over. The 64-bit nightly from
  [retroarch.com](https://www.retroarch.com) works too. The Play Store's other listing,
  **RetroArch**, and the other builds from retroarch.com, the stable 1.22.2 included, are
  not supported.
- Your own games. MiniLauncher does not come with any.

## Tested on

- Retroid Pocket Classic, Android 14, with RetroArch from the Play Store.
- A stock Android 14 emulator, with RetroArch from the Play Store and the retroarch.com
  nightly of 2026-12-08.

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
2. **Add your consoles**: **Options > Consoles**. **A** on a console adds it and opens its
   settings, where you pick its **ROM Folder** in Android's folder picker and allow
   MiniLauncher to read it. The core already has a sensible default.
3. **Install RetroArch**: **Options > Setup RetroArch > RetroArch** opens the Play Store.
4. **Give access to RetroArch's folder**: **Options > Setup RetroArch > Folder**. The
   first time, it asks you to open RetroArch once, which creates RetroArch's media folder.
   Back in MiniLauncher, Android's folder picker opens on that folder: **Use This Folder**,
   then **Allow**. If RetroArch keeps its files somewhere else, pick that folder instead:
   RetroArch's **Settings > Directory** lists the folders inside it (**Y** opens
   RetroArch). MiniLauncher keeps its RetroArch settings, saves and states there.
5. **Install cores**: **Options > Setup RetroArch > Cores** lists the cores your consoles
   need. Press **Y** to open RetroArch, then go to **Main Menu > Online Updater > Core
   Downloader** and install each one.
6. **Install shaders** (optional): **Options > Setup RetroArch > Shaders**, then **Y** and
   **Main Menu > Online Updater > Update GLSL Shaders**.
7. **Recommended configuration** (optional): **Options > Setup RetroArch > Configuration**
   writes MiniLauncher's suggested RetroArch settings: integer scaling, no on-screen touch
   controls, no RetroArch notices over the game (loading, controller, save and load), a CRT
   or LCD shader to suit each added console, and Game Boy and Game Boy
   Advance colours closer to the real screen. It replaces the files it lists, so any
   RetroArch settings saved for MiniLauncher before are reset. Do this after adding your
   consoles and installing shaders, and again whenever you add a console.

If you skipped step 4, the first game you start asks for RetroArch's folder.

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

Everything MiniLauncher keeps for RetroArch is in a folder inside RetroArch's folder:
`Android/media/com.retroarch.aarch64/MiniLauncher` on internal storage, unless you picked
another. It stays when MiniLauncher is uninstalled, but in the media folder
**uninstalling RetroArch deletes it**, saves and states included:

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

## Troubleshooting

- **The menu button does nothing in a game.** RetroArch was already running and kept its
  old settings, for example after you changed the menu button. Close RetroArch from the
  recent apps screen and start the game again.
- **A game starts to a black screen, or RetroArch shows an error.** Its core is probably
  not installed: see **Options > Setup RetroArch > Cores**.
- **RetroArch's touch controls cover the game.** Take the recommended configuration step,
  or turn them off in RetroArch: **Settings > On-Screen Display > On-Screen Overlay >
  Display Overlay**, then save the configuration.
- **"That folder has no path" when picking a ROM folder.** Pick a folder under Internal
  storage or the SD card.
- **"Can't use this folder" in the folder picker.** Android doesn't let an app have the top
  of a storage volume or the `Download` folder. Put your games in a folder of their own,
  such as `ROMs/gba`, and pick that.
- **A game list is empty after its folder was moved or renamed.** Pick its
  **ROM Folder** again in the console's settings.

## Reporting a problem

Open an [issue](../../issues) and include your device, its Android version, RetroArch's
version with its build date (Android's app info for RetroArch Plus shows both), and what
you did before it went wrong.

## Privacy and permissions

MiniLauncher has no account, no ads and no analytics. It goes online only when you press
**Options > Metadata > Download**, to fetch libretro's game databases and box art from
`raw.githubusercontent.com`. Your games, apps and play history stay on the device. The
server behind the menu button accepts connections from the device itself only. The
[privacy policy](PRIVACY.md) says the same in full.

What it asks for, and why:

- **Home app**: to be your home screen.
- **Draw over other apps**: the in-game menu, drawn over RetroArch.
- **Run in the foreground**: once you start a game, the service behind the in-game menu
  keeps running. Android 12 and earlier show it as "In-game menu ready" in the
  notifications. From Android 13 it is among the active apps in Quick Settings, and in the
  notifications only once you allow MiniLauncher's.
- **Internet**: the metadata download.
- **Delete apps**: **Delete** in an app's menu asks Android to uninstall it, and Android
  confirms with you first.

It also sees your apps that have a home screen icon, to list them under **Games** and
**Apps**, and RetroArch, to start it.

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
- The free homebrew games in the GIF and screenshots:
  [Old Towers](https://retrosouls.itch.io/old-towers) by RetroSouls (game by Denis Grachev,
  music by Oleg Nikitin), CC BY-NC-SA 4.0, and
  [Miniplanets](https://sik.itch.io/miniplanets) by Sik.

MiniLauncher is not affiliated with any of them.

## License

MiniLauncher is released under the [MIT License](LICENSE). The font, the console list and
the games shown in the GIF and screenshots come under their own licenses: see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
