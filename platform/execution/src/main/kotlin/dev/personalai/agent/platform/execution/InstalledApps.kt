package dev.personalai.agent.platform.execution

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.personalai.agent.core.execution.InstalledApp
import dev.personalai.agent.core.model.AppCatalog
import dev.personalai.agent.core.model.LaunchableApp
import javax.inject.Inject
import javax.inject.Singleton

/** Lists launchable apps (visible through the manifest's LAUNCHER <queries> entry). */
@Singleton
class InstalledApps @Inject constructor(@ApplicationContext private val context: Context) : AppCatalog {

    @Volatile private var cache: Pair<Long, List<InstalledApp>>? = null

    fun list(): List<InstalledApp> {
        cache?.let { (at, apps) -> if (System.currentTimeMillis() - at < CACHE_MILLIS) return apps }
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
        cache = System.currentTimeMillis() to apps
        return apps
    }

    override fun launchableApps(): List<LaunchableApp> = list().map { LaunchableApp(it.label, it.packageName) }

    fun isInstalled(packageName: String): Boolean = list().any { it.packageName == packageName }

    private companion object {
        const val CACHE_MILLIS = 60_000L
    }
}
