package dev.personalai.agent.core.security

import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.ElementSelector
import dev.personalai.agent.core.model.ElementType
import dev.personalai.agent.core.model.RiskLevel
import dev.personalai.agent.core.model.ScrollDirection
import dev.personalai.agent.core.model.WindowProtection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityGateTest {
    private val gate = SecurityGate(ProtectedScreenDetector(fixedClock), SensitiveDataFilter(), RiskClassifier())
    private val chat = screen(
        "com.whatsapp",
        element("0", "Rahul"),
        element("1", null, ElementType.TEXT_FIELD, editable = true).copy(hint = "Message"),
        element("2", null).copy(contentDescription = "Send"),
    )

    @Test fun `opening an ordinary app is allowed without prompt`() {
        val d = gate.authorize(AgentAction.OpenApp("WhatsApp", "com.whatsapp"), null)
        assertEquals(GateDecision.Allow(RiskLevel.LOW), d)
    }

    @Test fun `opening a payment app requires confirmation`() {
        assertTrue(gate.authorize(AgentAction.OpenApp(null, "com.phonepe.app"), null) is GateDecision.RequireConfirmation)
        assertTrue(gate.authorize(AgentAction.OpenApp("Google Pay", null), null) is GateDecision.RequireConfirmation)
    }

    @Test fun `UI actions without a screen are denied`() {
        assertTrue(gate.authorize(AgentAction.Tap(ElementSelector(elementId = "0")), null) is GateDecision.Deny)
        assertTrue(gate.authorize(AgentAction.Back, null) is GateDecision.Deny)
        assertTrue(gate.authorize(AgentAction.Scroll(ScrollDirection.DOWN), null) is GateDecision.Deny)
    }

    @Test fun `UI actions on unknown-protection windows are denied`() {
        val unknown = chat.copy(windowProtection = WindowProtection.UNKNOWN)
        assertTrue(gate.authorize(AgentAction.Tap(ElementSelector(elementId = "0")), unknown) is GateDecision.Deny)
    }

    @Test fun `UI actions inside payment apps are denied`() {
        val pay = screen("com.phonepe.app", element("0", "Pay"))
        assertTrue(gate.authorize(AgentAction.Tap(ElementSelector(elementId = "0")), pay) is GateDecision.Deny)
    }

    @Test fun `tapping a contact is low risk and allowed`() {
        assertEquals(GateDecision.Allow(RiskLevel.LOW), gate.authorize(AgentAction.Tap(ElementSelector(elementId = "0")), chat))
    }

    @Test fun `tapping send is high risk and needs confirmation even if model says low`() {
        val d = gate.authorize(AgentAction.Tap(ElementSelector(elementId = "2")), chat, declaredRisk = RiskLevel.LOW)
        assertTrue(d is GateDecision.RequireConfirmation)
        assertEquals(RiskLevel.HIGH, d.risk)
    }

    @Test fun `high risk is never auto-approved even with medium auto-approve on`() {
        val d = gate.authorize(AgentAction.Tap(ElementSelector(elementId = "2")), chat, prefs = GatePreferences(autoApproveMediumRisk = true))
        assertTrue(d is GateDecision.RequireConfirmation)
    }

    @Test fun `typing a draft is medium and needs confirmation by default`() {
        val d = gate.authorize(AgentAction.TypeText(ElementSelector(elementId = "1"), "I will call tomorrow"), chat)
        assertTrue(d is GateDecision.RequireConfirmation)
        assertEquals(RiskLevel.MEDIUM, d.risk)
        val auto = gate.authorize(AgentAction.TypeText(ElementSelector(elementId = "1"), "I will call tomorrow"), chat, prefs = GatePreferences(true))
        assertEquals(GateDecision.Allow(RiskLevel.MEDIUM), auto)
    }

    @Test fun `typing OTP or card numbers is denied`() {
        assertTrue(gate.authorize(AgentAction.TypeText(ElementSelector(elementId = "1"), "482913"), chat) is GateDecision.Deny)
        assertTrue(gate.authorize(AgentAction.TypeText(ElementSelector(elementId = "1"), "4111111111111111"), chat) is GateDecision.Deny)
    }

    @Test fun `unknown tap target is treated as high risk`() {
        val d = gate.authorize(AgentAction.Tap(ElementSelector(elementId = "99")), chat)
        assertEquals(RiskLevel.HIGH, d.risk)
    }

    @Test fun `only http and https links open`() {
        assertTrue(gate.authorize(AgentAction.OpenUrl("https://youtube.com"), null) is GateDecision.Allow)
        listOf("upi://pay?pa=x@y&am=100", "intent://scan#Intent;end", "file:///sdcard/x", "javascript:alert(1)", "tel:123")
            .forEach { assertTrue(it, gate.authorize(AgentAction.OpenUrl(it), null) is GateDecision.Deny) }
    }

    @Test fun `USSD codes are never dialed`() {
        assertTrue(gate.authorize(AgentAction.Dial("*99#"), null) is GateDecision.Deny)
        assertTrue(gate.authorize(AgentAction.Dial("+91 98765 43210"), null) is GateDecision.RequireConfirmation)
    }

    @Test fun `sharing always needs confirmation`() {
        assertTrue(gate.authorize(AgentAction.ShareText("hello"), null) is GateDecision.RequireConfirmation)
    }
}
