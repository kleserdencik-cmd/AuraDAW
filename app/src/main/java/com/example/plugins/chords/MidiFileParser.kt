package com.example.plugins.chords

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.math.abs

/**
 * Pure Kotlin Standard MIDI File (SMF Type 0 & Type 1) parser for importing `.mid` files
 * directly into AuraChords chord pads (Cthulhu / Ripchord style).
 */
object MidiFileParser {

    data class ParsedMidiNote(
        val pitch: Int,
        val startBeat: Double,
        val durationBeats: Double,
        val velocity: Int
    )

    data class MidiImportResult(
        val ticksPerQuarterNote: Int,
        val notes: List<ParsedMidiNote>,
        val chords: List<ChordPadSpec>
    )

    fun parse(input: InputStream, maxPads: Int = 12): MidiImportResult {
        val bytes = input.readBytes()
        return parseBytes(bytes, maxPads)
    }

    fun parseBytes(data: ByteArray, maxPads: Int = 12): MidiImportResult {
        if (data.size < 14) {
            return MidiImportResult(480, emptyList(), emptyList())
        }
        val reader = ByteReader(data)

        // Verify MThd header
        if (reader.readAscii(4) != "MThd") {
            return MidiImportResult(480, emptyList(), emptyList())
        }
        val headerLen = reader.readInt32()
        if (headerLen < 6) return MidiImportResult(480, emptyList(), emptyList())

        /* val format = */ reader.readUint16()
        val trackCount = reader.readUint16().coerceIn(0, 64)
        val division = reader.readUint16()
        val tpq = if ((division and 0x8000) == 0) division.coerceAtLeast(1) else 480

        if (headerLen > 6) {
            reader.skip(headerLen - 6)
        }

        val allNotes = mutableListOf<ParsedMidiNote>()

        for (t in 0 until trackCount) {
            if (reader.remaining < 8) break
            val chunkId = reader.readAscii(4)
            val chunkLen = reader.readInt32().coerceAtLeast(0)
            val chunkEnd = (reader.pos + chunkLen).coerceAtMost(data.size)
            if (chunkId == "MTrk") {
                parseTrackChunk(reader, chunkEnd, tpq, allNotes)
            }
            reader.pos = chunkEnd
        }

        val sortedNotes = allNotes.sortedWith(compareBy<ParsedMidiNote> { it.startBeat }.thenBy { it.pitch })
        val chords = extractChordsFromNotes(sortedNotes, maxPads)
        return MidiImportResult(tpq, sortedNotes, chords)
    }

    private fun parseTrackChunk(
        reader: ByteReader,
        chunkEnd: Int,
        tpq: Int,
        outNotes: MutableList<ParsedMidiNote>
    ) {
        var tick = 0L
        var runningStatus = 0
        // (channel, pitch) -> (startTick, velocity)
        val activeNotes = HashMap<Int, Pair<Long, Int>>()

        while (reader.pos < chunkEnd) {
            val delta = reader.readVlq(chunkEnd)
            tick += delta
            if (reader.pos >= chunkEnd) break

            val peek = reader.peekByte()
            val status: Int
            if ((peek and 0x80) != 0) {
                status = reader.readByte()
                if (status < 0xF0) runningStatus = status
            } else {
                status = runningStatus
            }

            if (status == 0xFF) {
                // Meta event
                if (reader.pos >= chunkEnd) break
                val metaType = reader.readByte()
                val len = reader.readVlq(chunkEnd).toInt().coerceAtLeast(0)
                reader.skip(len.coerceAtMost(chunkEnd - reader.pos))
                if (metaType == 0x2F) break // End of track
            } else if (status == 0xF0 || status == 0xF7) {
                // SysEx
                val len = reader.readVlq(chunkEnd).toInt().coerceAtLeast(0)
                reader.skip(len.coerceAtMost(chunkEnd - reader.pos))
            } else {
                val cmd = status and 0xF0
                val ch = status and 0x0F
                when (cmd) {
                    0x90 -> { // Note On (vel == 0 means Note Off)
                        if (reader.pos + 2 > chunkEnd) break
                        val pitch = reader.readByte() and 0x7F
                        val vel = reader.readByte() and 0x7F
                        val key = (ch shl 8) or pitch
                        if (vel > 0) {
                            activeNotes[key] = tick to vel
                        } else {
                            val start = activeNotes.remove(key)
                            if (start != null) {
                                val durBeats = ((tick - start.first).toDouble() / tpq).coerceAtLeast(0.0625)
                                outNotes.add(
                                    ParsedMidiNote(
                                        pitch = pitch,
                                        startBeat = start.first.toDouble() / tpq,
                                        durationBeats = durBeats,
                                        velocity = start.second
                                    )
                                )
                            }
                        }
                    }
                    0x80 -> { // Note Off
                        if (reader.pos + 2 > chunkEnd) break
                        val pitch = reader.readByte() and 0x7F
                        reader.readByte() // release velocity
                        val key = (ch shl 8) or pitch
                        val start = activeNotes.remove(key)
                        if (start != null) {
                            val durBeats = ((tick - start.first).toDouble() / tpq).coerceAtLeast(0.0625)
                            outNotes.add(
                                ParsedMidiNote(
                                    pitch = pitch,
                                    startBeat = start.first.toDouble() / tpq,
                                    durationBeats = durBeats,
                                    velocity = start.second
                                )
                            )
                        }
                    }
                    0xA0, 0xB0, 0xE0 -> reader.skip(2.coerceAtMost(chunkEnd - reader.pos))
                    0xC0, 0xD0 -> reader.skip(1.coerceAtMost(chunkEnd - reader.pos))
                    else -> break
                }
            }
        }
    }

    /**
     * Groups simultaneous/strummed MIDI notes (within 0.14 beats) into unique chords
     * and names each chord cleanly for AuraChords pads.
     */
    fun extractChordsFromNotes(notes: List<ParsedMidiNote>, maxPads: Int = 12): List<ChordPadSpec> {
        if (notes.isEmpty()) return emptyList()
        val sorted = notes.sortedBy { it.startBeat }

        val clusters = mutableListOf<MutableList<ParsedMidiNote>>()
        for (n in sorted) {
            val last = clusters.lastOrNull()
            if (last != null && abs(n.startBeat - last.first().startBeat) <= 0.14) {
                last.add(n)
            } else {
                clusters.add(mutableListOf(n))
            }
        }

        val seenSignatures = LinkedHashSet<String>()
        val result = mutableListOf<ChordPadSpec>()

        for (cluster in clusters) {
            val pitches = cluster.map { it.pitch }.distinct().sorted()
            if (pitches.size < 2) continue
            val pitchClasses = pitches.map { it % 12 }.distinct().sorted()
            if (pitchClasses.size < 2) continue

            val sig = pitchClasses.joinToString(",")
            if (!seenSignatures.add(sig)) continue

            val lowest = pitches.first()
            val lowestPc = lowest % 12
            val (rootPc, quality, intervals) = recognizeChord(pitches, lowestPc)
            val bassPc = if (lowestPc != rootPc) lowestPc else null

            result.add(
                ChordPadSpec(
                    id = "mid_${result.size}",
                    label = ChordPadSpec.buildChordSymbol(rootPc, quality, bassPc),
                    rootPitchClass = rootPc,
                    intervals = intervals,
                    bassPitchClass = bassPc,
                    qualityTag = quality
                )
            )
            if (result.size >= maxPads) break
        }
        return result
    }

    private fun recognizeChord(pitches: List<Int>, bassPc: Int): Triple<Int, String, List<Int>> {
        val pcs = pitches.map { it % 12 }.distinct()
        val templates = listOf(
            "maj9" to setOf(0, 4, 7, 11, 2),
            "m9" to setOf(0, 3, 7, 10, 2),
            "9" to setOf(0, 4, 7, 10, 2),
            "maj7#11" to setOf(0, 4, 7, 11, 6),
            "maj7" to setOf(0, 4, 7, 11),
            "m7" to setOf(0, 3, 7, 10),
            "7" to setOf(0, 4, 7, 10),
            "m7b5" to setOf(0, 3, 6, 10),
            "dim7" to setOf(0, 3, 6, 9),
            "m(maj7)" to setOf(0, 3, 7, 11),
            "add9" to setOf(0, 4, 7, 2),
            "m(add9)" to setOf(0, 3, 7, 2),
            "sus4" to setOf(0, 5, 7),
            "sus2" to setOf(0, 2, 7),
            "aug" to setOf(0, 4, 8),
            "dim" to setOf(0, 3, 6),
            "" to setOf(0, 4, 7),
            "m" to setOf(0, 3, 7)
        )

        var bestRoot = bassPc
        var bestQuality = ""
        var bestScore = -1

        for (candidateRoot in pcs) {
            val relSet = pcs.map { ((it - candidateRoot) + 12) % 12 }.toSet()
            for ((q, tpl) in templates) {
                val overlap = relSet.intersect(tpl).size
                val extra = relSet.size - overlap
                val missing = tpl.size - overlap
                var score = overlap * 10 - extra * 4 - missing * 6
                if (candidateRoot == bassPc) score += 3 // prefer root in bass on ties
                if (score > bestScore) {
                    bestScore = score
                    bestRoot = candidateRoot
                    bestQuality = q
                }
            }
        }

        // Preserve exact voicing intervals relative to the lowest occurrence of root
        val baseMidi = pitches.firstOrNull { it % 12 == bestRoot } ?: pitches.first()
        val intervals = pitches.map { p ->
            var iv = p - baseMidi
            while (iv < 0) iv += 12
            iv
        }.distinct().sorted().ifEmpty { listOf(0, 4, 7) }

        return Triple(bestRoot, bestQuality, intervals)
    }

    /**
     * Helper for building a minimal valid SMF Type 0 byte array (useful in tests & export).
     */
    fun buildSimpleMidiBytes(notes: List<ParsedMidiNote>, tpq: Int = 480): ByteArray {
        data class RawEvent(val tick: Long, val status: Int, val d1: Int, val d2: Int)
        val events = mutableListOf<RawEvent>()
        for (n in notes) {
            val onTick = (n.startBeat * tpq).toLong().coerceAtLeast(0L)
            val offTick = ((n.startBeat + n.durationBeats) * tpq).toLong().coerceAtLeast(onTick + 1L)
            events.add(RawEvent(onTick, 0x90, n.pitch.coerceIn(0, 127), n.velocity.coerceIn(1, 127)))
            events.add(RawEvent(offTick, 0x80, n.pitch.coerceIn(0, 127), 0))
        }
        events.sortWith(compareBy<RawEvent> { it.tick }.thenBy { if (it.status == 0x80) 0 else 1 })

        val trackBytes = java.io.ByteArrayOutputStream()
        var lastTick = 0L
        for (ev in events) {
            writeVlq(trackBytes, (ev.tick - lastTick).coerceAtLeast(0L))
            lastTick = ev.tick
            trackBytes.write(ev.status)
            trackBytes.write(ev.d1)
            trackBytes.write(ev.d2)
        }
        // End of track
        trackBytes.write(0x00)
        trackBytes.write(0xFF)
        trackBytes.write(0x2F)
        trackBytes.write(0x00)

        val trk = trackBytes.toByteArray()
        val out = java.io.ByteArrayOutputStream()
        out.write("MThd".toByteArray(Charsets.US_ASCII))
        writeInt32(out, 6)
        writeUint16(out, 0) // Type 0
        writeUint16(out, 1) // 1 track
        writeUint16(out, tpq)
        out.write("MTrk".toByteArray(Charsets.US_ASCII))
        writeInt32(out, trk.size)
        out.write(trk)
        return out.toByteArray()
    }

    private fun writeInt32(out: java.io.ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeUint16(out: java.io.ByteArrayOutputStream, v: Int) {
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeVlq(out: java.io.ByteArrayOutputStream, value: Long) {
        var v = value.coerceAtLeast(0L)
        val buf = IntArray(5)
        var count = 0
        buf[count++] = (v and 0x7F).toInt()
        v = v ushr 7
        while (v > 0L) {
            buf[count++] = ((v and 0x7F).toInt() or 0x80)
            v = v ushr 7
        }
        for (i in count - 1 downTo 0) {
            out.write(buf[i])
        }
    }

    private class ByteReader(private val data: ByteArray) {
        var pos = 0
        val remaining: Int get() = (data.size - pos).coerceAtLeast(0)

        fun peekByte(): Int = if (pos < data.size) data[pos].toInt() and 0xFF else 0
        fun readByte(): Int = if (pos < data.size) data[pos++].toInt() and 0xFF else 0

        fun readAscii(len: Int): String {
            if (pos + len > data.size) return ""
            val s = String(data, pos, len, Charsets.US_ASCII)
            pos += len
            return s
        }

        fun readUint16(): Int {
            val b1 = readByte()
            val b2 = readByte()
            return (b1 shl 8) or b2
        }

        fun readInt32(): Int {
            val b1 = readByte()
            val b2 = readByte()
            val b3 = readByte()
            val b4 = readByte()
            return (b1 shl 24) or (b2 shl 16) or (b3 shl 8) or b4
        }

        fun readVlq(limit: Int): Long {
            var result = 0L
            for (i in 0 until 4) {
                if (pos >= limit) break
                val b = readByte()
                result = (result shl 7) or (b and 0x7F).toLong()
                if ((b and 0x80) == 0) break
            }
            return result
        }

        fun skip(n: Int) {
            pos = (pos + n).coerceIn(0, data.size)
        }
    }
}
