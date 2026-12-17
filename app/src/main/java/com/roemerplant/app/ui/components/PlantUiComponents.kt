package com.roemerplant.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(20.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        ),
        shadowElevation = 3.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            DividerDots()
            content()
        }
    }
}

@Composable
fun EditableField(
    label: String,
    value: String,
    minLines: Int = 1,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth(),
        minLines = minLines
    )
}

val HEALTH_STATUS_OPTIONS = listOf(
    "gesund",
    "leicht gestresst",
    "krank",
    "Schädlingsbefall",
    "unbekannt"
)

data class HealthStatusStyle(
    val container: Color,
    val content: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

@Composable
fun healthStatusStyle(status: String): HealthStatusStyle {
    val lower = status.lowercase()
    return when {
        listOf("krank", "schädlingsbefall", "schädlings", "pilz", "kritisch").any { lower.contains(it) } ->
            HealthStatusStyle(
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
                icon = Icons.Filled.BugReport
            )
        lower.contains("gestresst") || lower.contains("stress") || lower.contains("schwach") ->
            HealthStatusStyle(
                container = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
                content = MaterialTheme.colorScheme.tertiary,
                icon = Icons.Filled.Eco
            )
        lower.contains("unbekannt") ->
            HealthStatusStyle(
                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                content = MaterialTheme.colorScheme.onSurfaceVariant,
                icon = Icons.Filled.Eco
            )
        else ->
            HealthStatusStyle(
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer,
                icon = Icons.Filled.Eco
            )
    }
}

@Composable
fun StatusBadge(status: String, modifier: Modifier = Modifier) {
    if (status.isBlank()) return
    val style = healthStatusStyle(status)
    Surface(
        color = style.container,
        contentColor = style.content,
        shape = RoundedCornerShape(50),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(style.icon, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(status, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun HealthStatusSelector(
    selectedStatus: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.foundation.layout.FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HEALTH_STATUS_OPTIONS.forEach { option ->
            val selected = selectedStatus.equals(option, ignoreCase = true)
            val style = healthStatusStyle(option)
            Surface(
                onClick = { onSelect(option) },
                color = if (selected) style.container else MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = if (selected) style.content else MaterialTheme.colorScheme.onSurfaceVariant,
                shape = RoundedCornerShape(50),
                border = androidx.compose.foundation.BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) style.content.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(style.icon, contentDescription = null, modifier = Modifier.size(14.dp))
                    Text(option, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun DividerDots(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center
    ) {
        listOf(
            scheme.primary.copy(alpha = 0.55f),
            scheme.primary,
            scheme.primary.copy(alpha = 0.55f)
        ).forEach { color ->
            Surface(
                color = color,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .padding(horizontal = 3.dp)
                    .size(5.dp)
            ) {}
        }
    }
}

