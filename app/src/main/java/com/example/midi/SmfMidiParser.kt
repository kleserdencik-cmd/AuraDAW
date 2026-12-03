package com.example.midi

import java.io.InputStream
import kotlin.math.ceil

data class ParsedMidiNote(
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Int
)

data class ParsedMidiTrack(
    val name: String,
    val notes: List<ParsedMidiNote>
)

data class ParsedMidiFile(
    val detectedBpm: Double?,
    val totalBeats: Double,
    val tracks: List<ParsedMidiTrack>
)

/**
 * Lightweight, zero-dependency Standard MIDI File (.mid) parser supporting SMF Format 0 & 1.
 * Used when importing MIDI files into AuraDAW via Android Storage Access Framework (SAF).
 */
object SmfMidiParser {

    fun parse(inputStream: InputStream, fallbackName: String = "Imported MIDI"): ParsedMidiFile? {
        val bytes = inputStream.readBytes()
        if (bytes.size < 14) return null
        var pos = 0

        fun readU16(): Int {
            if (pos + 2 > bytes.size) return 0
            val v = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
            pos += 2
            return v
        }

        fun readU32(): Int {
            if (pos + 4 > bytes.size) return 0
            val v = ((bytes[pos].toInt() and 0xFF) shl 24) or
                ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            pos += 4
            return v
        }

        fun readTag(): String {
            if (pos + 4 > bytes.size) return ""
            val s = String(bytes, pos, 4, Charsets.US_ASCII)
            pos += 4
            return s
        }

        fun readVlq(limit: Int): Int {
            var value = 0
            var count = 0
            while (pos < limit && count < 4) {
                val b = bytes[pos++].toInt() and 0xFF
                value = (value shl 7) or (b and 0x7F)
                count++
                if ((b and 0x80) == 0) break
            }
            return value
        }

        if (readTag() != "MThd") return null
        val headerLen = readU32()
        val headerEnd = pos + headerLen
        readU16() // format (0 or 1)
        val numTracks = readU16()
        val division = readU16()
        val ticksPerQuarter = if ((division and 0x8000) == 0 && division > 0) division else 480
        pos = headerEnd.coerceAtMost(bytes.size)

        var detectedBpm: Double? = null
        val parsedTracks = mutableListOf<ParsedMidiTrack>()

        for (tIdx in 0 until numTracks) {
            if (pos + 8 > bytes.size) break
            val chunkTag = readTag()
            val chunkLen = readU32()
            val chunkEnd = (pos + chunkLen).coerceAtMost(bytes.size)
            if (chunkTag != "MTrk") {
                pos = chunkEnd
                continue
            }

            var tick = 0L
            var runningStatus = 0
            var trackName = if (numTracks == 1) fallbackName else "$fallbackName ${tIdx + 1}"
            val activeNotes = HashMap<Int, Pair<Long, Int>>() // pitch -> (startTick, velocity)
            val notes = mutableListOf<ParsedMidiNote>()

            while (pos < chunkEnd) {
                val delta = readVlq(chunkEnd)
                tick += delta
                if (pos >= chunkEnd) break

                var statusByte = bytes[pos].toInt() and 0xFF
                if (statusByte >= 0x80) {
                    pos++
                    if (statusByte < 0xF0) runningStatus = statusByte
                } else {
                    statusByte = runningStatus
                }

                when {
                    statusByte == 0xFF -> { // Meta Event
                        if (pos >= chunkEnd) break
                        val metaType = bytes[pos++].toInt() and 0xFF
                        val metaLen = readVlq(chunkEnd)
                        val metaEnd = (pos + metaLen).coerceAtMost(chunkEnd)
                        if (metaType == 0x51 && metaLen == 3 && pos + 3 <= chunkEnd) {
                            val mpqn = ((bytes[pos].toInt() and 0xFF) shl 16) or
                                ((bytes[pos + 1].toInt() and 0xFF) shl 8) or
                                (bytes[pos + 2].toInt() and 0xFF)
                            if (mpqn > 0 && detectedBpm == null) {
                                detectedBpm = (60_000_000.0 / mpqn).coerceIn(40.0, 240.0)
                            }
                        } else if (metaType == 0x03 && metaLen > 0) {
                            val nameStr = String(bytes, pos, metaEnd - pos, Charsets.UTF_8).trim()
                            if (nameStr.isNotEmpty()) trackName = nameStr
                        }
                        pos = metaEnd
                    }
                    statusByte == 0xF0 || statusByte == 0xF7 -> { // SysEx
                        val sysexLen = readVlq(chunkEnd)
                        pos = (pos + sysexLen).coerceAtMost(chunkEnd)
                    }
                    else -> {
                        val cmd = statusByte and 0xF0
                        when (cmd) {
                            0x90 -> {
                                if (pos + 1 >= chunkEnd) break
                                val pitch = bytes[pos++].toInt() and 0x7F
                                val vel = bytes[pos++].toInt() and 0x7F
                                if (vel > 0) {
                                    activeNotes[pitch] = tick to vel
                                } else {
                                    activeNotes.remove(pitch)?.let { (startTick, startVel) ->
                                        val durBeats = ((tick - startTick).toDouble() / ticksPerQuarter).coerceAtLeast(0.125)
                                        notes.add(ParsedMidiNote(pitch, startTick.toDouble() / ticksPerQuarter, durBeats, startVel))
                                    }
                                }
                            }
                            0x80 -> {
                                if (pos + 1 >= chunkEnd) break
                                val pitch = bytes[pos++].toInt() and 0x7F
                                pos++ // release velocity
                                activeNotes.remove(pitch)?.let { (startTick, startVel) ->
                                    val durBeats = ((tick - startTick).toDouble() / ticksPerQuarter).coerceAtLeast(0.125)
                                    notes.add(ParsedMidiNote(pitch, startTick.toDouble() / ticksPerQuarter, durBeats, startVel))
                                }
                            }
                            0xA0, 0xB0, 0xE0 -> pos = (pos + 2).coerceAtMost(chunkEnd)
                            0xC0, 0xD0 -> pos = (pos + 1).coerceAtMost(chunkEnd)
                            else -> pos = chunkEnd
                        }
                    }
                }
            }
            // Close any dangling notes
            activeNotes.forEach { (pitch, pair) ->
                val (startTick, vel) = pair
                notes.add(ParsedMidiNote(pitch, startTick.toDouble() / ticksPerQuarter, 0.5, vel))
            }
            if (notes.isNotEmpty()) {
                parsedTracks.add(ParsedMidiTrack(trackName, notes.sortedBy { it.startBeat }))
            }
            pos = chunkEnd
        }

        if (parsedTracks.isEmpty()) return null
        val maxEnd = parsedTracks.maxOf { tr -> tr.notes.maxOf { it.startBeat + it.durationBeats } }
        val barAlignedBeats = (ceil(maxEnd / 4.0) * 4.0).coerceAtLeast(4.0)
        return ParsedMidiFile(detectedBpm, barAlignedBeats, parsedTracks)
    }
}
