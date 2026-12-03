package com.example

import com.example.plugins.sampler.AuraSamplerInstance
import com.example.plugins.sampler.CrossfadeRange
import com.example.plugins.sampler.FolderAutoMapper
import com.example.plugins.sampler.MultisampleLoader
import com.example.plugins.sampler.MultisampleSaver
import com.example.plugins.sampler.SampleBuffer
import com.example.plugins.sampler.SampleLoopMode
import com.example.plugins.sampler.SamplerEngineExtension
import com.example.plugins.sampler.SamplerFormatRegistry
import com.example.plugins.sampler.SamplerGroup
import com.example.plugins.sampler.SamplerGroupRole
import com.example.plugins.sampler.SamplerInstrument
import com.example.plugins.sampler.SamplerInstrumentMetadata
import com.example.plugins.sampler.SamplerRegion
import com.example.plugins.sampler.TriggerMode
import com.example.plugins.sampler.XfadeCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class MultisampleAndAutoMapTest {

    @Test
    fun multisampleRoundTrip_storedZeroUnpackDfd_dedupBuffers_andEngineJson() {
        val tmpDir = Files.createTempDirectory("aura_ms_roundtrip").toFile()
        try {
            // Long stereo buffer (12,000 frames) shared across 2 regions -> must deduplicate to 1 WAV & stream via DFD!
            val longFrames = 12_000
            val longL = ShortArray(longFrames) { i ->
                (sin(2.0 * PI * 440.0 * i / 44100.0) * 18000.0).roundToInt().toShort()
            }
            val longR = ShortArray(longFrames) { i ->
                (sin(2.0 * PI * 443.0 * i / 44100.0) * 16000.0).roundToInt().toShort()
            }
            val sharedLongBuf = SampleBuffer(longL, longR, sampleRate = 44100)

            // Short mono release buffer (1,024 frames)
            val relL = ShortArray(1024) { i ->
                (sin(2.0 * PI * 220.0 * i / 44100.0) * 12000.0).roundToInt().toShort()
            }
            val relBuf = SampleBuffer(relL, null, sampleRate = 44100)

            val groups = arrayOf(
                SamplerGroup(
                    index = 0,
                    name = "Close Mic",
                    role = SamplerGroupRole.MIC_LAYER,
                    volumeLinear = 0.85f,
                    pan = -0.25f,
                    muted = false,
                    solo = false,
                    roundRobinLength = 2
                ),
                SamplerGroup(
                    index = 1,
                    name = "Release Tails",
                    role = SamplerGroupRole.RELEASE,
                    volumeLinear = 0.65f,
                    pan = 0.15f
                )
            )

            val cc1Xf = CrossfadeRange(inLo = 0, inHi = 64, outLo = 64, outHi = 127, curve = XfadeCurve.EQUAL_POWER, ccNumber = 1)
            val regions = arrayOf(
                SamplerRegion(
                    groupIndex = 0,
                    loKey = 48,
                    hiKey = 72,
                    rootKey = 60,
                    loVel = 0,
                    hiVel = 127,
                    seqLength = 2,
                    seqPosition = 1,
                    ccCrossfade = cc1Xf,
                    buffer = sharedLongBuf,
                    startOffset = 0,
                    endOffset = longFrames,
                    loopStart = 1000,
                    loopEnd = 8000,
                    loopMode = SampleLoopMode.LOOP_CONTINUOUS,
                    loopCrossfadeSamples = 350,
                    pan = -0.2f
                ),
                // Shares exact same SampleBuffer instance!
                SamplerRegion(
                    groupIndex = 0,
                    loKey = 48,
                    hiKey = 72,
                    rootKey = 60,
                    loVel = 0,
                    hiVel = 127,
                    seqLength = 2,
                    seqPosition = 2,
                    ccCrossfade = cc1Xf,
                    buffer = sharedLongBuf,
                    startOffset = 0,
                    endOffset = longFrames,
                    loopStart = 1000,
                    loopEnd = 8000,
                    loopMode = SampleLoopMode.LOOP_CONTINUOUS,
                    loopCrossfadeSamples = 350,
                    pan = 0.2f
                ),
                SamplerRegion(
                    groupIndex = 1,
                    loKey = 48,
                    hiKey = 72,
                    rootKey = 60,
                    triggerMode = TriggerMode.RELEASE,
                    rtDecayDbPerSec = 2.0f,
                    buffer = relBuf
                )
            )

            val original = SamplerInstrument.build(
                libraryPath = "",
                bank = 0,
                preset = 0,
                presetName = "Concert Grand Close",
                formatTag = "MS",
                groups = groups,
                regions = regions,
                initialCcValues = mapOf(1 to 0.72f),
                ccLabels = mapOf(1 to "Dynamics"),
                metadata = SamplerInstrumentMetadata(
                    name = "Concert Grand Close",
                    category = "Piano",
                    creator = "AuraDAW Test",
                    description = "Round-trip DFD verification",
                    keywords = listOf("Piano", "DFD")
                )
            )

            val msFile = File(tmpDir, "concert_grand.multisample")
            val macroParams = mapOf(
                "cutoff" to 0.64f,
                "resonance" to 0.22f,
                "attack" to 0.12f,
                "release" to 0.42f,
                "gain" to 0.92f
            )

            val saveRes = MultisampleSaver.saveToFile(
                instrument = original,
                targetFile = msFile,
                macroParams = macroParams,
                masterFxParams = mapOf("reverb_mix" to 0.28f)
            )
            assertTrue("Save must succeed: ${saveRes.exceptionOrNull()}", saveRes.isSuccess)
            assertTrue("Output file must exist", msFile.exists() && msFile.length() > 1000L)
            assertTrue("Registry must recognize .multisample", SamplerFormatRegistry.findLoader(msFile) != null)

            // Verify ZIP structure: ALL entries STORED, zero extra fields, deduplicated WAVs (only 2 WAVs for 3 regions!)
            ZipFile(msFile).use { zip ->
                val entries = zip.entries().toList()
                val wavEntries = entries.filter { it.name.endsWith(".wav", ignoreCase = true) }
                assertEquals("Shared SampleBuffer must be deduplicated to 2 unique WAVs", 2, wavEntries.size)
                assertNotNull("multisample.xml must exist", zip.getEntry("multisample.xml"))
                assertNotNull("sampler_engine.json must exist", zip.getEntry(SamplerEngineExtension.ENGINE_JSON_ENTRY))
                for (e in entries) {
                    assertEquals("Entry ${e.name} MUST be ZipEntry.STORED", ZipEntry.STORED, e.method)
                    assertTrue("Entry ${e.name} MUST have no extra fields", e.extra == null || e.extra.isEmpty())
                }
            }

            // Reload with small preloadFrames = 2048 -> long 12,000-frame WAV MUST attach zero-unpack DFD pointing to msFile!
            val reloaded = MultisampleLoader.loadInstrument(msFile, preloadFrames = 2048)
            assertNotNull("Reloaded instrument must not be null", reloaded)
            reloaded!!
            assertEquals("Concert Grand Close", reloaded.presetName)
            assertEquals("Piano", reloaded.metadata.category)
            assertEquals(2, reloaded.groups.size)
            assertEquals(SamplerGroupRole.MIC_LAYER, reloaded.groups[0].role)
            assertEquals(0.85f, reloaded.groups[0].volumeLinear, 0.01f)
            assertEquals(-0.25f, reloaded.groups[0].pan, 0.01f)
            assertEquals(SamplerGroupRole.RELEASE, reloaded.groups[1].role)
            assertEquals(3, reloaded.regions.size)

            val r0 = reloaded.regions[0]
            assertTrue("Long STORED WAV must stream via DFD", r0.buffer.isDfdStreaming)
            assertEquals(
                "Zero-unpack DFD sourceFile must point directly to the .multisample archive itself!",
                msFile.canonicalPath,
                r0.buffer.dfdSource!!.sourceFile.canonicalPath
            )
            assertEquals(longFrames, r0.buffer.frameCount)
            assertEquals(2048, r0.buffer.preloadFrameCount)
            assertEquals(SampleLoopMode.LOOP_CONTINUOUS, r0.loopMode)
            assertEquals(1000, r0.loopStart)
            assertEquals(8000, r0.loopEnd)
            assertTrue("Loop crossfade preserved", abs(r0.loopCrossfadeSamples - 350) <= 5)
            assertTrue("CC1 crossfade restored from sampler_engine.json", r0.ccCrossfade.isEnabled && r0.ccCrossfade.ccNumber == 1)
            assertEquals(2, r0.seqLength)
            assertEquals(1, r0.seqPosition)
            assertEquals(TriggerMode.RELEASE, reloaded.regions[2].triggerMode)

            // Verify engineExtension macro params & masterFx restored
            val ext = reloaded.engineExtension
            assertNotNull("sampler_engine.json must be restored", ext)
            assertEquals(0.64f, ext!!.cutoff, 0.01f)
            assertEquals(0.12f, ext.attack, 0.01f)
            assertEquals(0.42f, ext.release, 0.01f)
            assertEquals(0.28f, ext.masterFxParams["reverb_mix"] ?: 0f, 0.01f)

            // Verify live DFD playback past the 2048-frame preload head inside AuraSamplerInstance!
            val engine = AuraSamplerInstance(44100f)
            engine.setInstrumentDirect(reloaded)
            engine.setControlChange(1, 0.5f)
            engine.noteOn(60, 0.9f)

            val outL = FloatArray(512)
            val outR = FloatArray(512)
            var peakAfterPreload = 0f
            // Render 12 blocks = 6144 frames (> 2048 preload) with sync DFD fulfillment
            for (blk in 0 until 12) {
                engine.fulfillPendingDfdSync()
                outL.fill(0f)
                outR.fill(0f)
                engine.renderStereo(outL, outR, 512)
                if (blk >= 6) {
                    for (s in outL) {
                        val a = abs(s)
                        if (a > peakAfterPreload) peakAfterPreload = a
                    }
                }
            }
            assertTrue("DFD playback past preload head must output live audio (peak=$peakAfterPreload)", peakAfterPreload > 0.01f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun multisampleLoader_standardBitwigWithoutEngineJson_legacyLayerAndDeflated() {
        val tmpDir = Files.createTempDirectory("aura_ms_bitwig").toFile()
        try {
            val msFile = File(tmpDir, "bitwig_standard.multisample")
            val wavBytes = buildTestWavBytes(frames = 4096, sampleRate = 44100, channels = 1)
            val xml = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <multisample name="Bitwig Rhodes">
                  <category>Keys</category>
                  <creator>Bitwig</creator>
                  <layer name="Tines">
                    <sample file="rhodes_c4.wav" gain="-3.00" sample-start="10.400" sample-stop="4000.600" zone-logic="round-robin">
                      <key low="48" high="72" root="60" tune="0.25"/>
                      <velocity low="1" high="127" low-fade="10"/>
                      <loop mode="loop" start="500.200" stop="3500.800" fade="0.1000"/>
                    </sample>
                    <sample file="rhodes_c4.wav" gain="-3.00" sample-start="10.000" sample-stop="4000.000" zone-logic="round-robin">
                      <key low="48" high="72" root="60"/>
                      <velocity low="1" high="127"/>
                      <loop mode="off"/>
                    </sample>
                  </layer>
                </multisample>
            """.trimIndent().toByteArray(Charsets.UTF_8)

            // Intentionally write DEFLATED entries + NO sampler_engine.json
            ZipOutputStream(FileOutputStream(msFile)).use { zos ->
                zos.putNextEntry(ZipEntry("multisample.xml"))
                zos.write(xml)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("rhodes_c4.wav"))
                zos.write(wavBytes)
                zos.closeEntry()
            }

            val inst = MultisampleLoader.loadInstrument(msFile, preloadFrames = 32768)
            assertNotNull("Standard Bitwig .multisample must load cleanly", inst)
            inst!!
            assertNull("No sampler_engine.json -> engineExtension must be null", inst.engineExtension)
            assertEquals("Bitwig Rhodes", inst.presetName)
            assertEquals("Keys", inst.metadata.category)
            assertEquals(1, inst.groups.size)
            assertEquals("Tines", inst.groups[0].name)
            assertEquals(2, inst.regions.size)

            val r0 = inst.regions[0]
            assertEquals(10, r0.startOffset)
            assertEquals(4001, r0.endOffset)
            assertEquals(100f, r0.scaleTuning, 0.01f) // missing track defaults to 1.0 -> 100 cents/key
            assertEquals(25f, r0.fineTuneCents, 0.5f)
            assertEquals(SampleLoopMode.LOOP_CONTINUOUS, r0.loopMode)
            assertEquals(500, r0.loopStart)
            assertEquals(3501, r0.loopEnd)
            assertEquals(2, r0.seqLength)
            assertEquals(1, r0.seqPosition)
            assertEquals(2, inst.regions[1].seqPosition)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun folderAutoMapper_metadataPriorityRegexCc1CrossfadeAndEndToEndPipeline() {
        val tmpDir = Files.createTempDirectory("aura_automap_test").toFile()
        try {
            // 1. Test Regex Filename Parsing
            val p1 = FolderAutoMapper.parseFilenameMetadata("Piano_C#4_pp_rr1.wav")
            assertEquals(61, p1.midiNote)
            assertEquals("pp", p1.dynamicLabel)
            assertEquals(1, p1.rrIndex)
            assertEquals(SamplerGroupRole.SUSTAIN, p1.groupRole)

            val p2 = FolderAutoMapper.parseFilenameMetadata("Strings/Close/Vln_F_3_ff_alt2.flac")
            assertEquals(53, p2.midiNote)
            assertEquals("ff", p2.dynamicLabel)
            assertEquals(2, p2.rrIndex)
            assertEquals(SamplerGroupRole.MIC_LAYER, p2.groupRole)
            assertEquals("Close", p2.groupName)

            val p3 = FolderAutoMapper.parseFilenameMetadata("Harp_a#2_rel.ogg")
            assertEquals(46, p3.midiNote)
            assertEquals(SamplerGroupRole.RELEASE, p3.groupRole)

            val p4 = FolderAutoMapper.parseFilenameMetadata("Synth_Bb3_v2_room.wav")
            assertEquals(58, p4.midiNote)
            assertEquals("v2", p4.dynamicLabel)
            assertEquals(SamplerGroupRole.MIC_LAYER, p4.groupRole)
            assertEquals("Room", p4.groupName)

            val p5 = FolderAutoMapper.parseFilenameMetadata("Pad_060_take3.wav")
            assertEquals(60, p5.midiNote)
            assertEquals(3, p5.rrIndex)

            // 2. Test WAV binary `smpl` priority over filename + `inst` fallback
            val smplWav = File(tmpDir, "unlabeled_smpl.wav")
            smplWav.writeBytes(buildTestWavBytes(frames = 2048, sampleRate = 44100, channels = 1, smplUnityNote = 64, loopStart = 300, loopEnd = 1800))
            val smplMeta = FolderAutoMapper.readWavSmplInstMetadata(smplWav)
            assertEquals(64, smplMeta.unityNote)
            assertTrue(smplMeta.hasLoop)
            assertEquals(300, smplMeta.loopStart)
            assertEquals(1800, smplMeta.loopEnd)

            val instWav = File(tmpDir, "unlabeled_inst.wav")
            instWav.writeBytes(buildTestWavBytes(frames = 1024, sampleRate = 44100, channels = 1, instNote = 55, instFineTune = -12))
            val instMeta = FolderAutoMapper.readWavSmplInstMetadata(instWav)
            assertEquals(55, instMeta.unityNote)
            assertEquals(-12f, instMeta.fineTuneCents, 0.1f)

            // 3. Test Folder Scan with 3 dynamic layers (pp / mf / ff), 2 notes (C3=48, C4=60), octave shift, and CC1 Crossfade
            val packDir = File(tmpDir, "WarmStrings").apply { mkdirs() }
            val names = listOf(
                "Strings_C3_pp.wav", "Strings_C3_mf.wav", "Strings_C3_ff.wav",
                "Strings_C4_pp.wav", "Strings_C4_mf.wav", "Strings_C4_ff.wav"
            )
            for (n in names) {
                File(packDir, n).writeBytes(buildTestWavBytes(frames = 2048, sampleRate = 44100, channels = 1))
            }

            val previewVel = FolderAutoMapper.scanDirectory(
                dir = packDir,
                options = FolderAutoMapper.AutoMapOptions(
                    instrumentName = "Warm Strings",
                    octaveShift = 0,
                    autoKeyRange = true,
                    cc1DynamicCrossfade = false
                )
            )
            assertEquals(6, previewVel.totalFiles)
            assertEquals(6, previewVel.recognizedNoteCount)
            assertNull("All notes recognized -> no warning", previewVel.warningMessage)
            assertEquals(listOf("pp", "mf", "ff"), previewVel.dynamicLayerLabels)

            // Verify midpoint split between C3 (48) and C4 (60) -> midpoint is 54 (48..54 and 55..60+)
            val c3Pp = previewVel.plannedRegions.first { it.rootKey == 48 && it.dynamicLabel == "pp" }
            val c4Pp = previewVel.plannedRegions.first { it.rootKey == 60 && it.dynamicLabel == "pp" }
            assertEquals(54, c3Pp.hiKey)
            assertEquals(55, c4Pp.loKey)
            assertTrue("Velocity split mode partitions 0..127", c3Pp.loVel == 0 && c3Pp.hiVel < 50)

            // Toggle octave shift +1 -> roots shift 48->60 and 60->72
            val previewShift = FolderAutoMapper.computePreview(
                previewVel.items,
                previewVel.options.copy(octaveShift = 1, cc1DynamicCrossfade = true)
            )
            val shiftedRoots = previewShift.plannedRegions.map { it.rootKey }.distinct().sorted()
            assertEquals(listOf(60, 72), shiftedRoots)

            // Verify CC1 equal-power crossfade across pp/mf/ff
            val ccRegionsAt60 = previewShift.plannedRegions.filter { it.rootKey == 60 }
            assertEquals(3, ccRegionsAt60.size)
            for (r in ccRegionsAt60) {
                assertEquals(0, r.loVel)
                assertEquals(127, r.hiVel)
                assertTrue("CC1 crossfade enabled", r.ccCrossfade.isEnabled && r.ccCrossfade.ccNumber == 1)
            }
            // Constant-power check at CC1 = 32 (halfway between pp=0 and mf=64)
            val powerSum = ccRegionsAt60.sumOf { r ->
                val g = r.ccCrossfade.evaluate(32f).toDouble()
                g * g
            }
            assertEquals("Equal-power CC1 crossfade sum of squares must be ~1.0", 1.0, powerSum, 0.06)

            // 4. Test Chromatic Fallback Warning when filenames have no notes
            val fallbackDir = File(tmpDir, "PercFX").apply { mkdirs() }
            File(fallbackDir, "hit_alpha.wav").writeBytes(buildTestWavBytes(512, 44100, 1))
            File(fallbackDir, "hit_beta.wav").writeBytes(buildTestWavBytes(512, 44100, 1))
            val fallbackPreview = FolderAutoMapper.scanDirectory(fallbackDir)
            assertEquals(0, fallbackPreview.recognizedNoteCount)
            assertEquals(2, fallbackPreview.unrecognizedNoteCount)
            assertNotNull("Chromatic fallback must emit a clear warning", fallbackPreview.warningMessage)
            assertEquals(listOf(48, 49), fallbackPreview.plannedRegions.map { it.rootKey })

            // 5. End-to-End Pipeline: AutoMap -> Build -> Save .multisample -> Reload -> Render Audio!
            val builtInst = FolderAutoMapper.buildInstrument(context = null, preview = previewShift)
            assertNotNull("Built instrument must not be null", builtInst)
            val exportedFile = File(tmpDir, "warm_strings.multisample")
            assertTrue(MultisampleSaver.saveToFile(builtInst!!, exportedFile).isSuccess)
            val reloaded = MultisampleLoader.loadInstrument(exportedFile)
            assertNotNull(reloaded)

            val engine = AuraSamplerInstance(44100f)
            engine.setInstrumentDirect(reloaded!!)
            engine.setControlChange(1, 0.5f)
            engine.noteOn(60, 0.85f)
            val bufL = FloatArray(512)
            val bufR = FloatArray(512)
            engine.renderStereo(bufL, bufR, 512)
            val peak = bufL.maxOf { abs(it) }
            assertTrue("End-to-end AutoMap -> .multisample -> Audio must render signal (peak=$peak)", peak > 0.01f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    private fun buildTestWavBytes(
        frames: Int,
        sampleRate: Int,
        channels: Int,
        smplUnityNote: Int = -1,
        loopStart: Int = -1,
        loopEnd: Int = -1,
        instNote: Int = -1,
        instFineTune: Int = 0
    ): ByteArray {
        val dataBytes = frames * channels * 2
        val smplChunk = if (smplUnityNote in 0..127) {
            val hasLoop = loopStart >= 0 && loopEnd > loopStart
            val bodySize = if (hasLoop) 60 else 36
            val bb = ByteBuffer.allocate(8 + bodySize).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("smpl".toByteArray(Charsets.US_ASCII))
            bb.putInt(bodySize)
            bb.putInt(0)
            bb.putInt(0)
            bb.putInt(22675)
            bb.putInt(smplUnityNote)
            bb.putInt(0)
            bb.putInt(0)
            bb.putInt(0)
            bb.putInt(if (hasLoop) 1 else 0)
            bb.putInt(0)
            if (hasLoop) {
                bb.putInt(0)
                bb.putInt(0)
                bb.putInt(loopStart)
                bb.putInt(loopEnd)
                bb.putInt(0)
                bb.putInt(0)
            }
            bb.array()
        } else ByteArray(0)

        val instChunk = if (instNote in 0..127) {
            val bb = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("inst".toByteArray(Charsets.US_ASCII))
            bb.putInt(7)
            bb.put(instNote.toByte())
            bb.put(instFineTune.toByte())
            bb.put(0) // gain
            bb.put(0) // loNote
            bb.put(127) // hiNote
            bb.put(1) // loVel
            bb.put(127) // hiVel
            bb.put(0) // pad byte for 7-byte odd chunk
            bb.array()
        } else ByteArray(0)

        val totalSize = 44 + dataBytes + smplChunk.size + instChunk.size
        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII))
        out.putInt(totalSize - 8)
        out.put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("fmt ".toByteArray(Charsets.US_ASCII))
        out.putInt(16)
        out.putShort(1)
        out.putShort(channels.toShort())
        out.putInt(sampleRate)
        out.putInt(sampleRate * channels * 2)
        out.putShort((channels * 2).toShort())
        out.putShort(16)
        out.put("data".toByteArray(Charsets.US_ASCII))
        out.putInt(dataBytes)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 440.0 * i / sampleRate) * 16000.0).roundToInt().toShort()
            for (c in 0 until channels) {
                out.putShort(s)
            }
        }
        if (smplChunk.isNotEmpty()) out.put(smplChunk)
        if (instChunk.isNotEmpty()) out.put(instChunk)
        return out.array()
    }
}
