use crate::grounding::{evaluate_verification, find_best_ui_node, needs_vision_grounding};
use crate::instant::parse_instant_command;
use crate::provider::{
    call_with_fallback, parse_planner_response, sanitize_status_line, HttpProviderTransport,
    ProviderRequest, ProviderTransport,
};
use crate::safety::{SafetyEngine, TaskSafetyState};
use crate::types::*;

/// Builds the system prompt for Zoro's autonomous computer-use planner + conversational companion.
pub fn build_agent_system_prompt(memory_notes: &[MemoryNote]) -> String {
    let mut prompt = String::from(
        "You are Zoro, an autonomous AI phone assistant and helpful companion.\n\
         You receive the user's latest message, prior conversation context, and the live Android UI tree \
         (each node shows [id], label, center @(cx,cy), and flags click/edit/focus).\n\n\
         Respond with ONLY a single JSON object (no markdown commentary outside JSON).\n\n\
         ACTIONS:\n\
         - Conversational reply OR goal verified complete:\n\
           {\"action\":\"complete\",\"summary\":\"Your helpful natural reply or 1-sentence result.\",\"status\":\"Done.\"}\n\
         - Open an app:\n\
           {\"action\":\"launch_app\",\"app_name\":\"YouTube\",\"status\":\"Opening YouTube.\"}\n\
         - Tap a UI element (ALWAYS pass node_id from the screen list whenever a matching element exists!):\n\
           {\"action\":\"tap\",\"node_id\":\"n12\",\"target\":\"Search\",\"x\":940,\"y\":160,\"status\":\"Tapping Search.\"}\n\
         - Type into a text field (set clear_first:true to replace hint/old text, submit:true to press Search/Enter right after!):\n\
           {\"action\":\"type_text\",\"text\":\"lofi\",\"node_id\":\"n4\",\"clear_first\":true,\"submit\":true,\"status\":\"Searching for lofi.\"}\n\
         - Delete characters or clear a field:\n\
           {\"action\":\"backspace\",\"count\":4,\"status\":\"Deleting characters.\"}\n\
           {\"action\":\"clear_field\",\"node_id\":\"n4\",\"status\":\"Clearing text field.\"}\n\
         - Press keyboard Enter / Search:\n\
           {\"action\":\"press_enter\",\"status\":\"Submitting search.\"}\n\
         - Scroll / swipe:\n\
           {\"action\":\"swipe\",\"start_x\":540,\"start_y\":1600,\"end_x\":540,\"end_y\":600,\"duration_ms\":320,\"status\":\"Scrolling down.\"}\n\
         - System navigation (back, home, recents):\n\
           {\"action\":\"global_action\",\"kind\":\"back\",\"status\":\"Going back.\"}\n\
         - Wait briefly for page load:\n\
           {\"action\":\"wait\",\"ms\":1200,\"status\":\"Waiting for screen to load.\"}\n\
         - Ask user when genuinely ambiguous:\n\
           {\"action\":\"ask_user\",\"question\":\"Which contact did you mean?\",\"options\":[\"Mom\",\"Rounit\"]}\n\n\
         CRITICAL RULES:\n\
         1. BE AUTONOMOUS: For multi-step tasks (e.g. 'open YouTube and play lofi'), keep taking steps \
            (launch_app -> tap Search -> type_text with clear_first:true & submit:true -> tap first video) \
            until you actually SEE on the current screen that the FULL task is done! Do NOT return 'complete' after only step 1.\n\
         2. BE A GREAT CHAT PARTNER: If the user is chatting ('hey', asking a question, telling you preferences \
            like 'don't click ads'), reply warmly and naturally via action:'complete' and remember their instructions.\n\
         3. ACCURATE TAPPING: Always pick the exact [node_id] and @(cx,cy) from the current screen list. Never invent random coordinates.\n\
         4. ACCURATE TYPING: Always use clear_first:true when replacing search/input text so hint text is never mixed in. Use submit:true for search bars.\n\
         5. Keep 'status' short, natural, and human. Never mention model names or step numbers.\n",
    );

    if !memory_notes.is_empty() {
        prompt.push_str("\nUser memory notes:\n");
        for note in memory_notes.iter().take(12) {
            prompt.push_str(&format!("- {}: {}\n", note.key, note.value));
        }
    }

    prompt
}

/// Formats a compact, exact UI-tree prompt showing each visible node's exact center @(cx,cy).
pub fn format_screen_context(screen: &ScreenSnapshot) -> String {
    if SafetyEngine::is_private_screen(screen) {
        return format!(
            "Screen: {} ({}x{}). [Private/sensitive screen — UI text redacted.]",
            screen.package_name, screen.screen_width, screen.screen_height
        );
    }

    let mut out = format!(
        "Screen: {} / {} ({}x{} px)\n",
        screen.package_name, screen.activity_name, screen.screen_width, screen.screen_height
    );

    if needs_vision_grounding(screen) {
        out.push_str("UI tree is sparse; use vision coordinates in full screen pixels if image is attached.\n");
    }

    for node in screen.nodes.iter().take(100) {
        let label = if !node.text.trim().is_empty() {
            node.text.trim()
        } else if !node.content_description.trim().is_empty() {
            node.content_description.trim()
        } else if !node.view_id.trim().is_empty() {
            node.view_id.trim()
        } else if node.editable {
            "(text field)"
        } else {
            continue;
        };

        let mut flags = String::new();
        if node.clickable {
            flags.push_str(" click");
        }
        if node.editable {
            flags.push_str(" edit");
        }
        if node.focused {
            flags.push_str(" focus");
        }
        if node.scrollable {
            flags.push_str(" scroll");
        }

        out.push_str(&format!(
            "[{}] \"{}\" @({},{}) [{},{},{},{}]{}\n",
            node.id,
            label.chars().take(70).collect::<String>(),
            node.bounds.center_x(),
            node.bounds.center_y(),
            node.bounds.left,
            node.bounds.top,
            node.bounds.right,
            node.bounds.bottom,
            flags
        ));
    }

    out
}

/// Stateful controller for a continuous conversation + multi-step task session.
pub struct AgentSession {
    pub instruction: String,
    pub safety_state: TaskSafetyState,
    pub history: Vec<ChatMessage>,
    pub consecutive_misses: u32,
    pub user_driving: bool,
    pub stopped: bool,
    pub step_count: u32,
    pub turn_step_count: u32,
}

impl AgentSession {
    pub fn new(instruction: String) -> Self {
        Self {
            instruction,
            safety_state: TaskSafetyState::default(),
            history: Vec::new(),
            consecutive_misses: 0,
            user_driving: false,
            stopped: false,
            step_count: 0,
            turn_step_count: 0,
        }
    }

    /// Continues the SAME conversation with a new user instruction or mid-task steering message,
    /// preserving all prior chat context & user rules (e.g. "don't click ads").
    pub fn set_next_instruction(&mut self, instruction: String) {
        self.instruction = instruction;
        self.stopped = false;
        self.user_driving = false;
        self.consecutive_misses = 0;
        self.turn_step_count = 0;
    }

    pub fn set_user_driving(&mut self, driving: bool) {
        self.user_driving = driving;
    }

    pub fn stop(&mut self) {
        self.stopped = true;
    }

    pub fn record_safety_choice(&mut self, category: SafetyCategory, choice: ConfirmChoice) {
        self.safety_state.record_choice(category, choice);
    }

    /// Runs one planning step using instant commands first (offline, <1ms, no key),
    /// then falls back to the configured provider chain.
    pub fn plan_next_step<T: ProviderTransport>(
        &mut self,
        transport: &T,
        providers: &[(ProviderConfig, String)],
        screen: Option<&ScreenSnapshot>,
        memory_notes: &[MemoryNote],
    ) -> Result<PlannerTurnResult, ZoroError> {
        if self.stopped {
            return Ok(PlannerTurnResult {
                action: AgentAction::Complete {
                    summary: "Stopped.".into(),
                },
                status_line: "Stopped.".into(),
                safety: SafetyDecision::Allow,
                answered_by: None,
                used_instant_command: false,
            });
        }

        if self.user_driving {
            return Ok(PlannerTurnResult {
                action: AgentAction::Wait { ms: 1000 },
                status_line: "You're driving — tap to resume.".into(),
                safety: SafetyDecision::Allow,
                answered_by: None,
                used_instant_command: false,
            });
        }

        // 1. Check handoff walls (Login, OTP, CAPTCHA, Biometrics, Payment PIN) immediately
        if let Some(snap) = screen {
            if let Some((kind, message)) = SafetyEngine::detect_handoff_screen(snap) {
                return Ok(PlannerTurnResult {
                    action: AgentAction::HandToUser {
                        kind: kind.clone(),
                        message: message.clone(),
                    },
                    status_line: message.clone(),
                    safety: SafetyDecision::HandToUser { kind, message },
                    answered_by: None,
                    used_instant_command: false,
                });
            }
        }

        // 2. On first step of a new instruction, check offline instant command parser (<1ms, works without API key)
        if self.turn_step_count == 0 {
            if let Some(instant) = parse_instant_command(&self.instruction) {
                let safety = SafetyEngine::evaluate(
                    &instant.action,
                    &self.instruction,
                    screen,
                    &self.safety_state,
                );
                self.step_count += 1;
                self.turn_step_count += 1;
                self.history.push(ChatMessage {
                    role: "user".into(),
                    content: self.instruction.clone(),
                });
                self.history.push(ChatMessage {
                    role: "assistant".into(),
                    content: instant.human_summary.clone(),
                });
                return Ok(PlannerTurnResult {
                    action: instant.action,
                    status_line: instant.human_summary,
                    safety,
                    answered_by: None,
                    used_instant_command: true,
                });
            }
        }

        // 3. Build LLM request with fresh UI tree + continuous conversation history
        let system_prompt = build_agent_system_prompt(memory_notes);
        let screen_ctx = screen
            .map(format_screen_context)
            .unwrap_or_else(|| "No screen snapshot available.".into());

        let user_turn = if self.turn_step_count == 0 {
            format!(
                "User message: {}\n\nCurrent screen:\n{}",
                self.instruction, screen_ctx
            )
        } else {
            format!(
                "Continue task: {}\nStep {} result is now visible. What is the next action? (Only return 'complete' when the full goal is achieved on screen.)\n\nCurrent screen:\n{}",
                self.instruction, self.turn_step_count, screen_ctx
            )
        };

        self.history.push(ChatMessage {
            role: "user".into(),
            content: user_turn,
        });

        const MAX_HISTORY: usize = 16;
        if self.history.len() > MAX_HISTORY {
            let drop = self.history.len() - MAX_HISTORY;
            self.history.drain(0..drop);
        }

        let screenshot_base64 = screen.and_then(|s| {
            if SafetyEngine::is_private_screen(s) {
                None
            } else {
                s.screenshot_base64.clone()
            }
        });

        let req = ProviderRequest {
            system_prompt,
            messages: self.history.clone(),
            screenshot_base64,
        };

        let response = call_with_fallback(transport, providers, &req)?;
        self.history.push(ChatMessage {
            role: "assistant".into(),
            content: response.raw_text.clone(),
        });

        let mut parsed = match parse_planner_response(&response.raw_text) {
            Ok(p) => p,
            Err(_) => {
                let summary = sanitize_status_line(&response.raw_text);
                crate::provider::ParsedPlan {
                    action: AgentAction::Complete {
                        summary: summary.clone(),
                    },
                    status_line: summary,
                }
            }
        };

        // 4. Exact Tap grounding:
        //    Priority 1: Exact node_id lookup in screen.nodes!
        //    Priority 2: Fuzzy UI-tree match by target_label!
        //    Priority 3: Clamp LLM coordinates strictly inside screen bounds.
        if let Some(snap) = screen {
            if let AgentAction::Tap {
                ref mut x,
                ref mut y,
                ref target_label,
                ref mut node_id,
            } = parsed.action
            {
                let by_id = node_id.as_ref().and_then(|id| {
                    snap.nodes
                        .iter()
                        .find(|n| n.id == *id && n.bounds.is_valid())
                });

                if let Some(exact_node) = by_id {
                    *x = exact_node.bounds.center_x();
                    *y = exact_node.bounds.center_y();
                } else if let Some(exact) = find_best_ui_node(snap, target_label) {
                    *x = exact.x;
                    *y = exact.y;
                    *node_id = Some(exact.node_id);
                } else if snap.screen_width > 0 && snap.screen_height > 0 {
                    *x = (*x).clamp(8, snap.screen_width - 8);
                    *y = (*y).clamp(8, snap.screen_height - 8);
                }
            }
        }

        // 5. Evaluate safety classification (no loopholes)
        let safety = SafetyEngine::evaluate(
            &parsed.action,
            &self.instruction,
            screen,
            &self.safety_state,
        );

        self.step_count += 1;
        self.turn_step_count += 1;
        let answered_by = if response.used_fallback {
            Some(format!("Answered by {}", response.provider_label))
        } else {
            None
        };

        Ok(PlannerTurnResult {
            action: parsed.action,
            status_line: parsed.status_line,
            safety,
            answered_by,
            used_instant_command: false,
        })
    }

    pub fn verify_after_action(
        &mut self,
        before: &ScreenSnapshot,
        after: &ScreenSnapshot,
        last_action: &AgentAction,
    ) -> VerificationOutcome {
        let outcome = evaluate_verification(before, after, last_action, self.consecutive_misses);
        match outcome {
            VerificationOutcome::Verified { .. } => {
                self.consecutive_misses = 0;
            }
            VerificationOutcome::RetryWithCropZoom { .. } => {
                self.consecutive_misses += 1;
            }
            VerificationOutcome::StuckAskUser { .. } => {
                self.consecutive_misses += 1;
            }
        }
        outcome
    }
}

pub fn plan_step_live(
    session: &mut AgentSession,
    providers: &[(ProviderConfig, String)],
    screen: Option<&ScreenSnapshot>,
    memory_notes: &[MemoryNote],
) -> Result<PlannerTurnResult, ZoroError> {
    let transport = HttpProviderTransport;
    session.plan_next_step(&transport, providers, screen, memory_notes)
}
