package com.example.voice

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.preferences.JarvisPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val BOOT_CHANNEL_ID = "jarvis_boot_channel"
private const val BOOT_NOTIFICATION_ID = 1042

/**
 * Runs after phone reboot. Because Android 15 forbids silently starting a microphone
 * foreground service from BOOT_COMPLETED without user interaction, this posts a clear
 * 1-tap notification to resume Jarvis Wake-Word Listening immediately.
 */
class JarvisBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED &&
            intent?.action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            return
        }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = JarvisPreferencesRepository(context.applicationContext).settingsFlow.first()
                if (settings.wakeListeningEnabled) {
                    postResumeNotification(context.applicationContext, settings.wakeWord)
                }
            } catch (_: Exception) {
                // Ignore if encrypted storage isn't unlocked yet
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun postResumeNotification(context: Context, wakeWord: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                BOOT_CHANNEL_ID,
                context.getString(R.string.voice_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannel(channel)
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_RESUME_WAKE_SERVICE, true)
        }
        val pendingOpen = PendingIntent.getActivity(
            context,
            42,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, BOOT_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Jarvis AI Ready After Restart")
            .setContentText("Tap to resume background wake-word listening (\"$wakeWord\").")
            .setAutoCancel(true)
            .setContentIntent(pendingOpen)
            .build()

        nm.notify(BOOT_NOTIFICATION_ID, notification)
    }
}
