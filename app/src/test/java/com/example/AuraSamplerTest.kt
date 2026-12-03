package com.example

import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.sampler.AuraSamplerInstance
import com.example.plugins.sampler.LoadedSamplerPreset
import com.example.plugins.sampler.SampleBuffer
import com.example.plugins.sampler.SampleLoopMode
import com.example.plugins.sampler.SamplerDspMath
import com.example.plugins.sampler.SamplerZone
import com.example.plugins.sampler.SfzParser
import com.example.plugins.sampler.WavSampleDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class AuraSamplerTest {

    @Test
    fun sfzParserHandlesControlGlobalGroupRegionAndOpcodes() {
        val sfzText = """
            // Pianobook / Salamander style test SFZ
            #define ${'$'}REL 0.45
            <control>
            default_path=Samples\Grand Piano\

            <global>
            ampeg_attack=0.005
            ampeg_decay=0.40
            ampeg_sustain=85
            ampeg_release=${'$'}REL
            cutoff=12000
            resonance=3.0

            <group>
            lovel=1 hivel=127
            loop_mode=loop_continuous
            group=1
            off_by=1

            <region>
            sample=Piano C4 Soft.wav
            lokey=c3 hikey=f#4 pitch_keycenter=c4
            lovel=1 hivel=64
            tune=-12 transpose=2 volume=-3.5 pan=-25
            loop_start=120 loop_end=480
            offset=16 end=1000

            <region>
            sample=HiHat Closed.wav
            key=42
            loop_mode=one_shot
            group=2 off_by=2
        """.trimIndent()

        val doc = SfzParser.parseText(sfzText)
        assertEquals("Samples/Grand Piano/", doc.defaultPath)
        assertEquals(2, doc.regions.size)

        val r0 = doc.regions[0]
        assertEquals("Samples/Grand Piano/Piano C4 Soft.wav", r0.sampleRelPath)
        assertEquals(48, r0.loKey) // c3
        assertEquals(66, r0.hiKey) // f#4
        assertEquals(60, r0.pitchKeycenter) // c4
        assertEquals(1, r0.loVel)
        assertEquals(64, r0.hiVel)
        assertEquals(-12f, r0.tuneCents, 0.001f)
        assertEquals(2, r0.transpose)
        assertEquals(-3.5f, r0.volumeDb, 0.001f)
        assertEquals(-25f, r0.pan, 0.001f)
        assertEquals(SampleLoopMode.LOOP_CONTINUOUS, r0.loopMode)
        assertEquals(120, r0.loopStart)
        assertEquals(480, r0.loopEnd)
        assertEquals(16, r0.offset)
        assertEquals(1000, r0.end)
        assertEquals(0.005f, r0.attackSec, 0.0001f)
        assertEquals(0.40f, r0.decaySec, 0.0001f)
        assertEquals(0.85f, r0.sustainLevel, 0.001f)
        assertEquals(0.45f, r0.releaseSec, 0.001f)
        assertEquals(12000f, r0.cutoffHz, 0.1f)
        assertEquals(3.0f, r0.resonanceDb, 0.01f)
        assertEquals(1, r0.groupId)
        assertEquals(1, r0.offByGroup)

        val r1 = doc.regions[1]
        assertEquals(42, r1.loKey)
        assertEquals(42, r1.hiKey)
        assertEquals(42, r1.pitchKeycenter)
        assertEquals(SampleLoopMode.ONE_SHOT, r1.loopMode)
        assertEquals(2, r1.groupId)
        assertEquals(2, r1.offByGroup)
    }

    @Test
    fun hermite4InterpolatorIsExactAtEndpointsAndAccurateOnSineWave() {
        // Exact endpoint pass-through
        assertEquals(0.25f, SamplerDspMath.hermite4(-0.1f, 0.25f, 0.75f, 0.9f, 0f), 1e-6f)
        assertEquals(0.75f, SamplerDspMath.hermite4(-0.1f, 0.25f, 0.75f, 0.9f, 1f), 1e-6f)

        // Exact linear ramp reproduction
        assertEquals(0.55f, SamplerDspMath.hermite4(0.1f, 0.4f, 0.7f, 1.0f, 0.5f), 1e-5f)

        // Smooth sine wave interpolation accuracy
        val omega = 2.0 * PI * 440.0 / 44100.0
        val y0 = sin(10.0 * omega).toFloat()
        val y1 = sin(11.0 * omega).toFloat()
        val y2 = sin(12.0 * omega).toFloat()
        val y3 = sin(13.0 * omega).toFloat()
        val frac = 0.37f
        val expected = sin((11.0 + frac) * omega).toFloat()
        val actual = SamplerDspMath.hermite4(y0, y1, y2, y3, frac)
        assertTrue("Hermite error too high: ${abs(actual - expected)}", abs(actual - expected) < 0.001f)
    }

    @Test
    fun wavDecoderSupports16Bit24BitAnd32BitFloatWav() {
        val tmpDir = java.nio.file.Files.createTempDirectory("aurasampler_wav_test").toFile()
        try {
            val frames = 128
            // 16-bit PCM mono
            val f16 = File(tmpDir, "test16.wav")
            writeTestWav(f16, frames, channels = 1, bitsPerSample = 16, isFloat = false)
            val b16 = WavSampleDecoder.decodeFile(f16)
            assertNotNull(b16)
            assertEquals(frames, b16!!.frameCount)
            assertTrue(b16.dataL.maxOf { abs(it.toInt()) } > 15000)

            // 24-bit PCM stereo
            val f24 = File(tmpDir, "test24.wav")
            writeTestWav(f24, frames, channels = 2, bitsPerSample = 24, isFloat = false)
            val b24 = WavSampleDecoder.decodeFile(f24)
            assertNotNull(b24)
            assertTrue(b24!!.isStereo)
            assertEquals(frames, b24.frameCount)
            assertTrue(b24.dataL.maxOf { abs(it.toInt()) } > 15000)

            // 32-bit IEEE Float mono
            val f32 = File(tmpDir, "test32f.wav")
            writeTestWav(f32, frames, channels = 1, bitsPerSample = 32, isFloat = true)
            val b32 = WavSampleDecoder.decodeFile(f32)
            assertNotNull(b32)
            assertEquals(frames, b32!!.frameCount)
            assertTrue(b32.dataL.maxOf { abs(it.toInt()) } > 15000)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun auraSamplerRegisteredAndRendersPolyphonicLoopingAudioSafely() {
        val desc = AuraPluginRegistry.getDescriptor(AuraPluginIds.AURA_SAMPLER)
        assertNotNull("AuraSampler must be registered in AuraPluginRegistry", desc)
        assertTrue(desc!!.supportsExternalLibraries)

        val sr = 44100f
        val inst = AuraPluginRegistry.createInstrument(AuraPluginIds.AURA_SAMPLER, sr) as AuraSamplerInstance

        // Create synthetic 440 Hz stereo sine buffer
        val len = 1024
        val pcmL = ShortArray(len) { i -> (sin(2.0 * PI * 440.0 * i / sr) * 24000.0).roundToInt().toShort() }
        val pcmR = ShortArray(len) { i -> (sin(2.0 * PI * 440.0 * i / sr + 0.3) * 24000.0).roundToInt().toShort() }
        val zone = SamplerZone(
            loKey = 21,
            hiKey = 108,
            loVel = 0,
            hiVel = 127,
            rootKey = 69,
            coarseTune = 0,
            fineTuneCents = 0f,
            scaleTuning = 100f,
            startOffset = 0,
            endOffset = len,
            loopStart = 100,
            loopEnd = 900,
            loopMode = SampleLoopMode.LOOP_CONTINUOUS,
            attenuationLinear = 1f,
            pan = 0f,
            attackSec = 0.002f,
            decaySec = 0.2f,
            sustainLevel = 0.9f,
            releaseSec = 0.1f,
            filterCutoffHz = 18000f,
            filterResonanceQ = 0.707f,
            groupId = 0,
            offByGroup = 0,
            buffer = SampleBuffer(pcmL, pcmR, sr.toInt())
        )
        val preset = LoadedSamplerPreset("test.sfz", 0, 0, "Test Sine", arrayOf(zone), LoadedSamplerPreset.buildCoveredKeys(arrayOf(zone)))
        inst.setLoadedPresetDirect(preset)

        // Trigger 72 notes (> 64 voice cap) to exercise smart priority voice stealing + stereo rendering
        for (i in 0 until 72) {
            inst.noteOn(36 + (i % 60), 0.85f)
        }
        val outL = FloatArray(512)
        val outR = FloatArray(512)
        inst.renderStereo(outL, outR, 512)

        assertTrue(
            "Active voices must be capped at ${AuraSamplerInstance.MAX_VOICES} (was ${inst.getActiveVoiceCount()})",
            inst.getActiveVoiceCount() in 1..AuraSamplerInstance.MAX_VOICES
        )
        assertTrue("Output must be finite", outL.all { it.isFinite() } && outR.all { it.isFinite() })
        val peak = outL.maxOf { abs(it) }
        assertTrue("Expected audible sampler output (peak=$peak)", peak > 0.01f)
    }

    private fun writeTestWav(file: File, frames: Int, channels: Int, bitsPerSample: Int, isFloat: Boolean) {
        val bytesPerSample = bitsPerSample / 8
        val dataSize = frames * channels * bytesPerSample
        val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataSize)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(if (isFloat) 3 else 1)
        bb.putShort(channels.toShort())
        bb.putInt(44100)
        bb.putInt(44100 * channels * bytesPerSample)
        bb.putShort((channels * bytesPerSample).toShort())
        bb.putShort(bitsPerSample.toShort())
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataSize)
        for (f in 0 until frames) {
            val s = sin(2.0 * PI * 440.0 * f / 44100.0).toFloat() * 0.8f
            for (c in 0 until channels) {
                when {
                    isFloat && bitsPerSample == 32 -> bb.putFloat(s)
                    bitsPerSample == 16 -> bb.putShort((s * 32767f).roundToInt().toShort())
                    bitsPerSample == 24 -> {
                        val v24 = (s * 8388607f).roundToInt()
                        bb.put((v24 and 0xFF).toByte())
                        bb.put(((v24 shr 8) and 0xFF).toByte())
                        bb.put(((v24 shr 16) and 0xFF).toByte())
                    }
                }
            }
        }
        file.writeBytes(bb.array())
    }
}
