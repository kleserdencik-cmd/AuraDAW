package com.example.plugins.bass808

import com.example.plugins.AuraPluginPreset
import kotlin.math.roundToInt
import kotlin.random.Random

enum class Aura808PresetCategory(val label: String, val accentHex: Long) {
    PHONK("Phonk", 0xFFFF3B5CL),
    ELECTRO("Electro", 0xFF38BDF8L),
    BLOWN_OUT("Blown Out", 0xFFFF7A18L)
}

data class Aura808PresetEntry(
    val category: Aura808PresetCategory,
    val description: String,
    val preset: AuraPluginPreset
)

/**
 * 20 hand-crafted flagship presets for **Aura808**:
 * - 7 Phonk (Memphis Drift, Overdrive, Cowbell Crusher, Ghostmane Fold, etc.)
 * - 7 Electro (Detroit 808 Kick, Cyberpunk Laser Kick, Neon Acid Sub, Club Sub Cannon, etc.)
 * - 6 Blown Out of Mix (Blown Out Chaos, Trunk Destroyer, Nuclear 808, Redline Clipper, etc.)
 */
object Aura808Presets {

    private fun p(
        subWave: Aura808Wave = Aura808Wave.SAT_SINE,
        subOct: Int = 0,
        subFine: Float = 0f,
        subLevel: Float = 0.92f,
        pitchAmt: Float = 24f,
        pitchDecayMs: Float = 42f,
        pitchCurve: Float = 0.72f,
        ampAttackMs: Float = 1.0f,
        ampHoldMs: Float = 40f,
        ampDecayMs: Float = 850f,
        ampSustain: Float = 0.25f,
        ampReleaseMs: Float = 110f,
        glideMs: Float = 55f,
        legatoSlide: Boolean = true,
        clickType: Aura808ClickType = Aura808ClickType.ANALOG_SNAP,
        clickLevel: Float = 0.35f,
        clickDecayMs: Float = 16f,
        clickTone: Float = 0.58f,
        clickPitch: Float = 0f,
        xSubMode: Aura808XSubMode = Aura808XSubMode.HARMONIC_2ND,
        xSubLevel: Float = 0.25f,
        driveMode: Aura808DriveMode = Aura808DriveMode.OVERDRIVE,
        drive: Float = 0.45f,
        driveTone: Float = 0.62f,
        driveMix: Float = 0.75f,
        subProtect: Float = 0.35f,
        lpfCutoff: Float = 0.82f,
        lpfRes: Float = 0.14f,
        punchEq: Float = 0.40f,
        clipper: Float = 0.32f,
        master: Float = 0.86f
    ): Map<String, Float> = linkedMapOf(
        Aura808Params.SUB_WAVE to subWave.ordinal.toFloat(),
        Aura808Params.SUB_OCTAVE to subOct.toFloat(),
        Aura808Params.SUB_FINE_CENTS to subFine,
        Aura808Params.SUB_LEVEL to subLevel,
        Aura808Params.PITCH_AMOUNT to pitchAmt,
        Aura808Params.PITCH_DECAY_MS to pitchDecayMs,
        Aura808Params.PITCH_CURVE to pitchCurve,
        Aura808Params.AMP_ATTACK_MS to ampAttackMs,
        Aura808Params.AMP_HOLD_MS to ampHoldMs,
        Aura808Params.AMP_DECAY_MS to ampDecayMs,
        Aura808Params.AMP_SUSTAIN to ampSustain,
        Aura808Params.AMP_RELEASE_MS to ampReleaseMs,
        Aura808Params.GLIDE_MS to glideMs,
        Aura808Params.LEGATO_SLIDE to if (legatoSlide) 1f else 0f,
        Aura808Params.CLICK_TYPE to clickType.ordinal.toFloat(),
        Aura808Params.CLICK_LEVEL to clickLevel,
        Aura808Params.CLICK_DECAY_MS to clickDecayMs,
        Aura808Params.CLICK_TONE to clickTone,
        Aura808Params.CLICK_PITCH to clickPitch,
        Aura808Params.XSUB_MODE to xSubMode.ordinal.toFloat(),
        Aura808Params.XSUB_LEVEL to xSubLevel,
        Aura808Params.DRIVE_MODE to driveMode.ordinal.toFloat(),
        Aura808Params.DRIVE to drive,
        Aura808Params.DRIVE_TONE to driveTone,
        Aura808Params.DRIVE_MIX to driveMix,
        Aura808Params.SUB_PROTECT to subProtect,
        Aura808Params.LPF_CUTOFF to lpfCutoff,
        Aura808Params.LPF_RES to lpfRes,
        Aura808Params.PUNCH_EQ to punchEq,
        Aura808Params.CLIPPER_CEILING to clipper,
        Aura808Params.MASTER_GAIN to master
    )

    val entries: List<Aura808PresetEntry> = listOf(
        // ==================== PHONK (7) ====================
        Aura808PresetEntry(
            category = Aura808PresetCategory.PHONK,
            description = "Классический хрустящий дрифт-808 с жирным овердрайвом и плавным глайдом",
            preset = AuraPluginPreset(
                id = "a808_memphis_drift",
                name = "Memphis Drift 808",
                params = p(
                    subWave = Aura808Wave.SAT_SINE,
                    pitchAmt = 26f, pitchDecayMs = 36f, pitchCurve = 0.78f,
                    ampAttackMs = 0.8f, ampHoldMs = 55f, ampDecayMs = 1050f, ampSustain = 0.35f, ampReleaseMs = 95f,
                    glideMs = 68f, legatoSlide = true,
                    clickType = Aura808ClickType.PHONK_CRUNCH, clickLevel = 0.44f, clickDecayMs = 14f, clickTone = 0.56f,
                    xSubMode = Aura808XSubMode.HARMONIC_2ND, xSubLevel = 0.34f,
                    driveMode = Aura808DriveMode.OVERDRIVE, drive = 0.62f, driveTone = 0.54f, driveMix = 0.86f, subProtect = 0.24f,
                    lpfCutoff = 0.74f, lpfRes = 0.16f, punchEq = 0.52f, clipper = 0.54f, master = 0.88f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.PHONK,
            description = "Агрессивный пробивной Phonk-бас с рычащей серединой и жёстким клиппером",
            preset = AuraPluginPreset(
                id = "a808_kordhell_od",
                name = "Kordhell Overdrive",
                params = p(
                    subWave = Aura808Wave.SQUARE_SUB,
                    pitchAmt = 30f, pitchDecayMs = 28f, pitchCurve = 0.84f,
                    ampAttackMs = 0.6f, ampHoldMs = 70f, ampDecayMs = 920f, ampSustain = 0.48f, ampReleaseMs = 80f,
                    glideMs = 52f, legatoSlide = true,
                    clickType = Aura808ClickType.ANALOG_SNAP, clickLevel = 0.52f, clickDecayMs = 11f, clickTone = 0.68f,
                    xSubMode = Aura808XSubMode.OCT_AND_2ND, xSubLevel = 0.38f,
                    driveMode = Aura808DriveMode.OVERDRIVE, drive = 0.78f, driveTone = 0.64f, driveMix = 0.94f, subProtect = 0.18f,
                    lpfCutoff = 0.80f, lpfRes = 0.20f, punchEq = 0.58f, clipper = 0.68f, master = 0.86f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.PHONK,
            description = "Тёмный глубокий ночной саб с ламповым насыщением и длинным хвостом",
            preset = AuraPluginPreset(
                id = "a808_tokyo_night",
                name = "Tokyo Night Sub",
                params = p(
                    subWave = Aura808Wave.SINE,
                    pitchAmt = 18f, pitchDecayMs = 52f, pitchCurve = 0.68f,
                    ampAttackMs = 1.6f, ampHoldMs = 85f, ampDecayMs = 1950f, ampSustain = 0.55f, ampReleaseMs = 160f,
                    glideMs = 95f, legatoSlide = true,
                    clickType = Aura808ClickType.TAPE_TICK, clickLevel = 0.28f, clickDecayMs = 18f, clickTone = 0.44f,
                    xSubMode = Aura808XSubMode.OCT_DOWN, xSubLevel = 0.36f,
                    driveMode = Aura808DriveMode.TUBE_WARM, drive = 0.54f, driveTone = 0.42f, driveMix = 0.76f, subProtect = 0.42f,
                    lpfCutoff = 0.56f, lpfRes = 0.12f, punchEq = 0.60f, clipper = 0.36f, master = 0.90f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.PHONK,
            description = "Грязный лоу-фай биткраш-808 в духе старых кассет Мемфиса",
            preset = AuraPluginPreset(
                id = "a808_cowbell_crusher",
                name = "Cowbell Crusher",
                params = p(
                    subWave = Aura808Wave.TRIANGLE,
                    pitchAmt = 24f, pitchDecayMs = 34f, pitchCurve = 0.74f,
                    ampAttackMs = 0.7f, ampHoldMs = 45f, ampDecayMs = 840f, ampSustain = 0.30f, ampReleaseMs = 75f,
                    glideMs = 44f, legatoSlide = true,
                    clickType = Aura808ClickType.WOOD_KNOCK, clickLevel = 0.50f, clickDecayMs = 15f, clickTone = 0.62f, clickPitch = 5f,
                    xSubMode = Aura808XSubMode.HARMONIC_2ND, xSubLevel = 0.42f,
                    driveMode = Aura808DriveMode.BIT_CRUSH, drive = 0.56f, driveTone = 0.58f, driveMix = 0.84f, subProtect = 0.30f,
                    lpfCutoff = 0.68f, lpfRes = 0.18f, punchEq = 0.46f, clipper = 0.62f, master = 0.86f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.PHONK,
            description = "Хлёсткий ударный Phonk-кик с прыжком на 3 октавы и хард-клипом",
            preset = AuraPluginPreset(
                id = "a808_phonky_punch_kick",
                name = "Phonky Punch Kick",
                params = p(
                    subWave = Aura808Wave.SAT_SINE,
                    pitchAmt = 36f, pitchDecayMs = 26f, pitchCurve = 0.86f,
                    ampAttackMs = 0.5f, ampHoldMs = 24f, ampDecayMs = 210f, ampSustain = 0.0f, ampReleaseMs = 38f,
                    glideMs = 0f, legatoSlide = false,
                    clickType = Aura808ClickType.PHONK_CRUNCH, clickLevel = 0.66f, clickDecayMs = 12f, clickTone = 0.70f, clickPitch = 3f,
                    xSubMode = Aura808XSubMode.HARMONIC_2ND, xSubLevel = 0.22f,
                    driveMode = Aura808DriveMode.HARD_CLIP, drive = 0.66f, driveTone = 0.68f, driveMix = 0.88f, subProtect = 0.22f,
                    lpfCutoff = 0.84f, lpfRes = 0.14f, punchEq = 0.74f, clipper = 0.76f, master = 0.90f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.PHONK,
            description = "Тяжёлый кассетный 808 с двойным X-Sub и плотным бархатным клиппингом",
            preset = AuraPluginPreset(
                id = "a808_devils_tape",
                name = "Devil's Tape 808",
                params = p(
                    subWave = Aura808Wave.SAT_SINE,
                    pitchAmt = 22f, pitchDecayMs = 46f, pitchCurve = 0.72f,
                    ampAttackMs = 1.0f, ampHoldMs = 60f, ampDecayMs = 1380f, ampSustain = 0.42f, ampReleaseMs = 120f,
                    glideMs = 82f, legatoSlide = true,
                    clickType = Aura808ClickType.TAPE_TICK, clickLevel = 0.36f, clickDecayMs = 16f, clickTone = 0.52f,
                    xSubMode = Aura808XSubMode.OCT_AND_2ND, xSubLevel = 0.50f,
                    driveMode = Aura808DriveMode.SOFT_CLIP, drive = 0.74f, driveTone = 0.48f, driveMix = 0.90f, subProtect = 0.28f,
                    lpfCutoff = 0.62f, lpfRes = 0.14f, punchEq = 0.66f, clipper = 0.58f, master = 0.88f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.PHONK,
            description = "Металлический вейвфолд-808 в духе Ghostemane / Dark Trap",
            preset = AuraPluginPreset(
                id = "a808_ghostmane_fold",
                name = "Ghostmane Fold",
                params = p(
                    subWave = Aura808Wave.TRIANGLE,
                    pitchAmt = 28f, pitchDecayMs = 32f, pitchCurve = 0.80f,
                    ampAttackMs = 0.6f, ampHoldMs = 50f, ampDecayMs = 1120f, ampSustain = 0.52f, ampReleaseMs = 85f,
                    glideMs = 74f, legatoSlide = true,
                    clickType = Aura808ClickType.PHONK_CRUNCH, clickLevel = 0.48f, clickDecayMs = 14f, clickTone = 0.76f,
                    xSubMode = Aura808XSubMode.HARMONIC_2ND, xSubLevel = 0.36f,
                    driveMode = Aura808DriveMode.WAVEFOLD, drive = 0.76f, driveTone = 0.72f, driveMix = 0.92f, subProtect = 0.25f,
                    lpfCutoff = 0.86f, lpfRes = 0.26f, punchEq = 0.44f, clipper = 0.64f, master = 0.85f
                )
            )
        ),

        // ==================== ELECTRO (7) ====================
        Aura808PresetEntry(
            category = Aura808PresetCategory.ELECTRO,
            description = "Аутентичный детройтский TR-808 электро-кик с длинным аналоговым хвостом",
            preset = AuraPluginPreset(
                id = "a808_detroit_electro",
                name = "Detroit Electro Kick",
                params = p(
                    subWave = Aura808Wave.SINE,
                    pitchAmt = 34f, pitchDecayMs = 48f, pitchCurve = 0.76f,
                    ampAttackMs = 0.5f, ampHoldMs = 20f, ampDecayMs = 640f, ampSustain = 0.0f, ampReleaseMs = 65f,
                    glideMs = 0f, legatoSlide = false,
                    clickType = Aura808ClickType.ANALOG_SNAP, clickLevel = 0.54f, clickDecayMs = 9f, clickTone = 0.74f,
                    xSubMode = Aura808XSubMode.OCT_DOWN, xSubLevel = 0.14f,
                    driveMode = Aura808DriveMode.TUBE_WARM, drive = 0.26f, driveTone = 0.65f, driveMix = 0.55f, subProtect = 0.50f,
                    lpfCutoff = 0.90f, lpfRes = 0.12f, punchEq = 0.54f, clipper = 0.28f, master = 0.90f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.ELECTRO,
            description = "Футуристичный киберпанк-кик с резким лазерным свипом на 44 полутона",
            preset = AuraPluginPreset(
                id = "a808_cyberpunk_laser",
                name = "Cyberpunk Laser Kick",
                params = p(
                    subWave = Aura808Wave.SAT_SINE,
                    pitchAmt = 44f, pitchDecayMs = 58f, pitchCurve = 0.66f,
                    ampAttackMs = 0.5f, ampHoldMs = 18f, ampDecayMs = 340f, ampSustain = 0.0f, ampReleaseMs = 45f,
                    glideMs = 0f, legatoSlide = false,
                    clickType = Aura808ClickType.LASER_ZAP, clickLevel = 0.68f, clickDecayMs = 34f, clickTone = 0.84f, clickPitch = 7f,
                    xSubMode = Aura808XSubMode.HARMONIC_2ND, xSubLevel = 0.20f,
                    driveMode = Aura808DriveMode.SOFT_CLIP, drive = 0.42f, driveTone = 0.78f, driveMix = 0.72f, subProtect = 0.42f,
                    lpfCutoff = 0.94f, lpfRes = 0.28f, punchEq = 0.62f, clipper = 0.44f, master = 0.88f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.ELECTRO,
            description = "Резонансный кислотный электро-саб с плавным портаменто и X-Sub весом",
            preset = AuraPluginPreset(
                id = "a808_neon_acid_sub",
                name = "Neon Acid Sub",
                params = p(
                    subWave = Aura808Wave.SQUARE_SUB,
                    pitchAmt = 12f, pitchDecayMs = 32f, pitchCurve = 0.70f,
                    ampAttackMs = 1.5f, ampHoldMs = 60f, ampDecayMs = 1200f, ampSustain = 0.72f, ampReleaseMs = 120f,
                    glideMs = 88f, legatoSlide = true,
                    clickType = Aura808ClickType.TAPE_TICK, clickLevel = 0.24f, clickDecayMs = 10f, clickTone = 0.66f,
                    xSubMode = Aura808XSubMode.OCT_DOWN, xSubLevel = 0.42f,
                    driveMode = Aura808DriveMode.TUBE_WARM, drive = 0.48f, driveTone = 0.70f, driveMix = 0.80f, subProtect = 0.46f,
                    lpfCutoff = 0.52f, lpfRes = 0.56f, punchEq = 0.48f, clipper = 0.34f, master = 0.88f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.ELECTRO,
            description = "Сверхчистый клубный суб-кик для техно и электро с мощным ударом на 65 Гц",
            preset = AuraPluginPreset(
                id = "a808_club_sub_cannon",
                name = "Club Sub Cannon",
                params = p(
                    subWave = Aura808Wave.SINE,
                    pitchAmt = 38f, pitchDecayMs = 30f, pitchCurve = 0.88f,
                    ampAttackMs = 0.5f, ampHoldMs = 28f, ampDecayMs = 240f, ampSustain = 0.0f, ampReleaseMs = 32f,
                    glideMs = 0f, legatoSlide = false,
                    clickType = Aura808ClickType.WOOD_KNOCK, clickLevel = 0.56f, clickDecayMs = 11f, clickTone = 0.64f, clickPitch = 2f,
                    xSubMode = Aura808XSubMode.OCT_DOWN, xSubLevel = 0.16f,
                    driveMode = Aura808DriveMode.SOFT_CLIP, drive = 0.30f, driveTone = 0.60f, driveMix = 0.58f, subProtect = 0.55f,
                    lpfCutoff = 0.88f, lpfRes = 0.10f, punchEq = 0.84f, clipper = 0.48f, master = 0.92f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.ELECTRO,
            description = "Упругий UK Bassline / Garage вейвфолд-бас со слайдами",
            preset = AuraPluginPreset(
                id = "a808_uk_bassline_warp",
                name = "UK Bassline Warp",
                params = p(
                    subWave = Aura808Wave.SQUARE_SUB,
                    pitchAmt = 15f, pitchDecayMs = 38f, pitchCurve = 0.72f,
                    ampAttackMs = 1.2f, ampHoldMs = 50f, ampDecayMs = 760f, ampSustain = 0.65f, ampReleaseMs = 90f,
                    glideMs = 115f, legatoSlide = true,
                    clickType = Aura808ClickType.ANALOG_SNAP, clickLevel = 0.34f, clickDecayMs = 12f, clickTone = 0.72f,
                    xSubMode = Aura808XSubMode.HARMONIC_2ND, xSubLevel = 0.32f,
                    driveMode = Aura808DriveMode.WAVEFOLD, drive = 0.54f, driveTone = 0.66f, driveMix = 0.78f, subProtect = 0.48f,
                    lpfCutoff = 0.66f, lpfRes = 0.34f, punchEq = 0.50f, clipper = 0.38f, master = 0.86f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.ELECTRO,
            description = "Короткий модульный электро-перкуссионный кик с плотным щелчком",
            preset = AuraPluginPreset(
                id = "a808_modular_zap",
                name = "Modular Zap 808",
                params = p(
                    subWave = Aura808Wave.TRIANGLE,
                    pitchAmt = 40f, pitchDecayMs = 22f, pitchCurve = 0.85f,
                    ampAttackMs = 0.5f, ampHoldMs = 14f, ampDecayMs = 165f, ampSustain = 0.0f, ampReleaseMs = 25f,
                    glideMs = 0f, legatoSlide = false,
                    clickType = Aura808ClickType.LASER_ZAP, clickLevel = 0.58f, clickDecayMs = 18f, clickTone = 0.78f, clickPitch = 10f,
                    xSubMode = Aura808XSubMode.HARMONIC_2ND, xSubLevel = 0.18f,
                    driveMode = Aura808DriveMode.HARD_CLIP, drive = 0.38f, driveTone = 0.74f, driveMix = 0.66f, subProtect = 0.44f,
                    lpfCutoff = 0.92f, lpfRes = 0.24f, punchEq = 0.68f, clipper = 0.42f, master = 0.88f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.ELECTRO,
            description = "Шёлковый сатурированный Future Bass 808 с выразительным легато-слайдом",
            preset = AuraPluginPreset(
                id = "a808_future_bass_glide",
                name = "Future Bass Glide",
                params = p(
                    subWave = Aura808Wave.SAT_SINE,
                    pitchAmt = 14f, pitchDecayMs = 44f, pitchCurve = 0.68f,
                    ampAttackMs = 2.4f, ampHoldMs = 75f, ampDecayMs = 1650f, ampSustain = 0.68f, ampReleaseMs = 180f,
                    glideMs = 105f, legatoSlide = true,
                    clickType = Aura808ClickType.TAPE_TICK, clickLevel = 0.22f, clickDecayMs = 12f, clickTone = 0.54f,
                    xSubMode = Aura808XSubMode.OCT_AND_2ND, xSubLevel = 0.34f,
                    driveMode = Aura808DriveMode.TUBE_WARM, drive = 0.44f, driveTone = 0.56f, driveMix = 0.72f, subProtect = 0.52f,
                    lpfCutoff = 0.72f, lpfRes = 0.10f, punchEq = 0.48f, clipper = 0.28f, master = 0.88f
                )
            )
        ),

        // ==================== BLOWN OUT OF MIX (6) ====================
        Aura808PresetEntry(
            category = Aura808PresetCategory.BLOWN_OUT,
            description = "Экстремальный перегруз на весь спектр: стена саба, рвущая микс и динамики",
            preset = AuraPluginPreset(
                id = "a808_blown_out_chaos",
                name = "Blown Out Chaos",
                params = p(
                    subWave = Aura808Wave.SAT_SINE,
                    pitchAmt = 30f, pitchDecayMs = 38f, pitchCurve = 0.82f,
                    ampAttackMs = 0.5f, ampHoldMs = 110f, ampDecayMs = 1450f, ampSustain = 0.62f, ampReleaseMs = 90f,
                    glideMs = 64f, legatoSlide = true,
                    clickType = Aura808ClickType.PHONK_CRUNCH, clickLevel = 0.62f, clickDecayMs = 18f, clickTone = 0.66f,
                    xSubMode = Aura808XSubMode.OCT_AND_2ND, xSubLevel = 0.54f,
                    driveMode = Aura808DriveMode.BLOWN_OUT, drive = 0.94f, driveTone = 0.62f, driveMix = 1.0f, subProtect = 0.0f,
                    lpfCutoff = 0.78f, lpfRes = 0.16f, punchEq = 0.78f, clipper = 0.96f, master = 0.84f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.BLOWN_OUT,
            description = "Сокрушительный бас для сабвуфера с 42-полутоновым ударом и жёстким фуззом",
            preset = AuraPluginPreset(
                id = "a808_trunk_destroyer",
                name = "Trunk Destroyer",
                params = p(
                    subWave = Aura808Wave.SQUARE_SUB,
                    pitchAmt = 42f, pitchDecayMs = 34f, pitchCurve = 0.86f,
                    ampAttackMs = 0.5f, ampHoldMs = 95f, ampDecayMs = 1280f, ampSustain = 0.50f, ampReleaseMs = 75f,
                    glideMs = 58f, legatoSlide = true,
                    clickType = Aura808ClickType.ANALOG_SNAP, clickLevel = 0.58f, clickDecayMs = 15f, clickTone = 0.72f,
                    xSubMode = Aura808XSubMode.OCT_DOWN, xSubLevel = 0.62f,
                    driveMode = Aura808DriveMode.BLOWN_OUT, drive = 0.88f, driveTone = 0.54f, driveMix = 0.98f, subProtect = 0.0f,
                    lpfCutoff = 0.70f, lpfRes = 0.18f, punchEq = 0.88f, clipper = 0.92f, master = 0.84f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.BLOWN_OUT,
            description = "Ядерный вейвфолд + брикволл-клиппер: максимум гармоник и давления",
            preset = AuraPluginPreset(
                id = "a808_nuclear_808",
                name = "Nuclear 808",
                params = p(
                    subWave = Aura808Wave.TRIANGLE,
                    pitchAmt = 34f, pitchDecayMs = 30f, pitchCurve = 0.84f,
                    ampAttackMs = 0.5f, ampHoldMs = 85f, ampDecayMs = 1150f, ampSustain = 0.58f, ampReleaseMs = 80f,
                    glideMs = 72f, legatoSlide = true,
                    clickType = Aura808ClickType.NOISE_BURST, clickLevel = 0.54f, clickDecayMs = 16f, clickTone = 0.78f,
                    xSubMode = Aura808XSubMode.HARMONIC_2ND, xSubLevel = 0.56f,
                    driveMode = Aura808DriveMode.WAVEFOLD, drive = 0.96f, driveTone = 0.76f, driveMix = 1.0f, subProtect = 0.0f,
                    lpfCutoff = 0.86f, lpfRes = 0.24f, punchEq = 0.72f, clipper = 0.98f, master = 0.82f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.BLOWN_OUT,
            description = "Краснозонный брикволл-808 без защиты саба в стиле Rage / Trap Metal",
            preset = AuraPluginPreset(
                id = "a808_redline_clipper",
                name = "Redline Clipper",
                params = p(
                    subWave = Aura808Wave.SAT_SINE,
                    pitchAmt = 28f, pitchDecayMs = 32f, pitchCurve = 0.80f,
                    ampAttackMs = 0.5f, ampHoldMs = 90f, ampDecayMs = 980f, ampSustain = 0.45f, ampReleaseMs = 68f,
                    glideMs = 48f, legatoSlide = true,
                    clickType = Aura808ClickType.PHONK_CRUNCH, clickLevel = 0.64f, clickDecayMs = 14f, clickTone = 0.74f,
                    xSubMode = Aura808XSubMode.OCT_AND_2ND, xSubLevel = 0.48f,
                    driveMode = Aura808DriveMode.HARD_CLIP, drive = 0.95f, driveTone = 0.68f, driveMix = 1.0f, subProtect = 0.0f,
                    lpfCutoff = 0.82f, lpfRes = 0.14f, punchEq = 0.80f, clipper = 1.0f, master = 0.84f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.BLOWN_OUT,
            description = "Хрустящий порванный динамик с жёстким биткрашем и максимальным клип-слэмом",
            preset = AuraPluginPreset(
                id = "a808_speaker_ripper",
                name = "Speaker Ripper",
                params = p(
                    subWave = Aura808Wave.SQUARE_SUB,
                    pitchAmt = 32f, pitchDecayMs = 36f, pitchCurve = 0.78f,
                    ampAttackMs = 0.5f, ampHoldMs = 75f, ampDecayMs = 1080f, ampSustain = 0.50f, ampReleaseMs = 72f,
                    glideMs = 62f, legatoSlide = true,
                    clickType = Aura808ClickType.PHONK_CRUNCH, clickLevel = 0.70f, clickDecayMs = 20f, clickTone = 0.82f,
                    xSubMode = Aura808XSubMode.HARMONIC_2ND, xSubLevel = 0.52f,
                    driveMode = Aura808DriveMode.BIT_CRUSH, drive = 0.86f, driveTone = 0.74f, driveMix = 0.96f, subProtect = 0.0f,
                    lpfCutoff = 0.84f, lpfRes = 0.22f, punchEq = 0.70f, clipper = 0.94f, master = 0.82f
                )
            )
        ),
        Aura808PresetEntry(
            category = Aura808PresetCategory.BLOWN_OUT,
            description = "Перегруженный Rage-гибрид кика и 808 для плотных битов Playboi Carti / Yeat",
            preset = AuraPluginPreset(
                id = "a808_rage_distortion_kick",
                name = "Rage Distortion Kick",
                params = p(
                    subWave = Aura808Wave.SAT_SINE,
                    pitchAmt = 46f, pitchDecayMs = 29f, pitchCurve = 0.88f,
                    ampAttackMs = 0.5f, ampHoldMs = 65f, ampDecayMs = 680f, ampSustain = 0.22f, ampReleaseMs = 55f,
                    glideMs = 35f, legatoSlide = true,
                    clickType = Aura808ClickType.ANALOG_SNAP, clickLevel = 0.72f, clickDecayMs = 14f, clickTone = 0.76f, clickPitch = 4f,
                    xSubMode = Aura808XSubMode.OCT_AND_2ND, xSubLevel = 0.44f,
                    driveMode = Aura808DriveMode.BLOWN_OUT, drive = 0.84f, driveTone = 0.66f, driveMix = 0.95f, subProtect = 0.0f,
                    lpfCutoff = 0.80f, lpfRes = 0.16f, punchEq = 0.86f, clipper = 0.92f, master = 0.85f
                )
            )
        )
    )

    val allPresets: List<AuraPluginPreset> = entries.map { it.preset }

    fun entryOf(presetId: String?): Aura808PresetEntry? =
        if (presetId == null) null else entries.firstOrNull { it.preset.id == presetId }

    /**
     * Musical 808/Kick randomizer for the 🎲 Mutate button.
     */
    fun mutateParams(current: Map<String, Float>): Map<String, Float> {
        val out = LinkedHashMap<String, Float>(Aura808Params.defaultParams())
        out.putAll(current)
        val rng = Random(System.nanoTime())

        fun jitter(key: String, delta: Float, min: Float, max: Float) {
            val cur = out[key] ?: min
            val next = (cur + (rng.nextFloat() * 2f - 1f) * delta).coerceIn(min, max)
            out[key] = next
        }

        if (rng.nextFloat() < 0.45f) {
            out[Aura808Params.SUB_WAVE] = rng.nextInt(Aura808Wave.entries.size).toFloat()
        }
        if (rng.nextFloat() < 0.45f) {
            out[Aura808Params.DRIVE_MODE] = rng.nextInt(Aura808DriveMode.entries.size).toFloat()
        }
        if (rng.nextFloat() < 0.40f) {
            out[Aura808Params.CLICK_TYPE] = rng.nextInt(Aura808ClickType.entries.size).toFloat()
        }
        jitter(Aura808Params.PITCH_AMOUNT, 14f, 6f, 46f)
        jitter(Aura808Params.PITCH_DECAY_MS, 24f, 10f, 120f)
        jitter(Aura808Params.PITCH_CURVE, 0.25f, 0.35f, 0.95f)
        jitter(Aura808Params.AMP_DECAY_MS, 450f, 140f, 2400f)
        jitter(Aura808Params.DRIVE, 0.32f, 0.15f, 0.98f)
        jitter(Aura808Params.DRIVE_TONE, 0.26f, 0.28f, 0.92f)
        jitter(Aura808Params.CLICK_LEVEL, 0.28f, 0.10f, 0.78f)
        jitter(Aura808Params.XSUB_LEVEL, 0.25f, 0.08f, 0.65f)
        jitter(Aura808Params.LPF_CUTOFF, 0.24f, 0.42f, 0.98f)
        jitter(Aura808Params.PUNCH_EQ, 0.30f, 0.18f, 0.90f)
        jitter(Aura808Params.CLIPPER_CEILING, 0.30f, 0.18f, 0.98f)

        // Snap discrete params cleanly
        out[Aura808Params.SUB_OCTAVE] = (out[Aura808Params.SUB_OCTAVE] ?: 0f).roundToInt().coerceIn(-1, 0).toFloat()
        return out
    }
}
