package com.example.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class Mp3ExportTest {

    @Test
    fun encodeMp3_writesValidId3AndMpegFrames_at192And320Kbps() {
        val sampleRate = 44100
        val frames = sampleRate / 2 // 0.5 seconds
        val left = FloatArray(frames) { i ->
            (sin(2.0 * PI * 440.0 * i / sampleRate) * 0.6).toFloat()
        }
        val right = FloatArray(frames) { i ->
            (sin(2.0 * PI * 660.0 * i / sampleRate) * 0.6).toFloat()
        }

        listOf(192, 320).forEach { bitrate ->
            val outFile = File.createTempFile("auradaw_mp3_test_${bitrate}_", ".mp3")
            try {
                ProjectExportEngine.encodeMp3(
                    left = left,
                    right = right,
                    outFile = outFile,
                    bitRateKbps = bitrate,
                    songTitle = "Neon Test",
                    songArtist = "AuraDAW",
                    songComposer = "Studio"
                )
                assertTrue("MP3 file must exist ($bitrate kbps)", outFile.exists())
                val bytes = outFile.readBytes()
                assertTrue("MP3 output too small (${bytes.size} bytes) at $bitrate kbps", bytes.size > 4000)

                // Verify ID3v2 header ("ID3")
                assertTrue(
                    "Expected ID3v2 tag header at start of MP3",
                    bytes.size > 10 && bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()
                )

                // Verify MPEG-1 Layer III frame sync (0xFF followed by 0xE0 mask, e.g., 0xFB / 0xFA)
                var foundSync = false
                for (i in 0 until bytes.size - 1) {
                    val b0 = bytes[i].toInt() and 0xFF
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) {
                        foundSync = true
                        break
                    }
                }
                assertTrue("Expected valid MPEG audio frame sync bytes in MP3 ($bitrate kbps)", foundSync)
            } finally {
                outFile.delete()
            }
        }
    }
}
