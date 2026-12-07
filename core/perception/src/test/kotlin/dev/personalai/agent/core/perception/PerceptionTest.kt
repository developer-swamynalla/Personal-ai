package dev.personalai.agent.core.perception

import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.model.ElementType
import dev.personalai.agent.core.model.WindowProtection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Test double for an accessibility node. */
private data class FakeNode(
    override val text: String? = null,
    override val contentDescription: String? = null,
    override val hint: String? = null,
    override val viewId: String? = null,
    override val className: String? = "android.view.View",
    override val isClickable: Boolean = false,
    override val isLongClickable: Boolean = false,
    override val isEditable: Boolean = false,
    override val isScrollable: Boolean = false,
    override val isFocused: Boolean = false,
    override val isCheckable: Boolean = false,
    override val isChecked: Boolean = false,
    override val isEnabled: Boolean = true,
    override val isPassword: Boolean = false,
    override val isVisibleToUser: Boolean = true,
    override val boundsInScreen: Bounds = Bounds(0, 0, 100, 100),
    val children: List<FakeNode> = emptyList(),
) : NodeView {
    var released = 0
    override val childCount get() = children.size
    override fun child(index: Int): NodeView? = children.getOrNull(index)
    override fun release() { released++ }
}

private val SCREEN = Bounds(0, 0, 1080, 2400)

class PerceptionTest {
    private val parser = UIHierarchyParser()
    private val detector = ElementDetector()

    @Test fun `classifies common widgets`() {
        assertEquals(ElementType.BUTTON, detector.classify(FakeNode(className = "android.widget.Button")))
        assertEquals(ElementType.TEXT_FIELD, detector.classify(FakeNode(className = "android.widget.EditText")))
        assertEquals(ElementType.TEXT_FIELD, detector.classify(FakeNode(isEditable = true)))
        assertEquals(ElementType.SWITCH, detector.classify(FakeNode(className = "androidx.appcompat.widget.SwitchCompat")))
        assertEquals(ElementType.CHECKBOX, detector.classify(FakeNode(className = "android.widget.CheckBox")))
        assertEquals(ElementType.LIST, detector.classify(FakeNode(className = "androidx.recyclerview.widget.RecyclerView")))
        assertEquals(ElementType.BUTTON, detector.classify(FakeNode(className = "android.widget.ImageView", isClickable = true)))
        assertEquals(ElementType.IMAGE, detector.classify(FakeNode(className = "android.widget.ImageView")))
        assertEquals(ElementType.TEXT, detector.classify(FakeNode(className = "android.widget.TextView", text = "Hi")))
    }

    @Test fun `keeps labelled and interactive nodes with path ids`() {
        val root = FakeNode(
            className = "android.widget.FrameLayout",
            children = listOf(
                FakeNode(className = "android.widget.TextView", text = "Chats", boundsInScreen = Bounds(0, 100, 500, 200)),
                FakeNode(className = "android.widget.LinearLayout"), // unlabelled, inert: dropped
                FakeNode(className = "android.widget.Button", contentDescription = "New chat", isClickable = true, boundsInScreen = Bounds(900, 2200, 1000, 2300)),
            ),
        )
        val r = parser.parse(root, SCREEN)
        assertEquals(listOf("0.0", "0.2"), r.elements.map { it.id })
        assertEquals("New chat", r.elements[1].label)
        assertTrue(r.elements[1].clickable)
    }

    @Test fun `clickable rows borrow child text`() {
        val row = FakeNode(
            className = "android.widget.LinearLayout", isClickable = true,
            children = listOf(FakeNode(text = "Rahul"), FakeNode(text = "See you tomorrow")),
        )
        val r = parser.parse(FakeNode(children = listOf(row)), SCREEN)
        assertEquals("Rahul · See you tomorrow", r.elements.first { it.id == "0.0" }.text)
    }

    @Test fun `password text is never captured, even into a parent row`() {
        val row = FakeNode(
            isClickable = true,
            children = listOf(FakeNode(text = "hunter2", isPassword = true, isEditable = true, className = "android.widget.EditText")),
        )
        val r = parser.parse(FakeNode(children = listOf(row)), SCREEN)
        assertTrue(r.elements.none { it.text?.contains("hunter2") == true })
        assertTrue(r.elements.any { it.password })
    }

    @Test fun `invisible and off-screen nodes are dropped and bounds clipped`() {
        val root = FakeNode(
            children = listOf(
                FakeNode(text = "hidden", isVisibleToUser = false),
                FakeNode(text = "below", boundsInScreen = Bounds(0, 3000, 100, 3100)),
                FakeNode(text = "edge", boundsInScreen = Bounds(-50, 2350, 100, 2500)),
            ),
        )
        val r = parser.parse(root, SCREEN)
        assertEquals(listOf("edge"), r.elements.mapNotNull { it.text })
        assertEquals(Bounds(0, 2350, 100, 2400), r.elements.single { it.text == "edge" }.bounds)
    }

    @Test fun `huge trees are capped and children are released`() {
        val leaves = (0 until 1000).map { FakeNode(text = "item $it", boundsInScreen = Bounds(0, 0, 10, 10)) }
        val root = FakeNode(children = leaves)
        val r = UIHierarchyParser(maxNodes = 100).parse(root, SCREEN)
        assertTrue(r.truncated)
        assertTrue(r.visitedNodes <= 100)
        assertTrue(leaves.take(50).all { it.released == 1 })
    }

    @Test fun `protected packages and locked devices are not traversed`() {
        var traversed = false
        val spy = object : NodeView by FakeNode(text = "Enter UPI PIN") {
            override val childCount: Int get() { traversed = true; return 0 }
        }
        val analyzer = ScreenAnalyzer(isProtectedPackage = { it == "com.phonepe.app" })
        val pay = analyzer.analyze(WindowSignals("com.phonepe.app", null, false, true, SCREEN), spy, 1)
        assertEquals(WindowProtection.PROTECTED, pay.windowProtection)
        assertTrue(pay.elements.isEmpty())
        val locked = analyzer.analyze(WindowSignals("com.whatsapp", null, true, true, SCREEN), spy, 1)
        assertEquals(WindowProtection.PROTECTED, locked.windowProtection)
        assertFalse(traversed)
    }

    @Test fun `ordinary app window is readable and titled`() {
        val analyzer = ScreenAnalyzer(isProtectedPackage = { false })
        val root = FakeNode(children = listOf(FakeNode(className = "android.widget.TextView", text = "Settings", boundsInScreen = Bounds(40, 120, 400, 200))))
        val s = analyzer.analyze(WindowSignals("com.android.settings", null, false, true, SCREEN), root, 5)
        assertEquals(WindowProtection.NOT_PROTECTED, s.windowProtection)
        assertEquals("Settings", s.screenTitle)
        assertEquals(5, s.capturedAtMillis)
    }

    @Test fun `non-application windows and missing roots are unknown`() {
        val analyzer = ScreenAnalyzer(isProtectedPackage = { false })
        assertEquals(WindowProtection.UNKNOWN, analyzer.analyze(WindowSignals("x.y", null, false, false, SCREEN), FakeNode(text = "a"), 0).windowProtection)
        assertEquals(WindowProtection.UNKNOWN, analyzer.analyze(WindowSignals("x.y", null, false, true, SCREEN), null, 0).windowProtection)
        assertEquals(WindowProtection.UNKNOWN, analyzer.analyze(WindowSignals(null, null, false, true, SCREEN), FakeNode(), 0).windowProtection)
    }

    @Test fun `password field marks window protected`() {
        val analyzer = ScreenAnalyzer(isProtectedPackage = { false })
        val root = FakeNode(children = listOf(FakeNode(isEditable = true, isPassword = true, className = "android.widget.EditText")))
        val s = analyzer.analyze(WindowSignals("com.example", null, false, true, SCREEN), root, 0)
        assertEquals(WindowProtection.PROTECTED, s.windowProtection)
        assertNull(s.elements.single().text)
    }
}
