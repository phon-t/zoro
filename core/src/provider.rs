use crate::types::*;
use serde_json::{json, Value};
use std::time::Duration;

/// Stall guard ceiling: surface error + Retry/Switch within 15s, never sit at 0 steps silently.
pub const STALL_GUARD_SECS: u32 = 15;

#[derive(Debug, Clone)]
pub struct ProviderRequest {
    pub system_prompt: String,
    pub messages: Vec<ChatMessage>,
    pub screenshot_base64: Option<String>,
}

#[derive(Debug, Clone)]
pub struct ProviderResponse {
    pub raw_text: String,
    pub provider_label: String,
    pub used_fallback: bool,
}

#[derive(Debug, Clone)]
pub struct ParsedPlan {
    pub action: AgentAction,
    pub status_line: String,
}

pub trait ProviderTransport {
    fn complete(
        &self,
        config: &ProviderConfig,
        api_key: &str,
        request: &ProviderRequest,
    ) -> Result<String, ProviderCallError>;
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ProviderCallError {
    RateLimited(String),
    TimedOut(String),
    ServerError(u16, String),
    AuthError(String),
    ClientError(String),
}

impl ProviderCallError {
    pub fn should_fallback(&self) -> bool {
        matches!(
            self,
            ProviderCallError::RateLimited(_)
                | ProviderCallError::TimedOut(_)
                | ProviderCallError::ServerError(_, _)
        )
    }

    pub fn user_message(&self) -> String {
        match self {
            ProviderCallError::RateLimited(_) => {
                "Provider hit its rate limit. Retry or switch provider.".into()
            }
            ProviderCallError::TimedOut(_) => {
                "Request stalled past 15s. Retry or switch provider.".into()
            }
            ProviderCallError::ServerError(code, _) => {
                format!("Provider temporarily unavailable (HTTP {}).", code)
            }
            ProviderCallError::AuthError(_) => {
                "API key was rejected. Check your key in Settings.".into()
            }
            ProviderCallError::ClientError(m) => format!("Request failed: {}", m),
        }
    }
}

/// Default HTTP transport using ureq + rustls.
pub struct HttpProviderTransport;

impl ProviderTransport for HttpProviderTransport {
    fn complete(
        &self,
        config: &ProviderConfig,
        api_key: &str,
        request: &ProviderRequest,
    ) -> Result<String, ProviderCallError> {
        let timeout = Duration::from_secs(config.timeout_secs.clamp(3, STALL_GUARD_SECS) as u64);
        let agent = ureq::AgentBuilder::new()
            .timeout_connect(Duration::from_secs(6))
            .timeout_read(timeout)
            .timeout_write(Duration::from_secs(6))
            .build();

        let base = if config.base_url.trim().is_empty() {
            config.preset.default_base_url().to_string()
        } else {
            config.base_url.trim_end_matches('/').to_string()
        };

        if base.is_empty() {
            return Err(ProviderCallError::ClientError(
                "Base URL is required for custom provider.".into(),
            ));
        }

        match config.preset {
            ProviderPreset::Anthropic => {
                let url = if base.ends_with("/messages") {
                    base
                } else {
                    format!("{}/messages", base)
                };
                let payload = build_anthropic_payload(config, request);
                let resp = agent
                    .post(&url)
                    .set("x-api-key", api_key)
                    .set("anthropic-version", "2023-06-01")
                    .set("content-type", "application/json")
                    .send_json(payload);
                handle_http_response(resp, extract_anthropic_text)
            }
            _ => {
                let url = if base.ends_with("/chat/completions") {
                    base
                } else {
                    format!("{}/chat/completions", base)
                };
                let payload = build_openai_payload(config, request);
                let mut req = agent
                    .post(&url)
                    .set("Authorization", &format!("Bearer {}", api_key))
                    .set("content-type", "application/json");
                if config.preset == ProviderPreset::OpenRouter {
                    req = req
                        .set("HTTP-Referer", "https://zoro.app")
                        .set("X-Title", "Zoro Mobile Agent");
                }
                let resp = req.send_json(payload);
                handle_http_response(resp, extract_openai_text)
            }
        }
    }
}

fn handle_http_response(
    resp: Result<ureq::Response, ureq::Error>,
    extractor: fn(&Value) -> Result<String, ProviderCallError>,
) -> Result<String, ProviderCallError> {
    match resp {
        Ok(r) => {
            let val: Value = r
                .into_json()
                .map_err(|e| ProviderCallError::ClientError(e.to_string()))?;
            extractor(&val)
        }
        Err(ureq::Error::Status(429, _)) => {
            Err(ProviderCallError::RateLimited("HTTP 429".into()))
        }
        Err(ureq::Error::Status(401 | 403, _)) => {
            Err(ProviderCallError::AuthError("Unauthorized".into()))
        }
        Err(ureq::Error::Status(code, _)) if code >= 500 => {
            Err(ProviderCallError::ServerError(code, format!("HTTP {}", code)))
        }
        Err(ureq::Error::Status(code, r)) => {
            let body = r.into_string().unwrap_or_default();
            let snippet: String = body.chars().take(160).collect();
            Err(ProviderCallError::ClientError(format!(
                "HTTP {}: {}",
                code, snippet
            )))
        }
        Err(ureq::Error::Transport(t)) => {
            let msg = t.to_string();
            if msg.to_lowercase().contains("timed out") || msg.to_lowercase().contains("timeout") {
                Err(ProviderCallError::TimedOut(msg))
            } else {
                Err(ProviderCallError::ServerError(503, msg))
            }
        }
    }
}

pub fn build_openai_payload(config: &ProviderConfig, request: &ProviderRequest) -> Value {
    let mut messages = vec![json!({
        "role": "system",
        "content": request.system_prompt
    })];

    let total = request.messages.len();
    for (idx, msg) in request.messages.iter().enumerate() {
        let attach_image = idx + 1 == total
            && msg.role == "user"
            && config.vision_enabled
            && request.screenshot_base64.is_some();

        if attach_image {
            let b64 = request.screenshot_base64.as_ref().unwrap();
            messages.push(json!({
                "role": msg.role,
                "content": [
                    { "type": "text", "text": msg.content },
                    {
                        "type": "image_url",
                        "image_url": {
                            "url": format!("data:image/jpeg;base64,{}", b64),
                            "detail": "low"
                        }
                    }
                ]
            }));
        } else {
            messages.push(json!({
                "role": msg.role,
                "content": msg.content
            }));
        }
    }

    json!({
        "model": config.model,
        "temperature": 0.1,
        "max_tokens": 512,
        "messages": messages
    })
}

pub fn build_anthropic_payload(config: &ProviderConfig, request: &ProviderRequest) -> Value {
    let mut messages = Vec::new();
    let total = request.messages.len();
    for (idx, msg) in request.messages.iter().enumerate() {
        let role = if msg.role == "assistant" {
            "assistant"
        } else {
            "user"
        };
        let attach_image = idx + 1 == total
            && role == "user"
            && config.vision_enabled
            && request.screenshot_base64.is_some();

        if attach_image {
            let b64 = request.screenshot_base64.as_ref().unwrap();
            messages.push(json!({
                "role": role,
                "content": [
                    {
                        "type": "image",
                        "source": {
                            "type": "base64",
                            "media_type": "image/jpeg",
                            "data": b64
                        }
                    },
                    { "type": "text", "text": msg.content }
                ]
            }));
        } else {
            messages.push(json!({
                "role": role,
                "content": msg.content
            }));
        }
    }

    json!({
        "model": config.model,
        "max_tokens": 512,
        "system": request.system_prompt,
        "messages": messages
    })
}

pub fn extract_openai_text(val: &Value) -> Result<String, ProviderCallError> {
    let content = val
        .pointer("/choices/0/message/content")
        .ok_or_else(|| {
            ProviderCallError::ClientError("Missing choices[0].message.content in response".into())
        })?;

    let raw = if let Some(s) = content.as_str() {
        s.to_string()
    } else if let Some(arr) = content.as_array() {
        arr.iter()
            .filter_map(|part| part.get("text").and_then(|t| t.as_str()))
            .collect::<Vec<_>>()
            .join("\n")
    } else {
        return Err(ProviderCallError::ClientError(
            "Unsupported content format in response".into(),
        ));
    };
    Ok(strip_thinking_tags(&raw))
}

pub fn strip_thinking_tags(input: &str) -> String {
    let mut out = input.to_string();
    while let (Some(start), Some(end)) = (out.find("<think>"), out.find("</think>")) {
        if end >= start {
            out.replace_range(start..end + "</think>".len(), "");
        } else {
            break;
        }
    }
    out.trim().to_string()
}

pub fn extract_anthropic_text(val: &Value) -> Result<String, ProviderCallError> {
    val.pointer("/content/0/text")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .ok_or_else(|| {
            ProviderCallError::ClientError("Missing content[0].text in Anthropic response".into())
        })
}

/// Calls configured providers in priority order, falling back on 429/timeout/5xx
/// and recording which provider answered.
pub fn call_with_fallback<T: ProviderTransport>(
    transport: &T,
    providers: &[(ProviderConfig, String)],
    request: &ProviderRequest,
) -> Result<ProviderResponse, ZoroError> {
    if providers.is_empty() {
        return Err(ZoroError::AllProvidersFailed {
            msg: "No provider configured. Add an API key in Settings, or use offline instant commands.".into(),
        });
    }

    let mut sorted: Vec<&(ProviderConfig, String)> = providers.iter().collect();
    sorted.sort_by_key(|(cfg, _)| cfg.priority);

    let mut errors = Vec::new();
    for (idx, (cfg, key)) in sorted.iter().enumerate() {
        if key.trim().is_empty() {
            errors.push(format!("{}: missing API key", cfg.label));
            continue;
        }
        match transport.complete(cfg, key, request) {
            Ok(raw_text) => {
                return Ok(ProviderResponse {
                    raw_text,
                    provider_label: cfg.label.clone(),
                    used_fallback: idx > 0,
                });
            }
            Err(err) => {
                let should_continue = err.should_fallback();
                errors.push(format!("{}: {}", cfg.label, err.user_message()));
                if !should_continue {
                    return Err(ZoroError::Provider {
                        msg: err.user_message(),
                    });
                }
            }
        }
    }

    Err(ZoroError::AllProvidersFailed {
        msg: errors.join(" | "),
    })
}

/// Parses structured LLM JSON output into an `AgentAction` + clean 1-sentence human status.
/// Strips model names and step spam from status lines.
pub fn parse_planner_response(raw: &str) -> Result<ParsedPlan, ZoroError> {
    let json_str = extract_json_object(raw).unwrap_or(raw.trim());
    let val: Value = serde_json::from_str(json_str).map_err(|_| {
        // Graceful fallback: treat plain conversational reply as Complete
        ZoroError::InvalidInput {
            msg: "Non-JSON response".into(),
        }
    })?;

    let status_raw = val
        .get("status")
        .and_then(|v| v.as_str())
        .unwrap_or("Working on it.");
    let status_line = sanitize_status_line(status_raw);

    let action_type = val
        .get("action")
        .and_then(|v| v.as_str())
        .unwrap_or("complete")
        .to_lowercase();

    let action = match action_type.as_str() {
        "tap" => AgentAction::Tap {
            x: val.get("x").and_then(|v| v.as_i64()).unwrap_or(0) as i32,
            y: val.get("y").and_then(|v| v.as_i64()).unwrap_or(0) as i32,
            target_label: val
                .get("target")
                .or_else(|| val.get("target_label"))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string(),
            node_id: val
                .get("node_id")
                .and_then(|v| v.as_str())
                .map(|s| s.to_string()),
        },
        "long_press" => AgentAction::LongPress {
            x: val.get("x").and_then(|v| v.as_i64()).unwrap_or(0) as i32,
            y: val.get("y").and_then(|v| v.as_i64()).unwrap_or(0) as i32,
            target_label: val
                .get("target")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string(),
        },
        "type_text" | "type" => AgentAction::TypeText {
            text: val
                .get("text")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string(),
            target_node_id: val
                .get("node_id")
                .and_then(|v| v.as_str())
                .map(|s| s.to_string()),
            clear_first: val
                .get("clear_first")
                .and_then(|v| v.as_bool())
                .unwrap_or(true),
            submit: val
                .get("submit")
                .and_then(|v| v.as_bool())
                .unwrap_or(false),
        },
        "backspace" => AgentAction::Backspace {
            count: val
                .get("count")
                .and_then(|v| v.as_u64())
                .unwrap_or(1)
                .clamp(1, 50) as u32,
        },
        "clear_field" | "clear_text" => AgentAction::ClearField {
            target_node_id: val
                .get("node_id")
                .and_then(|v| v.as_str())
                .map(|s| s.to_string()),
        },
        "press_enter" | "enter" | "submit" => AgentAction::PressEnter,
        "swipe" => AgentAction::Swipe {
            start_x: val.get("start_x").and_then(|v| v.as_i64()).unwrap_or(540) as i32,
            start_y: val.get("start_y").and_then(|v| v.as_i64()).unwrap_or(1400) as i32,
            end_x: val.get("end_x").and_then(|v| v.as_i64()).unwrap_or(540) as i32,
            end_y: val.get("end_y").and_then(|v| v.as_i64()).unwrap_or(600) as i32,
            duration_ms: val.get("duration_ms").and_then(|v| v.as_u64()).unwrap_or(320) as u32,
        },
        "launch_app" | "open_app" => AgentAction::LaunchApp {
            app_name: val
                .get("app_name")
                .or_else(|| val.get("target"))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string(),
            package_hint: val
                .get("package_hint")
                .and_then(|v| v.as_str())
                .map(|s| s.to_string()),
        },
        "open_url" => AgentAction::OpenUrl {
            url: val
                .get("url")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string(),
        },
        "send_message" => AgentAction::SendMessage {
            recipient: val
                .get("recipient")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string(),
            body: val
                .get("body")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string(),
            channel_hint: val
                .get("channel")
                .and_then(|v| v.as_str())
                .map(|s| s.to_string()),
        },
        "global" | "global_action" => {
            let kind = match val
                .get("kind")
                .and_then(|v| v.as_str())
                .unwrap_or("back")
                .to_lowercase()
                .as_str()
            {
                "home" => GlobalActionKind::Home,
                "recents" => GlobalActionKind::Recents,
                "notifications" => GlobalActionKind::Notifications,
                "quick_settings" => GlobalActionKind::QuickSettings,
                "screenshot" => GlobalActionKind::Screenshot,
                _ => GlobalActionKind::Back,
            };
            AgentAction::GlobalAction { kind }
        }
        "shell" | "deep_link" | "shell_or_deep_link" => AgentAction::ShellOrDeepLink {
            uri_or_command: val
                .get("uri")
                .or_else(|| val.get("command"))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string(),
        },
        "ask_user" => {
            let question = val
                .get("question")
                .and_then(|v| v.as_str())
                .unwrap_or("Which option would you like?")
                .to_string();
            let options = val
                .get("options")
                .and_then(|v| v.as_array())
                .map(|arr| {
                    arr.iter()
                        .filter_map(|x| x.as_str().map(|s| s.to_string()))
                        .collect()
                })
                .unwrap_or_default();
            AgentAction::AskUser { question, options }
        }
        "wait" => AgentAction::Wait {
            ms: val.get("ms").and_then(|v| v.as_u64()).unwrap_or(1000) as u32,
        },
        "refuse" => AgentAction::Refuse {
            reason: val
                .get("reason")
                .and_then(|v| v.as_str())
                .unwrap_or("I cannot safely perform that action.")
                .to_string(),
        },
        _ => AgentAction::Complete {
            summary: val
                .get("summary")
                .and_then(|v| v.as_str())
                .map(sanitize_status_line)
                .unwrap_or_else(|| status_line.clone()),
        },
    };

    Ok(ParsedPlan {
        action,
        status_line,
    })
}

/// Ensures status text is concise (one short human sentence), never leaks model names,
/// and never outputs step-counter spam like "Step 1/5:".
pub fn sanitize_status_line(raw: &str) -> String {
    let cleaned = raw
        .replace('\n', " ")
        .trim()
        .to_string();

    // Strip leading "Step N:" or "[gpt-4o]" prefixes
    let mut s = cleaned.as_str();
    for prefix in ["Step 1:", "Step 2:", "Step 3:", "Step 4:", "Step 5:"] {
        if let Some(rest) = s.strip_prefix(prefix) {
            s = rest.trim();
        }
    }

    // Remove model name mentions
    let mut out = s.to_string();
    for forbidden in [
        "gpt-4o-mini",
        "gpt-4o",
        "claude-3-5-sonnet",
        "claude-3",
        "gemini-2.5-flash",
        "gemini-2.0",
        "openrouter",
    ] {
        out = out.replace(forbidden, "Zoro");
    }

    // Keep concise but allow natural conversational replies without cutting off mid-thought
    if out.chars().count() > 480 {
        let truncated: String = out.chars().take(477).collect();
        format!("{}…", truncated.trim_end())
    } else if out.is_empty() {
        "Done.".into()
    } else {
        out
    }
}

fn extract_json_object(raw: &str) -> Option<&str> {
    let start = raw.find('{')?;
    let end = raw.rfind('}')?;
    if end >= start {
        Some(&raw[start..=end])
    } else {
        None
    }
}
