package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val AerisDarkColorScheme = darkColorScheme(
    primary = AvionicsBlue,
    onPrimary = ColorTokens.OnPrimary,
    primaryContainer = AvionicsBlueContainer,
    onPrimaryContainer = TextPrimary,
    secondary = AvionicsGreen,
    onSecondary = CockpitDeep,
    secondaryContainer = ColorTokens.SecondaryContainer,
    onSecondaryContainer = TextPrimary,
    tertiary = WarningAmber,
    onTertiary = CockpitDeep,
    error = DangerCrimson,
    onError = TextPrimary,
    background = CockpitDeep,
    onBackground = TextPrimary,
    surface = CockpitSurface,
    onSurface = TextPrimary,
    surfaceVariant = CockpitSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    outline = CockpitBorder
)

private object ColorTokens {
    val OnPrimary = androidx.compose.ui.graphics.Color(0xFF0E141A)
    val SecondaryContainer = androidx.compose.ui.graphics.Color(0xFF233830)
}

val AerisShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp)
)

@Composable
fun AerisSimTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AerisDarkColorScheme,
        typography = AerisTypography,
        shapes = AerisShapes,
        content = content
    )
}
