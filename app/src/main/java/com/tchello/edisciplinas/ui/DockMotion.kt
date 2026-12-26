package com.tchello.edisciplinas.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween

/** One linear clock per arrival, independent of pressure and pager physics. */
internal class DockMotion {
    private val clock = Animatable(0f)
    val phase get() = clock.value

    suspend fun play(glyph: FamilyGlyph) {
        clock.animateTo(1f, tween(glyph.durationMs, easing = LinearEasing))
    }
}
