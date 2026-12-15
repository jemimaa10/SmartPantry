package com.example.mts.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.mts.MainActivity
import com.example.mts.R
import com.example.mts.SmartPantryApp
import com.example.mts.data.PantryItem
import com.example.mts.ui.common.addDays
import com.example.mts.ui.common.millisToIso
import java.util.Calendar
import java.util.concurrent.TimeUnit

private const val CHANNEL_ID = "pantry_reminders"
// Renamed whenever the request changes (fixed morning hour, then no network constraint),
// so old installs drop their stored request and reschedule.
private const val WORK_NAME = "daily_reminders_v3"
private val LEGACY_WORK_NAMES = listOf("daily_reminders", "daily_reminders_morning")
private const val REMINDER_HOUR = 7
private const val EXPIRY_NOTIFICATION = 1
private const val MEAL_NOTIFICATION = 2
private const val PREFS = "reminders"
private const val KEY_SIGNATURE = "expiry_signature"
private const val KEY_NOTIFIED_ON = "expiry_notified_on"
/** An unchanged list of expiring items is shown again after this many days, not every morning. */
internal const val REPEAT_AFTER_DAYS = 3

/** Pantry batches that need attention today, by how urgent they are. */
internal data class ExpiryDigest(
    val expired: List<PantryItem>,
    val today: List<PantryItem>,
    val soon: List<PantryItem>,
) {
    val isEmpty get() = expired.isEmpty() && today.isEmpty() && soon.isEmpty()

    /** Changes when a batch is added, used up, or moves to a more urgent group. */
    val signature: String
        get() = (expired.map { "E:${it.id}" } + today.map { "T:${it.id}" } + soon.map { "S:${it.id}" })
            .sorted().joinToString(",")
}

/** Groups items by their expiry date the same way the backend does; dates are YYYY-MM-DD. */
internal fun expiryDigest(items: List<PantryItem>, todayIso: String, soonDays: Int): ExpiryDigest {
    val soonLimit = addDays(todayIso, soonDays)
    val dated = items.filter { it.expiresAt != null }
    return ExpiryDigest(
        expired = dated.filter { it.expiresAt!! < todayIso },
        today = dated.filter { it.expiresAt == todayIso },
        soon = dated.filter { it.expiresAt!! > todayIso && it.expiresAt <= soonLimit },
    )
}

/** Notify when the list changed, or when the same list was last shown [REPEAT_AFTER_DAYS] or more days ago. */
internal fun shouldNotify(signature: String, lastSignature: String?, lastNotifiedOn: String?, todayIso: String): Boolean =
    signature != lastSignature || lastNotifiedOn == null || addDays(lastNotifiedOn, REPEAT_AFTER_DAYS) <= todayIso

private fun todayIso(): String = millisToIso(Calendar.getInstance().run { timeInMillis + timeZone.getOffset(timeInMillis) })

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as SmartPantryApp
        if (app.tokens.refreshToken() == null) return Result.success()

        return try {
            val prefs = app.api.me().notifications
            if (prefs.expiryEnabled) notifyExpiring(app, prefs.expiryDaysBefore)
            if (prefs.mealPlanEnabled) notifyMeals(app)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private suspend fun notifyExpiring(app: SmartPantryApp, soonDays: Int) {
        // Statuses are worked out here from the dates, so a pantry served from the offline
        // cache is still judged against today rather than the day it was saved.
        val today = todayIso()
        val digest = expiryDigest(app.api.pantry(), today, soonDays)
        val store = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (digest.isEmpty) {
            NotificationManagerCompat.from(app).cancel(EXPIRY_NOTIFICATION)
            store.edit().remove(KEY_SIGNATURE).remove(KEY_NOTIFIED_ON).apply()
            return
        }
        if (!shouldNotify(digest.signature, store.getString(KEY_SIGNATURE, null), store.getString(KEY_NOTIFIED_ON, null), today)) return

        val title = if (digest.expired.isNotEmpty()) {
            app.resources.getQuantityString(R.plurals.notif_expired_title, digest.expired.size, digest.expired.size)
        } else {
            val count = digest.today.size + digest.soon.size
            app.resources.getQuantityString(R.plurals.notif_expiry_title, count, count)
        }
        val lines = listOf(
            R.string.notif_expiry_expired to digest.expired,
            R.string.notif_expiry_today to digest.today,
            R.string.notif_expiry_soon to digest.soon,
        ).filter { it.second.isNotEmpty() }.map { (label, items) -> app.getString(label, nameList(items)) }

        if (post(EXPIRY_NOTIFICATION, title, lines.joinToString("\n"), MainActivity.OPEN_EXPIRY)) {
            store.edit().putString(KEY_SIGNATURE, digest.signature).putString(KEY_NOTIFIED_ON, today).apply()
        }
    }

    private fun nameList(items: List<PantryItem>): String {
        val names = items.map { it.name }.distinct()
        val shown = names.take(4).joinToString(", ")
        return if (names.size > 4) "$shown, +${names.size - 4}" else shown
    }

    private suspend fun notifyMeals(app: SmartPantryApp) {
        val today = todayIso()
        val meals = app.api.mealWeek(today).items.filter { it.date == today }
        if (meals.isEmpty()) return
        post(
            MEAL_NOTIFICATION,
            app.getString(R.string.notif_meal_title),
            meals.joinToString(", ") { it.recipe.title },
            MainActivity.OPEN_PLANNER,
        )
    }

    /** Shows the notification; false when notifications are not allowed. */
    private fun post(id: Int, title: String, body: String, openTarget: String): Boolean {
        val context = applicationContext
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return false

        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, openTarget)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_leaf)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
        return true
    }

    companion object {
        fun schedule(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_channel),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
                context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
            }
            // No network constraint: offline, the API serves the last saved pantry, so the
            // reminder still arrives in the morning instead of waiting for a connection.
            val request = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(millisUntilNextReminder(Calendar.getInstance()), TimeUnit.MILLISECONDS)
                .build()
            val work = WorkManager.getInstance(context)
            LEGACY_WORK_NAMES.forEach(work::cancelUniqueWork)
            work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** Delay until the next reminder hour, so the daily run lands in the morning rather than at install time. */
        internal fun millisUntilNextReminder(now: Calendar): Long {
            val next = (now.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, REMINDER_HOUR)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
            }
            return next.timeInMillis - now.timeInMillis
        }
    }
}
