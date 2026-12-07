package dev.personalai.agent.core.perception

import dev.personalai.agent.core.model.Bounds

/**
 * Read-only view of one accessibility node. The Android layer adapts AccessibilityNodeInfo to
 * this, so parsing logic stays platform-independent and testable.
 *
 * Implementations must not return text for password nodes ([isPassword] true).
 */
interface NodeView {
    val text: String?
    val contentDescription: String?
    val hint: String?
    val viewId: String?
    val className: String?
    val isClickable: Boolean
    val isLongClickable: Boolean
    val isEditable: Boolean
    val isScrollable: Boolean
    val isFocused: Boolean
    val isCheckable: Boolean
    val isChecked: Boolean
    val isEnabled: Boolean
    val isPassword: Boolean
    val isVisibleToUser: Boolean
    val boundsInScreen: Bounds
    val childCount: Int

    /** Returns child [index], or null if it is no longer available (the UI changed). */
    fun child(index: Int): NodeView?

    /** Releases platform resources for this node (no-op where not needed). */
    fun release() {}
}
