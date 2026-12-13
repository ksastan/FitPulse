package com.fitpulse.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Dark = darkColorScheme(
    primary = Color(0xFFFF6A3D),
    onPrimary = Color(0xFF210A00),
    primaryContainer = Color(0xFF3D1522),
    onPrimaryContainer = Color(0xFFFFD9DE),
    secondary = Color(0xFF58A6FF),
    onSecondary = Color(0xFF002F63),
    secondaryContainer = Color(0xFF123B66),
    onSecondaryContainer = Color(0xFFD6E8FF),
    tertiary = Color(0xFF34D17B),
    onTertiary = Color(0xFF00382B),
    tertiaryContainer = Color(0xFF0F4536),
    onTertiaryContainer = Color(0xFFBFF5E3),
    background = Color(0xFF0E1116),
    onBackground = Color(0xFFE9EDF4),
    surface = Color(0xFF1A212C),
    onSurface = Color(0xFFE9EDF4),
    surfaceVariant = Color(0xFF222C3B),
    onSurfaceVariant = Color(0xFF97A3B8),
    outline = Color(0xFF2B3547),
    error = Color(0xFFFF5D6C)
)

@Composable
fun FitPulseTheme(content: @Composable () -> Unit) {
    val rounded = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    MaterialTheme(colorScheme = Dark, shapes = androidx.compose.material3.Shapes(
        medium = rounded, large = rounded), content = content)
}

object DayColors {
    val gym = Color(0xFFFF6A3D)
    val tennis = Color(0xFF58A6FF)
    val rest = Color(0xFF34D17B)
}

/** Секционная карточка с заголовком — общий блок для всех вкладок. */
@Composable
fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Dark.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}
