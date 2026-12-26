package com.jujidaw.ui.mixer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.midi.MidiRouter
import com.jujidaw.model.MidiTarget
import com.jujidaw.model.TimeSignature
import com.jujidaw.model.TransportPosition
import com.jujidaw.engine.AutomationParamCatalog
import com.jujidaw.engine.AutomationRecorderHub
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
 * Immutable stereo L/R meter snapshot (16 channels + Master = 34 entries)
 * read strictly inside Canvas draw scope.
 */
class StereoMeterSnapshot(
    val levels: FloatArray = FloatArray(MIXER_STEREO_PEAK_FLOATS),
    val clipped: BooleanArray = BooleanArray(MIXER_STEREO_PEAK_FLOATS),
    val revision: Long = 0L,
) {
    fun leftLevel(channelIndex: Int): Float =
        if (channelIndex in 0..15) levels.getOrElse(channelIndex * 2) { 0f } else 0f
    fun rightLevel(channelIndex: Int): Float =
        if (channelIndex in 0..15) levels.getOrElse(channelIndex * 2 + 1) { 0f } else 0f
    fun leftClipped(channelIndex: Int): Boolean =
        if (channelIndex in 0..15) clipped.getOrElse(channelIndex * 2) { false } else false
    fun rightClipped(channelIndex: Int): Boolean =
        if (channelIndex in 0..15) clipped.getOrElse(channelIndex * 2 + 1) { false } else false
    val masterLeft: Float get() = levels.getOrElse(32) { 0f }
    val masterRight: Float get() = levels.getOrElse(33) { 0f }
    val masterLeftClipped: Boolean get() = clipped.getOrElse(32) { false }
    val masterRightClipped: Boolean get() = clipped.getOrElse(33) { false }
}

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

    /** High-frequency stereo L/R peak meter snapshot (0..15 channels, 16 master) read in draw phase. */
    private val _stereoMeters = MutableStateFlow(StereoMeterSnapshot())
    val stereoMeters: StateFlow<StereoMeterSnapshot> = _stereoMeters.asStateFlow()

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
            val rawScratch = FloatArray(MIXER_STEREO_PEAK_FLOATS)
            val smoothed = FloatArray(MIXER_STEREO_PEAK_FLOATS)
            val clipTimers = FloatArray(MIXER_STEREO_PEAK_FLOATS)
            val clipFlags = BooleanArray(MIXER_STEREO_PEAK_FLOATS)
            var wasSilent = true
            var rev = 0L
            val pollMs = 30L
            val dtSec = pollMs / 1000f

            while (isActive) {
                if (!SynthEngine.isLoaded) {
                    if (!wasSilent) {
                        smoothed.fill(0f)
                        clipTimers.fill(0f)
                        clipFlags.fill(false)
                        wasSilent = true
                        _stereoMeters.value = StereoMeterSnapshot(revision = ++rev)
                    }
                    delay(250)
                    continue
                }

                try {
                    SynthEngine.getStereoPeaks(rawScratch)
                } catch (_: Exception) {
                    rawScratch.fill(0f)
                }

                var anyActive = false
                for (i in 0 until MIXER_STEREO_PEAK_FLOATS) {
                    val raw = rawScratch[i]
                    val incomingNorm = linearPeakToMeterNormalized(raw)
                    val nextLevel = stepMeterBallistic(smoothed[i], incomingNorm, dtSec)
                    smoothed[i] = nextLevel

                    if (raw.isFinite() && raw >= METER_CLIP_LINEAR_THRESHOLD) {
                        clipTimers[i] = METER_CLIP_HOLD_SEC
                    } else if (clipTimers[i] > 0f) {
                        clipTimers[i] = (clipTimers[i] - dtSec).coerceAtLeast(0f)
                    }
                    val clipped = clipTimers[i] > 0f
                    clipFlags[i] = clipped

                    if (nextLevel > 0f || clipped) {
                        anyActive = true
                    }
                }

                if (anyActive || !wasSilent) {
                    wasSilent = !anyActive
                    _stereoMeters.value =
                        StereoMeterSnapshot(
                            levels = smoothed.copyOf(),
                            clipped = clipFlags.copyOf(),
                            revision = ++rev,
                        )
                }
                delay(pollMs)
            }
        }
    }

    // ---- Channel controls ----

    fun selectChannel(trackIndex: Int) {
        _uiState.update { it.copy(selectedChannel = trackIndex.coerceIn(0, 15)) }
    }

    fun setChannelFader(
        trackIndex: Int,
        db: Float,
    ) {
        if (trackIndex !in 0..15 || !db.isFinite()) return
        val clamped = db.coerceIn(-60f, 12f)
        recordAutomationIfArmed(39, (clamped + 60f) / 72f)
        AutomationRecorderHub.recordSample(
            AutomationParamCatalog.mixerParamId(trackIndex, "fader"),
            (clamped + 60f) / 72f,
        )
        SynthEngine.setChannelFader(trackIndex, clamped)
        updateChannelGesture(
            trackIndex = trackIndex,
            gestureKey = faderGestureKey(trackIndex),
            label = "Track ${trackIndex + 1} fader",
        ) { it.copy(faderDb = clamped) }
    }

    fun onFaderDragEnd(trackIndex: Int) {
        if (trackIndex !in 0..15) return
        AutomationRecorderHub.endGesture(AutomationParamCatalog.mixerParamId(trackIndex, "fader"))
        StudioSessionStore.commitGesture(faderGestureKey(trackIndex))
    }

    fun setChannelPan(
        trackIndex: Int,
        pan: Float,
    ) {
        if (trackIndex !in 0..15 || !pan.isFinite()) return
        val clamped = pan.coerceIn(-1f, 1f)
        recordAutomationIfArmed(40, (clamped + 1f) / 2f)
        AutomationRecorderHub.recordSample(
            AutomationParamCatalog.mixerParamId(trackIndex, "pan"),
            (clamped + 1f) / 2f,
        )
        SynthEngine.setChannelPan(trackIndex, clamped)
        updateChannelGesture(
            trackIndex = trackIndex,
            gestureKey = panGestureKey(trackIndex),
            label = "Track ${trackIndex + 1} pan",
        ) { it.copy(pan = clamped) }
    }

    fun onPanDragEnd(trackIndex: Int) {
        if (trackIndex !in 0..15) return
        AutomationRecorderHub.endGesture(AutomationParamCatalog.mixerParamId(trackIndex, "pan"))
        StudioSessionStore.commitGesture(panGestureKey(trackIndex))
    }

    fun toggleMute(trackIndex: Int) {
        if (trackIndex !in 0..15) return
        val newMute = !_uiState.value.channels[trackIndex].mute
        SynthEngine.setChannelMute(trackIndex, newMute)
        commitChannelEdit(trackIndex, "Track ${trackIndex + 1} mute") { it.copy(mute = newMute) }
    }

    fun toggleSolo(trackIndex: Int) {
        if (trackIndex !in 0..15) return
        val newSolo = !_uiState.value.channels[trackIndex].solo
        SynthEngine.setChannelSolo(trackIndex, newSolo)
        commitChannelEdit(trackIndex, "Track ${trackIndex + 1} solo") { it.copy(solo = newSolo) }
    }

    fun toggleArm(trackIndex: Int) {
        if (trackIndex !in 0..15) return
        val newArm = !_uiState.value.channels[trackIndex].arm
        SynthEngine.setChannelArm(trackIndex, newArm)
        commitChannelEdit(trackIndex, "Track ${trackIndex + 1} arm") { it.copy(arm = newArm) }
    }

    fun setSendLevel(
        trackIndex: Int,
        bus: Int,
        level: Float,
    ) {
        if (trackIndex !in 0..15 || !level.isFinite()) return
        val clamped = level.coerceIn(0f, 1f)
        if (bus == 0 || bus == 1) {
            AutomationRecorderHub.recordSample(
                AutomationParamCatalog.mixerParamId(trackIndex, if (bus == 0) "sendA" else "sendB"),
                clamped,
            )
        }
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
        if (trackIndex !in 0..15) return
        if (bus == 0 || bus == 1) {
            AutomationRecorderHub.endGesture(
                AutomationParamCatalog.mixerParamId(trackIndex, if (bus == 0) "sendA" else "sendB"),
            )
        }
        StudioSessionStore.commitGesture(sendGestureKey(trackIndex, bus))
    }

    // ---- Master controls ----

    fun setMasterFader(db: Float) {
        if (!db.isFinite()) return
        val clamped = db.coerceIn(-60f, 12f)
        SynthEngine.setMasterFader(clamped)
        _uiState.update { it.copy(master = it.master.copy(faderDb = clamped)) }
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
        if (trackIndex !in 0..15 || slot !in 0..3 || type == SynthEngine.EffectType.None) return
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
        if (trackIndex !in 0..15 || slot !in 0..3) return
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
        if (trackIndex !in 0..15 || slot !in 0..3) return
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
        if (trackIndex !in 0..15 || fromSlot !in 0..3 || toSlot !in 0..3 || fromSlot == toSlot) return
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
        var wasActive = false
        _uiState.update { state ->
            wasActive = type in state.activePerformFx
            state.copy(
                activePerformFx =
                    if (wasActive) state.activePerformFx - type else state.activePerformFx + type,
            )
        }
        showToast("Perform FX: ${type.label} ${if (wasActive) "OFF" else "ON"} (TODO: engine integration)")
    }

    // ---- Automation ----

    fun selectAutomationParam(paramId: String?) {
        _uiState.update {
            it.copy(
                selectedAutomationParam = paramId,
                showAutomationSheet = paramId != null,
            )
        }
    }

    /** Placeholder for automation point writing. */

    /** Call this when the user draws/edits automation points in the lane overlay. */
    fun updateAutomationPoints(points: List<AutomationPoint>) {
        _uiState.update { it.copy(automationPoints = points) }
    }

    fun toggleAutomationArm(paramId: Int) {
        _uiState.update { state ->
            val current = state.armedAutomationParams
            state.copy(
                armedAutomationParams = if (paramId in current) current - paramId else current + paramId,
            )
        }
    }

    fun recordAutomationIfArmed(
        paramId: Int,
        value: Float,
    ): Boolean {
        if (!value.isFinite() || paramId !in _uiState.value.armedAutomationParams) return false
        val transport = JujiDawApp.instance.transportController
        if (!transport.transportState.playing) return false
        val tick =
            transport.transportState.position.toTicks(
                transport.transportState.timeSignature,
            )
        _uiState.update { state ->
            state.copy(automationPoints = state.automationPoints + AutomationPoint(tick, value))
        }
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
        _uiState.update { it.copy(midiLearnTarget = target) }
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
        _uiState.update { it.copy(showInsertSheet = true) }
    }

    fun dismissInsertSheet() {
        _uiState.update { it.copy(showInsertSheet = false) }
    }

    fun showAutomationSheet() {
        _uiState.update { it.copy(showAutomationSheet = true) }
    }

    fun dismissAutomationSheet() {
        _uiState.update { it.copy(showAutomationSheet = false) }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    override fun onCleared() {
        if (_uiState.value.midiLearnTarget != null) {
            midiRouter?.stopLearn()
        }
        super.onCleared()
    }

    // ---- Helpers ----

    private fun updateChannelGesture(
        trackIndex: Int,
        gestureKey: String,
        label: String,
        transform: (ChannelState) -> ChannelState,
    ) {
        var applied = false
        _uiState.update { state ->
            if (trackIndex !in state.channels.indices) return@update state
            applied = true
            val channels = state.channels.toMutableList()
            channels[trackIndex] = transform(channels[trackIndex])
            state.copy(channels = channels)
        }
        if (applied) {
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
        var applied = false
        _uiState.update { state ->
            if (trackIndex !in state.channels.indices) return@update state
            applied = true
            val channels = state.channels.toMutableList()
            channels[trackIndex] = transform(channels[trackIndex])
            state.copy(channels = channels)
        }
        if (applied) {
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
        _uiState.update { it.copy(toastMessage = msg) }
    }
}
