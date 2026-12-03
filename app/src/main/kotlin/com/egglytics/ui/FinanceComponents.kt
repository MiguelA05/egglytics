package com.egglytics.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun FinanceLine(label: String, value: String) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 260.dp || LocalDensity.current.fontScale > 1.3f
        val labelStyle = MaterialTheme.typography.bodyMedium
        val valueStyle = MaterialTheme.typography.titleMedium
        if (stacked) {
            Column {
                Text(label, color = egglyticsColors.onSurfaceVariant, style = labelStyle)
                Text(value, color = egglyticsColors.onSurface, style = valueStyle, fontWeight = FontWeight.Bold)
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), color = egglyticsColors.onSurfaceVariant, style = labelStyle)
                Text(value, Modifier.weight(1f), color = egglyticsColors.onSurface, style = valueStyle,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun FinanceNotice(message: String) {
    Surface(color = egglyticsColors.secondaryContainer, contentColor = egglyticsColors.onSecondaryContainer, shape = fieldShape) {
        Text(message, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

internal val financeActionSize = Modifier.fillMaxWidth().heightIn(min = 52.dp)
