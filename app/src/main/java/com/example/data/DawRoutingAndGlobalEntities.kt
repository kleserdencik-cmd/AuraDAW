package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import org.json.JSONArray
import org.json.JSONObject

/**
 * Clean Room entities for Track/Region Automation, Aux Buses, Global Markers & Time Signatures.
 * (Mixer Groups & Multi-Output bloat removed.)
 */

@Entity(
    tableName = "track_automation_lanes",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId"), Index("trackId"), Index("clipId")]
)
data class TrackAutomationLaneEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val trackId: Long,
    val clipId: Long? = null,
    val parameterId: String = AutomationParams.VOLUME,
    val isActive: Boolean = true,
    val midiChannel: Int = 1,
    val pointsJson: String = "[]"
)

@Entity(
    tableName = "aux_buses",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class AuxBusEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val busIndex: Int, // 1..8
    val name: String = "Aux 1",
    val volume: Float = 0.80f,
    val pan: Float = 0f,
    val panMode: String = PanMode.BALANCE.name,
    val stereoPanSpread: Float = 1.0f,
    val isMuted: Boolean = false,
    val isSolo: Boolean = false,
    val isSoloSafe: Boolean = true,
    val outputBusIndex: Int = 0,
    val effectsJson: String = "[]",
    val sendsJson: String = "[]",
    val automationMode: String = AutomationMode.READ.name,
    val colorIndex: Int = 4,
    val hasTrack: Boolean = false
) {
    val panModeEnum: PanMode get() = PanMode.fromName(panMode)
    val automationModeEnum: AutomationMode get() = AutomationMode.fromName(automationMode)
}

@Entity(
    tableName = "global_markers",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class GlobalMarkerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val name: String = "Marker 1",
    val startBeat: Double = 0.0,
    val lengthBeats: Double = 8.0,
    val colorIndex: Int = 0,
    val notes: String = ""
)

@Entity(
    tableName = "global_time_signatures",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class GlobalTimeSignatureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val startBeat: Double = 0.0,
    val numerator: Int = 4,
    val denominator: Int = 4
)

// ==================== JSON Value Models for Sends, MIDI FX, Output/Aux FX, Global Key/Tempo ====================

data class ChannelSendSlot(
    val slotIndex: Int,
    val busIndex: Int, // 1..8
    val level: Float = 0.35f,
    val isEnabled: Boolean = true,
    val mode: SendMode = SendMode.POST_PAN
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("s", slotIndex)
        put("b", busIndex)
        put("l", level.toDouble())
        put("e", isEnabled)
        put("m", mode.name)
    }

    companion object {
        fun parseList(json: String?): List<ChannelSendSlot> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                List(arr.length()) { i ->
                    val o = arr.optJSONObject(i) ?: JSONObject()
                    ChannelSendSlot(
                        slotIndex = o.optInt("s", i),
                        busIndex = o.optInt("b", 1).coerceIn(1, 8),
                        level = o.optDouble("l", 0.35).toFloat().coerceIn(0f, 1.25f),
                        isEnabled = o.optBoolean("e", true),
                        mode = SendMode.fromName(o.optString("m", SendMode.POST_PAN.name))
                    )
                }.sortedBy { it.slotIndex }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun toJsonString(list: List<ChannelSendSlot>): String =
            JSONArray().apply { list.forEachIndexed { idx, s -> put(s.copy(slotIndex = idx).toJson()) } }.toString()
    }
}

data class MidiFxSlot(
    val id: String,
    val type: MidiFxType,
    val isEnabled: Boolean = true,
    val param1: Float = type.defaultP1,
    val param2: Float = type.defaultP2,
    val param3: Float = type.defaultP3,
    val presetName: String = "Default"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("t", type.name)
        put("e", isEnabled)
        put("p1", param1.toDouble())
        put("p2", param2.toDouble())
        put("p3", param3.toDouble())
        put("pr", presetName)
    }

    companion object {
        fun parseList(json: String?): List<MidiFxSlot> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                List(arr.length()) { i ->
                    val o = arr.optJSONObject(i) ?: JSONObject()
                    val t = MidiFxType.fromName(o.optString("t"))
                    MidiFxSlot(
                        id = o.optString("id", "mfx_$i"),
                        type = t,
                        isEnabled = o.optBoolean("e", true),
                        param1 = o.optDouble("p1", t.defaultP1.toDouble()).toFloat().coerceIn(0f, 1f),
                        param2 = o.optDouble("p2", t.defaultP2.toDouble()).toFloat().coerceIn(0f, 1f),
                        param3 = o.optDouble("p3", t.defaultP3.toDouble()).toFloat().coerceIn(0f, 1f),
                        presetName = o.optString("pr", "Default")
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun toJsonString(list: List<MidiFxSlot>): String =
            JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
    }
}

data class BusInsertFxSlot(
    val id: String,
    val type: EffectType,
    val isEnabled: Boolean = true,
    val param1: Float = type.defaultP1,
    val param2: Float = type.defaultP2,
    val param3: Float = type.defaultP3,
    val presetName: String = "Default",
    val sideChainSourceTrackId: Long? = null,
    val pluginId: String = "",
    val paramsJson: String = "{}"
) {
    val resolvedPluginId: String
        get() = pluginId.takeIf { it.isNotBlank() }
            ?: com.example.plugins.effects.StudioEffectPlugins.pluginIdForEffectType(type)

    fun descriptor(): com.example.plugins.AuraPluginDescriptor =
        com.example.plugins.AuraPluginRegistry.getEffectDescriptor(resolvedPluginId)

    fun paramsMap(): Map<String, Float> {
        val desc = descriptor()
        val parsed = com.example.plugins.PluginParamsJson.parse(paramsJson)
        if (parsed.isNotEmpty() || pluginId.isNotBlank()) {
            return com.example.plugins.PluginParamsJson.mergedWithDefaults(desc, paramsJson)
        }
        val legacy = desc.defaultParams().toMutableMap()
        desc.parameters.getOrNull(0)?.let { legacy[it.id] = it.denormalize(param1) }
        desc.parameters.getOrNull(1)?.let { legacy[it.id] = it.denormalize(param2) }
        desc.parameters.getOrNull(2)?.let { legacy[it.id] = it.denormalize(param3) }
        return legacy
    }

    fun withParam(paramId: String, value: Float): BusInsertFxSlot {
        val desc = descriptor()
        val spec = desc.parameters.firstOrNull { it.id == paramId }
        val clamped = if (spec != null) value.coerceIn(spec.min, spec.max) else value
        val updated = paramsMap().toMutableMap().apply { put(paramId, clamped) }
        val p0 = desc.parameters.getOrNull(0)?.let { it.normalize(updated[it.id] ?: it.defaultValue) } ?: param1
        val p1 = desc.parameters.getOrNull(1)?.let { it.normalize(updated[it.id] ?: it.defaultValue) } ?: param2
        val p2 = desc.parameters.getOrNull(2)?.let { it.normalize(updated[it.id] ?: it.defaultValue) } ?: param3
        return copy(
            pluginId = resolvedPluginId,
            paramsJson = com.example.plugins.PluginParamsJson.serialize(updated),
            param1 = p0,
            param2 = p1,
            param3 = p2,
            presetName = "Custom"
        )
    }

    fun withParams(values: Map<String, Float>, newPresetName: String? = null): BusInsertFxSlot {
        val desc = descriptor()
        val specById = desc.parameters.associateBy { it.id }
        val updated = paramsMap().toMutableMap()
        for ((k, v) in values) {
            if (!v.isFinite()) continue
            val spec = specById[k]
            updated[k] = if (spec != null) v.coerceIn(spec.min, spec.max) else v
        }
        val p0 = desc.parameters.getOrNull(0)?.let { it.normalize(updated[it.id] ?: it.defaultValue) } ?: param1
        val p1 = desc.parameters.getOrNull(1)?.let { it.normalize(updated[it.id] ?: it.defaultValue) } ?: param2
        val p2 = desc.parameters.getOrNull(2)?.let { it.normalize(updated[it.id] ?: it.defaultValue) } ?: param3
        return copy(
            pluginId = resolvedPluginId,
            paramsJson = com.example.plugins.PluginParamsJson.serialize(updated),
            param1 = p0,
            param2 = p1,
            param3 = p2,
            presetName = newPresetName ?: presetName
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("t", type.name)
        put("e", isEnabled)
        put("p1", param1.toDouble())
        put("p2", param2.toDouble())
        put("p3", param3.toDouble())
        put("pr", presetName)
        if (sideChainSourceTrackId != null) put("sc", sideChainSourceTrackId)
        if (pluginId.isNotBlank()) put("pid", pluginId)
        if (paramsJson.isNotBlank() && paramsJson != "{}") put("pj", paramsJson)
    }

    companion object {
        fun fromDescriptor(
            id: String,
            descriptor: com.example.plugins.AuraPluginDescriptor
        ): BusInsertFxSlot {
            val defaults = descriptor.defaultParams()
            val legacyType = com.example.plugins.effects.StudioEffectPlugins.effectTypeForPluginId(descriptor.id)
            return BusInsertFxSlot(
                id = id,
                type = legacyType,
                isEnabled = true,
                param1 = descriptor.parameters.getOrNull(0)?.let { it.normalize(it.defaultValue) } ?: legacyType.defaultP1,
                param2 = descriptor.parameters.getOrNull(1)?.let { it.normalize(it.defaultValue) } ?: legacyType.defaultP2,
                param3 = descriptor.parameters.getOrNull(2)?.let { it.normalize(it.defaultValue) } ?: legacyType.defaultP3,
                presetName = descriptor.presets.firstOrNull()?.name ?: "Default",
                pluginId = descriptor.id,
                paramsJson = com.example.plugins.PluginParamsJson.serialize(defaults)
            )
        }

        fun parseList(json: String?): List<BusInsertFxSlot> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                List(arr.length()) { i ->
                    val o = arr.optJSONObject(i) ?: JSONObject()
                    val t = EffectType.fromName(o.optString("t"))
                    BusInsertFxSlot(
                        id = o.optString("id", "bfx_$i"),
                        type = t,
                        isEnabled = o.optBoolean("e", true),
                        param1 = o.optDouble("p1", t.defaultP1.toDouble()).toFloat().coerceIn(0f, 1f),
                        param2 = o.optDouble("p2", t.defaultP2.toDouble()).toFloat().coerceIn(0f, 1f),
                        param3 = o.optDouble("p3", t.defaultP3.toDouble()).toFloat().coerceIn(0f, 1f),
                        presetName = o.optString("pr", "Default"),
                        sideChainSourceTrackId = if (o.has("sc")) o.optLong("sc") else null,
                        pluginId = o.optString("pid", ""),
                        paramsJson = o.optString("pj", "{}")
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun toJsonString(list: List<BusInsertFxSlot>): String =
            JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
    }
}

data class GlobalKeySigEvent(
    val id: String,
    val startBeat: Double,
    val keyRoot: Int,
    val isMinor: Boolean
) {
    val label: String get() = "${MUSICAL_KEY_ROOTS[keyRoot.coerceIn(0, 11)]} ${if (isMinor) "min" else "maj"}"

    companion object {
        fun parseList(json: String?): List<GlobalKeySigEvent> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                List(arr.length()) { i ->
                    val o = arr.optJSONObject(i) ?: JSONObject()
                    GlobalKeySigEvent(
                        id = o.optString("id", "ks_$i"),
                        startBeat = o.optDouble("b", 0.0).coerceAtLeast(0.0),
                        keyRoot = o.optInt("r", 0).coerceIn(0, 11),
                        isMinor = o.optBoolean("m", false)
                    )
                }.sortedBy { it.startBeat }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun toJsonString(list: List<GlobalKeySigEvent>): String = JSONArray().apply {
            list.sortedBy { it.startBeat }.forEach { e ->
                put(JSONObject().apply {
                    put("id", e.id); put("b", e.startBeat); put("r", e.keyRoot); put("m", e.isMinor)
                })
            }
        }.toString()
    }
}

data class GlobalTempoEvent(
    val id: String,
    val startBeat: Double,
    val bpm: Double,
    val curve: Float = 0f
) {
    companion object {
        fun parseList(json: String?): List<GlobalTempoEvent> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                List(arr.length()) { i ->
                    val o = arr.optJSONObject(i) ?: JSONObject()
                    GlobalTempoEvent(
                        id = o.optString("id", "tp_$i"),
                        startBeat = o.optDouble("b", 0.0).coerceAtLeast(0.0),
                        bpm = o.optDouble("bpm", 120.0).coerceIn(40.0, 240.0),
                        curve = o.optDouble("c", 0.0).toFloat()
                    )
                }.sortedBy { it.startBeat }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun toJsonString(list: List<GlobalTempoEvent>): String = JSONArray().apply {
            list.sortedBy { it.startBeat }.forEach { e ->
                put(JSONObject().apply {
                    put("id", e.id); put("b", e.startBeat); put("bpm", e.bpm); put("c", e.curve.toDouble())
                })
            }
        }.toString()
    }
}
