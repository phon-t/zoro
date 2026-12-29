<p align="center">
  <img src="design/mascot/zoro_icon_48.svg" width="140" alt="Zoro, the chicken mascot" />
</p>

<h1 align="center">Zoro</h1>

<p align="center">
  <strong>A calm little chicken who can use your phone for you.</strong><br/>
  Natural instructions in, verified actions out — with you in control of anything risky.
</p>

<p align="center">
  Rust core · Kotlin + Jetpack Compose (Android) · Swift + SwiftUI (iOS companion) · UniFFI
</p>

---

## What is Zoro?

Zoro is a SkyDive-style AI computer-use agent for phones. Tell it
*"open YouTube and play lofi"*, *"message Mom I'm late"*, or *"find that
screenshot from yesterday"* — Zoro looks at the screen, plans the steps,
taps/types/swipes across apps, **verifies the result before claiming
done**, and reports back in one short human sentence.

A small floating chicken lives over your other apps:

| Gesture | What happens |
|---|---|
| **Tap** | Chat bar opens — type or speak an instruction |
| **Double tap** | Opens the full Zoro app |
| **Long press** | Voice input |
| **Drag** | Move it; it snaps to the edge and remembers where |

## Honest platform reality

| Capability | Android | iOS |
|---|---|---|
| Cross-app taps, typing, UI-tree reading | ✅ AccessibilityService | ❌ iOS forbids it |
| Floating chicken over other apps | ✅ Overlay | ❌ iOS forbids it |
| Screen capture for vision | ✅ MediaProjection | Replay viewing only |
| Offline instant commands, no API key | ✅ | ✅ via App Intents |
| Shortcuts, Share Sheet, Live Activities | Intents | ✅ |
| Shared Rust core (planner, safety, memory) | ✅ | ✅ |

Android is the full-control platform. iOS is an honest companion —
Zoro never claims iOS cross-app automation.

## It knows when *not* to act

- **Confirm first:** delete, send message/email, pay, purchase, post
  publicly, uninstall, factory reset — always shown with the exact
  target, with **Allow / Allow for this task / Deny**. Deny cancels and
  locks that category for the rest of the task. Shell and deep-link
  routes get the same classification — no loopholes.
- **Hand back to you:** login walls, OTP, CAPTCHA, biometrics, payment
  PINs pause Zoro and return control.
- **Ask when ambiguous:** two similar contacts or an unclear amount
  gets one short question with tappable options.
- **You're driving:** touch the screen mid-task and Zoro pauses.
- **Never fake done:** post-action screenshot/UI-tree verification;
  if nothing changed, it retries once with crop/zoom grounding, then
  asks — it does not claim success without evidence.
- **Never die silently:** unclean-exit detection with redacted crash
  breadcrumbs on next launch.

## Instant commands (offline, no key, <1s)

Open apps and URLs, search, call/message, timers, alarms, reminders,
flashlight, volume, brightness, screenshot, home/back/recents, type
dictated text — parsed locally in Rust, zero network.

## Bring your own provider

OpenAI, Anthropic, Gemini, OpenRouter, or any custom OpenAI-compatible
endpoint (base URL + API key + model, vision toggle). Keys live in
Android Keystore / iOS Keychain only — never in logs or exports.
Provider fallback chain on 429/timeout, streaming status, and a stall
guard that surfaces errors instead of sitting silently.

## Design

Minimal-anime, ink-and-washi: bold black linework, flat color, lots of
negative space, one accent at a time (Sky Wash, Lantern Amber, Sakura
Wash), serif display + clean sans, hand-drawn mascot poses for idle,
thinking, happy, sorry, and sleeping. No gradient banners. Dark mode
is deep ink with a warm lantern glow.

<p align="center">
  <img src="design/mascot/zoro_idle.svg" width="90" alt="Zoro idle" />
  <img src="design/mascot/zoro_thinking.svg" width="90" alt="Zoro thinking" />
  <img src="design/mascot/zoro_happy.svg" width="90" alt="Zoro happy" />
  <img src="design/mascot/zoro_sorry.svg" width="90" alt="Zoro sorry" />
  <img src="design/mascot/zoro_sleeping.svg" width="90" alt="Zoro sleeping" />
</p>

## Repository layout

```
core/      Shared Rust crate (zoro_core): agent loop, safety classifier,
           instant commands, grounding/verification, provider clients,
           memory, crash breadcrumbs, UniFFI bindings
android/   Kotlin + Jetpack Compose: onboarding, Home, Task view,
           Settings, History, AccessibilityService, overlay chicken
ios/       SwiftUI companion: App Intents, Share Extension, Live Activity
design/    Design tokens + original Zoro chicken mascot SVGs
docs/      Play Store accessibility disclosure copy
scripts/   Reproducible Rust → UniFFI → Android .so build
```

## Build

```bash
# Rust core tests
cd core && cargo test

# UniFFI bindings + Android native libraries
# (needs Rust Android targets + Android NDK under $ANDROID_HOME/ndk/)
./scripts/build_rust_bindings.sh

# Android unit tests + APK
cd android && gradle testDebugUnitTest assembleDebug
# → android/app/build/outputs/apk/debug/app-debug.apk

# iOS companion (macOS + Xcode + XcodeGen)
cd ios && xcodegen generate
xcodebuild -scheme ZoroCompanion -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

## Download

Grab the latest APK from
[Releases](https://github.com/phon-t/zoro/releases) and install it on
Android (allow install from your browser/files app when prompted).
First launch walks you through permissions in plain language —
Accessibility, overlay, and optional screen capture/microphone — and
instant commands work before you add any API key.

## Privacy

Screenshot frames go only to the provider **you** configured, only
during tasks you started. No analytics by default. Memory and history
are local and deletable. See [PRIVACY.md](PRIVACY.md).

## Status

v0.1.3 — first public release. Core safety/instant/provider logic is
unit-tested; real-device task success (accessibility across OEM skins,
overlay behaviour, vision grounding) is still being proven on hardware.
Reports with device model + Android version are gold.

## License

MIT
