package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.SessionPlayerConfig
import com.example.data.DefaultRegionType
import com.example.data.SessionPlayerStyle
import com.example.data.SessionPlayerType
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlin.math.roundToInt

/**
 * Compact 1-screen Pattern Generator (Drums / Bass / Keys) replacing multi-tab Session Players.
 */
@Composable
fun CompactPatternGeneratorView(
    regionName: String,
    config: SessionPlayerConfig,
    onUpdateConfig: ((SessionPlayerConfig) -> SessionPlayerConfig) -> Unit,
    onSwitchStyle: (SessionPlayerStyle) -> Unit,
    onConvertToMidi: () -> Unit,
    onResizeDrawerDelta: (Float) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val playerType = config.playerTypeEnum
    val styles = SessionPlayerStyle.stylesFor(playerType)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .testTag("compact_pattern_generator_view")
    ) {
        // Resize Handle
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .background(StudioGraphite)
                .pointerInput(Unit) {
                    detectVerticalDragGestures { _, dy -> onResizeDrawerDelta(-dy / 800f) }
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(StudioBorder)
            )
        }

        // Compact Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(StudioPanel)
                .border(0.5.dp, StudioBorder)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Pattern Generator · $regionName",
                color = StudioTextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { onUpdateConfig { it.copy(seed = it.seed + 1) } },
                colors = ButtonDefaults.buttonColors(containerColor = StudioCyan),
                modifier = Modifier.height(32.dp)
            ) {
                Icon(Icons.Default.Casino, contentDescription = "Вариация", modifier = Modifier.size(14.dp), tint = StudioObsidian)
                Spacer(Modifier.width(4.dp))
                Text("Вариация", color = StudioObsidian, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            EditorChipButton(
                label = "В MIDI (Piano Roll)",
                selected = false,
                activeColor = StudioPlayGreen,
                onClick = onConvertToMidi
            )
            IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
            }
        }

        // Single clean scrollable controls body
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Player Type selector
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SessionPlayerType.entries.forEach { pt ->
                    val active = pt == playerType
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) StudioCyan.copy(alpha = 0.24f) else StudioPanelHigh)
                            .border(1.dp, if (active) StudioCyan else StudioBorder, RoundedCornerShape(8.dp))
                            .clickable {
                                val nextStyle = SessionPlayerConfig.defaultStyleFor(pt)
                                onSwitchStyle(nextStyle)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(pt.label, color = if (active) StudioCyanBright else StudioTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Style chips
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                styles.forEach { st ->
                    val active = st == config.styleEnum
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) StudioPlayGreen.copy(alpha = 0.22f) else StudioPanel)
                            .border(1.dp, if (active) StudioPlayGreen else StudioBorder, RoundedCornerShape(8.dp))
                            .clickable { onSwitchStyle(st) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(st.label, color = if (active) StudioPlayGreen else StudioTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // 3 core musical sliders
            PatternGenSlider("Плотность (Complexity)", "${(config.complexity * 100).roundToInt()}%", config.complexity, StudioCyan) { v ->
                onUpdateConfig { it.copy(complexity = v) }
            }
            PatternGenSlider("Динамика (Intensity)", "${(config.intensity * 100).roundToInt()}%", config.intensity, StudioPlayGreen) { v ->
                onUpdateConfig { it.copy(intensity = v) }
            }
            PatternGenSlider("Свинг (Swing)", "${(config.swing * 200).roundToInt()}%", config.swing * 2f, StudioSoloAmber) { v ->
                onUpdateConfig { it.copy(swing = (v * 0.5f).coerceIn(0f, 0.5f)) }
            }
        }
    }
}

@Composable
private fun PatternGenSlider(
    label: String,
    readout: String,
    value: Float,
    accent: androidx.compose.ui.graphics.Color,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(StudioPanel)
            .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = StudioTextSecondary, fontSize = 11.sp)
            Text(readout, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
            modifier = Modifier.height(28.dp)
        )
    }
}
