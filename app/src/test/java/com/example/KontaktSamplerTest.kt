package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.plugins.sampler.AuraSamplerInstance
import com.example.plugins.sampler.MultisampleLoader
import com.example.plugins.sampler.MultisampleSaver
import com.example.plugins.sampler.SampleLoopMode
import com.example.plugins.sampler.SamplerDfdDiskCache
import com.example.plugins.sampler.SamplerFormatRegistry
import com.example.plugins.sampler.SamplerSampleCache
import com.example.plugins.sampler.kontakt.KontaktAiffDecoder
import com.example.plugins.sampler.kontakt.KontaktDetector
import com.example.plugins.sampler.kontakt.KontaktFormatKind
import com.example.plugins.sampler.kontakt.KontaktLoader
import com.example.plugins.sampler.kontakt.KontaktModernParser
import com.example.plugins.sampler.kontakt.KontaktSampleResolver
import com.example.plugins.sampler.kontakt.NcwDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class KontaktSamplerTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        SamplerDfdDiskCache.init(appContext)
        SamplerSampleCache.clear()
        KontaktLoader.resetModernParserToDefault()
    }

    // =========================================================================
    // 1. NCW DECODER TESTS (DELTA, TRUNCATED, RAW, MID/SIDE, FLOAT, SLICE, DFD)
    // =========================================================================

    @Test
    fun `ncw decoder decodes mono 16-bit delta block bit-exactly`() {
        val totalFrames = 600 // 2 blocks: 512 + 88 truncated tail
        val original = IntArray(totalFrames) { i ->
            (sin(2.0 * PI * 440.0 * i / 44100.0) * 14000.0).roundToInt()
        }
        val ncwBytes = buildTestNcw(
            channels = 1,
            bitsPerSample = 16,
            sampleRate = 44100,
            channelSamples = arrayOf(original),
            mode = NcwEncodeMode.DELTA_12BIT,
            flags = 0
        )

        val decoded = NcwDecoder.decodeToFloatArrays(ncwBytes)
        assertNotNull("NCW mono delta decode should succeed", decoded)
        decoded!!
        assertEquals(44100, decoded.sampleRate)
        assertEquals(totalFrames, decoded.totalFrames)
        assertNull(decoded.right)

        for (i in 0 until totalFrames) {
            val expected = original[i] / 32768f
            assertEquals("Frame $i mismatch", expected, decoded.left[i], 1e-4f)
        }
    }

    @Test
    fun `ncw decoder decodes stereo mid-side 16-bit and truncated mode`() {
        val totalFrames = 512
        val leftOrig = IntArray(totalFrames) { i -> ((i - 256) * 16) }
        val rightOrig = IntArray(totalFrames) { i -> ((256 - i) * 12) }
        // Encode as Mid = (L+R)/2, Side = (L-R)/2 (choosing even sums for exact reconstruction)
        val mid = IntArray(totalFrames) { i -> (leftOrig[i] + rightOrig[i]) / 2 }
        val side = IntArray(totalFrames) { i -> (leftOrig[i] - rightOrig[i]) / 2 }

        val ncwBytes = buildTestNcw(
            channels = 2,
            bitsPerSample = 16,
            sampleRate = 48000,
            channelSamples = arrayOf(mid, side),
            mode = NcwEncodeMode.TRUNCATED_14BIT,
            flags = NcwDecoder.FLAG_MID_SIDE
        )

        val decoded = NcwDecoder.decodeToFloatArrays(ncwBytes)
        assertNotNull("NCW stereo Mid/Side truncated decode should succeed", decoded)
        decoded!!
        assertNotNull(decoded.right)
        assertEquals(48000, decoded.sampleRate)
        for (i in 0 until totalFrames) {
            val expL = (mid[i] + side[i]) / 32768f
            val expR = (mid[i] - side[i]) / 32768f
            assertEquals("L[$i]", expL, decoded.left[i], 1e-4f)
            assertEquals("R[$i]", expR, decoded.right!![i], 1e-4f)
        }
    }

    @Test
    fun `ncw decoder decodes raw bits=0 PCM and 32-bit IEEE float`() {
        val frames = 512
        val pcm16 = IntArray(frames) { i -> ((i * 53) % 16000) - 8000 }
        val rawNcw = buildTestNcw(
            channels = 1,
            bitsPerSample = 16,
            sampleRate = 44100,
            channelSamples = arrayOf(pcm16),
            mode = NcwEncodeMode.RAW_ZERO_BITS,
            flags = 0
        )
        val rawDecoded = NcwDecoder.decodeToFloatArrays(rawNcw)
        assertNotNull("NCW raw bits==0 should decode", rawDecoded)
        for (i in 0 until frames) {
            assertEquals(pcm16[i] / 32768f, rawDecoded!!.left[i], 1e-4f)
        }

        // IEEE 754 float with bits = -32
        val floatBits = IntArray(frames) { i ->
            val v = (sin(2.0 * PI * i / 64.0) * 0.75).toFloat()
            java.lang.Float.floatToRawIntBits(v)
        }
        val floatNcw = buildTestNcw(
            channels = 1,
            bitsPerSample = 32,
            sampleRate = 44100,
            channelSamples = arrayOf(floatBits),
            mode = NcwEncodeMode.TRUNCATED_32BIT,
            flags = NcwDecoder.FLAG_IEEE_FLOAT
        )
        val floatDecoded = NcwDecoder.decodeToFloatArrays(floatNcw)
        assertNotNull("NCW IEEE float should decode", floatDecoded)
        for (i in 0 until frames) {
            val expected = java.lang.Float.intBitsToFloat(floatBits[i])
            assertEquals(expected, floatDecoded!!.left[i], 1e-5f)
        }
    }

    @Test
    fun `ncw decoder supports file slice and streaming DFD cache without OOM`() {
        val tempDir = File(appContext.cacheDir, "test_ncw_dfd_${System.nanoTime()}").apply { mkdirs() }
        try {
            val totalFrames = 4096
            val samples = IntArray(totalFrames) { i ->
                (sin(2.0 * PI * 220.0 * i / 44100.0) * 18000.0).roundToInt()
            }
            val ncwBytes = buildTestNcw(
                channels = 1,
                bitsPerSample = 16,
                sampleRate = 44100,
                channelSamples = arrayOf(samples),
                mode = NcwEncodeMode.DELTA_12BIT,
                flags = 0
            )

            // Embed NCW inside a container with arbitrary leading/trailing padding
            val container = File(tempDir, "container.bin")
            val prefix = ByteArray(123) { 0x5A }
            val suffix = ByteArray(77) { 0x3C }
            container.writeBytes(prefix + ncwBytes + suffix)

            // Use small preloadFrames (512) so 4096-frame sample streams to DFD WAV cache!
            val buf = NcwDecoder.decodeSliceForSampler(
                containerFile = container,
                sliceOffset = prefix.size.toLong(),
                sliceLength = ncwBytes.size.toLong(),
                cacheTag = "slice_test",
                preloadFrames = 512
            )
            assertNotNull("NCW slice DFD decode should succeed", buf)
            buf!!
            assertTrue("Long NCW must be DFD-backed", buf.isDfdStreaming)
            assertEquals(totalFrames, buf.frameCount)
            assertEquals(512, buf.preloadFrameCount)
            assertEquals(44100, buf.sampleRate)

            // Corrupted NCW must return null safely without throwing
            val corrupted = ncwBytes.copyOf(160)
            assertNull("Truncated NCW must return null", NcwDecoder.decodeToFloatArrays(corrupted))
            assertNull("Random garbage must return null", NcwDecoder.decodeToFloatArrays(ByteArray(200) { 0x11 }))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // =========================================================================
    // 2. AIFF DECODER & SMART SAMPLE PATH RESOLVER TESTS
    // =========================================================================

    @Test
    fun `aiff decoder reads big-endian 16-bit PCM with MARK and INST loops`() {
        val tempDir = File(appContext.cacheDir, "test_aiff_${System.nanoTime()}").apply { mkdirs() }
        try {
            val frames = 1024
            val pcm = ShortArray(frames) { i ->
                (sin(2.0 * PI * 440.0 * i / 44100.0) * 16000.0).roundToInt().toShort()
            }
            val aiffFile = File(tempDir, "piano_c3.aif")
            aiffFile.writeBytes(buildTestAiff16(pcm, sampleRate = 44100, loopStart = 120, loopEnd = 900))

            val buf = KontaktAiffDecoder.decodeFileForSampler(aiffFile, preloadFrames = 2048)
            assertNotNull("AIFF decode should succeed", buf)
            buf!!
            assertEquals(frames, buf.frameCount)
            assertEquals(44100, buf.sampleRate)
            assertEquals(120, buf.embeddedLoopStart)
            assertEquals(900, buf.embeddedLoopEnd)
            assertEquals(pcm[250], buf.dataL[250])
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `kontakt sample path decoder handles @-encoded, Windows, and macOS paths`() {
        val encoded = KontaktSampleResolver.decodeEncodedSamplePath("@d007Samplesd005Pianof000000C3_Vel1.ncw")
        assertEquals("Samples/Piano/C3_Vel1.ncw", encoded.normalizedPath)
        assertEquals("C3_Vel1.ncw", encoded.fileName)
        assertFalse(encoded.isAbsolute)

        val winPath = KontaktSampleResolver.decodeEncodedSamplePath("C:\\Users\\Studio\\Libraries\\Strings\\Violin_A4.wav")
        assertTrue(winPath.isAbsolute)
        assertEquals("Violin_A4.wav", winPath.fileName)

        val macPath = KontaktSampleResolver.decodeEncodedSamplePath("Macintosh HD:Samples:Grand:C4.aif")
        assertEquals("C4.aif", macPath.fileName)
    }

    // =========================================================================
    // 3. FORMAT DETECTOR & DRM PROTECTION TESTS
    // =========================================================================

    @Test
    fun `kontakt detector identifies K1, K1_5, K2-4_1, K4_2, K5-8, and DRM files`() {
        val tempDir = File(appContext.cacheDir, "test_detect_${System.nanoTime()}").apply { mkdirs() }
        try {
            // .nkx & .nicnt DRM rejection
            val nkx = File(tempDir, "Protected.nkx").apply { writeBytes(ByteArray(64)) }
            val nkxDet = KontaktDetector.detect(nkx)
            assertEquals(KontaktFormatKind.ENCRYPTED_DRM, nkxDet.kind)
            assertTrue(nkxDet.isEncrypted)
            assertNotNull(nkxDet.message)

            // Kontakt 1 LE
            val k1Hdr = ByteArray(64)
            putInt32BE(k1Hdr, 0, KontaktDetector.MAGIC_K1_NKI_LE)
            assertEquals(KontaktFormatKind.KONTAKT_1, KontaktDetector.detectFromHeaderBytes(k1Hdr, "a.nki").kind)

            // Kontakt 1.5 LE (K2 magic + offset 0x04 == 0x24)
            val k15Hdr = ByteArray(64)
            putInt32BE(k15Hdr, 0, KontaktDetector.MAGIC_K2_NKI_LE)
            putInt32LE(k15Hdr, 4, 0x24)
            assertEquals(KontaktFormatKind.KONTAKT_1_5, KontaktDetector.detectFromHeaderBytes(k15Hdr, "b.nki").kind)

            // Kontakt 2-4.1 LE Monolith (0x08 == 0x100, 0x2A == 1)
            val k2Hdr = ByteArray(170)
            putInt32BE(k2Hdr, 0, KontaktDetector.MAGIC_K2_NKI_LE)
            putInt32LE(k2Hdr, 4, 512)
            putInt16LE(k2Hdr, 8, KontaktDetector.HEADER_VERSION_K2_41)
            putInt32LE(k2Hdr, 0x2A, 1)
            val k2Det = KontaktDetector.detectFromHeaderBytes(k2Hdr, "c.nki")
            assertEquals(KontaktFormatKind.KONTAKT_2_TO_4_1, k2Det.kind)
            assertTrue(k2Det.isMonolith)

            // Kontakt 4.2 binary (0x08 == 0x110)
            val k42Hdr = ByteArray(170)
            putInt32BE(k42Hdr, 0, KontaktDetector.MAGIC_K2_NKI_LE)
            putInt32LE(k42Hdr, 4, 512)
            putInt16LE(k42Hdr, 8, KontaktDetector.HEADER_VERSION_K42)
            val k42Det = KontaktDetector.detectFromHeaderBytes(k42Hdr, "d.nki")
            assertEquals(KontaktFormatKind.KONTAKT_4_2, k42Det.kind)
            assertTrue(k42Det.isModernBinary)

            // Kontakt 5-8 NI Container ("hsin" at 0x0C)
            val k5File = File(tempDir, "modern.nki")
            val k5Hdr = ByteArray(64)
            "hsin".toByteArray(Charsets.US_ASCII).copyInto(k5Hdr, 12)
            k5File.writeBytes(k5Hdr)
            val k5Det = KontaktDetector.detect(k5File)
            assertEquals(KontaktFormatKind.KONTAKT_5_TO_8, k5Det.kind)
            val k5Load = KontaktLoader.loadInstrument(k5File)
            assertNull(k5Load.instrument)
            assertTrue("Expected Russian notice for K5-8", k5Load.errorMessage?.contains("Kontakt") == true)

            // Kontakt 5-8 Encrypted NKS DRM (hsin + AUTHORIZATION chunk 106 with pidContent=1)
            val drmFile = File(tempDir, "drm_k6.nki")
            val drmBytes = ByteArray(128)
            "hsin".toByteArray(Charsets.US_ASCII).copyInto(drmBytes, 12)
            "hsin".toByteArray(Charsets.US_ASCII).copyInto(drmBytes, 32)
            putInt32LE(drmBytes, 36, 106) // AUTHORIZATION chunk ID
            putInt32LE(drmBytes, 44, 1)   // version = 1
            putInt32LE(drmBytes, 48, 1)   // pidContent = 1
            putInt32LE(drmBytes, 52, 1)   // numLicenseBlock = 1
            putInt32LE(drmBytes, 56, 2)   // numPIDs = 2
            drmFile.writeBytes(drmBytes)
            assertEquals(KontaktFormatKind.ENCRYPTED_DRM, KontaktDetector.detect(drmFile).kind)

            // Verify pluggable KontaktModernParser hook works cleanly
            var customHookCalled = false
            KontaktLoader.registerModernParser(object : KontaktModernParser {
                override fun canHandle(detection: com.example.plugins.sampler.kontakt.KontaktDetectionResult) =
                    detection.isModernBinary
                override fun listPresets(file: File, detection: com.example.plugins.sampler.kontakt.KontaktDetectionResult) =
                    emptyList<com.example.plugins.sampler.SamplerPresetRef>()
                override fun loadInstrument(
                    file: File,
                    detection: com.example.plugins.sampler.kontakt.KontaktDetectionResult,
                    bank: Int,
                    preset: Int,
                    preloadFrames: Int,
                    safContext: Context?,
                    safTreeUri: android.net.Uri?,
                    onProgress: ((Float, String) -> Unit)?
                ): com.example.plugins.sampler.kontakt.KontaktLoadResult {
                    customHookCalled = true
                    return com.example.plugins.sampler.kontakt.KontaktLoadResult(errorMessage = "Custom K5 parser invoked")
                }
            })
            val hookRes = KontaktLoader.loadInstrument(k5File)
            assertTrue("Pluggable KontaktModernParser should be invoked", customHookCalled)
            assertEquals("Custom K5 parser invoked", hookRes.errorMessage)
        } finally {
            KontaktLoader.resetModernParserToDefault()
            tempDir.deleteRecursively()
        }
    }

    // =========================================================================
    // 4. END-TO-END KONTAKT 2-4.1 NKI + MONOLITH + ENGINE + MULTISAMPLE EXPORT
    // =========================================================================

    @Test
    fun `kontakt 2-4_1 nki loads groups, keyswitches, round robin, ncw and aiff, plays audio, and exports multisample`() {
        val tempDir = File(appContext.cacheDir, "test_k2_nki_${System.nanoTime()}").apply { mkdirs() }
        try {
            val samplesDir = File(tempDir, "Samples").apply { mkdirs() }

            // Create NCW sample for RR1 and AIFF sample for RR2
            val sineFrames = 2048
            val sine16 = IntArray(sineFrames) { i ->
                (sin(2.0 * PI * 440.0 * i / 44100.0) * 18000.0).roundToInt()
            }
            val ncwFile = File(samplesDir, "Strings_C3_RR1.ncw")
            ncwFile.writeBytes(
                buildTestNcw(
                    channels = 1,
                    bitsPerSample = 16,
                    sampleRate = 44100,
                    channelSamples = arrayOf(sine16),
                    mode = NcwEncodeMode.DELTA_12BIT,
                    flags = 0
                )
            )
            val aiffFile = File(samplesDir, "Strings_C3_RR2.aif")
            val sineShort = ShortArray(sineFrames) { i -> sine16[i].toShort() }
            aiffFile.writeBytes(buildTestAiff16(sineShort, sampleRate = 44100, loopStart = 200, loopEnd = 1800))

            val k2Xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <K2_Bank>
                  <K2_Program name="Aura Test Strings" version="4.0">
                    <Parameters>
                      <V name="author" value="AuraLab"/>
                      <V name="volume" value="1.0"/>
                    </Parameters>
                    <Groups>
                      <K2_Group index="0" name="Sustain RR1">
                        <Parameters>
                          <V name="volume" value="0.95"/>
                          <V name="pan" value="-0.15"/>
                          <V name="tune" value="1.0"/>
                        </Parameters>
                        <StartCriteria>
                          <V name="mode" value="key_down"/>
                          <V name="lowKey" value="24"/>
                          <V name="highKey" value="24"/>
                        </StartCriteria>
                        <StartCriteria>
                          <V name="mode" value="cycle_round_robin"/>
                          <V name="cycleClass" value="0"/>
                        </StartCriteria>
                        <K2_IntMod>
                          <Parameters>
                            <V name="bypass" value="no"/>
                          </Parameters>
                          <Envelope type="ahdsr">
                            <V name="attack" value="0.02"/>
                            <V name="decay" value="0.30"/>
                            <V name="sustain" value="0.80"/>
                            <V name="release" value="0.40"/>
                          </Envelope>
                          <Targets>
                            <Target>
                              <V name="target" value="VOLUME"/>
                              <V name="intensity" value="1.0"/>
                            </Target>
                          </Targets>
                        </K2_IntMod>
                      </K2_Group>
                      <K2_Group index="1" name="Sustain RR2">
                        <Parameters>
                          <V name="volume" value="0.95"/>
                          <V name="pan" value="0.15"/>
                        </Parameters>
                        <StartCriteria>
                          <V name="mode" value="key_down"/>
                          <V name="lowKey" value="24"/>
                          <V name="highKey" value="24"/>
                        </StartCriteria>
                        <StartCriteria>
                          <V name="mode" value="cycle_round_robin"/>
                          <V name="cycleClass" value="1"/>
                        </StartCriteria>
                      </K2_Group>
                    </Groups>
                    <Zones>
                      <K2_Zone groupIdx="0">
                        <Sample>
                          <V name="file_ex2" value="@d007Samplesf000000Strings_C3_RR1.ncw"/>
                        </Sample>
                        <Parameters>
                          <V name="lowKey" value="48"/>
                          <V name="highKey" value="72"/>
                          <V name="rootKey" value="60"/>
                          <V name="lowVelocity" value="1"/>
                          <V name="highVelocity" value="127"/>
                          <V name="sampleStart" value="0"/>
                          <V name="sampleEnd" value="2047"/>
                        </Parameters>
                        <Loops>
                          <Loop>
                            <V name="mode" value="until_release"/>
                            <V name="loopStart" value="100"/>
                            <V name="loopLength" value="1500"/>
                            <V name="xFadeLength" value="64"/>
                          </Loop>
                        </Loops>
                      </K2_Zone>
                      <K2_Zone groupIdx="1">
                        <Sample>
                          <V name="file" value="C:\OldWindowsPath\Samples\Strings_C3_RR2.aif"/>
                        </Sample>
                        <Parameters>
                          <V name="lowKey" value="48"/>
                          <V name="highKey" value="72"/>
                          <V name="rootKey" value="60"/>
                          <V name="lowVelocity" value="1"/>
                          <V name="highVelocity" value="127"/>
                        </Parameters>
                      </K2_Zone>
                    </Zones>
                  </K2_Program>
                </K2_Bank>
            """.trimIndent()

            val nkiFile = File(tempDir, "AuraStrings.nki")
            nkiFile.writeBytes(buildKontakt2Nki(k2Xml))

            // Verify SamplerFormatRegistry resolves KontaktFormatLoader
            val loader = SamplerFormatRegistry.findLoader(nkiFile)
            assertNotNull("SamplerFormatRegistry must resolve KontaktFormatLoader for .nki", loader)
            assertEquals("NKI", loader!!.formatTag)

            val presets = loader.listPresets(nkiFile)
            assertEquals(1, presets.size)
            assertEquals("Aura Test Strings", presets[0].name)

            val inst = loader.loadInstrument(nkiFile, bank = 0, preset = 0)
            assertNotNull("Kontakt 2-4.1 .nki should load into SamplerInstrument", inst)
            inst!!
            assertEquals("NKI", inst.formatTag)
            assertEquals("Aura Test Strings", inst.presetName)
            assertEquals(2, inst.groups.size)
            assertEquals(2, inst.regions.size)
            assertTrue("Should detect keyswitch C1 (MIDI 24)", inst.keyswitchKeys[24])
            assertTrue("Should detect Round Robin", inst.hasRoundRobin)
            assertEquals(SampleLoopMode.LOOP_SUSTAIN, inst.regions[0].loopMode)
            assertEquals(100, inst.regions[0].loopStart)
            assertEquals(1600, inst.regions[0].loopEnd)

            // Play through real AuraSamplerInstance and verify non-zero stereo audio output
            val engine = AuraSamplerInstance(44100f)
            engine.setInstrumentDirect(inst)
            engine.noteOn(24, 1.0f) // Activate keyswitch 24
            engine.noteOn(60, 0.9f) // Trigger C3
            val outL = FloatArray(1024)
            val outR = FloatArray(1024)
            engine.renderStereo(outL, outR, 1024)
            val rms = sqrt(outL.indices.sumOf { (outL[it] * outL[it]).toDouble() } / outL.size)
            assertTrue("AuraSamplerInstance must render audible audio from loaded NKI (rms=$rms)", rms > 0.01)

            // Verify seamless export to native .multisample via MultisampleSaver
            val msOut = File(tempDir, "ExportedFromKontakt.multisample")
            val saveRes = MultisampleSaver.saveToFile(inst, msOut)
            assertTrue("MultisampleSaver should export Kontakt instrument cleanly", saveRes.isSuccess)
            val reloaded = MultisampleLoader.loadInstrument(msOut)
            assertNotNull("Exported .multisample should reload cleanly", reloaded)
            assertEquals(2, reloaded!!.regions.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `kontakt 2-4_1 monolith loads embedded ncw via zero-copy slice without extracting to disk`() {
        val tempDir = File(appContext.cacheDir, "test_k2_monolith_${System.nanoTime()}").apply { mkdirs() }
        try {
            val frames = 1024
            val sine16 = IntArray(frames) { i ->
                (sin(2.0 * PI * 330.0 * i / 44100.0) * 20000.0).roundToInt()
            }
            val ncwBytes = buildTestNcw(
                channels = 1,
                bitsPerSample = 16,
                sampleRate = 44100,
                channelSamples = arrayOf(sine16),
                mode = NcwEncodeMode.DELTA_12BIT,
                flags = 0
            )
            val xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <K2_Program name="Monolith Pad" version="3.5">
                  <Groups>
                    <K2_Group index="0" name="Main">
                      <Parameters><V name="volume" value="1.0"/></Parameters>
                    </K2_Group>
                  </Groups>
                  <Zones>
                    <K2_Zone groupIdx="0">
                      <Sample><V name="file" value="MonoPad_C3.ncw"/></Sample>
                      <Parameters>
                        <V name="lowKey" value="36"/>
                        <V name="highKey" value="84"/>
                        <V name="rootKey" value="60"/>
                        <V name="lowVelocity" value="1"/>
                        <V name="highVelocity" value="127"/>
                      </Parameters>
                    </K2_Zone>
                  </Zones>
                </K2_Program>
            """.trimIndent()

            val monoFile = File(tempDir, "MonolithPad.nki")
            monoFile.writeBytes(buildKontakt2Monolith(xml, sampleName = "MonoPad_C3.ncw", sampleBytes = ncwBytes))

            val det = KontaktDetector.detect(monoFile)
            assertEquals(KontaktFormatKind.KONTAKT_2_TO_4_1, det.kind)
            assertTrue(det.isMonolith)

            val loadRes = KontaktLoader.loadInstrument(monoFile)
            assertNotNull("Monolith NKI should load cleanly: ${loadRes.errorMessage}", loadRes.instrument)
            val inst = loadRes.instrument!!
            assertEquals("Monolith Pad", inst.presetName)
            assertEquals(1, inst.regions.size)
            assertEquals(frames, inst.regions[0].buffer.frameCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `kontakt 1 nki and multi nkm list and load multiple programs`() {
        val tempDir = File(appContext.cacheDir, "test_k1_${System.nanoTime()}").apply { mkdirs() }
        try {
            val frames = 1024
            val pcm = ShortArray(frames) { i ->
                (sin(2.0 * PI * 261.63 * i / 44100.0) * 16000.0).roundToInt().toShort()
            }
            val aif = File(tempDir, "Lead_C3.aif")
            aif.writeBytes(buildTestAiff16(pcm, sampleRate = 44100, loopStart = -1, loopEnd = -1))

            val k1Xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <NiSS_Multi>
                  <NiSS_Program name="K1 Brass">
                    <Groups><NiSS_Group index="0" name="G1"/></Groups>
                    <Zones>
                      <NiSS_Zone groupIdx="0">
                        <Sample><V name="file" value="Lead_C3.aif"/></Sample>
                        <Parameters>
                          <V name="lowKey" value="48"/>
                          <V name="highKey" value="72"/>
                          <V name="rootKey" value="60"/>
                        </Parameters>
                      </NiSS_Zone>
                    </Zones>
                  </NiSS_Program>
                  <NiSS_Program name="K1 Synth">
                    <Groups><NiSS_Group index="0" name="G1"/></Groups>
                    <Zones>
                      <NiSS_Zone groupIdx="0">
                        <Sample><V name="file" value="Lead_C3.aif"/></Sample>
                        <Parameters>
                          <V name="lowKey" value="36"/>
                          <V name="highKey" value="84"/>
                          <V name="rootKey" value="60"/>
                        </Parameters>
                      </NiSS_Zone>
                    </Zones>
                  </NiSS_Program>
                </NiSS_Multi>
            """.trimIndent()

            val k1File = File(tempDir, "VintageMulti.nkm")
            k1File.writeBytes(buildKontakt1File(k1Xml, isMulti = true))

            val presets = KontaktLoader.listPresets(k1File)
            assertEquals(2, presets.size)
            assertEquals("K1 Brass", presets[0].name)
            assertEquals("K1 Synth", presets[1].name)

            val second = KontaktLoader.loadInstrument(k1File, bank = 0, preset = 1)
            val secondInst = second.instrument
            assertNotNull("Second K1 multi program should load", secondInst)
            assertEquals("K1 Synth", secondInst!!.presetName)
            assertEquals(36, secondInst.regions[0].loKey)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // =========================================================================
    // BINARY SYNTHESIS HELPERS FOR TESTS (PURE KOTLIN)
    // =========================================================================

    private enum class NcwEncodeMode { DELTA_12BIT, TRUNCATED_14BIT, TRUNCATED_32BIT, RAW_ZERO_BITS }

    private fun buildTestNcw(
        channels: Int,
        bitsPerSample: Int,
        sampleRate: Int,
        channelSamples: Array<IntArray>,
        mode: NcwEncodeMode,
        flags: Int
    ): ByteArray {
        val totalFrames = channelSamples[0].size
        val numBlocks = (totalFrames + 511) / 512
        val blocks = ArrayList<ByteArray>(numBlocks)
        val offsets = IntArray(numBlocks + 1)
        var runningOffset = 0

        for (b in 0 until numBlocks) {
            offsets[b] = runningOffset
            val blockOut = ByteArrayOutputStream()
            val frameStart = b * 512
            for (ch in 0 until channels) {
                val src = channelSamples[ch]
                val blockVals = IntArray(512) { i ->
                    val idx = frameStart + i
                    if (idx < src.size) src[idx] else 0
                }
                val bitsField: Short
                val baseValue: Int
                val payload: ByteArray
                when (mode) {
                    NcwEncodeMode.DELTA_12BIT -> {
                        bitsField = 12
                        baseValue = blockVals[0]
                        val deltas = IntArray(512) { i ->
                            if (i < 511) blockVals[i + 1] - blockVals[i] else 0
                        }
                        payload = packLsbSigned(deltas, 12)
                    }
                    NcwEncodeMode.TRUNCATED_14BIT -> {
                        bitsField = (-14).toShort()
                        baseValue = 0
                        payload = packLsbSigned(blockVals, 14)
                    }
                    NcwEncodeMode.TRUNCATED_32BIT -> {
                        bitsField = (-32).toShort()
                        baseValue = 0
                        payload = ByteArray(512 * 4)
                        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                        for (v in blockVals) bb.putInt(v)
                    }
                    NcwEncodeMode.RAW_ZERO_BITS -> {
                        bitsField = 0
                        baseValue = 0
                        val bytesPerSample = bitsPerSample / 8
                        payload = ByteArray(512 * bytesPerSample)
                        var p = 0
                        for (v in blockVals) {
                            payload[p++] = (v and 0xFF).toByte()
                            if (bytesPerSample >= 2) payload[p++] = ((v ushr 8) and 0xFF).toByte()
                            if (bytesPerSample >= 3) payload[p++] = ((v ushr 16) and 0xFF).toByte()
                            if (bytesPerSample >= 4) payload[p++] = ((v ushr 24) and 0xFF).toByte()
                        }
                    }
                }
                val chHdr = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                chHdr.putInt(NcwDecoder.BLOCK_MAGIC)
                chHdr.putInt(baseValue)
                chHdr.putShort(bitsField)
                chHdr.putShort(flags.toShort())
                chHdr.putInt(0) // padding
                blockOut.write(chHdr.array())
                blockOut.write(payload)
            }
            val blockBytes = blockOut.toByteArray()
            blocks.add(blockBytes)
            runningOffset += blockBytes.size
        }
        offsets[numBlocks] = runningOffset

        val offsetBlockAddress = NcwDecoder.HEADER_SIZE
        val offsetBlockData = offsetBlockAddress + offsets.size * 4

        val out = ByteArrayOutputStream()
        val hdr = ByteBuffer.allocate(NcwDecoder.HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        hdr.putInt(NcwDecoder.FILE_MAGIC)
        hdr.putInt(0x0130)
        hdr.putShort(channels.toShort())
        hdr.putShort(bitsPerSample.toShort())
        hdr.putInt(sampleRate)
        hdr.putInt(totalFrames)
        hdr.putInt(offsetBlockAddress)
        hdr.putInt(offsetBlockData)
        hdr.putInt(runningOffset)
        out.write(hdr.array())

        val tbl = ByteBuffer.allocate(offsets.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (o in offsets) tbl.putInt(o)
        out.write(tbl.array())

        for (blk in blocks) out.write(blk)
        return out.toByteArray()
    }

    private fun packLsbSigned(values: IntArray, bits: Int): ByteArray {
        val totalBytes = (values.size * bits + 7) / 8
        val out = ByteArray(totalBytes)
        var acc = 0L
        var bitsInAcc = 0
        var byteIdx = 0
        val mask = (1L shl bits) - 1L
        for (v in values) {
            acc = acc or ((v.toLong() and mask) shl bitsInAcc)
            bitsInAcc += bits
            while (bitsInAcc >= 8) {
                out[byteIdx++] = (acc and 0xFFL).toByte()
                acc = acc ushr 8
                bitsInAcc -= 8
            }
        }
        if (bitsInAcc > 0 && byteIdx < out.size) {
            out[byteIdx] = (acc and 0xFFL).toByte()
        }
        return out
    }

    private fun buildTestAiff16(
        pcm: ShortArray,
        sampleRate: Int,
        loopStart: Int,
        loopEnd: Int
    ): ByteArray {
        val chunks = ByteArrayOutputStream()

        // COMM chunk (18 bytes)
        val comm = ByteBuffer.allocate(18).order(ByteOrder.BIG_ENDIAN)
        comm.putShort(1) // mono
        comm.putInt(pcm.size)
        comm.putShort(16)
        comm.put(encodeIeeeExtended80(sampleRate.toDouble()))
        writeAiffChunk(chunks, "COMM", comm.array())

        // Optional MARK + INST chunks
        if (loopStart >= 0 && loopEnd > loopStart) {
            val mark = ByteArrayOutputStream()
            val mHdr = ByteBuffer.allocate(2).order(ByteOrder.BIG_ENDIAN).putShort(2).array()
            mark.write(mHdr)
            // Marker 1: start
            mark.write(ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN).putShort(1).putInt(loopStart).array())
            mark.write(byteArrayOf(1, 'S'.code.toByte())) // pstring len=1 + 'S' (2 bytes total -> even)
            // Marker 2: end
            mark.write(ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN).putShort(2).putInt(loopEnd).array())
            mark.write(byteArrayOf(1, 'E'.code.toByte()))
            writeAiffChunk(chunks, "MARK", mark.toByteArray())

            val inst = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN)
            inst.put(60) // baseNote
            inst.put(0)  // detune
            inst.put(0)  // lowNote
            inst.put(127) // highNote
            inst.put(1)  // lowVel
            inst.put(127) // highVel
            inst.putShort(0) // gain
            inst.putShort(1) // sustain playMode = forward
            inst.putShort(1) // beginId
            inst.putShort(2) // endId
            inst.putShort(0) // release playMode
            inst.putShort(0)
            inst.putShort(0)
            writeAiffChunk(chunks, "INST", inst.array())
        }

        // SSND chunk (8-byte header + BE 16-bit PCM)
        val ssnd = ByteBuffer.allocate(8 + pcm.size * 2).order(ByteOrder.BIG_ENDIAN)
        ssnd.putInt(0) // offset
        ssnd.putInt(0) // blockSize
        for (s in pcm) ssnd.putShort(s)
        writeAiffChunk(chunks, "SSND", ssnd.array())

        val body = chunks.toByteArray()
        val form = ByteArrayOutputStream()
        form.write("FORM".toByteArray(Charsets.US_ASCII))
        form.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(4 + body.size).array())
        form.write("AIFF".toByteArray(Charsets.US_ASCII))
        form.write(body)
        return form.toByteArray()
    }

    private fun writeAiffChunk(out: ByteArrayOutputStream, id: String, payload: ByteArray) {
        out.write(id.toByteArray(Charsets.US_ASCII))
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(payload.size).array())
        out.write(payload)
        if ((payload.size and 1) == 1) out.write(0)
    }

    private fun encodeIeeeExtended80(value: Double): ByteArray {
        val out = ByteArray(10)
        if (value <= 0.0) return out
        var v = value
        var exp = 16383
        while (v >= 2.0) { v /= 2.0; exp++ }
        while (v < 1.0) { v *= 2.0; exp-- }
        // Split unsigned 64-bit mantissa into hi32 and lo32 to avoid signed Long.MAX_VALUE clamping
        val scaledHi = v * 2147483648.0 // * 2^31 -> range [2^31, 2^32)
        val hiMant = scaledHi.toLong()
        val loMant = ((scaledHi - hiMant.toDouble()) * 4294967296.0).toLong()
        out[0] = ((exp ushr 8) and 0x7F).toByte()
        out[1] = (exp and 0xFF).toByte()
        out[2] = ((hiMant ushr 24) and 0xFFL).toByte()
        out[3] = ((hiMant ushr 16) and 0xFFL).toByte()
        out[4] = ((hiMant ushr 8) and 0xFFL).toByte()
        out[5] = (hiMant and 0xFFL).toByte()
        out[6] = ((loMant ushr 24) and 0xFFL).toByte()
        out[7] = ((loMant ushr 16) and 0xFFL).toByte()
        out[8] = ((loMant ushr 8) and 0xFFL).toByte()
        out[9] = (loMant and 0xFFL).toByte()
        return out
    }

    private fun deflateZlib(text: String): ByteArray {
        val raw = text.toByteArray(Charsets.UTF_8)
        val deflater = Deflater()
        return try {
            deflater.setInput(raw)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun buildKontakt1File(xml: String, isMulti: Boolean): ByteArray {
        val compressed = deflateZlib(xml)
        val hdr = ByteArray(36)
        putInt32BE(hdr, 0, if (isMulti) KontaktDetector.MAGIC_K1_NKM_LE else KontaktDetector.MAGIC_K1_NKI_LE)
        putInt32LE(hdr, 4, 0x24)
        putInt16LE(hdr, 8, 0x50)
        putInt16LE(hdr, 10, 2)
        return hdr + compressed
    }

    private fun buildKontakt2Nki(xml: String): ByteArray {
        val compressed = deflateZlib(xml)
        val hdr = ByteArray(170)
        putInt32BE(hdr, 0, KontaktDetector.MAGIC_K2_NKI_LE)
        putInt32LE(hdr, 4, compressed.size)
        putInt16LE(hdr, 8, KontaktDetector.HEADER_VERSION_K2_41)
        putInt32LE(hdr, 0x2A, 0) // not monolith
        return hdr + compressed
    }

    private fun buildKontakt2Monolith(xml: String, sampleName: String, sampleBytes: ByteArray): ByteArray {
        val compressedXml = deflateZlib(xml)
        val out = ByteArrayOutputStream()

        // 170-byte K2 header with isMonolith = 1
        val hdr = ByteArray(170)
        putInt32BE(hdr, 0, KontaktDetector.MAGIC_K2_NKI_LE)
        putInt32LE(hdr, 4, compressedXml.size)
        putInt16LE(hdr, 8, KontaktDetector.HEADER_VERSION_K2_41)
        putInt32LE(hdr, 0x2A, 1) // monolith!
        out.write(hdr)

        // 1. NKR_HEADER_ID directory block with 1 SAMPLE entry
        val nameUtf16 = sampleName.toByteArray(Charsets.UTF_16LE)
        val entryLen = 8 + nameUtf16.size
        val dirBuf = ByteArrayOutputStream()
        dirBuf.write(le32(0x5E70AC54)) // NKR_HEADER_ID
        dirBuf.write(ByteArray(10))    // 10-byte padding
        dirBuf.write(le32(1))          // numItems = 1
        dirBuf.write(ByteArray(4))     // 4-byte skip
        dirBuf.write(le16(entryLen))   // entryLen
        dirBuf.write(le32(0))          // pointer
        dirBuf.write(le16(2))          // type = 2 (SAMPLE)
        dirBuf.write(nameUtf16)
        out.write(dirBuf.toByteArray())

        // 2. NKR_SAMPLE_ID block MUST precede terminal NKR_NKI_ID block (per KONTAKT_SPEC.md §2.4)
        out.write(le32(0x16CCF80A))
        out.write(le16(1))                // version
        out.write(ByteArray(13))          // 13-byte skip
        out.write(le32(sampleBytes.size)) // sampleLen
        out.write(le32(4))                // overviewLen > 0
        out.write(ByteArray(4))           // 4-byte padding
        out.write(sampleBytes)
        out.write(ByteArray(4))           // overview bytes

        // 3. Terminal NKR_NKI_ID block: 4B magic + 23B header (27B total) + 170B inner K2 header + ZLIB XML
        out.write(le32(0x4916E63C))
        out.write(ByteArray(23))
        out.write(ByteArray(170))
        out.write(compressedXml)

        return out.toByteArray()
    }

    private fun le16(v: Int): ByteArray =
        ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()

    private fun le32(v: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

    private fun le64(v: Long): ByteArray =
        ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()

    private fun putInt32BE(b: ByteArray, o: Int, v: Int) {
        b[o] = ((v ushr 24) and 0xFF).toByte()
        b[o + 1] = ((v ushr 16) and 0xFF).toByte()
        b[o + 2] = ((v ushr 8) and 0xFF).toByte()
        b[o + 3] = (v and 0xFF).toByte()
    }

    private fun putInt32LE(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
        b[o + 2] = ((v ushr 16) and 0xFF).toByte()
        b[o + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun putInt16LE(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    }
}
