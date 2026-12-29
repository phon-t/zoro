# Changelog

Versioning follows `major.minor.patch` with patch increments (minor bumps after `x.y.9`).

## [0.1.3] - 2026-12-29

### Added
- First public release: public repository, mascot README, MIT license.
- Generic custom-provider examples only.

## [0.1.0] - 2026-12-29

### Added
- **Shared Rust Core (`zoro_core`):**
  - Offline instant-command parser (<1ms, zero API key): app launch, URLs/web search, dial/message, timers/alarms/reminders, toggles, volume/brightness, navigation, screenshots, dictated text.
  - Zero-loophole SafetyEngine covering delete/reset, financial/purchase, send message/email, public post, uninstall/system, and shell/deep-link routes, with per-task Deny locking and automatic Login/OTP/CAPTCHA/Biometrics/PIN handoffs.
  - UI-tree-first grounding, vision fallback detection, crop/zoom retry once on miss, and post-action verification diffing.
  - BYOK provider client (`OpenAI`, `Anthropic`, `Gemini`, `OpenRouter`, `Custom`) with vision toggle, 429/timeout fallback chain, 15s stall guard, and model-name-free status sanitization.
  - Local memory notes, task history, unclean-exit crash breadcrumb detection, and regex secret redaction.
  - UniFFI 0.28 bindings for Kotlin (`arm64-v8a` + `x86_64`) and Swift.
- **Android Shell (`android/`):**
  - Custom minimal-anime Washi Light & Ink Night Dark design system with 3 flat single-accent themes (`Sky Wash`, `Lantern Amber`, `Sakura Wash`) and original animated Zoro chicken mascot in 5 poses.
  - 5-page swipeable onboarding with live safety confirmation demo, plain-language permission deep-links, BYOK setup, and first-task launcher.
  - Chat-first Home, collapsible Task view with thumbnails & inline safety confirm/handoff, focused persistent Settings (DataStore + Keystore), and replayable History.
  - `ZoroAccessibilityService`, `ScreenCaptureManager`, `ActionExecutor`, `VoiceInputManager`, and `ZoroOverlayService` (floating chicken icon with single/double/long-press, drag-and-snap, progress ring, Stop pill, and 24s auto-expiring annotations).
- **iOS Companion (`ios/`):**
  - Honest SwiftUI companion app sharing `zoro_core.swift`, Keychain key storage, App Intents / Shortcuts, Share Extension, and WidgetKit Live Activity.
