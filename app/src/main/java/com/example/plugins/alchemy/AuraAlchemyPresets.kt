package com.example.plugins.alchemy

import com.example.plugins.AuraPluginPreset

enum class AlchemyPresetCategory(val label: String) {
    CINEMA_AMBIENT("Кино / Эмбиент"),
    NOIR_JAZZ("Нуар / Джаз"),
    VOCAL_HOUSE("Вокал / Хаус"),
    MODAL("Модальные"),
    TRENDS_HYPERPOP("Тренды / Гиперпоп")
}

data class AuraAlchemyPresetEntry(
    val preset: AuraPluginPreset,
    val primaryCategory: AlchemyPresetCategory,
    val tags: Set<AlchemyPresetCategory>,
    val description: String
)

/**
 * 20 carefully sculpted, loudness-calibrated presets for **AuraAlchemy**:
 * blending Granular Cloud synthesis (Sample Alchemy / Serum 2) with Modal Physical Modeling (Pigments 7 / Rings).
 */
object AuraAlchemyPresets {

    private fun makePreset(
        id: String,
        name: String,
        primary: AlchemyPresetCategory,
        extra: Set<AlchemyPresetCategory> = emptySet(),
        description: String,
        source: AlchemySourceId = AlchemySourceId.ANGELIC_CHOIR,
        playMode: AlchemyPlayMode = AlchemyPlayMode.CLOUD,
        aX: Float = 0.24f, aY: Float = 0.62f,
        bX: Float = 0.72f, bY: Float = 0.56f,
        cX: Float = 0.86f, cY: Float = 0.68f,
        grainSizeMs: Float = 125f,
        density: Float = 16f,
        spray: Float = 0.18f,
        reverse: Float = 0.12f,
        pitchSpray: Float = 0.14f,
        shimmerUp: Float = 0.18f,
        subDown: Float = 0.08f,
        stereo: Float = 0.68f,
        scanSpeed: Float = 0.40f,
        arpRate: AlchemyArpRate = AlchemyArpRate.EIGHTH,
        window: AlchemyGrainWindow = AlchemyGrainWindow.HANN,
        engineBlend: Float = 0.20f,
        material: AlchemyModalMaterial = AlchemyModalMaterial.GLASS,
        exciter: AlchemyModalExciter = AlchemyModalExciter.GRAIN_FEED,
        modalDecay: Float = 1.6f,
        modalBright: Float = 0.65f,
        modalInharm: Float = 0.10f,
        filterType: AlchemyFilterType = AlchemyFilterType.LP,
        cutoffHz: Float = 12000f,
        res: Float = 0.14f,
        atk: Float = 0.14f,
        dec: Float = 0.85f,
        sus: Float = 0.82f,
        rel: Float = 1.10f,
        lfoRate: Float = 0.45f,
        lfoDepth: Float = 0.22f,
        spaceMix: Float = 0.36f,
        sat: Float = 0.16f,
        mAtmos: Float = 0.35f,
        mMotion: Float = 0.30f,
        mSparkle: Float = 0.25f,
        mDark: Float = 0.15f,
        masterGain: Float = 0.90f
    ): AuraAlchemyPresetEntry {
        val map = LinkedHashMap<String, Float>(48).apply {
            put(AlchemyParams.MACRO_ATMOSPHERE, mAtmos)
            put(AlchemyParams.MACRO_MOTION, mMotion)
            put(AlchemyParams.MACRO_SPARKLE, mSparkle)
            put(AlchemyParams.MACRO_DARKNESS, mDark)

            put(AlchemyParams.SOURCE_ID, source.index.toFloat())
            put(AlchemyParams.PLAY_MODE, playMode.index.toFloat())
            put(AlchemyParams.HANDLE_A_X, aX)
            put(AlchemyParams.HANDLE_A_Y, aY)
            put(AlchemyParams.HANDLE_B_X, bX)
            put(AlchemyParams.HANDLE_B_Y, bY)
            put(AlchemyParams.HANDLE_C_X, cX)
            put(AlchemyParams.HANDLE_C_Y, cY)

            put(AlchemyParams.GRAIN_SIZE_MS, grainSizeMs)
            put(AlchemyParams.DENSITY, density)
            put(AlchemyParams.SPRAY, spray)
            put(AlchemyParams.REVERSE_CHANCE, reverse)
            put(AlchemyParams.PITCH_SPRAY, pitchSpray)
            put(AlchemyParams.SHIMMER_UP, shimmerUp)
            put(AlchemyParams.SUB_DOWN, subDown)
            put(AlchemyParams.STEREO_SPREAD, stereo)
            put(AlchemyParams.SCAN_SPEED, scanSpeed)
            put(AlchemyParams.ARP_RATE, arpRate.index.toFloat())
            put(AlchemyParams.GRAIN_WINDOW, window.index.toFloat())
            put(AlchemyParams.ROOT_NOTE, source.defaultRootMidi.toFloat())

            put(AlchemyParams.ENGINE_BLEND, engineBlend)
            put(AlchemyParams.MODAL_MATERIAL, material.index.toFloat())
            put(AlchemyParams.MODAL_EXCITER, exciter.index.toFloat())
            put(AlchemyParams.MODAL_DECAY, modalDecay)
            put(AlchemyParams.MODAL_BRIGHT, modalBright)
            put(AlchemyParams.MODAL_INHARM, modalInharm)

            put(AlchemyParams.FILTER_TYPE, filterType.index.toFloat())
            put(AlchemyParams.FILTER_CUTOFF, AlchemyParams.hzToCutoffNorm(cutoffHz))
            put(AlchemyParams.FILTER_RES, res)
            put(AlchemyParams.ENV_ATTACK, atk)
            put(AlchemyParams.ENV_DECAY, dec)
            put(AlchemyParams.ENV_SUSTAIN, sus)
            put(AlchemyParams.ENV_RELEASE, rel)
            put(AlchemyParams.LFO_RATE, lfoRate)
            put(AlchemyParams.LFO_DEPTH, lfoDepth)
            put(AlchemyParams.SPACE_MIX, spaceMix)
            put(AlchemyParams.SATURATION, sat)
            put(AlchemyParams.MASTER_GAIN, masterGain)
        }
        return AuraAlchemyPresetEntry(
            preset = AuraPluginPreset(id = id, name = name, params = map),
            primaryCategory = primary,
            tags = setOf(primary) + extra,
            description = description
        )
    }

    val entries: List<AuraAlchemyPresetEntry> = listOf(
        // 1. Blade Runner Rain Cloud
        makePreset(
            id = "alchemy_blade_runner_rain",
            name = "Blade Runner Rain Cloud",
            primary = AlchemyPresetCategory.CINEMA_AMBIENT,
            extra = setOf(AlchemyPresetCategory.NOIR_JAZZ),
            description = "Кинематографичное дождливое облако над минорным фортепиано с мягким Morph-сканированием и тёплым пространством",
            source = AlchemySourceId.NOIR_RAIN_PIANO,
            playMode = AlchemyPlayMode.MORPH,
            aX = 0.16f, aY = 0.65f, bX = 0.78f, bY = 0.58f,
            grainSizeMs = 185f, density = 18f, spray = 0.24f, reverse = 0.22f,
            pitchSpray = 0.16f, shimmerUp = 0.16f, subDown = 0.14f, stereo = 0.82f,
            scanSpeed = 0.26f, engineBlend = 0.18f, material = AlchemyModalMaterial.GLASS,
            exciter = AlchemyModalExciter.GRAIN_FEED, modalDecay = 2.4f,
            cutoffHz = 6800f, atk = 0.32f, rel = 1.85f, spaceMix = 0.52f, sat = 0.24f,
            mAtmos = 0.52f, mMotion = 0.38f, mSparkle = 0.22f, mDark = 0.30f
        ),

        // 2. Angelic Choir Horizon
        makePreset(
            id = "alchemy_angelic_choir",
            name = "Angelic Choir Horizon",
            primary = AlchemyPresetCategory.CINEMA_AMBIENT,
            extra = setOf(AlchemyPresetCategory.VOCAL_HOUSE),
            description = "Небесный хоровой горизонт с октавным Shimmer +12 и широким стерео-облаком",
            source = AlchemySourceId.ANGELIC_CHOIR,
            playMode = AlchemyPlayMode.CLOUD,
            aX = 0.32f, aY = 0.68f, bX = 0.68f, bY = 0.64f,
            grainSizeMs = 210f, density = 20f, spray = 0.20f, reverse = 0.18f,
            pitchSpray = 0.14f, shimmerUp = 0.36f, subDown = 0.10f, stereo = 0.88f,
            engineBlend = 0.12f, material = AlchemyModalMaterial.GLASS,
            cutoffHz = 13500f, atk = 0.42f, rel = 2.1f, spaceMix = 0.58f,
            mAtmos = 0.60f, mMotion = 0.26f, mSparkle = 0.48f, mDark = 0.08f
        ),

        // 3. Crystal Singing Harp
        makePreset(
            id = "alchemy_crystal_harp",
            name = "Crystal Singing Harp",
            primary = AlchemyPresetCategory.MODAL,
            extra = setOf(AlchemyPresetCategory.CINEMA_AMBIENT),
            description = "Переливающаяся хрустальная арфа: гранулярный перебор струн + резонатор Glass",
            source = AlchemySourceId.HARP_SHIMMER,
            playMode = AlchemyPlayMode.CLOUD,
            aX = 0.18f, aY = 0.72f, bX = 0.62f, bY = 0.64f,
            grainSizeMs = 88f, density = 18f, spray = 0.16f, reverse = 0.14f,
            shimmerUp = 0.32f, stereo = 0.76f, window = AlchemyGrainWindow.SHARP_PLUCK,
            engineBlend = 0.48f, material = AlchemyModalMaterial.GLASS,
            exciter = AlchemyModalExciter.GRAIN_FEED, modalDecay = 2.6f, modalBright = 0.80f, modalInharm = 0.08f,
            cutoffHz = 15000f, atk = 0.008f, dec = 1.4f, sus = 0.45f, rel = 1.6f, spaceMix = 0.46f,
            mAtmos = 0.42f, mMotion = 0.28f, mSparkle = 0.55f, mDark = 0.05f
        ),

        // 4. Fred Stutter Vocal Arp
        makePreset(
            id = "alchemy_fred_stutter_arp",
            name = "Fred Stutter Vocal Arp",
            primary = AlchemyPresetCategory.VOCAL_HOUSE,
            extra = setOf(AlchemyPresetCategory.TRENDS_HYPERPOP),
            description = "Ритмический вокальный статтер-арпеджиатор A-B-C (1/16) в стиле Fred again.. / UK House",
            source = AlchemySourceId.ANGELIC_CHOIR,
            playMode = AlchemyPlayMode.ARP,
            aX = 0.15f, aY = 0.80f, bX = 0.48f, bY = 0.62f, cX = 0.82f, cY = 0.85f,
            grainSizeMs = 46f, density = 26f, spray = 0.06f, reverse = 0.10f,
            shimmerUp = 0.22f, stereo = 0.72f, arpRate = AlchemyArpRate.SIXTEENTH,
            window = AlchemyGrainWindow.SHARP_PLUCK, engineBlend = 0.14f,
            cutoffHz = 11500f, res = 0.24f, atk = 0.005f, dec = 0.55f, sus = 0.78f, rel = 0.45f,
            spaceMix = 0.34f, sat = 0.22f,
            mAtmos = 0.30f, mMotion = 0.62f, mSparkle = 0.35f, mDark = 0.12f
        ),

        // 5. Dune Desert Brass Drone
        makePreset(
            id = "alchemy_dune_brass_drone",
            name = "Dune Desert Brass Drone",
            primary = AlchemyPresetCategory.CINEMA_AMBIENT,
            description = "Монументальный густой кинематографичный дрон медных духовых с субоктавой -12 и плёночным теплом",
            source = AlchemySourceId.DARK_BRASS_SWELL,
            playMode = AlchemyPlayMode.MORPH,
            aX = 0.20f, aY = 0.55f, bX = 0.75f, bY = 0.65f,
            grainSizeMs = 240f, density = 16f, spray = 0.18f, reverse = 0.15f,
            pitchSpray = 0.22f, shimmerUp = 0.0f, subDown = 0.42f, stereo = 0.70f,
            scanSpeed = 0.18f, engineBlend = 0.15f, material = AlchemyModalMaterial.TUBE,
            exciter = AlchemyModalExciter.GRAIN_FEED, modalDecay = 2.8f, modalBright = 0.42f,
            cutoffHz = 3600f, res = 0.22f, atk = 0.45f, rel = 2.2f, spaceMix = 0.48f, sat = 0.42f,
            mAtmos = 0.50f, mMotion = 0.30f, mSparkle = 0.05f, mDark = 0.58f
        ),

        // 6. Noir Midnight Cello
        makePreset(
            id = "alchemy_noir_cello",
            name = "Noir Midnight Cello",
            primary = AlchemyPresetCategory.NOIR_JAZZ,
            extra = setOf(AlchemyPresetCategory.CINEMA_AMBIENT),
            description = "Экспрессивная виолончель в режиме Bow: ведите точкой A по волне как смычком по струне",
            source = AlchemySourceId.BOWED_GLASS_CELLO,
            playMode = AlchemyPlayMode.BOW,
            aX = 0.42f, aY = 0.65f, bX = 0.72f, bY = 0.50f,
            grainSizeMs = 155f, density = 20f, spray = 0.10f, reverse = 0.08f,
            pitchSpray = 0.12f, subDown = 0.18f, stereo = 0.54f,
            engineBlend = 0.30f, material = AlchemyModalMaterial.STRING,
            exciter = AlchemyModalExciter.BOW, modalDecay = 2.2f, modalBright = 0.52f,
            cutoffHz = 5400f, atk = 0.24f, rel = 1.25f, spaceMix = 0.42f, sat = 0.28f,
            mAtmos = 0.40f, mMotion = 0.22f, mSparkle = 0.12f, mDark = 0.38f
        ),

        // 7. Dreamcore Reverse Pad
        makePreset(
            id = "alchemy_dreamcore_reverse",
            name = "Dreamcore Reverse Pad",
            primary = AlchemyPresetCategory.CINEMA_AMBIENT,
            extra = setOf(AlchemyPresetCategory.TRENDS_HYPERPOP),
            description = "Ностальгический сновидческий пэд с 78% реверсных зёрен, мягким Rhodes-шлейфом и мерцанием",
            source = AlchemySourceId.MIDNIGHT_RHODES_WASH,
            playMode = AlchemyPlayMode.MORPH,
            aX = 0.22f, aY = 0.58f, bX = 0.80f, bY = 0.64f,
            grainSizeMs = 195f, density = 18f, spray = 0.28f, reverse = 0.78f,
            pitchSpray = 0.20f, shimmerUp = 0.24f, stereo = 0.85f, scanSpeed = 0.35f,
            engineBlend = 0.10f, cutoffHz = 8200f, atk = 0.35f, rel = 1.9f, spaceMix = 0.56f,
            mAtmos = 0.58f, mMotion = 0.56f, mSparkle = 0.34f, mDark = 0.20f
        ),

        // 8. Tibetan Glass Sanctuary
        makePreset(
            id = "alchemy_tibetan_glass",
            name = "Tibetan Glass Sanctuary",
            primary = AlchemyPresetCategory.MODAL,
            extra = setOf(AlchemyPresetCategory.CINEMA_AMBIENT),
            description = "Медитативная тибетская чаша, усиленная 6-модовым резонатором Glass и долгим затуханием",
            source = AlchemySourceId.CRYSTAL_SINGING_BOWL,
            playMode = AlchemyPlayMode.CLOUD,
            aX = 0.28f, aY = 0.66f, bX = 0.68f, bY = 0.58f,
            grainSizeMs = 170f, density = 14f, spray = 0.16f, reverse = 0.12f,
            shimmerUp = 0.26f, stereo = 0.80f,
            engineBlend = 0.55f, material = AlchemyModalMaterial.GLASS,
            exciter = AlchemyModalExciter.GRAIN_FEED, modalDecay = 4.2f, modalBright = 0.74f, modalInharm = 0.06f,
            cutoffHz = 14500f, atk = 0.18f, rel = 2.4f, spaceMix = 0.54f,
            mAtmos = 0.56f, mMotion = 0.24f, mSparkle = 0.52f, mDark = 0.06f
        ),

        // 9. Organic Wood Marimba
        makePreset(
            id = "alchemy_organic_marimba",
            name = "Organic Wood Marimba",
            primary = AlchemyPresetCategory.MODAL,
            extra = setOf(AlchemyPresetCategory.NOIR_JAZZ),
            description = "Живая тёплая деревянная маримба: калимба + физический резонатор Marimba (Mallet)",
            source = AlchemySourceId.KALIMBA_WOOD,
            playMode = AlchemyPlayMode.CLOUD,
            aX = 0.06f, aY = 0.78f, bX = 0.38f, bY = 0.68f,
            grainSizeMs = 58f, density = 14f, spray = 0.05f, reverse = 0.0f,
            pitchSpray = 0.04f, shimmerUp = 0.0f, stereo = 0.42f,
            window = AlchemyGrainWindow.SHARP_PLUCK,
            engineBlend = 0.72f, material = AlchemyModalMaterial.MARIMBA,
            exciter = AlchemyModalExciter.MALLET, modalDecay = 0.95f, modalBright = 0.62f, modalInharm = 0.04f,
            cutoffHz = 9500f, atk = 0.003f, dec = 0.65f, sus = 0.22f, rel = 0.55f, spaceMix = 0.24f,
            mAtmos = 0.20f, mMotion = 0.12f, mSparkle = 0.24f, mDark = 0.14f
        ),

        // 10. Cyberpunk Metal Rain
        makePreset(
            id = "alchemy_cyberpunk_metal",
            name = "Cyberpunk Metal Rain",
            primary = AlchemyPresetCategory.TRENDS_HYPERPOP,
            extra = setOf(AlchemyPresetCategory.MODAL),
            description = "Индустриальный металлический дождь: FM-искры через резонатор Bell с негармоническим сдвигом",
            source = AlchemySourceId.CYBER_GLITCH_SPARKS,
            playMode = AlchemyPlayMode.MORPH,
            aX = 0.12f, aY = 0.75f, bX = 0.86f, bY = 0.70f,
            grainSizeMs = 64f, density = 24f, spray = 0.34f, reverse = 0.32f,
            pitchSpray = 0.24f, shimmerUp = 0.34f, stereo = 0.88f, scanSpeed = 1.25f,
            engineBlend = 0.54f, material = AlchemyModalMaterial.BELL,
            exciter = AlchemyModalExciter.GRAIN_FEED, modalDecay = 2.2f, modalBright = 0.85f, modalInharm = 0.42f,
            cutoffHz = 15500f, res = 0.26f, atk = 0.015f, rel = 1.4f, spaceMix = 0.44f, sat = 0.32f,
            mAtmos = 0.42f, mMotion = 0.68f, mSparkle = 0.66f, mDark = 0.18f
        ),

        // 11. Lo-Fi Dusty Tape Cloud
        makePreset(
            id = "alchemy_lofi_tape_cloud",
            name = "Lo-Fi Dusty Tape Cloud",
            primary = AlchemyPresetCategory.NOIR_JAZZ,
            description = "Тёплый винтажный плёночный пэд с плавающим строем, мягким фильтром и аналоговой сатурацией",
            source = AlchemySourceId.ANALOG_TAPE_DRONE,
            playMode = AlchemyPlayMode.CLOUD,
            aX = 0.30f, aY = 0.52f, bX = 0.65f, bY = 0.48f,
            grainSizeMs = 175f, density = 14f, spray = 0.20f, reverse = 0.16f,
            pitchSpray = 0.32f, subDown = 0.16f, stereo = 0.58f,
            engineBlend = 0.08f, cutoffHz = 3400f, res = 0.18f,
            atk = 0.22f, rel = 1.35f, lfoRate = 0.72f, lfoDepth = 0.38f, spaceMix = 0.38f, sat = 0.45f,
            mAtmos = 0.38f, mMotion = 0.36f, mSparkle = 0.08f, mDark = 0.48f
        ),

        // 12. Flume Glitch Chop
        makePreset(
            id = "alchemy_flume_glitch",
            name = "Flume Glitch Chop",
            primary = AlchemyPresetCategory.TRENDS_HYPERPOP,
            extra = setOf(AlchemyPresetCategory.VOCAL_HOUSE),
            description = "Ломаная глитч-нарезка A-B-C (1/16) с резкими плаковыми зёрнами и октавными скачками",
            source = AlchemySourceId.CYBER_GLITCH_SPARKS,
            playMode = AlchemyPlayMode.ARP,
            aX = 0.14f, aY = 0.85f, bX = 0.52f, bY = 0.78f, cX = 0.86f, cY = 0.88f,
            grainSizeMs = 34f, density = 30f, spray = 0.18f, reverse = 0.38f,
            pitchSpray = 0.18f, shimmerUp = 0.30f, subDown = 0.16f, stereo = 0.86f,
            arpRate = AlchemyArpRate.SIXTEENTH, window = AlchemyGrainWindow.SHARP_PLUCK,
            engineBlend = 0.24f, material = AlchemyModalMaterial.GLASS,
            cutoffHz = 14800f, res = 0.30f, atk = 0.003f, dec = 0.45f, sus = 0.72f, rel = 0.35f,
            spaceMix = 0.28f, sat = 0.30f,
            mAtmos = 0.26f, mMotion = 0.78f, mSparkle = 0.52f, mDark = 0.15f
        ),

        // 13. Pure Plucked Nylon (100% Modal STRING!)
        makePreset(
            id = "alchemy_pure_nylon",
            name = "Pure Plucked Nylon",
            primary = AlchemyPresetCategory.MODAL,
            extra = setOf(AlchemyPresetCategory.NOIR_JAZZ),
            description = "Чистая физическая модель нейлоновой струны (100% Modal Karplus-Strong) с живым теплом дерева",
            source = AlchemySourceId.KALIMBA_WOOD,
            playMode = AlchemyPlayMode.CLOUD,
            engineBlend = 1.0f,
            material = AlchemyModalMaterial.STRING,
            exciter = AlchemyModalExciter.MALLET,
            modalDecay = 2.4f, modalBright = 0.58f, modalInharm = 0.0f,
            cutoffHz = 8600f, res = 0.08f,
            atk = 0.002f, dec = 1.8f, sus = 0.35f, rel = 0.85f, spaceMix = 0.28f, sat = 0.12f,
            mAtmos = 0.22f, mMotion = 0.08f, mSparkle = 0.24f, mDark = 0.18f,
            masterGain = 0.96f
        ),

        // 14. Noir Hollow Flute
        makePreset(
            id = "alchemy_noir_flute",
            name = "Noir Hollow Flute",
            primary = AlchemyPresetCategory.NOIR_JAZZ,
            extra = setOf(AlchemyPresetCategory.MODAL),
            description = "Таинственная полая флейта: воздушное дыхание Vocal Breath возбуждает резонатор Tube (1:3:5:7)",
            source = AlchemySourceId.VOCAL_BREATH,
            playMode = AlchemyPlayMode.BOW,
            aX = 0.38f, aY = 0.62f, bX = 0.70f, bY = 0.54f,
            grainSizeMs = 135f, density = 18f, spray = 0.14f, reverse = 0.10f,
            stereo = 0.56f,
            engineBlend = 0.62f, material = AlchemyModalMaterial.TUBE,
            exciter = AlchemyModalExciter.GRAIN_FEED, modalDecay = 1.85f, modalBright = 0.56f, modalInharm = 0.04f,
            cutoffHz = 7200f, res = 0.16f, atk = 0.16f, rel = 1.15f, lfoRate = 4.6f, lfoDepth = 0.18f,
            spaceMix = 0.44f,
            mAtmos = 0.44f, mMotion = 0.26f, mSparkle = 0.20f, mDark = 0.28f
        ),

        // 15. Hyperpop Glass Shards
        makePreset(
            id = "alchemy_hyperpop_shards",
            name = "Hyperpop Glass Shards",
            primary = AlchemyPresetCategory.TRENDS_HYPERPOP,
            extra = setOf(AlchemyPresetCategory.MODAL),
            description = "Сверкающие осколки стекла в стиле SOPHIE / Charli XCX: короткий плак + Shimmer +12 и Glass-моды",
            source = AlchemySourceId.METALLIC_CATHEDRAL,
            playMode = AlchemyPlayMode.CLOUD,
            aX = 0.10f, aY = 0.82f, bX = 0.45f, bY = 0.76f,
            grainSizeMs = 44f, density = 26f, spray = 0.22f, reverse = 0.18f,
            shimmerUp = 0.52f, stereo = 0.90f, window = AlchemyGrainWindow.SHARP_PLUCK,
            engineBlend = 0.58f, material = AlchemyModalMaterial.GLASS,
            exciter = AlchemyModalExciter.MALLET, modalDecay = 1.35f, modalBright = 0.92f, modalInharm = 0.28f,
            cutoffHz = 16500f, res = 0.24f, atk = 0.004f, dec = 0.75f, sus = 0.40f, rel = 0.90f,
            spaceMix = 0.40f, sat = 0.22f,
            mAtmos = 0.36f, mMotion = 0.48f, mSparkle = 0.78f, mDark = 0.04f
        ),

        // 16. Dark Horror Sub Void
        makePreset(
            id = "alchemy_dark_horror_void",
            name = "Dark Horror Sub Void",
            primary = AlchemyPresetCategory.CINEMA_AMBIENT,
            extra = setOf(AlchemyPresetCategory.NOIR_JAZZ),
            description = "Бездонная мрачная бездна для саспенса: субоктава -12, высокий Darkness, негармоничный Bell и медленный Morph",
            source = AlchemySourceId.DARK_BRASS_SWELL,
            playMode = AlchemyPlayMode.MORPH,
            aX = 0.18f, aY = 0.45f, bX = 0.84f, bY = 0.40f,
            grainSizeMs = 285f, density = 14f, spray = 0.30f, reverse = 0.44f,
            pitchSpray = 0.35f, shimmerUp = 0.0f, subDown = 0.62f, stereo = 0.78f, scanSpeed = 0.14f,
            engineBlend = 0.34f, material = AlchemyModalMaterial.BELL,
            exciter = AlchemyModalExciter.GRAIN_FEED, modalDecay = 4.6f, modalBright = 0.32f, modalInharm = 0.64f,
            cutoffHz = 1850f, res = 0.28f, atk = 0.55f, rel = 2.8f, spaceMix = 0.62f, sat = 0.48f,
            mAtmos = 0.62f, mMotion = 0.40f, mSparkle = 0.02f, mDark = 0.76f
        ),

        // 17. Hopecore Nostalgia Keys
        makePreset(
            id = "alchemy_hopecore_keys",
            name = "Hopecore Nostalgia Keys",
            primary = AlchemyPresetCategory.TRENDS_HYPERPOP,
            extra = setOf(AlchemyPresetCategory.CINEMA_AMBIENT),
            description = "Трогательные ностальгические клавиши для эмоциональных эдитов: Rhodes-облако + мягкий Shimmer",
            source = AlchemySourceId.MIDNIGHT_RHODES_WASH,
            playMode = AlchemyPlayMode.CLOUD,
            aX = 0.14f, aY = 0.66f, bX = 0.54f, bY = 0.60f,
            grainSizeMs = 130f, density = 18f, spray = 0.16f, reverse = 0.24f,
            pitchSpray = 0.14f, shimmerUp = 0.32f, stereo = 0.78f,
            engineBlend = 0.22f, material = AlchemyModalMaterial.GLASS,
            exciter = AlchemyModalExciter.GRAIN_FEED, modalDecay = 1.9f, modalBright = 0.66f,
            cutoffHz = 9600f, atk = 0.025f, dec = 1.25f, sus = 0.68f, rel = 1.45f, spaceMix = 0.50f,
            mAtmos = 0.48f, mMotion = 0.32f, mSparkle = 0.44f, mDark = 0.14f
        ),

        // 18. Cathedral Shimmer Bells
        makePreset(
            id = "alchemy_cathedral_bells",
            name = "Cathedral Shimmer Bells",
            primary = AlchemyPresetCategory.MODAL,
            extra = setOf(AlchemyPresetCategory.CINEMA_AMBIENT),
            description = "Величественные соборные колокола с октавным Shimmer-ореолом и 6-модовым резонатором Bell",
            source = AlchemySourceId.METALLIC_CATHEDRAL,
            playMode = AlchemyPlayMode.CLOUD,
            aX = 0.16f, aY = 0.74f, bX = 0.64f, bY = 0.68f,
            grainSizeMs = 150f, density = 16f, spray = 0.22f, reverse = 0.16f,
            shimmerUp = 0.45f, stereo = 0.86f,
            engineBlend = 0.60f, material = AlchemyModalMaterial.BELL,
            exciter = AlchemyModalExciter.MALLET, modalDecay = 3.8f, modalBright = 0.82f, modalInharm = 0.14f,
            cutoffHz = 15500f, atk = 0.008f, dec = 2.0f, sus = 0.52f, rel = 2.4f, spaceMix = 0.60f,
            mAtmos = 0.58f, mMotion = 0.28f, mSparkle = 0.68f, mDark = 0.08f
        ),

        // 19. Ghost Whisper Morph
        makePreset(
            id = "alchemy_ghost_whisper",
            name = "Ghost Whisper Morph",
            primary = AlchemyPresetCategory.VOCAL_HOUSE,
            extra = setOf(AlchemyPresetCategory.CINEMA_AMBIENT),
            description = "Призрачный воздушный шёпот, плавно перетекающий между точками A и B с мягкой реверсной аурой",
            source = AlchemySourceId.VOCAL_BREATH,
            playMode = AlchemyPlayMode.MORPH,
            aX = 0.18f, aY = 0.60f, bX = 0.82f, bY = 0.68f,
            grainSizeMs = 165f, density = 20f, spray = 0.26f, reverse = 0.42f,
            pitchSpray = 0.16f, shimmerUp = 0.28f, stereo = 0.88f, scanSpeed = 0.52f,
            engineBlend = 0.16f, material = AlchemyModalMaterial.TUBE,
            exciter = AlchemyModalExciter.GRAIN_FEED, modalDecay = 2.2f,
            cutoffHz = 10500f, res = 0.20f, atk = 0.28f, rel = 1.75f, spaceMix = 0.56f,
            mAtmos = 0.56f, mMotion = 0.54f, mSparkle = 0.36f, mDark = 0.16f
        ),

        // 20. Live Mic Alchemy (template ready for instant microphone recording!)
        makePreset(
            id = "alchemy_live_mic",
            name = "Live Mic Alchemy",
            primary = AlchemyPresetCategory.VOCAL_HOUSE,
            extra = setOf(AlchemyPresetCategory.TRENDS_HYPERPOP),
            description = "Идеальный шаблон под свой голос или звон бокала с микрофона: нажмите «🎙️ Микрофон» и «🎵 Авто-нота»!",
            source = AlchemySourceId.VOCAL_BREATH,
            playMode = AlchemyPlayMode.CLOUD,
            aX = 0.26f, aY = 0.68f, bX = 0.68f, bY = 0.64f,
            grainSizeMs = 120f, density = 20f, spray = 0.16f, reverse = 0.14f,
            pitchSpray = 0.12f, shimmerUp = 0.24f, subDown = 0.10f, stereo = 0.78f,
            engineBlend = 0.18f, material = AlchemyModalMaterial.GLASS,
            exciter = AlchemyModalExciter.GRAIN_FEED, modalDecay = 1.8f, modalBright = 0.70f,
            cutoffHz = 13200f, atk = 0.08f, dec = 0.90f, sus = 0.85f, rel = 1.25f, spaceMix = 0.44f,
            mAtmos = 0.42f, mMotion = 0.28f, mSparkle = 0.34f, mDark = 0.10f
        )
    )

    val allPresets: List<AuraPluginPreset> = entries.map { it.preset }
    private val byId: Map<String, AuraAlchemyPresetEntry> = entries.associateBy { it.preset.id }

    fun entryOf(id: String?): AuraAlchemyPresetEntry? = if (id == null) null else byId[id]
    fun defaultPreset(): AuraPluginPreset = entries.first().preset
}
