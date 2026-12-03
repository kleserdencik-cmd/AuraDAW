package com.example.plugins.ui

import androidx.compose.runtime.Composable
import com.example.audio.AutoFilterConfig
import com.example.audio.ChannelEqConfig
import com.example.audio.CompactAmpSimConfig
import com.example.audio.ExtendedFxConfig
import com.example.audio.ModulationFxConfig
import com.example.audio.ProCompressorConfig
import com.example.audio.TapeDelayConfig
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginPreset
import com.example.plugins.analog.AuraDivaScreen
import com.example.plugins.effects.lofi.NoirTapeScreen
import com.example.plugins.effects.mastering.AuraMasterScreen
import com.example.plugins.effects.mastering.AuraOTTScreen
import com.example.plugins.effects.mastering.AuraQScreen
import com.example.plugins.effects.mastering.DuckBoxScreen
import com.example.plugins.effects.verb.AuraVerbScreen
import com.example.plugins.effects.vocal.AuraDeEsserScreen
import com.example.plugins.effects.vocal.AuraDoublerScreen
import com.example.plugins.effects.vocal.AuraTuneScreen
import com.example.plugins.effects.vocal.VocalRiderScreen
import com.example.plugins.alchemy.AuraAlchemyScreen
import com.example.plugins.bass808.Aura808Screen
import com.example.plugins.fm.AuraDxScreen
import com.example.plugins.sampler.AuraSamplerScreen
import com.example.plugins.slice.AuraSliceScreen
import com.example.plugins.wavetable.AuraWaveScreen
import com.example.ui.components.AutoFilterVisualizer
import com.example.ui.components.ChannelEqProVisualizer
import com.example.ui.components.ChromaGlowVisualizer
import com.example.ui.components.CompactAmpSimVisualizer
import com.example.ui.components.ModulationFxVisualizer
import com.example.ui.components.ProCompressorVisualizer
import com.example.ui.components.TapeDelayVisualizer

data class PluginDumpedMidiNote(
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Int = 110
)

/**
 * Context passed to custom plugin UI editors registered in [PluginCustomUiRegistry].
 */
data class PluginUiContext(
    val descriptor: AuraPluginDescriptor,
    val params: Map<String, Float>,
    val trackId: Long? = null,
    val libraryPath: String? = null,
    val presetId: String? = null,
    val sustainHoldActive: Boolean = false,
    val projectBpm: Double = 120.0,
    val extendedFxSlotId: Long? = null,
    val extendedFxConfig: ExtendedFxConfig? = null,
    val onParamChange: (String, Float) -> Unit,
    val onSelectPreset: (AuraPluginPreset) -> Unit,
    val onUpdateExtendedFxConfig: ((Long, ExtendedFxConfig, (ExtendedFxConfig) -> ExtendedFxConfig) -> Unit)? = null,
    val onRequestImportLibrary: (() -> Unit)? = null,
    val onSelectLibraryAndPreset: ((String, String) -> Unit)? = null,
    val onAuditionChord: ((Long) -> Unit)? = null,
    val onAuditionNote: ((Long, Int) -> Unit)? = null,
    val onLiveNoteOn: ((Long, Int, Int) -> Unit)? = null,
    val onLiveNoteOff: ((Long, Int) -> Unit)? = null,
    val onDumpMidiNotes: ((Long, List<PluginDumpedMidiNote>, Double, String) -> Unit)? = null,
    val onToggleSustainHold: ((Long, Boolean) -> Unit)? = null,
    val onRequestImportSf2: ((Long) -> Unit)? = null,
    val onRequestImportSfzFolder: ((Long) -> Unit)? = null,
    val onRequestImportSfzZip: ((Long) -> Unit)? = null,
    val onBatchParamsChange: ((Map<String, Float>) -> Unit)? = null,
    val onRequestImportVital: ((Long) -> Unit)? = null,
    val onRequestImportWavetable: ((Long) -> Unit)? = null,
    val onOpenVocalPitchEditor: ((Long) -> Unit)? = null
)

typealias PluginCustomEditorRenderer = @Composable (PluginUiContext) -> Unit

/**
 * Registry of rich custom UI editors per pluginId.
 *
 * Future flagship plugins (e.g. AuraSampler with .sf2/.sfz browser, AuraWave 3D wavetable,
 * AuraQ FFT EQ, AuraVerb, AuraTune) register their bespoke Compose editor here.
 * Any plugin without a custom entry automatically renders the universal knob/slider grid
 * and preset selector inside [com.example.ui.components.PluginDetailsView].
 */
object PluginCustomUiRegistry {

    private val customEditors: MutableMap<String, PluginCustomEditorRenderer> = linkedMapOf(
        AuraPluginIds.CHANNEL_EQ to { ctx ->
            val slotId = ctx.extendedFxSlotId
            val updateExt = ctx.onUpdateExtendedFxConfig
            if (slotId != null && updateExt != null) {
                val cfg = (ctx.extendedFxConfig as? ChannelEqConfig) ?: ChannelEqConfig()
                ChannelEqProVisualizer(
                    config = cfg,
                    onUpdate = { fn ->
                        val next = fn(cfg)
                        updateExt(slotId, cfg) { next }
                    }
                )
            }
        },
        AuraPluginIds.COMPRESSOR to { ctx ->
            val slotId = ctx.extendedFxSlotId
            val updateExt = ctx.onUpdateExtendedFxConfig
            if (slotId != null && updateExt != null) {
                val cfg = (ctx.extendedFxConfig as? ProCompressorConfig) ?: ProCompressorConfig()
                ProCompressorVisualizer(
                    config = cfg,
                    onUpdate = { fn ->
                        val next = fn(cfg)
                        updateExt(slotId, cfg) { next }
                        ctx.onParamChange("threshold", ((next.thresholdDb + 50f) / 50f).coerceIn(0f, 1f))
                        ctx.onParamChange("ratio", ((next.ratio - 1f) / 19f).coerceIn(0f, 1f))
                        ctx.onParamChange("makeup", ((next.makeUpDb + 12f) / 36f).coerceIn(0f, 1f))
                    }
                )
            }
        },
        AuraPluginIds.TAPE_DELAY to { ctx ->
            val slotId = ctx.extendedFxSlotId
            val updateExt = ctx.onUpdateExtendedFxConfig
            if (slotId != null && updateExt != null) {
                val cfg = (ctx.extendedFxConfig as? TapeDelayConfig) ?: TapeDelayConfig()
                TapeDelayVisualizer(
                    config = cfg,
                    onUpdate = { fn ->
                        val next = fn(cfg)
                        updateExt(slotId, cfg) { next }
                        ctx.onParamChange("time", (next.delayMs / 2400f).coerceIn(0f, 1f))
                        ctx.onParamChange("feedback", next.feedback)
                        ctx.onParamChange("wet", next.wet)
                    }
                )
            }
        },
        AuraPluginIds.AUTO_FILTER to { ctx ->
            val slotId = ctx.extendedFxSlotId
            val updateExt = ctx.onUpdateExtendedFxConfig
            if (slotId != null && updateExt != null) {
                val cfg = (ctx.extendedFxConfig as? AutoFilterConfig) ?: AutoFilterConfig()
                AutoFilterVisualizer(
                    config = cfg,
                    onUpdate = { fn ->
                        val next = fn(cfg)
                        updateExt(slotId, cfg) { next }
                        ctx.onParamChange("cutoff", next.cutoff)
                        ctx.onParamChange("resonance", next.resonance)
                        ctx.onParamChange("mod", ((next.lfoCutoffMod + 1f) * 0.5f).coerceIn(0f, 1f))
                    }
                )
            }
        },
        AuraPluginIds.MODULATION_FX to { ctx ->
            val slotId = ctx.extendedFxSlotId
            val updateExt = ctx.onUpdateExtendedFxConfig
            if (slotId != null && updateExt != null) {
                val cfg = (ctx.extendedFxConfig as? ModulationFxConfig) ?: ModulationFxConfig()
                ModulationFxVisualizer(
                    config = cfg,
                    onUpdate = { fn ->
                        val next = fn(cfg)
                        updateExt(slotId, cfg) { next }
                        ctx.onParamChange("rate", (next.rateHz / 10f).coerceIn(0f, 1f))
                        ctx.onParamChange("depth", next.depth)
                        ctx.onParamChange("mix", next.mix)
                    }
                )
            }
        },
        AuraPluginIds.CHROMA_GLOW to { ctx ->
            ChromaGlowVisualizer(
                modelParam = ctx.params["mode"] ?: 0f,
                driveParam = ctx.params["drive"] ?: 0.45f,
                onSelectModel = { nextMod -> ctx.onParamChange("mode", nextMod) }
            )
        },
        AuraPluginIds.AURA_SAMPLER to { ctx ->
            AuraSamplerScreen(ctx)
        },
        AuraPluginIds.AURA_WAVE to { ctx ->
            AuraWaveScreen(ctx)
        },
        AuraPluginIds.AURA_DIVA to { ctx ->
            AuraDivaScreen(ctx)
        },
        AuraPluginIds.AURA_DX to { ctx ->
            AuraDxScreen(ctx)
        },
        AuraPluginIds.AURA_ALCHEMY to { ctx ->
            AuraAlchemyScreen(ctx)
        },
        AuraPluginIds.AURA_808 to { ctx ->
            Aura808Screen(ctx)
        },
        AuraPluginIds.AURA_SLICE to { ctx ->
            AuraSliceScreen(ctx)
        },
        AuraPluginIds.AURA_VERB to { ctx ->
            AuraVerbScreen(ctx)
        },
        AuraPluginIds.AURA_NOIR_TAPE to { ctx ->
            NoirTapeScreen(ctx)
        },
        AuraPluginIds.AURA_TUNE to { ctx ->
            AuraTuneScreen(ctx)
        },
        AuraPluginIds.AURA_DEESSER to { ctx ->
            AuraDeEsserScreen(ctx)
        },
        AuraPluginIds.AURA_VOCAL_RIDER to { ctx ->
            VocalRiderScreen(ctx)
        },
        AuraPluginIds.AURA_DOUBLER to { ctx ->
            AuraDoublerScreen(ctx)
        },
        AuraPluginIds.AURA_Q to { ctx ->
            AuraQScreen(ctx)
        },
        AuraPluginIds.AURA_DUCK_BOX to { ctx ->
            DuckBoxScreen(ctx)
        },
        AuraPluginIds.AURA_OTT to { ctx ->
            AuraOTTScreen(ctx)
        },
        AuraPluginIds.AURA_MASTER to { ctx ->
            AuraMasterScreen(ctx)
        },
        AuraPluginIds.AMP_SIM to { ctx ->
            val slotId = ctx.extendedFxSlotId
            val updateExt = ctx.onUpdateExtendedFxConfig
            if (slotId != null && updateExt != null) {
                val cfg = (ctx.extendedFxConfig as? CompactAmpSimConfig) ?: CompactAmpSimConfig()
                CompactAmpSimVisualizer(
                    config = cfg,
                    onUpdate = { fn ->
                        val next = fn(cfg)
                        updateExt(slotId, cfg) { next }
                        ctx.onParamChange("gain", next.gain)
                        ctx.onParamChange("tone", next.treble)
                        ctx.onParamChange("master", next.reverb)
                    }
                )
            }
        }
    )

    fun register(pluginId: String, renderer: PluginCustomEditorRenderer) {
        customEditors[pluginId] = renderer
    }

    fun getRenderer(pluginId: String): PluginCustomEditorRenderer? = customEditors[pluginId]

    fun replacesUniversalControls(pluginId: String): Boolean =
        pluginId == AuraPluginIds.AURA_SAMPLER ||
            pluginId == AuraPluginIds.AURA_WAVE ||
            pluginId == AuraPluginIds.AURA_DIVA ||
            pluginId == AuraPluginIds.AURA_DX ||
            pluginId == AuraPluginIds.AURA_ALCHEMY ||
            pluginId == AuraPluginIds.AURA_808 ||
            pluginId == AuraPluginIds.AURA_SLICE ||
            pluginId == AuraPluginIds.AURA_VERB ||
            pluginId == AuraPluginIds.AURA_NOIR_TAPE ||
            pluginId == AuraPluginIds.AURA_TUNE ||
            pluginId == AuraPluginIds.AURA_DEESSER ||
            pluginId == AuraPluginIds.AURA_VOCAL_RIDER ||
            pluginId == AuraPluginIds.AURA_DOUBLER ||
            pluginId == AuraPluginIds.AURA_Q ||
            pluginId == AuraPluginIds.AURA_DUCK_BOX ||
            pluginId == AuraPluginIds.AURA_OTT ||
            pluginId == AuraPluginIds.AURA_MASTER
}
