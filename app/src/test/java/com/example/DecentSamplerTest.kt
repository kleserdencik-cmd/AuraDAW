package com.example

import com.example.plugins.sampler.AuraSamplerInstance
import com.example.plugins.sampler.DecentBinding
import com.example.plugins.sampler.DecentBindingRouter
import com.example.plugins.sampler.DecentControlKind
import com.example.plugins.sampler.DecentSamplerLoader
import com.example.plugins.sampler.DecentTranslationMode
import com.example.plugins.sampler.DecentUiRegistry
import com.example.plugins.sampler.DecentValueParsers
import com.example.plugins.sampler.ModDestination
import com.example.plugins.sampler.MultisampleLoader
import com.example.plugins.sampler.MultisampleSaver
import com.example.plugins.sampler.SamplerDfdDiskCache
import com.example.plugins.sampler.SamplerFormatRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class DecentSamplerTest {

    @Test
    fun parsersAndXmlSanitizerMatchSpec() {
        // Middle C = C3 = 60 per DECENT_SPEC.md
        assertEquals(60, DecentValueParsers.parseNote("C3"))
        assertEquals(60, DecentValueParsers.parseNote("060"))
        assertEquals(78, DecentValueParsers.parseNote("F#4"))
        assertEquals(58, DecentValueParsers.parseNote("Bb2"))
        assertEquals(71, DecentValueParsers.parseNote("H3"))
        assertEquals(0, DecentValueParsers.parseNote("C-2"))
        assertEquals(127, DecentValueParsers.parseNote("G8"))
        assertEquals(-1, DecentValueParsers.parseNote("not_a_note"))

        // Volumes (linear, dB, empty)
        assertEquals(0f, DecentValueParsers.parseVolumeDb(""), 0.01f)
        assertEquals(-6f, DecentValueParsers.parseVolumeDb("-6dB"), 0.01f)
        assertEquals(2.5f, DecentValueParsers.parseVolumeDb("+2.5 dB"), 0.01f)
        assertEquals(-6.02f, DecentValueParsers.parseVolumeDb("0.5"), 0.1f)
        assertEquals(0.501f, DecentValueParsers.parseVolumeLinear("-6dB"), 0.01f)
        assertEquals(0.8f, DecentValueParsers.parseVolumeLinear("0.8"), 0.001f)

        // Colors (AARRGGBB and RRGGBB)
        assertEquals(0xFF112233L, DecentValueParsers.parseColorArgb("112233"))
        assertEquals(0x80AABBCCL, DecentValueParsers.parseColorArgb("80AABBCC"))
        assertEquals(0xFF00FF88L, DecentValueParsers.parseColorArgb("#00FF88"))

        // Binding translations: linear, reversed, table, fixed_value
        val linBinding = DecentBinding(
            translation = DecentTranslationMode.LINEAR,
            inputMin = 0f,
            inputMax = 1f,
            outputMin = 200f,
            outputMax = 10000f
        )
        assertEquals(5100f, DecentValueParsers.translateBinding(0.5f, 0f, 1f, linBinding).numeric, 1f)

        val revBinding = linBinding.copy(reversed = true)
        assertEquals(200f, DecentValueParsers.translateBinding(1f, 0f, 1f, revBinding).numeric, 1f)

        val tblBinding = DecentBinding(
            translation = DecentTranslationMode.TABLE,
            tablePoints = DecentValueParsers.parseTranslationTable("0,100;0.5,1000;1,10000")
        )
        assertEquals(550f, DecentValueParsers.translateBinding(0.25f, 0f, 1f, tblBinding).numeric, 1f)

        val fixBinding = DecentBinding(
            translation = DecentTranslationMode.FIXED_VALUE,
            fixedValue = "false"
        )
        assertEquals("false", DecentValueParsers.translateBinding(1f, 0f, 1f, fixBinding).text)

        // XML sanitizer: strip BOM, leading comment before <?xml, duplicate attributes keeping FIRST
        val dirtyXml = "\uFEFF<!-- Pianobook junk -->\n<?xml version=\"1.0\"?>\n" +
            "<DecentSampler><groups><group name=\"First\" name=\"Duplicate\" volume=\"-3dB\" volume=\"-20dB\"/></groups></DecentSampler>"
        val cleaned = DecentSamplerLoader.sanitizeDecentXml(dirtyXml)
        assertTrue(cleaned.startsWith("<?xml"))
        assertTrue(cleaned.contains("name=\"First\""))
        assertFalse(cleaned.contains("Duplicate"))
        assertTrue(cleaned.contains("volume=\"-3dB\""))
        assertFalse(cleaned.contains("-20dB"))
    }

    @Test
    fun dslibraryMultiPresetZeroUnpackDfdAiffAndRealTimeBindings() {
        val tmpDir = Files.createTempDirectory("ds_lib_test").toFile()
        try {
            val dsLibFile = File(tmpDir, "PianobookPack.dslibrary")

            // Long WAV (24,000 frames > preload 4096) stored UNCOMPRESSED for direct zero-unpack DFD
            val longWavBytes = generateSineWavBytes(sampleRate = 44100, frames = 24000, freqHz = 261.63f, amp = 0.7f)
            // Short AIFF (2,200 frames) for big-endian PCM AIFF decoder test
            val shortAiffBytes = generateSineAiffBytes(sampleRate = 44100, frames = 2200, freqHz = 523.25f, amp = 0.65f)

            val preset1Xml = """
                |${'\uFEFF'}<!-- Preamble comment -->
                |<?xml version="1.0" encoding="UTF-8"?>
                |<DecentSampler minVersion="1.0.0">
                |  <ui width="812" height="375" bgColor="FF121824">
                |    <tab name="Main">
                |      <labeled-knob x="40" y="40" width="80" height="80" label="Close Mic" parameterName="CLOSE_MIC" minValue="0" maxValue="1" value="0.9">
                |        <binding type="amp" level="group" position="0" parameter="AMP_VOLUME" translation="linear" translationOutputMin="0" translationOutputMax="1"/>
                |      </labeled-knob>
                |      <labeled-knob x="140" y="40" width="80" height="80" label="Tone" parameterName="TONE" minValue="0" maxValue="1" value="1.0">
                |        <binding type="effect" level="instrument" position="0" parameter="FX_FILTER_FREQUENCY" translation="linear" translationOutputMin="300" translationOutputMax="18000"/>
                |      </labeled-knob>
                |      <labeled-knob x="240" y="40" width="80" height="80" label="Reverb" parameterName="REVERB" minValue="0" maxValue="1" value="0.0">
                |        <binding type="effect" level="instrument" position="1" parameter="FX_REVERB_WET_LEVEL" translation="linear" translationOutputMin="0" translationOutputMax="0.8"/>
                |      </labeled-knob>
                |      <button x="340" y="50" width="90" height="36" value="0">
                |        <state name="Close Only">
                |          <binding type="general" level="group" position="0" parameter="ENABLED" translation="fixed_value" translationValue="true"/>
                |          <binding type="general" level="group" position="1" parameter="ENABLED" translation="fixed_value" translationValue="false"/>
                |        </state>
                |        <state name="Air Layer">
                |          <binding type="general" level="group" position="0" parameter="ENABLED" translation="fixed_value" translationValue="false"/>
                |          <binding type="general" level="group" position="1" parameter="ENABLED" translation="fixed_value" translationValue="true"/>
                |        </state>
                |      </button>
                |      <menu x="450" y="50" width="120" height="34" value="1">
                |        <option name="Layer A">
                |          <binding type="general" level="tag" identifier="close" parameter="ENABLED" translation="fixed_value" translationValue="true"/>
                |        </option>
                |        <option name="Mute A">
                |          <binding type="general" level="tag" identifier="close" parameter="ENABLED" translation="fixed_value" translationValue="false"/>
                |        </option>
                |      </menu>
                |    </tab>
                |    <keyboard>
                |      <color loNote="C3" hiNote="C5" color="FF38BDF8"/>
                |    </keyboard>
                |  </ui>
                |  <tags>
                |    <tag name="close" polyphony="8" volume="0dB"/>
                |    <tag name="air" polyphony="8"/>
                |  </tags>
                |  <effects>
                |    <effect type="lowpass" frequency="18000" resonance="0.7"/>
                |    <effect type="reverb" wetLevel="0.0" roomSize="0.7" damping="0.4"/>
                |    <effect type="phaser" mix="0.5"/>
                |  </effects>
                |  <groups attack="0.005" decay="0.3" sustain="1.0" release="0.15" ampVelTrack="0.8">
                |    <group name="Close" name="IgnoredDup" tags="close" seqMode="round_robin" volume="0dB">
                |      <sample path="Samples\Close_C3_RR1.WAV" loNote="C2" hiNote="C5" rootNote="C3" seqPosition="1" loopEnabled="true" loopStart="1000" loopEnd="20000"/>
                |      <sample path="Samples\Close_C3_RR1.WAV" loNote="C2" hiNote="C5" rootNote="C3" seqPosition="2"/>
                |    </group>
                |    <group name="Air" tags="air" silencedByTags="close" silencingMode="fast" enabled="false">
                |      <sample path="Samples/Air_C4.aiff" loNote="C2" hiNote="C5" rootNote="C4"/>
                |    </group>
                |  </groups>
                |  <midi>
                |    <cc number="1">
                |      <binding type="effect" level="instrument" position="0" parameter="FX_FILTER_FREQUENCY" translation="linear" translationOutputMin="400" translationOutputMax="16000"/>
                |    </cc>
                |  </midi>
                |  <modulators>
                |    <lfo frequency="5.2" modAmount="0.5">
                |      <binding type="general" level="instrument" parameter="GLOBAL_TUNING" translation="linear" translationOutputMin="-0.5" translationOutputMax="0.5"/>
                |    </lfo>
                |  </modulators>
                |</DecentSampler>
            """.trimMargin()

            val preset2Xml = """
                |<?xml version="1.0" encoding="UTF-8"?>
                |<DecentSampler>
                |  <groups>
                |    <group name="Pad">
                |      <sample path="Samples/Air_C4.aiff" loNote="36" hiNote="84" rootNote="60"/>
                |    </group>
                |  </groups>
                |</DecentSampler>
            """.trimMargin()

            ZipOutputStream(FileOutputStream(dsLibFile)).use { zos ->
                writeDeflatedEntry(zos, "01_FeltPiano.dspreset", preset1Xml.toByteArray(Charsets.UTF_8))
                writeDeflatedEntry(zos, "02_WarmPad.dspreset", preset2Xml.toByteArray(Charsets.UTF_8))
                writeStoredEntry(zos, "Samples/close_c3_rr1.wav", longWavBytes)
                writeDeflatedEntry(zos, "Samples/Air_C4.aiff", shortAiffBytes)
            }

            // 1. Registry detection & multi-preset listing
            val loader = SamplerFormatRegistry.findLoader(dsLibFile)
            assertNotNull("SamplerFormatRegistry must recognize .dslibrary", loader)
            val presets = loader!!.listPresets(dsLibFile)
            assertEquals(2, presets.size)
            assertEquals("01_FeltPiano", presets[0].name)
            assertEquals("02_WarmPad", presets[1].name)

            // 2. Load preset 0 with small preload (4096 frames) to exercise direct zero-unpack DFD
            val inst = DecentSamplerLoader.loadInstrument(dsLibFile, bank = 0, preset = 0, preloadFrames = 4096)
            assertNotNull("Loaded Decent Sampler instrument must not be null", inst)
            inst!!
            assertEquals("DS", inst.formatTag)
            assertEquals(2, inst.groupCount)
            assertEquals(3, inst.zoneCount)
            assertTrue("Long STORED WAV must stream via DFD", inst.hasDfdStreams)

            // Verify zero-unpack DFD directly references the .dslibrary ZIP file!
            val closeRegion = inst.regions.first { it.groupIndex == 0 }
            assertNotNull(closeRegion.buffer.dfdSource)
            assertEquals(dsLibFile.absolutePath, closeRegion.buffer.dfdSource!!.sourceFile.absolutePath)
            assertEquals(24000, closeRegion.buffer.frameCount)
            assertEquals(2, closeRegion.seqLength)

            // Verify AIFF region decoded cleanly
            val airRegion = inst.regions.first { it.groupIndex == 1 }
            assertEquals(2200, airRegion.buffer.frameCount)
            assertEquals(44100, airRegion.buffer.sampleRate)
            assertTrue("silencedByTags should map to non-zero offByGroup", airRegion.offByGroup > 0)
            assertEquals(closeRegion.groupId, airRegion.offByGroup)

            // Verify MIDI CC1 route & LFO modulator parsed
            assertTrue(closeRegion.modRoutes.any { it.destination == ModDestination.FILTER_CUTOFF_CENTS })
            assertTrue(closeRegion.vibLfo.isActive)

            // Verify UI bundle & keyboard colors registered in DecentUiRegistry
            val bundle = DecentUiRegistry.get(dsLibFile.absolutePath, 0, 0)
            assertNotNull(bundle)
            bundle!!
            assertTrue(bundle.ui.hasVisibleUi)
            assertEquals(1, bundle.ui.keyboardColors.size)
            assertEquals(60, bundle.ui.keyboardColors[0].loNote)
            assertEquals(84, bundle.ui.keyboardColors[0].hiNote)

            // Verify initial control values applied on load (Close Mic = 0.9, Group 0 enabled, Group 1 disabled)
            val state = inst.decentRuntimeState!!
            assertTrue(state.groupEnabled[0])
            assertFalse(state.groupEnabled[1])
            assertEquals(0.9f, state.groupVolumeScale[0], 0.02f)

            // 3. Real-time audio rendering & lock-free UI control interaction
            val engine = AuraSamplerInstance(44100f)
            engine.setInstrumentDirect(inst)

            engine.noteOn(60, 0.9f)
            val rmsInitial = renderRms(engine, 1024)
            assertTrue("Initial note must produce audible RMS, got $rmsInitial", rmsInitial > 0.02f)
            engine.allNotesOff()
            renderRms(engine, 512)

            // Move Close Mic knob to 0.0 -> silence on group 0!
            val closeKnob = bundle.ui.allControls.first { it.label == "Close Mic" }
            DecentBindingRouter.applyControlValue(closeKnob, 0f, bundle.runtimeInfo, state)
            assertEquals(0f, state.groupVolumeScale[0], 0.001f)
            engine.noteOn(60, 0.9f)
            val rmsMuted = renderRms(engine, 1024)
            assertTrue("Close Mic at 0.0 should silence group 0, got $rmsMuted", rmsMuted < 0.001f)
            engine.allNotesOff()
            renderRms(engine, 512)

            // Click Articulation button -> state 1 enables Air Layer (AIFF group 1) & disables Close!
            val artBtn = bundle.ui.allControls.first { it.kind == DecentControlKind.BUTTON }
            DecentBindingRouter.applyControlValue(artBtn, 1f, bundle.runtimeInfo, state)
            assertFalse(state.groupEnabled[0])
            assertTrue(state.groupEnabled[1])
            engine.noteOn(72, 0.9f)
            val rmsAir = renderRms(engine, 1024)
            assertTrue("Enabling Air Layer via button must produce audible AIFF output, got $rmsAir", rmsAir > 0.02f)

            // Turn up Reverb wet knob -> inline FX reverb tail stays audible after noteOff
            val revKnob = bundle.ui.allControls.first { it.label == "Reverb" }
            DecentBindingRouter.applyControlValue(revKnob, 1f, bundle.runtimeInfo, state)
            assertTrue(state.reverbWetLevel > 0.5f)
            renderRms(engine, 2048)
            engine.noteOff(72)
            // After voice release finishes, reverb tail should still be non-zero
            renderRms(engine, 4096)
            val tailRms = renderRms(engine, 2048)
            assertTrue("Reverb wet knob should create audible tail, got $tailRms", tailRms > 0.0005f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun dspresetFolderLoadsCaseInsensitiveAndExportsToMultisample() {
        val tmpDir = Files.createTempDirectory("ds_folder_test").toFile()
        try {
            val samplesDir = File(tmpDir, "samples").apply { mkdirs() }
            val wavFile = File(samplesDir, "piano_c3.wav")
            wavFile.writeBytes(generateSineWavBytes(44100, 3000, 261.63f, 0.6f))

            val presetFile = File(tmpDir, "SoloPiano.dspreset")
            presetFile.writeText(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <DecentSampler>
                  <groups>
                    <group name="Main" volume="-3dB" pan="20">
                      <sample path="Samples\PIANO_C3.WAV" loNote="C2" hiNote="C5" rootNote="C3"/>
                    </group>
                  </groups>
                </DecentSampler>
                """.trimIndent(),
                Charsets.UTF_8
            )

            // Load from folder (simulates .dsbundle / imported folder)
            val dsInst = DecentSamplerLoader.loadInstrument(tmpDir, bank = 0, preset = 0)
            assertNotNull(dsInst)
            dsInst!!
            assertEquals("SoloPiano", dsInst.presetName)
            assertEquals(1, dsInst.zoneCount)
            assertEquals(48, dsInst.regions[0].loKey)
            assertEquals(84, dsInst.regions[0].hiKey)
            assertEquals(60, dsInst.regions[0].rootKey)
            assertEquals(0.2f, dsInst.regions[0].pan, 0.01f)

            // Export loaded Decent Sampler instrument via MultisampleSaver -> reload via MultisampleLoader
            val msFile = File(tmpDir, "ExportedFromDecent.multisample")
            val saveRes = MultisampleSaver.saveToFile(dsInst, msFile)
            assertTrue("MultisampleSaver must succeed on Decent Sampler instrument", saveRes.isSuccess)

            val reloaded = MultisampleLoader.loadInstrument(msFile)
            assertNotNull("Reloaded .multisample must not be null", reloaded)
            reloaded!!
            assertEquals(1, reloaded.zoneCount)
            assertEquals(48, reloaded.regions[0].loKey)
            assertEquals(84, reloaded.regions[0].hiKey)
            assertEquals(60, reloaded.regions[0].rootKey)

            val engine = AuraSamplerInstance(44100f)
            engine.setInstrumentDirect(reloaded)
            engine.noteOn(60, 0.85f)
            val rms = renderRms(engine, 1024)
            assertTrue("Reloaded .multisample must play audibly, got $rms", rms > 0.01f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    // =========================================================================
    // TEST AUDIO & ZIP HELPERS
    // =========================================================================

    private fun renderRms(engine: AuraSamplerInstance, totalFrames: Int): Float {
        val left = FloatArray(totalFrames)
        val right = FloatArray(totalFrames)
        engine.renderStereo(left, right, totalFrames)
        var sumSq = 0.0
        for (i in 0 until totalFrames) {
            val m = 0.5 * (left[i] + right[i])
            sumSq += m * m
        }
        return sqrt(sumSq / totalFrames.coerceAtLeast(1)).toFloat()
    }

    private fun generateSineWavBytes(sampleRate: Int, frames: Int, freqHz: Float, amp: Float): ByteArray {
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
            val s = (sin(2.0 * PI * freqHz * i / sampleRate) * amp * 32767.0).toInt().coerceIn(-32767, 32767)
            bb.putShort(s.toShort())
        }
        return bb.array()
    }

    private fun generateSineAiffBytes(sampleRate: Int, frames: Int, freqHz: Float, amp: Float): ByteArray {
        val baos = ByteArrayOutputStream()
        val ssndPayload = ByteBuffer.allocate(8 + frames * 2).order(ByteOrder.BIG_ENDIAN)
        ssndPayload.putInt(0) // offset
        ssndPayload.putInt(0) // blockSize
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * freqHz * i / sampleRate) * amp * 32767.0).toInt().coerceIn(-32767, 32767)
            ssndPayload.putShort(s.toShort())
        }
        val ssndBytes = ssndPayload.array()

        // 18-byte COMM chunk (mono, 16-bit, 44100 Hz IEEE-754 80-bit extended: 0x400E AC44 0000 0000 0000)
        val commBytes = ByteBuffer.allocate(18).order(ByteOrder.BIG_ENDIAN).apply {
            putShort(1) // numChannels
            putInt(frames) // numSampleFrames
            putShort(16) // sampleSize
            // 44100.0 in 80-bit IEEE extended float
            put(0x40.toByte())
            put(0x0E.toByte())
            put(0xAC.toByte())
            put(0x44.toByte())
            put(0x00.toByte())
            put(0x00.toByte())
            put(0x00.toByte())
            put(0x00.toByte())
            put(0x00.toByte())
            put(0x00.toByte())
        }.array()

        val formSize = 4 + (8 + commBytes.size) + (8 + ssndBytes.size)
        val hdr = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        hdr.put("FORM".toByteArray(Charsets.US_ASCII))
        hdr.putInt(formSize)
        hdr.put("AIFF".toByteArray(Charsets.US_ASCII))
        baos.write(hdr.array())

        baos.write("COMM".toByteArray(Charsets.US_ASCII))
        baos.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(commBytes.size).array())
        baos.write(commBytes)

        baos.write("SSND".toByteArray(Charsets.US_ASCII))
        baos.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(ssndBytes.size).array())
        baos.write(ssndBytes)
        return baos.toByteArray()
    }

    private fun writeStoredEntry(zos: ZipOutputStream, name: String, data: ByteArray) {
        val crc = CRC32().apply { update(data) }.value
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = data.size.toLong()
            this.crc = crc
        }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    private fun writeDeflatedEntry(zos: ZipOutputStream, name: String, data: ByteArray) {
        val entry = ZipEntry(name).apply { method = ZipEntry.DEFLATED }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }
}
