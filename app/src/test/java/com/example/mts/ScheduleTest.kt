package com.example.mts

import com.example.mts.ui.common.labelLocale
import com.example.mts.ui.recipe.StepTimer
import com.example.mts.work.ReminderWorker
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTest {
    private fun at(hour: Int, minute: Int) = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta")).apply {
        set(2026, Calendar.DECEMBER, 3, hour, minute, 0)
        set(Calendar.MILLISECOND, 0)
    }

    @Test
    fun remindersRunAtSevenInTheMorning() {
        assertEquals(TimeUnit.MINUTES.toMillis(30), ReminderWorker.millisUntilNextReminder(at(6, 30)))
        assertEquals(TimeUnit.HOURS.toMillis(24), ReminderWorker.millisUntilNextReminder(at(7, 0)))
        assertEquals(TimeUnit.HOURS.toMillis(11), ReminderWorker.millisUntilNextReminder(at(20, 0)))
    }

    @Test
    fun pausedTimersKeepTheirRemainingTime() {
        val paused = StepTimer(remainingMs = 90_000)
        assertFalse(paused.running)
        assertEquals(90_000, paused.remainingAt(now = 1_000_000))
    }

    @Test
    fun runningTimersCountDownToZero() {
        val running = StepTimer(remainingMs = 60_000, endsAt = 100_000)
        assertTrue(running.running)
        assertEquals(40_000, running.remainingAt(now = 60_000))
        assertEquals(0, running.remainingAt(now = 200_000))
    }

    @Test
    fun dateLabelsFollowTheAppLanguage() {
        assertEquals("en", labelLocale(Locale.UK).language)
        assertEquals("id", labelLocale(Locale.forLanguageTag("id-ID")).language)
        assertEquals("id", labelLocale(Locale.FRANCE).language)
    }
}
