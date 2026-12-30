package de.cekay.appstore.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val StoreBgDark = Color(0xFF090D16)
val StoreSurfaceDark = Color(0xFF111827)
val StoreCardDark = Color(0xFF161F33)
val StoreCardElevated = Color(0xFF1E2942)
val StorePrimaryBlue = Color(0xFF3B82F6)
val StoreAccentCyan = Color(0xFF06B6D4)
val StoreUpdateGreen = Color(0xFF10B981)
val StoreWarningAmber = Color(0xFFF59E0B)
val StoreErrorRed = Color(0xFFEF4444)
val StoreTextPrimary = Color(0xFFF8FAFC)
val StoreTextSecondary = Color(0xFF94A3B8)

private val CeKayDarkColorScheme = darkColorScheme(
    primary = StorePrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1D355E),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = StoreAccentCyan,
    onSecondary = Color(0xFF002027),
    secondaryContainer = Color(0xFF103442),
    onSecondaryContainer = Color(0xFFCFFAFE),
    tertiary = StoreUpdateGreen,
    onTertiary = Color(0xFF002114),
    background = StoreBgDark,
    onBackground = StoreTextPrimary,
    surface = StoreSurfaceDark,
    onSurface = StoreTextPrimary,
    surfaceVariant = StoreCardDark,
    onSurfaceVariant = StoreTextSecondary,
    error = StoreErrorRed,
    onError = Color.White
)

private val CeKayTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontSize = 19.sp,
        fontWeight = FontWeight.Bold
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold
    )
)

@Composable
fun CeKayStoreTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CeKayDarkColorScheme,
        typography = CeKayTypography,
        content = content
    )
}

fun parseAccentColor(hex: String, fallback: Color = StorePrimaryBlue): Color {
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Throwable) {
        fallback
    }
}
