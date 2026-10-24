package com.olzhasstik.madplus.hub.theme

import android.graphics.Typeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

private val HubDarkColorScheme = darkColorScheme(
    primary = HubGreen,
    onPrimary = HubTextOnAccent,
    secondary = HubPurple,
    onSecondary = HubTextPrimary,
    tertiary = HubCyan,
    onTertiary = HubTextOnAccent,
    background = HubBackground,
    onBackground = HubTextPrimary,
    surface = HubSurface,
    onSurface = HubTextPrimary,
    surfaceVariant = HubSurfaceAlt,
    onSurfaceVariant = HubTextSecondary,
    outline = HubBorder,
    error = HubRed,
)

private val HubTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Black,
        fontSize = 38.sp,
        letterSpacing = (-1.6).sp,
        lineHeight = 38.sp,
    ),
    displaySmall = TextStyle(
        fontWeight = FontWeight.Black,
        fontSize = 30.sp,
        letterSpacing = (-0.8).sp,
        lineHeight = 31.sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Black,
        fontSize = 26.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.2.sp),
)

private val HubShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
)

@Composable
fun MadPlusHubTheme(content: @Composable () -> Unit) {
    // Varsayilan sistem fontu (Archivo SemiExpanded yazilari yatayda genis/"4:3" gosteriyordu).
    MaterialTheme(
        colorScheme = HubDarkColorScheme,
        typography = HubTypography,
        content = content
    )
}
