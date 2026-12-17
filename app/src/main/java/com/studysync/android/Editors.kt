package com.studysync.android

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

enum class RecordKind(val label: String, val endpoint: String, val key: String) {
    Subject("subject", "/subjects", "subjects"),
    Assignment("assignment", "/assignments", "assignments"),
    Exam("exam", "/exams", "exams"),
    Attendance("attendance", "/attendance", "attendance"),
    Class("class", "/timetable", "classes"),
    Study("study session", "/study", "study"),
    PersonalEvent("personal event", "/personal-events", "personalEvents")
}

private enum class EditorInput { Text, Paragraph, Number, Choice, Date, Time, Timestamp, Toggle }

private data class EditorField(
    val key: String,
    val label: String,
    val input: EditorInput = EditorInput.Text,
    val default: String = "",
    val optional: Boolean = false,
    val max: Int = Int.MAX_VALUE,
    val range: IntRange = Int.MIN_VALUE..Int.MAX_VALUE,
    val options: List<Pair<String, String>> = emptyList()
)

private fun textField(key: String, label: String, max: Int, optional: Boolean = false) =
    EditorField(key, label, optional = optional, max = max)

private fun noteField(key: String, label: String, max: Int) =
    EditorField(key, label, EditorInput.Paragraph, optional = true, max = max)

private fun numberField(
    key: String,
    label: String,
    default: Int?,
    range: IntRange,
    optional: Boolean = false
) = EditorField(key, label, EditorInput.Number, default?.toString().orEmpty(), optional, range = range)

private fun choiceField(
    key: String,
    label: String,
    default: String,
    options: List<Pair<String, String>>
) = EditorField(key, label, EditorInput.Choice, default, options = options)

private fun recordFields(
    kind: RecordKind,
    subjects: List<JSONObject>,
    timezone: ZoneId,
    defaultSemester: Int
): List<EditorField> {
    val now = java.time.ZonedDateTime.now(timezone)
    val nextHour = now.plusHours(1).withMinute(0).withSecond(0).withNano(0).toLocalDateTime()
    val subjectChoices = subjects
        .map { it.optString("id") to it.optString("name") }
        .filter { it.first.isNotBlank() && it.second.isNotBlank() }
    val subject = choiceField("subjectId", "Subject", subjectChoices.singleOrNull()?.first.orEmpty(), subjectChoices)
    val title = textField("title", "Title", 140)
    val description = noteField("description", "Description", 5000)
    val status = choiceField(
        "status", "Status", "NOT_STARTED",
        listOf("NOT_STARTED" to "Not started", "IN_PROGRESS" to "In progress", "COMPLETED" to "Completed")
    )
    val starts = EditorField("startsAt", "Starts", EditorInput.Timestamp, nextHour.toString())
    val ends = EditorField("endsAt", "Ends", EditorInput.Timestamp, nextHour.plusHours(1).toString())
    return when (kind) {
        RecordKind.Subject -> listOf(
            textField("name", "Subject name", 100),
            textField("code", "Subject code", 24),
            numberField("semester", "Semester", defaultSemester.coerceIn(1, 8), 1..8),
            textField("faculty", "Faculty", 120, optional = true),
            EditorField("color", "Subject color (hex)", default = "#444444", max = 7),
            numberField("target", "Attendance target (%)", null, 1..100, optional = true)
        )
        RecordKind.Assignment -> listOf(
            title, subject,
            EditorField(
                "dueAt", "Deadline", EditorInput.Timestamp,
                now.toLocalDate().plusDays(1).atTime(18, 0).toString()
            ),
            choiceField("priority", "Priority", "MEDIUM", listOf(
                "LOW" to "Low", "MEDIUM" to "Medium", "HIGH" to "High", "URGENT" to "Urgent"
            )),
            status,
            numberField("minutes", "Estimated minutes", 60, 5..2400),
            description
        )
        RecordKind.Exam -> listOf(
            title.copy(label = "Assessment name"), subject,
            choiceField("type", "Type", "Quiz", listOf("Quiz", "Midterm", "Final", "Practical", "Other").map { it to it }),
            starts.copy(label = "Assessment"),
            textField("location", "Location", 160, optional = true),
            numberField("duration", "Exam duration (minutes)", 60, 5..720),
            numberField("minutes", "Preparation time (minutes)", 120, 5..2400),
            status.copy(label = "Preparation status"),
            noteField("syllabus", "Syllabus or topics", 6000),
            noteField("notes", "Preparation notes", 6000)
        )
        RecordKind.Attendance -> listOf(
            subject,
            EditorField("day", "Class date", EditorInput.Date, now.toLocalDate().toString()),
            numberField("slot", "Session number", 1, 1..29),
            numberField("held", "Classes held", 1, 1..10000),
            numberField("attended", "Classes attended", 1, 0..10000),
            textField("label", "Label or topic", 140, optional = true)
        )
        RecordKind.Class -> listOf(
            subject,
            choiceField("weekday", "Day", now.dayOfWeek.value.toString(), DayOfWeek.values().map {
                it.value.toString() to it.getDisplayName(TextStyle.FULL, Locale.getDefault())
            }),
            EditorField("start", "Start time", EditorInput.Time, "09:00"),
            EditorField("end", "End time", EditorInput.Time, "10:00"),
            textField("location", "Room or location", 160, optional = true),
            textField("faculty", "Faculty", 120, optional = true),
            choiceField("type", "Class type", "Lecture", listOf("Lecture", "Tutorial", "Lab").map { it to it })
        )
        RecordKind.Study -> listOf(
            title, subject, starts, ends, noteField("goal", "Goal", 5000),
            EditorField("completed", "Completed", EditorInput.Toggle, "false")
        )
        RecordKind.PersonalEvent -> listOf(title, starts, ends, description)
    }
}

private fun startValue(field: EditorField, initial: JSONObject?, timezone: ZoneId): String {
    if (initial == null || !initial.has(field.key) || initial.isNull(field.key)) return field.default
    val saved = initial.optString(field.key)
    return if (field.input == EditorInput.Timestamp) {
        try {
            Instant.parse(saved).atZone(timezone).toLocalDateTime().toString()
        } catch (_: DateTimeException) {
            field.default
        }
    } else saved
}

private fun attendanceFields(fields: List<EditorField>, historical: Boolean): List<EditorField> =
    fields.mapNotNull { field ->
        when (field.key) {
            "day" -> if (historical) field.copy(label = "Totals through date") else field
            "slot" -> if (historical) null else field
            "held" -> if (historical) field else null
            "attended" -> if (historical) field else choiceField(
                field.key, "Attendance", "1", listOf("1" to "Attended", "0" to "Missed")
            )
            else -> field
        }
    }

private class InvalidEditorValue(message: String) : IllegalArgumentException(message)

internal fun resolveEditorTimestamp(local: LocalDateTime, initial: String?, timezone: ZoneId): Instant {
    val original = initial?.let {
        try {
            Instant.parse(it)
        } catch (_: DateTimeException) {
            null
        }
    }
    if (original != null && original.atZone(timezone).toLocalDateTime() == local) return original
    val offsets = timezone.rules.getValidOffsets(local)
    if (offsets.isEmpty()) throw DateTimeException("Time does not exist in this zone")
    return local.toInstant(offsets.first())
}

private fun fieldValue(
    field: EditorField,
    raw: String,
    initial: JSONObject?,
    timezone: ZoneId
): Any {
    val value = raw.trim()
    if (value.isEmpty() && !field.optional) {
        val detail = if (field.key == "subjectId" && field.options.isEmpty()) {
            "Add a subject before creating this record"
        } else {
            "${field.label} is required"
        }
        throw InvalidEditorValue(detail)
    }
    return try {
        when (field.input) {
            EditorInput.Number -> if (value.isEmpty() && field.optional) JSONObject.NULL else {
                value.toIntOrNull()?.takeIf { it in field.range }
                    ?: throw InvalidEditorValue("${field.label} must be between ${field.range.first} and ${field.range.last}")
            }
            EditorInput.Choice -> {
                if (field.options.none { it.first == value }) throw InvalidEditorValue("Choose ${field.label.lowercase()}")
                if (field.key == "weekday" || field.key == "attended") value.toInt() else value
            }
            EditorInput.Date -> LocalDate.parse(value).toString()
            EditorInput.Time -> LocalTime.parse(value).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))
            EditorInput.Timestamp -> resolveEditorTimestamp(
                LocalDateTime.parse(value),
                initial?.optString(field.key),
                timezone
            ).toString()
            EditorInput.Toggle -> value.toBoolean()
            EditorInput.Text, EditorInput.Paragraph -> {
                if (value.length > field.max) {
                    throw InvalidEditorValue("${field.label} can contain up to ${field.max} characters")
                }
                if (field.key == "color" && !Regex("^#[0-9a-fA-F]{6}$").matches(value)) {
                    throw InvalidEditorValue("Enter a six-digit color, such as #444444")
                }
                value
            }
        }
    } catch (_: DateTimeException) {
        throw InvalidEditorValue("Choose a valid value for ${field.label.lowercase()} in ${timezone.id}")
    }
}

private fun toRecord(
    kind: RecordKind,
    fields: List<EditorField>,
    values: Map<String, String>,
    initial: JSONObject?,
    historical: Boolean,
    timezone: ZoneId
): JSONObject {
    val result = JSONObject()
    fields.forEach { field ->
        result.put(field.key, fieldValue(field, values[field.key].orEmpty(), initial, timezone))
    }
    when (kind) {
        RecordKind.Attendance -> {
            if (historical) result.put("slot", 30) else result.put("held", 1)
            if (result.getInt("attended") > result.getInt("held")) {
                throw InvalidEditorValue("Classes attended cannot exceed classes held")
            }
            if (LocalDate.parse(result.getString("day")).isAfter(LocalDate.now(timezone))) {
                throw InvalidEditorValue("Attendance cannot be recorded for a future date")
            }
        }
        RecordKind.Class -> {
            if (result.getString("end") <= result.getString("start")) {
                throw InvalidEditorValue("End time must be after start time")
            }
        }
        RecordKind.Study, RecordKind.PersonalEvent -> {
            if (!Instant.parse(result.getString("endsAt")).isAfter(Instant.parse(result.getString("startsAt")))) {
                throw InvalidEditorValue("End time must be after start time")
            }
        }
        else -> Unit
    }
    return result
}

@Composable
fun EditRecord(
    kind: RecordKind,
    initial: JSONObject?,
    subjects: List<JSONObject>,
    timezone: ZoneId,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (JSONObject) -> Unit,
    onDelete: (() -> Unit)?,
    defaultSemester: Int = 1,
    onSaveWithOverlap: ((JSONObject) -> Unit)? = null
) {
    val fields = remember(kind, subjects, timezone, defaultSemester) {
        recordFields(kind, subjects, timezone, defaultSemester)
    }
    val values = remember(fields, initial) {
        mutableStateMapOf<String, String>().apply {
            fields.forEach { field -> put(field.key, startValue(field, initial, timezone)) }
        }
    }
    var historical by remember(kind, initial) { mutableStateOf(initial?.optInt("slot") == 30) }
    var localError by remember { mutableStateOf<String?>(null) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var lastSubmitted by remember { mutableStateOf<JSONObject?>(null) }
    val currentFields = if (kind == RecordKind.Attendance) attendanceFields(fields, historical) else fields

    var dismissedError by remember { mutableStateOf<String?>(null) }

    fun change(key: String, value: String) {
        values[key] = value
        localError = null
        lastSubmitted = null
        dismissedError = error
    }

    val overlapPayload = lastSubmitted?.takeIf {
        kind == RecordKind.Class && onSaveWithOverlap != null && error?.startsWith("Overlaps ") == true
    }
    val editing = initial != null
    val action = if (editing) "Edit" else if (kind == RecordKind.Attendance) "Log" else "Add"
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("$action ${kind.label}") },
        text = {
            Column {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (kind == RecordKind.Attendance && !editing) {
                        ChoiceInput(
                            "Record type", if (historical) "history" else "session",
                            listOf("session" to "Single class", "history" to "Historical totals"),
                            !busy
                        ) { selection ->
                            historical = selection == "history"
                            change("held", "1")
                            change("attended", "1")
                        }
                    }
                    if (kind == RecordKind.Attendance && historical) {
                        Text(
                            "Import classes you haven’t logged individually",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    currentFields.forEach { field ->
                        RecordInput(field, values[field.key].orEmpty(), !busy, timezone) {
                            change(field.key, it)
                        }
                    }
                    if (onDelete != null) {
                        TextButton(onClick = { confirmingDelete = true }, enabled = !busy) {
                            Text("Delete ${kind.label}", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                (localError ?: error?.takeUnless { it == dismissedError })?.let { message ->
                    Text(
                        message,
                        modifier = Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
        confirmButton = {
            OrangeButton(enabled = !busy, onClick = {
                dismissedError = null
                if (overlapPayload != null && onSaveWithOverlap != null) {
                    onSaveWithOverlap(overlapPayload)
                } else {
                    try {
                        val payload = toRecord(kind, currentFields, values, initial, historical, timezone)
                        lastSubmitted = payload
                        localError = null
                        onSave(payload)
                    } catch (exception: InvalidEditorValue) {
                        localError = exception.message
                    }
                }
            }) {
                Text(
                    when {
                        busy -> "Working…"
                        overlapPayload != null -> "Save with overlap"
                        else -> "Save"
                    }
                )
            }
        }
    )

    if (confirmingDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text("Delete ${kind.label}?") },
            text = {
                Text(
                    if (kind == RecordKind.Subject) {
                        "This also deletes the attendance, assignments, classes, exams, resources, and study sessions linked to this subject."
                    } else {
                        "This permanently removes the record from your workspace."
                    }
                )
            },
            dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    localError = null
                    dismissedError = null
                    lastSubmitted = null
                    onDelete()
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }
}

@Composable
private fun RecordInput(
    field: EditorField,
    value: String,
    enabled: Boolean,
    timezone: ZoneId,
    onChange: (String) -> Unit
) {
    when (field.input) {
        EditorInput.Choice -> ChoiceInput(field.label, value, field.options, enabled, onChange)
        EditorInput.Date -> EditorDateInput(
            field.label, LocalDate.parse(value), enabled
        ) { onChange(it.toString()) }
        EditorInput.Time -> EditorTimeInput(
            field.label, LocalTime.parse(value), enabled
        ) { onChange(it.toString()) }
        EditorInput.Timestamp -> {
            val timestamp = LocalDateTime.parse(value)
            EditorDateInput("${field.label} date", timestamp.toLocalDate(), enabled) {
                onChange(LocalDateTime.of(it, timestamp.toLocalTime()).toString())
            }
            EditorTimeInput("${field.label} time", timestamp.toLocalTime(), enabled) {
                onChange(LocalDateTime.of(timestamp.toLocalDate(), it).toString())
            }
            Text(
                timezone.id, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        EditorInput.Toggle -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(field.label)
            Switch(
                checked = value.toBoolean(),
                onCheckedChange = { onChange(it.toString()) },
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = field.label }
            )
        }
        else -> {
            val keyboard = if (field.input == EditorInput.Number) KeyboardType.Number else KeyboardType.Text
            val multiline = field.input == EditorInput.Paragraph
            OutlinedTextField(
                value = value,
                onValueChange = onChange,
                enabled = enabled,
                label = { Text(if (field.optional) "${field.label} (optional)" else field.label) },
                singleLine = !multiline,
                maxLines = if (multiline) 4 else 1,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ChoiceInput(
    label: String,
    value: String,
    options: List<Pair<String, String>>,
    enabled: Boolean,
    onChange: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.first == value }?.second
    val buttonText = selected ?: if (options.isEmpty()) "No subjects yet" else "Choose ${label.lowercase()}"
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label, $buttonText" },
            enabled = enabled && options.isNotEmpty(),
            onClick = { expanded = true }
        ) {
            Text(buttonText)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, title) ->
                DropdownMenuItem(
                    text = { Text(title) },
                    onClick = {
                        expanded = false
                        onChange(id)
                    }
                )
            }
        }
    }
}

@Composable
private fun EditorDateInput(label: String, value: LocalDate, enabled: Boolean, onChange: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val display = value.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    val accept by rememberUpdatedState(onChange)
    var picking by remember { mutableStateOf(false) }
    PickerButton(label, display, enabled) { picking = true }
    if (picking && enabled) {
        DisposableEffect(context, value) {
            val picker = DatePickerDialog(context, { _, year, month, day ->
                accept(LocalDate.of(year, month + 1, day))
            }, value.year, value.monthValue - 1, value.dayOfMonth)
            picker.setOnDismissListener { picking = false }
            picker.show()
            onDispose {
                picker.setOnDismissListener(null)
                picker.dismiss()
            }
        }
    }
}

@Composable
private fun EditorTimeInput(label: String, value: LocalTime, enabled: Boolean, onChange: (LocalTime) -> Unit) {
    val context = LocalContext.current
    val twentyFourHour = android.text.format.DateFormat.is24HourFormat(context)
    val pattern = if (twentyFourHour) "HH:mm" else "h:mm a"
    val display = value.format(DateTimeFormatter.ofPattern(pattern))
    val accept by rememberUpdatedState(onChange)
    var picking by remember { mutableStateOf(false) }
    PickerButton(label, display, enabled) { picking = true }
    if (picking && enabled) {
        DisposableEffect(context, value, twentyFourHour) {
            val picker = TimePickerDialog(context, { _, hour, minute ->
                if (hour != value.hour || minute != value.minute) accept(LocalTime.of(hour, minute))
            }, value.hour, value.minute, twentyFourHour)
            picker.setOnDismissListener { picking = false }
            picker.show()
            onDispose {
                picker.setOnDismissListener(null)
                picker.dismiss()
            }
        }
    }
}

@Composable
private fun PickerButton(label: String, display: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        enabled = enabled
    ) {
        Column(Modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.Start) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(display, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
