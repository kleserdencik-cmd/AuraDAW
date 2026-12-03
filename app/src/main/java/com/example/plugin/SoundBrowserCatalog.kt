package com.example.plugin

import com.example.plugins.AuraPluginIds
import com.example.plugins.PluginParamsJson

data class LoopNoteSeed(
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Int
)

enum class BrowserLoopKind(val label: String) {
    MIDI("MIDI"),
    PATTERN("Pattern"),
    DRUMS("Drums")
}

data class BrowserLoopItem(
    val id: String,
    val name: String,
    val kind: BrowserLoopKind,
    val instrumentPluginId: String,
    val instrumentParamsJson: String = "{}",
    val genre: String,
    val bpm: Int,
    val keyLabel: String,
    val lengthBeats: Double,
    val chords: List<String> = emptyList(),
    val descriptors: Set<String> = emptySet(),
    val soundPackId: String = "pack_essentials",
    val notes: List<LoopNoteSeed>
)

data class BrowserOneShotItem(
    val id: String,
    val name: String,
    val category: String,
    val instrumentPluginId: String,
    val pitch: Int,
    val descriptors: Set<String>,
    val soundPackId: String = "pack_essentials"
)

data class SoundPackItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val genre: String,
    val sizeMb: Int,
    val itemCount: Int,
    val isBuiltIn: Boolean = false
)

data class PairedDescriptor(
    val left: String,
    val right: String
)

/**
 * Sound Browser Catalog:
 * - Built-in MIDI/Pattern/Drum Loops routed to modular [AuraPluginIds]
 * - One-Shot samples
 * - Sound Library Packs
 * - Mutually exclusive Paired Descriptors
 */
object SoundBrowserCatalog {

    val pairedDescriptors = listOf(
        PairedDescriptor("Analog", "Digital"),
        PairedDescriptor("Bright", "Dark"),
        PairedDescriptor("Cold", "Warm"),
        PairedDescriptor("Soft", "Aggressive")
    )

    val allSingleDescriptors = listOf(
        "Lush", "Punchy", "Resonant", "Vintage", "Electronic", "Arp", "Deep", "Crisp", "Groove"
    )

    val soundPacks = listOf(
        SoundPackItem("pack_essentials", "Essential Sounds & Beats", "Базовая коллекция лупов и ритмов", "Electronic", 42, 24, isBuiltIn = true),
        SoundPackItem("pack_analog_heat", "Analog Heat Synths", "Арпеджио, пэды и бас-линии", "Synthwave", 68, 18),
        SoundPackItem("pack_club_drums", "Berlin Club Drums", "Техно-грувы, перкуссия и One-Shot удары", "Techno", 54, 22),
        SoundPackItem("pack_neosoul", "Midnight Neo-Soul Keys", "Тёплые аккордовые прогрессии и риффы", "Neo-Soul", 61, 16)
    )

    val loops: List<BrowserLoopItem> = listOf(
        BrowserLoopItem(
            id = "loop_808_trap",
            name = "808 Trap Bounce",
            kind = BrowserLoopKind.DRUMS,
            instrumentPluginId = AuraPluginIds.DRUMS_BASIC,
            genre = "Hip-Hop",
            bpm = 132,
            keyLabel = "C",
            lengthBeats = 8.0,
            descriptors = setOf("Punchy", "Digital", "Aggressive", "Crisp"),
            soundPackId = "pack_essentials",
            notes = listOf(
                LoopNoteSeed(36, 0.0, 0.25, 120), LoopNoteSeed(36, 1.75, 0.25, 108),
                LoopNoteSeed(38, 2.0, 0.25, 118), LoopNoteSeed(39, 2.0, 0.25, 96),
                LoopNoteSeed(36, 4.0, 0.25, 120), LoopNoteSeed(36, 5.5, 0.25, 105),
                LoopNoteSeed(38, 6.0, 0.25, 118), LoopNoteSeed(46, 7.5, 0.25, 95)
            ) + (0 until 16).map { LoopNoteSeed(42, it * 0.5, 0.15, if (it % 2 == 0) 92 else 62) }
        ),
        BrowserLoopItem(
            id = "loop_berlin_four",
            name = "Berlin Four-on-Floor",
            kind = BrowserLoopKind.PATTERN,
            instrumentPluginId = AuraPluginIds.DRUMS_BASIC,
            genre = "Techno",
            bpm = 128,
            keyLabel = "A",
            lengthBeats = 8.0,
            descriptors = setOf("Electronic", "Dark", "Aggressive", "Punchy"),
            soundPackId = "pack_club_drums",
            notes = (0 until 8).map { LoopNoteSeed(36, it.toDouble(), 0.25, 122) } +
                listOf(
                    LoopNoteSeed(46, 0.5, 0.25, 94), LoopNoteSeed(46, 1.5, 0.25, 94),
                    LoopNoteSeed(39, 1.0, 0.25, 102), LoopNoteSeed(39, 3.0, 0.25, 106),
                    LoopNoteSeed(46, 2.5, 0.25, 94), LoopNoteSeed(46, 3.5, 0.25, 94),
                    LoopNoteSeed(39, 5.0, 0.25, 104), LoopNoteSeed(39, 7.0, 0.25, 108),
                    LoopNoteSeed(46, 4.5, 0.25, 94), LoopNoteSeed(46, 5.5, 0.25, 94),
                    LoopNoteSeed(46, 6.5, 0.25, 94), LoopNoteSeed(46, 7.5, 0.25, 94)
                )
        ),
        BrowserLoopItem(
            id = "loop_neosoul_chords",
            name = "Midnight Keys Progression",
            kind = BrowserLoopKind.MIDI,
            instrumentPluginId = AuraPluginIds.INIT_SYNTH,
            instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.68f, "cutoff" to 0.58f, "attack" to 0.04f, "release" to 0.45f)),
            genre = "Neo-Soul",
            bpm = 96,
            keyLabel = "Am",
            lengthBeats = 8.0,
            chords = listOf("Am9", "Dm9", "G13", "Cmaj9"),
            descriptors = setOf("Warm", "Soft", "Vintage", "Lush"),
            soundPackId = "pack_neosoul",
            notes = listOf(
                LoopNoteSeed(57, 0.0, 1.75, 86), LoopNoteSeed(60, 0.0, 1.75, 80),
                LoopNoteSeed(64, 0.0, 1.75, 82), LoopNoteSeed(67, 0.0, 1.75, 78), LoopNoteSeed(71, 0.25, 1.5, 76),
                LoopNoteSeed(50, 2.0, 1.75, 86), LoopNoteSeed(57, 2.0, 1.75, 80),
                LoopNoteSeed(60, 2.0, 1.75, 82), LoopNoteSeed(64, 2.0, 1.75, 78),
                LoopNoteSeed(55, 4.0, 1.75, 84), LoopNoteSeed(59, 4.0, 1.75, 80),
                LoopNoteSeed(65, 4.0, 1.75, 78), LoopNoteSeed(69, 4.25, 1.5, 75),
                LoopNoteSeed(48, 6.0, 1.75, 86), LoopNoteSeed(55, 6.0, 1.75, 80),
                LoopNoteSeed(59, 6.0, 1.75, 82), LoopNoteSeed(62, 6.0, 1.75, 80)
            )
        ),
        BrowserLoopItem(
            id = "loop_synthwave_arp",
            name = "Neon Horizon Arp",
            kind = BrowserLoopKind.MIDI,
            instrumentPluginId = AuraPluginIds.INIT_SYNTH,
            instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.0f, "cutoff" to 0.78f, "attack" to 0.01f, "release" to 0.28f)),
            genre = "Synthwave",
            bpm = 118,
            keyLabel = "Am",
            lengthBeats = 8.0,
            chords = listOf("Am", "F", "C", "G"),
            descriptors = setOf("Analog", "Bright", "Arp", "Warm"),
            soundPackId = "pack_analog_heat",
            notes = listOf(57, 60, 64, 69, 64, 60, 57, 64, 53, 57, 60, 65, 60, 57, 53, 60)
                .mapIndexed { idx, p -> LoopNoteSeed(p, idx * 0.5, 0.38, if (idx % 4 == 0) 104 else 82) }
        ),
        BrowserLoopItem(
            id = "loop_sub_drive",
            name = "Deep Sub Groove",
            kind = BrowserLoopKind.MIDI,
            instrumentPluginId = AuraPluginIds.INIT_SYNTH,
            instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.35f, "cutoff" to 0.40f, "attack" to 0.02f, "release" to 0.20f)),
            genre = "House",
            bpm = 124,
            keyLabel = "Am",
            lengthBeats = 8.0,
            chords = listOf("Am", "G"),
            descriptors = setOf("Deep", "Warm", "Punchy", "Groove"),
            soundPackId = "pack_essentials",
            notes = listOf(
                LoopNoteSeed(45, 0.0, 0.75, 114), LoopNoteSeed(45, 1.5, 0.4, 98),
                LoopNoteSeed(48, 2.0, 0.75, 108), LoopNoteSeed(45, 3.0, 0.5, 102),
                LoopNoteSeed(43, 4.0, 0.75, 114), LoopNoteSeed(43, 5.5, 0.4, 98),
                LoopNoteSeed(47, 6.0, 0.75, 106), LoopNoteSeed(43, 7.0, 0.75, 104)
            )
        ),
        BrowserLoopItem(
            id = "loop_ambient_pad",
            name = "Arctic Glass Pad",
            kind = BrowserLoopKind.MIDI,
            instrumentPluginId = AuraPluginIds.INIT_SYNTH,
            instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.68f, "cutoff" to 0.52f, "attack" to 0.28f, "release" to 0.68f)),
            genre = "Ambient",
            bpm = 90,
            keyLabel = "C",
            lengthBeats = 8.0,
            chords = listOf("Cmaj7", "Fmaj7"),
            descriptors = setOf("Cold", "Soft", "Lush", "Digital"),
            soundPackId = "pack_analog_heat",
            notes = listOf(
                LoopNoteSeed(60, 0.0, 3.8, 76), LoopNoteSeed(64, 0.0, 3.8, 74),
                LoopNoteSeed(67, 0.0, 3.8, 72), LoopNoteSeed(71, 0.0, 3.8, 70),
                LoopNoteSeed(53, 4.0, 3.8, 76), LoopNoteSeed(57, 4.0, 3.8, 74),
                LoopNoteSeed(60, 4.0, 3.8, 72), LoopNoteSeed(64, 4.0, 3.8, 70)
            )
        ),
        BrowserLoopItem(
            id = "loop_acid_303",
            name = "Resonant Acid Line",
            kind = BrowserLoopKind.PATTERN,
            instrumentPluginId = AuraPluginIds.INIT_SYNTH,
            instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.35f, "cutoff" to 0.64f, "attack" to 0.01f, "release" to 0.18f)),
            genre = "Techno",
            bpm = 134,
            keyLabel = "Em",
            lengthBeats = 4.0,
            chords = listOf("Em"),
            descriptors = setOf("Analog", "Bright", "Aggressive", "Resonant"),
            soundPackId = "pack_analog_heat",
            notes = listOf(40, 40, 52, 43, 40, 47, 52, 43, 40, 40, 55, 52, 47, 43, 40, 47)
                .mapIndexed { idx, p -> LoopNoteSeed(p, idx * 0.25, 0.2, if (idx % 3 == 0) 118 else 86) }
        ),
        BrowserLoopItem(
            id = "loop_breakbeat",
            name = "Liquid Breakbeat",
            kind = BrowserLoopKind.DRUMS,
            instrumentPluginId = AuraPluginIds.DRUMS_BASIC,
            genre = "DnB",
            bpm = 165,
            keyLabel = "C",
            lengthBeats = 4.0,
            descriptors = setOf("Crisp", "Punchy", "Groove", "Electronic"),
            soundPackId = "pack_club_drums",
            notes = listOf(
                LoopNoteSeed(36, 0.0, 0.2, 120), LoopNoteSeed(38, 1.0, 0.2, 118),
                LoopNoteSeed(36, 2.5, 0.2, 116), LoopNoteSeed(38, 3.0, 0.2, 118),
                LoopNoteSeed(37, 1.75, 0.15, 84), LoopNoteSeed(37, 2.25, 0.15, 82),
                LoopNoteSeed(42, 0.0, 0.15, 92), LoopNoteSeed(42, 0.5, 0.15, 76),
                LoopNoteSeed(42, 1.5, 0.15, 88), LoopNoteSeed(46, 3.5, 0.25, 96)
            )
        )
    )

    val oneShots: List<BrowserOneShotItem> = listOf(
        BrowserOneShotItem("os_kick_808", "808 Punch Kick", "Kick", AuraPluginIds.DRUMS_BASIC, 36, setOf("Deep", "Punchy", "Warm")),
        BrowserOneShotItem("os_snare_crisp", "Crisp Studio Snare", "Snare", AuraPluginIds.DRUMS_BASIC, 38, setOf("Crisp", "Bright", "Punchy")),
        BrowserOneShotItem("os_clap_club", "Club Stereo Clap", "Clap", AuraPluginIds.DRUMS_BASIC, 39, setOf("Bright", "Electronic")),
        BrowserOneShotItem("os_hat_closed", "Tight Closed Hat", "Hi-Hat", AuraPluginIds.DRUMS_BASIC, 42, setOf("Crisp", "Cold")),
        BrowserOneShotItem("os_hat_open", "Shimmer Open Hat", "Hi-Hat", AuraPluginIds.DRUMS_BASIC, 46, setOf("Bright", "Lush")),
        BrowserOneShotItem("os_rim_click", "Analog Rimshot", "Perc", AuraPluginIds.DRUMS_BASIC, 37, setOf("Analog", "Crisp")),
        BrowserOneShotItem("os_tom_low", "Warm Floor Tom", "Tom", AuraPluginIds.DRUMS_BASIC, 45, setOf("Warm", "Deep")),
        BrowserOneShotItem("os_stab_synth", "Init Synth Stab", "Synth", AuraPluginIds.INIT_SYNTH, 60, setOf("Analog", "Warm", "Lush")),
        BrowserOneShotItem("os_bell_keys", "Clean Glass Bell", "Keys", AuraPluginIds.INIT_SYNTH, 76, setOf("Digital", "Bright", "Cold")),
        BrowserOneShotItem("os_sub_drop", "Sub Bass Drop C2", "Bass", AuraPluginIds.INIT_SYNTH, 36, setOf("Deep", "Aggressive"))
    )
}
