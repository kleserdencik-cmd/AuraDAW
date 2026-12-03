package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.AutoFilterConfig
import com.example.audio.AutoFilterMode
import com.example.audio.ChannelEqBand
import com.example.audio.ChannelEqConfig
import com.example.audio.CompactAmpModel
import com.example.audio.CompactAmpSimConfig
import com.example.audio.CompressorCircuit
import com.example.audio.DelayNoteGrid
import com.example.audio.EqBandKind
import com.example.audio.EqChannelMode
import com.example.audio.FilterLfoWave
import com.example.audio.ModulationFxConfig
import com.example.audio.ModulationMode
import com.example.audio.ProCompressorConfig
import com.example.audio.TapeDelayConfig
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextSecondary
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
private fun CoreFxGlassCard(
    accent: Color,
    title: String,
    subtitle: String,
    testTagName: String,
    headerAction: @Composable () -> Unit = {},
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.verticalGradient(
                    listOf(accent.copy(alpha = 0.14f), Color(0xFF10151F), Color(0xFF0A0D13))
                )
            )
            .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
            .padding(12.dp)
            .testTag(testTagName),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = accent)
                Text(subtitle, fontSize = 10.sp, color = StudioTextSecondary)
            }
            headerAction()
        }
        content()
    }
}

@Composable
private fun CoreFxChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accent.copy(alpha = 0.28f) else StudioObsidian.copy(alpha = 0.78f))
            .border(1.dp, if (selected) accent else Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(
            label,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else StudioTextSecondary
        )
    }
}

@Composable
private fun CoreFxSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    accent: Color = StudioCyan,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 10.sp, color = StudioTextSecondary)
            Text(valueText, style = MonoReadoutSmall.copy(fontSize = 10.sp), color = accent)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.height(26.dp),
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
        )
    }
}

// ==================== 1. 8-BAND CHANNEL EQ VISUALIZER ====================

@Composable
fun ChannelEqProVisualizer(
    config: ChannelEqConfig,
    onUpdate: ((ChannelEqConfig) -> ChannelEqConfig) -> Unit
) {
    val accent = StudioCyanBright
    val bands = config.bands
    val selIdx = config.selectedBandIndex.coerceIn(0, (bands.size - 1).coerceAtLeast(0))
    val selBand = bands.getOrNull(selIdx)

    fun freqToX(f: Float): Float = (ln((f.coerceIn(20f, 20000f) / 20f).toDouble()) / ln(1000.0)).toFloat().coerceIn(0f, 1f)
    fun xToFreq(x: Float): Float = (20.0 * 1000.0.pow(x.coerceIn(0f, 1f).toDouble())).toFloat()

    CoreFxGlassCard(
        accent = accent,
        title = "CHANNEL EQ · 8 BANDS",
        subtitle = "Интерактивная кривая · FFT анализатор · ${config.channelMode.label}",
        testTagName = "channel_eq_visualizer",
        headerAction = {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                CoreFxChip("Analyzer", config.analyzerEnabled, StudioPlayGreen) { onUpdate { it.copy(analyzerEnabled = !it.analyzerEnabled) } }
                CoreFxChip("Gain-Q", config.gainQCoupling, StudioSoloAmber) { onUpdate { it.copy(gainQCoupling = !it.gainQCoupling) } }
            }
        }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF0E1520), Color(0xFF070A10))))
                .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                .pointerInput(bands, selIdx) {
                    detectTapGestures { pos ->
                        val nx = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val ny = (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val nearest = bands.indices.minByOrNull { abs(freqToX(bands[it].freqHz) - nx) } ?: selIdx
                        val newGain = ((0.5f - ny) * 48f).coerceIn(-24f, 24f)
                        onUpdate { c ->
                            val list = c.bands.toMutableList()
                            list[nearest] = list[nearest].copy(enabled = true, freqHz = xToFreq(nx), gainDb = newGain)
                            c.copy(bands = list, selectedBandIndex = nearest)
                        }
                    }
                }
                .pointerInput(bands, selIdx) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val nx = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val ny = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val newGain = ((0.5f - ny) * 48f).coerceIn(-24f, 24f)
                        onUpdate { c ->
                            val list = c.bands.toMutableList()
                            if (selIdx in list.indices) {
                                list[selIdx] = list[selIdx].copy(enabled = true, freqHz = xToFreq(nx), gainDb = newGain)
                            }
                            c.copy(bands = list)
                        }
                    }
                }
        ) {
            val w = size.width; val h = size.height
            val midY = h * 0.5f
            listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f).forEach { f ->
                val gx = freqToX(f) * w
                drawLine(Color.White.copy(alpha = 0.07f), Offset(gx, 0f), Offset(gx, h), 1f)
            }
            drawLine(Color.White.copy(alpha = 0.22f), Offset(0f, midY), Offset(w, midY), 1.2f)

            if (config.analyzerEnabled) {
                val fft = Path().apply { moveTo(0f, h) }
                for (s in 0..48) {
                    val xN = s / 48f
                    val e = (0.34f + 0.20f * sin(s * 0.42f) + 0.14f * sin(s * 1.1f)) * (1f - xN * 0.35f)
                    fft.lineTo(xN * w, h - e.coerceIn(0.05f, 0.85f) * h * 0.7f)
                }
                fft.lineTo(w, h); fft.close()
                drawPath(fft, accent.copy(alpha = 0.14f))
            }

            val curve = Path()
            for (s in 0..64) {
                val xN = s / 64f
                val f = xToFreq(xN)
                var totalDb = 0f
                bands.forEach { b ->
                    if (!b.enabled) return@forEach
                    val logDist = ln((f / b.freqHz.coerceAtLeast(20f)).toDouble()).toFloat()
                    totalDb += when (b.kind) {
                        EqBandKind.HPF -> if (f < b.freqHz) -abs(logDist) * 20f else 0f
                        EqBandKind.LPF -> if (f > b.freqHz) -abs(logDist) * 20f else 0f
                        EqBandKind.LOW_SHELF -> b.gainDb / (1f + exp(logDist * 3.0).toFloat())
                        EqBandKind.HIGH_SHELF -> b.gainDb / (1f + exp(-logDist * 3.0).toFloat())
                        else -> b.gainDb * exp(-(logDist * logDist) * (b.q * 2.8f)).toFloat()
                    }
                }
                val y = (midY - (totalDb / 26f) * (h * 0.45f)).coerceIn(4f, h - 4f)
                if (s == 0) curve.moveTo(xN * w, y) else curve.lineTo(xN * w, y)
            }
            drawPath(curve, accent, style = Stroke(3.2f))

            bands.forEachIndexed { idx, b ->
                val bx = freqToX(b.freqHz) * w
                val by = (midY - (b.gainDb / 26f) * (h * 0.45f)).coerceIn(8f, h - 8f)
                val col = Color(b.kind.colorHex)
                val alpha = if (b.enabled) 1f else 0.3f
                if (idx == selIdx) drawCircle(col.copy(alpha = 0.28f), 14f, Offset(bx, by))
                drawCircle(col.copy(alpha = alpha), if (idx == selIdx) 7.5f else 5.5f, Offset(bx, by))
                drawCircle(Color.White.copy(alpha = alpha), 2.5f, Offset(bx, by))
            }
        }

        // Band selector + Stereo/Mid/Side
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            bands.forEachIndexed { idx, b ->
                CoreFxChip(b.kind.label, idx == selIdx, Color(b.kind.colorHex)) { onUpdate { it.copy(selectedBandIndex = idx) } }
            }
        }

        if (selBand != null) {
            fun editBand(fn: (ChannelEqBand) -> ChannelEqBand) {
                onUpdate { c ->
                    val list = c.bands.toMutableList()
                    if (selIdx in list.indices) list[selIdx] = fn(list[selIdx])
                    c.copy(bands = list)
                }
            }
            val bCol = Color(selBand.kind.colorHex)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                CoreFxChip("${selBand.kind.label}: ${if (selBand.enabled) "ON" else "OFF"}", selBand.enabled, bCol) {
                    editBand { it.copy(enabled = !it.enabled) }
                }
                EqChannelMode.entries.forEach { cm ->
                    CoreFxChip(cm.label, config.channelMode == cm, accent) { onUpdate { it.copy(channelMode = cm) } }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    CoreFxSlider("Frequency", "${selBand.freqHz.roundToInt()} Hz", freqToX(selBand.freqHz), 0f..1f, bCol) { v ->
                        editBand { it.copy(freqHz = xToFreq(v)) }
                    }
                    CoreFxSlider("Q Factor", String.format("%.2f", selBand.q), selBand.q, 0.3f..10f, bCol) { v ->
                        editBand { it.copy(q = v) }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    if (selBand.kind != EqBandKind.HPF && selBand.kind != EqBandKind.LPF) {
                        CoreFxSlider("Gain", "${if (selBand.gainDb >= 0f) "+" else ""}${String.format("%.1f", selBand.gainDb)} dB", selBand.gainDb, -24f..24f, bCol) { v ->
                            editBand { it.copy(gainDb = v) }
                        }
                    }
                    CoreFxSlider("Master Gain", "${if (config.masterGainDb >= 0f) "+" else ""}${String.format("%.1f", config.masterGainDb)} dB", config.masterGainDb, -18f..18f, StudioPlayGreen) { v ->
                        onUpdate { it.copy(masterGainDb = v) }
                    }
                }
            }
        }
    }
}

// ==================== 2. 3-MODE STUDIO COMPRESSOR VISUALIZER ====================

@Composable
fun ProCompressorVisualizer(
    config: ProCompressorConfig,
    onUpdate: ((ProCompressorConfig) -> ProCompressorConfig) -> Unit
) {
    val accent = when (config.circuit) {
        CompressorCircuit.CLEAN -> StudioCyanBright
        CompressorCircuit.FET -> Color(0xFF29B6F6)
        CompressorCircuit.OPTO -> Color(0xFF66BB6A)
    }

    CoreFxGlassCard(
        accent = accent,
        title = "COMPRESSOR · ${config.circuit.label.uppercase()}",
        subtitle = "Режимы Clean / FET / Opto · Параллельный Mix · Sidechain",
        testTagName = "pro_compressor_visualizer"
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            CompressorCircuit.entries.forEach { c ->
                CoreFxChip(c.label, config.circuit == c, accent) { onUpdate { it.copy(circuit = c) } }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0A0F16))
                .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
        ) {
            val w = size.width; val h = size.height
            drawLine(Color.White.copy(alpha = 0.12f), Offset(0f, h), Offset(w, 0f), 1.5f)
            val thNorm = ((config.thresholdDb + 50f) / 50f).coerceIn(0.05f, 0.95f)
            val path = Path()
            for (s in 0..40) {
                val xN = s / 40f
                val yN = if (xN <= thNorm) xN else thNorm + (xN - thNorm) / config.ratio.coerceAtLeast(1f)
                val px = xN * w; val py = h - yN.coerceIn(0f, 1f) * h
                if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path, accent, style = Stroke(3.5f))
            drawCircle(StudioSoloAmber, 5.5f, Offset(thNorm * w, h - thNorm * h))
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                CoreFxSlider("Threshold", "${config.thresholdDb.roundToInt()} dB", config.thresholdDb, -50f..0f, accent) { v -> onUpdate { it.copy(thresholdDb = v) } }
                CoreFxSlider("Ratio", "${String.format("%.1f", config.ratio)}:1", config.ratio, 1f..20f, accent) { v -> onUpdate { it.copy(ratio = v) } }
                CoreFxSlider("Make Up", "+${String.format("%.1f", config.makeUpDb)} dB", config.makeUpDb, -12f..24f, StudioPlayGreen) { v -> onUpdate { it.copy(makeUpDb = v) } }
                CoreFxSlider("Mix (Parallel)", "${(config.mix * 100).roundToInt()}%", config.mix, 0f..1f, StudioPlayGreen) { v -> onUpdate { it.copy(mix = v) } }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CoreFxSlider("Attack", "${String.format("%.1f", config.attackMs)} ms", config.attackMs, 0.5f..150f, StudioCyanBright) { v -> onUpdate { it.copy(attackMs = v) } }
                CoreFxSlider("Release", "${config.releaseMs.roundToInt()} ms", config.releaseMs, 10f..1200f, StudioCyanBright) { v -> onUpdate { it.copy(releaseMs = v) } }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    CoreFxChip("AutoGain", config.autoGain, StudioPlayGreen) { onUpdate { it.copy(autoGain = !it.autoGain) } }
                    CoreFxChip("AutoRel", config.autoRelease, accent) { onUpdate { it.copy(autoRelease = !it.autoRelease) } }
                    CoreFxChip("Limiter", config.limiterEnabled, Color(0xFFFF5252)) { onUpdate { it.copy(limiterEnabled = !it.limiterEnabled) } }
                }
            }
        }
    }
}

// ==================== 3. STEREO / TAPE DELAY VISUALIZER ====================

@Composable
fun TapeDelayVisualizer(config: TapeDelayConfig, onUpdate: ((TapeDelayConfig) -> TapeDelayConfig) -> Unit) {
    val tapeAmber = Color(0xFFFFB74D)
    CoreFxGlassCard(
        accent = tapeAmber,
        title = "STEREO / TAPE DELAY",
        subtitle = "Beat Sync · Ping-Pong · Tone · Wow & Flutter",
        testTagName = "tape_delay_visualizer",
        headerAction = {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                CoreFxChip("Sync", config.sync, tapeAmber) { onUpdate { it.copy(sync = !it.sync) } }
                CoreFxChip("Ping-Pong", config.pingPong, StudioCyanBright) { onUpdate { it.copy(pingPong = !it.pingPong) } }
                CoreFxChip("FREEZE", config.freeze, Color(0xFF00E5FF)) { onUpdate { it.copy(freeze = !it.freeze) } }
            }
        }
    ) {
        if (config.sync) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                DelayNoteGrid.entries.forEach { g ->
                    CoreFxChip(g.label, config.noteGrid == g, tapeAmber) { onUpdate { it.copy(noteGrid = g) } }
                }
            }
        } else {
            CoreFxSlider("Delay Time", "${config.delayMs.roundToInt()} ms", config.delayMs, 20f..2400f, tapeAmber) { v -> onUpdate { it.copy(delayMs = v) } }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                CoreFxSlider("Feedback", "${(config.feedback * 100).roundToInt()}%", config.feedback, 0f..0.95f, tapeAmber) { v -> onUpdate { it.copy(feedback = v) } }
                CoreFxSlider("Low Cut", "${config.lowCutHz.roundToInt()} Hz", config.lowCutHz, 20f..2000f, StudioCyan) { v -> onUpdate { it.copy(lowCutHz = v) } }
                CoreFxSlider("High Cut", "${config.highCutHz.roundToInt()} Hz", config.highCutHz, 600f..16000f, StudioCyan) { v -> onUpdate { it.copy(highCutHz = v) } }
            }
            Column(modifier = Modifier.weight(1f)) {
                CoreFxSlider("Wow", "${(config.wowIntensity * 100).roundToInt()}%", config.wowIntensity, 0f..1f, StudioCyanBright) { v -> onUpdate { it.copy(wowIntensity = v) } }
                CoreFxSlider("Flutter", "${(config.flutterIntensity * 100).roundToInt()}%", config.flutterIntensity, 0f..1f, StudioCyanBright) { v -> onUpdate { it.copy(flutterIntensity = v) } }
                CoreFxSlider("Wet Mix", "${(config.wet * 100).roundToInt()}%", config.wet, 0f..1f, StudioPlayGreen) { v -> onUpdate { it.copy(wet = v) } }
            }
        }
    }
}

// ==================== 4. AUTOFILTER VISUALIZER ====================

@Composable
fun AutoFilterVisualizer(config: AutoFilterConfig, onUpdate: ((AutoFilterConfig) -> AutoFilterConfig) -> Unit) {
    val accent = Color(0xFF00E676)
    CoreFxGlassCard(
        accent = accent,
        title = "AUTOFILTER",
        subtitle = "Резонансный фильтр с Envelope Follower, Sync LFO и Drive",
        testTagName = "autofilter_visualizer",
        headerAction = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CoreFxChip("Env", config.envOn, StudioSoloAmber) { onUpdate { it.copy(envOn = !it.envOn) } }
                CoreFxChip("LFO", config.lfoOn, StudioCyanBright) { onUpdate { it.copy(lfoOn = !it.lfoOn) } }
            }
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            AutoFilterMode.entries.forEach { m ->
                CoreFxChip(m.label, config.filterMode == m, accent) { onUpdate { it.copy(filterMode = m) } }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                CoreFxSlider("Cutoff", "${(config.cutoff * 100).roundToInt()}%", config.cutoff, 0f..1f, accent) { v -> onUpdate { it.copy(cutoff = v) } }
                CoreFxSlider("Resonance", "${(config.resonance * 100).roundToInt()}%", config.resonance, 0f..0.95f, accent) { v -> onUpdate { it.copy(resonance = v) } }
                CoreFxSlider("Drive", "${(config.drive * 100).roundToInt()}%", config.drive, 0f..1f, Color(0xFFFF7043)) { v -> onUpdate { it.copy(drive = v) } }
                CoreFxSlider("Dry Mix", "${(config.drySignal * 100).roundToInt()}%", config.drySignal, 0f..1f, StudioPlayGreen) { v -> onUpdate { it.copy(drySignal = v) } }
            }
            Column(modifier = Modifier.weight(1f)) {
                CoreFxSlider("Env → Cutoff", "${(config.envCutoffMod * 100).roundToInt()}%", config.envCutoffMod, -1f..1f, StudioSoloAmber) { v -> onUpdate { it.copy(envCutoffMod = v) } }
                CoreFxSlider("LFO → Cutoff", "${(config.lfoCutoffMod * 100).roundToInt()}%", config.lfoCutoffMod, -1f..1f, StudioCyanBright) { v -> onUpdate { it.copy(lfoCutoffMod = v) } }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    CoreFxChip(if (config.lfoSync) "Sync" else "Hz", config.lfoSync, StudioCyanBright) { onUpdate { it.copy(lfoSync = !it.lfoSync) } }
                    FilterLfoWave.entries.forEach { w ->
                        CoreFxChip(w.label, config.lfoWave == w, StudioCyanBright) { onUpdate { it.copy(lfoWave = w) } }
                    }
                }
                if (config.lfoSync) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(DelayNoteGrid.N_1_2, DelayNoteGrid.N_1_4, DelayNoteGrid.N_1_8, DelayNoteGrid.N_1_16).forEach { g ->
                            CoreFxChip(g.label, config.lfoNoteGrid == g, StudioCyan) { onUpdate { it.copy(lfoNoteGrid = g) } }
                        }
                    }
                } else {
                    CoreFxSlider("LFO Rate", "${String.format("%.1f", config.lfoRateHz)} Hz", config.lfoRateHz, 0.2f..12f, StudioCyanBright) { v -> onUpdate { it.copy(lfoRateHz = v) } }
                }
            }
        }
    }
}

// ==================== 5. MODULATION FX (Chorus / Flanger / Phaser / Tremolo) ====================

@Composable
fun ModulationFxVisualizer(
    config: ModulationFxConfig,
    onUpdate: ((ModulationFxConfig) -> ModulationFxConfig) -> Unit
) {
    val accent = when (config.mode) {
        ModulationMode.CHORUS -> StudioCyanBright
        ModulationMode.FLANGER -> Color(0xFFAB47BC)
        ModulationMode.PHASER -> Color(0xFFFF7043)
        ModulationMode.TREMOLO -> StudioSoloAmber
    }
    CoreFxGlassCard(
        accent = accent,
        title = "MODULATION FX · ${config.mode.label.uppercase()}",
        subtitle = "Единый модуль модуляции: Chorus / Flanger / Phaser / Tremolo",
        testTagName = "modulation_fx_visualizer"
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            ModulationMode.entries.forEach { m ->
                CoreFxChip(m.label, config.mode == m, accent) { onUpdate { it.copy(mode = m) } }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                CoreFxSlider("Rate", "${String.format("%.2f", config.rateHz)} Hz", config.rateHz, 0.1f..10f, accent) { v -> onUpdate { it.copy(rateHz = v) } }
                CoreFxSlider("Depth", "${(config.depth * 100).roundToInt()}%", config.depth, 0f..1f, accent) { v -> onUpdate { it.copy(depth = v) } }
            }
            Column(modifier = Modifier.weight(1f)) {
                CoreFxSlider("Feedback", "${(config.feedback * 100).roundToInt()}%", config.feedback, 0f..0.9f, StudioCyan) { v -> onUpdate { it.copy(feedback = v) } }
                CoreFxSlider("Mix", "${(config.mix * 100).roundToInt()}%", config.mix, 0f..1f, StudioPlayGreen) { v -> onUpdate { it.copy(mix = v) } }
            }
        }
    }
}

// ==================== 6. COMPACT AMP SIM (Clean / Crunch / High-Gain / Bass) ====================

@Composable
fun CompactAmpSimVisualizer(
    config: CompactAmpSimConfig,
    onUpdate: ((CompactAmpSimConfig) -> CompactAmpSimConfig) -> Unit
) {
    val accent = when (config.model) {
        CompactAmpModel.CLEAN -> StudioCyanBright
        CompactAmpModel.CRUNCH -> StudioSoloAmber
        CompactAmpModel.HIGH_GAIN -> Color(0xFFFF5252)
        CompactAmpModel.BASS -> StudioPlayGreen
    }
    CoreFxGlassCard(
        accent = accent,
        title = "COMPACT AMP SIM · ${config.model.label.uppercase()}",
        subtitle = "4 классических модели усилителя со встроенным спикер-фильтром",
        testTagName = "compact_amp_sim_visualizer"
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            CompactAmpModel.entries.forEach { m ->
                CoreFxChip(m.label, config.model == m, accent) { onUpdate { it.copy(model = m) } }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                CoreFxSlider("Gain", "${(config.gain * 100).roundToInt()}%", config.gain, 0f..1f, accent) { v -> onUpdate { it.copy(gain = v) } }
                CoreFxSlider("Bass", "${(config.bass * 100).roundToInt()}%", config.bass, 0f..1f, StudioCyan) { v -> onUpdate { it.copy(bass = v) } }
                CoreFxSlider("Mid", "${(config.mid * 100).roundToInt()}%", config.mid, 0f..1f, StudioCyan) { v -> onUpdate { it.copy(mid = v) } }
            }
            Column(modifier = Modifier.weight(1f)) {
                CoreFxSlider("Treble", "${(config.treble * 100).roundToInt()}%", config.treble, 0f..1f, StudioCyan) { v -> onUpdate { it.copy(treble = v) } }
                CoreFxSlider("Master", "${(config.master * 100).roundToInt()}%", config.master, 0f..1f, StudioPlayGreen) { v -> onUpdate { it.copy(master = v) } }
                CoreFxSlider("Reverb", "${(config.reverb * 100).roundToInt()}%", config.reverb, 0f..1f, StudioSoloAmber) { v -> onUpdate { it.copy(reverb = v) } }
            }
        }
    }
}
