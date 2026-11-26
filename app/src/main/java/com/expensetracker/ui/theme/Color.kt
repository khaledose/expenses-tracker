package com.expensetracker.ui.theme

import androidx.compose.ui.graphics.Color

// Ledger palette. Every Material 3 role is declared explicitly so no default
// purple can leak through an unset role. Values come from docs/DESIGN.md.

internal val LightPrimary = Color(0xFF006B57)
internal val LightOnPrimary = Color(0xFFFFFFFF)
internal val LightPrimaryContainer = Color(0xFFA6F2D8)
internal val LightOnPrimaryContainer = Color(0xFF00201A)

internal val LightSecondary = Color(0xFF4B635B)
internal val LightOnSecondary = Color(0xFFFFFFFF)
internal val LightSecondaryContainer = Color(0xFFCEE9DF)
internal val LightOnSecondaryContainer = Color(0xFF08201A)

internal val LightTertiary = Color(0xFF7A5900)
internal val LightOnTertiary = Color(0xFFFFFFFF)
internal val LightTertiaryContainer = Color(0xFFFFDF9E)
internal val LightOnTertiaryContainer = Color(0xFF261A00)

internal val LightError = Color(0xFFB3261E)
internal val LightOnError = Color(0xFFFFFFFF)
internal val LightErrorContainer = Color(0xFFF9DEDC)
internal val LightOnErrorContainer = Color(0xFF410E0B)

internal val LightBackground = Color(0xFFFBFDF9)
internal val LightOnBackground = Color(0xFF191C1A)
internal val LightSurface = Color(0xFFFBFDF9)
internal val LightOnSurface = Color(0xFF191C1A)
internal val LightSurfaceVariant = Color(0xFFDBE5DF)
internal val LightOnSurfaceVariant = Color(0xFF3F4944)

internal val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
internal val LightSurfaceContainerLow = Color(0xFFF5F8F4)
internal val LightSurfaceContainer = Color(0xFFEFF3EF)
internal val LightSurfaceContainerHigh = Color(0xFFE9EEE9)
internal val LightSurfaceContainerHighest = Color(0xFFE3E8E3)

internal val LightOutline = Color(0xFF6F7973)
internal val LightOutlineVariant = Color(0xFFBEC9C2)

internal val LightInverseSurface = Color(0xFF2E312F)
internal val LightInverseOnSurface = Color(0xFFEFF1EE)
internal val LightScrim = Color(0xFF000000)

// Roles without a DESIGN.md token, derived from the scale above.
internal val LightInversePrimary = Color(0xFF4FD8B4)
internal val LightSurfaceTint = LightPrimary
internal val LightSurfaceBright = LightSurfaceContainerLowest
internal val LightSurfaceDim = LightSurfaceContainerHighest

// Fixed roles are not tokenised in DESIGN.md. They are identical in both
// themes by contract and reuse the light container tones plus one tonal step.
internal val FixedPrimary = LightPrimaryContainer
internal val FixedPrimaryDim = Color(0xFF7ED8BD)
internal val FixedOnPrimary = LightOnPrimaryContainer
internal val FixedOnPrimaryVariant = LightPrimary

internal val FixedSecondary = LightSecondaryContainer
internal val FixedSecondaryDim = Color(0xFFB0CFC4)
internal val FixedOnSecondary = LightOnSecondaryContainer
internal val FixedOnSecondaryVariant = LightSecondary

internal val FixedTertiary = LightTertiaryContainer
internal val FixedTertiaryDim = Color(0xFFE7C167)
internal val FixedOnTertiary = LightOnTertiaryContainer
internal val FixedOnTertiaryVariant = LightTertiary

internal val DarkPrimary = Color(0xFF4FD8B4)
internal val DarkOnPrimary = Color(0xFF00382C)
internal val DarkPrimaryContainer = Color(0xFF005142)
internal val DarkOnPrimaryContainer = Color(0xFFA6F2D8)

internal val DarkSecondary = Color(0xFFB2CCC2)
internal val DarkOnSecondary = Color(0xFF1D352E)
internal val DarkSecondaryContainer = Color(0xFF334B44)
internal val DarkOnSecondaryContainer = Color(0xFFCEE9DF)

internal val DarkTertiary = Color(0xFFF5C24C)
internal val DarkOnTertiary = Color(0xFF402D00)
internal val DarkTertiaryContainer = Color(0xFF5C4200)
internal val DarkOnTertiaryContainer = Color(0xFFFFDF9E)

internal val DarkError = Color(0xFFFFB4AB)
internal val DarkOnError = Color(0xFF690005)
internal val DarkErrorContainer = Color(0xFF93000A)
internal val DarkOnErrorContainer = Color(0xFFFFDAD6)

internal val DarkBackground = Color(0xFF0E1512)
internal val DarkOnBackground = Color(0xFFE1E8E2)
internal val DarkSurface = Color(0xFF0E1512)
internal val DarkOnSurface = Color(0xFFE1E8E2)
internal val DarkSurfaceVariant = Color(0xFF3F4944)
internal val DarkOnSurfaceVariant = Color(0xFFBEC9C2)

internal val DarkSurfaceContainerLowest = Color(0xFF090F0C)
internal val DarkSurfaceContainerLow = Color(0xFF151E1A)
internal val DarkSurfaceContainer = Color(0xFF1A2420)
internal val DarkSurfaceContainerHigh = Color(0xFF24302B)
internal val DarkSurfaceContainerHighest = Color(0xFF2E3A34)

internal val DarkOutline = Color(0xFF89938D)
internal val DarkOutlineVariant = Color(0xFF3F4944)

internal val DarkInverseSurface = Color(0xFFE1E8E2)
internal val DarkInverseOnSurface = Color(0xFF2E312F)
internal val DarkScrim = Color(0xFF000000)

// Roles without a DESIGN.md token, derived from the scale above.
internal val DarkInversePrimary = Color(0xFF006B57)
internal val DarkSurfaceTint = DarkPrimary
internal val DarkSurfaceBright = DarkSurfaceContainerHighest
internal val DarkSurfaceDim = DarkSurfaceContainerLowest
