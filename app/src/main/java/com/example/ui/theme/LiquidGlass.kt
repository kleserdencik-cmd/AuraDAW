package com.example.ui.theme

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.abs

/**
 * Apple iOS 26 / Logic Pro Liquid Glass Material Design System for AuraDAW.
 *
 * Uses real optical refraction via `io.github.kyant0:backdrop:1.0.6` (`rememberLayerBackdrop`,
 * `layerBackdrop`, `drawBackdrop`, `vibrancy`, `blur`, `lens`, `Highlight.Default`, `Shadow.Default`).
 *
 * CRITICAL SAFETY INVARIANT (prevents native SIGSEGV):
 * `LocalStudioBackdrop` is ONLY provided in Layer 2 (siblings of `MainWorkspaceLayer` inside the
 * root `Box`). Inside Layer 1 (`MainWorkspaceLayer`), `LocalStudioBackdrop.current` is ALWAYS `null`,
 * making accidental nested `drawBackdrop` inside `layerBackdrop` impossible!
 */
val LocalStudioBackdrop = compositionLocalOf<Backdrop?> { null }

/**
 * Root-level coordinate offset (positionInRoot) of the Studio root `Box` so floating radial menus
 * and anchored popovers hoisted to Layer 2 align pixel-perfectly with touches inside Layer 1.
 */
val LocalStudioRootOffset = compositionLocalOf { Offset.Zero }

private val isRobolectricEnv: Boolean =
    Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

object LiquidGlassColors {
    val GlassTopHighlight = Color(0x52FFFFFF)       // Crisp specular top rim
    val GlassSideRim = Color(0x28CBE8FF)            // Cool optical glass refraction edge
    val GlassBottomRim = Color(0x18FFFFFF)          // Subtle underside bounce light
    val GlassRefractionTint = Color(0xFF101520).copy(alpha = 0.22f)
    val GlassPopoverTint = Color(0xFF0E131D).copy(alpha = 0.28f)
    val GlassBarTop = Color(0x96141B29)             // Fallback translucent glass top
    val GlassBarBottom = Color(0xB40A0F18)          // Fallback deep glass floor
    val GlassCapsuleFillTop = Color(0x42FFFFFF)     // Lightweight inner lens capsule top
    val GlassCapsuleFillBottom = Color(0x280E1522)  // Lightweight inner lens capsule bottom
    val GlassDialogTop = Color(0xCC131B2A)          // Fallback floating modal surface
    val GlassDialogBottom = Color(0xDC0A0F19)       // Fallback deep modal base
    val AbletonLinkBlue = Color(0xFF38BDF8)         // Signature Logic Pro Link Sync blue
    val AmpGoldAccent = Color(0xFFF5B041)           // Classic tube guitar amp gold
    val BassCobaltAccent = Color(0xFF3B82F6)        // Classic bass amp cobalt blue
}

/**
 * Apple iOS 26 / Fluid Interfaces bouncy spring physics presets.
 */
object StudioMotion {
    val DrawerSpringFloat = spring<Float>(
        dampingRatio = 0.68f,
        stiffness = 340f
    )
    val DrawerSpringOffset = spring<IntOffset>(
        dampingRatio = 0.68f,
        stiffness = 340f
    )
    val DrawerSpringSize = spring<IntSize>(
        dampingRatio = 0.68f,
        stiffness = 340f
    )
    val PopoverSpring = spring<Float>(
        dampingRatio = 0.56f,
        stiffness = 400f
    )
    val PillSlideSpring = spring<Dp>(
        dampingRatio = 0.58f,
        stiffness = 360f
    )
    val BouncyClickSpring = spring<Float>(
        dampingRatio = 0.45f,
        stiffness = 420f
    )

    // Backwards-compatible aliases used across Studio drawers and sheets
    val PanelSpringFloat = DrawerSpringFloat
    val PanelSpringOffset = DrawerSpringOffset
    val PanelSpringSize = DrawerSpringSize
    val MicroPressSpring = BouncyClickSpring
}

/**
 * Safe subtle haptic feedback helpers.
 */
fun HapticFeedback.tick() = performHapticFeedback(HapticFeedbackType.TextHandleMove)
fun HapticFeedback.confirm() = performHapticFeedback(HapticFeedbackType.LongPress)

/**
 * Apple iOS 26 "Squish & Pop" tactile button modifier:
 * - Scales smoothly to 0.91f with a soft radial highlight flash while pressed
 * - Bounces back on release with `spring(dampingRatio = 0.45f, stiffness = 420f)`
 * - Fires subtle `HapticFeedbackType.TextHandleMove` haptic feedback on tap
 */
fun Modifier.appleBouncyClick(
    enabled: Boolean = true,
    pressedScale: Float = 0.91f,
    hapticEnabled: Boolean = true,
    glowColor: Color = Color.White,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = StudioMotion.BouncyClickSpring,
        label = "apple_bouncy_scale"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.22f else 0f,
        animationSpec = StudioMotion.BouncyClickSpring,
        label = "apple_bouncy_glow"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (glowAlpha > 0.005f) {
                val radius = maxOf(size.width, size.height) * 0.72f
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = glowAlpha),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = radius.coerceAtLeast(1f)
                    )
                )
            }
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = {
                if (hapticEnabled) haptic.tick()
                onClick()
            }
        )
}

/**
 * Apple iOS 26 "Squish & Pop" tactile modifier supporting click + longClick + doubleClick.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.appleBouncyCombinedClick(
    enabled: Boolean = true,
    pressedScale: Float = 0.91f,
    hapticEnabled: Boolean = true,
    glowColor: Color = Color.White,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = StudioMotion.BouncyClickSpring,
        label = "apple_bouncy_comb_scale"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.22f else 0f,
        animationSpec = StudioMotion.BouncyClickSpring,
        label = "apple_bouncy_comb_glow"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (glowAlpha > 0.005f) {
                val radius = maxOf(size.width, size.height) * 0.72f
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = glowAlpha),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = radius.coerceAtLeast(1f)
                    )
                )
            }
        }
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = {
                if (hapticEnabled) haptic.tick()
                onClick()
            },
            onLongClick = onLongClick?.let { cb ->
                {
                    if (hapticEnabled) haptic.confirm()
                    cb()
                }
            },
            onDoubleClick = onDoubleClick?.let { cb ->
                {
                    if (hapticEnabled) haptic.tick()
                    cb()
                }
            }
        )
}

/**
 * Tactile press scale animation upgraded to Apple iOS 26 Squish & Pop (`1.0f -> 0.91f`,
 * `dampingRatio = 0.45f, stiffness = 420f`) with subtle radial touch highlight.
 */
fun Modifier.tactilePressScale(
    interactionSource: MutableInteractionSource? = null,
    enabled: Boolean = true,
    pressedScale: Float = 0.91f
): Modifier = composed {
    if (!enabled) return@composed this
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = StudioMotion.BouncyClickSpring,
        label = "tactile_press_scale"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (pressed) 0.18f else 0f,
        animationSpec = StudioMotion.BouncyClickSpring,
        label = "tactile_press_glow"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (glowAlpha > 0.005f) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = glowAlpha), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = maxOf(size.width, size.height).coerceAtLeast(1f) * 0.7f
                    )
                )
            }
        }
}

/**
 * Real optical Liquid Glass surface powered by `io.github.kyant0:backdrop:1.0.6`.
 *
 * When rendered inside Layer 2 (`LocalStudioBackdrop.current != null`), draws genuine
 * background sampling, vibrancy, Gaussian blur, curved edge-refraction lens with chromatic
 * aberration, specular rim `Highlight.Default`, soft `Shadow.Default`, and subtle dark glass tint
 * (`Color(0xFF101520).copy(alpha = 0.22f)`).
 *
 * When rendered inside Layer 1 (`LocalStudioBackdrop.current == null`) or when glass is disabled,
 * gracefully falls back to a lightweight translucent glass surface (preventing any nested
 * `drawBackdrop` inside `layerBackdrop`).
 */
fun Modifier.studioLiquidGlass(
    shape: Shape = RoundedCornerShape(28.dp),
    tintColor: Color = LiquidGlassColors.GlassRefractionTint,
    accentRim: Color = StudioCyan,
    accentIntensity: Float = 0.22f,
    blurRadius: Dp = 10.dp,
    refractionHeight: Dp = 14.dp,
    refractionAmount: Dp = 26.dp,
    chromaticAberration: Boolean = true,
    enabled: Boolean = true
): Modifier = composed {
    if (!enabled) {
        return@composed this
            .clip(shape)
            .background(StudioGraphite.copy(alpha = 0.94f))
            .border(1.dp, StudioBorder, shape)
    }

    val backdrop = LocalStudioBackdrop.current
    if (backdrop != null && !isRobolectricEnv) {
        val rimBrush = remember(accentRim, accentIntensity) {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.34f),
                    accentRim.copy(alpha = (0.24f * accentIntensity + 0.08f).coerceIn(0.08f, 0.50f)),
                    Color.White.copy(alpha = 0.14f)
                )
            )
        }
        val supportsLensShape = shape is CornerBasedShape
        this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    val minSide = minOf(size.width, size.height)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        vibrancy()
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val blurPx = blurRadius.toPx()
                        if (blurPx > 0.5f) {
                            blur(blurPx)
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        supportsLensShape &&
                        minSide > 8f
                    ) {
                        val safeHeight = refractionHeight.toPx()
                            .coerceIn(1f, (minSide * 0.42f).coerceAtLeast(1f))
                        val safeAmount = refractionAmount.toPx()
                            .coerceIn(1f, (minSide * 0.55f).coerceAtLeast(1f))
                        lens(
                            refractionHeight = safeHeight,
                            refractionAmount = safeAmount,
                            depthEffect = true,
                            chromaticAberration = chromaticAberration
                        )
                    }
                },
                highlight = { Highlight.Default },
                shadow = { Shadow.Default },
                onDrawSurface = {
                    drawRect(tintColor)
                }
            )
            .border(width = 0.85.dp, brush = rimBrush, shape = shape)
    } else {
        // Lightweight translucent glass fallback (Layer 1 inner surfaces or JVM Robolectric tests)
        this.liquidGlassSurface(
            shape = shape,
            cornerRadiusDp = 24.dp,
            tintTop = tintColor.copy(alpha = (tintColor.alpha + 0.42f).coerceAtMost(0.84f)),
            tintBottom = Color(0xFF0A0F18).copy(alpha = (tintColor.alpha + 0.52f).coerceAtMost(0.90f)),
            accent = accentRim,
            accentIntensity = accentIntensity,
            refractionStrength = 0.9f,
            elevation = if (backdrop != null) 14.dp else 0.dp,
            enabled = true
        )
    }
}

/**
 * AGSL fallback optical sheen shader used only on Layer 1 surfaces (where `LocalStudioBackdrop` is
 * intentionally null) or Android 13+ when no sibling backdrop is attached.
 */
private const val LIQUID_GLASS_AGSL = """
    uniform float2 uResolution;
    uniform float4 uTintTop;
    uniform float4 uTintBottom;
    uniform float4 uAccent;
    uniform float uCornerRadius;
    uniform float uRefractionStrength;

    float roundedBoxSdf(float2 p, float2 halfSize, float r) {
        float2 q = abs(p) - halfSize + r;
        return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    }

    half4 main(float2 fragCoord) {
        float2 res = max(uResolution, float2(1.0, 1.0));
        float2 uv = fragCoord / res;
        float2 center = res * 0.5;
        float2 p = fragCoord - center;
        float r = min(uCornerRadius, min(center.x, center.y));
        float sdf = roundedBoxSdf(p, center, r);

        float edgeBand = clamp(1.0 - (-sdf / max(min(res.x, res.y) * 0.22, 10.0)), 0.0, 1.0);
        float fresnel = pow(max(edgeBand, 0.0001), 2.2) * uRefractionStrength;

        float refractedY = clamp(uv.y + (uv.y - 0.5) * fresnel * 0.35, 0.0, 1.0);
        float4 base = mix(uTintTop, uTintBottom, refractedY);

        float topSheen = exp(-uv.y * 7.5) * (0.14 + 0.10 * (1.0 - abs(uv.x - 0.5) * 1.4));
        float bottomBounce = exp(-(1.0 - uv.y) * 11.0) * 0.06;
        float rimGlow = smoothstep(0.62, 1.0, edgeBand) * (0.18 * uRefractionStrength);
        float accentGlow = fresnel * 0.20 * uAccent.a;

        float3 rgb = base.rgb
            + float3(0.86, 0.94, 1.0) * (topSheen + bottomBounce)
            + mix(float3(0.76, 0.90, 1.0), uAccent.rgb, 0.45) * rimGlow
            + uAccent.rgb * accentGlow;

        float alpha = clamp(base.a + rimGlow * 0.18, 0.0, 0.92);
        return half4(clamp(rgb, 0.0, 1.0) * alpha, alpha);
    }
"""

fun Modifier.liquidGlassBackdropBlur(
    radiusDp: Dp = 18.dp,
    enabled: Boolean = true
): Modifier {
    if (!enabled || isRobolectricEnv || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return this
    return this.graphicsLayer {
        val radiusPx = radiusDp.toPx().coerceAtLeast(1f)
        renderEffect = try {
            AndroidRenderEffect.createBlurEffect(
                radiusPx,
                radiusPx,
                Shader.TileMode.CLAMP
            ).asComposeRenderEffect()
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * Translucent Liquid Glass surface modifier.
 * Automatically upgrades to real `Kyant0/Backdrop` refraction whenever invoked inside Layer 2
 * (`LocalStudioBackdrop.current != null`), and falls back cleanly on Layer 1 / pre-API-33.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape = RoundedCornerShape(16.dp),
    cornerRadiusDp: Dp = 16.dp,
    tintTop: Color = LiquidGlassColors.GlassDialogTop,
    tintBottom: Color = LiquidGlassColors.GlassDialogBottom,
    accent: Color = StudioCyan,
    accentIntensity: Float = 0.28f,
    refractionStrength: Float = 1.0f,
    elevation: Dp = 0.dp,
    enabled: Boolean = true
): Modifier = composed {
    if (!enabled) {
        return@composed this
            .clip(shape)
            .background(StudioGraphite)
            .border(1.dp, StudioBorder, shape)
    }

    val backdrop = LocalStudioBackdrop.current
    if (backdrop != null && !isRobolectricEnv) {
        return@composed this.studioLiquidGlass(
            shape = shape,
            tintColor = LiquidGlassColors.GlassPopoverTint,
            accentRim = accent,
            accentIntensity = accentIntensity,
            blurRadius = 11.dp,
            refractionHeight = (13f * refractionStrength).coerceIn(8f, 20f).dp,
            refractionAmount = (24f * refractionStrength).coerceIn(14f, 34f).dp,
            chromaticAberration = true,
            enabled = true
        )
    }

    val borderBrush = Brush.verticalGradient(
        listOf(
            LiquidGlassColors.GlassTopHighlight,
            accent.copy(alpha = (0.26f * accentIntensity + 0.12f).coerceIn(0.10f, 0.58f)),
            LiquidGlassColors.GlassBottomRim
        )
    )

    val shadowMod = if (elevation > 0.dp) {
        this.shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = accent.copy(alpha = 0.22f),
            spotColor = Color.Black
        )
    } else this

    shadowMod
        .clip(shape)
        .drawWithCache {
            val agslBrush: Brush? = if (!isRobolectricEnv && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    val shader = RuntimeShader(LIQUID_GLASS_AGSL)
                    shader.setFloatUniform("uResolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                    shader.setFloatUniform("uTintTop", tintTop.red, tintTop.green, tintTop.blue, tintTop.alpha)
                    shader.setFloatUniform("uTintBottom", tintBottom.red, tintBottom.green, tintBottom.blue, tintBottom.alpha)
                    shader.setFloatUniform("uAccent", accent.red, accent.green, accent.blue, accentIntensity)
                    shader.setFloatUniform("uCornerRadius", cornerRadiusDp.toPx())
                    shader.setFloatUniform("uRefractionStrength", refractionStrength)
                    ShaderBrush(shader)
                } catch (_: Throwable) {
                    null
                }
            } else null

            val fallbackBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to tintTop,
                    0.45f to tintTop.copy(alpha = (tintTop.alpha * 0.94f).coerceIn(0f, 1f)),
                    1.0f to tintBottom
                )
            )
            val specularTopBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.14f),
                    0.26f to Color.Transparent,
                    0.84f to Color.Transparent,
                    1.0f to Color.White.copy(alpha = 0.05f)
                )
            )

            onDrawBehind {
                if (agslBrush != null) {
                    drawRect(brush = agslBrush)
                } else {
                    drawRect(brush = fallbackBrush)
                    drawRect(brush = specularTopBrush)
                }
            }
        }
        .border(width = 1.dp, brush = borderBrush, shape = shape)
}

/**
 * Translucent Liquid Glass bar (used for inner drawer headers in Layer 1, or floating bars in Layer 2).
 */
fun Modifier.liquidGlassBar(
    enabled: Boolean = true,
    shape: Shape = RectangleShape,
    accentTint: Color = StudioCyan
): Modifier = composed {
    if (!enabled) return@composed this.clip(shape).background(StudioGraphite)
    val backdrop = LocalStudioBackdrop.current
    if (backdrop != null && !isRobolectricEnv) {
        val safeShape = if (shape is CornerBasedShape) shape else RoundedCornerShape(14.dp)
        this.studioLiquidGlass(
            shape = safeShape,
            tintColor = LiquidGlassColors.GlassRefractionTint,
            accentRim = accentTint,
            accentIntensity = 0.18f,
            blurRadius = 10.dp,
            refractionHeight = 12.dp,
            refractionAmount = 22.dp,
            chromaticAberration = true,
            enabled = true
        )
    } else {
        this.liquidGlassSurface(
            shape = shape,
            cornerRadiusDp = if (shape == RectangleShape) 0.dp else 28.dp,
            tintTop = LiquidGlassColors.GlassBarTop,
            tintBottom = LiquidGlassColors.GlassBarBottom,
            accent = accentTint,
            accentIntensity = 0.18f,
            refractionStrength = 0.72f,
            elevation = 0.dp,
            enabled = true
        )
    }
}

/**
 * Lightweight translucent glass capsule for buttons & clusters inside floating bars.
 * Intentionally keeps high transparency (no opaque dark blue fill!) so the parent glass bar's
 * optical refraction stays visible right through every cluster.
 */
fun Modifier.liquidGlassCapsule(
    active: Boolean = false,
    accent: Color = StudioCyan,
    shape: Shape = RoundedCornerShape(14.dp),
    enabled: Boolean = true,
    selected: Boolean = active
): Modifier {
    val isActive = active || selected
    if (!enabled) {
        return this
            .clip(shape)
            .background(if (isActive) accent.copy(alpha = 0.22f) else StudioObsidian)
            .border(1.dp, if (isActive) accent else StudioBorder, shape)
    }
    val fillBrush = if (isActive) {
        Brush.verticalGradient(
            listOf(
                accent.copy(alpha = 0.34f),
                accent.copy(alpha = 0.14f),
                Color(0x380A101B)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.11f),
                Color.White.copy(alpha = 0.04f)
            )
        )
    }
    val borderBrush = if (isActive) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.58f),
                accent.copy(alpha = 0.85f),
                accent.copy(alpha = 0.32f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.26f),
                Color.White.copy(alpha = 0.09f),
                Color.White.copy(alpha = 0.14f)
            )
        )
    }
    return this
        .clip(shape)
        .background(fillBrush)
        .border(0.9.dp, borderBrush, shape)
}

/**
 * Floating Liquid Glass popover / dialog window using real `Kyant0/Backdrop` refraction when
 * hosted in Layer 2 via [StudioGlassOverlay].
 */
fun Modifier.liquidGlassFloatingWindow(
    cornerRadius: Dp = 24.dp,
    accentRim: Color = StudioCyan,
    enabled: Boolean = true
): Modifier = composed {
    val shape = RoundedCornerShape(cornerRadius)
    val backdrop = LocalStudioBackdrop.current
    if (enabled && backdrop != null && !isRobolectricEnv) {
        this.studioLiquidGlass(
            shape = shape,
            tintColor = LiquidGlassColors.GlassPopoverTint,
            accentRim = accentRim,
            accentIntensity = 0.42f,
            blurRadius = 14.dp,
            refractionHeight = 16.dp,
            refractionAmount = 28.dp,
            chromaticAberration = true,
            enabled = true
        )
    } else {
        this.liquidGlassSurface(
            shape = shape,
            cornerRadiusDp = cornerRadius,
            tintTop = LiquidGlassColors.GlassDialogTop,
            tintBottom = LiquidGlassColors.GlassDialogBottom,
            accent = accentRim,
            accentIntensity = 0.42f,
            refractionStrength = 1.05f,
            elevation = 22.dp,
            enabled = enabled
        )
    }
}

/**
 * Lightweight frosted glass recessed LCD / card surface inside panels.
 */
fun Modifier.liquidGlassCard(
    cornerRadius: Dp = 14.dp,
    accent: Color = StudioCyan,
    highlighted: Boolean = false
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .background(
            Brush.verticalGradient(
                if (highlighted) {
                    listOf(accent.copy(alpha = 0.24f), Color(0x990D1420))
                } else {
                    listOf(Color(0x66162030), Color(0x880B101A))
                }
            )
        )
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(
                    if (highlighted) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.20f),
                    Color.White.copy(alpha = 0.06f)
                )
            ),
            shape = shape
        )
}

// ============================================================================================
// LIQUID SLIDING PILL TAB ROW (iOS 26 Elastic Gliding Glass Capsule)
// ============================================================================================

/**
 * Reusable Apple iOS 26 Liquid Sliding Pill container:
 * Renders a glowing translucent glass pill behind [selectedIndex] that physically glides between
 * tabs via `spring(dampingRatio = 0.58f, stiffness = 360f)` and stretches elastically during flight.
 *
 * Pass `selectedIndex = -1` when no tab is currently active (pill gracefully collapses/fades out).
 */
@Composable
fun LiquidSlidingPillRow(
    selectedIndex: Int,
    itemCount: Int,
    accentColor: Color = StudioCyan,
    pillHeight: Dp = 36.dp,
    itemSpacing: Dp = 4.dp,
    containerPadding: Dp = 3.dp,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.(registerItemModifier: (Int) -> Modifier) -> Unit
) {
    val density = LocalDensity.current
    val itemBounds = remember { mutableStateMapOf<Int, Pair<Dp, Dp>>() }
    val activeBounds = if (selectedIndex in 0 until itemCount) itemBounds[selectedIndex] else null

    val targetOffsetX = activeBounds?.first ?: 0.dp
    val targetWidth = activeBounds?.second ?: 0.dp

    val animatedOffsetX by animateDpAsState(
        targetValue = targetOffsetX,
        animationSpec = StudioMotion.PillSlideSpring,
        label = "liquid_pill_offset"
    )
    val animatedWidth by animateDpAsState(
        targetValue = targetWidth,
        animationSpec = StudioMotion.PillSlideSpring,
        label = "liquid_pill_width"
    )
    val pillVisibility by animateFloatAsState(
        targetValue = if (activeBounds != null) 1f else 0f,
        animationSpec = StudioMotion.PopoverSpring,
        label = "liquid_pill_alpha"
    )

    // Elastic flight stretch proportional to distance still being covered by the spring
    val flightDeltaDp = abs((animatedOffsetX - targetOffsetX).value)
    val flightStretchDp = (flightDeltaDp * 0.18f).coerceIn(0f, 18f).dp
    val flightSquishY = (1f - (flightDeltaDp / 260f).coerceIn(0f, 0.08f))

    val pillShape = CircleShape

    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.05f))
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .padding(containerPadding)
    ) {
        // Elastic glowing Liquid Glass capsule gliding behind the tab items
        if (pillVisibility > 0.01f && animatedWidth > 0.dp) {
            val stretchShiftX = if (animatedOffsetX > targetOffsetX) -flightStretchDp * 0.5f else -flightStretchDp * 0.25f
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = (animatedOffsetX + stretchShiftX).coerceAtLeast(0.dp))
                    .width(animatedWidth + flightStretchDp)
                    .height(pillHeight)
                    .graphicsLayer {
                        alpha = pillVisibility
                        scaleX = 0.88f + 0.12f * pillVisibility
                        scaleY = (0.86f + 0.14f * pillVisibility) * flightSquishY
                    }
                    .clip(pillShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.24f),
                                accentColor.copy(alpha = 0.28f),
                                accentColor.copy(alpha = 0.14f)
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.68f),
                                accentColor.copy(alpha = 0.85f),
                                Color.White.copy(alpha = 0.22f)
                            )
                        ),
                        shape = pillShape
                    )
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemSpacing)
        ) {
            content { index ->
                Modifier.onGloballyPositioned { coords ->
                    val xDp = with(density) { coords.positionInParent().x.toDp() }
                    val wDp = with(density) { coords.size.width.toDp() }
                    val prev = itemBounds[index]
                    if (prev == null || abs(prev.first.value - xDp.value) > 0.5f || abs(prev.second.value - wDp.value) > 0.5f) {
                        itemBounds[index] = xDp to wDp
                    }
                }
            }
        }
    }
}

/**
 * Convenience generic overload of [LiquidSlidingPillRow] for option lists with Apple bouncy clicks.
 */
@Composable
fun <T> LiquidSlidingPillRow(
    options: List<T>,
    selectedIndex: Int,
    onSelect: (Int, T) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = StudioCyan,
    pillHeight: Dp = 30.dp,
    itemSpacing: Dp = 3.dp,
    containerPadding: Dp = 3.dp,
    equalWidth: Boolean = true,
    itemContent: @Composable (index: Int, item: T, selected: Boolean) -> Unit
) {
    LiquidSlidingPillRow(
        selectedIndex = selectedIndex,
        itemCount = options.size,
        accentColor = accent,
        pillHeight = pillHeight,
        itemSpacing = itemSpacing,
        containerPadding = containerPadding,
        modifier = modifier
    ) { registerItem ->
        options.forEachIndexed { idx, item ->
            val selected = idx == selectedIndex
            Box(
                modifier = registerItem(idx)
                    .then(if (equalWidth) Modifier.weight(1f) else Modifier)
                    .height(pillHeight)
                    .clip(CircleShape)
                    .appleBouncyClick(glowColor = accent) { onSelect(idx, item) }
                    .padding(horizontal = if (equalWidth) 6.dp else 10.dp),
                contentAlignment = Alignment.Center
            ) {
                itemContent(idx, item, selected)
            }
        }
    }
}

/**
 * Frosted Liquid Glass drawer surface:
 * - In Layer 2 (`LocalStudioBackdrop.current != null`, e.g., floating compact slide-over drawers),
 *   renders genuine `Kyant0/Backdrop` optical refraction over the live workspace.
 * - In Layer 1 (`LocalStudioBackdrop.current == null`, e.g., tablet sidebars or bottom drawer),
 *   renders an AGSL Fresnel glass panel with specular top/edge rim and deep translucent tint.
 */
fun Modifier.liquidGlassDrawerSurface(
    shape: Shape = RoundedCornerShape(24.dp),
    cornerRadius: Dp = 24.dp,
    accentRim: Color = StudioCyan,
    enabled: Boolean = true
): Modifier = composed {
    if (!enabled) {
        return@composed this
            .clip(shape)
            .background(StudioGraphite)
            .border(1.dp, StudioBorder, shape)
    }
    val backdrop = LocalStudioBackdrop.current
    if (backdrop != null && !isRobolectricEnv) {
        this.studioLiquidGlass(
            shape = shape,
            tintColor = Color(0xFF0C121D).copy(alpha = 0.56f),
            accentRim = accentRim,
            accentIntensity = 0.26f,
            blurRadius = 8.dp,
            refractionHeight = 10.dp,
            refractionAmount = 16.dp,
            chromaticAberration = false,
            enabled = true
        )
    } else {
        this.liquidGlassSurface(
            shape = shape,
            cornerRadiusDp = cornerRadius,
            tintTop = Color(0xD9111826),
            tintBottom = Color(0xE8090D16),
            accent = accentRim,
            accentIntensity = 0.24f,
            refractionStrength = 0.85f,
            elevation = 0.dp,
            enabled = true
        )
    }
}

/**
 * Shared dark frosted Liquid Glass styling constants for popup `DropdownMenu`s.
 */
object StudioGlassMenuDefaults {
    val ContainerColor = Color(0xEB0E1522)
    val Shape = RoundedCornerShape(18.dp)
    val Border = BorderStroke(
        width = 0.9.dp,
        brush = Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.34f),
                StudioCyan.copy(alpha = 0.26f),
                Color.White.copy(alpha = 0.10f)
            )
        )
    )
}

// ============================================================================================
// ROOT-LEVEL LAYER 2 GLASS OVERLAY HOST (Guarantees siblings of layerBackdrop -> ZERO SIGSEGV)
// ============================================================================================

internal data class HostedGlassOverlay(
    val id: String,
    val scrimAlpha: Float,
    val centerContent: Boolean,
    val transformOrigin: TransformOrigin,
    val onDismiss: () -> Unit,
    val content: @Composable () -> Unit
)

@Stable
class GlassOverlayController {
    internal val overlays = mutableStateListOf<HostedGlassOverlay>()

    internal val currentOverlay: HostedGlassOverlay?
        get() = overlays.lastOrNull()

    val hasActiveOverlay: Boolean
        get() = overlays.isNotEmpty()

    internal fun show(overlay: HostedGlassOverlay) {
        val idx = overlays.indexOfFirst { it.id == overlay.id }
        if (idx >= 0) {
            overlays[idx] = overlay
        } else {
            overlays.add(overlay)
        }
    }

    internal fun clearIfMatches(id: String) {
        overlays.removeAll { it.id == id }
    }

    fun dismiss() {
        val top = overlays.lastOrNull() ?: return
        overlays.removeAt(overlays.lastIndex)
        top.onDismiss()
    }
}

val LocalGlassOverlayHost = compositionLocalOf<GlassOverlayController?> { null }

/**
 * Hoists a floating Liquid Glass popover, modal, or radial menu from anywhere in Layer 1
 * (`MainWorkspaceLayer`) up into Layer 2 (`GlassOverlayHostLayer`), where it is rendered as a true
 * **sibling** of `layerBackdrop` and genuinely refracts the live DAW workspace behind it!
 *
 * Animates in with Apple spring pop (`scale 0.80f -> 1.0f`, `dampingRatio = 0.56f, stiffness = 400f`)
 * and subtle dark dim scrim on tap-outside.
 */
@Composable
fun StudioGlassOverlay(
    id: String,
    scrimAlpha: Float = 0.34f,
    centerContent: Boolean = true,
    transformOrigin: TransformOrigin = TransformOrigin.Center,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val host = LocalGlassOverlayHost.current
    if (host != null) {
        val overlay = HostedGlassOverlay(
            id = id,
            scrimAlpha = scrimAlpha,
            centerContent = centerContent,
            transformOrigin = transformOrigin,
            onDismiss = onDismiss,
            content = content
        )
        SideEffect {
            host.show(overlay)
        }
        DisposableEffect(id) {
            onDispose {
                host.clearIfMatches(id)
            }
        }
    } else {
        // Standalone preview/fallback if rendered outside MainActivity root
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .pointerInput(id) { detectTapGestures { onDismiss() } },
            contentAlignment = if (centerContent) Alignment.Center else Alignment.TopStart
        ) {
            content()
        }
    }
}

/**
 * Universal Apple iOS 26 Liquid Glass Modal container (replaces flat Android `Dialog`).
 *
 * - When called from Layer 2 (`LocalStudioBackdrop.current != null`), renders directly as a sibling
 *   of `MainWorkspaceLayer` with REAL `Kyant0/Backdrop` optical refraction + Apple spring pop-in!
 * - When called from Layer 1 (`LocalStudioBackdrop.current == null`), automatically hoists itself
 *   into Layer 2 via [StudioGlassOverlay] so it STILL gets genuine optical refraction and never
 *   triggers nested `drawBackdrop` crashes!
 */
@Composable
fun StudioGlassModal(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    accentRim: Color = StudioCyan,
    cornerRadius: Dp = 26.dp,
    scrimAlpha: Float = 0.44f,
    maxWidth: Dp = 640.dp,
    maxHeight: Dp = 760.dp,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val backdrop = LocalStudioBackdrop.current
    val host = LocalGlassOverlayHost.current

    if (backdrop == null && host != null) {
        // Automatically hoist modals triggered inside Layer 1 up into Layer 2 for real refraction!
        val overlayId = remember { "glass_modal_${System.identityHashCode(onDismiss)}_${System.nanoTime()}" }
        StudioGlassOverlay(
            id = overlayId,
            scrimAlpha = scrimAlpha,
            centerContent = true,
            transformOrigin = TransformOrigin.Center,
            onDismiss = onDismiss
        ) {
            Box(
                modifier = modifier
                    .padding(horizontal = 16.dp, vertical = 18.dp)
                    .imePadding()
                    .widthIn(min = 280.dp, max = maxWidth)
                    .heightIn(max = maxHeight)
                    .liquidGlassFloatingWindow(
                        cornerRadius = cornerRadius,
                        accentRim = accentRim,
                        enabled = enabled
                    )
            ) {
                CompositionLocalProvider(LocalStudioBackdrop provides null) {
                    content()
                }
            }
        }
        return
    }

    // Already inside Layer 2 (or standalone preview): animate in directly with Apple PopoverSpring!
    BackHandler(onBack = onDismiss)
    val popScale = remember { Animatable(0.84f) }
    val popAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        popScale.animateTo(1f, animationSpec = StudioMotion.PopoverSpring)
    }
    LaunchedEffect("modal_alpha") {
        popAlpha.animateTo(1f, animationSpec = StudioMotion.PopoverSpring)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrimAlpha * popAlpha.value))
            .pointerInput(Unit) {
                detectTapGestures { onDismiss() }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = modifier
                .padding(horizontal = 16.dp, vertical = 18.dp)
                .imePadding()
                .widthIn(min = 280.dp, max = maxWidth)
                .heightIn(max = maxHeight)
                .graphicsLayer {
                    scaleX = popScale.value
                    scaleY = popScale.value
                    alpha = popAlpha.value
                }
                .liquidGlassFloatingWindow(
                    cornerRadius = cornerRadius,
                    accentRim = accentRim,
                    enabled = enabled
                )
                .pointerInput(Unit) {
                    detectTapGestures { }
                }
        ) {
            CompositionLocalProvider(LocalStudioBackdrop provides null) {
                content()
            }
        }
    }
}

/**
 * Drop-in Apple iOS 26 Liquid Glass replacement for Material `AlertDialog`.
 * Automatically refracts the live DAW workspace in Layer 2 and springs open with `PopoverSpring`.
 */
@Composable
fun StudioGlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    accentRim: Color = StudioCyan,
    maxWidth: Dp = 440.dp
) {
    StudioGlassModal(
        onDismiss = onDismissRequest,
        accentRim = accentRim,
        cornerRadius = 24.dp,
        maxWidth = maxWidth,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (title != null) {
                CompositionLocalProvider(LocalContentColor provides StudioTextPrimary) {
                    ProvideTextStyle(MaterialTheme.typography.titleMedium) {
                        title()
                    }
                }
            }
            if (text != null) {
                CompositionLocalProvider(LocalContentColor provides StudioTextSecondary) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                        text()
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (dismissButton != null) {
                    dismissButton()
                }
                confirmButton()
            }
        }
    }
}

/**
 * Drop-in Apple iOS 26 Liquid Glass replacement for Material `DropdownMenu`.
 *
 * Hoists itself into Layer 2 ([GlassOverlayHostLayer]) via [StudioGlassOverlay] so it genuinely
 * refracts the live DAW workspace with `Kyant0/Backdrop` (`vibrancy + blur + lens`), springs open
 * with [StudioMotion.PopoverSpring], dismisses on outside tap or Back press, and never renders a
 * flat opaque Android PopupWindow.
 */
@Composable
fun StudioGlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    accentRim: Color = StudioCyan,
    @Suppress("UNUSED_PARAMETER") containerColor: Color = StudioGlassMenuDefaults.ContainerColor,
    @Suppress("UNUSED_PARAMETER") shape: Shape = StudioGlassMenuDefaults.Shape,
    @Suppress("UNUSED_PARAMETER") border: BorderStroke? = StudioGlassMenuDefaults.Border,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!expanded) return

    val menuId = remember {
        "glass_dropdown_${System.nanoTime()}_${System.identityHashCode(onDismissRequest)}"
    }
    StudioGlassOverlay(
        id = menuId,
        scrimAlpha = 0.28f,
        centerContent = true,
        transformOrigin = TransformOrigin.Center,
        onDismiss = onDismissRequest
    ) {
        Column(
            modifier = modifier
                .padding(horizontal = 20.dp, vertical = 28.dp)
                .widthIn(min = 240.dp, max = 350.dp)
                .heightIn(max = 480.dp)
                .liquidGlassFloatingWindow(
                    cornerRadius = 24.dp,
                    accentRim = accentRim,
                    enabled = true
                )
        ) {
            CompositionLocalProvider(
                LocalStudioBackdrop provides null,
                LocalContentColor provides StudioTextPrimary
            ) {
                if (title != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = StudioTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .liquidGlassCapsule(shape = CircleShape)
                                .appleBouncyClick(onClick = onDismissRequest),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Закрыть",
                                tint = StudioTextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color.White.copy(alpha = 0.12f))
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    content = content
                )
            }
        }
    }
}

/**
 * Layer 2 Overlay Host placed in the root `Box` as a sibling of `MainWorkspaceLayer` (WITH
 * `LocalStudioBackdrop` active). Renders all currently stacked [HostedGlassOverlay] entries with
 * Apple spring pop-in (`0.80f -> 1.0f`, `dampingRatio = 0.56f, stiffness = 400f`).
 */
@Composable
fun GlassOverlayHostLayer(
    controller: GlassOverlayController,
    modifier: Modifier = Modifier
) {
    val activeList = controller.overlays.toList()
    var lastOverlay by remember { mutableStateOf<HostedGlassOverlay?>(null) }
    if (activeList.isNotEmpty()) {
        lastOverlay = activeList.last()
    }

    BackHandler(enabled = activeList.isNotEmpty()) {
        controller.dismiss()
    }

    AnimatedVisibility(
        visible = activeList.isNotEmpty(),
        enter = fadeIn(animationSpec = StudioMotion.PopoverSpring),
        exit = scaleOut(targetScale = 0.90f, animationSpec = StudioMotion.DrawerSpringFloat) +
            fadeOut(animationSpec = StudioMotion.DrawerSpringFloat),
        modifier = modifier.fillMaxSize()
    ) {
        val listToRender = if (activeList.isNotEmpty()) activeList else listOfNotNull(lastOverlay)
        Box(modifier = Modifier.fillMaxSize()) {
            listToRender.forEach { active ->
                key(active.id) {
                    val popScale = remember(active.id) { Animatable(0.80f) }
                    val popAlpha = remember(active.id) { Animatable(0f) }

                    LaunchedEffect(active.id) {
                        popScale.snapTo(0.80f)
                        popAlpha.snapTo(0f)
                        popScale.animateTo(1f, animationSpec = StudioMotion.PopoverSpring)
                    }
                    LaunchedEffect(active.id, "alpha") {
                        popAlpha.animateTo(1f, animationSpec = StudioMotion.PopoverSpring)
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = active.scrimAlpha * popAlpha.value))
                            .pointerInput(active.id) {
                                detectTapGestures { active.onDismiss() }
                            },
                        contentAlignment = if (active.centerContent) Alignment.Center else Alignment.TopStart
                    ) {
                        if (active.centerContent) {
                            Box(
                                modifier = Modifier
                                    .graphicsLayer {
                                        scaleX = popScale.value
                                        scaleY = popScale.value
                                        alpha = popAlpha.value
                                        transformOrigin = active.transformOrigin
                                    }
                                    .pointerInput(active.id) {
                                        detectTapGestures { }
                                    }
                            ) {
                                active.content()
                            }
                        } else {
                            // Full-screen positioned overlay (e.g., TimelineRadialMenuOverlay handles its own position & pop spring)
                            active.content()
                        }
                    }
                }
            }
        }
    }
}
