package dev.personalai.agent.core.perception

import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.model.UiElement

/**
 * Walks a node tree and keeps the elements that matter to the agent: anything labelled or
 * interactive and visible on screen. Bounded in depth and node count so huge trees (long feeds,
 * web views) can't stall the device.
 */
class UIHierarchyParser(
    private val detector: ElementDetector = ElementDetector(),
    private val maxDepth: Int = 40,
    private val maxNodes: Int = 600,
    private val maxElements: Int = 200,
    private val maxTextLength: Int = 200,
) {
    data class Result(val elements: List<UiElement>, val visitedNodes: Int, val truncated: Boolean)

    /** Parses the tree under [root]. [screen] clips bounds; elements fully off-screen are dropped. */
    fun parse(root: NodeView, screen: Bounds): Result {
        val out = ArrayList<UiElement>()
        var visited = 0
        var truncated = false

        fun visit(node: NodeView, path: String, depth: Int) {
            if (visited >= maxNodes || out.size >= maxElements) {
                truncated = true
                return
            }
            visited++
            if (!node.isVisibleToUser) return

            val bounds = clip(node.boundsInScreen, screen) ?: return
            val ownLabel = node.text.clean() ?: node.contentDescription.clean()
            val interactive = node.isClickable || node.isLongClickable || node.isEditable ||
                node.isScrollable || node.isCheckable
            val keep = interactive || ownLabel != null || node.isFocused || node.hint.clean() != null

            if (keep) {
                // A tappable row without its own label ("Rahul", "Last message…") borrows the
                // text of its children so the planner can target the row itself.
                val derived = if (ownLabel == null && (node.isClickable || node.isLongClickable)) {
                    descendantText(node, limit = 3).joinToString(" · ").takeIf { it.isNotEmpty() }
                } else null
                out += UiElement(
                    id = path,
                    text = if (node.isPassword) null else (node.text.clean() ?: derived),
                    contentDescription = node.contentDescription.clean(),
                    hint = node.hint.clean(),
                    viewId = node.viewId,
                    className = node.className,
                    type = detector.classify(node),
                    clickable = node.isClickable || node.isLongClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable,
                    focused = node.isFocused,
                    checkable = node.isCheckable,
                    checked = node.isChecked,
                    enabled = node.isEnabled,
                    password = node.isPassword,
                    bounds = bounds,
                )
            }

            if (depth >= maxDepth) {
                truncated = true
                return
            }
            for (i in 0 until node.childCount) {
                val child = node.child(i) ?: continue
                try {
                    visit(child, "$path.$i", depth + 1)
                } finally {
                    child.release()
                }
            }
        }

        visit(root, "0", 0)
        return Result(out, visited, truncated)
    }

    private fun descendantText(node: NodeView, limit: Int): List<String> {
        val found = ArrayList<String>()
        fun walk(n: NodeView, depth: Int) {
            if (found.size >= limit || depth > 6) return
            for (i in 0 until n.childCount) {
                if (found.size >= limit) return
                val c = n.child(i) ?: continue
                try {
                    if (c.isVisibleToUser && !c.isPassword) {
                        (c.text.clean() ?: c.contentDescription.clean())?.let { found += it }
                    }
                    walk(c, depth + 1)
                } finally {
                    c.release()
                }
            }
        }
        walk(node, 0)
        return found
    }

    private fun clip(b: Bounds, screen: Bounds): Bounds? {
        val l = maxOf(b.left, screen.left)
        val t = maxOf(b.top, screen.top)
        val r = minOf(b.right, screen.right)
        val bt = minOf(b.bottom, screen.bottom)
        return if (r > l && bt > t) Bounds(l, t, r, bt) else null
    }

    private fun String?.clean(): String? =
        this?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }?.take(maxTextLength)
}
