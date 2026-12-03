package com.example.plugins.orbit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ScaleCatalog
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val CosmicBgDeep = Color(0xFF070A12)
private val CosmicBgMid = Color(0xFF0D1322)
private val CosmicBgRim = Color(0xFF131B2E)

/**
 * Flagship generative & polyrhythmic sequencer UI for AuraOrbit.
 * Cosmic graphite theme with 4 neon orbital rings / Fugue playheads.
 */
@Composable
internal fun AuraOrbitView(
    state: AuraOrbitState,
    controller: AuraOrbitController,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val cfg = state.config
    val rings = remember(cfg.rings) { cfg.normalizedRings() }
    val playheads = remember(cfg.playheads) { cfg.normalizedPlayheads() }
    val fugueGrid = remember(cfg.fugueGrid) { cfg.normalizedFugueGrid() }
    val selectedIdx = state.selectedIndex.coerceIn(0, 3)

    // 60fps lock-free RT telemetry poll from AudioEngine (no audio timing logic here — pure visuals!)
    val ringSteps = remember { IntArray(4) { -1 } }
    val ringHitNanos = remember { LongArray(4) }
    val fugueSteps = remember { IntArray(4) { -1 } }
    val fugueHitNanos = remember { LongArray(4) }
    var animTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPlaying, cfg.enabled, cfg.mode) {
        if (isPlaying && cfg.enabled) {
            while (true) {
                controller.readLiveTelemetry(ringSteps, ringHitNanos, fugueSteps, fugueHitNanos)
                animTick = System.nanoTime()
                delay(16L)
            }
        } else {
            for (i in 0 until 4) {
                ringSteps[i] = -1
                fugueSteps[i] = -1
            }
            animTick = System.nanoTime()
        }
    }

    var presetMenuOpen by remember { mutableStateOf(false) }
    var dumpMenuOpen by remember { mutableStateOf(false) }
    var scaleMenuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(CosmicBgMid, CosmicBgDeep)
                )
            )
            .testTag("aura_orbit_root")
    ) {
        // ==================== TOP BAR ====================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0B101D))
                .border(0.5.dp, Color.White.copy(alpha = 0.08f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Power Toggle
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (cfg.enabled) StudioCyan else StudioObsidian)
                    .border(1.dp, if (cfg.enabled) StudioCyanBright else StudioBorder, CircleShape)
                    .clickable { controller.toggleEnabled() }
                    .testTag("orbit_power_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PowerSettingsNew,
                    contentDescription = "Включить или выключить AuraOrbit",
                    tint = if (cfg.enabled) Color(0xFF061018) else StudioTextMuted,
                    modifier = Modifier.size(15.dp)
                )
            }

            // RINGS | FUGUE Mode Switcher
            Row(
                modifier = Modifier
                    .height(28.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0xFF080C16))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(9.dp))
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OrbitMode.entries.forEach { m ->
                    val sel = cfg.mode == m
                    val accent = if (m == OrbitMode.RINGS) ORBIT_NEON_COLORS[0] else ORBIT_NEON_COLORS[2]
                    Box(
                        modifier = Modifier
                            .height(24.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (sel) accent.copy(alpha = 0.28f) else Color.Transparent)
                            .border(
                                width = if (sel) 1.dp else 0.dp,
                                color = if (sel) accent else Color.Transparent,
                                shape = RoundedCornerShape(7.dp)
                            )
                            .clickable { controller.setMode(m) }
                            .padding(horizontal = 10.dp)
                            .testTag("orbit_mode_${m.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = m.label,
                            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Black),
                            color = if (sel) Color.White else StudioTextSecondary
                        )
                    }
                }
            }

            // Preset Picker (12 built-in presets)
            Box {
                val curPreset = remember(cfg.presetId) { AuraOrbitPresetCatalog.findById(cfg.presetId) }
                OrbitChip(
                    label = "${curPreset.name} ▾",
                    selected = true,
                    accent = Color(0xFF818CF8),
                    onClick = { presetMenuOpen = true },
                    testTag = "orbit_preset_picker_btn"
                )
                StudioGlassDropdownMenu(
                    expanded = presetMenuOpen,
                    onDismissRequest = { presetMenuOpen = false },
                    title = "Пресеты AuraOrbit (12)",
                    accentRim = StudioCyan
                ) {
                    OrbitPresetCategory.entries.forEach { cat ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "── ${cat.labelRu} ──",
                                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = StudioCyanBright
                                )
                            },
                            enabled = false,
                            onClick = {}
                        )
                        AuraOrbitPresetCatalog.PRESETS.filter { it.category == cat }.forEach { preset ->
                            val isSel = preset.id == cfg.presetId
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (isSel) "✓ ${preset.name}" else "   ${preset.name}",
                                        style = MonoReadoutSmall.copy(
                                            fontSize = 11.sp,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                                        ),
                                        color = if (isSel) StudioCyanBright else StudioTextPrimary
                                    )
                                },
                                onClick = {
                                    presetMenuOpen = false
                                    controller.applyPreset(preset.id)
                                },
                                modifier = Modifier.testTag("orbit_preset_${preset.id}")
                            )
                        }
                    }
                }
            }

            // 🎲 Remix Button
            Row(
                modifier = Modifier
                    .height(28.dp)
                    .liquidGlassCapsule(active = true, accent = ORBIT_NEON_COLORS[1], shape = RoundedCornerShape(9.dp))
                    .appleBouncyClick(glowColor = ORBIT_NEON_COLORS[1]) { controller.remix() }
                    .padding(horizontal = 9.dp)
                    .testTag("orbit_remix_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Casino,
                    contentDescription = "Remix паттерна",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "Remix",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            }

            // Dump MIDI (2 Bars / 4 Bars)
            Box {
                Row(
                    modifier = Modifier
                        .height(28.dp)
                        .liquidGlassCapsule(active = true, accent = ORBIT_NEON_COLORS[3], shape = RoundedCornerShape(9.dp))
                        .appleBouncyClick(glowColor = ORBIT_NEON_COLORS[3]) { dumpMenuOpen = true }
                        .padding(horizontal = 9.dp)
                        .testTag("orbit_dump_midi_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FileDownload,
                        contentDescription = "Экспорт в MIDI клип",
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Dump MIDI ▾",
                        style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }
                StudioGlassDropdownMenu(
                    expanded = dumpMenuOpen,
                    onDismissRequest = { dumpMenuOpen = false },
                    title = "Экспорт в MIDI-клип",
                    accentRim = ORBIT_NEON_COLORS[3]
                ) {
                    DropdownMenuItem(
                        text = { Text("2 Bars (8 долей)", style = MonoReadoutSmall, color = StudioTextPrimary) },
                        onClick = { dumpMenuOpen = false; controller.dumpMidi(2) },
                        modifier = Modifier.testTag("orbit_dump_2_bars")
                    )
                    DropdownMenuItem(
                        text = { Text("4 Bars (16 долей)", style = MonoReadoutSmall, color = StudioTextPrimary) },
                        onClick = { dumpMenuOpen = false; controller.dumpMidi(4) },
                        modifier = Modifier.testTag("orbit_dump_4_bars")
                    )
                }
            }

            // Root + Scale Selector
            OrbitChip(
                label = ScaleCatalog.rootName(cfg.rootNote),
                selected = false,
                accent = StudioPlayGreen,
                onClick = { controller.setRootNote((cfg.rootNote + 1) % 12) },
                testTag = "orbit_root_btn"
            )
            Box {
                val scaleDef = remember(cfg.scaleId) { ScaleCatalog.findById(cfg.scaleId) }
                OrbitChip(
                    label = "${scaleDef.shortLabel} ▾",
                    selected = true,
                    accent = StudioPlayGreen,
                    onClick = { scaleMenuOpen = true },
                    testTag = "orbit_scale_btn"
                )
                StudioGlassDropdownMenu(
                    expanded = scaleMenuOpen,
                    onDismissRequest = { scaleMenuOpen = false },
                    title = "Лад (Scale Lock)",
                    accentRim = StudioPlayGreen
                ) {
                    AuraOrbitTrackConfig.AVAILABLE_SCALE_IDS.forEach { sid ->
                        val sc = ScaleCatalog.findById(sid)
                        val isSel = sid == cfg.scaleId
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (isSel) "✓ ${sc.name}" else "   ${sc.name}",
                                    style = MonoReadoutSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                                    ),
                                    color = if (isSel) StudioPlayGreen else StudioTextPrimary
                                )
                            },
                            onClick = {
                                scaleMenuOpen = false
                                controller.setScaleId(sid)
                            }
                        )
                    }
                }
            }
        }

        // Optional Post-Dump Auto-Bypass Prompt Bar
        if (state.showAutoBypassPrompt) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF14242F))
                    .border(0.5.dp, StudioCyan.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Выгружено ${state.lastDumpedNoteCount} нот (${state.lastDumpedBars} такт.). Включить байпас AuraOrbit?",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp),
                    color = StudioTextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OrbitChip(
                        label = "Байпас",
                        selected = true,
                        accent = StudioCyan,
                        onClick = { controller.dismissAutoBypassPrompt(bypassOrbit = true) },
                        testTag = "orbit_auto_bypass_yes"
                    )
                    OrbitChip(
                        label = "Оставить",
                        selected = false,
                        accent = StudioTextMuted,
                        onClick = { controller.dismissAutoBypassPrompt(bypassOrbit = false) },
                        testTag = "orbit_auto_bypass_no"
                    )
                }
            }
        }

        // ==================== CENTER VISUALIZER (~46% HEIGHT) ====================
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.48f)
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.radialGradient(
                        colors = listOf(CosmicBgRim, CosmicBgDeep)
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(14.dp))
        ) {
            if (cfg.mode == OrbitMode.RINGS) {
                RingsOrbitCanvas(
                    rings = rings,
                    selectedRingIdx = selectedIdx,
                    ringSteps = ringSteps,
                    ringHitNanos = ringHitNanos,
                    animTick = animTick,
                    onSelectRing = { controller.selectLane(it) },
                    onRotateRing = { rIdx, newRot ->
                        controller.updateRing(rIdx) { it.copy(rotate = newRot) }
                    },
                    onToggleManualStep = { rIdx, step ->
                        controller.toggleRingManualStep(rIdx, step)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                FugueGridCanvas(
                    grid = fugueGrid,
                    rootNote = cfg.rootNote,
                    scaleId = cfg.scaleId,
                    playheads = playheads,
                    fugueSteps = fugueSteps,
                    fugueHitNanos = fugueHitNanos,
                    animTick = animTick,
                    onSetCell = { step, row, active -> controller.setFugueCell(step, row, active) },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // ==================== BOTTOM CONTROL PANEL ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.52f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OrbitLaneSelectorRow(
                mode = cfg.mode,
                selectedIndex = selectedIdx,
                rings = rings,
                playheads = playheads,
                onSelect = { controller.selectLane(it) },
                onToggleMute = { idx ->
                    if (cfg.mode == OrbitMode.RINGS) {
                        controller.updateRing(idx) { it.copy(enabled = !it.enabled) }
                    } else {
                        controller.updatePlayhead(idx) { it.copy(enabled = !it.enabled) }
                    }
                },
                onToggleLock = { idx ->
                    if (cfg.mode == OrbitMode.RINGS) {
                        controller.updateRing(idx) { it.copy(locked = !it.locked) }
                    } else {
                        controller.updatePlayhead(idx) { it.copy(locked = !it.locked) }
                    }
                }
            )

            if (cfg.mode == OrbitMode.RINGS) {
                OrbitRingsControlsPanel(
                    ringIndex = selectedIdx,
                    ring = rings[selectedIdx],
                    swing = cfg.swing,
                    humanizeMs = cfg.humanizeMs,
                    onUpdateRing = { fn -> controller.updateRing(selectedIdx, fn) },
                    onClearManualEdits = { controller.clearRingManualEdits(selectedIdx) },
                    onSwingChange = { controller.setSwing(it) },
                    onHumanizeChange = { controller.setHumanizeMs(it) }
                )
            } else {
                OrbitFugueControlsPanel(
                    headIndex = selectedIdx,
                    head = playheads[selectedIdx],
                    swing = cfg.swing,
                    humanizeMs = cfg.humanizeMs,
                    onUpdateHead = { fn -> controller.updatePlayhead(selectedIdx, fn) },
                    onSwingChange = { controller.setSwing(it) },
                    onHumanizeChange = { controller.setHumanizeMs(it) },
                    onClearGrid = { controller.clearFugueGrid() }
                )
            }
        }
    }
}

/**
 * Interactive 4-ring concentric Euclidean visualizer:
 * - Glowing concentric rings & geometric polygons connecting Euclidean hits
 * - Live playhead comet + neon flash on trigger
 * - Tap ring to select, tap step node to manually toggle hit, circular finger drag to smoothly rotate `Rotate`!
 */
@Composable
private fun RingsOrbitCanvas(
    rings: List<OrbitRingConfig>,
    selectedRingIdx: Int,
    ringSteps: IntArray,
    ringHitNanos: LongArray,
    animTick: Long,
    onSelectRing: (Int) -> Unit,
    onRotateRing: (Int, Int) -> Unit,
    onToggleManualStep: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestRings by rememberUpdatedState(rings)
    val latestSelected by rememberUpdatedState(selectedRingIdx)
    val latestOnSelect by rememberUpdatedState(onSelectRing)
    val latestOnRotate by rememberUpdatedState(onRotateRing)
    val latestOnToggleStep by rememberUpdatedState(onToggleManualStep)

    Canvas(
        modifier = modifier
            .testTag("orbit_rings_canvas")
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val maxR = min(size.width, size.height) * 0.44f
                    if (maxR < 20f) return@awaitEachGesture

                    val ringRadii = floatArrayOf(
                        maxR * 0.34f,
                        maxR * 0.56f,
                        maxR * 0.78f,
                        maxR * 0.98f
                    )

                    val dx0 = down.position.x - cx
                    val dy0 = down.position.y - cy
                    val dist0 = hypot(dx0, dy0)

                    // Find closest ring to touch radius
                    var hitRing = 0
                    var bestDist = Float.MAX_VALUE
                    for (r in 0 until 4) {
                        val d = abs(dist0 - ringRadii[r])
                        if (d < bestDist) {
                            bestDist = d
                            hitRing = r
                        }
                    }

                    val wasAlreadySelected = (hitRing == latestSelected)
                    latestOnSelect(hitRing)

                    val startAngle = atan2(dy0.toDouble(), dx0.toDouble())
                    val startRot = latestRings[hitRing].rotate
                    val steps = latestRings[hitRing].steps.coerceAtLeast(1)
                    var lastEmittedRot = startRot
                    var movedEnough = false

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            // If it was a clean tap on an already-selected ring near a step dot -> toggle manual step!
                            if (!movedEnough && wasAlreadySelected && bestDist < maxR * 0.14f) {
                                val normalizedAngle = ((startAngle + PI * 0.5) % (2.0 * PI) + 2.0 * PI) % (2.0 * PI)
                                val tappedStep = ((normalizedAngle / (2.0 * PI)) * steps).roundToInt() % steps
                                latestOnToggleStep(hitRing, tappedStep)
                            }
                            break
                        }
                        val pos = change.position
                        val travel = hypot(pos.x - down.position.x, pos.y - down.position.y)
                        if (travel > 12f) {
                            movedEnough = true
                            change.consume()
                            val curAngle = atan2((pos.y - cy).toDouble(), (pos.x - cx).toDouble())
                            var deltaAngle = curAngle - startAngle
                            while (deltaAngle > PI) deltaAngle -= 2.0 * PI
                            while (deltaAngle < -PI) deltaAngle += 2.0 * PI
                            val deltaSteps = ((deltaAngle / (2.0 * PI)) * steps).roundToInt()
                            val newRot = ((startRot + deltaSteps) % steps + steps) % steps
                            if (newRot != lastEmittedRot) {
                                lastEmittedRot = newRot
                                latestOnRotate(hitRing, newRot)
                            }
                        }
                    }
                }
            }
    ) {
        // Read animTick so Compose invalidates the draw pass smoothly at 60fps
        val nowNs = animTick
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val maxR = min(size.width, size.height) * 0.44f
        if (maxR < 16f) return@Canvas

        // Subtle cosmic crosshair + center core glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(StudioCyan.copy(alpha = 0.14f), Color.Transparent),
                center = Offset(cx, cy),
                radius = maxR * 0.30f
            ),
            radius = maxR * 0.30f,
            center = Offset(cx, cy)
        )
        drawLine(Color.White.copy(alpha = 0.04f), Offset(cx, cy - maxR), Offset(cx, cy + maxR), strokeWidth = 1f)
        drawLine(Color.White.copy(alpha = 0.04f), Offset(cx - maxR, cy), Offset(cx + maxR, cy), strokeWidth = 1f)

        val ringRadii = floatArrayOf(
            maxR * 0.34f,
            maxR * 0.56f,
            maxR * 0.78f,
            maxR * 0.98f
        )

        for (r in 0 until 4) {
            val ring = rings[r]
            val radius = ringRadii[r]
            val color = ORBIT_NEON_COLORS[r]
            val isSel = r == selectedRingIdx
            val baseAlpha = if (!ring.enabled) 0.22f else if (isSel) 1.0f else 0.74f

            // Hit flash intensity decaying over 160 ms
            val hitAgeMs = if (nowNs > 0L && ringHitNanos[r] > 0L) {
                ((nowNs - ringHitNanos[r]) / 1_000_000L).coerceIn(0L, 200L)
            } else 200L
            val flash = if (ring.enabled && hitAgeMs < 160L) (1f - hitAgeMs / 160f) else 0f

            // Orbital ring track
            drawCircle(
                color = if (isSel) color.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.10f),
                radius = radius,
                center = Offset(cx, cy),
                style = Stroke(width = if (isSel) 2.2.dp.toPx() else 1.1.dp.toPx())
            )

            // Collect hit node coordinates to draw Euclidean geometric polygon
            val steps = ring.steps.coerceIn(1, 32)
            val polygonPath = Path()
            var firstHitFound = false
            var hitPointsCount = 0
            val curStep = ringSteps[r]

            for (s in 0 until steps) {
                val angle = -PI * 0.5 + (2.0 * PI * s) / steps
                val px = cx + (cos(angle) * radius).toFloat()
                val py = cy + (sin(angle) * radius).toFloat()
                val isHit = ring.isStepHit(s)
                if (isHit) {
                    if (!firstHitFound) {
                        polygonPath.moveTo(px, py)
                        firstHitFound = true
                    } else {
                        polygonPath.lineTo(px, py)
                    }
                    hitPointsCount++
                }
            }
            if (hitPointsCount >= 3) {
                polygonPath.close()
                drawPath(
                    path = polygonPath,
                    color = color.copy(alpha = (0.06f + flash * 0.12f) * baseAlpha)
                )
            }
            if (hitPointsCount >= 2) {
                drawPath(
                    path = polygonPath,
                    color = color.copy(alpha = (0.48f + flash * 0.42f) * baseAlpha),
                    style = Stroke(
                        width = (if (isSel) 2.0.dp.toPx() else 1.25.dp.toPx()) + flash * 1.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            // Draw step dots + active playhead halo + hit pulse
            for (s in 0 until steps) {
                val angle = -PI * 0.5 + (2.0 * PI * s) / steps
                val px = cx + (cos(angle) * radius).toFloat()
                val py = cy + (sin(angle) * radius).toFloat()
                val isHit = ring.isStepHit(s)
                val isHead = s == curStep && ring.enabled

                if (isHead) {
                    val glowR = (if (isHit) 11.dp.toPx() + flash * 6.dp.toPx() else 7.dp.toPx())
                    drawCircle(
                        color = color.copy(alpha = if (isHit) 0.42f + flash * 0.35f else 0.24f),
                        radius = glowR,
                        center = Offset(px, py)
                    )
                }

                if (isHit) {
                    val dotR = (if (isSel) 4.4.dp.toPx() else 3.4.dp.toPx()) + (if (isHead) flash * 2.2.dp.toPx() else 0f)
                    drawCircle(
                        color = if (isHead) Color.White else color.copy(alpha = baseAlpha),
                        radius = dotR,
                        center = Offset(px, py)
                    )
                } else {
                    drawCircle(
                        color = if (isHead) color.copy(alpha = 0.85f) else Color.White.copy(alpha = if (isSel) 0.24f else 0.12f),
                        radius = if (isHead) 2.8.dp.toPx() else 1.7.dp.toPx(),
                        center = Offset(px, py)
                    )
                }
            }
        }
    }
}

/**
 * Interactive 16×12 Scale-Locked Fugue Machine touch grid + 4 independent colored playhead cursors.
 * Supports both tap and smooth swipe painting/erasing across cells.
 */
@Composable
private fun FugueGridCanvas(
    grid: List<Int>,
    rootNote: Int,
    scaleId: String,
    playheads: List<FuguePlayheadConfig>,
    fugueSteps: IntArray,
    fugueHitNanos: LongArray,
    animTick: Long,
    onSetCell: (step: Int, degreeRow: Int, active: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestGrid by rememberUpdatedState(grid)
    val latestOnSetCell by rememberUpdatedState(onSetCell)

    val scaleDef = remember(scaleId) { ScaleCatalog.findById(scaleId) }
    val scaleLen = remember(scaleDef) { scaleDef.intervals.size.coerceAtLeast(1) }

    Canvas(
        modifier = modifier
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .testTag("orbit_fugue_canvas")
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cellW = size.width / 16f
                    val cellH = size.height / 12f
                    if (cellW < 2f || cellH < 2f) return@awaitEachGesture

                    val col0 = (down.position.x / cellW).toInt().coerceIn(0, 15)
                    val rowFromTop0 = (down.position.y / cellH).toInt().coerceIn(0, 11)
                    val deg0 = 11 - rowFromTop0
                    val wasOn = ((latestGrid[col0] ushr deg0) and 1) != 0
                    val paintValue = !wasOn
                    latestOnSetCell(col0, deg0, paintValue)

                    var lastCol = col0
                    var lastDeg = deg0
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        val c = (change.position.x / cellW).toInt().coerceIn(0, 15)
                        val rTop = (change.position.y / cellH).toInt().coerceIn(0, 11)
                        val d = 11 - rTop
                        if (c != lastCol || d != lastDeg) {
                            lastCol = c
                            lastDeg = d
                            latestOnSetCell(c, d, paintValue)
                        }
                    }
                }
            }
    ) {
        val nowNs = animTick
        val cols = 16
        val rows = 12
        val cellW = size.width / cols.toFloat()
        val cellH = size.height / rows.toFloat()
        val pad = 1.6.dp.toPx()

        // 1. Draw 16×12 grid background (tonic rows highlighted subtly + bar dividers every 4 steps)
        for (rTop in 0 until rows) {
            val deg = 11 - rTop
            val isTonic = (deg % scaleLen) == 0
            val y = rTop * cellH
            if (isTonic) {
                drawRect(
                    color = StudioCyan.copy(alpha = 0.065f),
                    topLeft = Offset(0f, y),
                    size = Size(size.width, cellH)
                )
            }
            drawLine(
                color = Color.White.copy(alpha = if (isTonic) 0.12f else 0.05f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 0.8f
            )
        }

        for (c in 0 until cols) {
            val x = c * cellW
            val isBeatStart = (c % 4) == 0
            drawLine(
                color = Color.White.copy(alpha = if (isBeatStart) 0.16f else 0.05f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = if (isBeatStart) 1.2f else 0.7f
            )
        }

        // 2. Draw painted note cells
        for (c in 0 until cols) {
            val mask = grid[c]
            if (mask == 0) continue
            for (deg in 0 until rows) {
                if (((mask ushr deg) and 1) == 0) continue
                val rTop = 11 - deg
                val x = c * cellW + pad
                val y = rTop * cellH + pad
                val w = (cellW - pad * 2f).coerceAtLeast(2f)
                val h = (cellH - pad * 2f).coerceAtLeast(2f)

                // Check if any enabled playhead is currently sitting on this column -> brighten!
                var activeColor: Color? = null
                for (hIdx in 0 until 4) {
                    if (playheads[hIdx].enabled && fugueSteps[hIdx] == c) {
                        activeColor = ORBIT_NEON_COLORS[hIdx]
                        break
                    }
                }

                val fill = activeColor ?: Color(0xFF38BDF8)
                drawRoundRect(
                    color = fill.copy(alpha = if (activeColor != null) 0.95f else 0.56f),
                    topLeft = Offset(x, y),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(4.dp.toPx())
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = if (activeColor != null) 0.75f else 0.25f),
                    topLeft = Offset(x, y),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }

        // 3. Draw 4 colored vertical playhead cursors with glowing caps
        for (hIdx in 0 until 4) {
            val ph = playheads[hIdx]
            if (!ph.enabled) continue
            val col = fugueSteps[hIdx]
            val drawCol = if (col in 0..15) col else ph.startStep.coerceIn(0, 15)
            val color = ORBIT_NEON_COLORS[hIdx]
            val x = drawCol * cellW + cellW * (0.22f + hIdx * 0.18f)

            val hitAgeMs = if (nowNs > 0L && fugueHitNanos[hIdx] > 0L) {
                ((nowNs - fugueHitNanos[hIdx]) / 1_000_000L).coerceIn(0L, 200L)
            } else 200L
            val flash = if (hitAgeMs < 150L) (1f - hitAgeMs / 150f) else 0f

            // Column translucent aura when running
            if (col in 0..15) {
                drawRect(
                    color = color.copy(alpha = 0.08f + flash * 0.12f),
                    topLeft = Offset(drawCol * cellW, 0f),
                    size = Size(cellW, size.height)
                )
            }
            // Playhead vertical laser line
            drawLine(
                color = color.copy(alpha = if (col in 0..15) 0.92f else 0.38f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = (2.0.dp.toPx() + flash * 1.4.dp.toPx()),
                cap = StrokeCap.Round
            )
            // Top diamond/dot indicator
            drawCircle(
                color = if (flash > 0.3f) Color.White else color,
                radius = 4.dp.toPx() + flash * 2.dp.toPx(),
                center = Offset(x, 4.dp.toPx() + hIdx * 2.dp.toPx())
            )
        }
    }
}
