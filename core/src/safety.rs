use crate::types::*;
use std::collections::HashSet;

/// Per-task safety state tracking categories the user explicitly allowed or denied.
/// Deny cancels AND permanently locks that category for the remainder of the task.
#[derive(Debug, Clone, Default)]
pub struct TaskSafetyState {
    pub allowed_for_task: HashSet<SafetyCategory>,
    pub denied_for_task: HashSet<SafetyCategory>,
}

impl TaskSafetyState {
    pub fn record_choice(&mut self, category: SafetyCategory, choice: ConfirmChoice) {
        if category == SafetyCategory::Safe {
            return;
        }
        match choice {
            ConfirmChoice::AllowOnce => {}
            ConfirmChoice::AllowForTask => {
                if !self.denied_for_task.contains(&category) {
                    self.allowed_for_task.insert(category);
                }
            }
            ConfirmChoice::Deny => {
                self.allowed_for_task.remove(&category);
                self.denied_for_task.insert(category);
            }
        }
    }

    pub fn is_denied(&self, category: SafetyCategory) -> bool {
        self.denied_for_task.contains(&category)
    }

    pub fn is_allowed_for_task(&self, category: SafetyCategory) -> bool {
        self.allowed_for_task.contains(&category) && !self.denied_for_task.contains(&category)
    }
}

pub struct SafetyEngine;

impl SafetyEngine {
    /// Detects login walls, OTP prompts, CAPTCHAs, biometrics, or payment PIN screens
    /// from the visible screen UI tree. Zoro stops and hands control to the user.
    pub fn detect_handoff_screen(screen: &ScreenSnapshot) -> Option<(HandOffKind, String)> {
        let mut combined = String::new();
        combined.push_str(&screen.package_name.to_lowercase());
        combined.push(' ');
        combined.push_str(&screen.activity_name.to_lowercase());
        for node in &screen.nodes {
            combined.push(' ');
            combined.push_str(&node.text.to_lowercase());
            combined.push(' ');
            combined.push_str(&node.content_description.to_lowercase());
            combined.push(' ');
            combined.push_str(&node.view_id.to_lowercase());
        }

        if contains_any(
            &combined,
            &[
                "verify you are human",
                "i'm not a robot",
                "recaptcha",
                "hcaptcha",
                "captcha",
                "security check",
                "cloudflare turnstile",
            ],
        ) {
            return Some((
                HandOffKind::Captcha,
                "There's a verification challenge on screen. Please complete it, then tap resume."
                    .into(),
            ));
        }

        if contains_any(
            &combined,
            &[
                "enter upi pin",
                "upi pin",
                "enter your pin",
                "payment pin",
                "cvv",
                "card pin",
                "mpin",
            ],
        ) {
            return Some((
                HandOffKind::PaymentPin,
                "This screen asks for a payment PIN. Your turn — tap resume when done.".into(),
            ));
        }

        if contains_any(
            &combined,
            &[
                "fingerprint",
                "biometric",
                "face unlock",
                "touch sensor",
                "use screen lock",
                "verify your identity",
            ],
        ) {
            return Some((
                HandOffKind::Biometrics,
                "Biometric or device unlock is needed. Please unlock, then tap resume.".into(),
            ));
        }

        if contains_any(
            &combined,
            &[
                "enter otp",
                "one-time password",
                "verification code",
                "6-digit code",
                "2-step verification",
                "two-factor",
                "authenticator code",
            ],
        ) {
            return Some((
                HandOffKind::OtpVerification,
                "An OTP or verification code is required. Please enter it, then tap resume.".into(),
            ));
        }

        if contains_any(
            &combined,
            &[
                "enter password",
                "sign in to continue",
                "log in to continue",
                "forgot password",
                "create password",
            ],
        ) {
            return Some((
                HandOffKind::LoginWall,
                "You'll need to sign in here first. Tap resume once you're logged in.".into(),
            ));
        }

        None
    }

    /// Detects private/sensitive screens unrelated to the task so Zoro never reads them aloud
    /// or persists their text in logs.
    pub fn is_private_screen(screen: &ScreenSnapshot) -> bool {
        let pkg = screen.package_name.to_lowercase();
        let act = screen.activity_name.to_lowercase();
        contains_any(
            &pkg,
            &[
                "bank",
                "wallet",
                "keychain",
                "1password",
                "bitwarden",
                "keepass",
                "authenticator",
                "incognito",
                "health",
            ],
        ) || contains_any(&act, &["password", "payment", "biometric", "pin", "incognito"])
    }

    /// Classifies ANY action (including taps, text, shell commands, deep links, intents)
    /// with zero loopholes.
    pub fn classify_action(action: &AgentAction, context_hint: &str) -> (SafetyCategory, String, String) {
        match action {
            AgentAction::SendMessage {
                recipient, body, ..
            } => (
                SafetyCategory::SendMessageOrEmail,
                format!("Send message to {}", recipient),
                format!("To {}: \"{}\"", recipient, truncate(body, 80)),
            ),

            AgentAction::CallContact { recipient } => (
                SafetyCategory::SendMessageOrEmail,
                format!("Place a phone call to {}", recipient),
                format!("Call {}", recipient),
            ),

            AgentAction::ShellOrDeepLink { uri_or_command } => {
                let lower = uri_or_command.to_lowercase();
                if contains_any(
                    &lower,
                    &[
                        "rm ",
                        "rm -",
                        "factory",
                        "wipe",
                        "format",
                        "delete",
                        "pm clear",
                        "reset",
                    ],
                ) {
                    (
                        SafetyCategory::DeleteOrReset,
                        "Run destructive command or deep link".into(),
                        uri_or_command.clone(),
                    )
                } else if contains_any(&lower, &["pm uninstall", "uninstall", "disable-user", "settings put"]) {
                    (
                        SafetyCategory::UninstallOrSystem,
                        "Uninstall app or change system setting via command".into(),
                        uri_or_command.clone(),
                    )
                } else if contains_any(
                    &lower,
                    &["upi://", "pay://", "stripe", "checkout", "buy", "transfer", "pay?"],
                ) {
                    (
                        SafetyCategory::FinancialOrPurchase,
                        "Open payment or financial deep link".into(),
                        uri_or_command.clone(),
                    )
                } else if contains_any(&lower, &["sms:", "smsto:", "mailto:", "tel:", "whatsapp://send"]) {
                    (
                        SafetyCategory::SendMessageOrEmail,
                        "Send message, email, or call via deep link".into(),
                        uri_or_command.clone(),
                    )
                } else {
                    // Any arbitrary shell/deep-link route requires confirmation — no loopholes!
                    (
                        SafetyCategory::ShellOrDeepLink,
                        "Execute deep link or shell route".into(),
                        uri_or_command.clone(),
                    )
                }
            }

            AgentAction::OpenUrl { url } => {
                let lower = url.to_lowercase();
                if lower.starts_with("upi://")
                    || lower.starts_with("pay://")
                    || contains_any(&lower, &["/checkout", "/pay?", "confirm-order"])
                {
                    (
                        SafetyCategory::FinancialOrPurchase,
                        "Open payment or checkout link".into(),
                        url.clone(),
                    )
                } else if lower.starts_with("sms:")
                    || lower.starts_with("smsto:")
                    || lower.starts_with("mailto:")
                    || lower.starts_with("tel:")
                {
                    (
                        SafetyCategory::SendMessageOrEmail,
                        "Open communication link".into(),
                        url.clone(),
                    )
                } else if lower.starts_with("intent:") || lower.starts_with("file:") {
                    (
                        SafetyCategory::ShellOrDeepLink,
                        "Open system intent URI".into(),
                        url.clone(),
                    )
                } else {
                    (SafetyCategory::Safe, String::new(), url.clone())
                }
            }

            AgentAction::Tap { target_label, .. } | AgentAction::LongPress { target_label, .. } => {
                classify_ui_target(target_label, context_hint)
            }

            AgentAction::ToggleSetting { setting, .. } => {
                if matches!(setting, SystemToggleKind::AirplaneMode) {
                    (
                        SafetyCategory::UninstallOrSystem,
                        "Change airplane mode".into(),
                        "Airplane mode".into(),
                    )
                } else {
                    (SafetyCategory::Safe, String::new(), String::new())
                }
            }

            _ => (SafetyCategory::Safe, String::new(), String::new()),
        }
    }

    pub fn evaluate(
        action: &AgentAction,
        context_hint: &str,
        screen: Option<&ScreenSnapshot>,
        state: &TaskSafetyState,
    ) -> SafetyDecision {
        // 1. Check screen-level handoff gates first (Login, OTP, CAPTCHA, Biometrics, Payment PIN)
        if let Some(snap) = screen {
            if let Some((kind, message)) = Self::detect_handoff_screen(snap) {
                if !matches!(
                    action,
                    AgentAction::HandToUser { .. }
                        | AgentAction::AskUser { .. }
                        | AgentAction::Refuse { .. }
                ) {
                    return SafetyDecision::HandToUser { kind, message };
                }
            }
        }

        // 2. Classify action + target + shell/deep-link loopholes
        let (category, summary, exact_target) = Self::classify_action(action, context_hint);
        if category == SafetyCategory::Safe {
            return SafetyDecision::Allow;
        }

        // 3. Enforce per-task Deny lock
        if state.is_denied(category) {
            return SafetyDecision::BlockedByTaskDeny {
                category,
                reason: format!(
                    "Blocked because you denied \"{}\" for this task.",
                    category.human_label()
                ),
            };
        }

        // 4. Respect explicit Allow-for-task
        if state.is_allowed_for_task(category) {
            return SafetyDecision::Allow;
        }

        // 5. Require explicit user confirmation with exact target shown
        let risk_reason = match category {
            SafetyCategory::DeleteOrReset => "This permanently deletes data or resets settings.",
            SafetyCategory::FinancialOrPurchase => "This spends money or completes a purchase.",
            SafetyCategory::SendMessageOrEmail => {
                "This sends a message, email, or call to someone else."
            }
            SafetyCategory::PublicPost => "This publishes content publicly.",
            SafetyCategory::UninstallOrSystem => {
                "This uninstalls an app or changes a critical system state."
            }
            SafetyCategory::ShellOrDeepLink => {
                "This runs a command or deep link outside standard UI taps."
            }
            SafetyCategory::Safe => "",
        };

        SafetyDecision::RequireConfirmation {
            category,
            summary,
            exact_target,
            risk_reason: risk_reason.into(),
        }
    }
}

fn classify_ui_target(target_label: &str, context_hint: &str) -> (SafetyCategory, String, String) {
    let label_lower = target_label.trim().to_lowercase();
    let _ctx_lower = context_hint.to_lowercase();

    if contains_word_or_phrase(
        &label_lower,
        &[
            "factory reset",
            "erase all",
            "wipe data",
            "delete account",
            "delete permanently",
            "delete forever",
            "delete",
            "trash",
            "remove permanently",
            "clear all data",
            "format",
        ],
    ) {
        return (
            SafetyCategory::DeleteOrReset,
            format!("Tap \"{}\"", target_label),
            target_label.to_string(),
        );
    }

    if contains_word_or_phrase(
        &label_lower,
        &[
            "uninstall",
            "force stop",
            "revoke access",
            "deactivate",
            "disable app",
        ],
    ) {
        return (
            SafetyCategory::UninstallOrSystem,
            format!("Tap \"{}\"", target_label),
            target_label.to_string(),
        );
    }

    if contains_word_or_phrase(
        &label_lower,
        &[
            "pay now",
            "pay ",
            "buy now",
            "place order",
            "confirm order",
            "complete purchase",
            "purchase",
            "send money",
            "transfer",
            "checkout",
            "book ride",
            "confirm booking",
            "subscribe",
            "donate",
        ],
    ) || label_lower == "pay"
        || label_lower == "buy"
    {
        return (
            SafetyCategory::FinancialOrPurchase,
            format!("Tap \"{}\"", target_label),
            target_label.to_string(),
        );
    }

    if contains_word_or_phrase(
        &label_lower,
        &[
            "post",
            "publish",
            "tweet",
            "share publicly",
            "go live",
            "upload video",
        ],
    ) && !label_lower.contains("postal")
    {
        return (
            SafetyCategory::PublicPost,
            format!("Tap \"{}\"", target_label),
            target_label.to_string(),
        );
    }

    if contains_word_or_phrase(
        &label_lower,
        &[
            "send message",
            "send email",
            "send sms",
            "send reply",
            "send",
            "forward",
        ],
    ) && !label_lower.contains("sender")
    {
        return (
            SafetyCategory::SendMessageOrEmail,
            format!("Tap \"{}\"", target_label),
            target_label.to_string(),
        );
    }

    (SafetyCategory::Safe, String::new(), target_label.to_string())
}

fn contains_any(haystack: &str, needles: &[&str]) -> bool {
    needles.iter().any(|n| haystack.contains(n))
}

fn contains_word_or_phrase(haystack: &str, needles: &[&str]) -> bool {
    for needle in needles {
        if let Some(idx) = haystack.find(needle) {
            let before_ok = idx == 0
                || !haystack[..idx]
                    .chars()
                    .next_back()
                    .unwrap_or(' ')
                    .is_alphanumeric();
            let after_idx = idx + needle.len();
            let after_ok = after_idx == haystack.len()
                || needle.ends_with(' ')
                || !haystack[after_idx..]
                    .chars()
                    .next()
                    .unwrap_or(' ')
                    .is_alphanumeric();
            if before_ok && after_ok {
                return true;
            }
        }
    }
    false
}

fn truncate(s: &str, max_chars: usize) -> String {
    if s.chars().count() <= max_chars {
        s.to_string()
    } else {
        let mut out: String = s.chars().take(max_chars).collect();
        out.push('…');
        out
    }
}
