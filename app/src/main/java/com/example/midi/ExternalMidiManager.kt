package com.example.midi

import android.content.Context
import android.content.pm.PackageManager
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

data class ExternalMidiDeviceInfo(
    val id: Int,
    val name: String,
    val manufacturer: String,
    val typeLabel: String,
    val outputPortCount: Int,
    val inputPortCount: Int,
    val isConnected: Boolean
)

sealed interface IncomingMidiMessage {
    data class NoteOn(val channel: Int, val pitch: Int, val velocity: Int) : IncomingMidiMessage
    data class NoteOff(val channel: Int, val pitch: Int) : IncomingMidiMessage
    data class PitchBend(val channel: Int, val normalized: Float) : IncomingMidiMessage
    data class ControlChange(val channel: Int, val controller: Int, val value: Int) : IncomingMidiMessage
}

/**
 * Real Android MidiManager host for external USB, Bluetooth LE, and Virtual MIDI devices.
 * Automatically discovers connected keyboards/controllers and forwards parsed MIDI events
 * to the studio ViewModel & real-time AudioEngine.
 */
class ExternalMidiManager(
    context: Context,
    private val onMessage: (IncomingMidiMessage) -> Unit
) {
    private val appContext = context.applicationContext
    private val hasMidiFeature = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_MIDI)
    private val midiManager: MidiManager? = if (hasMidiFeature) {
        appContext.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    } else null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val openDevices = ConcurrentHashMap<Int, MidiDevice>()
    private val openPorts = ConcurrentHashMap<Int, MidiOutputPort>()
    private var virtualMidiInEnabled = true

    private val _devices = MutableStateFlow<List<ExternalMidiDeviceInfo>>(emptyList())
    val devices: StateFlow<List<ExternalMidiDeviceInfo>> = _devices.asStateFlow()

    private val _lastActivityTimestamp = MutableStateFlow(0L)
    val lastActivityTimestamp: StateFlow<Long> = _lastActivityTimestamp.asStateFlow()

    private val _lastNoteSummary = MutableStateFlow("—")
    val lastNoteSummary: StateFlow<String> = _lastNoteSummary.asStateFlow()

    private val deviceCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            refreshDevices()
            connectDeviceIfEligible(device)
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            closeDevice(device.id)
            refreshDevices()
        }
    }

    private val midiReceiver = object : MidiReceiver() {
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            parseMidiPacket(msg, offset, count)
        }
    }

    fun start() {
        val mgr = midiManager ?: return
        try {
            mgr.registerDeviceCallback(deviceCallback, mainHandler)
            refreshDevices()
            @Suppress("DEPRECATION")
            mgr.devices.forEach { connectDeviceIfEligible(it) }
        } catch (_: Exception) {
            // Safe fallback on devices without active MIDI daemon
        }
    }

    fun setVirtualMidiInEnabled(enabled: Boolean) {
        virtualMidiInEnabled = enabled
        refreshDevices()
    }

    fun refreshDevices() {
        val mgr = midiManager ?: run {
            _devices.value = emptyList()
            return
        }
        try {
            @Suppress("DEPRECATION")
            val list = mgr.devices.map { info ->
                val props = info.properties
                val name = props.getString(MidiDeviceInfo.PROPERTY_NAME)
                    ?: props.getString(MidiDeviceInfo.PROPERTY_PRODUCT)
                    ?: "MIDI Device #${info.id}"
                val mfg = props.getString(MidiDeviceInfo.PROPERTY_MANUFACTURER) ?: "Generic"
                val typeLabel = when (info.type) {
                    MidiDeviceInfo.TYPE_USB -> "USB MIDI"
                    MidiDeviceInfo.TYPE_BLUETOOTH -> "Bluetooth MIDI"
                    MidiDeviceInfo.TYPE_VIRTUAL -> "Virtual MIDI"
                    else -> "MIDI"
                }
                ExternalMidiDeviceInfo(
                    id = info.id,
                    name = name,
                    manufacturer = mfg,
                    typeLabel = typeLabel,
                    outputPortCount = info.outputPortCount,
                    inputPortCount = info.inputPortCount,
                    isConnected = openPorts.containsKey(info.id)
                )
            }
            _devices.value = list
        } catch (_: Exception) {
            _devices.value = emptyList()
        }
    }

    private fun connectDeviceIfEligible(info: MidiDeviceInfo) {
        val mgr = midiManager ?: return
        if (info.outputPortCount <= 0) return
        if (info.type == MidiDeviceInfo.TYPE_VIRTUAL && !virtualMidiInEnabled) return
        if (openDevices.containsKey(info.id)) return

        try {
            mgr.openDevice(info, { device ->
                if (device == null) return@openDevice
                openDevices[info.id] = device
                val port = device.openOutputPort(0)
                if (port != null) {
                    port.connect(midiReceiver)
                    openPorts[info.id] = port
                }
                refreshDevices()
            }, mainHandler)
        } catch (_: Exception) {
            // Ignore transient USB open errors
        }
    }

    private fun closeDevice(id: Int) {
        try {
            openPorts.remove(id)?.apply {
                disconnect(midiReceiver)
                close()
            }
            openDevices.remove(id)?.close()
        } catch (_: Exception) {
        }
    }

    private fun parseMidiPacket(data: ByteArray, offset: Int, count: Int) {
        var i = offset
        val end = (offset + count).coerceAtMost(data.size)
        while (i < end) {
            val status = data[i].toInt() and 0xFF
            if (status < 0x80) {
                i++
                continue
            }
            val cmd = status and 0xF0
            val channel = status and 0x0F
            when (cmd) {
                0x90 -> { // Note On (vel 0 == Note Off)
                    if (i + 2 < end) {
                        val pitch = data[i + 1].toInt() and 0x7F
                        val vel = data[i + 2].toInt() and 0x7F
                        _lastActivityTimestamp.value = System.currentTimeMillis()
                        if (vel > 0) {
                            _lastNoteSummary.value = "Ch ${channel + 1} · Note $pitch (v$vel)"
                            onMessage(IncomingMidiMessage.NoteOn(channel, pitch, vel))
                        } else {
                            onMessage(IncomingMidiMessage.NoteOff(channel, pitch))
                        }
                    }
                    i += 3
                }
                0x80 -> { // Note Off
                    if (i + 2 < end) {
                        val pitch = data[i + 1].toInt() and 0x7F
                        _lastActivityTimestamp.value = System.currentTimeMillis()
                        onMessage(IncomingMidiMessage.NoteOff(channel, pitch))
                    }
                    i += 3
                }
                0xB0 -> { // Control Change
                    if (i + 2 < end) {
                        val cc = data[i + 1].toInt() and 0x7F
                        val value = data[i + 2].toInt() and 0x7F
                        _lastActivityTimestamp.value = System.currentTimeMillis()
                        _lastNoteSummary.value = "CC#$cc = $value"
                        onMessage(IncomingMidiMessage.ControlChange(channel, cc, value))
                    }
                    i += 3
                }
                0xE0 -> { // Pitch Bend (14-bit)
                    if (i + 2 < end) {
                        val lsb = data[i + 1].toInt() and 0x7F
                        val msb = data[i + 2].toInt() and 0x7F
                        val raw14 = (msb shl 7) or lsb
                        val normalized = ((raw14 - 8192) / 8192f).coerceIn(-1f, 1f)
                        _lastActivityTimestamp.value = System.currentTimeMillis()
                        onMessage(IncomingMidiMessage.PitchBend(channel, normalized))
                    }
                    i += 3
                }
                0xC0, 0xD0 -> i += 2
                else -> i++
            }
        }
    }

    fun release() {
        try {
            midiManager?.unregisterDeviceCallback(deviceCallback)
        } catch (_: Exception) {
        }
        openPorts.keys.toList().forEach { closeDevice(it) }
    }
}
