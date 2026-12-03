package com.example

import com.example.plugins.sampler.AndroidAudioSampleDecoder
import com.example.plugins.sampler.AuraSamplerInstance
import com.example.plugins.sampler.ModDestination
import com.example.plugins.sampler.OffMode
import com.example.plugins.sampler.SampleLoopMode
import com.example.plugins.sampler.SamplerGroupRole
import com.example.plugins.sampler.SamplerInstrument
import com.example.plugins.sampler.SamplerRegion
import com.example.plugins.sampler.SamplerSampleCache
import com.example.plugins.sampler.SfzParser
import com.example.plugins.sampler.SoundFont2Parser
import com.example.plugins.sampler.TriggerMode
import com.example.plugins.sampler.WavSampleDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class SfzV2AndSf3Test {

    @Test
    fun sfzV2_cycleProtectedInclude_defineLengthSort_controlAndSpaceSafeOpcodes() {
        val dir = Files.createTempDirectory("sfz_v2_preproc").toFile()
        try {
            val shared = File(dir, "common.sfzh")
            shared.writeText(
                """
                // Shared tuning header
                tune=5
                """.trimIndent()
            )
            val fileB = File(dir, "cycle_b.sfz")
            fileB.writeText(
                """
                #include "main.sfz"
                #include "common.sfzh"
                <group> group_label=Legato Intervals trigger=legato sw_previous=c4
                <region> sample=Grand Piano\C4 Soft (Close).wav key=d4
                """.trimIndent()
            )
            val mainSfz = File(dir, "main.sfz")
            mainSfz.writeText(
                """
                #define ${'$'}VEL 10
                #define ${'$'}VEL10 127
                <control>
                default_path=Samples\Close Mic\
                set_cc1=96
                label_cc1=Dynamics
                set_cc11=110
                label_cc11=Expression

                <global>
                ampeg_attack=0.015
                ampeg_release=0.45
                cutoff=4000
                cutoff_cc74=2400
                gain_cc11=6
                amplitude_oncc1=100
                pitchlfo_freq=5.5
                pitchlfo_delay=0.1
                pitchlfo_fade=0.35
                pitchlfo_depthcc1=45

                <group> group_label=Sustain Articulation sw_lokey=c1 sw_hikey=d1 sw_default=c1 sw_last=c1 sw_label=Long Sustain (Vib) note_polyphony=1
                <region> sample=Grand Piano/C4 Soft (Close).wav lokey=59 hikey=61 pitch_keycenter=c4 lovel=${'$'}VEL hivel=${'$'}VEL10

                <group> trigger=release rt_decay=4.5
                <region> sample=Release/Rel C4.wav key=c4

                #include "cycle_b.sfz"
                """.trimIndent()
            )

            val doc = SfzParser.parseText(mainSfz.readText(), dir, sourceFile = mainSfz)
            assertEquals("Samples/Close Mic/", doc.defaultPath)
            assertEquals(24, doc.defaultKeyswitch) // c1 = 24
            assertEquals("Long Sustain (Vib)", doc.keyswitchLabels[24])
            assertEquals("Dynamics", doc.ccLabels[1])
            assertEquals("Expression", doc.ccLabels[11])
            assertEquals(96f / 127f, doc.initialCcValues[1] ?: -1f, 0.01f)
            assertEquals(110f / 127f, doc.initialCcValues[11] ?: -1f, 0.01f)

            assertEquals(3, doc.regions.size)

            // Region 0: Sustain Keyswitch with space-safe path & length-sorted #define
            val r0 = doc.regions[0]
            assertEquals("Samples/Close Mic/Grand Piano/C4 Soft (Close).wav", r0.sampleRelPath)
            assertEquals(59, r0.loKey)
            assertEquals(61, r0.hiKey)
            assertEquals(60, r0.pitchKeycenter)
            assertEquals(10, r0.loVel)
            assertEquals(127, r0.hiVel)
            assertEquals(1, r0.notePolyphonyLimit)
            assertEquals(5.5f, r0.vibLfo.freqHz, 0.01f)
            assertEquals(0.35f, r0.vibLfo.fadeSec, 0.01f)
            assertEquals(45f, r0.vibLfo.cc1ToPitchCents, 0.01f)
            assertEquals(1, r0.vibLfo.depthCcNumber)
            assertTrue(r0.modRoutes.any { it.destination == ModDestination.FILTER_CUTOFF_CENTS && it.ccNumber == 74 })
            assertTrue(r0.modRoutes.any { it.destination == ModDestination.AMP_GAIN_DB && it.ccNumber == 11 })
            assertTrue(r0.modRoutes.any { it.destination == ModDestination.AMP_LINEAR_SCALE && it.ccNumber == 1 && abs(it.amount - 1f) < 0.01f })

            // Region 1: Release trigger group
            val r1 = doc.regions[1]
            assertEquals(TriggerMode.RELEASE, r1.triggerMode)
            assertEquals(4.5f, r1.rtDecayDbPerSec, 0.01f)

            // Region 2: Included legato interval with sw_previous=c4 (60) and Windows backslash normalized
            val r2 = doc.regions[2]
            assertEquals(TriggerMode.LEGATO, r2.triggerMode)
            assertEquals(60, r2.swPrevious)
            assertEquals(62, r2.loKey)
            assertEquals("Samples/Close Mic/Grand Piano/C4 Soft (Close).wav", r2.sampleRelPath)

            // Automatic SamplerGroupRole classification
            assertEquals(3, doc.groups.size)
            assertEquals(SamplerGroupRole.KEYSWITCH_ARTICULATION, doc.groups[0].role)
            assertEquals(SamplerGroupRole.RELEASE, doc.groups[1].role)
            assertEquals(SamplerGroupRole.LEGATO_INTERVAL, doc.groups[2].role)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun dfdStreaming_longWavReadsSeamlesslyPastPreloadHead() {
        val dir = Files.createTempDirectory("dfd_wav_test").toFile()
        try {
            val wavFile = File(dir, "long_sine_24bit.wav")
            val totalFrames = 12_000
            writePcm24StereoWav(wavFile, totalFrames, sampleRate = 44100, freqHz = 440.0)

            val preload = 2048
            val buf = WavSampleDecoder.decodeForSampler(wavFile, preloadFrames = preload)
            assertNotNull("Expected valid DFD sample buffer", buf)
            buf!!
            assertTrue("Expected DFD streaming to be active for long WAV", buf.isDfdStreaming)
            assertEquals(preload, buf.preloadFrameCount)
            assertEquals(totalFrames, buf.frameCount)
            assertTrue(buf.isStereo)

            val region = SamplerRegion(
                loKey = 0,
                hiKey = 127,
                rootKey = 60,
                buffer = buf,
                loopMode = SampleLoopMode.NO_LOOP
            )
            val inst = SamplerInstrument.build(
                libraryPath = wavFile.absolutePath,
                bank = 0,
                preset = 0,
                presetName = "DFD Test",
                formatTag = "SFZ",
                groups = emptyArray(),
                regions = arrayOf(region)
            )
            assertTrue(inst.hasDfdStreams)

            val engine = AuraSamplerInstance(44100f)
            engine.setInstrumentDirect(inst)
            engine.noteOn(60, 0.9f)

            val blockL = FloatArray(512)
            val blockR = FloatArray(512)
            var peakInPreload = 0f
            var peakInDfdTail = 0f

            // Render 12 blocks = 6144 frames (well past 2048 preload boundary!)
            for (b in 0 until 12) {
                engine.fulfillPendingDfdSync()
                blockL.fill(0f)
                blockR.fill(0f)
                engine.renderStereo(blockL, blockR, 512)
                for (i in 0 until 512) {
                    val l = blockL[i]
                    val r = blockR[i]
                    assertTrue("Non-finite audio at block $b", l.isFinite() && r.isFinite())
                    val a = maxOf(abs(l), abs(r))
                    if (b < 3) peakInPreload = maxOf(peakInPreload, a)
                    if (b >= 6) peakInDfdTail = maxOf(peakInDfdTail, a)
                }
            }

            assertTrue("Expected strong signal inside RAM preload head (got $peakInPreload)", peakInPreload > 0.05f)
            assertTrue("Expected continuous DFD audio past frame 3072 (got $peakInDfdTail)", peakInDfdTail > 0.05f)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sfzV2_swPreviousAndNotePolyphonyWorkInEngine() {
        val dir = Files.createTempDirectory("sfz_v2_engine").toFile()
        try {
            val wavDir = File(dir, "Samples").apply { mkdirs() }
            writePcm16MonoWav(File(wavDir, "sustain.wav"), 4000, 44100, 261.63)
            writePcm16MonoWav(File(wavDir, "legato_c_to_d.wav"), 4000, 44100, 587.33)

            val sfzFile = File(dir, "legato_test.sfz")
            sfzFile.writeText(
                """
                <control> default_path=Samples/
                <group> group_label=Sustain note_polyphony=1
                <region> sample=sustain.wav lokey=c4 hikey=e4 pitch_keycenter=c4
                <group> group_label=Legato trigger=legato sw_previous=c4
                <region> sample=legato_c_to_d.wav key=d4
                """.trimIndent()
            )

            val inst = SfzParser.loadInstrument(sfzFile)
            assertNotNull(inst)
            inst!!
            assertEquals(2, inst.groupCount)
            assertEquals(SamplerGroupRole.SUSTAIN, inst.groups[0].role)
            assertEquals(SamplerGroupRole.LEGATO_INTERVAL, inst.groups[1].role)

            val engine = AuraSamplerInstance(44100f)
            engine.setInstrumentDirect(inst)

            val l = FloatArray(128)
            val r = FloatArray(128)

            // Repeated triggers on same pitch C4 (60) must respect note_polyphony=1 (choke older same-note voice)
            engine.noteOn(60, 0.9f)
            engine.renderStereo(l, r, 128)
            engine.noteOn(60, 0.9f)
            engine.renderStereo(l, r, 128)
            // After fast choke finishes (a few blocks), only 1 voice remains on C4
            repeat(8) { engine.renderStereo(l, r, 128) }
            assertEquals(1, engine.getActiveVoiceCount())

            // Now press D4 (62) while C4 (60) is held -> sw_previous=60 + trigger=legato matches!
            engine.noteOn(62, 0.9f)
            l.fill(0f)
            r.fill(0f)
            engine.renderStereo(l, r, 128)
            assertTrue("Expected sustain + legato interval voices active", engine.getActiveVoiceCount() >= 2)
            assertTrue("Expected finite non-zero output", l.any { abs(it) > 0.01f } && l.all { it.isFinite() })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sf3_lazyMetadata_byteOffsetSlicing_zeroBasedLoops_stereoLink_andLruCache() {
        val dir = Files.createTempDirectory("sf3_test").toFile()
        val decodedCalls = CopyOnWriteArrayList<Triple<Long, Long, Int>>()
        val decodeCounter = AtomicInteger(0)

        try {
            val sf3File = File(dir, "test_bank.sf3")
            val layout = writeMinimalSf3File(sf3File)

            SamplerSampleCache.clear()
            SoundFont2Parser.invalidateCache(sf3File.absolutePath)

            AndroidAudioSampleDecoder.testOggSliceDecoder = { _, offset, length, fallbackSr ->
                decodeCounter.incrementAndGet()
                decodedCalls.add(Triple(offset, length, fallbackSr))
                val frames = 1024
                val freq = if (offset == layout.smplOffset + layout.p0LeftStart) 440.0 else 554.37
                val pcm = ShortArray(frames) { idx ->
                    (sin(2.0 * PI * freq * idx / fallbackSr) * 20000.0).toInt().toShort()
                }
                AndroidAudioSampleDecoder.DecodedPcm(pcm, null, fallbackSr)
            }

            // 1. Metadata parsing MUST be lazy — ZERO Ogg slices decoded!
            val meta = SoundFont2Parser.parseMetadata(sf3File)
            assertNotNull("Expected valid SF3 metadata", meta)
            meta!!
            assertTrue("Expected isSf3=true", meta.isSf3)
            assertEquals("Test SF3 Bank", meta.bankName)
            assertEquals(2, meta.presetRefs.size)
            assertEquals(0, decodeCounter.get())

            // 2. Load Preset 0 (stereo pair Left+Right): MUST decode ONLY Preset 0's 2 slices (NOT Preset 1!)
            val inst0 = SoundFont2Parser.loadInstrument(sf3File, bank = 0, preset = 0)
            assertNotNull("Expected loaded SF3 preset 0", inst0)
            inst0!!
            assertEquals("SF3", inst0.formatTag)
            assertEquals(2, decodeCounter.get())
            assertEquals(1, inst0.zoneCount) // Stereo pair merged into 1 stereo region!

            val region = inst0.regions[0]
            assertTrue("Expected linked L/R Vorbis samples merged into stereo buffer", region.buffer.isStereo)
            assertEquals(SampleLoopMode.LOOP_CONTINUOUS, region.loopMode)
            // Verify 0-based loop points (120..880) were NOT corrupted by subtracting dwStart byte offset!
            assertEquals(120, region.loopStart)
            assertEquals(880, region.loopEnd)
            assertEquals(7, region.groupId) // exclusiveClass -> choke group
            assertEquals(7, region.offByGroup)
            assertEquals(OffMode.FAST, region.offMode)

            // Verify exact byte-offset slicing into smpl chunk
            val offsetsSeen = decodedCalls.map { it.first to it.second }.toSet()
            assertTrue(offsetsSeen.contains((layout.smplOffset + layout.p0LeftStart) to (layout.p0LeftEnd - layout.p0LeftStart)))
            assertTrue(offsetsSeen.contains((layout.smplOffset + layout.p0RightStart) to (layout.p0RightEnd - layout.p0RightStart)))

            // 3. Reloading Preset 0 hits SamplerSampleCache -> ZERO extra decodes!
            val inst0Cached = SoundFont2Parser.loadInstrument(sf3File, bank = 0, preset = 0)
            assertNotNull(inst0Cached)
            assertEquals(2, decodeCounter.get())

            // 4. Switching to Preset 1 lazily decodes ONLY Preset 1's 1 slice!
            val inst1 = SoundFont2Parser.loadInstrument(sf3File, bank = 0, preset = 1)
            assertNotNull(inst1)
            assertEquals(3, decodeCounter.get())

            // 5. Render audio from Preset 0 to confirm full playback pipeline
            val engine = AuraSamplerInstance(44100f)
            engine.setInstrumentDirect(inst0)
            engine.noteOn(60, 0.9f)
            val outL = FloatArray(256)
            val outR = FloatArray(256)
            engine.renderStereo(outL, outR, 256)
            assertTrue("Expected finite stereo audio from SF3 preset", outL.all { it.isFinite() } && outR.all { it.isFinite() })
            assertTrue("Expected non-zero L/R audio from SF3 preset", outL.any { abs(it) > 0.02f } && outR.any { abs(it) > 0.02f })
        } finally {
            AndroidAudioSampleDecoder.testOggSliceDecoder = null
            SamplerSampleCache.clear()
            dir.deleteRecursively()
        }
    }

    // ------------------------------------------------------------------------
    // Binary Test Fixture Builders (WAV 16/24-bit & SoundFont 3.0 RIFF)
    // ------------------------------------------------------------------------

    private fun writePcm16MonoWav(file: File, frames: Int, sampleRate: Int, freqHz: Double) {
        val dataBytes = frames * 2
        val bb = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1)
        bb.putShort(1)
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * 2)
        bb.putShort(2)
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * freqHz * i / sampleRate) * 24000.0).toInt().toShort()
            bb.putShort(s)
        }
        file.writeBytes(bb.array())
    }

    private fun writePcm24StereoWav(file: File, frames: Int, sampleRate: Int, freqHz: Double) {
        val bytesPerFrame = 6 // 2ch * 3 bytes
        val dataBytes = frames * bytesPerFrame
        val bb = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(2) // Stereo
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * bytesPerFrame)
        bb.putShort(bytesPerFrame.toShort())
        bb.putShort(24)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        for (i in 0 until frames) {
            val vL = (sin(2.0 * PI * freqHz * i / sampleRate) * 6_000_000.0).toInt()
            val vR = (sin(2.0 * PI * (freqHz * 1.005) * i / sampleRate) * 6_000_000.0).toInt()
            bb.put((vL and 0xFF).toByte())
            bb.put(((vL shr 8) and 0xFF).toByte())
            bb.put(((vL shr 16) and 0xFF).toByte())
            bb.put((vR and 0xFF).toByte())
            bb.put(((vR shr 8) and 0xFF).toByte())
            bb.put(((vR shr 16) and 0xFF).toByte())
        }
        file.writeBytes(bb.array())
    }

    private data class Sf3FixtureLayout(
        val smplOffset: Long,
        val p0LeftStart: Long,
        val p0LeftEnd: Long,
        val p0RightStart: Long,
        val p0RightEnd: Long
    )

    private fun writeMinimalSf3File(file: File): Sf3FixtureLayout {
        // Fake Ogg payload bytes inside `smpl` (byte offsets: [0..120), [120..260), [260..380))
        val slice0 = ByteArray(120) { if (it < 4) "OggS"[it].code.toByte() else (it and 0x7F).toByte() }
        val slice1 = ByteArray(140) { if (it < 4) "OggS"[it].code.toByte() else ((it + 33) and 0x7F).toByte() }
        val slice2 = ByteArray(120) { if (it < 4) "OggS"[it].code.toByte() else ((it + 66) and 0x7F).toByte() }
        val smplPayload = slice0 + slice1 + slice2

        fun chunk(id: String, data: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(id.toByteArray(Charsets.US_ASCII))
            val sz = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(data.size).array()
            out.write(sz)
            out.write(data)
            if (data.size and 1 != 0) out.write(0)
            return out.toByteArray()
        }

        fun listChunk(listType: String, vararg subChunks: ByteArray): ByteArray {
            val body = ByteArrayOutputStream()
            body.write(listType.toByteArray(Charsets.US_ASCII))
            for (s in subChunks) body.write(s)
            return chunk("LIST", body.toByteArray())
        }

        fun pad20(s: String): ByteArray {
            val b = ByteArray(20)
            val src = s.toByteArray(Charsets.US_ASCII)
            System.arraycopy(src, 0, b, 0, minOf(19, src.size))
            return b
        }

        // INFO
        val infoList = listChunk("INFO", chunk("INAM", "Test SF3 Bank\u0000".toByteArray(Charsets.US_ASCII)))
        // sdta
        val smplChunk = chunk("smpl", smplPayload)
        val sdtaList = listChunk("sdta", smplChunk)

        // phdr: Preset 0 (bag 0), Preset 1 (bag 1), EOP (bag 2)
        val phdrBuf = ByteBuffer.allocate(38 * 3).order(ByteOrder.LITTLE_ENDIAN)
        fun putPhdr(name: String, preset: Int, bank: Int, bag: Int) {
            phdrBuf.put(pad20(name))
            phdrBuf.putShort(preset.toShort())
            phdrBuf.putShort(bank.toShort())
            phdrBuf.putShort(bag.toShort())
            phdrBuf.putInt(0); phdrBuf.putInt(0); phdrBuf.putInt(0)
        }
        putPhdr("Stereo Piano", 0, 0, 0)
        putPhdr("Mono Bass", 1, 0, 1)
        putPhdr("EOP", 255, 255, 2)

        // pbag: bag 0 -> gen 0, bag 1 -> gen 1, terminal -> gen 2
        val pbagBuf = ByteBuffer.allocate(4 * 3).order(ByteOrder.LITTLE_ENDIAN)
        pbagBuf.putShort(0); pbagBuf.putShort(0)
        pbagBuf.putShort(1); pbagBuf.putShort(0)
        pbagBuf.putShort(2); pbagBuf.putShort(0)

        // pgen: [inst=0], [inst=1]
        val pgenBuf = ByteBuffer.allocate(4 * 2).order(ByteOrder.LITTLE_ENDIAN)
        pgenBuf.putShort(41); pgenBuf.putShort(0) // GEN_INSTRUMENT = 0
        pgenBuf.putShort(41); pgenBuf.putShort(1) // GEN_INSTRUMENT = 1

        // inst: Inst 0 (ibag 0..2), Inst 1 (ibag 2..3), EOI (ibag 3)
        val instBuf = ByteBuffer.allocate(22 * 3).order(ByteOrder.LITTLE_ENDIAN)
        instBuf.put(pad20("PianoInst")); instBuf.putShort(0)
        instBuf.put(pad20("BassInst")); instBuf.putShort(2)
        instBuf.put(pad20("EOI")); instBuf.putShort(3)

        // ibag: 3 real zones + 1 terminal
        // Zone 0 (Left): gens 0..4 (sampleModes=1, exclusiveClass=7, pan=-500, sampleID=0)
        // Zone 1 (Right): gens 4..8 (sampleModes=1, exclusiveClass=7, pan=+500, sampleID=1)
        // Zone 2 (Mono Bass): gens 8..9 (sampleID=2)
        val ibagBuf = ByteBuffer.allocate(4 * 4).order(ByteOrder.LITTLE_ENDIAN)
        ibagBuf.putShort(0); ibagBuf.putShort(0)
        ibagBuf.putShort(4); ibagBuf.putShort(0)
        ibagBuf.putShort(8); ibagBuf.putShort(0)
        ibagBuf.putShort(9); ibagBuf.putShort(0)

        val igenBuf = ByteBuffer.allocate(4 * 9).order(ByteOrder.LITTLE_ENDIAN)
        // Zone 0
        igenBuf.putShort(54); igenBuf.putShort(1) // GEN_SAMPLE_MODES = LOOP_CONTINUOUS
        igenBuf.putShort(57); igenBuf.putShort(7) // GEN_EXCLUSIVE_CLASS = 7
        igenBuf.putShort(17); igenBuf.putShort((-500).toShort()) // GEN_PAN = left
        igenBuf.putShort(53); igenBuf.putShort(0) // GEN_SAMPLE_ID = 0
        // Zone 1
        igenBuf.putShort(54); igenBuf.putShort(1)
        igenBuf.putShort(57); igenBuf.putShort(7)
        igenBuf.putShort(17); igenBuf.putShort(500) // GEN_PAN = right
        igenBuf.putShort(53); igenBuf.putShort(1) // GEN_SAMPLE_ID = 1
        // Zone 2
        igenBuf.putShort(53); igenBuf.putShort(2) // GEN_SAMPLE_ID = 2

        // shdr: 3 Vorbis samples + 1 EOS terminator
        val shdrBuf = ByteBuffer.allocate(46 * 4).order(ByteOrder.LITTLE_ENDIAN)
        fun putShdr(name: String, start: Int, end: Int, loopS: Int, loopE: Int, sr: Int, pitch: Int, link: Int, type: Int) {
            shdrBuf.put(pad20(name))
            shdrBuf.putInt(start)
            shdrBuf.putInt(end)
            shdrBuf.putInt(loopS)
            shdrBuf.putInt(loopE)
            shdrBuf.putInt(sr)
            shdrBuf.put(pitch.toByte())
            shdrBuf.put(0)
            shdrBuf.putShort(link.toShort())
            shdrBuf.putShort(type.toShort())
        }
        // Sample 0: Left + Vorbis (0x14), byte slice [0..120), 0-based loops 120..880, linked to Sample 1
        putShdr("PianoL", 0, 120, 120, 880, 44100, 60, 1, 0x0014)
        // Sample 1: Right + Vorbis (0x12), byte slice [120..260), 0-based loops 120..880, linked to Sample 0
        putShdr("PianoR", 120, 260, 120, 880, 44100, 60, 0, 0x0012)
        // Sample 2: Mono + Vorbis (0x11), byte slice [260..380)
        putShdr("BassM", 260, 380, 0, 0, 44100, 48, 0, 0x0011)
        // EOS terminator
        putShdr("EOS", 0, 0, 0, 0, 0, 0, 0, 0)

        val pdtaList = listChunk(
            "pdta",
            chunk("phdr", phdrBuf.array()),
            chunk("pbag", pbagBuf.array()),
            chunk("pgen", pgenBuf.array()),
            chunk("inst", instBuf.array()),
            chunk("ibag", ibagBuf.array()),
            chunk("igen", igenBuf.array()),
            chunk("shdr", shdrBuf.array())
        )

        val body = ByteArrayOutputStream()
        body.write("sfbk".toByteArray(Charsets.US_ASCII))
        body.write(infoList)
        // Exact offset of `smpl` payload in final RIFF file:
        // 8 (RIFF+size) + 4 (sfbk) + infoList.size + 12 (LIST+size+sdta) + 8 (smpl+size)
        val smplDataOffset = 8L + 4L + infoList.size.toLong() + 12L + 8L
        body.write(sdtaList)
        body.write(pdtaList)

        val riff = ByteArrayOutputStream()
        riff.write("RIFF".toByteArray(Charsets.US_ASCII))
        val bodyBytes = body.toByteArray()
        riff.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bodyBytes.size).array())
        riff.write(bodyBytes)
        file.writeBytes(riff.toByteArray())

        return Sf3FixtureLayout(
            smplOffset = smplDataOffset,
            p0LeftStart = 0L,
            p0LeftEnd = 120L,
            p0RightStart = 120L,
            p0RightEnd = 260L
        )
    }
}
