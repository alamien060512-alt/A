package dev.localstudio.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.localstudio.app.ui.icon
import dev.localstudio.app.ui.theme.LocalSpacing
import dev.localstudio.core.nav.Destination

/**
 * Shown for screens whose roadmap phase has not shipped. It says so plainly
 * and offers no controls, so nothing looks functional when it is not.
 */
@Composable
fun PlannedScreen(destination: Destination) {
    val s = LocalSpacing.current
    Column(
        Modifier.fillMaxSize().padding(s.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(s.sm, Alignment.CenterVertically),
    ) {
        Icon(destination.icon, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(destination.label, style = MaterialTheme.typography.titleLarge)
        Text(
            destination.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Text(
            "Not built yet. Planned for phase ${destination.phase}.",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
