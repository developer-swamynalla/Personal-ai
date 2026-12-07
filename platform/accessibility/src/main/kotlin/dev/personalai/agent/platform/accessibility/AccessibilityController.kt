package dev.personalai.agent.platform.accessibility

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.model.ScreenReader
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.perception.ScreenAnalyzer
import dev.personalai.agent.core.perception.UIHierarchyParser
import dev.personalai.agent.core.perception.WindowSignals
import dev.personalai.agent.core.security.SecurityPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton

/** Summary of the last capture, without any screen content, for the execution monitor. */
data class CaptureSummary(val packageName: String, val elementCount: Int, val readable: Boolean, val atMillis: Long)

/**
 * [ScreenReader] backed by the accessibility service. Captures only on request, never in the
 * background, and refuses to traverse protected apps or a locked device.
 */
@Singleton
class AccessibilityController @Inject constructor(
    private val clock: Clock,
) : ScreenReader {

    private var serviceRef: WeakReference<AccessibilityService>? = null
    private val analyzer = ScreenAnalyzer(UIHierarchyParser(), SecurityPolicy::isProtectedPackage)

    private val _availability = MutableStateFlow<Availability>(NEEDS_SETUP)
    override val availability: StateFlow<Availability> = _availability.asStateFlow()

    private val _foregroundPackage = MutableStateFlow<String?>(null)
    /** Package of the app in front, from window events. */
    val foregroundPackage: StateFlow<String?> = _foregroundPackage.asStateFlow()

    private val _lastCapture = MutableStateFlow<CaptureSummary?>(null)
    val lastCapture: StateFlow<CaptureSummary?> = _lastCapture.asStateFlow()

    @Volatile private var lastEventUptime = 0L

    /** The running service, for the action executor (Phase 4). */
    internal val service: AccessibilityService? get() = serviceRef?.get()

    internal fun attach(service: AccessibilityService) {
        serviceRef = WeakReference(service)
        _availability.value = Availability.Available
    }

    internal fun detach(service: AccessibilityService) {
        if (serviceRef?.get() === service) {
            serviceRef = null
            _availability.value = NEEDS_SETUP
            _foregroundPackage.value = null
        }
    }

    internal fun onWindowEvent(packageName: String?, eventType: Int) {
        lastEventUptime = SystemClock.uptimeMillis()
        if (eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && packageName != null) {
            _foregroundPackage.value = packageName
        }
    }

    override suspend fun capture(): ScreenSnapshot? = withContext(Dispatchers.Default) {
        val svc = service ?: return@withContext null
        withTimeoutOrNull(CAPTURE_TIMEOUT_MILLIS) {
            val signals = windowSignals(svc)
            // Decide before touching node content: protected apps and the lock screen are never read.
            val root = if (analyzer.mayRead(signals)) svc.rootInActiveWindow else null
            try {
                val snapshot = analyzer.analyze(signals, root?.let(::AndroidNodeView), clock.nowMillis())
                _lastCapture.value = CaptureSummary(snapshot.packageName, snapshot.elements.size, root != null, snapshot.capturedAtMillis)
                snapshot
            } finally {
                root?.let { AndroidNodeView(it).release() }
            }
        }
    }

    override suspend fun awaitSettled(maxWaitMillis: Long) {
        val deadline = SystemClock.uptimeMillis() + maxWaitMillis
        while (SystemClock.uptimeMillis() < deadline) {
            if (SystemClock.uptimeMillis() - lastEventUptime >= QUIET_MILLIS) return
            delay(50)
        }
    }

    private fun windowSignals(svc: AccessibilityService): WindowSignals {
        val keyguard = svc.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: true
        val active: AccessibilityWindowInfo? = runCatching { svc.windows.firstOrNull { it.isActive } }.getOrNull()
        val activeRoot = runCatching { active?.root }.getOrNull()
        // Only the package name is read here, never node content.
        val fallbackRoot = if (activeRoot == null) svc.rootInActiveWindow else null
        val pkg = (activeRoot ?: fallbackRoot)?.packageName?.toString()
        activeRoot?.let { AndroidNodeView(it).release() }
        fallbackRoot?.let { AndroidNodeView(it).release() }
        return WindowSignals(
            packageName = pkg,
            windowTitle = active?.title?.toString(),
            keyguardLocked = keyguard,
            isApplicationWindow = active?.type == AccessibilityWindowInfo.TYPE_APPLICATION,
            screenBounds = screenBounds(svc),
        )
    }

    private fun screenBounds(context: Context): Bounds {
        val wm = context.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val r = wm.currentWindowMetrics.bounds
            Bounds(r.left, r.top, r.right, r.bottom)
        } else {
            val dm = context.resources.displayMetrics
            Bounds(0, 0, dm.widthPixels, dm.heightPixels)
        }
    }

    private companion object {
        val NEEDS_SETUP = Availability.NeedsSetup("Turn on Personal Agent in Settings > Accessibility.")
        const val CAPTURE_TIMEOUT_MILLIS = 2_000L
        const val QUIET_MILLIS = 300L
    }
}
