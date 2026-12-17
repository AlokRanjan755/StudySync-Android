package com.studysync.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TermAttendanceTest {
    @Test
    fun combinedRecordsUseClassCountsInsteadOfAveragingPercentages() {
        val summary = (ClassCounts(attended = 2, held = 2) + ClassCounts(attended = 3, held = 6)).metrics(75)
        assertEquals(62.5, summary.percentage!!, 0.0)
        assertEquals(4L, summary.needed)
        assertTrue(summary.below)
    }

    @Test
    fun displayedRoundingDoesNotCountAsReachingTarget() {
        val summary = ClassCounts(1499, 2000).metrics(75)
        assertEquals(75.0, summary.percentage!!, 0.0)
        assertTrue(summary.below)
        assertEquals(4L, summary.needed)
    }

    @Test
    fun emptyPerfectAndUnreachableTargetsAreDistinct() {
        assertNull(ClassCounts().metrics(75).percentage)
        assertNull(ClassCounts(3, 4).metrics(100).needed)
        assertFalse(ClassCounts(3, 3).metrics(100).below)
        assertEquals(1L, ClassCounts(7, 8).metrics(75).mayMiss)
    }
}
