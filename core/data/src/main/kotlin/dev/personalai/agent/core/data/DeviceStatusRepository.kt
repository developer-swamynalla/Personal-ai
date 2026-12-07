package dev.personalai.agent.core.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Result of checking this app's own network capability, read from the installed package. */
data class NetworkPolicyStatus(
    /** Permissions in the installed APK that would allow network access. Empty means none. */
    val networkPermissions: List<String>,
) {
    val isOffline: Boolean get() = networkPermissions.isEmpty()
}

/** Reads real device and app state for the dashboard and security screen. */
@Singleton
class DeviceStatusRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /**
     * Inspects the installed package's requested permissions. Android cannot open sockets for an
     * app without INTERNET, so an empty result is an enforceable guarantee, not a promise.
     */
    fun networkPolicy(): NetworkPolicyStatus {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        }
        val requested = info.requestedPermissions.orEmpty().toList()
        return NetworkPolicyStatus(requested.filter { it in NETWORK_PERMISSIONS })
    }

    fun isMicrophoneGranted(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Battery percentage from the system battery service, or null if unavailable. */
    fun batteryPercent(): Int? {
        val bm = context.getSystemService(BatteryManager::class.java) ?: return null
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
    }

    private companion object {
        val NETWORK_PERMISSIONS = setOf(
            Manifest.permission.INTERNET,
            Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.CHANGE_NETWORK_STATE,
            Manifest.permission.ACCESS_WIFI_STATE,
        )
    }
}
