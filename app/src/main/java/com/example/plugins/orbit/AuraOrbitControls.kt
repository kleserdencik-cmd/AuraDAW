package com.example.plugins.orbit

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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ScaleCatalog
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import kotlin.math.roundToInt

/** 4 Cosmic Neon accent colors for Rings 1..4 & Fugue Playheads 1..4 */
val ORBIT_NEON_COLORS = listOf(
    Color(0xFF22D3EE), // 1: Neon Cyan
    Color(0xFFFB923C), // 2: Neon Orange
    Color(0xFFE879F9), // 3: Neon Magenta
    Color(0xFFA3E635)  // 4: Neon Lime
)

fun midiNoteShortLabel(midiNote: Int): String {
    val n = midiNote.coerceIn(0, 127)
    val name = ScaleCatalog.NOTE_NAMES[n % 12]
    val oct = (n / 12) - 2 // Logic/AuraDAW convention: C1 = 36, C3 = 60
    val drumHint = when (n) {
        36 -> " Kick"
        37 -> " Rim"
        38 -> " Snare"
        39 -> " Clap"
        42 -> " CHH"
        45 -> " Tom"
        46 -> " OHH"
        48 -> " Perc"
        else -> ""
    }
    return "$name$oct$drumHint"
}

@Composable
internal fun OrbitLaneSelectorRow(
    mode: OrbitMode,
    selectedIndex: Int,
    rings: List<OrbitRingConfig>,
    playheads: List<FuguePlayheadConfig>,
    onSelect: (Int) -> Unit,
    onToggleMute: (Int) -> Unit,
    onToggleLock: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 4) {
            val accent = ORBIT_NEON_COLORS[i]
            val selected = i == selectedIndex
            val enabled = if (mode == OrbitMode.RINGS) rings[i].enabled else playheads[i].enabled
            val locked = if (mode == OrbitMode.RINGS) rings[i].locked else playheads[i].locked
            val badgeText = if (mode == OrbitMode.RINGS) {
                "${rings[i].hits}/${rings[i].steps}"
            } else {
                "${playheads[i].direction.shortSymbol} ${playheads[i].speed.label}"
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) accent.copy(alpha = 0.20f)
                        else Color(0xFF10141F)
                    )
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) accent else if (enabled) accent.copy(alpha = 0.32f) else StudioBorder,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onSelect(i) }
                    .padding(horizontal = 6.dp)
                    .testTag("orbit_lane_tab_$i"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(if (enabled) accent else StudioTextMuted.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${i + 1}",
                            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Black),
                            color = Color(0xFF070A10)
                        )
                    }
                    Text(
                        text = badgeText,
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = if (enabled) StudioTextPrimary else StudioTextMuted,
                        maxLines = 1
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    // Mute / Enable toggle
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (!enabled) Color(0xFFEF4444).copy(alpha = 0.32f) else Color.White.copy(alpha = 0.06f))
                            .clickable { onToggleMute(i) }
                            .testTag("orbit_lane_mute_$i"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "M",
                            style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                            color = if (!enabled) Color(0xFFFCA5A5) else StudioTextSecondary
                        )
                    }
                    // Lock from Remix toggle
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (locked) accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.06f))
                            .clickable { onToggleLock(i) }
                            .testTag("orbit_lane_lock_$i"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (locked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = if (locked) "Разблокировать от Remix" else "Заблокировать от Remix",
                            tint = if (locked) accent else StudioTextMuted,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun OrbitRingsControlsPanel(
    ringIndex: Int,
    ring: OrbitRingConfig,
    swing: Float,
    humanizeMs: Float,
    onUpdateRing: ((OrbitRingConfig) -> OrbitRingConfig) -> Unit,
    onClearManualEdits: () -> Unit,
    onSwingChange: (Float) -> Unit,
    onHumanizeChange: (Float) -> Unit
) {
    val accent = ORBIT_NEON_COLORS[ringIndex]

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1: Primary Euclidean Sliders (Steps, Hits, Rotate)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OrbitParamSliderCard(
                label = "STEPS",
                valueText = "${ring.steps}",
                value = (ring.steps - 1) / 31f,
                accent = accent,
                onValueChange = { v ->
                    val st = (1 + (v * 31f).roundToInt()).coerceIn(1, 32)
                    onUpdateRing { it.copy(steps = st, hits = it.hits.coerceAtMost(st), rotate = it.rotate % st) }
                },
                onStepDelta = { d ->
                    onUpdateRing {
                        val st = (it.steps + d).coerceIn(1, 32)
                        it.copy(steps = st, hits = it.hits.coerceAtMost(st), rotate = it.rotate % st)
                    }
                },
                modifier = Modifier.weight(1f),
                testTag = "orbit_ring_steps_slider"
            )
            OrbitParamSliderCard(
                label = "HITS",
                valueText = "${ring.hits}",
                value = if (ring.steps > 0) ring.hits.toFloat() / ring.steps.toFloat() else 0f,
                accent = accent,
                onValueChange = { v ->
                    val h = (v * ring.steps).roundToInt().coerceIn(0, ring.steps)
                    onUpdateRing { it.copy(hits = h) }
                },
                onStepDelta = { d ->
                    onUpdateRing { it.copy(hits = (it.hits + d).coerceIn(0, it.steps)) }
                },
                modifier = Modifier.weight(1f),
                testTag = "orbit_ring_hits_slider"
            )
            OrbitParamSliderCard(
                label = "ROTATE",
                valueText = "${ring.rotate}",
                value = if (ring.steps > 1) ring.rotate.toFloat() / (ring.steps - 1).toFloat() else 0f,
                accent = accent,
                onValueChange = { v ->
                    val maxR = (ring.steps - 1).coerceAtLeast(0)
                    val rot = if (maxR == 0) 0 else (v * maxR).roundToInt().coerceIn(0, maxR)
                    onUpdateRing { it.copy(rotate = rot) }
                },
                onStepDelta = { d ->
                    onUpdateRing {
                        val st = it.steps.coerceAtLeast(1)
                        it.copy(rotate = ((it.rotate + d) % st + st) % st)
                    }
                },
                modifier = Modifier.weight(1f),
                testTag = "orbit_ring_rotate_slider"
            )
        }

        // Row 2: Rate chips + Note/Melody Toggle + Note/Octave stepper
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("RATE", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
            OrbitStepRate.entries.forEach { rate ->
                val sel = ring.rate == rate
                OrbitChip(
                    label = rate.label,
                    selected = sel,
                    accent = accent,
                    onClick = { onUpdateRing { it.copy(rate = rate) } },
                    testTag = "orbit_rate_${rate.name}"
                )
            }

            Spacer(Modifier.width(4.dp))

            // Fixed Note vs Scale-Locked Melodic Mode
            OrbitChip(
                label = if (ring.melodicMode) "♪ MELODY" else "● NOTE",
                selected = ring.melodicMode,
                accent = accent,
                onClick = { onUpdateRing { it.copy(melodicMode = !it.melodicMode) } },
                testTag = "orbit_ring_melodic_toggle"
            )

            if (ring.melodicMode) {
                OrbitStepperBadge(
                    label = "OCT ${if (ring.octaveOffset >= 0) "+${ring.octaveOffset}" else "${ring.octaveOffset}"}",
                    accent = accent,
                    onDec = { onUpdateRing { it.copy(octaveOffset = (it.octaveOffset - 1).coerceIn(-2, 2)) } },
                    onInc = { onUpdateRing { it.copy(octaveOffset = (it.octaveOffset + 1).coerceIn(-2, 2)) } }
                )
            } else {
                OrbitStepperBadge(
                    label = midiNoteShortLabel(ring.midiNote),
                    accent = accent,
                    onDec = { onUpdateRing { it.copy(midiNote = (it.midiNote - 1).coerceIn(24, 96)) } },
                    onInc = { onUpdateRing { it.copy(midiNote = (it.midiNote + 1).coerceIn(24, 96)) } }
                )
            }

            if (ring.manualToggleMask != 0) {
                OrbitChip(
                    label = "Сброс ручных",
                    selected = false,
                    accent = Color(0xFFF59E0B),
                    onClick = onClearManualEdits
                )
            }
        }

        // Row 3: Prob, Ratchet (Chance + 2x/3x/4x), Gate, Vel & Global Swing/Humanize
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OrbitCompactSlider(
                label = "PROB",
                valueText = "${(ring.probability * 100f).roundToInt()}%",
                value = ring.probability,
                accent = accent,
                onValueChange = { v -> onUpdateRing { it.copy(probability = v) } },
                widthDp = 104
            )
            OrbitCompactSlider(
                label = "RATCHET",
                valueText = "${(ring.ratchetChance * 100f).roundToInt()}%",
                value = ring.ratchetChance,
                accent = accent,
                onValueChange = { v -> onUpdateRing { it.copy(ratchetChance = v) } },
                widthDp = 108
            )
            // Ratchet Count 2x / 3x / 4x
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                listOf(2, 3, 4).forEach { cnt ->
                    OrbitChip(
                        label = "${cnt}x",
                        selected = ring.ratchetCount == cnt,
                        accent = accent,
                        onClick = { onUpdateRing { it.copy(ratchetCount = cnt) } }
                    )
                }
            }
            OrbitCompactSlider(
                label = "GATE",
                valueText = "${(ring.gateLength * 100f).roundToInt()}%",
                value = ((ring.gateLength - 0.1f) / 0.9f).coerceIn(0f, 1f),
                accent = accent,
                onValueChange = { v -> onUpdateRing { it.copy(gateLength = 0.1f + v * 0.9f) } },
                widthDp = 96
            )
            OrbitCompactSlider(
                label = "VEL MAX",
                valueText = "${(ring.velMax * 127f).roundToInt()}",
                value = ((ring.velMax - 0.1f) / 0.9f).coerceIn(0f, 1f),
                accent = accent,
                onValueChange = { v ->
                    val maxV = (0.15f + v * 0.85f).coerceIn(0.15f, 1f)
                    onUpdateRing { it.copy(velMax = maxV, velMin = it.velMin.coerceAtMost(maxV)) }
                },
                widthDp = 96
            )
            OrbitCompactSlider(
                label = "SWING",
                valueText = "${(swing * 100f).roundToInt()}%",
                value = (swing / 0.75f).coerceIn(0f, 1f),
                accent = Color(0xFF38BDF8),
                onValueChange = { v -> onSwingChange(v * 0.75f) },
                widthDp = 104
            )
            OrbitCompactSlider(
                label = "HUM",
                valueText = "${humanizeMs.roundToInt()}ms",
                value = (humanizeMs / 15f).coerceIn(0f, 1f),
                accent = Color(0xFFC084FC),
                onValueChange = { v -> onHumanizeChange(v * 15f) },
                widthDp = 96
            )
        }
    }
}

@Composable
internal fun OrbitFugueControlsPanel(
    headIndex: Int,
    head: FuguePlayheadConfig,
    swing: Float,
    humanizeMs: Float,
    onUpdateHead: ((FuguePlayheadConfig) -> FuguePlayheadConfig) -> Unit,
    onSwingChange: (Float) -> Unit,
    onHumanizeChange: (Float) -> Unit,
    onClearGrid: () -> Unit
) {
    val accent = ORBIT_NEON_COLORS[headIndex]

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1: Direction & Speed chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("DIR", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
            FugueDirection.entries.forEach { dir ->
                OrbitChip(
                    label = "${dir.shortSymbol} ${dir.label}",
                    selected = head.direction == dir,
                    accent = accent,
                    onClick = { onUpdateHead { it.copy(direction = dir) } },
                    testTag = "orbit_fugue_dir_${dir.name}"
                )
            }
            Spacer(Modifier.width(6.dp))
            Text("SPEED", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
            FugueSpeed.entries.forEach { spd ->
                OrbitChip(
                    label = spd.label,
                    selected = head.speed == spd,
                    accent = accent,
                    onClick = { onUpdateHead { it.copy(speed = spd) } },
                    testTag = "orbit_fugue_speed_${spd.name}"
                )
            }
            Spacer(Modifier.width(6.dp))
            OrbitStepperBadge(
                label = "START ${head.startStep + 1}",
                accent = accent,
                onDec = { onUpdateHead { it.copy(startStep = (it.startStep + 15) % 16) } },
                onInc = { onUpdateHead { it.copy(startStep = (it.startStep + 1) % 16) } }
            )
        }

        // Row 2: Pitch / Octave Offset chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = "Сдвиг высоты",
                tint = accent,
                modifier = Modifier.size(13.dp)
            )
            Text("PITCH", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
            FuguePlayheadConfig.PITCH_OFFSETS.forEach { st ->
                val label = when {
                    st > 0 -> "+$st"
                    else -> "$st"
                }
                OrbitChip(
                    label = label,
                    selected = head.pitchOffsetSemitones == st,
                    accent = accent,
                    onClick = { onUpdateHead { it.copy(pitchOffsetSemitones = st) } },
                    testTag = "orbit_fugue_pitch_$st"
                )
            }
            Spacer(Modifier.width(6.dp))
            OrbitChip(
                label = "Очистить сетку",
                selected = false,
                accent = Color(0xFFEF4444),
                onClick = onClearGrid,
                testTag = "orbit_fugue_clear_grid"
            )
        }

        // Row 3: Prob, Vel, Swing, Humanize sliders
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OrbitCompactSlider(
                label = "PROB",
                valueText = "${(head.probability * 100f).roundToInt()}%",
                value = head.probability,
                accent = accent,
                onValueChange = { v -> onUpdateHead { it.copy(probability = v) } },
                widthDp = 112
            )
            OrbitCompactSlider(
                label = "VEL",
                valueText = "${(head.velocity * 127f).roundToInt()}",
                value = ((head.velocity - 0.2f) / 0.8f).coerceIn(0f, 1f),
                accent = accent,
                onValueChange = { v -> onUpdateHead { it.copy(velocity = 0.2f + v * 0.8f) } },
                widthDp = 112
            )
            OrbitCompactSlider(
                label = "SWING",
                valueText = "${(swing * 100f).roundToInt()}%",
                value = (swing / 0.75f).coerceIn(0f, 1f),
                accent = Color(0xFF38BDF8),
                onValueChange = { v -> onSwingChange(v * 0.75f) },
                widthDp = 104
            )
            OrbitCompactSlider(
                label = "HUM",
                valueText = "${humanizeMs.roundToInt()}ms",
                value = (humanizeMs / 15f).coerceIn(0f, 1f),
                accent = Color(0xFFC084FC),
                onValueChange = { v -> onHumanizeChange(v * 15f) },
                widthDp = 96
            )
        }
    }
}

@Composable
private fun OrbitParamSliderCard(
    label: String,
    valueText: String,
    value: Float,
    accent: Color,
    onValueChange: (Float) -> Unit,
    onStepDelta: (Int) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = ""
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF101522))
            .border(1.dp, accent.copy(alpha = 0.26f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                color = StudioTextMuted
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "−",
                    style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = StudioTextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable { onStepDelta(-1) }
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
                Text(
                    text = valueText,
                    style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Black),
                    color = accent
                )
                Text(
                    text = "+",
                    style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = StudioTextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable { onStepDelta(1) }
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .let { if (testTag.isNotEmpty()) it.testTag(testTag) else it },
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}

@Composable
private fun OrbitCompactSlider(
    label: String,
    valueText: String,
    value: Float,
    accent: Color,
    onValueChange: (Float) -> Unit,
    widthDp: Int
) {
    Column(
        modifier = Modifier
            .width(widthDp.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFF101522))
            .border(1.dp, StudioBorder, RoundedCornerShape(9.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold), color = StudioTextMuted)
            Text(valueText, style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = accent)
        }
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().height(18.dp),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}

@Composable
internal fun OrbitChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    testTag: String = ""
) {
    Box(
        modifier = Modifier
            .height(26.dp)
            .liquidGlassCapsule(active = selected, accent = accent, shape = RoundedCornerShape(8.dp))
            .appleBouncyClick(glowColor = accent, onClick = onClick)
            .padding(horizontal = 8.dp)
            .let { if (testTag.isNotEmpty()) it.testTag(testTag) else it },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = if (selected) Color.White else StudioTextSecondary
        )
    }
}

@Composable
private fun OrbitStepperBadge(
    label: String,
    accent: Color,
    onDec: () -> Unit,
    onInc: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(StudioPanel)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "−",
            style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = StudioTextPrimary,
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(StudioObsidian)
                .clickable(onClick = onDec)
                .padding(horizontal = 5.dp, vertical = 1.dp)
        )
        Text(
            text = label,
            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = accent
        )
        Text(
            text = "+",
            style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = StudioTextPrimary,
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(StudioObsidian)
                .clickable(onClick = onInc)
                .padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}
