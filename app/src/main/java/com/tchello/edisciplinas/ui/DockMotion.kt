package com.tchello.edisciplinas.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.unit.LayoutDirection

internal enum class DockPart(val duration: Int) {
    Day(510), Tassel(690), Lines(570), Tooth(390)
}

/** The painter owns both endpoints. Never rewind a partly engaged tooth on rapid taps. */
internal class DockMotion(private val icon: ImageVector, private val part: DockPart) {
    private val clock = Animatable(0f)
    val phase get() = clock.value

    suspend fun play() {
        if (clock.isRunning) return
        clock.snapTo(0f)
        clock.animateTo(1f, tween(part.duration, easing = LinearEasing))
    }

    suspend fun reset() = clock.snapTo(0f)

    // Material Rounded 1.7.8: each of these vectors has one compound path,
    // absolute moves and closed contours. Keep the original curves, even for holes.
    private val contours = buildList<Path> {
        val nodes = (icon.root[0] as VectorPath).pathData
        var start = 0
        nodes.forEachIndexed { i, node ->
            if (node == PathNode.Close) {
                add(nodes.subList(start, i + 1).toPath())
                start = i + 1
            }
        }
    }
    private val mask = if (part == DockPart.Tassel) Path().apply {
        addRect(Rect(21f, 10.09f, 24f, 18f))
    } else null
    private val fixed = Path().apply {
        when (part) {
            DockPart.Day, DockPart.Lines -> {
                addPath(contours[0])
                addPath(contours[1])
            }
            DockPart.Tassel -> {
                op(contours[1], requireNotNull(mask), PathOperation.Difference)
                addPath(contours[0])
            }
            // The bore is slightly off centre (12.04, 12); keep it stationary.
            DockPart.Tooth -> addPath(contours[1])
        }
    }
    private val tassel = mask?.let { Path.combine(PathOperation.Intersect, contours[1], it) }
    private val frame = Path()
    private val moving = Path()
    private val matrix = Matrix()

    private fun appendTransformed(source: Path) {
        moving.rewind()
        moving.addPath(source)
        moving.transform(matrix)
        frame.addPath(moving)
    }

    fun draw(scope: DrawScope, tint: Color, t: Float) = with(scope) {
        frame.rewind()
        frame.fillType = PathFillType.EvenOdd
        frame.addPath(fixed)
        when (part) {
            DockPart.Day -> {
                // Step to the neighbouring cell and drop back into today's slot.
                val step = ease(t / .42f) - ease((t - .48f) / .52f)
                val hop = 4f * step * (1f - step)
                frame.addPath(contours[2], Offset(5.5f * step, -.95f * hop))
            }
            DockPart.Tassel -> {
                val angle = when {
                    t < .22f -> 15f * ease(t / .22f)
                    t < .52f -> 15f - 23f * ease((t - .22f) / .30f)
                    t < .78f -> -8f + 11f * ease((t - .52f) / .26f)
                    else -> 3f * (1f - ease((t - .78f) / .22f))
                }
                matrix.resetToPivotedTransform(pivotX = 22f, pivotY = 10.09f, rotationZ = angle)
                moving.rewind()
                moving.addPath(requireNotNull(tassel))
                moving.transform(matrix)
                // Union rather than XOR where the two sides of the hinge overlap.
                frame.op(fixed, moving, PathOperation.Union)
            }
            DockPart.Lines -> {
                // The cutouts are stored middle, bottom, top. Clear, then write in reading order.
                for (row in 0..2) {
                    val local = t - .135f * row
                    val width = 1f - ease(local / .24f) + ease((local - .29f) / .44f)
                    if (width > 0f) {
                        matrix.resetToPivotedTransform(pivotX = 9f, scaleX = width)
                        appendTransformed(contours[when (row) { 0 -> 4; 1 -> 2; else -> 3 }])
                    }
                }
            }
            DockPart.Tooth -> {
                // Six teeth. Slow just before the detent, then seat it without reversing.
                val turn = .91f * ease(t / .76f) + .09f * ease((t - .76f) / .24f)
                matrix.resetToPivotedTransform(pivotX = 12f, pivotY = 12f, rotationZ = (360f / 6f) * turn)
                appendTransformed(contours[0])
            }
        }
        val mirror = icon.autoMirror && layoutDirection == LayoutDirection.Rtl
        val sx = size.width / icon.viewportWidth
        val sy = size.height / icon.viewportHeight
        withTransform({
            if (mirror) translate(size.width, 0f)
            scale(if (mirror) -sx else sx, sy, Offset.Zero)
        }) {
            drawPath(frame, tint)
            // Round the inside of the cut at the cord's own half-width, not a new ornament.
            if (part == DockPart.Tassel) drawCircle(tint, 1f, Offset(22f, 10.09f))
        }
    }

    private fun ease(value: Float): Float {
        val u = value.coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }
}
