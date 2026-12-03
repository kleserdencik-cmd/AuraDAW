package com.example.plugins.wavetable

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Result of parsing a real `.vital` JSON preset or `.wav` Serum/Vital wavetable.
 */
data class VitalImportResult(
    val name: String,
    val params: Map<String, Float>,
    val osc1Table: MipMappedWavetable? = null,
    val osc2Table: MipMappedWavetable? = null
)

/**
 * Pure-Kotlin importer for real Vital (`.vital` JSON) presets and Serum/Vital `.wav` wavetables.
 *
 * - Parses `.vital` `settings`, `modulations`, `lfos`, and `wavetables` (`wave_data` Float32[2048]
 *   and `audio_file` Base64 WAV), with safe fallbacks for any unsupported exotic modifiers.
 * - Parses 16-bit PCM, 24-bit PCM, 32-bit PCM, and 32-bit IEEE Float `.wav` wavetables into
 *   normalized 2048-sample frames (up to 64 frames) with 8-level Radix-2 FFT mip-maps.
 */
object VitalPresetImporter {

    private const val MAX_JSON_BYTES = 12 * 1024 * 1024 // 12 MB safety guard

    fun importVitalFile(file: File): VitalImportResult? {
        if (!file.exists() || !file.isFile || file.length() <= 0L || file.length() > MAX_JSON_BYTES) return null
        return try {
            val text = file.readText(Charsets.UTF_8)
            parseVitalJson(text, file.nameWithoutExtension.ifBlank { "Vital Preset" }, file.absolutePath)
        } catch (_: Throwable) {
            null
        }
    }

    fun parseVitalJson(
        jsonText: String,
        fallbackName: String = "Vital Preset",
        cachePathPrefix: String? = null
    ): VitalImportResult? {
        val root = try {
            JSONObject(jsonText)
        } catch (_: Throwable) {
            return null
        }

        val presetName = root.optString("preset_name", "").ifBlank { fallbackName }
        val settings = root.optJSONObject("settings") ?: JSONObject()
        val params = LinkedHashMap<String, Float>(AuraWaveParams.defaultParams())

        // 1. Oscillators 1 & 2
        mapVitalOsc(settings, 1, params)
        mapVitalOsc(settings, 2, params)

        // Osc 3 -> Sub oscillator fallback if enabled
        if (settings.optDouble("osc_3_on", 0.0) > 0.5) {
            params[AuraWaveParams.SUB_LEVEL] = settings.optDouble("osc_3_level", 0.4).toFloat().coerceIn(0f, 1f)
            val oct = (settings.optDouble("osc_3_transpose", -12.0) / 12.0).roundToInt().coerceIn(-2, 0)
            params[AuraWaveParams.SUB_OCT] = oct.toFloat()
        }

        // Sample / Noise
        if (settings.optDouble("sample_on", 0.0) > 0.5) {
            params[AuraWaveParams.NOISE_LEVEL] = settings.optDouble("sample_level", 0.25).toFloat().coerceIn(0f, 0.8f)
        }

        // 2. Filter 1 (Cytomic SVF)
        val fltOn = settings.optDouble("filter_1_on", 1.0) > 0.5
        if (fltOn) {
            // Vital stores filter_1_cutoff in MIDI note units (~8..136)
            val vitalCutoffNote = settings.optDouble("filter_1_cutoff", 96.0).toFloat()
            val normCut = ((vitalCutoffNote - 8f) / 128f).coerceIn(0.02f, 1f)
            params[AuraWaveParams.CUTOFF] = normCut
            params[AuraWaveParams.RESONANCE] = settings.optDouble("filter_1_resonance", 0.15).toFloat().coerceIn(0f, 0.95f)
            val driveDb = settings.optDouble("filter_1_drive", 0.0).toFloat()
            params[AuraWaveParams.FLT_DRIVE] = (driveDb / 20f).coerceIn(0f, 1f)
            params[AuraWaveParams.FLT_KEYTRACK] = settings.optDouble("filter_1_keytrack", 0.0).toFloat().coerceIn(0f, 1f)

            val blend = settings.optDouble("filter_1_blend", 0.0).toFloat()
            val style = settings.optInt("filter_1_style", 0)
            params[AuraWaveParams.FLT_TYPE] = when {
                blend > 1.5f -> 3f // HP 12
                blend > 0.65f -> 2f // BP 12
                style == 1 -> 1f // LP 24
                else -> 0f // LP 12
            }
        } else {
            params[AuraWaveParams.CUTOFF] = 1f
            params[AuraWaveParams.RESONANCE] = 0f
        }

        // 3. Envelopes 1 & 2 (Vital stores times as power-4 normalized values or seconds)
        mapVitalEnv(settings, 1, params, AuraWaveParams.ENV1_ATK, AuraWaveParams.ENV1_DEC, AuraWaveParams.ENV1_SUS, AuraWaveParams.ENV1_REL)
        mapVitalEnv(settings, 2, params, AuraWaveParams.ENV2_ATK, AuraWaveParams.ENV2_DEC, AuraWaveParams.ENV2_SUS, AuraWaveParams.ENV2_REL)

        // 4. LFO 1 & 2 settings + drawable shapes
        mapVitalLfo(settings, 1, params, AuraWaveParams.LFO1_SYNC, AuraWaveParams.LFO1_RATE, AuraWaveParams.LFO1_TRIG)
        mapVitalLfo(settings, 2, params, AuraWaveParams.LFO2_SYNC, AuraWaveParams.LFO2_RATE, AuraWaveParams.LFO2_TRIG)

        val lfosArr = settings.optJSONArray("lfos") ?: root.optJSONArray("lfos")
        if (lfosArr != null) {
            for (lfoIdx in 0 until minOf(2, lfosArr.length())) {
                val lfoObj = lfosArr.optJSONObject(lfoIdx) ?: continue
                val sampled = sampleVitalLfoCurve(lfoObj)
                if (sampled != null) {
                    val prefix = if (lfoIdx == 0) "lfo1_p" else "lfo2_p"
                    val shapeKey = if (lfoIdx == 0) AuraWaveParams.LFO1_SHAPE else AuraWaveParams.LFO2_SHAPE
                    params[shapeKey] = 6f // Custom curve
                    for (i in 0 until 64) {
                        params["$prefix$i"] = sampled[i]
                    }
                }
            }
        }

        // 5. Poly / Mono & Portamento
        val polyphony = settings.optDouble("polyphony", 8.0)
        params[AuraWaveParams.MONO_MODE] = if (polyphony <= 1.5) 1f else 0f
        val porta = settings.optDouble("portamento_time", -10.0).toFloat()
        params[AuraWaveParams.GLIDE] = if (porta <= -9f) 0f else ((porta + 10f) / 10f).coerceIn(0f, 1f)

        // 6. Built-in FX (Chorus -> Hyper/Dimension, Distortion -> Distortion)
        if (settings.optDouble("chorus_on", 0.0) > 0.5) {
            params[AuraWaveParams.HYPER_MIX] = settings.optDouble("chorus_dry_wet", 0.35).toFloat().coerceIn(0f, 1f)
            params[AuraWaveParams.HYPER_DIM] = 0.45f
        }
        if (settings.optDouble("distortion_on", 0.0) > 0.5) {
            val dDrive = settings.optDouble("distortion_drive", 0.0).toFloat()
            params[AuraWaveParams.DIST_DRIVE] = ((dDrive + 30f) / 60f).coerceIn(0.1f, 1f)
            params[AuraWaveParams.DIST_MIX] = settings.optDouble("distortion_mix", 0.5).toFloat().coerceIn(0f, 1f)
            val dType = settings.optInt("distortion_type", 0)
            params[AuraWaveParams.DIST_TYPE] = when (dType) {
                0 -> 0f // Soft clip / Tube
                1 -> 1f // Hard clip
                else -> 2f // Fold / linear fold / sine fold
            }
        }

        // 7. Modulations (up to 6 matrix slots + direct Env2->Cutoff)
        val modsArr = settings.optJSONArray("modulations") ?: root.optJSONArray("modulations")
        if (modsArr != null) {
            var slot = 1
            for (i in 0 until modsArr.length()) {
                val m = modsArr.optJSONObject(i) ?: continue
                val srcName = m.optString("source", "")
                val dstName = m.optString("destination", "")
                if (srcName.isBlank() || dstName.isBlank()) continue
                val amtKey = "modulation_${i + 1}_amount"
                val amount = settings.optDouble(amtKey, m.optDouble("amount", 0.0)).toFloat().coerceIn(-1f, 1f)
                if (kotlin.math.abs(amount) < 0.005f) continue

                if (srcName == "env_2" && dstName == "filter_1_cutoff") {
                    params[AuraWaveParams.FLT_ENV2] = amount
                    continue
                }
                if (slot > 6) break
                val srcCode = mapVitalModSource(srcName)
                val dstCode = mapVitalModDestination(dstName)
                if (srcCode > 0 && dstCode >= 0) {
                    params["mod${slot}_src"] = srcCode.toFloat()
                    params["mod${slot}_dst"] = dstCode.toFloat()
                    params["mod${slot}_amt"] = amount
                    if (srcCode == 1 && slot == 1) {
                        params[AuraWaveParams.LFO1_MOD] = kotlin.math.abs(amount).coerceIn(0f, 1f)
                    }
                    slot++
                }
            }
        }

        // 8. Embedded Wavetables (`wavetables` array)
        var osc1Table: MipMappedWavetable? = null
        var osc2Table: MipMappedWavetable? = null
        val wtArr = settings.optJSONArray("wavetables") ?: root.optJSONArray("wavetables")
        if (wtArr != null) {
            if (wtArr.length() >= 1) {
                wtArr.optJSONObject(0)?.let { wtObj ->
                    val wtId = cachePathPrefix?.let { "$it#osc1" } ?: "vital_osc1_$presetName"
                    osc1Table = extractVitalWavetable(wtObj, wtId, wtObj.optString("name", "$presetName WT1"))
                    osc1Table?.let { if (cachePathPrefix != null) AuraWavetableBank.putCustom(wtId, it) }
                }
            }
            if (wtArr.length() >= 2) {
                wtArr.optJSONObject(1)?.let { wtObj ->
                    val wtId = cachePathPrefix?.let { "$it#osc2" } ?: "vital_osc2_$presetName"
                    osc2Table = extractVitalWavetable(wtObj, wtId, wtObj.optString("name", "$presetName WT2"))
                    osc2Table?.let { if (cachePathPrefix != null) AuraWavetableBank.putCustom(wtId, it) }
                }
            }
        }

        return VitalImportResult(
            name = presetName,
            params = params,
            osc1Table = osc1Table,
            osc2Table = osc2Table
        )
    }

    private fun mapVitalOsc(settings: JSONObject, oscNum: Int, params: MutableMap<String, Float>) {
        val p = "osc_$oscNum"
        val isOsc1 = oscNum == 1
        val onKey = if (isOsc1) AuraWaveParams.OSC1_ON else AuraWaveParams.OSC2_ON
        val posKey = if (isOsc1) AuraWaveParams.OSC1_POS else AuraWaveParams.OSC2_POS
        val octKey = if (isOsc1) AuraWaveParams.OSC1_OCT else AuraWaveParams.OSC2_OCT
        val semiKey = if (isOsc1) AuraWaveParams.OSC1_SEMI else AuraWaveParams.OSC2_SEMI
        val uniKey = if (isOsc1) AuraWaveParams.OSC1_UNI else AuraWaveParams.OSC2_UNI
        val detKey = if (isOsc1) AuraWaveParams.OSC1_DETUNE else AuraWaveParams.OSC2_DETUNE
        val sprKey = if (isOsc1) AuraWaveParams.OSC1_SPREAD else AuraWaveParams.OSC2_SPREAD
        val warpModeKey = if (isOsc1) AuraWaveParams.OSC1_WARP_MODE else AuraWaveParams.OSC2_WARP_MODE
        val warpKey = if (isOsc1) AuraWaveParams.OSC1_WARP else AuraWaveParams.OSC2_WARP
        val lvlKey = if (isOsc1) AuraWaveParams.OSC1_LEVEL else AuraWaveParams.OSC2_LEVEL
        val panKey = if (isOsc1) AuraWaveParams.OSC1_PAN else AuraWaveParams.OSC2_PAN

        val on = settings.optDouble("${p}_on", if (isOsc1) 1.0 else 0.0) > 0.5
        params[onKey] = if (on) 1f else 0f

        val waveFrame = settings.optDouble("${p}_wave_frame", 0.0).toFloat()
        params[posKey] = (waveFrame / 256f).coerceIn(0f, 1f)

        val transpose = settings.optDouble("${p}_transpose", 0.0).roundToInt()
        val oct = (transpose / 12).coerceIn(-2, 2)
        val semi = (transpose - oct * 12).coerceIn(-12, 12)
        params[octKey] = oct.toFloat()
        params[semiKey] = semi.toFloat()

        val voices = settings.optDouble("${p}_unison_voices", 1.0).roundToInt().coerceIn(1, 7)
        params[uniKey] = voices.toFloat()

        val detune = settings.optDouble("${p}_unison_detune", 2.0).toFloat()
        params[detKey] = (detune / 10f).coerceIn(0f, 1f)

        val spread = settings.optDouble("${p}_stereo_spread", 0.7).toFloat()
        params[sprKey] = spread.coerceIn(0f, 1f)

        val level = settings.optDouble("${p}_level", if (isOsc1) 0.75 else 0.5).toFloat()
        params[lvlKey] = level.coerceIn(0f, 1f)

        val pan = settings.optDouble("${p}_pan", 0.0).toFloat()
        params[panKey] = pan.coerceIn(-1f, 1f)

        val distType = settings.optInt("${p}_distortion_type", 0)
        val distAmt = settings.optDouble("${p}_distortion_amount", 0.5).toFloat()
        when (distType) {
            1 -> { // Sync
                params[warpModeKey] = 2f
                params[warpKey] = distAmt.coerceIn(0f, 1f)
            }
            2, 3 -> { // Formant / Quantize -> Bend fallback
                params[warpModeKey] = 1f
                params[warpKey] = distAmt.coerceIn(0f, 1f)
            }
            4 -> { // Bend
                params[warpModeKey] = 1f
                params[warpKey] = distAmt.coerceIn(0f, 1f)
            }
            6, 7, 8 -> { // Squeeze / Pulse width
                params[warpModeKey] = 3f
                params[warpKey] = distAmt.coerceIn(0f, 1f)
            }
            9, 10, 11 -> { // FM from Osc 2 / 1
                params[warpModeKey] = if (isOsc1) 4f else 1f
                params[warpKey] = distAmt.coerceIn(0f, 1f)
            }
            else -> {
                params[warpModeKey] = 0f
                params[warpKey] = 0f
            }
        }
    }

    private fun mapVitalEnv(
        settings: JSONObject,
        envNum: Int,
        params: MutableMap<String, Float>,
        atkKey: String,
        decKey: String,
        susKey: String,
        relKey: String
    ) {
        val p = "env_$envNum"
        // Vital stores env times as fourth root of seconds (0..~2.37 -> 0..32s). Map cleanly into 0..1.
        fun vitalTimeToNorm(raw: Double, fallback: Float): Float {
            if (!raw.isFinite() || raw < 0.0) return fallback
            val sec = raw.pow(4.0).coerceIn(0.001, 10.0)
            return ((sec / 3.5).pow(0.42)).toFloat().coerceIn(0.005f, 1f)
        }
        if (settings.has("${p}_attack")) params[atkKey] = vitalTimeToNorm(settings.optDouble("${p}_attack", 0.14), params[atkKey] ?: 0.02f)
        if (settings.has("${p}_decay")) params[decKey] = vitalTimeToNorm(settings.optDouble("${p}_decay", 0.8), params[decKey] ?: 0.35f)
        if (settings.has("${p}_sustain")) params[susKey] = settings.optDouble("${p}_sustain", 0.7).toFloat().coerceIn(0f, 1f)
        if (settings.has("${p}_release")) params[relKey] = vitalTimeToNorm(settings.optDouble("${p}_release", 0.55), params[relKey] ?: 0.28f)
    }

    private fun mapVitalLfo(
        settings: JSONObject,
        lfoNum: Int,
        params: MutableMap<String, Float>,
        syncKey: String,
        rateKey: String,
        trigKey: String
    ) {
        val p = "lfo_$lfoNum"
        val syncMode = settings.optInt("${p}_sync", 1)
        params[syncKey] = if (syncMode == 0) 0f else 1f
        val syncType = settings.optInt("${p}_sync_type", 0)
        params[trigKey] = if (syncType == 0) 1f else 0f // 0 = Trigger in Vital
        if (syncMode == 0) {
            val freqLog = settings.optDouble("${p}_frequency", 0.0)
            val hz = 2.0.pow(freqLog).coerceIn(0.1, 20.0)
            params[rateKey] = ((hz - 0.1) / 19.9).toFloat().coerceIn(0f, 1f)
        } else {
            val tempoIdx = settings.optDouble("${p}_tempo", 7.0).toFloat()
            params[rateKey] = ((tempoIdx - 3f) / 8f).coerceIn(0f, 1f)
        }
    }

    private fun sampleVitalLfoCurve(lfoObj: JSONObject): FloatArray? {
        val pts = lfoObj.optJSONArray("points") ?: return null
        val numPairs = pts.length() / 2
        if (numPairs < 2) return null
        val xs = FloatArray(numPairs) { i -> pts.optDouble(i * 2, 0.0).toFloat().coerceIn(0f, 1f) }
        val ys = FloatArray(numPairs) { i -> (1.0 - pts.optDouble(i * 2 + 1, 0.5)).toFloat().coerceIn(0f, 1f) }
        val out = FloatArray(64)
        for (i in 0 until 64) {
            val x = i / 63f
            var seg = 0
            while (seg < numPairs - 2 && xs[seg + 1] < x) seg++
            val x0 = xs[seg]
            val x1 = xs[(seg + 1).coerceAtMost(numPairs - 1)]
            val y0 = ys[seg]
            val y1 = ys[(seg + 1).coerceAtMost(numPairs - 1)]
            val span = (x1 - x0).coerceAtLeast(1e-5f)
            val t = ((x - x0) / span).coerceIn(0f, 1f)
            out[i] = (y0 + (y1 - y0) * t).coerceIn(0f, 1f)
        }
        return out
    }

    private fun mapVitalModSource(src: String): Int = when {
        src.startsWith("lfo_1") -> 1
        src.startsWith("lfo_2") -> 2
        src.startsWith("env_2") -> 3
        src.contains("velocity", ignoreCase = true) -> 4
        else -> 0
    }

    private fun mapVitalModDestination(dst: String): Int = when (dst) {
        "osc_1_wave_frame" -> 0
        "osc_2_wave_frame" -> 1
        "osc_1_distortion_amount", "osc_1_spectral_morph_amount" -> 2
        "filter_1_cutoff" -> 3
        "filter_1_resonance" -> 4
        "osc_1_tune", "osc_1_transpose", "osc_2_tune" -> 5
        "osc_1_pan", "osc_2_pan" -> 6
        "osc_1_level", "osc_2_level", "volume" -> 7
        else -> -1
    }

    private fun extractVitalWavetable(wtObj: JSONObject, id: String, name: String): MipMappedWavetable? {
        val frames = ArrayList<FloatArray>()
        val groups = wtObj.optJSONArray("groups") ?: return null

        for (g in 0 until groups.length()) {
            val group = groups.optJSONObject(g) ?: continue
            val comps = group.optJSONArray("components") ?: continue
            for (c in 0 until comps.length()) {
                val comp = comps.optJSONObject(c) ?: continue

                // 1. Check `audio_file` (Base64 encoded WAV)
                val audioB64 = comp.optString("audio_file", "")
                if (audioB64.isNotBlank()) {
                    val wavBytes = decodeBase64Safe(audioB64)
                    if (wavBytes != null && wavBytes.size >= 44) {
                        val decodedFrames = sliceWavBytesToFrames(wavBytes)
                        if (decodedFrames.isNotEmpty()) {
                            frames.addAll(decodedFrames.take(WT_MAX_FRAMES - frames.size))
                        }
                    }
                }

                // 2. Check `keyframes[].wave_data` (Base64 little-endian Float32[2048])
                val keyframes = comp.optJSONArray("keyframes") ?: continue
                for (k in 0 until keyframes.length()) {
                    if (frames.size >= WT_MAX_FRAMES) break
                    val kf = keyframes.optJSONObject(k) ?: continue
                    val waveB64 = kf.optString("wave_data", "")
                    if (waveB64.isBlank()) continue
                    val raw = decodeBase64Safe(waveB64) ?: continue
                    val floatCount = raw.size / 4
                    if (floatCount >= 64) {
                        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                        val arr = FloatArray(floatCount) {
                            val v = bb.float
                            if (v.isFinite()) v else 0f
                        }
                        frames.add(arr)
                    }
                }
            }
        }

        if (frames.isEmpty()) return null
        return WavetableBuilder.build(id, name.ifBlank { "Vital WT" }, frames)
    }

    /**
     * Loads a Serum/Vital compatible `.wav` wavetable (16/24/32-bit PCM or 32-bit Float),
     * automatically slicing into 2048-sample frames (up to 64 frames), normalizing, and
     * generating 8-level Radix-2 FFT mip-maps.
     */
    fun loadWavetableFromWavFile(file: File): MipMappedWavetable? {
        if (!file.exists() || !file.isFile || file.length() < 44L || file.length() > 32 * 1024 * 1024L) return null
        return try {
            val bytes = file.readBytes()
            loadWavetableFromWavBytes(bytes, file.absolutePath, file.nameWithoutExtension.ifBlank { "Custom WT" })
        } catch (_: Throwable) {
            null
        }
    }

    fun loadWavetableFromWavBytes(bytes: ByteArray, id: String, name: String): MipMappedWavetable? {
        val frames = sliceWavBytesToFrames(bytes)
        if (frames.isEmpty()) return null
        return WavetableBuilder.build(id, name, frames)
    }

    fun sliceWavBytesToFrames(bytes: ByteArray): List<FloatArray> {
        val mono = decodeWavMonoFloat(bytes) ?: return emptyList()
        if (mono.isEmpty()) return emptyList()

        if (mono.size < WT_FRAME_SIZE) {
            return listOf(mono)
        }
        val totalFrames = (mono.size / WT_FRAME_SIZE).coerceIn(1, WT_MAX_FRAMES)
        // If WAV has > 64 frames, subsample evenly across the table so the full morph range is preserved
        val availableFrames = mono.size / WT_FRAME_SIZE
        val out = ArrayList<FloatArray>(totalFrames)
        for (i in 0 until totalFrames) {
            val srcFrameIdx = if (availableFrames <= WT_MAX_FRAMES) {
                i
            } else {
                ((i.toDouble() / (totalFrames - 1).coerceAtLeast(1)) * (availableFrames - 1)).roundToInt()
            }
            val start = srcFrameIdx * WT_FRAME_SIZE
            val slice = FloatArray(WT_FRAME_SIZE)
            System.arraycopy(mono, start, slice, 0, WT_FRAME_SIZE)
            out.add(slice)
        }
        return out
    }

    /**
     * Decodes 16-bit PCM, 24-bit PCM, 32-bit PCM, or 32-bit IEEE Float WAV bytes into mono FloatArray.
     */
    fun decodeWavMonoFloat(bytes: ByteArray): FloatArray? {
        if (bytes.size < 44) return null
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val wave = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") return null

        var audioFormat = 1
        var numChannels = 1
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = readUInt32LE(bytes, pos + 4)
            val chunkStart = pos + 8
            val nextPos = chunkStart + chunkSize + (chunkSize and 1)

            when (id) {
                "fmt " -> {
                    if (chunkSize >= 16 && chunkStart + 16 <= bytes.size) {
                        audioFormat = readUInt16LE(bytes, chunkStart)
                        numChannels = readUInt16LE(bytes, chunkStart + 2)
                        bitsPerSample = readUInt16LE(bytes, chunkStart + 14)
                        if (audioFormat == 0xFFFE && chunkSize >= 40 && chunkStart + 26 <= bytes.size) {
                            audioFormat = readUInt16LE(bytes, chunkStart + 24)
                        }
                    }
                }
                "data" -> {
                    dataOffset = chunkStart
                    dataSize = chunkSize.coerceAtMost(bytes.size - chunkStart)
                }
            }
            if (nextPos <= pos || nextPos > bytes.size) break
            pos = nextPos
        }

        if (dataOffset < 0 || dataSize <= 0 || numChannels <= 0) return null
        val bytesPerSample = bitsPerSample / 8
        if (bytesPerSample <= 0) return null
        val frameBytes = bytesPerSample * numChannels
        val frameCount = (dataSize / frameBytes).coerceIn(0, WT_FRAME_SIZE * 256)
        if (frameCount <= 0) return null

        val isFloat = audioFormat == 3
        val isPcm = audioFormat == 1
        if (!isPcm && !isFloat) return null

        val out = FloatArray(frameCount)
        var off = dataOffset
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until numChannels) {
                sum += decodeOneSample(bytes, off + ch * bytesPerSample, bitsPerSample, isFloat)
            }
            out[i] = sum / numChannels
            off += frameBytes
        }
        return out
    }

    private fun decodeOneSample(buf: ByteArray, offset: Int, bits: Int, isFloat: Boolean): Float {
        if (offset + bits / 8 > buf.size) return 0f
        return when {
            isFloat && bits == 32 -> {
                val raw = (buf[offset].toInt() and 0xFF) or
                    ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                    ((buf[offset + 2].toInt() and 0xFF) shl 16) or
                    ((buf[offset + 3].toInt() and 0xFF) shl 24)
                val f = Float.fromBits(raw)
                if (f.isFinite()) f.coerceIn(-1f, 1f) else 0f
            }
            !isFloat && bits == 16 -> {
                val s = ((buf[offset].toInt() and 0xFF) or (buf[offset + 1].toInt() shl 8)).toShort()
                s / 32768f
            }
            !isFloat && bits == 24 -> {
                val b0 = buf[offset].toInt() and 0xFF
                val b1 = buf[offset + 1].toInt() and 0xFF
                val b2 = buf[offset + 2].toInt() // signed high byte
                val v = b0 or (b1 shl 8) or (b2 shl 16)
                v / 8388608f
            }
            !isFloat && bits == 32 -> {
                val v = (buf[offset].toInt() and 0xFF) or
                    ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                    ((buf[offset + 2].toInt() and 0xFF) shl 16) or
                    (buf[offset + 3].toInt() shl 24)
                v / 2147483648f
            }
            else -> 0f
        }
    }

    private fun decodeBase64Safe(b64: String): ByteArray? {
        return try {
            // Try Android Base64 first, fallback to java.util.Base64 for pure JVM unit tests
            try {
                Base64.decode(b64, Base64.DEFAULT)
            } catch (_: Throwable) {
                java.util.Base64.getMimeDecoder().decode(b64)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readUInt16LE(buf: ByteArray, off: Int): Int =
        (buf[off].toInt() and 0xFF) or ((buf[off + 1].toInt() and 0xFF) shl 8)

    private fun readUInt32LE(buf: ByteArray, off: Int): Int =
        (buf[off].toInt() and 0xFF) or
            ((buf[off + 1].toInt() and 0xFF) shl 8) or
            ((buf[off + 2].toInt() and 0xFF) shl 16) or
            ((buf[off + 3].toInt() and 0xFF) shl 24)
}

/**
 * Zero-permission SAF local storage manager for AuraWave `.vital` presets and `.wav` wavetables.
 */
object AuraWaveLibraryManager {

    private const val ROOT_DIR_NAME = "aura_libraries"
    private const val VITAL_SUBDIR = "vital"
    private const val WAVETABLE_SUBDIR = "wavetables"

    suspend fun importVitalFromUri(context: Context, uri: Uri): Result<Pair<File, VitalImportResult>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(File(context.applicationContext.filesDir, ROOT_DIR_NAME), VITAL_SUBDIR).apply { mkdirs() }
                val rawName = queryDisplayName(context, uri) ?: "Preset_${System.currentTimeMillis()}.vital"
                val baseName = sanitize(rawName.substringBeforeLast('.'))
                val target = uniqueFile(dir, baseName, "vital")

                context.contentResolver.openInputStream(uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(target), 32768).use { output ->
                        input.copyTo(output, 32768)
                    }
                } ?: error("Не удалось открыть выбранный .vital файл")

                val parsed = VitalPresetImporter.importVitalFile(target)
                if (parsed == null) {
                    target.delete()
                    error("Файл не является корректным пресетом Vital (.vital JSON)")
                }
                target to parsed
            }
        }

    suspend fun importWavetableFromUri(context: Context, uri: Uri): Result<Pair<File, MipMappedWavetable>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(File(context.applicationContext.filesDir, ROOT_DIR_NAME), WAVETABLE_SUBDIR).apply { mkdirs() }
                val rawName = queryDisplayName(context, uri) ?: "Wavetable_${System.currentTimeMillis()}.wav"
                val baseName = sanitize(rawName.substringBeforeLast('.'))
                val target = uniqueFile(dir, baseName, "wav")

                context.contentResolver.openInputStream(uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(target), 32768).use { output ->
                        input.copyTo(output, 32768)
                    }
                } ?: error("Не удалось открыть выбранный .wav файл")

                val wt = VitalPresetImporter.loadWavetableFromWavFile(target)
                if (wt == null) {
                    target.delete()
                    error("Не удалось декодировать WAV-таблицу (поддерживаются 16/24/32-bit PCM и 32-bit Float WAV)")
                }
                AuraWavetableBank.putCustom(target.absolutePath, wt)
                target to wt
            }
        }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Throwable) {
            null
        } ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[^a-zA-Z0-9А-Яа-я_\\- ]"), "_").trim().ifBlank { "AuraWave_Asset" }.take(48)

    private fun uniqueFile(dir: File, base: String, ext: String): File {
        var f = File(dir, "$base.$ext")
        var n = 2
        while (f.exists()) {
            f = File(dir, "${base}_$n.$ext")
            n++
        }
        return f
    }
}
