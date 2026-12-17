package com.studysync.android

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal const val MIN_BREAK_MINUTES = 10
internal const val MAX_BREAK_MINUTES = 120

internal class GeminiPlanException(message: String) : Exception(message)

internal data class StudyGoal(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val goal: String,
    val subjectHint: String = "",
    val startsAt: String,
    val endsAt: String,
    val deadline: String = "",
    val completed: Boolean = false,
    val source: String = "Manual",
) {
    fun toJson(): JSONObject = obj(
        "id" to id,
        "title" to title,
        "goal" to goal,
        "subjectHint" to subjectHint,
        "startsAt" to startsAt,
        "endsAt" to endsAt,
        "deadline" to deadline,
        "completed" to completed,
        "source" to source,
    )

    companion object {
        fun fromJson(row: JSONObject): StudyGoal? {
            val title = row.text("title").trim()
            val startsAt = row.text("startsAt").trim()
            val endsAt = row.text("endsAt").trim()
            if (title.isEmpty() || startsAt.isEmpty() || endsAt.isEmpty()) return null
            return StudyGoal(
                id = row.text("id").ifBlank { UUID.randomUUID().toString() },
                title = title,
                goal = row.text("goal").trim(),
                subjectHint = row.text("subjectHint").trim(),
                startsAt = startsAt,
                endsAt = endsAt,
                deadline = row.text("deadline").trim(),
                completed = row.optBoolean("completed"),
                source = row.text("source", "Manual").ifBlank { "Manual" },
            )
        }
    }
}

internal data class StudyBreak(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val startsAt: String,
    val endsAt: String,
    val durationMinutes: Int,
    val nextGoalTitle: String,
) {
    fun toJson(): JSONObject = obj(
        "id" to id,
        "title" to title,
        "startsAt" to startsAt,
        "endsAt" to endsAt,
        "durationMinutes" to durationMinutes,
        "nextGoalTitle" to nextGoalTitle,
    )

    companion object {
        fun fromJson(row: JSONObject): StudyBreak? {
            val startsAt = row.text("startsAt").trim()
            val endsAt = row.text("endsAt").trim()
            val duration = row.optInt("durationMinutes")
            if (startsAt.isEmpty() || endsAt.isEmpty() || duration !in MIN_BREAK_MINUTES..MAX_BREAK_MINUTES) {
                return null
            }
            return StudyBreak(
                id = row.text("id").ifBlank { UUID.randomUUID().toString() },
                title = row.text("title", "Break"),
                startsAt = startsAt,
                endsAt = endsAt,
                durationMinutes = duration,
                nextGoalTitle = row.text("nextGoalTitle"),
            )
        }
    }
}

internal data class StudyPlanResult(
    val goals: List<StudyGoal>,
    val breaks: List<StudyBreak>,
    val documentKind: String = "",
) {
    fun toJson(): JSONObject = obj(
        "documentKind" to documentKind,
        "goals" to JSONArray(goals.map(StudyGoal::toJson)),
        "breaks" to JSONArray(breaks.map(StudyBreak::toJson)),
    )

    companion object {
        fun fromJson(row: JSONObject): StudyPlanResult = StudyPlanResult(
            goals = row.rows("goals").mapNotNull(StudyGoal::fromJson),
            breaks = row.rows("breaks").mapNotNull(StudyBreak::fromJson),
            documentKind = row.text("documentKind"),
        )
    }
}

internal data class RawGeminiGoal(
    val title: String,
    val goal: String,
    val subjectHint: String,
    val startsAt: String,
    val endsAt: String,
    val estimatedMinutes: Int,
    val deadline: String,
)

internal data class RawGeminiExam(
    val title: String,
    val type: String,
    val startsAt: String,
    val duration: Int,
    val estimatedPrepMinutes: Int,
    val location: String,
    val syllabus: String,
    val subjectName: String,
    val subjectCode: String,
)

internal data class RawGeminiClass(
    val weekday: Int,
    val start: String,
    val end: String,
    val type: String,
    val location: String,
    val faculty: String,
    val subjectName: String,
    val subjectCode: String,
)

/**
 * Parses Gemini's structured JSON payload and rejects unrecognized or incomprehensible documents.
 */
internal fun parseGeminiPlanResponse(
    rawJson: String,
    zone: ZoneId,
    now: ZonedDateTime = ZonedDateTime.now(zone),
): StudyPlanResult {
    val payload = runCatching { JSONObject(extractJsonObject(rawJson)) }.getOrNull()
        ?: throw GeminiPlanException("Gemini returned an unreadable schedule response. Try again.")

    val rawGoals = payload.rows("goals").map { item ->
        RawGeminiGoal(
            title = item.text("title"),
            goal = item.text("goal"),
            subjectHint = item.text("subjectHint"),
            startsAt = item.text("startsAt"),
            endsAt = item.text("endsAt"),
            estimatedMinutes = item.optInt("estimatedMinutes", 60),
            deadline = item.text("deadline"),
        )
    }
    return buildStudyPlan(
        recognized = payload.optBoolean("recognized", false),
        documentKind = payload.text("documentKind", "unknown"),
        errorMessage = payload.text("errorMessage"),
        rawGoals = rawGoals,
        zone = zone,
        now = now,
    )
}

internal fun buildStudyPlan(
    recognized: Boolean,
    documentKind: String,
    errorMessage: String,
    rawGoals: List<RawGeminiGoal>,
    zone: ZoneId,
    now: ZonedDateTime = ZonedDateTime.now(zone),
): StudyPlanResult {
    val cleanError = errorMessage.trim()
    if (!recognized || documentKind.equals("unknown", ignoreCase = true)) {
        throw GeminiPlanException(
            cleanError.ifBlank {
                "Could not recognize an exam schedule or timetable in this file. Upload a clear exam PDF or timetable."
            },
        )
    }
    if (rawGoals.isEmpty()) {
        throw GeminiPlanException(
            cleanError.ifBlank {
                "Could not comprehend a study timetable from this file. Upload a clearer exam PDF or timetable."
            },
        )
    }

    val parsedGoals = rawGoals.mapIndexedNotNull { index, item ->
        val title = item.title.trim()
        val goalText = item.goal.trim().ifBlank { title }
        if (title.isBlank()) return@mapIndexedNotNull null
        val startInstant = parseFlexibleTimestamp(item.startsAt, zone)
            ?: now.plusMinutes((index * 75L) + 15L).toInstant()
        val rawEnd = parseFlexibleTimestamp(item.endsAt, zone)
        val estimatedMinutes = item.estimatedMinutes.coerceIn(15, 240)
        val endInstant = if (rawEnd != null && rawEnd.isAfter(startInstant)) {
            rawEnd
        } else {
            startInstant.plusSeconds(estimatedMinutes * 60L)
        }
        val deadlineInstant = parseFlexibleTimestamp(item.deadline, zone)
        StudyGoal(
            title = title.take(140),
            goal = goalText.take(5000),
            subjectHint = item.subjectHint.trim().take(100),
            startsAt = startInstant.toString(),
            endsAt = endInstant.toString(),
            deadline = deadlineInstant?.toString().orEmpty(),
            completed = false,
            source = "Gemini",
        )
    }

    if (parsedGoals.isEmpty()) {
        throw GeminiPlanException(
            cleanError.ifBlank {
                "Could not extract valid study sessions from this document."
            },
        )
    }

    return schedulePlanWithBreaks(parsedGoals, zone, documentKind)
}

internal data class TimetableSlot(
    val id: String,
    val subjectName: String,
    val weekday: Int,
    val start: LocalTime,
    val end: LocalTime,
)

internal data class TimetableConflict(
    val goal: StudyGoal,
    val slot: TimetableSlot,
    val classStart: Instant,
    val classEnd: Instant,
)

internal fun timetableSlotsFromRows(
    classes: List<JSONObject>,
    subjects: List<JSONObject>,
): List<TimetableSlot> = classes.mapNotNull { row ->
    val weekday = row.optInt("weekday")
    val start = runCatching { LocalTime.parse(row.text("start")) }.getOrNull()
    val end = runCatching { LocalTime.parse(row.text("end")) }.getOrNull()
    if (weekday !in 1..7 || start == null || end == null || !end.isAfter(start)) {
        return@mapNotNull null
    }
    TimetableSlot(
        id = row.text("id"),
        subjectName = row.subjectName(subjects).ifBlank { "Class" },
        weekday = weekday,
        start = start,
        end = end,
    )
}

/**
 * Finds all overlaps between uncompleted study goals and recurring timetable classes.
 */
internal fun findTimetableConflicts(
    goals: List<StudyGoal>,
    slots: List<TimetableSlot>,
    zone: ZoneId,
): List<TimetableConflict> {
    if (goals.isEmpty() || slots.isEmpty()) return emptyList()
    val conflicts = mutableListOf<TimetableConflict>()
    for (goal in goals) {
        if (goal.completed) continue
        val gStart = runCatching { Instant.parse(goal.startsAt) }.getOrNull() ?: continue
        val gEnd = runCatching { Instant.parse(goal.endsAt) }.getOrNull() ?: continue
        val startDate = gStart.atZone(zone).toLocalDate()
        val endDate = gEnd.atZone(zone).toLocalDate()
        var date = startDate
        while (!date.isAfter(endDate)) {
            for (slot in slots) {
                if (slot.weekday != date.dayOfWeek.value) continue
                val cStart = date.atTime(slot.start).atZone(zone).toInstant()
                val cEnd = date.atTime(slot.end).atZone(zone).toInstant()
                if (gStart.isBefore(cEnd) && cStart.isBefore(gEnd)) {
                    conflicts.add(TimetableConflict(goal, slot, cStart, cEnd))
                }
            }
            date = date.plusDays(1)
        }
    }
    return conflicts
}

/**
 * Shifts uncompleted goals out of recurring timetable slots and re-computes breaks without overlapping classes.
 */
internal fun rescheduleAroundTimetable(
    goals: List<StudyGoal>,
    slots: List<TimetableSlot>,
    zone: ZoneId,
    documentKind: String = "",
    completionCutoff: Instant? = null,
): StudyPlanResult {
    if (goals.isEmpty()) return StudyPlanResult(emptyList(), emptyList(), documentKind)
    val completed = goals.filter { it.completed }
    val pending = goals.filter { !it.completed }.sortedBy { Instant.parse(it.startsAt) }
    val placed = mutableListOf<StudyGoal>()
    var minStart: Instant? = null

    for (goal in pending) {
        val origStart = Instant.parse(goal.startsAt)
        val origEnd = Instant.parse(goal.endsAt)
        val duration = Duration.between(origStart, origEnd).coerceAtLeast(Duration.ofMinutes(15))
        var candidateStart = if (minStart != null && origStart.isBefore(minStart)) minStart else origStart
        candidateStart = findFreeWindowStart(candidateStart, duration, slots, zone, completionCutoff)
        val candidateEnd = candidateStart.plus(duration)
        placed.add(goal.copy(startsAt = candidateStart.toString(), endsAt = candidateEnd.toString()))
        minStart = candidateEnd
    }

    val plan = schedulePlanWithBreaks(
        goals = placed,
        zone = zone,
        documentKind = documentKind,
        completionCutoff = completionCutoff,
        timetableSlots = slots,
    )
    return plan.copy(goals = (completed + plan.goals).sortedBy { Instant.parse(it.startsAt) })
}

private fun findFreeWindowStart(
    initialStart: Instant,
    duration: Duration,
    slots: List<TimetableSlot>,
    zone: ZoneId,
    cutoff: Instant?,
): Instant {
    if (slots.isEmpty()) return initialStart
    var start = initialStart
    var guard = 0
    while (guard < 200) {
        guard++
        val end = start.plus(duration)
        val overlap = firstOverlappingClass(start, end, slots, zone) ?: return start
        val nextCandidate = overlap.second
        if (cutoff != null && nextCandidate.plus(duration).isAfter(cutoff)) {
            return start
        }
        start = nextCandidate
    }
    return start
}

private fun firstOverlappingClass(
    start: Instant,
    end: Instant,
    slots: List<TimetableSlot>,
    zone: ZoneId,
): Pair<Instant, Instant>? {
    val startDate = start.atZone(zone).toLocalDate()
    val endDate = end.atZone(zone).toLocalDate()
    var date = startDate
    var earliest: Pair<Instant, Instant>? = null
    while (!date.isAfter(endDate)) {
        for (slot in slots) {
            if (slot.weekday != date.dayOfWeek.value) continue
            val cStart = date.atTime(slot.start).atZone(zone).toInstant()
            val cEnd = date.atTime(slot.end).atZone(zone).toInstant()
            if (start.isBefore(cEnd) && cStart.isBefore(end)) {
                if (earliest == null || cStart.isBefore(earliest.first)) {
                    earliest = cStart to cEnd
                }
            }
        }
        date = date.plusDays(1)
    }
    return earliest
}

/**
 * Inserts breaks between consecutive study goals on the same day when completion deadlines allow.
 * Breaks are bounded to 10–120 minutes; if no break fits without jeopardizing completion, no breaks are created.
 */
internal fun schedulePlanWithBreaks(
    goals: List<StudyGoal>,
    zone: ZoneId,
    documentKind: String = "",
    completionCutoff: Instant? = null,
    timetableSlots: List<TimetableSlot> = emptyList(),
): StudyPlanResult {
    if (goals.isEmpty()) return StudyPlanResult(emptyList(), emptyList(), documentKind)
    val sorted = goals.sortedBy { Instant.parse(it.startsAt) }
    if (sorted.size == 1) return StudyPlanResult(sorted, emptyList(), documentKind)

    val hardCutoff = completionCutoff ?: sorted.mapNotNull { goal ->
        goal.deadline.takeIf(String::isNotBlank)?.let { runCatching { Instant.parse(it) }.getOrNull() }
    }.maxOrNull()

    val adjusted = mutableListOf(sorted.first())
    val breaks = mutableListOf<StudyBreak>()

    for (index in 1 until sorted.size) {
        val prev = adjusted.last()
        val original = sorted[index]
        val prevEnd = Instant.parse(prev.endsAt)
        val origStart = Instant.parse(original.startsAt)
        val origEnd = Instant.parse(original.endsAt)
        val duration = Duration.between(origStart, origEnd).coerceAtLeast(Duration.ofMinutes(15))
        val prevDurationMinutes = Duration.between(Instant.parse(prev.startsAt), prevEnd).toMinutes().toInt()
        val sameDay = prevEnd.atZone(zone).toLocalDate() == origStart.atZone(zone).toLocalDate()

        val rawGapMinutes = Duration.between(prevEnd, origStart).toMinutes()
        if (!sameDay && rawGapMinutes > MAX_BREAK_MINUTES) {
            adjusted.add(original)
            continue
        }

        val effectiveGap = rawGapMinutes.coerceAtLeast(0L)
        val desiredBreak = (prevDurationMinutes / 4).coerceIn(MIN_BREAK_MINUTES, MAX_BREAK_MINUTES)

        val candidateNextStart: Instant
        val breakEnd: Instant?
        if (effectiveGap >= MIN_BREAK_MINUTES) {
            val breakMinutes = effectiveGap.toInt().coerceAtMost(MAX_BREAK_MINUTES)
            breakEnd = prevEnd.plusSeconds(breakMinutes * 60L)
            candidateNextStart = if (origStart.isAfter(prevEnd)) origStart else breakEnd
        } else {
            val remainingAfterCurrent = sorted.drop(index).sumOf {
                Duration.between(Instant.parse(it.startsAt), Instant.parse(it.endsAt))
                    .toMinutes()
                    .coerceAtLeast(15L)
            }
            val maxExtraBreak = if (hardCutoff != null) {
                Duration.between(prevEnd, hardCutoff).toMinutes() - remainingAfterCurrent
            } else {
                desiredBreak.toLong()
            }
            if (maxExtraBreak >= MIN_BREAK_MINUTES) {
                val chosenBreak = maxExtraBreak.toInt().coerceIn(MIN_BREAK_MINUTES, desiredBreak)
                breakEnd = prevEnd.plusSeconds(chosenBreak * 60L)
                candidateNextStart = breakEnd
            } else {
                breakEnd = null
                candidateNextStart = if (origStart.isBefore(prevEnd)) prevEnd else origStart
            }
        }

        val candidateNextEnd = candidateNextStart.plus(duration)
        val breakCollidesWithClass = breakEnd != null &&
            firstOverlappingClass(prevEnd, breakEnd, timetableSlots, zone) != null
        val goalCollidesWithClass =
            firstOverlappingClass(candidateNextStart, candidateNextEnd, timetableSlots, zone) != null
        if ((hardCutoff != null && candidateNextEnd.isAfter(hardCutoff) && breakEnd != null) ||
            breakCollidesWithClass ||
            goalCollidesWithClass
        ) {
            // If adding a break pushes past completion or into a class, skip the break and keep a free slot.
            val fallbackBase = if (origStart.isBefore(prevEnd)) prevEnd else origStart
            val fallbackStart = findFreeWindowStart(fallbackBase, duration, timetableSlots, zone, hardCutoff)
            adjusted.add(
                original.copy(
                    startsAt = fallbackStart.toString(),
                    endsAt = fallbackStart.plus(duration).toString(),
                ),
            )
            continue
        }

        if (breakEnd != null) {
            val breakMinutes = Duration.between(prevEnd, breakEnd).toMinutes().toInt()
                .coerceIn(MIN_BREAK_MINUTES, MAX_BREAK_MINUTES)
            breaks.add(
                StudyBreak(
                    title = "Break · ${formatBreakDuration(breakMinutes)}",
                    startsAt = prevEnd.toString(),
                    endsAt = breakEnd.toString(),
                    durationMinutes = breakMinutes,
                    nextGoalTitle = original.title,
                ),
            )
        }

        adjusted.add(
            original.copy(
                startsAt = candidateNextStart.toString(),
                endsAt = candidateNextEnd.toString(),
            ),
        )
    }

    return StudyPlanResult(adjusted, breaks, documentKind)
}

internal data class ExtractedExam(
    val title: String,
    val type: String,
    val startsAt: String,
    val duration: Int,
    val minutes: Int,
    val location: String,
    val syllabus: String,
    val subjectName: String,
    val subjectCode: String,
)

internal data class ExtractedTimetableEntry(
    val weekday: Int,
    val start: String,
    val end: String,
    val type: String,
    val location: String,
    val faculty: String,
    val subjectName: String,
    val subjectCode: String,
)

private val validExamTypes = setOf("Quiz", "Midterm", "Final", "Practical", "Other")
private val validClassTypes = setOf("Lecture", "Tutorial", "Lab")
private val clockRegex = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

/**
 * Parses Gemini's structured JSON payload for an exam schedule PDF/image.
 */
internal fun parseGeminiExamsResponse(
    rawJson: String,
    zone: ZoneId,
): List<ExtractedExam> {
    val payload = runCatching { JSONObject(extractJsonObject(rawJson)) }.getOrNull()
        ?: throw GeminiPlanException("Gemini returned an unreadable exam response. Try again.")
    val rows = payload.rows("exams").map { item ->
        RawGeminiExam(
            title = item.text("title"),
            type = item.text("type"),
            startsAt = item.text("startsAt"),
            duration = item.optInt("duration", 90),
            estimatedPrepMinutes = item.optInt("estimatedPrepMinutes", 120),
            location = item.text("location"),
            syllabus = item.text("syllabus"),
            subjectName = item.text("subjectName"),
            subjectCode = item.text("subjectCode"),
        )
    }
    return buildExtractedExams(
        recognized = payload.optBoolean("recognized", false),
        errorMessage = payload.text("errorMessage"),
        rows = rows,
        zone = zone,
    )
}

internal fun buildExtractedExams(
    recognized: Boolean,
    errorMessage: String,
    rows: List<RawGeminiExam>,
    zone: ZoneId,
): List<ExtractedExam> {
    val cleanError = errorMessage.trim()
    if (!recognized || rows.isEmpty()) {
        throw GeminiPlanException(
            cleanError.ifBlank {
                "Could not recognize an exam schedule in this file. Upload a clear exam PDF or date sheet."
            },
        )
    }

    val exams = rows.mapNotNull { item ->
        val title = item.title.trim().take(140)
        val subjectName = item.subjectName.trim().ifBlank { title }.take(100)
        val startsAt = parseFlexibleTimestamp(item.startsAt, zone) ?: return@mapNotNull null
        if (title.isBlank()) return@mapNotNull null
        val type = validExamTypes.firstOrNull { it.equals(item.type.trim(), ignoreCase = true) } ?: "Other"
        ExtractedExam(
            title = title,
            type = type,
            startsAt = startsAt.toString(),
            duration = item.duration.coerceIn(5, 720),
            minutes = item.estimatedPrepMinutes.coerceIn(5, 2400),
            location = item.location.trim().take(160),
            syllabus = item.syllabus.trim().take(6000),
            subjectName = subjectName,
            subjectCode = item.subjectCode.trim().uppercase().take(24),
        )
    }

    if (exams.isEmpty()) {
        throw GeminiPlanException(
            cleanError.ifBlank {
                "Could not extract valid exam dates from this file."
            },
        )
    }
    return exams
}

/**
 * Parses Gemini's structured JSON payload for a class timetable PDF/image.
 */
internal fun parseGeminiTimetableResponse(rawJson: String): List<ExtractedTimetableEntry> {
    val payload = runCatching { JSONObject(extractJsonObject(rawJson)) }.getOrNull()
        ?: throw GeminiPlanException("Gemini returned an unreadable timetable response. Try again.")
    val rows = payload.rows("classes").map { item ->
        RawGeminiClass(
            weekday = item.optInt("weekday"),
            start = item.text("start"),
            end = item.text("end"),
            type = item.text("type"),
            location = item.text("location"),
            faculty = item.text("faculty"),
            subjectName = item.text("subjectName"),
            subjectCode = item.text("subjectCode"),
        )
    }
    return buildExtractedTimetable(
        recognized = payload.optBoolean("recognized", false),
        errorMessage = payload.text("errorMessage"),
        rows = rows,
    )
}

internal fun buildExtractedTimetable(
    recognized: Boolean,
    errorMessage: String,
    rows: List<RawGeminiClass>,
): List<ExtractedTimetableEntry> {
    val cleanError = errorMessage.trim()
    if (!recognized || rows.isEmpty()) {
        throw GeminiPlanException(
            cleanError.ifBlank {
                "Could not comprehend a class timetable from this file. Upload a clearer timetable PDF or image."
            },
        )
    }

    val entries = rows.mapNotNull { item ->
        val start = normalizeClock(item.start)
        val end = normalizeClock(item.end)
        val subjectName = item.subjectName.trim().take(100)
        if (item.weekday !in 1..7 || start == null || end == null || end <= start || subjectName.isBlank()) {
            return@mapNotNull null
        }
        val type = validClassTypes.firstOrNull { it.equals(item.type.trim(), ignoreCase = true) } ?: "Lecture"
        ExtractedTimetableEntry(
            weekday = item.weekday,
            start = start,
            end = end,
            type = type,
            location = item.location.trim().take(160),
            faculty = item.faculty.trim().take(120),
            subjectName = subjectName,
            subjectCode = item.subjectCode.trim().uppercase().take(24),
        )
    }

    if (entries.isEmpty()) {
        throw GeminiPlanException(
            cleanError.ifBlank {
                "Could not extract valid class times from this timetable."
            },
        )
    }
    return entries
}

private fun normalizeClock(raw: String): String? {
    val trimmed = raw.trim()
    if (clockRegex.matches(trimmed)) return trimmed
    val parts = trimmed.split(':')
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return "%02d:%02d".format(hour, minute)
}

internal fun detectSupportedDocumentMime(
    rawMime: String?,
    displayName: String?,
    headerBytes: ByteArray,
): String? {
    val mime = rawMime.orEmpty().trim().lowercase()
    val name = displayName.orEmpty().trim().lowercase()
    if (mime == "application/pdf" || mime == "application/x-pdf" || name.endsWith(".pdf")) {
        return "application/pdf"
    }
    if (headerBytes.size >= 5 &&
        headerBytes[0] == '%'.code.toByte() &&
        headerBytes[1] == 'P'.code.toByte() &&
        headerBytes[2] == 'D'.code.toByte() &&
        headerBytes[3] == 'F'.code.toByte() &&
        headerBytes[4] == '-'.code.toByte()
    ) {
        return "application/pdf"
    }
    if (mime.startsWith("image/") && mime != "image/*") return mime
    return when {
        name.endsWith(".png") -> "image/png"
        name.endsWith(".jpg") || name.endsWith(".jpeg") -> "image/jpeg"
        name.endsWith(".webp") -> "image/webp"
        headerBytes.size >= 8 &&
            headerBytes[0] == 0x89.toByte() &&
            headerBytes[1] == 0x50.toByte() &&
            headerBytes[2] == 0x4E.toByte() &&
            headerBytes[3] == 0x47.toByte() -> "image/png"
        headerBytes.size >= 3 &&
            headerBytes[0] == 0xFF.toByte() &&
            headerBytes[1] == 0xD8.toByte() &&
            headerBytes[2] == 0xFF.toByte() -> "image/jpeg"
        else -> null
    }
}

internal fun formatBreakDuration(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> if (minutes == 60) "1 hr" else "${minutes / 60} hrs"
    else -> "${minutes / 60} hr ${minutes % 60} min"
}

private fun extractJsonObject(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed
    val start = trimmed.indexOf('{')
    val end = trimmed.lastIndexOf('}')
    return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
}

private fun parseFlexibleTimestamp(raw: String, zone: ZoneId): Instant? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    runCatching { return Instant.parse(text) }
    runCatching { return ZonedDateTime.parse(text).toInstant() }
    val patterns = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
        DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm"),
    )
    for (pattern in patterns) {
        val parsed = runCatching {
            val local = LocalDateTime.parse(text, pattern)
            val offsets = zone.rules.getValidOffsets(local)
            local.toInstant(offsets.first())
        }.getOrNull()
        if (parsed != null) return parsed
    }
    return null
}
