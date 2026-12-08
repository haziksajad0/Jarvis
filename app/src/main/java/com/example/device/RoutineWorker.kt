package com.example.device

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.data.db.AutomationRoutineEntity
import com.example.data.db.ExecutionLogEntity
import com.example.data.db.JarvisDatabase
import java.util.Calendar
import java.util.concurrent.TimeUnit

private const val ROUTINE_CHANNEL_ID = "jarvis_routine_channel"

class RoutineWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val routineId = inputData.getLong(KEY_ROUTINE_ID, -1L)
        val title = inputData.getString(KEY_TITLE) ?: "JARVIS Scheduled Task"
        val message = inputData.getString(KEY_MESSAGE) ?: "Scheduled routine is ready for execution."

        if (routineId > 0L) {
            val db = JarvisDatabase.getInstance(applicationContext)
            val routine = db.routineDao().getRoutineById(routineId)
            if (routine == null || !routine.isEnabled) {
                return Result.success()
            }
            db.routineDao().updateLastRunAt(routineId, System.currentTimeMillis())
            db.executionLogDao().insertLog(
                ExecutionLogEntity(
                    routineId = routineId,
                    actionType = "SCHEDULED_ROUTINE",
                    actionSummary = "Triggered scheduled routine: ${routine.name}",
                    status = "EXECUTED"
                )
            )
            postRoutineNotification(
                title = "JARVIS Routine: ${routine.name}",
                message = routine.description.ifBlank { "Tap to open JARVIS HUD and review routine." }
            )
        } else {
            postRoutineNotification(title = title, message = message)
        }
        return Result.success()
    }

    private fun postRoutineNotification(title: String, message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ROUTINE_CHANNEL_ID,
                applicationContext.getString(R.string.routine_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = applicationContext.getString(R.string.routine_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            applicationContext,
            title.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, ROUTINE_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        nm.notify((System.currentTimeMillis() % 100_000).toInt(), notification)
    }

    companion object {
        const val KEY_ROUTINE_ID = "routine_id"
        const val KEY_TITLE = "title"
        const val KEY_MESSAGE = "message"
    }
}

class RoutineScheduler(private val context: Context) {

    fun syncRoutineSchedule(routine: AutomationRoutineEntity) {
        val workName = uniqueName(routine.id)
        val wm = WorkManager.getInstance(context)
        if (!routine.isEnabled || routine.triggerType != "SCHEDULED_TIME") {
            wm.cancelUniqueWork(workName)
            return
        }

        val delayMillis = computeDelayUntilTime(routine.triggerValue)
        val input = Data.Builder()
            .putLong(RoutineWorker.KEY_ROUTINE_ID, routine.id)
            .putString(RoutineWorker.KEY_TITLE, routine.name)
            .putString(RoutineWorker.KEY_MESSAGE, routine.description)
            .build()

        val request = PeriodicWorkRequestBuilder<RoutineWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(input)
            .addTag("jarvis_routine_${routine.id}")
            .build()

        wm.enqueueUniquePeriodicWork(
            workName,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelRoutineSchedule(routineId: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(routineId))
    }

    private fun uniqueName(id: Long): String = "jarvis_scheduled_routine_$id"

    private fun computeDelayUntilTime(hhmm: String): Long {
        val parts = hhmm.split(":")
        val targetHour = parts.getOrNull(0)?.filter { it.isDigit() }?.toIntOrNull()?.coerceIn(0, 23) ?: 8
        val targetMin = parts.getOrNull(1)?.filter { it.isDigit() }?.toIntOrNull()?.coerceIn(0, 59) ?: 0

        val now = Calendar.getInstance()
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, targetHour)
            set(Calendar.MINUTE, targetMin)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (before(now)) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return (next.timeInMillis - now.timeInMillis).coerceAtLeast(60_000L)
    }
}
