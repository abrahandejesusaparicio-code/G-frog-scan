package com.gfrog.scan

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CourseRow(val course: Course, val auto: Boolean, val shown: Boolean)
data class Homework(val a: Assignment, val course: Course, val status: SubmissionStatus?)

enum class SendPhase(val label: String) {
    COPYING("Keeping the file already there…"),
    UPLOADING("Uploading your PDF…"),
    SAVING("Attaching it to the assignment…"),
    SUBMITTING("Turning it in…"),
    CHECKING("Checking with Moodle…"),
}

sealed interface SendState {
    data class Working(val phase: SendPhase, val progress: Float) : SendState
    data class Done(val turnedIn: Boolean, val fileName: String) : SendState
    data class Failed(val message: String) : SendState
}

/** Moodle connection, this term's subjects, pending homework and the send flow. */
class MoodleModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Context get() = getApplication()

    var api by mutableStateOf(Moodle.restore(app)); private set
    var userName by mutableStateOf(app.getSharedPreferences("moodle_profile", 0).getString("name", null)); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var courses by mutableStateOf<List<CourseRow>>(emptyList()); private set
    var homework by mutableStateOf<List<Homework>>(emptyList()); private set
    var send by mutableStateOf<SendState?>(null)

    private var site: SiteInfo? = null
    private var all: List<Assignment> = emptyList()
    private val statuses = HashMap<Int, SubmissionStatus?>()
    private var loaded = false

    val connected get() = api != null
    fun savedLogin() = TokenVault.savedLogin(ctx)

    private fun now() = System.currentTimeMillis() / 1000

    /** Runs [block]; if the session ran out, logs in again with the saved details and retries once. */
    private suspend fun <T> withSession(block: suspend (MoodleApi) -> T): T {
        val a = api ?: throw MoodleException("Not logged in", sessionExpired = true)
        return try {
            block(a)
        } catch (e: MoodleException) {
            if (!e.sessionExpired) throw e
            val fresh = Moodle.relogin(ctx)
            if (fresh == null) { api = null; throw e }
            api = fresh
            block(fresh)
        }
    }

    suspend fun login(user: String, password: String, remember: Boolean) {
        api = Moodle.login(ctx, user, password, remember)
        loaded = false
        refresh()
    }

    fun logout(forget: Boolean) {
        Moodle.logout(ctx, forget)
        api = null
        loaded = false
        if (forget) ctx.getSharedPreferences("moodle_profile", 0).edit().clear().apply()
        userName = if (forget) null else userName
        courses = emptyList(); homework = emptyList(); statuses.clear(); all = emptyList()
    }

    fun ensureLoaded() { if (connected && !loaded && !loading) refresh() }

    fun refresh() = viewModelScope.launch {
        if (api == null) {
            // the session is gone but the details are saved: get back in quietly
            api = Moodle.relogin(ctx) ?: return@launch
        }
        loading = true
        error = null
        try {
            val si = withSession { it.siteInfo() }
            site = si
            userName = si.fullName
            ctx.getSharedPreferences("moodle_profile", 0).edit().putString("name", si.fullName).apply()
            val cs = withSession { it.courses(si.userId) }
            val inProgress = withSession { it.inProgress() }
            all = withSession { it.assignments(cs.map { c -> c.id }) }
            val now = now()
            val busy = ActiveCourses.busyCourses(all, now)
            courses = cs.map { c ->
                val auto = ActiveCourses.auto(c, now, inProgress, busy)
                CourseRow(c, auto, ActiveCourses.override(ctx, c.id) ?: auto)
            }.sortedWith(compareByDescending<CourseRow> { it.shown }.thenBy { it.course.name })
            statuses.clear()
            rebuild()
            loaded = true
        } catch (e: Exception) {
            error = e.message ?: "Something went wrong"
        } finally {
            loading = false
        }
    }

    /** Assignments of the shown subjects that can still take a submission, with their status. */
    private suspend fun rebuild() {
        val now = now()
        val shown = courses.filter { it.shown }.associate { it.course.id to it.course }
        val candidates = all.filter { a ->
            a.courseId in shown &&
                (a.acceptsFiles || a.acceptsText) &&
                a.opens <= now &&
                (a.cutoff == 0L || a.cutoff > now) &&
                (a.due == 0L || a.due > now - 30 * 86_400)
        }
        val missing = candidates.filter { it.id !in statuses }
        if (missing.isNotEmpty()) statuses += withSession { loadStatuses(it, missing) }
        homework = candidates.map { Homework(it, shown.getValue(it.courseId), statuses[it.id]) }
            .sortedWith(compareBy<Homework> { if (it.a.due == 0L) Long.MAX_VALUE else it.a.due })
    }

    fun setShown(row: CourseRow, shown: Boolean) {
        ActiveCourses.setOverride(ctx, row.course.id, if (shown == row.auto) null else shown)
        courses = courses.map { if (it.course.id == row.course.id) it.copy(shown = shown) else it }
        viewModelScope.launch {
            runCatching { rebuild() }.onFailure { error = it.message }
        }
    }

    fun sendPdf(doc: ScanDoc, hw: Homework, keepOld: Boolean, turnIn: Boolean, acceptStatement: Boolean) = viewModelScope.launch {
        val a = hw.a
        try {
            val limit = a.maxBytes.takeIf { it > 0 } ?: site?.maxUpload?.takeIf { it > 0 }
            if (limit != null && doc.sizeBytes > limit)
                throw MoodleException("The PDF is ${Formatter.formatShortFileSize(ctx, doc.sizeBytes)}, but this assignment takes at most ${Formatter.formatShortFileSize(ctx, limit)}.")
            a.pdfProblem()?.let { throw MoodleException(it) }

            val before = withSession { it.status(a.id) }
            if (!before.canEdit || before.locked) throw MoodleException("Moodle isn't accepting changes to this assignment anymore.")
            val old = if (keepOld) before.files else emptyList()
            if (a.maxFiles > 0 && old.size + 1 > a.maxFiles)
                throw MoodleException("This assignment takes ${a.maxFiles} file${if (a.maxFiles == 1) "" else "s"}. Choose “Replace” instead.")

            var name = "${doc.name}.pdf"
            var n = 2
            while (old.any { it.name.equals(name, true) }) name = "${doc.name} (${n++}).pdf"

            var item = 0L
            for ((i, f) in old.withIndex()) {
                send = SendState.Working(SendPhase.COPYING, i.toFloat() / old.size)
                val bytes = withSession { it.download(f.url) }
                item = withSession { it.upload(f.name, bytes.size.toLong(), { ByteArrayInputStream(bytes) }, item) {} }
            }
            send = SendState.Working(SendPhase.UPLOADING, 0f)
            item = withSession { it.uploadFile(doc.file, name, item) { p -> send = SendState.Working(SendPhase.UPLOADING, p) } }

            send = SendState.Working(SendPhase.SAVING, 1f)
            withSession { it.saveSubmission(a.id, item) }
            if (turnIn && a.drafts) {
                send = SendState.Working(SendPhase.SUBMITTING, 1f)
                withSession { it.submitForGrading(a.id, acceptStatement) }
            }

            send = SendState.Working(SendPhase.CHECKING, 1f)
            val after = withSession { it.status(a.id) }
            statuses[a.id] = after
            homework = homework.map { if (it.a.id == a.id) it.copy(status = after) else it }
            if (after.files.none { it.name == name })
                throw MoodleException("Moodle didn't list the file afterwards. Open the assignment to check.")
            SentLog.record(ctx, doc.file.name, hw, after.submitted)
            send = SendState.Done(turnedIn = after.submitted, fileName = name)
        } catch (e: Exception) {
            send = SendState.Failed(e.message ?: "Something went wrong")
        }
    }
}

/** Remembers which assignment each scan was sent to, for the badge on the home list. */
object SentLog {
    private const val PREFS = "moodle_sent"
    fun record(context: Context, fileName: String, hw: Homework, turnedIn: Boolean) {
        context.getSharedPreferences(PREFS, 0).edit()
            .putString(fileName, (if (turnedIn) "✓ " else "Draft · ") + hw.a.name)
            .apply()
    }
    fun label(context: Context, fileName: String): String? = context.getSharedPreferences(PREFS, 0).getString(fileName, null)
    fun forget(context: Context, fileName: String) = context.getSharedPreferences(PREFS, 0).edit().remove(fileName).apply()
    fun rename(context: Context, from: String, to: String) {
        val v = label(context, from) ?: return
        context.getSharedPreferences(PREFS, 0).edit().remove(from).putString(to, v).apply()
    }
}

private fun normalize(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}"), "")
    .split(Regex("[^a-z0-9]+"))
    .filter { it.length >= 2 || it.all(Char::isDigit) }
    .map { w -> w.toIntOrNull()?.toString() ?: w }
    .toSet()

/** The assignment whose name best matches the scan's name, if any matches well. */
private fun suggestion(docName: String?, list: List<Homework>): Int? {
    if (docName == null || docName.startsWith("Scan ")) return null
    val words = normalize(docName)
    val nums = words.filter { w -> w.all(Char::isDigit) }
    return list.mapNotNull { h ->
        val name = normalize(h.a.name)
        // "Taller 01" must not point at "Taller 00": numbers in the scan's name have to match
        if (nums.isNotEmpty() && nums.none { it in name }) return@mapNotNull null
        val w = name + normalize(h.course.name)
        h.a.id to words.sumOf { x -> if (x in w) (if (x.all(Char::isDigit)) 2 else 1) as Int else 0 }
    }.filter { it.second >= 2 }.maxByOrNull { it.second }?.first
}

private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

fun dueText(due: Long): Pair<String, Boolean> {
    if (due == 0L) return "No due date" to false
    val zone = ZoneId.systemDefault()
    val at = Instant.ofEpochSecond(due).atZone(zone)
    val now = System.currentTimeMillis() / 1000
    if (due < now) {
        val d = (now - due) / 86_400
        val h = (now - due) / 3_600
        return (if (d >= 1) "Overdue by $d day${if (d == 1L) "" else "s"}" else "Overdue by $h h") to true
    }
    val today = LocalDate.now(zone)
    val day = when (at.toLocalDate()) {
        today -> "today"
        today.plusDays(1) -> "tomorrow"
        else -> at.format(dayFmt)
    }
    return "Due $day, ${at.format(timeFmt)}" to false
}

private fun openLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No browser installed", Toast.LENGTH_SHORT).show()
    }
}

/**
 * Pick the homework a scan goes to and send it. With [doc] == null it only lists homework
 * (tapping one opens it in Moodle) and lets you manage subjects.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoodleScreen(
    model: MoodleModel,
    doc: ScanDoc?,
    onBack: () -> Unit,
    onSent: () -> Unit,
    startWithSubjects: Boolean = false,
    onSubjectsShown: () -> Unit = {},
    navigationIcon: (@Composable () -> Unit)? = null,
    bottomBar: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    var picking by remember { mutableStateOf<Homework?>(null) }
    var subjects by remember { mutableStateOf(false) }
    LaunchedEffect(startWithSubjects, model.connected) {
        if (startWithSubjects) { if (model.connected) subjects = true; onSubjectsShown() }
    }
    var loginOpen by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showDone by remember { mutableStateOf(false) }

    LaunchedEffect(model.connected) { model.ensureLoaded() }
    val busySending = model.send is SendState.Working
    BackHandler(enabled = picking == null && !subjects && !loginOpen, onBack = onBack)

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = navigationIcon ?: { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                    title = {
                        Column {
                            Text(if (doc != null) "Send to Moodle" else "Homework", fontWeight = FontWeight.Bold)
                            model.userName?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    },
                    actions = {
                        if (model.connected) {
                            IconButton(onClick = { subjects = true }) { Icon(Icons.Rounded.Tune, "My subjects") }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem({ Text("Refresh") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) }, onClick = { menu = false; model.refresh() })
                                    DropdownMenuItem({ Text("Log out") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, null) }, onClick = { menu = false; model.logout(forget = false); loginOpen = true })
                                    DropdownMenuItem({ Text("Log out and forget me") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, null) }, onClick = { menu = false; model.logout(forget = true) })
                                }
                            }
                        }
                    },
                )
            },
            bottomBar = bottomBar,
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                if (doc != null) DocHeader(doc)
                when {
                    !model.connected -> NotConnected(onLogin = { loginOpen = true })
                    model.loading && model.homework.isEmpty() -> Centered { FrogBuddy(FrogMood.PROCESSING, "Looking through your subjects for homework…") }
                    model.error != null && model.homework.isEmpty() -> Centered {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            FrogBuddy(FrogMood.ERROR, "I couldn't get through to Moodle.\n${model.error}")
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = { model.refresh() }) { Text("Try again") }
                        }
                    }
                    else -> HomeworkList(
                        model = model,
                        docName = doc?.name,
                        onPick = { hw ->
                            if (doc == null) openLink(context, hw.a.link) else { model.send = null; picking = hw }
                        },
                        onSubjects = { subjects = true },
                    )
                }
            }
        }

        BottomPanel(visible = loginOpen, onDismiss = { loginOpen = false }) {
            LoginPanel(model, onDone = { loginOpen = false })
        }

        BottomPanel(visible = subjects, onDismiss = { subjects = false }) {
            SubjectsPanel(model)
        }

        BottomPanel(visible = picking != null, onDismiss = { if (!busySending) { picking = null; if (showDone) onSent() } }) {
            val hw = picking
            if (hw != null && doc != null) SendPanel(
                model = model,
                doc = doc,
                hw = hw,
                onFinished = { showDone = true },
                onClose = { picking = null; model.send = null; if (showDone) onSent() },
            )
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun DocHeader(doc: ScanDoc) {
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.PictureAsPdf, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(doc.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(
                    "${doc.pageCount} page${if (doc.pageCount == 1) "" else "s"} · ${Formatter.formatShortFileSize(context, doc.sizeBytes)} · Pick where it goes",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun NotConnected(onLogin: () -> Unit) {
    Centered {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FrogBuddy(FrogMood.IDLE, "Log in with your ULatina account and I'll find your homework.")
            Spacer(Modifier.height(20.dp))
            val i = remember { MutableInteractionSource() }
            Button(onClick = onLogin, interactionSource = i, modifier = Modifier.height(52.dp).bouncy(i)) {
                Icon(Icons.Outlined.School, null)
                Spacer(Modifier.width(8.dp))
                Text("Connect Moodle", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LoginPanel(model: MoodleModel, onDone: () -> Unit) {
    val saved = remember { model.savedLogin() }
    var user by remember { mutableStateOf(saved?.first.orEmpty()) }
    var pass by remember { mutableStateOf(saved?.second.orEmpty()) }
    var remember by remember { mutableStateOf(true) }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    fun go() {
        if (user.isBlank() || pass.isEmpty() || busy) return
        keyboard?.hide()
        busy = true; error = null
        scope.launch {
            try { model.login(user, pass, remember); onDone() } catch (e: Exception) { error = e.message } finally { busy = false }
        }
    }

    FrogBuddy(
        when { busy -> FrogMood.PROCESSING; error != null -> FrogMood.ERROR; else -> FrogMood.IDLE },
        when {
            busy -> "Knocking on Moodle's door…"
            error != null -> "Hmm, that didn't work. $error"
            saved != null -> "Your details are saved. Just tap Log in."
            else -> "Use your ULatina ID and password. I'll remember them so you don't have to type them again."
        },
        size = 64.dp,
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = user, onValueChange = { user = it }, label = { Text("ULatina ID") }, singleLine = true, enabled = !busy,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = pass, onValueChange = { pass = it }, label = { Text("Password") }, singleLine = true, enabled = !busy,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) "Hide" else "Show") }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { go() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { remember = !remember }) {
        Checkbox(remember, onCheckedChange = { remember = it })
        Column {
            Text("Remember me")
            Text(
                "Stays logged in and signs back in by itself. Saved encrypted, only on this phone.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    val i = remember { MutableInteractionSource() }
    Button(
        onClick = ::go, enabled = !busy && user.isNotBlank() && pass.isNotEmpty(), interactionSource = i,
        modifier = Modifier.fillMaxWidth().height(52.dp).bouncy(i),
    ) { Text(if (busy) "Logging in…" else "Log in", fontWeight = FontWeight.Bold) }
}

@Composable
private fun SubjectsPanel(model: MoodleModel) {
    Text("My subjects", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Text(
        "G-frog guesses this term's subjects from Moodle. Turn off any that don't belong, or turn on one it missed.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(10.dp))
    Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
        model.courses.forEach { row ->
            Row(
                Modifier.fillMaxWidth().clickable { model.setShown(row, !row.shown) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(row.course.name, fontWeight = if (row.shown) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            row.shown == row.auto && row.auto -> "This term"
                            row.shown == row.auto -> "Looks old or inactive"
                            row.shown -> "Added by you"
                            else -> "Hidden by you"
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(row.shown, onCheckedChange = { model.setShown(row, it) })
            }
        }
    }
}

@Composable
private fun HomeworkList(model: MoodleModel, docName: String?, onPick: (Homework) -> Unit, onSubjects: () -> Unit) {
    val pending = model.homework.filter { it.status?.submitted != true }
    val done = model.homework.filter { it.status?.submitted == true }
    val suggested = remember(model.homework, docName) { suggestion(docName, pending) }
    var showDone by remember { mutableStateOf(false) }
    val shownCount = model.courses.count { it.shown }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "subjects") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$shownCount subject${if (shownCount == 1) "" else "s"} this term",
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onSubjects) { Text("Edit subjects") }
            }
        }
        if (model.loading) item(key = "loading") {
            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (pending.isEmpty() && !model.loading) item(key = "empty") {
            Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                FrogBuddy(FrogMood.SUCCESS, "Nothing pending. You're all caught up!")
            }
        }
        itemsIndexed(pending, key = { _, h -> h.a.id }) { i, h ->
            HomeworkCard(i, h, suggested = h.a.id == suggested, uploading = docName != null, onClick = { onPick(h) }, modifier = Modifier.animateItem())
        }
        if (done.isNotEmpty()) {
            item(key = "done-header") {
                Row(
                    Modifier.fillMaxWidth().clickable { showDone = !showDone }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Already turned in (${done.size})", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Icon(if (showDone) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                }
            }
            if (showDone) itemsIndexed(done, key = { _, h -> "d${h.a.id}" }) { i, h ->
                HomeworkCard(i, h, suggested = false, uploading = docName != null, onClick = { onPick(h) }, modifier = Modifier.animateItem())
            }
        }
    }
}

@Composable
private fun HomeworkCard(index: Int, h: Homework, suggested: Boolean, uploading: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index.coerceAtMost(10) * 45L)
        appear.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow))
    }
    val interaction = remember { MutableInteractionSource() }
    val (due, tone) = cardDateLine(h)
    val problem = h.a.pdfProblem()
    Surface(
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 2.dp,
        border = if (suggested) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier
            .graphicsLayer { alpha = appear.value; translationY = (1f - appear.value) * 50f }
            .bouncy(interaction)
            .fillMaxWidth()
            .clickable(interaction, indication = null, onClick = onClick),
    ) {
        Column(Modifier.padding(14.dp)) {
            if (suggested) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Looks like this one", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
            }
            Text(h.course.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(h.a.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    due, style = MaterialTheme.typography.bodySmall,
                    color = toneColor(tone),
                    fontWeight = if (tone == Tone.PLAIN) FontWeight.Normal else FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(h.status)
            }
            if (uploading && problem != null) {
                Spacer(Modifier.height(4.dp))
                Text(problem, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

enum class Tone { PLAIN, GOOD, WARN, BAD }

@Composable
fun toneColor(t: Tone): Color = when (t) {
    Tone.BAD -> MaterialTheme.colorScheme.error
    Tone.GOOD -> FrogGreen
    Tone.WARN -> Color(0xFFEF6C00)
    Tone.PLAIN -> MaterialTheme.colorScheme.onSurfaceVariant
}

private val shortDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())

/**
 * The date line of a homework card. Turned-in work says when and whether it was on time;
 * only work Moodle says is still missing can show "Overdue" in red.
 */
fun cardDateLine(h: Homework): Pair<String, Tone> {
    val s = h.status
    val due = s?.extensionDue?.takeIf { it > 0 } ?: h.a.due
    if (s?.submitted == true) {
        val at = s.submittedAt
        if (at <= 0) return "Turned in" to Tone.GOOD
        val day = Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).format(shortDay)
        return when {
            due == 0L || at <= due -> "Turned in $day · on time" to Tone.GOOD
            else -> "Turned in $day · late" to Tone.WARN
        }
    }
    val (text, overdue) = dueText(due)
    return when {
        s == null -> text to Tone.PLAIN // status unknown: don't claim it's overdue
        overdue -> text to Tone.BAD
        else -> text to Tone.PLAIN
    }
}

@Composable
private fun StatusChip(s: SubmissionStatus?) {
    val (label, color) = when {
        s == null -> "Couldn't check" to MaterialTheme.colorScheme.outline
        s.submitted -> "Turned in" to FrogGreen
        s.status == "draft" -> "Draft" to Color(0xFFEF6C00)
        s.status == "reopened" -> "Reopened" to Color(0xFFEF6C00)
        else -> "Not sent" to MaterialTheme.colorScheme.outline
    }
    Surface(color = color.copy(alpha = 0.14f), shape = RoundedCornerShape(50)) {
        Text(label, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
    }
}

@Composable
private fun SendPanel(model: MoodleModel, doc: ScanDoc, hw: Homework, onFinished: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val a = hw.a
    val old = hw.status?.files.orEmpty()
    val roomForMore = a.maxFiles == 0 || old.size < a.maxFiles
    var keepOld by remember(hw) { mutableStateOf(old.isNotEmpty() && roomForMore) }
    var turnIn by remember(hw) { mutableStateOf(true) }
    var accepted by remember(hw) { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val state = model.send

    LaunchedEffect(state is SendState.Done) {
        if (state is SendState.Done) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onFinished() }
    }

    AnimatedContent(
        targetState = when (state) { null -> 0; is SendState.Working -> 1; is SendState.Done -> 2; is SendState.Failed -> 3 },
        transitionSpec = { (fadeIn() togetherWith fadeOut()) },
        label = "send",
    ) { step ->
        Column(Modifier.fillMaxWidth()) {
            when (step) {
                0 -> {
                    Text(hw.course.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(a.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(dueText(a.due).first, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.PictureAsPdf, null, tint = Color(0xFFE53935))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${doc.name}.pdf · ${doc.pageCount} page${if (doc.pageCount == 1) "" else "s"} · ${Formatter.formatShortFileSize(context, doc.sizeBytes)}",
                            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val limits = buildList {
                        if (a.maxBytes > 0) add("max ${Formatter.formatShortFileSize(context, a.maxBytes)}")
                        if (a.maxFiles > 0) add("up to ${a.maxFiles} file${if (a.maxFiles == 1) "" else "s"}")
                        if (a.fileTypes.isNotBlank()) add(a.fileTypes)
                    }
                    if (limits.isNotEmpty()) Text("Moodle takes: " + limits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    a.pdfProblem()?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

                    if (old.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Already in Moodle: " + old.joinToString { it.name }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        if (roomForMore) Row(Modifier.fillMaxWidth().clickable { keepOld = true }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(keepOld, { keepOld = true }); Text("Keep it and add this PDF")
                        }
                        Row(Modifier.fillMaxWidth().clickable { keepOld = false }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(!keepOld, { keepOld = false }); Text("Replace it with this PDF")
                        }
                    }
                    if (a.drafts) {
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth().clickable { turnIn = !turnIn }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Turn it in for grading", fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (turnIn) "Your teacher sees it as submitted. You may not be able to change it after."
                                    else "Saved as a draft. You can still change it, but it isn't turned in yet.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(turnIn, { turnIn = it })
                        }
                    }
                    if (!a.drafts) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (hw.status?.canEdit != false) "Sending turns it in right away. You can still replace the file until the due date."
                            else "Sending turns it in right away.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val needsStatement = a.statement != null && (turnIn || !a.drafts)
                    if (needsStatement) {
                        Row(Modifier.fillMaxWidth().clickable { accepted = !accepted }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(accepted, { accepted = it })
                            Text(a.statement.orEmpty(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    val i = remember { MutableInteractionSource() }
                    Button(
                        onClick = { model.sendPdf(doc, hw, keepOld, turnIn, accepted) },
                        enabled = a.pdfProblem() == null && (!needsStatement || accepted),
                        interactionSource = i,
                        modifier = Modifier.fillMaxWidth().height(54.dp).bouncy(i),
                    ) { Text(if (a.drafts && !turnIn) "Save as draft" else "Send to Moodle", fontWeight = FontWeight.Bold) }
                    TextButton(onClick = { openLink(context, a.link) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Open in Moodle")
                    }
                }
                1 -> {
                    val w = state as? SendState.Working
                    Spacer(Modifier.height(8.dp))
                    Text(w?.phase?.label ?: "", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    FrogProgress(if (w?.phase == SendPhase.UPLOADING) w.progress * 0.8f else if (w?.phase == SendPhase.COPYING) 0.05f else 0.9f)
                    Spacer(Modifier.height(20.dp))
                }
                2 -> {
                    val d = state as? SendState.Done
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Frog(FrogMood.SUCCESS, 110.dp, Modifier.padding(top = 24.dp)) }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (d?.turnedIn == true) "Turned in!" else "Draft saved",
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                    Text(
                        if (d?.turnedIn == true) "Moodle confirms ${d.fileName} is submitted for “${a.name}”."
                        else "${d?.fileName} is in “${a.name}”, but it isn't turned in yet. Open Moodle to submit it.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = { openLink(context, a.link) }, modifier = Modifier.weight(1f).height(50.dp)) { Text("Open in Moodle") }
                        Button(onClick = onClose, modifier = Modifier.weight(1f).height(50.dp)) { Text("Done", fontWeight = FontWeight.Bold) }
                    }
                }
                else -> {
                    val f = state as? SendState.Failed
                    FrogBuddy(FrogMood.ERROR, f?.message ?: "Something went wrong.")
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = { openLink(context, a.link) }, modifier = Modifier.weight(1f).height(50.dp)) { Text("Open in Moodle") }
                        Button(onClick = { model.send = null }, modifier = Modifier.weight(1f).height(50.dp)) { Text("Try again", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}
