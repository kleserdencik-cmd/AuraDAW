package com.example.plugins.fm

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Unpacked parameters for a single Yamaha DX7 FM operator (`OP1..OP6`).
 */
data class Dx7OperatorPatch(
    val r1: Int = 99,
    val r2: Int = 99,
    val r3: Int = 99,
    val r4: Int = 99,
    val l1: Int = 99,
    val l2: Int = 99,
    val l3: Int = 99,
    val l4: Int = 0,
    val breakPoint: Int = 39,
    val leftDepth: Int = 0,
    val rightDepth: Int = 0,
    val leftCurve: Int = 0,
    val rightCurve: Int = 0,
    val rateScale: Int = 0,
    val detune: Int = 0,       // -7..+7 (DX7 raw 0..14 minus 7)
    val ampModSens: Int = 0,   // 0..3
    val velSens: Int = 0,      // 0..7
    val outputLevel: Int = 0,  // 0..99
    val oscMode: Int = 0,      // 0 = Ratio, 1 = Fixed Hz
    val freqCoarse: Int = 1,   // 0..31 (0 = 0.5 in Ratio mode)
    val freqFine: Int = 0      // 0..99
)

/**
 * Complete Yamaha DX7 6-operator voice patch (unpacked from `VMEM` or `VCED`).
 * Operators array is stored in canonical index order `[OP1, OP2, OP3, OP4, OP5, OP6]`.
 */
data class Dx7VoicePatch(
    val name: String,
    val operators: List<Dx7OperatorPatch>, // size 6: index 0 = OP1 .. index 5 = OP6
    val pegR1: Int = 99,
    val pegR2: Int = 99,
    val pegR3: Int = 99,
    val pegR4: Int = 99,
    val pegL1: Int = 50,
    val pegL2: Int = 50,
    val pegL3: Int = 50,
    val pegL4: Int = 50,
    val algorithm: Int = 0,     // 0..31 (Alg 1..32)
    val feedback: Int = 0,      // 0..7
    val oscKeySync: Boolean = true,
    val lfoSpeed: Int = 35,     // 0..99
    val lfoDelay: Int = 0,      // 0..99
    val lfoPmd: Int = 0,        // 0..99
    val lfoAmd: Int = 0,        // 0..99
    val lfoSync: Boolean = true,
    val lfoWave: Int = 0,       // 0..5 (Tri, SawDn, SawUp, Sq, Sine, S&H)
    val pitchModSens: Int = 3,  // 0..7
    val transpose: Int = 24     // 0..48 (24 = C3 / 0 semitones)
) {
    /**
     * Converts this DX7 patch to the flat `AuraDxParams` map for TrackEntity persistence & live UI.
     */
    fun toParamMap(
        fmBright: Float = 0f,
        macroAttack: Float = 0f,
        macroDecay: Float = 0f,
        chorus: Float = 0.20f,
        warmTone: Float = 0.92f,
        masterGain: Float = 0.85f
    ): Map<String, Float> {
        val m = LinkedHashMap<String, Float>(140)
        m[AuraDxParams.FM_BRIGHT] = fmBright.coerceIn(-1f, 1f)
        m[AuraDxParams.MACRO_ATTACK] = macroAttack.coerceIn(-1f, 1f)
        m[AuraDxParams.MACRO_DECAY] = macroDecay.coerceIn(-1f, 1f)
        m[AuraDxParams.CHORUS] = chorus.coerceIn(0f, 1f)
        m[AuraDxParams.WARM_TONE] = warmTone.coerceIn(0f, 1f)
        m[AuraDxParams.MASTER_GAIN] = masterGain.coerceIn(0f, 1.5f)

        m[AuraDxParams.ALGORITHM] = algorithm.coerceIn(0, 31).toFloat()
        m[AuraDxParams.FEEDBACK] = feedback.coerceIn(0, 7).toFloat()
        m[AuraDxParams.OSC_SYNC] = if (oscKeySync) 1f else 0f
        m[AuraDxParams.TRANSPOSE] = (transpose.coerceIn(0, 48) - 24).toFloat()

        m[AuraDxParams.PEG_R1] = pegR1.coerceIn(0, 99).toFloat()
        m[AuraDxParams.PEG_R2] = pegR2.coerceIn(0, 99).toFloat()
        m[AuraDxParams.PEG_R3] = pegR3.coerceIn(0, 99).toFloat()
        m[AuraDxParams.PEG_R4] = pegR4.coerceIn(0, 99).toFloat()
        m[AuraDxParams.PEG_L1] = pegL1.coerceIn(0, 99).toFloat()
        m[AuraDxParams.PEG_L2] = pegL2.coerceIn(0, 99).toFloat()
        m[AuraDxParams.PEG_L3] = pegL3.coerceIn(0, 99).toFloat()
        m[AuraDxParams.PEG_L4] = pegL4.coerceIn(0, 99).toFloat()

        m[AuraDxParams.LFO_SPEED] = lfoSpeed.coerceIn(0, 99).toFloat()
        m[AuraDxParams.LFO_DELAY] = lfoDelay.coerceIn(0, 99).toFloat()
        m[AuraDxParams.LFO_PMD] = lfoPmd.coerceIn(0, 99).toFloat()
        m[AuraDxParams.LFO_AMD] = lfoAmd.coerceIn(0, 99).toFloat()
        m[AuraDxParams.LFO_SYNC] = if (lfoSync) 1f else 0f
        m[AuraDxParams.LFO_WAVE] = lfoWave.coerceIn(0, 5).toFloat()
        m[AuraDxParams.LFO_PMS] = pitchModSens.coerceIn(0, 7).toFloat()

        for (i in 0 until 6) {
            val op = operators.getOrElse(i) { Dx7OperatorPatch() }
            val n = i + 1
            m[AuraDxParams.opKey(n, "on")] = 1f
            m[AuraDxParams.opKey(n, "r1")] = op.r1.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "r2")] = op.r2.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "r3")] = op.r3.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "r4")] = op.r4.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "l1")] = op.l1.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "l2")] = op.l2.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "l3")] = op.l3.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "l4")] = op.l4.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "bp")] = op.breakPoint.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "ld")] = op.leftDepth.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "rd")] = op.rightDepth.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "lc")] = op.leftCurve.coerceIn(0, 3).toFloat()
            m[AuraDxParams.opKey(n, "rc")] = op.rightCurve.coerceIn(0, 3).toFloat()
            m[AuraDxParams.opKey(n, "rs")] = op.rateScale.coerceIn(0, 7).toFloat()
            m[AuraDxParams.opKey(n, "det")] = op.detune.coerceIn(-7, 7).toFloat()
            m[AuraDxParams.opKey(n, "ams")] = op.ampModSens.coerceIn(0, 3).toFloat()
            m[AuraDxParams.opKey(n, "vel")] = op.velSens.coerceIn(0, 7).toFloat()
            m[AuraDxParams.opKey(n, "lvl")] = op.outputLevel.coerceIn(0, 99).toFloat()
            m[AuraDxParams.opKey(n, "mode")] = op.oscMode.coerceIn(0, 1).toFloat()
            m[AuraDxParams.opKey(n, "coarse")] = op.freqCoarse.coerceIn(0, 31).toFloat()
            m[AuraDxParams.opKey(n, "fine")] = op.freqFine.coerceIn(0, 99).toFloat()
        }
        return m
    }
}

enum class Dx7SysexFormat(val label: String) {
    VMEM_32("VMEM 32-Voice"),
    RAW_4096("Raw 4096B Bank"),
    VCED_SINGLE("VCED Single")
}

data class Dx7SysexBank(
    val filePath: String,
    val bankName: String,
    val format: Dx7SysexFormat,
    val voices: List<Dx7VoicePatch>
)

/**
 * Pure-Kotlin Yamaha DX7 `.syx` SysEx bank & single-voice parser.
 *
 * Supports all 3 standard DX7 `.syx` formats:
 * 1. **32-voice `VMEM` bank (4104 bytes):** `F0 43 0n 09 20 00` + 4096 packed bytes (`32 × 128`) + checksum + `F7`
 * 2. **Raw 4096-byte dump:** 32 × 128 packed `VMEM` voices without SysEx framing
 * 3. **Single-voice `VCED` patch (163 bytes):** `F0 43 0n 00 01 1B` + 155 unpacked bytes + checksum + `F7`
 */
object Dx7SysexParser {

    private const val VMEM_VOICE_SIZE = 128
    private const val VMEM_BANK_VOICES = 32
    private const val VMEM_PAYLOAD_SIZE = VMEM_VOICE_SIZE * VMEM_BANK_VOICES // 4096
    private const val VCED_PAYLOAD_SIZE = 155

    fun parseFile(file: File): Dx7SysexBank? {
        if (!file.exists() || !file.isFile) return null
        val len = file.length()
        if (len < 155L || len > 512L * 1024L) return null
        val bytes = try {
            file.readBytes()
        } catch (_: Exception) {
            return null
        }
        return parseBytes(
            bytes = bytes,
            filePath = file.absolutePath,
            bankName = file.nameWithoutExtension
        )
    }

    fun parseBytes(
        bytes: ByteArray,
        filePath: String = "",
        bankName: String = "DX7 Bank"
    ): Dx7SysexBank? {
        if (bytes.size < VCED_PAYLOAD_SIZE) return null

        // 1. Scan for Yamaha SysEx start byte 0xF0 0x43
        val sysexStart = findYamahaSysexOffset(bytes)
        if (sysexStart >= 0 && sysexStart + 6 < bytes.size) {
            val formatByte = bytes[sysexStart + 3].toInt() and 0x7F
            val byteCountMsb = bytes[sysexStart + 4].toInt() and 0x7F
            val byteCountLsb = bytes[sysexStart + 5].toInt() and 0x7F
            val declaredLen = (byteCountMsb shl 7) or byteCountLsb
            val payloadStart = sysexStart + 6

            // Format 0x09 = 32-voice VMEM bulk dump (4096 bytes)
            if (formatByte == 0x09 && payloadStart + VMEM_PAYLOAD_SIZE <= bytes.size) {
                val voices = ArrayList<Dx7VoicePatch>(VMEM_BANK_VOICES)
                for (v in 0 until VMEM_BANK_VOICES) {
                    val off = payloadStart + v * VMEM_VOICE_SIZE
                    voices.add(unpackVmemVoice(bytes, off, v + 1))
                }
                return Dx7SysexBank(
                    filePath = filePath,
                    bankName = bankName.ifBlank { "DX7 Bank" },
                    format = Dx7SysexFormat.VMEM_32,
                    voices = voices
                )
            }

            // Format 0x00 = Single-voice VCED dump (155 bytes, declaredLen == 0x011B == 155)
            if (formatByte == 0x00 && (declaredLen == VCED_PAYLOAD_SIZE || payloadStart + VCED_PAYLOAD_SIZE <= bytes.size)) {
                if (payloadStart + VCED_PAYLOAD_SIZE <= bytes.size) {
                    val voice = unpackVcedVoice(bytes, payloadStart)
                    return Dx7SysexBank(
                        filePath = filePath,
                        bankName = bankName.ifBlank { voice.name },
                        format = Dx7SysexFormat.VCED_SINGLE,
                        voices = listOf(voice)
                    )
                }
            }
        }

        // 2. Raw 4096-byte dump (no F0..F7 header — common in vintage DX7 archives)
        if (bytes.size == VMEM_PAYLOAD_SIZE) {
            val voices = ArrayList<Dx7VoicePatch>(VMEM_BANK_VOICES)
            for (v in 0 until VMEM_BANK_VOICES) {
                voices.add(unpackVmemVoice(bytes, v * VMEM_VOICE_SIZE, v + 1))
            }
            return Dx7SysexBank(
                filePath = filePath,
                bankName = bankName.ifBlank { "DX7 Raw Bank" },
                format = Dx7SysexFormat.RAW_4096,
                voices = voices
            )
        }

        // 3. Raw 155-byte VCED without SysEx header
        if (bytes.size == VCED_PAYLOAD_SIZE) {
            val voice = unpackVcedVoice(bytes, 0)
            return Dx7SysexBank(
                filePath = filePath,
                bankName = bankName.ifBlank { voice.name },
                format = Dx7SysexFormat.VCED_SINGLE,
                voices = listOf(voice)
            )
        }

        return null
    }

    /**
     * Exact Yamaha DX7 128-byte packed `VMEM` voice decoder.
     * Operators are stored in reverse order: OP6 (bytes 0..16) down to OP1 (bytes 85..101).
     */
    fun unpackVmemVoice(data: ByteArray, offset: Int, fallbackIndex: Int = 1): Dx7VoicePatch {
        val ops = Array(6) { Dx7OperatorPatch() }
        // Loop slot 0..5 corresponds to OP6..OP1
        for (slot in 0 until 6) {
            val opIdx = 5 - slot // 5 = OP6, ..., 0 = OP1
            val o = offset + slot * 17
            val b11 = u7(data, o + 11)
            val b12 = u7(data, o + 12)
            val b13 = u7(data, o + 13)
            val b15 = u7(data, o + 15)

            ops[opIdx] = Dx7OperatorPatch(
                r1 = u7(data, o + 0).coerceIn(0, 99),
                r2 = u7(data, o + 1).coerceIn(0, 99),
                r3 = u7(data, o + 2).coerceIn(0, 99),
                r4 = u7(data, o + 3).coerceIn(0, 99),
                l1 = u7(data, o + 4).coerceIn(0, 99),
                l2 = u7(data, o + 5).coerceIn(0, 99),
                l3 = u7(data, o + 6).coerceIn(0, 99),
                l4 = u7(data, o + 7).coerceIn(0, 99),
                breakPoint = u7(data, o + 8).coerceIn(0, 99),
                leftDepth = u7(data, o + 9).coerceIn(0, 99),
                rightDepth = u7(data, o + 10).coerceIn(0, 99),
                leftCurve = b11 and 0x03,
                rightCurve = (b11 ushr 2) and 0x03,
                rateScale = b12 and 0x07,
                detune = (((b12 ushr 3) and 0x0F).coerceIn(0, 14)) - 7,
                ampModSens = b13 and 0x03,
                velSens = (b13 ushr 2) and 0x07,
                outputLevel = u7(data, o + 14).coerceIn(0, 99),
                oscMode = b15 and 0x01,
                freqCoarse = (b15 ushr 1) and 0x1F,
                freqFine = u7(data, o + 16).coerceIn(0, 99)
            )
        }

        val g = offset + 102
        val fbSync = u7(data, g + 9)
        val lfoFlags = u7(data, g + 14)
        val name = decodeAsciiName(data, g + 16, 10, "PATCH %02d".format(fallbackIndex))

        return Dx7VoicePatch(
            name = name,
            operators = ops.toList(),
            pegR1 = u7(data, g + 0).coerceIn(0, 99),
            pegR2 = u7(data, g + 1).coerceIn(0, 99),
            pegR3 = u7(data, g + 2).coerceIn(0, 99),
            pegR4 = u7(data, g + 3).coerceIn(0, 99),
            pegL1 = u7(data, g + 4).coerceIn(0, 99),
            pegL2 = u7(data, g + 5).coerceIn(0, 99),
            pegL3 = u7(data, g + 6).coerceIn(0, 99),
            pegL4 = u7(data, g + 7).coerceIn(0, 99),
            algorithm = u7(data, g + 8) and 0x1F,
            feedback = fbSync and 0x07,
            oscKeySync = ((fbSync ushr 3) and 0x01) != 0,
            lfoSpeed = u7(data, g + 10).coerceIn(0, 99),
            lfoDelay = u7(data, g + 11).coerceIn(0, 99),
            lfoPmd = u7(data, g + 12).coerceIn(0, 99),
            lfoAmd = u7(data, g + 13).coerceIn(0, 99),
            lfoSync = (lfoFlags and 0x01) != 0,
            lfoWave = ((lfoFlags ushr 1) and 0x07).coerceIn(0, 5),
            pitchModSens = (lfoFlags ushr 4) and 0x07,
            transpose = u7(data, g + 15).coerceIn(0, 48)
        )
    }

    /**
     * Exact Yamaha DX7 155-byte unpacked `VCED` single-voice decoder.
     * Operators are stored in reverse order: OP6 (bytes 0..20) down to OP1 (bytes 105..125).
     */
    fun unpackVcedVoice(data: ByteArray, offset: Int): Dx7VoicePatch {
        val ops = Array(6) { Dx7OperatorPatch() }
        for (slot in 0 until 6) {
            val opIdx = 5 - slot // 5 = OP6 .. 0 = OP1
            val o = offset + slot * 21
            ops[opIdx] = Dx7OperatorPatch(
                r1 = u7(data, o + 0).coerceIn(0, 99),
                r2 = u7(data, o + 1).coerceIn(0, 99),
                r3 = u7(data, o + 2).coerceIn(0, 99),
                r4 = u7(data, o + 3).coerceIn(0, 99),
                l1 = u7(data, o + 4).coerceIn(0, 99),
                l2 = u7(data, o + 5).coerceIn(0, 99),
                l3 = u7(data, o + 6).coerceIn(0, 99),
                l4 = u7(data, o + 7).coerceIn(0, 99),
                breakPoint = u7(data, o + 8).coerceIn(0, 99),
                leftDepth = u7(data, o + 9).coerceIn(0, 99),
                rightDepth = u7(data, o + 10).coerceIn(0, 99),
                leftCurve = u7(data, o + 11) and 0x03,
                rightCurve = u7(data, o + 12) and 0x03,
                rateScale = u7(data, o + 13) and 0x07,
                ampModSens = u7(data, o + 14) and 0x03,
                velSens = u7(data, o + 15) and 0x07,
                outputLevel = u7(data, o + 16).coerceIn(0, 99),
                oscMode = u7(data, o + 17) and 0x01,
                freqCoarse = u7(data, o + 18) and 0x1F,
                freqFine = u7(data, o + 19).coerceIn(0, 99),
                detune = u7(data, o + 20).coerceIn(0, 14) - 7
            )
        }

        val g = offset + 126
        val name = decodeAsciiName(data, g + 19, 10, "DX7 PATCH")

        return Dx7VoicePatch(
            name = name,
            operators = ops.toList(),
            pegR1 = u7(data, g + 0).coerceIn(0, 99),
            pegR2 = u7(data, g + 1).coerceIn(0, 99),
            pegR3 = u7(data, g + 2).coerceIn(0, 99),
            pegR4 = u7(data, g + 3).coerceIn(0, 99),
            pegL1 = u7(data, g + 4).coerceIn(0, 99),
            pegL2 = u7(data, g + 5).coerceIn(0, 99),
            pegL3 = u7(data, g + 6).coerceIn(0, 99),
            pegL4 = u7(data, g + 7).coerceIn(0, 99),
            algorithm = u7(data, g + 8) and 0x1F,
            feedback = u7(data, g + 9) and 0x07,
            oscKeySync = (u7(data, g + 10) and 0x01) != 0,
            lfoSpeed = u7(data, g + 11).coerceIn(0, 99),
            lfoDelay = u7(data, g + 12).coerceIn(0, 99),
            lfoPmd = u7(data, g + 13).coerceIn(0, 99),
            lfoAmd = u7(data, g + 14).coerceIn(0, 99),
            lfoSync = (u7(data, g + 15) and 0x01) != 0,
            lfoWave = (u7(data, g + 16) and 0x07).coerceIn(0, 5),
            pitchModSens = u7(data, g + 17) and 0x07,
            transpose = u7(data, g + 18).coerceIn(0, 48)
        )
    }

    /** Computes standard Yamaha 7-bit two's complement SysEx checksum over `[start, start + length)`. */
    fun computeChecksum(data: ByteArray, start: Int, length: Int): Int {
        var sum = 0
        val end = (start + length).coerceAtMost(data.size)
        for (i in start until end) {
            sum += data[i].toInt() and 0x7F
        }
        return (-sum) and 0x7F
    }

    private fun findYamahaSysexOffset(bytes: ByteArray): Int {
        val limit = (bytes.size - 8).coerceAtMost(64)
        for (i in 0..limit) {
            if ((bytes[i].toInt() and 0xFF) == 0xF0 && (bytes[i + 1].toInt() and 0xFF) == 0x43) {
                return i
            }
        }
        return -1
    }

    private fun u7(data: ByteArray, idx: Int): Int =
        if (idx in data.indices) data[idx].toInt() and 0x7F else 0

    private fun decodeAsciiName(data: ByteArray, offset: Int, len: Int, fallback: String): String {
        val sb = StringBuilder(len)
        for (i in 0 until len) {
            val pos = offset + i
            if (pos !in data.indices) break
            val ch = data[pos].toInt() and 0x7F
            if (ch in 0x20..0x7E) {
                sb.append(ch.toChar())
            } else {
                sb.append(' ')
            }
        }
        val cleaned = sb.toString().trim().replace(Regex("\\s{2,}"), " ")
        return cleaned.ifEmpty { fallback }
    }
}

/**
 * Manages imported `.syx` banks stored in `filesDir/aura_libraries/syx/` with an in-memory parse cache.
 */
object Dx7SysexLibraryManager {
    private const val ROOT_DIR = "aura_libraries"
    private const val SYX_DIR = "syx"

    private val bankCache = ConcurrentHashMap<String, Dx7SysexBank>()

    fun syxDirectory(context: Context): File =
        File(File(context.filesDir, ROOT_DIR), SYX_DIR).apply { mkdirs() }

    fun getOrLoadBank(filePath: String?): Dx7SysexBank? {
        if (filePath.isNullOrBlank()) return null
        bankCache[filePath]?.let { return it }
        val file = File(filePath)
        val parsed = Dx7SysexParser.parseFile(file) ?: return null
        if (bankCache.size > 16) bankCache.clear()
        bankCache[filePath] = parsed
        return parsed
    }

    fun listInstalledBanks(context: Context): List<Dx7SysexBank> {
        val dir = syxDirectory(context)
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("syx", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: return emptyList()
        return files.mapNotNull { getOrLoadBank(it.absolutePath) }
    }

    fun importSysexUri(context: Context, uri: Uri): Result<Dx7SysexBank> {
        return runCatching {
            val displayName = queryDisplayName(context, uri) ?: "dx7_bank.syx"
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Не удалось прочитать файл .syx")

            val baseName = displayName
                .substringBeforeLast('.')
                .replace(Regex("[^A-Za-z0-9._\\- ]"), "_")
                .trim()
                .ifBlank { "DX7_Bank" }
            val probe = Dx7SysexParser.parseBytes(rawBytes, bankName = baseName)
                ?: error("Файл не распознан как Yamaha DX7 SysEx (VMEM 4104B / Raw 4096B / VCED 163B)")

            val dir = syxDirectory(context)
            var target = File(dir, "$baseName.syx")
            if (target.exists() && !target.readBytes().contentEquals(rawBytes)) {
                target = File(dir, "${baseName}_${System.currentTimeMillis() % 10000}.syx")
            }
            target.writeBytes(rawBytes)
            val stored = probe.copy(filePath = target.absolutePath)
            bankCache[target.absolutePath] = stored
            stored
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/')
        }
    }
}
