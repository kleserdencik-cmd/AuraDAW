package com.example.plugins.chords

import com.example.audio.ScaleCatalog
import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraPluginIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AuraChordsTest {

    @Test
    fun `voice leading minimizes total semitone movement across progression`() {
        val cm9 = ChordPadSpec("cm9", "Cm9", 0, listOf(0, 3, 7, 10, 14), qualityTag = "m9")
        val fm9 = ChordPadSpec("fm9", "Fm9", 5, listOf(0, 3, 7, 10, 14), qualityTag = "m9")
        val g7alt = ChordPadSpec("g7alt", "G7alt", 7, listOf(0, 4, 8, 10, 15), qualityTag = "7alt")
        val progression = listOf(cm9, fm9, g7alt, cm9)

        fun runMovement(mode: VoiceLeadingMode): Int {
            var prev: List<Int>? = null
            var total = 0
            for (c in progression) {
                val voiced = VoiceLeadingEngine.voiceChord(c, prev, mode, VoicingStyle.NORMAL, baseOctave = 4)
                if (prev != null) {
                    total += VoiceLeadingEngine.totalVoiceMovement(prev, voiced)
                }
                prev = voiced
            }
            return total
        }

        val offMove = runMovement(VoiceLeadingMode.OFF)
        val smoothMove = runMovement(VoiceLeadingMode.SMOOTH)
        val tightMove = runMovement(VoiceLeadingMode.TIGHT)

        assertTrue("Smooth voice leading ($smoothMove) must beat OFF ($offMove)", smoothMove < offMove)
        assertTrue("Tight voice leading ($tightMove) must beat OFF ($offMove)", tightMove < offMove)
    }

    @Test
    fun `voicing styles apply Drop 2 and Octave Bass accurately`() {
        val close = listOf(60, 64, 67, 71) // Cmaj7: C4, E4, G4, B4

        val drop2 = VoiceLeadingEngine.applyVoicingStyle(close, VoicingStyle.DROP_2, rootPitchClass = 0)
        // 2nd highest note is G4 (67) -> drops to G3 (55)
        assertEquals(listOf(55, 60, 64, 71), drop2)

        val octBass = VoiceLeadingEngine.applyVoicingStyle(close, VoicingStyle.OCTAVE_BASS, rootPitchClass = 0)
        assertTrue("Octave Bass must add a root note below C4", octBass.first() < close.first())
        assertEquals("Added bass note must be pitch class C (0)", 0, octBass.first() % 12)
        assertEquals(close.size + 1, octBass.size)
    }

    @Test
    fun `suggestNextChords returns all three musical groups`() {
        val cm7 = ChordPadSpec("cm7", "Cm7", 0, listOf(0, 3, 7, 10), qualityTag = "m7")
        val scale = ScaleCatalog.findById("natural_minor")
        val groups = VoiceLeadingEngine.suggestNextChords(cm7, keyRoot = 0, scale = scale)

        assertTrue("Diatonic suggestions should not be empty", groups.diatonic.isNotEmpty())
        assertTrue("Noir/Cinema suggestions should not be empty", groups.noirCinema.isNotEmpty())
        assertTrue("Jazz substitutions should not be empty", groups.jazzSubstitutions.isNotEmpty())
    }

    @Test
    fun `arp engine handles tie extension octaves and swing`() {
        val voiced = listOf(60, 64, 67, 71) // C4, E4, G4, B4
        val steps = List(16) { idx ->
            when (idx) {
                0 -> ArpStepSpec(enabled = true, noteSelector = ArpNoteSelector.N1, octaveOffset = 0, tie = false, velocity = 110)
                1 -> ArpStepSpec(enabled = true, noteSelector = ArpNoteSelector.N1, octaveOffset = 0, tie = true, velocity = 100)
                2 -> ArpStepSpec(enabled = true, noteSelector = ArpNoteSelector.N2, octaveOffset = 1, tie = false, velocity = 95)
                3 -> ArpStepSpec(enabled = true, noteSelector = ArpNoteSelector.N3, octaveOffset = -1, tie = false, velocity = 90)
                else -> ArpStepSpec(enabled = false)
            }
        }
        val cfg = AuraChordsTrackConfig(
            arpEnabled = true,
            arpLength = 4,
            arpRate = ArpGridRate.Q_1_4,
            arpSwing = 0.40f,
            arpGate = 0.80f,
            arpSteps = steps
        )

        val notes = AuraArpEngine.generateArpNotesForChord(
            voicedPitches = voiced,
            slotStartBeat = 0.0,
            spanBeats = 4.0,
            config = cfg,
            bpm = 120.0,
            random = kotlin.random.Random(42L)
        )

        // Step 0 + tied Step 1 => 1 extended note; Step 2 => 1 note (+1 oct); Step 3 => 1 note (-1 oct)
        assertEquals(3, notes.size)
        assertEquals(60, notes[0].pitch)
        assertTrue("Tied note duration (${notes[0].durationBeats}) should exceed 1 beat", notes[0].durationBeats > 1.2)
        assertEquals("Octave +1 on N2 (E4=64) must yield E5 (76)", 76, notes[1].pitch)
        assertEquals("Octave -1 on N3 (G4=67) must yield G3 (55)", 55, notes[2].pitch)

        // Verify Swing shifted odd step 3 later than straight grid beat 3.0
        assertTrue("Swing must push odd step startBeat (${notes[2].startBeat}) past 3.0", notes[2].startBeat > 3.05)
    }

    @Test
    fun `bakeProgression and generateBassLine cover all slots and styles`() {
        val bank = AuraChordBankCatalog.findById("rainy_alley_noir")
        val progression = bank.chords.take(4).mapIndexed { idx, chord ->
            ProgressionSlot("s_$idx", chord, lengthBeats = 4.0)
        }
        val cfg = AuraChordsTrackConfig(
            voiceLeading = VoiceLeadingMode.SMOOTH,
            voicing = VoicingStyle.DROP_2,
            arpEnabled = false,
            strumMs = 10f,
            humanize = 0.2f
        )

        val bakedChords = AuraArpEngine.bakeProgression(progression, cfg, bpm = 120.0)
        assertTrue("Baked progression must contain notes for all 4 chords", bakedChords.size >= 16)

        BassLineStyle.entries.forEach { style ->
            val bass = AuraArpEngine.generateBassLine(progression, style)
            assertTrue("Bass style $style must generate notes", bass.isNotEmpty())
            assertTrue("Bass pitches must stay in bass register", bass.all { it.pitch in 28..64 })
        }
    }

    @Test
    fun `midi file parser extracts chords from synthetic SMF file`() {
        val syntheticNotes = listOf(
            // Beat 0: Cm7 (C4, Eb4, G4, Bb4)
            MidiFileParser.ParsedMidiNote(60, 0.0, 2.0, 100),
            MidiFileParser.ParsedMidiNote(63, 0.0, 2.0, 100),
            MidiFileParser.ParsedMidiNote(67, 0.0, 2.0, 100),
            MidiFileParser.ParsedMidiNote(70, 0.0, 2.0, 100),
            // Beat 2: Fm7 (F3, Ab3, C4, Eb4)
            MidiFileParser.ParsedMidiNote(53, 2.0, 2.0, 100),
            MidiFileParser.ParsedMidiNote(56, 2.0, 2.0, 100),
            MidiFileParser.ParsedMidiNote(60, 2.0, 2.0, 100),
            MidiFileParser.ParsedMidiNote(63, 2.0, 2.0, 100),
            // Beat 4: G7 (G3, B3, D4, F4)
            MidiFileParser.ParsedMidiNote(55, 4.0, 2.0, 100),
            MidiFileParser.ParsedMidiNote(59, 4.0, 2.0, 100),
            MidiFileParser.ParsedMidiNote(62, 4.0, 2.0, 100),
            MidiFileParser.ParsedMidiNote(65, 4.0, 2.0, 100)
        )

        val smfBytes = MidiFileParser.buildSimpleMidiBytes(syntheticNotes, tpq = 480)
        val parsed = MidiFileParser.parseBytes(smfBytes, maxPads = 12)

        assertEquals(3, parsed.chords.size)
        assertEquals(0, parsed.chords[0].rootPitchClass) // C
        assertEquals("m7", parsed.chords[0].qualityTag)
        assertEquals(5, parsed.chords[1].rootPitchClass) // F
        assertEquals("m7", parsed.chords[1].qualityTag)
        assertEquals(7, parsed.chords[2].rootPitchClass) // G
        assertEquals("7", parsed.chords[2].qualityTag)
    }

    @Test
    fun `rt midi processor triggers chord and advances arp without errors`() {
        val triggeredOn = mutableListOf<Int>()
        val triggeredOff = mutableListOf<Int>()

        val fakeInst = object : AuraInstrumentInstance {
            override val pluginId: String = AuraPluginIds.AURA_DIVA
            override fun setParameter(paramId: String, value: Float) = Unit
            override fun noteOn(pitch: Int, velocity: Float) { triggeredOn.add(pitch) }
            override fun noteOff(pitch: Int) { triggeredOff.add(pitch) }
            override fun allNotesOff() = Unit
            override fun renderStereo(left: FloatArray, right: FloatArray, frames: Int) = Unit
        }

        val cfg = AuraChordsTrackConfig(
            enabled = true,
            chordTriggerEnabled = true,
            arpEnabled = true,
            arpRate = ArpGridRate.Q_1_8,
            arpLength = 4,
            arpGate = 0.5f
        )
        val compiled = CompiledAuraChordsConfig.compile(cfg.toJson())
        val processor = AuraChordsMidiProcessor()
        processor.updateConfig(compiled, fakeInst)

        processor.onNoteOn(60, 0.9f, fakeInst)
        // Advance 2.0 beats in 0.1-beat blocks (should trigger 4 eighth-note arp steps)
        var b = 0.0
        while (b < 2.0) {
            processor.processBlock(b, b + 0.1, fakeInst)
            b += 0.1
        }
        processor.onNoteOff(60, fakeInst)

        assertTrue("RT Arp processor must trigger multiple notes across 2 beats", triggeredOn.size >= 3)
        assertTrue("RT Arp processor must release notes cleanly", triggeredOff.isNotEmpty())
    }

    @Test
    fun `catalog contains 20 banks and 12 motion presets and config roundtrips JSON`() {
        assertEquals(20, AuraChordBankCatalog.ALL_BANKS.size)
        assertEquals(12, AuraArpMotionCatalog.ALL_MOTIONS.size)
        assertTrue(AuraChordBankCatalog.ALL_BANKS.all { it.chords.size in 8..12 })

        val original = AuraChordsTrackConfig(
            enabled = true,
            chordTriggerEnabled = true,
            arpEnabled = true,
            latchEnabled = true,
            bankId = "blade_runner_pads",
            transposeRoot = 5,
            voiceLeading = VoiceLeadingMode.TIGHT,
            voicing = VoicingStyle.DROP_3,
            strumMs = 22f,
            humanize = 0.45f,
            arpLength = 12,
            arpRate = ArpGridRate.Q_1_8T,
            arpSwing = 0.35f,
            arpGate = 0.65f,
            progression = listOf(
                ProgressionSlot("p1", AuraChordBankCatalog.ALL_BANKS.first().chords.first(), 8.0)
            )
        )
        val decoded = AuraChordsTrackConfig.fromJson(original.toJson())
        assertEquals(original.enabled, decoded.enabled)
        assertEquals(original.chordTriggerEnabled, decoded.chordTriggerEnabled)
        assertEquals(original.arpEnabled, decoded.arpEnabled)
        assertEquals(original.bankId, decoded.bankId)
        assertEquals(original.transposeRoot, decoded.transposeRoot)
        assertEquals(original.voiceLeading, decoded.voiceLeading)
        assertEquals(original.voicing, decoded.voicing)
        assertEquals(original.arpLength, decoded.arpLength)
        assertEquals(original.arpRate, decoded.arpRate)
        assertEquals(1, decoded.progression.size)
        assertEquals(8.0, decoded.progression.first().lengthBeats, 0.001)
    }
}
