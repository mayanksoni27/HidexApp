package com.privacyvault.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Full-width highlight card used at the top of the Backup and App-updates screens:
 * icon badge, a title, a subtitle and an optional status line below a divider.
 */
@Composable
fun HeroCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    footer: (@Composable () -> Unit)? = null
) {
    val onColor = MaterialTheme.colorScheme.onPrimaryContainer
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(onColor.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) { Icon(icon, null, Modifier.size(30.dp), tint = onColor) }
                Column(Modifier.padding(start = 16.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = onColor)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = onColor.copy(alpha = 0.85f))
                }
            }
            if (footer != null) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = onColor.copy(alpha = 0.2f))
                Spacer(Modifier.height(12.dp))
                footer()
            }
        }
    }
}
