use crate::safety::{SafetyEngine, TaskSafetyState};
use crate::types::*;
use regex::Regex;
use std::sync::OnceLock;

/// Fast offline instant-command parser (<1ms, zero API key required).
/// Handles app launches, URLs/web search, calls/messages, timers/alarms/reminders,
/// system toggles, volume/brightness, navigation, screenshots, and dictated typing.
pub fn parse_instant_command(input: &str) -> Option<InstantCommandResult> {
    let trimmed = input.trim();
    if trimmed.is_empty() {
        return None;
    }
    let lower = trimmed.to_lowercase();

    // Multi-step instructions like "open youtube and play lofi" should go to the LLM planner,
    // NOT be prematurely swallowed by single-step "open app".
    if looks_multi_step(&lower) {
        return None;
    }

    let action_and_summary: Option<(AgentAction, String)> = parse_navigation(&lower)
        .or_else(|| parse_screenshot(&lower))
        .or_else(|| parse_dictation(&trimmed, &lower))
        .or_else(|| parse_timer(&trimmed, &lower))
        .or_else(|| parse_alarm(&trimmed, &lower))
        .or_else(|| parse_reminder(&trimmed, &lower))
        .or_else(|| parse_system_toggle(&lower))
        .or_else(|| parse_media_control(&lower))
        .or_else(|| parse_call(&trimmed, &lower))
        .or_else(|| parse_message(&trimmed, &lower))
        .or_else(|| parse_url(&trimmed, &lower))
        .or_else(|| parse_search(&trimmed, &lower))
        .or_else(|| parse_open_app(&trimmed, &lower));

    let (action, human_summary) = action_and_summary?;
    let safety_state = TaskSafetyState::default();
    let safety = SafetyEngine::evaluate(&action, trimmed, None, &safety_state);

    Some(InstantCommandResult {
        action,
        human_summary,
        safety,
    })
}

fn looks_multi_step(lower: &str) -> bool {
    // Allow "remind me to ... and ..." or "message mom ..." or "type ..."
    if lower.starts_with("type ")
        || lower.starts_with("dictate ")
        || lower.starts_with("message ")
        || lower.starts_with("text ")
        || lower.starts_with("send a message")
        || lower.starts_with("remind me")
        || lower.starts_with("search ")
        || lower.starts_with("google ")
    {
        return false;
    }
    lower.contains(" and then ")
        || lower.contains(" then ")
        || (lower.starts_with("open ") && lower.contains(" and "))
        || (lower.starts_with("launch ") && lower.contains(" and "))
}

fn parse_navigation(lower: &str) -> Option<(AgentAction, String)> {
    match lower {
        "go home" | "home" | "home screen" | "go to home" | "go to home screen" => Some((
            AgentAction::GlobalAction {
                kind: GlobalActionKind::Home,
            },
            "Going to the home screen.".into(),
        )),
        "go back" | "back" | "navigate back" => Some((
            AgentAction::GlobalAction {
                kind: GlobalActionKind::Back,
            },
            "Going back.".into(),
        )),
        "recents" | "recent apps" | "open recents" | "show recent apps" | "app switcher" => Some((
            AgentAction::GlobalAction {
                kind: GlobalActionKind::Recents,
            },
            "Opening recent apps.".into(),
        )),
        "open notifications" | "show notifications" | "notification shade" => Some((
            AgentAction::GlobalAction {
                kind: GlobalActionKind::Notifications,
            },
            "Opening notifications.".into(),
        )),
        "quick settings" | "open quick settings" => Some((
            AgentAction::GlobalAction {
                kind: GlobalActionKind::QuickSettings,
            },
            "Opening quick settings.".into(),
        )),
        _ => None,
    }
}

fn parse_screenshot(lower: &str) -> Option<(AgentAction, String)> {
    if matches!(
        lower,
        "screenshot" | "take screenshot" | "take a screenshot" | "capture screen" | "grab screenshot"
    ) {
        Some((
            AgentAction::GlobalAction {
                kind: GlobalActionKind::Screenshot,
            },
            "Taking a screenshot.".into(),
        ))
    } else {
        None
    }
}

fn parse_dictation(raw: &str, lower: &str) -> Option<(AgentAction, String)> {
    if matches!(lower, "backspace" | "delete last word" | "delete character") {
        let count = if lower.contains("word") { 6 } else { 1 };
        return Some((
            AgentAction::Backspace { count },
            "Deleting.".into(),
        ));
    }
    if matches!(lower, "clear text" | "clear field" | "clear box") {
        return Some((
            AgentAction::ClearField { target_node_id: None },
            "Clearing the text field.".into(),
        ));
    }
    if matches!(lower, "press enter" | "hit enter" | "submit" | "press search") {
        return Some((AgentAction::PressEnter, "Submitting.".into()));
    }
    for prefix in ["type ", "dictate ", "enter text ", "write "] {
        if lower.starts_with(prefix) {
            let text = raw[prefix.len()..].trim();
            if !text.is_empty() {
                return Some((
                    AgentAction::TypeText {
                        text: text.to_string(),
                        target_node_id: None,
                        clear_first: false,
                        submit: false,
                    },
                    format!("Typing \"{}\".", text),
                ));
            }
        }
    }
    None
}

fn parse_timer(raw: &str, lower: &str) -> Option<(AgentAction, String)> {
    static RE: OnceLock<Regex> = OnceLock::new();
    let re = RE.get_or_init(|| {
        Regex::new(r"(?i)^(?:set\s+(?:a\s+)?)?timer\s+(?:for\s+)?(\d+)\s*(seconds?|secs?|s|minutes?|mins?|m|hours?|hrs?|h)(?:\s+(?:for|called|named|labeled)?\s*(.+))?$").unwrap()
    });
    let caps = re.captures(raw)?;
    let amount: u32 = caps.get(1)?.as_str().parse().ok()?;
    let unit = caps.get(2)?.as_str().to_lowercase();
    let seconds = if unit.starts_with('h') {
        amount.saturating_mul(3600)
    } else if unit.starts_with('m') {
        amount.saturating_mul(60)
    } else {
        amount
    };
    if seconds == 0 {
        return None;
    }
    let label = caps
        .get(3)
        .map(|m| m.as_str().trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "Zoro Timer".to_string());
    let _ = lower;
    Some((
        AgentAction::SetTimer {
            seconds,
            label: label.clone(),
        },
        format!("Setting a {} second timer ({}).", seconds, label),
    ))
}

fn parse_alarm(raw: &str, _lower: &str) -> Option<(AgentAction, String)> {
    static RE: OnceLock<Regex> = OnceLock::new();
    let re = RE.get_or_init(|| {
        Regex::new(r"(?i)^(?:set\s+(?:an?\s+)?)?alarm\s+(?:for\s+)?(\d{1,2})(?::(\d{2}))?\s*(am|pm)?(?:\s+(.+))?$").unwrap()
    });
    let caps = re.captures(raw)?;
    let mut hour: u32 = caps.get(1)?.as_str().parse().ok()?;
    let minute: u32 = caps
        .get(2)
        .and_then(|m| m.as_str().parse().ok())
        .unwrap_or(0);
    if minute >= 60 {
        return None;
    }
    if let Some(meridiem) = caps.get(3) {
        let m = meridiem.as_str().to_lowercase();
        if m == "pm" && hour < 12 {
            hour += 12;
        } else if m == "am" && hour == 12 {
            hour = 0;
        }
    }
    if hour >= 24 {
        return None;
    }
    let label = caps
        .get(4)
        .map(|m| m.as_str().trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "Zoro Alarm".to_string());
    Some((
        AgentAction::SetAlarm {
            hour,
            minute,
            label: label.clone(),
        },
        format!("Setting an alarm for {:02}:{:02}.", hour, minute),
    ))
}

fn parse_reminder(raw: &str, lower: &str) -> Option<(AgentAction, String)> {
    for prefix in ["remind me to ", "set reminder ", "set a reminder to ", "reminder "] {
        if lower.starts_with(prefix) {
            let title = raw[prefix.len()..].trim();
            if !title.is_empty() {
                return Some((
                    AgentAction::SetReminder {
                        title: title.to_string(),
                        when_hint: None,
                    },
                    format!("Saving reminder: \"{}\".", title),
                ));
            }
        }
    }
    None
}

fn parse_system_toggle(lower: &str) -> Option<(AgentAction, String)> {
    let enable = if lower.contains("turn on")
        || lower.contains("enable")
        || lower.ends_with(" on")
        || lower.starts_with("on ")
    {
        Some(true)
    } else if lower.contains("turn off")
        || lower.contains("disable")
        || lower.ends_with(" off")
        || lower.starts_with("off ")
    {
        Some(false)
    } else if lower.starts_with("toggle ") {
        None
    } else {
        return None;
    };

    let setting = if lower.contains("wifi") || lower.contains("wi-fi") {
        SystemToggleKind::Wifi
    } else if lower.contains("bluetooth") {
        SystemToggleKind::Bluetooth
    } else if lower.contains("flashlight") || lower.contains("torch") {
        SystemToggleKind::Flashlight
    } else if lower.contains("airplane") || lower.contains("flight mode") {
        SystemToggleKind::AirplaneMode
    } else if lower.contains("do not disturb") || lower.contains("dnd") {
        SystemToggleKind::DoNotDisturb
    } else {
        return None;
    };

    let state_word = match enable {
        Some(true) => "on",
        Some(false) => "off",
        None => "toggle",
    };
    Some((
        AgentAction::ToggleSetting { setting, enable },
        format!("Updating setting ({}).", state_word),
    ))
}

fn parse_media_control(lower: &str) -> Option<(AgentAction, String)> {
    static BRIGHT_RE: OnceLock<Regex> = OnceLock::new();
    let bright_re = BRIGHT_RE.get_or_init(|| {
        Regex::new(r"(?i)(?:set\s+)?brightness\s+(?:to\s+)?(\d{1,3})\s*%?").unwrap()
    });
    if let Some(caps) = bright_re.captures(lower) {
        if let Ok(pct) = caps[1].parse::<u32>() {
            let clamped = pct.min(100);
            return Some((
                AgentAction::AdjustMedia {
                    kind: MediaControlKind::BrightnessSet,
                    percent: Some(clamped),
                },
                format!("Setting brightness to {}%.", clamped),
            ));
        }
    }

    if lower.contains("volume up") || lower.contains("louder") || lower.contains("increase volume") {
        return Some((
            AgentAction::AdjustMedia {
                kind: MediaControlKind::VolumeUp,
                percent: None,
            },
            "Turning volume up.".into(),
        ));
    }
    if lower.contains("volume down") || lower.contains("quieter") || lower.contains("decrease volume") || lower.contains("lower volume") {
        return Some((
            AgentAction::AdjustMedia {
                kind: MediaControlKind::VolumeDown,
                percent: None,
            },
            "Turning volume down.".into(),
        ));
    }
    if matches!(lower, "mute" | "mute volume" | "silence phone") {
        return Some((
            AgentAction::AdjustMedia {
                kind: MediaControlKind::Mute,
                percent: Some(0),
            },
            "Muting media volume.".into(),
        ));
    }
    if lower.contains("brightness up") || lower.contains("brighter") || lower.contains("increase brightness") {
        return Some((
            AgentAction::AdjustMedia {
                kind: MediaControlKind::BrightnessUp,
                percent: None,
            },
            "Increasing screen brightness.".into(),
        ));
    }
    if lower.contains("brightness down") || lower.contains("dimmer") || lower.contains("lower brightness") || lower.contains("decrease brightness") {
        return Some((
            AgentAction::AdjustMedia {
                kind: MediaControlKind::BrightnessDown,
                percent: None,
            },
            "Lowering screen brightness.".into(),
        ));
    }
    None
}

fn parse_call(raw: &str, lower: &str) -> Option<(AgentAction, String)> {
    for prefix in ["call ", "dial ", "phone "] {
        if lower.starts_with(prefix) {
            let recipient = raw[prefix.len()..].trim();
            if !recipient.is_empty() {
                return Some((
                    AgentAction::CallContact {
                        recipient: recipient.to_string(),
                    },
                    format!("Preparing to call {}.", recipient),
                ));
            }
        }
    }
    None
}

fn parse_message(raw: &str, lower: &str) -> Option<(AgentAction, String)> {
    for prefix in ["message ", "text ", "sms "] {
        if lower.starts_with(prefix) {
            let rest = raw[prefix.len()..].trim();
            let mut parts = rest.splitn(2, char::is_whitespace);
            let recipient = parts.next()?.trim();
            let body = parts.next().unwrap_or("").trim();
            if !recipient.is_empty() && !body.is_empty() {
                return Some((
                    AgentAction::SendMessage {
                        recipient: recipient.to_string(),
                        body: body.to_string(),
                        channel_hint: None,
                    },
                    format!("Ready to message {} — waiting for your confirmation.", recipient),
                ));
            }
        }
    }
    None
}

fn parse_url(raw: &str, lower: &str) -> Option<(AgentAction, String)> {
    let candidate = if lower.starts_with("open ") {
        raw[5..].trim()
    } else if lower.starts_with("go to ") {
        raw[6..].trim()
    } else {
        raw
    };

    if candidate.starts_with("http://") || candidate.starts_with("https://") {
        return Some((
            AgentAction::OpenUrl {
                url: candidate.to_string(),
            },
            format!("Opening {}.", candidate),
        ));
    }

    static DOMAIN_RE: OnceLock<Regex> = OnceLock::new();
    let domain_re = DOMAIN_RE.get_or_init(|| {
        Regex::new(r"^[a-zA-Z0-9-]+(\.[a-zA-Z0-9-]+)+(/[^\s]*)?$").unwrap()
    });
    if domain_re.is_match(candidate) && !candidate.contains(' ') {
        let url = format!("https://{}", candidate);
        return Some((
            AgentAction::OpenUrl { url: url.clone() },
            format!("Opening {}.", candidate),
        ));
    }
    None
}

fn parse_search(raw: &str, lower: &str) -> Option<(AgentAction, String)> {
    for prefix in ["search for ", "search ", "google ", "look up "] {
        if lower.starts_with(prefix) {
            let query = raw[prefix.len()..].trim();
            if !query.is_empty() {
                return Some((
                    AgentAction::WebSearch {
                        query: query.to_string(),
                    },
                    format!("Searching for \"{}\".", query),
                ));
            }
        }
    }
    None
}

fn parse_open_app(raw: &str, lower: &str) -> Option<(AgentAction, String)> {
    for prefix in ["open ", "launch ", "start "] {
        if lower.starts_with(prefix) {
            let app = raw[prefix.len()..].trim();
            if !app.is_empty() {
                let package_hint = known_android_package(&app.to_lowercase()).map(|s| s.to_string());
                return Some((
                    AgentAction::LaunchApp {
                        app_name: app.to_string(),
                        package_hint,
                    },
                    format!("Opening {}.", app),
                ));
            }
        }
    }
    None
}

pub fn known_android_package(app_lower: &str) -> Option<&'static str> {
    match app_lower {
        "youtube" | "yt" => Some("com.google.android.youtube"),
        "chrome" | "browser" => Some("com.android.chrome"),
        "settings" => Some("com.android.settings"),
        "messages" | "sms" => Some("com.google.android.apps.messaging"),
        "whatsapp" => Some("com.whatsapp"),
        "maps" | "google maps" => Some("com.google.android.apps.maps"),
        "spotify" => Some("com.spotify.music"),
        "gmail" | "mail" => Some("com.google.android.gm"),
        "camera" => Some("com.android.camera2"),
        "clock" => Some("com.google.android.deskclock"),
        "calculator" => Some("com.google.android.calculator"),
        "calendar" => Some("com.google.android.calendar"),
        "photos" | "gallery" => Some("com.google.android.apps.photos"),
        "uber" => Some("com.ubercab"),
        "telegram" => Some("org.telegram.messenger"),
        "instagram" => Some("com.instagram.android"),
        "x" | "twitter" => Some("com.twitter.android"),
        _ => None,
    }
}
