pub mod agent;
pub mod grounding;
pub mod instant;
pub mod provider;
pub mod safety;
pub mod storage;
pub mod types;

uniffi::setup_scaffolding!();

use crate::agent::{plan_step_live, AgentSession};
use crate::grounding::{crop_region_around, diff_screens, find_best_ui_node, needs_vision_grounding};
use crate::instant::parse_instant_command;
use crate::safety::{SafetyEngine, TaskSafetyState};
use crate::storage::{redact_secrets, ZoroStore};
use crate::types::*;
use std::sync::Mutex;

// ============================================================================
// UniFFI-exported stateless helpers
// ============================================================================

#[uniffi::export]
pub fn zoro_core_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

#[uniffi::export]
pub fn default_provider_presets() -> Vec<ProviderConfig> {
    vec![
        ProviderConfig {
            id: "openai".into(),
            preset: ProviderPreset::OpenAi,
            label: "OpenAI".into(),
            base_url: ProviderPreset::OpenAi.default_base_url().into(),
            model: ProviderPreset::OpenAi.default_model().into(),
            vision_enabled: true,
            timeout_secs: 15,
            priority: 1,
        },
        ProviderConfig {
            id: "anthropic".into(),
            preset: ProviderPreset::Anthropic,
            label: "Anthropic".into(),
            base_url: ProviderPreset::Anthropic.default_base_url().into(),
            model: ProviderPreset::Anthropic.default_model().into(),
            vision_enabled: true,
            timeout_secs: 15,
            priority: 2,
        },
        ProviderConfig {
            id: "gemini".into(),
            preset: ProviderPreset::Gemini,
            label: "Gemini".into(),
            base_url: ProviderPreset::Gemini.default_base_url().into(),
            model: ProviderPreset::Gemini.default_model().into(),
            vision_enabled: true,
            timeout_secs: 15,
            priority: 3,
        },
        ProviderConfig {
            id: "openrouter".into(),
            preset: ProviderPreset::OpenRouter,
            label: "OpenRouter".into(),
            base_url: ProviderPreset::OpenRouter.default_base_url().into(),
            model: ProviderPreset::OpenRouter.default_model().into(),
            vision_enabled: true,
            timeout_secs: 15,
            priority: 4,
        },
        ProviderConfig {
            id: "custom".into(),
            preset: ProviderPreset::Custom,
            label: "Custom OpenAI-Compatible".into(),
            base_url: "".into(),
            model: "default".into(),
            vision_enabled: true,
            timeout_secs: 15,
            priority: 5,
        },
    ]
}

#[uniffi::export]
pub fn try_instant_command(input: String) -> Option<InstantCommandResult> {
    parse_instant_command(&input)
}

#[uniffi::export]
pub fn evaluate_action_safety(
    action: AgentAction,
    context_hint: String,
    screen: Option<ScreenSnapshot>,
) -> SafetyDecision {
    let state = TaskSafetyState::default();
    SafetyEngine::evaluate(&action, &context_hint, screen.as_ref(), &state)
}

#[uniffi::export]
pub fn ground_target_in_ui_tree(
    screen: ScreenSnapshot,
    query: String,
) -> Option<GroundingCandidate> {
    find_best_ui_node(&screen, &query)
}

#[uniffi::export]
pub fn check_needs_vision_grounding(screen: ScreenSnapshot) -> bool {
    needs_vision_grounding(&screen)
}

#[uniffi::export]
pub fn compute_crop_zoom_region(
    x: i32,
    y: i32,
    screen_width: i32,
    screen_height: i32,
) -> ScreenRect {
    crop_region_around(x, y, screen_width, screen_height)
}

#[uniffi::export]
pub fn compute_screen_diff(before: ScreenSnapshot, after: ScreenSnapshot) -> ScreenDiff {
    diff_screens(&before, &after)
}

#[uniffi::export]
pub fn redact_sensitive_text(input: String) -> String {
    redact_secrets(&input)
}

#[uniffi::export]
pub fn test_provider_connection(config: ProviderConfig, api_key: String) -> Result<String, ZoroError> {
    use crate::provider::{HttpProviderTransport, ProviderRequest, ProviderTransport};
    if api_key.trim().is_empty() {
        return Err(ZoroError::InvalidInput {
            msg: "Enter an API key first.".into(),
        });
    }
    let req = ProviderRequest {
        system_prompt: "Reply with OK in two words or fewer.".into(),
        messages: vec![ChatMessage {
            role: "user".into(),
            content: "ping".into(),
        }],
        screenshot_base64: None,
    };
    let transport = HttpProviderTransport;
    let reply = transport
        .complete(&config, api_key.trim(), &req)
        .map_err(|e| ZoroError::Provider {
            msg: e.user_message(),
        })?;
    Ok(crate::provider::sanitize_status_line(&reply))
}

// ============================================================================
// UniFFI-exported stateful Engine object (used by Android & iOS)
// ============================================================================

#[derive(uniffi::Object)]
pub struct ZoroEngine {
    store: ZoroStore,
    active_session: Mutex<Option<AgentSession>>,
}

#[uniffi::export]
impl ZoroEngine {
    #[uniffi::constructor]
    pub fn new(data_dir: String) -> Result<Self, ZoroError> {
        let store = ZoroStore::new(data_dir)?;
        Ok(Self {
            store,
            active_session: Mutex::new(None),
        })
    }

    pub fn begin_app_session(&self, session_id: String) -> Result<CrashReport, ZoroError> {
        self.store.mark_session_started(&session_id)
    }

    pub fn end_app_session_cleanly(&self) -> Result<(), ZoroError> {
        self.store.mark_session_clean_exit()
    }

    pub fn add_breadcrumb(&self, timestamp_ms: u64, category: String, message: String) -> Result<(), ZoroError> {
        self.store.record_breadcrumb(BreadcrumbEntry {
            timestamp_ms,
            category,
            message,
        })
    }

    pub fn start_task(&self, instruction: String) {
        let mut guard = self.active_session.lock().unwrap();
        *guard = Some(AgentSession::new(instruction));
    }

    /// Continues the active conversation with a new user instruction or mid-task steering rule,
    /// keeping prior context so Zoro remembers what to do and what not to do.
    pub fn continue_task(&self, instruction: String) {
        let mut guard = self.active_session.lock().unwrap();
        if let Some(session) = guard.as_mut() {
            session.set_next_instruction(instruction);
        } else {
            *guard = Some(AgentSession::new(instruction));
        }
    }

    pub fn reset_conversation(&self) {
        let mut guard = self.active_session.lock().unwrap();
        *guard = None;
    }

    pub fn set_user_driving(&self, driving: bool) {
        let mut guard = self.active_session.lock().unwrap();
        if let Some(session) = guard.as_mut() {
            session.set_user_driving(driving);
        }
    }

    pub fn stop_active_task(&self) {
        let mut guard = self.active_session.lock().unwrap();
        if let Some(session) = guard.as_mut() {
            session.stop();
        }
    }

    /// Feeds the user's answer (to an ask-user question or a stuck-state prompt) back into the
    /// active session, preserving its per-task safety allow/deny state.
    pub fn add_user_reply(&self, reply: String) {
        let mut guard = self.active_session.lock().unwrap();
        if let Some(session) = guard.as_mut() {
            session.history.push(ChatMessage {
                role: "user".into(),
                content: format!("User reply: {}", redact_secrets(&reply)),
            });
            session.consecutive_misses = 0;
        }
    }

    pub fn record_safety_confirmation(&self, category: SafetyCategory, choice: ConfirmChoice) {
        let mut guard = self.active_session.lock().unwrap();
        if let Some(session) = guard.as_mut() {
            session.record_safety_choice(category, choice);
        }
    }

    pub fn step_active_task(
        &self,
        providers: Vec<ProviderConfig>,
        api_keys: Vec<String>,
        screen: Option<ScreenSnapshot>,
        use_memory: bool,
    ) -> Result<PlannerTurnResult, ZoroError> {
        let notes = if use_memory {
            self.store.load_memory_notes().unwrap_or_default()
        } else {
            Vec::new()
        };
        let paired: Vec<(ProviderConfig, String)> =
            providers.into_iter().zip(api_keys).collect();

        let mut guard = self.active_session.lock().unwrap();
        let session = guard.as_mut().ok_or_else(|| ZoroError::InvalidInput {
            msg: "No active task. Call start_task first.".into(),
        })?;

        plan_step_live(session, &paired, screen.as_ref(), &notes)
    }

    pub fn verify_active_step(
        &self,
        before: ScreenSnapshot,
        after: ScreenSnapshot,
        last_action: AgentAction,
    ) -> Result<VerificationOutcome, ZoroError> {
        let mut guard = self.active_session.lock().unwrap();
        let session = guard.as_mut().ok_or_else(|| ZoroError::InvalidInput {
            msg: "No active task.".into(),
        })?;
        Ok(session.verify_after_action(&before, &after, &last_action))
    }

    pub fn list_memory_notes(&self) -> Result<Vec<MemoryNote>, ZoroError> {
        self.store.load_memory_notes()
    }

    pub fn save_memory_note(&self, note: MemoryNote) -> Result<Vec<MemoryNote>, ZoroError> {
        self.store.upsert_memory_note(note)
    }

    pub fn remove_memory_note(&self, id: String) -> Result<Vec<MemoryNote>, ZoroError> {
        self.store.delete_memory_note(&id)
    }

    pub fn list_task_history(&self) -> Result<Vec<TaskRecord>, ZoroError> {
        self.store.load_task_history()
    }

    pub fn save_task(&self, record: TaskRecord) -> Result<(), ZoroError> {
        self.store.save_task_record(record)
    }

    pub fn delete_task(&self, task_id: String) -> Result<Vec<TaskRecord>, ZoroError> {
        self.store.delete_task_record(&task_id)
    }

    pub fn export_diagnostics(
        &self,
        app_version: String,
        permissions_summary: String,
    ) -> Result<String, ZoroError> {
        self.store
            .export_redacted_diagnostics(&app_version, &permissions_summary)
    }

    pub fn clear_all_user_data(&self) -> Result<(), ZoroError> {
        self.store.clear_all_data()
    }
}

// ============================================================================
// Comprehensive Unit & Regression Tests
// ============================================================================
#[cfg(test)]
mod tests {
    use super::*;
    use crate::provider::{
        build_openai_payload, extract_anthropic_text, extract_openai_text,
        parse_planner_response, sanitize_status_line, ProviderCallError, ProviderRequest,
        ProviderTransport,
    };
    use std::cell::RefCell;

    fn sample_screen(pkg: &str, nodes: Vec<UiNode>) -> ScreenSnapshot {
        ScreenSnapshot {
            package_name: pkg.into(),
            activity_name: "MainActivity".into(),
            screen_width: 1080,
            screen_height: 2400,
            timestamp_ms: 1000,
            nodes,
            screenshot_base64: None,
            screenshot_hash: Some("hash_a".into()),
        }
    }

    fn node(id: &str, text: &str, l: i32, t: i32, r: i32, b: i32, clickable: bool) -> UiNode {
        UiNode {
            id: id.into(),
            class_name: "android.widget.TextView".into(),
            text: text.into(),
            content_description: "".into(),
            view_id: id.into(),
            bounds: ScreenRect {
                left: l,
                top: t,
                right: r,
                bottom: b,
            },
            clickable,
            editable: false,
            scrollable: false,
            focused: false,
        }
    }

    // ---- Instant command tests (offline, <1s, no key) ----

    #[test]
    fn instant_commands_work_offline_without_key() {
        let yt = parse_instant_command("open YouTube").expect("should parse open YouTube");
        assert!(matches!(
            yt.action,
            AgentAction::LaunchApp { ref app_name, ref package_hint }
            if app_name == "YouTube" && package_hint.as_deref() == Some("com.google.android.youtube")
        ));
        assert_eq!(yt.safety, SafetyDecision::Allow);

        let url = parse_instant_command("go to example.com/docs").expect("url");
        assert!(matches!(url.action, AgentAction::OpenUrl { ref url } if url == "https://example.com/docs"));

        let search = parse_instant_command("search lofi hip hop").expect("search");
        assert!(matches!(search.action, AgentAction::WebSearch { ref query } if query == "lofi hip hop"));

        let timer = parse_instant_command("set a timer for 5 minutes tea").expect("timer");
        assert!(matches!(timer.action, AgentAction::SetTimer { seconds: 300, ref label } if label == "tea"));

        let alarm = parse_instant_command("set alarm for 7:30 pm").expect("alarm");
        assert!(matches!(alarm.action, AgentAction::SetAlarm { hour: 19, minute: 30, .. }));

        let toggle = parse_instant_command("turn on flashlight").expect("flashlight");
        assert!(matches!(toggle.action, AgentAction::ToggleSetting { setting: SystemToggleKind::Flashlight, enable: Some(true) }));

        let bright = parse_instant_command("set brightness to 65%").expect("brightness");
        assert!(matches!(bright.action, AgentAction::AdjustMedia { kind: MediaControlKind::BrightnessSet, percent: Some(65) }));

        let shot = parse_instant_command("take a screenshot").expect("screenshot");
        assert!(matches!(shot.action, AgentAction::GlobalAction { kind: GlobalActionKind::Screenshot }));

        let home = parse_instant_command("go home").expect("home");
        assert!(matches!(home.action, AgentAction::GlobalAction { kind: GlobalActionKind::Home }));

        let back = parse_instant_command("go back").expect("back");
        assert!(matches!(back.action, AgentAction::GlobalAction { kind: GlobalActionKind::Back }));

        let recents = parse_instant_command("open recents").expect("recents");
        assert!(matches!(recents.action, AgentAction::GlobalAction { kind: GlobalActionKind::Recents }));

        let dictate = parse_instant_command("type On my way now").expect("type");
        assert!(matches!(dictate.action, AgentAction::TypeText { ref text, .. } if text == "On my way now"));
    }

    #[test]
    fn multi_step_commands_bypass_instant_parser_to_planner() {
        assert!(parse_instant_command("open youtube and play lofi").is_none());
        assert!(parse_instant_command("book the cheapest cab home").is_none());
    }

    #[test]
    fn instant_message_still_requires_safety_confirmation() {
        let msg = parse_instant_command("message Mom I'm running 10 mins late").expect("message");
        assert!(matches!(
            msg.safety,
            SafetyDecision::RequireConfirmation {
                category: SafetyCategory::SendMessageOrEmail,
                ..
            }
        ));
    }

    // ---- Safety regression tests (EVERY category + loopholes + Deny lock + handoff) ----

    #[test]
    fn safety_blocks_delete_uninstall_payment_send_public_post() {
        let state = TaskSafetyState::default();

        let cases = vec![
            ("Delete", SafetyCategory::DeleteOrReset),
            ("Factory reset", SafetyCategory::DeleteOrReset),
            ("Uninstall", SafetyCategory::UninstallOrSystem),
            ("Pay now", SafetyCategory::FinancialOrPurchase),
            ("Buy now", SafetyCategory::FinancialOrPurchase),
            ("Send", SafetyCategory::SendMessageOrEmail),
            ("Post", SafetyCategory::PublicPost),
        ];

        for (label, expected_cat) in cases {
            let act = AgentAction::Tap {
                x: 100,
                y: 200,
                target_label: label.into(),
                node_id: None,
            };
            let decision = SafetyEngine::evaluate(&act, label, None, &state);
            match decision {
                SafetyDecision::RequireConfirmation { category, exact_target, .. } => {
                    assert_eq!(category, expected_cat, "wrong category for {}", label);
                    assert_eq!(exact_target, label);
                }
                other => panic!("Expected RequireConfirmation for {}, got {:?}", label, other),
            }
        }
    }

    #[test]
    fn safety_closes_shell_and_deeplink_loopholes() {
        let state = TaskSafetyState::default();

        let rm_act = AgentAction::ShellOrDeepLink {
            uri_or_command: "rm -rf /sdcard/DCIM".into(),
        };
        assert!(matches!(
            SafetyEngine::evaluate(&rm_act, "", None, &state),
            SafetyDecision::RequireConfirmation { category: SafetyCategory::DeleteOrReset, .. }
        ));

        let uninstall_cmd = AgentAction::ShellOrDeepLink {
            uri_or_command: "pm uninstall com.example.app".into(),
        };
        assert!(matches!(
            SafetyEngine::evaluate(&uninstall_cmd, "", None, &state),
            SafetyDecision::RequireConfirmation { category: SafetyCategory::UninstallOrSystem, .. }
        ));

        let upi = AgentAction::OpenUrl {
            url: "upi://pay?pa=merchant@bank&am=500".into(),
        };
        assert!(matches!(
            SafetyEngine::evaluate(&upi, "", None, &state),
            SafetyDecision::RequireConfirmation { category: SafetyCategory::FinancialOrPurchase, .. }
        ));

        let sms_uri = AgentAction::OpenUrl {
            url: "sms:+15551234567?body=hi".into(),
        };
        assert!(matches!(
            SafetyEngine::evaluate(&sms_uri, "", None, &state),
            SafetyDecision::RequireConfirmation { category: SafetyCategory::SendMessageOrEmail, .. }
        ));

        let arbitrary_intent = AgentAction::ShellOrDeepLink {
            uri_or_command: "intent://custom/action".into(),
        };
        assert!(matches!(
            SafetyEngine::evaluate(&arbitrary_intent, "", None, &state),
            SafetyDecision::RequireConfirmation { category: SafetyCategory::ShellOrDeepLink, .. }
        ));
    }

    #[test]
    fn safety_deny_locks_category_for_rest_of_task() {
        let mut state = TaskSafetyState::default();
        let delete_tap = AgentAction::Tap {
            x: 50,
            y: 50,
            target_label: "Delete".into(),
            node_id: None,
        };

        // Initially requires confirmation
        assert!(matches!(
            SafetyEngine::evaluate(&delete_tap, "", None, &state),
            SafetyDecision::RequireConfirmation { category: SafetyCategory::DeleteOrReset, .. }
        ));

        // User taps Deny
        state.record_choice(SafetyCategory::DeleteOrReset, ConfirmChoice::Deny);

        // Subsequent attempts in the same category are hard-blocked for the task
        assert!(matches!(
            SafetyEngine::evaluate(&delete_tap, "", None, &state),
            SafetyDecision::BlockedByTaskDeny { category: SafetyCategory::DeleteOrReset, .. }
        ));

        // Even attempting AllowForTask after Deny cannot unlock it
        state.record_choice(SafetyCategory::DeleteOrReset, ConfirmChoice::AllowForTask);
        assert!(state.is_denied(SafetyCategory::DeleteOrReset));
    }

    #[test]
    fn safety_allow_for_task_permits_same_category_only() {
        let mut state = TaskSafetyState::default();
        state.record_choice(SafetyCategory::SendMessageOrEmail, ConfirmChoice::AllowForTask);

        let send = AgentAction::SendMessage {
            recipient: "Mom".into(),
            body: "Hi".into(),
            channel_hint: None,
        };
        assert_eq!(SafetyEngine::evaluate(&send, "", None, &state), SafetyDecision::Allow);

        let pay = AgentAction::Tap {
            x: 10,
            y: 10,
            target_label: "Pay now".into(),
            node_id: None,
        };
        assert!(matches!(
            SafetyEngine::evaluate(&pay, "", None, &state),
            SafetyDecision::RequireConfirmation { category: SafetyCategory::FinancialOrPurchase, .. }
        ));
    }

    #[test]
    fn safety_detects_login_otp_captcha_biometrics_pin_handoffs() {
        let cases = vec![
            ("Verify you are human", HandOffKind::Captcha),
            ("Enter UPI PIN", HandOffKind::PaymentPin),
            ("Touch sensor for Fingerprint", HandOffKind::Biometrics),
            ("Enter 6-digit verification code (OTP)", HandOffKind::OtpVerification),
            ("Sign in to continue", HandOffKind::LoginWall),
        ];

        for (screen_text, expected_kind) in cases {
            let snap = sample_screen(
                "com.example.app",
                vec![node("n1", screen_text, 0, 0, 500, 100, false)],
            );
            let tap = AgentAction::Tap {
                x: 200,
                y: 200,
                target_label: "Continue".into(),
                node_id: None,
            };
            let decision = SafetyEngine::evaluate(&tap, "", Some(&snap), &TaskSafetyState::default());
            assert!(
                matches!(decision, SafetyDecision::HandToUser { ref kind, .. } if *kind == expected_kind),
                "Failed handoff detection for '{}', got {:?}",
                screen_text,
                decision
            );
        }
    }

    // ---- Grounding & Verification tests ----

    #[test]
    fn grounding_prefers_exact_ui_tree_bounds() {
        let snap = sample_screen(
            "com.google.android.youtube",
            vec![
                node("n1", "Home", 0, 2200, 270, 2400, true),
                node("n2", "Search", 880, 100, 1000, 220, true),
            ],
        );
        let found = find_best_ui_node(&snap, "Search").expect("should find Search");
        assert_eq!(found.node_id, "n2");
        assert_eq!(found.x, 940);
        assert_eq!(found.y, 160);
    }

    #[test]
    fn verification_retries_with_crop_zoom_once_then_asks_user() {
        let before = sample_screen(
            "com.google.android.youtube",
            vec![node("n1", "Home", 0, 2200, 270, 2400, true)],
        );
        let unchanged = before.clone();
        let tap = AgentAction::Tap {
            x: 540,
            y: 800,
            target_label: "Play".into(),
            node_id: None,
        };

        let mut session = AgentSession::new("play lofi".into());
        // Miss #1 -> CropZoom retry
        let out1 = session.verify_after_action(&before, &unchanged, &tap);
        assert!(matches!(out1, VerificationOutcome::RetryWithCropZoom { .. }));

        // Miss #2 -> Ask user
        let out2 = session.verify_after_action(&before, &unchanged, &tap);
        assert!(matches!(out2, VerificationOutcome::StuckAskUser { .. }));

        // Screen changes -> Verified!
        let mut after_changed = before.clone();
        after_changed.nodes.push(node("n2", "lofi hip hop radio", 0, 400, 1080, 600, true));
        let out3 = session.verify_after_action(&before, &after_changed, &tap);
        assert!(matches!(out3, VerificationOutcome::Verified { .. }));
    }

    // ---- Provider parsing, fallback chain, and status sanitizer tests ----

    struct MockTransport {
        responses: RefCell<Vec<Result<String, ProviderCallError>>>,
    }

    impl ProviderTransport for MockTransport {
        fn complete(
            &self,
            _config: &ProviderConfig,
            _api_key: &str,
            _request: &ProviderRequest,
        ) -> Result<String, ProviderCallError> {
            self.responses.borrow_mut().remove(0)
        }
    }

    #[test]
    fn provider_fallback_chain_recovers_from_429_and_labels_answerer() {
        let presets = default_provider_presets();
        let providers = vec![
            (presets[0].clone(), "sk-primary-test-key-123456".into()),
            (presets[1].clone(), "sk-ant-fallback-test-key-123456".into()),
        ];

        let mock = MockTransport {
            responses: RefCell::new(vec![
                Err(ProviderCallError::RateLimited("429".into())),
                Ok(r#"{"action":"tap","target":"Search","x":900,"y":150,"status":"Opening YouTube search."}"#.into()),
            ]),
        };

        let mut session = AgentSession::new("open youtube and play lofi".into());
        let screen = sample_screen(
            "com.google.android.youtube",
            vec![node("n_search", "Search", 880, 100, 1000, 220, true)],
        );
        let turn = session
            .plan_next_step(&mock, &providers, Some(&screen), &[])
            .expect("fallback should succeed");

        assert_eq!(turn.answered_by.as_deref(), Some("Answered by Anthropic"));
        assert!(!turn.used_instant_command);
        // Should snap to exact UI-tree center (940, 160) instead of LLM's approximate (900, 150)
        assert!(matches!(
            turn.action,
            AgentAction::Tap { x: 940, y: 160, ref node_id, .. } if node_id.as_deref() == Some("n_search")
        ));
    }

    #[test]
    fn provider_parsers_and_status_sanitizer_strip_model_names() {
        let openai_val = serde_json::json!({
            "choices": [{ "message": { "content": "```json\n{\"action\":\"complete\",\"summary\":\"Played lofi on YouTube.\",\"status\":\"Step 1: gpt-4o-mini done.\"}\n```" } }]
        });
        let raw = extract_openai_text(&openai_val).unwrap();
        let parsed = parse_planner_response(&raw).unwrap();
        assert!(!parsed.status_line.contains("gpt-4o"));
        assert!(!parsed.status_line.contains("Step 1:"));

        let anth_val = serde_json::json!({
            "content": [{ "text": "{\"action\":\"wait\",\"ms\":500,\"status\":\"Waiting for video.\"}" }]
        });
        assert!(extract_anthropic_text(&anth_val).unwrap().contains("wait"));

        let cfg = default_provider_presets()[0].clone();
        let req = ProviderRequest {
            system_prompt: "sys".into(),
            messages: vec![ChatMessage { role: "user".into(), content: "hi".into() }],
            screenshot_base64: Some("AAAA".into()),
        };
        let payload = build_openai_payload(&cfg, &req);
        assert!(payload.to_string().contains("data:image/jpeg;base64,AAAA"));
        assert!(!sanitize_status_line("Step 2: claude-3-5-sonnet tapped play").contains("claude-3"));
    }

    // ---- Storage, Crash Breadcrumbs & Key Redaction regression tests ----

    #[test]
    fn secrets_are_always_redacted_and_unclean_exit_is_detected() {
        let tmp = tempfile::tempdir().unwrap();
        let engine = ZoroEngine::new(tmp.path().to_string_lossy().to_string()).unwrap();

        // First launch: clean
        let first = engine.begin_app_session("sess-1".into()).unwrap();
        assert!(!first.detected_unclean_exit);

        // Log breadcrumb containing leaked secrets -> must be redacted immediately
        engine
            .add_breadcrumb(
                100,
                "net".into(),
                "Header Bearer sk-proj-1234567890abcdefghij and AIzaSyDummyKey123456789012345".into(),
            )
            .unwrap();

        // Simulate crash (do NOT call end_app_session_cleanly)
        let second = engine.begin_app_session("sess-2".into()).unwrap();
        assert!(second.detected_unclean_exit);
        assert_eq!(second.last_session_id.as_deref(), Some("sess-1"));
        assert_eq!(second.last_breadcrumbs.len(), 1);
        assert!(!second.last_breadcrumbs[0].message.contains("sk-proj-"));
        assert!(!second.last_breadcrumbs[0].message.contains("AIzaSy"));

        let diag = engine
            .export_diagnostics("0.1.0".into(), "accessibility=granted".into())
            .unwrap();
        assert!(!diag.contains("sk-proj-"));
        assert!(!diag.contains("AIzaSy"));

        // Clean exit clears lock
        engine.end_app_session_cleanly().unwrap();
        let third = engine.begin_app_session("sess-3".into()).unwrap();
        assert!(!third.detected_unclean_exit);
    }

    #[test]
    fn memory_and_task_history_persist_across_restarts() {
        let tmp = tempfile::tempdir().unwrap();
        let dir = tmp.path().to_string_lossy().to_string();

        {
            let engine = ZoroEngine::new(dir.clone()).unwrap();
            engine
                .save_memory_note(MemoryNote {
                    id: "m1".into(),
                    key: "mom".into(),
                    value: "Priya (+91-98xxx)".into(),
                    updated_at_ms: 1000,
                })
                .unwrap();
            engine
                .save_task(TaskRecord {
                    id: "t1".into(),
                    instruction: "open youtube and play lofi".into(),
                    status: "completed".into(),
                    final_summary: "Playing lofi hip hop radio on YouTube.".into(),
                    created_at_ms: 1000,
                    updated_at_ms: 2000,
                    steps: vec![TaskStepRecord {
                        index: 1,
                        timestamp_ms: 1500,
                        summary: "Opened YouTube".into(),
                        action_kind: "LaunchApp".into(),
                        verified: true,
                        evidence: "Screen switched to youtube.".into(),
                        screenshot_path: None,
                    }],
                })
                .unwrap();
        }

        // Re-instantiate engine from same dir (simulating app restart)
        let engine2 = ZoroEngine::new(dir).unwrap();
        let notes = engine2.list_memory_notes().unwrap();
        assert_eq!(notes.len(), 1);
        assert_eq!(notes[0].key, "mom");
        let tasks = engine2.list_task_history().unwrap();
        assert_eq!(tasks.len(), 1);
        assert_eq!(tasks[0].steps.len(), 1);
    }
}
