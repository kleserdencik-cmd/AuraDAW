package com.example.plugins.effects

import com.example.data.BusInsertFxSlot
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.effects.mastering.AuraMasterInstance
import com.example.plugins.effects.mastering.AuraMasterParams
import com.example.plugins.effects.mastering.AuraMasterPlugin
import com.example.plugins.effects.mastering.AuraOTTInstance
import com.example.plugins.effects.mastering.AuraOTTPlugin
import com.example.plugins.effects.mastering.AuraOttParams
import com.example.plugins.effects.mastering.AuraQFilterType
import com.example.plugins.effects.mastering.AuraQInstance
import com.example.plugins.effects.mastering.AuraQParams
import com.example.plugins.effects.mastering.AuraQPlugin
import com.example.plugins.effects.mastering.Bs1770LufsMeter
import com.example.plugins.effects.mastering.DuckBoxInstance
import com.example.plugins.effects.mastering.DuckBoxParams
import com.example.plugins.effects.mastering.DuckBoxPlugin
import com.example.plugins.effects.mastering.DuckBoxRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class MasteringSuiteTest {

    private val sr = 44100f

    private fun rms(buf: FloatArray, start: Int = buf.size / 4, end: Int = buf.size): Float {
        var sum = 0.0
        val count = (end - start).coerceAtLeast(1)
        for (i in start until end) {
            val s = buf[i].toDouble()
            sum += s * s
        }
        return sqrt(sum / count).toFloat()
    }

    private fun sineBuffer(freqHz: Float, amp: Float, frames: Int): FloatArray {
        val out = FloatArray(frames)
        val w = 2.0 * PI * freqHz / sr
        for (i in 0 until frames) {
            out[i] = (amp * sin(w * i)).toFloat()
        }
        return out
    }

    private fun assertAllFinite(buf: FloatArray, label: String) {
        for (i in buf.indices) {
            assertTrue("$label sample[$i] is not finite: ${buf[i]}", buf[i].isFinite())
        }
    }

    @Test
    fun registryRegistersAllFourMasteringPluginsAndMasterBusSlotRoundTrips() {
        val ids = listOf(
            AuraPluginIds.AURA_Q,
            AuraPluginIds.AURA_DUCK_BOX,
            AuraPluginIds.AURA_OTT,
            AuraPluginIds.AURA_MASTER
        )
        for (id in ids) {
            val desc = AuraPluginRegistry.getDescriptor(id)
            assertNotNull("Descriptor missing for $id", desc)
            val inst = AuraPluginRegistry.createEffect(id, sr)
            assertNotNull("Instance missing for $id", inst)
        }

        // Verify BusInsertFxSlot preserves modular pluginId & paramsJson via pure-Kotlin PluginParamsJson
        val masterSlot = BusInsertFxSlot.fromDescriptor("ofx_test", AuraMasterPlugin.descriptor)
            .withParam(AuraMasterParams.DRIVE, 7.5f)
            .withParam(AuraMasterParams.CEILING, -1.0f)
        assertEquals(AuraPluginIds.AURA_MASTER, masterSlot.resolvedPluginId)
        assertEquals(AuraMasterPlugin.descriptor.id, masterSlot.descriptor().id)
        assertEquals(7.5f, masterSlot.paramsMap()[AuraMasterParams.DRIVE] ?: 0f, 0.05f)
        assertEquals(-1.0f, masterSlot.paramsMap()[AuraMasterParams.CEILING] ?: 0f, 0.05f)
    }

    @Test
    fun auraQAllFilterTypesAndDynamicEqRemainStableAndShapeSpectrum() {
        val frames = 8192

        // 1. Test every Cytomic SVF filter type for stability and finite output
        for (filterType in AuraQFilterType.entries) {
            val eq = AuraQInstance(sr)
            eq.setParameter(AuraQParams.enabled(0), 1f)
            eq.setParameter(AuraQParams.type(0), filterType.index.toFloat())
            eq.setParameter(AuraQParams.freq(0), 1000f)
            eq.setParameter(AuraQParams.gain(0), if (filterType == AuraQFilterType.BELL) 9f else -6f)
            eq.setParameter(AuraQParams.q(0), 2.5f)
            eq.setParameter(AuraQParams.dynRange(0), -6f)

            val l = sineBuffer(1000f, 0.5f, frames)
            val r = l.copyOf()
            eq.processStereo(l, r, frames)
            assertAllFinite(l, "AuraQ-${filterType.name}-L")
            assertAllFinite(r, "AuraQ-${filterType.name}-R")
        }

        // 2. Verify LowCut 24 dB/oct strongly attenuates 50 Hz while passing 2 kHz
        val lcEq = AuraQInstance(sr)
        lcEq.setParameter(AuraQParams.enabled(0), 1f)
        lcEq.setParameter(AuraQParams.type(0), AuraQFilterType.LOW_CUT_24.index.toFloat())
        lcEq.setParameter(AuraQParams.freq(0), 300f)
        lcEq.setParameter(AuraQParams.q(0), 0.707f)

        val lowL = sineBuffer(50f, 0.5f, frames)
        val lowR = lowL.copyOf()
        val lowInRms = rms(lowL)
        lcEq.processStereo(lowL, lowR, frames)
        val lowOutRms = rms(lowL)
        assertTrue("LowCut24 should attenuate 50 Hz heavily (in=$lowInRms, out=$lowOutRms)", lowOutRms < lowInRms * 0.15f)

        lcEq.reset()
        val hiL = sineBuffer(2000f, 0.5f, frames)
        val hiR = hiL.copyOf()
        val hiInRms = rms(hiL)
        lcEq.processStereo(hiL, hiR, frames)
        val hiOutRms = rms(hiL)
        assertTrue("LowCut24 at 300 Hz should preserve 2 kHz (in=$hiInRms, out=$hiOutRms)", hiOutRms > hiInRms * 0.90f)

        // 3. Verify Dynamic EQ negative range attenuates a loud 1 kHz signal
        val dynEq = AuraQInstance(sr)
        dynEq.setParameter(AuraQParams.enabled(2), 1f)
        dynEq.setParameter(AuraQParams.type(2), AuraQFilterType.BELL.index.toFloat())
        dynEq.setParameter(AuraQParams.freq(2), 1000f)
        dynEq.setParameter(AuraQParams.gain(2), 0f)
        dynEq.setParameter(AuraQParams.q(2), 1.5f)
        dynEq.setParameter(AuraQParams.dynRange(2), -10f)

        val dynL = sineBuffer(1000f, 0.7f, frames)
        val dynR = dynL.copyOf()
        val dynInRms = rms(dynL)
        dynEq.processStereo(dynL, dynR, frames)
        assertAllFinite(dynL, "AuraQ-Dyn")
        val dynOutRms = rms(dynL, start = frames / 2, end = frames)
        assertTrue("Dynamic EQ with -10 dB range should attenuate loud resonant signal (in=$dynInRms, out=$dynOutRms)", dynOutRms < dynInRms * 0.75f)
    }

    @Test
    fun duckBoxSynchronizesPhaseToPlayheadBeatAndSupportsLowSplit() {
        val duck = DuckBoxInstance(sr)
        duck.setParameter(DuckBoxParams.MIX, 1.0f)
        duck.setParameter(DuckBoxParams.RATE, DuckBoxRate.QUARTER.index.toFloat())
        duck.setParameter(DuckBoxParams.SMOOTH_MS, 2.0f)
        duck.setParameter(DuckBoxParams.LOW_ONLY_SPLIT, 0f)

        // Beat 0.0 -> start of kick (Classic Pump curve is near 0.0)
        val block = 512
        val lDuck = FloatArray(block) { 0.8f }
        val rDuck = FloatArray(block) { 0.8f }
        duck.setTransport(bpm = 120.0, playheadBeat = 0.0, isPlaying = true)
        duck.processStereo(lDuck, rDuck, block)
        assertAllFinite(lDuck, "DuckBox-downbeat")
        val downbeatRms = rms(lDuck, start = block / 2, end = block)

        // Beat 0.75 -> late in quarter beat (Classic Pump curve is ~1.0)
        duck.reset()
        val lOpen = FloatArray(block) { 0.8f }
        val rOpen = FloatArray(block) { 0.8f }
        duck.setTransport(bpm = 120.0, playheadBeat = 0.75, isPlaying = true)
        duck.processStereo(lOpen, rOpen, block)
        assertAllFinite(lOpen, "DuckBox-upbeat")
        val upbeatRms = rms(lOpen, start = block / 2, end = block)

        assertTrue(
            "DuckBox should duck heavily on beat 0.0 ($downbeatRms) vs beat 0.75 ($upbeatRms)",
            downbeatRms < 0.25f && upbeatRms > 0.70f
        )

        // Verify Low < 200 Hz Split preserves 2 kHz highs on beat 0.0 while ducking 60 Hz sub
        val duckSplit = DuckBoxInstance(sr)
        duckSplit.setParameter(DuckBoxParams.MIX, 1.0f)
        duckSplit.setParameter(DuckBoxParams.RATE, DuckBoxRate.QUARTER.index.toFloat())
        duckSplit.setParameter(DuckBoxParams.SMOOTH_MS, 2.0f)
        duckSplit.setParameter(DuckBoxParams.LOW_ONLY_SPLIT, 1f)

        val hiL = sineBuffer(2000f, 0.5f, 2048)
        val hiR = hiL.copyOf()
        val hiIn = rms(hiL)
        duckSplit.setTransport(bpm = 120.0, playheadBeat = 0.0, isPlaying = true)
        duckSplit.processStereo(hiL, hiR, 2048)
        val hiOut = rms(hiL, start = 1024, end = 2048)
        assertTrue("Low < 200 Hz split must keep 2 kHz highs intact (in=$hiIn, out=$hiOut)", hiOut > hiIn * 0.85f)
    }

    @Test
    fun auraOttLr4CrossoverSumsFlatAndCompressesSafelyWithNoiseFloor() {
        // 1. Flat magnitude check across Low (60 Hz), Mid (800 Hz), High (6000 Hz) with zero compression
        val testFreqs = floatArrayOf(60f, 120f, 800f, 2500f, 6000f)
        for (freq in testFreqs) {
            val ott = AuraOTTInstance(sr)
            ott.setParameter(AuraOttParams.DEPTH, 1.0f)
            ott.setParameter(AuraOttParams.UPWARD, 0.0f)
            ott.setParameter(AuraOttParams.DOWNWARD, 0.0f)
            ott.setParameter(AuraOttParams.IN_GAIN, 0f)
            ott.setParameter(AuraOttParams.OUT_GAIN, 0f)

            val frames = 16384
            val l = sineBuffer(freq, 0.4f, frames)
            val r = l.copyOf()
            val inRms = rms(l, start = frames / 2, end = frames)
            ott.processStereo(l, r, frames)
            assertAllFinite(l, "AuraOTT-flat-$freq")
            val outRms = rms(l, start = frames / 2, end = frames)
            val diffDb = abs(20.0 * log10((outRms / inRms).toDouble()))
            assertTrue(
                "LR4 3-band sum at $freq Hz should be flat within 0.6 dB (got ${"%.2f".format(diffDb)} dB)",
                diffDb < 0.6
            )
        }

        // 2. Upward compression boosts quiet (-46 dBFS) mid signal while silence (-75 dBFS) stays gated
        val ottComp = AuraOTTInstance(sr)
        ottComp.setParameter(AuraOttParams.DEPTH, 1.0f)
        ottComp.setParameter(AuraOttParams.UPWARD, 1.0f)
        ottComp.setParameter(AuraOttParams.DOWNWARD, 1.0f)

        val quietAmp = 10.0.pow(-46.0 / 20.0).toFloat()
        val quietL = sineBuffer(800f, quietAmp, 16384)
        val quietR = quietL.copyOf()
        val quietIn = rms(quietL, start = 8192, end = 16384)
        ottComp.processStereo(quietL, quietR, 16384)
        assertAllFinite(quietL, "AuraOTT-quiet")
        val quietOut = rms(quietL, start = 8192, end = 16384)
        assertTrue("OTT upward compression should boost -46 dBFS signal (in=$quietIn, out=$quietOut)", quietOut > quietIn * 1.5f)

        // 3. Downward compression attenuates loud (-6 dBFS) mid signal
        ottComp.reset()
        val loudAmp = 10.0.pow(-6.0 / 20.0).toFloat()
        val loudL = sineBuffer(800f, loudAmp, 16384)
        val loudR = loudL.copyOf()
        val loudIn = rms(loudL, start = 8192, end = 16384)
        ottComp.processStereo(loudL, loudR, 16384)
        assertAllFinite(loudL, "AuraOTT-loud")
        val loudOut = rms(loudL, start = 8192, end = 16384)
        assertTrue("OTT downward compression should attenuate -6 dBFS signal (in=$loudIn, out=$loudOut)", loudOut < loudIn * 0.75f)

        // 4. Silence floor below -60 dB must NOT be boosted into loud noise
        ottComp.reset()
        val floorAmp = 10.0.pow(-75.0 / 20.0).toFloat()
        val floorL = sineBuffer(800f, floorAmp, 8192)
        val floorR = floorL.copyOf()
        ottComp.processStereo(floorL, floorR, 8192)
        val floorOut = rms(floorL, start = 4096, end = 8192)
        assertTrue("OTT noise gate floor must prevent boosting -75 dBFS silence (out=$floorOut)", floorOut < 0.001f)
    }

    @Test
    fun auraMasterEnforcesTruePeakCeilingAndMeasuresBs1770LufsAccurately() {
        // 1. ITU-R BS.1770-4 calibration test:
        // Stereo 1 kHz sine at -14.0 dBFS peak should measure -14.0 ± 0.5 LUFS
        val meter = Bs1770LufsMeter(sr)
        val peakAmp = 10.0.pow(-14.0 / 20.0).toFloat()
        val totalSamples = (sr * 4.0f).toInt() // 4 seconds to fill 3s Short-Term & Integrated windows
        val w = 2.0 * PI * 1000.0 / sr
        for (i in 0 until totalSamples) {
            val s = (peakAmp * sin(w * i)).toFloat()
            meter.processSample(s, s)
        }
        assertEquals("Momentary LUFS on -14 dBFS 1 kHz stereo sine", -14.0f, meter.momentaryLufs, 0.5f)
        assertEquals("Short-Term LUFS on -14 dBFS 1 kHz stereo sine", -14.0f, meter.shortTermLufs, 0.5f)
        assertEquals("Integrated LUFS on -14 dBFS 1 kHz stereo sine", -14.0f, meter.integratedLufs, 0.5f)

        // 2. True-Peak Limiter brickwall ceiling test under heavy +14 dB Drive
        val master = AuraMasterInstance(sr)
        master.setParameter(AuraMasterParams.GLUE_ON, 1f)
        master.setParameter(AuraMasterParams.GLUE_THRESH, -12f)
        master.setParameter(AuraMasterParams.DRIVE, 14f)
        master.setParameter(AuraMasterParams.CEILING, -1.0f)
        master.setParameter(AuraMasterParams.RELEASE, 80f)

        val ceilingLin = 10.0.pow(-1.0 / 20.0).toFloat()
        val frames = 16384
        val l = sineBuffer(440f, 0.7f, frames)
        val r = sineBuffer(660f, 0.7f, frames)
        master.processStereo(l, r, frames)
        assertAllFinite(l, "AuraMaster-L")
        assertAllFinite(r, "AuraMaster-R")

        var maxAbs = 0f
        for (i in 512 until frames) {
            maxAbs = maxOf(maxAbs, abs(l[i]), abs(r[i]))
        }
        assertTrue(
            "AuraMaster limiter must hold peak <= -1.0 dBTP ($ceilingLin), got $maxAbs",
            maxAbs <= ceilingLin + 0.005f
        )
        assertFalse("True-Peak readout should be finite", master.getTruePeakDbTp().isNaN())
    }
}
