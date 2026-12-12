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
    primary = Color(0xFFFF4D6D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF3D1522),
    onPrimaryContainer = Color(0xFFFFD9DE),
    secondary = Color(0xFF4DA3FF),
    onSecondary = Color(0xFF002F63),
    secondaryContainer = Color(0xFF123B66),
    onSecondaryContainer = Color(0xFFD6E8FF),
    tertiary = Color(0xFF35D0A5),
    onTertiary = Color(0xFF00382B),
    tertiaryContainer = Color(0xFF0F4536),
    onTertiaryContainer = Color(0xFFBFF5E3),
    background = Color(0xFF10141A),
    onBackground = Color(0xFFE6EAF0),
    surface = Color(0xFF171C24),
    onSurface = Color(0xFFE6EAF0),
    surfaceVariant = Color(0xFF222834),
    onSurfaceVariant = Color(0xFFA8B0BD),
    outline = Color(0xFF3A4250),
    error = Color(0xFFFFB4AB)
)

@Composable
fun FitPulseTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Dark, content = content)
}

object DayColors {
    val gym = Color(0xFFFF4D6D)
    val tennis = Color(0xFF4DA3FF)
    val rest = Color(0xFF35D0A5)
}

/** Секционная карточка с заголовком — общий блок для всех вкладок. */
@Composable
fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}
