package dev.personalai.agent.platform.execution

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import dev.personalai.agent.core.execution.AppNameMatcher
import dev.personalai.agent.core.model.ActionOutcome
import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.SystemScreen
import dev.personalai.agent.core.security.SecurityPolicy
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Performs system operations through public Android intents. Every intent opens UI the user can
 * see; nothing here completes an action silently (the dialer doesn't call, the calendar and
 * clock apps wait for the user to save).
 */
@Singleton
class IntentDispatcher @Inject constructor(
    private val apps: InstalledApps,
) {
    private val matcher = AppNameMatcher()

    /** [context] should be the accessibility service, which may start activities from the background. */
    fun dispatch(context: Context, action: AgentAction): ActionOutcome = try {
        when (action) {
            is AgentAction.OpenApp -> openApp(context, action)
            is AgentAction.OpenSystemScreen -> start(context, Intent(settingsAction(action.screen)))
            is AgentAction.OpenUrl -> {
                val uri = Uri.parse(action.url.trim())
                if (uri.scheme?.lowercase() !in SecurityPolicy.allowedUrlSchemes) ActionOutcome.Failed("Only web links can be opened.")
                else start(context, Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
            }
            is AgentAction.Dial -> start(context, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", action.number.filter { it.isDigit() || it == '+' }, null)))
            is AgentAction.ShareText -> start(
                context,
                Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, action.text), null),
            )
            is AgentAction.CreateCalendarEvent -> start(
                context,
                Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, action.title)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, action.startMillis)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, action.endMillis ?: (action.startMillis + 3_600_000))
                    .apply { action.location?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) } },
            )
            is AgentAction.SetAlarm -> start(
                context,
                Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, action.hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, action.minute)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                    .apply { action.label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } },
            )
            else -> ActionOutcome.Failed("${action.type} is not a system action.")
        }
    } catch (e: SecurityException) {
        ActionOutcome.Failed("Android did not allow that action.")
    }

    private fun openApp(context: Context, action: AgentAction.OpenApp): ActionOutcome {
        val pkg = action.packageName?.takeIf(apps::isInstalled) ?: run {
            val name = action.appName ?: action.packageName ?: return ActionOutcome.Failed("No app was named.")
            when (val m = matcher.match(name, apps.list())) {
                is AppNameMatcher.Result.Match -> m.app.packageName
                is AppNameMatcher.Result.Ambiguous ->
                    return ActionOutcome.Failed("Several apps match \"$name\": ${m.options.joinToString { it.label }}.")
                AppNameMatcher.Result.NoMatch -> return ActionOutcome.Failed("\"$name\" is not installed.")
            }
        }
        // The name might resolve to a protected app that the security gate couldn't recognise from
        // the name alone (so the user was never asked). Refuse in that case.
        val gateKnew = action.packageName == pkg || action.appName?.let(SecurityPolicy::isFinancialAppName) == true
        if (SecurityPolicy.isProtectedPackage(pkg) && !gateKnew) {
            return ActionOutcome.Failed("\"${action.appName}\" is a protected app. Open it yourself.")
        }
        val launch = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return ActionOutcome.Failed("That app can't be opened directly.")
        return start(context, launch)
    }

    private fun start(context: Context, intent: Intent): ActionOutcome = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ActionOutcome.Done
    } catch (e: ActivityNotFoundException) {
        ActionOutcome.Failed("No app on this phone can handle that.")
    }

    private fun settingsAction(screen: SystemScreen): String = when (screen) {
        SystemScreen.SETTINGS -> Settings.ACTION_SETTINGS
        SystemScreen.WIFI -> Settings.ACTION_WIFI_SETTINGS
        SystemScreen.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
        SystemScreen.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
        SystemScreen.SOUND -> Settings.ACTION_SOUND_SETTINGS
        SystemScreen.BATTERY -> Intent.ACTION_POWER_USAGE_SUMMARY
        SystemScreen.APP_NOTIFICATIONS -> Settings.ACTION_APPLICATION_SETTINGS
        SystemScreen.ACCESSIBILITY -> Settings.ACTION_ACCESSIBILITY_SETTINGS
        SystemScreen.LOCATION -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
        SystemScreen.DATE -> Settings.ACTION_DATE_SETTINGS
        SystemScreen.INTERNAL_STORAGE -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
    }
}
