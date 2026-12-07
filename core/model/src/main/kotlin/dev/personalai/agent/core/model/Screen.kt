package dev.personalai.agent.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Pixel rectangle on screen: [left, top, right, bottom]. */
@Serializable
data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

@Serializable
enum class ElementType {
    @SerialName("Button") BUTTON,
    @SerialName("TextField") TEXT_FIELD,
    @SerialName("Text") TEXT,
    @SerialName("Image") IMAGE,
    @SerialName("List") LIST,
    @SerialName("CheckBox") CHECKBOX,
    @SerialName("Switch") SWITCH,
    @SerialName("Menu") MENU,
    @SerialName("Tab") TAB,
    @SerialName("Container") CONTAINER,
    @SerialName("Other") OTHER,
}

/**
 * One UI element extracted from the accessibility node tree.
 *
 * [id] is a stable path within a single snapshot (e.g. "0.3.1"), used by the planner to target
 * the element. It is not stable across snapshots.
 */
@Serializable
data class UiElement(
    val id: String,
    val text: String? = null,
    val contentDescription: String? = null,
    val hint: String? = null,
    val viewId: String? = null,
    val className: String? = null,
    val type: ElementType = ElementType.OTHER,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val focused: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val enabled: Boolean = true,
    /** True when the platform reports this node as a password field. Its text is never captured. */
    val password: Boolean = false,
    val bounds: Bounds,
) {
    /** Human-readable label: visible text, then content description, then hint. */
    val label: String? get() = text?.takeIf { it.isNotBlank() }
        ?: contentDescription?.takeIf { it.isNotBlank() }
        ?: hint?.takeIf { it.isNotBlank() }
}

/** What the perception layer knows about whether the current window is protected. */
@Serializable
enum class WindowProtection {
    /** Perception positively observed no protection signal. */
    NOT_PROTECTED,

    /** A protection signal was observed (secure window, password field, protected app...). */
    PROTECTED,

    /** Protection status could not be established. The security gate treats this as protected. */
    UNKNOWN,
}

/** Structured representation of the currently visible screen. */
@Serializable
data class ScreenSnapshot(
    @SerialName("application") val packageName: String,
    @SerialName("screen") val screenTitle: String? = null,
    val elements: List<UiElement>,
    val capturedAtMillis: Long,
    val windowProtection: WindowProtection = WindowProtection.UNKNOWN,
) {
    fun findById(id: String): UiElement? = elements.firstOrNull { it.id == id }
}
