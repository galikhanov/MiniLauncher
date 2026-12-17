# Google Play listing

What to enter in Play Console, field by field. The graphics are in
[media/play/](media/play/). Play's rules were checked on 15 December 2026.

## Create app

| Field | Value |
|---|---|
| App name | see [Store listing](#store-listing) |
| Package name | `com.galikhanov.minilauncher` |
| Default language | English (United States) |
| App or game | App |
| Free or paid | Free |

Creating the app enrolls it in Play App Signing with keys Google makes. Before the first
test release goes out, replace them with the release key: **Play app signing > Change key**,
then provide a copy of the key. Otherwise a Play install and a GitHub APK can't update each
other.

## Store listing

**App name** (30 characters at most). The plain name is already used by two other apps on
Play, so the listing adds what it is for. On the device it stays MiniLauncher.

```
MiniLauncher: Retro Handhelds
```

**Short description** (80 at most)

```
A minimal home screen for retro handhelds. Your games play in RetroArch.
```

**Full description** (4,000 at most)

```
MiniLauncher turns an Android handheld into a simple game console. Pick a console, pick a game and press A: the game starts in RetroArch. One button then brings up a small menu to save, load or quit.

One button in-game
• Press the menu button and the game pauses under a small menu.
• Save and load with eight slots, each with a picture of the moment it was saved.
• Quit, and carry on later from where you left off.
• Open RetroArch's own menu from there when you want to change the picture, shaders or controls.

A complete home screen
• Over 100 consoles to choose from, each with its own game folder and emulator core.
• Game pages with box art, year, genre, developer and how long you have played.
• Recently Played, with the last game first.
• Your Android games and apps, in lists of their own.
• Plain lists on black, made for the D-pad and buttons.

Private
• No account, no ads, no analytics.
• Reads only the folders you choose.
• Goes online only when you download game details and box art.

What you need
• A 64-bit Android handheld with gamepad controls, running Android 9 or later.
• RetroArch Plus from Google Play, version 1.22.2 (2026-10-30) or later. The Read Me on the home screen takes you through the setup.
• Your own games. MiniLauncher does not come with any.

MiniLauncher is open source: https://github.com/galikhanov/MiniLauncher

Inspired by MinUI by Shaun Inman. The games in the screenshots are homebrew: Old Towers by RetroSouls (game by Denis Grachev, music by Oleg Nikitin), CC BY-NC-SA 4.0; Tobu Tobu Girl by Tangram Games; Miniplanets by Sik. MiniLauncher is not affiliated with any of them, nor with RetroArch or libretro.
```

**Graphics**

| Field | File | Alt text (140 at most) |
|---|---|---|
| App icon | `icon.png` | |
| Feature graphic | `feature-graphic.png` | A yellow handheld filling the banner: a D-pad, the in-game menu on its screen, and four buttons. |
| Phone screenshot 1 | `01-menu.png` | The in-game menu over a paused game: Continue, Save, Load, Settings, Quit. |
| Phone screenshot 2 | `02-load.png` | Choosing a save slot to load, with a picture of the saved moment. |
| Phone screenshot 3 | `03-home.png` | The home screen: Recently Played, two consoles, Games, Apps and Read Me. |
| Phone screenshot 4 | `04-recent.png` | Recently Played, with a hint to resume the highlighted game. |
| Phone screenshot 5 | `08-consoles.png` | The list of consoles to add, with Game Boy added. |
| Phone screenshot 6 | `09-options.png` | The Options screen, with the menu button's setting highlighted. |

`05-page-oldtowers.png` is left out because its box art carries the SEGA and Mega Drive
logos, and `07-list.png` because it shows nothing the others don't. The screenshots are the
Retroid's own 1240 × 1080. Play accepts that, but only features an app in its larger
promotional formats with four screenshots of at least 1920 × 1080 in 16:9.

## Store settings

| Field | Value |
|---|---|
| Category | Tools, where Daijishō is |
| Tags | up to five of those the console suggests: launcher and emulator ones |
| Email | a support address; Play shows it publicly |
| Website | `https://github.com/galikhanov/MiniLauncher` |
| External marketing | off: Old Towers' licence is non-commercial, and this lets Google advertise with the screenshots |

## App content

**Privacy policy:** `https://github.com/galikhanov/MiniLauncher/blob/main/PRIVACY.md`

**Ads:** no.

**Sign-in details:** nothing needs an account, but a reviewer needs RetroArch and a game, so
add instructions:

```
No account is needed. MiniLauncher starts games in RetroArch, so please:
1. Install RetroArch Plus (com.retroarch.aarch64) from Google Play.
2. Put a Game Boy game in a folder such as ROMs/gb. Homebrew to use: tangramgames.itch.io/tobutobugirl
3. Open MiniLauncher and follow Read Me on its home screen. Add the Game Boy console and pick that folder.
4. Start the game. Press Back on a gamepad to open the in-game menu.
```

**Content rating:** category **All other app types**, and no to every question on violence,
sexual content, language, drugs, gambling, user interaction, location sharing and purchases.
Online content is also no: it means content the app itself features or promotes, and
MiniLauncher fetches box art only for games the user added. Google's
[own example](https://support.google.com/googleplay/android-developer/answer/11070055) is a
podcast player that comes with no podcasts.

**Target audience:** 13–15, 16–17, and 18 and over. With no group under 13, the Families
policy does not apply.

**Data safety:** no user data collected or shared.

- Games, play times and the app list are read and kept on the device only.
- A metadata download asks GitHub for public files by libretro's own names for them. It
  sends no file name of the user's, no identifier and nothing else. GitHub does see the IP
  address and which box art was asked for, which the privacy policy says.
- Handing a game to RetroArch is a transfer to another app, but one the user starts and
  expects, which Play exempts from "sharing".

**Advertising ID:** not used. **News, health, financial features, government app:** no.

**Foreground service, special use:**

- What it does:

  ```
  MiniLauncher starts games in RetroArch, a separate app. This service starts when the user starts a game and stops once they are back in MiniLauncher and RetroArch has closed. It holds the in-game menu, a window drawn over the game, and waits for the menu button on the gamepad. When the user presses it, the game pauses and the menu offers Save, Load, Settings and Quit. The service also counts play time, leaving out the time the screen is off. No other foreground service type covers a menu shown over another app's game.
  ```

- If the system defers it:

  ```
  The menu button does nothing. The user is in a game and can't open the menu to save, load or quit.
  ```

- If the system interrupts it:

  ```
  The menu disappears or stops answering in the middle of a game. The user can't save before leaving and may lose progress.
  ```

- Video: upload `foreground-service.mp4` to YouTube as unlisted and give its link. Put the
  credit in its description: "Old Towers by RetroSouls (Denis Grachev, music by Oleg
  Nikitin), CC BY-NC-SA 4.0. This video is shared under the same license."

## Release notes

```
First release on Google Play.
```

## Before submitting

Upload 1.0.2 or later. Earlier builds break two of Play's rules: they have no privacy policy
inside the app, and their service keeps running after Quit, where Play allows a foreground
service only for as long as its task takes.
