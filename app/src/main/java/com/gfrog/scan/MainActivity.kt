package com.gfrog.scan

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OpenCVLoader.initLocal()
        PDFBoxResourceLoader.init(applicationContext)
        enableEdgeToEdge()
        val store = ScanStore(applicationContext)
        setContent { FrogTheme { App(store) } }
    }
}

private enum class Screen(val depth: Int) { HOME(0), CAMERA(1), REVIEW(2), EDIT(3), MOODLE(4) }

@Composable
private fun App(store: ScanStore) {
    val context = LocalContext.current
    val session: ScanSession = viewModel()
    val moodle: MoodleModel = viewModel()
    var moodleDoc by rememberSaveable { mutableStateOf<String?>(null) }
    var moodleSubjects by remember { mutableStateOf(false) }
    var homeTab by rememberSaveable { mutableStateOf(HomeTab.HOME) }
    val scope = rememberCoroutineScope()

    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var editing by rememberSaveable { mutableLongStateOf(-1L) }
    var docs by remember { mutableStateOf<List<ScanDoc>?>(null) }
    var saveProgress by remember { mutableStateOf<Float?>(null) }
    var celebrate by remember { mutableStateOf<String?>(null) }
    var confirmLeaveCamera by remember { mutableStateOf(false) }

    // If Android restarted the app mid-scan the pages are gone; don't show an empty review.
    LaunchedEffect(Unit) { if (screen != Screen.HOME && screen != Screen.CAMERA && session.isEmpty) screen = Screen.HOME }

    fun refresh() = scope.launch { docs = withContext(Dispatchers.IO) { store.list() } }
    LaunchedEffect(Unit) { refresh() }

    fun openMoodle(doc: ScanDoc?) {
        if (doc == null) { homeTab = HomeTab.HOMEWORK; screen = Screen.HOME; return }
        moodleDoc = doc.file.path
        moodleSubjects = false
        moodle.send = null
        screen = Screen.MOODLE
    }

    fun save(name: String, format: SaveAs, toMoodle: Boolean = false) = scope.launch {
        val pages = session.pages.toList()
        val total = pages.size
        val target = session.appendTo?.let { path -> docs?.firstOrNull { it.file.path == path } ?: ScanDoc(File(path), 0) }
        saveProgress = 0f
        var saved: File? = null
        try {
            val msg = withContext(Dispatchers.Default) {
                val step: (Int) -> Unit = { saveProgress = it.toFloat() / total }
                when {
                    target != null -> { store.appendPages(target, pages, step); "Added $total page${if (total == 1) "" else "s"}" }
                    format == SaveAs.PDF -> { saved = store.savePdf(pages, name, step); "PDF saved" }
                    else -> {
                        val fmt = if (format == SaveAs.JPG) ImageFormat.JPG else ImageFormat.PNG
                        store.saveImages(pages, name, fmt, step)
                        "$total ${fmt.ext.uppercase()} saved to gallery"
                    }
                }
            }
            session.clear()
            val file = saved
            if (toMoodle && file != null) {
                docs = withContext(Dispatchers.IO) { store.list() }
                openMoodle(docs?.firstOrNull { it.file.path == file.path } ?: ScanDoc(file, total))
                Toast.makeText(context, "PDF saved. Now pick the homework.", Toast.LENGTH_SHORT).show()
            } else {
                screen = Screen.HOME
                refresh()
                celebrate = msg
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Couldn't save: ${e.message}", Toast.LENGTH_LONG).show()
        } finally {
            saveProgress = null
        }
    }

    fun leaveCamera() {
        if (session.isEmpty) { session.clear(); screen = Screen.HOME } else confirmLeaveCamera = true
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                val forward = targetState.depth > initialState.depth
                val dur = 320
                if (forward) {
                    (slideInHorizontally(tween(dur)) { it / 3 } + fadeIn(tween(dur))) togetherWith
                        (slideOutHorizontally(tween(dur)) { -it / 6 } + fadeOut(tween(dur / 2)))
                } else {
                    (slideInHorizontally(tween(dur)) { -it / 6 } + fadeIn(tween(dur))) togetherWith
                        (slideOutHorizontally(tween(dur)) { it / 3 } + fadeOut(tween(dur / 2)))
                }
            },
            label = "screens",
        ) { s ->
            when (s) {
                Screen.HOME -> HomeScreen(
                    store = store,
                    docs = docs,
                    session = session,
                    onScan = { session.clear(); screen = Screen.CAMERA },
                    onImported = { screen = Screen.REVIEW },
                    onAddPages = { doc -> session.clear(); session.appendTo = doc.file.path; screen = Screen.CAMERA },
                    onMoodle = ::openMoodle,
                    onSubjects = { homeTab = HomeTab.HOMEWORK; moodleSubjects = true },
                    moodle = moodle,
                    tab = homeTab,
                    onTab = { homeTab = it },
                    subjectsRequest = moodleSubjects,
                    onSubjectsShown = { moodleSubjects = false },
                    onChanged = { refresh() },
                )
                Screen.CAMERA -> {
                    BackHandler(onBack = ::leaveCamera)
                    CameraScreen(session = session, onDone = { screen = Screen.REVIEW }, onClose = ::leaveCamera)
                }
                Screen.REVIEW -> ReviewScreen(
                    session = session,
                    appendToName = session.appendTo?.let { File(it).nameWithoutExtension },
                    progress = saveProgress,
                    onBack = { screen = Screen.CAMERA },
                    onAddMore = { screen = Screen.CAMERA },
                    onEdit = { editing = it.id; screen = Screen.EDIT },
                    onDiscard = { session.clear(); screen = Screen.HOME },
                    onSave = { name, format -> save(name, format) },
                    onSaveToMoodle = { name -> save(name, SaveAs.PDF, toMoodle = true) },
                )
                Screen.EDIT -> EditPageScreen(session, editing, onClose = { screen = Screen.REVIEW })
                Screen.MOODLE -> MoodleScreen(
                    model = moodle,
                    doc = moodleDoc?.let { path -> docs?.firstOrNull { it.file.path == path } ?: File(path).takeIf { it.exists() }?.let { ScanDoc(it, 0) } },
                    onBack = { moodle.send = null; screen = Screen.HOME; refresh() },
                    onSent = { moodle.send = null; screen = Screen.HOME; refresh() },
                )
            }
        }

        BottomPanel(visible = confirmLeaveCamera, onDismiss = { confirmLeaveCamera = false }) {
            Text("You have ${session.pages.size} page(s)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Review and save them, or throw them away?", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(20.dp))
            Button(onClick = { confirmLeaveCamera = false; screen = Screen.REVIEW }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Text("Review & save", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = { confirmLeaveCamera = false; session.clear(); screen = Screen.HOME },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Discard pages", color = MaterialTheme.colorScheme.error) }
        }

        celebrate?.let { msg -> SuccessBurst(msg) { celebrate = null } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    store: ScanStore,
    docs: List<ScanDoc>?,
    session: ScanSession,
    onScan: () -> Unit,
    onImported: () -> Unit,
    onAddPages: (ScanDoc) -> Unit,
    onMoodle: (ScanDoc?) -> Unit,
    onSubjects: () -> Unit,
    moodle: MoodleModel,
    tab: HomeTab,
    onTab: (HomeTab) -> Unit,
    subjectsRequest: Boolean,
    onSubjectsShown: () -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var renaming by remember { mutableStateOf<ScanDoc?>(null) }
    var deleting by remember { mutableStateOf<ScanDoc?>(null) }
    var exporting by remember { mutableStateOf<ScanDoc?>(null) }
    var importing by remember { mutableStateOf(false) }

    // ---- updates ----
    var update by remember { mutableStateOf<Updater.Release?>(null) }
    var downloading by remember { mutableStateOf<Float?>(null) }
    var downloaded by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(Unit) {
        if (Updater.dueForAutoCheck(context)) update = runCatching { Updater.checkForUpdate(context) }.getOrNull()
    }
    var checking by remember { mutableStateOf(false) }
    fun checkNow() = scope.launch {
        if (checking) return@launch
        checking = true
        runCatching { Updater.checkForUpdate(context) }
            .also { checking = false }
            .onSuccess {
                update = it
                if (it == null) Toast.makeText(context, "You're up to date (v${Updater.currentVersion(context)})", Toast.LENGTH_SHORT).show()
            }
            .onFailure { Toast.makeText(context, "Couldn't check: ${it.message}", Toast.LENGTH_SHORT).show() }
    }
    fun installUpdate(rel: Updater.Release) = scope.launch {
        val file = downloaded ?: runCatching {
            downloading = 0f
            Updater.download(context, rel) { downloading = it }
        }.onFailure {
            Toast.makeText(context, "Download failed: ${it.message}", Toast.LENGTH_LONG).show()
        }.getOrNull().also { downloading = null } ?: return@launch
        downloaded = file
        if (!Updater.install(context, file)) {
            Toast.makeText(context, "Allow G-frog to install updates, then tap the button again", Toast.LENGTH_LONG).show()
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            importing = true
            session.clear()
            session.importFromGallery(uris)
            importing = false
            onImported()
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        val doc = exporting
        exporting = null
        if (uri != null && doc != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.exportTo(doc, uri) } }
                .onSuccess { Toast.makeText(context, "Exported", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    // the bottom bar bounces in when the screen appears
    val barIn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(150); barIn.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow)) }

    val drawer = rememberDrawerState(DrawerValue.Closed)
    fun fromDrawer(action: () -> Unit) { scope.launch { drawer.close() }; action() }
    fun goBack() { if (drawer.isOpen) scope.launch { drawer.close() } else onTab(HomeTab.HOME) }
    BackHandler(enabled = drawer.isOpen || tab == HomeTab.SCANS) { goBack() }
    LaunchedEffect(moodle.connected) { moodle.ensureLoaded() }
    val importPhotos = { galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val pending = moodle.homework.count { it.status != null && !it.status.submitted }
    var query by rememberSaveable { mutableStateOf("") }

    val bottom: @Composable () -> Unit = {
        HomeBottom(
            tab = tab, onTab = onTab, pending = pending, onScan = onScan, onImport = importPhotos,
            modifier = Modifier.graphicsLayer {
                translationY = (1f - barIn.value) * 160f
                alpha = barIn.value.coerceIn(0f, 1f)
            },
        )
    }
    val menuButton: @Composable () -> Unit = {
        CircleButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Rounded.Menu, "Menu") }
    }
    val updateButton: @Composable () -> Unit = {
        CircleButton(onClick = { if (update == null) checkNow() }) {
            when {
                checking -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                update != null -> BadgedBox(badge = { Badge() }) {
                    Icon(Icons.Outlined.SystemUpdate, "Update ready", tint = MaterialTheme.colorScheme.primary)
                }
                else -> Icon(Icons.Outlined.SystemUpdate, "Check for updates")
            }
        }
    }
    val banners: @Composable () -> Unit = {
        AnimatedVisibility(importing) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        AnimatedVisibility(
            update != null,
            enter = expandVertically(spring(dampingRatio = 0.7f)) + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            update?.let { rel -> UpdateBanner(rel, downloading, onInstall = { installUpdate(rel) }, onDismiss = { update = null }) }
        }
    }
    val row: @Composable (Int, ScanDoc, Modifier) -> Unit = { i, doc, m ->
        ScanRow(
            index = i,
            doc = doc,
            store = store,
            onOpen = { openPdf(context, doc) },
            onShare = { sharePdf(context, doc) },
            onMoodle = { onMoodle(doc) },
            onAddPages = { onAddPages(doc) },
            onRename = { renaming = doc },
            onExport = { exporting = doc; exportLauncher.launch("${doc.name}.pdf") },
            onDelete = { deleting = doc },
            modifier = m,
        )
    }

    Box(Modifier.fillMaxSize()) {
      ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            HomeDrawer(
                docs = docs.orEmpty(),
                moodle = moodle,
                updateReady = update != null,
                checking = checking,
                onScan = { fromDrawer(onScan) },
                onImport = { fromDrawer(importPhotos) },
                onHomework = { fromDrawer { onTab(HomeTab.HOMEWORK) } },
                onSubjects = { fromDrawer(onSubjects) },
                onOpen = { d -> fromDrawer { openPdf(context, d) } },
                onUpdates = { fromDrawer { if (update == null) checkNow() } },
            )
        },
      ) {
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { dir * it / 12 }) togetherWith fadeOut(tween(150))
            },
            label = "tabs",
        ) { t ->
          when (t) {
            HomeTab.HOMEWORK -> MoodleScreen(
                model = moodle,
                doc = null,
                onBack = ::goBack,
                onSent = { onChanged() },
                startWithSubjects = subjectsRequest,
                onSubjectsShown = onSubjectsShown,
                navigationIcon = menuButton,
                bottomBar = bottom,
            )
            HomeTab.HOME -> Scaffold(
                topBar = {
                    TopAppBar(
                        navigationIcon = menuButton,
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                HoppingFrog(30.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("G-frog Scan", fontWeight = FontWeight.Black)
                            }
                        },
                        actions = { updateButton() },
                    )
                },
                bottomBar = bottom,
            ) { padding ->
                Column(Modifier.padding(padding).fillMaxSize()) {
                    banners()
                    val list = docs.orEmpty()
                    LazyColumn(
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "hello") {
                            Greeting(
                                firstName(moodle.userName),
                                when {
                                    pending > 0 -> "$pending homework to hand in"
                                    list.isEmpty() -> "Ready when you are"
                                    else -> "${list.size} scan${if (list.size == 1) "" else "s"} saved"
                                },
                            )
                        }
                        item(key = "due-title") { SectionHeader("Due soon", if (moodle.connected) "See all" else null) { onTab(HomeTab.HOMEWORK) } }
                        item(key = "due") { DueSoon(moodle, onOpen = { onTab(HomeTab.HOMEWORK) }) }
                        item(key = "scans-title") { SectionHeader("Recent scans", if (list.size > 3) "See all" else null) { onTab(HomeTab.SCANS) } }
                        if (docs != null && docs.isEmpty()) item(key = "empty") { EmptyState() }
                        itemsIndexed(list.take(3), key = { _, d -> d.file.path }) { i, doc -> row(i, doc, Modifier.animateItem()) }
                    }
                }
            }
            HomeTab.SCANS -> Scaffold(
                topBar = {
                    TopAppBar(
                        navigationIcon = menuButton,
                        title = { Text("Your scans", fontWeight = FontWeight.Bold) },
                        actions = { updateButton() },
                    )
                },
                bottomBar = bottom,
            ) { padding ->
                Column(Modifier.padding(padding).fillMaxSize()) {
                    banners()
                    val all = docs.orEmpty()
                    val shown = if (query.isBlank()) all else all.filter { it.name.contains(query.trim(), ignoreCase = true) }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (all.isNotEmpty()) item(key = "search") { SearchPill(query) { query = it } }
                        if (docs != null && all.isEmpty()) item(key = "empty") { EmptyState() }
                        if (all.isNotEmpty() && shown.isEmpty()) item(key = "none") {
                            Text(
                                "No scans called \"$query\"", color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center,
                            )
                        }
                        itemsIndexed(shown, key = { _, d -> d.file.path }) { i, doc -> row(i, doc, Modifier.animateItem()) }
                    }
                }
            }
          }
        }
      }

        // Rename: a panel that rides on top of the keyboard, so the name is always visible.
        BottomPanel(visible = renaming != null, onDismiss = { renaming = null }) {
            renaming?.let { doc ->
                var text by remember(doc) { mutableStateOf(TextFieldValue(doc.name, TextRange(0, doc.name.length))) }
                val focus = remember { FocusRequester() }
                LaunchedEffect(doc) { delay(250); runCatching { focus.requestFocus() } }
                fun done() {
                    renaming = null
                    scope.launch {
                        val to = withContext(Dispatchers.IO) { store.rename(doc, text.text) }
                        SentLog.rename(context, doc.file.name, to.name)
                        onChanged()
                    }
                }
                Text("Rename", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Name") },
                    trailingIcon = {
                        if (text.text.isNotEmpty()) IconButton(onClick = { text = TextFieldValue("") }) { Icon(Icons.Rounded.Close, "Clear") }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { renaming = null }, modifier = Modifier.weight(1f).height(50.dp)) { Text("Cancel") }
                    Button(onClick = { done() }, modifier = Modifier.weight(1f).height(50.dp)) { Text("Save", fontWeight = FontWeight.Bold) }
                }
            }
        }

        BottomPanel(visible = deleting != null, onDismiss = { deleting = null }) {
            deleting?.let { doc ->
                Text("Delete “${doc.name}”?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("This can't be undone.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { deleting = null }, modifier = Modifier.weight(1f).height(50.dp)) { Text("Keep") }
                    Button(
                        onClick = {
                            deleting = null
                            scope.launch { withContext(Dispatchers.IO) { store.delete(doc) }; SentLog.forget(context, doc.file.name); onChanged() }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f).height(50.dp),
                    ) { Text("Delete", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun UpdateBanner(rel: Updater.Release, progress: Float?, onInstall: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HoppingFrog(36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (rel.version == Updater.currentVersion(LocalContext.current)) "An update to ${rel.version} is ready" else "Version ${rel.version} is ready",
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    if (rel.notes.isNotBlank()) Text(
                        rel.notes, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                IconButton(onClick = onDismiss, enabled = progress == null) { Icon(Icons.Rounded.Close, "Later") }
            }
            Spacer(Modifier.height(10.dp))
            Crossfade(progress != null, label = "upd") { busy ->
                if (busy) {
                    LinearProgressIndicator(progress = { progress ?: 0f }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)))
                } else {
                    Button(onClick = onInstall, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.SystemUpdate, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Download & install", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HoppingFrog(96.dp)
        Spacer(Modifier.height(24.dp))
        Text("No scans yet", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Tap Scan and take as many pages as you want. G-frog finds the edges, straightens " +
                "each page and cleans it up. Save as PDF, JPG or PNG.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ScanRow(
    index: Int,
    doc: ScanDoc,
    store: ScanStore,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onMoodle: () -> Unit,
    onAddPages: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(null, doc.file.path, doc.modified) {
        value = withContext(Dispatchers.IO) { store.thumbnail(doc) }
    }
    var menu by remember { mutableStateOf(false) }
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index.coerceAtMost(10) * 45L)
        appear.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow))
    }
    val interaction = remember { MutableInteractionSource() }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .graphicsLayer {
                alpha = appear.value
                translationY = (1f - appear.value) * 60f
            }
            .bouncy(interaction)
            .fillMaxWidth()
            .clickable(interaction, indication = null, onClick = onOpen),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(width = 62.dp, height = 82.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
            ) {
                Crossfade(thumb, label = "thumb") { b ->
                    if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(doc.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(
                    "${doc.pageCount} page${if (doc.pageCount == 1) "" else "s"} · " + Formatter.formatShortFileSize(context, doc.sizeBytes),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    DateUtils.getRelativeTimeSpanString(doc.modified).toString(),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val sent = remember(doc.file.name, doc.modified) { SentLog.label(context, doc.file.name) }
                if (sent != null) Text(
                    "Moodle: $sent", maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
                )
            }
            IconButton(onClick = onMoodle) { Icon(Icons.Outlined.School, "Send to Moodle", tint = MaterialTheme.colorScheme.primary) }
            IconButton(onClick = onShare) { Icon(Icons.Outlined.Share, "Share") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem({ Text("Add pages") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.NoteAdd, null) }, onClick = { menu = false; onAddPages() })
                    DropdownMenuItem({ Text("Rename") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; onRename() })
                    DropdownMenuItem({ Text("Save to…") }, leadingIcon = { Icon(Icons.Outlined.SaveAlt, null) }, onClick = { menu = false; onExport() })
                    DropdownMenuItem({ Text("Delete") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

private fun uriFor(context: Context, doc: ScanDoc): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", doc.file)

private fun openPdf(context: Context, doc: ScanDoc) {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uriFor(context, doc), "application/pdf")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No PDF viewer installed", Toast.LENGTH_SHORT).show()
    }
}

private fun sharePdf(context: Context, doc: ScanDoc) {
    val intent = Intent(Intent.ACTION_SEND)
        .setType("application/pdf")
        .putExtra(Intent.EXTRA_STREAM, uriFor(context, doc))
        .putExtra(Intent.EXTRA_SUBJECT, doc.name)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Share ${doc.name}"))
}
