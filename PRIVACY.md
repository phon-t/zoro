# Zoro Privacy Policy

Effective date: 2026-12-29

Zoro is designed to keep your personal data under your direct control.

## What stays on your device
- **API keys:** Stored exclusively in hardware-backed Android Keystore (`EncryptedSharedPreferences`) on Android and iOS Keychain (`kSecAttrAccessibleWhenUnlockedThisDeviceOnly`) on iOS. Keys are never written to plain preferences, crash logs, screenshots, or diagnostic exports.
- **Memory notes & task history:** Stored locally in the app's private storage directory. You can view, edit, or delete individual items or clear all local data at any time in **Settings → Privacy**.
- **Diagnostics & crash breadcrumbs:** Stored locally in a 100-entry ring buffer with automatic secret redaction (`sk-*`, `AIza*`, `Bearer *`, `api_key=*`). Nothing is uploaded automatically; diagnostics leave your device only when you tap **Export redacted logs** and choose where to share them.
- **Analytics:** Disabled by default (zero third-party telemetry SDKs).

## What leaves your device (and when)
- **Offline instant commands:** Nothing leaves your device. Instant commands (`open YouTube`, `set timer`, `flashlight on`, etc.) run 100% locally with no API key.
- **AI-planned tasks:** When you ask Zoro to run a multi-step task with an AI provider you configured, Zoro sends your task instruction, compact accessibility UI-tree labels, and — only when vision is enabled and needed during that task — a downscaled JPEG frame of the current screen **directly** to the provider endpoint you configured (OpenAI, Anthropic, Gemini, OpenRouter, or your Custom URL).
- **Private screens:** Zoro detects password/banking/PIN/biometric screens, redacts their UI tree, omits screenshots, and pauses to hand control back to you.

## Permissions explained
- **Accessibility Service (Android):** Used solely to read UI elements and dispatch taps, swipes, typing, and global navigation actions when you explicitly trigger a task.
- **Draw Over Other Apps (Android):** Used to display the floating Zoro chicken icon, expandable chat bar, Stop pill, and temporary tap-target annotations.
- **MediaProjection / Screen Capture (Android, optional):** Captures downscaled frames only during active vision tasks; frames are never persisted to disk.
- **Microphone (optional):** Used only during active push-to-talk or long-press voice capture.
