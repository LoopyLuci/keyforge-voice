package io.loopyluci.keyforge.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color

private val DarkFallback = darkColorScheme(
    primary = Color(0xFF7D82D9),
    onPrimary = Color(0xFF060B1E),
    secondary = Color(0xFFC9B8A6),
    background = Color(0xFF060B1E),
    surface = Color(0xFF131A3A),
    onBackground = Color(0xFFFFCEAD),
    onSurface = Color(0xFFFFCEAD),
    surfaceVariant = Color(0xFF252E56),
    onSurfaceVariant = Color(0xFFC9B8A6),
    outline = Color(0xFF252E56),
    error = Color(0xFFED5B5A)
)

private val LightFallback = lightColorScheme(
    primary = Color(0xFF6668C9),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFF4EFE6),
    surface = Color(0xFFFFFCF5),
    onBackground = Color(0xFF3A2F28),
    onSurface = Color(0xFF3A2F28),
    surfaceVariant = Color(0xFFECE5D8),
    onSurfaceVariant = Color(0xFF7A6A58),
    outline = Color(0xFFDDD3C0),
    error = Color(0xFFC13B3A)
)

@Composable
fun KeyForgeTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme = if (Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) DarkFallback else LightFallback
    MaterialTheme(colorScheme = scheme, content = content)
}
