package com.studysync.android

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import org.json.JSONObject

internal val academicSections = linkedMapOf(
    RecordKind.Subject to "Subjects", RecordKind.Attendance to "Attendance", RecordKind.Assignment to "Assignments",
    RecordKind.Class to "Timetable", RecordKind.Exam to "Exams",
)

@Composable
internal fun PageTitle(title: String, detail: String? = null) {
    Text(title, style = MaterialTheme.typography.displayMedium, modifier = Modifier.semantics { heading() })
    detail?.let { Quiet(it) }
}

@Composable
private fun Choices(items: List<String>, chosen: String, choose: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val scheme = MaterialTheme.colorScheme
        items.forEachIndexed { index, label ->
            val selected = label == chosen
            val shape = RoundedCornerShape(12.dp)
            Box(Modifier.heightIn(min = 48.dp).clip(shape)
                .background(if (selected) scheme.primaryContainer else scheme.surface)
                .border(1.dp, if (selected) scheme.onSurface else scheme.outlineVariant, shape)
                .selectable(selected = selected, role = Role.Tab, onClick = { choose(index) })
                .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun LedgerRow(
    title: String, subtitle: String = "", value: String = "",
    completed: Boolean = false, symbol: String? = null, onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val item = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).then(item).heightIn(min = 56.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (symbol != null) Box(Modifier.size(36.dp).background(colors.surfaceContainerHigh, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Text(symbol, style = MaterialTheme.typography.labelLarge)
        } else Canvas(Modifier.size(width = 3.dp, height = 28.dp)) {
            drawRoundRect(colors.outlineVariant, cornerRadius = CornerRadius(1.dp.toPx()))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Quiet(subtitle)
        }
        if (completed) Icon(Icons.Outlined.Check, "Completed", Modifier.size(20.dp))
        if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.labelLarge)
        if (onClick != null) Icon(
            Icons.AutoMirrored.Outlined.ArrowForward, null,
            Modifier.size(16.dp), tint = colors.onSurfaceVariant,
        )
    }
}

@Composable
internal fun Ledger(content: @Composable () -> Unit) {
    Paper { content() }
}

private fun dateText(date: LocalDate, pattern: String) = date.format(DateTimeFormatter.ofPattern(pattern))
internal fun localStamp(timestamp: String, zone: ZoneId, pattern: String = "d MMM · HH:mm"): String =
    runCatching { Instant.parse(timestamp).atZone(zone).format(DateTimeFormatter.ofPattern(pattern)) }.getOrDefault("")
private fun dayName(day: Int) = DayOfWeek.of(day.coerceIn(1, 7)).getDisplayName(TextStyle.FULL, Locale.getDefault())
internal fun sentence(value: String) = value.lowercase().replace('_', ' ').replaceFirstChar { it.titlecase() }
private fun String.joined(other: String) = listOf(this, other).filter(String::isNotBlank).joinToString(" · ")
private fun niceMinutes(minutes: Int): String =
    if (minutes < 60) "$minutes min" else if (minutes % 60 == 0) "${minutes / 60} h" else "${minutes / 60} h ${minutes % 60} min"

@Composable
internal fun TodayPage(
    data: JSONObject, profile: JSONObject, open: (RecordKind, JSONObject?) -> Unit,
    academics: (RecordKind) -> Unit, plan: () -> Unit,
) {
    val dashboard = data.optJSONObject("dashboard") ?: JSONObject()
    val subjects = data.rows("subjects")
    val zone = profile.schoolZone()
    val now = LocalDate.now(zone)
    val assignments = dashboard.rows("pendingAssignments")
    val exams = dashboard.rows("upcomingExams")
    val classes = dashboard.rows("todayClasses")
    val study = dashboard.rows("todayStudy")
    val personal = data.rows("personalEvents").filter { localStamp(it.text("startsAt"), zone, "yyyy-MM-dd") == now.toString() }
    PageTitle("Today", dateText(now, "EEEE, d MMMM"))
    val semester = profile.activeSemester()
    AttendanceCard(data.attendanceFor(semester, profile.optInt("attendanceTarget", 75)).total,
        action = { academics(RecordKind.Attendance) }, title = "Semester $semester attendance")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Paper(Modifier.weight(1f)) {
            Quiet("Assignments")
            Text(assignments.size.toString(), style = MaterialTheme.typography.headlineLarge)
            InkButton(onClick = { academics(RecordKind.Assignment) }) { Text("View work") }
        }
        Paper(Modifier.weight(1f)) {
            Quiet("Study this week")
            Text(niceMinutes(dashboard.optInt("completedMinutes")), style = MaterialTheme.typography.headlineLarge)
            InkButton(onClick = plan) { Text("View plan") }
        }
    }
    Section("Today’s schedule") { InkButton(onClick = { academics(RecordKind.Class) }) { Text("Timetable") } }
    val schedule = (classes.map { (it.text("start") to RecordKind.Class) to it } +
        study.map { (localStamp(it.text("startsAt"), zone, "HH:mm") to RecordKind.Study) to it } +
        personal.map { (localStamp(it.text("startsAt"), zone, "HH:mm") to RecordKind.PersonalEvent) to it }).sortedBy { it.first.first }
    Ledger {
        if (schedule.isEmpty()) Quiet("No classes, study sessions, or personal events today")
        schedule.forEachIndexed { index, (sort, row) ->
            if (index > 0) HorizontalDivider()
            RecordRow(sort.second, row, subjects, zone, open)
        }
    }
    Section("Coming up")
    Ledger {
        val upcoming = assignments.map { (it.text("dueAt") to RecordKind.Assignment) to it } +
            exams.map { (it.text("startsAt") to RecordKind.Exam) to it }
        if (upcoming.isEmpty()) Quiet("No pending assignments or upcoming exams")
        upcoming.sortedBy { it.first.first }.take(6).forEachIndexed { index, (sort, row) ->
            if (index > 0) HorizontalDivider()
            RecordRow(sort.second, row, subjects, zone, open)
        }
    }
}

@Composable
private fun AttendanceCard(summary: AttendanceMetrics, action: (() -> Unit)? = null, title: String = "Overall attendance") {
    val (attended, held) = summary.counts
    val target = summary.target
    val percent = summary.percentage ?: 0.0
    val ratio = (percent / 100.0).toFloat().coerceIn(0f, 1f)
    val colors = MaterialTheme.colorScheme
    Paper(recessed = true) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            action?.let { InkButton(onClick = it) { Text("Breakdown") } }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (held == 0L) "—" else String.format(LocalConfiguration.current.locales[0], "%.1f%%", percent),
                style = MaterialTheme.typography.displayMedium)
            Quiet(if (held == 0L) "No classes logged" else "$attended of $held classes", Modifier.padding(bottom = 5.dp))
        }
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val radius = CornerRadius(4.dp.toPx())
            val trackHeight = 6.dp.toPx()
            val top = (size.height - trackHeight) / 2f
            drawRoundRect(colors.outlineVariant, Offset(0f, top), Size(size.width, trackHeight), radius)
            if (ratio > 0f) drawRoundRect(StudyOrange, Offset(0f, top), Size(size.width * ratio, trackHeight), radius)
            val tick = (size.width * target / 100f).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
            drawLine(colors.onSurface, Offset(tick, 0f), Offset(tick, size.height), 2.dp.toPx())
        }
        Quiet(summary.statusLabel())
    }
}

private fun AttendanceMetrics.statusLabel() = when {
    counts.held == 0L -> "$target% target"
    below && needed == null -> "Below the 100% target"
    below -> "Attend the next $needed to reach $target%"
    mayMiss > 0 -> "At target · can miss $mayMiss"
    else -> "At target · $target%"
}

@Composable
internal fun AcademicPage(
    selected: RecordKind, choose: (RecordKind) -> Unit, data: JSONObject, profile: JSONObject,
    branch: SyllabusBranch?, open: (RecordKind, JSONObject?) -> Unit, semester: Int,
    chooseSemester: (Int) -> Unit, viewSyllabus: () -> Unit, busy: Boolean = false,
    importExamsPdf: () -> Unit = {}, importTimetablePdf: () -> Unit = {},
) {
    PageTitle("Academics")
    Choices(academicSections.values.toList(), academicSections.getValue(selected)) { choose(academicSections.keys.elementAt(it)) }
    val subjects = data.rows("subjects")
    val zone = profile.schoolZone()
    val scoped = selected == RecordKind.Subject || selected == RecordKind.Attendance
    val termSubjects = if (scoped) subjects.filter { it.optInt("semester") == semester } else subjects
    val term = if (selected == RecordKind.Attendance) data.attendanceFor(semester, profile.optInt("attendanceTarget", 75)) else null
    val records = when (selected) {
        RecordKind.Subject -> termSubjects
        RecordKind.Attendance -> term?.records.orEmpty()
        else -> data.rows(selected.key)
    }
    if (scoped) {
        SemesterPicker("Viewing semester", semester, 1..8, choose = chooseSemester)
    }
    val canAdd = selected == RecordKind.Subject || termSubjects.isNotEmpty()
    Section(academicSections.getValue(selected)) {
        OrangeButton(onClick = { open(selected, null) }, enabled = canAdd) {
            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
            Text(if (selected == RecordKind.Attendance) "Log" else "Add", Modifier.padding(start = 4.dp))
        }
    }
    if (selected == RecordKind.Subject && branch != null) {
        InkButton(onClick = viewSyllabus) { Text("View ${branch.shortCode} semester $semester syllabus") }
    } else if (selected == RecordKind.Exam) {
        OrangeButton(onClick = importExamsPdf, enabled = !busy) { Text("Import exam PDF (upto 5MB)") }
    } else if (selected == RecordKind.Class) {
        OrangeButton(onClick = importTimetablePdf, enabled = !busy) { Text("Import timetable PDF (upto 5MB)") }
    }
    if (!canAdd && term == null) Quiet("Add a subject to start tracking ${academicSections.getValue(selected).lowercase()}")

    if (term != null) {
        AttendanceCard(term.total, title = "Semester $semester attendance")
        if (term.breakdown.isNotEmpty()) {
            Section("By subject")
            Ledger {
                term.breakdown.forEachIndexed { index, subject ->
                    if (index > 0) HorizontalDivider()
                    val metrics = subject.metrics
                    val (attended, held) = metrics.counts
                    val percent = metrics.percentage?.let {
                        String.format(LocalConfiguration.current.locales[0], "%.1f%%", it)
                    }.orEmpty()
                    val total = if (held == 0L) "No classes logged" else "$attended of $held classes"
                    val subtitle = "$total · ${metrics.statusLabel()}"
                    LedgerRow(subject.subject.text("name"), subtitle, value = percent)
                }
            }
        } else {
            Quiet("Add subjects to semester $semester to start logging classes")
        }
        Section("Attendance log")
    }
    Ledger {
        if (records.isEmpty()) Quiet(if (selected == RecordKind.Attendance) "No attendance records for this semester"
            else "No ${academicSections.getValue(selected).lowercase()} yet")
        records.sortedWith(compareBy(
            { if (selected == RecordKind.Class) it.optInt("weekday") else 0 },
            { if (selected == RecordKind.Class) it.text("start") else "" },
        )).forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider()
            RecordRow(selected, row, subjects, zone, open)
        }
    }
}

@Composable
private fun RecordRow(
    kind: RecordKind, row: JSONObject, subjects: List<JSONObject>, zone: ZoneId,
    open: (RecordKind, JSONObject?) -> Unit,
) {
    val subject = row.subjectName(subjects)
    val title = when (kind) {
        RecordKind.Subject -> row.text("name")
        RecordKind.Class -> subject.ifBlank { "Class" }
        RecordKind.Attendance -> subject.ifBlank { "Attendance record" }
        else -> row.text("title")
    }
    val description = when (kind) {
        RecordKind.Subject -> row.text("code").joined(row.text("faculty"))
        RecordKind.Class -> dayName(row.optInt("weekday", 1)).joined(row.text("type")).joined(row.text("location"))
        RecordKind.Attendance -> row.text("day").take(10).joined(row.text("label"))
        RecordKind.Study -> localStamp(row.text("startsAt"), zone).joined(subject)
        RecordKind.Exam -> localStamp(row.text("startsAt"), zone).joined(row.text("type")).joined(subject)
        RecordKind.Assignment -> localStamp(row.text("dueAt"), zone).joined(subject).joined(sentence(row.text("status")))
        RecordKind.PersonalEvent -> localStamp(row.text("startsAt"), zone).joined(row.text("description"))
    }
    val value = when (kind) {
        RecordKind.Class -> row.text("start")
        RecordKind.Attendance -> "${row.optInt("attended")}/${row.optInt("held")}"
        RecordKind.Assignment -> if (row.text("priority") in setOf("URGENT","HIGH")) sentence(row.text("priority")) else ""
        else -> ""
    }
    val done = row.optBoolean("completed") || row.text("status") == "COMPLETED"
    val symbol = if (kind == RecordKind.Subject) title.take(1).uppercase() else null
    LedgerRow(title, description, value, done, symbol) { open(kind, row) }
}

@Composable
internal fun StudyPage(
    personal: Boolean, setPersonal: (Boolean) -> Unit, data: JSONObject, profile: JSONObject,
    busy: Boolean, generate: () -> Unit, open: (RecordKind, JSONObject?) -> Unit,
    studyPlan: StudyPlanResult = StudyPlanResult(emptyList(), emptyList()),
    conflicts: List<TimetableConflict> = emptyList(),
    showConflictPrompt: Boolean = false,
    onOverrideTimetable: () -> Unit = {},
    onRemakeAroundTimetable: () -> Unit = {},
    importPdf: () -> Unit = {},
    addGoal: () -> Unit = {},
    editGoal: (StudyGoal) -> Unit = {},
    remindNext: () -> Unit = {},
) {
    val dashboard = data.optJSONObject("dashboard")
    val zone = profile.schoolZone()
    val subjects = data.rows("subjects")
    PageTitle("Study plan")
    Choices(listOf("Sessions", "Personal events"), if (personal) "Personal events" else "Sessions") { setPersonal(it == 1) }
    val kind = if (personal) RecordKind.PersonalEvent else RecordKind.Study
    if (!personal) {
        val goal = profile.optInt("weeklyStudyGoal", 360).coerceAtLeast(1)
        val done = dashboard?.optInt("completedMinutes") ?: 0
        Paper(recessed = true) {
            Quiet("Weekly study goal")
            Text("${niceMinutes(done)} of ${niceMinutes(goal)}", style = MaterialTheme.typography.headlineLarge)
            LinearProgressIndicator(progress = { (done.toFloat() / goal).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            profile.text("studyGoal").takeIf(String::isNotBlank)?.let { Quiet(it) }
            OrangeButton(onClick = generate, enabled = !busy && subjects.isNotEmpty()) { Text("Generate study plan") }
            OrangeButton(onClick = importPdf, enabled = !busy) { Text("Import exam PDF or timetable (upto 5MB)") }
        }
        if (showConflictPrompt && conflicts.isNotEmpty()) {
            Paper {
                Text(
                    "The study plan you have created is interfering with your timetable.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleMedium,
                )
                val preview = conflicts.take(3).joinToString("\n") { conflict ->
                    val goalStamp = "${localStamp(conflict.goal.startsAt, zone)}–${localStamp(conflict.goal.endsAt, zone, "HH:mm")}"
                    "• ${conflict.goal.title} ($goalStamp) overlaps ${conflict.slot.subjectName} (${conflict.slot.start}–${conflict.slot.end})"
                }
                Quiet(preview)
                Quiet("Override your timetable and keep this study plan, or don't override so Gemini remakes the study plan around your timetable?")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OrangeButton(enabled = !busy, onClick = onRemakeAroundTimetable) { Text("Don't override") }
                    InkButton(enabled = !busy, onClick = onOverrideTimetable) { Text("Override timetable") }
                }
            }
        }
        Section("Study goals") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (studyPlan.goals.any { !it.completed }) {
                    InkButton(enabled = !busy, onClick = remindNext) { Text("Remind") }
                }
                OrangeButton(enabled = !busy, onClick = addGoal) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Text("Add goal", Modifier.padding(start = 4.dp))
                }
            }
        }
        Ledger {
            if (studyPlan.goals.isEmpty()) {
                Quiet("Upload an exam PDF or timetable with Gemini, or add goals manually")
            }
            studyPlan.goals.sortedBy { it.startsAt }.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider()
                val window = "${localStamp(item.startsAt, zone)}–${localStamp(item.endsAt, zone, "HH:mm")}"
                val subtitle = listOf(window, item.goal).filter(String::isNotBlank).joinToString(" · ")
                LedgerRow(
                    title = item.title,
                    subtitle = subtitle,
                    value = if (item.source == "Gemini" && !item.completed) "Gemini" else "",
                    completed = item.completed,
                ) { editGoal(item) }
            }
        }
        if (studyPlan.breaks.isNotEmpty()) {
            Section("Breaks")
            Ledger {
                studyPlan.breaks.forEachIndexed { index, br ->
                    if (index > 0) HorizontalDivider()
                    val window = "${localStamp(br.startsAt, zone)}–${localStamp(br.endsAt, zone, "HH:mm")}"
                    LedgerRow(
                        title = br.title,
                        subtitle = "$window · Before ${br.nextGoalTitle}",
                        value = formatBreakDuration(br.durationMinutes),
                    )
                }
            }
        }
    }
    Section(if (personal) "Personal events" else "Study sessions") {
        OrangeButton(enabled = !busy && (personal || subjects.isNotEmpty()), onClick = { open(kind, null) }) {
            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
            Text("Add", Modifier.padding(start = 4.dp))
        }
    }
    val records = data.rows(kind.key).sortedBy { it.text("startsAt") }
    Ledger {
        if (records.isEmpty()) Quiet(if (personal) "No personal events" else "No study sessions yet")
        records.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider()
            RecordRow(kind, row, subjects, zone, open)
        }
    }
}

@Composable
internal fun EditGoalDialog(
    initial: StudyGoal?,
    zone: ZoneId,
    onDismiss: () -> Unit,
    onSave: (StudyGoal) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val now = remember(zone) { ZonedDateTime.now(zone).plusHours(1).withMinute(0).withSecond(0).withNano(0) }
    val initialStart = remember(initial, zone) {
        initial?.let { runCatching { Instant.parse(it.startsAt).atZone(zone).toLocalDateTime() }.getOrNull() }
            ?: now.toLocalDateTime()
    }
    val initialEnd = remember(initial, zone) {
        initial?.let { runCatching { Instant.parse(it.endsAt).atZone(zone).toLocalDateTime() }.getOrNull() }
            ?: initialStart.plusHours(1)
    }
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var goalText by remember(initial) { mutableStateOf(initial?.goal.orEmpty()) }
    var date by remember(initialStart) { mutableStateOf(initialStart.toLocalDate()) }
    var startTime by remember(initialStart) { mutableStateOf(initialStart.toLocalTime()) }
    var endTime by remember(initialEnd) { mutableStateOf(initialEnd.toLocalTime()) }
    var completed by remember(initial) { mutableStateOf(initial?.completed ?: false) }
    var error by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val twentyFourHour = android.text.format.DateFormat.is24HourFormat(context)
    val timeFormat = DateTimeFormatter.ofPattern(if (twentyFourHour) "HH:mm" else "h:mm a")
    val dateDisplay = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    var pickDate by remember { mutableStateOf(false) }
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }

    if (pickDate) {
        val accept by rememberUpdatedState<(LocalDate) -> Unit> { date = it }
        DisposableEffect(context, date) {
            val picker = DatePickerDialog(context, { _, year, month, day ->
                accept(LocalDate.of(year, month + 1, day))
            }, date.year, date.monthValue - 1, date.dayOfMonth)
            picker.setOnDismissListener { pickDate = false }
            picker.show()
            onDispose { picker.setOnDismissListener(null); picker.dismiss() }
        }
    }
    if (pickStart) {
        val accept by rememberUpdatedState<(LocalTime) -> Unit> { startTime = it }
        DisposableEffect(context, startTime, twentyFourHour) {
            val picker = TimePickerDialog(context, { _, hour, minute ->
                accept(LocalTime.of(hour, minute))
            }, startTime.hour, startTime.minute, twentyFourHour)
            picker.setOnDismissListener { pickStart = false }
            picker.show()
            onDispose { picker.setOnDismissListener(null); picker.dismiss() }
        }
    }
    if (pickEnd) {
        val accept by rememberUpdatedState<(LocalTime) -> Unit> { endTime = it }
        DisposableEffect(context, endTime, twentyFourHour) {
            val picker = TimePickerDialog(context, { _, hour, minute ->
                accept(LocalTime.of(hour, minute))
            }, endTime.hour, endTime.minute, twentyFourHour)
            picker.setOnDismissListener { pickEnd = false }
            picker.show()
            onDispose { picker.setOnDismissListener(null); picker.dismiss() }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add study goal" else "Edit study goal") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EntryField("Title", title, { title = it; error = null })
                EntryField("Goal", goalText, { goalText = it; error = null }, multiline = true)
                OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Date · $dateDisplay")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickStart = true }, modifier = Modifier.weight(1f)) {
                        Text("Start · ${startTime.format(timeFormat)}")
                    }
                    OutlinedButton(onClick = { pickEnd = true }, modifier = Modifier.weight(1f)) {
                        Text("End · ${endTime.format(timeFormat)}")
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Completed")
                    Switch(checked = completed, onCheckedChange = { completed = it })
                }
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Delete goal", color = MaterialTheme.colorScheme.error)
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        dismissButton = { InkButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = {
            OrangeButton(onClick = {
                val cleanTitle = title.trim()
                val cleanGoal = goalText.trim()
                val startLocal = LocalDateTime.of(date, startTime)
                val endLocal = LocalDateTime.of(date, endTime)
                error = when {
                    cleanTitle.isBlank() -> "Enter a title"
                    cleanGoal.isBlank() -> "Enter the goal details"
                    !endLocal.isAfter(startLocal) -> "End time must be after start time"
                    else -> null
                }
                if (error == null) {
                    val startInstant = resolveEditorTimestamp(startLocal, initial?.startsAt, zone)
                    val endInstant = resolveEditorTimestamp(endLocal, initial?.endsAt, zone)
                    onSave(
                        (initial ?: StudyGoal(title = cleanTitle, goal = cleanGoal, startsAt = "", endsAt = "")).copy(
                            title = cleanTitle.take(140),
                            goal = cleanGoal.take(5000),
                            startsAt = startInstant.toString(),
                            endsAt = endInstant.toString(),
                            completed = completed,
                        ),
                    )
                }
            }) { Text("Save") }
        },
    )
}

@Composable
internal fun GenerateDialog(onDismiss: () -> Unit, onGenerate: (Int) -> Unit) {
    var days by remember { mutableStateOf("14") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Generate study plan") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Quiet("Fit study sessions around your classes, commitments, and upcoming deadlines")
                EntryField("Days to plan · 1–30", days, { days = it }, KeyboardType.Number)
            }
        },
        confirmButton = { OrangeButton(enabled = days.toIntOrNull() in 1..30, onClick = { onGenerate(days.toInt()) }) { Text("Generate") } },
        dismissButton = { InkButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
internal fun SearchPage(data: JSONObject, zone: ZoneId, open: (RecordKind, JSONObject?) -> Unit) {
    var query by remember { mutableStateOf("") }
    EntryField("Search subjects and records", query, { query = it })
    val term = query.trim()
    val sources = data.rows("subjects")
    val results = if (term.isBlank()) emptyList() else RecordKind.entries.flatMap { kind ->
        data.rows(kind.key).filter { row ->
            listOf(row.text("name"), row.text("title"), row.text("code"), row.text("label"),
                row.text("location"), row.subjectName(sources)).any { it.contains(term, ignoreCase = true) }
        }.map { kind to it }
    }
    Ledger {
        if (results.isEmpty()) Quiet(if (term.isBlank()) "Search by title, subject, or class location" else "No matching records")
        results.take(50).forEachIndexed { index, (kind, row) ->
            if (index > 0) HorizontalDivider()
            RecordRow(kind, row, sources, zone, open)
        }
    }
}

@Composable
internal fun AlertsPage(items: List<JSONObject>, busy: Boolean, markRead: (JSONObject) -> Unit, refresh: () -> Unit) {
    PageTitle("Notifications")
    Ledger {
        if (items.isEmpty()) Quiet(if (busy) "Loading notifications" else "You’re caught up")
        items.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider()
            val read = row.optBoolean("read") || !row.isNull("readAt")
            val body = if (row.text("kind") == "event") "Event coming up" else row.text("body")
            LedgerRow(row.text("title"), body, if (read) "Read" else "Unread",
                onClick = if (read || busy) null else ({ markRead(row) }))
        }
    }
    InkButton(onClick = refresh, enabled = !busy) { Text("Refresh") }
}
