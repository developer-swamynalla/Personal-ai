package dev.personalai.agent.platform.execution

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import dev.personalai.agent.core.execution.ElementResolver
import dev.personalai.agent.core.model.ActionOutcome
import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.ScrollDirection
import dev.personalai.agent.core.model.UiElement
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Performs UI actions through the accessibility service. Prefers node actions (ACTION_CLICK,
 * ACTION_SET_TEXT, ACTION_SCROLL_*); coordinate gestures are used only when the user allowed them
 * in Settings and no node action is available.
 */
@Singleton
class GestureController @Inject constructor() {

    private val resolver = ElementResolver()

    suspend fun perform(
        service: AccessibilityService,
        action: AgentAction,
        screen: ScreenSnapshot?,
        allowCoordinates: Boolean,
    ): ActionOutcome = when (action) {
        AgentAction.Back -> global(service, AccessibilityService.GLOBAL_ACTION_BACK)
        AgentAction.Home -> global(service, AccessibilityService.GLOBAL_ACTION_HOME)
        is AgentAction.Tap -> withTarget(service, screen, action.target, editable = false) { node, el ->
            val clickable = clickableAncestor(node)
            when {
                clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK) -> ActionOutcome.Done
                allowCoordinates -> tapAt(service, el.bounds)
                else -> ActionOutcome.Failed("The element can't be tapped through accessibility, and coordinate taps are off in Settings.")
            }
        }
        is AgentAction.TypeText -> withTarget(service, screen, action.target, editable = true) { node, _ ->
            when {
                node.isPassword -> ActionOutcome.Failed("The agent never types into password fields.")
                !node.isEditable -> ActionOutcome.Failed("That element is not a text field.")
                else -> {
                    node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.text)
                    }
                    if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) ActionOutcome.Done
                    else ActionOutcome.Failed("The app did not accept the text.")
                }
            }
        }
        is AgentAction.Scroll -> scroll(service, screen, action, allowCoordinates)
        else -> ActionOutcome.Failed("${action.type} is not a UI action.")
    }

    private fun global(service: AccessibilityService, id: Int): ActionOutcome =
        if (service.performGlobalAction(id)) ActionOutcome.Done else ActionOutcome.Failed("Android refused the navigation action.")

    private suspend fun withTarget(
        service: AccessibilityService,
        screen: ScreenSnapshot?,
        selector: dev.personalai.agent.core.model.ElementSelector,
        editable: Boolean,
        block: suspend (AccessibilityNodeInfo, UiElement) -> ActionOutcome,
    ): ActionOutcome {
        screen ?: return ActionOutcome.Failed("The screen could not be read.", retryable = true)
        val el = when (val r = resolver.resolve(selector, screen, wantEditable = editable)) {
            is ElementResolver.Result.Found -> r.element
            is ElementResolver.Result.NotFound -> return ActionOutcome.Failed(r.reason, retryable = true)
        }
        val root = service.rootInActiveWindow ?: return ActionOutcome.Failed("The screen is not available.", retryable = true)
        if (root.packageName?.toString() != screen.packageName) {
            return ActionOutcome.Failed("A different app is now in front.", retryable = true)
        }
        val node = nodeAtPath(root, el.id)
            ?: return ActionOutcome.Failed("The screen changed before the action.", retryable = true)
        if (!sameElement(node, el)) return ActionOutcome.Failed("The screen changed before the action.", retryable = true)
        return block(node, el)
    }

    /** Follows a parser path ("0.3.1") from the root. */
    private fun nodeAtPath(root: AccessibilityNodeInfo, path: String): AccessibilityNodeInfo? {
        val parts = path.split('.').mapNotNull(String::toIntOrNull)
        if (parts.firstOrNull() != 0) return null
        var node: AccessibilityNodeInfo = root
        for (index in parts.drop(1)) {
            node = node.getChild(index) ?: return null
        }
        return node
    }

    private fun sameElement(node: AccessibilityNodeInfo, el: UiElement): Boolean {
        val r = Rect().also(node::getBoundsInScreen)
        val overlaps = r.left < el.bounds.right && r.right > el.bounds.left && r.top < el.bounds.bottom && r.bottom > el.bounds.top
        val textOk = node.isPassword || el.text == null || node.text == null || el.text == node.text.toString().replace(Regex("\\s+"), " ").trim().take(200)
        return overlaps && textOk
    }

    private fun clickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var n: AccessibilityNodeInfo? = node
        var depth = 0
        while (n != null && depth < 6) {
            if (n.isClickable && n.isEnabled) return n
            n = n.parent
            depth++
        }
        return null
    }

    private suspend fun scroll(service: AccessibilityService, screen: ScreenSnapshot?, action: AgentAction.Scroll, allowCoordinates: Boolean): ActionOutcome {
        val forward = action.direction == ScrollDirection.DOWN || action.direction == ScrollDirection.RIGHT
        val root = service.rootInActiveWindow ?: return ActionOutcome.Failed("The screen is not available.", retryable = true)
        val target: AccessibilityNodeInfo? = action.target?.let { sel ->
            screen?.let { s -> (resolver.resolve(sel, s) as? ElementResolver.Result.Found)?.element?.id?.let { nodeAtPath(root, it) } }
        } ?: largestScrollable(root)
        val id = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        if (target != null && target.performAction(id)) return ActionOutcome.Done
        if (!allowCoordinates) return ActionOutcome.Failed("Nothing on this screen can scroll that way.")
        val r = Rect()
        (target ?: root).getBoundsInScreen(r)
        return swipe(service, Bounds(r.left, r.top, r.right, r.bottom), action.direction)
    }

    private fun largestScrollable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>().apply { add(root to 0) }
        var visited = 0
        while (queue.isNotEmpty() && visited < 400) {
            val (n, depth) = queue.removeFirst()
            visited++
            if (n.isScrollable && n.isVisibleToUser) {
                val r = Rect().also(n::getBoundsInScreen)
                val area = r.width() * r.height()
                if (area > bestArea) { best = n; bestArea = area }
            }
            if (depth < 30) for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it to depth + 1) }
        }
        return best
    }

    private suspend fun tapAt(service: AccessibilityService, b: Bounds): ActionOutcome {
        val path = Path().apply { moveTo(b.centerX.toFloat(), b.centerY.toFloat()) }
        return dispatch(service, GestureDescription.StrokeDescription(path, 0, 60))
    }

    private suspend fun swipe(service: AccessibilityService, b: Bounds, dir: ScrollDirection): ActionOutcome {
        val cx = b.centerX.toFloat(); val cy = b.centerY.toFloat()
        val dx = b.width * 0.3f; val dy = b.height * 0.3f
        val path = Path().apply {
            when (dir) {
                // Content moves opposite to the finger.
                ScrollDirection.DOWN -> { moveTo(cx, cy + dy); lineTo(cx, cy - dy) }
                ScrollDirection.UP -> { moveTo(cx, cy - dy); lineTo(cx, cy + dy) }
                ScrollDirection.RIGHT -> { moveTo(cx + dx, cy); lineTo(cx - dx, cy) }
                ScrollDirection.LEFT -> { moveTo(cx - dx, cy); lineTo(cx + dx, cy) }
            }
        }
        return dispatch(service, GestureDescription.StrokeDescription(path, 0, 300))
    }

    private suspend fun dispatch(service: AccessibilityService, stroke: GestureDescription.StrokeDescription): ActionOutcome =
        suspendCancellableCoroutine { cont ->
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val accepted = service.dispatchGesture(
                gesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) { if (cont.isActive) cont.resume(ActionOutcome.Done) }
                    override fun onCancelled(g: GestureDescription?) { if (cont.isActive) cont.resume(ActionOutcome.Failed("The gesture was interrupted.", retryable = true)) }
                },
                null,
            )
            if (!accepted && cont.isActive) cont.resume(ActionOutcome.Failed("Android refused the gesture."))
        }
}
