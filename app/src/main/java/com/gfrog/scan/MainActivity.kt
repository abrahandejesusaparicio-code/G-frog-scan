package com.gfrog.scan

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        enableEdgeToEdge()
        val store = ScanStore(applicationContext)
        setContent { FrogTheme { HomeScreen(this, store) } }
    }
}

private val FrogGreen = Color(0xFF2E7D32)

@Composable
private fun FrogTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(
            primary = Color(0xFF81C784), primaryContainer = Color(0xFF1B5E20),
            secondaryContainer = Color(0xFF33691E), onSecondaryContainer = Color(0xFFDCEDC8),
        )
    } else {
        lightColorScheme(
            primary = FrogGreen, primaryContainer = Color(0xFFC8E6C9),
            secondaryContainer = Color(0xFFDCEDC8), onSecondaryContainer = Color(0xFF1B3A0E),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private fun scannerClient(batch: Boolean = false, pageLimit: Int = 100) = GmsDocumentScanning.getClient(
    GmsDocumentScannerOptions.Builder()
        // FULL = auto edge detection, crop/rotate editor, filters
        // (auto-enhance, grayscale, B&W) and ML cleaning of stains / fingers.
        .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
        .setGalleryImportAllowed(true) // lets you clean up photos you already took (e.g. from WhatsApp)
        .setPageLimit(pageLimit)
        .apply {
            // Batch mode also gets each page as its own JPEG so it can be saved as images.
            if (batch) setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
            ) else setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
        }
        .build()
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(activity: Activity, store: ScanStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var docs by remember { mutableStateOf<List<ScanDoc>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ScanDoc?>(null) }
    var deleting by remember { mutableStateOf<ScanDoc?>(null) }
    var exporting by remember { mutableStateOf<ScanDoc?>(null) }
    // Path of the doc we are adding pages to; saveable so it survives the camera screen.
    var appendingTo by rememberSaveable { mutableStateOf<String?>(null) }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun refresh() = scope.launch {
        docs = withContext(Dispatchers.IO) { store.list() }
    }

    fun work(block: suspend () -> Unit) = scope.launch {
        busy = true
        try {
            block()
        } catch (e: Exception) {
            toast(e.message ?: "Something went wrong")
        } finally {
            busy = false
            refresh()
        }
    }

    // Pages of a finished batch, in the order they were taken, waiting for "save as".
    var batchPages by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var batchPdf by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { refresh() }

    val scanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val target = appendingTo?.let { path -> docs.firstOrNull { it.file.path == path } }
        appendingTo = null
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val pdf = GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pdf
            ?: return@rememberLauncherForActivityResult
        work {
            withContext(Dispatchers.IO) {
                if (target != null) store.appendPdf(target, pdf.uri) else store.importPdf(pdf.uri)
            }
            toast(if (target != null) "Added ${pdf.pageCount} page(s)" else "Saved ${pdf.pageCount} page(s)")
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        val doc = exporting
        exporting = null
        if (uri != null && doc != null) {
            work {
                withContext(Dispatchers.IO) { store.exportTo(doc, uri) }
                toast("Exported")
            }
        }
    }

    val batchLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val res = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            ?: return@rememberLauncherForActivityResult
        val pages = res.pages.orEmpty().map { it.imageUri.toString() }
        if (pages.isEmpty()) return@rememberLauncherForActivityResult
        batchPdf = res.pdf?.uri?.toString()
        batchPages = ArrayList(pages)
    }

    fun startBatch() {
        scannerClient(batch = true).getStartScanIntent(activity)
            .addOnSuccessListener { sender ->
                batchLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }
            .addOnFailureListener { e -> toast("Scanner unavailable: ${e.message}") }
    }

    fun startScan(appendTo: ScanDoc? = null) {
        appendingTo = appendTo?.file?.path
        scannerClient().getStartScanIntent(activity)
            .addOnSuccessListener { sender ->
                scanLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }
            .addOnFailureListener { e ->
                appendingTo = null
                toast("Scanner unavailable: ${e.message}")
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("G-frog Scan", fontWeight = FontWeight.Bold) })
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ExtendedFloatingActionButton(
                    onClick = { if (!busy) startBatch() },
                    icon = { Icon(Icons.Outlined.BurstMode, null) },
                    text = { Text("Batch") },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                )
                ExtendedFloatingActionButton(
                    onClick = { if (!busy) startScan() },
                    icon = { Icon(Icons.Outlined.DocumentScanner, null) },
                    text = { Text("Scan") },
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (docs.isEmpty()) {
                EmptyState()
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 170.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(docs, key = { it.file.path + it.modified }) { doc ->
                        ScanRow(
                            doc = doc,
                            store = store,
                            onOpen = { openPdf(context, doc) },
                            onShare = { sharePdf(context, doc) },
                            onAddPages = { startScan(appendTo = doc) },
                            onRename = { renaming = doc },
                            onExport = {
                                exporting = doc
                                exportLauncher.launch("${doc.name}.pdf")
                            },
                            onDelete = { deleting = doc },
                        )
                    }
                }
            }
        }
    }

    batchPages?.let { pages ->
        BatchSaveScreen(
            pages = pages.map(Uri::parse),
            busy = busy,
            onCancel = { batchPages = null; batchPdf = null },
            onSave = { name, choice ->
                val pdf = batchPdf
                work {
                    val msg = withContext(Dispatchers.IO) {
                        when (choice) {
                            BatchChoice.PDF -> {
                                requireNotNull(pdf) { "Scanner did not return a PDF" }
                                store.importPdf(Uri.parse(pdf), name)
                                "Saved ${pages.size}-page PDF"
                            }
                            BatchChoice.JPG, BatchChoice.PNG -> {
                                val fmt = if (choice == BatchChoice.JPG) ImageFormat.JPG else ImageFormat.PNG
                                val folder = store.saveImages(pages.map(Uri::parse), name, fmt)
                                "Saved ${pages.size} ${fmt.ext.uppercase()} images to $folder"
                            }
                        }
                    }
                    batchPages = null
                    batchPdf = null
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            },
        )
    }

    renaming?.let { doc ->
        var text by remember(doc) { mutableStateOf(doc.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    renaming = null
                    work { withContext(Dispatchers.IO) { store.rename(doc, text) } }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }

    deleting?.let { doc ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${doc.name}\"?") },
            text = { Text("This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    work { withContext(Dispatchers.IO) { store.delete(doc) } }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Outlined.DocumentScanner, null,
            Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text("No scans yet", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Tap Scan, point the camera at a page and it will find the edges, " +
                "straighten it and clean it up. You can also pick photos from your gallery.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ScanRow(
    doc: ScanDoc,
    store: ScanStore,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onAddPages: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(null, doc.file.path, doc.modified) {
        value = withContext(Dispatchers.IO) { store.thumbnail(doc) }
    }
    var menu by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(width = 60.dp, height = 80.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)),
            ) {
                thumb?.let {
                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(doc.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(
                    "${doc.pageCount} page${if (doc.pageCount == 1) "" else "s"} · " +
                        Formatter.formatShortFileSize(context, doc.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    DateUtils.getRelativeTimeSpanString(doc.modified).toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onShare) { Icon(Icons.Outlined.Share, "Share") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    MenuItem("Add pages", Icons.AutoMirrored.Outlined.NoteAdd) { menu = false; onAddPages() }
                    MenuItem("Rename", Icons.Outlined.Edit) { menu = false; onRename() }
                    MenuItem("Save to…", Icons.Outlined.SaveAlt) { menu = false; onExport() }
                    MenuItem("Delete", Icons.Outlined.Delete) { menu = false; onDelete() }
                }
            }
        }
    }
}

@Composable
private fun MenuItem(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

private fun uriFor(context: android.content.Context, doc: ScanDoc): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", doc.file)

private fun openPdf(context: android.content.Context, doc: ScanDoc) {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uriFor(context, doc), "application/pdf")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No PDF viewer installed", Toast.LENGTH_SHORT).show()
    }
}

private fun sharePdf(context: android.content.Context, doc: ScanDoc) {
    val intent = Intent(Intent.ACTION_SEND)
        .setType("application/pdf")
        .putExtra(Intent.EXTRA_STREAM, uriFor(context, doc))
        .putExtra(Intent.EXTRA_SUBJECT, doc.name)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Share ${doc.name}"))
}
