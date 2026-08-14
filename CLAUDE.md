# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this project is

MiniLauncher is an Android app (Kotlin + Jetpack Compose) that recreates a MinUI-style
handheld experience on top of stock Play Store RetroArch: a minimal launcher starts ROMs in
RetroArch, and one physical button mid-game opens a custom overlay menu (save/load/quit)
without ever showing RetroArch's own UI. Target device: Retroid handheld, Android 14,
RetroArch 1.22.2 (`com.retroarch.aarch64`). Currently a verified proof of concept with
hardcoded ROM/core paths.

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
- Single test class: `./gradlew :app:testDebugUnitTest --tests "com.example.minilauncher.ExampleUnitTest"`
- Instrumented tests (device required): `./gradlew connectedAndroidTest`

There is no emulator workflow — the app only makes sense against real RetroArch on a real
device (loopback HTTP/UDP, overlay windows, gamepad input). Verification is manual on the
Retroid over adb.

**Dev gotcha:** a running RetroArch keeps its already-loaded config. After changing
generated-config keys, restart it: `adb shell am force-stop com.retroarch.aarch64`.

## Architecture

One APK, three loosely coupled pieces (doc §2):

- **[MainActivity.kt](app/src/main/java/com/example/minilauncher/MainActivity.kt)** —
  launcher home screen, the GBA game list (scanned from the hardcoded `ROMS_DIR` folder)
  and the options screen; generates the RetroArch config file and fires the launch intent
  at `RetroActivityFuture`. Holds the prototype's hardcoded `ROMS_DIR` / `CORE_FILE`
  constants and the `requiredConfig` map of keys force-written on every launch. Screens are
  a `Screen` sealed interface swapped in one `mutableStateOf`.
- **[Options.kt](app/src/main/java/com/example/minilauncher/Options.kt)** — global options,
  each one Compose state *and* a SharedPreferences entry. The RetroArch package to launch
  lives here (`RETROARCH_BUILDS`: `com.retroarch` / `com.retroarch.ra32` /
  `com.retroarch.aarch64`, shown as Universal/AArch32/AArch64 and kept in sync with the
  manifest's `<queries>`), so it is no longer a constant.
- **[GameOverlayService.kt](app/src/main/java/com/example/minilauncher/GameOverlayService.kt)** —
  foreground service owning the overlay window (`TYPE_APPLICATION_OVERLAY`, added hidden at
  launch) and the trigger HTTP server. Open/close only flips window focusability and
  visibility.
- **[AiServiceHttpServer.kt](app/src/main/java/com/example/minilauncher/AiServiceHttpServer.kt)**
  (trigger in) + **[NciClient.kt](app/src/main/java/com/example/minilauncher/NciClient.kt)**
  (commands out) — the two loopback channels to RetroArch.

UI: [MenuScreen.kt](app/src/main/java/com/example/minilauncher/MenuScreen.kt) holds the
MinUI-style screen shape — `MenuScaffold` (title, body, footer) and, built on it,
`MenuScreen`, which serves *every* list screen: launcher home, game list and the in-game
overlay alike. It also owns the `HintBar`, where a one-letter button gets a circle and a
named one (SELECT) a pill. The scrolling body and `MenuEntry` live in
[MenuList.kt](app/src/main/java/com/example/minilauncher/MenuList.kt).
[OptionsMenu.kt](app/src/main/java/com/example/minilauncher/OptionsMenu.kt) is the odd one
out: it reuses `MenuScaffold` but fills it with a label/value table centred on the screen
and a help line for the focused option instead of a hint bar.

[MenuStyle.kt](app/src/main/java/com/example/minilauncher/MenuStyle.kt) is the design
system — there is no MaterialTheme in this app (no `compose-material*` dependency at all),
so it is plain objects: `MenuTextSize` (a scale derived from one base font size),
`MenuDimens`, `MenuColors`, and the primitives `MenuText`, `PillLabel`, `Modifier.pill`,
`Modifier.menuRowFocus`, `Modifier.menuClickable`. `MenuDimens.PillInsets` is applied in
exactly one place (`Modifier.pill`) and is what makes titles left-align with the rows
below them — do not inline it back. Sizes that genuinely depend on each other are written
as relations (the hint bar reuses the pill's insets; badge and clip-fade widths derive from
the font, so they track a non-default system font scale); `ScreenPadding`, `SectionGap` and
`RowGap` are deliberately *not* derived — they only look like multiples of the others.

No composable paints a screen background. The launcher gets black from the activity's
`android:windowBackground` (res/values/themes.xml) and the overlay gets its scrim from the
root view in `GameOverlayService.ensureOverlayView()` — it must stay on that root, because
that is the view `show()`/`hide()` toggle, and on the ComposeView the dim would linger over
the running game. The title pill is drawn unconditionally: invisible against the launcher's
black, legible against a game.

Navigation is Compose's stock focus traversal, not a custom selection model: rows are
focusable, the focused row is the highlighted one, and gamepad buttons arrive via
Android's fallback keymap (BUTTON_A → DPAD_CENTER → `clickable`, BUTTON_B → BACK). BACK is
consumed by a `BackHandler` in MainActivity; the overlay window has no activity
back-dispatch, so GameOverlayService intercepts B/BACK itself and lets every other key
flow to the focus system.

Two keys sit outside that model. SELECT has no fallback mapping and can be pressed with
nothing focused, so `MainActivity.dispatchKeyEvent` takes it directly (opens the options
screen from home; consumed everywhere else). D-pad left/right on an option row are
consumed by the row itself to step through the option's values — otherwise the focus
search would wander sideways out of the row.

Focus consequences worth knowing before "fixing" them: a window gaining focus auto-focuses
the first row (launcher at start, overlay on open — the latter reproduces MinUI's "reopen
on Resume"), but moving to a sub-screen *within* a focused window leaves nothing focused,
so the first D-pad press only establishes focus. The first press after entering touch mode
is likewise swallowed. No wrap-around at list ends. All accepted as stock behaviour.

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
   visible RetroArch is idle and only `QUIT` and argument-taking forms
   (`SAVE_STATE_SLOT <n>`, `LOAD_STATE_SLOT <n>`, …) get through; hotkey-injected forms
   (`PAUSE_TOGGLE`, argument-less `SAVE_STATE`, …) are dropped (doc §7.1).
5. Close: hide the overlay, send nothing — focus returns, game resumes.

### Invariants to preserve

- Both ports are deliberately non-default (NCI 53715, AI service 53716) so a stock
  RetroArch instance is never triggered or commanded accidentally. The generated config
  derives from `NciClient.PORT` and `GameOverlayService.AI_SERVICE_PORT` — never let
  config and code drift apart.
- The generated config lives in launcher-owned shared storage
  (`<shared-storage>/MiniLauncher/retroarch.cfg`); the user's own RetroArch config is never
  touched. `config_save_on_exit = false` is required or RetroArch clobbers our keys on
  exit (doc §8).
- The HTTP server binds loopback only; keep it that way.
- The overlay window's root view must stay **non-focusable**. It fills the window, so if it
  takes the view focus a D-pad focus search finds no candidate below it and focus never
  enters the menu — the overlay renders but ignores the D-pad (doc §6.2).
- The AI Service hook is a side door, not an API — when bumping the supported RetroArch
  version, re-verify the findings in doc §5–§7.
- `input_menu_toggle_gamepad_combo` in the generated config is a debug escape hatch into
  RetroArch's real menu; it must be removed for release.
