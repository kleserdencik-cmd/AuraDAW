package com.example.plugins.fm

import com.example.plugins.AuraPluginPreset

enum class AuraDxPresetCategory(val label: String) {
    CLASSIC("Классика"),
    MODERN_TIKTOK("Современные / TikTok"),
    NOIR_JAZZ("Нуар / Джаз"),
    KEYS("Клавиши"),
    BASS("Басы"),
    BELLS_PADS("Колокола / Пэды")
}

data class AuraDxPresetEntry(
    val preset: AuraPluginPreset,
    val primaryCategory: AuraDxPresetCategory,
    val tags: Set<AuraDxPresetCategory>,
    val description: String
)

/**
 * 20 carefully sculpted, loudness-calibrated 6-operator FM studio presets for **AuraDX**:
 * - 10 Golden Classics (DX7 E.Piano 1, Lately Solid Bass, Crystal Tubular Bells, FM Slap Bass, ...)
 * - 10 Modern / Noir / TikTok 2026 (City Pop Tokyo EP, PluggnB Diamond Bell, UKG Rubber Donk,
 *   Amapiano Pro Log Drum, Hyperpop Metallic Bubble, Twin Peaks Noir Pad, Noir Jazz Vibraphone, ...).
 */
object AuraDxPresets {

    private fun op(
        lvl: Int = 0,
        coarse: Int = 1,
        fine: Int = 0,
        det: Int = 0,
        mode: Int = 0,
        r1: Int = 96,
        r2: Int = 62,
        r3: Int = 45,
        r4: Int = 62,
        l1: Int = 99,
        l2: Int = 82,
        l3: Int = 68,
        l4: Int = 0,
        vel: Int = 2,
        ams: Int = 0,
        rs: Int = 2,
        bp: Int = 39,
        ld: Int = 0,
        rd: Int = 18
    ): Dx7OperatorPatch = Dx7OperatorPatch(
        r1 = r1, r2 = r2, r3 = r3, r4 = r4,
        l1 = l1, l2 = l2, l3 = l3, l4 = l4,
        breakPoint = bp, leftDepth = ld, rightDepth = rd,
        leftCurve = 0, rightCurve = 0,
        rateScale = rs, detune = det,
        ampModSens = ams, velSens = vel,
        outputLevel = lvl, oscMode = mode,
        freqCoarse = coarse, freqFine = fine
    )

    private fun makePreset(
        id: String,
        name: String,
        primaryCategory: AuraDxPresetCategory,
        extraTags: Set<AuraDxPresetCategory>,
        description: String,
        alg1Based: Int,
        feedback: Int = 0,
        transpose: Int = 24,
        ops: List<Dx7OperatorPatch>, // [OP1..OP6]
        pegR1: Int = 99, pegR2: Int = 99, pegR3: Int = 99, pegR4: Int = 99,
        pegL1: Int = 50, pegL2: Int = 50, pegL3: Int = 50, pegL4: Int = 50,
        lfoSpeed: Int = 34, lfoDelay: Int = 0, lfoPmd: Int = 0, lfoAmd: Int = 0,
        lfoWave: Int = 4, lfoPms: Int = 3,
        chorus: Float = 0.25f,
        warmToneHz: Float = 14500f,
        masterGain: Float = 0.86f
    ): AuraDxPresetEntry {
        val voice = Dx7VoicePatch(
            name = name,
            operators = ops,
            pegR1 = pegR1, pegR2 = pegR2, pegR3 = pegR3, pegR4 = pegR4,
            pegL1 = pegL1, pegL2 = pegL2, pegL3 = pegL3, pegL4 = pegL4,
            algorithm = (alg1Based - 1).coerceIn(0, 31),
            feedback = feedback.coerceIn(0, 7),
            oscKeySync = true,
            lfoSpeed = lfoSpeed, lfoDelay = lfoDelay, lfoPmd = lfoPmd, lfoAmd = lfoAmd,
            lfoSync = false, lfoWave = lfoWave, pitchModSens = lfoPms,
            transpose = transpose
        )
        val params = voice.toParamMap(
            fmBright = 0f,
            macroAttack = 0f,
            macroDecay = 0f,
            chorus = chorus,
            warmTone = AuraDxParams.hzToWarmToneNorm(warmToneHz),
            masterGain = masterGain
        )
        return AuraDxPresetEntry(
            preset = AuraPluginPreset(id = id, name = name, params = params),
            primaryCategory = primaryCategory,
            tags = setOf(primaryCategory) + extraTags,
            description = description
        )
    }

    val entries: List<AuraDxPresetEntry> = listOf(
        // =========================================================================
        // ЧАСТЬ 1: 10 ПРЕСЕТОВ «КЛАССИКА» (1–10)
        // =========================================================================

        // 1. DX7 E.PIANO 1 — Alg 5 ([2->1], [4->3], [6(fb)->5])
        makePreset(
            id = "dx_epiano_1",
            name = "DX7 E.PIANO 1",
            primaryCategory = AuraDxPresetCategory.CLASSIC,
            extraTags = setOf(AuraDxPresetCategory.KEYS),
            description = "Легендарное электропиано 1983 года: тёплое тело с микро-детюном + хрустальный молоточек OP6 (×14)",
            alg1Based = 5,
            feedback = 4,
            ops = listOf(
                // OP1 (Carrier A — warm main body)
                op(lvl = 97, coarse = 1, det = 2, r1 = 96, r2 = 28, r3 = 22, r4 = 56, l1 = 99, l2 = 76, l3 = 0, vel = 3, rs = 3, rd = 12),
                // OP2 (Mod A — gentle warmth)
                op(lvl = 72, coarse = 14, fine = 0, det = 0, r1 = 95, r2 = 52, r3 = 25, r4 = 60, l1 = 99, l2 = 64, l3 = 0, vel = 5, rs = 3, rd = 26),
                // OP3 (Carrier B — stereo detuned body)
                op(lvl = 96, coarse = 1, det = -2, r1 = 96, r2 = 26, r3 = 20, r4 = 54, l1 = 99, l2 = 78, l3 = 0, vel = 3, rs = 3, rd = 12),
                // OP4 (Mod B — bell chime body)
                op(lvl = 78, coarse = 1, det = 1, r1 = 95, r2 = 34, r3 = 22, r4 = 58, l1 = 99, l2 = 68, l3 = 0, vel = 4, rs = 2, rd = 22),
                // OP5 (Carrier C — glassy tine harmonic)
                op(lvl = 86, coarse = 1, det = 0, r1 = 99, r2 = 58, r3 = 36, r4 = 66, l1 = 99, l2 = 58, l3 = 0, vel = 5, rs = 4, rd = 20),
                // OP6 (Mod C fb — iconic ratio 14.0 crystal hammer)
                op(lvl = 82, coarse = 14, det = 0, r1 = 99, r2 = 76, r3 = 52, r4 = 72, l1 = 99, l2 = 42, l3 = 0, vel = 6, rs = 4, rd = 32)
            ),
            chorus = 0.35f,
            warmToneHz = 13500f,
            masterGain = 0.88f
        ),

        // 2. Lately Solid Bass — Alg 2 ([2(fb)->1] + [6->5->4->3])
        makePreset(
            id = "dx_lately_bass",
            name = "Lately Solid Bass",
            primaryCategory = AuraDxPresetCategory.CLASSIC,
            extraTags = setOf(AuraDxPresetCategory.BASS),
            description = "Пробивной 90s хаус/фанк-бас TX81Z/DX7: плотный сухой низ + резкий удар модулятора с Feedback 5",
            alg1Based = 2,
            feedback = 5,
            transpose = 12,
            ops = listOf(
                // OP1 (Carrier 1 — punchy sub fundamental)
                op(lvl = 99, coarse = 1, r1 = 99, r2 = 54, r3 = 32, r4 = 74, l1 = 99, l2 = 82, l3 = 55, vel = 2, rs = 2, rd = 10),
                // OP2 (Mod 1 fb — woody growl)
                op(lvl = 84, coarse = 1, det = 1, r1 = 99, r2 = 72, r3 = 54, r4 = 78, l1 = 99, l2 = 62, l3 = 30, vel = 5, rs = 3, rd = 28),
                // OP3 (Carrier 2 — bright punch body)
                op(lvl = 92, coarse = 1, det = -1, r1 = 99, r2 = 62, r3 = 38, r4 = 74, l1 = 99, l2 = 72, l3 = 42, vel = 3, rs = 2, rd = 14),
                // OP4 (Mod -> OP3)
                op(lvl = 82, coarse = 2, r1 = 99, r2 = 76, r3 = 60, r4 = 80, l1 = 99, l2 = 50, l3 = 18, vel = 5, rs = 3, rd = 24),
                // OP5 (Mod -> OP4)
                op(lvl = 70, coarse = 0, r1 = 99, r2 = 80, r3 = 64, r4 = 82, l1 = 99, l2 = 38, l3 = 0, vel = 4, rs = 3, rd = 28),
                // OP6 (Top snap)
                op(lvl = 58, coarse = 2, r1 = 99, r2 = 85, r3 = 72, r4 = 84, l1 = 99, l2 = 22, l3 = 0, vel = 5, rs = 3, rd = 30)
            ),
            chorus = 0.0f,
            warmToneHz = 9200f,
            masterGain = 0.90f
        ),

        // 3. Crystal Tubular Bells — Alg 5 (inharmonic 3.50 & 7.0)
        makePreset(
            id = "dx_tubular_bells",
            name = "Crystal Tubular Bells",
            primaryCategory = AuraDxPresetCategory.CLASSIC,
            extraTags = setOf(AuraDxPresetCategory.BELLS_PADS),
            description = "Ледяные оркестровые колокола с негармоническими обертонами ×3.50 и ×7.0 и длинным звенящим хвостом",
            alg1Based = 5,
            feedback = 3,
            ops = listOf(
                op(lvl = 96, coarse = 1, det = 1, r1 = 99, r2 = 24, r3 = 16, r4 = 32, l1 = 99, l2 = 76, l3 = 0, vel = 3, rs = 4, rd = 16),
                op(lvl = 84, coarse = 3, fine = 17, det = 0, r1 = 99, r2 = 36, r3 = 24, r4 = 40, l1 = 99, l2 = 66, l3 = 0, vel = 4, rs = 4, rd = 30), // 3.51
                op(lvl = 94, coarse = 1, det = -2, r1 = 99, r2 = 22, r3 = 15, r4 = 30, l1 = 99, l2 = 74, l3 = 0, vel = 3, rs = 4, rd = 16),
                op(lvl = 78, coarse = 7, fine = 0, det = 1, r1 = 99, r2 = 46, r3 = 30, r4 = 48, l1 = 99, l2 = 55, l3 = 0, vel = 5, rs = 4, rd = 32),
                op(lvl = 84, coarse = 2, det = 0, r1 = 99, r2 = 40, r3 = 26, r4 = 44, l1 = 99, l2 = 62, l3 = 0, vel = 4, rs = 4, rd = 24),
                op(lvl = 74, coarse = 7, fine = 0, det = -1, r1 = 99, r2 = 68, r3 = 48, r4 = 58, l1 = 99, l2 = 36, l3 = 0, vel = 5, rs = 5, rd = 36)
            ),
            chorus = 0.40f,
            warmToneHz = 16000f,
            masterGain = 0.85f
        ),

        // 4. FM Slap Bass — Alg 16 ([(2 + 4->3 + 6(fb)->5)->1])
        makePreset(
            id = "dx_slap_bass",
            name = "FM Slap Bass",
            primaryCategory = AuraDxPresetCategory.CLASSIC,
            extraTags = setOf(AuraDxPresetCategory.BASS),
            description = "Звонкий фанк слэп-бас: резкий металлический щелчок струны (×3 и ×5), уходящий за 60 мс в упругий бас",
            alg1Based = 16,
            feedback = 5,
            transpose = 12,
            ops = listOf(
                // OP1 (Single Carrier — fat fundamental)
                op(lvl = 99, coarse = 1, r1 = 99, r2 = 48, r3 = 28, r4 = 74, l1 = 99, l2 = 86, l3 = 52, vel = 2, rs = 2, rd = 8),
                // OP2 (Warm sub-harmonic growl)
                op(lvl = 78, coarse = 1, det = 2, r1 = 99, r2 = 60, r3 = 42, r4 = 76, l1 = 99, l2 = 68, l3 = 34, vel = 4, rs = 2, rd = 22),
                // OP3 (Slap twang x3)
                op(lvl = 86, coarse = 3, r1 = 99, r2 = 84, r3 = 68, r4 = 80, l1 = 99, l2 = 34, l3 = 0, vel = 6, rs = 3, rd = 28),
                // OP4 (Transient -> OP3)
                op(lvl = 74, coarse = 5, r1 = 99, r2 = 88, r3 = 76, r4 = 84, l1 = 99, l2 = 20, l3 = 0, vel = 6, rs = 3, rd = 30),
                // OP5 (Thumb metallic pop x5)
                op(lvl = 82, coarse = 5, det = -1, r1 = 99, r2 = 86, r3 = 72, r4 = 82, l1 = 99, l2 = 28, l3 = 0, vel = 6, rs = 3, rd = 30),
                // OP6 (fb grit -> OP5)
                op(lvl = 68, coarse = 1, r1 = 99, r2 = 82, r3 = 68, r4 = 80, l1 = 99, l2 = 30, l3 = 0, vel = 5, rs = 3, rd = 26)
            ),
            chorus = 0.08f,
            warmToneHz = 11500f,
            masterGain = 0.90f
        ),

        // 5. Wooden Marimba — Alg 5 (4.0 -> 1.0 woody mallet)
        makePreset(
            id = "dx_wooden_marimba",
            name = "Wooden Marimba",
            primaryCategory = AuraDxPresetCategory.CLASSIC,
            extraTags = setOf(AuraDxPresetCategory.KEYS),
            description = "Тёплая деревянная маримба: быстрый деревянный удар ×4.0 → ×1.0 с коротким резонансным телом",
            alg1Based = 5,
            feedback = 2,
            ops = listOf(
                op(lvl = 98, coarse = 1, r1 = 99, r2 = 60, r3 = 44, r4 = 64, l1 = 99, l2 = 52, l3 = 0, vel = 4, rs = 4, rd = 14),
                op(lvl = 80, coarse = 4, r1 = 99, r2 = 86, r3 = 74, r4 = 80, l1 = 99, l2 = 18, l3 = 0, vel = 6, rs = 4, rd = 28),
                op(lvl = 88, coarse = 1, det = -1, r1 = 99, r2 = 64, r3 = 48, r4 = 66, l1 = 99, l2 = 46, l3 = 0, vel = 4, rs = 4, rd = 16),
                op(lvl = 72, coarse = 10, r1 = 99, r2 = 90, r3 = 82, r4 = 86, l1 = 99, l2 = 12, l3 = 0, vel = 6, rs = 5, rd = 34),
                op(lvl = 74, coarse = 4, r1 = 99, r2 = 76, r3 = 64, r4 = 74, l1 = 99, l2 = 24, l3 = 0, vel = 5, rs = 4, rd = 26),
                op(lvl = 55, coarse = 1, r1 = 99, r2 = 88, r3 = 78, r4 = 84, l1 = 99, l2 = 15, l3 = 0, vel = 5, rs = 4, rd = 28)
            ),
            chorus = 0.14f,
            warmToneHz = 8500f,
            masterGain = 0.90f
        ),

        // 6. 80s Synth-Pop Brass — Alg 1 ([2->1] + [6(fb)->5->4->3])
        makePreset(
            id = "dx_80s_brass",
            name = "80s Synth-Pop Brass",
            primaryCategory = AuraDxPresetCategory.CLASSIC,
            extraTags = setOf(AuraDxPresetCategory.KEYS),
            description = "Стеклянные фанфары 80-х в духе A-ha / Toto: плавное «раздувание» верхних модуляторов и Feedback 6",
            alg1Based = 1,
            feedback = 6,
            ops = listOf(
                op(lvl = 96, coarse = 1, det = 2, r1 = 76, r2 = 55, r3 = 40, r4 = 66, l1 = 99, l2 = 90, l3 = 84, vel = 3, rs = 2, rd = 16),
                op(lvl = 82, coarse = 1, det = 1, r1 = 68, r2 = 52, r3 = 38, r4 = 68, l1 = 99, l2 = 84, l3 = 74, vel = 5, rs = 2, rd = 26),
                op(lvl = 94, coarse = 1, det = -2, r1 = 74, r2 = 54, r3 = 38, r4 = 65, l1 = 99, l2 = 88, l3 = 82, vel = 3, rs = 2, rd = 16),
                op(lvl = 80, coarse = 1, det = 0, r1 = 64, r2 = 50, r3 = 36, r4 = 66, l1 = 99, l2 = 82, l3 = 70, vel = 5, rs = 2, rd = 28),
                op(lvl = 72, coarse = 2, det = -1, r1 = 58, r2 = 48, r3 = 36, r4 = 68, l1 = 99, l2 = 76, l3 = 62, vel = 5, rs = 3, rd = 30),
                op(lvl = 76, coarse = 1, det = 0, r1 = 60, r2 = 54, r3 = 40, r4 = 70, l1 = 99, l2 = 80, l3 = 72, vel = 4, rs = 2, rd = 28)
            ),
            chorus = 0.30f,
            warmToneHz = 12000f,
            masterGain = 0.84f
        ),

        // 7. Jazz Full Tines EP — Alg 5 (Warm velvet jazz EP + gentle LFO tremolo)
        makePreset(
            id = "dx_jazz_tines",
            name = "Jazz Full Tines EP",
            primaryCategory = AuraDxPresetCategory.NOIR_JAZZ,
            extraTags = setOf(AuraDxPresetCategory.CLASSIC, AuraDxPresetCategory.KEYS),
            description = "Бархатное джаз-электропиано: мягкий молоточек ×7.0, тёплый фильтр ~6 кГц и деликатное LFO-тремоло",
            alg1Based = 5,
            feedback = 2,
            lfoSpeed = 38,
            lfoAmd = 28,
            lfoWave = 4,
            ops = listOf(
                op(lvl = 98, coarse = 1, det = 1, r1 = 94, r2 = 24, r3 = 18, r4 = 52, l1 = 99, l2 = 80, l3 = 0, vel = 3, ams = 2, rs = 3, rd = 14),
                op(lvl = 70, coarse = 1, det = 0, r1 = 92, r2 = 34, r3 = 22, r4 = 56, l1 = 99, l2 = 62, l3 = 0, vel = 5, rs = 3, rd = 24),
                op(lvl = 94, coarse = 1, det = -1, r1 = 94, r2 = 22, r3 = 18, r4 = 50, l1 = 99, l2 = 78, l3 = 0, vel = 3, ams = 2, rs = 3, rd = 14),
                op(lvl = 74, coarse = 2, det = 0, r1 = 92, r2 = 42, r3 = 26, r4 = 58, l1 = 99, l2 = 54, l3 = 0, vel = 5, rs = 3, rd = 28),
                op(lvl = 80, coarse = 1, det = 0, r1 = 97, r2 = 56, r3 = 34, r4 = 64, l1 = 99, l2 = 50, l3 = 0, vel = 5, ams = 1, rs = 4, rd = 22),
                op(lvl = 76, coarse = 7, det = 0, r1 = 98, r2 = 74, r3 = 48, r4 = 70, l1 = 99, l2 = 34, l3 = 0, vel = 6, rs = 4, rd = 32)
            ),
            chorus = 0.28f,
            warmToneHz = 6000f,
            masterGain = 0.90f
        ),

        // 8. Funk FM Clavinet — Alg 19 (Feedback 7, sharp plucky attack)
        makePreset(
            id = "dx_funk_clavinet",
            name = "Funk FM Clavinet",
            primaryCategory = AuraDxPresetCategory.CLASSIC,
            extraTags = setOf(AuraDxPresetCategory.KEYS),
            description = "Острый щипковый фанк-клавинет с высоким Feedback 7 и резкой упругой огибающей",
            alg1Based = 19,
            feedback = 7,
            ops = listOf(
                op(lvl = 95, coarse = 1, r1 = 99, r2 = 64, r3 = 46, r4 = 76, l1 = 99, l2 = 66, l3 = 18, vel = 4, rs = 3, rd = 16),
                op(lvl = 82, coarse = 2, det = 1, r1 = 99, r2 = 72, r3 = 54, r4 = 78, l1 = 99, l2 = 52, l3 = 12, vel = 5, rs = 3, rd = 26),
                op(lvl = 72, coarse = 3, r1 = 99, r2 = 78, r3 = 60, r4 = 80, l1 = 99, l2 = 38, l3 = 0, vel = 5, rs = 4, rd = 30),
                op(lvl = 92, coarse = 1, det = -1, r1 = 99, r2 = 66, r3 = 48, r4 = 76, l1 = 99, l2 = 60, l3 = 14, vel = 4, rs = 3, rd = 18),
                op(lvl = 86, coarse = 2, det = 2, r1 = 99, r2 = 70, r3 = 52, r4 = 78, l1 = 99, l2 = 48, l3 = 8, vel = 5, rs = 3, rd = 24),
                op(lvl = 84, coarse = 1, r1 = 99, r2 = 76, r3 = 58, r4 = 82, l1 = 99, l2 = 56, l3 = 16, vel = 6, rs = 3, rd = 28)
            ),
            chorus = 0.12f,
            warmToneHz = 11000f,
            masterGain = 0.86f
        ),

        // 9. Glass Harp / Kalimba — Alg 6 (1.0, 2.0, 3.0 crystal pluck)
        makePreset(
            id = "dx_glass_kalimba",
            name = "Glass Harp / Kalimba",
            primaryCategory = AuraDxPresetCategory.CLASSIC,
            extraTags = setOf(AuraDxPresetCategory.BELLS_PADS, AuraDxPresetCategory.KEYS),
            description = "Нежный щипковый звук стеклянной арфы и калимбы: чистые гармоники ×1, ×2, ×3 и кристальная атака",
            alg1Based = 6,
            feedback = 3,
            ops = listOf(
                op(lvl = 97, coarse = 1, r1 = 98, r2 = 44, r3 = 30, r4 = 52, l1 = 99, l2 = 66, l3 = 0, vel = 4, rs = 4, rd = 14),
                op(lvl = 72, coarse = 2, r1 = 99, r2 = 74, r3 = 58, r4 = 68, l1 = 99, l2 = 30, l3 = 0, vel = 5, rs = 4, rd = 26),
                op(lvl = 90, coarse = 2, det = 1, r1 = 99, r2 = 52, r3 = 36, r4 = 56, l1 = 99, l2 = 54, l3 = 0, vel = 4, rs = 4, rd = 20),
                op(lvl = 68, coarse = 3, det = -1, r1 = 99, r2 = 80, r3 = 66, r4 = 72, l1 = 99, l2 = 24, l3 = 0, vel = 5, rs = 4, rd = 30),
                op(lvl = 82, coarse = 3, r1 = 99, r2 = 62, r3 = 44, r4 = 60, l1 = 99, l2 = 42, l3 = 0, vel = 5, rs = 4, rd = 24),
                op(lvl = 64, coarse = 6, r1 = 99, r2 = 84, r3 = 70, r4 = 76, l1 = 99, l2 = 18, l3 = 0, vel = 6, rs = 5, rd = 34)
            ),
            chorus = 0.34f,
            warmToneHz = 14000f,
            masterGain = 0.88f
        ),

        // 10. Additive B3 Organ — Alg 32 (all 6 parallel drawbars + percussive OP6 click + Chorus 55%)
        makePreset(
            id = "dx_additive_b3",
            name = "Additive B3 Organ",
            primaryCategory = AuraDxPresetCategory.CLASSIC,
            extraTags = setOf(AuraDxPresetCategory.KEYS, AuraDxPresetCategory.NOIR_JAZZ),
            description = "Аддитивный орган Hammond B3 (Alg 32): 6 параллельных регистров (0.5..6.0), перкуссионный щелчок OP6 и хорус 55%",
            alg1Based = 32,
            feedback = 3,
            lfoSpeed = 52,
            lfoPmd = 10,
            lfoAmd = 14,
            lfoWave = 4,
            ops = listOf(
                op(lvl = 92, coarse = 0, det = 0, r1 = 96, r2 = 80, r3 = 75, r4 = 76, l1 = 99, l2 = 96, l3 = 94, vel = 1, ams = 1, rs = 1, rd = 10), // 0.5 (16')
                op(lvl = 96, coarse = 1, det = 1, r1 = 96, r2 = 80, r3 = 75, r4 = 76, l1 = 99, l2 = 96, l3 = 94, vel = 1, ams = 1, rs = 1, rd = 10), // 1.0 (8')
                op(lvl = 88, coarse = 2, det = -1, r1 = 97, r2 = 80, r3 = 75, r4 = 76, l1 = 99, l2 = 94, l3 = 92, vel = 1, ams = 1, rs = 2, rd = 16), // 2.0 (4')
                op(lvl = 84, coarse = 3, det = 1, r1 = 97, r2 = 80, r3 = 75, r4 = 76, l1 = 99, l2 = 92, l3 = 88, vel = 2, ams = 1, rs = 2, rd = 20), // 3.0 (2-2/3')
                op(lvl = 80, coarse = 4, det = -1, r1 = 97, r2 = 80, r3 = 75, r4 = 76, l1 = 99, l2 = 90, l3 = 86, vel = 2, ams = 1, rs = 2, rd = 24), // 4.0 (2')
                // OP6: B3 key-click percussion harmonic (6.0)
                op(lvl = 86, coarse = 6, det = 0, r1 = 99, r2 = 86, r3 = 76, r4 = 84, l1 = 99, l2 = 16, l3 = 0, vel = 3, rs = 3, rd = 28)
            ),
            chorus = 0.55f,
            warmToneHz = 10500f,
            masterGain = 0.88f
        ),

        // =========================================================================
        // ЧАСТЬ 2: 10 ПРЕСЕТОВ «СОВРЕМЕННЫЕ / НУАР / TIKTOK 2026» (11–20)
        // =========================================================================

        // 11. City Pop Tokyo EP — Alg 5 (Bright shimmering 80s Tokyo nights + lush Chorus 65%)
        makePreset(
            id = "dx_city_pop_ep",
            name = "City Pop Tokyo EP",
            primaryCategory = AuraDxPresetCategory.MODERN_TIKTOK,
            extraTags = setOf(AuraDxPresetCategory.KEYS, AuraDxPresetCategory.CLASSIC),
            description = "Ностальгический звук ночного Токио 80-х: сияющий хрустальный верх, тонкий детюн и пышный Stereo Chorus 65%",
            alg1Based = 5,
            feedback = 4,
            ops = listOf(
                op(lvl = 97, coarse = 1, det = 3, r1 = 96, r2 = 30, r3 = 22, r4 = 54, l1 = 99, l2 = 78, l3 = 0, vel = 3, rs = 3, rd = 10),
                op(lvl = 78, coarse = 1, det = 2, r1 = 96, r2 = 44, r3 = 26, r4 = 58, l1 = 99, l2 = 66, l3 = 0, vel = 5, rs = 3, rd = 20),
                op(lvl = 96, coarse = 1, det = -3, r1 = 96, r2 = 28, r3 = 22, r4 = 52, l1 = 99, l2 = 78, l3 = 0, vel = 3, rs = 3, rd = 10),
                op(lvl = 80, coarse = 7, fine = 0, det = 1, r1 = 98, r2 = 60, r3 = 36, r4 = 64, l1 = 99, l2 = 52, l3 = 0, vel = 5, rs = 4, rd = 26),
                op(lvl = 88, coarse = 2, det = 0, r1 = 99, r2 = 52, r3 = 34, r4 = 60, l1 = 99, l2 = 56, l3 = 0, vel = 5, rs = 4, rd = 18),
                op(lvl = 84, coarse = 14, det = -1, r1 = 99, r2 = 72, r3 = 48, r4 = 68, l1 = 99, l2 = 44, l3 = 0, vel = 6, rs = 4, rd = 28)
            ),
            chorus = 0.65f,
            warmToneHz = 15500f,
            masterGain = 0.86f
        ),

        // 12. PluggnB Diamond Bell — Alg 5 (1.0 / 2.0 / 6.0 / 12.0 + airy tail + Chorus 50%)
        makePreset(
            id = "dx_pluggnb_bell",
            name = "PluggnB Diamond Bell",
            primaryCategory = AuraDxPresetCategory.MODERN_TIKTOK,
            extraTags = setOf(AuraDxPresetCategory.BELLS_PADS, AuraDxPresetCategory.KEYS),
            description = "Сверкающие воздушные колокольчики-клавиши для PluggnB: каскад обертонов ×2/×6/×12, долгий хвост и хорус 50%",
            alg1Based = 5,
            feedback = 3,
            ops = listOf(
                op(lvl = 96, coarse = 1, det = 2, r1 = 98, r2 = 30, r3 = 20, r4 = 38, l1 = 99, l2 = 74, l3 = 0, vel = 3, rs = 4, rd = 12),
                op(lvl = 74, coarse = 2, det = 1, r1 = 98, r2 = 46, r3 = 30, r4 = 46, l1 = 99, l2 = 56, l3 = 0, vel = 5, rs = 4, rd = 24),
                op(lvl = 92, coarse = 2, det = -2, r1 = 98, r2 = 34, r3 = 22, r4 = 40, l1 = 99, l2 = 68, l3 = 0, vel = 4, rs = 4, rd = 16),
                op(lvl = 78, coarse = 6, det = 0, r1 = 99, r2 = 56, r3 = 36, r4 = 52, l1 = 99, l2 = 46, l3 = 0, vel = 5, rs = 4, rd = 28),
                op(lvl = 86, coarse = 1, det = 0, r1 = 99, r2 = 40, r3 = 26, r4 = 44, l1 = 99, l2 = 60, l3 = 0, vel = 4, rs = 4, rd = 18),
                op(lvl = 82, coarse = 12, det = 1, r1 = 99, r2 = 68, r3 = 46, r4 = 58, l1 = 99, l2 = 38, l3 = 0, vel = 6, rs = 5, rd = 32)
            ),
            chorus = 0.50f,
            warmToneHz = 16500f,
            masterGain = 0.86f
        ),

        // 13. UKG Rubber Donk — Alg 1 (punchy UK Garage club donk + Pitch EG drop + solid sub)
        makePreset(
            id = "dx_ukg_donk",
            name = "UKG Rubber Donk",
            primaryCategory = AuraDxPresetCategory.MODERN_TIKTOK,
            extraTags = setOf(AuraDxPresetCategory.BASS),
            description = "Упругий клубный «донк» UK Garage / хауса: быстрый спад модулятора ×2.0, удар Pitch EG вниз и плотный саб",
            alg1Based = 1,
            feedback = 4,
            transpose = 12,
            pegR1 = 99, pegR2 = 84, pegR3 = 75, pegR4 = 80,
            pegL1 = 62, pegL2 = 50, pegL3 = 50, pegL4 = 50,
            ops = listOf(
                // OP1 (Carrier 1 — solid sub anchor)
                op(lvl = 99, coarse = 1, r1 = 99, r2 = 66, r3 = 52, r4 = 78, l1 = 99, l2 = 68, l3 = 0, vel = 2, rs = 2, rd = 10),
                // OP2 (Mod 1 — hollow rubber donk x2.0)
                op(lvl = 88, coarse = 2, r1 = 99, r2 = 82, r3 = 68, r4 = 82, l1 = 99, l2 = 24, l3 = 0, vel = 5, rs = 3, rd = 24),
                // OP3 (Carrier 2 — hollow upper body)
                op(lvl = 92, coarse = 1, det = 2, r1 = 99, r2 = 68, r3 = 54, r4 = 78, l1 = 99, l2 = 62, l3 = 0, vel = 3, rs = 2, rd = 14),
                // OP4 (Mod -> OP3 x2.0)
                op(lvl = 84, coarse = 2, r1 = 99, r2 = 80, r3 = 68, r4 = 82, l1 = 99, l2 = 30, l3 = 0, vel = 5, rs = 3, rd = 26),
                // OP5 (Mod -> OP4 x3.0 hollow click)
                op(lvl = 72, coarse = 3, r1 = 99, r2 = 88, r3 = 78, r4 = 86, l1 = 99, l2 = 16, l3 = 0, vel = 5, rs = 3, rd = 28),
                // OP6 (Feedback transient)
                op(lvl = 64, coarse = 2, r1 = 99, r2 = 90, r3 = 82, r4 = 88, l1 = 99, l2 = 12, l3 = 0, vel = 5, rs = 3, rd = 30)
            ),
            chorus = 0.08f,
            warmToneHz = 9500f,
            masterGain = 0.92f
        ),

        // 14. Amapiano Pro Log Drum — Alg 3 (0.5/1.0 carrier, 3.0 transient 35ms + snappy Pitch EG punch!)
        makePreset(
            id = "dx_amapiano_log_drum",
            name = "Amapiano Pro Log Drum",
            primaryCategory = AuraDxPresetCategory.MODERN_TIKTOK,
            extraTags = setOf(AuraDxPresetCategory.BASS),
            description = "Реалистичный деревянно-резиновый Amapiano Log Drum: саб ×0.5/×1.0, короткий щелчок ×3.0 (35 мс) и хлёсткий Pitch EG",
            alg1Based = 3,
            feedback = 3,
            transpose = 12,
            pegR1 = 99, pegR2 = 82, pegR3 = 72, pegR4 = 80,
            pegL1 = 74, pegL2 = 50, pegL3 = 50, pegL4 = 50,
            ops = listOf(
                // OP1 (Carrier 1 — deep rubbery log sub)
                op(lvl = 99, coarse = 0, r1 = 99, r2 = 58, r3 = 44, r4 = 72, l1 = 99, l2 = 64, l3 = 0, vel = 3, rs = 2, rd = 10), // 0.5
                // OP2 (Woody knock x3.0 on first ~35ms)
                op(lvl = 86, coarse = 3, r1 = 99, r2 = 86, r3 = 76, r4 = 84, l1 = 99, l2 = 16, l3 = 0, vel = 5, rs = 3, rd = 24),
                // OP3 (Initial mallet transient)
                op(lvl = 72, coarse = 5, r1 = 99, r2 = 92, r3 = 84, r4 = 88, l1 = 99, l2 = 10, l3 = 0, vel = 6, rs = 4, rd = 28),
                // OP4 (Carrier 2 — warm resonant fundamental 1.0)
                op(lvl = 94, coarse = 1, r1 = 99, r2 = 62, r3 = 46, r4 = 74, l1 = 99, l2 = 58, l3 = 0, vel = 3, rs = 2, rd = 12),
                // OP5 (Woody knock x3.0)
                op(lvl = 82, coarse = 3, det = 1, r1 = 99, r2 = 86, r3 = 76, r4 = 84, l1 = 99, l2 = 18, l3 = 0, vel = 5, rs = 3, rd = 26),
                // OP6 (fb snap)
                op(lvl = 66, coarse = 1, r1 = 99, r2 = 88, r3 = 80, r4 = 86, l1 = 99, l2 = 12, l3 = 0, vel = 5, rs = 3, rd = 28)
            ),
            chorus = 0.0f,
            warmToneHz = 7200f,
            masterGain = 0.94f
        ),

        // 15. Hyperpop Metallic Bubble — Alg 19 (fractional ratios 1.41 / 2.83 + Pitch EG + Feedback 6)
        makePreset(
            id = "dx_hyperpop_bubble",
            name = "Hyperpop Metallic Bubble",
            primaryCategory = AuraDxPresetCategory.MODERN_TIKTOK,
            extraTags = setOf(AuraDxPresetCategory.BELLS_PADS),
            description = "Глянцевый пластиково-металлический плак SOPHIE / 2hollis: дробные ratios ×1.41 / ×2.83, Pitch EG и Feedback 6",
            alg1Based = 19,
            feedback = 6,
            pegR1 = 96, pegR2 = 80, pegR3 = 72, pegR4 = 78,
            pegL1 = 42, pegL2 = 62, pegL3 = 50, pegL4 = 50,
            ops = listOf(
                op(lvl = 96, coarse = 1, r1 = 99, r2 = 62, r3 = 48, r4 = 72, l1 = 99, l2 = 56, l3 = 0, vel = 3, rs = 3, rd = 14),
                op(lvl = 86, coarse = 1, fine = 41, det = 2, r1 = 99, r2 = 72, r3 = 56, r4 = 78, l1 = 99, l2 = 42, l3 = 0, vel = 5, rs = 4, rd = 24), // 1.41
                op(lvl = 78, coarse = 2, fine = 42, det = -2, r1 = 99, r2 = 80, r3 = 66, r4 = 82, l1 = 99, l2 = 30, l3 = 0, vel = 5, rs = 4, rd = 28), // 2.84
                op(lvl = 90, coarse = 2, det = 1, r1 = 99, r2 = 66, r3 = 52, r4 = 74, l1 = 99, l2 = 48, l3 = 0, vel = 4, rs = 4, rd = 20),
                op(lvl = 84, coarse = 1, fine = 41, det = -1, r1 = 99, r2 = 70, r3 = 54, r4 = 76, l1 = 99, l2 = 40, l3 = 0, vel = 5, rs = 4, rd = 24),
                op(lvl = 84, coarse = 2, fine = 41, r1 = 99, r2 = 76, r3 = 60, r4 = 80, l1 = 99, l2 = 46, l3 = 0, vel = 6, rs = 4, rd = 30)
            ),
            chorus = 0.42f,
            warmToneHz = 15000f,
            masterGain = 0.86f
        ),

        // 16. Twin Peaks Noir Pad — Alg 5 (slow glassy pad + slow LFO drift + Warm Tone ~5 kHz + Chorus 60%)
        makePreset(
            id = "dx_twin_peaks_pad",
            name = "Twin Peaks Noir Pad",
            primaryCategory = AuraDxPresetCategory.NOIR_JAZZ,
            extraTags = setOf(AuraDxPresetCategory.BELLS_PADS, AuraDxPresetCategory.MODERN_TIKTOK),
            description = "Мистический стеклянный нуар-пэд: медленное дыхание R1, мягкие гармоники 0.5..3.0, тёплый фильтр ~5 кГц и хорус 60%",
            alg1Based = 5,
            feedback = 2,
            lfoSpeed = 18,
            lfoDelay = 24,
            lfoPmd = 14,
            lfoAmd = 22,
            lfoWave = 4,
            ops = listOf(
                op(lvl = 94, coarse = 0, det = 2, r1 = 42, r2 = 36, r3 = 30, r4 = 34, l1 = 99, l2 = 94, l3 = 90, vel = 2, ams = 1, rs = 1, rd = 14), // 0.5
                op(lvl = 64, coarse = 1, det = 1, r1 = 36, r2 = 30, r3 = 26, r4 = 36, l1 = 99, l2 = 84, l3 = 72, vel = 3, ams = 1, rs = 1, rd = 24),
                op(lvl = 95, coarse = 1, det = -2, r1 = 46, r2 = 38, r3 = 32, r4 = 36, l1 = 99, l2 = 92, l3 = 88, vel = 2, ams = 2, rs = 1, rd = 14),
                op(lvl = 68, coarse = 2, det = -1, r1 = 40, r2 = 32, r3 = 28, r4 = 38, l1 = 99, l2 = 82, l3 = 70, vel = 4, ams = 1, rs = 2, rd = 26),
                op(lvl = 86, coarse = 2, det = 3, r1 = 38, r2 = 32, r3 = 26, r4 = 32, l1 = 99, l2 = 88, l3 = 82, vel = 3, ams = 2, rs = 2, rd = 20),
                op(lvl = 62, coarse = 3, det = 0, r1 = 34, r2 = 28, r3 = 24, r4 = 36, l1 = 99, l2 = 76, l3 = 64, vel = 4, rs = 2, rd = 28)
            ),
            chorus = 0.60f,
            warmToneHz = 5000f,
            masterGain = 0.86f
        ),

        // 17. Cyberpunk Steel Drone — Alg 1 (inharmonic 1.37 / 2.71 / 5.13 + Feedback 7 + slow swell)
        makePreset(
            id = "dx_cyberpunk_drone",
            name = "Cyberpunk Steel Drone",
            primaryCategory = AuraDxPresetCategory.MODERN_TIKTOK,
            extraTags = setOf(AuraDxPresetCategory.BELLS_PADS, AuraDxPresetCategory.NOIR_JAZZ),
            description = "Мрачный металлический киберпанк-дрон для саспенса: негармонические ratios ×1.37 / ×2.71 / ×5.13 и Feedback 7",
            alg1Based = 1,
            feedback = 7,
            transpose = 12,
            lfoSpeed = 14,
            lfoPmd = 12,
            lfoAmd = 18,
            lfoWave = 0,
            ops = listOf(
                op(lvl = 96, coarse = 0, det = -2, r1 = 40, r2 = 34, r3 = 28, r4 = 30, l1 = 99, l2 = 95, l3 = 92, vel = 2, ams = 1, rs = 1, rd = 14),
                op(lvl = 78, coarse = 1, fine = 37, det = 2, r1 = 32, r2 = 28, r3 = 24, r4 = 34, l1 = 99, l2 = 88, l3 = 82, vel = 4, ams = 2, rs = 1, rd = 26), // 1.37
                op(lvl = 92, coarse = 1, det = 2, r1 = 36, r2 = 32, r3 = 26, r4 = 28, l1 = 99, l2 = 92, l3 = 88, vel = 2, ams = 1, rs = 1, rd = 18),
                op(lvl = 76, coarse = 2, fine = 36, det = -1, r1 = 30, r2 = 26, r3 = 22, r4 = 32, l1 = 99, l2 = 84, l3 = 76, vel = 4, rs = 2, rd = 28), // 2.72
                op(lvl = 70, coarse = 5, fine = 3, det = 1, r1 = 28, r2 = 24, r3 = 20, r4 = 32, l1 = 99, l2 = 78, l3 = 70, vel = 4, rs = 2, rd = 32), // 5.15
                op(lvl = 74, coarse = 1, fine = 37, det = 0, r1 = 34, r2 = 28, r3 = 24, r4 = 34, l1 = 99, l2 = 84, l3 = 78, vel = 3, rs = 2, rd = 30)
            ),
            chorus = 0.45f,
            warmToneHz = 7800f,
            masterGain = 0.84f
        ),

        // 18. Deep House FM Pluck — Alg 2 (short punchy club pluck + high Vel Sens)
        makePreset(
            id = "dx_deep_house_pluck",
            name = "Deep House FM Pluck",
            primaryCategory = AuraDxPresetCategory.MODERN_TIKTOK,
            extraTags = setOf(AuraDxPresetCategory.KEYS, AuraDxPresetCategory.BASS),
            description = "Короткий пробивной клубный Deep House FM-плак с выразительной динамикой от Velocity",
            alg1Based = 2,
            feedback = 4,
            ops = listOf(
                op(lvl = 98, coarse = 1, det = 1, r1 = 99, r2 = 64, r3 = 48, r4 = 68, l1 = 99, l2 = 54, l3 = 0, vel = 4, rs = 3, rd = 12),
                op(lvl = 84, coarse = 2, det = 0, r1 = 99, r2 = 82, r3 = 68, r4 = 78, l1 = 99, l2 = 26, l3 = 0, vel = 6, rs = 4, rd = 24),
                op(lvl = 92, coarse = 1, det = -2, r1 = 99, r2 = 62, r3 = 46, r4 = 66, l1 = 99, l2 = 52, l3 = 0, vel = 4, rs = 3, rd = 14),
                op(lvl = 80, coarse = 1, det = 1, r1 = 99, r2 = 78, r3 = 64, r4 = 76, l1 = 99, l2 = 34, l3 = 0, vel = 6, rs = 3, rd = 24),
                op(lvl = 72, coarse = 3, det = 0, r1 = 99, r2 = 86, r3 = 74, r4 = 82, l1 = 99, l2 = 18, l3 = 0, vel = 6, rs = 4, rd = 28),
                op(lvl = 60, coarse = 4, det = 0, r1 = 99, r2 = 90, r3 = 80, r4 = 86, l1 = 99, l2 = 12, l3 = 0, vel = 5, rs = 4, rd = 32)
            ),
            chorus = 0.24f,
            warmToneHz = 11500f,
            masterGain = 0.88f
        ),

        // 19. Hopecore Music Box — Alg 5 (pure delicate upper bell 1.0 <- 5.0 & 2.0 + Chorus 35%)
        makePreset(
            id = "dx_hopecore_musicbox",
            name = "Hopecore Music Box",
            primaryCategory = AuraDxPresetCategory.MODERN_TIKTOK,
            extraTags = setOf(AuraDxPresetCategory.BELLS_PADS),
            description = "Трогательная хрупкая музыкальная шкатулка для эмоциональных эдитов: чистейший верх ×5.0 / ×2.0 и нежный хвост",
            alg1Based = 5,
            feedback = 1,
            transpose = 36,
            ops = listOf(
                op(lvl = 96, coarse = 1, det = 1, r1 = 99, r2 = 44, r3 = 30, r4 = 46, l1 = 99, l2 = 62, l3 = 0, vel = 4, rs = 4, rd = 16),
                op(lvl = 74, coarse = 5, det = 0, r1 = 99, r2 = 76, r3 = 60, r4 = 68, l1 = 99, l2 = 24, l3 = 0, vel = 5, rs = 5, rd = 32),
                op(lvl = 88, coarse = 2, det = -1, r1 = 99, r2 = 50, r3 = 36, r4 = 50, l1 = 99, l2 = 52, l3 = 0, vel = 4, rs = 4, rd = 20),
                op(lvl = 66, coarse = 5, det = 1, r1 = 99, r2 = 82, r3 = 66, r4 = 74, l1 = 99, l2 = 18, l3 = 0, vel = 5, rs = 5, rd = 34),
                op(lvl = 78, coarse = 1, det = 0, r1 = 99, r2 = 38, r3 = 26, r4 = 42, l1 = 99, l2 = 66, l3 = 0, vel = 3, rs = 4, rd = 16),
                op(lvl = 62, coarse = 9, det = 0, r1 = 99, r2 = 88, r3 = 76, r4 = 80, l1 = 99, l2 = 12, l3 = 0, vel = 6, rs = 5, rd = 36)
            ),
            chorus = 0.35f,
            warmToneHz = 14000f,
            masterGain = 0.86f
        ),

        // 20. Noir Jazz Vibraphone — Alg 5 (soft felt mallet 3.0->1.0 + 5.2 Hz motor LFO AMD tremolo!)
        makePreset(
            id = "dx_noir_vibraphone",
            name = "Noir Jazz Vibraphone",
            primaryCategory = AuraDxPresetCategory.NOIR_JAZZ,
            extraTags = setOf(AuraDxPresetCategory.BELLS_PADS, AuraDxPresetCategory.CLASSIC),
            description = "Тёплый джазовый вибрафон с мягким ударом войлочной палочки (×3.0 → ×1.0) и моторным LFO-тремоло 5.2 Гц",
            alg1Based = 5,
            feedback = 1,
            lfoSpeed = 48, // ~5.2 Hz vibraphone motor speed
            lfoDelay = 12,
            lfoAmd = 54,
            lfoWave = 4,   // Sine
            ops = listOf(
                op(lvl = 98, coarse = 1, det = 1, r1 = 96, r2 = 32, r3 = 22, r4 = 44, l1 = 99, l2 = 76, l3 = 0, vel = 3, ams = 3, rs = 3, rd = 14),
                op(lvl = 70, coarse = 3, det = 0, r1 = 98, r2 = 80, r3 = 66, r4 = 74, l1 = 99, l2 = 22, l3 = 0, vel = 5, rs = 4, rd = 28),
                op(lvl = 92, coarse = 1, det = -1, r1 = 96, r2 = 30, r3 = 20, r4 = 42, l1 = 99, l2 = 74, l3 = 0, vel = 3, ams = 3, rs = 3, rd = 14),
                op(lvl = 64, coarse = 4, det = 0, r1 = 97, r2 = 74, r3 = 58, r4 = 70, l1 = 99, l2 = 28, l3 = 0, vel = 5, rs = 4, rd = 30),
                op(lvl = 74, coarse = 4, det = 0, r1 = 99, r2 = 66, r3 = 50, r4 = 64, l1 = 99, l2 = 34, l3 = 0, vel = 5, ams = 1, rs = 4, rd = 26),
                op(lvl = 58, coarse = 3, det = 0, r1 = 99, r2 = 86, r3 = 74, r4 = 80, l1 = 99, l2 = 16, l3 = 0, vel = 6, rs = 4, rd = 32)
            ),
            chorus = 0.24f,
            warmToneHz = 8200f,
            masterGain = 0.90f
        )
    )

    val allPresets: List<AuraPluginPreset> = entries.map { it.preset }

    private val byId: Map<String, AuraDxPresetEntry> = entries.associateBy { it.preset.id }

    fun entryOf(presetId: String?): AuraDxPresetEntry? = if (presetId == null) null else byId[presetId]

    fun defaultPreset(): AuraPluginPreset = entries.first().preset
}
