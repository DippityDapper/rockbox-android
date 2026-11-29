package app.dippd.music.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.dippd.music.data.prefs.Prefs
import app.dippd.music.data.prefs.ThemeMode

private val Light = lightColorScheme(primary = Color(0xFF3B5BA9), secondary = Color(0xFF8A6A00), tertiary = Color(0xFF00696E))
private val Dark = darkColorScheme(primary = Color(0xFFB0C6FF), secondary = Color(0xFFF2C14E), tertiary = Color(0xFF4FD8DF))

@Composable
fun AppTheme(prefs: Prefs = Prefs(), content: @Composable () -> Unit) {
    val dark = when (prefs.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    var colors = when {
        prefs.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    if (dark && prefs.pureBlack) {
        colors = colors.copy(background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black)
    }
    MaterialTheme(colorScheme = colors, content = content)
}
