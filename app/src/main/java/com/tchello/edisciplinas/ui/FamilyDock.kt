package com.tchello.edisciplinas.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import suite.updates.UpdateDot

private enum class DockPage(val title: String, val icon: ImageVector) {
    Today("Hoje", Icons.Rounded.Today),
    Courses("Disciplinas", Icons.Rounded.School),
    Library("Biblioteca", Icons.AutoMirrored.Rounded.LibraryBooks),
    Settings("Ajustes", Icons.Rounded.Settings),
}

internal val pageSpring = spring<Float>(dampingRatio = .88f, stiffness = 455f)

/** One controller for the rail, compact dock, Back, links and physical shelf pages. */
internal class StudyPager(val pager: PagerState, private val scope: CoroutineScope) {
    private val arrivals = DockArrivals(pager.settledPage)
    var confirmed by mutableIntStateOf(pager.settledPage)
        private set
    val reduced get() = scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val motions = DockPage.entries.map { page ->
        val part = when (page) {
            DockPage.Today -> DockPart.Day
            DockPage.Courses -> DockPart.Tassel
            DockPage.Library -> DockPart.Lines
            DockPage.Settings -> DockPart.Tooth
        }
        DockMotion(page.icon, part)
    }
    private var playing by mutableIntStateOf(-1)
    private var cycle: Job? = null
    private var travel: Job? = null
    private var destination: Int? = null

    fun phase(index: Int) = if (index == playing && !reduced) motions[index].phase else 0f

    fun silence() {
        playing = -1
        cycle?.cancel()
    }

    private fun play(index: Int) {
        if (!shouldPlay(index, playing, cycle?.isActive == true, reduced)) return
        silence()
        playing = index
        cycle = scope.launch { motions[index].play() }
    }

    fun move(page: Int, retap: Boolean = false) {
        if (travel?.isActive == true && destination == page) return
        val index = arrivals.tap(page)
        if (index != arrivals.selected || retap) play(index)
        else if (playing != arrivals.selected) silence()
        if (!pager.isScrollInProgress && page == confirmed && travel?.isActive != true) return
        travel?.cancel()
        destination = page
        travel = scope.launch {
            if (reduced) pager.scrollToPage(page)
            else {
                pager.animateScrollToPage(page, animationSpec = pageSpring)
                ensureActive()
                if (pager.currentPage == page && pager.currentPageOffsetFraction != 0f) pager.scrollToPage(page)
            }
        }
    }

    fun interrupted() {
        if (playing != arrivals.selected) silence()
        arrivals.beginDrag()
    }

    fun released() {
        arrivals.release()
        if (atRest()) observe(pager.settledPage, true)
    }

    // A residual fraction of one pixel is not a second drag. Foundation owns settledPage.
    fun atRest() = !pager.isScrollInProgress

    suspend fun jump(page: Int) {
        travel?.cancel()
        silence()
        arrivals.tap(page)
        pager.scrollToPage(page)
    }

    fun cancel() {
        travel?.cancel()
        silence()
        pager.requestScrollToPage(arrivals.cancel())
    }

    fun observe(page: Int, idle: Boolean) {
        arrivals.frame(page, idle)?.let(::play)
        if (idle && arrivals.confirmed == page) {
            confirmed = arrivals.confirmed
            if (playing != arrivals.selected) silence()
        }
    }
}

@Composable
internal fun rememberStudyPager(pager: PagerState): StudyPager {
    val scope = rememberCoroutineScope()
    val navigation = remember(pager) { StudyPager(pager, scope) }
    LaunchedEffect(navigation, navigation.reduced) {
        if (navigation.reduced) navigation.silence()
    }
    LaunchedEffect(navigation) {
        // Let Foundation transfer pointer ownership and arbitrate vertical scrolling,
        // child clicks and text selection. A cancelled drag is not a zero-speed fling.
        pager.interactionSource.interactions.collect { event ->
            when (event) {
                is DragInteraction.Start -> navigation.interrupted()
                is DragInteraction.Stop -> navigation.released()
                is DragInteraction.Cancel -> navigation.cancel()
            }
        }
    }
    LaunchedEffect(navigation) {
        snapshotFlow { pager.settledPage to navigation.atRest() }.collect { (page, idle) ->
            navigation.observe(page, idle)
        }
    }
    return navigation
}

/** Same four targets, alignment, pressure, glyphs and disk in either orientation. */
@Composable
internal fun FamilyDock(navigation: StudyPager, onTab: (Int) -> Unit, modifier: Modifier = Modifier,
                        rail: Boolean = false) {
    val pager = navigation.pager
    val input = LocalInputModeManager.current
    val focus = LocalFocusManager.current
    val keyboard = input.inputMode == InputMode.Keyboard
    val reduced = navigation.reduced
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val disc = if (dark) colors.primary.copy(alpha = .28f).compositeOver(colors.surface)
        else colors.surfaceContainerLowest

    // Follow the pager through drag, reversal and settle; only announce the settled tab.
    // Sample motion during placement and drawing, not throughout composition on every frame.
    fun position() = dockPosition(pager.currentPage + pager.currentPageOffsetFraction)
    val active = dockIndex(navigation.confirmed)
    Surface(
        modifier = if (rail) modifier.width(68.dp).height(286.dp)
            else modifier.widthIn(max = 286.dp).fillMaxWidth().height(68.dp),
        shape = CircleShape,
        color = if (dark) colors.surfaceContainerHigh else colors.surfaceContainer,
        shadowElevation = 0.dp,
    ) {
        val inset = if (rail) Modifier.padding(vertical = 7.dp) else Modifier.padding(horizontal = 7.dp)
        BoxWithConstraints(inset.selectableGroup(), contentAlignment = if (rail) Alignment.TopCenter else Alignment.CenterStart) {
            val slot = (if (rail) maxHeight else maxWidth) / DockPage.entries.size
            val diameter = minOf(51.dp, slot)
            fun displacement(px: Int) = if (rail) IntOffset(0, px) else IntOffset(px, 0)
            Box(Modifier.offset {
                displacement((slot * (position() + .5f) - diameter / 2).roundToPx())
            }.size(diameter).background(disc, CircleShape))
            DockPage.entries.forEachIndexed { index, page ->
                fun weight() = (1f - abs(index - position())).coerceIn(0f, 1f)
                val cell = if (rail) Modifier.size(54.dp, slot) else Modifier.size(slot, 54.dp)
                val interactions = remember { MutableInteractionSource() }
                val pressed by interactions.collectIsPressedAsState()
                val focused by interactions.collectIsFocusedAsState()
                Box(
                    modifier = cell.offset { displacement((slot * index).roundToPx()) }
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
                                onTab(index)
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
                            val motion = navigation.motions[index]
                            val phase = navigation.phase(index)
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