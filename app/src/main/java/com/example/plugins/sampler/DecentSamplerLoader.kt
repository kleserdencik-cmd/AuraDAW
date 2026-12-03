package com.example.plugins.sampler

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pluggable [SamplerFormatLoader] for Decent Sampler (`.dspreset`, `.dslibrary`, `.dsbundle`).
 * Registered in [SamplerFormatRegistry].
 */
object DecentSamplerFormatLoader : SamplerFormatLoader {
    override val formatTag: String = "DECENT_SAMPLER"
    override val supportedExtensions: Set<String> = setOf("dspreset", "dslibrary", "dsbundle")

    override fun canHandle(file: File): Boolean = DecentSamplerLoader.canHandle(file)

    override fun listPresets(file: File): List<SamplerPresetRef> = DecentSamplerLoader.listPresets(file)

    override fun loadInstrument(
        file: File,
        bank: Int,
        preset: Int,
        onProgress: ((Float, String) -> Unit)?
    ): SamplerInstrument? = DecentSamplerLoader.loadInstrument(file, bank, preset, onProgress = onProgress)
}

/**
 * Pure-Kotlin Decent Sampler (`.dspreset`, `.dslibrary`, `.dsbundle`) parser & loader.
 *
 * Strictly adheres to `DECENT_SPEC.md` using Android SDK (`XmlPullParser`) and existing
 * AuraSampler DFD streaming infrastructure (zero desktop Java APIs, zero extra Gradle deps):
 * - Direct zero-unpack DFD streaming for `ZipEntry.STORED` WAVs inside `.dslibrary` archives.
 * - Pure-Kotlin AIFF/AIFC PCM decoder (8/16/24-bit big-endian + `MARK`/`INST` loops) + WAV/FLAC/OGG.
 * - Full cascading parameter inheritance `<groups>` -> `<group>` -> `<sample>`.
 * - `<tags>` + `silencedByTags` choke groups, Round Robin / Random, Legato / Release triggers.
 * - `<effects>`, `<midi><cc>`, `<modulators><lfo>/<envelope>`, and full `<ui>` model + binding router.
 */
object DecentSamplerLoader {

    private const val MAX_SAMPLE_FRAMES = 48000 * 60

    fun canHandle(file: File): Boolean {
        if (!file.exists()) return false
        if (file.isFile) {
            val ext = file.extension.lowercase(Locale.ROOT)
            if (ext == "dspreset") return true
            if (ext == "dslibrary") return listZipPresetEntries(file).isNotEmpty()
            return false
        }
        if (file.isDirectory) {
            return findPresetFilesInDir(file).isNotEmpty()
        }
        return false
    }

    fun isDecentLibraryZip(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 22L) return false
        return listZipPresetEntries(file).isNotEmpty()
    }

    fun listPresets(file: File): List<SamplerPresetRef> {
        if (!file.exists()) return emptyList()
        if (file.isFile) {
            val ext = file.extension.lowercase(Locale.ROOT)
            if (ext == "dspreset") {
                return listOf(SamplerPresetRef(0, 0, file.nameWithoutExtension, file.absolutePath))
            }
            if (ext == "dslibrary") {
                return listZipPresetEntries(file).mapIndexed { idx, entryName ->
                    val display = entryName.substringAfterLast('/').substringBeforeLast('.')
                        .ifBlank { "Preset ${idx + 1}" }
                    SamplerPresetRef(
                        bank = 0,
                        preset = idx.coerceAtMost(127),
                        name = display,
                        sfzFilePath = entryName
                    )
                }
            }
        }
        if (file.isDirectory) {
            return findPresetFilesInDir(file).mapIndexed { idx, f ->
                SamplerPresetRef(
                    bank = 0,
                    preset = idx.coerceAtMost(127),
                    name = f.nameWithoutExtension.ifBlank { "Preset ${idx + 1}" },
                    sfzFilePath = f.absolutePath
                )
            }
        }
        return emptyList()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun loadInstrument(
        file: File,
        bank: Int = 0,
        preset: Int = 0,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES,
        onProgress: ((Float, String) -> Unit)? = null
    ): SamplerInstrument? {
        if (!file.exists()) return null
        onProgress?.invoke(0.04f, "Чтение .dspreset…")

        val isZip = file.isFile && file.extension.equals("dslibrary", ignoreCase = true)
        val xmlRaw: String
        val presetDisplayName: String
        val presetBasePath: String
        val zipEntryNameMap = HashMap<String, String>() // lowercase normalized -> exact ZIP entry name
        val zipEntryCompMap = HashMap<String, Pair<Int, Long>>() // exact name -> (method, size)
        var fsBaseDir: File? = null
        var fsFileIndex: Map<String, File> = emptyMap()

        try {
            if (isZip) {
                val presetEntries = listZipPresetEntries(file)
                if (presetEntries.isEmpty()) return null
                val chosenEntry = presetEntries[preset.coerceIn(0, presetEntries.lastIndex)]
                presetDisplayName = chosenEntry.substringAfterLast('/').substringBeforeLast('.')
                    .ifBlank { file.nameWithoutExtension }
                presetBasePath = chosenEntry.substringBeforeLast('/', "")
                ZipFile(file).use { zip ->
                    val ze = zip.getEntry(chosenEntry) ?: return null
                    xmlRaw = zip.getInputStream(ze).use { it.readBytes().toString(Charsets.UTF_8) }
                    val allEntries = zip.entries()
                    while (allEntries.hasMoreElements()) {
                        val e = allEntries.nextElement()
                        if (!e.isDirectory) {
                            val norm = normalizePath(e.name)
                            zipEntryNameMap[norm.lowercase(Locale.ROOT)] = e.name
                            zipEntryCompMap[e.name] = e.method to e.size
                        }
                    }
                }
            } else {
                val presetFile: File = if (file.isFile) {
                    file
                } else {
                    val found = findPresetFilesInDir(file)
                    if (found.isEmpty()) return null
                    found[preset.coerceIn(0, found.lastIndex)]
                }
                presetDisplayName = presetFile.nameWithoutExtension.ifBlank { file.nameWithoutExtension }
                val baseDir = presetFile.parentFile ?: file
                fsBaseDir = baseDir
                presetBasePath = baseDir.absolutePath
                xmlRaw = presetFile.readText(Charsets.UTF_8)
                fsFileIndex = buildCaseInsensitiveFileIndex(baseDir)
            }
        } catch (_: Throwable) {
            return null
        }

        val parsed = parseDecentPresetXml(
            rawXml = xmlRaw,
            presetNameFallback = presetDisplayName,
            sourceContainerPath = file.absolutePath,
            presetBasePath = presetBasePath,
            isZipLibrary = isZip
        ) ?: return null

        if (parsed.samples.isEmpty()) return null
        onProgress?.invoke(0.12f, "Индексация сэмплов…")

        val storedZipOffsets = if (isZip) MultisampleLoader.computeStoredZipEntryOffsets(file) else emptyMap()

        // Resolve sample paths case-insensitively
        val resolvedKeys = arrayOfNulls<String>(parsed.samples.size)
        val uniqueSampleKeys = LinkedHashSet<String>()
        val resolvedFsFiles = HashMap<String, File>()

        for (i in parsed.samples.indices) {
            val rawPath = parsed.samples[i].path
            if (rawPath.isBlank()) continue
            if (isZip) {
                val resolved = resolveZipEntry(rawPath, presetBasePath, zipEntryNameMap, zipEntryCompMap)
                if (resolved != null) {
                    resolvedKeys[i] = resolved
                    uniqueSampleKeys.add(resolved)
                }
            } else {
                val resolvedFile = resolveFsFile(rawPath, fsBaseDir!!, fsFileIndex)
                if (resolvedFile != null && resolvedFile.isFile) {
                    val key = resolvedFile.absolutePath
                    resolvedKeys[i] = key
                    resolvedFsFiles[key] = resolvedFile
                    uniqueSampleKeys.add(key)
                }
            }
        }
        if (uniqueSampleKeys.isEmpty()) return null

        val decodedBuffers = ConcurrentHashMap<String, SampleBuffer>(uniqueSampleKeys.size)
        val totalUnique = uniqueSampleKeys.size
        val doneCounter = AtomicInteger(0)
        val decodeDispatcher = Dispatchers.Default.limitedParallelism(3)
        val containerMtime = file.lastModified()

        runBlocking {
            uniqueSampleKeys.map { sampleKey ->
                async(decodeDispatcher) {
                    val cacheKey = "${file.absolutePath}#ds:$containerMtime:$sampleKey:p$preloadFrames"
                    val buf = SamplerSampleCache.getOrLoad(cacheKey) {
                        if (isZip) {
                            loadZipSample(
                                zipFile = file,
                                entryName = sampleKey,
                                methodAndSize = zipEntryCompMap[sampleKey],
                                storedSlice = storedZipOffsets[sampleKey],
                                preloadFrames = preloadFrames
                            )
                        } else {
                            val sf = resolvedFsFiles[sampleKey]
                            if (sf != null) loadFsSample(sf, preloadFrames) else null
                        }
                    }
                    if (buf != null) {
                        decodedBuffers[sampleKey] = buf
                    }
                    val done = doneCounter.incrementAndGet()
                    val pct = 0.14f + 0.78f * (done.toFloat() / totalUnique.coerceAtLeast(1).toFloat())
                    onProgress?.invoke(pct, "Сэмплы: $done / $totalUnique")
                }
            }.awaitAll()
        }

        if (decodedBuffers.isEmpty()) return null
        onProgress?.invoke(0.94f, "Сборка инструмента и UI…")

        return assembleInstrument(
            parsed = parsed,
            resolvedKeys = resolvedKeys,
            decodedBuffers = decodedBuffers,
            libraryPath = file.absolutePath,
            bank = bank,
            preset = preset,
            presetDisplayName = presetDisplayName
        )
    }

    // =========================================================================
    // XML PREPROCESSING (PER DECENT_SPEC.md)
    // =========================================================================

    /**
     * Preprocesses real-world Pianobook `.dspreset` XML before feeding [XmlPullParser]:
     * 1. Strips UTF-8 BOM (`\uFEFF`).
     * 2. Trims leading whitespace / comments / junk before `<?xml` or `<DecentSampler`.
     * 3. Removes duplicate attributes on opening tags while keeping the **FIRST** occurrence
     *    (matching JUCE's XML parser behavior documented in `DECENT_SPEC.md`).
     */
    fun sanitizeDecentXml(raw: String): String {
        var s = raw
        if (s.startsWith("\uFEFF")) {
            s = s.substring(1)
        }
        val xmlDeclIdx = s.indexOf("<?xml")
        if (xmlDeclIdx > 0) {
            s = s.substring(xmlDeclIdx)
        } else if (xmlDeclIdx < 0) {
            val rootIdx = s.indexOf("<DecentSampler", ignoreCase = true)
            if (rootIdx > 0) s = s.substring(rootIdx)
        }
        return deduplicateXmlAttributes(s)
    }

    private fun deduplicateXmlAttributes(xml: String): String {
        val len = xml.length
        val out = StringBuilder(len)
        var i = 0
        while (i < len) {
            val ch = xml[i]
            if (ch != '<') {
                out.append(ch)
                i++
                continue
            }
            // Comment <!-- ... -->
            if (i + 3 < len && xml[i + 1] == '!' && xml[i + 2] == '-' && xml[i + 3] == '-') {
                val end = xml.indexOf("-->", i + 4)
                if (end < 0) {
                    out.append(xml, i, len)
                    break
                }
                out.append(xml, i, end + 3)
                i = end + 3
                continue
            }
            // CDATA <![CDATA[ ... ]]>
            if (xml.startsWith("<![CDATA[", i)) {
                val end = xml.indexOf("]]>", i + 9)
                if (end < 0) {
                    out.append(xml, i, len)
                    break
                }
                out.append(xml, i, end + 3)
                i = end + 3
                continue
            }
            // Processing instruction <? ... ?> or closing tag </ ... > or DOCTYPE <! ... >
            if (i + 1 < len && (xml[i + 1] == '?' || xml[i + 1] == '/' || xml[i + 1] == '!')) {
                val end = xml.indexOf('>', i + 2)
                if (end < 0) {
                    out.append(xml, i, len)
                    break
                }
                out.append(xml, i, end + 1)
                i = end + 1
                continue
            }

            // Opening or self-closing tag: scan to matching unquoted '>'
            var j = i + 1
            var quote = '\u0000'
            while (j < len) {
                val c = xml[j]
                if (quote != '\u0000') {
                    if (c == quote) quote = '\u0000'
                } else {
                    if (c == '"' || c == '\'') quote = c
                    else if (c == '>') break
                }
                j++
            }
            if (j >= len) {
                out.append(xml, i, len)
                break
            }

            val tagContent = xml.substring(i, j + 1)
            out.append(dedupSingleOpenTag(tagContent))
            i = j + 1
        }
        return out.toString()
    }

    private fun dedupSingleOpenTag(tag: String): String {
        val len = tag.length
        if (len < 4) return tag
        // Fast path: check if tag even has '='
        val firstEq = tag.indexOf('=')
        if (firstEq < 0) return tag

        val sb = StringBuilder(len)
        var p = 1 // after '<'
        while (p < len && !tag[p].isWhitespace() && tag[p] != '>' && tag[p] != '/') {
            p++
        }
        sb.append(tag, 0, p) // "<tagName"

        val seenAttrs = HashSet<String>(8)
        while (p < len) {
            val wsStart = p
            while (p < len && tag[p].isWhitespace()) p++
            if (p >= len) break
            if (tag[p] == '>' || (tag[p] == '/' && p + 1 < len && tag[p + 1] == '>')) {
                sb.append(tag, p, len)
                break
            }
            // Read attribute name
            val nameStart = p
            while (p < len && !tag[p].isWhitespace() && tag[p] != '=' && tag[p] != '>' && tag[p] != '/') {
                p++
            }
            val attrName = tag.substring(nameStart, p)
            while (p < len && tag[p].isWhitespace()) p++
            if (p >= len || tag[p] != '=') {
                // Malformed bare token — preserve if not duplicate
                if (attrName.isNotEmpty() && seenAttrs.add(attrName.lowercase(Locale.ROOT))) {
                    sb.append(tag, wsStart, p)
                }
                continue
            }
            p++ // skip '='
            while (p < len && tag[p].isWhitespace()) p++
            if (p >= len) break
            val valEnd: Int
            if (tag[p] == '"' || tag[p] == '\'') {
                val q = tag[p]
                val closeQ = tag.indexOf(q, p + 1)
                valEnd = if (closeQ >= 0) closeQ + 1 else len - 1
            } else {
                var k = p
                while (k < len && !tag[k].isWhitespace() && tag[k] != '>' && tag[k] != '/') k++
                valEnd = k
            }
            // Keep ONLY the FIRST attribute occurrence (matching JUCE's XML parser!)
            val key = attrName.lowercase(Locale.ROOT)
            if (seenAttrs.add(key)) {
                sb.append(' ')
                sb.append(tag, nameStart, valEnd)
            }
            p = valEnd
        }
        return sb.toString()
    }

    // =========================================================================
    // INTERNAL PARSED STRUCTURES
    // =========================================================================

    private data class CascadedAttrs(
        val path: String = "",
        val loNote: Int = 0,
        val hiNote: Int = 127,
        val rootNote: Int = -1,
        val loVel: Int = 0,
        val hiVel: Int = 127,
        val tuningSemitones: Float = 0f,
        val volumeDb: Float = 0f,
        val pan: Float = 0f, // -1..+1
        val ampVelTrack: Float = 1f,
        val pitchKeyTrack: Float = 1f,
        val start: Int = 0,
        val end: Int = -1,
        val loopEnabled: Boolean = false,
        val loopStart: Int = -1,
        val loopEnd: Int = -1,
        val loopCrossfade: Int = 0,
        val ampEnvEnabled: Boolean = true,
        val attackSec: Float = 0.002f,
        val decaySec: Float = 0.25f,
        val sustainLevel: Float = 1.0f,
        val releaseSec: Float = 0.30f,
        val trigger: TriggerMode = TriggerMode.ATTACK,
        val seqMode: RoundRobinMode = RoundRobinMode.NONE,
        val seqLength: Int = 0,
        val seqPosition: Int = 0,
        val tags: Set<String> = emptySet(),
        val silencedByTags: Set<String> = emptySet(),
        val silencingMode: OffMode = OffMode.FAST,
        val silencingDecaySec: Float = 0.015f,
        val glideTimeSec: Float = 0f,
        val glideMode: String = "legato",
        val enabled: Boolean = true
    )

    private data class ParsedTagDef(
        val name: String,
        val polyphony: Int = 0,
        val volumeLinear: Float = 1f,
        val enabled: Boolean = true
    )

    private data class ParsedEffectDef(
        val index: Int,
        val type: String,
        val enabled: Boolean,
        val level: String, // "instrument" or "group"
        val groupIndex: Int,
        val tags: Set<String>,
        val frequencyHz: Float,
        val resonance: Float,
        val gainLinear: Float,
        val wetLevel: Float,
        val roomSize: Float,
        val damping: Float,
        val drive: Float
    )

    private data class ParsedGroupDef(
        val index: Int,
        val name: String,
        val attrs: CascadedAttrs,
        val effects: List<ParsedEffectDef>
    )

    private data class ParsedSampleDef(
        val groupIndex: Int,
        val attrs: CascadedAttrs
    ) {
        val path: String get() = attrs.path
    }

    private data class ParsedMidiCc(
        val ccNumber: Int,
        val bindings: List<DecentBinding>
    )

    private data class ParsedModulator(
        val kind: String, // "lfo" or "envelope"
        val frequencyHz: Float,
        val modAmount: Float,
        val attackSec: Float,
        val decaySec: Float,
        val sustain: Float,
        val releaseSec: Float,
        val bindings: List<DecentBinding>
    )

    private data class ParsedDecentPreset(
        val groupsLevelAttrs: CascadedAttrs,
        val tags: Map<String, ParsedTagDef>,
        val instrumentEffects: List<ParsedEffectDef>,
        val groups: List<ParsedGroupDef>,
        val samples: List<ParsedSampleDef>,
        val midiCcs: List<ParsedMidiCc>,
        val modulators: List<ParsedModulator>,
        val ui: DecentUiDefinition
    )

    // =========================================================================
    // XML PULL PARSER IMPLEMENTATION
    // =========================================================================

    private fun parseDecentPresetXml(
        rawXml: String,
        presetNameFallback: String,
        sourceContainerPath: String,
        presetBasePath: String,
        isZipLibrary: Boolean
    ): ParsedDecentPreset? {
        val cleanXml = sanitizeDecentXml(rawXml)
        return try {
            val parser = createPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(cleanXml))

            var groupsAttrs = CascadedAttrs()
            val tagDefs = LinkedHashMap<String, ParsedTagDef>()
            val instEffects = ArrayList<ParsedEffectDef>()
            val parsedGroups = ArrayList<ParsedGroupDef>()
            val parsedSamples = ArrayList<ParsedSampleDef>()
            val midiCcs = ArrayList<ParsedMidiCc>()
            val modulators = ArrayList<ParsedModulator>()

            // UI parser state
            var uiWidth = 812f
            var uiHeight = 375f
            var uiBgImage = ""
            var uiBgColor = 0xFF141821L
            val uiTabs = ArrayList<DecentUiTab>()
            val keyboardColors = ArrayList<DecentKeyboardColor>()

            // Active context trackers
            var inUi = false
            var inGroups = false
            var inMidi = false
            var inModulators = false
            var inEffects = false
            var inKeyboard = false

            var currentGroupIdx = -1
            var currentGroupName = ""
            var currentGroupAttrs: CascadedAttrs? = null
            var currentGroupEffects: MutableList<ParsedEffectDef>? = null

            var currentTabName = "Main"
            var currentTabBgImage = ""
            var currentTabBgColor: Long? = null
            var currentTabControls: MutableList<DecentUiControl>? = null

            var controlCounter = 0
            var currentControl: DecentUiControl? = null
            var currentControlBindings: MutableList<DecentBinding>? = null
            var currentButtonStates: MutableList<DecentButtonState>? = null
            var currentStateDraft: DecentButtonState? = null
            var currentStateBindings: MutableList<DecentBinding>? = null
            var currentMenuOptions: MutableList<DecentMenuOption>? = null
            var currentOptionDraft: DecentMenuOption? = null
            var currentOptionBindings: MutableList<DecentBinding>? = null

            var currentMidiCcNum = -1
            var currentMidiBindings: MutableList<DecentBinding>? = null

            var currentModulator: ParsedModulator? = null
            var currentModBindings: MutableList<DecentBinding>? = null

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name?.lowercase(Locale.ROOT) ?: ""
                        val attrs = readAttrsMap(parser)

                        when (tag) {
                            "ui" -> {
                                inUi = true
                                uiWidth = attrs["width"]?.toFloatOrNull()?.takeIf { it > 40f } ?: 812f
                                uiHeight = attrs["height"]?.toFloatOrNull()?.takeIf { it > 40f } ?: 375f
                                uiBgImage = normalizePath(attrs["bgimage"].orEmpty())
                                attrs["bgcolor"]?.let { uiBgColor = DecentValueParsers.parseColorArgb(it, uiBgColor) }
                            }

                            "tab" -> {
                                if (inUi) {
                                    currentTabName = attrs["name"]?.trim()?.ifBlank { "Tab ${uiTabs.size + 1}" }
                                        ?: "Tab ${uiTabs.size + 1}"
                                    currentTabBgImage = normalizePath(attrs["bgimage"].orEmpty())
                                    currentTabBgColor = attrs["bgcolor"]?.let { DecentValueParsers.parseColorArgb(it) }
                                    currentTabControls = ArrayList()
                                }
                            }

                            "keyboard" -> {
                                if (inUi) inKeyboard = true
                            }

                            "color" -> {
                                if (inKeyboard) {
                                    val lo = DecentValueParsers.parseNote(attrs["lonote"], 0).coerceIn(0, 127)
                                    val hi = DecentValueParsers.parseNote(attrs["hinote"], lo).coerceIn(0, 127)
                                    val col = DecentValueParsers.parseColorArgb(attrs["color"], 0xFF38BDF8L)
                                    keyboardColors.add(DecentKeyboardColor(minOf(lo, hi), maxOf(lo, hi), col))
                                }
                            }

                            "labeled-knob", "control", "button", "menu", "label", "image" -> {
                                if (inUi) {
                                    if (currentTabControls == null) {
                                        currentTabName = "Main"
                                        currentTabControls = ArrayList()
                                    }
                                    val ctrl = buildUiControlDraft(tag, attrs, ++controlCounter)
                                    currentControl = ctrl
                                    currentControlBindings = ArrayList()
                                    if (tag == "button") currentButtonStates = ArrayList()
                                    if (tag == "menu") currentMenuOptions = ArrayList()
                                }
                            }

                            "state" -> {
                                if (inUi && currentControl?.kind == DecentControlKind.BUTTON) {
                                    currentStateDraft = DecentButtonState(
                                        name = attrs["name"]?.trim().orEmpty(),
                                        mainImage = normalizePath(attrs["mainimage"].orEmpty()),
                                        hoverImage = normalizePath(attrs["hoverimage"].orEmpty()),
                                        clickImage = normalizePath(attrs["clickimage"].orEmpty())
                                    )
                                    currentStateBindings = ArrayList()
                                }
                            }

                            "option" -> {
                                if (inUi && currentControl?.kind == DecentControlKind.MENU) {
                                    currentOptionDraft = DecentMenuOption(
                                        name = attrs["name"]?.trim().orEmpty()
                                    )
                                    currentOptionBindings = ArrayList()
                                }
                            }

                            "binding" -> {
                                val binding = parseBinding(attrs)
                                when {
                                    currentStateBindings != null -> currentStateBindings.add(binding)
                                    currentOptionBindings != null -> currentOptionBindings.add(binding)
                                    currentControlBindings != null -> currentControlBindings.add(binding)
                                    currentMidiBindings != null -> currentMidiBindings.add(binding)
                                    currentModBindings != null -> currentModBindings.add(binding)
                                }
                            }

                            "tags" -> Unit

                            "tag" -> {
                                val name = attrs["name"]?.trim()?.lowercase(Locale.ROOT).orEmpty()
                                if (name.isNotEmpty()) {
                                    val poly = attrs["polyphony"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                                    val volLin = DecentValueParsers.parseVolumeLinear(attrs["volume"], 1f)
                                    val en = !DecentValueParsers.isFalse(attrs["enabled"])
                                    tagDefs[name] = ParsedTagDef(name, poly, volLin, en)
                                }
                            }

                            "effects" -> {
                                inEffects = true
                            }

                            "effect" -> {
                                if (inEffects) {
                                    val isGroupEff = currentGroupAttrs != null
                                    val targetList = if (isGroupEff) currentGroupEffects!! else instEffects
                                    val eff = parseEffectDef(
                                        attrs = attrs,
                                        index = targetList.size,
                                        level = if (isGroupEff) "group" else "instrument",
                                        groupIndex = if (isGroupEff) currentGroupIdx else -1
                                    )
                                    targetList.add(eff)
                                }
                            }

                            "groups" -> {
                                inGroups = true
                                groupsAttrs = applyCascadeAttrs(CascadedAttrs(), attrs)
                            }

                            "group" -> {
                                if (inGroups) {
                                    currentGroupIdx = parsedGroups.size
                                    currentGroupName = attrs["name"]?.trim()?.ifBlank { "Group ${currentGroupIdx + 1}" }
                                        ?: "Group ${currentGroupIdx + 1}"
                                    currentGroupAttrs = applyCascadeAttrs(groupsAttrs, attrs)
                                    currentGroupEffects = ArrayList()
                                }
                            }

                            "sample" -> {
                                val parentAttrs = currentGroupAttrs ?: groupsAttrs
                                val gIdx = if (currentGroupIdx >= 0) currentGroupIdx else {
                                    // Direct <sample> under <groups> without explicit <group>
                                    if (parsedGroups.isEmpty()) {
                                        parsedGroups.add(ParsedGroupDef(0, presetNameFallback, groupsAttrs, emptyList()))
                                    }
                                    0
                                }
                                val sampleAttrs = applyCascadeAttrs(parentAttrs, attrs)
                                if (sampleAttrs.path.isNotBlank()) {
                                    parsedSamples.add(ParsedSampleDef(gIdx, sampleAttrs))
                                }
                            }

                            "midi" -> inMidi = true

                            "cc" -> {
                                if (inMidi) {
                                    currentMidiCcNum = attrs["number"]?.toIntOrNull() ?: -1
                                    currentMidiBindings = ArrayList()
                                }
                            }

                            "modulators" -> inModulators = true

                            "lfo", "envelope" -> {
                                if (inModulators) {
                                    val freq = attrs["frequency"]?.toFloatOrNull()?.coerceIn(0.05f, 30f) ?: 4.5f
                                    val amt = attrs["modamount"]?.toFloatOrNull()?.coerceIn(0f, 4f) ?: 1f
                                    val a = attrs["attack"]?.toFloatOrNull()?.coerceIn(0.001f, 15f) ?: 0.01f
                                    val d = attrs["decay"]?.toFloatOrNull()?.coerceIn(0.004f, 20f) ?: 0.5f
                                    val s = attrs["sustain"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f
                                    val r = attrs["release"]?.toFloatOrNull()?.coerceIn(0.004f, 20f) ?: 0.3f
                                    currentModulator = ParsedModulator(tag, freq, amt, a, d, s, r, emptyList())
                                    currentModBindings = ArrayList()
                                }
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        val tag = parser.name?.lowercase(Locale.ROOT) ?: ""
                        when (tag) {
                            "state" -> {
                                val draft = currentStateDraft
                                if (draft != null) {
                                    currentButtonStates?.add(draft.copy(bindings = currentStateBindings.orEmpty().toList()))
                                }
                                currentStateDraft = null
                                currentStateBindings = null
                            }

                            "option" -> {
                                val draft = currentOptionDraft
                                if (draft != null) {
                                    currentMenuOptions?.add(draft.copy(bindings = currentOptionBindings.orEmpty().toList()))
                                }
                                currentOptionDraft = null
                                currentOptionBindings = null
                            }

                            "labeled-knob", "control", "button", "menu", "label", "image" -> {
                                val draft = currentControl
                                if (draft != null) {
                                    val finalized = draft.copy(
                                        bindings = currentControlBindings.orEmpty().toList(),
                                        buttonStates = currentButtonStates.orEmpty().toList(),
                                        menuOptions = currentMenuOptions.orEmpty().toList()
                                    )
                                    currentTabControls?.add(finalized)
                                }
                                currentControl = null
                                currentControlBindings = null
                                currentButtonStates = null
                                currentMenuOptions = null
                            }

                            "tab" -> {
                                val ctrls = currentTabControls
                                if (ctrls != null) {
                                    uiTabs.add(
                                        DecentUiTab(
                                            name = currentTabName,
                                            bgImage = currentTabBgImage,
                                            bgColorArgb = currentTabBgColor,
                                            controls = ctrls.toList()
                                        )
                                    )
                                }
                                currentTabControls = null
                                currentTabBgImage = ""
                                currentTabBgColor = null
                            }

                            "keyboard" -> inKeyboard = false

                            "ui" -> {
                                // Flush implicit tab if controls were placed directly inside <ui>
                                val orphan = currentTabControls
                                if (orphan != null && orphan.isNotEmpty()) {
                                    uiTabs.add(
                                        DecentUiTab(
                                            name = currentTabName,
                                            bgImage = currentTabBgImage,
                                            bgColorArgb = currentTabBgColor,
                                            controls = orphan.toList()
                                        )
                                    )
                                }
                                currentTabControls = null
                                inUi = false
                            }

                            "effects" -> inEffects = false

                            "group" -> {
                                val gAttrs = currentGroupAttrs
                                if (gAttrs != null && currentGroupIdx >= 0) {
                                    parsedGroups.add(
                                        ParsedGroupDef(
                                            index = currentGroupIdx,
                                            name = currentGroupName,
                                            attrs = gAttrs,
                                            effects = currentGroupEffects.orEmpty().toList()
                                        )
                                    )
                                }
                                currentGroupIdx = -1
                                currentGroupAttrs = null
                                currentGroupEffects = null
                            }

                            "groups" -> inGroups = false

                            "cc" -> {
                                if (currentMidiCcNum in 0..127 && !currentMidiBindings.isNullOrEmpty()) {
                                    midiCcs.add(ParsedMidiCc(currentMidiCcNum, currentMidiBindings.toList()))
                                }
                                currentMidiCcNum = -1
                                currentMidiBindings = null
                            }

                            "midi" -> inMidi = false

                            "lfo", "envelope" -> {
                                val m = currentModulator
                                if (m != null) {
                                    modulators.add(m.copy(bindings = currentModBindings.orEmpty().toList()))
                                }
                                currentModulator = null
                                currentModBindings = null
                            }

                            "modulators" -> inModulators = false
                        }
                    }
                }
                eventType = parser.next()
            }

            val uiDef = DecentUiDefinition(
                width = uiWidth,
                height = uiHeight,
                bgImage = uiBgImage,
                bgColorArgb = uiBgColor,
                tabs = uiTabs.toList(),
                keyboardColors = keyboardColors.toList(),
                sourceContainerPath = sourceContainerPath,
                presetBasePath = presetBasePath,
                isZipLibrary = isZipLibrary
            )

            ParsedDecentPreset(
                groupsLevelAttrs = groupsAttrs,
                tags = tagDefs,
                instrumentEffects = instEffects,
                groups = parsedGroups,
                samples = parsedSamples,
                midiCcs = midiCcs,
                modulators = modulators,
                ui = uiDef
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun readAttrsMap(parser: XmlPullParser): Map<String, String> {
        val count = parser.attributeCount
        if (count <= 0) return emptyMap()
        val map = HashMap<String, String>(count * 2)
        for (i in 0 until count) {
            val k = parser.getAttributeName(i)?.lowercase(Locale.ROOT) ?: continue
            val v = parser.getAttributeValue(i) ?: ""
            if (!map.containsKey(k)) {
                map[k] = v
            }
        }
        return map
    }

    private fun applyCascadeAttrs(parent: CascadedAttrs, attrs: Map<String, String>): CascadedAttrs {
        if (attrs.isEmpty()) return parent
        val path = attrs["path"]?.let { normalizePath(it) }?.ifBlank { parent.path } ?: parent.path

        val loNote = attrs["lonote"]?.let { DecentValueParsers.parseNote(it, parent.loNote) } ?: parent.loNote
        val hiNote = attrs["hinote"]?.let { DecentValueParsers.parseNote(it, parent.hiNote) } ?: parent.hiNote
        val rootNote = attrs["rootnote"]?.let { DecentValueParsers.parseNote(it, parent.rootNote) } ?: parent.rootNote

        val loVel = attrs["lovel"]?.trim()?.toIntOrNull()?.coerceIn(0, 127) ?: parent.loVel
        val hiVel = attrs["hivel"]?.trim()?.toIntOrNull()?.coerceIn(0, 127) ?: parent.hiVel

        // Cascade tuning additively across <groups> -> <group> -> <sample>
        val addTuning = (attrs["globaltuning"]?.toFloatOrNull() ?: 0f) +
            (attrs["grouptuning"]?.toFloatOrNull() ?: 0f) +
            (attrs["tuning"]?.toFloatOrNull() ?: 0f)
        val tuningSt = parent.tuningSemitones + addTuning

        // Cascade volume additively in dB across <groups> -> <group> -> <sample>
        val addVolDb = attrs["volume"]?.let { DecentValueParsers.parseVolumeDb(it, 0f) } ?: 0f
        val volDb = (parent.volumeDb + addVolDb).coerceIn(-96f, 24f)

        // Pan in Decent Sampler is -100..+100 (or -1..+1 in rare presets)
        val pan = attrs["pan"]?.trim()?.toFloatOrNull()?.let { p ->
            val norm = if (abs(p) > 1.5f) p / 100f else p
            (parent.pan + norm).coerceIn(-1f, 1f)
        } ?: parent.pan

        val ampVelTrack = attrs["ampveltrack"]?.trim()?.toFloatOrNull()?.coerceIn(0f, 1f) ?: parent.ampVelTrack
        val pitchKeyTrack = attrs["pitchkeytrack"]?.trim()?.toFloatOrNull()?.coerceIn(0f, 2f) ?: parent.pitchKeyTrack

        val start = parseRoundedInt(attrs["start"], parent.start).coerceAtLeast(0)
        val end = parseRoundedInt(attrs["end"], parent.end)

        val loopEnabled = when {
            attrs.containsKey("loopenabled") -> DecentValueParsers.isTrue(attrs["loopenabled"])
            else -> parent.loopEnabled
        }
        val loopStart = parseRoundedInt(attrs["loopstart"], parent.loopStart)
        val loopEnd = parseRoundedInt(attrs["loopend"], parent.loopEnd)
        val loopCrossfade = parseRoundedInt(attrs["loopcrossfade"], parent.loopCrossfade).coerceAtLeast(0)

        val ampEnvEnabled = when {
            attrs.containsKey("ampenvenabled") -> !DecentValueParsers.isFalse(attrs["ampenvenabled"])
            else -> parent.ampEnvEnabled
        }

        val attackSec = attrs["attack"]?.trim()?.toFloatOrNull()?.coerceIn(0.001f, 20f) ?: parent.attackSec
        val decaySec = attrs["decay"]?.trim()?.toFloatOrNull()?.coerceIn(0.004f, 30f) ?: parent.decaySec
        val sustainLevel = attrs["sustain"]?.trim()?.toFloatOrNull()?.coerceIn(0f, 1f) ?: parent.sustainLevel
        val releaseSec = attrs["release"]?.trim()?.toFloatOrNull()?.coerceIn(0.004f, 30f) ?: parent.releaseSec

        val trigger = attrs["trigger"]?.trim()?.lowercase(Locale.ROOT)?.let {
            when (it) {
                "release" -> TriggerMode.RELEASE
                "first" -> TriggerMode.FIRST
                "legato" -> TriggerMode.LEGATO
                else -> TriggerMode.ATTACK
            }
        } ?: parent.trigger

        val seqMode = attrs["seqmode"]?.trim()?.lowercase(Locale.ROOT)?.let {
            when (it) {
                "round_robin" -> RoundRobinMode.SEQUENTIAL
                "random" -> RoundRobinMode.RANDOM
                "true_random" -> RoundRobinMode.TRUE_RANDOM
                else -> RoundRobinMode.NONE
            }
        } ?: parent.seqMode

        val seqLength = attrs["seqlength"]?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: parent.seqLength
        val seqPosition = attrs["seqposition"]?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: parent.seqPosition

        val mergedTags = attrs["tags"]?.let { raw ->
            val added = splitTags(raw)
            if (added.isEmpty()) parent.tags else parent.tags + added
        } ?: parent.tags

        val mergedSilencedBy = attrs["silencedbytags"]?.let { raw ->
            val added = splitTags(raw)
            if (added.isEmpty()) parent.silencedByTags else parent.silencedByTags + added
        } ?: parent.silencedByTags

        val silencingMode = attrs["silencingmode"]?.trim()?.lowercase(Locale.ROOT)?.let {
            if (it == "normal") OffMode.NORMAL else OffMode.FAST
        } ?: parent.silencingMode

        val silencingDecay = attrs["silencingdecay"]?.trim()?.toFloatOrNull()?.coerceIn(0.002f, 5f)
            ?: parent.silencingDecaySec

        val glideTime = attrs["glidetime"]?.trim()?.toFloatOrNull()?.coerceIn(0f, 10f) ?: parent.glideTimeSec
        val glideMode = attrs["glidemode"]?.trim()?.lowercase(Locale.ROOT)?.ifBlank { parent.glideMode }
            ?: parent.glideMode

        val enabled = when {
            attrs.containsKey("enabled") -> !DecentValueParsers.isFalse(attrs["enabled"])
            else -> parent.enabled
        }

        return CascadedAttrs(
            path = path,
            loNote = loNote,
            hiNote = hiNote,
            rootNote = rootNote,
            loVel = loVel,
            hiVel = hiVel,
            tuningSemitones = tuningSt,
            volumeDb = volDb,
            pan = pan,
            ampVelTrack = ampVelTrack,
            pitchKeyTrack = pitchKeyTrack,
            start = start,
            end = end,
            loopEnabled = loopEnabled,
            loopStart = loopStart,
            loopEnd = loopEnd,
            loopCrossfade = loopCrossfade,
            ampEnvEnabled = ampEnvEnabled,
            attackSec = attackSec,
            decaySec = decaySec,
            sustainLevel = sustainLevel,
            releaseSec = releaseSec,
            trigger = trigger,
            seqMode = seqMode,
            seqLength = seqLength,
            seqPosition = seqPosition,
            tags = mergedTags,
            silencedByTags = mergedSilencedBy,
            silencingMode = silencingMode,
            silencingDecaySec = silencingDecay,
            glideTimeSec = glideTime,
            glideMode = glideMode,
            enabled = enabled
        )
    }

    private fun parseEffectDef(
        attrs: Map<String, String>,
        index: Int,
        level: String,
        groupIndex: Int
    ): ParsedEffectDef {
        val type = attrs["type"]?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val enabled = !DecentValueParsers.isFalse(attrs["enabled"])
        val tags = splitTags(attrs["tags"].orEmpty())
        val freq = attrs["frequency"]?.trim()?.toFloatOrNull()?.coerceIn(20f, 22000f) ?: 20000f
        val res = attrs["resonance"]?.trim()?.toFloatOrNull()?.coerceIn(0.5f, 12f) ?: 0.707f
        val levelUnit = attrs["levelunit"]?.trim()?.lowercase(Locale.ROOT) ?: "linear"
        val rawLevel = attrs["level"]?.trim()
        val gainLin = when {
            rawLevel.isNullOrEmpty() -> 1f
            levelUnit == "db" || rawLevel.lowercase(Locale.ROOT).endsWith("db") -> {
                val db = rawLevel.lowercase(Locale.ROOT).removeSuffix("db").trim().toFloatOrNull() ?: 0f
                DecentValueParsers.dbToLinear(db)
            }
            else -> DecentValueParsers.parseVolumeLinear(rawLevel, 1f)
        }
        val wet = (attrs["wetlevel"] ?: attrs["mix"])?.trim()?.toFloatOrNull()?.coerceIn(0f, 1f)
            ?: if (type == "reverb" || type == "convolution") 0.25f else 0f
        val room = attrs["roomsize"]?.trim()?.toFloatOrNull()?.coerceIn(0.05f, 1f) ?: 0.55f
        val damp = attrs["damping"]?.trim()?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.45f
        val rawDrive = (attrs["drive"] ?: attrs["driveboost"])?.trim()?.toFloatOrNull() ?: 0f
        val drive = if (rawDrive > 1.5f) (rawDrive / 10f).coerceIn(0f, 1f) else rawDrive.coerceIn(0f, 1f)

        return ParsedEffectDef(
            index = index,
            type = type,
            enabled = enabled,
            level = level,
            groupIndex = groupIndex,
            tags = tags,
            frequencyHz = freq,
            resonance = res,
            gainLinear = gainLin,
            wetLevel = wet,
            roomSize = room,
            damping = damp,
            drive = drive
        )
    }

    private fun buildUiControlDraft(
        tag: String,
        attrs: Map<String, String>,
        seqId: Int
    ): DecentUiControl {
        val style = attrs["style"]?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val kind = when (tag) {
            "labeled-knob" -> DecentControlKind.LABELED_KNOB
            "button" -> DecentControlKind.BUTTON
            "menu" -> DecentControlKind.MENU
            "label" -> DecentControlKind.LABEL
            "image" -> DecentControlKind.IMAGE
            else -> when (style) {
                "linear_vertical", "linear_bar_vertical" -> DecentControlKind.LINEAR_VERTICAL
                "linear_horizontal", "linear_bar_horizontal" -> DecentControlKind.LINEAR_HORIZONTAL
                "custom_skin_vertical_drag" -> DecentControlKind.CUSTOM_SKIN_VERTICAL_DRAG
                "custom_skin_horizontal_drag" -> DecentControlKind.CUSTOM_SKIN_HORIZONTAL_DRAG
                else -> DecentControlKind.ROTARY
            }
        }

        val x = attrs["x"]?.trim()?.toFloatOrNull() ?: 0f
        val y = attrs["y"]?.trim()?.toFloatOrNull() ?: 0f
        val defaultW = when (kind) {
            DecentControlKind.MENU -> 120f
            DecentControlKind.LABEL -> 100f
            DecentControlKind.LINEAR_HORIZONTAL -> 140f
            DecentControlKind.LINEAR_VERTICAL -> 36f
            else -> 76f
        }
        val defaultH = when (kind) {
            DecentControlKind.MENU -> 32f
            DecentControlKind.LABEL -> 24f
            DecentControlKind.LINEAR_HORIZONTAL -> 32f
            DecentControlKind.LINEAR_VERTICAL -> 120f
            else -> 76f
        }
        val w = attrs["width"]?.trim()?.toFloatOrNull()?.takeIf { it > 0f } ?: defaultW
        val h = attrs["height"]?.trim()?.toFloatOrNull()?.takeIf { it > 0f } ?: defaultH

        val label = (attrs["label"] ?: attrs["text"] ?: attrs["parametername"]).orEmpty().trim()
        val paramName = (attrs["parametername"] ?: attrs["label"]).orEmpty().trim()
        val minVal = attrs["minvalue"]?.trim()?.toFloatOrNull() ?: 0f
        val maxVal = attrs["maxvalue"]?.trim()?.toFloatOrNull() ?: 1f
        val defaultVal = attrs["value"]?.trim()?.toFloatOrNull() ?: when (kind) {
            DecentControlKind.MENU -> 1f
            DecentControlKind.BUTTON -> 0f
            else -> minVal
        }

        val textColor = DecentValueParsers.parseColorArgb(attrs["textcolor"], 0xFFFFFFFFL)
        val fgColor = DecentValueParsers.parseColorArgb(attrs["trackforegroundcolor"], 0xFF38BDF8L)
        val bgColor = DecentValueParsers.parseColorArgb(attrs["trackbackgroundcolor"], 0xFF283042L)
        val textSize = attrs["textsize"]?.trim()?.toFloatOrNull()?.coerceIn(8f, 48f) ?: 14f
        val valueType = attrs["valuetype"]?.trim()?.lowercase(Locale.ROOT) ?: "float"

        val skinImage = normalizePath(attrs["customskinimage"].orEmpty())
        val skinFrames = attrs["customskinnumframes"]?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val skinOrient = attrs["customskinimageorientation"]?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it == "horizontal" || it == "vertical" } ?: "vertical"
        val imagePath = normalizePath((attrs["path"] ?: attrs["image"] ?: attrs["mainimage"]).orEmpty())

        return DecentUiControl(
            id = "ds_ctrl_$seqId",
            kind = kind,
            x = x,
            y = y,
            width = w,
            height = h,
            label = label,
            parameterName = paramName,
            minValue = minVal,
            maxValue = maxVal,
            defaultValue = defaultVal,
            textColorArgb = textColor,
            trackForegroundColorArgb = fgColor,
            trackBackgroundColorArgb = bgColor,
            textSize = textSize,
            valueType = valueType,
            customSkinImage = skinImage,
            customSkinNumFrames = skinFrames,
            customSkinImageOrientation = skinOrient,
            imagePath = imagePath
        )
    }

    private fun parseBinding(attrs: Map<String, String>): DecentBinding {
        val type = attrs["type"]?.trim()?.lowercase(Locale.ROOT)?.ifBlank { "amp" } ?: "amp"
        val level = attrs["level"]?.trim()?.lowercase(Locale.ROOT)?.ifBlank { "instrument" } ?: "instrument"
        val position = attrs["position"]?.trim()?.toIntOrNull()?.coerceAtLeast(0)
            ?: attrs["groupindex"]?.trim()?.toIntOrNull()?.coerceAtLeast(0)
            ?: attrs["effectindex"]?.trim()?.toIntOrNull()?.coerceAtLeast(0)
            ?: attrs["modulatorindex"]?.trim()?.toIntOrNull()?.coerceAtLeast(0)
            ?: 0
        val identifier = attrs["identifier"]?.trim().orEmpty()
        val tags = (attrs["tags"] ?: attrs["grouptags"] ?: attrs["effecttags"] ?: attrs["modulatortags"]).orEmpty().trim()
        val parameter = attrs["parameter"]?.trim().orEmpty()

        val translationStr = attrs["translation"]?.trim()?.lowercase(Locale.ROOT) ?: "linear"
        val translation = when (translationStr) {
            "fixed_value" -> DecentTranslationMode.FIXED_VALUE
            "table" -> DecentTranslationMode.TABLE
            else -> DecentTranslationMode.LINEAR
        }
        val factor = attrs["factor"]?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 1f
        val inMin = attrs["translationinputmin"]?.trim()?.toFloatOrNull()
        val inMax = attrs["translationinputmax"]?.trim()?.toFloatOrNull()
        val outMin = attrs["translationoutputmin"]?.trim()?.toFloatOrNull()
        val outMax = attrs["translationoutputmax"]?.trim()?.toFloatOrNull()
        val reversed = DecentValueParsers.isTrue(attrs["translationreversed"])
        val fixedVal = attrs["translationvalue"]?.trim().orEmpty()
        val tablePts = DecentValueParsers.parseTranslationTable(attrs["translationtable"])
        val enabled = !DecentValueParsers.isFalse(attrs["enabled"])
        val triggerOnLoad = !DecentValueParsers.isFalse(attrs["triggeronload"])

        return DecentBinding(
            type = type,
            level = level,
            position = position,
            identifier = identifier,
            tags = tags,
            parameter = parameter,
            translation = translation,
            factor = factor,
            inputMin = inMin,
            inputMax = inMax,
            outputMin = outMin,
            outputMax = outMax,
            reversed = reversed,
            fixedValue = fixedVal,
            tablePoints = tablePts,
            enabled = enabled,
            triggerOnLoad = triggerOnLoad
        )
    }

    // =========================================================================
    // ASSEMBLY INTO UNIFIED SAMPLER INSTRUMENT + RUNTIME CONTROL STATE
    // =========================================================================

    private fun assembleInstrument(
        parsed: ParsedDecentPreset,
        resolvedKeys: Array<String?>,
        decodedBuffers: Map<String, SampleBuffer>,
        libraryPath: String,
        bank: Int,
        preset: Int,
        presetDisplayName: String
    ): SamplerInstrument? {
        val groupDefs = if (parsed.groups.isEmpty()) {
            listOf(ParsedGroupDef(0, presetDisplayName, parsed.groupsLevelAttrs, emptyList()))
        } else {
            parsed.groups
        }

        // Map tag names to deterministic positive integer groupIds for choke / silencedByTags
        val tagToChokeId = HashMap<String, Int>()
        var nextChokeId = 1
        fun chokeIdForTag(tagName: String): Int =
            tagToChokeId.getOrPut(tagName) { nextChokeId++ }

        // Extract instrument-level effects defaults
        var instFilterType = SamplerFilterType.LP_2P
        var instFilterCutoffHz = 20000f
        var instFilterQ = 0.707f
        var instGainLinear = 1f
        var initReverbWet = 0f
        var initReverbRoom = 0.55f
        var initReverbDamp = 0.45f
        var initSatDrive = 0f

        val effectMetas = ArrayList<DecentEffectMeta>()
        for (eff in parsed.instrumentEffects) {
            effectMetas.add(
                DecentEffectMeta(
                    index = eff.index,
                    type = eff.type,
                    tags = eff.tags,
                    level = "instrument",
                    groupIndex = -1
                )
            )
            if (!eff.enabled) continue
            when (eff.type) {
                "lowpass", "lowpass_1pl" -> {
                    instFilterType = SamplerFilterType.LP_2P
                    instFilterCutoffHz = eff.frequencyHz
                    instFilterQ = eff.resonance
                }
                "lowpass_4pl" -> {
                    instFilterType = SamplerFilterType.LP_4P
                    instFilterCutoffHz = eff.frequencyHz
                    instFilterQ = eff.resonance
                }
                "highpass" -> {
                    instFilterType = SamplerFilterType.HP_2P
                    instFilterCutoffHz = eff.frequencyHz
                    instFilterQ = eff.resonance
                }
                "bandpass", "peak" -> {
                    instFilterType = SamplerFilterType.BP_2P
                    instFilterCutoffHz = eff.frequencyHz
                    instFilterQ = eff.resonance
                }
                "notch" -> {
                    instFilterType = SamplerFilterType.NOTCH
                    instFilterCutoffHz = eff.frequencyHz
                    instFilterQ = eff.resonance
                }
                "reverb", "convolution" -> {
                    initReverbWet = eff.wetLevel
                    initReverbRoom = eff.roomSize
                    initReverbDamp = eff.damping
                }
                "gain" -> {
                    instGainLinear *= eff.gainLinear
                }
                "wave_shaper" -> {
                    initSatDrive = maxOf(initSatDrive, eff.drive)
                }
                // Unsupported effects (phaser, chorus, delay, etc.) safely ignored
            }
        }

        // Convert <midi><cc> bindings to ModRoutes & initialCcValues
        val globalModRoutes = ArrayList<ModRoute>()
        val groupModRoutes = HashMap<Int, MutableList<ModRoute>>()
        val initialCcValues = LinkedHashMap<Int, Float>()
        val ccLabels = LinkedHashMap<Int, String>()

        for (ccDef in parsed.midiCcs) {
            val ccNum = ccDef.ccNumber
            val modSource = when (ccNum) {
                1 -> ModSource.CC1_MOD_WHEEL
                7 -> ModSource.CC7_VOLUME
                11 -> ModSource.CC11_EXPRESSION
                74 -> ModSource.CC74_BRIGHTNESS
                else -> ModSource.CUSTOM_CC
            }
            for (b in ccDef.bindings) {
                val p = b.parameter.trim().uppercase(Locale.ROOT)
                val dest: ModDestination
                val amount: Float
                when (p) {
                    "AMP_VOLUME", "GROUP_VOLUME", "TAG_VOLUME", "GLOBAL_VOLUME" -> {
                        dest = ModDestination.AMP_LINEAR_SCALE
                        amount = 1.0f
                        if (ccNum !in initialCcValues) initialCcValues[ccNum] = 1.0f
                        ccLabels.putIfAbsent(ccNum, "Dynamics")
                    }
                    "FX_FILTER_FREQUENCY" -> {
                        dest = ModDestination.FILTER_CUTOFF_CENTS
                        val loHz = (b.outputMin ?: 200f).coerceIn(40f, 20000f)
                        val hiHz = (b.outputMax ?: 18000f).coerceIn(40f, 20000f)
                        val octaves = (ln(maxOf(hiHz, loHz) / minOf(hiHz, loHz).coerceAtLeast(20f)) / ln(2.0)).toFloat()
                        amount = (if (b.reversed) -1f else 1f) * (octaves * 1200f).coerceIn(600f, 9600f)
                        ccLabels.putIfAbsent(ccNum, "Filter Cutoff")
                    }
                    "MOD_AMOUNT" -> {
                        dest = ModDestination.VIB_LFO_DEPTH
                        amount = 1.0f
                        ccLabels.putIfAbsent(ccNum, "Vibrato")
                    }
                    else -> continue
                }
                val route = ModRoute(
                    source = modSource,
                    destination = dest,
                    amount = amount,
                    ccNumber = ccNum,
                    bipolar = false
                )
                if (b.level.equals("group", ignoreCase = true) && b.position in groupDefs.indices) {
                    groupModRoutes.getOrPut(b.position) { ArrayList() }.add(route)
                } else {
                    globalModRoutes.add(route)
                }
            }
        }

        // Convert <modulators><lfo>/<envelope> into LfoSpec / modEnv
        var vibLfoSpec = LfoSpec.INACTIVE
        var modLfoSpec = LfoSpec.INACTIVE
        var modEnvSpec = EnvelopeSpec.DEFAULT_MOD
        var modEnvToFilterCents = 0f
        var modEnvToPitchCents = 0f

        for (mod in parsed.modulators) {
            if (mod.kind == "lfo") {
                var pitchCents = 0f
                var filterCents = 0f
                var volDb = 0f
                for (b in mod.bindings) {
                    val p = b.parameter.trim().uppercase(Locale.ROOT)
                    val span = ((b.outputMax ?: 1f) - (b.outputMin ?: 0f)) * mod.modAmount
                    when (p) {
                        "GLOBAL_TUNING", "GROUP_TUNING", "TUNING" -> {
                            pitchCents = (abs(span) * 100f).coerceIn(10f, 200f)
                        }
                        "FX_FILTER_FREQUENCY" -> {
                            filterCents = 1200f * mod.modAmount.coerceIn(0.1f, 3f)
                        }
                        "AMP_VOLUME", "GROUP_VOLUME" -> {
                            volDb = (abs(span) * 6f).coerceIn(0.5f, 12f)
                        }
                    }
                }
                if (pitchCents > 0f) {
                    vibLfoSpec = LfoSpec(
                        freqHz = mod.frequencyHz,
                        toPitchCents = pitchCents,
                        cc1ToPitchCents = pitchCents * 0.5f
                    )
                }
                if (filterCents > 0f || volDb > 0f) {
                    modLfoSpec = LfoSpec(
                        freqHz = mod.frequencyHz,
                        toFilterCents = filterCents,
                        toVolumeDb = volDb
                    )
                }
            } else if (mod.kind == "envelope") {
                modEnvSpec = EnvelopeSpec(
                    attackSec = mod.attackSec,
                    decaySec = mod.decaySec,
                    sustainLevel = mod.sustain,
                    releaseSec = mod.releaseSec
                )
                for (b in mod.bindings) {
                    val p = b.parameter.trim().uppercase(Locale.ROOT)
                    when (p) {
                        "FX_FILTER_FREQUENCY" -> modEnvToFilterCents = 2400f * mod.modAmount.coerceIn(0.1f, 3f)
                        "GLOBAL_TUNING", "GROUP_TUNING", "TUNING" -> modEnvToPitchCents = 200f * mod.modAmount.coerceIn(0.1f, 3f)
                    }
                }
            }
        }

        // Build SamplerGroup array & DecentGroupMeta list
        val samplerGroups = ArrayList<SamplerGroup>(groupDefs.size)
        val groupMetas = ArrayList<DecentGroupMeta>(groupDefs.size)
        val runtimeState = DecentRuntimeControlState(groupDefs.size)

        for (gDef in groupDefs) {
            val gAttrs = gDef.attrs
            val role = when (gAttrs.trigger) {
                TriggerMode.RELEASE, TriggerMode.RELEASE_KEY -> SamplerGroupRole.RELEASE
                TriggerMode.LEGATO -> SamplerGroupRole.LEGATO_INTERVAL
                else -> SamplerGroupRole.SUSTAIN
            }
            var polyCap = 0
            var tagVolMult = 1f
            var tagEnabled = true
            for (t in gAttrs.tags) {
                parsed.tags[t]?.let { td ->
                    if (td.polyphony > 0) polyCap = if (polyCap == 0) td.polyphony else minOf(polyCap, td.polyphony)
                    tagVolMult *= td.volumeLinear
                    if (!td.enabled) tagEnabled = false
                }
            }
            val groupId = gAttrs.tags.firstOrNull()?.let { chokeIdForTag(it) } ?: 0
            val offBy = gAttrs.silencedByTags.firstOrNull()?.let { chokeIdForTag(it) } ?: 0
            val initialEnabled = gAttrs.enabled && tagEnabled

            if (gDef.index in 0 until DecentRuntimeControlState.MAX_GROUPS) {
                runtimeState.groupEnabled[gDef.index] = initialEnabled
                runtimeState.groupVolumeScale[gDef.index] = 1.0f
            }

            samplerGroups.add(
                SamplerGroup(
                    index = gDef.index,
                    name = gDef.name,
                    role = role,
                    groupId = groupId,
                    offByGroup = offBy,
                    offMode = gAttrs.silencingMode,
                    offTimeSec = gAttrs.silencingDecaySec,
                    polyphonyLimit = polyCap,
                    roundRobinLength = gAttrs.seqLength,
                    roundRobinMode = gAttrs.seqMode,
                    volumeLinear = tagVolMult.coerceIn(0f, 4f),
                    pan = 0f,
                    muted = false,
                    solo = false
                )
            )
            groupMetas.add(
                DecentGroupMeta(
                    index = gDef.index,
                    name = gDef.name,
                    tags = gAttrs.tags,
                    initialVolumeLinear = DecentValueParsers.dbToLinear(gAttrs.volumeDb),
                    initialEnabled = initialEnabled
                )
            )
            // Also register group-level effects for binding lookups
            for (ge in gDef.effects) {
                effectMetas.add(
                    DecentEffectMeta(
                        index = ge.index,
                        type = ge.type,
                        tags = ge.tags,
                        level = "group",
                        groupIndex = gDef.index
                    )
                )
            }
        }

        // Auto-compute seqLength per overlapping RR bucket when seqMode != NONE and seqLength == 0
        val rrBuckets = LinkedHashMap<String, MutableList<Int>>()
        for (i in parsed.samples.indices) {
            val s = parsed.samples[i]
            if (s.attrs.seqMode != RoundRobinMode.NONE) {
                val bKey = "${s.groupIndex}|${s.attrs.loNote}|${s.attrs.hiNote}|${s.attrs.loVel}|${s.attrs.hiVel}"
                rrBuckets.getOrPut(bKey) { ArrayList() }.add(i)
            }
        }
        val autoSeqLen = IntArray(parsed.samples.size)
        val autoSeqPos = IntArray(parsed.samples.size)
        for (bucket in rrBuckets.values) {
            if (bucket.size > 1) {
                for ((ord, sampleIdx) in bucket.withIndex()) {
                    autoSeqLen[sampleIdx] = bucket.size
                    autoSeqPos[sampleIdx] = ord + 1
                }
            }
        }

        // Build SamplerRegion array
        val regions = ArrayList<SamplerRegion>(parsed.samples.size)
        for (i in parsed.samples.indices) {
            val key = resolvedKeys[i] ?: continue
            val buf = decodedBuffers[key] ?: continue
            val sDef = parsed.samples[i]
            val a = sDef.attrs
            val gDef = groupDefs.getOrNull(sDef.groupIndex)

            val loKey = minOf(a.loNote, a.hiNote).coerceIn(0, 127)
            val hiKey = maxOf(a.loNote, a.hiNote).coerceIn(loKey, 127)
            val rootKey = if (a.rootNote in 0..127) a.rootNote else loKey
            val loVel = minOf(a.loVel, a.hiVel).coerceIn(0, 127)
            val hiVel = maxOf(a.loVel, a.hiVel).coerceIn(loVel, 127)

            val totalFrames = buf.frameCount.coerceAtLeast(1)
            val startOff = a.start.coerceIn(0, (totalFrames - 1).coerceAtLeast(0))
            val endOff = if (a.end > startOff) a.end.coerceAtMost(totalFrames) else totalFrames

            val loopStart = when {
                a.loopStart in 0 until endOff -> a.loopStart
                buf.embeddedLoopStart in 0 until endOff -> buf.embeddedLoopStart
                else -> startOff
            }
            val loopEnd = when {
                a.loopEnd in (loopStart + 1)..endOff -> a.loopEnd
                buf.embeddedLoopEnd in (loopStart + 1)..endOff -> buf.embeddedLoopEnd
                else -> endOff
            }
            val loopMode = when {
                !a.ampEnvEnabled -> SampleLoopMode.ONE_SHOT
                a.loopEnabled && loopEnd > loopStart + 16 -> SampleLoopMode.LOOP_CONTINUOUS
                else -> SampleLoopMode.NO_LOOP
            }

            // Tuning: split tuningSemitones into coarseTune + fineTuneCents
            val totalCents = a.tuningSemitones * 100f
            val coarse = (totalCents / 100f).toInt()
            val fine = totalCents - coarse * 100f

            // Group-level filter override if group has its own filter effect
            var regFilterType = instFilterType
            var regFilterCutoff = instFilterCutoffHz
            var regFilterQ = instFilterQ
            var groupGainLinear = 1f
            if (gDef != null) {
                for (ge in gDef.effects) {
                    if (!ge.enabled) continue
                    when (ge.type) {
                        "lowpass", "lowpass_1pl" -> {
                            regFilterType = SamplerFilterType.LP_2P
                            regFilterCutoff = ge.frequencyHz
                            regFilterQ = ge.resonance
                        }
                        "lowpass_4pl" -> {
                            regFilterType = SamplerFilterType.LP_4P
                            regFilterCutoff = ge.frequencyHz
                            regFilterQ = ge.resonance
                        }
                        "highpass" -> {
                            regFilterType = SamplerFilterType.HP_2P
                            regFilterCutoff = ge.frequencyHz
                            regFilterQ = ge.resonance
                        }
                        "bandpass", "peak" -> {
                            regFilterType = SamplerFilterType.BP_2P
                            regFilterCutoff = ge.frequencyHz
                            regFilterQ = ge.resonance
                        }
                        "notch" -> {
                            regFilterType = SamplerFilterType.NOTCH
                            regFilterCutoff = ge.frequencyHz
                            regFilterQ = ge.resonance
                        }
                        "gain" -> groupGainLinear *= ge.gainLinear
                    }
                }
            }

            val effSeqLen = when {
                a.seqLength > 1 -> a.seqLength
                autoSeqLen[i] > 1 -> autoSeqLen[i]
                else -> 0
            }
            val effSeqPos = when {
                a.seqPosition > 0 -> a.seqPosition
                autoSeqPos[i] > 0 -> autoSeqPos[i]
                else -> 0
            }

            val groupId = a.tags.firstOrNull()?.let { chokeIdForTag(it) } ?: 0
            val offBy = a.silencedByTags.firstOrNull()?.let { chokeIdForTag(it) } ?: 0

            val regionRoutes = buildList {
                addAll(globalModRoutes)
                groupModRoutes[sDef.groupIndex]?.let { addAll(it) }
            }.toTypedArray()

            val attenLin = (DecentValueParsers.dbToLinear(a.volumeDb) * instGainLinear * groupGainLinear)
                .coerceIn(0f, 8f)

            regions.add(
                SamplerRegion(
                    groupIndex = sDef.groupIndex.coerceIn(0, samplerGroups.lastIndex),
                    loKey = loKey,
                    hiKey = hiKey,
                    rootKey = rootKey,
                    loVel = loVel,
                    hiVel = hiVel,
                    triggerMode = a.trigger,
                    seqLength = effSeqLen,
                    seqPosition = effSeqPos,
                    coarseTune = coarse,
                    fineTuneCents = fine,
                    scaleTuning = (a.pitchKeyTrack * 100f).coerceIn(0f, 200f),
                    buffer = buf,
                    startOffset = startOff,
                    endOffset = endOff,
                    loopStart = loopStart,
                    loopEnd = loopEnd,
                    loopMode = loopMode,
                    loopCrossfadeSamples = a.loopCrossfade.coerceAtLeast(0),
                    attenuationLinear = attenLin,
                    pan = a.pan.coerceIn(-1f, 1f),
                    ampVelTrack = a.ampVelTrack.coerceIn(0f, 1f),
                    ampEnv = EnvelopeSpec(
                        attackSec = a.attackSec,
                        decaySec = a.decaySec,
                        sustainLevel = a.sustainLevel,
                        releaseSec = a.releaseSec
                    ),
                    modEnv = modEnvSpec,
                    modEnvToFilterCents = modEnvToFilterCents,
                    modEnvToPitchCents = modEnvToPitchCents,
                    filterType = regFilterType,
                    filterCutoffHz = regFilterCutoff,
                    filterResonanceQ = regFilterQ,
                    modLfo = modLfoSpec,
                    vibLfo = vibLfoSpec,
                    groupId = groupId,
                    offByGroup = offBy,
                    offMode = a.silencingMode,
                    offTimeSec = a.silencingDecaySec,
                    modRoutes = regionRoutes
                )
            )
        }

        if (regions.isEmpty()) return null

        // Initialize DecentRuntimeControlState with parsed FX defaults & glide time
        runtimeState.reverbWetLevel = initReverbWet
        runtimeState.reverbRoomSize = initReverbRoom
        runtimeState.reverbDamping = initReverbDamp
        runtimeState.saturationDrive = initSatDrive
        runtimeState.glideTimeSec = parsed.groupsLevelAttrs.glideTimeSec

        val runtimeInfo = DecentPresetRuntimeInfo(
            groups = groupMetas,
            effects = effectMetas,
            baseInstrumentVolumeLinear = instGainLinear
        )

        // Apply all initial UI control values so default knob/button/menu states take immediate effect!
        val initialControlValues = DecentBindingRouter.applyInitialControlValues(
            ui = parsed.ui,
            runtimeInfo = runtimeInfo,
            state = runtimeState
        )

        // Register UI bundle for DecentSamplerPanel & KeyMapStripCard keyboard colors
        val bundle = DecentLoadedUiBundle(
            libraryPath = libraryPath,
            bank = bank,
            preset = preset,
            ui = parsed.ui,
            runtimeInfo = runtimeInfo,
            runtimeState = runtimeState,
            controlValues = initialControlValues
        )
        DecentUiRegistry.register(bundle)

        val meta = SamplerInstrumentMetadata(
            name = presetDisplayName,
            category = "Decent Sampler",
            creator = "Decent Sampler",
            description = ""
        )

        return SamplerInstrument.build(
            libraryPath = libraryPath,
            bank = bank,
            preset = preset,
            presetName = presetDisplayName,
            formatTag = "DS",
            groups = samplerGroups.toTypedArray(),
            regions = regions.toTypedArray(),
            initialCcValues = initialCcValues,
            ccLabels = ccLabels,
            metadata = meta,
            decentRuntimeState = runtimeState
        )
    }

    // =========================================================================
    // AUDIO LOADING (ZERO-UNPACK STORED WAV DFD + DEFLATED/FLAC/OGG/AIFF)
    // =========================================================================

    private fun loadZipSample(
        zipFile: File,
        entryName: String,
        methodAndSize: Pair<Int, Long>?,
        storedSlice: MultisampleLoader.StoredZipSlice?,
        preloadFrames: Int
    ): SampleBuffer? {
        val lower = entryName.lowercase(Locale.ROOT)
        val isWav = lower.endsWith(".wav") || lower.endsWith(".wave")
        val isAiff = lower.endsWith(".aif") || lower.endsWith(".aiff") || lower.endsWith(".aifc")
        val isCompressed = lower.endsWith(".flac") || lower.endsWith(".ogg") || lower.endsWith(".oga")

        // 1. ZERO-UNPACK DFD PATH for STORED WAV inside `.dslibrary`!
        if (isWav && storedSlice != null) {
            MultisampleLoader.decodeStoredWavSliceForSampler(
                zipFile = zipFile,
                entryOffset = storedSlice.dataOffset,
                entrySize = storedSlice.dataSize,
                preloadFrames = preloadFrames
            )?.let { return it }
        }

        return try {
            ZipFile(zipFile).use { zip ->
                val ze = zip.getEntry(entryName) ?: return null
                val uncompSize = methodAndSize?.second ?: ze.size

                when {
                    isWav -> {
                        val cachedWav = cacheFileForZipEntry(zipFile, entryName, "wav")
                        if (!cachedWav.exists() || cachedWav.length() < 44L) {
                            extractZipEntryAtomic(zip, ze, cachedWav)
                        }
                        SamplerDfdDiskCache.touchAndEnforceBudget(cachedWav)
                        WavSampleDecoder.decodeForSampler(cachedWav, preloadFrames)
                    }

                    isAiff -> {
                        val shortLimit = preloadFrames.toLong() * 8L + 8192L
                        if (uncompSize in 40L..shortLimit) {
                            val bytes = zip.getInputStream(ze).use { it.readBytes() }
                            decodeAiffBytes(bytes, null, preloadFrames)
                        } else {
                            val bytes = zip.getInputStream(ze).use { it.readBytes() }
                            val spillWav = cacheFileForZipEntry(zipFile, entryName, "wav")
                            decodeAiffBytes(bytes, spillWav, preloadFrames)
                        }
                    }

                    isCompressed -> {
                        val ext = lower.substringAfterLast('.', "flac")
                        val cachedSrc = cacheFileForZipEntry(zipFile, entryName, ext)
                        if (!cachedSrc.exists() || cachedSrc.length() < 16L) {
                            extractZipEntryAtomic(zip, ze, cachedSrc)
                        }
                        SamplerDfdDiskCache.touchAndEnforceBudget(cachedSrc)
                        AndroidAudioSampleDecoder.decodeCompressedFileForSampler(cachedSrc, preloadFrames)
                    }

                    else -> {
                        val cachedWav = cacheFileForZipEntry(zipFile, entryName, "wav")
                        if (!cachedWav.exists() || cachedWav.length() < 44L) {
                            extractZipEntryAtomic(zip, ze, cachedWav)
                        }
                        WavSampleDecoder.decodeForSampler(cachedWav, preloadFrames)
                    }
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun loadFsSample(file: File, preloadFrames: Int): SampleBuffer? {
        val ext = file.extension.lowercase(Locale.ROOT)
        return when (ext) {
            "wav", "wave" -> WavSampleDecoder.decodeForSampler(file, preloadFrames)
            "flac", "ogg", "oga" -> AndroidAudioSampleDecoder.decodeCompressedFileForSampler(file, preloadFrames)
            "aif", "aiff", "aifc" -> {
                try {
                    val bytes = file.readBytes()
                    val spillWav = cacheFileForFsEntry(file, "wav")
                    decodeAiffBytes(bytes, spillWav, preloadFrames)
                } catch (_: Throwable) {
                    null
                }
            }
            else -> WavSampleDecoder.decodeForSampler(file, preloadFrames)
        }
    }

    /**
     * Pure-Kotlin AIFF / AIFC PCM decoder (8/16/24-bit big-endian PCM + `COMM` 80-bit IEEE
     * extended sample rate + `MARK`/`INST` loop points). Short samples stay in RAM; long samples
     * spill cleanly to a cached 16-bit WAV in [SamplerDfdDiskCache] for DFD streaming!
     */
    internal fun decodeAiffBytes(
        bytes: ByteArray,
        dfdSpillWavFile: File?,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        if (bytes.size < 46) return null
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "FORM") return null
        val formType = String(bytes, 8, 4, Charsets.US_ASCII)
        if (formType != "AIFF" && formType != "AIFC") return null

        var numChannels = 0
        var numSampleFrames = 0
        var sampleSizeBits = 0
        var sampleRate = 44100
        var isLittleEndianSowt = false

        var ssndDataStart = -1
        var ssndDataLen = 0
        val markers = HashMap<Int, Int>() // markerId -> frame position
        var instLoopStartId = -1
        var instLoopEndId = -1

        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = readInt32BE(bytes, pos + 4)
            val chunkStart = pos + 8
            if (chunkSize < 0 || chunkStart > bytes.size) break
            val safeSize = chunkSize.coerceAtMost(bytes.size - chunkStart)

            when (id) {
                "COMM" -> {
                    if (safeSize >= 18) {
                        numChannels = readUInt16BE(bytes, chunkStart)
                        numSampleFrames = readInt32BE(bytes, chunkStart + 2)
                        sampleSizeBits = readUInt16BE(bytes, chunkStart + 6)
                        sampleRate = readIeeeExtended80(bytes, chunkStart + 8).roundToInt().coerceIn(8000, 192000)
                        if (formType == "AIFC" && safeSize >= 22) {
                            val compType = String(bytes, chunkStart + 18, 4, Charsets.US_ASCII)
                            if (compType == "sowt") {
                                isLittleEndianSowt = true
                            } else if (compType != "NONE" && compType != "twos") {
                                return null // Compressed non-PCM AIFC unsupported
                            }
                        }
                    }
                }

                "SSND" -> {
                    if (safeSize >= 8) {
                        val ssndOffset = readInt32BE(bytes, chunkStart).coerceAtLeast(0)
                        ssndDataStart = chunkStart + 8 + ssndOffset
                        ssndDataLen = (safeSize - 8 - ssndOffset).coerceAtLeast(0)
                    }
                }

                "MARK" -> {
                    if (safeSize >= 2) {
                        val numMarkers = readUInt16BE(bytes, chunkStart)
                        var mp = chunkStart + 2
                        val endLim = chunkStart + safeSize
                        for (m in 0 until numMarkers) {
                            if (mp + 7 > endLim) break
                            val markerId = readUInt16BE(bytes, mp)
                            val markerPos = readInt32BE(bytes, mp + 2)
                            val nameLen = bytes[mp + 6].toInt() and 0xFF
                            markers[markerId] = markerPos
                            mp += 7 + nameLen + ((nameLen + 1) and 1)
                        }
                    }
                }

                "INST" -> {
                    if (safeSize >= 14) {
                        val playMode = readUInt16BE(bytes, chunkStart + 8)
                        if (playMode != 0) {
                            instLoopStartId = readUInt16BE(bytes, chunkStart + 10)
                            instLoopEndId = readUInt16BE(bytes, chunkStart + 12)
                        }
                    }
                }
            }

            val next = chunkStart + chunkSize + (chunkSize and 1)
            if (next <= pos || next > bytes.size) break
            pos = next
        }

        if (numChannels !in 1..2 || ssndDataStart < 0 || ssndDataLen <= 0) return null
        val bytesPerSample = (sampleSizeBits + 7) / 8
        if (bytesPerSample !in 1..3) return null
        val frameBytes = bytesPerSample * numChannels
        val availFrames = ssndDataLen / frameBytes
        val totalFrames = (if (numSampleFrames > 0) minOf(numSampleFrames, availFrames) else availFrames)
            .coerceIn(0, MAX_SAMPLE_FRAMES)
        if (totalFrames <= 0) return null

        val loopStart = markers[instLoopStartId] ?: -1
        val loopEnd = markers[instLoopEndId] ?: -1

        // Decode big-endian (or sowt little-endian) PCM frames to 16-bit shorts
        val outL = ShortArray(totalFrames)
        val outR = if (numChannels == 2) ShortArray(totalFrames) else null
        var off = ssndDataStart
        for (f in 0 until totalFrames) {
            outL[f] = decodeAiffSample(bytes, off, bytesPerSample, isLittleEndianSowt)
            off += bytesPerSample
            if (outR != null) {
                outR[f] = decodeAiffSample(bytes, off, bytesPerSample, isLittleEndianSowt)
                off += bytesPerSample
            }
        }

        // If long sample and spill cache file provided, write 16-bit WAV once and stream via DFD!
        if (dfdSpillWavFile != null && totalFrames > preloadFrames && preloadFrames > 0) {
            try {
                if (!dfdSpillWavFile.exists() || dfdSpillWavFile.length() < 44L) {
                    writePcm16WavAtomic(dfdSpillWavFile, outL, outR, sampleRate)
                }
                SamplerDfdDiskCache.touchAndEnforceBudget(dfdSpillWavFile)
                val dfd = DfdSampleSource(
                    sourceFile = dfdSpillWavFile,
                    dataOffsetBytes = 44L,
                    totalFrames = totalFrames,
                    numChannels = numChannels,
                    bitsPerSample = 16,
                    isFloat = false,
                    preloadFrames = preloadFrames
                )
                return SampleBuffer(
                    dataL = outL.copyOf(preloadFrames),
                    dataR = outR?.copyOf(preloadFrames),
                    sampleRate = sampleRate,
                    embeddedLoopStart = loopStart,
                    embeddedLoopEnd = loopEnd,
                    dfdSource = dfd
                )
            } catch (_: Throwable) {
                // Fall back cleanly to in-RAM SampleBuffer
            }
        }

        return SampleBuffer(
            dataL = outL,
            dataR = outR,
            sampleRate = sampleRate,
            embeddedLoopStart = loopStart,
            embeddedLoopEnd = loopEnd
        )
    }

    private fun decodeAiffSample(buf: ByteArray, offset: Int, bytesPerSample: Int, littleEndian: Boolean): Short {
        return when (bytesPerSample) {
            1 -> (buf[offset].toInt() shl 8).toShort()
            2 -> if (littleEndian) {
                ((buf[offset].toInt() and 0xFF) or (buf[offset + 1].toInt() shl 8)).toShort()
            } else {
                ((buf[offset].toInt() shl 8) or (buf[offset + 1].toInt() and 0xFF)).toShort()
            }
            3 -> if (littleEndian) {
                ((buf[offset + 1].toInt() and 0xFF) or (buf[offset + 2].toInt() shl 8)).toShort()
            } else {
                ((buf[offset].toInt() shl 8) or (buf[offset + 1].toInt() and 0xFF)).toShort()
            }
            else -> 0
        }
    }

    private fun writePcm16WavAtomic(target: File, dataL: ShortArray, dataR: ShortArray?, sampleRate: Int) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        val channels = if (dataR != null) 2 else 1
        val frames = dataL.size
        val dataBytes = frames * channels * 2
        try {
            BufferedOutputStream(FileOutputStream(tmp), 32768).use { bos ->
                val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                hdr.put("RIFF".toByteArray(Charsets.US_ASCII))
                hdr.putInt(36 + dataBytes)
                hdr.put("WAVE".toByteArray(Charsets.US_ASCII))
                hdr.put("fmt ".toByteArray(Charsets.US_ASCII))
                hdr.putInt(16)
                hdr.putShort(1)
                hdr.putShort(channels.toShort())
                hdr.putInt(sampleRate)
                hdr.putInt(sampleRate * channels * 2)
                hdr.putShort((channels * 2).toShort())
                hdr.putShort(16)
                hdr.put("data".toByteArray(Charsets.US_ASCII))
                hdr.putInt(dataBytes)
                bos.write(hdr.array())

                val chunk = ByteArray(8192)
                var f = 0
                while (f < frames) {
                    var p = 0
                    while (f < frames && p + channels * 2 <= chunk.size) {
                        val sL = dataL[f].toInt()
                        chunk[p++] = (sL and 0xFF).toByte()
                        chunk[p++] = ((sL ushr 8) and 0xFF).toByte()
                        if (dataR != null) {
                            val sR = dataR[f].toInt()
                            chunk[p++] = (sR and 0xFF).toByte()
                            chunk[p++] = ((sR ushr 8) and 0xFF).toByte()
                        }
                        f++
                    }
                    bos.write(chunk, 0, p)
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            throw t
        }
    }

    // =========================================================================
    // PATH RESOLUTION & HELPERS
    // =========================================================================

    internal fun listZipPresetEntries(file: File): List<String> {
        if (!file.exists() || !file.isFile || file.length() < 22L) return emptyList()
        return try {
            val out = ArrayList<String>()
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val ze = entries.nextElement()
                    if (ze.isDirectory) continue
                    val norm = normalizePath(ze.name)
                    if (norm.startsWith("__MACOSX/", ignoreCase = true) ||
                        norm.substringAfterLast('/').startsWith("._")
                    ) continue
                    if (norm.lowercase(Locale.ROOT).endsWith(".dspreset")) {
                        out.add(ze.name)
                    }
                }
            }
            out.sortedBy { it.lowercase(Locale.ROOT) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    internal fun findPresetFilesInDir(dir: File): List<File> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.walkTopDown().maxDepth(4)
            .filter {
                it.isFile &&
                    it.extension.equals("dspreset", ignoreCase = true) &&
                    !it.name.startsWith("._")
            }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .toList()
    }

    private fun buildCaseInsensitiveFileIndex(baseDir: File): Map<String, File> {
        val map = HashMap<String, File>()
        val basePath = baseDir.absolutePath
        baseDir.walkTopDown().maxDepth(6).forEach { f ->
            if (f.isFile && !f.name.startsWith("._")) {
                val rel = f.absolutePath.removePrefix(basePath).replace('\\', '/').trimStart('/')
                map[rel.lowercase(Locale.ROOT)] = f
                map.putIfAbsent(f.name.lowercase(Locale.ROOT), f)
            }
        }
        return map
    }

    private fun resolveFsFile(rawPath: String, baseDir: File, index: Map<String, File>): File? {
        val norm = normalizePath(rawPath)
        val direct = File(baseDir, norm)
        if (direct.isFile) return direct
        val lower = norm.lowercase(Locale.ROOT)
        index[lower]?.let { return it }
        val fileNameOnly = lower.substringAfterLast('/')
        return index[fileNameOnly]
    }

    private fun resolveZipEntry(
        rawPath: String,
        presetBasePath: String,
        entryNameMap: Map<String, String>,
        entryCompMap: Map<String, Pair<Int, Long>>
    ): String? {
        val norm = normalizePath(rawPath)
        val candidates = ArrayList<String>(3)
        if (presetBasePath.isNotEmpty()) {
            candidates.add("$presetBasePath/$norm")
        }
        candidates.add(norm)
        for (c in candidates) {
            if (entryCompMap.containsKey(c)) return c
            entryNameMap[c.lowercase(Locale.ROOT)]?.let { return it }
        }
        val baseName = norm.substringAfterLast('/').lowercase(Locale.ROOT)
        return entryNameMap.entries.firstOrNull { it.key == baseName || it.key.endsWith("/$baseName") }?.value
    }

    private fun extractZipEntryAtomic(zip: ZipFile, entry: ZipEntry, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            zip.getInputStream(entry).use { input ->
                BufferedOutputStream(FileOutputStream(tmp), 32768).use { output ->
                    input.copyTo(output, 32768)
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            throw t
        }
    }

    private fun cacheFileForZipEntry(zipFile: File, entryName: String, ext: String): File {
        val key = "${zipFile.absolutePath}|${zipFile.lastModified()}|$entryName"
        return File(SamplerDfdDiskCache.getCacheDir(), "dfd_ds_${shortSha256(key)}.$ext")
    }

    private fun cacheFileForFsEntry(srcFile: File, ext: String): File {
        val key = "${srcFile.absolutePath}|${srcFile.lastModified()}|${srcFile.length()}"
        return File(SamplerDfdDiskCache.getCacheDir(), "dfd_ds_${shortSha256(key)}.$ext")
    }

    private fun shortSha256(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(24)
        for (i in 0 until 12) {
            val b = digest[i].toInt()
            sb.append(HEX[(b ushr 4) and 0xF]).append(HEX[b and 0xF])
        }
        return sb.toString()
    }

    private fun normalizePath(raw: String): String =
        raw.trim().replace('\\', '/').trimStart('/').removePrefix("./")

    private fun splitTags(raw: String): Set<String> =
        raw.split(',', ';')
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()

    private fun parseRoundedInt(raw: String?, fallback: Int): Int {
        val d = raw?.trim()?.toDoubleOrNull() ?: return fallback
        return Math.round(d).toInt()
    }

    private fun createPullParser(): XmlPullParser {
        return try {
            Xml.newPullParser()
        } catch (_: Throwable) {
            XmlPullParserFactory.newInstance().newPullParser()
        }
    }

    private fun readUInt16BE(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)

    private fun readInt32BE(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)

    /** Decodes 80-bit IEEE-754 extended float (AIFF `COMM` sampleRate). */
    private fun readIeeeExtended80(buf: ByteArray, offset: Int): Double {
        val expon = ((buf[offset].toInt() and 0x7F) shl 8) or (buf[offset + 1].toInt() and 0xFF)
        val hiMant = readInt32BE(buf, offset + 2).toLong() and 0xFFFFFFFFL
        val loMant = readInt32BE(buf, offset + 6).toLong() and 0xFFFFFFFFL
        if (expon == 0 && hiMant == 0L && loMant == 0L) return 0.0
        val exp = expon - 16383
        val f = hiMant.toDouble() * 2.0.pow(exp - 31) + loMant.toDouble() * 2.0.pow(exp - 63)
        return if ((buf[offset].toInt() and 0x80) != 0) -f else f
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
