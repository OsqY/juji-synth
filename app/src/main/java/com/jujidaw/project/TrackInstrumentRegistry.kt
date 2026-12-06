package com.jujidaw.project

import com.jujidaw.audio.fm1.Fm1DeviceConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private val NOOP_MODULE_STATE_REVISION: StateFlow<Long> = MutableStateFlow(0L).asStateFlow()

/**
 * Host contract for pluggable synth/firmware sound modules (e.g. JIANT FM-1)
 * controlled via DAW tracks without hardcoding module specifics across UI/MIDI callers.
 */
interface SoundModuleBackend {
    val moduleId: String
    val displayName: String

    val stateRevision: StateFlow<Long>
        get() = NOOP_MODULE_STATE_REVISION

    fun attachTrack(
        trackIndex: Int,
        channel: Int,
    ): Boolean

    fun detachTrack(trackIndex: Int)

    fun noteOn(
        trackIndex: Int,
        note: Int,
        velocity: Int,
        channel: Int = 0,
    ): Boolean

    fun noteOff(
        trackIndex: Int,
        note: Int,
        channel: Int = 0,
    ): Boolean

    fun sendCc(
        trackIndex: Int,
        ccNumber: Int,
        value: Float,
        channel: Int = 0,
    ): Boolean = false

    fun pitchBend(
        trackIndex: Int,
        value: Float,
        channel: Int = 0,
    ): Boolean = false

    fun descriptor(): SoundModuleDescriptor =
        SoundModuleDescriptor(
            moduleId = moduleId,
            displayName = displayName,
        )

    fun currentCcValues(
        trackIndex: Int,
        channel: Int = 0,
    ): Map<Int, Int> = emptyMap()

    fun currentProgram(
        trackIndex: Int,
        channel: Int = 0,
    ): Int = 0

    fun isChannelOccupied(
        channel: Int,
        excludingTrackIndex: Int? = null,
    ): Boolean = false

    fun availableChannel(
        preferredTrackIndex: Int,
        excludingTrackIndex: Int? = null,
    ): Int? {
        val count = descriptor().channelCount
        if (count <= 0) return null
        val preferred = preferredTrackIndex.coerceIn(0, count - 1)
        if (!isChannelOccupied(preferred, excludingTrackIndex)) return preferred
        return (0 until count).firstOrNull { !isChannelOccupied(it, excludingTrackIndex) }
    }

    fun programChange(
        trackIndex: Int,
        program: Int,
        channel: Int = 0,
    ): Boolean = false

    fun allNotesOff(
        trackIndex: Int,
        channel: Int = 0,
    ) = Unit

    fun trackBadgeLabel(
        trackIndex: Int,
        channel: Int,
    ): String = "${displayName.uppercase()} CH${channel + 1}"

    val fm1Config: Fm1DeviceConfig?
        get() = null

    fun saveBinaryState(): ByteArray? = null

    fun loadBinaryState(data: ByteArray): Boolean = false

    fun isClockSyncEnabled(): Boolean = false

    fun setClockSync(enabled: Boolean): Boolean = false

    fun isPlaying(): Boolean = false

    fun stopPlayback() = Unit

    fun snapshotChannelStates(): Map<Int, ModuleChannelState> = emptyMap()

    fun restoreChannelStates(states: Map<Int, ModuleChannelState>) = Unit
}

/**
 * Coordinates per-track sound source assignments across built-in Juji Subtractive,
 * Felucca (`felucca.manager`), and any registered [SoundModuleBackend] modules.
 */
class TrackInstrumentCoordinator(
    private val felucca: FeluccaTrackManager,
) {
    private val lock = Any()
    private val backends = linkedMapOf<String, SoundModuleBackend>()
    private val _trackSources = MutableStateFlow<Map<Int, TrackSoundSource>>(emptyMap())
    private val _registeredModules = MutableStateFlow<List<SoundModuleBackend>>(emptyList())
    private val _moduleStateRevision = MutableStateFlow(0L)

    val trackSources: StateFlow<Map<Int, TrackSoundSource>> = _trackSources.asStateFlow()
    val registeredModulesFlow: StateFlow<List<SoundModuleBackend>> = _registeredModules.asStateFlow()
    val moduleStateRevision: StateFlow<Long> = _moduleStateRevision.asStateFlow()

    init {
        syncFromFelucca(felucca.snapshotInstruments())
    }

    fun registerModule(backend: SoundModuleBackend) {
        synchronized(lock) {
            backends[backend.moduleId] = backend
            _registeredModules.value = backends.values.toList()
        }
    }

    fun unregisterModule(moduleId: String) {
        synchronized(lock) {
            val backend = backends.remove(moduleId)
            val boundTracks =
                _trackSources.value
                    .filterValues { it is TrackSoundSource.FirmwareModule && it.moduleId == moduleId }
                    .keys
            if (backend != null) {
                boundTracks.forEach { backend.detachTrack(it) }
            }
            if (boundTracks.isNotEmpty()) {
                _trackSources.update { it - boundTracks }
            }
            _registeredModules.value = backends.values.toList()
        }
    }

    fun registeredModules(): List<SoundModuleBackend> =
        synchronized(lock) { backends.values.toList() }

    fun moduleBackend(moduleId: String): SoundModuleBackend? =
        synchronized(lock) { backends[moduleId] }

    fun sourceForTrack(trackIndex: Int): TrackSoundSource {
        if (trackIndex !in 0 until TRACK_COUNT) return TrackSoundSource.Subtractive
        return _trackSources.value[trackIndex]
            ?: if (felucca.instrumentForTrack(trackIndex) == TrackInstrumentKind.FELUCCA) {
                TrackSoundSource.Felucca
            } else {
                TrackSoundSource.Subtractive
            }
    }

    fun kindForTrack(trackIndex: Int): TrackInstrumentKind =
        when (sourceForTrack(trackIndex)) {
            is TrackSoundSource.Felucca -> TrackInstrumentKind.FELUCCA
            is TrackSoundSource.Subtractive,
            is TrackSoundSource.FirmwareModule,
            -> TrackInstrumentKind.SUBTRACTIVE
        }

    fun setTrackSource(
        trackIndex: Int,
        source: TrackSoundSource,
    ): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT) return false
        return synchronized(lock) {
            val previous = sourceForTrack(trackIndex)
            if (previous == source) return@synchronized true

            when (source) {
                is TrackSoundSource.Subtractive -> {
                    releasePreviousLocked(trackIndex, previous, nextModuleId = null)
                    _trackSources.update { it - trackIndex }
                    true
                }

                is TrackSoundSource.Felucca -> {
                    val prevModule = previous as? TrackSoundSource.FirmwareModule
                    if (prevModule != null) {
                        backends[prevModule.moduleId]?.detachTrack(trackIndex)
                        _trackSources.update { it - trackIndex }
                    }
                    if (!felucca.setTrackInstrument(trackIndex, TrackInstrumentKind.FELUCCA)) {
                        if (prevModule != null &&
                            backends[prevModule.moduleId]?.attachTrack(trackIndex, prevModule.channel) == true
                        ) {
                            _trackSources.update { it + (trackIndex to prevModule) }
                        }
                        return@synchronized false
                    }
                    _trackSources.update { it + (trackIndex to TrackSoundSource.Felucca) }
                    true
                }

                is TrackSoundSource.FirmwareModule -> {
                    if (source.channel !in 0 until MIDI_CHANNEL_COUNT) return@synchronized false
                    val backend = backends[source.moduleId] ?: return@synchronized false

                    val sameModule = previous as? TrackSoundSource.FirmwareModule
                    if (sameModule != null && sameModule.moduleId == source.moduleId) {
                        if (!backend.attachTrack(trackIndex, source.channel)) {
                            return@synchronized false
                        }
                    } else {
                        if (!backend.attachTrack(trackIndex, source.channel)) {
                            return@synchronized false
                        }
                        releasePreviousLocked(trackIndex, previous, nextModuleId = source.moduleId)
                    }
                    _trackSources.update { it + (trackIndex to source) }
                    _moduleStateRevision.update { it + 1L }
                    true
                }
            }
        }
    }

    fun noteOn(
        trackIndex: Int,
        note: Int,
        velocity: Int = 100,
    ): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT) return false
        return noteOnForSource(trackIndex, sourceForTrack(trackIndex), note, velocity)
    }

    fun noteOnForSource(
        trackIndex: Int,
        source: TrackSoundSource,
        note: Int,
        velocity: Int = 100,
    ): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT) return false
        return when (source) {
            is TrackSoundSource.Subtractive -> false
            is TrackSoundSource.Felucca -> felucca.noteOn(trackIndex, note, velocity)
            is TrackSoundSource.FirmwareModule ->
                synchronized(lock) { backends[source.moduleId] }
                    ?.noteOn(trackIndex, note, velocity, source.channel) == true
        }
    }

    fun noteOff(
        trackIndex: Int,
        note: Int,
    ): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT) return false
        return noteOffForSource(trackIndex, sourceForTrack(trackIndex), note)
    }

    fun noteOffForSource(
        trackIndex: Int,
        source: TrackSoundSource,
        note: Int,
    ): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT) return false
        return when (source) {
            is TrackSoundSource.Subtractive -> false
            is TrackSoundSource.Felucca -> felucca.noteOff(trackIndex, note)
            is TrackSoundSource.FirmwareModule ->
                synchronized(lock) { backends[source.moduleId] }
                    ?.noteOff(trackIndex, note, source.channel) == true
        }
    }

    fun panicAll() {
        val bindings =
            synchronized(lock) {
                _trackSources.value.entries.mapNotNull { (track, source) ->
                    val fw = source as? TrackSoundSource.FirmwareModule ?: return@mapNotNull null
                    val backend = backends[fw.moduleId] ?: return@mapNotNull null
                    Triple(backend, track, fw.channel)
                }
            }
        bindings.forEach { (backend, track, channel) -> backend.allNotesOff(track, channel) }
    }

    fun sendTrackCc(
        trackIndex: Int,
        ccNumber: Int,
        value: Float,
    ): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT) return false
        val source = sourceForTrack(trackIndex) as? TrackSoundSource.FirmwareModule ?: return false
        val backend = synchronized(lock) { backends[source.moduleId] } ?: return false
        val sent = backend.sendCc(trackIndex, ccNumber, value, source.channel)
        if (sent) {
            _moduleStateRevision.update { it + 1L }
        }
        return sent
    }

    fun sendModuleCc(
        moduleId: String,
        channel: Int,
        ccNumber: Int,
        value: Float,
    ): Boolean {
        if (channel !in 0 until MIDI_CHANNEL_COUNT) return false
        val backend = synchronized(lock) { backends[moduleId] } ?: return false
        val sent = backend.sendCc(-1, ccNumber, value, channel)
        if (sent) {
            _moduleStateRevision.update { it + 1L }
        }
        return sent
    }

    fun pitchBend(
        trackIndex: Int,
        value: Float,
    ): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT) return false
        val source = sourceForTrack(trackIndex) as? TrackSoundSource.FirmwareModule ?: return false
        val backend = synchronized(lock) { backends[source.moduleId] } ?: return false
        return backend.pitchBend(trackIndex, value, source.channel)
    }

    fun programChange(
        trackIndex: Int,
        program: Int,
    ): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT) return false
        val source = sourceForTrack(trackIndex) as? TrackSoundSource.FirmwareModule ?: return false
        val backend = synchronized(lock) { backends[source.moduleId] } ?: return false
        val changed = backend.programChange(trackIndex, program, source.channel)
        if (changed) {
            _moduleStateRevision.update { it + 1L }
        }
        return changed
    }

    fun notifyModuleStateChanged() {
        _moduleStateRevision.update { it + 1L }
    }

    fun badgeLabelForTrack(trackIndex: Int): String? {
        if (trackIndex !in 0 until TRACK_COUNT) return null
        return when (val source = sourceForTrack(trackIndex)) {
            is TrackSoundSource.Subtractive -> null
            is TrackSoundSource.Felucca -> "FELUCCA"
            is TrackSoundSource.FirmwareModule -> {
                val backend = synchronized(lock) { backends[source.moduleId] }
                backend?.trackBadgeLabel(trackIndex, source.channel)
                    ?: "${source.moduleId.uppercase()} CH${source.channel + 1}"
            }
        }
    }

    fun snapshotSources(): Map<Int, TrackSoundSource> =
        synchronized(lock) {
            val out = _trackSources.value.filterValues { it !is TrackSoundSource.Subtractive }.toMutableMap()
            felucca.snapshotInstruments().forEach { (track, kind) ->
                if (kind == TrackInstrumentKind.FELUCCA) {
                    out[track] = TrackSoundSource.Felucca
                }
            }
            out.toSortedMap()
        }

    fun restore(
        sources: Map<Int, TrackSoundSource>,
        legacyInstruments: Map<Int, TrackInstrumentKind>,
        feluccaStates: Map<Int, FeluccaTrackState>,
    ) {
        synchronized(lock) {
            detachAllFirmwareLocked()
            _trackSources.value = emptyMap()

            val effectiveFeluccaInstruments =
                if (sources.isNotEmpty()) {
                    sources.mapNotNull { (track, source) ->
                        if (source is TrackSoundSource.Felucca) track to TrackInstrumentKind.FELUCCA else null
                    }.toMap()
                } else {
                    legacyInstruments
                }

            felucca.restore(effectiveFeluccaInstruments, feluccaStates)

            val restored = linkedMapOf<Int, TrackSoundSource>()
            felucca.snapshotInstruments().forEach { (track, kind) ->
                if (kind == TrackInstrumentKind.FELUCCA) {
                    restored[track] = TrackSoundSource.Felucca
                }
            }

            for ((track, source) in sources.toSortedMap()) {
                if (track !in 0 until TRACK_COUNT) continue
                if (source is TrackSoundSource.FirmwareModule && source.channel in 0 until MIDI_CHANNEL_COUNT) {
                    val backend = backends[source.moduleId] ?: continue
                    if (backend.attachTrack(track, source.channel)) {
                        restored[track] = source
                    }
                }
            }

            _trackSources.value = restored
            _moduleStateRevision.update { it + 1L }
        }
    }

    fun snapshotModuleStates(): Map<String, Map<Int, ModuleChannelState>> {
        val entries = synchronized(lock) { backends.entries.map { it.key to it.value } }
        return buildMap {
            entries.forEach { (moduleId, backend) ->
                val state = backend.snapshotChannelStates()
                if (state.isNotEmpty()) {
                    put(moduleId, state)
                }
            }
        }
    }

    fun restoreModuleStates(states: Map<String, Map<Int, ModuleChannelState>>) {
        val entries = synchronized(lock) { backends.entries.map { it.key to it.value } }
        entries.forEach { (moduleId, backend) ->
            backend.restoreChannelStates(states[moduleId].orEmpty())
        }
        _moduleStateRevision.update { it + 1L }
    }

    fun clear() {
        val entries =
            synchronized(lock) {
                detachAllFirmwareLocked()
                felucca.clear()
                _trackSources.value = emptyMap()
                backends.values.toList()
            }
        entries.forEach { it.restoreChannelStates(emptyMap()) }
        _moduleStateRevision.update { it + 1L }
    }

    internal fun syncFromFelucca(instruments: Map<Int, TrackInstrumentKind>) {
        synchronized(lock) {
            _trackSources.update { current ->
                val next =
                    current.filterValues { it !is TrackSoundSource.Felucca }.toMutableMap()
                instruments.forEach { (track, kind) ->
                    if (kind == TrackInstrumentKind.FELUCCA && track in 0 until TRACK_COUNT) {
                        val existing = next[track]
                        if (existing is TrackSoundSource.FirmwareModule) {
                            backends[existing.moduleId]?.detachTrack(track)
                        }
                        next[track] = TrackSoundSource.Felucca
                    }
                }
                next
            }
        }
    }

    private fun releasePreviousLocked(
        trackIndex: Int,
        previous: TrackSoundSource,
        nextModuleId: String?,
    ) {
        when (previous) {
            is TrackSoundSource.Subtractive -> Unit
            is TrackSoundSource.Felucca ->
                felucca.setTrackInstrument(trackIndex, TrackInstrumentKind.SUBTRACTIVE)
            is TrackSoundSource.FirmwareModule -> {
                if (previous.moduleId != nextModuleId) {
                    backends[previous.moduleId]?.detachTrack(trackIndex)
                }
            }
        }
    }

    private fun detachAllFirmwareLocked() {
        _trackSources.value.forEach { (track, source) ->
            if (source is TrackSoundSource.FirmwareModule) {
                backends[source.moduleId]?.detachTrack(track)
            }
        }
    }

    companion object {
        private const val TRACK_COUNT = 16
        private const val MIDI_CHANNEL_COUNT = 16
    }
}

/** Process-wide track sound-source registry delegating Felucca tracks to [FeluccaTrackSessionStore]. */
object TrackInstrumentRegistry {
    const val MIDI_CHANNEL_COUNT = 16
    private val coordinator: TrackInstrumentCoordinator = TrackInstrumentCoordinator(FeluccaTrackSessionStore.manager)

    val trackSources: StateFlow<Map<Int, TrackSoundSource>> get() = coordinator.trackSources
    val registeredModulesFlow: StateFlow<List<SoundModuleBackend>> get() = coordinator.registeredModulesFlow
    val moduleStateRevision: StateFlow<Long> get() = coordinator.moduleStateRevision

    fun registerModule(backend: SoundModuleBackend) = coordinator.registerModule(backend)

    fun unregisterModule(moduleId: String) = coordinator.unregisterModule(moduleId)

    fun registeredModules(): List<SoundModuleBackend> = coordinator.registeredModules()

    fun moduleBackend(moduleId: String): SoundModuleBackend? = coordinator.moduleBackend(moduleId)

    fun sourceForTrack(trackIndex: Int): TrackSoundSource = coordinator.sourceForTrack(trackIndex)

    fun kindForTrack(trackIndex: Int): TrackInstrumentKind = coordinator.kindForTrack(trackIndex)

    fun setTrackSource(
        trackIndex: Int,
        source: TrackSoundSource,
    ): Boolean = coordinator.setTrackSource(trackIndex, source)

    fun noteOn(
        trackIndex: Int,
        note: Int,
        velocity: Int = 100,
    ): Boolean = coordinator.noteOn(trackIndex, note, velocity)

    fun noteOnForSource(
        trackIndex: Int,
        source: TrackSoundSource,
        note: Int,
        velocity: Int = 100,
    ): Boolean = coordinator.noteOnForSource(trackIndex, source, note, velocity)

    fun noteOff(
        trackIndex: Int,
        note: Int,
    ): Boolean = coordinator.noteOff(trackIndex, note)

    fun noteOffForSource(
        trackIndex: Int,
        source: TrackSoundSource,
        note: Int,
    ): Boolean = coordinator.noteOffForSource(trackIndex, source, note)

    fun panicAll() = coordinator.panicAll()

    fun sendTrackCc(
        trackIndex: Int,
        ccNumber: Int,
        value: Float,
    ): Boolean = coordinator.sendTrackCc(trackIndex, ccNumber, value)

    fun sendModuleCc(
        moduleId: String,
        channel: Int,
        ccNumber: Int,
        value: Float,
    ): Boolean = coordinator.sendModuleCc(moduleId, channel, ccNumber, value)

    fun pitchBend(
        trackIndex: Int,
        value: Float,
    ): Boolean = coordinator.pitchBend(trackIndex, value)

    fun programChange(
        trackIndex: Int,
        program: Int,
    ): Boolean = coordinator.programChange(trackIndex, program)

    fun notifyModuleStateChanged() = coordinator.notifyModuleStateChanged()

    fun badgeLabelForTrack(trackIndex: Int): String? = coordinator.badgeLabelForTrack(trackIndex)

    fun snapshotSources(): Map<Int, TrackSoundSource> = coordinator.snapshotSources()

    fun restore(
        sources: Map<Int, TrackSoundSource>,
        legacyInstruments: Map<Int, TrackInstrumentKind>,
        feluccaStates: Map<Int, FeluccaTrackState>,
    ) = coordinator.restore(sources, legacyInstruments, feluccaStates)

    fun snapshotModuleStates(): Map<String, Map<Int, ModuleChannelState>> = coordinator.snapshotModuleStates()

    fun restoreModuleStates(states: Map<String, Map<Int, ModuleChannelState>>) = coordinator.restoreModuleStates(states)

    fun clear() {
        coordinator.clear()
        FeluccaPresetFxMapper.resetTracking()
    }

    internal fun syncFromFelucca(instruments: Map<Int, TrackInstrumentKind>): Unit =
        coordinator.syncFromFelucca(instruments)
}
