package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.math.log10
import kotlin.math.max
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.MASTER_BUS_ID
import com.example.audio.StereoPeakLevel
import com.example.data.TrackEntity
import com.example.data.TrackWithDetails
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioRecordCrimson
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGlassMenuDefaults
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.appleBouncyCombinedClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import com.example.ui.theme.trackColorForIndex

/**
 * Logic Pro for iPad Quick Fader Panel (Guide p. 20).
 * Docked in the left workspace column beside the Tracks Area; shows the focused track's
 * full-height fader, pan knob, R/S/M LEDs, Peak dB readout, stereo VU meter, and optional
 * Master Output Second Fader.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuickFaderPanel(
    trackWithDetails: TrackWithDetails?,
    masterVolume: Float,
    meterLevels: Map<Long, StereoPeakLevel>,
    showSecondFader: Boolean,
    onToggleSecondFader: () -> Unit,
    onUpdateTrack: ((TrackEntity) -> TrackEntity) -> Unit,
    onMasterVolumeChange: (Float) -> Unit,
    onOpenFullMixer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = trackWithDetails?.track
    val trackColor = if (track != null) trackColorForIndex(track.colorIndex) else StudioCyan
    val trackMeter = if (track != null) meterLevels[track.id] ?: StereoPeakLevel() else StereoPeakLevel()
    val masterMeter = meterLevels[MASTER_BUS_ID] ?: StereoPeakLevel()
    var showMenu by remember { mutableStateOf(false) }
    var peakHoldLinear by remember(track?.id) { mutableFloatStateOf(0f) }
    val curPeak = max(trackMeter.left, trackMeter.right)
    LaunchedEffect(curPeak) {
        if (curPeak > peakHoldLinear) peakHoldLinear = curPeak
    }
    val peakDb = if (peakHoldLinear <= 0.0001f) Float.NEGATIVE_INFINITY else 20f * log10(peakHoldLinear)
    val peakColor = when {
        peakDb >= 0f -> Color.White
        peakDb >= -3f -> Color(0xFFFF9F0A)
        peakDb >= -12f -> StudioSoloAmber
        else -> Color(0xFF30D158)
    }

    Row(
        modifier = modifier
            .fillMaxHeight()
            .padding(6.dp)
            .testTag("quick_fader_panel"),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Focused Track Fader Column
        Column(
            modifier = Modifier
                .width(102.dp)
                .fillMaxHeight()
                .liquidGlassCard(cornerRadius = 16.dp, accent = trackColor)
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Options header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "FADER",
                    style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                    color = trackColor
                )
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(26.dp).appleBouncyClick { showMenu = true }
                    ) {
                        Icon(Icons.Default.MoreHoriz, contentDescription = "Опции фейдера", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
                    }
                    StudioGlassDropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        title = "Опции фейдера",
                        accentRim = trackColor
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (showSecondFader) "Скрыть Master Fader" else "Показать Master Fader") },
                            onClick = { showMenu = false; onToggleSecondFader() }
                        )
                        DropdownMenuItem(
                            text = { Text("Сбросить громкость (0 dB)") },
                            onClick = { showMenu = false; onUpdateTrack { it.copy(volume = 0.85f) } }
                        )
                        DropdownMenuItem(
                            text = { Text("Сбросить панораму (C)") },
                            onClick = { showMenu = false; onUpdateTrack { it.copy(pan = 0f) } }
                        )
                        DropdownMenuItem(
                            text = { Text("Solo Safe: ${if (track?.isSoloSafe == true) "ВКЛ" else "ВЫКЛ"}") },
                            onClick = { showMenu = false; onUpdateTrack { it.copy(isSoloSafe = !it.isSoloSafe) } }
                        )
                        DropdownMenuItem(
                            text = { Text("Открыть полный Микшер") },
                            onClick = { showMenu = false; onOpenFullMixer() }
                        )
                    }
                }
            }

            if (track != null) {
                // Audio Input / Channel Format mini strip
                if (track.isAudioTrack) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(StudioObsidian)
                                .border(0.5.dp, StudioBorder, RoundedCornerShape(4.dp))
                                .clickable {
                                    val formats = listOf("MONO", "STEREO", "LEFT", "RIGHT")
                                    val next = formats[(formats.indexOf(track.audioChannelFormat) + 1) % formats.size]
                                    onUpdateTrack { it.copy(audioChannelFormat = next) }
                                }
                                .padding(vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "In ${track.audioInputChannel}·${track.audioChannelFormat.take(1)}",
                                style = MonoReadoutSmall.copy(fontSize = 8.sp),
                                color = StudioCyan
                            )
                        }
                    }
                }

                // R / M / S LEDs (Long-press S toggles Solo Safe!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    FaderMiniLed("R", track.isRecordArmed, StudioRecordCrimson, Modifier.weight(1f)) {
                        onUpdateTrack { it.copy(isRecordArmed = !it.isRecordArmed) }
                    }
                    FaderMiniLed("M", track.isMuted, StudioMuteRed, Modifier.weight(1f)) {
                        onUpdateTrack { it.copy(isMuted = !it.isMuted) }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(24.dp)
                            .liquidGlassCapsule(
                                active = track.isSolo || track.isSoloSafe,
                                accent = StudioSoloAmber,
                                shape = RoundedCornerShape(7.dp)
                            )
                            .appleBouncyCombinedClick(
                                onClick = { onUpdateTrack { it.copy(isSolo = !it.isSolo) } },
                                onLongClick = { onUpdateTrack { it.copy(isSoloSafe = !it.isSoloSafe) } }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (track.isSoloSafe) "S/" else "S",
                            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = if (track.isSolo || track.isSoloSafe) StudioSoloAmber else StudioTextSecondary
                        )
                    }
                }

                RotaryPanKnob(
                    pan = track.pan,
                    accentColor = trackColor,
                    onPanChange = { p -> onUpdateTrack { it.copy(pan = p) } }
                )
                Text(
                    formatPan(track.pan),
                    style = MonoReadoutSmall.copy(fontSize = 9.sp),
                    color = StudioTextSecondary,
                    modifier = Modifier.combinedClickable(
                        onClick = {},
                        onDoubleClick = { onUpdateTrack { it.copy(pan = 0f) } }
                    )
                )

                // Peak Hold dB display (tap to reset peak, double-tap volume to reset 0 dB)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (peakDb >= 0f) StudioRecordCrimson else StudioObsidian)
                        .combinedClickable(
                            onClick = { peakHoldLinear = 0f },
                            onDoubleClick = { onUpdateTrack { it.copy(volume = 0.85f) } }
                        )
                        .padding(horizontal = 4.dp, vertical = 3.dp)
                        .testTag("quick_fader_peak_display"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (peakDb.isFinite()) String.format("%.1f", peakDb) else "-∞",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = peakColor
                    )
                    Text(formatDb(track.volume), style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary)
                }

                // Fader + VU
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VerticalStudioFader(
                        value = track.volume,
                        maxValue = 1.25f,
                        accentColor = trackColor,
                        onValueChange = { v -> onUpdateTrack { it.copy(volume = v) } },
                        modifier = Modifier.width(46.dp).fillMaxHeight()
                    )
                    StereoLedVuMeter(
                        level = trackMeter,
                        modifier = Modifier.width(18.dp).fillMaxHeight(0.9f)
                    )
                }

                // Track color + name footer
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(trackColor.copy(alpha = 0.22f))
                        .border(1.dp, trackColor.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = track.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Optional Second Fader: Stereo Master Out
        if (showSecondFader) {
            Column(
                modifier = Modifier
                    .width(88.dp)
                    .fillMaxHeight()
                    .liquidGlassCard(cornerRadius = 16.dp, accent = StudioCyan, highlighted = true)
                    .padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "STEREO OUT",
                    style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                    color = StudioCyan
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(5.dp))
                        .background(StudioPanel)
                        .padding(vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(formatDb(masterVolume), style = MonoReadoutSmall.copy(fontSize = 10.sp), color = StudioTextPrimary)
                }
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VerticalStudioFader(
                        value = masterVolume,
                        maxValue = 1.25f,
                        accentColor = StudioCyan,
                        onValueChange = onMasterVolumeChange,
                        modifier = Modifier.width(42.dp).fillMaxHeight()
                    )
                    StereoLedVuMeter(
                        level = masterMeter,
                        modifier = Modifier.width(16.dp).fillMaxHeight(0.92f)
                    )
                }
                Text("Master", style = MaterialTheme.typography.labelSmall, color = StudioCyan)
            }
        }
    }
}

@Composable
private fun FaderMiniLed(
    label: String,
    active: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(24.dp)
            .liquidGlassCapsule(active = active, accent = activeColor, shape = RoundedCornerShape(7.dp))
            .appleBouncyClick(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = if (active) activeColor else StudioTextSecondary
        )
    }
}
