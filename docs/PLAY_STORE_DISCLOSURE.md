# Google Play AccessibilityService Prominent Disclosure & Listing Copy

## In-App Prominent Disclosure (shown before deep-linking to Android Accessibility Settings)
> **Why Zoro asks for Accessibility access**
>
> Zoro is a user-initiated phone automation assistant. When you ask Zoro to complete a task (for example, opening an app, searching for a video, or filling a field), Zoro uses Android's `AccessibilityService` API to:
> 1. Inspect the visible UI elements and coordinates on screen so it can tap accurately.
> 2. Perform taps, swipes, text entry, and system navigation actions (`Back`, `Home`, `Recents`) on your behalf.
> 3. Detect when you touch the screen so Zoro immediately pauses and hands control back to you.
>
> **Your safeguards:**
> - Zoro only acts while a task you started is running and shows a live Stop button at all times.
> - Destructive actions (deleting data, uninstalling apps, paying/purchasing, sending messages/emails, posting publicly) always pause for your explicit confirmation first.
> - Zoro does not collect or sell your screen data. UI labels and optional vision frames are sent only to the AI provider endpoint you configure during an active task.

## Play Store Listing Summary (Honest Copy)
- **What Zoro does:** Lets you instruct your Android phone in natural language — offline instant commands work without any API key, and BYOK AI providers power multi-step cross-app tasks with post-action screen verification and mandatory confirmation before destructive actions.
- **Accessibility API Declaration:** `IsAccessibilityTool = false` (agent automation assistant; prominent in-app disclosure + explicit opt-in consent presented prior to launching system Accessibility settings, with graceful degradation to intent-based instant commands if declined).
