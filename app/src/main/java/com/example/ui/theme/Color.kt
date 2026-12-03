package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Logic Pro for iPad / Apple HIG Dark Precision Studio Surfaces
val StudioObsidian = Color(0xFF101114)       // Deep anodized canvas
val StudioGraphite = Color(0xFF181A1F)       // Secondary workspace chrome
val StudioPanel = Color(0xFF20232A)          // Control bar & tiles surface
val StudioPanelHigh = Color(0xFF292D36)      // Elevated tile & selected strip
val StudioPanelHighest = Color(0xFF333844)   // Hover / active glass cap
val StudioBorder = Color(0xFF353945)         // Crisp 1dp Apple HIG hairline
val StudioGridLine = Color(0xFF1D2028)
val StudioGridBarLine = Color(0xFF323746)
val StudioLcdBg = Color(0xFF141E2B)          // Signature Logic Pro blue-tinted LCD bezel

// Text & Iconography (Apple HIG Dark Mode Contrast)
val StudioTextPrimary = Color(0xFFF5F7FA)
val StudioTextSecondary = Color(0xFFA0A8B8)
val StudioTextMuted = Color(0xFF6B7280)

// Logic Pro Signature Functional Accents
val StudioCyan = Color(0xFF0A84FF)           // Apple System Blue (primary focus, active selection, Mute)
val StudioCyanBright = Color(0xFF38BDF8)     // Luminous playhead & LCD numerals
val StudioCyanDim = Color(0xFF0D2E54)
val StudioPlayGreen = Color(0xFF30D158)      // Logic Pro Play LED
val StudioSoloAmber = Color(0xFFFFD60A)      // Logic Pro Solo LED
val StudioMuteRed = Color(0xFF0A84FF)        // Logic Pro Mute Blue (semantic Mute LED)
val StudioDangerRed = Color(0xFFFF453A)      // Destructive delete actions
val StudioLoopIndigo = Color(0xFFF5C518)     // Logic Pro Iconic Cycle Yellow!
val StudioAapPurple = Color(0xFFBF5AF2)      // AAP / Remidy Plug-in accent
val StudioRecordCrimson = Color(0xFFFF3B30)  // Logic Pro Record Arm LED

// VU Meter Gradient Stops
val VuGreen = Color(0xFF30D158)
val VuYellow = Color(0xFFFFD60A)
val VuOrange = Color(0xFFFF9F0A)
val VuRed = Color(0xFFFF453A)

// Logic Pro Region & Track Palette (8 vibrant studio shades)
val TrackColorPalette = listOf(
    Color(0xFF30D158), // 0: Logic Software Instrument Green
    Color(0xFF0A84FF), // 1: Logic Audio Blue
    Color(0xFFFF9F0A), // 2: Drummer Amber
    Color(0xFFFF375F), // 3: Synth Rose
    Color(0xFF64D2FF), // 4: Sky Cyan
    Color(0xFFBF5AF2), // 5: Alchemy Violet
    Color(0xFF5E5CE6), // 6: Deep Indigo
    Color(0xFFAC8E68)  // 7: Vintage Warm Brass
)

fun trackColorForIndex(index: Int): Color =
    TrackColorPalette[index.mod(TrackColorPalette.size)]
