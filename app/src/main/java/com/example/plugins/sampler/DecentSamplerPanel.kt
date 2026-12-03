package com.example.plugins.sampler

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val DsAccent = Color(0xFF38BDF8)

/**
 * Memory-safe bounded LRU image decoder for Decent Sampler UI bitmaps (`bgImage`, `<image>`,
 * `customSkinImage` filmstrips, button state images).
 *
 * Always decodes on [Dispatchers.IO] with two-pass `inJustDecodeBounds` + power-of-2 `inSampleSize`
 * downscaling to guarantee zero OOM crashes on high-resolution Pianobook skins.
 */
object DecentBitmapCache {

    private const val MAX_ENTRIES = 32
    private const val MAX_STANDARD_DIM = 1600
    private const val MAX_FILMSTRIP_DIM = 4096

    private val lock = Any()
    private val cache = object : LinkedHashMap<String, ImageBitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    fun clearForContainer(containerPath: String) {
        synchronized(lock) {
            val it = cache.entries.iterator()
            while (it.hasNext()) {
                if (it.next().key.startsWith("$containerPath|")) {
                    it.remove()
                }
            }
        }
    }

    suspend fun loadBitmap(
        ui: DecentUiDefinition,
        relativePath: String,
        isFilmstrip: Boolean = false
    ): ImageBitmap? {
        val clean = relativePath.trim().replace('\\', '/').trimStart('/').removePrefix("./")
        if (clean.isEmpty() || ui.sourceContainerPath.isBlank()) return null

        val key = "${ui.sourceContainerPath}|${ui.presetBasePath}|$clean|$isFilmstrip"
        synchronized(lock) {
            cache[key]?.let { return it }
        }

        val decoded = withContext(Dispatchers.IO) {
            decodeImageBytes(ui, clean)?.let { rawBytes ->
                decodeDownscaled(rawBytes, if (isFilmstrip) MAX_FILMSTRIP_DIM else MAX_STANDARD_DIM)
            }
        } ?: return null

        val img = decoded.asImageBitmap()
        synchronized(lock) {
            cache[key] = img
        }
        return img
    }

    private fun decodeImageBytes(ui: DecentUiDefinition, cleanRelPath: String): ByteArray? {
        return try {
            if (ui.isZipLibrary) {
                val container = File(ui.sourceContainerPath)
                if (!container.isFile) return null
                ZipFile(container).use { zip ->
                    val candidates = buildList {
                        if (ui.presetBasePath.isNotEmpty()) add("${ui.presetBasePath}/$cleanRelPath")
                        add(cleanRelPath)
                    }
                    // Fast exact match first
                    for (c in candidates) {
                        zip.getEntry(c)?.let { ze ->
                            return zip.getInputStream(ze).use { it.readBytes() }
                        }
                    }
                    // Case-insensitive & basename fallback
                    val lowerTargets = candidates.map { it.lowercase(Locale.ROOT) }.toSet()
                    val baseLower = cleanRelPath.substringAfterLast('/').lowercase(Locale.ROOT)
                    var fallbackEntry: java.util.zip.ZipEntry? = null
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val ze = entries.nextElement()
                        if (ze.isDirectory) continue
                        val norm = ze.name.replace('\\', '/').trimStart('/').lowercase(Locale.ROOT)
                        if (norm in lowerTargets) {
                            return zip.getInputStream(ze).use { it.readBytes() }
                        }
                        if (fallbackEntry == null && (norm == baseLower || norm.endsWith("/$baseLower"))) {
                            fallbackEntry = ze
                        }
                    }
                    fallbackEntry?.let { ze -> zip.getInputStream(ze).use { it.readBytes() } }
                }
            } else {
                val baseDir = File(ui.presetBasePath).takeIf { it.isDirectory }
                    ?: File(ui.sourceContainerPath).parentFile
                    ?: return null
                val direct = File(baseDir, cleanRelPath)
                if (direct.isFile) return direct.readBytes()
                val targetLower = cleanRelPath.lowercase(Locale.ROOT)
                val baseLower = targetLower.substringAfterLast('/')
                val found = baseDir.walkTopDown().maxDepth(5).firstOrNull { f ->
                    if (!f.isFile) return@firstOrNull false
                    val rel = f.absolutePath.removePrefix(baseDir.absolutePath)
                        .replace('\\', '/').trimStart('/').lowercase(Locale.ROOT)
                    rel == targetLower || f.name.lowercase(Locale.ROOT) == baseLower
                }
                found?.readBytes()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeDownscaled(bytes: ByteArray, maxDim: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sampleSize = 1
            while (srcW / sampleSize > maxDim || srcH / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: OutOfMemoryError) {
            synchronized(lock) { cache.clear() }
            null
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * Dynamic Jetpack Compose panel rendering a Decent Sampler preset's `<ui>` definition with
 * proportional aspect-ratio scaling (`width x height`), custom skins/filmstrips, crisp vector
 * fallback controls, multi-tab navigation, and zero-allocation real-time binding updates.
 */
@Composable
fun DecentSamplerPanel(
    bundle: DecentLoadedUiBundle,
    onMacroParamChange: (String, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val ui = bundle.ui
    var selectedTabIdx by remember(bundle) { mutableIntStateOf(0) }
    val safeTabIdx = selectedTabIdx.coerceIn(0, (ui.tabs.size - 1).coerceAtLeast(0))
    val activeTab = ui.tabs.getOrNull(safeTabIdx)

    // Floating live readout pill while user drags any knob/slider
    var activeReadoutText by remember(bundle) { mutableStateOf<String?>(null) }

    // Async background bitmap for current tab (or global bgImage)
    val bgPath = activeTab?.bgImage?.takeIf { it.isNotBlank() } ?: ui.bgImage
    var bgBitmap by remember(ui.sourceContainerPath, bgPath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(ui.sourceContainerPath, bgPath) {
        bgBitmap = if (bgPath.isNotBlank()) {
            DecentBitmapCache.loadBitmap(ui, bgPath, isFilmstrip = false)
        } else {
            null
        }
    }

    val panelBgColor = Color(activeTab?.bgColorArgb ?: ui.bgColorArgb)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("decent_sampler_panel"),
        shape = RoundedCornerShape(14.dp),
        color = StudioPanelHigh,
        border = BorderStroke(1.dp, DsAccent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Optional tab switcher when the preset defines multiple <tab>s
            if (ui.tabs.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ui.tabs.forEachIndexed { idx, tab ->
                        val active = idx == safeTabIdx
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = if (active) DsAccent.copy(alpha = 0.22f) else StudioObsidian,
                            border = BorderStroke(1.dp, if (active) DsAccent else StudioBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .clickable { selectedTabIdx = idx }
                                .testTag("ds_tab_$idx")
                        ) {
                            Text(
                                text = tab.name,
                                color = if (active) DsAccent else StudioTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            // Proportional aspect-ratio-preserving canvas for <ui width height>
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val uiW = ui.width.coerceAtLeast(120f)
                val uiH = ui.height.coerceAtLeast(80f)
                val availW = maxWidth.value.coerceAtLeast(160f)
                val maxPanelH = 420f
                val scale = minOf(availW / uiW, maxPanelH / uiH).coerceIn(0.25f, 2.5f)
                val renderedW = (uiW * scale).dp
                val renderedH = (uiH * scale).dp

                Box(
                    modifier = Modifier
                        .width(renderedW)
                        .height(renderedH)
                        .clip(RoundedCornerShape(10.dp))
                        .background(panelBgColor)
                        .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                ) {
                    bgBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp,
                            contentDescription = "Интерфейс инструмента",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    val controls = activeTab?.controls.orEmpty()
                    for (ctrl in controls) {
                        DecentControlItem(
                            bundle = bundle,
                            control = ctrl,
                            scale = scale,
                            onMacroParamChange = onMacroParamChange,
                            onReadoutChange = { activeReadoutText = it }
                        )
                    }

                    // Live floating readout pill while adjusting any knob/slider
                    activeReadoutText?.let { readout ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color(0xDD0B0E14),
                            border = BorderStroke(1.dp, DsAccent.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = readout,
                                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = DsAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DecentControlItem(
    bundle: DecentLoadedUiBundle,
    control: DecentUiControl,
    scale: Float,
    onMacroParamChange: (String, Float) -> Unit,
    onReadoutChange: (String?) -> Unit
) {
    val initVal = bundle.controlValues[control.id] ?: control.defaultValue
    var value by remember(bundle, control.id) { mutableFloatStateOf(initVal) }

    val boxModifier = Modifier
        .offset(x = (control.x * scale).dp, y = (control.y * scale).dp)
        .size(
            width = (control.width * scale).coerceAtLeast(12f).dp,
            height = (control.height * scale).coerceAtLeast(12f).dp
        )
        .testTag("ds_ctrl_${control.id}")

    fun commitValue(newVal: Float) {
        value = newVal
        bundle.controlValues[control.id] = newVal
        DecentBindingRouter.applyControlValue(
            control = control,
            newValue = newVal,
            runtimeInfo = bundle.runtimeInfo,
            state = bundle.runtimeState,
            isInitialLoad = false,
            onMacroParamSync = onMacroParamChange
        )
    }

    when (control.kind) {
        DecentControlKind.LABEL -> {
            Box(modifier = boxModifier, contentAlignment = Alignment.Center) {
                Text(
                    text = control.label,
                    color = Color(control.textColorArgb),
                    fontSize = (control.textSize * scale).coerceIn(8f, 28f).sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        DecentControlKind.IMAGE -> {
            var bmp by remember(bundle.ui.sourceContainerPath, control.imagePath) {
                mutableStateOf<ImageBitmap?>(null)
            }
            LaunchedEffect(bundle.ui.sourceContainerPath, control.imagePath) {
                if (control.imagePath.isNotBlank()) {
                    bmp = DecentBitmapCache.loadBitmap(bundle.ui, control.imagePath, isFilmstrip = false)
                }
            }
            Box(modifier = boxModifier) {
                bmp?.let {
                    Image(
                        bitmap = it,
                        contentDescription = control.label.ifBlank { null },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        DecentControlKind.BUTTON -> {
            val states = control.buttonStates
            val stateIdx = if (states.isNotEmpty()) value.toInt().coerceIn(0, states.lastIndex) else value.toInt()
            val currentState = states.getOrNull(stateIdx)
            val stateImgPath = currentState?.mainImage?.takeIf { it.isNotBlank() } ?: control.imagePath

            var stateBmp by remember(bundle.ui.sourceContainerPath, stateImgPath) {
                mutableStateOf<ImageBitmap?>(null)
            }
            LaunchedEffect(bundle.ui.sourceContainerPath, stateImgPath) {
                stateBmp = if (stateImgPath.isNotBlank()) {
                    DecentBitmapCache.loadBitmap(bundle.ui, stateImgPath, isFilmstrip = false)
                } else {
                    null
                }
            }

            val isOn = stateIdx > 0
            val labelText = currentState?.name?.takeIf { it.isNotBlank() }
                ?: control.label.takeIf { it.isNotBlank() }
                ?: if (isOn) "ON" else "OFF"

            Box(
                modifier = boxModifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        val nextIdx = if (states.size > 1) {
                            (stateIdx + 1) % states.size
                        } else {
                            if (stateIdx == 0) 1 else 0
                        }
                        commitValue(nextIdx.toFloat())
                    },
                contentAlignment = Alignment.Center
            ) {
                if (stateBmp != null) {
                    Image(
                        bitmap = stateBmp!!,
                        contentDescription = labelText,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isOn) Color(control.trackForegroundColorArgb).copy(alpha = 0.28f) else Color(0xBB141A24),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isOn) Color(control.trackForegroundColorArgb) else StudioBorder
                        ),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                            Text(
                                text = labelText,
                                color = Color(control.textColorArgb),
                                fontSize = (control.textSize * scale * 0.85f).coerceIn(8f, 18f).sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        DecentControlKind.MENU -> {
            var expanded by remember { mutableStateOf(false) }
            val options = control.menuOptions
            val activeIdx = (value.toInt() - 1).coerceIn(0, (options.size - 1).coerceAtLeast(0))
            val currentName = options.getOrNull(activeIdx)?.name?.takeIf { it.isNotBlank() }
                ?: control.label.ifBlank { "Option" }

            Box(modifier = boxModifier) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xCC121722),
                    border = BorderStroke(1.dp, DsAccent.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { expanded = true }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = currentName,
                            color = Color(control.textColorArgb),
                            fontSize = (control.textSize * scale * 0.82f).coerceIn(8f, 16f).sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Выбрать опцию",
                            tint = DsAccent,
                            modifier = Modifier.size((16f * scale).coerceIn(10f, 20f).dp)
                        )
                    }
                }

                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    options.forEachIndexed { idx, opt ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = opt.name.ifBlank { "Option ${idx + 1}" },
                                    fontWeight = if (idx == activeIdx) FontWeight.Bold else FontWeight.Normal,
                                    color = if (idx == activeIdx) DsAccent else StudioTextPrimary
                                )
                            },
                            onClick = {
                                expanded = false
                                // 1-based menu value per DECENT_SPEC.md
                                commitValue((idx + 1).toFloat())
                            }
                        )
                    }
                }
            }
        }

        DecentControlKind.LINEAR_VERTICAL, DecentControlKind.LINEAR_HORIZONTAL -> {
            val isVert = control.kind == DecentControlKind.LINEAR_VERTICAL
            val span = (control.maxValue - control.minValue).takeIf { it > 1e-6f } ?: 1f
            val norm = ((value - control.minValue) / span).coerceIn(0f, 1f)
            val fgColor = Color(control.trackForegroundColorArgb)
            val bgColor = Color(control.trackBackgroundColorArgb)

            Box(
                modifier = boxModifier
                    .pointerInput(control.id, control.minValue, control.maxValue) {
                        detectDragGestures(
                            onDragEnd = { onReadoutChange(null) },
                            onDragCancel = { onReadoutChange(null) },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val dim = if (isVert) size.height.coerceAtLeast(1) else size.width.coerceAtLeast(1)
                                val deltaNorm = if (isVert) -dragAmount.y / dim else dragAmount.x / dim
                                val nextVal = (value + deltaNorm * span).coerceIn(control.minValue, control.maxValue)
                                commitValue(nextVal)
                                onReadoutChange(formatControlReadout(control, nextVal))
                            }
                        )
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val trackW = if (isVert) (size.width * 0.28f).coerceAtLeast(4f) else size.width
                    val trackH = if (isVert) size.height else (size.height * 0.28f).coerceAtLeast(4f)
                    val trackLeft = (size.width - trackW) * 0.5f
                    val trackTop = (size.height - trackH) * 0.5f

                    drawRoundRect(
                        color = bgColor,
                        topLeft = Offset(trackLeft, trackTop),
                        size = Size(trackW, trackH),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                    if (isVert) {
                        val fillH = trackH * norm
                        drawRoundRect(
                            color = fgColor,
                            topLeft = Offset(trackLeft, trackTop + trackH - fillH),
                            size = Size(trackW, fillH),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                        val thumbY = trackTop + trackH - fillH
                        drawCircle(
                            color = Color.White,
                            radius = (size.width * 0.36f).coerceIn(5f, 14f),
                            center = Offset(size.width * 0.5f, thumbY.coerceIn(6f, size.height - 6f))
                        )
                    } else {
                        val fillW = trackW * norm
                        drawRoundRect(
                            color = fgColor,
                            topLeft = Offset(trackLeft, trackTop),
                            size = Size(fillW, trackH),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                        val thumbX = trackLeft + fillW
                        drawCircle(
                            color = Color.White,
                            radius = (size.height * 0.36f).coerceIn(5f, 14f),
                            center = Offset(thumbX.coerceIn(6f, size.width - 6f), size.height * 0.5f)
                        )
                    }
                }
            }
        }

        DecentControlKind.LABELED_KNOB,
        DecentControlKind.ROTARY,
        DecentControlKind.CUSTOM_SKIN_VERTICAL_DRAG,
        DecentControlKind.CUSTOM_SKIN_HORIZONTAL_DRAG -> {
            val span = (control.maxValue - control.minValue).takeIf { it > 1e-6f } ?: 1f
            val norm = ((value - control.minValue) / span).coerceIn(0f, 1f)
            val isHorizDrag = control.kind == DecentControlKind.CUSTOM_SKIN_HORIZONTAL_DRAG
            val hasFilmstrip = control.customSkinImage.isNotBlank() && control.customSkinNumFrames > 1

            var filmstripBmp by remember(bundle.ui.sourceContainerPath, control.customSkinImage) {
                mutableStateOf<ImageBitmap?>(null)
            }
            LaunchedEffect(bundle.ui.sourceContainerPath, control.customSkinImage, hasFilmstrip) {
                filmstripBmp = if (hasFilmstrip) {
                    DecentBitmapCache.loadBitmap(bundle.ui, control.customSkinImage, isFilmstrip = true)
                } else {
                    null
                }
            }

            val dragMod = boxModifier
                .pointerInput(control.id, control.defaultValue) {
                    detectTapGestures(
                        onDoubleTap = {
                            commitValue(control.defaultValue.coerceIn(control.minValue, control.maxValue))
                            onReadoutChange(formatControlReadout(control, control.defaultValue))
                        }
                    )
                }
                .pointerInput(control.id, control.minValue, control.maxValue, isHorizDrag) {
                    detectDragGestures(
                        onDragEnd = { onReadoutChange(null) },
                        onDragCancel = { onReadoutChange(null) },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val deltaPx = if (isHorizDrag) dragAmount.x else -dragAmount.y
                            val sensitivity = 180f
                            val nextVal = (value + (deltaPx / sensitivity) * span)
                                .coerceIn(control.minValue, control.maxValue)
                            commitValue(nextVal)
                            onReadoutChange(formatControlReadout(control, nextVal))
                        }
                    )
                }

            Box(modifier = dragMod, contentAlignment = Alignment.Center) {
                val bmp = filmstripBmp
                if (bmp != null && control.customSkinNumFrames > 1) {
                    // Filmstrip sprite rendering (vertical or horizontal)
                    val frames = control.customSkinNumFrames
                    val frameIdx = (norm * (frames - 1)).roundToInt().coerceIn(0, frames - 1)
                    val isHorizontalStrip = control.customSkinImageOrientation == "horizontal"
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val srcW = if (isHorizontalStrip) (bmp.width / frames).coerceAtLeast(1) else bmp.width
                        val srcH = if (isHorizontalStrip) bmp.height else (bmp.height / frames).coerceAtLeast(1)
                        val srcOff = if (isHorizontalStrip) {
                            IntOffset(frameIdx * srcW, 0)
                        } else {
                            IntOffset(0, frameIdx * srcH)
                        }
                        drawImage(
                            image = bmp,
                            srcOffset = srcOff,
                            srcSize = IntSize(srcW, srcH),
                            dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
                        )
                    }
                } else {
                    // Crisp vector rotary knob fallback
                    val fgColor = Color(control.trackForegroundColorArgb)
                    val bgColor = Color(control.trackBackgroundColorArgb)
                    val showLabel = control.kind == DecentControlKind.LABELED_KNOB && control.label.isNotBlank()

                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Canvas(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            val d = minOf(size.width, size.height) * 0.82f
                            if (d < 8f) return@Canvas
                            val r = d * 0.5f
                            val cx = size.width * 0.5f
                            val cy = size.height * 0.5f
                            val strokeW = (d * 0.11f).coerceIn(2f, 6f)
                            val arcTopLeft = Offset(cx - r, cy - r)
                            val arcSize = Size(d, d)

                            // Background track arc (135 deg -> +270 deg sweep)
                            drawArc(
                                color = bgColor,
                                startAngle = 135f,
                                sweepAngle = 270f,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                            // Active value arc
                            drawArc(
                                color = fgColor,
                                startAngle = 135f,
                                sweepAngle = 270f * norm,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                            // Dark metallic cap
                            drawCircle(
                                color = Color(0xFF1A202E),
                                radius = (r - strokeW * 0.85f).coerceAtLeast(3f),
                                center = Offset(cx, cy)
                            )
                            // Pointer line
                            val angleRad = (135.0 + 270.0 * norm) * (PI / 180.0)
                            val pStart = Offset(
                                cx + (cos(angleRad) * (r * 0.25f)).toFloat(),
                                cy + (sin(angleRad) * (r * 0.25f)).toFloat()
                            )
                            val pEnd = Offset(
                                cx + (cos(angleRad) * (r * 0.72f)).toFloat(),
                                cy + (sin(angleRad) * (r * 0.72f)).toFloat()
                            )
                            drawLine(
                                color = fgColor,
                                start = pStart,
                                end = pEnd,
                                strokeWidth = (strokeW * 0.7f).coerceIn(1.5f, 3.5f),
                                cap = StrokeCap.Round
                            )
                        }

                        if (showLabel) {
                            Text(
                                text = control.label,
                                color = Color(control.textColorArgb),
                                fontSize = (control.textSize * scale * 0.76f).coerceIn(8f, 15f).sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatControlReadout(control: DecentUiControl, value: Float): String {
    val title = control.label.ifBlank { control.parameterName.ifBlank { "Value" } }
    val numText = when (control.valueType) {
        "percent" -> "${(value * 100f).roundToInt()}%"
        "int" -> "${value.roundToInt()}"
        else -> {
            val span = control.maxValue - control.minValue
            when {
                span >= 50f -> "${value.roundToInt()}"
                span >= 5f -> String.format(Locale.US, "%.1f", value)
                else -> String.format(Locale.US, "%.2f", value)
            }
        }
    }
    return "$title: $numText"
}
