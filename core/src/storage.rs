use crate::types::*;
use regex::Regex;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::OnceLock;

/// Redacts API keys, bearer tokens, and secrets before logs/diagnostics are saved or exported.
/// Keys belong in Android Keystore / iOS Keychain ONLY — never in logs, exports, or screenshots.
pub fn redact_secrets(input: &str) -> String {
    static PATTERNS: OnceLock<Vec<(Regex, &'static str)>> = OnceLock::new();
    let patterns = PATTERNS.get_or_init(|| {
        vec![
            (
                Regex::new(r"sk-ant-[A-Za-z0-9_\-]{12,}").unwrap(),
                "[REDACTED_KEY]",
            ),
            (
                Regex::new(r"sk-or-v1-[A-Za-z0-9_\-]{12,}").unwrap(),
                "[REDACTED_KEY]",
            ),
            (
                Regex::new(r"sk-(?:proj-)?[A-Za-z0-9_\-]{16,}").unwrap(),
                "[REDACTED_KEY]",
            ),
            (
                Regex::new(r"AIza[0-9A-Za-z\-_]{20,}").unwrap(),
                "[REDACTED_KEY]",
            ),
            (
                Regex::new(r"(?i)(Bearer\s+)[A-Za-z0-9\-._~+/]+=*").unwrap(),
                "$1[REDACTED_TOKEN]",
            ),
            (
                Regex::new(r#"(?i)("(?:api_?key|x-api-key|token|secret|authorization)"\s*:\s*")[^"]+""#)
                    .unwrap(),
                r#"$1[REDACTED]""#,
            ),
            (
                Regex::new(r"(?i)(api_?key=)[^\s&]+").unwrap(),
                "$1[REDACTED]",
            ),
        ]
    });

    let mut out = input.to_string();
    for (re, replacement) in patterns {
        out = re.replace_all(&out, *replacement).into_owned();
    }
    out
}

/// Persistent local store for memory notes, task history, and crash breadcrumbs.
pub struct ZoroStore {
    root_dir: PathBuf,
}

impl ZoroStore {
    pub fn new(root_dir: impl AsRef<Path>) -> Result<Self, ZoroError> {
        let dir = root_dir.as_ref().to_path_buf();
        fs::create_dir_all(&dir).map_err(|e| ZoroError::Storage {
            msg: format!("Failed to create data dir: {}", e),
        })?;
        Ok(Self { root_dir: dir })
    }

    fn memory_path(&self) -> PathBuf {
        self.root_dir.join("memory_notes.json")
    }

    fn history_path(&self) -> PathBuf {
        self.root_dir.join("task_history.json")
    }

    fn breadcrumbs_path(&self) -> PathBuf {
        self.root_dir.join("breadcrumbs.json")
    }

    fn session_lock_path(&self) -> PathBuf {
        self.root_dir.join("active_session.lock")
    }

    // ---- Memory notes CRUD ----

    pub fn load_memory_notes(&self) -> Result<Vec<MemoryNote>, ZoroError> {
        let path = self.memory_path();
        if !path.exists() {
            return Ok(Vec::new());
        }
        let data = fs::read_to_string(&path).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })?;
        serde_json::from_str(&data).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })
    }

    pub fn upsert_memory_note(&self, note: MemoryNote) -> Result<Vec<MemoryNote>, ZoroError> {
        let mut notes = self.load_memory_notes()?;
        let sanitized = MemoryNote {
            id: if note.id.is_empty() {
                uuid::Uuid::new_v4().to_string()
            } else {
                note.id
            },
            key: redact_secrets(&note.key),
            value: redact_secrets(&note.value),
            updated_at_ms: note.updated_at_ms,
        };

        if let Some(existing) = notes.iter_mut().find(|n| n.id == sanitized.id) {
            *existing = sanitized;
        } else {
            notes.push(sanitized);
        }
        self.write_json(&self.memory_path(), &notes)?;
        Ok(notes)
    }

    pub fn delete_memory_note(&self, id: &str) -> Result<Vec<MemoryNote>, ZoroError> {
        let mut notes = self.load_memory_notes()?;
        notes.retain(|n| n.id != id);
        self.write_json(&self.memory_path(), &notes)?;
        Ok(notes)
    }

    // ---- Task History ----

    pub fn load_task_history(&self) -> Result<Vec<TaskRecord>, ZoroError> {
        let path = self.history_path();
        if !path.exists() {
            return Ok(Vec::new());
        }
        let data = fs::read_to_string(&path).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })?;
        serde_json::from_str(&data).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })
    }

    pub fn save_task_record(&self, mut record: TaskRecord) -> Result<(), ZoroError> {
        record.instruction = redact_secrets(&record.instruction);
        record.final_summary = redact_secrets(&record.final_summary);
        for step in &mut record.steps {
            step.summary = redact_secrets(&step.summary);
            step.evidence = redact_secrets(&step.evidence);
        }

        let mut history = self.load_task_history()?;
        if let Some(existing) = history.iter_mut().find(|t| t.id == record.id) {
            *existing = record;
        } else {
            history.insert(0, record);
        }
        // Keep latest 200 tasks
        history.truncate(200);
        self.write_json(&self.history_path(), &history)
    }

    pub fn delete_task_record(&self, task_id: &str) -> Result<Vec<TaskRecord>, ZoroError> {
        let mut history = self.load_task_history()?;
        history.retain(|t| t.id != task_id);
        self.write_json(&self.history_path(), &history)?;
        Ok(history)
    }

    pub fn clear_all_data(&self) -> Result<(), ZoroError> {
        for p in [
            self.memory_path(),
            self.history_path(),
            self.breadcrumbs_path(),
            self.session_lock_path(),
        ] {
            if p.exists() {
                let _ = fs::remove_file(p);
            }
        }
        Ok(())
    }

    // ---- Crash Breadcrumbs & Unclean-Exit Detection (never die silently) ----

    pub fn mark_session_started(&self, session_id: &str) -> Result<CrashReport, ZoroError> {
        let lock_path = self.session_lock_path();
        let report = if lock_path.exists() {
            let previous_id = fs::read_to_string(&lock_path).ok();
            let last_breadcrumbs = self.load_breadcrumbs().unwrap_or_default();
            CrashReport {
                detected_unclean_exit: true,
                last_session_id: previous_id.map(|s| s.trim().to_string()),
                last_breadcrumbs,
            }
        } else {
            CrashReport {
                detected_unclean_exit: false,
                last_session_id: None,
                last_breadcrumbs: Vec::new(),
            }
        };

        fs::write(&lock_path, session_id).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })?;
        Ok(report)
    }

    pub fn mark_session_clean_exit(&self) -> Result<(), ZoroError> {
        let lock_path = self.session_lock_path();
        if lock_path.exists() {
            fs::remove_file(&lock_path).map_err(|e| ZoroError::Storage {
                msg: e.to_string(),
            })?;
        }
        Ok(())
    }

    pub fn record_breadcrumb(&self, entry: BreadcrumbEntry) -> Result<(), ZoroError> {
        let mut items = self.load_breadcrumbs().unwrap_or_default();
        items.push(BreadcrumbEntry {
            timestamp_ms: entry.timestamp_ms,
            category: redact_secrets(&entry.category),
            message: redact_secrets(&entry.message),
        });
        // Ring buffer of last 100 breadcrumbs
        if items.len() > 100 {
            let drain = items.len() - 100;
            items.drain(0..drain);
        }
        self.write_json(&self.breadcrumbs_path(), &items)
    }

    pub fn load_breadcrumbs(&self) -> Result<Vec<BreadcrumbEntry>, ZoroError> {
        let path = self.breadcrumbs_path();
        if !path.exists() {
            return Ok(Vec::new());
        }
        let data = fs::read_to_string(&path).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })?;
        serde_json::from_str(&data).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })
    }

    /// Builds a redacted diagnostics export bundle safe for sharing.
    pub fn export_redacted_diagnostics(&self, app_version: &str, permissions_summary: &str) -> Result<String, ZoroError> {
        let breadcrumbs = self.load_breadcrumbs().unwrap_or_default();
        let history = self.load_task_history().unwrap_or_default();
        let bundle = serde_json::json!({
            "app": "Zoro",
            "version": app_version,
            "permissions": redact_secrets(permissions_summary),
            "task_count": history.len(),
            "breadcrumbs": breadcrumbs,
        });
        let raw = serde_json::to_string_pretty(&bundle).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })?;
        Ok(redact_secrets(&raw))
    }

    fn write_json<T: serde::Serialize>(&self, path: &Path, value: &T) -> Result<(), ZoroError> {
        let tmp = path.with_extension("json.tmp");
        let serialized = serde_json::to_string_pretty(value).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })?;
        fs::write(&tmp, serialized).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })?;
        fs::rename(&tmp, path).map_err(|e| ZoroError::Storage {
            msg: e.to_string(),
        })
    }
}
