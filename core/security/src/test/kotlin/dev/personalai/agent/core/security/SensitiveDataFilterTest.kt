package dev.personalai.agent.core.security

import dev.personalai.agent.core.model.ElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveDataFilterTest {
    private val filter = SensitiveDataFilter()

    @Test fun `detects Luhn-valid card numbers with separators`() {
        assertTrue(filter.containsCardNumber("my card 4111 1111 1111 1111 thanks"))
        assertTrue(filter.containsCardNumber("5500-0000-0000-0004"))
        assertFalse(filter.containsCardNumber("4111 1111 1111 1112")) // fails Luhn
        assertFalse(filter.containsCardNumber("call 9876543210"))      // 10 digits
    }

    @Test fun `PIN and OTP shapes are forbidden to type`() {
        assertTrue(filter.isForbiddenToType("1234"))
        assertTrue(filter.isForbiddenToType(" 482913 "))
        assertFalse(filter.isForbiddenToType("I will call tomorrow"))
        assertFalse(filter.isForbiddenToType("123"))
        assertFalse(filter.isForbiddenToType("Room 1234 at 5pm"))
    }

    @Test fun `redacts numbers emails and UPI handles`() {
        val out = filter.redact("Pay rahul@okaxis or mail rahul@example.com, OTP 482913, acct 1234 5678 9012")
        assertFalse(out.contains("482913"))
        assertFalse(out.contains("rahul@okaxis"))
        assertFalse(out.contains("rahul@example.com"))
        assertFalse(out.contains("9012"))
        assertTrue(out.contains("Pay"))
    }

    @Test fun `short numbers are kept`() {
        assertEquals("Meet at 5 or 10:30", filter.redact("Meet at 5 or 10:30"))
    }

    @Test fun `sanitize drops password text`() {
        val s = screen("com.example", element("0", "secret", ElementType.TEXT_FIELD, editable = true, password = true))
        assertNull(filter.sanitize(s).elements.single().text)
    }
}
