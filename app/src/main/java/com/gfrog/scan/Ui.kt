package com.gfrog.scan

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val FrogGreen = Color(0xFF2E7D32)

@Composable
fun FrogTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        // near-black, neutral greys with a hint of green (no purple tint)
        darkColorScheme(
            primary = Color(0xFF81C784), onPrimary = Color(0xFF0B2E0F),
            primaryContainer = Color(0xFF1B5E20), onPrimaryContainer = Color(0xFFC8E6C9),
            secondaryContainer = Color(0xFF1F3A22), onSecondaryContainer = Color(0xFFDCEDC8),
            background = Color(0xFF000000), onBackground = Color(0xFFECECEC),
            surface = Color(0xFF000000), onSurface = Color(0xFFECECEC),
            surfaceVariant = Color(0xFF262626), onSurfaceVariant = Color(0xFFA8A8A8),
            surfaceContainerLowest = Color(0xFF000000),
            surfaceContainerLow = Color(0xFF111111),
            surfaceContainer = Color(0xFF181818),
            surfaceContainerHigh = Color(0xFF2A2A2A),
            surfaceContainerHighest = Color(0xFF333333),
            outline = Color(0xFF5B635E), outlineVariant = Color(0xFF2A2A2A),
        )
    } else {
        lightColorScheme(
            primary = FrogGreen, primaryContainer = Color(0xFFC8E6C9), onPrimaryContainer = Color(0xFF0B2E0F),
            secondaryContainer = Color(0xFFDCEDC8), onSecondaryContainer = Color(0xFF1B3A0E),
            surface = Color(0xFFFBFDF7), background = Color(0xFFFBFDF7),
            surfaceVariant = Color(0xFFDDE5DA), onSurfaceVariant = Color(0xFF414941),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF3F6EF),
            surfaceContainer = Color(0xFFEDF1E9),
            surfaceContainerHigh = Color(0xFFE7ECE3),
            surfaceContainerHighest = Color(0xFFE1E7DD),
            outlineVariant = Color(0xFFC1C9BF),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Squishes a little while pressed, springs back on release. */
@Composable
fun Modifier.bouncy(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(
        if (pressed) 0.9f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "bouncy",
    )
    return this.scale(s)
}

/** The app's frog, hopping every couple of seconds and blinking now and then. */
@Composable
fun HoppingFrog(size: Dp, modifier: Modifier = Modifier, hop: Boolean = true) =
    Frog(FrogMood.IDLE, size, modifier, hop = hop)

/**
 * A panel that slides up from the bottom over a dimmed background. It rides on top
 * of the keyboard, so whatever you're typing stays visible.
 */
@Composable
fun BoxScope.BottomPanel(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (visible) BackHandler(onBack = onDismiss)
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.matchParentSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
        )
    }
    AnimatedVisibility(
        visible,
        enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { it },
        exit = slideOutVertically(tween(200)) { it },
        modifier = Modifier.align(Alignment.BottomCenter).imePadding(),
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            tonalElevation = 3.dp,
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxWidth().clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {},
            ),
        ) {
            Column(Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                Box(
                    Modifier
                        .padding(vertical = 10.dp)
                        .align(Alignment.CenterHorizontally)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
                content()
            }
        }
    }
}

/** Big check mark that pops in, then calls [onDone]. */
@Composable
fun SuccessBurst(message: String, onDone: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val scale = remember { Animatable(0f) }
    val ring = remember { Animatable(0f) }
    LaunchedEffect(message) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        launch { ring.animateTo(1f, tween(700)) }
        scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow))
        delay(900)
        onDone()
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(120.dp)
                        .graphicsLayer {
                            scaleX = 0.6f + ring.value * 0.9f; scaleY = scaleX
                            alpha = 1f - ring.value
                        }
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
                Box(
                    Modifier.size(96.dp).scale(scale.value).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(60.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Spacer(Modifier.height(18.dp))
            AnimatedVisibility(scale.value > 0.6f, enter = fadeIn() + scaleIn(initialScale = 0.8f)) {
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface) {
                    Text(
                        message,
                        Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
