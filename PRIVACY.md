# Privacy policy

MiniLauncher, by Azat Galikhanov. Last updated 15 December 2026.

MiniLauncher collects no personal data. It has no account, no ads, no analytics and no
crash reporting, and it sends nothing about you or your device to the developer or to
anyone else.

## What stays on your device

- **The consoles you add, the folders you pick, your games' details and box art, and how
  often and how long you play.** These are kept in MiniLauncher's own storage, which
  Android deletes when you uninstall MiniLauncher. MiniLauncher opts out of Android's
  backup to your Google account, so they are not copied there.
- **The RetroArch settings, saves and states MiniLauncher keeps for you.** These are in a
  folder inside RetroArch's folder, `Android/media/com.retroarch.aarch64/MiniLauncher`
  unless you picked another. Uninstalling MiniLauncher leaves them; delete the folder
  yourself if you no longer want them. Uninstalling RetroArch deletes RetroArch's media
  folder, this one included.
- **Your apps.** The apps with a home screen icon are listed under Games and Apps, as
  Android reports them. The list is not stored or sent anywhere; the category you pick for
  an app is kept in MiniLauncher's storage.

MiniLauncher reads only the folders you pick in Android's folder picker. It has no
permission to the rest of your storage.

## What goes over the network

MiniLauncher goes online only when you choose **Options > Metadata > Download**. It then
downloads libretro's game databases and box art from GitHub (`raw.githubusercontent.com`).
Like any download, the request lets GitHub see your IP address and which files were
fetched, and box art files are named after your games. GitHub handles that under the
[GitHub General Privacy Statement](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement).
MiniLauncher sends nothing else with those requests.

The in-game menu works through a small server inside MiniLauncher that RetroArch calls when
you press the menu button. It listens on the device's own loopback address, so no other
device can reach it.

## Permissions

- **Home app**: to be your home screen.
- **Draw over other apps**: the in-game menu, drawn over RetroArch.
- **Run in the foreground**: the service behind the in-game menu runs from the start of a
  game until you are back in MiniLauncher and RetroArch has closed. Android lists it as
  running meanwhile. MiniLauncher never asks to show notifications; this one appears only on
  Android 12 and earlier, or once you allow it.
- **Internet**: the metadata download above.
- **Delete apps**: **Delete** in an app's menu asks Android to uninstall that app, and
  Android confirms with you first.

## Changes

Any change to this policy is made in this file, and its history is kept in this
repository. MiniLauncher shows the same text under **Options > Privacy Policy**.

## Contact

Questions about this policy can be raised as an [issue](../../issues) in this repository.
