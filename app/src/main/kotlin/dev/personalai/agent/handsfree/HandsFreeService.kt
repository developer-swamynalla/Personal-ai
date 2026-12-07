package dev.personalai.agent.handsfree

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import dagger.hilt.android.AndroidEntryPoint
import dev.personalai.agent.MainActivity
import dev.personalai.agent.R
import dev.personalai.agent.core.data.SettingsRepository
import dev.personalai.agent.core.orchestration.AgentCoordinator
import dev.personalai.agent.core.security.ConfirmationManager
import dev.personalai.agent.core.voice.HandsFreeSession
import dev.personalai.agent.core.voice.SpeechInput
import dev.personalai.agent.core.voice.SpeechOutput
import dev.personalai.agent.core.voice.VoiceCommandManager
import dev.personalai.agent.core.voice.WakeWordDetector
import dev.personalai.agent.toVoiceLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps the offline wake-word listener running while the user has hands-free mode on.
 * A foreground service of type "microphone" is the only way Android allows listening while
 * other apps are in front; it shows a permanent notification and the system mic indicator.
 */
@AndroidEntryPoint
class HandsFreeService : Service() {

    @Inject lateinit var wake: WakeWordDetector
    @Inject lateinit var input: SpeechInput
    @Inject lateinit var output: SpeechOutput
    @Inject lateinit var voice: VoiceCommandManager
    @Inject lateinit var confirmations: ConfirmationManager
    @Inject lateinit var coordinator: AgentCoordinator
    @Inject lateinit var settings: SettingsRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var session: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TURN_OFF) {
            scope.launch { settings.setHandsFree(false) }
            stopSelf()
            return START_NOT_STICKY
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        if (session?.isActive != true) {
            session = scope.launch {
                HandsFreeSession(
                    wake = wake,
                    input = input,
                    output = output,
                    voice = voice,
                    confirmations = confirmations,
                    runState = coordinator.state,
                    submit = coordinator::submit,
                    language = { settings.settings.value.language.toVoiceLanguage() },
                    honorific = { settings.settings.value.honorific },
                ).run()
            }
        }
        // Not sticky: Android 14+ forbids restarting a microphone service from the background.
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Hands-free listening", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Mitra listens for its name"
            },
        )
        val name = settings.settings.value.agentName
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val off = PendingIntent.getService(
            this, 1, Intent(this, HandsFreeService::class.java).setAction(ACTION_TURN_OFF), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$name is listening for \"Hey $name\"")
            .setContentText("On this phone only. Nothing is recorded or sent.")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Turn off", off).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        session?.cancel()
        wake.stop()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "hands_free"
        private const val NOTIFICATION_ID = 7
        private const val ACTION_TURN_OFF = "dev.personalai.agent.HANDS_FREE_OFF"

        /** Must be called while the app is in front (Android 14+ rule for microphone services). */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, HandsFreeService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HandsFreeService::class.java))
        }
    }
}
