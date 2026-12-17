package com.studysync.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import java.time.ZoneId
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val model = ViewModelProvider(this)[WorkspaceModel::class.java]
        setContent {
            SideEffect {
                val barStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(barStyle, barStyle)
            }
            StudyTheme {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    if (model.profile == null) SignIn(model) else StudyWorkspace(model)
                }
            }
        }
    }
}

@Composable
private fun SignIn(model: WorkspaceModel) {
    var register by rememberSaveable { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var course by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("") }
    var college by remember { mutableStateOf("") }
    var semester by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedBranch by rememberSaveable { mutableStateOf<BranchChoice?>(null) }
    var validation by remember { mutableStateOf<String?>(null) }
    var passwordWiggle by remember { mutableIntStateOf(0) }
    var confirmWiggle by remember { mutableIntStateOf(0) }
    var passwordWrong by remember { mutableStateOf(false) }
    var seenPasswordErrors by remember { mutableIntStateOf(model.passwordErrorCount) }
    LaunchedEffect(model.passwordErrorCount) {
        if (model.passwordErrorCount > seenPasswordErrors) {
            seenPasswordErrors = model.passwordErrorCount
            passwordWiggle++
            if (register) confirmWiggle++
            passwordWrong = true
        }
    }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 424.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.AutoStories, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text("StudySync", style = MaterialTheme.typography.titleMedium)
            }
            if (!register) NotebookMotion(Modifier.fillMaxWidth().height(144.dp))
            Text(if (register) "Create your account" else "Your studies, in order",
                style = MaterialTheme.typography.displayMedium, modifier = Modifier.semantics { heading() })
            Quiet(if (register) "Set up your student workspace" else "Track class attendance, coursework, and study time")
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (register) {
                val syllabusBranch = selectedBranch?.syllabusBranch
                EntryField("Full name", name, { name = it })
                EntryField("College", college, { college = it })
                BranchPicker(selectedBranch, !model.busy) { choice ->
                    selectedBranch = choice
                }
                if (syllabusBranch != null) {
                    val termLabel = semester?.let { "Semester $it " } ?: ""
                    Quiet("You can add your ${syllabusBranch.shortCode} ${termLabel}courses after creating your account")
                } else if (selectedBranch == BranchChoice.Other) {
                    EntryField("Course", course, { course = it })
                    EntryField("Branch", branch, { branch = it })
                }
                SemesterPicker(
                    "Semester",
                    semester,
                    1..8,
                    !model.busy,
                ) { semester = it }
            }
            EntryField("Email", email, { email = it }, KeyboardType.Email)
            EntryField(
                "Password",
                password,
                {
                    password = it
                    passwordWrong = false
                    validation = null
                },
                KeyboardType.Password,
                isError = passwordWrong,
                modifier = Modifier.offset(rememberWiggleOffset(passwordWiggle)),
            )
            if (register) EntryField(
                "Confirm password",
                confirmation,
                {
                    confirmation = it
                    passwordWrong = false
                    validation = null
                },
                KeyboardType.Password,
                isError = passwordWrong && (password != confirmation || validation != null || model.error != null),
                modifier = Modifier.offset(rememberWiggleOffset(confirmWiggle)),
            )
            (validation ?: model.error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OrangeButton(enabled = !model.busy, modifier = Modifier.fillMaxWidth(), onClick = {
                val syllabusBranch = selectedBranch?.syllabusBranch
                validation = when {
                    email.isBlank() || password.isBlank() -> "Enter your email and password"
                    register && selectedBranch == null -> "Choose your branch"
                    register && semester == null -> "Choose your current semester"
                    register && (name.isBlank() || college.isBlank() ||
                        (selectedBranch == BranchChoice.Other && (course.isBlank() || branch.isBlank()))) ->
                        "Complete your student profile"
                    register && password != confirmation -> "Passwords must match"
                    else -> null
                }
                if (validation != null) {
                    if (password.isBlank()) {
                        passwordWiggle++
                        passwordWrong = true
                    } else if (register && password != confirmation) {
                        passwordWiggle++
                        confirmWiggle++
                        passwordWrong = true
                    }
                }
                if (validation == null) model.authenticate(
                    register,
                    if (register) obj(
                        "fullName" to name,
                        "college" to college,
                        "course" to (syllabusBranch?.program ?: course),
                        "branch" to (syllabusBranch?.branchName ?: branch),
                        "semester" to semester,
                        "email" to email,
                        "password" to password,
                        "confirmPassword" to confirmation,
                        "timezone" to ZoneId.systemDefault().id,
                    ) else obj("email" to email, "password" to password),
                    openSyllabus = syllabusBranch != null,
                )
            }) { Text(if (register) "Create account" else "Sign in") }
            InkButton(enabled = !model.busy, onClick = {
                validation = null
                passwordWrong = false
                model.clearError()
                register = !register
                password = ""
                confirmation = ""
            }) { Text(if (register) "Back to sign in" else "Create an account") }
            if (!register) InkButton(enabled = !model.busy, onClick = model::openSample) { Text("Explore sample workspace") }
        }
    }
}

@Composable
internal fun EntryField(
    label: String, value: String, setValue: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text, multiline: Boolean = false,
    isError: Boolean = false, modifier: Modifier = Modifier,
) = OutlinedTextField(
    value = value, onValueChange = setValue, label = { Text(label) },
    isError = isError,
    modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
    singleLine = !multiline, minLines = if (multiline) 2 else 1,
    keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    visualTransformation = if (keyboard == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
)

internal enum class Area(val title: String, val icon: ImageVector) {
    Today("Today", Icons.Outlined.Today),
    Academics("Academics", Icons.Outlined.Book),
    Study("Study", Icons.Outlined.TrackChanges),
    More("More", Icons.Outlined.MoreHoriz),
}
private data class Editing(val kind: RecordKind, val row: JSONObject? = null, val semester: Int? = null)
private enum class GeminiImportTarget { StudyPlan, Exams, Timetable }

private class SelectDocumentContract : ActivityResultContract<Unit, android.net.Uri?>() {
    override fun createIntent(context: Context, input: Unit): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

    override fun parseResult(resultCode: Int, intent: Intent?): android.net.Uri? =
        if (resultCode == android.app.Activity.RESULT_OK) intent?.data else null
}

internal enum class Panel(val title: String) {
    Search("Search workspace"), Alerts("Notifications"), Profile("Profile"), Settings("Settings"), Syllabus("Semester syllabus"),
    Notices("Notices"), Clubs("Clubs"), Events("Campus events"),
}

@Composable
private fun StudyWorkspace(model: WorkspaceModel) {
    var area by rememberSaveable { mutableStateOf(Area.Today) }
    var academic by rememberSaveable { mutableStateOf(RecordKind.Subject) }
    var personal by rememberSaveable { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var editing by remember { mutableStateOf<Editing?>(null) }
    var generation by remember { mutableStateOf(false) }
    var editingGoal by remember { mutableStateOf<StudyGoal?>(null) }
    var addingGoal by remember { mutableStateOf(false) }
    var pendingImportTarget by rememberSaveable { mutableStateOf<GeminiImportTarget?>(null) }
    var pickerError by remember { mutableStateOf<String?>(null) }
    val snack = remember { SnackbarHostState() }
    val context = LocalContext.current
    val profile = model.profile ?: return
    val profileBranch = SyllabusBranch.fromProfile(profile)
    val profileSemester = profile.activeSemester()
    var semesterOverride by rememberSaveable(profileSemester) { mutableStateOf<Int?>(null) }
    val academicSemester = semesterOverride ?: profileSemester
    var syllabusSemester by rememberSaveable(profileBranch, profileSemester) {
        mutableIntStateOf(profileSemester.coerceIn(1..8))
    }
    val data = model.workspace
    val zone = profile.schoolZone()
    val subjects = data.rows("subjects")
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && model.studyPlan.goals.isNotEmpty()) {
            StudyReminderScheduler.scheduleReminders(context, model.studyPlan, zone)
        }
    }
    val ensureNotificationsIfNeeded = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !StudyReminderScheduler.hasNotificationPermission(context)
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val handlePickedUri: (android.net.Uri?) -> Unit = { uri ->
        val target = pendingImportTarget
        pendingImportTarget = null
        if (uri != null && target != null) {
            when (target) {
                GeminiImportTarget.StudyPlan -> {
                    ensureNotificationsIfNeeded()
                    model.importStudyPlanPdf(uri, zone)
                }
                GeminiImportTarget.Exams -> model.importExamsPdf(uri, zone, academicSemester)
                GeminiImportTarget.Timetable -> model.importTimetablePdf(uri, academicSemester)
            }
        }
    }
    val documentLauncher = rememberLauncherForActivityResult(SelectDocumentContract(), handlePickedUri)
    val fallbackContentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent(), handlePickedUri)
    val launchFilePicker: (GeminiImportTarget) -> Unit = { target ->
        pendingImportTarget = target
        pickerError = null
        try {
            documentLauncher.launch(Unit)
        } catch (_: ActivityNotFoundException) {
            try {
                fallbackContentLauncher.launch("*/*")
            } catch (_: ActivityNotFoundException) {
                pendingImportTarget = null
                pickerError = "No file picker app is available on this device to choose a PDF."
            }
        }
    }
    val startGeminiImport: (GeminiImportTarget) -> Unit = { target ->
        model.clearError()
        pickerError = null
        launchFilePicker(target)
    }
    val open: (RecordKind, JSONObject?) -> Unit = { kind, row ->
        model.clearError()
        val scope = academicSemester.takeIf {
            area == Area.Academics && panel == null && (kind == RecordKind.Subject || kind == RecordKind.Attendance)
        }
        editing = Editing(kind, row, scope)
    }
    val showPanel: (Panel) -> Unit = {
        model.clearError()
        panel = it
        if (it == Panel.Alerts) model.refreshNotifications()
    }
    val selectArea: (Area) -> Unit = {
        area = it
        panel = null
        model.clearError()
    }

    val showSyllabus: (Int) -> Unit = { semester ->
        syllabusSemester = semester.coerceIn(profileBranch?.catalog?.semesters ?: 1..8)
        showPanel(Panel.Syllabus)
    }
    LaunchedEffect(data != null, model.setupSyllabusSemester) {
        if (data != null) model.setupSyllabusSemester?.let { semester ->
            area = Area.Academics
            academic = RecordKind.Subject
            showSyllabus(semester)
            model.dismissSetupSyllabus()
        }
    }

    BackHandler(panel != null || area != Area.Today) {
        if (panel != null) panel = null else selectArea(Area.Today)
    }
    LaunchedEffect(model.message) {
        model.message?.let { snack.showSnackbar(it); model.clearMessage() }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).height(52.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (panel != null) {
                    IconButton(onClick = { panel = null }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                } else {
                    Icon(Icons.Outlined.AutoStories, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text(if (panel == null) "StudySync" else panel!!.title, Modifier.weight(1f).padding(start = 8.dp),
                    style = MaterialTheme.typography.titleMedium)
                if (panel == null) {
                    IconButton(onClick = { showPanel(Panel.Search) }, enabled = data != null) { Icon(Icons.Outlined.Search, "Search") }
                    IconButton(onClick = { showPanel(Panel.Alerts) }, enabled = data != null) { Icon(Icons.Outlined.Notifications, "Notifications") }
                }
                if (panel == null && !model.isSample) IconButton(enabled = !model.busy, onClick = model::retry) {
                    Icon(Icons.Outlined.Refresh, "Refresh")
                }
            }
        },
        bottomBar = {
            if (panel == null) NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                Area.entries.forEach { item ->
                    NavigationBarItem(
                        selected = item == area,
                        onClick = { selectArea(item) },
                        label = { Text(item.title) },
                        icon = { Icon(item.icon, null, Modifier.size(22.dp)) },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                }
            } else Spacer(Modifier.navigationBarsPadding())
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
            if (data == null) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Student workspace", style = MaterialTheme.typography.headlineLarge)
                    Quiet(model.error ?: "Loading your records")
                    if (!model.busy) {
                        OrangeButton(onClick = model::retry) { Text("Try again") }
                        InkButton(onClick = model::signOut) { Text("Sign out") }
                        if (model.error != null) InkButton(onClick = model::clearLocalSession) { Text("Clear sign-in on this device") }
                    }
                }
            } else {
                Crossfade(panel ?: area, animationSpec = tween(160), label = "Navigation") { destination ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().fillMaxHeight()
                            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (model.isSample && destination == Area.Today) Quiet("Offline sample · changes stay in this session")
                            if (editing == null && panel !in listOf(Panel.Profile, Panel.Settings) && (pickerError ?: model.error) != null) {
                                Text((pickerError ?: model.error).orEmpty(), color = MaterialTheme.colorScheme.error)
                            }
                            when (destination) {
                                Area.Today -> TodayPage(data, profile, open, {
                                    area = Area.Academics
                                    academic = it
                                    semesterOverride = null
                                }, { area = Area.Study; personal = false })
                                Area.Academics -> AcademicPage(academic, { academic = it }, data, profile, profileBranch, open,
                                    academicSemester, { semesterOverride = it }, { showSyllabus(academicSemester) },
                                    busy = model.busy,
                                    importExamsPdf = { startGeminiImport(GeminiImportTarget.Exams) },
                                    importTimetablePdf = { startGeminiImport(GeminiImportTarget.Timetable) })
                                Area.Study -> {
                                    val conflicts = model.timetableConflicts(zone)
                                    StudyPage(
                                        personal, { personal = it }, data, profile, model.busy, { generation = true }, open,
                                        studyPlan = model.studyPlan,
                                        conflicts = conflicts,
                                        showConflictPrompt = model.isUnresolvedConflict(conflicts),
                                        onOverrideTimetable = { model.overrideTimetableConflicts(zone) },
                                        onRemakeAroundTimetable = { model.remakeStudyPlanForTimetable(zone) },
                                        importPdf = { startGeminiImport(GeminiImportTarget.StudyPlan) },
                                        addGoal = { addingGoal = true; editingGoal = null },
                                        editGoal = { goal -> addingGoal = false; editingGoal = goal },
                                        remindNext = {
                                            ensureNotificationsIfNeeded()
                                            model.sendNextGoalReminder(zone)
                                        },
                                    )
                                }
                                Area.More -> MorePage(profile, model.isSample, model.busy, showPanel, model::signOut,
                                    if (model.error != null && !model.isSample) model::clearLocalSession else null)
                                Panel.Search -> SearchPage(data, zone, open)
                                Panel.Alerts -> AlertsPage(model.notifications, model.busy, model::markRead, model::refreshNotifications)
                                Panel.Profile -> ProfilePage(profile, model, showSyllabus)
                                Panel.Syllabus -> SyllabusPage(profileBranch, syllabusSemester, { syllabusSemester = it }, subjects, model.busy,
                                    add = { model.addSyllabusSubjects(syllabusSemester, it) },
                                    viewSubjects = {
                                        semesterOverride = syllabusSemester
                                        academic = RecordKind.Subject
                                        selectArea(Area.Academics)
                                    })
                                Panel.Settings -> SettingsPage(profile, model)
                                Panel.Notices, Panel.Clubs, Panel.Events ->
                                    CampusPage(destination as Panel, data, profile, model)
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { item ->
        val editorSubjects = if (item.kind == RecordKind.Attendance && item.semester != null)
            subjects.filter { it.optInt("semester") == item.semester } else subjects
        EditRecord(item.kind, item.row, editorSubjects, zone, model.busy, model.error,
            onDismiss = { editing = null; model.clearError() },
            onSave = { values -> model.save(item.kind, item.row, values, false) { editing = null } },
            onDelete = item.row?.let { record -> { model.delete(item.kind, record) { editing = null } } },
            defaultSemester = item.semester ?: profileSemester,
            onSaveWithOverlap = { values -> model.save(item.kind, item.row, values, true) { editing = null } },
        )
    }
    if (generation) GenerateDialog(
        onDismiss = { generation = false },
        onGenerate = { days -> generation = false; model.generate(days) },
    )
    if (addingGoal || editingGoal != null) {
        EditGoalDialog(
            initial = editingGoal,
            zone = zone,
            onDismiss = { addingGoal = false; editingGoal = null },
            onSave = { revised ->
                ensureNotificationsIfNeeded()
                model.saveStudyGoal(revised, zone)
                addingGoal = false
                editingGoal = null
            },
            onDelete = editingGoal?.let { existing ->
                {
                    model.deleteStudyGoal(existing.id, zone)
                    editingGoal = null
                }
            },
        )
    }
}
