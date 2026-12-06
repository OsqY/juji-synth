package com.jujidaw.midi

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiOutputPort
import android.media.midi.MidiManager
import android.os.Handler
import android.os.Looper
import com.jujidaw.audio.fm1.Fm1NativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

internal sealed interface ParsedMidiMessage {
    val channel: Int

    data class NoteOn(
        override val channel: Int,
        val note: Int,
        val velocity: Int,
    ) : ParsedMidiMessage

    data class NoteOff(
        override val channel: Int,
        val note: Int,
    ) : ParsedMidiMessage

    data class ControlChange(
        override val channel: Int,
        val controller: Int,
        val value: Float,
    ) : ParsedMidiMessage

    data class ProgramChange(
        override val channel: Int,
        val program: Int,
    ) : ParsedMidiMessage

    data class PitchBend(
        override val channel: Int,
        val normalized: Float,
    ) : ParsedMidiMessage
}

/**
 * Pure parser for incoming MIDI 1.0 channel messages.
 * Keeps incoming channel (`0..15`) intact for multi-channel firmware routing.
 */
internal fun parseMidiMessage(
    msg: ByteArray?,
    offset: Int,
    count: Int,
): ParsedMidiMessage? {
    if (msg == null || offset < 0 || count < 2 || offset + count > msg.size) return null

    val status = msg[offset].toInt() and 0xFF
    val command = status and 0xF0
    val channel = status and 0x0F

    return when (command) {
        0x90 -> {
            if (count < 3) return null
            val note = msg[offset + 1].toInt() and 0x7F
            val velocity = msg[offset + 2].toInt() and 0x7F
            if (velocity > 0) {
                ParsedMidiMessage.NoteOn(channel, note, velocity)
            } else {
                ParsedMidiMessage.NoteOff(channel, note)
            }
        }
        0x80 -> {
            if (count < 3) return null
            val note = msg[offset + 1].toInt() and 0x7F
            ParsedMidiMessage.NoteOff(channel, note)
        }
        0xB0 -> {
            if (count < 3) return null
            val controller = msg[offset + 1].toInt() and 0x7F
            val value = (msg[offset + 2].toInt() and 0x7F) / 127.0f
            ParsedMidiMessage.ControlChange(channel, controller, value)
        }
        0xC0 -> {
            val program = msg[offset + 1].toInt() and 0x7F
            ParsedMidiMessage.ProgramChange(channel, program)
        }
        0xE0 -> {
            if (count < 3) return null
            val lsb = msg[offset + 1].toInt() and 0x7F
            val msb = msg[offset + 2].toInt() and 0x7F
            val bend = ((msb shl 7) or lsb) - 8192
            ParsedMidiMessage.PitchBend(channel, (bend / 8192.0f).coerceIn(-1f, 1f))
        }
        else -> null
    }
}

/**
 * Manages USB MIDI device connections and message routing.
 *
 * Incoming note/CC/program/pitch events are forwarded to [router] with their
 * 0-based MIDI channel (`0..15`). Sustain pedal (CC 64) is tracked per channel.
 */
class MidiController(context: Context, val router: MidiRouter) {

    private val midiManager = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scanning = AtomicBoolean(false)
    private val deviceCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) { refreshDevices() }
        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            refreshDevices()
            if (_activeDevice.value?.info == device) disconnect()
        }
    }

    private val _connectedDevices = MutableStateFlow<List<MidiDeviceInfo>>(emptyList())
    val connectedDevices: StateFlow<List<MidiDeviceInfo>> = _connectedDevices.asStateFlow()

    private val _activeDevice = MutableStateFlow<MidiDevice?>(null)
    val activeDevice: StateFlow<MidiDevice?> = _activeDevice.asStateFlow()

    private val portLock = Any()
    private var outputPort: MidiOutputPort? = null

    // Per-channel sustain state guarded across MIDI binder & lifecycle threads.
    private val sustainLock = Any()
    private val sustainByChannel = mutableSetOf<Int>()
    private val sustainedNotes = mutableSetOf<Pair<Int, Int>>()

    /** Start listening for MIDI device connections (idempotent). */
    fun startScanning() {
        val manager = midiManager ?: return
        if (!scanning.compareAndSet(false, true)) return
        manager.registerDeviceCallback(deviceCallback, mainHandler)
        refreshDevices()
    }

    /** Connect to the first available MIDI device */
    suspend fun connectToFirst(): Boolean = withContext(Dispatchers.IO) {
        val devices = getDeviceList()
        if (devices.isEmpty()) return@withContext false
        connectToDevice(devices.first())
    }

    /** Connect to a specific MIDI device */
    suspend fun connectToDevice(deviceInfo: MidiDeviceInfo): Boolean = withContext(Dispatchers.IO) {
        val manager = midiManager ?: return@withContext false
        if (!scanning.get()) return@withContext false
        manager.openDevice(deviceInfo, { device ->
            if (device == null) return@openDevice
            val portInfo = device.info.ports.firstOrNull { it.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT }
            if (portInfo == null) {
                device.close()
                return@openDevice
            }
            val port = device.openOutputPort(portInfo.portNumber)
            if (port == null) {
                device.close()
                return@openDevice
            }
            synchronized(portLock) {
                if (!scanning.get()) {
                    port.close()
                    device.close()
                    return@openDevice
                }
                port.connect(object : android.media.midi.MidiReceiver() {
                    override fun onSend(msg: ByteArray?, offset: Int, count: Int, timestamp: Long) {
                        handleMidiMessage(msg, offset, count)
                    }
                })
                outputPort?.close()
                outputPort = port
                _activeDevice.value?.close()
                _activeDevice.value = device
            }
            refreshDevices()
        }, mainHandler)
        true
    }

    /** Disconnect from the current device and release any sustained notes cleanly. */
    fun disconnect() {
        val released =
            synchronized(sustainLock) {
                sustainByChannel.clear()
                sustainedNotes.toList().also { sustainedNotes.clear() }
            }
        released.forEach { (ch, note) -> router.processNoteOff(note, ch) }
        router.releaseHeldMidiButtons()
        Fm1NativeBridge.clearMidiButtons()
        synchronized(portLock) {
            outputPort?.close()
            outputPort = null
            _activeDevice.value?.close()
            _activeDevice.value = null
        }
        refreshDevices()
    }

    internal fun handleIncomingMessage(msg: ByteArray?, offset: Int, count: Int) {
        handleMidiMessage(msg, offset, count)
    }

    fun stopScanning() {
        if (!scanning.compareAndSet(true, false)) {
            disconnect()
            return
        }
        midiManager?.unregisterDeviceCallback(deviceCallback)
        disconnect()
    }

    private fun refreshDevices() {
        _connectedDevices.value = getDeviceList()
    }

    private fun getDeviceList(): List<MidiDeviceInfo> {
        return midiManager?.devices?.filter {
            it.ports.any { p -> p.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT }
        }?.toList() ?: emptyList()
    }

    private fun handleMidiMessage(msg: ByteArray?, offset: Int, count: Int) {
        when (val parsed = parseMidiMessage(msg, offset, count)) {
            is ParsedMidiMessage.NoteOn -> {
                synchronized(sustainLock) {
                    sustainedNotes.remove(parsed.channel to parsed.note)
                }
                router.processNoteOn(parsed.note, parsed.velocity, parsed.channel)
            }
            is ParsedMidiMessage.NoteOff -> {
                val held =
                    synchronized(sustainLock) {
                        if (parsed.channel in sustainByChannel) {
                            sustainedNotes.add(parsed.channel to parsed.note)
                            true
                        } else {
                            false
                        }
                    }
                if (!held) {
                    router.processNoteOff(parsed.note, parsed.channel)
                }
            }
            is ParsedMidiMessage.ControlChange -> {
                if (parsed.controller == 64) {
                    val toRelease =
                        synchronized(sustainLock) {
                            if (parsed.value > 0.5f) {
                                sustainByChannel.add(parsed.channel)
                                emptyList()
                            } else {
                                sustainByChannel.remove(parsed.channel)
                                sustainedNotes
                                    .filter { it.first == parsed.channel }
                                    .also { sustainedNotes.removeAll(it.toSet()) }
                            }
                        }
                    toRelease.forEach { (ch, note) -> router.processNoteOff(note, ch) }
                }
                router.processCc(parsed.controller, parsed.value, parsed.channel)
            }
            is ParsedMidiMessage.ProgramChange -> {
                router.processProgramChange(parsed.program, parsed.channel)
            }
            is ParsedMidiMessage.PitchBend -> {
                router.processPitchBend(parsed.normalized, parsed.channel)
            }
            null -> Unit
        }
    }
}
