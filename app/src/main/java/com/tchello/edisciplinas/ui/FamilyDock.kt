package com.tchello.edisciplinas.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Today
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.launch
import suite.updates.UpdateDot

private enum class DockPage(val title: String, val icon: ImageVector) {
    Today("Hoje", Icons.Rounded.Today),
    Courses("Disciplinas", Icons.Rounded.School),
    Library("Biblioteca", Icons.AutoMirrored.Rounded.LibraryBooks),
    Settings("Ajustes", Icons.Rounded.Settings),
}

/** Dock B (WatchSetter / Nocturne). The parent owns the bottom gap and system insets. */
@Composable
fun FamilyDock(pager: PagerState, modifier: Modifier = Modifier, saved: Boolean = false) {
    val scope = rememberCoroutineScope()
    val input = LocalInputModeManager.current
    val focus = LocalFocusManager.current
    val keyboard = input.inputMode == InputMode.Keyboard
    val reduced = scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val dragging = pager.interactionSource.collectIsDraggedAsState()
    val requested = remember(pager) { mutableStateOf<Int?>(null) }
    val arrivals = remember(pager) {
        DockPage.entries.map { page ->
            val part = when (page) {
                DockPage.Today -> DockPart.Day
                DockPage.Courses -> DockPart.Tassel
                DockPage.Library -> DockPart.Lines
                DockPage.Settings -> DockPart.Tooth
            }
            DockMotion(page.icon, part)
        }
    }
    LaunchedEffect(pager, reduced) {
        if (reduced) {
            arrivals.forEach { it.reset() }
            return@LaunchedEffect
        }
        snapshotFlow {
            dockCandidate(requested.value, dragging.value, pager.currentPage, pager.targetPage)
        }.dockArrivals(pager.settledPage).collect { index ->
            launch { arrivals[index].play() }
        }
    }
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val disc = if (dark) colors.primary.copy(alpha = .28f).compositeOver(colors.surface)
        else colors.surfaceContainerLowest

    // Follow the pager through drag, reversal and settle; only announce the settled tab.
    // Sample motion during placement and drawing, not throughout composition on every frame.
    fun position() = dockPosition(pager.currentPage + pager.currentPageOffsetFraction)
    val active = dockIndex(pager.settledPage)
    Surface(
        modifier = modifier.widthIn(max = 286.dp).fillMaxWidth().height(68.dp),
        shape = CircleShape,
        color = if (dark) colors.surfaceContainerHigh else colors.surfaceContainer,
        shadowElevation = 0.dp,
    ) {
        BoxWithConstraints(Modifier.padding(horizontal = 7.dp), contentAlignment = Alignment.CenterStart) {
            val slot = maxWidth / DockPage.entries.size
            val diameter = minOf(51.dp, slot)
            Box(
                Modifier.offset {
                    IntOffset((slot * (position() + .5f) - diameter / 2).roundToPx(), 0)
                }.size(diameter).background(disc, CircleShape)
            )
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                DockPage.entries.forEachIndexed { index, page ->
                    fun weight() = (1f - abs(index - position())).coerceIn(0f, 1f)
                    val interactions = remember { MutableInteractionSource() }
                    val pressed by interactions.collectIsPressedAsState()
                    val focused by interactions.collectIsFocusedAsState()
                    Box(
                        modifier = Modifier.weight(1f).height(54.dp)
                            .drawBehind {
                                if (keyboard && focused) {
                                    val y = center.y + 18.dp.toPx()
                                    val half = 9.dp.toPx()
                                    drawLine(colors.onSurface, Offset(center.x - half, y),
                                        Offset(center.x + half, y), strokeWidth = 3.dp.toPx())
                                }
                            }
                            .selectable(
                                selected = active == index,
                                role = Role.Tab,
                                interactionSource = interactions,
                                indication = null,
                                onClick = {
                                    if (input.inputMode == InputMode.Touch) focus.clearFocus()
                                    scope.launch {
                                        val target = dockTarget(index, pager.currentPage, saved)
                                        if (!reduced && !pager.isScrollInProgress && target == pager.settledPage) {
                                            arrivals[index].play()
                                            return@launch
                                        }
                                        if (reduced) pager.scrollToPage(target)
                                        else if (requested.value != target) {
                                            requested.value = target
                                            try {
                                                pager.animateScrollToPage(target, animationSpec=spring(dampingRatio=.88f, stiffness=455f))
                                            } finally {
                                                // An interrupted scroll must not clear a newer tap.
                                                if (requested.value == target) requested.value = null
                                            }
                                        }
                                    }
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val painter = rememberVectorPainter(page.icon)
                        val pressure by animateFloatAsState(
                            if (pressed && !reduced) .935f else 1f,
                            spring(dampingRatio = .86f, stiffness = 1050f), label = "Pressão · ${page.title}"
                        )
                        Box(Modifier.size(25.dp)) {
                            Canvas(
                                contentDescription = page.title,
                                modifier = Modifier.size(25.dp).graphicsLayer {
                                    val emphasis = weight()
                                    val scale = (1f + .04f * emphasis) * (if (reduced) 1f else pressure)
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = if (pressed && reduced) .8f else 1f
                                },
                            ) {
                                val tint = lerp(colors.primary, colors.onSurface, weight())
                                val motion = arrivals[index]
                                val phase = if (reduced) 0f else motion.phase
                                if (phase <= 0f || phase >= 1f) {
                                    with(painter) { draw(size, colorFilter = ColorFilter.tint(tint)) }
                                } else {
                                    motion.draw(this, tint, phase)
                                }
                            }
                            if (page == DockPage.Settings) UpdateDot(Modifier.align(Alignment.TopEnd))
                        }
                    }
                }
            }
        }
    }
}