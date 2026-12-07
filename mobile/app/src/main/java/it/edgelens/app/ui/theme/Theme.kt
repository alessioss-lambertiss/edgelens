package it.edgelens.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val EdgeLensColors = lightColorScheme(
    primary = Deep,
    onPrimary = Color.White,
    background = Paper,
    surface = Color.White,
    onSurface = Ink,
    outline = Color(0xFFB7C4CA),
    error = Danger
)

@Composable
fun EdgeLensTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EdgeLensColors,
        typography = Typography,
        content = content
    )
}