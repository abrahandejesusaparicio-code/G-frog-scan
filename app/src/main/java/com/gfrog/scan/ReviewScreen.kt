package com.gfrog.scan

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.delay

enum class SaveAs(val label: String, val icon: ImageVector, val detail: String) {
    PDF("PDF", Icons.Outlined.PictureAsPdf, "One file, pages in this order. Kept in G-frog."),
    JPG("JPG", Icons.Outlined.Image, "One image per page, saved to your gallery."),
    PNG("PNG", Icons.Outlined.Image, "Lossless images (bigger), saved to your gallery."),
}

/**
 * All pages of the current scan, in order. Tap one to fix it, "Add page" to go back to
 * the camera, "Save" when you're done.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    session: ScanSession,
    appendToName: String?,
    progress: Float?,
    onBack: () -> Unit,
    onAddMore: () -> Unit,
    onEdit: (Page) -> Unit,
    onDiscard: () -> Unit,
    onSave: (name: String, format: SaveAs) -> Unit,
    onSaveToMoodle: (name: String) -> Unit,
) {
    var showSave by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val saving = progress != null
    BackHandler(enabled = !showSave && !confirmDiscard && !saving, onBack = onBack)

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to camera") }
                    },
                    title = {
                        Column {
                            Text(
                                "${session.pages.size} page${if (session.pages.size == 1) "" else "s"}",
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                if (appendToName != null) "Adding to “$appendToName”" else "Tap a page to crop, filter or rotate",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { confirmDiscard = true }) { Icon(Icons.Rounded.Close, "Discard scan") }
                    },
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val addInteraction = remember { MutableInteractionSource() }
                        androidx.compose.material3.OutlinedButton(
                            onClick = onAddMore,
                            interactionSource = addInteraction,
                            modifier = Modifier.weight(1f).height(52.dp).bouncy(addInteraction),
                        ) {
                            Icon(Icons.Rounded.AddAPhoto, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Add page")
                        }
                        val saveInteraction = remember { MutableInteractionSource() }
                        Button(
                            onClick = { showSave = true },
                            enabled = session.pages.isNotEmpty(),
                            interactionSource = saveInteraction,
                            modifier = Modifier.weight(1f).height(52.dp).bouncy(saveInteraction),
                        ) {
                            Icon(Icons.Rounded.Save, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (appendToName != null) "Add to PDF" else "Save", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
        ) { padding ->
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                itemsIndexed(session.pages, key = { _, p -> p.id }) { i, page ->
                    PageTile(
                        index = i + 1,
                        page = page,
                        session = session,
                        onClick = { onEdit(page) },
                        onDelete = { session.remove(page) },
                        modifier = Modifier.animateItem(),
                    )
                }
                item(key = "add", span = { GridItemSpan(1) }) {
                    AddTile(onAddMore, Modifier.animateItem())
                }
            }
        }

        // "Save as" panel
        BottomPanel(visible = showSave, onDismiss = { if (!saving) showSave = false }) {
            SavePanel(
                appendToName = appendToName,
                pageCount = session.pages.size,
                progress = progress,
                onSave = onSave,
                onSaveToMoodle = onSaveToMoodle,
            )
        }

        BottomPanel(visible = confirmDiscard, onDismiss = { confirmDiscard = false }) {
            Text("Discard this scan?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "The ${session.pages.size} page(s) you took will be deleted.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                androidx.compose.material3.OutlinedButton(onClick = { confirmDiscard = false }, modifier = Modifier.weight(1f)) {
                    Text("Keep")
                }
                Button(
                    onClick = { confirmDiscard = false; onDiscard() },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.weight(1f),
                ) { Text("Discard") }
            }
        }
    }
}

@Composable
private fun SavePanel(
    appendToName: String?,
    pageCount: Int,
    progress: Float?,
    onSave: (String, SaveAs) -> Unit,
    onSaveToMoodle: (String) -> Unit,
) {
    val default = remember { ScanStore.defaultName() }
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(default, TextRange(0, default.length)))
    }
    var format by rememberSaveable { mutableStateOf(SaveAs.PDF) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val saving = progress != null

    if (appendToName != null) {
        Text("Add $pageCount page(s)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("to the end of “$appendToName”", color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        Text("Save $pageCount page${if (pageCount == 1) "" else "s"}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name") },
            singleLine = true,
            enabled = !saving,
            trailingIcon = {
                if (name.text.isNotEmpty() && !saving) IconButton(onClick = { name = TextFieldValue("") }) {
                    Icon(Icons.Rounded.Close, "Clear")
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        Spacer(Modifier.height(14.dp))
        Text("Keep as", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SaveAs.entries.forEach { f ->
                FormatCard(f, selected = f == format, enabled = !saving, onClick = { format = f }, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        Crossfade(format, label = "detail") {
            Text(it.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Spacer(Modifier.height(16.dp))
    AnimatedVisibility(saving) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Frog(FrogMood.PROCESSING, 44.dp, hop = false)
            Spacer(Modifier.width(12.dp))
            LinearProgressIndicator(
                progress = { progress ?: 0f },
                modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape),
            )
        }
    }
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick = { keyboard?.hide(); onSave(name.text, format) },
        enabled = !saving,
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().height(54.dp).bouncy(interaction),
    ) {
        Text(
            when {
                saving -> "Saving…"
                appendToName != null -> "Add pages"
                else -> "Save as ${format.label}"
            },
            fontWeight = FontWeight.Bold,
        )
    }
    AnimatedVisibility(appendToName == null && format == SaveAs.PDF && !saving) {
        val i = remember { MutableInteractionSource() }
        androidx.compose.material3.OutlinedButton(
            onClick = { keyboard?.hide(); onSaveToMoodle(name.text) },
            interactionSource = i,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(52.dp).bouncy(i),
        ) {
            Icon(Icons.Outlined.School, null)
            Spacer(Modifier.width(8.dp))
            Text("Save & send to Moodle", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FormatCard(f: SaveAs, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val scale by animateFloatAsState(if (selected) 1.05f else 1f, spring(dampingRatio = 0.5f), label = "fmt")
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Column(Modifier.padding(vertical = 14.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(f.icon, null, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(f.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

@Composable
private fun PageTile(
    index: Int,
    page: Page,
    session: ScanSession,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier,
) {
    val thumb by produceState<Bitmap?>(null, page) { value = session.preview(page, 500) }
    // pop in when first shown
    val appear = remember { Animatable(0.6f) }
    LaunchedEffect(Unit) {
        delay((index % 8) * 40L)
        appear.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow))
    }
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .graphicsLayer { scaleX = appear.value; scaleY = appear.value; alpha = ((appear.value - 0.6f) / 0.4f).coerceIn(0f, 1f) }
            .bouncy(interaction)
            .aspectRatio(0.72f)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .clickable(interaction, indication = null, onClick = onClick),
    ) {
        Crossfade(thumb, animationSpec = tween(300), label = "thumb") { bmp ->
            if (bmp != null) {
                Image(bmp.asImageBitmap(), "Page $index", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { HoppingFrog(36.dp) }
            }
        }
        Box(
            Modifier.align(Alignment.TopStart).padding(8.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary).padding(horizontal = 9.dp, vertical = 2.dp),
        ) {
            Text("$index", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(6.dp).size(30.dp).clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.5f)).clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, "Delete page $index", tint = Color.White, modifier = Modifier.size(18.dp)) }
        if (!page.detected) {
            Surface(
                color = Color(0xFFFFF3E0), shape = RoundedCornerShape(50),
                modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
            ) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CropFree, null, Modifier.size(14.dp), tint = Color(0xFFE65100))
                    Spacer(Modifier.width(4.dp))
                    Text("Check crop", style = MaterialTheme.typography.labelSmall, color = Color(0xFFE65100))
                }
            }
        }
    }
}

@Composable
private fun AddTile(onClick: () -> Unit, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .bouncy(interaction)
            .aspectRatio(0.72f)
            .clip(RoundedCornerShape(14.dp))
            .border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
            .clickable(interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.AddAPhoto, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
            Text("Add page", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        }
    }
}
