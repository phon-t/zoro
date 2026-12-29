package app.zoro.agent.agent

import android.content.Context
import android.speech.tts.TextToSpeech
import app.zoro.agent.actuator.ActionExecutor
import app.zoro.agent.actuator.ExecResult
import app.zoro.agent.actuator.ZoroAccessibilityService
import app.zoro.agent.data.ProviderUiConfig
import app.zoro.agent.data.ZoroPreferencesRepository
import app.zoro.agent.data.ZoroSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.zoro_core.AgentAction
import uniffi.zoro_core.ConfirmChoice
import uniffi.zoro_core.MemoryNote
import uniffi.zoro_core.ProviderConfig
import uniffi.zoro_core.ProviderPreset
import uniffi.zoro_core.SafetyCategory
import uniffi.zoro_core.SafetyDecision
import uniffi.zoro_core.ScreenSnapshot
import uniffi.zoro_core.TaskRecord
import uniffi.zoro_core.TaskStepRecord
import uniffi.zoro_core.VerificationOutcome
import uniffi.zoro_core.ZoroEngine
import uniffi.zoro_core.ZoroException
import java.util.Locale
import java.util.UUID

enum class TaskPhase { IDLE, RUNNING, WAITING_CONFIRM, WAITING_ANSWER, HANDOFF, USER_DRIVING, STALLED, DONE, FAILED, CANCELLED }

data class ChatBubble(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val verified: Boolean? = null
)

data class PendingConfirm(
    val category: SafetyCategory,
    val summary: String,
    val exactTarget: String,
    val riskReason: String
)

data class PendingQuestion(val question: String, val options: List<String>)

data class LiveStep(
    val index: Int,
    val summary: String,
    val actionKind: String,
    val verified: Boolean?,
    val evidence: String,
    val thumbnailBase64: String? = null
)

/** Brief subtle tap feedback pulse (~650ms) — never lingers on screen. */
data class TapPulse(
    val id: String,
    val x: Int,
    val y: Int,
    val expiresAtMs: Long
)

/** Explicit informational on-screen note (default 24s TTL, closable). */
data class ScreenAnnotation(
    val id: String,
    val x: Int,
    val y: Int,
    val label: String,
    val expiresAtMs: Long
)

data class TaskUiState(
    val taskId: String = "",
    val instruction: String = "",
    val phase: TaskPhase = TaskPhase.IDLE,
    val statusLine: String = "",
    val answeredBy: String? = null,
    val messages: List<ChatBubble> = emptyList(),
    val steps: List<LiveStep> = emptyList(),
    val startedAtMs: Long = 0L,
    val finishedAtMs: Long = 0L,
    val finalSummary: String = "",
    val finalVerified: Boolean? = null,
    val pendingConfirm: PendingConfirm? = null,
    val pendingQuestion: PendingQuestion? = null,
    val handoffMessage: String? = null,
    val error: String? = null,
    val canSwitchProvider: Boolean = false,
    val tapPulses: List<TapPulse> = emptyList(),
    val annotations: List<ScreenAnnotation> = emptyList()
) {
    val isActive: Boolean
        get() = phase in setOf(
            TaskPhase.RUNNING, TaskPhase.WAITING_CONFIRM, TaskPhase.WAITING_ANSWER,
            TaskPhase.HANDOFF, TaskPhase.USER_DRIVING, TaskPhase.STALLED
        )
}

/**
 * Continuous autonomous agent loop + persistent multi-turn chat companion.
 * - Remembers prior conversation context & user rules across turns until "New task".
 * - Supports live mid-task steering (send a message while running to guide the next step!).
 * - Keeps tap feedback subtle & ephemeral (650ms), separate from explicit 24s notes.
 */
class AgentController(
    private val appContext: Context,
    private val engine: ZoroEngine,
    private val prefs: ZoroPreferencesRepository,
    private val executor: ActionExecutor = ActionExecutor(appContext)
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(TaskUiState())
    val state: StateFlow<TaskUiState> = _state.asStateFlow()

    private var job: Job? = null
    private var confirmSignal: CompletableDeferred<ConfirmChoice>? = null
    private var answerSignal: CompletableDeferred<String>? = null
    private var resumeSignal: CompletableDeferred<Unit>? = null
    private var retrySignal: CompletableDeferred<String?>? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        ZoroAccessibilityService.onUserTouchDetected = { scope.launch { onUserTouch() } }
        scope.launch {
            // Fast 150ms sweep so tap pulses vanish cleanly right after each tap
            while (isActive) {
                delay(150)
                val now = System.currentTimeMillis()
                _state.update { s ->
                    val prunePulses = s.tapPulses.any { it.expiresAtMs <= now }
                    val pruneNotes = s.annotations.any { it.expiresAtMs <= now }
                    if (prunePulses || pruneNotes) {
                        s.copy(
                            tapPulses = if (prunePulses) s.tapPulses.filter { it.expiresAtMs > now } else s.tapPulses,
                            annotations = if (pruneNotes) s.annotations.filter { it.expiresAtMs > now } else s.annotations
                        )
                    } else s
                }
            }
        }
    }

    /**
     * Sends an instruction or live steering message:
     * - If Zoro is currently running, injects the message directly into the active session so you
     *   can guide it mid-task ("no, tap the second one", "don't click ads")!
     * - If idle/done, continues the SAME conversation remembering previous turns & preferences!
     */
    fun submit(instruction: String) {
        val text = instruction.trim()
        if (text.isEmpty()) return

        val cur = _state.value
        if (cur.phase == TaskPhase.WAITING_ANSWER) {
            appendMessage(ChatBubble(isUser = true, text = text))
            answerQuestion(text)
            return
        }
        if (cur.phase == TaskPhase.RUNNING) {
            appendMessage(ChatBubble(isUser = true, text = text))
            engine.addUserReply(text)
            setStatus("Got it — adjusting next step…")
            return
        }
        if (cur.isActive) stop()

        val taskId = UUID.randomUUID().toString()
        val updatedMessages = (cur.messages + ChatBubble(isUser = true, text = text)).takeLast(40)
        _state.value = cur.copy(
            taskId = taskId,
            instruction = text,
            phase = TaskPhase.RUNNING,
            statusLine = "Looking at your screen…",
            messages = updatedMessages,
            steps = emptyList(),
            startedAtMs = System.currentTimeMillis(),
            finishedAtMs = 0L,
            finalSummary = "",
            finalVerified = null,
            pendingConfirm = null,
            pendingQuestion = null,
            handoffMessage = null,
            error = null
        )
        job = scope.launch { runTask(taskId, text) }
    }

    fun stop() {
        engine.stopActiveTask()
        job?.cancel()
        listOf(confirmSignal, answerSignal, resumeSignal, retrySignal).forEach { it?.cancel() }
        val s = _state.value
        if (s.isActive) {
            finish(TaskPhase.CANCELLED, "Stopped.", verified = null)
        }
    }

    fun resume() {
        engine.setUserDriving(false)
        _state.update {
            if (it.phase == TaskPhase.USER_DRIVING || it.phase == TaskPhase.HANDOFF) {
                it.copy(phase = TaskPhase.RUNNING, handoffMessage = null, statusLine = "Resuming…")
            } else it
        }
        resumeSignal?.complete(Unit)
    }

    fun answerConfirm(choice: ConfirmChoice) {
        confirmSignal?.complete(choice)
    }

    fun answerQuestion(answer: String) {
        answerSignal?.complete(answer)
    }

    fun retry(switchToProviderId: String? = null) {
        val pending = retrySignal
        if (pending != null && !pending.isCompleted) {
            pending.complete(switchToProviderId)
        } else {
            val instruction = _state.value.instruction
            scope.launch {
                switchToProviderId?.let { prefs.setActiveProvider(it) }
                submit(instruction)
            }
        }
    }

    fun dismissAnnotation(id: String) = _state.update { s -> s.copy(annotations = s.annotations.filterNot { it.id == id }) }

    fun clearAnnotations() = _state.update { it.copy(annotations = emptyList()) }

    /** Clears chat thread and starts a brand-new conversation session. */
    fun resetToIdle() {
        if (_state.value.isActive) stop()
        engine.resetConversation()
        _state.value = TaskUiState()
    }

    // ------------------------------------------------------------------ loop

    private suspend fun runTask(taskId: String, instruction: String) {
        engine.continueTask(instruction)
        breadcrumb("task", "start")
        val settings = prefs.currentSettings()
        val memory: List<MemoryNote> = if (settings.cleanStartEnabled) emptyList() else runCatching { engine.listMemoryNotes() }.getOrDefault(emptyList())
        val instantProbe = uniffi.zoro_core.tryInstantCommand(instruction)

        try {
            for (stepIndex in 0 until MAX_STEPS) {
                if (!scope.isActive) return
                awaitIfUserDriving()

                val svc = ZoroAccessibilityService.instance
                val (providers, keys) = providerChain(prefs.currentSettings())
                val wantsScreenshot = keys.isNotEmpty() && !(stepIndex == 0 && instantProbe != null) &&
                    providers.firstOrNull()?.visionEnabled == true
                val before: ScreenSnapshot? = svc?.let {
                    runCatching { it.captureScreenSnapshot(includeScreenshot = wantsScreenshot, forceRefresh = true) }.getOrNull()
                }

                setStatus(if (stepIndex == 0) "Thinking…" else "Checking screen…")
                val turn = planWithStallGuard(providers, keys, before, !settings.cleanStartEnabled) ?: return
                _state.update { it.copy(answeredBy = turn.answeredBy, statusLine = turn.statusLine) }
                breadcrumb("plan", actionKind(turn.action))

                when (val safety = turn.safety) {
                    is SafetyDecision.RequireConfirmation -> {
                        val choice = askConfirmation(safety)
                        engine.recordSafetyConfirmation(safety.category, choice)
                        if (choice == ConfirmChoice.DENY) {
                            finish(TaskPhase.CANCELLED, "Cancelled — I won't ${safety.summary.replaceFirstChar { it.lowercase(Locale.getDefault()) }}.", verified = null)
                            return
                        }
                    }
                    is SafetyDecision.BlockedByTaskDeny -> {
                        finish(TaskPhase.CANCELLED, safety.reason, verified = null)
                        return
                    }
                    is SafetyDecision.HandToUser -> {
                        awaitHandoff(safety.message)
                        continue
                    }
                    SafetyDecision.Allow -> Unit
                }

                when (val action = turn.action) {
                    is AgentAction.Complete -> {
                        val lastVerified = _state.value.steps.lastOrNull()?.verified
                        finish(TaskPhase.DONE, action.summary, verified = lastVerified)
                        return
                    }
                    is AgentAction.Refuse -> {
                        finish(TaskPhase.CANCELLED, action.reason, verified = null)
                        return
                    }
                    is AgentAction.AskUser -> {
                        val answer = askQuestion(action.question, action.options)
                        engine.addUserReply(answer)
                        continue
                    }
                    is AgentAction.HandToUser -> {
                        awaitHandoff(action.message)
                        continue
                    }
                    is AgentAction.Annotate -> {
                        addNoteAnnotation(action.x, action.y, action.label, action.ttlSecs.toInt().takeIf { it > 0 } ?: settings.annotationTtlSecs)
                        continue
                    }
                    else -> Unit
                }

                val action = turn.action
                if (action is AgentAction.Tap) addTapPulse(action.x, action.y)
                setStatus(turn.statusLine)
                val result: ExecResult = executor.execute(action, memory)

                val settleMs = when (action) {
                    is AgentAction.LaunchApp, is AgentAction.OpenUrl, is AgentAction.WebSearch -> 1350L
                    is AgentAction.TypeText -> if (action.submit) 1050L else 420L
                    is AgentAction.Backspace, is AgentAction.ClearField -> 380L
                    is AgentAction.PressEnter -> 1050L
                    else -> 850L
                }
                val step = verifyStep(stepIndex, action, turn.statusLine, result, before, settleMs)
                _state.update { it.copy(steps = it.steps + step) }

                if (!result.dispatched) {
                    if (turn.usedInstantCommand || !result.verifiable) {
                        finish(TaskPhase.FAILED, result.message, verified = false)
                        return
                    }
                    engine.addUserReply("The last action failed: ${result.message}")
                    continue
                }

                if (turn.usedInstantCommand || result.needsUserFinish) {
                    finish(TaskPhase.DONE, result.message, verified = step.verified)
                    return
                }
            }
            finish(TaskPhase.FAILED, "Paused after $MAX_STEPS steps. Tell me what to do next.", verified = false)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            breadcrumb("error", t.javaClass.simpleName)
            finish(TaskPhase.FAILED, "Something went wrong: ${t.message ?: t.javaClass.simpleName}", verified = false)
        }
    }

    private suspend fun planWithStallGuard(
        providers: List<ProviderConfig>,
        keys: List<String>,
        screen: ScreenSnapshot?,
        useMemory: Boolean
    ): uniffi.zoro_core.PlannerTurnResult? {
        while (true) {
            val call = scope.async(Dispatchers.IO) {
                runCatching { engine.stepActiveTask(providers, keys, screen, useMemory) }
            }
            val outcome = withTimeoutOrNull(STALL_GUARD_MS) { call.await() }
            val errorText = when {
                outcome == null -> "No answer after 15s. Retry, or switch provider."
                outcome.isFailure -> friendlyError(outcome.exceptionOrNull())
                else -> return outcome.getOrThrow()
            }
            val noKey = keys.isEmpty()
            _state.update {
                it.copy(
                    phase = if (outcome == null) TaskPhase.STALLED else TaskPhase.FAILED,
                    error = errorText,
                    statusLine = errorText,
                    canSwitchProvider = !noKey
                )
            }
            if (noKey) {
                finish(TaskPhase.FAILED, errorText, verified = null)
                return null
            }
            val signal = CompletableDeferred<String?>()
            retrySignal = signal
            val switchTo = signal.await()
            switchTo?.let { prefs.setActiveProvider(it) }
            _state.update { it.copy(phase = TaskPhase.RUNNING, error = null, statusLine = "Retrying…") }
            val (p2, k2) = providerChain(prefs.currentSettings())
            return planWithStallGuard(p2, k2, screen, useMemory)
        }
    }

    private suspend fun verifyStep(
        index: Int,
        action: AgentAction,
        summary: String,
        result: ExecResult,
        before: ScreenSnapshot?,
        settleMs: Long
    ): LiveStep {
        val svc = ZoroAccessibilityService.instance
        if (!result.dispatched) {
            return LiveStep(index + 1, summary, actionKind(action), false, result.message)
        }
        if (!result.verifiable || svc == null || before == null) {
            val why = if (svc == null && result.verifiable) "Turn on Accessibility so I can see and verify." else result.message
            return LiveStep(index + 1, summary, actionKind(action), null, why)
        }
        delay(settleMs)
        val after = runCatching {
            svc.captureScreenSnapshot(includeScreenshot = before.screenshotHash != null, forceRefresh = true)
        }.getOrNull() ?: return LiveStep(index + 1, summary, actionKind(action), null, "Couldn't read the screen afterwards.")

        return when (val outcome = engine.verifyActiveStep(before, after, action)) {
            is VerificationOutcome.Verified ->
                LiveStep(index + 1, summary, actionKind(action), true, outcome.evidence, after.screenshotBase64)
            is VerificationOutcome.RetryWithCropZoom -> {
                setStatus(outcome.message)
                engine.addUserReply("Nothing changed after that action. Pick a different element or verify the node_id on screen.")
                LiveStep(index + 1, summary, actionKind(action), false, outcome.message, after.screenshotBase64)
            }
            is VerificationOutcome.StuckAskUser -> {
                val answer = askQuestion(outcome.question, outcome.options)
                when (answer) {
                    "Stop task" -> { stop(); throw CancellationException("stopped by user") }
                    "I'll do this step" -> awaitHandoff("Your turn — tap Resume when ready.")
                    else -> engine.addUserReply(answer)
                }
                LiveStep(index + 1, summary, actionKind(action), false, "Nothing changed on screen.", after.screenshotBase64)
            }
        }
    }

    private suspend fun askConfirmation(safety: SafetyDecision.RequireConfirmation): ConfirmChoice {
        val signal = CompletableDeferred<ConfirmChoice>()
        confirmSignal = signal
        _state.update {
            it.copy(
                phase = TaskPhase.WAITING_CONFIRM,
                statusLine = "Waiting for your OK.",
                pendingConfirm = PendingConfirm(safety.category, safety.summary, safety.exactTarget, safety.riskReason)
            )
        }
        val choice = signal.await()
        _state.update { it.copy(phase = TaskPhase.RUNNING, pendingConfirm = null) }
        return choice
    }

    private suspend fun askQuestion(question: String, options: List<String>): String {
        val signal = CompletableDeferred<String>()
        answerSignal = signal
        _state.update {
            it.copy(
                phase = TaskPhase.WAITING_ANSWER,
                statusLine = question,
                pendingQuestion = PendingQuestion(question, options)
            )
        }
        val answer = signal.await()
        _state.update { it.copy(phase = TaskPhase.RUNNING, pendingQuestion = null, statusLine = "Got it.") }
        return answer
    }

    private suspend fun awaitHandoff(message: String) {
        val signal = CompletableDeferred<Unit>()
        resumeSignal = signal
        _state.update { it.copy(phase = TaskPhase.HANDOFF, handoffMessage = message, statusLine = message) }
        signal.await()
    }

    private suspend fun awaitIfUserDriving() {
        if (_state.value.phase != TaskPhase.USER_DRIVING) return
        val signal = CompletableDeferred<Unit>()
        resumeSignal = signal
        signal.await()
    }

    private fun onUserTouch() {
        val s = _state.value
        if (s.phase == TaskPhase.RUNNING) {
            engine.setUserDriving(true)
            _state.update { it.copy(phase = TaskPhase.USER_DRIVING, statusLine = "You're driving — tap Resume when ready.") }
        }
    }

    private fun finish(phase: TaskPhase, summary: String, verified: Boolean?) {
        val now = System.currentTimeMillis()
        _state.update { cur ->
            val nextMsgs = if (summary.isNotBlank()) {
                (cur.messages + ChatBubble(isUser = false, text = summary, verified = verified)).takeLast(40)
            } else cur.messages
            cur.copy(
                phase = phase,
                statusLine = summary,
                messages = nextMsgs,
                finalSummary = summary,
                finalVerified = verified,
                finishedAtMs = now,
                pendingConfirm = null,
                pendingQuestion = null,
                handoffMessage = null
            )
        }
        val s = _state.value
        scope.launch(Dispatchers.IO) {
            runCatching {
                engine.saveTask(
                    TaskRecord(
                        id = s.taskId,
                        instruction = s.instruction,
                        status = phase.name.lowercase(),
                        finalSummary = summary,
                        createdAtMs = s.startedAtMs.toULong(),
                        updatedAtMs = now.toULong(),
                        steps = s.steps.map { st ->
                            TaskStepRecord(
                                index = st.index.toUInt(),
                                timestampMs = now.toULong(),
                                summary = st.summary,
                                actionKind = st.actionKind,
                                verified = st.verified == true,
                                evidence = st.evidence,
                                screenshotPath = null
                            )
                        }
                    )
                )
            }
            breadcrumb("task", "end:${phase.name}")
        }
        scope.launch { speakIfEnabled(summary) }
    }

    private fun appendMessage(bubble: ChatBubble) {
        _state.update { it.copy(messages = (it.messages + bubble).takeLast(40)) }
    }

    private suspend fun speakIfEnabled(text: String) {
        if (!prefs.currentSettings().spokenRepliesEnabled || text.isBlank()) return
        val engineTts = tts ?: TextToSpeech(appContext) { status -> ttsReady = status == TextToSpeech.SUCCESS }.also { tts = it }
        repeat(20) { if (!ttsReady) delay(100) }
        if (ttsReady) engineTts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "zoro-final")
    }

    private fun addTapPulse(x: Int, y: Int) {
        val pulse = TapPulse(UUID.randomUUID().toString(), x, y, System.currentTimeMillis() + TAP_PULSE_TTL_MS)
        _state.update { it.copy(tapPulses = (it.tapPulses + pulse).takeLast(2)) }
    }

    private fun addNoteAnnotation(x: Int, y: Int, label: String, ttlSecs: Int) {
        val ann = ScreenAnnotation(UUID.randomUUID().toString(), x, y, label, System.currentTimeMillis() + ttlSecs * 1000L)
        _state.update { it.copy(annotations = (it.annotations + ann).takeLast(6)) }
    }

    private fun setStatus(text: String) = _state.update { it.copy(statusLine = text) }

    private fun breadcrumb(category: String, message: String) {
        runCatching { engine.addBreadcrumb(System.currentTimeMillis().toULong(), category, message) }
    }

    private fun friendlyError(t: Throwable?): String = when (t) {
        is ZoroException.AllProvidersFailed -> {
            val detail = t.msg.removePrefix("msg=").trim()
            if (detail.contains("No provider configured") || detail.contains("missing API key")) {
                "Add an API key in Settings › Models & endpoints — offline commands like \"open YouTube\" work without one."
            } else {
                detail
            }
        }
        is ZoroException.Provider -> t.msg.removePrefix("msg=").trim().ifBlank { "Provider error." }
        is ZoroException.InvalidInput -> t.msg.removePrefix("msg=").trim().ifBlank { "Invalid request." }
        is ZoroException.Storage -> t.msg.removePrefix("msg=").trim().ifBlank { "Storage error." }
        null -> "Unknown error."
        else -> (t.message ?: t.javaClass.simpleName).removePrefix("msg=").trim()
    }

    private fun providerChain(settings: ZoroSettings): Pair<List<ProviderConfig>, List<String>> {
        val ordered = settings.providers.sortedWith(compareBy<ProviderUiConfig> { it.id != settings.activeProviderId }.thenBy { it.priority })
        val withKeys = ordered.mapNotNull { p ->
            val key = prefs.getApiKey(p.id)
            if (key.isBlank()) null else p to key
        }
        return withKeys.mapIndexed { i, (p, _) -> p.toCore(i + 1) } to withKeys.map { it.second }
    }

    companion object {
        const val MAX_STEPS = 25
        const val STALL_GUARD_MS = 15_000L
        const val TAP_PULSE_TTL_MS = 650L

        fun actionKind(action: AgentAction): String = action.javaClass.simpleName

        fun ProviderUiConfig.toCore(priorityOverride: Int = priority): ProviderConfig = ProviderConfig(
            id = id,
            preset = when (preset) {
                "OpenAi" -> ProviderPreset.OPEN_AI
                "Anthropic" -> ProviderPreset.ANTHROPIC
                "Gemini" -> ProviderPreset.GEMINI
                "OpenRouter" -> ProviderPreset.OPEN_ROUTER
                else -> ProviderPreset.CUSTOM
            },
            label = label,
            baseUrl = baseUrl,
            model = model,
            visionEnabled = visionEnabled,
            timeoutSecs = timeoutSecs.coerceIn(3, 15).toUInt(),
            priority = priorityOverride.toUInt()
        )
    }
}
