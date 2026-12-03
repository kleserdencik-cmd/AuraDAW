package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewSidebar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.LiquidGlassColors
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.LocalStudioBackdrop
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.confirm
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.studioLiquidGlass
import com.example.viewmodel.BottomDrawerMode

private data class DrawerDockTab(
    val mode: BottomDrawerMode,
    val icon: ImageVector,
    val label: String,
    val testTag: String,
    val accent: Color
)

/**
 * Floating Apple iOS 26 / Logic Pro Liquid Glass Bottom View Control Bar:
 * - Floats over the live workspace inside Layer 2 (`studioLiquidGlass` with `Kyant0/Backdrop`)
 * - Left toggles: Browser, Inspector, Quick Fader with `appleBouncyClick`
 * - Center: Elastic `LiquidSlidingPillRow` across Plug-ins, Play Surfaces, Piano Roll, Mixer, Remix FX
 * - Double-tap anywhere on the bar hides/restores all working areas except Tracks Area
 */
@Composable
fun BottomViewControlBar(
    isBrowserVisible: Boolean,
    isInspectorVisible: Boolean,
    isQuickFaderVisible: Boolean,
    hasSavedHiddenLayout: Boolean,
    activeDrawer: BottomDrawerMode,
    isDrawerExpanded: Boolean,
    onToggleBrowser: () -> Unit,
    onToggleInspector: () -> Unit,
    onToggleQuickFader: () -> Unit,
    onDoubleTapBar: () -> Unit,
    onToggleDrawer: (BottomDrawerMode) -> Unit,
    onToggleExpandDrawer: () -> Unit,
    remixFxActive: Boolean = false,
    liquidGlassEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val pillShape = RoundedCornerShape(28.dp)

    val drawerTabs = listOf(
        DrawerDockTab(BottomDrawerMode.PLUGIN_TILES, Icons.Default.GridView, stringResource(R.string.workspace_tiles), "dock_tiles_btn", StudioCyan),
        DrawerDockTab(BottomDrawerMode.PLAY_SURFACES, Icons.Default.MusicNote, stringResource(R.string.workspace_surfaces), "dock_surfaces_btn", StudioCyan),
        DrawerDockTab(BottomDrawerMode.PIANO_ROLL, Icons.Default.Piano, stringResource(R.string.workspace_piano_roll), "dock_piano_roll_btn", StudioCyan),
        DrawerDockTab(BottomDrawerMode.MIXER, Icons.Default.Tune, stringResource(R.string.workspace_mixer), "dock_mixer_btn", StudioCyan),
        DrawerDockTab(
            BottomDrawerMode.REMIX_FX,
            Icons.Default.TouchApp,
            if (remixFxActive) "Remix FX ●" else "Remix FX",
            "dock_remix_fx_btn",
            StudioAapPurple
        )
    )
    val selectedDrawerIndex = drawerTabs.indexOfFirst { it.mode == activeDrawer }
    val activeAccent = drawerTabs.getOrNull(selectedDrawerIndex)?.accent ?: StudioCyan

    Box(
        modifier = modifier
            .studioLiquidGlass(
                shape = pillShape,
                tintColor = LiquidGlassColors.GlassRefractionTint,
                accentRim = activeAccent,
                accentIntensity = if (selectedDrawerIndex >= 0) 0.30f else 0.18f,
                blurRadius = 10.dp,
                refractionHeight = 14.dp,
                refractionAmount = 26.dp,
                chromaticAberration = true,
                enabled = liquidGlassEnabled
            )
    ) {
        CompositionLocalProvider(LocalStudioBackdrop provides null) {
            Row(
                modifier = Modifier
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = {
                            haptic.confirm()
                            onDoubleTapBar()
                        })
                    }
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("bottom_view_control_bar"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
        // Left Working Areas: Browser, Inspector, Quick Fader
        ViewDockButton(
            icon = Icons.Default.LibraryMusic,
            label = stringResource(R.string.workspace_browser),
            active = isBrowserVisible,
            onClick = onToggleBrowser,
            testTag = "dock_browser_btn",
            liquidGlassEnabled = liquidGlassEnabled
        )
        ViewDockButton(
            icon = Icons.Default.ViewSidebar,
            label = stringResource(R.string.action_inspector),
            active = isInspectorVisible,
            onClick = onToggleInspector,
            testTag = "dock_inspector_btn",
            liquidGlassEnabled = liquidGlassEnabled
        )
        ViewDockButton(
            icon = Icons.Default.Equalizer,
            label = "Фейдер",
            active = isQuickFaderVisible,
            onClick = onToggleQuickFader,
            testTag = "dock_fader_btn",
            liquidGlassEnabled = liquidGlassEnabled
        )

        Box(
            modifier = Modifier
                .width(1.dp)
                .height(22.dp)
                .background(Color.White.copy(alpha = 0.16f))
        )

        // Center Bottom Working Areas with Liquid Sliding Pill
        LiquidSlidingPillRow(
            selectedIndex = selectedDrawerIndex,
            itemCount = drawerTabs.size,
            accentColor = activeAccent,
            pillHeight = 36.dp,
            itemSpacing = 3.dp,
            containerPadding = 3.dp
        ) { registerItem ->
            drawerTabs.forEachIndexed { idx, tab ->
                val isSelected = idx == selectedDrawerIndex
                val isRemixHighlighted = tab.mode == BottomDrawerMode.REMIX_FX && remixFxActive
                Row(
                    modifier = registerItem(idx)
                        .height(36.dp)
                        .clip(CircleShape)
                        .appleBouncyClick(glowColor = tab.accent) {
                            onToggleDrawer(tab.mode)
                        }
                        .padding(horizontal = 12.dp)
                        .testTag(tab.testTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = when {
                            isSelected -> Color.White
                            isRemixHighlighted -> tab.accent
                            else -> StudioTextSecondary
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = when {
                            isSelected -> Color.White
                            isRemixHighlighted -> tab.accent
                            else -> StudioTextSecondary
                        }
                    )
                }
            }
        }

        if (hasSavedHiddenLayout) {
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(StudioLoopIndigo.copy(alpha = 0.24f))
                    .border(1.dp, StudioLoopIndigo.copy(alpha = 0.85f), CircleShape)
                    .appleBouncyClick(glowColor = StudioLoopIndigo) {
                        haptic.confirm()
                        onDoubleTapBar()
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Вернуть окна", style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }

        if (activeDrawer != BottomDrawerMode.NONE) {
            Spacer(Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .liquidGlassCapsule(
                        active = isDrawerExpanded,
                        accent = StudioCyan,
                        shape = CircleShape,
                        enabled = liquidGlassEnabled
                    )
                    .appleBouncyClick(glowColor = StudioCyan) {
                        onToggleExpandDrawer()
                    }
                    .testTag("dock_expand_drawer_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isDrawerExpanded) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                    contentDescription = if (isDrawerExpanded) "Свернуть панель" else "На весь экран",
                    tint = if (isDrawerExpanded) Color.White else StudioTextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
            }
        }
    }
}

@Composable
private fun ViewDockButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
    accentColor: Color = StudioCyan,
    liquidGlassEnabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .height(38.dp)
            .clip(CircleShape)
            .liquidGlassCapsule(
                active = active,
                accent = accentColor,
                shape = CircleShape,
                enabled = liquidGlassEnabled
            )
            .appleBouncyClick(glowColor = accentColor, onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) Color.White else StudioTextSecondary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (active) StudioTextPrimary else StudioTextSecondary
        )
    }
}
