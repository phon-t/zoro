import AppIntents
import Foundation

/// Exposes Zoro Companion to Apple Shortcuts & Siri via App Intents (zero private APIs).
struct AskZoroIntent: AppIntent {
    static var title: LocalizedStringResource = "Ask Zoro"
    static var description = IntentDescription("Send an instruction to Zoro Companion (instant command or AI chat).")
    static var openAppWhenRun: Bool = false

    @Parameter(title: "Instruction")
    var instruction: String

    func perform() async throws -> some IntentResult & ProvidesDialog {
        // Uses the shared Rust core instant command parser directly via UniFFI!
        if let instant = tryInstantCommand(input: instruction) {
            switch instant.safety {
            case .allow:
                return .result(dialog: IntentDialog(stringLiteral: instant.humanSummary))
            case .requireConfirmation(_, let summary, let exactTarget, _):
                return .result(dialog: IntentDialog("Please confirm in Zoro first: \(summary) (\(exactTarget))"))
            case .blockedByTaskDeny(_, let reason):
                return .result(dialog: IntentDialog(stringLiteral: reason))
            case .handToUser(_, let message):
                return .result(dialog: IntentDialog(stringLiteral: message))
            }
        }
        return .result(dialog: IntentDialog("Opened in Zoro Companion — iOS apps cannot tap inside other apps, so Zoro can help via chat or Shortcuts."))
    }
}

struct ZoroShortcutsProvider: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: AskZoroIntent(),
            phrases: [
                "Ask \(.applicationName)",
                "Run a task with \(.applicationName)"
            ],
            shortTitle: "Ask Zoro",
            systemImageName: "sparkles"
        )
    }
}
