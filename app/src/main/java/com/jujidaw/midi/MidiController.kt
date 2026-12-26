package com.jujidaw.midi

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.fm1.Fm1NativeBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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

    data class MmcCommand(
        val command: Int,
        override val channel: Int = 0,
    ) : ParsedMidiMessage

    data class SysExButton(
        val hexPayload: String,
        override val channel: Int = 0,
    ) : ParsedMidiMessage

    data class SystemTransport(
        val status: Int,
        override val channel: Int = 0,
    ) : ParsedMidiMessage

    data class SongSelect(
        val song: Int,
        override val channel: Int = 0,
    ) : ParsedMidiMessage

    data class ChannelPressure(
        override val channel: Int,
        val normalized: Float,
    ) : ParsedMidiMessage

    data class PolyAftertouch(
        override val channel: Int,
        val note: Int,
        val pressure: Int,
    ) : ParsedMidiMessage
}

/**
 * Pure MIDI 1.0 byte-stream framer supporting multi-message USB packets, running status,
 * interleaved system real-time bytes (`0xF8..0xFF`), MMC SysEx transport commands
 * (`F0 7F <dev> 06 <cmd> [...] F7`), compact non-MMC SysEx button frames, Channel/Poly
 * Aftertouch, Song Select (`0xF3`), Tune Request (`0xF6`), and general SysEx skipping.
 */
internal class MidiByteStreamFramer {
    private var runningStatus: Int = 0
    private var activeStatus: Int = 0
    private var expectedDataBytes: Int = 0
    private var collectedCount: Int = 0
    private var data0: Int = 0
    private var inSysEx: Boolean = false
    private val sysExBuf = IntArray(32)
    private var sysExLen: Int = 0
    private var sysExOverflow: Boolean = false
    private var pendingCommonStatus: Int = 0
    private var skipCommonBytes: Int = 0

    fun feed(
        msg: ByteArray?,
        offset: Int,
        count: Int,
    ): List<ParsedMidiMessage> {
        if (msg == null || offset < 0 || count <= 0 || offset + count > msg.size) {
            return emptyList()
        }
        val out = ArrayList<ParsedMidiMessage>(4)
        for (i in offset until (offset + count)) {
            val b = msg[i].toInt() and 0xFF
            if (b >= 0xF8) {
                // Single-byte system real-time message; leave running status & partial state intact.
                if (b == 0xFA || b == 0xFB || b == 0xFC) {
                    out.add(ParsedMidiMessage.SystemTransport(b))
                }
                continue
            }
            if (b == 0xF0) {
                inSysEx = true
                sysExLen = 0
                sysExOverflow = false
                runningStatus = 0
                activeStatus = 0
                expectedDataBytes = 0
                collectedCount = 0
                pendingCommonStatus = 0
                skipCommonBytes = 0
                continue
            }
            if (b == 0xF7) {
                if (inSysEx) {
                    if (!sysExOverflow && sysExLen >= 4 && sysExBuf[0] == 0x7F && sysExBuf[2] == 0x06) {
                        out.add(ParsedMidiMessage.MmcCommand(sysExBuf[3] and 0x7F))
                    } else if (!sysExOverflow && sysExLen in 1..sysExBuf.size) {
                        val hex = buildString(sysExLen * 2) {
                            for (idx in 0 until sysExLen) {
                                val v = sysExBuf[idx] and 0x7F
                                append("0123456789ABCDEF"[v ushr 4])
                                append("0123456789ABCDEF"[v and 0x0F])
                            }
                        }
                        out.add(ParsedMidiMessage.SysExButton(hex))
                    }
                }
                inSysEx = false
                sysExLen = 0
                sysExOverflow = false
                runningStatus = 0
                activeStatus = 0
                expectedDataBytes = 0
                collectedCount = 0
                pendingCommonStatus = 0
                skipCommonBytes = 0
                continue
            }
            if (b >= 0x80) {
                inSysEx = false
                sysExLen = 0
                sysExOverflow = false
                activeStatus = 0
                expectedDataBytes = 0
                collectedCount = 0
                if (b >= 0xF0) {
                    runningStatus = 0
                    if (b == 0xF6) {
                        out.add(ParsedMidiMessage.SystemTransport(0xF6))
                        pendingCommonStatus = 0
                        skipCommonBytes = 0
                    } else if (b == 0xF3) {
                        pendingCommonStatus = 0xF3
                        skipCommonBytes = 0
                    } else {
                        pendingCommonStatus = 0
                        skipCommonBytes =
                            when (b) {
                                0xF1 -> 1
                                0xF2 -> 2
                                else -> 0
                            }
                    }
                } else {
                    pendingCommonStatus = 0
                    skipCommonBytes = 0
                    runningStatus = b
                    activeStatus = b
                    expectedDataBytes = expectedDataCountForStatus(b)
                }
                continue
            }

            // Data byte (< 0x80)
            if (inSysEx) {
                if (sysExLen < sysExBuf.size) {
                    sysExBuf[sysExLen++] = b
                } else {
                    sysExOverflow = true
                }
                continue
            }
            if (pendingCommonStatus == 0xF3) {
                out.add(ParsedMidiMessage.SongSelect(b and 0x7F))
                pendingCommonStatus = 0
                continue
            }
            if (skipCommonBytes > 0) {
                skipCommonBytes--
                continue
            }
            if (activeStatus == 0) {
                if (runningStatus in 0x80..0xEF) {
                    activeStatus = runningStatus
                    expectedDataBytes = expectedDataCountForStatus(runningStatus)
                    collectedCount = 0
                } else {
                    continue
                }
            }

            if (expectedDataBytes == 1) {
                buildParsedMessage(activeStatus, b, 0)?.let { out.add(it) }
                activeStatus = 0
                collectedCount = 0
            } else if (expectedDataBytes == 2) {
                if (collectedCount == 0) {
                    data0 = b
                    collectedCount = 1
                } else {
                    buildParsedMessage(activeStatus, data0, b)?.let { out.add(it) }
                    activeStatus = 0
                    collectedCount = 0
                }
            }
        }
        return out
    }

    fun reset() {
        runningStatus = 0
        activeStatus = 0
        expectedDataBytes = 0
        collectedCount = 0
        data0 = 0
        inSysEx = false
        sysExLen = 0
        sysExOverflow = false
        pendingCommonStatus = 0
        skipCommonBytes = 0
    }

    private fun expectedDataCountForStatus(status: Int): Int =
        when (status and 0xF0) {
            0xC0, 0xD0 -> 1
            else -> 2
        }

    private fun buildParsedMessage(
        status: Int,
        d1: Int,
        d2: Int,
    ): ParsedMidiMessage? {
        val command = status and 0xF0
        val channel = status and 0x0F
        return when (command) {
            0x90 -> {
                if (d2 > 0) {
                    ParsedMidiMessage.NoteOn(channel, d1, d2)
                } else {
                    ParsedMidiMessage.NoteOff(channel, d1)
                }
            }
            0x80 -> ParsedMidiMessage.NoteOff(channel, d1)
            0xA0 -> ParsedMidiMessage.PolyAftertouch(channel, d1, d2)
            0xB0 -> ParsedMidiMessage.ControlChange(channel, d1, d2 / 127.0f)
            0xC0 -> ParsedMidiMessage.ProgramChange(channel, d1)
            0xD0 -> ParsedMidiMessage.ChannelPressure(channel, d1 / 127.0f)
            0xE0 -> {
                val bend = ((d2 shl 7) or d1) - 8192
                ParsedMidiMessage.PitchBend(channel, (bend / 8192.0f).coerceIn(-1f, 1f))
            }
            else -> null
        }
    }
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
    val framer = MidiByteStreamFramer()
    return framer.feed(msg, offset, count).firstOrNull()
}

/**
 * Manages USB MIDI device connections and message routing.
 *
 * Automatically opens every available hardware/external MIDI output port (so controllers like
 * Samson Graphite M25 work immediately on plug-in or app start without manual pairing), frames
 * multi-message USB byte streams cleanly, and tracks sustain per channel (`0..15`).
 */
class MidiController(context: Context, val router: MidiRouter) {

    private data class OpenedMidiDevice(
        val info: MidiDeviceInfo,
        val device: MidiDevice,
        val ports: List<MidiOutputPort>,
        val displayName: String,
    )

    private val appContext = context.applicationContext
    private val midiManager = appContext.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scanning = AtomicBoolean(false)
    private val defaultFramer = MidiByteStreamFramer()

    private val deviceCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            refreshDevices()
            if (scanning.get()) {
                openDeviceIfNeeded(device)
            }
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            closeDeviceById(device.id)
            refreshDevices()
        }
    }

    private val _connectedDevices = MutableStateFlow<List<MidiDeviceInfo>>(emptyList())
    val connectedDevices: StateFlow<List<MidiDeviceInfo>> = _connectedDevices.asStateFlow()

    private val _connectedDeviceNames = MutableStateFlow<List<String>>(emptyList())
    val connectedDeviceNames: StateFlow<List<String>> = _connectedDeviceNames.asStateFlow()

    private val _activeDevice = MutableStateFlow<MidiDevice?>(null)
    val activeDevice: StateFlow<MidiDevice?> = _activeDevice.asStateFlow()

    private val portLock = Any()
    private val openConnections = LinkedHashMap<Int, OpenedMidiDevice>()
    private val openingTokens = HashMap<Int, Long>()
    private var nextOpenToken = 0L
    private val defaultFramerLock = Any()

    // Per-channel sustain state guarded across MIDI binder & lifecycle threads.
    private val sustainLock = Any()
    private val sustainByChannel = mutableSetOf<Int>()
    private val sustainedNotes = mutableSetOf<Pair<Int, Int>>()
    private val telemetryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var telemetryJob: Job? = null

    /** Start listening for MIDI devices and automatically connect all external MIDI output ports. */
    fun startScanning() {
        val manager = midiManager ?: return
        if (scanning.compareAndSet(false, true)) {
            registerCallbackCompat(manager)
        }
        rescanAndConnect()
    }

    /** Re-enumerate attached MIDI devices and open any not yet connected. */
    fun rescanAndConnect() {
        val devices = refreshDevices()
        if (!scanning.get()) return
        devices.forEach { info -> openDeviceIfNeeded(info) }
    }

    /** Connect to the first available MIDI device. */
    suspend fun connectToFirst(): Boolean = withContext(Dispatchers.IO) {
        val devices = getDeviceList()
        if (devices.isEmpty()) return@withContext false
        connectToDevice(devices.first())
    }

    /** Connect to all output ports on a specific MIDI device. */
    suspend fun connectToDevice(deviceInfo: MidiDeviceInfo): Boolean = withContext(Dispatchers.IO) {
        openDeviceIfNeeded(deviceInfo)
    }

    private fun openDeviceIfNeeded(deviceInfo: MidiDeviceInfo): Boolean {
        val manager = midiManager ?: return false
        if (!scanning.get()) return false
        if (deviceInfo.outputPortCount <= 0) return false

        val openToken: Long =
            synchronized(portLock) {
                if (openConnections.containsKey(deviceInfo.id) || openingTokens.containsKey(deviceInfo.id)) {
                    return true
                }
                val tok = ++nextOpenToken
                openingTokens[deviceInfo.id] = tok
                tok
            }

        val label = resolveDeviceDisplayName(deviceInfo)
        manager.openDevice(deviceInfo, { device ->
            if (device == null) {
                synchronized(portLock) {
                    if (openingTokens[deviceInfo.id] == openToken) {
                        openingTokens.remove(deviceInfo.id)
                    }
                }
                Log.w(TAG, "Failed to open MIDI device: $label")
                return@openDevice
            }

            val shouldProceedBeforePorts =
                synchronized(portLock) {
                    scanning.get() && openingTokens[deviceInfo.id] == openToken
                }
            if (!shouldProceedBeforePorts) {
                runCatching { device.close() }
                return@openDevice
            }

            val outputPortInfos =
                device.info.ports.filter { it.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT }
            val portNumbers = outputPortInfos.map { it.portNumber }.toIntArray()
            val attachedNatively =
                portNumbers.isNotEmpty() &&
                    SynthEngine.attachNativeMidiDevice(deviceInfo.id, device, portNumbers)
            val openedPorts =
                if (attachedNatively) {
                    emptyList()
                } else {
                    outputPortInfos.mapNotNull { portInfo ->
                        val port = runCatching { device.openOutputPort(portInfo.portNumber) }.getOrNull()
                        if (port != null) {
                            val portFramer = MidiByteStreamFramer()
                            port.connect(object : android.media.midi.MidiReceiver() {
                                override fun onSend(msg: ByteArray?, offset: Int, count: Int, timestamp: Long) {
                                    handleFramedBytes(portFramer, msg, offset, count)
                                }
                            })
                        }
                        port
                    }
                }

            if (!attachedNatively && openedPorts.isEmpty()) {
                synchronized(portLock) {
                    if (openingTokens[deviceInfo.id] == openToken) {
                        openingTokens.remove(deviceInfo.id)
                    }
                }
                runCatching { device.close() }
                Log.w(TAG, "Opened MIDI device $label had no usable output ports")
                return@openDevice
            }

            val stillAttached = getDeviceList().any { it.id == deviceInfo.id }
            val aborted: Boolean
            val previousConn: OpenedMidiDevice?
            synchronized(portLock) {
                val activeTokenMatches = openingTokens[deviceInfo.id] == openToken
                if (activeTokenMatches) {
                    openingTokens.remove(deviceInfo.id)
                }
                if (!scanning.get() || !activeTokenMatches || !stillAttached) {
                    aborted = true
                    previousConn = null
                } else {
                    aborted = false
                    previousConn = openConnections.remove(deviceInfo.id)
                    openConnections[deviceInfo.id] =
                        OpenedMidiDevice(
                            info = device.info,
                            device = device,
                            ports = openedPorts,
                            displayName = label,
                        )
                    publishOpenDeviceStateLocked()
                    if (attachedNatively) {
                        startTelemetryPollingLocked()
                    }
                }
            }
            if (aborted) {
                if (attachedNatively) {
                    SynthEngine.detachNativeMidiDevice(deviceInfo.id)
                }
                openedPorts.forEach { runCatching { it.close() } }
                runCatching { device.close() }
                return@openDevice
            }
            if (previousConn != null) {
                previousConn.ports.forEach { runCatching { it.close() } }
                runCatching { previousConn.device.close() }
            }
            if (attachedNatively) {
                router.syncNativeRouting()
            }
            Log.i(TAG, "Connected USB MIDI device: $label (${if (attachedNatively) "native AMidi" else "${openedPorts.size} output port(s)"})")
            refreshDevices()
        }, mainHandler)
        return true
    }

    private fun closeDeviceById(deviceId: Int) {
        val removed =
            synchronized(portLock) {
                openingTokens.remove(deviceId)
                openConnections.remove(deviceId)?.also {
                    publishOpenDeviceStateLocked()
                    if (openConnections.isEmpty()) {
                        stopTelemetryPollingLocked()
                    }
                }
            }
        if (removed != null) {
            SynthEngine.detachNativeMidiDevice(deviceId)
            removed.ports.forEach { runCatching { it.close() } }
            runCatching { removed.device.close() }
            Log.i(TAG, "Disconnected USB MIDI device: ${removed.displayName}")
        }
        releaseAllSustainedAndHeldControls()
    }

    private fun publishOpenDeviceStateLocked() {
        val connections = openConnections.values.toList()
        _activeDevice.value = connections.lastOrNull()?.device
        _connectedDeviceNames.value = connections.map { it.displayName }
    }

    private fun releaseAllSustainedAndHeldControls() {
        val released =
            synchronized(sustainLock) {
                sustainByChannel.clear()
                sustainedNotes.toList().also { sustainedNotes.clear() }
            }
        released.forEach { (ch, note) -> router.processNoteOff(note, ch) }
        router.releaseHeldMidiButtons()
        Fm1NativeBridge.clearMidiButtons()
    }

    /** Disconnect from all active MIDI devices and release any sustained notes or held panel buttons cleanly. */
    fun disconnect() {
        releaseAllSustainedAndHeldControls()
        synchronized(defaultFramerLock) {
            defaultFramer.reset()
        }
        val toClose =
            synchronized(portLock) {
                openingTokens.clear()
                stopTelemetryPollingLocked()
                openConnections.values.toList().also {
                    openConnections.clear()
                    publishOpenDeviceStateLocked()
                }
            }
        toClose.forEach { conn ->
            SynthEngine.detachNativeMidiDevice(conn.info.id)
            conn.ports.forEach { runCatching { it.close() } }
            runCatching { conn.device.close() }
        }
        refreshDevices()
    }

    internal fun handleIncomingMessage(msg: ByteArray?, offset: Int, count: Int) {
        synchronized(defaultFramerLock) {
            handleFramedBytes(defaultFramer, msg, offset, count)
        }
    }

    fun stopScanning() {
        val manager = midiManager
        if (scanning.compareAndSet(true, false) && manager != null) {
            runCatching { manager.unregisterDeviceCallback(deviceCallback) }
        }
        disconnect()
    }

    private fun refreshDevices(): List<MidiDeviceInfo> {
        val list = getDeviceList()
        _connectedDevices.value = list
        return list
    }

    private fun getDeviceList(): List<MidiDeviceInfo> {
        val manager = midiManager ?: return emptyList()
        val raw =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                getByteStreamDevicesApi33(manager)
            } else {
                @Suppress("DEPRECATION")
                manager.devices.toList()
            }
        return raw.filter { info ->
            info.ports.any { p -> p.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT }
        }
    }

    private fun registerCallbackCompat(manager: MidiManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerByteStreamCallbackApi33(manager)
        } else {
            @Suppress("DEPRECATION")
            manager.registerDeviceCallback(deviceCallback, mainHandler)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun getByteStreamDevicesApi33(manager: MidiManager): List<MidiDeviceInfo> =
        manager.getDevicesForTransport(MidiManager.TRANSPORT_MIDI_BYTE_STREAM).toList()

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun registerByteStreamCallbackApi33(manager: MidiManager) {
        manager.registerDeviceCallback(
            MidiManager.TRANSPORT_MIDI_BYTE_STREAM,
            { command -> mainHandler.post(command) },
            deviceCallback,
        )
    }

    private fun resolveDeviceDisplayName(info: MidiDeviceInfo): String {
        val props = info.properties
        val explicit = props.getString(MidiDeviceInfo.PROPERTY_NAME)?.trim().orEmpty()
        if (explicit.isNotEmpty()) return explicit
        val product = props.getString(MidiDeviceInfo.PROPERTY_PRODUCT)?.trim().orEmpty()
        val manufacturer = props.getString(MidiDeviceInfo.PROPERTY_MANUFACTURER)?.trim().orEmpty()
        val combined = listOf(manufacturer, product).filter { it.isNotEmpty() }.joinToString(" ")
        return combined.ifEmpty { "MIDI Device #${info.id}" }
    }

    private fun handleFramedBytes(
        framer: MidiByteStreamFramer,
        msg: ByteArray?,
        offset: Int,
        count: Int,
    ) {
        val messages = framer.feed(msg, offset, count)
        for (parsed in messages) {
            dispatchParsedMidiMessage(parsed)
        }
    }

    private fun dispatchParsedMidiMessage(parsed: ParsedMidiMessage) {
        when (parsed) {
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
            is ParsedMidiMessage.MmcCommand -> {
                router.processMmc(parsed.command)
            }
            is ParsedMidiMessage.SysExButton -> {
                router.processSysEx(parsed.hexPayload)
            }
            is ParsedMidiMessage.SystemTransport -> {
                router.processSystemTransport(parsed.status)
            }
            is ParsedMidiMessage.SongSelect -> {
                router.processSongSelect(parsed.song)
            }
            is ParsedMidiMessage.ChannelPressure -> {
                router.processChannelPressure(parsed.normalized, parsed.channel)
            }
            is ParsedMidiMessage.PolyAftertouch -> {
                router.processPolyAftertouch(parsed.note, parsed.pressure, parsed.channel)
            }
        }
    }

    private fun startTelemetryPollingLocked() {
        if (openConnections.isEmpty() || telemetryJob?.isActive == true) return
        telemetryJob =
            telemetryScope.launch {
                val outInts = IntArray(32 * 8)
                val outSysEx = ByteArray(32 * 32)
                while (isActive) {
                    val count = SynthEngine.pollMidiTelemetry(outInts, outSysEx, 32)
                    if (count > 0) {
                        for (i in 0 until count) {
                            val base = i * 8
                            router.processNativeTelemetryEvent(
                                kind = outInts[base + 0],
                                channel = outInts[base + 1],
                                data1 = outInts[base + 2],
                                data2 = outInts[base + 3],
                                pitchBend14 = outInts[base + 4],
                                handledNatively = outInts[base + 5] != 0,
                                sysExLen = outInts[base + 6],
                                sysExBytes = outSysEx,
                                sysExOffset = i * 32,
                            )
                        }
                    }
                    delay(16L)
                }
            }
    }

    private fun stopTelemetryPollingLocked() {
        telemetryJob?.cancel()
        telemetryJob = null
    }

    companion object {
        private const val TAG = "MidiController"
    }
}
