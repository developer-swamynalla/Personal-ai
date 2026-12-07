package dev.personalai.agent.core.security

import dev.personalai.agent.core.model.ElementType
import dev.personalai.agent.core.model.WindowProtection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtectedScreenDetectorTest {
    private val detector = ProtectedScreenDetector(fixedClock)

    @Test fun `ordinary screen is clear`() {
        val v = detector.evaluate(screen("com.example.notes", element("0", "New note"), element("1", "Search")))
        assertEquals(ProtectionVerdict.Clear, v)
    }

    @Test fun `null snapshot fails closed`() {
        assertTrue(detector.evaluate(null) is ProtectionVerdict.Uncertain)
    }

    @Test fun `unknown window protection fails closed`() {
        val v = detector.evaluate(screen("com.example.notes", element("0", "Hi"), protection = WindowProtection.UNKNOWN))
        assertTrue(v is ProtectionVerdict.Uncertain)
    }

    @Test fun `stale snapshot fails closed`() {
        val v = detector.evaluate(screen("com.example.notes", element("0", "Hi"), capturedAt = NOW - 10_000))
        assertTrue(v is ProtectionVerdict.Uncertain)
    }

    @Test fun `empty element tree fails closed`() {
        assertTrue(detector.evaluate(screen("com.example.notes")) is ProtectionVerdict.Uncertain)
    }

    @Test fun `explicit protected window is protected`() {
        val v = detector.evaluate(screen("com.example.notes", element("0", "Hi"), protection = WindowProtection.PROTECTED))
        assertTrue(v is ProtectionVerdict.Protected)
    }

    @Test fun `payment apps are protected even on harmless screens`() {
        listOf("com.phonepe.app", "com.google.android.apps.nbu.paisa.user", "net.one97.paytm", "in.org.npci.upiapp", "com.example.mybank")
            .forEach { pkg ->
                val v = detector.evaluate(screen(pkg, element("0", "Home")))
                assertTrue("$pkg should be protected", v is ProtectionVerdict.Protected)
            }
    }

    @Test fun `system security surfaces are protected`() {
        listOf("com.android.systemui", "com.google.android.permissioncontroller", "com.google.android.gms").forEach { pkg ->
            assertTrue(pkg, detector.evaluate(screen(pkg, element("0", "OK"))) is ProtectionVerdict.Protected)
        }
    }

    @Test fun `password field anywhere protects the screen`() {
        val v = detector.evaluate(screen("com.example.shop", element("0", null, ElementType.TEXT_FIELD, editable = true, password = true)))
        assertTrue(v is ProtectionVerdict.Protected)
    }

    @Test fun `UPI PIN and OTP phrases protect the screen in any app`() {
        listOf("Enter UPI PIN", "Enter OTP sent to your phone", "Card number", "CVV", "Authorize payment", "Use fingerprint")
            .forEach { text ->
                val v = detector.evaluate(screen("com.whatsapp", element("0", text, ElementType.TEXT)))
                assertTrue("\"$text\" should be protected", v is ProtectionVerdict.Protected)
            }
    }

    @Test fun `phrase matching respects word boundaries`() {
        // "footprint" contains "otp" but is not an OTP prompt.
        val v = detector.evaluate(screen("com.example.travel", element("0", "Carbon footprint"), element("1", "Hotpot recipes")))
        assertEquals(ProtectionVerdict.Clear, v)
    }

    @Test fun `security settings pages are protected`() {
        val v = detector.evaluate(screen("com.android.settings", element("0", "Screen lock"), element("1", "Fingerprint Unlock")))
        assertTrue(v is ProtectionVerdict.Protected)
    }

    @Test fun `ordinary settings pages are clear`() {
        val v = detector.evaluate(screen("com.android.settings", element("0", "Wi-Fi"), element("1", "Display")))
        assertEquals(ProtectionVerdict.Clear, v)
    }
}
