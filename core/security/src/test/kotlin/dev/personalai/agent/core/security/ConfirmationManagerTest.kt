package dev.personalai.agent.core.security

import dev.personalai.agent.core.model.RiskLevel
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfirmationManagerTest {
    private fun req() = ConfirmationRequest(title = "Send message", detail = "d", risk = RiskLevel.HIGH, reason = "r")

    @Test fun `approve resolves the waiting request`() = runTest {
        val m = ConfirmationManager()
        val answer = async { m.request(req()) }
        runCurrent()
        m.approve(m.requests.value.single().id)
        assertEquals(ConfirmationResult.APPROVED, answer.await())
        assertTrue(m.requests.value.isEmpty())
    }

    @Test fun `timeout counts as not approved`() = runTest {
        val m = ConfirmationManager()
        val answer = async { m.request(req(), timeoutMillis = 1_000) }
        advanceTimeBy(1_001)
        assertEquals(ConfirmationResult.TIMED_OUT, answer.await())
    }

    @Test fun `rejectAll cancels pending requests`() = runTest {
        val m = ConfirmationManager()
        val answer = async { m.request(req()) }
        runCurrent()
        m.rejectAll()
        assertEquals(ConfirmationResult.CANCELLED, answer.await())
    }

    @Test fun `approving an unknown id does nothing`() = runTest {
        val m = ConfirmationManager()
        val answer = async { m.request(req(), timeoutMillis = 500) }
        runCurrent()
        m.approve("not-the-id")
        advanceTimeBy(501)
        assertEquals(ConfirmationResult.TIMED_OUT, answer.await())
    }
}
