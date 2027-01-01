package app.floatingclawd

import android.Manifest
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
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One line, once a day, only when something is left. */
object Reminder {
    private const val CHANNEL = "daily"
    private const val ID = 1

    fun createChannel(context: Context) = manager(context).createNotificationChannel(
        NotificationChannel(CHANNEL, "Daily reminder", NotificationManager.IMPORTANCE_HIGH),
    )

    fun allowed(context: Context) = manager(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun show(context: Context) = post(context, quiet = false)

    /** Keeps a reminder that is already on screen true, or removes it. Never brings one up. */
    fun refresh(context: Context) {
        if (manager(context).activeNotifications.any { it.id == ID }) post(context, quiet = true)
    }

    private fun post(context: Context, quiet: Boolean) {
        val repo = context.app.repo
        val line = reminderLine(repo.state.value.view(repo.today()).open)
        if (line == null) { manager(context).cancel(ID); return }
        if (!allowed(context)) return
        val now = ZonedDateTime.now()
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        manager(context).notify(
            ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setColor(repo.state.value.settings.skin.body.toInt())
                .setContentTitle(line)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .setOnlyAlertOnce(quiet)
                .setTimeoutAfter(Duration.between(now, Alarms.nextMidnight(now)).toMillis()) // it says "today"
                .build(),
        )
    }

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
}

object Alarms {
    const val MIDNIGHT = "app.floatingclawd.MIDNIGHT"
    const val REMIND = "app.floatingclawd.REMIND"
    private const val TEN_MINUTES = 600_000L

    fun nextMidnight(now: ZonedDateTime): ZonedDateTime = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)

    /** The next time the clock shows [minuteOfDay]; tomorrow if that has passed or [today] is already taken care of. */
    fun nextReminder(now: ZonedDateTime, minuteOfDay: Int, today: Boolean): ZonedDateTime {
        val time = LocalTime.ofSecondOfDay(minuteOfDay * 60L)
        val at = now.toLocalDate().atTime(time).atZone(now.zone)
        return if (today && at > now) at else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
    }

    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val now = ZonedDateTime.now()
        am.set(AlarmManager.RTC, nextMidnight(now).toInstant().toEpochMilli() + 1_000, intent(context, MIDNIGHT, 0))

        // Exact alarms need a permission that is off by default, so ask twice: a ten-minute window for a phone in
        // use, and a looser one that still gets through deep sleep. The first to arrive wins (see remindedOn).
        val windowed = intent(context, REMIND, 1)
        val idle = intent(context, REMIND, 2)
        val saved = context.app.repo.state.value.saved
        if (!saved.settings.remind || !context.app.repo.state.value.signedIn) { am.cancel(windowed); am.cancel(idle); return }
        val at = nextReminder(now, saved.settings.remindAt, today = saved.remindedOn != now.toLocalDate().toString()).toInstant().toEpochMilli()
        am.setWindow(AlarmManager.RTC_WAKEUP, at, TEN_MINUTES, windowed)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, idle)
    }

    private fun intent(context: Context, action: String, code: Int) = PendingIntent.getBroadcast(
        context, code, Intent(context, AlarmReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.app
        val done = goAsync()
        app.scope.launch {
            try {
                if (intent.action == Alarms.REMIND) remind(app) else app.showEverywhere() // new day, new clock or new version
                Alarms.schedule(app)
            } finally { done.finish() }
        }
    }

    private suspend fun remind(app: App) {
        val state = app.repo.state.value
        if (!state.signedIn || !state.settings.remind || !app.repo.claimReminder(LocalDate.now())) return
        // Ask the server first, so a task ticked on the laptop is not counted. Don't wait long for it.
        withTimeoutOrNull(7_000) { app.scope.async { app.sync() }.await() }
        Reminder.show(app)
    }
}
