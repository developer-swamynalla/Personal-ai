package dev.personalai.agent.core.perception

import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.model.ElementType
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.UiElement
import dev.personalai.agent.core.model.WindowProtection

/** Signals about the active window, gathered by the platform layer before parsing. */
data class WindowSignals(
    val packageName: String?,
    val windowTitle: String?,
    /** True when the device is locked (keyguard showing). */
    val keyguardLocked: Boolean,
    /** True when the active window is an ordinary application window. */
    val isApplicationWindow: Boolean,
    val screenBounds: Bounds,
)

/**
 * Builds a [ScreenSnapshot] and decides how much of the window may be read at all.
 * Protected apps and locked devices are never traversed: their content is not read into memory.
 */
class ScreenAnalyzer(
    private val parser: UIHierarchyParser = UIHierarchyParser(),
    private val isProtectedPackage: (String) -> Boolean,
) {
    /** Whether the window may be traversed. Checked before any node text is read. */
    fun mayRead(signals: WindowSignals): Boolean =
        !signals.keyguardLocked && signals.packageName != null && !isProtectedPackage(signals.packageName)

    fun analyze(signals: WindowSignals, root: NodeView?, nowMillis: Long): ScreenSnapshot {
        val pkg = signals.packageName.orEmpty()
        if (!mayRead(signals)) {
            val protection = if (signals.keyguardLocked || pkg.isNotEmpty()) WindowProtection.PROTECTED else WindowProtection.UNKNOWN
            return ScreenSnapshot(pkg, null, emptyList(), nowMillis, protection)
        }
        if (root == null) return ScreenSnapshot(pkg, null, emptyList(), nowMillis, WindowProtection.UNKNOWN)

        val result = parser.parse(root, signals.screenBounds)
        val protection = when {
            !signals.isApplicationWindow -> WindowProtection.UNKNOWN
            result.elements.any { it.password } -> WindowProtection.PROTECTED
            else -> WindowProtection.NOT_PROTECTED
        }
        return ScreenSnapshot(
            packageName = pkg,
            screenTitle = signals.windowTitle?.takeIf { it.isNotBlank() } ?: guessTitle(result.elements, signals.screenBounds),
            elements = result.elements,
            capturedAtMillis = nowMillis,
            windowProtection = protection,
        )
    }

    /** The first plain text near the top of the screen is usually the screen's title. */
    internal fun guessTitle(elements: List<UiElement>, screen: Bounds): String? {
        val topBand = screen.top + screen.height * 0.18
        return elements
            .filter { it.type == ElementType.TEXT && it.bounds.top < topBand && !it.text.isNullOrBlank() }
            .minByOrNull { it.bounds.top }
            ?.text
            ?.take(60)
    }
}
