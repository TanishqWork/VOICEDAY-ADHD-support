package dev.voiceday.design

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val Colors = lightColorScheme(
    primary = Color(0xFF842640),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE1D3),
    onPrimaryContainer = Color(0xFF441522),
    secondary = Color(0xFF56428B),
    secondaryContainer = Color(0xFFEDE6FF),
    onSecondaryContainer = Color(0xFF2D2256),
    background = Color(0xFFFFF8EF),
    onBackground = Color(0xFF231B25),
    surface = Color(0xFFFFFCF8),
    surfaceVariant = Color(0xFFF7EBE7),
    onSurface = Color(0xFF231B25),
    onSurfaceVariant = Color(0xFF625461),
    outline = Color(0xFF8F7B87),
    outlineVariant = Color(0xFFE2CFD4),
)

@Composable
fun VoiceDayTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}

@Composable
fun VoiceDayWordmark(modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(
            painter = painterResource(R.drawable.voiceday_mark),
            contentDescription = null,
            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)),
        )
        Text("VoiceDay", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}
