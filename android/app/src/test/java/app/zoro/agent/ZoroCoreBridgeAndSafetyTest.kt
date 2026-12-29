package app.zoro.agent

import app.zoro.agent.actuator.ActionExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.zoro_core.AgentAction
import uniffi.zoro_core.ConfirmChoice
import uniffi.zoro_core.MemoryNote
import uniffi.zoro_core.SafetyCategory
import uniffi.zoro_core.SafetyDecision
import uniffi.zoro_core.ZoroEngine
import uniffi.zoro_core.evaluateActionSafety
import uniffi.zoro_core.redactSensitiveText
import uniffi.zoro_core.tryInstantCommand
import uniffi.zoro_core.zoroCoreVersion

/**
 * Verifies the real compiled Rust zoro_core native library through UniFFI/JNA bindings on JVM.
 */
class ZoroCoreBridgeAndSafetyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun kotlinCanInvokeRealRustCoreViaUniffi() {
        assertEquals("0.1.0", zoroCoreVersion())

        val yt = tryInstantCommand("open YouTube")
        assertNotNull(yt)
        assertTrue(yt!!.action is AgentAction.LaunchApp)
        assertEquals(SafetyDecision.Allow, yt.safety)
    }

    @Test
    fun safetyConfirmationAndDenyLockWorkThroughFfi() {
        val deleteTap = AgentAction.Tap(100, 200, "Delete", null)
        val decision = evaluateActionSafety(deleteTap, "delete photo", null)
        assertTrue(decision is SafetyDecision.RequireConfirmation)
        val req = decision as SafetyDecision.RequireConfirmation
        assertEquals(SafetyCategory.DELETE_OR_RESET, req.category)
        assertEquals("Delete", req.exactTarget)

        val shellLoophole = AgentAction.ShellOrDeepLink("pm uninstall com.example.app")
        val shellDecision = evaluateActionSafety(shellLoophole, "", null)
        assertTrue(shellDecision is SafetyDecision.RequireConfirmation)
        assertEquals(SafetyCategory.UNINSTALL_OR_SYSTEM, (shellDecision as SafetyDecision.RequireConfirmation).category)

        // Stateful task engine: Deny cancels and locks category for the task
        val engine = ZoroEngine(tempFolder.root.absolutePath)
        engine.startTask("message Mom hello")
        engine.recordSafetyConfirmation(SafetyCategory.SEND_MESSAGE_OR_EMAIL, ConfirmChoice.DENY)
        val turn = engine.stepActiveTask(emptyList(), emptyList(), null, false)
        assertTrue(turn.safety is SafetyDecision.BlockedByTaskDeny)
        engine.close()
    }

    @Test
    fun diagnosticsRedactionAndRecipientResolutionWork() {
        val leaked = "Authorization: Bearer sk-proj-1234567890abcdefghij"
        val clean = redactSensitiveText(leaked)
        assertFalse(clean.contains("sk-proj-"))

        val notes = listOf(MemoryNote("1", "mom", "Priya +91-98765-43210", 1000UL))
        assertEquals("+919876543210", ActionExecutor.resolveRecipient("Mom", notes))
    }
}
