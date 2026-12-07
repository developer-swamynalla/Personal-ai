package dev.personalai.agent.core.security

import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.model.ElementType
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.UiElement
import dev.personalai.agent.core.model.WindowProtection

const val NOW = 1_000_000L
val fixedClock = Clock { NOW }

fun element(
    id: String,
    text: String? = null,
    type: ElementType = ElementType.BUTTON,
    clickable: Boolean = true,
    editable: Boolean = false,
    password: Boolean = false,
    desc: String? = null,
) = UiElement(
    id = id, text = text, contentDescription = desc, type = type, clickable = clickable,
    editable = editable, password = password, bounds = Bounds(0, 0, 100, 50),
)

fun screen(
    pkg: String = "com.example.notes",
    vararg elements: UiElement,
    protection: WindowProtection = WindowProtection.NOT_PROTECTED,
    capturedAt: Long = NOW,
    title: String? = null,
) = ScreenSnapshot(pkg, title, elements.toList(), capturedAt, protection)
