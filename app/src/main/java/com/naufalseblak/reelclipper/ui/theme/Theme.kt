package com.naufalseblak.reelclipper.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Warna merek ReelClipper: merah video (ala aplikasi editor video) di atas
// latar gelap yang bersih. Bukan ungu bawaan Material — itu yang bikin
// tampilannya terlihat seperti aplikasi asal jadi.
private val BrandRed = Color(0xFFE5484D)
private val BrandRedDark = Color(0xFFD92D20)

private val DarkColors = darkColorScheme(
    primary = BrandRed,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF7A1F22),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = Color(0xFF9DB2CE),
    background = Color(0xFF0B0E13),
    surface = Color(0xFF161A22),
    surfaceVariant = Color(0xFF232936),
    onBackground = Color(0xFFEDEFF3),
    onSurface = Color(0xFFEDEFF3),
    onSurfaceVariant = Color(0xFFB9C0CC),
    error = Color(0xFFFFB4AB)
)

private val LightColors = lightColorScheme(
    primary = BrandRedDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD6),
    onPrimaryContainer = Color(0xFF7A1F22),
    secondary = Color(0xFF44546A),
    background = Color(0xFFF7F8FA),
    surface = Color.White,
    surfaceVariant = Color(0xFFE8EBF0),
    onBackground = Color(0xFF14181F),
    onSurface = Color(0xFF14181F),
    onSurfaceVariant = Color(0xFF4A5468),
    error = Color(0xFFBA1A1A)
)

@Composable
fun ReelClipperTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
