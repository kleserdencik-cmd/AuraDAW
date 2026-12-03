package com.example.plugins.orbit

import com.example.audio.ScaleCatalog
import org.json.JSONArray
import org.json.JSONObject

enum class OrbitMode(val label: String) {
    RINGS("RINGS"),
    FUGUE("FUGUE");

    companion object {
        fun fromName(name: String?): OrbitMode =
            entries.firstOrNull { it.name == name } ?: RINGS
    }
}

enum class OrbitStepRate(val label: String, val stepBeats: Double) {
    Q_1_4("1/4", 1.0),
    Q_1_8("1/8", 0.5),
    Q_1_8T("1/8T", 1.0 / 3.0),
    Q_1_16("1/16", 0.25),
    Q_1_16T("1/16T", 1.0 / 6.0),
    Q_1_32("1/32", 0.125);

    companion object {
        fun fromName(name: String?): OrbitStepRate =
            entries.firstOrNull { it.name == name } ?: Q_1_16
    }
}

enum class FugueDirection(val label: String, val shortSymbol: String) {
    FORWARD("Fwd", "▶"),
    REVERSE("Rev", "◀"),
    PENDULUM("Pend", "⇄");

    companion object {
        fun fromName(name: String?): FugueDirection =
            entries.firstOrNull { it.name == name } ?: FORWARD
    }
}

enum class FugueSpeed(val label: String, val multiplier: Double) {
    X_0_25("0.25x", 0.25),
    X_0_5("0.5x", 0.5),
    X_1_0("1.0x", 1.0),
    X_2_0("2.0x", 2.0);

    companion object {
        fun fromName(name: String?): FugueSpeed =
            entries.firstOrNull { it.name == name } ?: X_1_0
    }
}

data class OrbitRingConfig(
    val enabled: Boolean = true,
    val locked: Boolean = false,
    val steps: Int = 16,
    val hits: Int = 4,
    val rotate: Int = 0,
    val rate: OrbitStepRate = OrbitStepRate.Q_1_16,
    val midiNote: Int = 36,
    val melodicMode: Boolean = false,
    val octaveOffset: Int = 0, // -2..+2
    val probability: Float = 1.0f,
    val ratchetChance: Float = 0.0f,
    val ratchetCount: Int = 3, // 2, 3 or 4
    val velMin: Float = 0.72f,
    val velMax: Float = 0.96f,
    val gateLength: Float = 0.55f,
    val manualToggleMask: Int = 0 // 32-bit XOR mask over Bresenham Euclidean pattern
) {
    fun isStepHit(step: Int): Boolean =
        computeEuclideanHit(step, steps, hits, rotate, manualToggleMask)

    companion object {
        /**
         * Allocation-free Bresenham Euclidean rhythm formula with rotation & optional manual XOR toggle.
         */
        fun computeEuclideanHit(
            step: Int,
            steps: Int,
            hits: Int,
            rotate: Int,
            manualToggleMask: Int = 0
        ): Boolean {
            val safeSteps = steps.coerceIn(1, 32)
            val safeHits = hits.coerceIn(0, safeSteps)
            val safeStep = ((step % safeSteps) + safeSteps) % safeSteps
            val shifted = ((safeStep - rotate) % safeSteps + safeSteps) % safeSteps
            val baseHit = when {
                safeHits <= 0 -> false
                safeHits >= safeSteps -> true
                else -> ((shifted * safeHits) % safeSteps) < safeHits
            }
            val toggled = ((manualToggleMask ushr safeStep) and 1) != 0
            return baseHit xor toggled
        }

        fun defaultRings(): List<OrbitRingConfig> = listOf(
            OrbitRingConfig(enabled = true, steps = 8, hits = 3, rotate = 0, rate = OrbitStepRate.Q_1_8, midiNote = 36, velMin = 0.85f, velMax = 1.0f),
            OrbitRingConfig(enabled = true, steps = 8, hits = 2, rotate = 2, rate = OrbitStepRate.Q_1_8, midiNote = 38, velMin = 0.80f, velMax = 0.95f),
            OrbitRingConfig(enabled = true, steps = 16, hits = 11, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 42, ratchetChance = 0.25f, ratchetCount = 3, velMin = 0.52f, velMax = 0.85f),
            OrbitRingConfig(enabled = true, steps = 16, hits = 5, rotate = 1, rate = OrbitStepRate.Q_1_16, midiNote = 46, velMin = 0.55f, velMax = 0.82f)
        )
    }
}

data class FuguePlayheadConfig(
    val enabled: Boolean = true,
    val locked: Boolean = false,
    val direction: FugueDirection = FugueDirection.FORWARD,
    val speed: FugueSpeed = FugueSpeed.X_1_0,
    val pitchOffsetSemitones: Int = 0, // -12, -7, -5, 0, +5, +7, +12
    val startStep: Int = 0, // 0..15
    val probability: Float = 1.0f,
    val velocity: Float = 0.85f
) {
    companion object {
        val PITCH_OFFSETS = intArrayOf(-12, -7, -5, 0, 5, 7, 12)

        fun defaultPlayheads(): List<FuguePlayheadConfig> = listOf(
            FuguePlayheadConfig(enabled = true, direction = FugueDirection.FORWARD, speed = FugueSpeed.X_1_0, pitchOffsetSemitones = 0, startStep = 0, probability = 1.0f, velocity = 0.88f),
            FuguePlayheadConfig(enabled = true, direction = FugueDirection.FORWARD, speed = FugueSpeed.X_0_5, pitchOffsetSemitones = -12, startStep = 0, probability = 0.95f, velocity = 0.78f),
            FuguePlayheadConfig(enabled = true, direction = FugueDirection.REVERSE, speed = FugueSpeed.X_1_0, pitchOffsetSemitones = 12, startStep = 0, probability = 0.72f, velocity = 0.68f),
            FuguePlayheadConfig(enabled = false, direction = FugueDirection.PENDULUM, speed = FugueSpeed.X_0_5, pitchOffsetSemitones = 7, startStep = 4, probability = 0.65f, velocity = 0.62f)
        )
    }
}

/**
 * Per-track AuraOrbit generative & polyrhythmic sequencer configuration.
 * Persisted in `TrackEntity.orbitConfigJson`.
 */
data class AuraOrbitTrackConfig(
    val enabled: Boolean = false,
    val mode: OrbitMode = OrbitMode.RINGS,
    val presetId: String = "tresillo_phonk",
    val rootNote: Int = 0, // 0..11 (C..B)
    val scaleId: String = "natural_minor",
    val swing: Float = 0.0f, // 0..0.75
    val humanizeMs: Float = 0.0f, // 0..15
    val rings: List<OrbitRingConfig> = OrbitRingConfig.defaultRings(),
    /** 16 steps × 12-bit bitmask (bit 0 = lowest degree, bit 11 = highest degree) */
    val fugueGrid: List<Int> = defaultFugueGrid(),
    val playheads: List<FuguePlayheadConfig> = FuguePlayheadConfig.defaultPlayheads()
) {
    val activeStatusBadge: String
        get() = when {
            !enabled -> "OFF"
            mode == OrbitMode.RINGS -> "RINGS"
            else -> "FUGUE"
        }

    fun normalizedRings(): List<OrbitRingConfig> {
        val defaults = OrbitRingConfig.defaultRings()
        return List(4) { i -> rings.getOrElse(i) { defaults[i] } }
    }

    fun normalizedPlayheads(): List<FuguePlayheadConfig> {
        val defaults = FuguePlayheadConfig.defaultPlayheads()
        return List(4) { i -> playheads.getOrElse(i) { defaults[i] } }
    }

    fun normalizedFugueGrid(): List<Int> =
        List(16) { i -> (fugueGrid.getOrElse(i) { 0 }) and 0xFFF }

    fun toJson(): String {
        val obj = JSONObject()
        obj.put("en", enabled)
        obj.put("md", mode.name)
        obj.put("pr", presetId)
        obj.put("rt", rootNote.coerceIn(0, 11))
        obj.put("sc", scaleId)
        obj.put("sw", swing.toDouble())
        obj.put("hm", humanizeMs.toDouble())

        val ringsArr = JSONArray()
        normalizedRings().forEach { r ->
            val ro = JSONObject()
            ro.put("e", r.enabled)
            ro.put("l", r.locked)
            ro.put("s", r.steps)
            ro.put("h", r.hits)
            ro.put("r", r.rotate)
            ro.put("rt", r.rate.name)
            ro.put("n", r.midiNote)
            ro.put("m", r.melodicMode)
            ro.put("o", r.octaveOffset)
            ro.put("p", r.probability.toDouble())
            ro.put("rc", r.ratchetChance.toDouble())
            ro.put("rn", r.ratchetCount)
            ro.put("vn", r.velMin.toDouble())
            ro.put("vx", r.velMax.toDouble())
            ro.put("g", r.gateLength.toDouble())
            ro.put("mk", r.manualToggleMask)
            ringsArr.put(ro)
        }
        obj.put("rg", ringsArr)

        val gridArr = JSONArray()
        normalizedFugueGrid().forEach { mask -> gridArr.put(mask) }
        obj.put("fg", gridArr)

        val phArr = JSONArray()
        normalizedPlayheads().forEach { ph ->
            val po = JSONObject()
            po.put("e", ph.enabled)
            po.put("l", ph.locked)
            po.put("d", ph.direction.name)
            po.put("sp", ph.speed.name)
            po.put("po", ph.pitchOffsetSemitones)
            po.put("st", ph.startStep)
            po.put("p", ph.probability.toDouble())
            po.put("v", ph.velocity.toDouble())
            phArr.put(po)
        }
        obj.put("ph", phArr)
        return obj.toString()
    }

    companion object {
        val AVAILABLE_SCALE_IDS = listOf(
            "natural_minor",
            "major",
            "phrygian",
            "dorian",
            "minor_pentatonic",
            "harmonic_minor"
        )

        fun defaultFugueGrid(): List<Int> {
            // Noir Canon default motif across 16 steps (bit index = scale degree 0..11)
            val arr = IntArray(16)
            arr[0] = 1 shl 0   // tonic
            arr[2] = 1 shl 2   // 3rd
            arr[4] = 1 shl 4   // 5th
            arr[6] = 1 shl 5   // 6th
            arr[8] = 1 shl 7   // octave
            arr[10] = 1 shl 6  // leading 7th
            arr[12] = 1 shl 4  // 5th
            arr[14] = 1 shl 2  // 3rd
            return arr.toList()
        }

        fun fromJson(json: String?): AuraOrbitTrackConfig {
            if (json.isNullOrBlank()) return AuraOrbitTrackConfig()
            return try {
                val obj = JSONObject(json)
                val defaultsRings = OrbitRingConfig.defaultRings()
                val parsedRings = ArrayList<OrbitRingConfig>(4)
                val rArr = obj.optJSONArray("rg")
                for (i in 0 until 4) {
                    val ro = rArr?.optJSONObject(i)
                    if (ro != null) {
                        val st = ro.optInt("s", defaultsRings[i].steps).coerceIn(1, 32)
                        val hi = ro.optInt("h", defaultsRings[i].hits).coerceIn(0, st)
                        val rot = ro.optInt("r", defaultsRings[i].rotate).coerceIn(0, (st - 1).coerceAtLeast(0))
                        val vn = ro.optDouble("vn", defaultsRings[i].velMin.toDouble()).toFloat().coerceIn(0.1f, 1f)
                        val vx = ro.optDouble("vx", defaultsRings[i].velMax.toDouble()).toFloat().coerceIn(vn, 1f)
                        parsedRings.add(
                            OrbitRingConfig(
                                enabled = ro.optBoolean("e", defaultsRings[i].enabled),
                                locked = ro.optBoolean("l", false),
                                steps = st,
                                hits = hi,
                                rotate = rot,
                                rate = OrbitStepRate.fromName(ro.optString("rt", defaultsRings[i].rate.name)),
                                midiNote = ro.optInt("n", defaultsRings[i].midiNote).coerceIn(24, 96),
                                melodicMode = ro.optBoolean("m", false),
                                octaveOffset = ro.optInt("o", 0).coerceIn(-2, 2),
                                probability = ro.optDouble("p", 1.0).toFloat().coerceIn(0f, 1f),
                                ratchetChance = ro.optDouble("rc", 0.0).toFloat().coerceIn(0f, 1f),
                                ratchetCount = ro.optInt("rn", 3).coerceIn(2, 4),
                                velMin = vn,
                                velMax = vx,
                                gateLength = ro.optDouble("g", 0.55).toFloat().coerceIn(0.1f, 1f),
                                manualToggleMask = ro.optInt("mk", 0)
                            )
                        )
                    } else {
                        parsedRings.add(defaultsRings[i])
                    }
                }

                val defaultGrid = defaultFugueGrid()
                val gArr = obj.optJSONArray("fg")
                val parsedGrid = List(16) { i ->
                    if (gArr != null && i < gArr.length()) gArr.optInt(i, 0) and 0xFFF else defaultGrid[i]
                }

                val defaultPh = FuguePlayheadConfig.defaultPlayheads()
                val pArr = obj.optJSONArray("ph")
                val parsedPh = List(4) { i ->
                    val po = pArr?.optJSONObject(i)
                    if (po != null) {
                        FuguePlayheadConfig(
                            enabled = po.optBoolean("e", defaultPh[i].enabled),
                            locked = po.optBoolean("l", false),
                            direction = FugueDirection.fromName(po.optString("d", defaultPh[i].direction.name)),
                            speed = FugueSpeed.fromName(po.optString("sp", defaultPh[i].speed.name)),
                            pitchOffsetSemitones = po.optInt("po", defaultPh[i].pitchOffsetSemitones).coerceIn(-24, 24),
                            startStep = po.optInt("st", defaultPh[i].startStep).coerceIn(0, 15),
                            probability = po.optDouble("p", 1.0).toFloat().coerceIn(0f, 1f),
                            velocity = po.optDouble("v", 0.85).toFloat().coerceIn(0.2f, 1f)
                        )
                    } else {
                        defaultPh[i]
                    }
                }

                AuraOrbitTrackConfig(
                    enabled = obj.optBoolean("en", false),
                    mode = OrbitMode.fromName(obj.optString("md", OrbitMode.RINGS.name)),
                    presetId = obj.optString("pr", "tresillo_phonk"),
                    rootNote = obj.optInt("rt", 0).coerceIn(0, 11),
                    scaleId = obj.optString("sc", "natural_minor"),
                    swing = obj.optDouble("sw", 0.0).toFloat().coerceIn(0f, 0.75f),
                    humanizeMs = obj.optDouble("hm", 0.0).toFloat().coerceIn(0f, 15f),
                    rings = parsedRings,
                    fugueGrid = parsedGrid,
                    playheads = parsedPh
                )
            } catch (_: Throwable) {
                AuraOrbitTrackConfig()
            }
        }
    }
}

/**
 * Flat, primitive-array compiled snapshot for zero-allocation real-time execution on the audio thread.
 */
class CompiledAuraOrbitConfig(
    val enabled: Boolean,
    val modeOrdinal: Int, // 0 = RINGS, 1 = FUGUE
    val rootNote: Int,
    val scaleIntervals: IntArray, // e.g. [0, 2, 3, 5, 7, 8, 10]
    val scaleSize: Int,
    val swing: Float,
    val humanizeMs: Float,
    // Rings (length 4)
    val ringEnabled: BooleanArray,
    val ringSteps: IntArray,
    val ringHits: IntArray,
    val ringRotate: IntArray,
    val ringStepBeats: DoubleArray,
    val ringMidiNote: IntArray,
    val ringMelodic: BooleanArray,
    val ringOctaveOffset: IntArray,
    val ringProb: FloatArray,
    val ringRatchetChance: FloatArray,
    val ringRatchetCount: IntArray,
    val ringVelMin: FloatArray,
    val ringVelMax: FloatArray,
    val ringGate: FloatArray,
    val ringManualMask: IntArray,
    // Fugue grid (length 16, 12-bit degree masks) & 4 playheads
    val fugueGrid: IntArray,
    val fugueRowPitches: IntArray, // Precomputed 12 MIDI pitches for degree rows 0..11!
    val phEnabled: BooleanArray,
    val phDirOrdinal: IntArray, // 0=FWD, 1=REV, 2=PEND
    val phSpeedMult: DoubleArray,
    val phPitchOffset: IntArray,
    val phStartStep: IntArray,
    val phProb: FloatArray,
    val phVel: FloatArray
) {
    companion object {
        val DISABLED = compile(AuraOrbitTrackConfig(enabled = false))

        fun compile(json: String?): CompiledAuraOrbitConfig {
            if (json.isNullOrBlank()) return DISABLED
            val cfg = AuraOrbitTrackConfig.fromJson(json)
            if (!cfg.enabled) return DISABLED
            return compile(cfg)
        }

        fun compile(cfg: AuraOrbitTrackConfig): CompiledAuraOrbitConfig {
            val scaleDef = ScaleCatalog.findById(cfg.scaleId)
            val rawIntervals = if (scaleDef.intervals.isEmpty()) listOf(0, 2, 3, 5, 7, 8, 10) else scaleDef.intervals.sorted()
            val scaleArr = IntArray(rawIntervals.size) { rawIntervals[it] }
            val scaleLen = scaleArr.size.coerceAtLeast(1)

            // Precompute 12 scale-locked MIDI pitches starting at C3 (48) + rootNote
            val fuguePitches = IntArray(12) { deg ->
                val oct = deg / scaleLen
                val interval = scaleArr[deg % scaleLen]
                (48 + cfg.rootNote + oct * 12 + interval).coerceIn(24, 108)
            }

            val rings = cfg.normalizedRings()
            val grid = cfg.normalizedFugueGrid()
            val phs = cfg.normalizedPlayheads()

            return CompiledAuraOrbitConfig(
                enabled = cfg.enabled,
                modeOrdinal = if (cfg.mode == OrbitMode.FUGUE) 1 else 0,
                rootNote = cfg.rootNote.coerceIn(0, 11),
                scaleIntervals = scaleArr,
                scaleSize = scaleLen,
                swing = cfg.swing.coerceIn(0f, 0.75f),
                humanizeMs = cfg.humanizeMs.coerceIn(0f, 15f),
                ringEnabled = BooleanArray(4) { rings[it].enabled },
                ringSteps = IntArray(4) { rings[it].steps.coerceIn(1, 32) },
                ringHits = IntArray(4) { rings[it].hits.coerceIn(0, rings[it].steps.coerceIn(1, 32)) },
                ringRotate = IntArray(4) { rings[it].rotate.coerceIn(0, (rings[it].steps - 1).coerceAtLeast(0)) },
                ringStepBeats = DoubleArray(4) { rings[it].rate.stepBeats },
                ringMidiNote = IntArray(4) { rings[it].midiNote.coerceIn(24, 96) },
                ringMelodic = BooleanArray(4) { rings[it].melodicMode },
                ringOctaveOffset = IntArray(4) { rings[it].octaveOffset.coerceIn(-2, 2) },
                ringProb = FloatArray(4) { rings[it].probability.coerceIn(0f, 1f) },
                ringRatchetChance = FloatArray(4) { rings[it].ratchetChance.coerceIn(0f, 1f) },
                ringRatchetCount = IntArray(4) { rings[it].ratchetCount.coerceIn(2, 4) },
                ringVelMin = FloatArray(4) { rings[it].velMin.coerceIn(0.1f, 1f) },
                ringVelMax = FloatArray(4) { rings[it].velMax.coerceIn(rings[it].velMin.coerceIn(0.1f, 1f), 1f) },
                ringGate = FloatArray(4) { rings[it].gateLength.coerceIn(0.1f, 1f) },
                ringManualMask = IntArray(4) { rings[it].manualToggleMask },
                fugueGrid = IntArray(16) { grid[it] and 0xFFF },
                fugueRowPitches = fuguePitches,
                phEnabled = BooleanArray(4) { phs[it].enabled },
                phDirOrdinal = IntArray(4) { phs[it].direction.ordinal },
                phSpeedMult = DoubleArray(4) { phs[it].speed.multiplier },
                phPitchOffset = IntArray(4) { phs[it].pitchOffsetSemitones },
                phStartStep = IntArray(4) { phs[it].startStep.coerceIn(0, 15) },
                phProb = FloatArray(4) { phs[it].probability.coerceIn(0f, 1f) },
                phVel = FloatArray(4) { phs[it].velocity.coerceIn(0.2f, 1f) }
            )
        }
    }
}

enum class OrbitPresetCategory(val labelRu: String) {
    RINGS_DRUMS("Rings · Ударные"),
    RINGS_MELODIC("Rings · Мелодия"),
    FUGUE_MELODIC("Fugue · Полифония")
}

data class AuraOrbitPreset(
    val id: String,
    val name: String,
    val category: OrbitPresetCategory,
    val config: AuraOrbitTrackConfig
)

object AuraOrbitPresetCatalog {
    private fun gridFromPairs(vararg stepDeg: Pair<Int, Int>): List<Int> {
        val arr = IntArray(16)
        stepDeg.forEach { (step, deg) ->
            if (step in 0..15 && deg in 0..11) {
                arr[step] = arr[step] or (1 shl deg)
            }
        }
        return arr.toList()
    }

    val PRESETS: List<AuraOrbitPreset> = listOf(
        // ==================== [Rings — Drums] ====================
        AuraOrbitPreset(
            id = "tresillo_phonk",
            name = "Tresillo Phonk",
            category = OrbitPresetCategory.RINGS_DRUMS,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.RINGS,
                presetId = "tresillo_phonk",
                rootNote = 0,
                scaleId = "natural_minor",
                swing = 0.08f,
                humanizeMs = 2.0f,
                rings = listOf(
                    OrbitRingConfig(enabled = true, steps = 8, hits = 3, rotate = 0, rate = OrbitStepRate.Q_1_8, midiNote = 36, velMin = 0.88f, velMax = 1.0f, gateLength = 0.50f),
                    OrbitRingConfig(enabled = true, steps = 8, hits = 2, rotate = 2, rate = OrbitStepRate.Q_1_8, midiNote = 38, velMin = 0.82f, velMax = 0.96f, gateLength = 0.45f),
                    OrbitRingConfig(enabled = true, steps = 16, hits = 11, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 42, ratchetChance = 0.25f, ratchetCount = 3, velMin = 0.50f, velMax = 0.86f, gateLength = 0.35f),
                    OrbitRingConfig(enabled = true, steps = 16, hits = 5, rotate = 1, rate = OrbitStepRate.Q_1_16, midiNote = 46, velMin = 0.55f, velMax = 0.82f, gateLength = 0.45f)
                )
            )
        ),
        AuraOrbitPreset(
            id = "trap_hihat_rolls",
            name = "Trap Hi-Hat Rolls",
            category = OrbitPresetCategory.RINGS_DRUMS,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.RINGS,
                presetId = "trap_hihat_rolls",
                rootNote = 0,
                scaleId = "natural_minor",
                swing = 0.04f,
                humanizeMs = 1.5f,
                rings = listOf(
                    OrbitRingConfig(enabled = true, steps = 16, hits = 3, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 36, velMin = 0.90f, velMax = 1.0f, gateLength = 0.55f),
                    OrbitRingConfig(enabled = true, steps = 16, hits = 2, rotate = 4, rate = OrbitStepRate.Q_1_16, midiNote = 38, velMin = 0.86f, velMax = 0.98f, gateLength = 0.45f),
                    OrbitRingConfig(enabled = true, steps = 16, hits = 13, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 42, ratchetChance = 0.45f, ratchetCount = 3, velMin = 0.42f, velMax = 0.88f, gateLength = 0.30f),
                    OrbitRingConfig(enabled = true, steps = 12, hits = 3, rotate = 2, rate = OrbitStepRate.Q_1_16, midiNote = 46, probability = 0.60f, ratchetChance = 0.20f, ratchetCount = 4, velMin = 0.55f, velMax = 0.84f, gateLength = 0.50f)
                )
            )
        ),
        AuraOrbitPreset(
            id = "techno_polyrhythm",
            name = "Techno Polyrhythm",
            category = OrbitPresetCategory.RINGS_DRUMS,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.RINGS,
                presetId = "techno_polyrhythm",
                rootNote = 9,
                scaleId = "phrygian",
                swing = 0.0f,
                humanizeMs = 1.0f,
                rings = listOf(
                    OrbitRingConfig(enabled = true, steps = 16, hits = 4, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 36, velMin = 0.92f, velMax = 1.0f, gateLength = 0.50f),
                    OrbitRingConfig(enabled = true, steps = 7, hits = 5, rotate = 1, rate = OrbitStepRate.Q_1_16, midiNote = 42, velMin = 0.55f, velMax = 0.85f, gateLength = 0.32f),
                    OrbitRingConfig(enabled = true, steps = 5, hits = 3, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 45, velMin = 0.60f, velMax = 0.88f, gateLength = 0.40f),
                    OrbitRingConfig(enabled = true, steps = 11, hits = 4, rotate = 3, rate = OrbitStepRate.Q_1_16, midiNote = 37, probability = 0.75f, velMin = 0.58f, velMax = 0.86f, gateLength = 0.35f)
                )
            )
        ),
        AuraOrbitPreset(
            id = "afrobeat_bounce",
            name = "Afrobeat Bounce",
            category = OrbitPresetCategory.RINGS_DRUMS,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.RINGS,
                presetId = "afrobeat_bounce",
                rootNote = 2,
                scaleId = "dorian",
                swing = 0.35f,
                humanizeMs = 4.0f,
                rings = listOf(
                    OrbitRingConfig(enabled = true, steps = 8, hits = 3, rotate = 0, rate = OrbitStepRate.Q_1_8, midiNote = 36, velMin = 0.84f, velMax = 0.98f, gateLength = 0.50f),
                    OrbitRingConfig(enabled = true, steps = 16, hits = 5, rotate = 2, rate = OrbitStepRate.Q_1_16, midiNote = 38, velMin = 0.70f, velMax = 0.92f, gateLength = 0.40f),
                    OrbitRingConfig(enabled = true, steps = 16, hits = 7, rotate = 1, rate = OrbitStepRate.Q_1_16, midiNote = 42, velMin = 0.45f, velMax = 0.78f, gateLength = 0.30f),
                    OrbitRingConfig(enabled = true, steps = 12, hits = 3, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 48, velMin = 0.62f, velMax = 0.86f, gateLength = 0.42f)
                )
            )
        ),
        AuraOrbitPreset(
            id = "uk_drill_bounce",
            name = "UK Drill Bounce",
            category = OrbitPresetCategory.RINGS_DRUMS,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.RINGS,
                presetId = "uk_drill_bounce",
                rootNote = 0,
                scaleId = "natural_minor",
                swing = 0.14f,
                humanizeMs = 2.5f,
                rings = listOf(
                    OrbitRingConfig(enabled = true, steps = 16, hits = 3, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 36, velMin = 0.90f, velMax = 1.0f, gateLength = 0.50f),
                    OrbitRingConfig(enabled = true, steps = 16, hits = 2, rotate = 6, rate = OrbitStepRate.Q_1_16, midiNote = 38, velMin = 0.86f, velMax = 0.98f, gateLength = 0.42f),
                    OrbitRingConfig(enabled = true, steps = 16, hits = 7, rotate = 0, rate = OrbitStepRate.Q_1_8T, midiNote = 42, ratchetChance = 0.38f, ratchetCount = 3, velMin = 0.50f, velMax = 0.88f, gateLength = 0.30f),
                    OrbitRingConfig(enabled = true, steps = 12, hits = 5, rotate = 3, rate = OrbitStepRate.Q_1_16, midiNote = 46, probability = 0.82f, velMin = 0.56f, velMax = 0.84f, gateLength = 0.38f)
                )
            )
        ),
        AuraOrbitPreset(
            id = "jungle_break",
            name = "Jungle Break",
            category = OrbitPresetCategory.RINGS_DRUMS,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.RINGS,
                presetId = "jungle_break",
                rootNote = 0,
                scaleId = "natural_minor",
                swing = 0.10f,
                humanizeMs = 2.0f,
                rings = listOf(
                    OrbitRingConfig(enabled = true, steps = 16, hits = 5, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 36, velMin = 0.82f, velMax = 1.0f, gateLength = 0.45f),
                    OrbitRingConfig(enabled = true, steps = 16, hits = 7, rotate = 2, rate = OrbitStepRate.Q_1_16, midiNote = 38, ratchetChance = 0.22f, ratchetCount = 2, velMin = 0.62f, velMax = 0.96f, gateLength = 0.38f),
                    OrbitRingConfig(enabled = true, steps = 8, hits = 3, rotate = 1, rate = OrbitStepRate.Q_1_32, midiNote = 42, ratchetChance = 0.30f, ratchetCount = 2, velMin = 0.45f, velMax = 0.84f, gateLength = 0.28f),
                    OrbitRingConfig(enabled = true, steps = 16, hits = 5, rotate = 5, rate = OrbitStepRate.Q_1_32, midiNote = 46, probability = 0.72f, velMin = 0.52f, velMax = 0.85f, gateLength = 0.32f)
                )
            )
        ),
        AuraOrbitPreset(
            id = "minimal_glitch",
            name = "Minimal Glitch",
            category = OrbitPresetCategory.RINGS_DRUMS,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.RINGS,
                presetId = "minimal_glitch",
                rootNote = 0,
                scaleId = "minor_pentatonic",
                swing = 0.18f,
                humanizeMs = 8.0f,
                rings = listOf(
                    OrbitRingConfig(enabled = true, steps = 7, hits = 3, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 36, probability = 0.65f, velMin = 0.65f, velMax = 0.92f, gateLength = 0.40f),
                    OrbitRingConfig(enabled = true, steps = 9, hits = 4, rotate = 2, rate = OrbitStepRate.Q_1_16, midiNote = 38, probability = 0.55f, ratchetChance = 0.20f, ratchetCount = 3, velMin = 0.48f, velMax = 0.82f, gateLength = 0.30f),
                    OrbitRingConfig(enabled = true, steps = 13, hits = 6, rotate = 4, rate = OrbitStepRate.Q_1_16, midiNote = 42, probability = 0.50f, ratchetChance = 0.25f, ratchetCount = 4, velMin = 0.38f, velMax = 0.76f, gateLength = 0.25f),
                    OrbitRingConfig(enabled = true, steps = 15, hits = 5, rotate = 1, rate = OrbitStepRate.Q_1_16, midiNote = 46, probability = 0.45f, velMin = 0.42f, velMax = 0.80f, gateLength = 0.35f)
                )
            )
        ),

        // ==================== [Rings — Melodic] ====================
        AuraOrbitPreset(
            id = "acid_polymeter",
            name = "Acid Polymeter",
            category = OrbitPresetCategory.RINGS_MELODIC,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.RINGS,
                presetId = "acid_polymeter",
                rootNote = 9, // A Minor
                scaleId = "natural_minor",
                swing = 0.12f,
                humanizeMs = 1.5f,
                rings = listOf(
                    OrbitRingConfig(enabled = true, steps = 5, hits = 3, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 36, melodicMode = true, octaveOffset = -1, velMin = 0.78f, velMax = 0.98f, gateLength = 0.62f),
                    OrbitRingConfig(enabled = true, steps = 8, hits = 5, rotate = 1, rate = OrbitStepRate.Q_1_16, midiNote = 48, melodicMode = true, octaveOffset = 0, velMin = 0.65f, velMax = 0.92f, gateLength = 0.55f),
                    OrbitRingConfig(enabled = true, steps = 12, hits = 7, rotate = 3, rate = OrbitStepRate.Q_1_16, midiNote = 60, melodicMode = true, octaveOffset = 1, probability = 0.85f, velMin = 0.55f, velMax = 0.86f, gateLength = 0.48f),
                    OrbitRingConfig(enabled = false, steps = 16, hits = 4, rotate = 2, rate = OrbitStepRate.Q_1_8, midiNote = 60, melodicMode = true, octaveOffset = 1, probability = 0.60f, velMin = 0.50f, velMax = 0.80f, gateLength = 0.70f)
                )
            )
        ),
        AuraOrbitPreset(
            id = "cyberpunk_arp",
            name = "Cyberpunk Arp",
            category = OrbitPresetCategory.RINGS_MELODIC,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.RINGS,
                presetId = "cyberpunk_arp",
                rootNote = 4, // E Phrygian
                scaleId = "phrygian",
                swing = 0.0f,
                humanizeMs = 1.0f,
                rings = listOf(
                    OrbitRingConfig(enabled = true, steps = 16, hits = 11, rotate = 0, rate = OrbitStepRate.Q_1_16, midiNote = 48, melodicMode = true, octaveOffset = -1, ratchetChance = 0.18f, ratchetCount = 2, velMin = 0.75f, velMax = 0.96f, gateLength = 0.50f),
                    OrbitRingConfig(enabled = true, steps = 12, hits = 7, rotate = 2, rate = OrbitStepRate.Q_1_8T, midiNote = 60, melodicMode = true, octaveOffset = 0, ratchetChance = 0.28f, ratchetCount = 3, velMin = 0.62f, velMax = 0.90f, gateLength = 0.45f),
                    OrbitRingConfig(enabled = true, steps = 9, hits = 4, rotate = 1, rate = OrbitStepRate.Q_1_16, midiNote = 72, melodicMode = true, octaveOffset = 1, probability = 0.80f, ratchetChance = 0.22f, ratchetCount = 2, velMin = 0.54f, velMax = 0.86f, gateLength = 0.42f),
                    OrbitRingConfig(enabled = true, steps = 8, hits = 3, rotate = 0, rate = OrbitStepRate.Q_1_8, midiNote = 36, melodicMode = true, octaveOffset = -2, velMin = 0.84f, velMax = 0.98f, gateLength = 0.75f)
                )
            )
        ),

        // ==================== [Fugue — Melodic] ====================
        AuraOrbitPreset(
            id = "noir_canon",
            name = "Noir Canon",
            category = OrbitPresetCategory.FUGUE_MELODIC,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.FUGUE,
                presetId = "noir_canon",
                rootNote = 0, // C Harmonic Minor
                scaleId = "harmonic_minor",
                swing = 0.04f,
                humanizeMs = 3.5f,
                fugueGrid = gridFromPairs(
                    0 to 0, 2 to 2, 4 to 4, 6 to 5,
                    8 to 7, 10 to 6, 12 to 4, 14 to 2
                ),
                playheads = listOf(
                    FuguePlayheadConfig(enabled = true, direction = FugueDirection.FORWARD, speed = FugueSpeed.X_1_0, pitchOffsetSemitones = 0, startStep = 0, probability = 1.0f, velocity = 0.86f),
                    FuguePlayheadConfig(enabled = true, direction = FugueDirection.FORWARD, speed = FugueSpeed.X_0_5, pitchOffsetSemitones = -12, startStep = 0, probability = 1.0f, velocity = 0.80f),
                    FuguePlayheadConfig(enabled = true, direction = FugueDirection.REVERSE, speed = FugueSpeed.X_1_0, pitchOffsetSemitones = 12, startStep = 0, probability = 0.88f, velocity = 0.70f),
                    FuguePlayheadConfig(enabled = false, direction = FugueDirection.PENDULUM, speed = FugueSpeed.X_0_5, pitchOffsetSemitones = 7, startStep = 4, probability = 0.65f, velocity = 0.62f)
                )
            )
        ),
        AuraOrbitPreset(
            id = "ambient_shimmer",
            name = "Ambient Shimmer",
            category = OrbitPresetCategory.FUGUE_MELODIC,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.FUGUE,
                presetId = "ambient_shimmer",
                rootNote = 2, // D Dorian
                scaleId = "dorian",
                swing = 0.0f,
                humanizeMs = 6.0f,
                fugueGrid = gridFromPairs(
                    0 to 0, 3 to 4, 5 to 6, 8 to 7,
                    10 to 9, 13 to 4, 15 to 2
                ),
                playheads = listOf(
                    FuguePlayheadConfig(enabled = true, direction = FugueDirection.FORWARD, speed = FugueSpeed.X_0_5, pitchOffsetSemitones = 0, startStep = 0, probability = 0.95f, velocity = 0.76f),
                    FuguePlayheadConfig(enabled = true, direction = FugueDirection.PENDULUM, speed = FugueSpeed.X_0_25, pitchOffsetSemitones = -12, startStep = 0, probability = 1.0f, velocity = 0.72f),
                    FuguePlayheadConfig(enabled = true, direction = FugueDirection.REVERSE, speed = FugueSpeed.X_0_5, pitchOffsetSemitones = 7, startStep = 8, probability = 0.65f, velocity = 0.64f),
                    FuguePlayheadConfig(enabled = false, direction = FugueDirection.FORWARD, speed = FugueSpeed.X_0_25, pitchOffsetSemitones = 12, startStep = 4, probability = 0.55f, velocity = 0.58f)
                )
            )
        ),
        AuraOrbitPreset(
            id = "glitch_bach",
            name = "Glitch Bach",
            category = OrbitPresetCategory.FUGUE_MELODIC,
            config = AuraOrbitTrackConfig(
                enabled = true,
                mode = OrbitMode.FUGUE,
                presetId = "glitch_bach",
                rootNote = 9, // A Natural Minor
                scaleId = "natural_minor",
                swing = 0.06f,
                humanizeMs = 2.0f,
                fugueGrid = gridFromPairs(
                    0 to 0, 1 to 2, 2 to 4, 4 to 7,
                    6 to 5, 8 to 4, 10 to 3, 12 to 2, 14 to 6
                ),
                playheads = listOf(
                    FuguePlayheadConfig(enabled = true, direction = FugueDirection.FORWARD, speed = FugueSpeed.X_1_0, pitchOffsetSemitones = 0, startStep = 0, probability = 0.95f, velocity = 0.88f),
                    FuguePlayheadConfig(enabled = true, direction = FugueDirection.FORWARD, speed = FugueSpeed.X_2_0, pitchOffsetSemitones = 7, startStep = 4, probability = 0.78f, velocity = 0.72f),
                    FuguePlayheadConfig(enabled = true, direction = FugueDirection.REVERSE, speed = FugueSpeed.X_1_0, pitchOffsetSemitones = -12, startStep = 8, probability = 0.90f, velocity = 0.82f),
                    FuguePlayheadConfig(enabled = true, direction = FugueDirection.PENDULUM, speed = FugueSpeed.X_2_0, pitchOffsetSemitones = 12, startStep = 12, probability = 0.62f, velocity = 0.66f)
                )
            )
        )
    )

    fun findById(id: String): AuraOrbitPreset =
        PRESETS.firstOrNull { it.id == id } ?: PRESETS.first()
}

data class BakedOrbitNote(
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Int
)

/**
 * UI state for AuraOrbit (kept outside `StudioUiState` to avoid recomposing the whole DAW).
 */
data class AuraOrbitState(
    val config: AuraOrbitTrackConfig = AuraOrbitTrackConfig(),
    val selectedIndex: Int = 0, // 0..3 (selected Ring in RINGS mode or selected Playhead in FUGUE mode)
    val showAutoBypassPrompt: Boolean = false,
    val lastDumpedBars: Int = 4,
    val lastDumpedNoteCount: Int = 0
)
