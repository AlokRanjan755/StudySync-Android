package com.studysync.android

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.net.URI
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun MorePage(
    profile: JSONObject, sample: Boolean, busy: Boolean, show: (Panel) -> Unit,
    signOut: () -> Unit, forget: (() -> Unit)?,
) {
    var confirm by remember { mutableStateOf(false) }
    PageTitle("Workspace", profile.text("fullName"))
    Section("Your account")
    Ledger {
        LedgerRow("Profile", "Student details and sign-in") { show(Panel.Profile) }
        HorizontalDivider()
        LedgerRow("Settings", "Attendance target, study hours, and reminders") { show(Panel.Settings) }
    }
    if (!sample) {
        Section("Campus")
        Ledger {
            LedgerRow("Notices") { show(Panel.Notices) }
            HorizontalDivider()
            LedgerRow("Clubs") { show(Panel.Clubs) }
            HorizontalDivider()
            LedgerRow("Campus events") { show(Panel.Events) }
        }
    }
    InkButton(enabled = !busy, onClick = { if (sample) signOut() else confirm = true }) {
        Text(if (sample) "Leave sample workspace" else "Sign out")
    }
    if (forget != null) InkButton(enabled = !busy, onClick = forget) { Text("Clear sign-in on this device") }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Sign out of StudySync?") },
        text = { Quiet("Your records stay in your StudySync account") },
        confirmButton = { OrangeButton(onClick = { confirm = false; signOut() }) { Text("Sign out") } },
        dismissButton = { InkButton(onClick = { confirm = false }) { Text("Cancel") } })
}

@Composable
internal fun ProfilePage(profile: JSONObject, model: WorkspaceModel, openSyllabus: (Int) -> Unit) {
    var name by remember(profile.text("fullName")) { mutableStateOf(profile.text("fullName")) }
    var course by remember(profile.text("course")) { mutableStateOf(profile.text("course")) }
    var branch by remember(profile.text("branch")) { mutableStateOf(profile.text("branch")) }
    val savedBranch = SyllabusBranch.fromProfile(profile)
    var selectedBranch by remember(profile.text("course"), profile.text("branch")) {
        mutableStateOf(savedBranch?.toChoice() ?: BranchChoice.Other)
    }
    val currentSemester = profile.activeSemester()
    var semester by remember(currentSemester) { mutableIntStateOf(currentSemester) }
    val activeBranch = selectedBranch.syllabusBranch
    var accountForm by remember { mutableStateOf<String?>(null) }
    PageTitle("Profile", profile.optJSONObject("college")?.text("name"))
    Paper {
        EntryField("Full name", name, { name = it })
        BranchPicker(selectedBranch, !model.busy) { choice ->
            selectedBranch = choice
            val target = choice.syllabusBranch
            if (target != null) {
                if (course.isBlank() || SyllabusBranch.entries.any { course.trim().equals(it.program, ignoreCase = true) }) {
                    course = target.program
                }
                branch = target.branchName
                if (semester !in target.catalog.semesters) semester = semester.coerceIn(target.catalog.semesters)
            } else if (SyllabusBranch.fromBranch(branch) != null) {
                branch = ""
            }
        }
        EntryField("Course", course, { course = it })
        if (selectedBranch == BranchChoice.Other) {
            EntryField("Branch", branch, { branch = it })
        }
        SemesterPicker("What is your current semester?", semester, 1..8, !model.busy) { semester = it }
        if (accountForm == null) model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        OrangeButton(enabled = !model.busy && listOf(name, course, branch).all { it.isNotBlank() },
            onClick = {
                model.updateAccount("/me", obj("fullName" to name, "course" to course,
                    "branch" to branch, "semester" to semester)) {}
            }) { Text("Save profile") }
        if (activeBranch != null && activeBranch == savedBranch && semester in activeBranch.catalog.semesters) {
            InkButton(onClick = { openSyllabus(semester) }, enabled = !model.busy) {
                Text("View ${activeBranch.shortCode} semester $semester syllabus")
            }
        } else if (activeBranch != null && activeBranch != savedBranch) {
            Quiet("Save your profile to view the ${activeBranch.shortCode} syllabus")
        }
    }
    if (!model.isSample) {
        Section("Sign-in")
        Ledger {
            LedgerRow("Email", profile.text("email"), onClick = if (profile.optBoolean("hasPassword")) ({
                model.clearError()
                accountForm = "Email"
            }) else null)
            HorizontalDivider()
            if (profile.optBoolean("hasPassword")) LedgerRow("Change password") {
                model.clearError()
                accountForm = "Password"
            } else Quiet("This account uses Google sign-in on the web")
        }
    }
    accountForm?.let { form ->
        var current by remember(form) { mutableStateOf("") }
        var value by remember(form) { mutableStateOf("") }
        var confirmation by remember(form) { mutableStateOf("") }
        var currentWiggle by remember(form) { mutableIntStateOf(0) }
        var currentWrong by remember(form) { mutableStateOf(false) }
        var seenPasswordErrors by remember(form) { mutableIntStateOf(model.passwordErrorCount) }
        LaunchedEffect(model.passwordErrorCount) {
            if (model.passwordErrorCount > seenPasswordErrors) {
                seenPasswordErrors = model.passwordErrorCount
                currentWiggle++
                currentWrong = true
            }
        }
        val email = form == "Email"
        AlertDialog(
            onDismissRequest = { if (!model.busy) { model.clearError(); accountForm = null } },
            title = { Text("Change ${form.lowercase()}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EntryField(
                        "Current password",
                        current,
                        { current = it; currentWrong = false },
                        KeyboardType.Password,
                        isError = currentWrong,
                        modifier = Modifier.offset(rememberWiggleOffset(currentWiggle)),
                    )
                    EntryField(if (email) "New email" else "New password", value, { value = it },
                        if (email) KeyboardType.Email else KeyboardType.Password)
                    if (!email) EntryField("Confirm password", confirmation, { confirmation = it }, KeyboardType.Password)
                    model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                OrangeButton(enabled = !model.busy && current.isNotEmpty() &&
                    if (email) value.isNotBlank() else (value.length in 10..128 && value == confirmation),
                    onClick = {
                        val values = obj("currentPassword" to current).apply {
                            if (email) put("email", value) else { put("password", value); put("confirmPassword", confirmation) }
                        }
                        model.updateAccount(if (email) "/account/email" else "/account/password", values) { accountForm = null }
                    }) { Text("Save") }
            },
            dismissButton = { InkButton(enabled = !model.busy, onClick = { model.clearError(); accountForm = null }) { Text("Cancel") } },
        )
    }
}

private data class StudyHours(val day: Int, val start: String, val end: String)

@Composable
internal fun SettingsPage(profile: JSONObject, model: WorkspaceModel) {
    var target by remember(profile.optInt("attendanceTarget")) { mutableStateOf(profile.optInt("attendanceTarget", 75).toString()) }
    var minutes by remember(profile.optInt("weeklyStudyGoal")) { mutableStateOf(profile.optInt("weeklyStudyGoal", 360).toString()) }
    var goal by remember(profile.text("studyGoal")) { mutableStateOf(profile.text("studyGoal")) }
    var timezone by remember(profile.text("timezone")) { mutableStateOf(profile.text("timezone")) }
    val savedHours = profile.rows("availability").map { StudyHours(it.optInt("weekday"), it.text("start"), it.text("end")) }
    var hours by remember(savedHours) { mutableStateOf(savedHours) }
    var editHour by remember { mutableStateOf<Int?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val savedReminders = profile.optJSONObject("reminders")
    val labels = linkedMapOf("assignment" to "Assignments", "exam" to "Exams", "attendance" to "Attendance",
        "notice" to "Notices", "event" to "Events")
    var reminderState by remember(savedReminders?.toString()) {
        mutableStateOf(labels.keys.associateWith { savedReminders?.optBoolean(it, true) ?: true })
    }
    var geminiKey by remember { mutableStateOf("") }
    PageTitle("Settings")
    Section("Study preferences")
    Paper {
        EntryField("Attendance target (%)", target, { target = it }, KeyboardType.Number)
        EntryField("Weekly study goal (minutes)", minutes, { minutes = it }, KeyboardType.Number)
        EntryField("Study goal", goal, { goal = it }, multiline = true)
        EntryField("Time zone", timezone, { timezone = it })
        InkButton(onClick = { timezone = ZoneId.systemDefault().id }) { Text("Use device time zone") }
    }
    Section("Study availability") {
        InkButton(enabled = hours.size < 28, onClick = { editHour = -1 }) { Text("Add hours") }
    }
    Ledger {
        if (hours.isEmpty()) Quiet("Add study hours to generate a plan")
        hours.forEachIndexed { index, window ->
            if (index > 0) HorizontalDivider()
            val day = DayOfWeek.of(window.day).getDisplayName(TextStyle.FULL, LocalConfiguration.current.locales[0])
            LedgerRow(day, "${window.start}–${window.end}") { editHour = index }
        }
    }
    Section("In-app reminders")
    Ledger {
        labels.forEach { (kind, label) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f))
                Switch(checked = reminderState[kind] == true, onCheckedChange = { enabled -> reminderState = reminderState + (kind to enabled) },
                    modifier = Modifier.semantics { contentDescription = label }, colors = androidx.compose.material3.SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = StudyOrange,
                    ))
            }
        }
    }
    Section("Gemini API")
    Paper {
        Quiet(
            if (model.hasGeminiKey) "Personal Gemini API key saved as fallback on this device"
            else "Optional: add a personal Gemini API key as fallback when the shared server proxy is unavailable",
        )
        EntryField("Gemini API key", geminiKey, { geminiKey = it }, KeyboardType.Password)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OrangeButton(
                enabled = !model.busy && geminiKey.isNotBlank(),
                onClick = {
                    model.saveGeminiApiKey(geminiKey)
                    geminiKey = ""
                },
            ) { Text("Save Gemini key") }
            if (model.hasGeminiKey) {
                InkButton(enabled = !model.busy, onClick = {
                    geminiKey = ""
                    model.clearGeminiApiKey()
                }) { Text("Clear") }
            }
        }
    }
    (problem ?: model.error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    OrangeButton(enabled = !model.busy, onClick = {
        problem = when {
            target.toIntOrNull() !in 1..100 -> "Enter an attendance target from 1 to 100"
            minutes.toIntOrNull() !in 15..10080 -> "Enter a study goal from 15 to 10,080 minutes"
            runCatching { ZoneId.of(timezone.trim()) }.isFailure -> "Enter a valid time zone, such as Asia/Kolkata"
            goal.length > 500 -> "Use 500 characters or fewer for your study goal"
            else -> null
        }
        if (problem == null) {
            val blocks = JSONArray(hours.map { obj("weekday" to it.day, "start" to it.start, "end" to it.end) })
            val notificationSettings = JSONObject(reminderState)
            model.updateAccount("/settings", obj("attendanceTarget" to target.toInt(), "weeklyStudyGoal" to minutes.toInt(),
                "studyGoal" to goal, "timezone" to timezone.trim(), "availability" to blocks, "reminders" to notificationSettings)) {}
        }
    }) { Text("Save settings") }
    editHour?.let { index ->
        val slot = hours.getOrNull(index) ?: StudyHours(1, "17:00", "19:00")
        var day by remember(index) { mutableStateOf(slot.day.toString()) }
        var start by remember(index) { mutableStateOf(slot.start) }
        var end by remember(index) { mutableStateOf(slot.end) }
        var validation by remember(index) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editHour = null },
            title = { Text("Study hours") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EntryField("Day · 1 Monday to 7 Sunday", day, { day = it }, KeyboardType.Number)
                    EntryField("Starts · HH:mm", start, { start = it })
                    EntryField("Ends · HH:mm", end, { end = it })
                    validation?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (index >= 0) InkButton(onClick = {
                        hours = hours.filterIndexed { i, _ -> i != index }
                        editHour = null
                    }) { Text("Remove hours") }
                }
            },
            confirmButton = {
                OrangeButton(onClick = {
                    val weekday = day.toIntOrNull() ?: 0
                    val startTime = runCatching { LocalTime.parse(start) }.getOrNull()
                    val endTime = runCatching { LocalTime.parse(end) }.getOrNull()
                    val clock = Regex("[0-9]{2}:[0-9]{2}")
                    validation = when {
                        weekday !in 1..7 -> "Choose a day from 1 to 7"
                        startTime == null || endTime == null || !clock.matches(start) || !clock.matches(end) -> "Enter both times as HH:mm"
                        startTime >= endTime -> "End time must follow the start"
                        hours.withIndex().any { (i, old) -> i != index && old.day == weekday && old.start < end && start < old.end } -> "These hours overlap another study block"
                        else -> null
                    }
                    if (validation == null) {
                        val revised = StudyHours(weekday, start, end)
                        hours = hours.filterIndexed { i, _ -> i != index }.plus(revised).sortedWith(compareBy({ it.day }, { it.start }))
                        editHour = null
                    }
                }) { Text("Apply") }
            },
            dismissButton = { InkButton(onClick = { editHour = null }) { Text("Cancel") } },
        )
    }
}

private val noticeCategories = listOf("Academic", "Examinations", "Administration", "Events", "Clubs", "General")
private val clubCategories = listOf("Technology", "Arts", "Community", "Sports", "Academic", "Other")

@Composable
internal fun CampusPage(panel: Panel, data: JSONObject, profile: JSONObject, model: WorkspaceModel) {
    val key = when (panel) {
        Panel.Notices -> "notices"
        Panel.Clubs -> "clubs"
        else -> "events"
    }
    val endpoint = if (panel == Panel.Events) "/campus-events" else "/$key"
    val admin = profile.text("role").uppercase() == "ADMIN"
    val zone = profile.schoolZone()
    var selected by remember { mutableStateOf<JSONObject?>(null) }
    var editing by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val rows = data.rows(key)
    val row = selected?.let { selection -> rows.firstOrNull { it.text("id") == selection.text("id") } ?: selection }
    Section(panel.title) {
        if (admin) OrangeButton(enabled = !model.busy, onClick = { selected = null; model.clearError(); editing = true }) { Text("Add") }
    }
    Ledger {
        if (rows.isEmpty()) Quiet("No ${panel.title.lowercase()} yet")
        rows.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider()
            val title = if (panel == Panel.Clubs) item.text("name") else item.text("title")
            val description = when (panel) {
                Panel.Notices -> item.text("category") + if (item.optBoolean("read")) " · Read" else " · Unread"
                Panel.Clubs -> item.text("category") + if (item.optBoolean("interested")) " · Interested" else ""
                else -> localStamp(item.text("startsAt"), zone) + " · " + item.text("location")
            }
            LedgerRow(title, description) { selected = item; actionError = null }
        }
    }
    if (editing) {
        CampusEditor(panel, row, zone, data.rows("clubs"), model.busy, model.error,
            dismiss = { editing = false },
            save = { values -> model.saveCampus(endpoint, row?.text("id"), values) { editing = false; selected = null } },
            delete = row?.let { { model.saveCampus(endpoint, it.text("id"), null) { editing = false; selected = null } } },
        )
    } else if (row != null) {
        val url = runCatching { URI(row.text("url")) }.getOrNull()?.takeIf {
            it.scheme.equals("https", true) && it.host != null && it.userInfo == null
        }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(if (panel == Panel.Clubs) row.text("name") else row.text("title")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (panel == Panel.Events) Quiet(localStamp(row.text("startsAt"), zone) + " · " + row.text("location"))
                    Text(if (panel == Panel.Notices) row.text("body") else row.text("description"))
                    if (panel == Panel.Clubs) Quiet(row.text("contact"))
                    if (url != null) InkButton(onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.toASCIIString()))
                                .addCategory(Intent.CATEGORY_BROWSABLE))
                        } catch (_: ActivityNotFoundException) {
                            actionError = "A browser is needed to open this link"
                        } catch (_: SecurityException) {
                            actionError = "This link couldn't be opened"
                        }
                    }) { Text("Open website") }
                    if (panel == Panel.Clubs) InkButton(enabled = !model.busy, onClick = { model.clubInterest(row) }) {
                        Text(if (row.optBoolean("interested")) "Remove interest" else "Mark interested")
                    }
                    if (panel == Panel.Notices && !row.optBoolean("read")) InkButton(enabled = !model.busy, onClick = { model.noticeRead(row) }) {
                        Text("Mark as read")
                    }
                    if (admin) InkButton(onClick = { model.clearError(); editing = true }) { Text("Edit") }
                    (actionError ?: model.error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { OrangeButton(onClick = { selected = null }) { Text("Done") } },
        )
    }
}

@Composable
private fun CampusEditor(
    panel: Panel, row: JSONObject?, zone: ZoneId, clubs: List<JSONObject>,
    busy: Boolean, remoteError: String?, dismiss: () -> Unit, save: (JSONObject) -> Unit, delete: (() -> Unit)?,
) {
    val event = panel == Panel.Events
    val notice = panel == Panel.Notices
    val categories = if (notice) noticeCategories else clubCategories
    val titleKey = if (panel == Panel.Clubs) "name" else "title"
    val textKey = if (notice) "body" else "description"
    val timestampPattern = "uuuu-MM-dd HH:mm"
    var title by remember { mutableStateOf(row?.text(titleKey).orEmpty()) }
    var description by remember { mutableStateOf(row?.text(textKey).orEmpty()) }
    var category by remember { mutableStateOf(row?.text("category", categories.last()) ?: categories.last()) }
    var url by remember { mutableStateOf(row?.text("url").orEmpty()) }
    var contact by remember { mutableStateOf(row?.text("contact").orEmpty()) }
    var location by remember { mutableStateOf(row?.text("location").orEmpty()) }
    var start by remember { mutableStateOf(row?.let { localStamp(it.text("startsAt"), zone, timestampPattern) }.orEmpty()) }
    var end by remember { mutableStateOf(row?.let { localStamp(it.text("endsAt"), zone, timestampPattern) }.orEmpty()) }
    var club by remember { mutableStateOf(clubs.firstOrNull { it.text("id") == row?.text("clubId") }?.text("name").orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    fun timestamp(text: String): Instant? = runCatching {
        val local = LocalDateTime.parse(text, DateTimeFormatter.ofPattern(timestampPattern).withResolverStyle(java.time.format.ResolverStyle.STRICT))
        local.toInstant(zone.rules.getValidOffsets(local).single())
    }.getOrNull()
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(if (row == null) "New ${panel.title.lowercase().removeSuffix("s")}" else "Edit ${panel.title.lowercase().removeSuffix("s")}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EntryField(if (panel == Panel.Clubs) "Name" else "Title", title, { title = it })
                EntryField(if (notice) "Notice" else "Description", description, { description = it }, multiline = true)
                if (event) {
                    EntryField("Location", location, { location = it })
                    EntryField("Starts · YYYY-MM-DD HH:mm", start, { start = it })
                    EntryField("Ends · YYYY-MM-DD HH:mm", end, { end = it })
                    if (clubs.isNotEmpty()) EntryField("Club name (optional)", club, { club = it })
                } else {
                    EntryField("Category", category, { category = it })
                    Quiet(categories.joinToString(" · "))
                    EntryField("HTTPS link (optional)", url, { url = it }, KeyboardType.Uri)
                    if (!notice) EntryField("Contact", contact, { contact = it })
                }
                (error ?: remoteError)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (delete != null) InkButton(enabled = !busy, onClick = { confirmDelete = true }) { Text("Delete") }
            }
        },
        confirmButton = {
            OrangeButton(enabled = !busy, onClick = {
                val from = timestamp(start)
                val to = timestamp(end)
                val clubId = clubs.firstOrNull { it.text("name").equals(club.trim(), true) }?.text("id")
                val parsedUrl = runCatching { URI(url.trim()) }.getOrNull()
                error = when {
                    title.isBlank() -> "Enter a title"
                    !event && description.isBlank() -> "Enter a description"
                    event && location.isBlank() -> "Enter the location"
                    event && (from == null || to == null || !to.isAfter(from)) -> "Enter valid start and end times in the displayed format"
                    event && club.isNotBlank() && clubId == null -> "Use an existing club name"
                    !event && categories.none { it.equals(category.trim(), true) } -> "Choose one of the listed categories"
                    !event && url.isNotBlank() && (parsedUrl?.scheme?.equals("https", true) != true || parsedUrl.host == null || parsedUrl.userInfo != null) ->
                        "Enter a valid HTTPS link"
                    !event && !notice && contact.isBlank() -> "Enter the club contact"
                    else -> null
                }
                if (error == null) {
                    val values = obj(titleKey to title.trim(), textKey to description.trim())
                    if (event) {
                        values.put("location", location.trim()).put("startsAt", from.toString())
                            .put("endsAt", to.toString()).put("clubId", clubId ?: JSONObject.NULL)
                    } else {
                        values.put("category", categories.first { it.equals(category.trim(), true) })
                            .put("url", if (url.isBlank()) JSONObject.NULL else url.trim())
                        if (!notice) values.put("contact", contact.trim())
                    }
                    save(values)
                }
            }) { Text("Save") }
        },
        dismissButton = { InkButton(enabled = !busy, onClick = dismiss) { Text("Cancel") } },
    )
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this record?") }, text = { Quiet("It will be removed from the shared campus workspace") },
        confirmButton = { OrangeButton(onClick = { confirmDelete = false; delete?.invoke() }) { Text("Delete") } },
        dismissButton = { InkButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}
