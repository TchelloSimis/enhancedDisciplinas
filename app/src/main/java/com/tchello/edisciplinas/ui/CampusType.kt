package com.tchello.edisciplinas.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight

// Keep Material's Android font family, metrics and regular body text.
internal val campusType by lazy {
    with(Typography()) {
        copy(
            headlineLarge = headlineLarge.copy(fontWeight = FontWeight.SemiBold),
            headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold),
            headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold)
        )
    }
}
