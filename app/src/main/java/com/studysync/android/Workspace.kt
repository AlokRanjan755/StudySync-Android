package com.studysync.android

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal fun obj(vararg fields: Pair<String, Any?>) =
    JSONObject().apply { fields.forEach { (key, value) -> put(key, value ?: JSONObject.NULL) } }

internal fun JSONArray?.items(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

internal fun JSONObject?.rows(key: String) = this?.optJSONArray(key).items()
internal fun JSONObject.text(key: String, default: String = "") =
    if (isNull(key)) default else optString(key, default)
internal fun JSONObject.subjectName(subjects: List<JSONObject>): String =
    subjects.firstOrNull { it.text("id") == text("subjectId") }?.text("name").orEmpty()
internal fun JSONObject?.schoolZone(): ZoneId =
    runCatching { ZoneId.of(this?.text("timezone") ?: ZoneId.systemDefault().id) }
        .getOrDefault(ZoneId.systemDefault())

internal class WorkspaceModel(application: Application) : AndroidViewModel(application) {
    private val api = StudyApi(application)
    private val gemini = GeminiClient(application)
    private val goalsStore = StudyGoalsStore(application)
    private var sample: SampleWorkspace? = null
    var profile by mutableStateOf<JSONObject?>(null)
        private set
    var workspace by mutableStateOf<JSONObject?>(null)
        private set
    var studyPlan by mutableStateOf(StudyPlanResult(emptyList(), emptyList()))
        private set
    var overriddenConflictSignature by mutableStateOf<String?>(null)
        private set
    var hasGeminiKey by mutableStateOf(gemini.hasApiKey())
        private set
    var notifications by mutableStateOf(emptyList<JSONObject>())
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var setupSyllabusSemester by mutableStateOf<Int?>(null)
        private set
    var passwordErrorCount by mutableIntStateOf(0)
        private set
    private var pendingRevocation = false

    val isSample get() = sample != null

    init {
        if (api.hasSession()) run { refreshAll() }
    }

    fun clearError() { error = null }
    fun clearMessage() { message = null }
    fun dismissSetupSyllabus() { setupSyllabusSemester = null }
    fun saveGeminiApiKey(apiKey: String) {
        gemini.saveApiKey(apiKey)
        hasGeminiKey = gemini.hasApiKey()
        message = if (hasGeminiKey) "Gemini API key saved" else "Gemini API key cleared"
    }

    fun clearGeminiApiKey() {
        gemini.clearApiKey()
        hasGeminiKey = false
        message = "Gemini API key cleared"
    }
    fun clearLocalSession() {
        if (busy) return
        api.clearSession()
        clearWorkspace()
        error = null
    }

    fun authenticate(registration: Boolean, details: JSONObject, openSyllabus: Boolean = false) = run {
        val account = api.call(if (registration) "/auth/register" else "/auth/login", "POST", details) as JSONObject
        if (registration && openSyllabus) setupSyllabusSemester = account.activeSemester()
        profile = account
        refreshAll()
    }

    fun openSample() = run {
        val preview = SampleWorkspace()
        sample = preview
        profile = preview.profile
        workspace = preview.snapshot()
        studyPlan = goalsStore.load("sample")
        notifications = emptyList()
    }

    fun retry() = run { refreshAll() }

    fun signOut() = run {
        if (sample == null) {
            pendingRevocation = true
            api.call("/auth/logout", "POST", obj())
            api.clearSession()
        }
        clearWorkspace()
    }

    private fun clearWorkspace() {
        pendingRevocation = false
        setupSyllabusSemester = null
        sample = null
        profile = null
        workspace = null
        studyPlan = StudyPlanResult(emptyList(), emptyList())
        overriddenConflictSignature = null
        notifications = emptyList()
    }

    fun save(kind: RecordKind, initial: JSONObject?, values: JSONObject, overlap: Boolean, done: () -> Unit) = run {
        val endpoint = kind.endpoint + (initial?.let { "/${it.text("id")}" } ?: "") +
            if (overlap) "?allowOverlap=true" else ""
        val preview = sample
        if (preview != null) preview.save(kind, initial?.text("id"), values)
        else api.call(endpoint, if (initial == null) "POST" else "PUT", values)
        done()
        afterWrite("Changes saved")
    }

    fun addSyllabusSubjects(semester: Int, courses: List<SyllabusCourse>) = run {
        require(semester in 1..8)
        val preview = sample
        suspend fun list(): List<JSONObject> {
            if (preview != null) return preview.snapshot().rows("subjects")
            val response = api.call("/subjects") as? JSONArray
                ?: throw StudyApiException(502, "StudySync returned an unreadable subject list")
            return response.items()
        }
        val existing = list().mapTo(mutableListOf(), JSONObject::syllabusIdentity)
        var added = 0
        try {
            for (course in courses.distinctBy { it.code }) {
                if (course.findExisting(semester, existing) != null) continue
                val values = course.subjectValues(semester)
                if (preview != null) {
                    preview.save(RecordKind.Subject, null, values)
                } else {
                    try {
                        api.call("/subjects", "POST", values)
                    } catch (failure: StudyApiException) {
                        // A server retry or another device can create the same code between the list and write.
                        if (failure.status != 409) throw failure
                        val duplicate = course.findExisting(semester, list().map(JSONObject::syllabusIdentity)) ?: throw failure
                        existing.add(duplicate)
                        continue
                    }
                }
                existing.add(values.syllabusIdentity())
                added++
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Keep any completed writes visible. The next import starts with the server's current subject list.
            try {
                refreshAll()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: GeminiPlanException) {
                error = failure.message ?: "Gemini couldn't process this file."
            } catch (_: Exception) {
                // Preserve the original write error.
            }
            if (added > 0) message = "Added $added before the import paused. Retry to add the remaining subjects."
            throw failure
        }
        afterWrite(when (added) {
            0 -> "These subjects are already in your workspace"
            1 -> "Added 1 subject to semester $semester"
            else -> "Added $added subjects to semester $semester"
        })
    }

    fun delete(kind: RecordKind, record: JSONObject, done: () -> Unit) = run {
        val id = record.text("id")
        val preview = sample
        if (preview != null) preview.remove(kind, id)
        else api.call(kind.endpoint + "/$id", "DELETE")
        done()
        afterWrite("Record deleted")
    }

    fun generate(days: Int) = run {
        val result = sample?.generate(days) ?: api.call("/study/generate", "POST", obj("days" to days)) as JSONObject
        val created = result.optInt("created")
        val remaining = result.rows("unallocated").sumOf { it.optInt("minutes") }
        val outcome = when {
            created == 0 -> "No study blocks fit your current availability and deadlines"
            created == 1 -> "1 study block scheduled"
            else -> "$created study blocks scheduled"
        }
        afterWrite(if (remaining > 0) "$outcome · $remaining minutes still to plan" else outcome)
    }

    fun timetableConflicts(zone: ZoneId): List<TimetableConflict> {
        val slots = timetableSlotsFromRows(workspace.rows("classes"), workspace.rows("subjects"))
        return findTimetableConflicts(studyPlan.goals, slots, zone)
    }

    fun isUnresolvedConflict(conflicts: List<TimetableConflict>): Boolean {
        if (conflicts.isEmpty()) return false
        return conflictSignature(conflicts) != overriddenConflictSignature
    }

    fun overrideTimetableConflicts(zone: ZoneId) {
        val conflicts = timetableConflicts(zone)
        if (conflicts.isNotEmpty()) {
            overriddenConflictSignature = conflictSignature(conflicts)
            message = "Kept study plan as is"
        }
    }

    fun remakeStudyPlanForTimetable(zone: ZoneId) {
        val slots = timetableSlotsFromRows(workspace.rows("classes"), workspace.rows("subjects"))
        if (slots.isEmpty()) return
        if (!hasGeminiKey) {
            val remade = rescheduleAroundTimetable(studyPlan.goals, slots, zone, studyPlan.documentKind)
            overriddenConflictSignature = null
            persistStudyPlan(remade, zone)
            message = "Study plan remade around your timetable"
            return
        }
        run {
            val remade = gemini.remakeStudyPlanAroundTimetable(studyPlan, slots, zone)
            overriddenConflictSignature = null
            persistStudyPlan(remade, zone)
            val breakSummary = when {
                remade.breaks.isEmpty() -> ""
                remade.breaks.size == 1 -> " · 1 break"
                else -> " · ${remade.breaks.size} breaks"
            }
            message = "Gemini remade study plan around timetable$breakSummary"
        }
    }

    private fun conflictSignature(conflicts: List<TimetableConflict>): String =
        conflicts.map { "${it.goal.id}:${it.goal.startsAt}-${it.goal.endsAt}:${it.slot.id}:${it.slot.start}-${it.slot.end}" }
            .sorted()
            .joinToString("|")

    fun saveStudyGoal(goal: StudyGoal, zone: ZoneId) {
        val updatedGoals = studyPlan.goals
            .filterNot { it.id == goal.id }
            .plus(goal)
        val revised = schedulePlanWithBreaks(updatedGoals, zone, studyPlan.documentKind)
        overriddenConflictSignature = null
        persistStudyPlan(revised, zone)
        message = "Study goal saved"
    }

    fun deleteStudyGoal(goalId: String, zone: ZoneId) {
        val updatedGoals = studyPlan.goals.filterNot { it.id == goalId }
        val revised = schedulePlanWithBreaks(updatedGoals, zone, studyPlan.documentKind)
        overriddenConflictSignature = null
        persistStudyPlan(revised, zone)
        message = "Study goal deleted"
    }

    fun sendNextGoalReminder(zone: ZoneId) {
        if (!StudyReminderScheduler.hasNotificationPermission(getApplication())) {
            error = "Allow notifications to send study reminders"
            return
        }
        val sent = StudyReminderScheduler.sendNextReminderNow(getApplication(), studyPlan, zone)
        message = if (sent) "Study reminder sent" else "No upcoming study goals to remind"
    }

    fun importStudyPlanPdf(uri: Uri, zone: ZoneId) = run {
        val slots = timetableSlotsFromRows(workspace.rows("classes"), workspace.rows("subjects"))
        val generated = gemini.generateStudyPlan(uri, zone, workspace.rows("subjects"), slots)
        val combined = schedulePlanWithBreaks(
            studyPlan.goals + generated.goals,
            zone,
            generated.documentKind,
        )
        overriddenConflictSignature = null
        persistStudyPlan(combined, zone)
        val breakSummary = if (combined.breaks.isEmpty()) {
            ""
        } else if (combined.breaks.size == 1) {
            " · 1 break"
        } else {
            " · ${combined.breaks.size} breaks"
        }
        message = "Added ${generated.goals.size} goals$breakSummary"
    }

    fun importExamsPdf(uri: Uri, zone: ZoneId, defaultSemester: Int) = run {
        val extracted = gemini.extractExams(uri, zone, workspace.rows("subjects"))
        val subjects = workspace.rows("subjects").toMutableList()
        var added = 0
        for (exam in extracted) {
            val subjectId = ensureSubjectId(subjects, exam.subjectName, exam.subjectCode, defaultSemester)
            val payload = obj(
                "subjectId" to subjectId,
                "title" to exam.title,
                "type" to exam.type,
                "startsAt" to exam.startsAt,
                "location" to exam.location,
                "syllabus" to exam.syllabus,
                "notes" to "",
                "status" to "NOT_STARTED",
                "minutes" to exam.minutes,
                "duration" to exam.duration,
            )
            writeRecord(RecordKind.Exam, payload)
            added++
        }
        afterWrite(if (added == 1) "Imported 1 exam" else "Imported $added exams")
    }

    fun importTimetablePdf(uri: Uri, defaultSemester: Int) = run {
        val zone = profile.schoolZone()
        val extracted = gemini.extractTimetable(uri, zone, workspace.rows("subjects"))
        val subjects = workspace.rows("subjects").toMutableList()
        val existingClasses = workspace.rows("classes").toMutableList()
        var added = 0
        var skipped = 0
        for (entry in extracted) {
            val subjectId = ensureSubjectId(subjects, entry.subjectName, entry.subjectCode, defaultSemester)
            val duplicate = existingClasses.any {
                it.text("subjectId") == subjectId &&
                    it.optInt("weekday") == entry.weekday &&
                    it.text("start") == entry.start &&
                    it.text("end") == entry.end
            }
            if (duplicate) {
                skipped++
                continue
            }
            val payload = obj(
                "subjectId" to subjectId,
                "weekday" to entry.weekday,
                "start" to entry.start,
                "end" to entry.end,
                "location" to entry.location,
                "faculty" to entry.faculty,
                "type" to entry.type,
            )
            try {
                val saved = writeRecord(RecordKind.Class, payload)
                if (saved != null) existingClasses.add(saved)
                added++
            } catch (failure: StudyApiException) {
                if (failure.status == 409) skipped++ else throw failure
            }
        }
        val summary = buildString {
            append(if (added == 1) "Imported 1 class" else "Imported $added classes")
            if (skipped > 0) append(" · $skipped overlapped or skipped")
        }
        afterWrite(summary)
    }

    private fun persistStudyPlan(plan: StudyPlanResult, zone: ZoneId) {
        studyPlan = plan
        goalsStore.save(goalScopeKey(), plan)
        StudyReminderScheduler.scheduleReminders(getApplication(), plan, zone)
    }

    private fun goalScopeKey(): String =
        if (isSample) "sample" else profile?.text("id")?.takeIf(String::isNotBlank) ?: "default"

    private suspend fun writeRecord(kind: RecordKind, values: JSONObject): JSONObject? {
        val preview = sample
        return if (preview != null) {
            preview.save(kind, null, values)
        } else {
            api.call(kind.endpoint, "POST", values) as? JSONObject
        }
    }

    private suspend fun ensureSubjectId(
        subjects: MutableList<JSONObject>,
        subjectName: String,
        subjectCode: String,
        defaultSemester: Int,
    ): String {
        val cleanName = subjectName.trim().take(100).ifBlank { "General Study" }
        val cleanCode = subjectCode.trim().uppercase().take(24)
        val matched = subjects.firstOrNull { row ->
            (cleanCode.isNotEmpty() && row.text("code").trim().equals(cleanCode, ignoreCase = true)) ||
                row.text("name").trim().equals(cleanName, ignoreCase = true)
        }
        if (matched != null) return matched.text("id")

        val usedCodes = subjects.mapTo(mutableSetOf()) { it.text("code").trim().uppercase() }
        val baseCode = cleanCode.ifBlank {
            cleanName.uppercase().replace(Regex("[^A-Z0-9]"), "").take(8).ifBlank { "SUBJ" }
        }
        var candidateCode = baseCode.take(24)
        var suffix = 2
        while (candidateCode in usedCodes) {
            val tag = "-$suffix"
            candidateCode = baseCode.take(24 - tag.length) + tag
            suffix++
        }
        val payload = obj(
            "name" to cleanName,
            "code" to candidateCode,
            "semester" to defaultSemester.coerceIn(1, 8),
            "faculty" to "",
            "color" to "#444444",
            "target" to JSONObject.NULL,
        )
        val created = writeRecord(RecordKind.Subject, payload)
            ?: throw StudyApiException(502, "StudySync returned an unreadable subject record")
        subjects.add(created)
        return created.text("id")
    }

    fun updateAccount(path: String, values: JSONObject, done: () -> Unit) = run {
        val preview = sample
        if (preview != null) {
            values.keys().forEach { key -> preview.profile.put(key, values.opt(key)) }
        } else {
            api.call(path, "PUT", values)
        }
        done()
        afterWrite("Changes saved")
    }

    fun refreshNotifications() = run {
        if (sample == null) notifications = (api.call("/notifications") as? JSONArray).items()
    }

    fun markRead(item: JSONObject) = run {
        val selected = item.text("key")
        api.call("/notifications/read", "POST", obj("keys" to JSONArray().put(selected)))
        notifications = (api.call("/notifications") as? JSONArray).items()
    }

    fun noticeRead(item: JSONObject) = run {
        api.call("/notices/${item.text("id")}/read", "POST", obj())
        afterWrite()
    }

    fun clubInterest(item: JSONObject) = run {
        api.call("/clubs/${item.text("id")}/interest", "PUT", obj("interested" to !item.optBoolean("interested")))
        afterWrite()
    }

    fun saveCampus(endpoint: String, id: String?, values: JSONObject?, done: () -> Unit) = run {
        val path = endpoint + (id?.let { "/$it" } ?: "")
        val method = if (values == null) "DELETE" else if (id == null) "POST" else "PUT"
        api.call(path, method, values)
        done()
        afterWrite(if (method == "DELETE") "Record deleted" else "Changes saved")
    }

    private suspend fun refreshAll() {
        val preview = sample
        if (preview != null) {
            profile = JSONObject(preview.profile.toString())
            workspace = preview.snapshot()
        } else {
            profile = api.call("/me") as JSONObject
            workspace = (api.call("/workspace") as JSONObject).apply { remove("resources") }
        }
        studyPlan = goalsStore.load(goalScopeKey())
    }

    private suspend fun afterWrite(status: String? = null) {
        message = status
        refreshAll()
    }

    private fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        val hadAccount = profile != null || api.hasSession()
        viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: StudyApiException) {
                if (failure.status == 401 && hadAccount) {
                    api.clearSession()
                    clearWorkspace()
                    error = "Your session ended. Sign in again."
                } else {
                    if (isPasswordFailure(failure.status, failure.message, failure.fields)) {
                        passwordErrorCount++
                    }
                    error = (listOf(failure.message) + failure.fields.values).distinct().joinToString("\n")
                }
            } catch (failure: GeminiPlanException) {
                error = failure.message ?: "Gemini couldn't process this file."
            } catch (_: Exception) {
                error = if (pendingRevocation) "Couldn't sign out. Try again to end the server session."
                else "Couldn't load StudySync. Check your connection and try again."
            } finally {
                busy = false
            }
        }
    }
}

internal fun isPasswordFailure(
    status: Int,
    message: String,
    fields: Map<String, String> = emptyMap(),
): Boolean {
    if (status == 401) return true
    if (fields.keys.any { it in setOf("password", "confirmPassword", "currentPassword") }) return true
    return status == 422 && message.contains("password", ignoreCase = true)
}

private fun SyllabusCourse.subjectValues(semester: Int) =
    obj("name" to title, "code" to code, "semester" to semester, "faculty" to "",
        "color" to "#444444", "target" to JSONObject.NULL)

private class SampleWorkspace {
    private val zone = ZoneId.systemDefault()
    private val now get() = ZonedDateTime.now(zone)
    private val tables = mutableMapOf<RecordKind, MutableList<JSONObject>>().apply {
        RecordKind.entries.forEach { put(it, mutableListOf()) }
    }
    val profile = obj(
        "fullName" to "Anika Rao", "course" to DsaiCatalog.program, "branch" to DsaiCatalog.branch,
        "college" to obj("name" to "IIIT-NR"), "semester" to 2, "timezone" to zone.id, "attendanceTarget" to 75, "weeklyStudyGoal" to 360,
        "studyGoal" to "Work through the problem sets before tutorials",
        "availability" to JSONArray().apply {
            (1..7).forEach { put(obj("weekday" to it, "start" to "17:00", "end" to "20:00")) }
        },
    )

    init {
        val coursesByCode = DsaiCatalog.required(2).associateBy { it.code }
        val sampleCodes = listOf("MA-L-03-C", "CS-L-02-C", "EC-L-03-C")
        sampleCodes.forEachIndexed { i, code ->
            val subject = save(RecordKind.Subject, null, coursesByCode.getValue(code).subjectValues(2))
            val id = subject.text("id")
            save(RecordKind.Attendance, null, obj("subjectId" to id, "held" to 12, "attended" to listOf(10, 11, 8)[i],
                "day" to now.toLocalDate().minusDays(1).toString(), "slot" to 30, "label" to "Previous classes"))
            save(RecordKind.Class, null, obj("subjectId" to id, "weekday" to now.dayOfWeek.value,
                "start" to listOf("09:00", "11:00", "14:00")[i], "end" to listOf("09:50", "11:50", "14:50")[i],
                "type" to "Lecture", "location" to listOf("Room 204", "Lab 3", "Room 108")[i]))
        }
        val math = tables.getValue(RecordKind.Subject).first().text("id")
        val coding = tables.getValue(RecordKind.Subject)[1].text("id")
        save(RecordKind.Assignment, null, obj("subjectId" to math, "title" to "Probability problem set", "dueAt" to stamp(2, 17),
            "status" to "IN_PROGRESS", "priority" to "HIGH", "minutes" to 90))
        save(RecordKind.Assignment, null, obj("subjectId" to coding, "title" to "Binary search trees", "dueAt" to stamp(4, 15),
            "status" to "NOT_STARTED", "priority" to "MEDIUM", "minutes" to 60))
        save(RecordKind.Exam, null, obj("subjectId" to coding, "title" to "Data Structures quiz", "type" to "Quiz",
            "startsAt" to stamp(5, 10), "duration" to 45, "minutes" to 90, "status" to "NOT_STARTED"))
        save(RecordKind.Study, null, obj("subjectId" to math, "title" to "Review conditional probability", "startsAt" to stamp(0, 18),
            "endsAt" to stamp(0, 19), "goal" to "Work through three conditional probability exercises", "completed" to false))
    }

    private fun stamp(days: Long, hour: Int) = now.toLocalDate().plusDays(days)
        .atTime(hour, 0).atZone(zone).toInstant().toString()

    fun save(kind: RecordKind, id: String?, values: JSONObject): JSONObject {
        val records = tables.getValue(kind)
        val copy = JSONObject(values.toString()).put("id", id ?: UUID.randomUUID().toString())
        val index = records.indexOfFirst { it.text("id") == id }
        if (index >= 0) records[index] = copy else records.add(copy)
        return copy
    }

    fun remove(kind: RecordKind, id: String) {
        tables.getValue(kind).removeAll { it.text("id") == id }
        if (kind == RecordKind.Subject) tables.values.forEach { rows -> rows.removeAll { it.text("subjectId") == id } }
    }

    fun snapshot(): JSONObject {
        val subjectAttendance = tables.getValue(RecordKind.Subject).map { subject ->
            val entries = tables.getValue(RecordKind.Attendance).filter { it.text("subjectId") == subject.text("id") }
            counts(entries.sumOf { it.optInt("attended") }, entries.sumOf { it.optInt("held") },
                subject.optInt("target", profile.optInt("attendanceTarget")))
                .put("subjectId", subject.text("id"))
        }
        val study = tables.getValue(RecordKind.Study)
        val weekStart = now.toLocalDate().minusDays(now.dayOfWeek.value.toLong() - 1)
        val thisWeek = study.filter { localDate(it.text("startsAt")) in weekStart..weekStart.plusDays(6) }
        val data = obj(
            "attendance" to counts(subjectAttendance.sumOf { it.optInt("attended") }, subjectAttendance.sumOf { it.optInt("held") }, profile.optInt("attendanceTarget")),
            "subjectAttendance" to JSONArray(subjectAttendance),
            "todayClasses" to JSONArray(tables.getValue(RecordKind.Class).filter { it.optInt("weekday") == now.dayOfWeek.value }.sortedBy { it.text("start") }),
            "todayStudy" to JSONArray(study.filter { localDate(it.text("startsAt")) == now.toLocalDate() }),
            "upcomingExams" to JSONArray(tables.getValue(RecordKind.Exam).filter { Instant.parse(it.text("startsAt")) >= now.toInstant() }.sortedBy { it.text("startsAt") }),
            "pendingAssignments" to JSONArray(tables.getValue(RecordKind.Assignment).filter { it.text("status") != "COMPLETED" }.sortedBy { it.text("dueAt") }),
            "plannedMinutes" to thisWeek.sumOf(::duration),
            "completedMinutes" to thisWeek.filter { it.optBoolean("completed") }.sumOf(::duration),
        )
        return obj("dashboard" to data, "notices" to JSONArray(), "clubs" to JSONArray(), "events" to JSONArray()).apply {
            tables.forEach { (kind, rows) -> put(kind.key, JSONArray(rows)) }
        }
    }

    fun generate(days: Int): JSONObject {
        val study = tables.getValue(RecordKind.Study)
        val current = now
        var created = 0
        val remaining = JSONArray()
        val candidates = tables.getValue(RecordKind.Assignment).map { it to it.text("dueAt") } +
            tables.getValue(RecordKind.Exam).map { it to it.text("startsAt") }
        val commitments = tables.getValue(RecordKind.PersonalEvent).map {
            Instant.parse(it.text("startsAt")) to Instant.parse(it.text("endsAt"))
        } + tables.getValue(RecordKind.Exam).map {
            val from = Instant.parse(it.text("startsAt"))
            from to from.plusSeconds(it.optLong("duration") * 60)
        }
        for ((record, deadlineText) in candidates.sortedBy { it.second }) {
            val deadline = Instant.parse(deadlineText)
            if (record.text("status") == "COMPLETED" || deadline <= current.toInstant()) continue
            var minutes = record.optInt("minutes") - study.filter { it.text("previewSource") == record.text("id") }.sumOf(::duration)
            for (offset in 0 until days) {
                if (minutes <= 0) break
                val day = current.toLocalDate().plusDays(offset.toLong())
                val weekday = day.dayOfWeek.value
                val recurring = tables.getValue(RecordKind.Class).filter { it.optInt("weekday") == weekday }.map {
                    day.atTime(LocalTime.parse(it.text("start"))).atZone(zone).toInstant() to
                        day.atTime(LocalTime.parse(it.text("end"))).atZone(zone).toInstant()
                }
                for (slot in profile.rows("availability").filter { it.optInt("weekday") == weekday }) {
                    val slotStart = day.atTime(LocalTime.parse(slot.text("start"))).atZone(zone).toInstant()
                    var start = maxOf(slotStart, current.toInstant())
                    val cutoff = minOf(day.atTime(LocalTime.parse(slot.text("end"))).atZone(zone).toInstant(), deadline)
                    val busy = (recurring + commitments + study.map { old ->
                        Instant.parse(old.text("startsAt")) to Instant.parse(old.text("endsAt"))
                    }).sortedBy { it.first }
                    while (minutes > 0 && start < cutoff) {
                        val occupied = busy.firstOrNull { it.second > start && it.first < cutoff }
                        if (occupied != null && occupied.first <= start) {
                            start = occupied.second
                            continue
                        }
                        val limit = minOf(cutoff, occupied?.first ?: cutoff)
                        val block = minOf(minutes, 60, Duration.between(start, limit).toMinutes().toInt())
                        if (block <= 0) { start = occupied?.second ?: cutoff; continue }
                        val end = start.plusSeconds(block * 60L)
                        save(RecordKind.Study, null, obj(
                            "subjectId" to record.text("subjectId"), "title" to record.text("title"),
                            "startsAt" to start.toString(), "endsAt" to end.toString(), "completed" to false,
                            "previewSource" to record.text("id"),
                        ))
                        start = end
                        minutes -= block
                        created++
                    }
                }
            }
            if (minutes > 0) remaining.put(obj("minutes" to minutes))
        }
        return obj("created" to created, "unallocated" to remaining)
    }

    private fun localDate(timestamp: String): LocalDate = Instant.parse(timestamp).atZone(zone).toLocalDate()
    private fun duration(row: JSONObject) = Duration.between(Instant.parse(row.text("startsAt")), Instant.parse(row.text("endsAt"))).toMinutes().toInt()

    private fun counts(attended: Int, held: Int, target: Int) =
        ClassCounts(attended.toLong(), held.toLong()).metrics(target).asJson()
}
