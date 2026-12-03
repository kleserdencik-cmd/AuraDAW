package com.example

import com.example.plugins.sampler.AuraSamplerInstance
import com.example.plugins.sampler.CrossfadeRange
import com.example.plugins.sampler.EnvelopeSpec
import com.example.plugins.sampler.ModDestination
import com.example.plugins.sampler.ModRoute
import com.example.plugins.sampler.ModSource
import com.example.plugins.sampler.OffMode
import com.example.plugins.sampler.RoundRobinMode
import com.example.plugins.sampler.SampleBuffer
import com.example.plugins.sampler.SampleDirection
import com.example.plugins.sampler.SampleLoopMode
import com.example.plugins.sampler.SamplerDspLuts
import com.example.plugins.sampler.SamplerFilterType
import com.example.plugins.sampler.SamplerFormatRegistry
import com.example.plugins.sampler.SamplerGroup
import com.example.plugins.sampler.SamplerInstrument
import com.example.plugins.sampler.SamplerRegion
import com.example.plugins.sampler.SfzParser
import com.example.plugins.sampler.TriggerMode
import com.example.plugins.sampler.XfadeCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class UniversalSamplerCoreTest {

    private fun makeSineBuffer(freqHz: Double, frames: Int = 2048, sampleRate: Int = 44100, amp: Float = 0.8f): SampleBuffer {
        val pcm = ShortArray(frames) { i ->
            (sin(2.0 * PI * freqHz * i / sampleRate) * 32767.0 * amp).roundToInt().coerceIn(-32767, 32767).toShort()
        }
        return SampleBuffer(pcm, null, sampleRate)
    }

    private fun makeConstantBuffer(value: Float, frames: Int = 2048, sampleRate: Int = 44100): SampleBuffer {
        val s = (value * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
        val pcm = ShortArray(frames) { s }
        return SampleBuffer(pcm, null, sampleRate)
    }

    private fun rms(buf: FloatArray, start: Int = 0, end: Int = buf.size): Float {
        var acc = 0.0
        val n = (end - start).coerceAtLeast(1)
        for (i in start until end) {
            val v = buf[i].toDouble()
            acc += v * v
        }
        return sqrt(acc / n).toFloat()
    }

    @Test
    fun dspLutsAreAccurateForPanLawCrossfadeDbAndCents() {
        // Strict -3 dB constant-power pan law at center: L = R = sqrt(0.5) ≈ 0.7071
        assertEquals(0.7071f, SamplerDspLuts.panGainL(0f), 0.002f)
        assertEquals(0.7071f, SamplerDspLuts.panGainR(0f), 0.002f)
        assertEquals(1f, SamplerDspLuts.panGainL(-1f), 0.002f)
        assertEquals(0f, SamplerDspLuts.panGainR(-1f), 0.002f)
        assertEquals(0f, SamplerDspLuts.panGainL(1f), 0.002f)
        assertEquals(1f, SamplerDspLuts.panGainR(1f), 0.002f)

        // Constant power across pan sweep: L^2 + R^2 == 1.0
        for (step in -10..10) {
            val p = step / 10f
            val l = SamplerDspLuts.panGainL(p)
            val r = SamplerDspLuts.panGainR(p)
            assertEquals(1.0f, l * l + r * r, 0.004f)
        }

        // Equal-power crossfade: sin^2 + cos^2 == 1.0
        for (step in 0..10) {
            val t = step / 10f
            val fin = SamplerDspLuts.equalPowerIn(t)
            val fout = SamplerDspLuts.equalPowerOut(t)
            assertEquals(1.0f, fin * fin + fout * fout, 0.004f)
        }

        // Exponential decay & attack endpoints
        assertEquals(1f, SamplerDspLuts.expDecayCurve(0f), 0.002f)
        assertEquals(0f, SamplerDspLuts.expDecayCurve(1f), 0.002f)
        assertTrue(SamplerDspLuts.expDecayCurve(0.5f) < 0.25f) // concave decay
        assertEquals(0f, SamplerDspLuts.expAttackCurve(0f), 0.002f)
        assertEquals(1f, SamplerDspLuts.expAttackCurve(1f), 0.002f)
        assertTrue(SamplerDspLuts.expAttackCurve(0.5f) > 0.7f) // convex fast rise

        // dB to linear and cents to ratio
        assertEquals(1f, SamplerDspLuts.dbToLinearFast(0f), 0.002f)
        assertEquals(0.5f, SamplerDspLuts.dbToLinearFast(-6.0206f), 0.005f)
        assertEquals(2f, SamplerDspLuts.centsToRatioFast(1200f), 0.002f)
        assertEquals(0.5f, SamplerDspLuts.centsToRatioFast(-1200f), 0.002f)
        assertEquals(1f, SamplerDspLuts.centsToRatioFast(0f), 0.001f)
    }

    @Test
    fun unifiedInstrumentCsrLookupAndFormatRegistryWork() {
        val tmpDir = java.nio.file.Files.createTempDirectory("sampler_reg_test").toFile()
        try {
            val sf2 = java.io.File(tmpDir, "piano.sf2").apply { writeBytes(ByteArray(4)) }
            val sfz = java.io.File(tmpDir, "strings.sfz").apply { writeText("<region> sample=a.wav") }
            assertNotNull(SamplerFormatRegistry.findLoader(sf2))
            assertNotNull(SamplerFormatRegistry.findLoader(sfz))
            assertTrue(SamplerFormatRegistry.allSupportedExtensions().containsAll(listOf("sf2", "sfz")))
        } finally {
            tmpDir.deleteRecursively()
        }

        val buf = makeSineBuffer(440.0)
        val r1 = SamplerRegion(loKey = 48, hiKey = 60, rootKey = 60, endOffset = buf.frameCount, buffer = buf)
        val r2 = SamplerRegion(loKey = 60, hiKey = 72, rootKey = 60, endOffset = buf.frameCount, buffer = buf)
        val inst = SamplerInstrument.build(
            libraryPath = "test.sfz",
            bank = 0,
            preset = 0,
            presetName = "CSR Test",
            formatTag = "SFZ",
            groups = arrayOf(SamplerGroup.DEFAULT),
            regions = arrayOf(r1, r2)
        )

        // Note 60 belongs to both r1 and r2; note 48 only r1; note 47 none
        assertEquals(0, inst.noteRegionOffsets[48] - inst.noteRegionOffsets[47])
        assertEquals(1, inst.noteRegionOffsets[49] - inst.noteRegionOffsets[48])
        assertEquals(2, inst.noteRegionOffsets[61] - inst.noteRegionOffsets[60])
        assertTrue(inst.coveredKeys[60])
        assertFalse(inst.coveredKeys[47])
    }

    @Test
    fun voicePoolHandles64VoicesAndSmartStealingCleanly() {
        val sr = 44100f
        val engine = AuraSamplerInstance(sr, voicePoolSize = 64)
        val buf = makeSineBuffer(440.0, frames = 2048)
        val region = SamplerRegion(
            loKey = 21,
            hiKey = 108,
            rootKey = 69,
            endOffset = buf.frameCount,
            loopStart = 128,
            loopEnd = 1900,
            loopMode = SampleLoopMode.LOOP_CONTINUOUS,
            ampEnv = EnvelopeSpec(attackSec = 0.001f, decaySec = 0.1f, sustainLevel = 0.9f, releaseSec = 0.2f),
            buffer = buf
        )
        val inst = SamplerInstrument.build("pool.sfz", 0, 0, "Pool64", "SFZ", arrayOf(SamplerGroup.DEFAULT), arrayOf(region))
        engine.setInstrumentDirect(inst)

        // Trigger 76 notes across the keyboard (> 64 voices)
        for (i in 0 until 76) {
            engine.noteOn(30 + (i % 64), 0.8f)
        }
        val outL = FloatArray(512)
        val outR = FloatArray(512)
        engine.renderStereo(outL, outR, 512)
        assertEquals(64, engine.getActiveVoiceCount())
        assertTrue(outL.all { it.isFinite() } && outR.all { it.isFinite() })
        assertTrue(outL.maxOf { abs(it) } > 0.05f)
        assertTrue(outL.maxOf { abs(it) } <= 1.05f)
    }

    @Test
    fun roundRobinCyclesThroughSequentialLayersWithoutRepeats() {
        val sr = 44100f
        val engine = AuraSamplerInstance(sr)
        // Use 3 distinct constant DC amplitudes (0.2, 0.5, 0.9) so we can verify exact RR cycling
        val b1 = makeConstantBuffer(0.20f)
        val b2 = makeConstantBuffer(0.50f)
        val b3 = makeConstantBuffer(0.90f)
        val rrGroup = SamplerGroup(index = 0, name = "RR", roundRobinMode = RoundRobinMode.SEQUENTIAL, roundRobinLength = 3)
        val regions = arrayOf(
            SamplerRegion(groupIndex = 0, loKey = 60, hiKey = 60, rootKey = 60, endOffset = b1.frameCount, seqLength = 3, seqPosition = 1, ampEnv = EnvelopeSpec(attackSec = 0.0005f, sustainLevel = 1f, releaseSec = 0.002f), buffer = b1),
            SamplerRegion(groupIndex = 0, loKey = 60, hiKey = 60, rootKey = 60, endOffset = b2.frameCount, seqLength = 3, seqPosition = 2, ampEnv = EnvelopeSpec(attackSec = 0.0005f, sustainLevel = 1f, releaseSec = 0.002f), buffer = b2),
            SamplerRegion(groupIndex = 0, loKey = 60, hiKey = 60, rootKey = 60, endOffset = b3.frameCount, seqLength = 3, seqPosition = 3, ampEnv = EnvelopeSpec(attackSec = 0.0005f, sustainLevel = 1f, releaseSec = 0.002f), buffer = b3)
        )
        val inst = SamplerInstrument.build("rr.sfz", 0, 0, "RR3", "SFZ", arrayOf(rrGroup), regions)
        engine.setInstrumentDirect(inst)
        assertTrue(inst.hasRoundRobin)

        val peaks = FloatArray(4)
        val l = FloatArray(256)
        val r = FloatArray(256)
        for (hit in 0 until 4) {
            engine.allNotesOff()
            engine.renderStereo(l, r, 256)
            engine.noteOn(60, 1.0f)
            engine.renderStereo(l, r, 256)
            peaks[hit] = l.maxOf { abs(it) }
        }

        assertTrue("Expected RR step 2 > step 1 (${peaks[1]} vs ${peaks[0]})", peaks[1] > peaks[0] * 1.8f)
        assertTrue("Expected RR step 3 > step 2 (${peaks[2]} vs ${peaks[1]})", peaks[2] > peaks[1] * 1.4f)
        assertEquals("Expected RR step 4 to wrap to step 1", peaks[0], peaks[3], 0.03f)
    }

    @Test
    fun keyswitchesSilentlySwitchArticulations() {
        val sr = 44100f
        val engine = AuraSamplerInstance(sr)
        val quietBuf = makeSineBuffer(220.0, amp = 0.15f)
        val loudBuf = makeSineBuffer(880.0, amp = 0.90f)

        val gPizz = SamplerGroup(index = 0, name = "Pizz", keyswitchLo = 24, keyswitchHi = 25, keyswitchKey = 24)
        val gArco = SamplerGroup(index = 1, name = "Arco", keyswitchLo = 24, keyswitchHi = 25, keyswitchKey = 25)

        val rPizz = SamplerRegion(groupIndex = 0, loKey = 48, hiKey = 72, rootKey = 60, endOffset = quietBuf.frameCount, swLoKey = 24, swHiKey = 25, swLast = 24, ampEnv = EnvelopeSpec(attackSec = 0.001f, sustainLevel = 1f, releaseSec = 0.01f), buffer = quietBuf)
        val rArco = SamplerRegion(groupIndex = 1, loKey = 48, hiKey = 72, rootKey = 60, endOffset = loudBuf.frameCount, swLoKey = 24, swHiKey = 25, swLast = 25, ampEnv = EnvelopeSpec(attackSec = 0.001f, sustainLevel = 1f, releaseSec = 0.01f), buffer = loudBuf)

        val inst = SamplerInstrument.build(
            libraryPath = "ks.sfz",
            bank = 0,
            preset = 0,
            presetName = "Strings KS",
            formatTag = "SFZ",
            groups = arrayOf(gPizz, gArco),
            regions = arrayOf(rPizz, rArco),
            keyswitchLabels = mapOf(24 to "Pizzicato", 25 to "Arco"),
            defaultKeyswitchKey = 24
        )
        engine.setInstrumentDirect(inst)
        assertEquals(24, engine.getActiveKeyswitchKey())
        assertTrue(inst.keyswitchKeys[24] && inst.keyswitchKeys[25])

        val l = FloatArray(512)
        val r = FloatArray(512)

        engine.noteOn(60, 1.0f)
        engine.renderStereo(l, r, 512)
        val rmsPizz = rms(l, 64, 512)
        engine.allNotesOff()
        engine.renderStereo(l, r, 512)

        engine.noteOn(25, 1.0f)
        assertEquals(25, engine.getActiveKeyswitchKey())
        assertEquals(0, engine.getActiveVoiceCount())

        engine.noteOn(60, 1.0f)
        engine.renderStereo(l, r, 512)
        val rmsArco = rms(l, 64, 512)
        assertTrue("Expected Arco ($rmsArco) significantly louder than Pizz ($rmsPizz)", rmsArco > rmsPizz * 3.0f)
    }

    @Test
    fun releaseTriggerFiresOnNoteOffWithRtDecay() {
        val sr = 44100f
        val engine = AuraSamplerInstance(sr)
        val attackBuf = makeSineBuffer(440.0, frames = 4096, amp = 0.4f)
        val relBuf = makeSineBuffer(1200.0, frames = 4096, amp = 0.85f)

        val rAttack = SamplerRegion(
            loKey = 60, hiKey = 60, rootKey = 60, endOffset = attackBuf.frameCount,
            triggerMode = TriggerMode.ATTACK,
            ampEnv = EnvelopeSpec(attackSec = 0.001f, sustainLevel = 0.8f, releaseSec = 0.002f),
            buffer = attackBuf
        )
        val rRelease = SamplerRegion(
            loKey = 60, hiKey = 60, rootKey = 60, endOffset = relBuf.frameCount,
            triggerMode = TriggerMode.RELEASE,
            rtDecayDbPerSec = 6f,
            ampEnv = EnvelopeSpec(attackSec = 0.001f, sustainLevel = 1f, releaseSec = 0.1f),
            loopMode = SampleLoopMode.ONE_SHOT,
            buffer = relBuf
        )
        val inst = SamplerInstrument.build("rt.sfz", 0, 0, "Piano RT", "SFZ", arrayOf(SamplerGroup.DEFAULT), arrayOf(rAttack, rRelease))
        assertTrue(inst.hasReleaseTriggers)
        engine.setInstrumentDirect(inst)

        val l = FloatArray(512)
        val r = FloatArray(512)
        engine.noteOn(60, 0.9f)
        engine.renderStereo(l, r, 512)
        assertEquals(1, engine.getActiveVoiceCount())

        engine.noteOff(60)
        engine.renderStereo(l, r, 512)
        assertTrue("Release trigger voice should have spawned", engine.getActiveVoiceCount() >= 1)
        engine.renderStereo(l, r, 512)
        val relRms = rms(l)
        assertTrue("Expected audible release trigger tail (rms=$relRms)", relRms > 0.05f)
    }

    @Test
    fun realtimeCc1EqualPowerCrossfadeMorphsLayersSmoothly() {
        val sr = 44100f
        val engine = AuraSamplerInstance(sr)
        val softBuf = makeSineBuffer(220.0, frames = 2048, amp = 0.15f)
        val loudBuf = makeSineBuffer(220.0, frames = 2048, amp = 0.90f)

        val rSoft = SamplerRegion(
            loKey = 60, hiKey = 60, rootKey = 60, endOffset = softBuf.frameCount,
            loopStart = 0, loopEnd = 2000, loopMode = SampleLoopMode.LOOP_CONTINUOUS,
            ccCrossfade = CrossfadeRange(inLo = -1, inHi = -1, outLo = 32, outHi = 96, curve = XfadeCurve.EQUAL_POWER, ccNumber = 1),
            ampEnv = EnvelopeSpec(attackSec = 0.001f, sustainLevel = 1f, releaseSec = 0.1f),
            buffer = softBuf
        )
        val rLoud = SamplerRegion(
            loKey = 60, hiKey = 60, rootKey = 60, endOffset = loudBuf.frameCount,
            loopStart = 0, loopEnd = 2000, loopMode = SampleLoopMode.LOOP_CONTINUOUS,
            ccCrossfade = CrossfadeRange(inLo = 32, inHi = 96, outLo = -1, outHi = -1, curve = XfadeCurve.EQUAL_POWER, ccNumber = 1),
            ampEnv = EnvelopeSpec(attackSec = 0.001f, sustainLevel = 1f, releaseSec = 0.1f),
            buffer = loudBuf
        )
        val inst = SamplerInstrument.build("xf.sfz", 0, 0, "Brass XF", "SFZ", arrayOf(SamplerGroup.DEFAULT), arrayOf(rSoft, rLoud))
        assertTrue(inst.hasCcCrossfade)
        engine.setInstrumentDirect(inst)

        val l = FloatArray(512)
        val r = FloatArray(512)

        engine.setControlChange(1, 0.0f)
        engine.noteOn(60, 1.0f)
        repeat(6) { engine.renderStereo(l, r, 512) }
        val rmsLowCc = rms(l)

        engine.setControlChange(1, 1.0f)
        repeat(8) { engine.renderStereo(l, r, 512) }
        val rmsHighCc = rms(l)

        assertTrue("Expected real-time CC1 crossfade to increase loudness ($rmsHighCc vs $rmsLowCc)", rmsHighCc > rmsLowCc * 3.0f)
    }

    @Test
    fun multiModeSvfLoopCrossfadeAndReversePlaybackRenderCleanly() {
        val sr = 44100f
        val engine = AuraSamplerInstance(sr)
        // Two-tone signal (400 Hz + 4000 Hz) so LP, HP, BP, and Notch all have clear passband energy around 1500 Hz
        val pcm = ShortArray(2048) { i ->
            val v = (sin(2.0 * PI * 400.0 * i / sr) * 0.45 + sin(2.0 * PI * 4000.0 * i / sr) * 0.45) * 32767.0
            v.roundToInt().coerceIn(-32767, 32767).toShort()
        }
        val buf = SampleBuffer(pcm, null, sr.toInt())

        val region = SamplerRegion(
            loKey = 60, hiKey = 60, rootKey = 60, endOffset = buf.frameCount,
            loopStart = 256, loopEnd = 1800,
            loopMode = SampleLoopMode.LOOP_CONTINUOUS,
            loopCrossfadeSamples = 128,
            direction = SampleDirection.REVERSE,
            filterType = SamplerFilterType.LP_4P,
            filterCutoffHz = 1500f,
            filterResonanceQ = 1.2f,
            ampEnv = EnvelopeSpec(delaySec = 0.002f, attackSec = 0.005f, holdSec = 0.01f, decaySec = 0.05f, sustainLevel = 0.8f, releaseSec = 0.05f),
            modRoutes = arrayOf(ModRoute(ModSource.CC1_MOD_WHEEL, ModDestination.FILTER_CUTOFF_CENTS, 300f)),
            buffer = buf
        )
        val inst = SamplerInstrument.build("adv.sfz", 0, 0, "Reverse 24dB", "SFZ", arrayOf(SamplerGroup.DEFAULT), arrayOf(region))
        engine.setInstrumentDirect(inst)

        val l = FloatArray(512)
        val r = FloatArray(512)
        for (mode in 0..5) {
            engine.setParameter("filter_mode", mode.toFloat())
            engine.noteOn(60, 0.9f)
            repeat(5) { engine.renderStereo(l, r, 512) }
            assertTrue("Mode $mode output must be finite", l.all { it.isFinite() } && r.all { it.isFinite() })
            assertTrue("Mode $mode must produce audible sound (rms=${rms(l)})", rms(l) > 0.01f)
            engine.allNotesOff()
            engine.renderStereo(l, r, 512)
        }
    }

    @Test
    fun sfzV2ParserExtractsMasterInheritanceRoundRobinKeyswitchesCrossfadesAndModulation() {
        val sfz = """
            <control>
            default_path=Samples/
            <global>
            ampeg_delay=0.01
            ampeg_hold=0.05
            ampeg_attack=0.02
            ampeg_decay=0.3
            ampeg_sustain=75
            ampeg_release=0.4
            <master>
            sw_lokey=c1 sw_hikey=d1 sw_default=c1
            fil_type=lpf_4p
            cutoff=4000
            cutoff_oncc1=2400
            <group>
            group_label=Sustains
            sw_last=c1
            sw_label=Sustain
            seq_length=2
            off_mode=normal
            off_time=0.08
            polyphony=16
            xfin_locc1=0 xfin_hicc1=64
            xf_cccurve=power
            loop_crossfade=0.02
            <region>
            sample=vl_sus_rr1.wav
            seq_position=1
            lokey=c3 hikey=c5 pitch_keycenter=c4
            direction=reverse
            <region>
            sample=vl_rel.wav
            trigger=release
            rt_decay=4.5
            key=c4
        """.trimIndent()

        val doc = SfzParser.parseText(sfz)
        assertEquals(2, doc.regions.size)
        assertEquals(24, doc.defaultKeyswitch) // c1

        val r0 = doc.regions[0]
        assertEquals("Samples/vl_sus_rr1.wav", r0.sampleRelPath)
        assertEquals(24, r0.swLoKey) // c1
        assertEquals(26, r0.swHiKey) // d1
        assertEquals(24, r0.swLast)
        assertEquals("Sustain", r0.swLabel)
        assertEquals(SamplerFilterType.LP_4P, r0.filterType)
        assertEquals(2, r0.seqLength)
        assertEquals(1, r0.seqPosition)
        assertEquals(OffMode.NORMAL, r0.offMode)
        assertEquals(0.08f, r0.offTimeSec, 0.001f)
        assertEquals(16, r0.polyphonyLimit)
        assertEquals(SampleDirection.REVERSE, r0.direction)
        assertEquals(0.01f, r0.delaySec, 0.001f)
        assertEquals(0.05f, r0.holdSec, 0.001f)
        assertEquals(0.02f, r0.loopCrossfadeSec, 0.001f)
        assertTrue(r0.ccCrossfade.isEnabled)
        assertEquals(1, r0.ccCrossfade.ccNumber)
        assertEquals(XfadeCurve.EQUAL_POWER, r0.ccCrossfade.curve)
        assertTrue(r0.modRoutes.any { it.source == ModSource.CC1_MOD_WHEEL && it.destination == ModDestination.FILTER_CUTOFF_CENTS })

        val r1 = doc.regions[1]
        assertEquals(TriggerMode.RELEASE, r1.triggerMode)
        assertEquals(4.5f, r1.rtDecayDbPerSec, 0.01f)
    }
}
