package com.example

import com.example.plugins.sampler.AuraSamplerInstance
import com.example.plugins.sampler.MultisampleLoader
import com.example.plugins.sampler.MultisampleSaver
import com.example.plugins.sampler.SampleBuffer
import com.example.plugins.sampler.SampleLoopMode
import com.example.plugins.sampler.SamplerGroup
import com.example.plugins.sampler.SamplerGroupRole
import com.example.plugins.sampler.SamplerInstrument
import com.example.plugins.sampler.SamplerRegion
import com.example.plugins.sampler.TriggerMode
import com.example.plugins.sampler.kontakt.FastLzCodec
import com.example.plugins.sampler.kontakt.KontaktFormatKind
import com.example.plugins.sampler.kontakt.KontaktGroupAnalyzer
import com.example.plugins.sampler.kontakt.KontaktLoader
import com.example.plugins.sampler.kontakt.SamplerLegatoMode
import com.example.plugins.sampler.kontakt.SamplerLiveGroupState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Comprehensive JVM/Robolectric verification suite for Part 2 of Kontakt support:
 * 1. Pure-Kotlin FastLZ Level 1 & Level 2 codec + invalid/encrypted stream safety.
 * 2. Kontakt 4.2 binary NKI parser (inverted sampleEnd, loops, zones, FileList v2).
 * 3. Kontakt 5–8 NI Container ("hsin" + FastLZ SUB_TREE_ITEM + PRESET_CHUNK_ITEM) + Kontakt 8
 *    dynamic fixed-array slot count (`version >= 0x13`).
 * 4. Kontakt 5–8 Monolith (`/\ NI FC MTD  /\` zero-copy TOC + embedded NCW audio playback).
 * 5. Kontakt 5–8 `.nkm` Multi (`BANK` + `SLOT_LIST` 64-bit BitSet + preset listing & selection).
 * 6. Strict DRM / encryption checks (`AUTHORIZATION` ID 106 PIDs & encrypted `SUB_TREE_ITEM` ID 115).
 * 7. Automatic group role classification (`KontaktGroupAnalyzer`) & overlap trap detection.
 * 8. Zero-allocation RT live Mute/Solo/Volume/Pan + True Legato interval matching in `AuraSamplerInstance`.
 * 9. Clean `.multisample` export excluding muted groups & their WAVs, with reload round-trip.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class KontaktModernAndGroupManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // 1. FASTLZ LEVEL 1 & LEVEL 2 CODEC
    // =========================================================================

    @Test
    fun fastLz_level1AndLevel2_roundTripAndInvalidSafety() {
        // Repetitive + structured binary payload exercises both literal runs and back-references
        val payload1 = ByteArray(4096) { i ->
            when {
                i % 64 < 32 -> ((i * 7 + 13) and 0xFF).toByte()
                else -> (0xA5 xor (i and 0x0F)).toByte()
            }
        }
        val comp1 = FastLzCodec.compress(payload1, level = 1)
        assertEquals(1, FastLzCodec.detectLevel(comp1))
        val uncomp1 = FastLzCodec.uncompress(comp1, payload1.size)
        assertNotNull("FastLZ Level 1 should decompress cleanly", uncomp1)
        assertArrayEquals(payload1, uncomp1)

        // Larger payload for Level 2
        val payload2 = ByteArray(90_000) { i ->
            ((i / 37) xor (i % 19) xor 0x5A).toByte()
        }
        val comp2 = FastLzCodec.compress(payload2, level = 2)
        assertEquals(2, FastLzCodec.detectLevel(comp2))
        val uncomp2 = FastLzCodec.uncompress(comp2, payload2.size)
        assertNotNull("FastLZ Level 2 should decompress cleanly", uncomp2)
        assertArrayEquals(payload2, uncomp2)

        // Malformed / encrypted stream with invalid level (level = 7 -> top 3 bits = 0xC0)
        val bogus = ByteArray(64) { 0xE0.toByte() }
        assertNull("Invalid FastLZ level must return null safely", FastLzCodec.uncompress(bogus, 256))
        assertNull("Empty FastLZ input must return null", FastLzCodec.uncompress(ByteArray(0), 64))
    }

    // =========================================================================
    // 2. KONTAKT 4.2 BINARY NKI PARSER
    // =========================================================================

    @Test
    fun kontakt42Binary_parsesZonesInvertedEndLoopsAndAutoClassifiesGroups() {
        val dir = tempFolder.newFolder("k42_patch")
        val samplesDir = File(dir, "Samples").apply { mkdirs() }
        val totalFrames = 4410
        writePcm16MonoWav(File(samplesDir, "C4_Sus.wav"), totalFrames, freqHz = 261.63)
        writePcm16MonoWav(File(samplesDir, "C4_Rel.wav"), totalFrames, freqHz = 523.25)

        val g0 = buildGroupChunk(name = "Close Mic Sustain", releaseTrigger = false)
        val g1 = buildGroupChunk(name = "Key Off Releases", releaseTrigger = true)
        val loopArr = buildLoopArrayChunk(mode = 1, start = 400, length = 1600, xfade = 64)
        // Inverted sampleEnd: sampleEndOffsetFromEnd = 410 -> effective sampleEnd = 4410 - 410 = 4000
        val z0 = buildZoneEntry(
            groupIndex = 0,
            version = 0x98,
            sampleStart = 100,
            sampleEndOffset = 410,
            lowKey = 48,
            highKey = 72,
            rootKey = 60,
            filenameId = 0,
            numFrames = totalFrames,
            childChunks = listOf(loopArr)
        )
        val z1 = buildZoneEntry(
            groupIndex = 1,
            version = 0x98,
            sampleStart = 0,
            sampleEndOffset = 0,
            lowKey = 48,
            highKey = 72,
            rootKey = 60,
            filenameId = 1,
            numFrames = totalFrames
        )
        val program = buildProgramChunk(
            name = "K42 Upright",
            groups = listOf(g0, g1),
            zones = listOf(z0, z1)
        )
        val fileList = buildFileListExV2Chunk(listOf("Samples/C4_Sus.wav", "Samples/C4_Rel.wav"))
        val presetStream = concat(program, fileList)

        val nkiFile = File(dir, "Upright.nki")
        nkiFile.writeBytes(buildKontakt42NkiBytes(presetStream))

        val det = KontaktLoader.detect(nkiFile)
        assertEquals(KontaktFormatKind.KONTAKT_4_2, det.kind)
        assertTrue(det.isModernBinary)

        val res = KontaktLoader.loadInstrument(nkiFile)
        assertNull("Unexpected load error: ${res.errorMessage}", res.errorMessage)
        val inst = res.instrument
        assertNotNull(inst)
        assertEquals("K42 Upright", inst!!.presetName)
        assertEquals(2, inst.groups.size)
        assertEquals(2, inst.regions.size)

        // Group roles auto-classified by KontaktGroupAnalyzer
        assertEquals(SamplerGroupRole.MIC_LAYER, inst.groups[0].role)
        assertEquals(SamplerGroupRole.RELEASE, inst.groups[1].role)

        // Verify inverted sampleEnd (4410 - 410 = 4000) & loop parsing on zone 0
        val r0 = inst.regions.first { it.groupIndex == 0 }
        assertEquals(100, r0.startOffset)
        assertEquals(4000, r0.endOffset)
        assertEquals(SampleLoopMode.LOOP_CONTINUOUS, r0.loopMode)
        assertEquals(400, r0.loopStart)
        assertEquals(2000, r0.loopEnd)

        // Verify release trigger mode on zone 1
        val r1 = inst.regions.first { it.groupIndex == 1 }
        assertEquals(TriggerMode.RELEASE, r1.triggerMode)
    }

    // =========================================================================
    // 3. KONTAKT 5–8 NI CONTAINER + KONTAKT 8 (version >= 0x13) DYNAMIC SLOTS
    // =========================================================================

    @Test
    fun kontakt5To8NiContainer_andK8DynamicFixedArraySlots_parseCleanly() {
        val dir = tempFolder.newFolder("k8_patch")
        writePcm16MonoWav(File(dir, "Lead_C4.wav"), 2205, freqHz = 440.0)

        // Include a Kontakt 8 PARAMETER_ARRAY_32 chunk with version = 0x13 and 64 dynamic slots
        val k8FixedArray = buildFixedArrayChunk(
            chunkId = 0x3A, // PARAMETER_ARRAY_32
            version = 0x13,
            slotCount = 64
        )
        val g0 = buildGroupChunk(name = "Lead Sustain", extraChildren = listOf(k8FixedArray))
        val z0 = buildZoneEntry(
            groupIndex = 0,
            version = 0x9C, // K7/K8 zone version with 6-byte skip before filenameId
            sampleStart = 0,
            sampleEndOffset = 0,
            lowKey = 36,
            highKey = 84,
            rootKey = 60,
            filenameId = 0,
            numFrames = 2205
        )
        val program = buildProgramChunk(name = "K8 Synth Lead", groups = listOf(g0), zones = listOf(z0))
        val fileListV3 = buildFileListExV3Chunk(listOf("Lead_C4.wav"))
        val presetStream = concat(program, fileListV3)

        val niContainerBytes = buildNiContainerNki(
            presetStream = presetStream,
            compressSubTree = true,
            includeAuthDrm = false
        )
        val nkiFile = File(dir, "K8Lead.nki")
        nkiFile.writeBytes(niContainerBytes)

        val det = KontaktLoader.detect(nkiFile)
        assertEquals(KontaktFormatKind.KONTAKT_5_TO_8, det.kind)
        assertFalse(det.isMonolith)

        val res = KontaktLoader.loadInstrument(nkiFile)
        assertNull("Unexpected K8 load error: ${res.errorMessage}", res.errorMessage)
        val inst = res.instrument!!
        assertEquals("K8 Synth Lead", inst.presetName)
        assertEquals(1, inst.groups.size)
        assertEquals(1, inst.regions.size)
        assertEquals(36, inst.regions[0].loKey)
        assertEquals(84, inst.regions[0].hiKey)
    }

    // =========================================================================
    // 4. KONTAKT 5–8 MONOLITH (ZERO-COPY TOC + EMBEDDED NCW PLAYBACK)
    // =========================================================================

    @Test
    fun kontakt5To8Monolith_zeroCopyTocAndEmbeddedNcwPlayback() {
        val dir = tempFolder.newFolder("k5_monolith")
        val ncwBytes = buildTestNcw16BitMono(numSamples = 2048, freqHz = 440.0)

        val g0 = buildGroupChunk(name = "Mono Violin")
        val z0 = buildZoneEntry(
            groupIndex = 0,
            version = 0x98,
            sampleStart = 0,
            sampleEndOffset = 0,
            lowKey = 48,
            highKey = 84,
            rootKey = 69,
            filenameId = 0,
            numFrames = 2048
        )
        val program = buildProgramChunk(name = "Monolith Violin", groups = listOf(g0), zones = listOf(z0))
        val fileList = buildFileListExV2Chunk(listOf("Violin_A4.ncw"))
        val embeddedNkiBytes = buildNiContainerNki(
            presetStream = concat(program, fileList),
            compressSubTree = true,
            includeAuthDrm = false
        )

        val monolithFile = File(dir, "MonolithViolin.nki")
        monolithFile.writeBytes(
            buildKontakt5Monolith(
                listOf(
                    "MonolithViolin.nki" to embeddedNkiBytes,
                    "Samples/Violin_A4.ncw" to ncwBytes
                )
            )
        )

        val det = KontaktLoader.detect(monolithFile)
        assertEquals(KontaktFormatKind.KONTAKT_5_TO_8, det.kind)
        assertTrue(det.isMonolith)

        val res = KontaktLoader.loadInstrument(monolithFile)
        assertNull("Monolith load failed: ${res.errorMessage}", res.errorMessage)
        val inst = res.instrument!!
        assertEquals("Monolith Violin", inst.presetName)
        assertEquals(1, inst.regions.size)

        // Verify live audio renders non-silent signal from the embedded NCW sample
        val engine = AuraSamplerInstance(sampleRate = 44100)
        engine.setInstrumentDirect(inst)
        engine.noteOn(69, 0.85f)
        val outL = FloatArray(512)
        val outR = FloatArray(512)
        engine.renderStereo(outL, outR, 512)
        val rms = computeRms(outL)
        assertTrue("Monolith NCW audio should render non-silent output (rms=$rms)", rms > 0.01f)
    }

    // =========================================================================
    // 5. KONTAKT 5–8 .NKM MULTI (BANK + 64-BIT SLOT_LIST BITSET)
    // =========================================================================

    @Test
    fun kontakt5To8NkmMulti_listsAndLoadsMultipleSlotPrograms() {
        val dir = tempFolder.newFolder("k5_multi")
        writePcm16MonoWav(File(dir, "Flute_C4.wav"), 2205, freqHz = 261.63)
        writePcm16MonoWav(File(dir, "Oboe_C4.wav"), 2205, freqHz = 523.25)

        val prog0 = buildProgramChunk(
            name = "Slot1 Flute",
            groups = listOf(buildGroupChunk("Flute Sus")),
            zones = listOf(buildZoneEntry(0, 0x98, 0, 0, 48, 72, 60, 0, 2205))
        )
        val prog2 = buildProgramChunk(
            name = "Slot3 Oboe",
            groups = listOf(buildGroupChunk("Oboe Sus")),
            zones = listOf(buildZoneEntry(0, 0x98, 0, 0, 48, 72, 60, 1, 2205))
        )
        // Occupy bit 0 (slot 0) and bit 2 (slot 2) in the 64-bit BitSet
        val bankChunk = buildBankChunk(
            bankName = "Woodwinds Multi",
            slotBitmask = (1L shl 0) or (1L shl 2),
            programs = listOf(prog0, prog2)
        )
        val fileList = buildFileListExV2Chunk(listOf("Flute_C4.wav", "Oboe_C4.wav"))
        val nkmBytes = buildNiContainerNki(
            presetStream = concat(bankChunk, fileList),
            compressSubTree = false,
            includeAuthDrm = false
        )
        val nkmFile = File(dir, "Woodwinds.nkm")
        nkmFile.writeBytes(nkmBytes)

        val presets = KontaktLoader.listPresets(nkmFile)
        assertEquals(2, presets.size)
        assertEquals("Slot1 Flute", presets[0].name)
        assertEquals("Slot3 Oboe", presets[1].name)

        // Load second program (preset = 1)
        val res = KontaktLoader.loadInstrument(nkmFile, preset = 1)
        assertNull("Unexpected .nkm error: ${res.errorMessage}", res.errorMessage)
        assertEquals("Slot3 Oboe", res.instrument!!.presetName)
    }

    // =========================================================================
    // 6. STRICT DRM / ENCRYPTION CHECKS (AUTHORIZATION PID & FASTLZ FAILURE)
    // =========================================================================

    @Test
    fun kontaktDrmRejection_authorizationPidAndEncryptedSubTree_returnClearError() {
        val dir = tempFolder.newFolder("drm_test")

        // Case A: AUTHORIZATION (ID 106) with pidContent == 1, numLic == 1, numPids == 1
        val dummyProgram = buildProgramChunk(name = "Locked", groups = emptyList(), zones = emptyList())
        val drmAuthFile = File(dir, "LockedAuth.nki")
        drmAuthFile.writeBytes(
            buildNiContainerNki(
                presetStream = dummyProgram,
                compressSubTree = false,
                includeAuthDrm = true
            )
        )
        val resA = KontaktLoader.loadInstrument(drmAuthFile)
        assertNull("DRM-protected NKI must not return an instrument", resA.instrument)
        assertNotNull(resA.errorMessage)
        assertTrue(
            "Expected clear Russian DRM message, got: ${resA.errorMessage}",
            resA.errorMessage!!.contains("DRM", ignoreCase = true) ||
                resA.errorMessage!!.contains("Зашифрован", ignoreCase = true)
        )

        // Case B: Encrypted/unreadable FastLZ payload in SUB_TREE_ITEM (ID 115)
        val drmSubTreeFile = File(dir, "LockedSubTree.nki")
        drmSubTreeFile.writeBytes(buildNiContainerWithCorruptSubTree())
        val resB = KontaktLoader.loadInstrument(drmSubTreeFile)
        assertNull("Encrypted SUB_TREE_ITEM must not return an instrument", resB.instrument)
        assertNotNull(resB.errorMessage)
        assertTrue(
            "Expected clear Russian DRM error, got: ${resB.errorMessage}",
            resB.errorMessage!!.contains("DRM", ignoreCase = true) ||
                resB.errorMessage!!.contains("Зашифрован", ignoreCase = true)
        )
    }

    // =========================================================================
    // 7. KONTAKT GROUP ANALYZER (CLASSIFICATION + OVERLAP TRAP DETECTION)
    // =========================================================================

    @Test
    fun groupAnalyzer_classifiesRolesIntervalsAndDetectsOverlapTrap() {
        // Release
        assertEquals(SamplerGroupRole.RELEASE, KontaktGroupAnalyzer.classifyGroup("Release Trails").role)
        assertEquals(SamplerGroupRole.RELEASE, KontaktGroupAnalyzer.classifyGroup("Key Off Noise").role)
        assertEquals(SamplerGroupRole.RELEASE, KontaktGroupAnalyzer.classifyGroup("Group 1", hasReleaseTrigger = true).role)

        // Mic layers
        assertEquals(SamplerGroupRole.MIC_LAYER, KontaktGroupAnalyzer.classifyGroup("Close Mic").role)
        assertEquals(SamplerGroupRole.MIC_LAYER, KontaktGroupAnalyzer.classifyGroup("Decca Tree").role)
        assertEquals(SamplerGroupRole.MIC_LAYER, KontaktGroupAnalyzer.classifyGroup("Hall Ambient").role)

        // Legato intervals + signed semitones
        val up2 = KontaktGroupAnalyzer.classifyGroup("Legato +2")
        assertEquals(SamplerGroupRole.LEGATO_INTERVAL, up2.role)
        assertEquals(2, up2.intervalSemitones)

        val dn3 = KontaktGroupAnalyzer.classifyGroup("Leg dn 3")
        assertEquals(SamplerGroupRole.LEGATO_INTERVAL, dn3.role)
        assertEquals(-3, dn3.intervalSemitones)

        val down5 = KontaktGroupAnalyzer.classifyGroup("Trans down 5")
        assertEquals(SamplerGroupRole.LEGATO_INTERVAL, down5.role)
        assertEquals(-5, down5.intervalSemitones)

        val u04 = KontaktGroupAnalyzer.classifyGroup("Slur u_04")
        assertEquals(SamplerGroupRole.LEGATO_INTERVAL, u04.role)
        assertEquals(4, u04.intervalSemitones)

        val d07 = KontaktGroupAnalyzer.classifyGroup("Interval d_07")
        assertEquals(SamplerGroupRole.LEGATO_INTERVAL, d07.role)
        assertEquals(-7, d07.intervalSemitones)

        val minus12 = KontaktGroupAnalyzer.classifyGroup("Leg -12")
        assertEquals(SamplerGroupRole.LEGATO_INTERVAL, minus12.role)
        assertEquals(-12, minus12.intervalSemitones)

        // Overlap trap detection: 2 overlapping active SUSTAIN groups without RR/keyswitches
        val buf = makeSineBuffer(440.0, 2048)
        val inst = SamplerInstrument.build(
            libraryPath = "/tmp/overlap.nki",
            bank = 0,
            preset = 0,
            presetName = "Overlap Test",
            formatTag = "NKI",
            groups = arrayOf(
                SamplerGroup(index = 0, name = "Strings A"),
                SamplerGroup(index = 1, name = "Strings B")
            ),
            regions = arrayOf(
                SamplerRegion(groupIndex = 0, loKey = 48, hiKey = 72, rootKey = 60, buffer = buf),
                SamplerRegion(groupIndex = 1, loKey = 48, hiKey = 72, rootKey = 60, buffer = buf)
            )
        )
        val analyzed = KontaktGroupAnalyzer.analyzeAndApply(inst)
        assertNotNull(analyzed.groupAnalysis)
        assertTrue("Overlapping active Sustain groups must trigger overlap warning", analyzed.groupAnalysis!!.hasOverlappingGroups)
        assertTrue(analyzed.groupAnalysis!!.warningMessage.isNotBlank())

        // Muting group 1 resolves the overlap trap
        val state = analyzed.liveGroupState!!
        state.setMuted(1, true)
        val afterMute = KontaktGroupAnalyzer.analyzeSummary(analyzed.groups, analyzed.regions, state)
        assertFalse("Muting overlapping layer should clear overlap warning", afterMute.hasOverlappingGroups)
    }

    // =========================================================================
    // 8. REAL-TIME LIVE MUTE/SOLO & TRUE LEGATO INTERVAL MATCHING
    // =========================================================================

    @Test
    fun liveGroupState_realtimeMuteSoloAndTrueLegatoIntervalMatching() {
        // Distinct signed constant buffers so we can verify WHICH group is sounding!
        val sustainBuf = makeConstantBuffer(0.25f, 4096)   // Sustain: positive 0.25
        val legUp2Buf = makeConstantBuffer(-0.60f, 4096)   // Legato +2: negative -0.60
        val legDn2Buf = makeConstantBuffer(0.80f, 4096)    // Legato -2: positive 0.80

        val rawInst = SamplerInstrument.build(
            libraryPath = "/tmp/true_legato.nki",
            bank = 0,
            preset = 0,
            presetName = "True Legato Solo Violin",
            formatTag = "NKI",
            groups = arrayOf(
                SamplerGroup(index = 0, name = "Violin Sustain", role = SamplerGroupRole.SUSTAIN),
                SamplerGroup(index = 1, name = "Legato +2", role = SamplerGroupRole.LEGATO_INTERVAL, intervalSemitones = 2),
                SamplerGroup(index = 2, name = "Legato -2", role = SamplerGroupRole.LEGATO_INTERVAL, intervalSemitones = -2)
            ),
            regions = arrayOf(
                SamplerRegion(groupIndex = 0, loKey = 48, hiKey = 84, rootKey = 60, buffer = sustainBuf),
                SamplerRegion(groupIndex = 1, loKey = 48, hiKey = 84, rootKey = 62, buffer = legUp2Buf),
                SamplerRegion(groupIndex = 2, loKey = 48, hiKey = 84, rootKey = 58, buffer = legDn2Buf)
            )
        )
        val liveState = SamplerLiveGroupState.fromInstrument(rawInst)
        assertEquals(SamplerLegatoMode.TRUE_LEGATO, liveState.getLegatoMode())
        val inst = rawInst.withLiveGroupState(liveState)

        val engine = AuraSamplerInstance(sampleRate = 44100)
        engine.setInstrumentDirect(inst)

        // Step A: First note (C4 = 60) triggers Sustain (positive amplitude)
        engine.noteOn(60, 1.0f)
        val buf1L = FloatArray(512)
        val buf1R = FloatArray(512)
        engine.renderStereo(buf1L, buf1R, 512)
        val mean1 = meanSample(buf1L, fromFrame = 128)
        assertTrue("First note should play Sustain (>0), got mean=$mean1", mean1 > 0.02f)

        // Step B: Live Mute group 0 silences currently sounding voice immediately (zero alloc)
        liveState.setMuted(0, true)
        val bufMutedL = FloatArray(256)
        val bufMutedR = FloatArray(256)
        engine.renderStereo(bufMutedL, bufMutedR, 256)
        assertEquals("Live Mute should silence active voice immediately", 0f, computeRms(bufMutedL), 1e-5f)

        // Unmute group 0 and verify sound returns
        liveState.setMuted(0, false)
        val bufUnmutedL = FloatArray(256)
        val bufUnmutedR = FloatArray(256)
        engine.renderStereo(bufUnmutedL, bufUnmutedR, 256)
        assertTrue("Unmuting should restore active voice", computeRms(bufUnmutedL) > 0.02f)

        // Step C: Overlapping second note (D4 = 62, interval = +2 semitones while C4 is still held!)
        // True Legato MUST choke Sustain and trigger `Legato +2` (negative -0.60 buffer!)
        engine.noteOn(62, 1.0f)
        val bufLegL = FloatArray(512)
        val bufLegR = FloatArray(512)
        engine.renderStereo(bufLegL, bufLegR, 512)
        val meanLeg = meanSample(bufLegL, fromFrame = 256)
        assertTrue("Overlapping C4->D4 (+2st) in True Legato must trigger Legato +2 (<0), got mean=$meanLeg", meanLeg < -0.05f)
    }

    // =========================================================================
    // 9. CLEAN .MULTISAMPLE EXPORT (EXCLUDING MUTED GROUPS & THEIR WAVS)
    // =========================================================================

    @Test
    fun multisampleSaver_excludesMutedGroupsAndWavsAndPreservesRolesOnReload() {
        val dir = tempFolder.newFolder("clean_export")
        val bufSus = makeSineBuffer(261.63, 2048)
        val bufMutedMic = makeSineBuffer(329.63, 2048)
        val bufLegUp2 = makeSineBuffer(293.66, 2048)

        val rawInst = SamplerInstrument.build(
            libraryPath = "/tmp/export_src.nki",
            bank = 0,
            preset = 0,
            presetName = "Clean Export Strings",
            formatTag = "NKI",
            groups = arrayOf(
                SamplerGroup(index = 0, name = "Close Sustain", role = SamplerGroupRole.SUSTAIN),
                SamplerGroup(index = 1, name = "Hall Ambient", role = SamplerGroupRole.MIC_LAYER),
                SamplerGroup(index = 2, name = "Legato +2", role = SamplerGroupRole.LEGATO_INTERVAL, intervalSemitones = 2)
            ),
            regions = arrayOf(
                SamplerRegion(groupIndex = 0, loKey = 48, hiKey = 72, rootKey = 60, buffer = bufSus),
                SamplerRegion(groupIndex = 1, loKey = 48, hiKey = 72, rootKey = 60, buffer = bufMutedMic),
                SamplerRegion(groupIndex = 2, loKey = 48, hiKey = 72, rootKey = 62, buffer = bufLegUp2)
            )
        )
        val liveState = SamplerLiveGroupState.fromInstrument(rawInst)
        // Mute group 1 ("Hall Ambient"), adjust volume & interval on kept groups, set TRUE_LEGATO
        liveState.setMuted(1, true)
        liveState.setVolume(0, 0.85f)
        liveState.setPan(0, -0.25f)
        liveState.setIntervalSemitones(2, 3)
        liveState.setLegatoMode(SamplerLegatoMode.TRUE_LEGATO)

        val outFile = File(dir, "CleanStrings.multisample")
        val saveRes = MultisampleSaver.saveToFile(
            instrument = rawInst,
            targetFile = outFile,
            excludeMutedGroups = true,
            liveGroupState = liveState
        )
        assertTrue("MultisampleSaver failed: ${saveRes.exceptionOrNull()}", saveRes.isSuccess)

        // Inspect ZIP contents: only 2 WAV files should exist (muted group's WAV must be excluded!)
        val wavEntries = ZipFile(outFile).use { zf ->
            zf.entries().toList().map { it.name }.filter { it.endsWith(".wav") }
        }
        assertEquals("Muted group's WAV must be omitted from archive", 2, wavEntries.size)

        // Reload via MultisampleLoader and verify re-indexed groups, roles, intervalSemitones & legatoMode
        val reloaded = MultisampleLoader.loadInstrument(outFile)
        assertNotNull(reloaded)
        assertEquals(2, reloaded!!.groups.size)
        assertEquals(2, reloaded.regions.size)
        assertEquals("Close Sustain", reloaded.groups[0].name)
        assertEquals(SamplerGroupRole.SUSTAIN, reloaded.groups[0].role)
        assertEquals("Legato +2", reloaded.groups[1].name)
        assertEquals(SamplerGroupRole.LEGATO_INTERVAL, reloaded.groups[1].role)
        assertEquals(3, reloaded.groups[1].intervalSemitones)
        assertEquals("true_legato", reloaded.engineExtension?.legatoMode)
    }

    // =========================================================================
    // BINARY FIXTURE BUILDERS (SPEC-ACCURATE PER KONTAKT_SPEC.md)
    // =========================================================================

    private fun writePcm16MonoWav(file: File, frames: Int, freqHz: Double, sampleRate: Int = 44100) {
        val dataBytes = frames * 2
        val bb = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(1) // mono
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * 2)
        bb.putShort(2)
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * freqHz * i / sampleRate) * 20000.0).toInt().toShort()
            bb.putShort(s)
        }
        file.writeBytes(bb.array())
    }

    /**
     * Builds a valid unencrypted NCW 16-bit mono file (decoded by existing `NcwDecoder`).
     */
    private fun buildTestNcw16BitMono(numSamples: Int, freqHz: Double, sampleRate: Int = 44100): ByteArray {
        val blockSamples = 512
        val numBlocks = (numSamples + blockSamples - 1) / blockSamples
        val blockOffsets = IntArray(numBlocks + 1)
        val blocksOut = ByteArrayOutputStream()

        var offset = 0
        for (b in 0 until numBlocks) {
            blockOffsets[b] = offset
            val baseSample = b * blockSamples
            // Block header (16 bytes): magic 0x160C9A3E, baseValue (i32), bits (i16 = 0 => raw 16-bit), flags (i16 = 0), reserved (i32 = 0)
            val bh = ByteBuffer.allocate(16 + blockSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
            bh.putInt(0x160C9A3E)
            bh.putInt(0)
            bh.putShort(0) // bits == 0 -> uncompressed 16-bit PCM block in NCW
            bh.putShort(0)
            bh.putInt(0)
            for (i in 0 until blockSamples) {
                val idx = baseSample + i
                val s = if (idx < numSamples) {
                    (sin(2.0 * PI * freqHz * idx / sampleRate) * 24000.0).toInt().toShort()
                } else {
                    0
                }
                bh.putShort(s)
            }
            val blockBytes = bh.array()
            blocksOut.write(blockBytes)
            offset += blockBytes.size
        }
        blockOffsets[numBlocks] = offset

        val headerSize = 120
        val dataOffset = headerSize + (numBlocks + 1) * 4
        val dataBytes = blocksOut.toByteArray()
        val out = ByteBuffer.allocate(dataOffset + dataBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("ncw ".toByteArray(Charsets.US_ASCII)) // 0..3
        out.putInt(0x00000100) // version 1.0 (4..7)
        out.putShort(1) // channels = 1 (8..9)
        out.putShort(16) // bitsPerSample = 16 (10..11)
        out.putInt(sampleRate) // sampleRate (12..15)
        out.putInt(numSamples) // numSamples (16..19)
        out.putInt(headerSize) // blocksOffset (20..23)
        out.putInt(dataOffset) // dataOffset (24..27)
        out.putInt(dataBytes.size) // dataSize (28..31)
        while (out.position() < headerSize) out.put(0)
        for (bo in blockOffsets) out.putInt(bo)
        out.put(dataBytes)
        return out.array()
    }

    private fun buildKontakt42NkiBytes(presetStream: ByteArray): ByteArray {
        val compressed = FastLzCodec.compress(presetStream, level = 1)
        val out = ByteArrayOutputStream()
        val hdr = ByteBuffer.allocate(182).order(ByteOrder.LITTLE_ENDIAN)
        hdr.putInt(0x5EE56EB3) // Kontakt LE magic
        hdr.putInt(182 + 40 + compressed.size)
        hdr.putShort(0x0110) // headerVersion = 0x110 (Kontakt 4.2)
        while (hdr.position() < 182) hdr.put(0)
        out.write(hdr.array())

        val seg = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
        seg.putInt(0x12345678) // CRC32
        seg.putInt(presetStream.size) // decompressedLength
        while (seg.position() < 40) seg.put(0) // 32B skip
        out.write(seg.array())
        out.write(compressed)
        return out.toByteArray()
    }

    private fun buildNiContainerNki(
        presetStream: ByteArray,
        compressSubTree: Boolean,
        includeAuthDrm: Boolean
    ): ByteArray {
        val presetChunkPayload = ByteArrayOutputStream().apply {
            writeInt32LE(this, 1) // version
            writeInt32LE(this, presetStream.size)
            write(presetStream)
        }.toByteArray()
        val presetItem = buildNiItem(chunkTypeId = 109, payload = presetChunkPayload, children = emptyList())

        val rootChildren = ArrayList<Pair<Int, ByteArray>>()

        // Authoring Application (ID 101): App ID = 2 (Kontakt)
        val authAppPayload = ByteArrayOutputStream().apply {
            writeInt32LE(this, 1) // ver
            writeInt32LE(this, 2) // NI_APP_KONTAKT
            writeInt32LE(this, 1)
            writeUtf16WithLen(this, "7.10.0")
        }.toByteArray()
        rootChildren.add(101 to buildNiItem(101, authAppPayload, emptyList()))

        if (includeAuthDrm) {
            val authPayload = ByteArrayOutputStream().apply {
                writeInt32LE(this, 1) // ver
                writeInt32LE(this, 1) // pidContent == 1
                writeInt32LE(this, 1) // numLic == 1
                writeInt32LE(this, 1) // numPids == 1
            }.toByteArray()
            rootChildren.add(106 to buildNiItem(106, authPayload, emptyList()))
        }

        if (compressSubTree) {
            val comp = FastLzCodec.compress(presetItem, level = 1)
            val subPayload = ByteArrayOutputStream().apply {
                writeInt32LE(this, 1) // ver
                write(1) // isCompressed = 1
                writeInt32LE(this, presetItem.size)
                writeInt32LE(this, comp.size)
                write(comp)
            }.toByteArray()
            rootChildren.add(115 to buildNiItem(115, subPayload, emptyList()))
        } else {
            rootChildren.add(109 to presetItem)
        }

        return buildNiItem(chunkTypeId = 1, payload = ByteArray(0), children = rootChildren)
    }

    private fun buildNiContainerWithCorruptSubTree(): ByteArray {
        val corruptFastLz = ByteArray(48) { 0xE7.toByte() } // invalid FastLZ level = 8
        val subPayload = ByteArrayOutputStream().apply {
            writeInt32LE(this, 1) // ver
            write(1) // isCompressed = 1
            writeInt32LE(this, 512)
            writeInt32LE(this, corruptFastLz.size)
            write(corruptFastLz)
        }.toByteArray()
        val subItem = buildNiItem(115, subPayload, emptyList())
        return buildNiItem(chunkTypeId = 1, payload = ByteArray(0), children = listOf(115 to subItem))
    }

    private fun buildNiItem(
        chunkTypeId: Int,
        payload: ByteArray,
        children: List<Pair<Int, ByteArray>>
    ): ByteArray {
        // Terminator chunk (20 bytes): len(8) + domain(4) + id=1(4) + ver=1(4)
        val term = ByteArrayOutputStream().apply {
            writeInt64LE(this, 20L)
            write("NISI".toByteArray(Charsets.US_ASCII))
            writeInt32LE(this, 1) // TERMINATOR
            writeInt32LE(this, 1)
        }.toByteArray()

        val dataChunk = if (chunkTypeId == 1) {
            term
        } else {
            val totalChunkLen = 20L + term.size + payload.size
            ByteArrayOutputStream().apply {
                writeInt64LE(this, totalChunkLen)
                write("NISI".toByteArray(Charsets.US_ASCII))
                writeInt32LE(this, chunkTypeId)
                writeInt32LE(this, 1)
                write(term)
                write(payload)
            }.toByteArray()
        }

        val childBlock = ByteArrayOutputStream().apply {
            writeInt32LE(this, 1) // childListVer
            writeInt32LE(this, children.size)
            for ((idx, pair) in children.withIndex()) {
                writeInt32LE(this, idx)
                write("NISI".toByteArray(Charsets.US_ASCII))
                writeInt32LE(this, pair.first)
                write(pair.second)
            }
        }.toByteArray()

        val totalLen = 36L + dataChunk.size + childBlock.size
        return ByteArrayOutputStream().apply {
            writeInt64LE(this, totalLen)
            writeInt32LE(this, 1) // headerVer
            write("hsin".toByteArray(Charsets.US_ASCII))
            writeInt32LE(this, 1)
            writeInt32LE(this, 0)
            write(ByteArray(16)) // UUID
            write(dataChunk)
            write(childBlock)
        }.toByteArray()
    }

    private fun buildKontakt5Monolith(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        // 288-byte MTD header
        out.write("/\\ NI FC MTD  /\\".toByteArray(Charsets.US_ASCII)) // 16B
        out.write(ByteArray(248)) // 248B
        out.write(ByteArray(8) { 0xF0.toByte() }) // 8B
        writeInt64LE(out, entries.size.toLong()) // offset 272: fileCount
        val totalData = entries.sumOf { it.second.size.toLong() }
        writeInt64LE(out, totalData) // offset 280: totalSize

        // TOC header: 16B + 600B
        out.write("/\\ NI FC TOC  /\\".toByteArray(Charsets.US_ASCII))
        out.write(ByteArray(600))

        // TOC entries (640 bytes each)
        var runningEnd = 0L
        for ((idx, pair) in entries.withIndex()) {
            runningEnd += pair.second.size.toLong()
            writeInt64LE(out, idx.toLong())
            out.write(ByteArray(16))
            val nameBuf = ByteArray(600)
            val utf16 = pair.first.toByteArray(Charsets.UTF_16LE)
            System.arraycopy(utf16, 0, nameBuf, 0, minOf(utf16.size, 598))
            out.write(nameBuf)
            out.write(ByteArray(8))
            writeInt64LE(out, runningEnd)
        }

        // Trailer: 8B + 16B + 16B TOC2 + 592B
        out.write(ByteArray(8) { 0xF1.toByte() })
        out.write(ByteArray(16))
        out.write("/\\ NI FC TOC  /\\".toByteArray(Charsets.US_ASCII))
        out.write(ByteArray(592))

        // Raw file payloads
        for ((_, data) in entries) {
            out.write(data)
        }
        return out.toByteArray()
    }

    private fun buildProgramChunk(
        name: String,
        groups: List<ByteArray>,
        zones: List<ByteArray>
    ): ByteArray {
        val pub = ByteArrayOutputStream().apply {
            writeUtf16WithLen(this, name)
            writeDoubleLE(this, 0.0) // sizeOfAllSamples
            write(0) // midiTranspose
            writeFloatLE(this, 1.0f) // instVol
            writeFloatLE(this, 0.0f) // instPan
            writeFloatLE(this, 1.0f) // instTune
            write(byteArrayOf(0, 127, 0, 127)) // clip vel/key
            writeUInt16LE(this, 0xFFFF) // defaultKs
            write(ByteArray(16)) // dfd/lib/fp/flags
            write(0) // groupSolo
            writeInt32LE(this, 0) // iconId
            writeUtf16WithLen(this, "") // credits
            writeUtf16WithLen(this, "AuraTest") // author
        }.toByteArray()

        val children = ArrayList<ByteArray>()
        if (groups.isNotEmpty()) {
            val gBody = ByteArrayOutputStream().apply {
                writeInt32LE(this, groups.size)
                for (g in groups) write(g)
            }.toByteArray()
            children.add(wrapRawChunk(0x32, gBody)) // CHUNK_GROUP_LIST
        }
        if (zones.isNotEmpty()) {
            val zBody = ByteArrayOutputStream().apply {
                writeInt32LE(this, zones.size)
                for (z in zones) write(z)
            }.toByteArray()
            children.add(wrapRawChunk(0x33, zBody)) // CHUNK_ZONE_LIST
        }

        return wrapStructureChunk(chunkId = 0x28, version = 0xA8, publicData = pub, children = children)
    }

    private fun buildBankChunk(bankName: String, slotBitmask: Long, programs: List<ByteArray>): ByteArray {
        val bankPub = ByteArrayOutputStream().apply {
            writeUtf16WithLen(this, bankName)
        }.toByteArray()

        val slotData = ByteArrayOutputStream().apply {
            writeInt64LE(this, slotBitmask)
            for (prog in programs) {
                // Wrap each program directly inside a PROGRAM_CONTAINER (0x4D)
                val container = wrapStructureChunk(
                    chunkId = 0x4D,
                    version = 1,
                    publicData = ByteArray(0),
                    children = listOf(prog)
                )
                write(container)
            }
        }.toByteArray()
        val slotListChunk = wrapRawChunk(0x41, slotData) // CHUNK_SLOT_LIST
        return wrapStructureChunk(chunkId = 0x2B, version = 1, publicData = bankPub, children = listOf(slotListChunk))
    }

    private fun buildGroupChunk(
        name: String,
        releaseTrigger: Boolean = false,
        extraChildren: List<ByteArray> = emptyList()
    ): ByteArray {
        val pub = ByteArrayOutputStream().apply {
            writeUtf16WithLen(this, name)
            writeFloatLE(this, 1.0f) // vol
            writeFloatLE(this, 0.0f) // pan
            writeFloatLE(this, 1.0f) // tune
            write(1) // keyTracking
            write(0) // reverse
            write(if (releaseTrigger) 1 else 0) // releaseTrigger
            write(0) // relMono
            writeInt32LE(this, 0) // relCounter
            writeUInt16LE(this, 0) // midiChannel
            writeInt32LE(this, -1) // voiceGroupIdx
            writeInt32LE(this, 0) // fxSplit
            write(0) // muted
            write(0) // soloed
        }.toByteArray()
        // Inside GROUP_LIST, each element is a bare PresetStructure (no id/size prefix)
        return buildBareStructure(version = 0x5B, publicData = pub, children = extraChildren)
    }

    private fun buildFixedArrayChunk(chunkId: Int, version: Int, slotCount: Int): ByteArray {
        val body = ByteArrayOutputStream().apply {
            write(0) // zeroCheck
            writeUInt16LE(this, version)
            if (version >= 0x13) {
                writeInt32LE(this, slotCount)
            }
            for (i in 0 until slotCount) {
                write(0) // empty slot
            }
        }.toByteArray()
        return wrapRawChunk(chunkId, body)
    }

    private fun buildZoneEntry(
        groupIndex: Int,
        version: Int,
        sampleStart: Int,
        sampleEndOffset: Int,
        lowKey: Int,
        highKey: Int,
        rootKey: Int,
        filenameId: Int,
        numFrames: Int,
        childChunks: List<ByteArray> = emptyList()
    ): ByteArray {
        val pub = ByteArrayOutputStream().apply {
            writeInt32LE(this, sampleStart)
            writeInt32LE(this, sampleEndOffset)
            writeInt32LE(this, 0) // sampleStartModRange
            writeUInt16LE(this, 0) // lowVel
            writeUInt16LE(this, 127) // highVel
            writeUInt16LE(this, lowKey)
            writeUInt16LE(this, highKey)
            writeUInt16LE(this, 0) // fadeLowVel
            writeUInt16LE(this, 0) // fadeHighVel
            writeUInt16LE(this, 0) // fadeLowKey
            writeUInt16LE(this, 0) // fadeHighKey
            writeUInt16LE(this, rootKey)
            writeFloatLE(this, 1.0f) // zoneVol
            writeFloatLE(this, 0.0f) // zonePan
            writeFloatLE(this, 1.0f) // zoneTune
            if (version >= 0x9A) {
                write(ByteArray(6))
            }
            writeInt32LE(this, filenameId)
            writeInt32LE(this, 16) // resolution
            writeInt32LE(this, 44100) // sampleRate
            write(1) // numChannels
            writeInt32LE(this, numFrames)
        }.toByteArray()

        // Inside ZONE_LIST (hasReference = true): i32 groupIndex + bare PresetStructure
        return ByteArrayOutputStream().apply {
            writeInt32LE(this, groupIndex)
            write(buildBareStructure(version = version, publicData = pub, children = childChunks))
        }.toByteArray()
    }

    private fun buildLoopArrayChunk(mode: Int, start: Int, length: Int, xfade: Int): ByteArray {
        val body = ByteArrayOutputStream().apply {
            writeUInt16LE(this, 0x0001) // bit 0 active
            writeUInt16LE(this, 1) // loopVer
            writeInt32LE(this, mode)
            writeInt32LE(this, start)
            writeInt32LE(this, length)
            writeInt32LE(this, 0) // loopCount
            write(0) // alternating
            writeFloatLE(this, 0f) // loopTuning
            writeInt32LE(this, xfade)
            write(0)
        }.toByteArray()
        return wrapRawChunk(0x39, body) // CHUNK_LOOP_ARRAY
    }

    private fun buildFileListExV2Chunk(samplePaths: List<String>): ByteArray {
        val body = ByteArrayOutputStream().apply {
            writeUInt16LE(this, 2) // version 2
            writeInt32LE(this, 0) // 0 specialFiles
            writeInt32LE(this, samplePaths.size)
            for (path in samplePaths) {
                writeFilePathSegments(this, path)
            }
        }.toByteArray()
        return wrapRawChunk(0x4B, body) // CHUNK_FILENAME_LIST_EX
    }

    private fun buildFileListExV3Chunk(samplePaths: List<String>): ByteArray {
        val body = ByteArrayOutputStream().apply {
            writeUInt16LE(this, 3) // version 3 (Kontakt 7/8)
            writeInt32LE(this, samplePaths.size + 1) // count = entries + 1
            write(ByteArray(8)) // 8B skip
            for (path in samplePaths) {
                writeFilePathSegments(this, path)
                write(ByteArray(32)) // 32B trailing metadata per entry
            }
        }.toByteArray()
        return wrapRawChunk(0x4B, body)
    }

    private fun writeFilePathSegments(out: ByteArrayOutputStream, path: String) {
        val parts = path.split('/').filter { it.isNotEmpty() }
        writeInt32LE(out, parts.size)
        for ((idx, part) in parts.withIndex()) {
            if (idx < parts.lastIndex) {
                out.write(2) // directory segment
                writeUtf16WithLen(out, part)
            } else {
                out.write(4) // sample filename
                writeUtf16WithLen(out, part)
            }
        }
    }

    private fun buildBareStructure(
        version: Int,
        publicData: ByteArray,
        privateData: ByteArray = ByteArray(0),
        children: List<ByteArray> = emptyList()
    ): ByteArray {
        val childConcat = concat(*children.toTypedArray())
        return ByteArrayOutputStream().apply {
            write(1) // isStructured = 1
            writeUInt16LE(this, version)
            writeInt32LE(this, privateData.size)
            write(privateData)
            writeInt32LE(this, publicData.size)
            write(publicData)
            writeInt32LE(this, childConcat.size)
            write(childConcat)
        }.toByteArray()
    }

    private fun wrapStructureChunk(
        chunkId: Int,
        version: Int,
        publicData: ByteArray,
        privateData: ByteArray = ByteArray(0),
        children: List<ByteArray> = emptyList()
    ): ByteArray {
        val body = buildBareStructure(version, publicData, privateData, children)
        return wrapRawChunk(chunkId, body)
    }

    private fun wrapRawChunk(chunkId: Int, body: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            writeUInt16LE(this, chunkId)
            writeInt32LE(this, body.size)
            write(body)
        }.toByteArray()

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (a in arrays) out.write(a)
        return out.toByteArray()
    }

    private fun makeSineBuffer(freqHz: Double, frames: Int, sampleRate: Int = 44100): SampleBuffer {
        val pcm = FloatArray(frames) { i ->
            (sin(2.0 * PI * freqHz * i / sampleRate) * 0.5).toFloat()
        }
        return SampleBuffer(dataL = pcm, dataR = null, sampleRate = sampleRate)
    }

    private fun makeConstantBuffer(value: Float, frames: Int, sampleRate: Int = 44100): SampleBuffer {
        val pcm = FloatArray(frames) { value }
        return SampleBuffer(dataL = pcm, dataR = null, sampleRate = sampleRate)
    }

    private fun computeRms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sum = 0.0
        for (v in samples) sum += v * v
        return sqrt(sum / samples.size).toFloat()
    }

    private fun meanSample(samples: FloatArray, fromFrame: Int = 0): Float {
        val start = fromFrame.coerceAtMost(samples.size)
        if (start >= samples.size) return 0f
        var sum = 0.0
        var count = 0
        for (i in start until samples.size) {
            sum += samples[i]
            count++
        }
        return if (count == 0) 0f else (sum / count).toFloat()
    }

    private fun writeUInt16LE(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeInt32LE(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    private fun writeInt64LE(out: ByteArrayOutputStream, v: Long) {
        for (i in 0 until 8) {
            out.write(((v ushr (i * 8)) and 0xFFL).toInt())
        }
    }

    private fun writeFloatLE(out: ByteArrayOutputStream, v: Float) {
        writeInt32LE(out, java.lang.Float.floatToRawIntBits(v))
    }

    private fun writeDoubleLE(out: ByteArrayOutputStream, v: Double) {
        writeInt64LE(out, java.lang.Double.doubleToRawLongBits(v))
    }

    private fun writeUtf16WithLen(out: ByteArrayOutputStream, s: String) {
        writeInt32LE(out, s.length)
        if (s.isNotEmpty()) {
            out.write(s.toByteArray(Charsets.UTF_16LE))
        }
    }
}
