package dev.personalai.agent.platform.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * The system-bound accessibility service. It holds no logic: it hands itself to
 * [AccessibilityController] and forwards which app is in front. Event text is never read.
 */
@AndroidEntryPoint
class AgentAccessibilityService : AccessibilityService() {

    @Inject lateinit var controller: AccessibilityController

    override fun onServiceConnected() {
        super.onServiceConnected()
        controller.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        controller.onWindowEvent(event.packageName?.toString(), event.eventType)
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        controller.detach(this)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        controller.detach(this)
        super.onDestroy()
    }
}
