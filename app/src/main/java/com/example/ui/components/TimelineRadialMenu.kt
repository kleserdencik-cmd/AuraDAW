package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.MidiClipEntity
import com.example.ui.theme.LiquidGlassColors
import com.example.ui.theme.LocalStudioRootOffset
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassOverlay
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioMotion
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.TrackColorPalette
import com.example.ui.theme.confirm
import com.example.ui.theme.studioLiquidGlass
import com.example.ui.theme.tick
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

enum class RadialClipAction(
    val label: String,
    val accent: Color
) {
    EDIT("Редакт.", StudioCyan),
    VOCAL_PITCH("Вокал", Color(0xFFEC4899)),
    DUPLICATE("Дубль", StudioPlayGreen),
    SPLIT("Разрезать", StudioSoloAmber),
    MUTE("Мьют", StudioLoopIndigo),
    COLOR("Цвет", StudioAapPurple),
    DELETE("Удалить", StudioMuteRed)
}

internal fun radialActionsForClip(clip: MidiClipEntity): List<RadialClipAction> {
    val isAudio = clip.regionTypeEnum == com.example.data.DefaultRegionType.AUDIO || !clip.audioFilePath.isNullOrBlank()
    return if (isAudio) {
        RadialClipAction.entries
    } else {
        RadialClipAction.entries.filter { it != RadialClipAction.VOCAL_PITCH }
    }
}

private val RadialColorNames = listOf(
    "Зелён.",
    "Синий",
    "Янтарь",
    "Розов.",
    "Небо",
    "Фиол.",
    "Индиго",
    "Бронза"
)

internal fun hitTestRadialSector(
    deltaFromCenter: Offset,
    deadzonePx: Float,
    actions: List<RadialClipAction> = RadialClipAction.entries.filter { it != RadialClipAction.VOCAL_PITCH }
): RadialClipAction? {
    val dist = hypot(deltaFromCenter.x, deltaFromCenter.y)
    if (dist < deadzonePx || actions.isEmpty()) return null
    val sweep = 360f / actions.size
    var deg = (atan2(deltaFromCenter.y.toDouble(), deltaFromCenter.x.toDouble()) * 180.0 / PI).toFloat()
    deg = ((deg + 90f + sweep / 2f) % 360f + 360f) % 360f
    val sectorIdx = (deg / sweep).toInt().coerceIn(0, actions.lastIndex)
    return actions[sectorIdx]
}

internal fun hitTestRadialColorIndex(deltaFromCenter: Offset, deadzonePx: Float): Int? {
    val dist = hypot(deltaFromCenter.x, deltaFromCenter.y)
    if (dist < deadzonePx) return null
    val count = TrackColorPalette.size
    val sweep = 360f / count
    var deg = (atan2(deltaFromCenter.y.toDouble(), deltaFromCenter.x.toDouble()) * 180.0 / PI).toFloat()
    deg = ((deg + 90f + sweep / 2f) % 360f + 360f) % 360f
    return (deg / sweep).toInt().coerceIn(0, count - 1)
}

/**
 * Bitwig-style 6-sector translucent Liquid Glass radial menu for Timeline clips,
 * with an 8-sector Radial Color Wheel submenu opened via the "Цвет" sector.
 *
 * Hoisted into Layer 2 via [StudioGlassOverlay] so `Kyant0/Backdrop` refracts the timeline clips
 * underneath the circular glass lens with zero risk of nested `layerBackdrop` SIGSEGV!
 */
@Composable
internal fun TimelineRadialMenuOverlay(
    clip: MidiClipEntity,
    anchorInContainerPx: Offset,
    activeDragSector: RadialClipAction?,
    showColorSubmenu: Boolean,
    liquidGlassEnabled: Boolean,
    onExecuteAction: (RadialClipAction) -> Unit,
    onOpenColorSubmenu: () -> Unit,
    onCloseColorSubmenu: () -> Unit,
    onSelectClipColor: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    StudioGlassOverlay(
        id = "timeline_radial_menu_${clip.id}",
        scrimAlpha = 0.24f,
        centerContent = false,
        onDismiss = onDismiss
    ) {
        val rootOffset = LocalStudioRootOffset.current
        val anchorInOverlay = anchorInContainerPx - rootOffset
        val haptic = LocalHapticFeedback.current
        val density = LocalDensity.current
        var revealed by remember(clip.id) { mutableStateOf(false) }
        LaunchedEffect(clip.id) {
            revealed = true
            haptic.confirm()
        }

        var lastHapticSector by remember { mutableStateOf<RadialClipAction?>(null) }
        LaunchedEffect(activeDragSector) {
            if (!showColorSubmenu && activeDragSector != null && activeDragSector != lastHapticSector) {
                haptic.tick()
                lastHapticSector = activeDragSector
            }
        }

        // Apple iOS 26 Popover Spring: 0.80f -> 1.0f with dampingRatio = 0.56f, stiffness = 400f
        val revealScale by animateFloatAsState(
            targetValue = if (revealed) 1f else 0.80f,
            animationSpec = StudioMotion.PopoverSpring,
            label = "radial_menu_scale"
        )
        val revealAlpha by animateFloatAsState(
            targetValue = if (revealed) 1f else 0f,
            animationSpec = StudioMotion.PopoverSpring,
            label = "radial_menu_alpha"
        )

        val menuDiameterDp = if (showColorSubmenu) 268.dp else 252.dp
        val menuDiameterPx = with(density) { menuDiameterDp.toPx() }
        val radiusPx = menuDiameterPx / 2f
        val innerHolePx = with(density) { 36.dp.toPx() }
        val itemOrbitDp = if (showColorSubmenu) 86.dp else 79.dp
        val itemOrbitPx = with(density) { itemOrbitDp.toPx() }

        val currentColorIdx = clip.colorIndex?.mod(TrackColorPalette.size)

        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .testTag("timeline_radial_menu_overlay")
        ) {
            val maxW = constraints.maxWidth.toFloat()
            val maxH = constraints.maxHeight.toFloat()
            val padPx = with(density) { 14.dp.toPx() }
            val clampedCenterX = anchorInOverlay.x.coerceIn(radiusPx + padPx, (maxW - radiusPx - padPx).coerceAtLeast(radiusPx + padPx))
            val clampedCenterY = anchorInOverlay.y.coerceIn(radiusPx + padPx, (maxH - radiusPx - padPx).coerceAtLeast(radiusPx + padPx))

            val rimAccent = when {
                showColorSubmenu -> currentColorIdx?.let { TrackColorPalette[it] } ?: StudioAapPurple
                activeDragSector != null -> activeDragSector.accent
                else -> StudioCyan
            }

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (clampedCenterX - radiusPx).roundToInt(),
                            (clampedCenterY - radiusPx).roundToInt()
                        )
                    }
                    .size(menuDiameterDp)
                    .graphicsLayer {
                        scaleX = revealScale
                        scaleY = revealScale
                        alpha = revealAlpha
                    }
                    .studioLiquidGlass(
                        shape = CircleShape,
                        tintColor = LiquidGlassColors.GlassPopoverTint,
                        accentRim = rimAccent,
                        accentIntensity = if (showColorSubmenu || activeDragSector != null) 0.62f else 0.32f,
                        blurRadius = 11.dp,
                        refractionHeight = 16.dp,
                        refractionAmount = 30.dp,
                        chromaticAberration = true,
                        enabled = liquidGlassEnabled
                    )
                    .pointerInput(clip.id, showColorSubmenu) {
                        detectTapGestures { tapOffset ->
                            val delta = Offset(tapOffset.x - radiusPx, tapOffset.y - radiusPx)
                            if (showColorSubmenu) {
                                val colorIdx = hitTestRadialColorIndex(delta, innerHolePx)
                                if (colorIdx != null) {
                                    haptic.confirm()
                                    onSelectClipColor(colorIdx)
                                } else {
                                    haptic.tick()
                                    onCloseColorSubmenu()
                                }
                            } else {
                                val actions = radialActionsForClip(clip)
                                val hit = hitTestRadialSector(delta, innerHolePx, actions)
                                if (hit == RadialClipAction.COLOR) {
                                    haptic.tick()
                                    onOpenColorSubmenu()
                                } else if (hit != null) {
                                    haptic.confirm()
                                    onExecuteAction(hit)
                                } else {
                                    onDismiss()
                                }
                            }
                        }
                    }
                    .testTag(if (showColorSubmenu) "timeline_radial_color_wheel" else "timeline_radial_menu_wheel"),
                contentAlignment = Alignment.Center
            ) {
                if (showColorSubmenu) {
                    val count = TrackColorPalette.size
                    val sweep = 360f / count
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val outerR = size.minDimension / 2f - 2.dp.toPx()

                        TrackColorPalette.forEachIndexed { idx, swatchColor ->
                            val startAngle = -90f - sweep / 2f + idx * sweep
                            val isCurrent = idx == currentColorIdx
                            drawArc(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        swatchColor.copy(alpha = if (isCurrent) 0.24f else 0.08f),
                                        swatchColor.copy(alpha = if (isCurrent) 0.54f else 0.22f)
                                    ),
                                    center = center,
                                    radius = outerR
                                ),
                                startAngle = startAngle,
                                sweepAngle = sweep,
                                useCenter = true,
                                topLeft = Offset(center.x - outerR, center.y - outerR),
                                size = Size(outerR * 2f, outerR * 2f)
                            )
                            val rad = startAngle * PI / 180.0
                            drawLine(
                                color = Color.White.copy(alpha = 0.18f),
                                start = Offset(
                                    center.x + cos(rad).toFloat() * innerHolePx,
                                    center.y + sin(rad).toFloat() * innerHolePx
                                ),
                                end = Offset(
                                    center.x + cos(rad).toFloat() * outerR,
                                    center.y + sin(rad).toFloat() * outerR
                                ),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        drawCircle(color = Color(0xCC0A0F1A), radius = innerHolePx, center = center)
                        drawCircle(
                            color = StudioAapPurple.copy(alpha = 0.80f),
                            radius = innerHolePx,
                            center = center,
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }

                    TrackColorPalette.forEachIndexed { idx, swatchColor ->
                        val midAngleRad = (-90.0 + idx * sweep) * PI / 180.0
                        val dx = (cos(midAngleRad) * itemOrbitPx).roundToInt()
                        val dy = (sin(midAngleRad) * itemOrbitPx).roundToInt()
                        val isCurrent = idx == currentColorIdx

                        Column(
                            modifier = Modifier
                                .offset { IntOffset(dx, dy) }
                                .testTag("radial_color_option_$idx"),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isCurrent) 28.dp else 24.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (isCurrent) 2.5.dp else 1.2.dp,
                                        color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.55f),
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isCurrent) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Текущий цвет",
                                        tint = Color.Black,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                            Text(
                                text = RadialColorNames.getOrElse(idx) { "Цвет" },
                                style = MonoReadoutSmall.copy(
                                    fontSize = 8.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.size(64.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад в меню",
                            tint = StudioTextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "ЦВЕТ",
                            style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                            color = StudioAapPurple
                        )
                    }
                } else {
                    val actions = remember(clip.id, clip.regionType, clip.audioFilePath) { radialActionsForClip(clip) }
                    val sweep = 360f / actions.size.coerceAtLeast(1)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val outerR = size.minDimension / 2f - 2.dp.toPx()

                        actions.forEachIndexed { idx, action ->
                            val startAngle = -90f - sweep / 2f + idx * sweep
                            val isHovered = action == activeDragSector
                            if (isHovered) {
                                drawArc(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            action.accent.copy(alpha = 0.16f),
                                            action.accent.copy(alpha = 0.48f)
                                        ),
                                        center = center,
                                        radius = outerR
                                    ),
                                    startAngle = startAngle,
                                    sweepAngle = sweep,
                                    useCenter = true,
                                    topLeft = Offset(center.x - outerR, center.y - outerR),
                                    size = Size(outerR * 2f, outerR * 2f)
                                )
                            }
                            val rad = startAngle * PI / 180.0
                            val pStart = Offset(
                                center.x + cos(rad).toFloat() * innerHolePx,
                                center.y + sin(rad).toFloat() * innerHolePx
                            )
                            val pEnd = Offset(
                                center.x + cos(rad).toFloat() * outerR,
                                center.y + sin(rad).toFloat() * outerR
                            )
                            drawLine(
                                color = Color.White.copy(alpha = 0.16f),
                                start = pStart,
                                end = pEnd,
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        drawCircle(
                            color = Color(0xCC0A0F1A),
                            radius = innerHolePx,
                            center = center
                        )
                        drawCircle(
                            color = (activeDragSector?.accent ?: StudioCyan).copy(alpha = 0.72f),
                            radius = innerHolePx,
                            center = center,
                            style = Stroke(width = 1.4.dp.toPx())
                        )
                    }

                    actions.forEachIndexed { idx, action ->
                        val midAngleRad = (-90.0 + idx * sweep) * PI / 180.0
                        val dx = (cos(midAngleRad) * itemOrbitPx).roundToInt()
                        val dy = (sin(midAngleRad) * itemOrbitPx).roundToInt()
                        val isHovered = action == activeDragSector
                        val icon: ImageVector = when (action) {
                            RadialClipAction.EDIT -> Icons.Default.Edit
                            RadialClipAction.VOCAL_PITCH -> Icons.Default.Tune
                            RadialClipAction.DUPLICATE -> Icons.Default.ContentCopy
                            RadialClipAction.SPLIT -> Icons.Default.ContentCut
                            RadialClipAction.MUTE -> if (clip.isMuted) Icons.Default.VolumeUp else Icons.Default.VolumeOff
                            RadialClipAction.COLOR -> Icons.Default.Palette
                            RadialClipAction.DELETE -> Icons.Default.DeleteOutline
                        }
                        val labelText = if (action == RadialClipAction.MUTE && clip.isMuted) "Анмьют" else action.label

                        Column(
                            modifier = Modifier
                                .offset { IntOffset(dx, dy) }
                                .testTag("radial_action_${action.name.lowercase()}"),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = labelText,
                                tint = if (isHovered) Color.White else action.accent,
                                modifier = Modifier.size(if (isHovered) 22.dp else 19.dp)
                            )
                            Text(
                                text = labelText,
                                style = MonoReadoutSmall.copy(
                                    fontSize = if (isHovered) 10.sp else 9.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (isHovered) Color.White else StudioTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.size(64.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = activeDragSector?.label ?: clip.name.take(7),
                            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = activeDragSector?.accent ?: StudioTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
