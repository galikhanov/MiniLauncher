# Android RetroArch Overlay Launcher — Architecture Notes

A MinUI-style simple in-game menu for Android, layered on top of stock RetroArch.
RetroArch does the emulation and stays hidden; a custom overlay handles save/load and
other in-game actions.

**Status: implemented and verified** as the MiniLauncher PoC on a Retroid handheld
(Android 14) against Play Store RetroArch 1.22.2 (`com.retroarch.aarch64`). Findings marked
*verified* below were confirmed on-device and against the RetroArch source. An earlier
alternative trigger design (accessibility service) was built, tested, and rejected — kept
for reference in §9.

---

## 1. Goal

- Browse and launch ROMs from a custom launcher.
- Press one physical button mid-game → simple overlay menu appears (save, load, quit…).
- Never expose RetroArch's own UI or require hotkey combinations.

Reference point: MinUI custom firmware. Note that MinUI is not a RetroArch skin — it is its
own libretro frontend. This design approximates its behaviour while keeping RetroArch's
core coverage and per-core configuration.

---

## 2. Architecture overview

One APK, three loosely coupled pieces:

| Component | Role | Permission needed |
|---|---|---|
| `MainActivity` + `RetroArchLaunch` | Lists each console's ROM folder; generates the RetroArch config and fires the launch intent | none: the folders the user grants in the system picker (§4, §8) |
| `OverlayService` | Foreground service holding the menu window, for as long as RetroArch runs (§6.5); owns the trigger server | `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE*`, `POST_NOTIFICATIONS` |
| `AiServiceHttpServer` + `NciClient` | Trigger in (HTTP POST from RetroArch), commands out (UDP to RetroArch) | `INTERNET` |

Two channels connect us to RetroArch, both loopback-only:

- **Trigger (in):** RetroArch's AI Service hotkey POSTs to our HTTP server on
  `127.0.0.1:53716` (§5).
- **Commands (out):** RetroArch's **Network Control Interface (NCI)** — plain UDP text
  packets to `127.0.0.1:53715` (§7).

Both ports are non-default on purpose (RetroArch defaults: NCI 55355, AI service URL port
4404) so a stock RetroArch instance that wasn't launched by MiniLauncher is never triggered
or commanded accidentally. The constants live in `OverlayService.AI_SERVICE_PORT` and
`NciClient.PORT`; the generated config derives from them, so code and config can't drift.

> **There is no RetroArch plugin API.** No scripting layer, no extension hooks. A libretro
> core cannot help either — hotkeys are consumed by the frontend before input reaches the
> core. The AI Service hook in §5 is a side door, not an official extension point — pin and
> re-verify the RetroArch version when updating it.

---

## 3. How it works — the verified loop

1. **Launch.** `RetroArchLaunch.writeConfig()` re-asserts the required keys in our own
   config file, keeping whatever RetroArch has saved into it (§8); `MainActivity` starts
   `OverlayService` (which brings up the overlay window, hidden, and the HTTP server) and
   binds to it, and fires the launch intent at RetroArch (§4) once the binding connects —
   the service's `onCreate` has run by then, so window and server are up first.
2. **Open menu.** The user presses the bound gamepad button → RetroArch's AI service grabs
   a frame and POSTs it to our server → the server replies `200 {}` and signals the
   service → the overlay becomes visible and focusable → RetroArch loses window focus →
   its Android platform code (`android_input.c`, `APP_CMD_LOST_FOCUS`) sets
   `RUNLOOP_FLAG_PAUSED | RUNLOOP_FLAG_IDLE`. **The focus grab is the one and only pause
   mechanism** (*verified*, §6.3).
3. **Menu actions.** Buttons send NCI commands that RetroArch processes even while idle:
   `SAVE_STATE_SLOT <n>`, `LOAD_STATE_SLOT <n>`, `MENU_TOGGLE`, `QUIT` (*verified*, §7).
   RetroArch's own auto-save runs on the way out, and the launcher offers to start the game
   from it next time (§7.1, *Resume*). Settings hides the overlay and opens RetroArch's own
   menu — the one place picture and core settings are made (§7.2).
4. **Close.** Hiding the overlay is the entire close path: RetroArch regains focus,
   `APP_CMD_GAINED_FOCUS` clears `PAUSED | IDLE`, the game resumes. **No resume command is
   sent** — any toggle-style command would race the focus transition (§6.3).

---

## 4. Launching content

Intent target:

```
com.retroarch.aarch64/com.retroarch.browser.retroactivity.RetroActivityFuture
```

The package is `com.retroarch.aarch64` (`RetroArchLaunch.PACKAGE`), the Play Store's
64-bit "RetroArch Plus" listing and the only build supported. libretro also ships
`com.retroarch` (universal, a second Play listing) and `com.retroarch.ra32` (32-bit, from
retroarch.com); each would need its own media folder, grant, config, cores and states
(§8), and neither is verified to open a granted ROM or create that folder. The website's
64-bit APK installs as `com.retroarch.aarch64` too, signed with another key; its nightly
works, from its media folder or the folder it uses with All Files Access (§8). The package must stay in the manifest's `<queries>` block, or the
core-path lookup below reports RetroArch as not installed.

String extras: `ROM`, `LIBRETRO`, `CONFIGFILE`, `DATADIR` (plus optional `SDCARD`, `IME`,
`EXTERNAL`, `APK`). As implemented in `RetroArchLaunch.start()`:

```kotlin
Intent(Intent.ACTION_MAIN).apply {
    component = ComponentName(RetroArchLaunch.PACKAGE,
        "com.retroarch.browser.retroactivity.RetroActivityFuture")
    putExtra("ROM", romUri.toString()) // content://, a document under the ROM folder's tree
    putExtra("LIBRETRO", corePath)      // resolved dynamically, see below
    putExtra("CONFIGFILE", configPath)  // our config, see §8
    putExtra("DATADIR", dataDir)        // RetroArch's private dir - the installed half, §4.1
    addCategory(Intent.CATEGORY_LAUNCHER)
    clipData = ClipData.newRawUri(null, romsTree)
    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
}
```

**The ROM is a content:// document, not a path.** The launcher holds no storage permission:
each console's ROM folder is a tree the user granted in the system picker. RetroArch opens a
content:// `ROM` through its SAF file layer (RetroArch PR #18805; not in the 1.22.2 tag, but
in the Play build of 2026-10-30 and the nightlies). The read grant on the **whole tree** is
lent through `ClipData` with `FLAG_GRANT_PREFIX_URI_PERMISSION`, not on the ROM alone, since a
core opens files beside its content (a `.cue`'s tracks, an `.m3u`'s discs); it lasts as
long as RetroArch's activity. The document must be reached **through the tree**
(`buildDocumentUriUsingTree`): RetroArch names the content after the path under it.

*Verified (Play 2026-10-30, nightly 2026-12-08):* the content name, and so every state and
save file name, is the **percent-encoded document id**, e.g.
`primary%3AROMs%2Fgba%2FGame%20(USA).zip` → `primary%3AROMs%2Fgba%2FGame%20(USA).state1`.
`SaveStates.contentNames` looks for that name and the plain file name both.

### 4.1 `DATADIR` for the installed half; the user directories pinned by key

Launching `RetroActivityFuture` directly skips `MainMenuActivity`, which is where stock
RetroArch settles its paths. `frontend_unix_get_env()` in `frontend/drivers/platform_unix.c`
(1.22.2) derives the defaults from two intent extras, in two groups:

- **`DATADIR`** → `app_dir`: everything *installed* — `assets`, `shaders`, `overlays`,
  `cores`, `info`, `autoconfig`, `filters`, `database` — each `<DATADIR>/<name>`. The value
  is RetroArch's private data dir, `RetroArchLaunch.dataDir()`. Passed on **every** launch:
  RetroArch persists `"default"` for a directory the user has not changed and re-resolves it
  from `g_defaults` at each start, so a launch without it would find those directories
  empty again.
- **`SDCARD`** → `internal_storage_path`: everything the *user* accumulates — `saves`,
  `states`, `system` (BIOS), `screenshots`, `playlists`, `config/remaps`, `cheats`, `temp` —
  each `<SDCARD>/RetroArch/<name>`. The parent is chosen by a `switch` on which storage is
  writable: `SDCARD` first, then `EXTERNAL`, then `app_dir` — RetroArch's private storage,
  unreadable to the user and to this launcher — as the last resort (*verified on-device*).
  The Play build of 2026-10-30, which holds no storage permission, puts them in
  `/storage/emulated/0/Android/media/<package>/RetroArch/<name>` instead (its log at start).

**This launcher does not pass `SDCARD`.** The extra says "put everything *somewhere*
readable"; what the launcher needs is "this directory is *here*, and a config the user
saves from RetroArch's menu cannot move it". So the directories the launcher has a stake in
are pinned by their config key instead — `RetroArchLaunch.dirs()`, re-asserted every
launch like the rest of §8 — and the private-storage fallback is accepted for the rest:

| Key | Folder | Why the launcher cares |
|---|---|---|
| `rgui_config_directory` | `<RetroArch storage>/MiniLauncher/config` | where Save Core Preset and core options land, and the first place the next launch looks (§8.1) |
| `savefile_directory` | `<RetroArch storage>/MiniLauncher/saves` | in-game saves (`.srm`) — not read by the launcher, but kept with the states, so the launcher's folder holds all of a game's progress |
| `savestate_directory` | `<RetroArch storage>/MiniLauncher/states` | the launcher and the overlay list the slot and resume files through the grant on that folder (§7.1) |

Not pinned — `system_directory` (BIOS: the user points RetroArch at their folder from
Settings → Directory and saves the configuration; the strict cores — Beetle PSX, Beetle
Saturn, DuckStation — refuse to start until then), playlists and history (unused), remaps
and cheats (they still work; RetroArch reads its own private dir; the user just cannot see
or back them up), cache, logs, thumbnails, screenshots. The slot preview does not need
`screenshot_directory`: the picture of a state is written beside the state itself, in the
pinned states folder (§7.1).

Two things learned on-device that the table depends on:

- **A directory key whose folder does not exist is ignored** and the default takes over
  (observed for `savestate_directory`, 1.22.2: the state landed in
  `<SDCARD>/RetroArch/states/<core>/`). `writeConfig()` creates every pinned folder before
  RetroArch starts.
- **The touch overlay resolves.** With `DEFAULT_DIR_OVERLAY` populated from `DATADIR`,
  RetroArch's default `input_overlay` path exists and `config_overlay_enable_default()` is
  *on* for mobile builds, so `input_overlay_enable = false` is the only thing keeping the
  on-screen gamepad off a device with real buttons (not `menu_show_overlays`, which only
  hides the Quick Menu's overlay submenu and draws nothing either way). It is in the
  recommended config (§8.2), not the re-asserted keys of §8: nothing in the launcher
  depends on it, so whether it shows is the user's to decide in RetroArch's menu.

Saves live in `<RetroArch storage>/MiniLauncher/saves`, not beside the content, and go
with RetroArch when it is uninstalled: the price of needing no storage permission
(AGENTS.md, Storage).

### 4.2 What the autoconfig directory buys

`DATADIR` is what sets it (§4.1). Empty — as it was before that extra was passed — means no
controller profile is ever scanned, so RetroArch falls back to its generic Android keycode
binds. Symptoms, all visible under Settings → Input → RetroPad Binds →
Port 1 Controls:

- Device Index shows the raw Android device name (`Retroid Pocket Controller`) rather than
  the profile's `input_device_display_name` (`Retroid Pocket 5`).
- Binds read `Button 96` / `Button 97` rather than named buttons.
- **A and B are inverted**, in the menu and in the core alike — the generic fallback maps
  keycode 96 → RetroPad B and 97 → RetroPad A, while `android/Retroid_Pocket_5.cfg` in
  libretro's `retroarch-joypad-autoconfig` binds `input_a_btn = 96` / `input_b_btn = 97`.
  Correcting for the Retroid's button labelling is the whole reason that profile exists, so
  losing it inverts exactly those two. Nothing to do with `menu_swap_ok_cancel_buttons`.

Confirming it is working: RetroArch posts `<profile> configured in port 1` on screen, and
with `log_to_file`/`log_verbosity` on (§8) the log gains the matching `[Autoconf]` line. Both
only appear once the pad has sent its first event — Android enumerates it lazily — so a log or
a screenshot taken before any button press shows nothing either way, and proves nothing. The
failed case announces itself too: `<device> (<vid>/<pid>) not configured, using fallback`.

**A loaded profile decides which gamepad combos can fire at all** (*verified on-device with
`input_menu_toggle_gamepad_combo`, by launching with and without the directory set and
injecting the same events both times: the fallback opens the menu on L2+R2, the profile does
not*). The profile binds the triggers as
**axes** — `input_l2_axis = "+8"`, `input_r2_axis = "+9"` — where the generic fallback bound
them to the digital keycodes 104/105, and `input_driver_toggle_button_combo` tests digital
buttons (`BIT256_GET_PTR(p_input, RETRO_DEVICE_ID_JOYPAD_L2)`). So an axis-bound trigger never
satisfies it. This is a property of the profile rather than of how the directory is reached —
nothing about naming the directory in the config avoids it.

`INPUT_COMBO_L_R` (`6`), on `input_l_btn`/`input_r_btn`, which the profile binds digitally as
102/103, does fire, and `2` (L3+R3, digital as 106/107) would serve equally. The enum is
`input_combo_type` in `input/input_defines.h`; the values are positional, so read them there
rather than trusting a list. The other way out, unused, is pinning
`input_player1_l2_btn`/`input_player1_r2_btn` to override the profile's axis binds. The
generated config sets no combo: the overlay's Settings entry is the way into RetroArch's menu
(§7.2), and the combo served only as a debug door before it existed.

The wider point, since it will recur: **a loaded profile can rebind anything**, so a config key
naming a *button* is only as stable as the profile behind it. Keys that pick a physical button
belong on ones the profile binds digitally.

### 4.3 Core path resolution

`LIBRETRO` must be an **absolute path** to the core `.so` (since the 2025-01-17 nightly; a
bare filename no longer resolves). Cores live in RetroArch's private storage, whose location
must not be hardcoded:

- The base dir comes from `packageManager.getApplicationInfo(pkg, 0).dataDir` — correct
  even on secondary user profiles where `/data/user/0/` would be wrong. Requires a
  `<queries><package …/></queries>` entry in the manifest (Android 11+ package
  visibility); the explicit-intent launch itself is exempt.
- `<dataDir>/cores/` is RetroArch's default `libretro_directory` — a convention, not a
  guarantee (a user can relocate it in their own RetroArch config; rare).
- The dir is `drwx------` to RetroArch's uid (*verified*): the launcher can neither check
  a core's existence nor enumerate installed cores. That is why per-system core selection
  comes from a table baked into the app (`ConsoleTypes.kt`, generated from the Daijishou
  platform definitions) rather than from the device; a core the user has not installed in
  RetroArch surfaces only as RetroArch failing to load. The `getApplicationInfo` lookup
  doubles as the "is RetroArch installed" check.
- The table stores bare libretro core ids (`mgba`, `genesis_plus_gx`), Daijishou's own
  convention; the Android filename is `<id>_libretro_android.so`, appended at launch.

**Relaunch gotcha:** relaunching while RetroArch is already running has historically been
unreliable (the old session persisted). Recent `RetroActivityFuture` exits cleanly when
ROM/core differ — but a still-running RetroArch keeps its already-loaded config, so config
changes need a full restart (`am force-stop` during development).

### 4.4 Getting cores and shaders onto the device

The launcher cannot install either. Cores take the setup's Cores step (`SetupScreens.kt`),
instructions with a button that opens RetroArch's menu; shaders take nothing, since the
APK ships them (below). What was established from RetroArch's Android sources and libretro's Play Store
announcement (*source-read, not on-device-verified*):

- **The Play Store builds ship no cores.** Every core, RetroArch Plus's 127 included, is a
  Play Feature Delivery module fetched from Google on demand: `PlayCoreManager.java` drives
  `SplitInstallManager`, and `RetroActivityCommon.updateSymlinks()` symlinks each module's
  `.so` into `cores/`. Only RetroArch's own Online Updater → Core Downloader starts that;
  the buildbot downloader is compiled out of Play builds (`PLAY_STORE_BUILD`).
  **Which cores exist is a fixed list in the APK**, not the buildbot's:
  `RetroActivityCommon.getAvailableCores()` reads the string-array resource
  `module_names_<abi>`, so `aapt2 dump resources base.apk | grep -A200 module_names_arm64_v8a`
  on the installed APK is the whole menu. For 1.22.2 (2026-08-26) that is 99 cores. Absent
  from it, and so from the Play build entirely: SwanStation and DuckStation (PlayStation is
  PCSX ReARMed or Beetle PSX HW), every MAME build, Citra (Azahar is there), YabaSanshiro
  (Beetle Saturn is there), melonDS (melonDS DS is there). The catalogue's default cores
  (`ConsoleTypes.kt`) were checked against that list: every system that has a Play core
  defaults to one; sixteen have none at all (MAME/MESS systems, Arduboy, Cannonball,
  CHIP-8, PET, Plus/4, Game & Watch, Mega Duck, CD-i, RPG Maker, PS2, video, WASM-4).
- **A core cannot be dropped in from outside.** `cores/` is private (§4.3), and a `.so` in
  shared storage cannot be `dlopen`ed from there anyway (`noexec` mount, SELinux).
  `com.retroarch.browser.debug.CoreSideloadActivity` — exported, in 1.22.2 — takes a
  `LIBRETRO` path anywhere readable and copies it into `cores/`, then starts
  `RetroActivityFuture` on it; the door to an automated install, unused because it runs a
  buildbot core against a Play frontend and launches RetroArch per core.
- **Installed cores become queryable after 1.22.2:** master (March 2026) adds an exported
  `com.retroarch.QUERY_INSTALLED_CORES` broadcast receiver answering with the core file
  names. When the supported version reaches it, the Cores list can report which of its rows
  are done instead of listing them all.
- **Shaders are an asset update, not a core, and the APK already ships them.**
  `HAVE_UPDATE_ASSETS` is on in Play builds too, so Online Updater → Update GLSL Shaders
  fetches the pack into `<DATADIR>/shaders/shaders_glsl`. The installed 1.22.2 Plus APK was
  pulled and listed: it bundles the whole `shaders_glsl` pack (619 presets) and the slang
  one. On a fresh install of the Play build, with no update taken, the recommended presets
  (§8.2) showed in a game (*verified*, Retroid, 2026-12-11), so the setup has no Shaders
  step.
- **A fresh install starts on Vulkan, where the GLSL update is not listed.** RetroArch master
  3384df52 (2026-11-02) picks the Vulkan driver on the first start with no config at all,
  when the device declares Vulkan 1.1 or later; the Retroid's fresh Play install came up on
  `vulkan` (*verified*). The Online Updater lists only the running driver's shader update
  (`menu_displaylist.c`: the context's `GFX_CTX_FLAGS_SHADERS_GLSL` flag adds Update GLSL
  Shaders, `…_SLANG` Update Slang Shaders), so RetroArch opened on its own shows only the
  slang one. Games are not affected: the launcher's config exists before RetroArch reads it,
  so the first-run choice never applies to it, and with no `video_driver` key a game runs on
  the built-in default, `gl`, where the GLSL presets load. The README's troubleshooting
  keeps the manual route: switch RetroArch to `gl`, restart it, then update.
- **The entry point moves:** master (August 2026, "Remove the Java launcher") drops
  `MainMenuActivity`. The setup opens RetroArch through `getLaunchIntentForPackage`, which
  resolves whatever launcher activity the installed build declares.

---

## 5. Trigger — the AI Service hook

RetroArch has exactly one hotkey that makes an **outbound HTTP call to a URL you control**:
the AI Service (a game-translation feature). Pressing it grabs the current frame and POSTs
it as JSON to the configured endpoint. We run a small HTTP server inside the app
(`AiServiceHttpServer`, bound to `127.0.0.1` only) and that POST is the menu trigger.

**Response handling** (*verified*): the server ignores the request body and query params
(RetroArch appends `?source_lang=…&output=…` — keep the trailing slash on the URL), replies
`200` with body `{}` *before* signalling the overlay so RetroArch's HTTP task never waits
on UI work; anything but a POST gets a `405` and triggers nothing. Inside RetroArch, `{}` takes the "Invalid JSON body" path — logged, dropped,
nothing displayed. Exactly the display-nothing behaviour we want.

**Single-shot by construction** (*verified*): continuation ("auto-translate" mode) is
controlled by the *response*, not config — it only happens if the response contains
`"auto": "auto"` (`task_translation.c`). Our `{}` can never start a loop.

**No pause coupling.** `ai_service_pause` stays at its default `false`: the AI call must
not touch the pause flag — pausing belongs to the overlay's focus grab alone (§6.3). This
also makes the failure mode benign: if the trigger server is ever down, the button simply
does nothing instead of stranding a paused game.

**Hotkey bind.** The joypad bind (`input_ai_service_btn`, or `input_ai_service_axis` for
an analog trigger) is separate from the keyboard one (`input_ai_service`). Find a button's
id by binding AI Service in RetroArch's own UI against its default config and reading the
value back from its cfg. Because the hotkey goes through RetroArch's own input system,
**analog triggers and stick clicks work too** — the decisive advantage over the
accessibility approach (§9).

Which button is a launcher option: the Menu Button row on the options screen, backed by
`MenuButton` in `Options.kt`, offering Back (the default), L2, R2, L3 and R3. The ids the
enum writes are **Android keycodes** — the Android joypad driver's own numbering, which is
what makes Back `4` (`KEYCODE_BACK`) and L2 `104` (`KEYCODE_BUTTON_L2`). Two consequences
worth knowing, neither yet checked on device:

- Only Back is outside the RetroPad. The other four are pad buttons the core is also bound
  to, and nothing here blocks that input, so the game is expected to see the press as well
  as the menu opening.
- L2/R2 are bound as digital buttons. A pad reporting its triggers as axes only would need
  `input_ai_service_axis`, which the launcher never writes — those two entries would do
  nothing there.

**What this bought us:** no accessibility permission, no Android 13 restricted-settings
flow, no system-wide key interception; a free frame grab in the POST (unused so far —
available for a menu background); and the trigger is config, not code.

---

## 6. Overlay window and focus

### 6.1 Why an overlay window (and why the permission)

When the POST arrives, the app is backgrounded (a service with no visible UI) and wants to
put UI on screen immediately. Android 10+ blocks backgrounded apps from launching
*activities* (background-activity-launch restrictions), and the main practical exemption is
holding `SYSTEM_ALERT_WINDOW` — so the permission is required on either route. The overlay
window is the better vehicle: `WindowManager.addView()` with `TYPE_APPLICATION_OVERLAY`
isn't an activity launch at all, and RetroArch's activity stays `RESUMED` with a live
surface the whole time — no lifecycle churn, no surface teardown, no task-stack side
effects, and the game stays visible behind a translucent menu.

### 6.2 Focus mechanics

You never "take" focus from RetroArch. The overlay flips off `FLAG_NOT_FOCUSABLE` and
Android's window manager recomputes which window is topmost-and-focusable; RetroArch
receives `onWindowFocusChanged(false)`. Closing reverses it: set `FLAG_NOT_FOCUSABLE`,
hide the view, and Android returns focus to the next focusable window — you cannot hand
focus *to* an app, only relinquish it.

Implementation notes (as built in `OverlayService`):

- **The view is added up front** — attached non-focusable and `GONE` for the whole game
  session; open/close only flips flags and visibility. Adding a window costs a
  measure/layout pass better paid at launch.
- **HTTP callbacks arrive off the main thread** — hop to the main handler before touching
  the window.
- **Every key the window gets reaches `OverlayService.onKey` first**, through the window's
  root view (`KeyInterceptingFrameLayout`), before any child sees it. The menu's highlight
  is an index (`Selection`, `MenuList.kt`) that `onKey` moves: up and down walk it, left and
  right step the save slot, A runs the highlighted row, B hides the overlay. Nothing in the
  Compose content is focusable, so view focus inside the window plays no part in the menu.
- **Opens on the first row.** `show()` puts the highlight on *Continue* at every open —
  MinUI's "reopen on Resume".

### 6.3 Android focus/pause findings (verified against 1.22.2 source)

These drove the final design; all confirmed on-device.

1. **Focus clobbers the pause flag directly.** `android_input.c` `APP_CMD_LOST_FOCUS` sets
   `RUNLOOP_FLAG_PAUSED | RUNLOOP_FLAG_IDLE`; `APP_CMD_GAINED_FOCUS` clears both.
   Unconditionally — `pause_nonactive` is not consulted and `runloop_pause_checks()` is
   not called. On Android, window focus *is* the pause system.
2. **Close = hide the overlay, send nothing.** A toggle command (`AI_SERVICE`,
   `PAUSE_TOGGLE`) sent at close races the focus transition: landing after the focus
   regain it re-pauses — and for `AI_SERVICE` also fires a spurious POST. Observed as
   alternating stuck-paused/clean-resume behaviour before the design settled.
3. **Never mix the command-driven pause with the focus pause.** With
   `ai_service_pause = "true"`, opens run `runloop_pause_checks()` (showing the graphical
   "Paused" widget) but focus-driven closes skip it — the widget sticks on screen forever.
   With the pause-free AI call this whole class of problem disappears.
4. **The idle gate drops some NCI commands while the overlay is visible** — see §7 for
   which; it shapes which command forms the menu buttons may use.

Residual watch items (nothing observed so far on the target device): focus changes
restoring system bars over RetroArch's immersive fullscreen (would resize the surface —
GL reconfiguration glitch), and audio dropouts on focus loss.

### 6.4 Leaving the game with the overlay up

The overlay is a window of its own, not an activity's, so it stays above whatever activity
is in front. Pressing Home with the menu open fronts the launcher and sends RetroArch to the
background, and the overlay stays on top of the launcher, still holding input focus. The window
manager takes focus away only from windows that belong to an activity, so the overlay
gets no focus loss to react to (*observed on-device*, Android 14).

The service cannot see Home itself: the key never reaches an app, and
`ACTION_CLOSE_SYSTEM_DIALOGS` is deprecated for third-party apps from Android 12. The
launcher sees every return, though: Home arrives as `onNewIntent` (singleTask), and Home
and Recents alike pass through `onResume`. So `MainActivity.onResume`, where every play
already ends, sends the app-private broadcast `OverlayService.ACTION_LAUNCHER_RETURNED`, and
the service's runtime receiver hides the overlay. It uses a broadcast because, with no game
running, nothing receives it; a start command would create the service, its window and its
port just to hide them.

RetroArch is left in the background with the game loaded, the same as after Home during
play. Quitting it then is not possible: a `QUIT` sent while it is unfocused only lands once
it is fronted again (§7.1), and killing the process loses the game unsaved. The hide also
needs MiniLauncher to be the home app; under another launcher neither callback runs and the
overlay stays up.

### 6.5 When the service stops

The service is needed for as long as RetroArch lives, not for as long as it is in front: a
game left with Home is still loaded, and its menu has to work when the user goes back to it.
To the launcher that return looks the same as the one after Quit, so it cannot end the
service on its own.

What tells the two apart is the NCI port. RetroArch binds it as it starts and holds it until
it exits, in the background too, where it answers nothing (§7.3). `NciClient.retroArchRunning()`
tries to bind it: refused means RetroArch lives. No packet is sent and nothing is waited for.
*Observed on-device* (1.22.2 of 2026-12-09, Android 14):

| Moment | Port |
|---|---|
| 0.6 s after RetroArch's process starts | taken |
| In the background after Home, even 0.2 s after the launch | taken |
| `QUIT` | free 0.3 s later, before the launcher's `onResume` |
| RetroArch killed, in front or in the background | free |
| Close Content in RetroArch's menu | taken: RetroArch stays open with no game |

The service looks once, 2 s after the launcher's return or after its own Quit, and stops
itself if the port is free. The delay is for a RetroArch left so soon after its launch that it
has no port yet. A launch cancels a check still waiting, and `stopSelf(startId)` covers one
whose start command has not arrived. A RetroArch killed in the background is noticed at the
launcher's next return.

---

## 7. Commanding RetroArch — NCI

UDP text packets to `127.0.0.1:53715` (our port; RetroArch default 55355). One-way in the
app (`NciClient` fires and forgets); some commands send a UDP reply which we currently
discard.

### 7.1 What works while the overlay is visible (verified)

While the overlay holds focus, RetroArch is `IDLE` and its `runloop_check_state` returns
before the hotkey checks — injected network-command bits are polled and **discarded, not
queued**. But the gate is narrower than it first looks:

| Command form | While overlay visible | Why |
|---|---|---|
| `QUIT` | **works** | quit-key check sits *before* the idle early-out |
| `MENU_TOGGLE` (and by the same placement the `MENU_UP/DOWN/LEFT/RIGHT/A/B` navigation commands) | **works** (*verified on-device*, 1.22.2: the menu comes up whether the overlay hides before or after the send) | the menu toggle check and the menu iteration sit *before* the idle early-out too — RetroArch's menu has to open and run over paused content |
| Argument-taking commands — `SAVE_STATE_SLOT <n>`, `LOAD_STATE_SLOT <n>`, `GET_STATUS` (but no reply arrives, §7.3), `SET_SHADER <path>`, `SHOW_MSG <text>`, `CLOSE_CONTENT`, `LOAD_CORE <path>`… | **work** | executed directly at parse time in the network poll, bypassing the hotkey system |
| The remaining hotkey-injected commands — `PAUSE_TOGGLE`, `AI_SERVICE`, argument-less `SAVE_STATE`/`LOAD_STATE`, `RESET`, `SCREENSHOT`, `FAST_FORWARD`, `MUTE`… | **dropped** | checked *behind* the idle early-out |

Being hotkey-injected is not the criterion — `QUIT` and `MENU_TOGGLE` are injected the same
way — what decides is where the command's check sits in `runloop_check_state` relative to
the idle early-out. **Menu buttons therefore use `QUIT`, `MENU_TOGGLE` and the argument/slot
forms** — no hide-first-and-wait tricks. Note: older references claim there is no `SAVE_STATE_SLOT`; it exists in current
RetroArch and pairs with `LOAD_STATE_SLOT`. Nothing reports the current slot back — the
overlay tracks its slots itself (`SaveStates.kt`): eight of them, RetroArch slots 500–507
so RetroArch's own menu and hotkeys, which walk up from 0, never land on one. MinUI's slot
panel (`SlotPicker.kt`) — a framed preview box over a row of dots — sits beside the menu
whenever Save or Load is the highlighted row; left/right pick the slot (taken by the
service's key handler, like every key the overlay reads) and A on the row is the confirm.
The panel takes no keys of its own (§6.2). The slot is remembered across opens. Whether a
slot is taken is read from one listing of the core's folder, through the grant on RetroArch's
folder (§8): RetroArch names a state after the content and
files it under the core that made it — `<savestate_directory>/<core name>/<content
name>.state<slot>` (`.state` alone for slot 0) — and §8 pins that directory and layout. The
core level matters: a state is the core's serialized memory and loads only in that core, and
the console's core is a setting the user can change, so a slot filled under one core has to
read as empty under another. `<core name>` is `Core.name` (`mGBA`), not the file id
(`mgba`); the launcher passes it to the overlay service with the names the content may go by
(`SaveStates.contentNames`, §4). The check runs once per overlay open, and both Save and Load
hide the overlay right after their command — for Load that is what resumes the
game, and for Save it avoids showing a stale list, since the save runs as a task and the
file lands a frame or more after the command. Two on-device findings (1.22.2): RetroArch's
OSD reports "Saved state to slot: 0" for a `SAVE_STATE_SLOT 501` — the message prints the
menu's current slot setting, not the argument; the file is `.state501` all the same. And a
`savestate_directory` that does not exist yet is silently ignored in favour of the default,
so the launcher creates the folder before every launch (§4.1). `SET_SHADER` takes a file path and is the one way to change a shader
**mid-game**; a bare `SET_SHADER` clears. Nothing in the launcher sends it — the shader is
the user's to set in RetroArch's menu, saved as a preset RetroArch finds itself (§8.1).

**The slot preview is RetroArch's own savestate thumbnail.** With
`savestate_thumbnail_enable` on (§8), the save task's completion callback
(`save_state_cb` in `tasks/task_save.c`) calls `take_screenshot()` with the state's path
and `savestate = true`, and in that mode the file is simply `<state path>.png` —
`screenshot_directory` is never consulted, so it stays unpinned (§4.1). This works for a
state saved from the overlay, with RetroArch idle (*verified on-device*, 1.22.2, mGBA): the
save runs anyway (§7.1 table), and for a software-rendered core the picture comes from
`take_screenshot_raw`, which reads `video_st->frame_cache_data` — the last frame the core
handed over — without touching the GL viewport. The result is the core's raw frame
(240×160 for a GBA), the game alone: no RetroArch OSD, and not the overlay, which is another
window. A hardware-context core takes the other branch, `read_viewport`, which has not been
tried idle. The overlay decodes the pictures of the taken slots when it opens, off the main
thread (`OverlayService.readSlots()`, `SaveStates.loadThumbnail()`), and the panel
shapes its box after the picture, so the frame fills it exactly. A slot without a picture
borrows the shape of any picture the game has — one core's frames share it, so the box
holds still while stepping across the slots (a core that switches resolution mid-game is
the exception, and there the box follows the slot it is on) — and 4:3 stands in when there
is none. Note that this is the raw frame's shape, not the screen's: 3:2 for a GBA, but 8:7
for a SNES and 16:15 for a NES, which RetroArch displays at 4:3. A state without a picture (saved before the key was set) shows
"Taken Slot". The argument-less `SCREENSHOT` command was never needed: it is hotkey-injected and
would be dropped while the overlay is up. One side effect worth knowing: with the key on,
`task_push_save_state` delays OSD messages by 12 frames so they stay out of the picture,
so RetroArch's "Saved state" notice appears only once the game resumes.

**Resume.** The resume state is RetroArch's own auto-save, `<content name>.state.auto`
(`SaveStates.hasResume`), and both halves of it are config keys the generated config pins
(§8). `savestate_auto_save = "true"` has `command_event_save_auto_state()` write the file
on every exit — from `retroarch_main_quit()` (the overlay's `QUIT`) and from
`CMD_EVENT_UNLOAD_CORE` (Close Content or Quit in RetroArch's own menu) alike — as a direct
`content_auto_save_state()` write, not a task, so there is nothing for the exit to race.
The overlay's Quit stays a bare `QUIT`. Its `.png` lands beside it like any slot's
(*verified on-device*, 1.22.2 store build, mGBA). The launcher reads whether that file
exists to decide whether a game can be resumed — per game in front, re-read in `onResume`,
since the game just quit has a state its list was built without — and shows an X hint at
the footer's left end, on its list row and its own screen.

Loading it is the one thing the intent cannot ask for. At content start RetroArch loads a
state from exactly two places (`runloop.c`, after `content_load`): the *entry* slot,
`<state>N.entry` or slot N itself, set only by the `--entryslot` command-line option, which
the Android launch path never builds (`frontend_unix_get_env` reads `ROM`, `LIBRETRO`,
`CONFIGFILE`, `DATADIR`, `SDCARD`, `IME`, `APK`, `EXTERNAL` and no slot; `entryslot` in the
binary is only the option's name); and, with `savestate_auto_load` set, the `.auto` file
(`command_event_load_auto_state`). So `savestate_auto_load` is the per-launch half:
`"true"` on a resume launch, `"false"` on any other — the game starts from the beginning
and still leaves a fresh auto-save on the way out, so the next resume is the last session,
whichever way it was started. The state is in before the first frame (*verified
on-device*: a resume opens on the frame after the one Quit was pressed at, where a cold
start is still on the publisher's logo).

Two alternatives were built or considered and dropped. A launcher-owned slot
(`SAVE_STATE_SLOT 550` then `QUIT`, the file copied to `.state.auto` before a resume launch)
works — `SAVE_STATE_SLOT` exists in the store build though not in the v1.22.2 tag, and
`retroarch_main_quit()` waits for the save task — but it needs the two packets kept in
order, a copy per resume launch and a delete per launch, and it only covers the overlay's
own Quit. The NCI route — poll `GET_STATUS` until content is up, then `LOAD_STATE_SLOT` —
shows the game's first frames before the load and needs a reply path the fire-and-forget
client does not have.

The dropped commands aren't useless — they work whenever RetroArch has focus (i.e. sent
while the game is being played) — they just can't back overlay menu buttons.

**Dev gotcha: `log_to_file = "true"` breaks all of this.** With file logging on, RetroArch
answers nothing over NCI while the overlay is up — not `GET_STATUS`, not `QUIT` — and a
`QUIT` sent then only lands once it regains focus (*observed on-device*, 1.22.2, with the
overlay hiding it; a focused RetroArch answers normally). Turn `log_to_file` off again before
judging any overlay behaviour; `log_verbosity` alone is harmless.

### 7.2 Not commandable

Screen scaling, aspect ratio, integer scaling, video filters, input remapping, and core
options have no NCI command. `GET_CONFIG_PARAM` is read-only and limited to a fixed
whitelist (`video_fullscreen`, directory paths, netplay nickname).

**Workaround 1 — config override + relaunch.** Write an override file, `CLOSE_CONTENT`,
re-fire the launch intent. Costs a reload; suits set-and-forget settings.

**Workaround 2 — puppet the menu.** `MENU_TOGGLE` plus `MENU_UP/DOWN/…/A/B` drives
RetroArch's own menu remotely behind a full-screen overlay (all honoured while idle, §7.1).
Brittle: cursor position persists between opens, entries shift between versions and cores,
and a desync silently changes something random. Use for at most one or two verified
sequences, if ever.

**Recommended split:** the in-game overlay handles save/load, quit, and later disks and
fast-forward. Scaling, shaders, filters and core options are set in RetroArch's own menu
and saved into the launcher's config and the folders beside it (§8, §8.1), so they are in
place before launch. (MinUI doesn't allow mid-game aspect ratio changes either.) The
overlay's **Settings** entry is the door to that menu: it hides the overlay and sends
`MENU_TOGGLE`, in that order but with nothing waited for between them — the toggle lands
while RetroArch is still idle and opens the menu there; the focus regain then finds the
menu already up. The user leaves it RetroArch's way (Resume Content / B at the top level):
there is no closing it from the overlay, since the AI service hotkey is checked behind the
menu-iterate return and never fires while RetroArch's menu is alive (*verified on-device*).

### 7.3 `GET_STATUS` as a play clock (tried, dropped)

Nothing reports how long a game was played, and Android will not say which app is in front
(`getRunningTasks` / `getRunningAppProcesses` answer for the caller's own tasks only since
5.0; `UsageStatsManager` would, behind a Usage Access grant). RetroArch can say it itself:
`GET_STATUS` is answered at parse time, over a reply packet to the sender's address.
*Verified on-device*, 1.22.2, mGBA:

| State | Reply |
|---|---|
| Playing | `GET_STATUS PLAYING game_boy_advance,Castlevania - Aria of Sorrow (USA)` |
| The overlay up | **no reply** while it holds focus; `PLAYING` again once it hides |
| Window focus lost to the notification shade | `GET_STATUS PAUSED …` |
| Screen off | `GET_STATUS PAUSED …` |
| RetroArch's own menu up (`MENU_TOGGLE`) | `GET_STATUS PLAYING …` — indistinguishable from play |
| In the background (another app in front, or the launcher) | **no reply**, however long one waits |
| Quit | no reply |

A reply comes back in well under 100 ms. The content part is the system and the ROM's
name without its extension (no `crc32=` for a zipped ROM). The overlay and the shade both
take window focus, yet only the shade gets an answer — so §7.1's "`GET_STATUS` works while
the overlay is visible", read off the source, does not hold for its reply on-device. The
overlay's own commands are untouched by this: every one of them is sent as the overlay
hides.

A poll every 15 s crediting the time between two `PLAYING` answers was built and worked
(it caught a switch away through Recents, which no event shows), but it was dropped: a
service polling for as long as it lives, a socket per poll, a back-off for a RetroArch that
stopped answering, and a 15 s loss at every edge, for precision a launcher does not need.
Play time is instead the span from launch to the launcher's return less the screen-off
time, from events the app already gets (`GameLibrary.startPlay`). If it is ever wanted
again, the two rules that made the poll correct: credit only between two `PLAYING`
answers in a row, at most one interval (the first poll after a sleep finds the game playing
again), and a socket per poll with a receive timeout (a late reply must not answer the
next poll).

---

## 8. Config file strategy

RetroArch's own config lives in `Android/data/com.retroarch.aarch64/files/` — unwritable
(and unreadable) from other apps on Android 11+. Instead, the launch intent's `CONFIGFILE`
points at a file we keep in a folder of our own **inside RetroArch's folder**:

```
<RetroArch storage>/MiniLauncher/retroarch.cfg
```

`<RetroArch storage>` is the folder the user grants once in the system picker (Setup
RetroArch > Folder, or asked for on the first launch and on Configuration); the launcher
keeps whichever folder is picked. The default is the media folder,
`/storage/emulated/0/Android/media/com.retroarch.aarch64`:

1. The media folder exists: the picker opens on it.
2. It does not, and the user has not been sent to open RetroArch for this install (by its
   first install time): a screen asks them to, and the launcher checks again on return. A
   grant already on the media folder holds again once RetroArch has made it, and the launch
   waiting on it goes ahead with no picker.
3. It still does not: RetroArch may keep its files elsewhere, as the retroarch.com build
   does below. A screen names the usual two folders and RetroArch's Settings > Directory
   (Y opens RetroArch to look), and the picker opens on `/storage/emulated/0/RetroArch` if that exists, else at the
   volume's top.

Before a launch the granted folder must exist, or the same steps run again. Nothing checks
that RetroArch can reach a folder the user picks: the Play build, given one outside its
media folder, starts with its defaults (below), with no in-game menu. The launcher writes through that grant, from the
external storage provider, and hands RetroArch the same files as plain paths
(`RetroArchStorage.kt`). The config cannot sit behind a content:// grant instead:
RetroArch's config writer opens it with `fopen`.

Why that folder, verified on the Play build of 2026-10-30 on an Android 14 emulator:

- The Play build declares no storage permission, so shared storage outside its own folders
  is closed to it. Given a `CONFIGFILE` elsewhere on shared storage, existing or not, it
  starts with its defaults, asks for nothing and creates nothing.
- `Android/media/<package>` is one of its own folders: it tests it at every start (log:
  `Testing permissions for /storage/emulated/0/Android/media/<package>`), creates it at its
  first, and puts its default saves and states there.
- It reads, rewrites and saves states into files and folders there that another app
  created (a config and `states/` made from adb: `Saved config to …`,
  `Saving state …/MiniLauncher/states/mGBA/<content>.state1`).
- The picker opens in the folder when given its document as the start, and allows it as a
  tree. Before RetroArch's first start the folder does not exist: the picker opens at the
  volume's top. The launcher sees whether the folder exists by path with no grant at all
  (any app sees the folders of shared storage, though not other apps' files), so the Folder
  row, the launch and Configuration ask the user to open RetroArch once before the picker.
- A grant on the folder is on its path: after the folder was moved away and back, the
  same grant reached it again.

It all goes when RetroArch is uninstalled; that is the price of needing no storage
permission.

The retroarch.com nightly of 2026-12-08 (`1.22.2_GIT`, same package, another signing key),
on the same emulator:

- It declares `MANAGE_EXTERNAL_STORAGE` and asks for All Files Access at every start until
  it has it. Declined, it does as the Play build: `Testing permissions for
  …/Android/media/com.retroarch.aarch64`, creates that folder and puts its defaults there.
  Granted, it tests `/storage/emulated/0` instead, puts its defaults in
  `/storage/emulated/0/RetroArch`, and never creates the media folder. With the permission
  granted from its first start, that is the folder to pick (step 3 above). The picker
  opens in it and allows it as a tree.
- With the permission granted, the whole loop works from either folder: the media folder
  once it exists (one start with the permission declined), and `RetroArch` at the top of
  storage. The folder grant, the config there, a content:// ROM through the tree's grant,
  Save, Load, Quit's `.state.auto` and Resume all held.
- On the emulator the system ended the launcher's process while RetroArch was in front,
  which is why the wait for RetroArch's first start is kept in the instance state.
- Its Core Downloader fetches cores from libretro's buildbot into the app's own `cores/`,
  where the launch's `LIBRETRO` path finds them.
- The stable 1.22.2 APK from retroarch.com is not checked; it is built from the tag, which
  lacks PR #18805, so it should not open a granted ROM.

The user's own RetroArch config stays untouched — launching RetroArch normally leaves none
of this machinery active.

`RetroArchLaunch.writeConfig()` keeps the file as RetroArch last saved it and re-asserts these
keys — the launcher's essentials — as a block at the end, every launch. On a fresh install
the file is that block alone; everything else is RetroArch's own default until the user
changes it in RetroArch's menu and saves with **Save Current Configuration**:

| Key | Value | Why |
|---|---|---|
| `network_cmd_enable` | `true` | NCI on |
| `network_cmd_port` | `NciClient.PORT` (53715) | non-default port, §2 |
| `config_save_on_exit` | `false` | saving is the user's explicit act (Save Current Configuration), not a side effect of every QUIT — see below |
| `confirm_quit` | `false` | `QUIT` acts on first press (key renamed from `quit_press_twice`; migration code in `configuration.c`) |
| `ai_service_enable` | `true` | trigger on |
| `ai_service_url` | `http://localhost:53716/` | our HTTP server; trailing slash matters |
| `ai_service_mode` | `0` | image mode; default is 1 (speech), which happens to behave the same for `{}` responses but would turn the next press into "stop audio" if a response ever started audio |
| `input_ai_service` | `nul` | keyboard bind explicitly unbound |
| `input_ai_service_btn` | the Menu Button option's keycode, `4` (Back) by default | the button that opens the overlay (§5) |
| `rgui_config_directory`, `savefile_directory`, `savestate_directory` | `<RetroArch storage>/MiniLauncher/{config,saves,states}` | the user directories the launcher has a stake in, pinned instead of anchored through `SDCARD` (§4.1, `RetroArchLaunch.dirs()`). |
| `sort_savestates_enable` | `true` | one subfolder per core: the slot file's path is `<states>/<core name>/<content name>.state<slot>`, and a state made by another core is not offered (§7.1) |
| `sort_savestates_by_content_enable` | `false` | no further level for the content's folder — pinned so a config saved from RetroArch's menu cannot add one |
| `savestate_thumbnail_enable` | `true` | RetroArch writes `<state file>.png` — the frame it was showing — beside every state it saves; the slot panel's preview (§7.1). Off by default on every build but x86-64 (`config.def.h`), and a config saved from RetroArch's menu carries its own copy of the key, which is why it is in the re-asserted block rather than left to the default |
| `savestate_auto_save` | `true` | RetroArch writes `<content name>.state.auto` on every exit — the resume state (§7.1, *Resume*) |
| `savestate_auto_load` | `true` on a resume launch, `false` otherwise | loads that file at content start. Off on a plain launch, which starts from the beginning and overwrites the file on its own exit |

A key is an essential only when a launcher feature depends on it: the trigger, the commands,
quitting, the folders and the states the overlay reads. A key that only changes how
RetroArch looks or behaves around the game, however much the launcher prefers a value,
belongs to the recommended config (§8.2), where the user's own choice outlasts the next
launch.

**Why the file is kept rather than rewritten.** RetroArch saves settings into the config it
was launched with — this one — and that save is the whole point: the user sets up picture,
shaders and core options in RetroArch's own menu (reached through the escape hatch above)
and saves with Save Current Configuration; the launcher inherits them. The file is
RetroArch's to fill; what the launcher does on each launch is re-assert its own keys.

**Why saving is explicit rather than on exit.** `config_save_on_exit` makes every QUIT
rewrite a 3000-line file, and the overlay's Quit races RetroArch's exit as it is; a slower
exit loses that race more often. The user saves when they mean to.

**Why existing lines for those keys are stripped first, not merely appended over.** On a
duplicate key RetroArch takes the **first** occurrence (*source-verified, 1.22.2*:
`config_file_load_internal` only adds a key to its lookup map `if (!RHMAP_HAS_FULL(...))`),
and its save writes every key it knows, sorted, plus any duplicate entries it loaded. Since a
save puts RetroArch's own copy of `ai_service_url` and the rest near the top of the file, a
block simply appended would lose to it from the second launch on, and the duplicates would
survive every save. Dropping the lines whose key is ours before appending keeps the file at
one copy of each and makes the block's position irrelevant. The `# MiniLauncher` line that
heads the block is a courtesy for anyone reading the file; RetroArch discards it on save.

A fresh file holds only these keys; every other directory RetroArch then saves into it
comes from the `DATADIR` extra or its private-storage fallback (§4.1).

### 8.1 Shaders: where a saved preset lands

The user picks a shader in RetroArch's own menu and saves it with **Save Core Preset**; the
launcher writes nothing shader-related. These are the verified facts (RetroArch 1.22.2) that
decide where that preset ends up and why it loads again on the next launch.

**`video_shader` is ignored at load time** (*verified*). Writing the key into the config
does nothing — with `log_to_file` on, RetroArch reports

```
[GLSL] Stock GLSL shaders will be used.
```

and never attempts the preset: no failed load, no lookup. Ruled out one at a time: naming
`video_shader_dir` alongside it, passing the `DATADIR` intent extra, and appending the key
to RetroArch's **own complete config** (3487 lines). All still stock. Consistent with it,
RetroArch's own config does not persist a `video_shader` key at all.

**What loads a preset is the automatic lookup.** With `auto_shaders_enable` on (RetroArch's
default), `video_shader_load_auto_shader_preset` in `gfx/video_shader_parse.c` looks for
`<core>/<core>.glslp` (and the game- and content-directory variants beside it) in these
folders, in order, taking the first hit:

1. the menu-config directory, `rgui_config_directory` — pinned to
   `<RetroArch storage>/MiniLauncher/config` (§4.1);
2. the directory of the config file RetroArch was launched with — `<RetroArch storage>/MiniLauncher`, ours;
3. `<video_shader_dir>/presets`.

**Save Core Preset writes to the first of those that is set** — so a preset saved from the
menu lands in `<RetroArch storage>/MiniLauncher/config/<core>/<core>.glslp`, and is
the first place the next launch looks. Core options (`<core>.opt`) go to the same folder.
`<core>` is RetroArch's own name for the core (`mGBA` where the file is `mgba`), taken from
`corename` in `assets/info/<file>_libretro.info`.

Two details about the preset file itself, each of which cost a wrong conclusion first:

- **A `#reference` must point at a preset, not at a shader.** Referencing the `.glsl` that
  a preset names loads nothing (*verified*: `…/crt/zfast-crt.glslp` → shader;
  `…/crt/shaders/zfast_crt.glsl` → nothing).
- **`#reference` is resolved by the automatic lookup but not by `SET_SHADER`** over NCI
  (*verified*): the same file that works as an automatic preset does nothing when sent as a
  command. `SET_SHADER <path>` (§7.1) remains the only way to change a shader **mid-game**,
  and a bare `SET_SHADER` clears one.

### 8.2 The recommended config: a reset, seeded once, RetroArch's from then on

A second key set with a different life from §8's: `RecommendedConfig.kt`, written when the
setup's Configuration step is confirmed and **never re-asserted**. The essentials of §8 are
the launcher's and go back into the file on every launch; the recommended values are a
starting point for the user's own, so a value changed in RetroArch's menu and saved stays
changed until the step is taken again.

The step is a **reset, not a merge**: every file it names is replaced whole — the launcher's
`retroarch.cfg` becomes the recommended keys and nothing else (the essentials return on the
next launch), and a core's files become the recommended entries alone. Whatever RetroArch's
"Save Current Configuration" had put into the config — the user's picture settings, its
directory settings, all 3,000-odd keys — is gone with it, which is what the confirmation,
listing the files it replaces, is for: a user who wants their own configuration kept does
not take the step. Merging the recommended keys over the saved file was the alternative and
lost on clarity: "some of your settings" is a harder promise to read than "these files". The
first-occurrence rule of §8 does not arise, since the written file has one line per key.

Besides the menu's content tabs, the main config's keys are the picture —
`video_scale_integer` with `video_scale_integer_scaling = 2`, *Smart*: overscale, dropping to
underscale when that crops too much and to a non-integer scale when the underscale's borders
are too wide (1.22.2 has Underscale `0`, Overscale `1` and Smart `2`, no automatic mode beyond
Smart) — and `input_overlay_enable = false` (§4.1).

Three more turn off RetroArch's own notices over the game, each a glimpse of RetroArch behind
it (*source-verified, 1.22.2*):

- `menu_show_load_content_animation = false`: the card shown as content loads, with
  RetroArch's icon, the content's name and the core's. The name is the percent-encoded
  document id (§4), `primary%3AHomebrew%2Fgenesis%2FOld%20Towers…`. On by default wherever
  menu widgets are (`config.def.h`).
- `notification_show_autoconfig = false`: "Retroid Pocket 5 configured in port 1" as the game
  starts (`task_autodetect.c`). `notification_show_autoconfig_fails` is left on: a pad
  RetroArch cannot map is worth knowing about.
- `notification_show_save_state = false`: "Saved state to slot N", and the load's
  counterpart, since the save and load tasks are muted alike (`task_save.c`).

Without the step all three show; verified on the Retroid, along with their absence once the
keys are set.

Per core it writes what RetroArch's own menu would save into `<rgui_config_directory>/<core
name>/` (§8.1): `<core name>.opt`, the core options, and `<core name>.glslp`, a `#reference`
to a preset under RetroArch's own `shaders_glsl` folder, which the APK ships (§4.4). A core
absent from a table gets no file for it, and only the added consoles' cores are written, so
a console added afterwards needs the step taken again.

**No per-core config override.** RetroArch also reads `<core name>.cfg` from that folder
over the main config whenever that core runs (`auto_overrides_enable`, on by default), and
the step once wrote one — `preemptive_frames_enable` for the 8- and 16-bit cores, verified
to take (Quick Menu → Latency showed Run-Ahead as "Preemptive Frames Mode", 1 frame). It
writes none now: a value worth recommending at all belongs in the launcher's config, where
it is one table rather than a per-core one, and a value wanted for a single core is the
user's to save from RetroArch's menu. The mechanism stays available in RetroArch either
way; what is gone is the launcher having an opinion about it.

**Verified on the Retroid (RetroArch 1.22.2)**, each kind with a real game:

- The `#reference` is an **absolute path into RetroArch's private data dir**
  (`/data/user/0/com.retroarch.aarch64/shaders/shaders_glsl/handheld/lcd3x.glslp`,
  from `PackageManager`'s `dataDir`), and RetroArch follows it from our file: the log
  reads `[Shaders] Shader preset found at ".../config/mGBA/mGBA.glslp"` and links GLSL
  programs rather than falling back to stock. That the file is ours, outside RetroArch's
  tree, makes no difference; §8.1's finding was made with a preset inside it.
- The main config's `content_show_*` keys take: the Playlists tab keeps History, Import
  Content and Contentless Cores only. `content_show_netplay` is not a boolean but
  `MENU_ADD_CONTENT_ENTRY_DISPLAY_*` — `0` hidden, `1` main tab, `2` playlists tab (its
  default); the other four are booleans.
- The `.opt` is read: Quick Menu → Core Options → Video shows Color Correction `Auto`
  (mGBA's own default is `OFF`), Default Game Boy Palette `DMG Green` and Interframe
  Blending `LCD Ghosting (Accurate)`; Gambatte's shows GB Colorization `Internal`,
  Internal Palette `GB - DMG` and the same blending. `mgba_color_correction` and
  `mgba_interframe_blending` exist only in libretro's fork of mGBA — the buildbot core —
  not upstream's option table. **On core unload RetroArch rewrites the `.opt`** as its
  full option list, sorted — every option the core declares, our value kept. So a core's
  options file holds only the recommended lines until the core's first run; there is no
  explicit "save core options" in RetroArch's menu, this rewrite is the save. The `.glslp`
  is not rewritten (a preset is only saved from the menu).
- The Play Store build logs nothing to logcat, verbose or not. To read its log, set
  `log_verbosity = "true"` and `log_to_file = "true"` **at their existing lines** (both are
  in RetroArch's sorted block, so a copy appended at the end loses to them — the
  first-occurrence rule again) and point `log_dir` at a folder RetroArch can write, such as `<RetroArch storage>/MiniLauncher/logs`;
  the file is `<log_dir>/retroarch.log`. Undo all three afterwards.

## 9. Rejected alternative — accessibility-service trigger ("Option B")

The first PoC intercepted the menu button with an `AccessibilityService`
(`canRequestFilterKeyEvents` + `flagRequestFilterKeyEvents`): `onKeyEvent` returning `true`
consumes the event system-wide, so the service tracked the foreground package and only
acted while RetroArch was in front.

Technically sound — stable API since API 18, what Key Mapper and Button Mapper have used
for years — but rejected because:

- **Analog triggers are invisible to it.** Accessibility services receive `KeyEvent` only,
  never `MotionEvent`; on many handhelds L2/R2 (and some stick clicks) are analog axes.
  The very first test button (L2) hit this wall. The AI Service hotkey goes through
  RetroArch's own input system, where analog binds work.
- **Permission UX.** A scary system-wide permission, the Android 13 restricted-settings
  flow for sideloaded APKs, and some OEMs silently revoke accessibility services in
  battery-optimisation sweeps.
- **Retroid firmware bug.** On Retroid's official Android builds, apps requesting
  accessibility permission can fail to appear in the Settings → Accessibility page at all —
  the app prompts, the page opens, and there is nothing to toggle. Observed on the Retroid
  Classic; [reported on the Pocket 4 Pro](https://www.reddit.com/r/retroid/comments/1ahpl1j/not_a_review_but_my_experiences_after_one_week/)
  (point 1 of that post). The only workaround is adb:
  `settings put secure enabled_accessibility_services <pkg>/<service>` — a non-starter for
  an install flow on the very devices this launcher targets.
- **Blast radius.** A bug in the foreground-package gating eats the button for every app
  on the device. The chosen design's failure mode is "menu doesn't open".
- **More moving parts.** Manual pause commands (with the §6.3 race pitfalls), separate
  screenshot fetch for a menu background, and — if the focusable overlay had failed — a
  hand-rolled input-forwarding variant (non-focusable overlay + key forwarding over a
  local binder) as the fallback.

If the AI Service side door ever disappears upstream, this remains the fallback trigger —
with a *digital* button (long-press Start, or the guide button) instead of L2.

---

## 10. Fallbacks if this design ever stalls

**Config-only.** RetroArch's Kiosk Mode (Settings → User Interface) hides most
configuration, and Menu Item Visibility hides individual Quick Menu entries. Combined with
`savestate_auto_save` + `savestate_auto_load` and Menu Toggle bound to the menu button,
that gives a stripped Quick Menu plus resume-where-you-left-off.

**Fork RetroArch.** GPLv3 with a working Gradle Android build. Adding a hotkey that fires
an Android broadcast intent is small — one new enum in the hotkey list, one JNI call in the
Android input path. The cost isn't the code, it's rebasing on upstream forever and
distributing your own APK. Reasonable for a shipped product (handheld vendors do exactly
this), overkill for a personal launcher.

**Own frontend.** LibretroDroid is a C++ libretro frontend published as a Gradle
dependency; Lemuroid is the open-source app built on it, and Emulair is a fork that
redesigned exactly this pause-menu layer. Call `retro_serialize`/`retro_unserialize`
directly, own the whole input pipeline, zero special permissions. Cost: core coverage and
RetroArch's long tail of shaders, overrides, and obscure cores.

---

## 11. Original open questions — all answered

| Question | Answer |
|---|---|
| Does the Android build accept a display-nothing AI response? | Yes — `{}` hits the "Invalid JSON body" path: logged, dropped, nothing drawn (§5) |
| …and does the game stay paused? | Moot — the design pauses via focus, not via the AI call (§6.3) |
| Is the AI Service path compiled into the Play Store build? | Yes (verified, 1.22.2) |
| Does focus change disturb immersive mode on the device? | Not observed; kept as a watch item (§6.3) |
| Usable menu button — analog possible? | Yes — button 4 (Back) via `input_ai_service_btn`, one of five choices on the options screen; analog would use `input_ai_service_axis` (§5) |
| Is NCI honoured reliably, including while the overlay is up? | Yes, with the idle-gate rules of §7.1 |
| Is relaunch-with-new-content reliable? | Works on the installed build; config changes still need a RetroArch restart (§4) |
| Can the overlay open RetroArch's own menu? | Yes — `MENU_TOGGLE` is honoured while idle, so Settings hides and sends with no wait between (§7.1, §7.2). Not the other way round: the trigger hotkey is dead while that menu is up |

---

## 12. Next steps

- Per-game config generation (the §7.2 "recommended split").
- Check after a launch that RetroArch loaded the launcher's config. RetroArch listens on
  the NCI port only when it did, so a `GET_STATUS` sent once the game is in front, with no
  reply within a few seconds, means it started on its own settings: no in-game menu, and
  saves and states outside the launcher's folder. The overlay could then say so over the
  game. It catches every cause at once: a folder RetroArch cannot reach (§8), a RetroArch
  too old for the config, a key the user overrode. Mind §7.3: no reply comes while the
  overlay holds focus or RetroArch is in the background, so ask only while the game is in
  front, with a socket per try and a receive timeout.
- Menu text fades out its last letter or two although it fits, on the emulator
  `Pixel_4_API_34` (Android 14, arm64) with a `wm size` override of 1240x1080: "Recently
  Played", "Games", "Apps" and "Read Me" on home, every Options row, console names in the
  Consoles catalogue (the highlighted pill too), and the overlay's rows. Table and message
  screens there also draw in a narrow column, cutting off values such as Setup's Folder
  path. Find out whether the Retroid shows any of it, then why `MenuText`'s overflow clip
  or fade fires.
