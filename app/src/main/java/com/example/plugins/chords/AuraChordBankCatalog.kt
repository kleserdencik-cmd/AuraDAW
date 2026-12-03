package com.example.plugins.chords

/**
 * 20 handcrafted musical chord banks (8–12 chords each) across 4 categories
 * (Cthulhu + Scaler 3 spirit) + 12 Arpeggiator "Motion" presets.
 */
object AuraChordBankCatalog {

    private fun pad(
        id: String,
        rootPc: Int,
        quality: String,
        intervals: List<Int>,
        bassPc: Int? = null
    ): ChordPadSpec = ChordPadSpec(
        id = id,
        label = ChordPadSpec.buildChordSymbol(rootPc, quality, bassPc),
        rootPitchClass = ((rootPc % 12) + 12) % 12,
        intervals = intervals,
        bassPitchClass = bassPc?.let { ((it % 12) + 12) % 12 },
        qualityTag = quality
    )

    // Common interval recipes
    private val MAJ = listOf(0, 4, 7)
    private val MIN = listOf(0, 3, 7)
    private val MAJ7 = listOf(0, 4, 7, 11)
    private val MIN7 = listOf(0, 3, 7, 10)
    private val DOM7 = listOf(0, 4, 7, 10)
    private val MIN9 = listOf(0, 3, 7, 10, 14)
    private val MAJ9 = listOf(0, 4, 7, 11, 14)
    private val MIN11 = listOf(0, 3, 7, 10, 14, 17)
    private val DOM9 = listOf(0, 4, 7, 10, 14)
    private val DOM13 = listOf(0, 4, 10, 14, 21)
    private val DOM7ALT = listOf(0, 4, 8, 10, 15)
    private val DOM7S9 = listOf(0, 4, 7, 10, 15)
    private val DOM7B9 = listOf(0, 4, 7, 10, 13)
    private val M7B5 = listOf(0, 3, 6, 10)
    private val DIM7 = listOf(0, 3, 6, 9)
    private val MMAJ7 = listOf(0, 3, 7, 11)
    private val MAJ7S11 = listOf(0, 4, 7, 11, 18)
    private val SUS2 = listOf(0, 2, 7)
    private val SUS4 = listOf(0, 5, 7)
    private val DOM7SUS4 = listOf(0, 5, 7, 10)
    private val ADD9 = listOf(0, 4, 7, 14)
    private val MADD9 = listOf(0, 3, 7, 14)
    private val MIN6 = listOf(0, 3, 7, 9)
    private val MAJ69 = listOf(0, 4, 7, 9, 14)
    private val AUG = listOf(0, 4, 8)
    private val POWER5 = listOf(0, 7, 12)

    val ALL_BANKS: List<ChordBankDefinition> = listOf(
        // ==================== 1. НУАР И КИНО (5) ====================
        ChordBankDefinition(
            id = "rainy_alley_noir",
            name = "Rainy Alley Noir",
            category = ChordBankCategory.NOIR_CINEMA,
            defaultRoot = 0, // C minor
            defaultScaleId = "harmonic_minor",
            chords = listOf(
                pad("na1", 0, "m9", MIN9),
                pad("na2", 8, "maj7#11", MAJ7S11),
                pad("na3", 5, "m9", MIN9),
                pad("na4", 7, "7alt", DOM7ALT),
                pad("na5", 2, "m7b5", M7B5),
                pad("na6", 0, "m(maj7)", MMAJ7),
                pad("na7", 3, "maj9", MAJ9),
                pad("na8", 11, "dim7", DIM7),
                pad("na9", 5, "m6", MIN6),
                pad("na10", 1, "maj7#11", MAJ7S11),
                pad("na11", 7, "7b9", DOM7B9),
                pad("na12", 0, "m11", MIN11)
            )
        ),
        ChordBankDefinition(
            id = "hitchcock_suspense",
            name = "Hitchcock Suspense",
            category = ChordBankCategory.NOIR_CINEMA,
            defaultRoot = 0,
            defaultScaleId = "diminished_hw",
            chords = listOf(
                pad("hc1", 0, "m(maj7)", MMAJ7),
                pad("hc2", 2, "m7b5", M7B5),
                pad("hc3", 6, "dim7", DIM7),
                pad("hc4", 7, "7b9", DOM7B9),
                pad("hc5", 8, "m(maj7)", MMAJ7),
                pad("hc6", 11, "dim7", DIM7),
                pad("hc7", 4, "aug", AUG),
                pad("hc8", 1, "m7b5", M7B5),
                pad("hc9", 9, "dim7", DIM7),
                pad("hc10", 0, "m6", MIN6)
            )
        ),
        ChordBankDefinition(
            id = "twin_peaks_dream",
            name = "Twin Peaks Dream",
            category = ChordBankCategory.NOIR_CINEMA,
            defaultRoot = 5, // F major dreamy noir
            defaultScaleId = "major",
            chords = listOf(
                pad("tp1", 5, "maj7", MAJ7),
                pad("tp2", 2, "m9", MIN9),
                pad("tp3", 10, "maj7", MAJ7),
                pad("tp4", 0, "add9", ADD9),
                pad("tp5", 10, "m6", MIN6),
                pad("tp6", 9, "m7", MIN7),
                pad("tp7", 7, "m9", MIN9),
                pad("tp8", 1, "maj7", MAJ7),
                pad("tp9", 5, "6/9", MAJ69),
                pad("tp10", 0, "7sus4", DOM7SUS4)
            )
        ),
        ChordBankDefinition(
            id = "blade_runner_brass",
            name = "Blade Runner Dark Brass",
            category = ChordBankCategory.NOIR_CINEMA,
            defaultRoot = 9, // A minor
            defaultScaleId = "natural_minor",
            chords = listOf(
                pad("br1", 9, "m(add9)", MADD9),
                pad("br2", 5, "maj7#11", MAJ7S11),
                pad("br3", 7, "sus2", SUS2),
                pad("br4", 4, "m7", MIN7),
                pad("br5", 2, "m9", MIN9),
                pad("br6", 0, "maj7", MAJ7, bassPc = 4),
                pad("br7", 10, "maj7#11", MAJ7S11),
                pad("br8", 4, "7sus4", DOM7SUS4),
                pad("br9", 9, "m11", MIN11),
                pad("br10", 5, "maj9", MAJ9)
            )
        ),
        ChordBankDefinition(
            id = "hans_zimmer_epic",
            name = "Hans Zimmer Epic Minor",
            category = ChordBankCategory.NOIR_CINEMA,
            defaultRoot = 2, // D minor
            defaultScaleId = "natural_minor",
            chords = listOf(
                pad("hz1", 2, "m", MIN),
                pad("hz2", 10, "maj", MAJ),
                pad("hz3", 5, "add9", ADD9),
                pad("hz4", 0, "sus2", SUS2),
                pad("hz5", 7, "m(add9)", MADD9),
                pad("hz6", 9, "sus4", SUS4),
                pad("hz7", 9, "maj", MAJ),
                pad("hz8", 10, "maj7", MAJ7),
                pad("hz9", 2, "m(add9)", MADD9),
                pad("hz10", 0, "maj", MAJ, bassPc = 4)
            )
        ),

        // ==================== 2. ДЖАЗ И НЕО-СОУЛ (5) ====================
        ChordBankDefinition(
            id = "midnight_jazz_251",
            name = "Midnight Jazz ii–V–I",
            category = ChordBankCategory.JAZZ_NEOSOUL,
            defaultRoot = 0, // C major
            defaultScaleId = "major",
            chords = listOf(
                pad("jz1", 2, "m9", MIN9),
                pad("jz2", 7, "13", DOM13),
                pad("jz3", 0, "maj9", MAJ9),
                pad("jz4", 9, "7alt", DOM7ALT),
                pad("jz5", 5, "m9", MIN9),
                pad("jz6", 10, "13", DOM13),
                pad("jz7", 4, "m7", MIN7),
                pad("jz8", 3, "dim7", DIM7),
                pad("jz9", 1, "13", DOM13),
                pad("jz10", 0, "6/9", MAJ69),
                pad("jz11", 11, "m7b5", M7B5),
                pad("jz12", 4, "7#9", DOM7S9)
            )
        ),
        ChordBankDefinition(
            id = "tokyo_city_pop",
            name = "Tokyo City Pop",
            category = ChordBankCategory.JAZZ_NEOSOUL,
            defaultRoot = 0,
            defaultScaleId = "major",
            chords = listOf(
                pad("cp1", 5, "maj7", MAJ7),
                pad("cp2", 4, "7#9", DOM7S9),
                pad("cp3", 9, "m9", MIN9),
                pad("cp4", 7, "m7", MIN7),
                pad("cp5", 0, "13", DOM13),
                pad("cp6", 2, "m9", MIN9),
                pad("cp7", 7, "9", DOM9),
                pad("cp8", 4, "m7", MIN7),
                pad("cp9", 8, "maj7", MAJ7),
                pad("cp10", 10, "9", DOM9),
                pad("cp11", 0, "maj9", MAJ9),
                pad("cp12", 6, "m7b5", M7B5)
            )
        ),
        ChordBankDefinition(
            id = "neo_soul_butter",
            name = "Neo-Soul Butter",
            category = ChordBankCategory.JAZZ_NEOSOUL,
            defaultRoot = 5, // F minor / Ab major neo-soul
            defaultScaleId = "dorian",
            chords = listOf(
                pad("ns1", 5, "m11", MIN11),
                pad("ns2", 10, "13", DOM13),
                pad("ns3", 3, "maj9", MAJ9),
                pad("ns4", 8, "maj9", MAJ9),
                pad("ns5", 0, "m11", MIN11),
                pad("ns6", 7, "m9", MIN9),
                pad("ns7", 1, "maj7#11", MAJ7S11),
                pad("ns8", 0, "7alt", DOM7ALT),
                pad("ns9", 2, "m9", MIN9),
                pad("ns10", 10, "m11", MIN11)
            )
        ),
        ChordBankDefinition(
            id = "smoky_blues_jazz",
            name = "Smoky Blues Jazz",
            category = ChordBankCategory.JAZZ_NEOSOUL,
            defaultRoot = 10, // Bb jazz blues
            defaultScaleId = "minor_blues",
            chords = listOf(
                pad("sb1", 10, "13", DOM13),
                pad("sb2", 3, "9", DOM9),
                pad("sb3", 4, "dim7", DIM7),
                pad("sb4", 5, "m9", MIN9),
                pad("sb5", 7, "7#9", DOM7S9),
                pad("sb6", 0, "m9", MIN9),
                pad("sb7", 5, "13", DOM13),
                pad("sb8", 2, "m7", MIN7),
                pad("sb9", 1, "9", DOM9),
                pad("sb10", 5, "7alt", DOM7ALT)
            )
        ),
        ChordBankDefinition(
            id = "bossa_nova_night",
            name = "Bossa Nova Night",
            category = ChordBankCategory.JAZZ_NEOSOUL,
            defaultRoot = 5, // F major bossa
            defaultScaleId = "major",
            chords = listOf(
                pad("bn1", 5, "maj7", MAJ7),
                pad("bn2", 7, "13", DOM13),
                pad("bn3", 7, "m7", MIN7),
                pad("bn4", 6, "7#11", listOf(0, 4, 10, 18)),
                pad("bn5", 5, "6/9", MAJ69),
                pad("bn6", 6, "maj7", MAJ7),
                pad("bn7", 11, "9", DOM9),
                pad("bn8", 9, "m7", MIN7),
                pad("bn9", 2, "7b9", DOM7B9),
                pad("bn10", 0, "13", DOM13)
            )
        ),

        // ==================== 3. КЛАССИКА И МЕЛОДИЯ (4) ====================
        ChordBankDefinition(
            id = "bach_chorale_1",
            name = "Bach Chorale I",
            category = ChordBankCategory.CLASSICAL_MELODY,
            defaultRoot = 0, // C major chorale (Cthulhu tribute!)
            defaultScaleId = "major",
            chords = listOf(
                pad("bc1", 0, "", MAJ),
                pad("bc2", 7, "", MAJ, bassPc = 11),
                pad("bc3", 9, "m", MIN),
                pad("bc4", 4, "m", MIN, bassPc = 7),
                pad("bc5", 5, "", MAJ),
                pad("bc6", 0, "", MAJ, bassPc = 4),
                pad("bc7", 2, "m7", MIN7, bassPc = 5),
                pad("bc8", 7, "7", DOM7),
                pad("bc9", 2, "7", DOM7, bassPc = 6),
                pad("bc10", 11, "dim7", DIM7),
                pad("bc11", 5, "m6", MIN6),
                pad("bc12", 0, "sus4", SUS4)
            )
        ),
        ChordBankDefinition(
            id = "emotional_piano_ballad",
            name = "Emotional Piano Ballad",
            category = ChordBankCategory.CLASSICAL_MELODY,
            defaultRoot = 9, // A minor / C major
            defaultScaleId = "natural_minor",
            chords = listOf(
                pad("ep1", 9, "m(add9)", MADD9),
                pad("ep2", 5, "maj7", MAJ7),
                pad("ep3", 0, "add9", ADD9),
                pad("ep4", 7, "sus4", SUS4),
                pad("ep5", 7, "", MAJ, bassPc = 11),
                pad("ep6", 2, "m9", MIN9),
                pad("ep7", 4, "m7", MIN7),
                pad("ep8", 5, "add9", ADD9),
                pad("ep9", 0, "maj7", MAJ7, bassPc = 4),
                pad("ep10", 4, "7", DOM7)
            )
        ),
        ChordBankDefinition(
            id = "studio_ghibli_lydian",
            name = "Studio Ghibli Lydian",
            category = ChordBankCategory.CLASSICAL_MELODY,
            defaultRoot = 5, // F Lydian
            defaultScaleId = "lydian",
            chords = listOf(
                pad("gh1", 5, "maj9", MAJ9),
                pad("gh2", 7, "add9", ADD9, bassPc = 5),
                pad("gh3", 4, "m7", MIN7),
                pad("gh4", 9, "m9", MIN9),
                pad("gh5", 2, "m9", MIN9),
                pad("gh6", 7, "9", DOM9),
                pad("gh7", 0, "maj9", MAJ9),
                pad("gh8", 11, "m7b5", M7B5),
                pad("gh9", 4, "7", DOM7),
                pad("gh10", 5, "maj7#11", MAJ7S11)
            )
        ),
        ChordBankDefinition(
            id = "acoustic_indie_pop",
            name = "Acoustic Indie Pop",
            category = ChordBankCategory.CLASSICAL_MELODY,
            defaultRoot = 7, // G major
            defaultScaleId = "major",
            chords = listOf(
                pad("ip1", 7, "add9", ADD9),
                pad("ip2", 4, "m7", MIN7),
                pad("ip3", 0, "maj9", MAJ9),
                pad("ip4", 2, "sus4", SUS4),
                pad("ip5", 9, "m7", MIN7),
                pad("ip6", 11, "m7", MIN7),
                pad("ip7", 0, "add9", ADD9),
                pad("ip8", 2, "add9", ADD9, bassPc = 6)
            )
        ),

        // ==================== 4. СОВРЕМЕННЫЕ / TIKTOK 2026 (6) ====================
        ChordBankDefinition(
            id = "pluggnb_cloud",
            name = "PluggnB Cloud Chords",
            category = ChordBankCategory.MODERN_TRENDS,
            defaultRoot = 1, // C# major / Bb minor
            defaultScaleId = "major",
            chords = listOf(
                pad("pg1", 6, "maj9", MAJ9),
                pad("pg2", 5, "m9", MIN9),
                pad("pg3", 3, "m11", MIN11),
                pad("pg4", 1, "maj9", MAJ9),
                pad("pg5", 10, "m9", MIN9),
                pad("pg6", 8, "13", DOM13),
                pad("pg7", 6, "maj7#11", MAJ7S11),
                pad("pg8", 5, "7#9", DOM7S9),
                pad("pg9", 10, "m11", MIN11),
                pad("pg10", 8, "7sus4", DOM7SUS4)
            )
        ),
        ChordBankDefinition(
            id = "fred_again_house",
            name = "Fred Again Emotional House",
            category = ChordBankCategory.MODERN_TRENDS,
            defaultRoot = 0,
            defaultScaleId = "major",
            chords = listOf(
                pad("fa1", 9, "m9", MIN9),
                pad("fa2", 5, "maj9", MAJ9),
                pad("fa3", 0, "add9", ADD9),
                pad("fa4", 7, "add9", ADD9, bassPc = 11),
                pad("fa5", 2, "m11", MIN11),
                pad("fa6", 4, "m7", MIN7),
                pad("fa7", 5, "6/9", MAJ69),
                pad("fa8", 7, "7sus4", DOM7SUS4)
            )
        ),
        ChordBankDefinition(
            id = "uk_garage_2step",
            name = "UK Garage 2-Step",
            category = ChordBankCategory.MODERN_TRENDS,
            defaultRoot = 5, // F minor
            defaultScaleId = "natural_minor",
            chords = listOf(
                pad("uk1", 5, "m9", MIN9),
                pad("uk2", 3, "m9", MIN9),
                pad("uk3", 1, "maj9", MAJ9),
                pad("uk4", 0, "m11", MIN11),
                pad("uk5", 8, "maj9", MAJ9),
                pad("uk6", 10, "m9", MIN9),
                pad("uk7", 7, "m7", MIN7),
                pad("uk8", 0, "7sus4", DOM7SUS4)
            )
        ),
        ChordBankDefinition(
            id = "synthwave_80s_night",
            name = "Synthwave 80s Night",
            category = ChordBankCategory.MODERN_TRENDS,
            defaultRoot = 9, // A minor
            defaultScaleId = "natural_minor",
            chords = listOf(
                pad("sw1", 9, "m7", MIN7),
                pad("sw2", 5, "maj7", MAJ7),
                pad("sw3", 0, "add9", ADD9),
                pad("sw4", 7, "sus2", SUS2),
                pad("sw5", 2, "m7", MIN7),
                pad("sw6", 4, "m7", MIN7),
                pad("sw7", 5, "add9", ADD9),
                pad("sw8", 7, "", MAJ)
            )
        ),
        ChordBankDefinition(
            id = "dark_trap_opium",
            name = "Dark Trap / Opium",
            category = ChordBankCategory.MODERN_TRENDS,
            defaultRoot = 1, // C# minor phrygian
            defaultScaleId = "phrygian",
            chords = listOf(
                pad("op1", 1, "m", MIN),
                pad("op2", 2, "maj7", MAJ7),
                pad("op3", 9, "maj7", MAJ7),
                pad("op4", 8, "5", POWER5),
                pad("op5", 6, "m(add9)", MADD9),
                pad("op6", 1, "m(maj7)", MMAJ7),
                pad("op7", 11, "m", MIN),
                pad("op8", 8, "sus4", SUS4)
            )
        ),
        ChordBankDefinition(
            id = "lofi_chill_study",
            name = "Lo-Fi Chill Study",
            category = ChordBankCategory.MODERN_TRENDS,
            defaultRoot = 2, // D minor / F major
            defaultScaleId = "dorian",
            chords = listOf(
                pad("lf1", 2, "m9", MIN9),
                pad("lf2", 7, "13", DOM13),
                pad("lf3", 5, "maj9", MAJ9),
                pad("lf4", 10, "maj7", MAJ7),
                pad("lf5", 4, "m7b5", M7B5),
                pad("lf6", 9, "7#9", DOM7S9),
                pad("lf7", 0, "maj9", MAJ9),
                pad("lf8", 7, "m9", MIN9),
                pad("lf9", 9, "m7", MIN7),
                pad("lf10", 5, "6/9", MAJ69)
            )
        )
    )

    private val byId = ALL_BANKS.associateBy { it.id }

    fun findById(id: String): ChordBankDefinition = byId[id] ?: ALL_BANKS.first()

    fun byCategory(category: ChordBankCategory): List<ChordBankDefinition> =
        ALL_BANKS.filter { it.category == category }
}

/**
 * 12 curated Arpeggiator Rhythm Patterns ("Motions") for AuraArpEngine.
 */
object AuraArpMotionCatalog {

    private fun s(
        on: Boolean = true,
        sel: ArpNoteSelector = ArpNoteSelector.N1,
        oct: Int = 0,
        tie: Boolean = false,
        vel: Int = 100
    ) = ArpStepSpec(on, sel, oct, tie, vel)

    private fun padTo16(list: List<ArpStepSpec>): List<ArpStepSpec> =
        List(16) { idx -> list[idx % list.size] }

    val ALL_MOTIONS: List<ArpMotionPreset> = listOf(
        // 1. Classic Up 1/16
        ArpMotionPreset(
            id = "classic_up_16",
            name = "Classic Up 1/16",
            length = 8,
            rate = ArpGridRate.Q_1_16,
            swing = 0f,
            gate = 0.72f,
            steps = padTo16(
                listOf(
                    s(true, ArpNoteSelector.N1, 0, false, 112),
                    s(true, ArpNoteSelector.N2, 0, false, 94),
                    s(true, ArpNoteSelector.N3, 0, false, 102),
                    s(true, ArpNoteSelector.N4, 0, false, 92),
                    s(true, ArpNoteSelector.N1, 1, false, 108),
                    s(true, ArpNoteSelector.N2, 1, false, 92),
                    s(true, ArpNoteSelector.N3, 1, false, 98),
                    s(true, ArpNoteSelector.N4, 1, false, 88)
                )
            )
        ),
        // 2. Up-Down Flow
        ArpMotionPreset(
            id = "up_down_flow",
            name = "Up-Down Flow",
            length = 8,
            rate = ArpGridRate.Q_1_16,
            swing = 0.08f,
            gate = 0.80f,
            steps = padTo16(
                listOf(
                    s(true, ArpNoteSelector.N1, 0, false, 110),
                    s(true, ArpNoteSelector.N2, 0, false, 92),
                    s(true, ArpNoteSelector.N3, 0, false, 100),
                    s(true, ArpNoteSelector.N4, 0, false, 106),
                    s(true, ArpNoteSelector.N1, 1, false, 112),
                    s(true, ArpNoteSelector.N4, 0, false, 96),
                    s(true, ArpNoteSelector.N3, 0, false, 92),
                    s(true, ArpNoteSelector.N2, 0, false, 86)
                )
            )
        ),
        // 3. Noir Piano Broken Chords
        ArpMotionPreset(
            id = "noir_piano_broken",
            name = "Noir Piano Broken Chords",
            length = 8,
            rate = ArpGridRate.Q_1_8,
            swing = 0.14f,
            gate = 0.92f,
            steps = padTo16(
                listOf(
                    s(true, ArpNoteSelector.N1, -1, false, 104),
                    s(true, ArpNoteSelector.N2, 0, false, 82),
                    s(true, ArpNoteSelector.N3, 0, false, 88),
                    s(true, ArpNoteSelector.N4, 0, true, 84),
                    s(true, ArpNoteSelector.N5, 0, false, 96),
                    s(false, ArpNoteSelector.N3, 0, false, 70),
                    s(true, ArpNoteSelector.N3, 0, false, 80),
                    s(true, ArpNoteSelector.N2, 0, false, 76)
                )
            )
        ),
        // 4. Jazz Syncopated Comping
        ArpMotionPreset(
            id = "jazz_syncopated_comp",
            name = "Jazz Syncopated Comping",
            length = 16,
            rate = ArpGridRate.Q_1_16,
            swing = 0.36f,
            gate = 0.62f,
            steps = listOf(
                s(true, ArpNoteSelector.ALL, 0, false, 106),
                s(false), s(false),
                s(true, ArpNoteSelector.ALL, 0, true, 92),
                s(true, ArpNoteSelector.ALL, 0, true, 88),
                s(false),
                s(true, ArpNoteSelector.N1, -1, false, 95),
                s(false),
                s(false),
                s(true, ArpNoteSelector.ALL, 0, false, 102),
                s(false), s(false),
                s(true, ArpNoteSelector.N4, 0, false, 84),
                s(false),
                s(true, ArpNoteSelector.ALL, 0, false, 90),
                s(false)
            )
        ),
        // 5. Acoustic Guitar Strum
        ArpMotionPreset(
            id = "acoustic_guitar_strum",
            name = "Acoustic Guitar Strum",
            length = 8,
            rate = ArpGridRate.Q_1_8,
            swing = 0.10f,
            gate = 0.85f,
            steps = padTo16(
                listOf(
                    s(true, ArpNoteSelector.ALL, 0, false, 112),
                    s(false),
                    s(true, ArpNoteSelector.ALL, 0, false, 96),
                    s(true, ArpNoteSelector.N3, 0, false, 80),
                    s(false),
                    s(true, ArpNoteSelector.ALL, 0, false, 92),
                    s(true, ArpNoteSelector.ALL, 0, false, 102),
                    s(true, ArpNoteSelector.N2, 0, false, 78)
                )
            )
        ),
        // 6. Stranger Things 1/8 Pulse
        ArpMotionPreset(
            id = "stranger_things_pulse",
            name = "Stranger Things 1/8 Pulse",
            length = 8,
            rate = ArpGridRate.Q_1_8,
            swing = 0f,
            gate = 0.78f,
            steps = padTo16(
                listOf(
                    s(true, ArpNoteSelector.N1, 0, false, 114),
                    s(true, ArpNoteSelector.N2, 0, false, 98),
                    s(true, ArpNoteSelector.N3, 0, false, 104),
                    s(true, ArpNoteSelector.N4, 0, false, 108),
                    s(true, ArpNoteSelector.N1, 1, false, 114),
                    s(true, ArpNoteSelector.N4, 0, false, 100),
                    s(true, ArpNoteSelector.N3, 0, false, 96),
                    s(true, ArpNoteSelector.N2, 0, false, 94)
                )
            )
        ),
        // 7. Trance Gate Chords
        ArpMotionPreset(
            id = "trance_gate_chords",
            name = "Trance Gate Chords",
            length = 16,
            rate = ArpGridRate.Q_1_16,
            swing = 0f,
            gate = 0.58f,
            steps = listOf(
                s(true, ArpNoteSelector.ALL, 0, false, 118),
                s(false),
                s(true, ArpNoteSelector.ALL, 0, false, 94),
                s(true, ArpNoteSelector.ALL, 0, false, 106),
                s(false),
                s(true, ArpNoteSelector.ALL, 0, false, 98),
                s(true, ArpNoteSelector.ALL, 0, false, 114),
                s(false),
                s(true, ArpNoteSelector.ALL, 0, false, 112),
                s(false),
                s(true, ArpNoteSelector.ALL, 0, false, 92),
                s(true, ArpNoteSelector.ALL, 0, false, 108),
                s(false),
                s(true, ArpNoteSelector.ALL, 0, false, 100),
                s(true, ArpNoteSelector.ALL, 0, false, 116),
                s(true, ArpNoteSelector.ALL, 0, false, 88)
            )
        ),
        // 8. UK Garage 2-Step Bounce
        ArpMotionPreset(
            id = "ukg_2step_bounce",
            name = "UK Garage 2-Step Bounce",
            length = 16,
            rate = ArpGridRate.Q_1_16,
            swing = 0.42f,
            gate = 0.54f,
            steps = listOf(
                s(true, ArpNoteSelector.ALL, 0, false, 114),
                s(false), s(false),
                s(true, ArpNoteSelector.ALL, 0, false, 104),
                s(false), s(false),
                s(true, ArpNoteSelector.ALL, 0, false, 96),
                s(false), s(false),
                s(true, ArpNoteSelector.N1, 0, false, 90),
                s(true, ArpNoteSelector.ALL, 0, false, 110),
                s(false), s(false),
                s(true, ArpNoteSelector.ALL, 0, false, 98),
                s(false),
                s(true, ArpNoteSelector.N3, 0, false, 88)
            )
        ),
        // 9. PluggnB Sparkling Arp
        ArpMotionPreset(
            id = "pluggnb_sparkling",
            name = "PluggnB Sparkling Arp",
            length = 12,
            rate = ArpGridRate.Q_1_16,
            swing = 0.12f,
            gate = 0.88f,
            steps = padTo16(
                listOf(
                    s(true, ArpNoteSelector.N1, 0, false, 98),
                    s(true, ArpNoteSelector.N3, 0, false, 90),
                    s(true, ArpNoteSelector.N4, 0, false, 102),
                    s(true, ArpNoteSelector.N2, 1, false, 96),
                    s(true, ArpNoteSelector.N5, 0, false, 108),
                    s(false),
                    s(true, ArpNoteSelector.N4, 1, false, 100),
                    s(true, ArpNoteSelector.N3, 1, false, 88),
                    s(true, ArpNoteSelector.N2, 0, false, 92),
                    s(true, ArpNoteSelector.N4, 0, false, 96),
                    s(true, ArpNoteSelector.N1, 1, false, 104),
                    s(false)
                )
            )
        ),
        // 10. Lo-Fi Lazy Swell
        ArpMotionPreset(
            id = "lofi_lazy_swell",
            name = "Lo-Fi Lazy Swell",
            length = 8,
            rate = ArpGridRate.Q_1_8,
            swing = 0.28f,
            gate = 0.96f,
            steps = padTo16(
                listOf(
                    s(true, ArpNoteSelector.N1, 0, false, 86),
                    s(true, ArpNoteSelector.N2, 0, true, 82),
                    s(true, ArpNoteSelector.N3, 0, true, 88),
                    s(true, ArpNoteSelector.N4, 0, true, 90),
                    s(false),
                    s(true, ArpNoteSelector.N3, 0, false, 78),
                    s(true, ArpNoteSelector.N2, 0, false, 74),
                    s(false)
                )
            )
        ),
        // 11. Hypnotic Techno 1/16
        ArpMotionPreset(
            id = "hypnotic_techno_16",
            name = "Hypnotic Techno 1/16",
            length = 6,
            rate = ArpGridRate.Q_1_16,
            swing = 0.06f,
            gate = 0.48f,
            steps = padTo16(
                listOf(
                    s(true, ArpNoteSelector.N1, -1, false, 118),
                    s(true, ArpNoteSelector.N1, 0, false, 84),
                    s(true, ArpNoteSelector.N3, 0, false, 104),
                    s(true, ArpNoteSelector.N2, 0, false, 86),
                    s(true, ArpNoteSelector.N1, 0, false, 110),
                    s(true, ArpNoteSelector.N4, 0, false, 96)
                )
            )
        ),
        // 12. Generative Random
        ArpMotionPreset(
            id = "generative_random",
            name = "Generative Random",
            length = 16,
            rate = ArpGridRate.Q_1_16,
            swing = 0.16f,
            gate = 0.68f,
            steps = listOf(
                s(true, ArpNoteSelector.N1, 0, false, 108),
                s(true, ArpNoteSelector.RND, 0, false, 88),
                s(false),
                s(true, ArpNoteSelector.RND, 1, false, 96),
                s(true, ArpNoteSelector.RND, 0, false, 92),
                s(true, ArpNoteSelector.RND, 0, false, 84),
                s(false),
                s(true, ArpNoteSelector.RND, 1, false, 102),
                s(true, ArpNoteSelector.N2, 0, false, 94),
                s(true, ArpNoteSelector.RND, 0, false, 86),
                s(true, ArpNoteSelector.RND, -1, false, 98),
                s(false),
                s(true, ArpNoteSelector.RND, 0, false, 90),
                s(true, ArpNoteSelector.RND, 1, false, 104),
                s(false),
                s(true, ArpNoteSelector.RND, 0, false, 82)
            )
        )
    )

    private val byId = ALL_MOTIONS.associateBy { it.id }

    fun findById(id: String): ArpMotionPreset = byId[id] ?: ALL_MOTIONS.first()

    fun defaultSteps(): List<ArpStepSpec> = ALL_MOTIONS.first().steps
}
