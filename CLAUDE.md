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
  launcher home screen; generates the RetroArch config file and fires the launch intent at
  `RetroActivityFuture`. Holds the prototype's hardcoded `ROM_PATH` / `CORE_FILE` constants
  and the `requiredConfig` map of keys force-written on every launch.
- **[GameOverlayService.kt](app/src/main/java/com/example/minilauncher/GameOverlayService.kt)** —
  foreground service owning the overlay window (`TYPE_APPLICATION_OVERLAY`, added hidden at
  launch) and the trigger HTTP server. Open/close only flips window focusability and
  visibility.
- **[AiServiceHttpServer.kt](app/src/main/java/com/example/minilauncher/AiServiceHttpServer.kt)**
  (trigger in) + **[NciClient.kt](app/src/main/java/com/example/minilauncher/NciClient.kt)**
  (commands out) — the two loopback channels to RetroArch.

UI: [MainMenu.kt](app/src/main/java/com/example/minilauncher/MainMenu.kt) and
[OverlayMenu.kt](app/src/main/java/com/example/minilauncher/OverlayMenu.kt) are MinUI-style
Compose screens sharing [MenuSelection.kt](app/src/main/java/com/example/minilauncher/MenuSelection.kt),
a D-pad-driven selection model — hosts feed raw window KeyEvents into it before the view
tree sees them.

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
- The AI Service hook is a side door, not an API — when bumping the supported RetroArch
  version, re-verify the findings in doc §5–§7.
- `input_menu_toggle_gamepad_combo` in the generated config is a debug escape hatch into
  RetroArch's real menu; it must be removed for release.
