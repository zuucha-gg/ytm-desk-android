package app.ytmdesk.android.playback

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import app.ytmdesk.android.DeskApplication
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.core.Diagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID

internal data class PlaybackAlarm(val token: String, val at: Long, val track: Track)

internal data class SleepTimerState(val endsAtMs: Long = 0L, val endOfTrack: Boolean = false) {
    val active: Boolean get() = endOfTrack || endsAtMs > System.currentTimeMillis()
}

internal fun nextPlaybackTime(now: ZonedDateTime, time: LocalTime): ZonedDateTime {
    val today = LocalDateTime.of(now.toLocalDate(), time).atZone(now.zone)
    return if (today.isAfter(now)) today else LocalDateTime.of(now.toLocalDate().plusDays(1), time).atZone(now.zone)
}

internal class ScheduledPlayback(private val context: Context) {
    private val prefs = context.getSharedPreferences("scheduled-playback", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(AlarmManager::class.java)
    private val current = MutableStateFlow(read())
    val alarm = current.asStateFlow()
    private val sleepMutable = MutableStateFlow(SleepTimerState())
    val sleepTimer = sleepMutable.asStateFlow()

    fun startSleepTimer(minutes: Int) {
        val ms = minutes.coerceIn(1, 360) * 60_000L
        sleepMutable.value = SleepTimerState(endsAtMs = System.currentTimeMillis() + ms, endOfTrack = false)
    }

    fun startEndOfTrackSleep() {
        sleepMutable.value = SleepTimerState(endsAtMs = 0L, endOfTrack = true)
    }

    fun cancelSleepTimer() {
        sleepMutable.value = SleepTimerState()
    }

    fun remainingSleepMs(): Long? {
        val state = sleepMutable.value
        if (state.endsAtMs <= 0L) return null
        return (state.endsAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    fun canSchedule(): Boolean = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()

    fun schedule(at: Long, track: Track): Boolean {
        if (!canSchedule() || at <= System.currentTimeMillis() || !track.id.matches(videoId)) return false
        val previous = current.value
        val next = PlaybackAlarm(UUID.randomUUID().toString(), at, track)
        if (!write(next)) return false
        if (!register(next)) {
            write(previous)
            return false
        }
        return true
    }

    fun cancel(): Boolean {
        if (!write(null)) return false
        pending(null, PendingIntent.FLAG_NO_CREATE)?.let { manager.cancel(it); it.cancel() }
        return true
    }

    fun restorePendingAlarm() {
        val next = current.value ?: return
        if (next.at <= System.currentTimeMillis()) cancel()
        else if (canSchedule()) register(next)
    }

    fun clearExpired() {
        if (current.value?.let { System.currentTimeMillis() - it.at > 300_000L } == true) cancel()
    }

    fun ready(token: String?): PlaybackAlarm? = current.value?.takeIf {
        it.token == token && System.currentTimeMillis() - it.at in 0L..300_000L
    }

    fun take(token: String?): PlaybackAlarm? = ready(token)?.takeIf { write(null) }

    private fun register(next: PlaybackAlarm): Boolean = try {
        manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at,
            requireNotNull(pending(next.token, PendingIntent.FLAG_UPDATE_CURRENT)))
        true
    } catch (failure: SecurityException) {
        Diagnostics.record("playback.schedule.permission_denied", failure)
        false
    }

    private fun pending(token: String?, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, 0, Intent(context, PlaybackAlarmReceiver::class.java).setAction(ALARM_ACTION).putExtra(TOKEN, token),
        flags or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun read(): PlaybackAlarm? {
        val token = prefs.getString(TOKEN, null) ?: return null
        val id = prefs.getString("track", null)?.takeIf(videoId::matches) ?: return null
        val at = prefs.getLong("at", 0L)
        return PlaybackAlarm(token, at, Track(id, prefs.getString("title", "").orEmpty(),
            prefs.getString("artist", "").orEmpty(), prefs.getString("artwork", "").orEmpty()))
    }

    private fun write(next: PlaybackAlarm?): Boolean {
        val edit = prefs.edit().clear()
        if (next != null) edit.putString(TOKEN, next.token).putLong("at", next.at)
            .putString("track", next.track.id).putString("title", next.track.title)
            .putString("artist", next.track.artist).putString("artwork", next.track.artwork)
        return edit.commit().also { if (it) current.value = next }
    }

    companion object {
        internal const val START_ACTION = "app.ytmdesk.android.START_SCHEDULED_PLAYBACK"
        internal const val ALARM_ACTION = "app.ytmdesk.android.SCHEDULED_PLAYBACK"
        internal const val TOKEN = "alarm_token"
        private val videoId = Regex("[A-Za-z0-9_-]{11}")
    }
}

class PlaybackAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduler = (context.applicationContext as DeskApplication).scheduledPlayback
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) {
            scheduler.restorePendingAlarm()
        } else if (intent.action == ScheduledPlayback.ALARM_ACTION) {
            val token = intent.getStringExtra(ScheduledPlayback.TOKEN)
            if (scheduler.ready(token) == null) return
            try {
                context.startForegroundService(Intent(context, PlaybackService::class.java)
                    .setAction(ScheduledPlayback.START_ACTION).putExtra(ScheduledPlayback.TOKEN, token))
            } catch (failure: IllegalStateException) {
                scheduler.take(token)
                Diagnostics.record("playback.schedule.start_blocked", failure)
            }
        }
    }
}
