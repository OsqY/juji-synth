package com.jujidaw.ui.mixer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.midi.MidiRouter
import com.jujidaw.model.MidiTarget
import com.jujidaw.model.TimeSignature
import com.jujidaw.model.TransportPosition
import com.jujidaw.project.AutomationPoint
import com.jujidaw.project.InsertFxSlot
import com.jujidaw.project.MixerSessionStore
import com.jujidaw.project.MixerState
import com.jujidaw.project.ProjectSessionEpoch
import com.jujidaw.project.StudioEditKind
import com.jujidaw.project.StudioSessionStore
import com.jujidaw.project.TrackState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One of the 8 live performance FX pads. */
enum class PerformFxType(
    val label: String,
) {
    STUTTER("Stutter"),
    GATE("Gate"),
    CUTTER("Cutter"),
    REVERSE("Reverse"),
    DELAY_FREEZE("Dly Freeze"),
    FILTER_SWEEP("Flt Sweep"),
    BITCRUSH("Bitcrush"),
    TAPE_STOP("Tape Stop"),
}

/** State of a single insert FX slot on a mixer channel. */
data class InsertSlot(
    val type: SynthEngine.EffectType = SynthEngine.EffectType.None,
    val bypass: Boolean = false,
    val params: Map<Int, Float> = emptyMap(),
)

/** State of one mixer channel (track). */
data class ChannelState(
    val faderDb: Float = 0f,
    val pan: Float = 0f,
    val mute: Boolean = false,
    val solo: Boolean = false,
    val arm: Boolean = false,
    val level: Float = 0f,
    val sendA: Float = 0f,
    val sendB: Float = 0f,
    val inserts: List<InsertSlot> = List(4) { InsertSlot() },
)

/** Master bus state. */
data class MasterState(
    val faderDb: Float = 0f,
    val level: Float = 0f,
)

/** Full UI state for the mixer screen. */
data class MixerUiState(
    val channels: List<ChannelState> = List(16) { ChannelState() },
    val master: MasterState = MasterState(),
    val selectedChannel: Int = 0,
    val showInsertSheet: Boolean = false,
    val showAutomationSheet: Boolean = false,
    val selectedAutomationParam: String? = null,
    val automationPoints: List<AutomationPoint> = emptyList(),
    val armedAutomationParams: Set<Int> = emptySet(),
    val toastMessage: String? = null,
    val activePerformFx: Set<PerformFxType> = emptySet(),
    // MIDI Learn
    val midiLearnTarget: MidiTarget? = null,
)

private fun mixerUiState(state: MixerState): MixerUiState =
    MixerUiState(
        channels = List(16) { index ->
            val track = state.tracks.getOrNull(index) ?: TrackState()
            ChannelState(
                faderDb = track.faderDb,
                pan = track.pan,
                mute = track.mute,
                solo = track.solo,
                arm = track.arm,
                sendA = track.sendALevel,
                sendB = track.sendBLevel,
                inserts = List(4) { slot ->
                    track.insertFx.firstOrNull { it.slotIndex == slot }?.let { stored ->
                        InsertSlot(
                            type = SynthEngine.EffectType.values().firstOrNull { it.value == stored.effectType }
                                ?: SynthEngine.EffectType.None,
                            bypass = stored.bypass,
                            params = stored.params,
                        )
                    } ?: InsertSlot()
                },
            )
        },
        master = MasterState(faderDb = state.masterFaderDb),
    )

/**
 * ViewModel for the mixer / FX screen.
 *
 * Manages 16 channel strips + master, insert FX chains, send levels,
 * live perform FX toggles, and automation lane selection.
 *
 * ### Public API
 * - [uiState] – observable screen state
 * - Channel controls: [setChannelFader], [setChannelPan], [toggleMute], [toggleSolo], [toggleArm]
 * - Send controls: [setSendLevel]
 * - Master controls: [setMasterFader]
 * - Insert FX: [addInsertEffect], [removeInsertEffect], [toggleInsertBypass], [reorderInsert]
 * - Perform FX: [togglePerformFx]
 * - Automation: [selectAutomationParam], [addAutomationPoint] (TODO)
 * - MIDI Learn: [startLearn], [stopLearn], [midiRouter]
 */
class MixerViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(mixerUiState(MixerSessionStore.snapshot()))
    val uiState: StateFlow<MixerUiState> = _uiState.asStateFlow()

    /** High-frequency peak meter levels (0..15 channels, 16 master) read in draw phase. */
    private val _peakLevels = MutableStateFlow(FloatArray(17))
    val peakLevels: StateFlow<FloatArray> = _peakLevels.asStateFlow()

    /** Application-wide MIDI router reference.  null until app is initialised. */
    var midiRouter: MidiRouter? = null

    init {
        viewModelScope.launch {
            MixerSessionStore.state.collect { state ->
                val current = _uiState.value
                val restored = mixerUiState(state)
                if (restored.channels != current.channels || restored.master != current.master) {
                    _uiState.value = current.copy(channels = restored.channels, master = restored.master)
                }
            }
        }
        viewModelScope.launch {
            ProjectSessionEpoch.epoch.drop(1).collect {
                _uiState.value = mixerUiState(MixerSessionStore.snapshot())
            }
        }
        startLevelPolling()
    }

    private fun startLevelPolling() {
        viewModelScope.launch {
            var lastEmitted = _peakLevels.value
            val scratch = FloatArray(17)
            while (isActive) {
                if (!SynthEngine.isLoaded) {
                    var anyNonZero = false
                    for (i in 0 until 17) {
                        if (lastEmitted[i] != 0f) {
                            anyNonZero = true
                            break
                        }
                    }
                    if (anyNonZero) {
                        val zeroed = FloatArray(17)
                        lastEmitted = zeroed
                        _peakLevels.value = zeroed
                    }
                    delay(250)
                    continue
                }

                for (index in 0 until 16) {
                    val level =
                        try {
                            SynthEngine.getChannelLevel(index)
                        } catch (_: Exception) {
                            0f
                        }
                    scratch[index] = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
                }
                val rawMaster =
                    try {
                        SynthEngine.getMasterLevel()
                    } catch (_: Exception) {
                        0f
                    }
                scratch[16] = if (rawMaster.isFinite()) rawMaster.coerceIn(0f, 1f) else 0f

                if (!scratch.contentEquals(lastEmitted)) {
                    val snapshot = scratch.copyOf()
                    lastEmitted = snapshot
                    _peakLevels.value = snapshot
                }
                delay(50)
            }
        }
    }

    // ---- Channel controls ----

    fun selectChannel(trackIndex: Int) {
        _uiState.value = _uiState.value.copy(selectedChannel = trackIndex.coerceIn(0, 15))
    }

    fun setChannelFader(
        trackIndex: Int,
        db: Float,
    ) {
        val clamped = db.coerceIn(-60f, 12f)
        recordAutomationIfArmed(39, (clamped + 60f) / 72f)
        SynthEngine.setChannelFader(trackIndex, clamped)
        updateChannelGesture(
            trackIndex = trackIndex,
            gestureKey = faderGestureKey(trackIndex),
            label = "Track ${trackIndex + 1} fader",
        ) { it.copy(faderDb = clamped) }
    }

    fun onFaderDragEnd(trackIndex: Int) {
        StudioSessionStore.commitGesture(faderGestureKey(trackIndex))
    }

    fun setChannelPan(
        trackIndex: Int,
        pan: Float,
    ) {
        val clamped = pan.coerceIn(-1f, 1f)
        recordAutomationIfArmed(40, (clamped + 1f) / 2f)
        SynthEngine.setChannelPan(trackIndex, clamped)
        updateChannelGesture(
            trackIndex = trackIndex,
            gestureKey = panGestureKey(trackIndex),
            label = "Track ${trackIndex + 1} pan",
        ) { it.copy(pan = clamped) }
    }

    fun onPanDragEnd(trackIndex: Int) {
        StudioSessionStore.commitGesture(panGestureKey(trackIndex))
    }

    fun toggleMute(trackIndex: Int) {
        val newMute = !_uiState.value.channels[trackIndex].mute
        SynthEngine.setChannelMute(trackIndex, newMute)
        commitChannelEdit(trackIndex, "Track ${trackIndex + 1} mute") { it.copy(mute = newMute) }
    }

    fun toggleSolo(trackIndex: Int) {
        val newSolo = !_uiState.value.channels[trackIndex].solo
        SynthEngine.setChannelSolo(trackIndex, newSolo)
        commitChannelEdit(trackIndex, "Track ${trackIndex + 1} solo") { it.copy(solo = newSolo) }
    }

    fun toggleArm(trackIndex: Int) {
        val newArm = !_uiState.value.channels[trackIndex].arm
        SynthEngine.setChannelArm(trackIndex, newArm)
        commitChannelEdit(trackIndex, "Track ${trackIndex + 1} arm") { it.copy(arm = newArm) }
    }

    fun setSendLevel(
        trackIndex: Int,
        bus: Int,
        level: Float,
    ) {
        val clamped = level.coerceIn(0f, 1f)
        SynthEngine.setSendLevel(trackIndex, bus, clamped)
        updateChannelGesture(
            trackIndex = trackIndex,
            gestureKey = sendGestureKey(trackIndex, bus),
            label = "Track ${trackIndex + 1} send ${if (bus == 0) "A" else "B"}",
        ) {
            when (bus) {
                0 -> it.copy(sendA = clamped)
                1 -> it.copy(sendB = clamped)
                else -> it
            }
        }
    }

    fun onSendDragEnd(
        trackIndex: Int,
        bus: Int,
    ) {
        StudioSessionStore.commitGesture(sendGestureKey(trackIndex, bus))
    }

    // ---- Master controls ----

    fun setMasterFader(db: Float) {
        val clamped = db.coerceIn(-60f, 12f)
        SynthEngine.setMasterFader(clamped)
        _uiState.value = _uiState.value.copy(master = _uiState.value.master.copy(faderDb = clamped))
        StudioSessionStore.updateGesture(
            key = MASTER_FADER_GESTURE_KEY,
            kind = StudioEditKind.MIXER,
            label = "Master fader",
        ) { doc ->
            doc.copy(mixer = doc.mixer.copy(masterFaderDb = clamped))
        }
    }

    fun onMasterFaderDragEnd() {
        StudioSessionStore.commitGesture(MASTER_FADER_GESTURE_KEY)
    }

    // ---- Insert FX ----

    fun addInsertEffect(
        trackIndex: Int,
        slot: Int,
        type: SynthEngine.EffectType,
    ) {
        if (type == SynthEngine.EffectType.None) return
        SynthEngine.addInsertEffect(trackIndex, slot, type)
        updateChannel(trackIndex) { ch ->
            val inserts = ch.inserts.toMutableList()
            inserts[slot] = InsertSlot(type = type, bypass = false)
            ch.copy(inserts = inserts)
        }
    }

    fun removeInsertEffect(
        trackIndex: Int,
        slot: Int,
    ) {
        SynthEngine.removeInsertEffect(trackIndex, slot)
        updateChannel(trackIndex) { ch ->
            val inserts = ch.inserts.toMutableList()
            inserts[slot] = InsertSlot()
            ch.copy(inserts = inserts)
        }
    }

    fun toggleInsertBypass(
        trackIndex: Int,
        slot: Int,
    ) {
        val current =
            _uiState.value.channels[trackIndex]
                .inserts
                .getOrNull(slot) ?: return
        val newBypass = !current.bypass
        SynthEngine.setInsertBypass(trackIndex, slot, newBypass)
        updateChannel(trackIndex) { ch ->
            val inserts = ch.inserts.toMutableList()
            inserts[slot] = current.copy(bypass = newBypass)
            ch.copy(inserts = inserts)
        }
    }

    /** Swap two insert slots in the UI. Engine reorder API is TODO. */
    fun reorderInsert(
        trackIndex: Int,
        fromSlot: Int,
        toSlot: Int,
    ) {
        if (fromSlot == toSlot) return
        updateChannel(trackIndex) { ch ->
            val inserts = ch.inserts.toMutableList()
            val tmp = inserts[fromSlot]
            inserts[fromSlot] = inserts[toSlot]
            inserts[toSlot] = tmp
            ch.copy(inserts = inserts)
        }
        // TODO: engine does not expose a nativeReorderInsertEffect;
        // re-add effects in new order if required.
    }

    // ---- Perform FX ----

    fun togglePerformFx(type: PerformFxType) {
        val currentlyActive = type in _uiState.value.activePerformFx
        val newSet =
            if (currentlyActive) {
                _uiState.value.activePerformFx - type
            } else {
                _uiState.value.activePerformFx + type
            }
        _uiState.value = _uiState.value.copy(activePerformFx = newSet)
        showToast("Perform FX: ${type.label} ${if (currentlyActive) "OFF" else "ON"} (TODO: engine integration)")
    }

    // ---- Automation ----

    fun selectAutomationParam(paramId: String?) {
        _uiState.value =
            _uiState.value.copy(
                selectedAutomationParam = paramId,
                showAutomationSheet = paramId != null,
            )
    }

    /** Placeholder for automation point writing. */

    /** Call this when the user draws/edits automation points in the lane overlay. */
    fun updateAutomationPoints(points: List<AutomationPoint>) {
        _uiState.value = _uiState.value.copy(automationPoints = points)
    }

    fun toggleAutomationArm(paramId: Int) {
        val current = _uiState.value.armedAutomationParams
        _uiState.value =
            _uiState.value.copy(
                armedAutomationParams = if (paramId in current) current - paramId else current + paramId,
            )
    }

    fun recordAutomationIfArmed(
        paramId: Int,
        value: Float,
    ): Boolean {
        if (paramId !in _uiState.value.armedAutomationParams) return false
        val transport = JujiDawApp.instance.transportController
        if (!transport.transportState.playing) return false
        val tick =
            transport.transportState.position.toTicks(
                transport.transportState.timeSignature,
            )
        val updated = _uiState.value.automationPoints + AutomationPoint(tick, value)
        _uiState.value = _uiState.value.copy(automationPoints = updated)
        return true
    }

    fun addAutomationPoint(
        paramId: String,
        tick: Long,
        value: Float,
    ) {
        // TODO: TransportController does not yet expose setAutomationPoint.
        // When available, call it here and mirror into arrangement state.
        showToast("Automation: $paramId @ tick=$tick value=$value (TODO)")
    }

    // ---- MIDI Learn ----

    /**
     * Enter MIDI learn mode for the given mixer/effect [target].
     *
     * The next incoming MIDI CC will be captured and persistently mapped
     * to this target.  Call [stopLearn] to cancel before a CC arrives.
     */
    fun startLearn(target: MidiTarget) {
        val router = midiRouter ?: return
        router.startLearn(target)
        _uiState.value = _uiState.value.copy(midiLearnTarget = target)
        showToast("MIDI Learn: move a controller for ${target.displayLabel}")
    }

    /** Cancel MIDI learn mode without capturing. */
    fun stopLearn() {
        midiRouter?.stopLearn()
        _uiState.update { it.copy(midiLearnTarget = null) }
    }

    /** Thread-safe completion notification invoked by [MidiRouter] on CC learn capture. */
    fun onMidiLearnCaptured(
        ccNumber: Int,
        target: MidiTarget,
    ) {
        _uiState.update {
            it.copy(
                midiLearnTarget = null,
                toastMessage = "MIDI learned: ${com.jujidaw.data.formatMidiInputBadge(ccNumber)} -> ${target.displayLabel}",
            )
        }
    }

    // ---- Sheets ----

    fun showInsertSheet() {
        _uiState.value = _uiState.value.copy(showInsertSheet = true)
    }

    fun dismissInsertSheet() {
        _uiState.value = _uiState.value.copy(showInsertSheet = false)
    }

    fun showAutomationSheet() {
        _uiState.value = _uiState.value.copy(showAutomationSheet = true)
    }

    fun dismissAutomationSheet() {
        _uiState.value = _uiState.value.copy(showAutomationSheet = false)
    }

    fun consumeToast() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }

    // ---- Helpers ----

    private fun updateChannelGesture(
        trackIndex: Int,
        gestureKey: String,
        label: String,
        transform: (ChannelState) -> ChannelState,
    ) {
        val channels = _uiState.value.channels.toMutableList()
        if (trackIndex in channels.indices) {
            channels[trackIndex] = transform(channels[trackIndex])
            _uiState.value = _uiState.value.copy(channels = channels)
            StudioSessionStore.updateGesture(
                key = gestureKey,
                kind = StudioEditKind.MIXER,
                label = label,
            ) { doc ->
                doc.copy(mixer = buildMixerState(doc.mixer))
            }
        }
    }

    private fun commitChannelEdit(
        trackIndex: Int,
        label: String,
        transform: (ChannelState) -> ChannelState,
    ) {
        val channels = _uiState.value.channels.toMutableList()
        if (trackIndex in channels.indices) {
            channels[trackIndex] = transform(channels[trackIndex])
            _uiState.value = _uiState.value.copy(channels = channels)
            StudioSessionStore.commitEdit(
                kind = StudioEditKind.MIXER,
                label = label,
            ) { doc ->
                doc.copy(mixer = buildMixerState(doc.mixer))
            }
        }
    }

    private fun updateChannel(
        trackIndex: Int,
        transform: (ChannelState) -> ChannelState,
    ) {
        commitChannelEdit(trackIndex, "Mixer track ${trackIndex + 1} edit", transform)
    }

    private fun buildMixerState(current: MixerState): MixerState {
        val tracks = _uiState.value.channels.map { channel ->
            TrackState(
                faderDb = channel.faderDb,
                pan = channel.pan,
                mute = channel.mute,
                solo = channel.solo,
                arm = channel.arm,
                sendALevel = channel.sendA,
                sendBLevel = channel.sendB,
                insertFx = channel.inserts.mapIndexedNotNull { slot, insert ->
                    if (insert.type == SynthEngine.EffectType.None) {
                        null
                    } else {
                        InsertFxSlot(
                            slotIndex = slot,
                            effectType = insert.type.value,
                            bypass = insert.bypass,
                            params = insert.params,
                        )
                    }
                },
            )
        }
        return current.copy(
            tracks = tracks,
            masterFaderDb = _uiState.value.master.faderDb,
        )
    }

    private fun faderGestureKey(trackIndex: Int) = "mixer:fader:$trackIndex"

    private fun panGestureKey(trackIndex: Int) = "mixer:pan:$trackIndex"

    private fun sendGestureKey(trackIndex: Int, bus: Int) = "mixer:send:$trackIndex:$bus"

    private companion object {
        private const val MASTER_FADER_GESTURE_KEY = "mixer:master:fader"
    }

    private fun showToast(msg: String) {
        _uiState.value = _uiState.value.copy(toastMessage = msg)
    }
}
