package com.gfrog.scan

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.BadgedBox
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.util.Locale

/** "ABRAHAN DE JESUS APARICIO" → "Abrahan" */
fun firstName(full: String?): String? =
    full?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { it.isNotBlank() }
        ?.lowercase(Locale.getDefault())?.replaceFirstChar { it.titlecase(Locale.getDefault()) }

private fun initials(full: String?): String =
    full?.trim()?.split(Regex("\\s+"))?.filter { it.isNotBlank() }?.take(2)?.joinToString("") { it.take(1).uppercase() }
        ?.ifBlank { null } ?: "?"

/** The slide-in side menu, in the spirit of the Claude and ChatGPT apps: actions on top, recent scans, account at the bottom. */
@Composable
fun HomeDrawer(
    docs: List<ScanDoc>,
    moodle: MoodleModel,
    updateReady: Boolean,
    checking: Boolean,
    onScan: () -> Unit,
    onImport: () -> Unit,
    onHomework: () -> Unit,
    onSubjects: () -> Unit,
    onOpen: (ScanDoc) -> Unit,
    onUpdates: () -> Unit,
) {
    val context = LocalContext.current
    val itemColors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    val pending = moodle.homework.count { it.status != null && !it.status.submitted }
    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
    ) {
        Column(Modifier.fillMaxHeight().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Frog(FrogMood.IDLE, 40.dp, hop = false)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("G-frog Scan", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                    Text("Version ${Updater.currentVersion(context)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                NavigationDrawerItem(
                    label = { Text("New scan", fontWeight = FontWeight.SemiBold) },
                    icon = { Icon(Icons.Rounded.CameraAlt, null) },
                    selected = false, onClick = onScan, colors = itemColors,
                )
                NavigationDrawerItem(
                    label = { Text("Import photos") },
                    icon = { Icon(Icons.Outlined.PhotoLibrary, null) },
                    selected = false, onClick = onImport, colors = itemColors,
                )
                DrawerLabel("Moodle")
                NavigationDrawerItem(
                    label = { Text("Homework") },
                    icon = { Icon(Icons.Outlined.School, null) },
                    badge = { if (pending > 0) Badge(containerColor = MaterialTheme.colorScheme.primary) { Text("$pending") } },
                    selected = false, onClick = onHomework, colors = itemColors,
                )
                NavigationDrawerItem(
                    label = { Text("My subjects") },
                    icon = { Icon(Icons.Rounded.Tune, null) },
                    selected = false, onClick = onSubjects, colors = itemColors,
                )
                if (docs.isNotEmpty()) {
                    DrawerLabel("Recent")
                    docs.take(10).forEach { d ->
                        NavigationDrawerItem(
                            label = { Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = { Icon(Icons.AutoMirrored.Outlined.InsertDriveFile, null, Modifier.size(20.dp)) },
                            selected = false, onClick = { onOpen(d) }, colors = itemColors,
                        )
                    }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            NavigationDrawerItem(
                label = { Text(if (updateReady) "Update ready" else "Check for updates") },
                icon = {
                    when {
                        checking -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else -> Icon(Icons.Outlined.SystemUpdate, null, tint = if (updateReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                badge = { if (updateReady) Badge() },
                selected = false, onClick = onUpdates, colors = itemColors,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            // account row, like the profile at the bottom of a chat app's menu
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onHomework).padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(FrogGreen), contentAlignment = Alignment.Center) {
                    Text(if (moodle.connected) initials(moodle.userName) else "?", color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.95f), fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (moodle.connected) moodle.userName ?: "Moodle" else "Connect Moodle",
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (moodle.connected) "ULatina Moodle" else "See and send your homework",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 6.dp),
    )
}

enum class HomeTab { HOME, HOMEWORK, SCANS }

/**
 * The bottom of every main tab, laid out like the ChatGPT/Claude apps: a rounded
 * "composer" bar (+ to import, tap to scan, camera on the right), and under it the tab icons.
 */
@Composable
fun HomeBottom(
    tab: HomeTab,
    onTab: (HomeTab) -> Unit,
    pending: Int,
    onScan: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 4.dp),
    ) {
        val barTap = remember { MutableInteractionSource() }
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().height(60.dp).bouncy(barTap).clickable(barTap, indication = null, onClick = onScan),
        ) {
            Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text("Scan a page…", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val importTap = remember { MutableInteractionSource() }
                    Box(
                        Modifier.size(44.dp).bouncy(importTap).clip(CircleShape).clickable(importTap, indication = null, onClick = onImport),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Add, "Import photos", Modifier.size(28.dp)) }
                    Spacer(Modifier.weight(1f))
                    val camTap = remember { MutableInteractionSource() }
                    Box(
                        Modifier.size(44.dp).bouncy(camTap).clip(CircleShape).background(FrogGreen)
                            .clickable(camTap, indication = null, onClick = onScan),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.CameraAlt, "Scan", tint = Color.White, modifier = Modifier.size(22.dp)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            TabButton(tab == HomeTab.HOME, if (tab == HomeTab.HOME) Icons.Rounded.Home else Icons.Outlined.Home, "Home") { onTab(HomeTab.HOME) }
            TabButton(tab == HomeTab.HOMEWORK, if (tab == HomeTab.HOMEWORK) Icons.Rounded.School else Icons.Outlined.School, "Homework", badge = pending) { onTab(HomeTab.HOMEWORK) }
            TabButton(tab == HomeTab.SCANS, if (tab == HomeTab.SCANS) Icons.Rounded.GridView else Icons.Outlined.GridView, "Scans") { onTab(HomeTab.SCANS) }
        }
    }
}

@Composable
private fun TabButton(selected: Boolean, icon: ImageVector, label: String, badge: Int = 0, onClick: () -> Unit) {
    val tap = remember { MutableInteractionSource() }
    val pill by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent, tween(220), label = "pill",
    )
    val tint by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, tween(220), label = "tint",
    )
    Box(
        Modifier.width(84.dp).height(48.dp).bouncy(tap).clip(RoundedCornerShape(24.dp)).background(pill)
            .clickable(tap, indication = null, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        BadgedBox(badge = { if (badge > 0) Badge(containerColor = FrogGreen, contentColor = Color.White) { Text("$badge") } }) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(26.dp))
        }
    }
}

/** A round grey icon button, like the top corners of the chat apps. */
@Composable
fun CircleButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    val tap = remember { MutableInteractionSource() }
    Box(
        Modifier.padding(horizontal = 8.dp).size(46.dp).bouncy(tap).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(tap, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Rounded search field for the Scans tab. */
@Composable
fun SearchPill(query: String, onQuery: (String) -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp).height(50.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search your scans", color = MaterialTheme.colorScheme.onSurfaceVariant)
                BasicTextField(
                    query, onQuery, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) Icon(
                Icons.Rounded.Close, "Clear", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clip(CircleShape).clickable { onQuery("") }.padding(4.dp),
            )
        }
    }
}

/** "Good evening, Abrahan" plus a one-line summary. */
@Composable
fun Greeting(name: String?, summary: String) {
    val hour = LocalTime.now().hour
    val hello = when (hour) { in 5..11 -> "Good morning"; in 12..18 -> "Good afternoon"; else -> "Good evening" }
    Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 6.dp)) {
        Text(
            if (name != null) "$hello, $name" else hello,
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
        )
        Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/** Next homework from Moodle, as a sideways row of cards. */
@Composable
fun DueSoon(moodle: MoodleModel, onOpen: () -> Unit) {
    val next = moodle.homework.filter { it.status != null && !it.status.submitted }
    when {
        !moodle.connected -> PromptCard(FrogMood.IDLE, "Connect Moodle to see what's due and send scans straight to your homework.", "Connect", onOpen)
        next.isEmpty() && moodle.loading -> PromptCard(FrogMood.PROCESSING, "Checking Moodle for homework…", null, onOpen)
        next.isEmpty() && moodle.error != null -> PromptCard(FrogMood.ERROR, "Couldn't reach Moodle right now.", "Open", onOpen)
        next.isEmpty() -> PromptCard(FrogMood.SUCCESS, "Nothing due. You're all caught up!", null, onOpen)
        else -> LazyRow(
            contentPadding = PaddingValues(horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(next.take(8), key = { _, h -> h.a.id }) { i, h -> DueCard(i, h, onOpen) }
        }
    }
}

@Composable
private fun DueCard(index: Int, h: Homework, onClick: () -> Unit) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index.coerceAtMost(6) * 60L)
        appear.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow))
    }
    val (line, tone) = cardDateLine(h)
    val tap = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .width(210.dp)
            .height(118.dp)
            .graphicsLayer { alpha = appear.value; translationX = (1f - appear.value) * 60f }
            .bouncy(tap)
            .clickable(tap, indication = null, onClick = onClick),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(h.course.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(h.a.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(line, style = MaterialTheme.typography.labelMedium, color = toneColor(tone), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PromptCard(mood: FrogMood, text: String, action: String?, onClick: () -> Unit) {
    val tap = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().bouncy(tap).clickable(tap, indication = null, onClick = onClick),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Frog(mood, 52.dp, hop = false, props = false)
            Spacer(Modifier.width(14.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (action != null) TextButton(onClick = onClick) { Text(action, fontWeight = FontWeight.Bold) }
        }
    }
}
