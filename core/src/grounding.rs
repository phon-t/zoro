use crate::types::*;
use std::collections::HashSet;

/// Finds the best matching Accessibility UI-tree node for a target label/query.
/// Always prefers exact UI-tree bounds over vision coordinate guesses.
pub fn find_best_ui_node(screen: &ScreenSnapshot, query: &str) -> Option<GroundingCandidate> {
    let q = query.trim().to_lowercase();
    if q.is_empty() || screen.nodes.is_empty() {
        return None;
    }

    let query_tokens: Vec<&str> = q.split_whitespace().filter(|t| t.len() > 1).collect();
    let mut best: Option<GroundingCandidate> = None;

    for node in &screen.nodes {
        if !node.bounds.is_valid() {
            continue;
        }
        let text = node.text.trim();
        let desc = node.content_description.trim();
        let view_id = node.view_id.trim();

        let text_l = text.to_lowercase();
        let desc_l = desc.to_lowercase();
        let id_l = view_id.to_lowercase();

        let mut score: u32 = 0;

        if text_l == q || desc_l == q {
            score += 100;
        } else if (!text_l.is_empty() && text_l.contains(&q))
            || (!desc_l.is_empty() && desc_l.contains(&q))
        {
            score += 75;
        } else if !id_l.is_empty() && id_l.contains(&q) {
            score += 55;
        } else if !query_tokens.is_empty() {
            let combined = format!("{} {} {}", text_l, desc_l, id_l);
            let matched = query_tokens
                .iter()
                .filter(|t| combined.contains(**t))
                .count() as u32;
            if matched > 0 {
                score += (matched * 50) / (query_tokens.len() as u32);
            }
        }

        if score == 0 {
            continue;
        }

        // Strongly prefer interactive elements (clickable/editable)
        if node.clickable {
            score += 20;
        }
        if node.editable {
            score += 10;
        }
        // Slight penalty for giant container bounds that wrap the entire screen
        let area = (node.bounds.width() as i64) * (node.bounds.height() as i64);
        let screen_area = (screen.screen_width.max(1) as i64) * (screen.screen_height.max(1) as i64);
        if area * 10 > screen_area * 8 {
            score = score.saturating_sub(25);
        }

        let matched_text = if !text.is_empty() {
            text.to_string()
        } else if !desc.is_empty() {
            desc.to_string()
        } else {
            view_id.to_string()
        };

        let candidate = GroundingCandidate {
            x: node.bounds.center_x(),
            y: node.bounds.center_y(),
            bounds: node.bounds.clone(),
            node_id: node.id.clone(),
            matched_text,
            score,
        };

        if best.as_ref().map(|b| candidate.score > b.score).unwrap_or(true) {
            best = Some(candidate);
        }
    }

    best.filter(|c| c.score >= 40)
}

/// Returns true when the UI tree is empty or lacks interactive nodes (e.g., games, canvas, images),
/// indicating vision grounding should be used.
pub fn needs_vision_grounding(screen: &ScreenSnapshot) -> bool {
    if screen.nodes.is_empty() {
        return true;
    }
    let meaningful = screen
        .nodes
        .iter()
        .filter(|n| {
            n.bounds.is_valid()
                && (!n.text.trim().is_empty()
                    || !n.content_description.trim().is_empty()
                    || n.clickable
                    || n.editable)
        })
        .count();
    meaningful < 2
}

/// Computes a centered crop/zoom region around a missed tap for retry grounding.
pub fn crop_region_around(x: i32, y: i32, screen_width: i32, screen_height: i32) -> ScreenRect {
    let w = screen_width.max(100);
    let h = screen_height.max(100);
    let crop_w = (w / 2).max(200).min(w);
    let crop_h = (h / 3).max(200).min(h);

    let left = (x - crop_w / 2).clamp(0, w - crop_w);
    let top = (y - crop_h / 2).clamp(0, h - crop_h);
    ScreenRect {
        left,
        top,
        right: left + crop_w,
        bottom: top + crop_h,
    }
}

/// Verifies whether an action actually changed the screen state using UI-tree + screenshot hash diff.
/// Never claims done without concrete evidence.
pub fn diff_screens(before: &ScreenSnapshot, after: &ScreenSnapshot) -> ScreenDiff {
    let package_changed = before.package_name != after.package_name
        || before.activity_name != after.activity_name;

    let screenshot_changed = match (&before.screenshot_hash, &after.screenshot_hash) {
        (Some(a), Some(b)) => a != b,
        _ => false,
    };

    let before_texts: HashSet<String> = extract_visible_labels(before);
    let after_texts: HashSet<String> = extract_visible_labels(after);

    let mut added_texts: Vec<String> = after_texts.difference(&before_texts).cloned().collect();
    let mut removed_texts: Vec<String> = before_texts.difference(&after_texts).cloned().collect();
    added_texts.sort();
    removed_texts.sort();

    let focus_changed = before.nodes.iter().find(|n| n.focused).map(|n| &n.id)
        != after.nodes.iter().find(|n| n.focused).map(|n| &n.id);

    let changed = package_changed
        || screenshot_changed
        || !added_texts.is_empty()
        || !removed_texts.is_empty()
        || focus_changed;

    let evidence = if package_changed {
        format!(
            "Screen switched from {} to {}.",
            short_pkg(&before.package_name),
            short_pkg(&after.package_name)
        )
    } else if !added_texts.is_empty() {
        let preview: Vec<&str> = added_texts.iter().take(3).map(|s| s.as_str()).collect();
        format!("New content appeared: {}.", preview.join(", "))
    } else if focus_changed {
        "Input focus moved to a new field.".into()
    } else if screenshot_changed {
        "Visual screen content updated.".into()
    } else if !removed_texts.is_empty() {
        "Previous element dismissed from screen.".into()
    } else {
        "No screen change detected.".into()
    };

    ScreenDiff {
        changed,
        package_changed,
        screenshot_changed,
        added_texts: added_texts.into_iter().take(12).collect(),
        removed_texts: removed_texts.into_iter().take(12).collect(),
        evidence,
    }
}

/// Evaluates post-action verification with crop/zoom retry once, then asks user after 2 misses.
pub fn evaluate_verification(
    before: &ScreenSnapshot,
    after: &ScreenSnapshot,
    last_action: &AgentAction,
    consecutive_misses: u32,
) -> VerificationOutcome {
    let diff = diff_screens(before, after);
    if diff.changed {
        return VerificationOutcome::Verified {
            evidence: diff.evidence,
        };
    }

    if consecutive_misses == 0 {
        if let AgentAction::Tap { x, y, .. } | AgentAction::LongPress { x, y, .. } = last_action {
            let region = crop_region_around(*x, *y, after.screen_width, after.screen_height);
            return VerificationOutcome::RetryWithCropZoom {
                region,
                message: "Nothing changed after that tap — zooming in to re-check coordinates."
                    .into(),
            };
        }
    }

    let visible_summary = summarize_screen_for_user(after);
    VerificationOutcome::StuckAskUser {
        question: format!(
            "Nothing changed on screen after retrying. I currently see {}. What would you like me to tap or do next?",
            visible_summary
        ),
        options: vec![
            "Try again".into(),
            "I'll do this step".into(),
            "Stop task".into(),
        ],
    }
}

fn extract_visible_labels(snap: &ScreenSnapshot) -> HashSet<String> {
    snap.nodes
        .iter()
        .filter_map(|n| {
            let label = if !n.text.trim().is_empty() {
                n.text.trim()
            } else {
                n.content_description.trim()
            };
            if label.is_empty() {
                None
            } else {
                Some(label.to_string())
            }
        })
        .collect()
}

fn short_pkg(pkg: &str) -> &str {
    pkg.rsplit('.').next().unwrap_or(pkg)
}

pub fn summarize_screen_for_user(snap: &ScreenSnapshot) -> String {
    let app = short_pkg(&snap.package_name);
    let labels: Vec<&str> = snap
        .nodes
        .iter()
        .filter_map(|n| {
            let t = n.text.trim();
            if t.is_empty() { None } else { Some(t) }
        })
        .take(4)
        .collect();
    if labels.is_empty() {
        format!("{}", app)
    } else {
        format!("{} ({})", app, labels.join(", "))
    }
}
