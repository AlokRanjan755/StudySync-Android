package com.studysync.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
private fun <T> ChoiceMenu(
    label: String,
    current: String,
    choices: List<T>,
    labelFor: (T) -> String,
    enabled: Boolean,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Quiet(label)
        Box {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text(current, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                Icon(Icons.Outlined.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurface)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (choice in choices) {
                    DropdownMenuItem(text = { Text(labelFor(choice)) }, onClick = {
                        expanded = false
                        onSelect(choice)
                    })
                }
            }
        }
    }
}

@Composable
internal fun SemesterPicker(
    label: String,
    selected: Int?,
    options: Iterable<Int>,
    enabled: Boolean = true,
    choose: (Int) -> Unit,
) = ChoiceMenu(
    label, selected?.let { "Semester $it" } ?: "Choose a semester",
    options.toList(), { "Semester $it" }, enabled, choose,
)

@Composable
internal fun BranchPicker(
    selected: BranchChoice?,
    enabled: Boolean = true,
    choose: (BranchChoice) -> Unit,
) = ChoiceMenu(
    label = "Branch",
    current = selected?.label ?: "Choose a branch",
    choices = BranchChoice.entries,
    labelFor = BranchChoice::label,
    enabled = enabled,
    onSelect = choose,
)

@Composable
internal fun SyllabusPage(
    branch: SyllabusBranch?,
    semester: Int,
    chooseSemester: (Int) -> Unit,
    subjects: List<JSONObject>,
    busy: Boolean,
    add: (List<SyllabusCourse>) -> Unit,
    viewSubjects: () -> Unit,
) {
    if (branch == null) {
        PageTitle("Semester syllabus")
        Quiet("Choose CSE, ECE, or DSAI in More → Profile to view your branch syllabus.")
        InkButton(onClick = viewSubjects, enabled = !busy) { Text("View subjects") }
        return
    }
    val catalog = branch.catalog
    PageTitle("${branch.shortCode} syllabus", "IIIT-NR · B.Tech · Batch 2025 onward")
    SemesterPicker("Syllabus semester", semester, catalog.semesters, !busy, chooseSemester)
    InkButton(onClick = viewSubjects, enabled = !busy) { Text("View semester $semester subjects") }

    val required = catalog.required(semester)
    val electiveGroups = catalog.options(semester).groupBy { it.category }
    val registered = subjects.map(JSONObject::syllabusIdentity)
    val missingRequired = required.filter { it.findExisting(semester, registered) == null }

    Section("Required subjects")
    Ledger {
        Quiet("Add the ${branch.shortCode} Semester $semester subjects you want to track")
        if (missingRequired.isNotEmpty()) OrangeButton(onClick = { add(missingRequired) }, enabled = !busy) {
            Text(if (missingRequired.size == 1) "Add 1 required subject" else "Add ${missingRequired.size} required subjects")
        } else if (required.isNotEmpty()) {
            Quiet("All required subjects are already in your workspace")
        }
        required.forEach { course ->
            HorizontalDivider()
            SyllabusCourseRow(course, course.findExisting(semester, registered), semester, busy, add)
        }
    }

    catalog.note(semester)?.let { Quiet(it) }
    if (electiveGroups.isNotEmpty()) {
        Section("Elective choices")
        var selectedGroup by remember(branch, semester) { mutableStateOf(electiveGroups.keys.first()) }
        ChoiceMenu("Elective type", selectedGroup, electiveGroups.keys.toList(), { it }, !busy) { selectedGroup = it }
        Ledger {
            val selection = electiveGroups.getValue(selectedGroup)
            selection.forEachIndexed { index, course ->
                if (index > 0) HorizontalDivider()
                SyllabusCourseRow(course, course.findExisting(semester, registered), semester, busy, add)
            }
        }
    }

    Quiet("L–T–P–S means lecture, tutorial, practical, and scholarly engagement. Attendance uses your class log.")
}

@Composable
private fun SyllabusCourseRow(
    course: SyllabusCourse,
    existing: SyllabusSubjectIdentity?,
    semester: Int,
    busy: Boolean,
    add: (List<SyllabusCourse>) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(course.title, style = MaterialTheme.typography.titleMedium)
            val credits = if (course.credits == 1) "1 credit" else "${course.credits} credits"
            val details = listOfNotNull(course.code, credits, course.structure?.let { "L–T–P–S $it" })
            Quiet(details.joinToString(" · "))
        }
        if (existing != null) {
            val other = existing.semester
            Quiet(when {
                other != semester -> "Semester $other"
                existing.title != course.title && course.code == "HS-L-12-C" -> "Choice saved"
                else -> "Added"
            })
        } else {
            InkButton(enabled = !busy, onClick = { add(listOf(course)) },
                modifier = Modifier.semantics { contentDescription = "Add ${course.title}" }) {
                Text("Add")
            }
        }
    }
}
