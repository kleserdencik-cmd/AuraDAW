package com.example.plugins.sampler

import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/**
 * Immutable data model representing Decent Sampler's `<ui>` hierarchy, `<binding>` targets,
 * keyboard color overlays, and value parsers strictly per `DECENT_SPEC.md`.
 *
 * Pure Kotlin + Android SDK only (zero desktop Java APIs, zero external dependencies).
 */

enum class DecentControlKind {
    LABELED_KNOB,
    ROTARY,
    LINEAR_VERTICAL,
    LINEAR_HORIZONTAL,
    CUSTOM_SKIN_VERTICAL_DRAG,
    CUSTOM_SKIN_HORIZONTAL_DRAG,
    BUTTON,
    MENU,
    LABEL,
    IMAGE
}

enum class DecentTranslationMode {
    LINEAR,
    TABLE,
    FIXED_VALUE
}

data class DecentBinding(
    val type: String = "amp",               // "amp", "general", "effect", "modulator", "control"
    val level: String = "instrument",       // "instrument", "group", "tag"
    val position: Int = 0,                  // 0-based index for group/effect/modulator
    val identifier: String = "",            // tag name when level == "tag"
    val tags: String = "",                  // comma-separated target tags (groupTags/effectTags/modulatorTags/tags)
    val parameter: String = "",             // AMP_VOLUME, GROUP_VOLUME, ENABLED, ENV_ATTACK, FX_FILTER_FREQUENCY, ...
    val translation: DecentTranslationMode = DecentTranslationMode.LINEAR,
    val factor: Float = 1.0f,
    val inputMin: Float? = null,
    val inputMax: Float? = null,
    val outputMin: Float? = null,
    val outputMax: Float? = null,
    val reversed: Boolean = false,
    val fixedValue: String = "",
    val tablePoints: List<Pair<Float, Float>> = emptyList(),
    val enabled: Boolean = true,
    val triggerOnLoad: Boolean = true
)

data class DecentButtonState(
    val name: String = "",
    val mainImage: String = "",
    val hoverImage: String = "",
    val clickImage: String = "",
    val bindings: List<DecentBinding> = emptyList()
)

data class DecentMenuOption(
    val name: String = "",
    val bindings: List<DecentBinding> = emptyList()
)

data class DecentUiControl(
    val id: String,
    val kind: DecentControlKind,
    val x: Float = 0f,
    val y: Float = 0f,
    val width: Float = 80f,
    val height: Float = 80f,
    val label: String = "",
    val parameterName: String = "",
    val minValue: Float = 0f,
    val maxValue: Float = 1f,
    val defaultValue: Float = 0f,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val trackForegroundColorArgb: Long = 0xFF38BDF8L,
    val trackBackgroundColorArgb: Long = 0xFF283042L,
    val textSize: Float = 14f,
    val valueType: String = "float",
    val customSkinImage: String = "",
    val customSkinNumFrames: Int = 0,
    val customSkinImageOrientation: String = "vertical", // "vertical" or "horizontal"
    val imagePath: String = "",
    val bindings: List<DecentBinding> = emptyList(),
    val buttonStates: List<DecentButtonState> = emptyList(),
    val menuOptions: List<DecentMenuOption> = emptyList()
)

data class DecentUiTab(
    val name: String = "Main",
    val bgImage: String = "",
    val bgColorArgb: Long? = null,
    val controls: List<DecentUiControl> = emptyList()
)

data class DecentKeyboardColor(
    val loNote: Int,
    val hiNote: Int,
    val colorArgb: Long
)

data class DecentUiDefinition(
    val width: Float = 812f,
    val height: Float = 375f,
    val bgImage: String = "",
    val bgColorArgb: Long = 0xFF141821L,
    val tabs: List<DecentUiTab> = emptyList(),
    val keyboardColors: List<DecentKeyboardColor> = emptyList(),
    val sourceContainerPath: String = "",
    val presetBasePath: String = "",
    val isZipLibrary: Boolean = false
) {
    val allControls: List<DecentUiControl>
        get() = tabs.flatMap { it.controls }

    val hasVisibleUi: Boolean
        get() = bgImage.isNotBlank() || tabs.any { it.controls.isNotEmpty() || it.bgImage.isNotBlank() }
}

/**
 * Pure Kotlin parsers for Decent Sampler's note names, volumes, colors, booleans, and binding
 * value translations (`DECENT_SPEC.md` compliant, plus flat note fix for Pianobook packs).
 */
object DecentValueParsers {

    fun isFalse(raw: String?): Boolean {
        val s = raw?.trim()?.lowercase(Locale.ROOT) ?: return false
        return s == "false" || s == "0" || s == "0.0" || s == "no"
    }

    fun isTrue(raw: String?): Boolean {
        val s = raw?.trim()?.lowercase(Locale.ROOT) ?: return false
        return s == "true" || s == "1" || s == "1.0" || s == "yes"
    }

    /**
     * Parses a Decent Sampler note value into MIDI 0..127 (`-1` if invalid/empty).
     * Per `DECENT_SPEC.md` (`NoteParser`), Decent Sampler uses **Middle C = C3 (= 60)**,
     * i.e. `C-2 = 0`, `C3 = 60`, `G8 = 127`.
     * Supports integers (`60`, `060`), sharps (`C#3`, `F#4`), flats (`Bb2`, `Db3`), and German `H` = `B`.
     */
    fun parseNote(raw: String?, fallback: Int = -1): Int {
        val s = raw?.trim()
        if (s.isNullOrEmpty()) return fallback
        s.toIntOrNull()?.let { num ->
            return if (num in 0..127) num else fallback
        }
        // Note name syntax: [A-Ga-gHh][#b]?(-?[0-9])
        val m = NOTE_REGEX.matchEntire(s) ?: return fallback
        val letter = m.groupValues[1].uppercase(Locale.ROOT)[0]
        val acc = m.groupValues[2].lowercase(Locale.ROOT)
        val octave = m.groupValues[3].toIntOrNull() ?: return fallback

        val semitone = when (letter) {
            'C' -> 0
            'D' -> 2
            'E' -> 4
            'F' -> 5
            'G' -> 7
            'A' -> 9
            'B', 'H' -> 11
            else -> return fallback
        }
        val accOffset = when (acc) {
            "#" -> 1
            "b" -> -1
            else -> 0
        }
        // Middle C = C3 = 60 -> (octave + 2) * 12 + semitone + accOffset
        val midi = (octave + 2) * 12 + semitone + accOffset
        return if (midi in 0..127) midi else fallback
    }

    /**
     * Parses Decent Sampler volume in all real-world Pianobook forms:
     * - Empty / blank -> `0f` dB (unity)
     * - With `"dB"` suffix (e.g. `"-6dB"`, `"+2.5 dB"`, `"-12.0dB"`) -> direct dB
     * - Pure numeric value (e.g. `"0.8"`, `"1.0"`, `"0"`) -> linear gain converted to dB (`20 * log10(v)`)
     */
    fun parseVolumeDb(raw: String?, defaultDb: Float = 0f): Float {
        val s = raw?.trim()
        if (s.isNullOrEmpty()) return defaultDb
        val lower = s.lowercase(Locale.ROOT)
        if (lower.endsWith("db")) {
            val num = lower.removeSuffix("db").trim().toFloatOrNull() ?: return defaultDb
            return if (num.isFinite()) num.coerceIn(-96f, 24f) else defaultDb
        }
        val linear = s.toFloatOrNull() ?: return defaultDb
        if (!linear.isFinite()) return defaultDb
        return linearToDb(linear)
    }

    fun parseVolumeLinear(raw: String?, defaultLinear: Float = 1.0f): Float {
        val s = raw?.trim()
        if (s.isNullOrEmpty()) return defaultLinear
        val lower = s.lowercase(Locale.ROOT)
        if (lower.endsWith("db")) {
            val db = lower.removeSuffix("db").trim().toFloatOrNull() ?: return defaultLinear
            return if (db.isFinite()) dbToLinear(db) else defaultLinear
        }
        val linear = s.toFloatOrNull() ?: return defaultLinear
        return if (linear.isFinite()) linear.coerceIn(0f, 8f) else defaultLinear
    }

    fun dbToLinear(db: Float): Float {
        if (!db.isFinite()) return 1f
        if (db <= -95f) return 0f
        return 10.0.pow(db.coerceIn(-96f, 24f) / 20.0).toFloat()
    }

    fun linearToDb(linear: Float): Float {
        if (!linear.isFinite() || linear <= 0.000016f) return -96f
        return (20.0 * log10(linear.toDouble())).toFloat().coerceIn(-96f, 24f)
    }

    /**
     * Parses Decent Sampler hex color (`AARRGGBB`, `RRGGBB`, `#AARRGGBB`, `#RRGGBB`, `0x...`).
     */
    fun parseColorArgb(raw: String?, fallback: Long = 0xFFFFFFFFL): Long {
        val clean = raw?.trim()
            ?.removePrefix("#")
            ?.removePrefix("0x")
            ?.removePrefix("0X")
            ?.trim()
        if (clean.isNullOrEmpty()) return fallback
        return try {
            when (clean.length) {
                6 -> 0xFF000000L or clean.toLong(16)
                8 -> clean.toLong(16) and 0xFFFFFFFFL
                3 -> {
                    val r = clean[0].digitToInt(16) * 17
                    val g = clean[1].digitToInt(16) * 17
                    val b = clean[2].digitToInt(16) * 17
                    0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
                }
                else -> fallback
            }
        } catch (_: Throwable) {
            fallback
        }
    }

    /**
     * Parses Decent Sampler `translationTable` string `"x0,y0;x1,y1;..."` into sorted `(x, y)` pairs.
     */
    fun parseTranslationTable(raw: String?): List<Pair<Float, Float>> {
        if (raw.isNullOrBlank()) return emptyList()
        val points = ArrayList<Pair<Float, Float>>()
        for (pairStr in raw.split(';')) {
            val parts = pairStr.trim().split(',')
            if (parts.size >= 2) {
                val x = parts[0].trim().toFloatOrNull()
                val y = parts[1].trim().toFloatOrNull()
                if (x != null && y != null && x.isFinite() && y.isFinite()) {
                    points.add(x to y)
                }
            }
        }
        points.sortBy { it.first }
        return points
    }

    /**
     * Evaluates a `<binding>` translation (`fixed_value`, `table`, or `linear` with `factor`,
     * `translationInputMin/Max`, `translationOutputMin/Max`, `translationReversed`) strictly per `DECENT_SPEC.md`.
     */
    fun translateBinding(
        controlValue: Float,
        controlMin: Float,
        controlMax: Float,
        binding: DecentBinding
    ): TranslatedBindingValue {
        if (binding.translation == DecentTranslationMode.FIXED_VALUE) {
            val text = binding.fixedValue
            val numeric = parseFlexibleNumeric(text)
            return TranslatedBindingValue(numeric = numeric, text = text)
        }

        val input = controlValue * binding.factor
        if (binding.translation == DecentTranslationMode.TABLE && binding.tablePoints.size >= 2) {
            val pts = binding.tablePoints
            val y = when {
                input <= pts.first().first -> pts.first().second
                input >= pts.last().first -> pts.last().second
                else -> {
                    var result = pts.last().second
                    for (i in 0 until pts.lastIndex) {
                        val (x0, y0) = pts[i]
                        val (x1, y1) = pts[i + 1]
                        if (input in x0..x1) {
                            val span = x1 - x0
                            val t = if (abs(span) > 1e-6f) ((input - x0) / span).coerceIn(0f, 1f) else 0f
                            result = y0 + t * (y1 - y0)
                            break
                        }
                    }
                    result
                }
            }
            return TranslatedBindingValue(numeric = y, text = y.toString())
        }

        // Linear mode (default)
        val hasOutputRange = binding.outputMin != null || binding.outputMax != null || binding.reversed
        if (!hasOutputRange) {
            return TranslatedBindingValue(numeric = input, text = input.toString())
        }
        val inMin = binding.inputMin ?: controlMin
        val inMax = binding.inputMax ?: controlMax
        val outMin = binding.outputMin ?: inMin
        val outMax = binding.outputMax ?: inMax
        val span = inMax - inMin
        var pos = if (abs(span) > 1e-6f) ((input - inMin) / span).coerceIn(0f, 1f) else 0f
        if (binding.reversed) pos = 1f - pos
        val out = outMin + pos * (outMax - outMin)
        return TranslatedBindingValue(numeric = out, text = out.toString())
    }

    private fun parseFlexibleNumeric(raw: String): Float {
        val s = raw.trim()
        if (s.isEmpty()) return 0f
        if (isTrue(s)) return 1f
        if (isFalse(s)) return 0f
        if (s.lowercase(Locale.ROOT).endsWith("db")) {
            return parseVolumeLinear(s, 1f)
        }
        return s.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
    }

    private val NOTE_REGEX = Regex("""^([A-Ga-gHh])([#bB]?)(-?\d)$""")
}

data class TranslatedBindingValue(
    val numeric: Float,
    val text: String
)
