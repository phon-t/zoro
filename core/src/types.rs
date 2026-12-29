use serde::{Deserialize, Serialize};

/// Generic provider presets only (no obscure test providers).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum ProviderPreset {
    OpenAi,
    Anthropic,
    Gemini,
    OpenRouter,
    Custom,
}

impl ProviderPreset {
    pub fn default_base_url(&self) -> &'static str {
        match self {
            ProviderPreset::OpenAi => "https://api.openai.com/v1",
            ProviderPreset::Anthropic => "https://api.anthropic.com/v1",
            ProviderPreset::Gemini => "https://generativelanguage.googleapis.com/v1beta/openai",
            ProviderPreset::OpenRouter => "https://openrouter.ai/api/v1",
            ProviderPreset::Custom => "",
        }
    }

    pub fn default_model(&self) -> &'static str {
        match self {
            ProviderPreset::OpenAi => "gpt-4o-mini",
            ProviderPreset::Anthropic => "claude-3-5-sonnet-latest",
            ProviderPreset::Gemini => "gemini-2.5-flash",
            ProviderPreset::OpenRouter => "openai/gpt-4o-mini",
            ProviderPreset::Custom => "default",
        }
    }

    pub fn display_name(&self) -> &'static str {
        match self {
            ProviderPreset::OpenAi => "OpenAI",
            ProviderPreset::Anthropic => "Anthropic",
            ProviderPreset::Gemini => "Gemini",
            ProviderPreset::OpenRouter => "OpenRouter",
            ProviderPreset::Custom => "Custom",
        }
    }
}

/// Provider configuration (API keys are NEVER stored in this struct or serialized to disk/logs).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ProviderConfig {
    pub id: String,
    pub preset: ProviderPreset,
    pub label: String,
    pub base_url: String,
    pub model: String,
    pub vision_enabled: bool,
    pub timeout_secs: u32,
    pub priority: u32,
}

/// Bounding rectangle in screen pixels.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ScreenRect {
    pub left: i32,
    pub top: i32,
    pub right: i32,
    pub bottom: i32,
}

impl ScreenRect {
    pub fn center_x(&self) -> i32 {
        (self.left + self.right) / 2
    }

    pub fn center_y(&self) -> i32 {
        (self.top + self.bottom) / 2
    }

    pub fn width(&self) -> i32 {
        (self.right - self.left).max(0)
    }

    pub fn height(&self) -> i32 {
        (self.bottom - self.top).max(0)
    }

    pub fn is_valid(&self) -> bool {
        self.width() > 0 && self.height() > 0
    }
}

/// Flattened accessibility UI tree node.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct UiNode {
    pub id: String,
    pub class_name: String,
    pub text: String,
    pub content_description: String,
    pub view_id: String,
    pub bounds: ScreenRect,
    pub clickable: bool,
    pub editable: bool,
    pub scrollable: bool,
    pub focused: bool,
}

/// Combined view of the phone screen at a point in time.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ScreenSnapshot {
    pub package_name: String,
    pub activity_name: String,
    pub screen_width: i32,
    pub screen_height: i32,
    pub timestamp_ms: u64,
    pub nodes: Vec<UiNode>,
    /// Optional downscaled JPEG frame encoded as base64. Stays in-memory for the task turn only.
    pub screenshot_base64: Option<String>,
    /// Perceptual/content hash of the screenshot for fast post-action diffing without storing raw bytes.
    pub screenshot_hash: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum GlobalActionKind {
    Home,
    Back,
    Recents,
    Notifications,
    QuickSettings,
    Screenshot,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum SystemToggleKind {
    Wifi,
    Bluetooth,
    Flashlight,
    AirplaneMode,
    DoNotDisturb,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum MediaControlKind {
    VolumeUp,
    VolumeDown,
    Mute,
    BrightnessUp,
    BrightnessDown,
    BrightnessSet,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum HandOffKind {
    LoginWall,
    OtpVerification,
    Captcha,
    Biometrics,
    PaymentPin,
}

/// Structured action schema executed by the platform actuator.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum AgentAction {
    Tap {
        x: i32,
        y: i32,
        target_label: String,
        node_id: Option<String>,
    },
    LongPress {
        x: i32,
        y: i32,
        target_label: String,
    },
    TypeText {
        text: String,
        target_node_id: Option<String>,
        clear_first: bool,
        submit: bool,
    },
    Backspace {
        count: u32,
    },
    ClearField {
        target_node_id: Option<String>,
    },
    PressEnter,
    Swipe {
        start_x: i32,
        start_y: i32,
        end_x: i32,
        end_y: i32,
        duration_ms: u32,
    },
    GlobalAction {
        kind: GlobalActionKind,
    },
    LaunchApp {
        app_name: String,
        package_hint: Option<String>,
    },
    OpenUrl {
        url: String,
    },
    WebSearch {
        query: String,
    },
    CallContact {
        recipient: String,
    },
    SendMessage {
        recipient: String,
        body: String,
        channel_hint: Option<String>,
    },
    SetTimer {
        seconds: u32,
        label: String,
    },
    SetAlarm {
        hour: u32,
        minute: u32,
        label: String,
    },
    SetReminder {
        title: String,
        when_hint: Option<String>,
    },
    ToggleSetting {
        setting: SystemToggleKind,
        enable: Option<bool>,
    },
    AdjustMedia {
        kind: MediaControlKind,
        percent: Option<u32>,
    },
    ShellOrDeepLink {
        uri_or_command: String,
    },
    CropZoom {
        region: ScreenRect,
        reason: String,
    },
    Wait {
        ms: u32,
    },
    AskUser {
        question: String,
        options: Vec<String>,
    },
    HandToUser {
        kind: HandOffKind,
        message: String,
    },
    Annotate {
        x: i32,
        y: i32,
        label: String,
        ttl_secs: u32,
    },
    Complete {
        summary: String,
    },
    Refuse {
        reason: String,
    },
}

/// Categories governed by the safety confirmation & task-lock system.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, uniffi::Enum)]
pub enum SafetyCategory {
    Safe,
    DeleteOrReset,
    FinancialOrPurchase,
    SendMessageOrEmail,
    PublicPost,
    UninstallOrSystem,
    ShellOrDeepLink,
}

impl SafetyCategory {
    pub fn human_label(&self) -> &'static str {
        match self {
            SafetyCategory::Safe => "Safe action",
            SafetyCategory::DeleteOrReset => "Delete or reset",
            SafetyCategory::FinancialOrPurchase => "Payment or purchase",
            SafetyCategory::SendMessageOrEmail => "Send message or email",
            SafetyCategory::PublicPost => "Post publicly",
            SafetyCategory::UninstallOrSystem => "Uninstall or system change",
            SafetyCategory::ShellOrDeepLink => "Deep link or shell command",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum ConfirmChoice {
    AllowOnce,
    AllowForTask,
    Deny,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum SafetyDecision {
    Allow,
    RequireConfirmation {
        category: SafetyCategory,
        summary: String,
        exact_target: String,
        risk_reason: String,
    },
    BlockedByTaskDeny {
        category: SafetyCategory,
        reason: String,
    },
    HandToUser {
        kind: HandOffKind,
        message: String,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct InstantCommandResult {
    pub action: AgentAction,
    pub human_summary: String,
    pub safety: SafetyDecision,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct GroundingCandidate {
    pub x: i32,
    pub y: i32,
    pub bounds: ScreenRect,
    pub node_id: String,
    pub matched_text: String,
    pub score: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ScreenDiff {
    pub changed: bool,
    pub package_changed: bool,
    pub screenshot_changed: bool,
    pub added_texts: Vec<String>,
    pub removed_texts: Vec<String>,
    pub evidence: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ChatMessage {
    pub role: String,
    pub content: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct PlannerTurnResult {
    pub action: AgentAction,
    pub status_line: String,
    pub safety: SafetyDecision,
    pub answered_by: Option<String>,
    pub used_instant_command: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum VerificationOutcome {
    Verified { evidence: String },
    RetryWithCropZoom { region: ScreenRect, message: String },
    StuckAskUser { question: String, options: Vec<String> },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct MemoryNote {
    pub id: String,
    pub key: String,
    pub value: String,
    pub updated_at_ms: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct TaskStepRecord {
    pub index: u32,
    pub timestamp_ms: u64,
    pub summary: String,
    pub action_kind: String,
    pub verified: bool,
    pub evidence: String,
    pub screenshot_path: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct TaskRecord {
    pub id: String,
    pub instruction: String,
    pub status: String,
    pub final_summary: String,
    pub created_at_ms: u64,
    pub updated_at_ms: u64,
    pub steps: Vec<TaskStepRecord>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct BreadcrumbEntry {
    pub timestamp_ms: u64,
    pub category: String,
    pub message: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct CrashReport {
    pub detected_unclean_exit: bool,
    pub last_session_id: Option<String>,
    pub last_breadcrumbs: Vec<BreadcrumbEntry>,
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum ZoroError {
    #[error("Provider error: {msg}")]
    Provider { msg: String },
    #[error("All providers failed or timed out: {msg}")]
    AllProvidersFailed { msg: String },
    #[error("Storage error: {msg}")]
    Storage { msg: String },
    #[error("Invalid input: {msg}")]
    InvalidInput { msg: String },
}
