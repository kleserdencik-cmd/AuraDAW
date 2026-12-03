package com.example.plugins.sampler

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.tanh

/**
 * Lock-free, zero-allocation runtime control state shared between Compose UI ([DecentSamplerPanel]
 * + [DecentBindingRouter]) and the real-time audio thread ([AuraSamplerInstance]).
 *
 * All arrays are fixed-size pre-allocated primitives so UI knob drags, mic-mixer adjustments,
 * articulation switches, and FX updates NEVER allocate or lock on the audio thread!
 */
class DecentRuntimeControlState(
    val groupCount: Int
) {
    companion object {
        const val MAX_GROUPS = 64
    }

    /** Per-group linear volume multiplier updated lock-free by AMP_VOLUME / GROUP_VOLUME bindings. */
    val groupVolumeScale = FloatArray(MAX_GROUPS) { 1.0f }

    /** Per-group enable gate updated lock-free by ENABLED / GROUP_ENABLED bindings. */
    val groupEnabled = BooleanArray(MAX_GROUPS) { true }

    /** Per-group pan offset (-1..+1) updated lock-free by PAN bindings. */
    val groupPanOffset = FloatArray(MAX_GROUPS) { 0.0f }

    /** Per-group tuning offset in semitones updated lock-free by GROUP_TUNING bindings. */
    val groupTuningSemitones = FloatArray(MAX_GROUPS) { 0.0f }

    // Instrument-level live overrides
    @Volatile var instrumentVolumeScale: Float = 1.0f
    @Volatile var instrumentPanOffset: Float = 0.0f
    @Volatile var instrumentTuningSemitones: Float = 0.0f
    @Volatile var ampVelTrackOverride: Float = -1.0f // < 0 = use region default

    // Live ADSR overrides (< 0 = use region default)
    @Volatile var envAttackSecOverride: Float = -1.0f
    @Volatile var envDecaySecOverride: Float = -1.0f
    @Volatile var envSustainOverride: Float = -1.0f
    @Volatile var envReleaseSecOverride: Float = -1.0f

    // Live SVF filter overrides (< 0 = use region/macro default)
    @Volatile var filterCutoffHzOverride: Float = -1.0f
    @Volatile var filterResonanceQOverride: Float = -1.0f
    @Volatile var filterTypeOverride: Int = -1 // -1 = none, else SamplerFilterType.index

    // Live inline FX (Reverb / Convolution wet + Wave Shaper saturation)
    @Volatile var reverbWetLevel: Float = 0.0f // 0..1
    @Volatile var reverbRoomSize: Float = 0.55f // 0..1
    @Volatile var reverbDamping: Float = 0.45f // 0..1
    @Volatile var saturationDrive: Float = 0.0f // 0..1

    // Legato / Glide & Modulator depth scale
    @Volatile var glideTimeSec: Float = 0.0f
    @Volatile var lfoDepthScale: Float = 1.0f
    @Volatile var lfoFreqOverrideHz: Float = -1.0f
}

/**
 * Metadata needed by [DecentBindingRouter] to resolve `position`, `tags`, and `effect` indices
 * quickly on the UI thread without touching XML again.
 */
data class DecentGroupMeta(
    val index: Int,
    val name: String,
    val tags: Set<String>,
    val initialVolumeLinear: Float = 1.0f,
    val initialEnabled: Boolean = true
)

data class DecentEffectMeta(
    val index: Int,
    val type: String, // "lowpass", "highpass", "bandpass", "reverb", "convolution", "gain", "wave_shaper", ...
    val tags: Set<String>,
    val level: String = "instrument",
    val groupIndex: Int = -1
)

data class DecentPresetRuntimeInfo(
    val groups: List<DecentGroupMeta>,
    val effects: List<DecentEffectMeta>,
    val baseInstrumentVolumeLinear: Float = 1.0f
)

/**
 * Snapshot stored in [DecentUiRegistry] for the currently loaded Decent Sampler preset so
 * [DecentSamplerPanel] renders immediately and preserves user knob states while open.
 */
class DecentLoadedUiBundle(
    val libraryPath: String,
    val bank: Int,
    val preset: Int,
    val ui: DecentUiDefinition,
    val runtimeInfo: DecentPresetRuntimeInfo,
    val runtimeState: DecentRuntimeControlState,
    val controlValues: ConcurrentHashMap<String, Float>
)

/**
 * Thread-safe bridge between [DecentSamplerLoader] and Compose [AuraSamplerScreen] / [DecentSamplerPanel].
 */
object DecentUiRegistry {
    private val bundles = ConcurrentHashMap<String, DecentLoadedUiBundle>()

    private fun key(path: String?, bank: Int, preset: Int): String = "${path.orEmpty()}|$bank:$preset"

    fun register(bundle: DecentLoadedUiBundle) {
        bundles[key(bundle.libraryPath, bundle.bank, bundle.preset)] = bundle
    }

    fun get(path: String?, bank: Int, preset: Int): DecentLoadedUiBundle? =
        bundles[key(path, bank, preset)]

    fun clearForPath(path: String) {
        val it = bundles.entries.iterator()
        while (it.hasNext()) {
            if (it.next().value.libraryPath == path) it.remove()
        }
    }
}

/**
 * Real-time Decent Sampler UI binding router.
 * Translates any control change (knob, slider, button state, menu option) through `DecentValueParsers.translateBinding`
 * and updates [DecentRuntimeControlState] lock-free for instant zero-allocation audio response.
 */
object DecentBindingRouter {

    /**
     * Applies all controls' initial `defaultValue` bindings right after preset load so the
     * starting sound matches the library author's exact defaults (including mic balances,
     * active articulation groups, filter cutoff, ADSR, and reverb!).
     */
    fun applyInitialControlValues(
        ui: DecentUiDefinition,
        runtimeInfo: DecentPresetRuntimeInfo,
        state: DecentRuntimeControlState
    ): ConcurrentHashMap<String, Float> {
        val values = ConcurrentHashMap<String, Float>()
        for (ctrl in ui.allControls) {
            val initVal = when (ctrl.kind) {
                DecentControlKind.LABEL, DecentControlKind.IMAGE -> continue
                DecentControlKind.BUTTON -> {
                    val maxIdx = (ctrl.buttonStates.size - 1).coerceAtLeast(0).toFloat()
                    ctrl.defaultValue.coerceIn(0f, maxIdx)
                }
                DecentControlKind.MENU -> {
                    val maxOpt = ctrl.menuOptions.size.coerceAtLeast(1).toFloat()
                    ctrl.defaultValue.coerceIn(0f, maxOpt)
                }
                else -> {
                    if (ctrl.maxValue >= ctrl.minValue) {
                        ctrl.defaultValue.coerceIn(ctrl.minValue, ctrl.maxValue)
                    } else {
                        ctrl.defaultValue
                    }
                }
            }
            values[ctrl.id] = initVal
            applyControlValue(
                control = ctrl,
                newValue = initVal,
                runtimeInfo = runtimeInfo,
                state = state,
                isInitialLoad = true,
                onMacroParamSync = null
            )
        }
        return values
    }

    /**
     * Routes a live user change (or initial load) of [control] to [state] lock-free.
     */
    fun applyControlValue(
        control: DecentUiControl,
        newValue: Float,
        runtimeInfo: DecentPresetRuntimeInfo,
        state: DecentRuntimeControlState,
        isInitialLoad: Boolean = false,
        onMacroParamSync: ((String, Float) -> Unit)? = null
    ) {
        val activeBindings: List<DecentBinding> = when (control.kind) {
            DecentControlKind.BUTTON -> {
                if (control.buttonStates.isEmpty()) {
                    control.bindings
                } else {
                    val idx = newValue.toInt().coerceIn(0, control.buttonStates.lastIndex)
                    control.buttonStates[idx].bindings + control.bindings
                }
            }
            DecentControlKind.MENU -> {
                // Per DECENT_SPEC.md: menu value is 1-based (`(int) value - 1`)
                val idx = newValue.toInt() - 1
                if (idx in control.menuOptions.indices) {
                    control.menuOptions[idx].bindings + control.bindings
                } else {
                    control.bindings
                }
            }
            else -> control.bindings
        }

        for (binding in activeBindings) {
            if (!binding.enabled) continue
            if (isInitialLoad && !binding.triggerOnLoad) continue

            val translated = DecentValueParsers.translateBinding(
                controlValue = newValue,
                controlMin = control.minValue,
                controlMax = control.maxValue,
                binding = binding
            )
            applySingleBinding(
                binding = binding,
                translated = translated,
                runtimeInfo = runtimeInfo,
                state = state,
                onMacroParamSync = onMacroParamSync
            )
        }
    }

    private fun applySingleBinding(
        binding: DecentBinding,
        translated: TranslatedBindingValue,
        runtimeInfo: DecentPresetRuntimeInfo,
        state: DecentRuntimeControlState,
        onMacroParamSync: ((String, Float) -> Unit)?
    ) {
        val param = binding.parameter.trim().uppercase(Locale.ROOT)
        val type = binding.type.trim().lowercase(Locale.ROOT)
        val level = binding.level.trim().lowercase(Locale.ROOT)
        val v = translated.numeric

        when {
            // --- VOLUME (Instrument / Group / Tag) ---
            param == "AMP_VOLUME" || param == "GROUP_VOLUME" || param == "TAG_VOLUME" || param == "GLOBAL_VOLUME" -> {
                val linear = resolveVolumeLinear(translated)
                when (level) {
                    "instrument" -> {
                        state.instrumentVolumeScale = linear.coerceIn(0f, 4f)
                    }
                    "tag" -> {
                        val targetTags = parseTagSet(binding.identifier.ifBlank { binding.tags })
                        applyToGroupsByTags(runtimeInfo, targetTags) { idx ->
                            state.groupVolumeScale[idx] = linear.coerceIn(0f, 4f)
                        }
                    }
                    else -> {
                        // level == "group" (match by tags if present, else by 0-based position)
                        val targetIndices = resolveGroupIndices(runtimeInfo, binding)
                        for (idx in targetIndices) {
                            state.groupVolumeScale[idx] = linear.coerceIn(0f, 4f)
                        }
                    }
                }
            }

            // --- ENABLED / MUTE (Articulation & Mic switches) ---
            (param == "ENABLED" || param == "GROUP_ENABLED" || param == "TAG_ENABLED") && type != "effect" -> {
                val enabled = resolveBoolean(translated)
                when (level) {
                    "tag" -> {
                        val targetTags = parseTagSet(binding.identifier.ifBlank { binding.tags })
                        applyToGroupsByTags(runtimeInfo, targetTags) { idx ->
                            state.groupEnabled[idx] = enabled
                        }
                    }
                    "group" -> {
                        val targetIndices = resolveGroupIndices(runtimeInfo, binding)
                        for (idx in targetIndices) {
                            state.groupEnabled[idx] = enabled
                        }
                    }
                }
            }

            // --- PAN ---
            param == "PAN" || param == "GROUP_PAN" || param == "GLOBAL_PAN" -> {
                val pan = if (abs(v) > 1.5f) (v / 100f).coerceIn(-1f, 1f) else v.coerceIn(-1f, 1f)
                if (level == "instrument") {
                    state.instrumentPanOffset = pan
                } else {
                    for (idx in resolveGroupIndices(runtimeInfo, binding)) {
                        state.groupPanOffset[idx] = pan
                    }
                }
            }

            // --- TUNING ---
            param == "GLOBAL_TUNING" || param == "TUNING" -> {
                state.instrumentTuningSemitones = v.coerceIn(-36f, 36f)
            }

            param == "GROUP_TUNING" -> {
                val st = v.coerceIn(-36f, 36f)
                if (level == "instrument") {
                    state.instrumentTuningSemitones = st
                } else {
                    for (idx in resolveGroupIndices(runtimeInfo, binding)) {
                        state.groupTuningSemitones[idx] = st
                    }
                }
            }

            // --- VELOCITY TRACKING ---
            param == "AMP_VEL_TRACK" -> {
                state.ampVelTrackOverride = v.coerceIn(0f, 1f)
            }

            // --- ENVELOPES (ADSR) ---
            param == "ENV_ATTACK" -> {
                val sec = v.coerceIn(0.001f, 15f)
                state.envAttackSecOverride = sec
                onMacroParamSync?.invoke("attack", secToNormalizedEnv(sec, 0.001f, 4.0f))
            }

            param == "ENV_DECAY" -> {
                val sec = v.coerceIn(0.004f, 20f)
                state.envDecaySecOverride = sec
                onMacroParamSync?.invoke("decay", secToNormalizedEnv(sec, 0.01f, 8.0f))
            }

            param == "ENV_SUSTAIN" -> {
                val sus = v.coerceIn(0f, 1f)
                state.envSustainOverride = sus
                onMacroParamSync?.invoke("sustain", sus)
            }

            param == "ENV_RELEASE" -> {
                val sec = v.coerceIn(0.004f, 20f)
                state.envReleaseSecOverride = sec
                onMacroParamSync?.invoke("release", secToNormalizedEnv(sec, 0.01f, 8.0f))
            }

            // --- FILTER (SVF) ---
            param == "FX_FILTER_FREQUENCY" -> {
                val hz = v.coerceIn(40f, 20000f)
                state.filterCutoffHzOverride = hz
                onMacroParamSync?.invoke("cutoff", cutoffHzToNormalized(hz))
            }

            param == "FX_FILTER_RESONANCE" -> {
                // Decent Sampler resonance typically 0.5..10 (default 0.7)
                val q = v.coerceIn(0.5f, 12f)
                state.filterResonanceQOverride = q
                val normRes = ((q - 0.7f) / 6.5f).coerceIn(0f, 1f)
                onMacroParamSync?.invoke("resonance", normRes)
            }

            // --- REVERB / CONVOLUTION ---
            param == "FX_REVERB_WET_LEVEL" || param == "FX_WET_LEVEL" || param == "FX_MIX" -> {
                val eff = resolveEffect(runtimeInfo, binding)
                val effType = eff?.type?.lowercase(Locale.ROOT).orEmpty()
                if (eff == null || effType.contains("reverb") || effType.contains("convolution") || param == "FX_REVERB_WET_LEVEL") {
                    state.reverbWetLevel = v.coerceIn(0f, 1f)
                } else if (effType.contains("wave_shaper") || effType.contains("shaper")) {
                    state.saturationDrive = v.coerceIn(0f, 1f)
                }
            }

            param == "FX_REVERB_ROOM_SIZE" -> {
                state.reverbRoomSize = v.coerceIn(0.05f, 1f)
            }

            param == "FX_REVERB_DAMPING" -> {
                state.reverbDamping = v.coerceIn(0f, 1f)
            }

            // --- EFFECT GAIN / WAVE SHAPER ---
            param == "LEVEL" && type == "effect" -> {
                val eff = resolveEffect(runtimeInfo, binding)
                val effType = eff?.type?.lowercase(Locale.ROOT).orEmpty()
                if (effType == "gain" || eff == null) {
                    state.instrumentVolumeScale = resolveVolumeLinear(translated).coerceIn(0f, 4f)
                }
            }

            param == "FX_DRIVE" || param == "FX_DRIVE_BOOST" -> {
                state.saturationDrive = (v / 10f).coerceIn(0f, 1f)
            }

            param == "ENABLED" && type == "effect" -> {
                val eff = resolveEffect(runtimeInfo, binding)
                val effType = eff?.type?.lowercase(Locale.ROOT).orEmpty()
                val on = resolveBoolean(translated)
                if (!on && (effType.contains("reverb") || effType.contains("convolution"))) {
                    state.reverbWetLevel = 0f
                }
            }

            // --- MODULATORS (LFO) ---
            param == "MOD_AMOUNT" -> {
                state.lfoDepthScale = v.coerceIn(0f, 4f)
            }

            param == "FREQUENCY" && type == "modulator" -> {
                state.lfoFreqOverrideHz = v.coerceIn(0.05f, 25f)
            }
        }
    }

    private fun resolveVolumeLinear(translated: TranslatedBindingValue): Float {
        val t = translated.text.trim()
        if (t.lowercase(Locale.ROOT).endsWith("db")) {
            return DecentValueParsers.parseVolumeLinear(t, 1f)
        }
        val num = translated.numeric
        // Heuristic: Decent Sampler bindings in dB often pass negative numbers like -24..0 or -96..+6
        return if (num < 0f) {
            DecentValueParsers.dbToLinear(num)
        } else {
            num.coerceIn(0f, 4f)
        }
    }

    private fun resolveBoolean(translated: TranslatedBindingValue): Boolean {
        val t = translated.text.trim()
        if (DecentValueParsers.isFalse(t)) return false
        if (DecentValueParsers.isTrue(t)) return true
        return translated.numeric != 0f
    }

    private fun parseTagSet(raw: String): Set<String> =
        raw.split(',', ';')
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()

    private fun resolveGroupIndices(
        runtimeInfo: DecentPresetRuntimeInfo,
        binding: DecentBinding
    ): List<Int> {
        val targetTags = parseTagSet(binding.tags.ifBlank { binding.identifier })
        if (targetTags.isNotEmpty()) {
            val matched = runtimeInfo.groups.filter { g ->
                g.tags.any { it in targetTags } && g.index in 0 until DecentRuntimeControlState.MAX_GROUPS
            }.map { it.index }
            if (matched.isNotEmpty()) return matched
        }
        val pos = binding.position
        return if (pos in 0 until minOf(runtimeInfo.groups.size, DecentRuntimeControlState.MAX_GROUPS)) {
            listOf(pos)
        } else {
            emptyList()
        }
    }

    private fun applyToGroupsByTags(
        runtimeInfo: DecentPresetRuntimeInfo,
        targetTags: Set<String>,
        action: (Int) -> Unit
    ) {
        if (targetTags.isEmpty()) return
        for (g in runtimeInfo.groups) {
            if (g.index in 0 until DecentRuntimeControlState.MAX_GROUPS && g.tags.any { it in targetTags }) {
                action(g.index)
            }
        }
    }

    private fun resolveEffect(
        runtimeInfo: DecentPresetRuntimeInfo,
        binding: DecentBinding
    ): DecentEffectMeta? {
        val targetTags = parseTagSet(binding.tags)
        if (targetTags.isNotEmpty()) {
            runtimeInfo.effects.firstOrNull { e -> e.tags.any { it in targetTags } }?.let { return it }
        }
        return runtimeInfo.effects.getOrNull(binding.position)
    }

    private fun cutoffHzToNormalized(hz: Float): Float {
        // Inverse of SamplerDspMath.normalizedToCutoffHz (20 Hz .. 20 kHz exponential)
        val clamped = hz.coerceIn(20f, 20000f)
        return (ln(clamped / 20.0) / ln(1000.0)).toFloat().coerceIn(0f, 1f)
    }

    private fun secToNormalizedEnv(sec: Float, minSec: Float, maxSec: Float): Float {
        val clamped = sec.coerceIn(minSec, maxSec)
        return (ln(clamped / minSec.toDouble()) / ln(maxSec / minSec.toDouble())).toFloat().coerceIn(0f, 1f)
    }
}

/**
 * Compact, zero-allocation stereo waveshaper + Schroeder reverb processor activated ONLY when a
 * loaded Decent Sampler instrument has non-zero `reverbWetLevel` or `saturationDrive`.
 * Keeps non-Decent presets (SF2/SF3/SFZ/MS) at strictly 0% CPU overhead.
 */
class DecentInlineFxProcessor(sampleRate: Float) {

    private val srScale = (sampleRate / 44100f).coerceIn(0.5f, 4f)

    // 4 stereo parallel damped comb filters + 2 stereo series allpass diffusers
    private val combL = Array(4) { i -> FloatArray((COMB_TUNINGS[i] * srScale).toInt().coerceAtLeast(64)) }
    private val combR = Array(4) { i -> FloatArray(((COMB_TUNINGS[i] + 23) * srScale).toInt().coerceAtLeast(64)) }
    private val combIdxL = IntArray(4)
    private val combIdxR = IntArray(4)
    private val combLpL = FloatArray(4)
    private val combLpR = FloatArray(4)

    private val apL = Array(2) { i -> FloatArray((AP_TUNINGS[i] * srScale).toInt().coerceAtLeast(32)) }
    private val apR = Array(2) { i -> FloatArray(((AP_TUNINGS[i] + 19) * srScale).toInt().coerceAtLeast(32)) }
    private val apIdxL = IntArray(2)
    private val apIdxR = IntArray(2)

    fun reset() {
        for (i in 0 until 4) {
            combL[i].fill(0f)
            combR[i].fill(0f)
            combIdxL[i] = 0
            combIdxR[i] = 0
            combLpL[i] = 0f
            combLpR[i] = 0f
        }
        for (i in 0 until 2) {
            apL[i].fill(0f)
            apR[i].fill(0f)
            apIdxL[i] = 0
            apIdxR[i] = 0
        }
    }

    fun processBlock(
        left: FloatArray,
        right: FloatArray,
        frames: Int,
        state: DecentRuntimeControlState
    ) {
        val drive = state.saturationDrive.coerceIn(0f, 1f)
        val wet = state.reverbWetLevel.coerceIn(0f, 1f)

        if (drive > 0.005f) {
            val gain = 1f + drive * 4.5f
            val norm = 1f / tanh(gain.toDouble()).toFloat().coerceAtLeast(0.5f)
            for (i in 0 until frames) {
                left[i] = tanh((left[i] * gain).toDouble()).toFloat() * norm
                right[i] = tanh((right[i] * gain).toDouble()).toFloat() * norm
            }
        }

        if (wet <= 0.002f) return

        val feedback = (0.68f + state.reverbRoomSize.coerceIn(0f, 1f) * 0.28f).coerceIn(0.60f, 0.96f)
        val damp = (0.15f + state.reverbDamping.coerceIn(0f, 1f) * 0.65f).coerceIn(0.1f, 0.85f)
        val dampInv = 1f - damp
        val wetGain = wet * 0.42f

        for (n in 0 until frames) {
            val inMono = (left[n] + right[n]) * 0.35f
            var accL = 0f
            var accR = 0f

            for (c in 0 until 4) {
                val bufL = combL[c]
                val idxL = combIdxL[c]
                val outL = bufL[idxL]
                val fltL = outL * dampInv + combLpL[c] * damp
                combLpL[c] = fltL
                bufL[idxL] = inMono + fltL * feedback
                combIdxL[c] = if (idxL + 1 >= bufL.size) 0 else idxL + 1
                accL += outL

                val bufR = combR[c]
                val idxR = combIdxR[c]
                val outR = bufR[idxR]
                val fltR = outR * dampInv + combLpR[c] * damp
                combLpR[c] = fltR
                bufR[idxR] = inMono + fltR * feedback
                combIdxR[c] = if (idxR + 1 >= bufR.size) 0 else idxR + 1
                accR += outR
            }

            // 2 series allpass diffusers for lush stereo tail
            for (a in 0 until 2) {
                val bL = apL[a]
                val iL = apIdxL[a]
                val dL = bL[iL]
                val vL = -accL + dL
                bL[iL] = accL + dL * 0.5f
                apIdxL[a] = if (iL + 1 >= bL.size) 0 else iL + 1
                accL = vL

                val bR = apR[a]
                val iR = apIdxR[a]
                val dR = bR[iR]
                val vR = -accR + dR
                bR[iR] = accR + dR * 0.5f
                apIdxR[a] = if (iR + 1 >= bR.size) 0 else iR + 1
                accR = vR
            }

            left[n] += accL * wetGain
            right[n] += accR * wetGain
        }
    }

    companion object {
        private val COMB_TUNINGS = intArrayOf(1116, 1277, 1422, 1617)
        private val AP_TUNINGS = intArrayOf(556, 441)
    }
}
