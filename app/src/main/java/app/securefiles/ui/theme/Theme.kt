// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Static fallback palette (used when dynamic colour is switched off): deep slate with a teal accent.
private val FallbackDark = darkColorScheme(
    primary = Color(0xFF7FD6C8),
    onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF005045),
    onPrimaryContainer = Color(0xFF9BF2E3),
    secondary = Color(0xFFB1CCC5),
    secondaryContainer = Color(0xFF334B46),
    onSecondaryContainer = Color(0xFFCDE8E1),
    tertiary = Color(0xFFACCAE5),
    tertiaryContainer = Color(0xFF2C4A60),
    onTertiaryContainer = Color(0xFFC9E6FF),
    background = Color(0xFF101418),
    surface = Color(0xFF101418),
    surfaceContainer = Color(0xFF1B2126),
    surfaceContainerHigh = Color(0xFF252C32),
)

/**
 * Material 3 Expressive: expressive (spring based) motion scheme, the expressive
 * colour roles and the emphasised type styles all hang off this theme.
 */
@Composable
fun SecureFilesTheme(dynamicColor: Boolean, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && dark -> dynamicDarkColorScheme(context)
        dynamicColor -> dynamicLightColorScheme(context)
        dark -> FallbackDark
        else -> expressiveLightColorScheme()
    }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
