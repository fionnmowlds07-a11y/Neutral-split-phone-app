package dev.rowcoach.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFFFFD400)
val Dim = Color(0xFF9A9A9A)
val Panel = Color(0xFF151515)
val Good = Color(0xFF3DDC84)
val Warn = Color(0xFFFF6B4A)

@Composable
fun RowCoachTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, onPrimary = Color.Black,
            background = Color.Black, onBackground = Color.White,
            surface = Color.Black, onSurface = Color.White,
            surfaceVariant = Panel, onSurfaceVariant = Color.White,
            secondary = Color.White, onSecondary = Color.Black,
            error = Warn,
        ),
        content = content,
    )
}
