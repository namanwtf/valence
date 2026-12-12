package io.github.namanwtf.valence.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GlanceRulesTest {
    private val min = 60_000L
    private val time = { t: Long -> "t${t / min}" }

    @Test
    fun eventTextSaysWhenItStarts() {
        val now = 1_000 * min
        assertEquals("Standup · now, until t1030", GlanceRules.eventText(GlanceEvent(1, "Standup", now - 5 * min, now + 30 * min), now, time))
        assertEquals("Standup · starting now", GlanceRules.eventText(GlanceEvent(1, "Standup", now + 30_000L, now + 30 * min), now, time))
        assertEquals("Standup · in 20 min", GlanceRules.eventText(GlanceEvent(1, "Standup", now + 20 * min, now + 50 * min), now, time))
        assertEquals("Event · t1120", GlanceRules.eventText(GlanceEvent(1, " ", now + 120 * min, now + 180 * min), now, time))
    }

    @Test
    fun aLongEventUnderWayGivesWayToTheNextMeeting() {
        val now = 1_000 * min
        val work = GlanceEvent(1, "Work", now - 120 * min, now + 360 * min)
        val meeting = GlanceEvent(2, "Review", now + 30 * min, now + 60 * min)
        assertEquals(meeting, GlanceRules.pick(listOf(work, meeting), now))
        val call = GlanceEvent(3, "Call", now - 10 * min, now + 20 * min)
        assertEquals(call, GlanceRules.pick(listOf(work, meeting, call), now))
        assertNull(GlanceRules.pick(listOf(work), now))
        assertNull(GlanceRules.pick(listOf(GlanceEvent(4, "Late", now + 13 * 60 * min, now + 14 * 60 * min)), now))
    }

    @Test
    fun theAlarmShowsOnceItIsWithinTwelveHours() {
        val now = 1_000 * min
        assertNull(GlanceRules.alarm(now + 13 * 60 * min, now))
        assertEquals(now + 13 * 60 * min, GlanceRules.alarm(now + 13 * 60 * min, now + 60 * min))
        assertNull(GlanceRules.alarm(now - min, now))
        assertNull(GlanceRules.alarm(null, now))
    }

    @Test
    fun chargingIsAPercentOnlyWhilePlugged() {
        assertEquals(50, GlanceRules.charging(plugged = true, level = 50, scale = 100))
        assertEquals(100, GlanceRules.charging(plugged = true, level = 255, scale = 255))
        assertNull(GlanceRules.charging(plugged = false, level = 50, scale = 100))
        assertNull(GlanceRules.charging(plugged = true, level = -1, scale = 100))
        assertEquals(40, GlanceRules.charging(plugged = true, level = 40, scale = 0))
    }

    @Test
    fun aLongEventShowsBeforeItStartsAndFourHoursIsNotLong() {
        val now = 1_000 * min
        val trip = GlanceEvent(1, "Trip", now + 30 * min, now + 30 * min + 3 * 24 * 60 * min)
        assertEquals(trip, GlanceRules.pick(listOf(trip), now))
        val block = GlanceEvent(2, "Block", now - 60 * min, now - 60 * min + GlanceRules.LONG_EVENT_MS)
        assertEquals(block, GlanceRules.pick(listOf(block), now))
        assertNull(GlanceRules.pick(listOf(block.copy(end = block.end + min)), now))
    }
}
