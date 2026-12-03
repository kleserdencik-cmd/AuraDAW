package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.AUX_BUS_ID_BASE
import com.example.audio.MASTER_BUS_ID
import com.example.data.AuxBusEntity
import com.example.data.BusInsertFxSlot
import com.example.data.MidiFxSlot
import com.example.data.PanMode
import com.example.data.ProjectSnapshot
import com.example.data.TrackWithDetails
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.VuGreen
import com.example.ui.theme.VuOrange
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.VuRed
import com.example.ui.theme.VuYellow
import com.example.ui.theme.trackColorForIndex
import com.example.viewmodel.PluginDetailsTarget
import java.util.Locale
import kotlin.math.log10

/**
 * Helper formatting peak amplitude into dBFS readout for Mixer Level Meter Bridge & Peak Displays (Guide pp. 336-339).
 */
fun formatPeakDb(linear: Float): String {
    if (linear <= 0.0005f) return "-∞"
    val db = (20.0 * log10(linear.toDouble())).toFloat()
    return if (db >= 0f) String.format(Locale.US, "+%.1f", db)
    else String.format(Locale.US, "%.1f", db)
}

/**
 * Toggleable Level Meter Bridge displayed above the Mixer channel strips (Guide p. 336).
 * Tapping any peak readout or the strip resets all Peak Hold displays across the mixer.
 */
@Composable
fun MixerMeterBridgeStrip(
    tracks: List<TrackWithDetails>,
    auxBuses: List<AuxBusEntity>,
    liveLevels: Map<Long, Float>,
    peakHolds: Map<Long, Float>,
    onResetAllPeakHolds: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(StudioObsidian)
            .border(1.dp, StudioBorder)
            .horizontalScroll(rememberScrollState())
            .clickable { onResetAllPeakHolds() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("mixer_meter_bridge"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tracks.forEach { tw ->
            MeterBridgeCell(
                label = tw.track.name,
                accent = trackColorForIndex(tw.track.colorIndex),
                level = liveLevels[tw.track.id] ?: 0f,
                peak = peakHolds[tw.track.id] ?: 0f
            )
        }
        auxBuses.sortedBy { it.busIndex }.forEach { bus ->
            val key = AUX_BUS_ID_BASE - bus.busIndex
            MeterBridgeCell(
                label = "Aux ${bus.busIndex}",
                accent = StudioCyan,
                level = liveLevels[key] ?: 0f,
                peak = peakHolds[key] ?: 0f
            )
        }
        MeterBridgeCell(
            label = "Stereo Out",
            accent = StudioPlayGreen,
            level = liveLevels[MASTER_BUS_ID] ?: 0f,
            peak = peakHolds[MASTER_BUS_ID] ?: 0f
        )
    }
}

@Composable
private fun MeterBridgeCell(
    label: String,
    accent: Color,
    level: Float,
    peak: Float
) {
    val isClipped = peak >= 0.99f
    val isHot = peak >= 0.85f && !isClipped
    val peakBg = when {
        isClipped -> StudioDangerRed
        isHot -> VuOrange
        else -> StudioLcdBg
    }
    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(StudioPanel)
            .border(1.dp, if (isClipped) StudioDangerRed else StudioBorder, RoundedCornerShape(4.dp))
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = formatPeakDb(peak),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = if (isClipped || isHot) Color.Black else Color(0xFFD6E0EC),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(2.dp))
                .background(peakBg)
                .padding(horizontal = 3.dp, vertical = 1.dp),
            maxLines = 1
        )
        Spacer(Modifier.height(3.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
        ) {
            val barW = (size.width - 3.dp.toPx()) / 2f
            val h = size.height
            // Background wells
            drawRect(color = StudioLcdBg, topLeft = Offset(0f, 0f), size = Size(barW, h))
            drawRect(color = StudioLcdBg, topLeft = Offset(barW + 3.dp.toPx(), 0f), size = Size(barW, h))
            val lvlClamped = level.coerceIn(0f, 1.1f)
            val fillH = (h * (lvlClamped / 1.1f)).coerceIn(0f, h)
            val fillColor = when {
                lvlClamped >= 0.99f -> VuRed
                lvlClamped >= 0.85f -> VuOrange
                lvlClamped >= 0.65f -> VuYellow
                else -> VuGreen
            }
            if (fillH > 0.5f) {
                drawRect(color = fillColor, topLeft = Offset(0f, h - fillH), size = Size(barW, fillH))
                drawRect(color = fillColor, topLeft = Offset(barW + 3.dp.toPx(), h - fillH * 0.96f), size = Size(barW, fillH * 0.96f))
            }
            // Peak hold line
            val pkY = (h * (1f - (peak.coerceIn(0f, 1.1f) / 1.1f))).coerceIn(0f, h - 1f)
            if (peak > 0.02f) {
                drawLine(
                    color = if (isClipped) VuRed else Color.White,
                    start = Offset(0f, pkY),
                    end = Offset(size.width, pkY),
                    strokeWidth = 1.5.dp.toPx()
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(accent)
        )
        Text(
            text = label,
            fontSize = 8.sp,
            color = Color(0xFFB4C0CE),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Left Channel Strip Type Filter menu (Guide p. 333): Audio, Instrument, Aux, Output, Master, Utility.
 */
@Composable
fun MixerTypeFilterMenu(
    expanded: Boolean,
    selectedTypes: Set<String>,
    onToggleType: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val allTypes = listOf("Audio", "Instrument", "Aux", "Output", "Master", "Utility")
    StudioGlassDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        title = "Типы каналов",
        accentRim = StudioCyan
    ) {
        allTypes.forEach { t ->
            val checked = t in selectedTypes
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = if (checked) StudioCyan else Color.Transparent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(t, fontSize = 12.sp, color = StudioTextPrimary)
                    }
                },
                onClick = { onToggleType(t) },
                modifier = Modifier.testTag("mixer_type_filter_$t")
            )
        }
    }
}

/**
 * Right Channel Strip Component Filter menu (Guide p. 334).
 */
@Composable
fun MixerComponentFilterMenu(
    expanded: Boolean,
    selectedComponents: Set<String>,
    onToggleComponent: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val allComponents = listOf(
        "MIDI FX", "Input/Inst", "Output", "Audio FX", "Sends", "Auto", "Pan", "Fader", "R/I"
    )
    StudioGlassDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        title = "Секции канала",
        accentRim = StudioPlayGreen
    ) {
        allComponents.forEach { comp ->
            val checked = comp in selectedComponents
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = if (checked) StudioCyan else Color.Transparent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(comp, fontSize = 12.sp, color = StudioTextPrimary)
                    }
                },
                onClick = { onToggleComponent(comp) },
                modifier = Modifier.testTag("mixer_comp_filter_$comp")
            )
        }
    }
}

/**
 * Compact Stereo Pan / Balance Dial rendered on each channel strip.
 * Turns ORANGE when Stereo Pan spread is negative (L/R channels inverted, Guide p. 338).
 */
@Composable
fun MixerPanDialBadge(
    pan: Float,
    panMode: PanMode,
    spread: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isInverted = panMode == PanMode.STEREO_PAN && spread < 0f
    val ringColor = when {
        isInverted -> VuOrange
        panMode == PanMode.STEREO_PAN -> StudioPlayGreen
        else -> StudioCyan
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .appleBouncyClick(glowColor = ringColor, onClick = onClick)
            .padding(2.dp)
            .testTag("mixer_pan_dial"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(modifier = Modifier.size(28.dp)) {
            val stroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
            val pad = 3.dp.toPx()
            val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
            drawArc(
                color = StudioBorder,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(pad, pad),
                size = arcSize,
                style = stroke
            )
            if (panMode == PanMode.STEREO_PAN) {
                val centerAngle = 270f + pan.coerceIn(-1f, 1f) * 90f
                val halfSpan = (kotlin.math.abs(spread).coerceIn(0.05f, 1f) * 90f)
                drawArc(
                    color = ringColor,
                    startAngle = centerAngle - halfSpan,
                    sweepAngle = halfSpan * 2f,
                    useCenter = false,
                    topLeft = Offset(pad, pad),
                    size = arcSize,
                    style = stroke
                )
            } else {
                val sweep = pan.coerceIn(-1f, 1f) * 135f
                drawArc(
                    color = ringColor,
                    startAngle = 270f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(pad, pad),
                    size = arcSize,
                    style = stroke
                )
            }
            // Center dot
            drawCircle(color = StudioPanelHigh, radius = 6.dp.toPx())
        }
        val panInt = (pan * 64f).toInt()
        val label = when {
            isInverted -> "INV"
            panInt == 0 -> "C"
            panInt < 0 -> "${panInt}L"
            else -> "+${panInt}R"
        }
        Text(
            text = label,
            fontSize = 8.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isInverted) VuOrange else Color(0xFFB4C0CE),
            maxLines = 1
        )
    }
}

/**
 * Dialog for editing Balance vs Stereo Pan + Spread (Guide pp. 337-338).
 * Negative spread turns the ring orange and inverts Left/Right stereo channels.
 */
@Composable
fun StereoPanEditorDialog(
    title: String,
    initialPan: Float,
    initialMode: PanMode,
    initialSpread: Float,
    onApply: (pan: Float, mode: PanMode, spread: Float) -> Unit,
    onDismiss: () -> Unit
) {
    var pan by remember(initialPan) { mutableFloatStateOf(initialPan) }
    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var spread by remember(initialSpread) { mutableFloatStateOf(initialSpread) }

    val isInverted = mode == PanMode.STEREO_PAN && spread < 0f

    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = if (isInverted) VuOrange else StudioCyan,
        maxWidth = 440.dp,
        title = {
            Text(
                text = "Панорама — $title",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidSlidingPillRow(
                    options = PanMode.entries.toList(),
                    selectedIndex = PanMode.entries.indexOf(mode).coerceAtLeast(0),
                    onSelect = { _, m -> mode = m },
                    accent = StudioCyan,
                    modifier = Modifier.fillMaxWidth()
                ) { _, m, active ->
                    Text(
                        text = m.label,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) StudioCyan else Color(0xFFCBD5E1),
                        modifier = Modifier.testTag("pan_mode_${m.name}")
                    )
                }

                // Live visual Stereo Pan ring
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    MixerPanDialBadge(
                        pan = pan,
                        panMode = mode,
                        spread = spread,
                        onClick = {}
                    )
                }

                Column {
                    val panInt = (pan * 64f).toInt()
                    val panStr = when {
                        panInt == 0 -> "Center (0)"
                        panInt < 0 -> "${panInt} Left"
                        else -> "+$panInt Right"
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Позиция (Pan)", fontSize = 11.sp, color = Color(0xFFB4C0CE))
                        Text(panStr, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioCyan)
                    }
                    Slider(
                        value = pan,
                        onValueChange = { pan = it },
                        valueRange = -1f..1f,
                        colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
                    )
                }

                if (mode == PanMode.STEREO_PAN) {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Ширина (Spread)", fontSize = 11.sp, color = Color(0xFFB4C0CE))
                            Text(
                                text = if (isInverted) "${(spread * 100).toInt()}% (L↔R Inverted)" else "${(spread * 100).toInt()}%",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isInverted) VuOrange else StudioPlayGreen
                            )
                        }
                        Slider(
                            value = spread,
                            onValueChange = { spread = it },
                            valueRange = -1f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = if (isInverted) VuOrange else StudioPlayGreen,
                                activeTrackColor = if (isInverted) VuOrange else StudioPlayGreen
                            )
                        )
                        if (isInverted) {
                            Text(
                                text = "Отрицательный Spread инвертирует каналы L/R",
                                fontSize = 10.sp,
                                color = VuOrange
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = {
                    pan = 0f
                    spread = 1f
                }) { Text("Центр", color = Color(0xFF94A3B8)) }
                TextButton(
                    onClick = {
                        onApply(pan, mode, spread)
                        onDismiss()
                    },
                    modifier = Modifier.testTag("pan_dialog_apply")
                ) { Text("Применить", color = StudioCyan) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена", color = Color(0xFF94A3B8)) }
        }
    )
}

/**
 * Compact inline Mixer Plug-in Mini-View banner (Guide p. 340) allowing quick tweaking without leaving the Mixer.
 */
@Composable
fun MixerPluginMiniViewBanner(
    target: PluginDetailsTarget,
    snapshot: ProjectSnapshot,
    onUpdateTrackFx: (com.example.data.TrackEffectEntity) -> Unit,
    onUpdateMidiFx: (Long, MidiFxSlot) -> Unit,
    onUpdateAuxFx: (Int, BusInsertFxSlot) -> Unit,
    onUpdateOutputFx: (BusInsertFxSlot) -> Unit,
    onOpenFullDetails: (PluginDetailsTarget) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var title = ""
    var p1Label = "P1"; var p2Label = "P2"; var p3Label = "P3"
    var p1 = 0.5f; var p2 = 0.5f; var p3 = 0.5f
    var onChange: ((Float, Float, Float) -> Unit)? = null

    when (target) {
        is PluginDetailsTarget.TrackAudioFx -> {
            val fx = snapshot.tracks.firstOrNull { it.track.id == target.trackId }?.effects?.firstOrNull { it.id == target.effectId }
            if (fx != null) {
                val desc = fx.descriptor()
                val specs = desc.quickTileParams()
                val vals = fx.paramsMap()
                title = desc.name
                p1Label = specs.getOrNull(0)?.name ?: "P1"
                p2Label = specs.getOrNull(1)?.name ?: "P2"
                p3Label = specs.getOrNull(2)?.name ?: "P3"
                p1 = specs.getOrNull(0)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: fx.param1
                p2 = specs.getOrNull(1)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: fx.param2
                p3 = specs.getOrNull(2)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: fx.param3
                onChange = { a, b, c ->
                    val updated = buildMap {
                        specs.getOrNull(0)?.let { put(it.id, it.denormalize(a)) }
                        specs.getOrNull(1)?.let { put(it.id, it.denormalize(b)) }
                        specs.getOrNull(2)?.let { put(it.id, it.denormalize(c)) }
                    }
                    onUpdateTrackFx(fx.withParams(updated))
                }
            }
        }
        is PluginDetailsTarget.TrackMidiFx -> {
            val tr = snapshot.tracks.firstOrNull { it.track.id == target.trackId }?.track
            val slot = tr?.let { MidiFxSlot.parseList(it.midiFxJson).firstOrNull { m -> m.id == target.midiFxId } }
            if (slot != null) {
                title = "MIDI FX: ${slot.type.displayName}"
                p1Label = slot.type.p1Label; p2Label = slot.type.p2Label; p3Label = slot.type.p3Label
                p1 = slot.param1; p2 = slot.param2; p3 = slot.param3
                onChange = { a, b, c -> onUpdateMidiFx(target.trackId, slot.copy(param1 = a, param2 = b, param3 = c)) }
            }
        }
        is PluginDetailsTarget.AuxAudioFx -> {
            val bus = snapshot.auxBuses.firstOrNull { it.busIndex == target.busIndex }
            val slot = bus?.let { BusInsertFxSlot.parseList(it.effectsJson).firstOrNull { s -> s.id == target.slotId } }
            if (slot != null) {
                val desc = slot.descriptor()
                val specs = desc.quickTileParams()
                val vals = slot.paramsMap()
                title = "Aux ${target.busIndex}: ${desc.name}"
                p1Label = specs.getOrNull(0)?.name ?: "P1"
                p2Label = specs.getOrNull(1)?.name ?: "P2"
                p3Label = specs.getOrNull(2)?.name ?: "P3"
                p1 = specs.getOrNull(0)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: slot.param1
                p2 = specs.getOrNull(1)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: slot.param2
                p3 = specs.getOrNull(2)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: slot.param3
                onChange = { a, b, c ->
                    val updated = buildMap {
                        specs.getOrNull(0)?.let { put(it.id, it.denormalize(a)) }
                        specs.getOrNull(1)?.let { put(it.id, it.denormalize(b)) }
                        specs.getOrNull(2)?.let { put(it.id, it.denormalize(c)) }
                    }
                    onUpdateAuxFx(target.busIndex, slot.withParams(updated))
                }
            }
        }
        is PluginDetailsTarget.OutputAudioFx -> {
            val slot = BusInsertFxSlot.parseList(snapshot.project.outputFxJson).firstOrNull { it.id == target.slotId }
            if (slot != null) {
                val desc = slot.descriptor()
                val specs = desc.quickTileParams()
                val vals = slot.paramsMap()
                title = "Master: ${desc.name}"
                p1Label = specs.getOrNull(0)?.name ?: "P1"
                p2Label = specs.getOrNull(1)?.name ?: "P2"
                p3Label = specs.getOrNull(2)?.name ?: "P3"
                p1 = specs.getOrNull(0)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: slot.param1
                p2 = specs.getOrNull(1)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: slot.param2
                p3 = specs.getOrNull(2)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: slot.param3
                onChange = { a, b, c ->
                    val updated = buildMap {
                        specs.getOrNull(0)?.let { put(it.id, it.denormalize(a)) }
                        specs.getOrNull(1)?.let { put(it.id, it.denormalize(b)) }
                        specs.getOrNull(2)?.let { put(it.id, it.denormalize(c)) }
                    }
                    onUpdateOutputFx(slot.withParams(updated))
                }
            }
        }
        is PluginDetailsTarget.TrackInstrument -> {
            val tr = snapshot.tracks.firstOrNull { it.track.id == target.trackId }?.track
            if (tr != null) {
                val desc = tr.instrumentDescriptor()
                val specs = desc.quickTileParams()
                val vals = tr.instrumentParamsMap()
                title = "${desc.name}: ${tr.name}"
                p1Label = specs.getOrNull(0)?.name ?: "P1"
                p2Label = specs.getOrNull(1)?.name ?: "P2"
                p3Label = specs.getOrNull(2)?.name ?: "P3"
                p1 = specs.getOrNull(0)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: 0.5f
                p2 = specs.getOrNull(1)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: 0.5f
                p3 = specs.getOrNull(2)?.let { it.normalize(vals[it.id] ?: it.defaultValue) } ?: 0.5f
            }
        }
    }

    if (title.isEmpty()) return

    Row(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassBar(accentTint = StudioCyan)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag("mixer_plugin_mini_view"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = StudioCyan,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(120.dp)
        )
        val callback = onChange
        if (callback != null) {
            MiniParamSlider(label = p1Label, value = p1, onValueChange = { callback(it, p2, p3) }, modifier = Modifier.weight(1f))
            MiniParamSlider(label = p2Label, value = p2, onValueChange = { callback(p1, it, p3) }, modifier = Modifier.weight(1f))
            MiniParamSlider(label = p3Label, value = p3, onValueChange = { callback(p1, p2, it) }, modifier = Modifier.weight(1f))
        } else {
            Spacer(Modifier.weight(1f))
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .liquidGlassCapsule(selected = true, accent = StudioCyan)
                .appleBouncyClick { onOpenFullDetails(target) }
                .testTag("mixer_mini_open_details"),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.OpenInFull, contentDescription = "Открыть детали плагина", tint = StudioCyan, modifier = Modifier.size(16.dp))
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .liquidGlassCapsule()
                .appleBouncyClick(onClick = onClose)
                .testTag("mixer_mini_close"),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Close, contentDescription = "Закрыть мини-вид", tint = Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun MiniParamSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 9.sp, color = Color(0xFFB4C0CE), maxLines = 1)
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f).height(24.dp),
            colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
        )
        Text("${(value * 100).toInt()}%", fontSize = 9.sp, color = Color.White, modifier = Modifier.width(28.dp))
    }
}

/**
 * Dialog for batch renaming multi-selected Mixer Channel Strips.
 */
@Composable
fun BatchRenameStripsDialog(
    selectedCount: Int,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("Track") }
    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioCyan,
        title = { Text("Переименовать каналы ($selectedCount)", style = MaterialTheme.typography.titleMedium, color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Все выбранные каналы получат автонумерацию (например: Vox 1, Vox 2…)",
                    fontSize = 11.sp,
                    color = Color(0xFF94A3B8)
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Базовое имя") },
                    modifier = Modifier.fillMaxWidth().testTag("batch_rename_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isNotBlank()) onRename(name.trim())
                    onDismiss()
                },
                modifier = Modifier.testTag("batch_rename_confirm")
            ) { Text("Применить", color = StudioCyan) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена", color = Color(0xFF94A3B8)) }
        }
    )
}
