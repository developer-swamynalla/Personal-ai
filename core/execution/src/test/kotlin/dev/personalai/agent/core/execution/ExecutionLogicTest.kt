package dev.personalai.agent.core.execution

import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.model.ElementSelector
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.UiElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionLogicTest {
    private fun el(id: String, text: String? = null, desc: String? = null, clickable: Boolean = true, editable: Boolean = false, viewId: String? = null) =
        UiElement(id = id, text = text, contentDescription = desc, clickable = clickable, editable = editable, viewId = viewId, bounds = Bounds(0, 0, 10, 10))

    private val screen = ScreenSnapshot(
        "com.whatsapp", null,
        listOf(
            el("0.1", "Chats", clickable = false),
            el("0.2", "Rahul · See you"),
            el("0.3", "Rahul Sharma"),
            el("0.4", null, desc = "Send", viewId = "com.whatsapp:id/send"),
            el("0.5", null, editable = true).copy(hint = "Message"),
            el("0.6", "ＳＥＡＲＣＨ"),
        ),
        0,
    )
    private val r = ElementResolver()

    @Test fun `resolves by id, view id, description and hint`() {
        assertEquals("0.4", (r.resolve(ElementSelector(elementId = "0.4"), screen) as ElementResolver.Result.Found).element.id)
        assertEquals("0.4", (r.resolve(ElementSelector(viewId = "send"), screen) as ElementResolver.Result.Found).element.id)
        assertEquals("0.4", (r.resolve(ElementSelector(contentDescription = "send"), screen) as ElementResolver.Result.Found).element.id)
        assertEquals("0.5", (r.resolve(ElementSelector(text = "Message"), screen, wantEditable = true) as ElementResolver.Result.Found).element.id)
    }

    @Test fun `exact match wins over prefix, ambiguity is refused`() {
        assertEquals("0.3", (r.resolve(ElementSelector(text = "rahul sharma"), screen) as ElementResolver.Result.Found).element.id)
        assertTrue(r.resolve(ElementSelector(text = "Rahul"), screen) is ElementResolver.Result.NotFound)
    }

    @Test fun `full-width text is normalised`() {
        assertEquals("0.6", (r.resolve(ElementSelector(text = "search"), screen) as ElementResolver.Result.Found).element.id)
    }

    @Test fun `missing ids and labels are not found`() {
        assertTrue(r.resolve(ElementSelector(elementId = "9.9"), screen) is ElementResolver.Result.NotFound)
        assertTrue(r.resolve(ElementSelector(text = "Pay"), screen) is ElementResolver.Result.NotFound)
    }

    private val apps = listOf(
        InstalledApp("WhatsApp", "com.whatsapp"),
        InstalledApp("WhatsApp Business", "com.whatsapp.w4b"),
        InstalledApp("YouTube", "com.google.android.youtube"),
        InstalledApp("YouTube Music", "com.google.android.apps.youtube.music"),
        InstalledApp("Settings", "com.android.settings"),
        InstalledApp("Google Maps", "com.google.android.apps.maps"),
    )
    private val m = AppNameMatcher()

    @Test fun `app names match exactly before fuzzily`() {
        assertEquals("com.whatsapp", (m.match("whatsapp", apps) as AppNameMatcher.Result.Match).app.packageName)
        assertEquals("com.google.android.youtube", (m.match("You Tube", apps) as AppNameMatcher.Result.Match).app.packageName)
        assertEquals("com.google.android.apps.maps", (m.match("maps", apps) as AppNameMatcher.Result.Match).app.packageName)
        assertEquals("com.android.settings", (m.match("SETTINGS", apps) as AppNameMatcher.Result.Match).app.packageName)
    }

    @Test fun `unknown and ambiguous names are reported`() {
        assertTrue(m.match("Instagram", apps) is AppNameMatcher.Result.NoMatch)
        assertTrue(m.match("You", apps) is AppNameMatcher.Result.Ambiguous)
    }
}
