package com.tchello.edisciplinas.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineStart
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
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

private enum class DockPage(val title: String, val slot: Int) {
    Today("Hoje", 0), Courses("Disciplinas", 1), Library("Biblioteca", 2), Settings("Ajustes", 3),
}

internal val pageSpring = spring<Float>(dampingRatio = .88f, stiffness = 455f)

/** One controller for the rail, compact dock, Back, links and physical shelf pages. */
internal class StudyPager(val pager: PagerState, private val scope: CoroutineScope) {
    private val arrivals = DockArrivals(pager.settledPage, ::play)
    var confirmed by mutableIntStateOf(pager.settledPage)
        private set
    val reduced get() = scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val glyphs = DockPage.entries.map { FamilyGlyph(it.slot) }
    private var motion by mutableStateOf(DockMotion())
    private var playing by mutableIntStateOf(-1)
    private var cycle: Job? = null
    private var travel: Job? = null
    private var destination: Int? = null

    fun phase(index: Int) = if (index == playing && !reduced) motion.phase else 0f

    fun silence() {
        playing = -1
        cycle?.cancel()
    }

    private fun play(index: Int) {
        if (!shouldPlay(index, playing, cycle?.isActive == true, reduced)) return
        silence()
        playing = index
        // A rapid A→B→A must not inherit A's cancelling animator or its last frame.
        val next = DockMotion()
        motion = next
        cycle = scope.launch(start = CoroutineStart.UNDISPATCHED) { next.play(glyphs[index]) }
    }

    fun move(page: Int, fromDock: Boolean = false) {
        // A shortcut may already be moving here. Coalesce travel, not the first dock tap.
        val index = arrivals.tap(page, fromDock)
        if (travel?.isActive == true && destination == page) return
        if (!fromDock && playing != index) silence()
        if (atRest() && page == confirmed && travel?.isActive != true) {
            observe(page, true)
            return
        }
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
        silence()
        arrivals.beginDrag()
    }

    fun released() {
        arrivals.release()
        if (atRest()) observe(pager.settledPage, true)
    }

    // A residual fraction of one pixel is not a second drag. Foundation owns settledPage.
    fun atRest() = !pager.isScrollInProgress &&
        abs(pager.currentPageOffsetFraction) * (pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing) <= 1f

    suspend fun jump(page: Int) {
        travel?.cancel()
        silence()
        arrivals.tap(page, fromDock = false)
        pager.scrollToPage(page)
    }

    fun cancel() {
        travel?.cancel()
        silence()
        pager.requestScrollToPage(arrivals.cancel())
    }

    fun observe(page: Int, idle: Boolean) {
        arrivals.frame(page, idle)
        if (confirmed != arrivals.confirmed) {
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

// Reserve four independently rounded cells, not one rounded 192 dp span.
@Composable
private fun minimumSlotDp() = with(LocalDensity.current) { maxOf(48f, 48.dp.roundToPx().toDp().value) }

/** Same four targets, alignment, pressure, glyphs and disk in either orientation. */
@Composable
internal fun FamilyDock(navigation: StudyPager, onTab: (Int) -> Unit, modifier: Modifier = Modifier,
                        rail: Boolean = false) {
    if (rail) {
        DockCapsule(navigation, onTab, modifier.width(dockThicknessDp.dp).height(286.dp), rail = true)
    } else {
        BoxWithConstraints(modifier.widthIn(max = 286.dp).fillMaxWidth().height(dockThicknessDp.dp)) {
            val length = dockContentDp(maxWidth.value, minimumSlotDp()).dp
            val viewport = if (length > maxWidth) Modifier.horizontalScroll(rememberScrollState()) else Modifier
            DockCapsule(navigation, onTab, viewport.width(length).height(dockThicknessDp.dp), rail = false)
        }
    }
}

@Composable
private fun DockCapsule(navigation: StudyPager, onTab: (Int) -> Unit, modifier: Modifier, rail: Boolean) {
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
        modifier = modifier,
        shape = CircleShape,
        color = if (dark) colors.surfaceContainerHigh else colors.surfaceContainer,
        shadowElevation = 0.dp,
    ) {
        // Sibling cells receive different pointer subsets. Latch a second finger at
        // their common ancestor until the next gesture, including the last UP.
        var multiple by remember { mutableStateOf(false) }
        val group = Modifier.selectableGroup().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(false, PointerEventPass.Initial)
                multiple = currentEvent.changes.size > 1
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size > 1) multiple = true
                } while (event.changes.any { it.pressed })
            }
        }
        BoxWithConstraints(group, contentAlignment = if (rail) Alignment.TopCenter else Alignment.CenterStart) {
            val length = if (rail) maxHeight else maxWidth
            val inset = dockInsetDp(length.value, minimumSlotDp()).dp
            val slot = (length - inset * 2) / DockPage.entries.size
            val diameter = minOf(51.dp, slot)
            fun displacement(px: Int) = if (rail) IntOffset(0, px) else IntOffset(px, 0)
            Box(Modifier.offset {
                displacement((inset + slot * (position() + .5f) - diameter / 2).roundToPx())
            }.size(diameter).background(disc, CircleShape))
            DockPage.entries.forEachIndexed { index, page ->
                fun weight() = (1f - abs(index - position())).coerceIn(0f, 1f)
                val cell = if (rail) Modifier.size(54.dp, slot) else Modifier.size(slot, 54.dp)
                val interactions = remember { MutableInteractionSource() }
                val keyPressed by interactions.collectIsPressedAsState()
                var down by remember { mutableStateOf(false) }
                val pressed = (down && !multiple) || (keyboard && keyPressed)
                val focused by interactions.collectIsFocusedAsState()
                Box(
                    modifier = cell.offset { displacement((inset + slot * index).roundToPx()) }
                        // Observe DOWN before selectable; never consume the pager's gestures.
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val first = awaitFirstDown(false, PointerEventPass.Initial)
                                val guard = DockTapGuard(viewConfiguration.touchSlop)
                                down = !multiple
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val point = event.changes.singleOrNull()
                                        down = guard.track(
                                            single = !multiple && point != null && point.id == first.id,
                                            inside = point != null && !point.isConsumed &&
                                                point.position.x >= 0f && point.position.x < size.width &&
                                                point.position.y >= 0f && point.position.y < size.height,
                                            distance = point?.let { (it.position - first.position).getDistance() } ?: 0f,
                                        )
                                        if (guard.consumeUp) event.changes.forEach {
                                            if (it.previousPressed && !it.pressed) it.consume()
                                        }
                                        if (event.changes.none { it.pressed }) break
                                        // Leave MOVE and the scrolling parent's velocity sample alone.
                                        if (awaitPointerEvent(PointerEventPass.Final).changes.any {
                                                it.previousPressed && it.pressed && it.isConsumed
                                            }) {
                                            guard.scrollClaimed()
                                            down = false
                                        }
                                    }
                                } finally { down = false }
                            }
                        }
                        .drawBehind {
                            if (keyboard && focused) drawCircle(colors.onSurface,
                                radius = size.minDimension / 2 - 2.dp.toPx(), style = Stroke(2.dp.toPx()))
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
                            drawIntoCanvas { canvas ->
                                navigation.glyphs[index].draw(canvas.nativeCanvas, size.minDimension,
                                    tint.toArgb(), navigation.phase(index), layoutDirection == LayoutDirection.Rtl)
                            }
                        }
                        if (page == DockPage.Settings) UpdateDot(Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        }
    }
}
