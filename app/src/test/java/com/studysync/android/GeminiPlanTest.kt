package com.studysync.android

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiPlanTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 16, 9, 0, 0, 0, zone)

    @Test
    fun rejectsUnrecognizedOrIncomprehensiblePdfPlans() {
        val failure = assertThrows(GeminiPlanException::class.java) {
            buildStudyPlan(
                recognized = false,
                documentKind = "unknown",
                errorMessage = "This PDF looks like a receipt rather than an exam schedule or timetable.",
                rawGoals = emptyList(),
                zone = zone,
                now = now,
            )
        }
        assertTrue(failure.message!!.contains("receipt", ignoreCase = true))

        assertThrows(GeminiPlanException::class.java) {
            buildStudyPlan(
                recognized = true,
                documentKind = "timetable",
                errorMessage = "",
                rawGoals = emptyList(),
                zone = zone,
                now = now,
            )
        }
    }

    @Test
    fun insertsBreaksBetweenTenAndOneHundredTwentyMinutesWhenSlackAllows() {
        val plan = buildStudyPlan(
            recognized = true,
            documentKind = "exam_schedule",
            errorMessage = "",
            rawGoals = listOf(
                RawGeminiGoal(
                    title = "Algorithms revision",
                    goal = "Revise DP and graphs",
                    subjectHint = "CS-L-03-C",
                    startsAt = "2026-12-16T10:00",
                    endsAt = "2026-12-16T11:00",
                    estimatedMinutes = 60,
                    deadline = "2026-12-16T18:00",
                ),
                RawGeminiGoal(
                    title = "OS revision",
                    goal = "Revise scheduling and deadlocks",
                    subjectHint = "CS-L-05-C",
                    startsAt = "2026-12-16T11:00",
                    endsAt = "2026-12-16T12:00",
                    estimatedMinutes = 60,
                    deadline = "2026-12-16T18:00",
                ),
                RawGeminiGoal(
                    title = "DBMS revision",
                    goal = "Revise normalization and transactions",
                    subjectHint = "CS-L-04-C",
                    startsAt = "2026-12-16T15:30",
                    endsAt = "2026-12-16T16:30",
                    estimatedMinutes = 60,
                    deadline = "2026-12-16T18:00",
                ),
            ),
            zone = zone,
            now = now,
        )

        assertEquals(3, plan.goals.size)
        assertEquals(2, plan.breaks.size)
        assertTrue(plan.breaks.all { it.durationMinutes in 10..120 })
        // First break is inserted after the 60-min block (15 min).
        assertEquals(15, plan.breaks[0].durationMinutes)
        // Second break caps the 3.5-hour gap at 2 hours (120 min).
        assertEquals(120, plan.breaks[1].durationMinutes)
    }

    @Test
    fun omitsBreakSectionWhenCompletionLeavesNoRoomForBreaks() {
        val tightDeadline = ZonedDateTime.of(2026, 12, 16, 12, 0, 0, 0, zone).toInstant()
        val goal1 = StudyGoal(
            title = "Goal 1",
            goal = "Finish unit 1",
            startsAt = ZonedDateTime.of(2026, 12, 16, 10, 0, 0, 0, zone).toInstant().toString(),
            endsAt = ZonedDateTime.of(2026, 12, 16, 11, 0, 0, 0, zone).toInstant().toString(),
            deadline = tightDeadline.toString(),
        )
        val goal2 = StudyGoal(
            title = "Goal 2",
            goal = "Finish unit 2",
            startsAt = ZonedDateTime.of(2026, 12, 16, 11, 0, 0, 0, zone).toInstant().toString(),
            endsAt = ZonedDateTime.of(2026, 12, 16, 12, 0, 0, 0, zone).toInstant().toString(),
            deadline = tightDeadline.toString(),
        )

        val plan = schedulePlanWithBreaks(listOf(goal1, goal2), zone, completionCutoff = tightDeadline)
        assertEquals(2, plan.goals.size)
        assertTrue(plan.breaks.isEmpty())
        assertEquals(Instant.parse(goal2.endsAt), Instant.parse(plan.goals[1].endsAt))
    }

    @Test
    fun validatesExtractedExamsAndTimetableEntries() {
        val exams = buildExtractedExams(
            recognized = true,
            errorMessage = "",
            rows = listOf(
                RawGeminiExam(
                    title = "Compiler Design Midterm",
                    type = "midterm",
                    startsAt = "2026-12-20T09:30",
                    duration = 90,
                    estimatedPrepMinutes = 180,
                    location = "Hall A",
                    syllabus = "Lexical analysis and parsing",
                    subjectName = "Compiler Design",
                    subjectCode = "cs-l-20-c",
                ),
            ),
            zone = zone,
        )
        assertEquals(1, exams.size)
        assertEquals("Midterm", exams.single().type)
        assertEquals("CS-L-20-C", exams.single().subjectCode)

        val classes = buildExtractedTimetable(
            recognized = true,
            errorMessage = "",
            rows = listOf(
                RawGeminiClass(
                    weekday = 1,
                    start = "9:00",
                    end = "10:00",
                    type = "lab",
                    location = "Lab 2",
                    faculty = "Dr. Rao",
                    subjectName = "Operating Systems",
                    subjectCode = "cs-l-05-c",
                ),
                RawGeminiClass(
                    weekday = 2,
                    start = "11:00",
                    end = "10:00",
                    type = "Lecture",
                    location = "",
                    faculty = "",
                    subjectName = "Invalid End Before Start",
                    subjectCode = "BAD",
                ),
            ),
        )
        assertEquals(1, classes.size)
        assertEquals("09:00", classes.single().start)
        assertEquals("Lab", classes.single().type)
        assertEquals("CS-L-05-C", classes.single().subjectCode)

        assertThrows(GeminiPlanException::class.java) {
            buildExtractedTimetable(recognized = false, errorMessage = "Unreadable timetable", rows = emptyList())
        }
    }

    @Test
    fun detectsTimetableCollisionsAndRemakesStudyPlanAroundClasses() {
        // 2026-12-16 is a Wednesday (weekday = 3).
        val slots = listOf(
            TimetableSlot(
                id = "class-1",
                subjectName = "Data Structures",
                weekday = 3,
                start = LocalTime.of(10, 0),
                end = LocalTime.of(11, 0),
            ),
        )
        val collidingGoal = StudyGoal(
            title = "Study Algorithms",
            goal = "Revise sorting",
            startsAt = ZonedDateTime.of(2026, 12, 16, 10, 30, 0, 0, zone).toInstant().toString(),
            endsAt = ZonedDateTime.of(2026, 12, 16, 11, 30, 0, 0, zone).toInstant().toString(),
        )
        val secondGoal = StudyGoal(
            title = "Study OS",
            goal = "Revise scheduling",
            startsAt = ZonedDateTime.of(2026, 12, 16, 11, 30, 0, 0, zone).toInstant().toString(),
            endsAt = ZonedDateTime.of(2026, 12, 16, 12, 30, 0, 0, zone).toInstant().toString(),
        )

        val conflicts = findTimetableConflicts(listOf(collidingGoal, secondGoal), slots, zone)
        assertEquals(1, conflicts.size)
        assertEquals("Data Structures", conflicts.single().slot.subjectName)

        val remade = rescheduleAroundTimetable(listOf(collidingGoal, secondGoal), slots, zone)
        assertTrue(findTimetableConflicts(remade.goals, slots, zone).isEmpty())
        assertEquals(
            ZonedDateTime.of(2026, 12, 16, 11, 0, 0, 0, zone).toInstant(),
            Instant.parse(remade.goals[0].startsAt),
        )
        assertFalse(remade.breaks.isEmpty())
        assertTrue(remade.breaks.all { it.durationMinutes in 10..120 })
    }

    @Test
    fun detectsPdfByMimeDisplayNameOrMagicHeader() {
        assertEquals(
            "application/pdf",
            detectSupportedDocumentMime("application/pdf", "doc", ByteArray(0)),
        )
        assertEquals(
            "application/pdf",
            detectSupportedDocumentMime("application/octet-stream", "exams.pdf", ByteArray(0)),
        )
        assertEquals(
            "application/pdf",
            detectSupportedDocumentMime(null, "document", "%PDF-1.7".toByteArray()),
        )
        assertEquals(
            "image/png",
            detectSupportedDocumentMime("image/png", "timetable", ByteArray(0)),
        )
        assertNull(detectSupportedDocumentMime("text/plain", "notes.txt", "hello".toByteArray()))
    }

    @Test
    fun validatesGeminiResumableUploadUrl() {
        val valid = "https://generativelanguage.googleapis.com/upload/v1beta/files?upload_id=abc123&upload_protocol=resumable"
        assertEquals(valid, validateGeminiUploadUrl(valid))
        assertNull(validateGeminiUploadUrl("http://generativelanguage.googleapis.com/upload/v1beta/files"))
        assertNull(validateGeminiUploadUrl("https://evil.example.com/upload/v1beta/files"))
        assertNull(validateGeminiUploadUrl("https://generativelanguage.googleapis.com/v1beta/models"))
        assertNull(validateGeminiUploadUrl("https://generativelanguage.googleapis.com/upload/v1beta/files?key=secret"))
    }
}
