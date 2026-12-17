package com.studysync.android

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorTimestampTest {
    @Test
    fun usesProfileTimeZoneWhenCreatingAnAssignment() {
        val value = resolveEditorTimestamp(
            LocalDateTime.parse("2026-12-15T18:00"),
            initial = null,
            timezone = ZoneId.of("Asia/Kolkata")
        )

        assertEquals(Instant.parse("2026-12-15T12:30:00Z"), value)
    }

    @Test
    fun preservesAnUnchangedTimeDuringFallBack() {
        val original = "2026-11-01T06:30:19Z"
        val value = resolveEditorTimestamp(
            LocalDateTime.parse("2026-11-01T01:30:19"),
            initial = original,
            timezone = ZoneId.of("America/New_York")
        )

        assertEquals(Instant.parse(original), value)
    }

    @Test(expected = DateTimeException::class)
    fun rejectsTimeThatFallsInASpringForwardGap() {
        resolveEditorTimestamp(
            LocalDateTime.parse("2026-03-08T02:30"),
            initial = null,
            timezone = ZoneId.of("America/New_York")
        )
    }
}
