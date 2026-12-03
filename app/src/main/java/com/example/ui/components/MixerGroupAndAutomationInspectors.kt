package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.AutomationPoint
import com.example.data.AutomationParams
import com.example.data.GlobalMarkerEntity
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.trackColorForIndex
import java.util.Locale



/**
 * Automation Point Inspector (Logic Pro for iPad Guide pp. 381-383):
 * Numeric Beat position, Value slider + formatted readout, Curve, S-Curve, Stepped toggle, Copy/Cut/Delete.
 */
@Composable
fun AutomationPointInspectorSection(
    paramId: String,
    selectedPoint: AutomationPoint?,
    selectedCount: Int,
    onUpdateNumeric: (beat: Double?, value: Float?, curve: Float?, sCurve: Float?, isStepped: Boolean?) -> Unit,
    onCopyPoints: (cut: Boolean) -> Unit,
    onDeletePoints: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("inspector_auto_point_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Точка автоматизации ($paramId)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioSoloAmber)
        if (selectedPoint == null) {
            Text(
                "Выберите точку на кривой автоматизации (включите вид «A» на таймлайне), чтобы изменить её точно.",
                fontSize = 11.sp,
                color = Color(0xFF94A3B8)
            )
            return
        }
        if (selectedCount > 1) {
            Text("Выбрано точек: $selectedCount", fontSize = 10.sp, color = StudioCyan)
        }

        // Beat position stepper
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Позиция (Beat)", fontSize = 11.sp, color = Color(0xFFCBD5E1))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = { onUpdateNumeric((selectedPoint.beat - 0.25).coerceAtLeast(0.0), null, null, null, null) },
                    modifier = Modifier.size(26.dp)
                ) { Icon(Icons.Default.Remove, contentDescription = "-1/16", tint = Color.White, modifier = Modifier.size(14.dp)) }
                Text(
                    String.format(Locale.US, "%.2f", selectedPoint.beat),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = StudioCyan
                )
                IconButton(
                    onClick = { onUpdateNumeric(selectedPoint.beat + 0.25, null, null, null, null) },
                    modifier = Modifier.size(26.dp)
                ) { Icon(Icons.Default.Add, contentDescription = "+1/16", tint = Color.White, modifier = Modifier.size(14.dp)) }
            }
        }

        // Value slider
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Значение", fontSize = 11.sp, color = Color(0xFFCBD5E1))
                Text(
                    AutomationParams.formatValue(paramId, selectedPoint.value),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = StudioSoloAmber
                )
            }
            Slider(
                value = selectedPoint.value,
                onValueChange = { onUpdateNumeric(null, it, null, null, null) },
                colors = SliderDefaults.colors(thumbColor = StudioSoloAmber, activeTrackColor = StudioSoloAmber),
                modifier = Modifier.testTag("auto_point_value_slider")
            )
        }

        // Exponential Curve slider
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Кривизна (Curve)", fontSize = 11.sp, color = Color(0xFFCBD5E1))
                Text(String.format(Locale.US, "%+.2f", selectedPoint.curve), fontSize = 10.sp, color = StudioCyan)
            }
            Slider(
                value = selectedPoint.curve,
                onValueChange = { onUpdateNumeric(null, null, it, null, null) },
                valueRange = -1f..1f,
                colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
            )
        }

        // S-Curve slider
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("S-Кривая (S-Curve)", fontSize = 11.sp, color = Color(0xFFCBD5E1))
                Text(String.format(Locale.US, "%+.2f", selectedPoint.sCurve), fontSize = 10.sp, color = StudioPlayGreen)
            }
            Slider(
                value = selectedPoint.sCurve,
                onValueChange = { onUpdateNumeric(null, null, null, it, null) },
                valueRange = -1f..1f,
                colors = SliderDefaults.colors(thumbColor = StudioPlayGreen, activeTrackColor = StudioPlayGreen)
            )
        }

        // Stepped toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Ступенчатая (Stepped)", fontSize = 11.sp, color = Color(0xFFCBD5E1))
            Switch(
                checked = selectedPoint.isStepped,
                onCheckedChange = { onUpdateNumeric(null, null, null, null, it) },
                colors = SwitchDefaults.colors(checkedThumbColor = StudioPlayGreen, checkedTrackColor = StudioPlayGreen.copy(alpha = 0.35f))
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            InspectorActionPill("Copy", StudioCyan, Modifier.weight(1f)) { onCopyPoints(false) }
            InspectorActionPill("Cut", StudioSoloAmber, Modifier.weight(1f)) { onCopyPoints(true) }
            InspectorActionPill("Удалить", StudioDangerRed, Modifier.weight(1f)) { onDeletePoints() }
        }
    }
}

/**
 * Marker Inspector (Logic Pro for iPad Guide pp. 397-399):
 * Name, Start Beat, Length Beats, Color swatch picker, Notes, Set Cycle / Set Cycle Rounded, Delete.
 */
@Composable
fun MarkerInspectorSection(
    marker: GlobalMarkerEntity?,
    onAddMarkerAtPlayhead: () -> Unit,
    onUpdateMarker: (GlobalMarkerEntity) -> Unit,
    onSetCycle: (GlobalMarkerEntity, Boolean) -> Unit,
    onDeleteMarker: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("inspector_marker_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Инспектор маркера", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioCyan)
        if (marker == null) {
            Text("Нет выбранного маркера. Нажмите на маркер в глобальной дорожке или создайте новый.", fontSize = 11.sp, color = Color(0xFF94A3B8))
            InspectorActionPill("+ Маркер на позиции курсора", StudioCyan, Modifier.fillMaxWidth(), onAddMarkerAtPlayhead)
            return
        }

        var nameDraft by remember(marker.id, marker.name) { mutableStateOf(marker.name) }
        var notesDraft by remember(marker.id, marker.notes) { mutableStateOf(marker.notes) }

        OutlinedTextField(
            value = nameDraft,
            onValueChange = {
                nameDraft = it
                onUpdateMarker(marker.copy(name = it))
            },
            label = { Text("Название маркера", fontSize = 10.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("marker_name_input")
        )

        // Start & Length steppers
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Начало (Beat)", fontSize = 11.sp, color = Color(0xFFCBD5E1))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = { onUpdateMarker(marker.copy(startBeat = (marker.startBeat - 1.0).coerceAtLeast(0.0))) },
                    modifier = Modifier.size(26.dp)
                ) { Icon(Icons.Default.Remove, contentDescription = "-1 Beat", tint = Color.White, modifier = Modifier.size(14.dp)) }
                Text(String.format(Locale.US, "%.1f", marker.startBeat), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioCyan)
                IconButton(
                    onClick = { onUpdateMarker(marker.copy(startBeat = marker.startBeat + 1.0)) },
                    modifier = Modifier.size(26.dp)
                ) { Icon(Icons.Default.Add, contentDescription = "+1 Beat", tint = Color.White, modifier = Modifier.size(14.dp)) }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Длина (Beats)", fontSize = 11.sp, color = Color(0xFFCBD5E1))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = { onUpdateMarker(marker.copy(lengthBeats = (marker.lengthBeats - 1.0).coerceAtLeast(1.0))) },
                    modifier = Modifier.size(26.dp)
                ) { Icon(Icons.Default.Remove, contentDescription = "-1 Beat", tint = Color.White, modifier = Modifier.size(14.dp)) }
                Text(String.format(Locale.US, "%.1f", marker.lengthBeats), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioPlayGreen)
                IconButton(
                    onClick = { onUpdateMarker(marker.copy(lengthBeats = marker.lengthBeats + 1.0)) },
                    modifier = Modifier.size(26.dp)
                ) { Icon(Icons.Default.Add, contentDescription = "+1 Beat", tint = Color.White, modifier = Modifier.size(14.dp)) }
            }
        }

        // Color swatches
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Цвет", fontSize = 11.sp, color = Color(0xFFCBD5E1))
            (0..5).forEach { ci ->
                val c = trackColorForIndex(ci)
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(c)
                        .border(if (marker.colorIndex == ci) 2.dp else 0.dp, Color.White, CircleShape)
                        .clickable { onUpdateMarker(marker.copy(colorIndex = ci)) }
                )
            }
        }

        OutlinedTextField(
            value = notesDraft,
            onValueChange = {
                notesDraft = it
                onUpdateMarker(marker.copy(notes = it))
            },
            label = { Text("Заметки", fontSize = 10.sp) },
            maxLines = 3,
            modifier = Modifier.fillMaxWidth()
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            InspectorActionPill("Set Cycle", StudioSoloAmber, Modifier.weight(1f)) { onSetCycle(marker, false) }
            InspectorActionPill("Cycle (Такты)", StudioCyan, Modifier.weight(1f)) { onSetCycle(marker, true) }
        }
        InspectorActionPill("Удалить маркер", StudioDangerRed, Modifier.fillMaxWidth()) { onDeleteMarker(marker.id) }
    }
}

@Composable
private fun InspectorActionPill(label: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = 0.18f))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}
