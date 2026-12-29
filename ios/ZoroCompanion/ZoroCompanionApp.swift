import SwiftUI
import AVFoundation

@main
struct ZoroCompanionApp: App {
    var body: some Scene {
        WindowGroup {
            CompanionRootView()
        }
    }
}

struct CompanionMessage: Identifiable {
    let id = UUID()
    let isUser: Bool
    let text: String
    let badge: String?
}

/// Honest iOS Companion shell: chat, voice, Shortcuts/App Intents, replay viewer, shared Rust core & design system.
/// Never claims iOS cross-app UI tapping or overlays.
struct CompanionRootView: View {
    @Environment(\.colorScheme) private var scheme
    @AppStorage("zoro_accent") private var accentRaw = ZoroAccent.sky.rawValue
    @AppStorage("zoro_provider") private var activeProviderId = "openai"
    @AppStorage("zoro_spoken_replies") private var spokenReplies = false

    @State private var messages: [CompanionMessage] = []
    @State private var draft = ""
    @State private var pose: ZoroMascotPose = .idle
    @State private var showSettings = false
    @State private var showReplays = false
    @State private var engine: ZoroEngine? = {
        let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("zoro_core").path
        return try? ZoroEngine(dataDir: dir)
    }()

    private let synthesizer = AVSpeechSynthesizer()

    var body: some View {
        let accent = ZoroAccent(rawValue: accentRaw) ?? .sky
        let palette = ZoroPalette(isDark: scheme == .dark, accent: accent)

        NavigationStack {
            ZStack {
                palette.canvas.ignoresSafeArea()

                VStack(spacing: 0) {
                    // Honest iOS Companion banner
                    HStack(spacing: 8) {
                        Image(systemName: "info.circle")
                            .foregroundStyle(palette.accentColor)
                        Text("iOS Companion — chat, voice, Shortcuts & replay viewing. Full cross-app control runs on Android.")
                            .font(.caption)
                            .foregroundStyle(palette.inkSecondary)
                        Spacer()
                    }
                    .padding(.horizontal, 18)
                    .padding(.vertical, 10)
                    .background(palette.surfaceMuted)

                    ScrollView {
                        VStack(spacing: 16) {
                            if messages.isEmpty {
                                VStack(spacing: 14) {
                                    ZoroMascotView(pose: pose, size: 108)
                                        .padding(.top, 28)
                                    Text("All clear.")
                                        .font(.system(size: 32, design: .serif))
                                        .foregroundStyle(palette.inkPrimary)
                                    Text("Ask Zoro, trigger Apple Shortcuts, or review Android task replays.")
                                        .font(.subheadline)
                                        .multilineTextAlignment(.center)
                                        .foregroundStyle(palette.inkSecondary)
                                        .padding(.horizontal, 24)
                                }
                            } else {
                                ForEach(messages) { msg in
                                    HStack {
                                        if msg.isUser { Spacer() }
                                        VStack(alignment: .leading, spacing: 4) {
                                            if let badge = msg.badge {
                                                Text(badge)
                                                    .font(.system(.caption2, design: .monospaced))
                                                    .foregroundStyle(palette.accentColor)
                                            }
                                            Text(msg.text)
                                                .font(.body)
                                                .foregroundStyle(msg.isUser ? palette.canvas : palette.inkPrimary)
                                        }
                                        .padding(14)
                                        .background(msg.isUser ? palette.inkPrimary : palette.surface)
                                        .clipShape(RoundedRectangle(cornerRadius: 20))
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 20)
                                                .stroke(msg.isUser ? Color.clear : palette.borderSubtle, lineWidth: 1)
                                        )
                                        if !msg.isUser { Spacer() }
                                    }
                                }
                            }
                        }
                        .padding(18)
                    }

                    // Input bar
                    HStack(spacing: 10) {
                        TextField("Ask Zoro…", text: $draft)
                            .textFieldStyle(.plain)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 12)
                        Button(action: sendDraft) {
                            Image(systemName: "arrow.up.circle.fill")
                                .font(.title2)
                                .foregroundStyle(palette.accentColor)
                                .frame(minWidth: 48, minHeight: 48)
                        }
                        .accessibilityLabel("Send")
                    }
                    .background(palette.surface)
                    .clipShape(Capsule())
                    .overlay(Capsule().stroke(palette.borderStrong, lineWidth: 1.4))
                    .padding(16)
                }
            }
            .navigationTitle("Zoro")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(action: { showReplays = true }) {
                        Image(systemName: "play.rectangle")
                    }
                    .accessibilityLabel("Task replays")
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button(action: { showSettings = true }) {
                        Image(systemName: "gearshape")
                    }
                    .accessibilityLabel("Settings")
                }
            }
            .sheet(isPresented: $showSettings) {
                CompanionSettingsSheet(accentRaw: $accentRaw, activeProviderId: $activeProviderId, spokenReplies: $spokenReplies)
            }
            .sheet(isPresented: $showReplays) {
                ReplayViewerSheet(tasks: (try? engine?.listTaskHistory()) ?? [])
            }
        }
    }

    private func sendDraft() {
        let instruction = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !instruction.isEmpty else { return }
        draft = ""
        messages.append(CompanionMessage(isUser: true, text: instruction, badge: nil))
        pose = .thinking

        // 1. Offline instant command parser via shared Rust core
        if let instant = tryInstantCommand(input: instruction) {
            let reply: String
            switch instant.safety {
            case .allow:
                reply = instant.humanSummary
                pose = .happy
            case .requireConfirmation(_, let summary, let exactTarget, _):
                reply = "Confirmation required before \(summary): \(exactTarget)."
                pose = .idle
            case .blockedByTaskDeny(_, let reason):
                reply = reason
                pose = .sorry
            case .handToUser(_, let message):
                reply = message
                pose = .idle
            }
            appendReply(reply, badge: "INSTANT · OFFLINE")
            return
        }

        // 2. Call configured provider via shared Rust core off main thread
        let key = KeychainSecretStore.shared.getApiKey(forProvider: activeProviderId)
        guard !key.isEmpty, let eng = engine else {
            pose = .idle
            appendReply("Add a provider API key in Settings for AI chat, or use offline instant commands & Shortcuts.", badge: nil)
            return
        }
        let presets = defaultProviderPresets()
        let ordered = presets.sorted { ($0.id == activeProviderId ? 0 : 1) < ($1.id == activeProviderId ? 0 : 1) }
        let keys = ordered.map { KeychainSecretStore.shared.getApiKey(forProvider: $0.id) }

        Task.detached {
            eng.startTask(instruction: instruction)
            let result = try? eng.stepActiveTask(providers: ordered, apiKeys: keys, screen: nil, useMemory: true)
            await MainActor.run {
                if let turn = result {
                    pose = .happy
                    appendReply(turn.statusLine, badge: turn.answeredBy)
                } else {
                    pose = .sorry
                    appendReply("Provider didn't answer in time. Check your key or switch provider in Settings.", badge: "RETRY")
                }
            }
        }
    }

    private func appendReply(_ text: String, badge: String?) {
        messages.append(CompanionMessage(isUser: false, text: text, badge: badge))
        if spokenReplies {
            let utterance = AVSpeechUtterance(string: text)
            synthesizer.speak(utterance)
        }
    }
}

struct CompanionSettingsSheet: View {
    @Binding var accentRaw: String
    @Binding var activeProviderId: String
    @Binding var spokenReplies: Bool
    @State private var keyInput = ""
    @State private var saved = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section("Provider & Keychain") {
                    Picker("Active provider", selection: $activeProviderId) {
                        Text("OpenAI").tag("openai")
                        Text("Anthropic").tag("anthropic")
                        Text("Gemini").tag("gemini")
                        Text("OpenRouter").tag("openrouter")
                        Text("Custom").tag("custom")
                    }
                    SecureField("API key (stored in Keychain)", text: $keyInput)
                    Button(saved ? "Saved to Keychain" : "Save Key") {
                        KeychainSecretStore.shared.saveApiKey(keyInput, forProvider: activeProviderId)
                        keyInput = ""
                        saved = true
                    }
                    .disabled(keyInput.isEmpty)
                }
                Section("Appearance") {
                    Picker("Single accent", selection: $accentRaw) {
                        ForEach(ZoroAccent.allCases) { accent in
                            Text(accent.rawValue).tag(accent.rawValue)
                        }
                    }
                }
                Section("Voice") {
                    Toggle("Spoken replies", isOn: $spokenReplies)
                }
                Section("Platform honesty") {
                    Text("iOS does not allow apps to tap or float overlays over other apps. Zoro Companion shares the Rust core for chat, voice, Shortcuts/App Intents, Share Sheet, widgets, and viewing task replays.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Settings")
            .toolbar { Button("Done") { dismiss() } }
        }
    }
}

struct ReplayViewerSheet: View {
    let tasks: [TaskRecord]
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Group {
                if tasks.isEmpty {
                    VStack(spacing: 14) {
                        ZoroMascotView(pose: .sleeping, size: 96)
                        Text("No replays yet.")
                            .font(.system(size: 24, design: .serif))
                        Text("Shared or synced task replays appear here.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                } else {
                    List(tasks, id: \.id) { task in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(task.instruction).font(.headline)
                            Text(task.finalSummary).font(.subheadline).foregroundStyle(.secondary)
                            ForEach(task.steps, id: \.index) { st in
                                Text("\(st.index). \(st.summary) — \(st.evidence)")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
            .navigationTitle("Task Replays")
            .toolbar { Button("Done") { dismiss() } }
        }
    }
}
