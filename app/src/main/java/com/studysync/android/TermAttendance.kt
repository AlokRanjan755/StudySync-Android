package com.studysync.android

import org.json.JSONObject

internal data class ClassCounts(val attended: Long = 0, val held: Long = 0) {
    operator fun plus(other: ClassCounts) = ClassCounts(attended + other.attended, held + other.held)

    fun metrics(target: Int): AttendanceMetrics {
        val difference = target * held - 100 * attended
        val needed = when {
            difference <= 0 -> 0L
            target == 100 -> null
            else -> (difference + (99 - target)) / (100 - target)
        }
        val mayMiss = if (held > 0 && difference < 0) -difference / target else 0L
        val percent = if (held > 0) {
            val tenths = (1000 * attended + held / 2) / held
            tenths / 10.0
        } else null
        return AttendanceMetrics(this, target, percent, needed, mayMiss, held > 0 && difference > 0)
    }
}

internal data class AttendanceMetrics(
    val counts: ClassCounts,
    val target: Int,
    val percentage: Double?,
    val needed: Long?,
    val mayMiss: Long,
    val below: Boolean,
) {
    fun asJson() = obj("attended" to counts.attended, "held" to counts.held,
        "target" to target, "percentage" to percentage, "needed" to needed,
        "mayMiss" to mayMiss, "below" to below)
}

internal data class SubjectAttendance(
    val subject: JSONObject,
    val metrics: AttendanceMetrics,
)

internal class TermAttendance(
    subjects: List<JSONObject>,
    attendance: List<JSONObject>,
    semester: Int,
    target: Int,
) {
    private val subjectsInTerm = subjects.filter { it.optInt("semester") == semester }
    private val termSubjectIds = subjectsInTerm.mapTo(mutableSetOf()) { it.text("id") }
    val records = attendance.filter { it.text("subjectId") in termSubjectIds }

    private val countsBySubject = records.groupingBy { it.text("subjectId") }.fold(ClassCounts()) { total, row ->
        total + ClassCounts(row.optLong("attended"), row.optLong("held"))
    }
    val total = countsBySubject.values.fold(ClassCounts(), ClassCounts::plus).metrics(target)
    val breakdown = subjectsInTerm.map { subject ->
        val counts = countsBySubject[subject.text("id")] ?: ClassCounts()
        SubjectAttendance(subject, counts.metrics(subject.optInt("target", target)))
    }
}

internal fun clampSemester(semester: Int) = semester.coerceIn(1, 8)
internal fun JSONObject.activeSemester() = clampSemester(optInt("semester", 1))
internal fun JSONObject?.attendanceFor(semester: Int, target: Int) =
    TermAttendance(rows("subjects"), rows("attendance"), semester, target.coerceIn(1, 100))
