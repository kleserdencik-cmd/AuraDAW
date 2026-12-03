package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.StereoPeakLevel
import com.example.data.TrackEffectEntity
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioMotion
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import java.util.Locale
import kotlin.math.log10

@Composable
internal fun InsertEffectSlotCard(
    effect: TrackEffectEntity,
    onUpdate: (TrackEffectEntity) -> Unit,
    onDelete: () -> Unit
) {
    val descriptor = effect.descriptor()
    val params = effect.paramsMap()
    val accent = Color(descriptor.accentColor)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCard(cornerRadius = 12.dp, accent = accent, highlighted = effect.isEnabled)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .liquidGlassCapsule(active = effect.isEnabled, accent = StudioPlayGreen, shape = CircleShape)
                        .appleBouncyClick { onUpdate(effect.copy(isBypassed = !effect.isBypassed)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = "Вкл/выкл эффект",
                        tint = if (effect.isEnabled) StudioPlayGreen else StudioTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = descriptor.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (effect.isEnabled) StudioTextPrimary else StudioTextMuted
                )
            }
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .appleBouncyClick(onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Удалить эффект",
                    tint = StudioTextMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        descriptor.quickTileParams().forEachIndexed { idx, spec ->
            val raw = params[spec.id] ?: spec.defaultValue
            StudioParamSlider(
                label = spec.name,
                value = raw,
                valueRange = spec.min..spec.max,
                displayValue = spec.formatValue(raw),
                accentColor = if (idx == descriptor.quickTileParams().lastIndex) StudioLoopIndigo else accent,
                onValueChange = { next -> onUpdate(effect.withParam(spec.id, next)) }
            )
        }
    }
}

@Composable
internal fun InspectorAccordionCard(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCard(cornerRadius = 14.dp, accent = StudioCyan)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .appleBouncyClick(pressedScale = 0.97f, onClick = onToggle)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = StudioCyan,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = StudioTextPrimary
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = StudioTextSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = StudioMotion.DrawerSpringSize) +
                fadeIn(animationSpec = StudioMotion.DrawerSpringFloat),
            exit = shrinkVertically(animationSpec = StudioMotion.DrawerSpringSize) +
                fadeOut(animationSpec = StudioMotion.DrawerSpringFloat)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun StudioParamSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    displayValue: String,
    accentColor: Color,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary
            )
            Text(
                text = displayValue,
                style = MonoReadoutSmall.copy(fontSize = 10.sp),
                color = StudioTextPrimary
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp),
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = StudioObsidian
            )
        )
    }
}

@Composable
internal fun HorizontalStereoMeter(level: StereoPeakLevel) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        listOf(level.left, level.right).forEach { ch ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(StudioObsidian)
            ) {
                val frac = ch.coerceIn(0f, 1f)
                val barColor = when {
                    frac > 0.88f -> StudioMuteRed
                    frac > 0.68f -> StudioSoloAmber
                    else -> StudioPlayGreen
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac)
                        .fillMaxHeight()
                        .background(barColor)
                )
            }
        }
    }
}

@Composable
fun TactileBadgeButton(
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    testTag: String = ""
) {
    Box(
        modifier = Modifier
            .size(width = 34.dp, height = 28.dp)
            .liquidGlassCapsule(active = active, accent = activeColor, shape = RoundedCornerShape(8.dp))
            .appleBouncyClick(onClick = onClick)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = if (active) StudioTextPrimary else StudioTextSecondary
        )
    }
}

fun formatDb(linear: Float): String {
    if (linear <= 0.004f) return "-∞ dB"
    val db = 20.0 * log10(linear.toDouble())
    return String.format(Locale.US, "%+.1f dB", db)
}

fun formatPan(pan: Float): String = when {
    pan < -0.04f -> "L${(-pan * 100).toInt()}"
    pan > 0.04f -> "R${(pan * 100).toInt()}"
    else -> "C"
}
