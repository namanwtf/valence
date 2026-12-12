package io.github.namanwtf.valence.ui

import kotlin.test.assertEquals
import kotlin.test.Test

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
}
