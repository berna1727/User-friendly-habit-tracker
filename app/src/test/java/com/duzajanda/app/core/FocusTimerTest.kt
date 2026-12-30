package com.duzajanda.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FocusTimerTest {
    private val min = FocusTimer.MINUTE
    private fun timer(minutes: Int) =
        FocusTimer.start(ActiveTask(LocalDate.of(2026, 12, 23), "- [ ] a"), "a", minutes, 0)

    @Test fun `uyari sureye orantili`() {
        assertNull(timer(2).warningLeadMs)
        assertEquals(1 * min, timer(5).warningLeadMs)
        assertEquals(5 * min, timer(25).warningLeadMs)
        assertEquals(10 * min, timer(120).warningLeadMs)
    }

    @Test fun `uyari bir kez ve yalnizca calisirken`() {
        val t = timer(25)
        assertFalse(t.shouldWarn(19 * min))
        assertTrue(t.shouldWarn(20 * min))
        assertFalse(t.copy(warned = true).shouldWarn(20 * min))
        assertFalse(t.pause(21 * min).shouldWarn(21 * min))
        assertFalse(t.shouldWarn(25 * min))
    }

    @Test fun `duraklat devam et`() {
        val paused = timer(25).pause(10 * min)
        assertEquals(15 * min, paused.remaining(500 * min))
        assertEquals(14 * min, paused.resume(100 * min).remaining(101 * min))
    }

    @Test fun `biter ve uzar`() {
        val t = timer(2)
        assertTrue(t.finished(3 * min))
        val more = t.extend(3 * min, 5)
        assertEquals(5 * min, more.remaining(3 * min))
        assertFalse(more.warned)
    }
}
