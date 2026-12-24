package app.anotelly.android

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.anotelly.core.ui.Reminders
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Keeps the sentences for the coming days where the alarm can read them without opening the notebooks. */
class AndroidReminders(private val context: Context, private val ask: suspend () -> Boolean) : Reminders {
    override suspend fun allow() = ask()
    override fun set(minute: Int?, words: Map<Long, String>) {
        val p = context.getSharedPreferences(StudyReminder.FILE, Context.MODE_PRIVATE)
        p.edit().clear().apply { if (minute != null) { putInt("at", minute); for ((day, text) in words) putString(day.toString(), text) } }.apply()
        StudyReminder.next(context, minute)
    }
}

/** Once a day at about the chosen time; after a restart or a clock change the alarm is set again. */
class StudyReminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val at = p.getInt("at", -1).takeIf { it >= 0 } ?: return
        if (intent.action == RING) p.getString(LocalDate.now().toEpochDay().toString(), null)?.let { show(context, it) }
        next(context, at)
    }
    private fun show(c: Context, text: String) {
        val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(FILE, c.getString(R.string.channel_study), NotificationManager.IMPORTANCE_DEFAULT))
        if (!m.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        m.notify(42, Notification.Builder(c, FILE).setSmallIcon(R.drawable.ic_notebook).setContentTitle(c.getString(R.string.study_today)).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build())
    }
    companion object {
        const val FILE = "study"
        private const val RING = "app.anotelly.STUDY"
        fun next(c: Context, minute: Int?) {
            val alarm = c.getSystemService(AlarmManager::class.java)
            fun ring(n: Int) = PendingIntent.getBroadcast(c, n, Intent(c, StudyReminder::class.java).setAction(RING), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            if (minute == null) { alarm.cancel(ring(0)); alarm.cancel(ring(1)); return }
            var at = LocalDate.now().atTime(minute / 60, minute % 60)
            if (!at.isAfter(LocalDateTime.now())) at = at.plusDays(1)
            val time = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            // Not to the second: that would need a special permission and a reminder does not. The first comes within ten minutes on a device in
            // use; the second also wakes one that has long lain still, but Android may bring it an hour or two late (seen on a tablet).
            // Whichever comes first sets both for the next day, so there is one reminder a day.
            alarm.setWindow(AlarmManager.RTC_WAKEUP, time, 10 * 60_000L, ring(0))
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, ring(1))
        }
    }
}
