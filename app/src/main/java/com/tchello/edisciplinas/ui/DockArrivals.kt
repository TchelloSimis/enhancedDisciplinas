package com.tchello.edisciplinas.ui

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

// A tap is explicit. A swipe is provisional until release and entry into its target.
internal fun dockCandidate(requested: Int?, dragging: Boolean, current: Int, target: Int): Int? =
    requested ?: current.takeIf { !dragging && it == target }

// Keep the last logical tab across drags, spring frames and Tudo ↔ Salvos.
internal fun Flow<Int?>.dockArrivals(initialPage: Int): Flow<Int> =
    filterNotNull().onStart { emit(initialPage) }.map { dockIndex(it) }.distinctUntilChanged().drop(1)