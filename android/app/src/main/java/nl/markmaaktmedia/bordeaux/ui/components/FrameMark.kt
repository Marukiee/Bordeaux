package nl.markmaaktmedia.bordeaux.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The app's mark in small: a photo with a thick white border (white in dark mode too) on a tilted card, as on the launcher icon. */
@Composable
fun FrameMark(modifier: Modifier = Modifier, size: Dp = 64.dp) {
    val colors = MaterialTheme.colorScheme
    val outer = RoundedCornerShape(size * 0.2f)
    val inner = RoundedCornerShape(size * 0.1f)
    Box(modifier.size(size * 1.2f)) {
        Box(Modifier.size(size).padding(size * 0.04f).rotate(-12f).clip(outer).background(colors.primaryContainer))
        Box(
            Modifier.padding(start = size * 0.2f, top = size * 0.2f).size(size).rotate(6f)
                .shadow(size * 0.08f, outer, clip = false).clip(outer).background(Color.White).padding(size * 0.13f),
        ) {
            Box(Modifier.fillMaxSize().clip(inner).background(Brush.verticalGradient(listOf(colors.primary, colors.onPrimaryContainer))))
        }
    }
}
