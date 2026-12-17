package com.studysync.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.AtomicFile
import androidx.core.content.ContextCompat
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import org.json.JSONArray

private const val REMINDER_CHANNEL_ID = "studysync_study_reminders"
private const val EXTRA_TITLE = "study_title"
private const val EXTRA_BODY = "study_body"
private const val EXTRA_ZONE = "study_zone"
private const val EXTRA_NOTIFICATION_ID = "study_notification_id"
private const val MAX_SCHEDULED_ALARMS = 32

internal class StudyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Study session" }
        val body = intent.getStringExtra(EXTRA_BODY).orEmpty()
        val zone = runCatching {
            ZoneId.of(intent.getStringExtra(EXTRA_ZONE) ?: ZoneId.systemDefault().id)
        }.getOrDefault(ZoneId.systemDefault())
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 4100)
        StudyReminderScheduler.postNotification(context, notificationId, title, body, zone)
    }
}

internal object StudyReminderScheduler {
    private val clockFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(REMINDER_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            REMINDER_CHANNEL_ID,
            "Study plan reminders",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Notifications showing the current time and your next study goal or break"
        }
        manager.createNotificationChannel(channel)
    }

    fun scheduleReminders(context: Context, plan: StudyPlanResult, zone: ZoneId) {
        ensureChannel(context)
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        cancelScheduledReminders(context, alarmManager)

        val now = Instant.now()
        val sortedGoals = plan.goals.sortedBy { Instant.parse(it.startsAt) }
        val sortedBreaks = plan.breaks.sortedBy { Instant.parse(it.startsAt) }

        val entries = buildList {
            sortedGoals.filter { !it.completed }.forEachIndexed { index, goal ->
                val start = runCatching { Instant.parse(goal.startsAt) }.getOrNull() ?: return@forEachIndexed
                if (start.isAfter(now)) {
                    val endStamp = localStamp(goal.endsAt, zone, "HH:mm")
                    val nextBreak = sortedBreaks.firstOrNull { it.startsAt == goal.endsAt }
                    val followingGoal = sortedGoals.getOrNull(index + 1)
                    val afterText = when {
                        nextBreak != null -> "Then ${formatBreakDuration(nextBreak.durationMinutes)} break before ${nextBreak.nextGoalTitle}"
                        followingGoal != null -> "Next after this: ${followingGoal.title}"
                        else -> ""
                    }
                    val body = listOfNotNull(
                        goal.goal.takeIf(String::isNotBlank),
                        if (endStamp.isNotBlank()) "Until $endStamp" else null,
                        afterText.takeIf(String::isNotBlank),
                    ).joinToString(" · ")
                    add(Triple(start, goal.title, body))
                }
            }
            sortedBreaks.forEach { br ->
                val start = runCatching { Instant.parse(br.startsAt) }.getOrNull() ?: return@forEach
                if (start.isAfter(now)) {
                    val endStamp = localStamp(br.endsAt, zone, "HH:mm")
                    add(
                        Triple(
                            start,
                            "${br.title} (${formatBreakDuration(br.durationMinutes)})",
                            "Next up at $endStamp: ${br.nextGoalTitle}",
                        ),
                    )
                }
            }
        }.sortedBy { it.first }.take(MAX_SCHEDULED_ALARMS)

        val scheduledIds = JSONArray()
        entries.forEachIndexed { idx, (triggerAt, title, body) ->
            val requestCode = 5000 + idx
            val intent = reminderIntent(context, requestCode, title, body, zone)
            val pending = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val triggerMillis = triggerAt.toEpochMilli()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
            }
            scheduledIds.put(requestCode)
        }
        saveScheduledIds(context, scheduledIds)
    }

    fun sendNextReminderNow(context: Context, plan: StudyPlanResult, zone: ZoneId): Boolean {
        if (!hasNotificationPermission(context)) return false
        val now = Instant.now()
        val upcoming = plan.goals
            .filter { !it.completed }
            .sortedBy { Instant.parse(it.startsAt) }
            .firstOrNull {
                runCatching { Instant.parse(it.endsAt).isAfter(now) }.getOrDefault(true)
            } ?: return false
        val startClock = localStamp(upcoming.startsAt, zone, "HH:mm")
        val endClock = localStamp(upcoming.endsAt, zone, "HH:mm")
        val nextBreak = plan.breaks.firstOrNull { it.startsAt == upcoming.endsAt }
        val body = listOfNotNull(
            upcoming.goal.takeIf(String::isNotBlank),
            if (startClock.isNotBlank() && endClock.isNotBlank()) "Window: $startClock–$endClock" else null,
            nextBreak?.let { "Break after: ${formatBreakDuration(it.durationMinutes)}" },
        ).joinToString(" · ")
        postNotification(context, 4999, upcoming.title, body, zone)
        return true
    }

    @SuppressLint("MissingPermission")
    internal fun postNotification(
        context: Context,
        notificationId: Int,
        nextTaskTitle: String,
        details: String,
        zone: ZoneId,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val nowClock = ZonedDateTime.now(zone).format(clockFormatter)
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, REMINDER_CHANNEL_ID)
            .setSmallIcon(R.drawable.studysync_mark)
            .setContentTitle("$nowClock · Next: $nextTaskTitle")
            .setContentText(details.ifBlank { "Scheduled in your StudySync plan" })
            .setStyle(
                Notification.BigTextStyle()
                    .bigText(details.ifBlank { "Scheduled in your StudySync plan" }),
            )
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        manager.notify(notificationId, notification)
    }

    private fun cancelScheduledReminders(context: Context, alarmManager: AlarmManager) {
        val ids = loadScheduledIds(context)
        for (i in 0 until ids.length()) {
            val code = ids.optInt(i, -1)
            if (code < 0) continue
            val pending = PendingIntent.getBroadcast(
                context,
                code,
                Intent(context, StudyReminderReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            if (pending != null) alarmManager.cancel(pending)
        }
    }

    private fun reminderIntent(
        context: Context,
        requestCode: Int,
        title: String,
        body: String,
        zone: ZoneId,
    ) = Intent(context, StudyReminderReceiver::class.java)
        .putExtra(EXTRA_TITLE, title)
        .putExtra(EXTRA_BODY, body)
        .putExtra(EXTRA_ZONE, zone.id)
        .putExtra(EXTRA_NOTIFICATION_ID, requestCode)

    private fun alarmIdsFile(context: Context) =
        AtomicFile(File(context.noBackupFilesDir, "studysync-alarm-ids.json"))

    private fun loadScheduledIds(context: Context): JSONArray {
        val raw = runCatching {
            alarmIdsFile(context).openRead().use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return JSONArray()
        return runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
    }

    private fun saveScheduledIds(context: Context, ids: JSONArray) {
        val file = alarmIdsFile(context)
        val stream = file.startWrite()
        try {
            stream.write(ids.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }
}
