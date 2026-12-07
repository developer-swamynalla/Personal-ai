package dev.personalai.agent.platform.accessibility

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.perception.NodeView

/** Adapts [AccessibilityNodeInfo] to [NodeView]. Never exposes text of password nodes. */
internal class AndroidNodeView(private val node: AccessibilityNodeInfo) : NodeView {
    override val isPassword: Boolean get() = node.isPassword
    override val text: String? get() = if (node.isPassword) null else node.text?.toString()
    override val contentDescription: String? get() = node.contentDescription?.toString()
    override val hint: String? get() = node.hintText?.toString()
    override val viewId: String? get() = node.viewIdResourceName
    override val className: String? get() = node.className?.toString()
    override val isClickable: Boolean get() = node.isClickable
    override val isLongClickable: Boolean get() = node.isLongClickable
    override val isEditable: Boolean get() = node.isEditable
    override val isScrollable: Boolean get() = node.isScrollable
    override val isFocused: Boolean get() = node.isFocused
    override val isCheckable: Boolean get() = node.isCheckable
    override val isChecked: Boolean get() = node.isChecked
    override val isEnabled: Boolean get() = node.isEnabled
    override val isVisibleToUser: Boolean get() = node.isVisibleToUser
    override val boundsInScreen: Bounds
        get() = Rect().also(node::getBoundsInScreen).let { Bounds(it.left, it.top, it.right, it.bottom) }
    override val childCount: Int get() = node.childCount

    override fun child(index: Int): NodeView? = node.getChild(index)?.let(::AndroidNodeView)

    override fun release() {
        // recycle() is a no-op from API 33; before that it returns the node to the pool.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            node.recycle()
        }
    }
}
