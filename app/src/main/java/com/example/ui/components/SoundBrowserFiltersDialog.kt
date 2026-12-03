package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.plugin.SoundBrowserCatalog
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule

/**
 * Logic Pro All Filters Dialog (Guide pp. 74-77):
 * Supports mutually exclusive Paired Descriptors (Analog/Digital, Bright/Dark, Cold/Warm, Soft/Aggressive)
 * plus standard single descriptors and one-tap Clear Filters.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundBrowserFiltersDialog(
    selectedDescriptors: Set<String>,
    onToggleDescriptor: (String, String?) -> Unit, // (descriptor, oppositeToClear)
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 24.dp,
        maxWidth = 460.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Фильтры Браузера (All Filters)", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)

            Text("Парные характеристики (взаимоисключающие)", style = MaterialTheme.typography.labelMedium, color = StudioCyan)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SoundBrowserCatalog.pairedDescriptors.forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(pair.left to pair.right, pair.right to pair.left).forEach { (label, opposite) ->
                            val active = label in selectedDescriptors
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .liquidGlassCapsule(selected = active, accent = StudioCyan)
                                    .appleBouncyClick { onToggleDescriptor(label, opposite) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, style = MaterialTheme.typography.labelLarge, color = if (active) StudioTextPrimary else StudioTextSecondary)
                            }
                        }
                    }
                }
            }

            Text("Дополнительные дескрипторы", style = MaterialTheme.typography.labelMedium, color = StudioLoopIndigo)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SoundBrowserCatalog.allSingleDescriptors.forEach { desc ->
                    val active = desc in selectedDescriptors
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = active, accent = StudioLoopIndigo)
                            .appleBouncyClick { onToggleDescriptor(desc, null) }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(desc, style = MaterialTheme.typography.labelMedium, color = if (active) StudioTextPrimary else StudioTextSecondary)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(onClick = onClearAll) { Text("Сбросить (${selectedDescriptors.size})") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = StudioCyan)
                ) { Text("Готово", color = StudioObsidian, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
