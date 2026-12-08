package com.jujidaw.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jujidaw.model.MidiTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement

const val MIDI_BANK_GLOBAL = "global"
const val MIDI_BANK_SUBTRACTIVE = "subtractive"
const val MIDI_BANK_FELUCCA = "felucca"

/** Virtual CC index used when MIDI Learn captures the hardware Pitch Bend ribbon/wheel (`0xE0`). */
const val PITCH_BEND_VIRTUAL_CC = 128

/** Virtual CC index used when MIDI Learn captures Channel Aftertouch / Pressure (`0xD0`). */
const val CHANNEL_PRESSURE_VIRTUAL_CC = 129

/** Compact UI badge formatting a learned CC, Pitch Bend (`PB`), Aftertouch (`AT`), Note (`N36`), MMC (`MMC PL`), Realtime (`RT ST`), Song (`SG2`), SysEx (`SYX`), or Program Change (`PC4`). */
fun formatMidiInputBadge(
    ccNumber: Int,
    triggerNote: Int? = null,
    triggerMmc: Int? = null,
    triggerRealtime: Int? = null,
    triggerProgram: Int? = null,
    triggerSysEx: String? = null,
    triggerSong: Int? = null,
    triggerChannel: Int? = null,
): String =
    when {
        triggerMmc != null ->
            when (triggerMmc) {
                1 -> "MMC ST"
                2, 3 -> "MMC PL"
                4 -> "MMC FF"
                5 -> "MMC RW"
                6, 7 -> "MMC RC"
                9 -> "MMC PA"
                else -> "MMC$triggerMmc"
            }
        triggerRealtime != null ->
            when (triggerRealtime) {
                0xFA -> "RT ST"
                0xFB -> "RT CN"
                0xFC -> "RT SP"
                0xF6 -> "RT TN"
                else -> "RT$triggerRealtime"
            }
        !triggerSysEx.isNullOrBlank() -> "SYX"
        triggerSong != null && triggerSong in 0..127 -> "SG$triggerSong"
        triggerProgram != null && triggerProgram in 0..127 -> "PC$triggerProgram"
        triggerNote != null && triggerNote in 0..127 -> "N$triggerNote"
        ccNumber == PITCH_BEND_VIRTUAL_CC -> "PB"
        ccNumber == CHANNEL_PRESSURE_VIRTUAL_CC -> "AT"
        ccNumber in 0..127 ->
            if (triggerChannel != null && triggerChannel in 0..15) {
                "CC$ccNumber·${triggerChannel + 1}"
            } else {
                "CC$ccNumber"
            }
        ccNumber >= 0 -> "CC$ccNumber"
        else -> "--"
    }

/** Canonical per-engine mapping bank key for a [MidiTarget]. */
fun midiBankForTarget(target: MidiTarget): String =
    when (target) {
        is MidiTarget.SynthParam -> MIDI_BANK_SUBTRACTIVE
        is MidiTarget.FeluccaParamTarget -> MIDI_BANK_FELUCCA
        is MidiTarget.ModuleCcTarget -> target.moduleId
        is MidiTarget.Fm1EncoderTarget -> target.moduleId
        is MidiTarget.Fm1ButtonTarget -> target.moduleId
        else -> MIDI_BANK_GLOBAL
    }

/**
 * A single MIDI CC / Pitch Bend / Pad Note → parameter mapping scoped to an engine bank ([bankId]).
 *
 * New-style mappings store the destination in [target].
 * Legacy mappings only stored [paramId]; when [target] is `null` and
 * [paramId] >= 0 the effective target is [MidiTarget.SynthParam].
 *
 * @property ccNumber MIDI controller number (`0-127`, or [PITCH_BEND_VIRTUAL_CC] for pitch bend ribbon; `-1` for note-pad trigger).
 * @property target The mixer / synth / effect target (nullable for legacy compat).
 * @property paramId Legacy synth-param id; used only when [target] is null.
 * @property minValue Minimum output value (default 0.0).
 * @property maxValue Maximum output value (default 1.0).
 * @property bankId Optional explicit mapping bank identifier; defaults from [effectiveTarget].
 * @property triggerNote Optional MIDI note (`0-127`) used when a pad note triggers a panel button.
 * @property triggerChannel Optional 0-based MIDI channel (`0-15`) paired with [triggerNote].
 */
@Serializable
data class MidiMapping(
    val ccNumber: Int = -1,
    val target: MidiTarget? = null,
    val paramId: Int = -1,
    val minValue: Float = 0f,
    val maxValue: Float = 1f,
    val bankId: String? = null,
    val triggerNote: Int? = null,
    val triggerChannel: Int? = null,
    val triggerMmc: Int? = null,
    val triggerRealtime: Int? = null,
    val triggerProgram: Int? = null,
    val triggerSysEx: String? = null,
    val triggerSong: Int? = null,
    val pulseOnAnyCcEdge: Boolean = false,
) {
    /** Resolve the effective target, migrating legacy [paramId] values. */
    fun effectiveTarget(): MidiTarget = target
        ?: if (paramId >= 0) MidiTarget.SynthParam(paramId)
        else MidiTarget.SynthParam(0)

    /** Resolve the canonical engine bank key for this mapping. */
    fun effectiveBankId(): String =
        bankId?.takeIf { it.isNotBlank() } ?: midiBankForTarget(effectiveTarget())

    /** Compact label describing the hardware control assigned to this mapping. */
    fun inputBadge(): String =
        formatMidiInputBadge(
            ccNumber = ccNumber,
            triggerNote = triggerNote,
            triggerMmc = triggerMmc,
            triggerRealtime = triggerRealtime,
            triggerProgram = triggerProgram,
            triggerSysEx = triggerSysEx,
            triggerSong = triggerSong,
            triggerChannel = triggerChannel,
        )

    /** True when this mapping binds a continuous CC / virtual control (e.g. Pitch Bend or Aftertouch) rather than a trigger. */
    fun isContinuousCcMapping(): Boolean =
        triggerNote == null &&
            triggerMmc == null &&
            triggerRealtime == null &&
            triggerProgram == null &&
            triggerSysEx == null &&
            triggerSong == null

    /** True when [candidate] should replace this mapping inside the same engine bank. */
    fun conflictsInSameBankWith(candidate: MidiMapping): Boolean {
        if (effectiveBankId() != candidate.effectiveBankId()) return false
        if (effectiveTarget() == candidate.effectiveTarget()) return true
        val candSysEx = candidate.triggerSysEx
        if (!candSysEx.isNullOrBlank()) return triggerSysEx == candSysEx
        val candMmc = candidate.triggerMmc
        if (candMmc != null) return triggerMmc == candMmc
        val candRt = candidate.triggerRealtime
        if (candRt != null) return triggerRealtime == candRt
        val candSong = candidate.triggerSong
        if (candSong != null) return triggerSong == candSong
        val candProg = candidate.triggerProgram
        if (candProg != null) return triggerProgram == candProg && triggerChannel == candidate.triggerChannel
        val candNote = candidate.triggerNote
        if (candNote != null) {
            return triggerNote == candNote && triggerChannel == candidate.triggerChannel
        }
        return isContinuousCcMapping() &&
            ccNumber == candidate.ccNumber &&
            (triggerChannel == candidate.triggerChannel || triggerChannel == null || candidate.triggerChannel == null)
    }
}

/** Persistence contract for app-wide banked MIDI CC mappings. */
interface MidiMappingRepository {
    val mappingsFlow: Flow<List<MidiMapping>>

    suspend fun saveMappings(mappings: List<MidiMapping>)

    suspend fun clearMappings()

    suspend fun clearBankMappings(bankId: String)

    suspend fun addMapping(mapping: MidiMapping)

    suspend fun removeMappingByTarget(target: MidiTarget)

    suspend fun removeMapping(
        ccNumber: Int,
        bankId: String? = null,
    )

    suspend fun findMapping(
        ccNumber: Int,
        bankId: String? = null,
    ): MidiMapping?

    suspend fun loadMappings(): List<MidiMapping>
}

/**
 * Application-level [DataStore] for MIDI mapping persistence.
 *
 * All mappings across every engine bank are serialised as a single JSON array stored
 * under one preferences key so user controller layouts persist app-wide across sessions.
 */
class MidiMappingStore(private val context: Context) : MidiMappingRepository {

    companion object {
        private val MAPPINGS_KEY = stringPreferencesKey("mappings")
    }

    private val mutex = Mutex()

    private val json = Json {
        ignoreUnknownKeys = true
        // Allow serialising sealed-class hierarchies without explicit @SerialName
        // by using the class discriminator.
        classDiscriminator = "type"
    }

    /** Reactive stream of the current mapping list. */
    override val mappingsFlow: Flow<List<MidiMapping>> = context.mappingStore.data.map { prefs ->
        decodeMappingsSafely(prefs[MAPPINGS_KEY])
    }

    /** Replace all mappings. */
    override suspend fun saveMappings(mappings: List<MidiMapping>) {
        mutex.withLock {
            writeMappingsLocked(mappings)
        }
    }

    /** Remove every mapping across all banks. */
    override suspend fun clearMappings() {
        mutex.withLock {
            context.mappingStore.edit { prefs ->
                prefs.remove(MAPPINGS_KEY)
            }
        }
    }

    /** Remove every mapping in a specific [bankId] while preserving all other banks. */
    override suspend fun clearBankMappings(bankId: String) {
        mutex.withLock {
            val current = readMappingsLocked().toMutableList()
            current.removeAll { it.effectiveBankId() == bankId }
            writeMappingsLocked(current)
        }
    }

    /**
     * Add (or overwrite) a single mapping within its own engine bank.
     *
     * Any existing mapping in the same bank with the same CC number or same target is
     * replaced without disturbing mappings in other engine banks.
     */
    override suspend fun addMapping(mapping: MidiMapping) {
        mutex.withLock {
            val bank = mapping.effectiveBankId()
            val normalized = mapping.copy(bankId = bank)
            val current = readMappingsLocked().toMutableList()
            current.removeAll { it.conflictsInSameBankWith(normalized) }
            current.add(normalized)
            writeMappingsLocked(current)
        }
    }

    /** Remove every mapping that targets the given [target]. */
    override suspend fun removeMappingByTarget(target: MidiTarget) {
        mutex.withLock {
            val current = readMappingsLocked().toMutableList()
            current.removeAll { it.effectiveTarget() == target }
            writeMappingsLocked(current)
        }
    }

    /** Remove every mapping for [ccNumber] (scoped to [bankId] when provided). */
    override suspend fun removeMapping(
        ccNumber: Int,
        bankId: String?,
    ) {
        mutex.withLock {
            val current = readMappingsLocked().toMutableList()
            current.removeAll {
                it.isContinuousCcMapping() &&
                    it.ccNumber == ccNumber &&
                    (bankId == null || it.effectiveBankId() == bankId)
            }
            writeMappingsLocked(current)
        }
    }

    /** Return the active mapping for [ccNumber] (optionally in [bankId]), or `null`. */
    override suspend fun findMapping(
        ccNumber: Int,
        bankId: String?,
    ): MidiMapping? {
        return loadMappings().find {
            it.isContinuousCcMapping() &&
                it.ccNumber == ccNumber &&
                (bankId == null || it.effectiveBankId() == bankId)
        }
    }

    /** One-shot snapshot of all persisted mappings. */
    override suspend fun loadMappings(): List<MidiMapping> = readMappingsLocked()

    private fun decodeMappingsSafely(raw: String?): List<MidiMapping> {
        if (raw.isNullOrBlank()) return emptyList()
        try {
            return json.decodeFromString<List<MidiMapping>>(raw)
        } catch (_: Exception) {
            // Fall back to element-wise decoding so one invalid entry cannot wipe other engine banks.
        }
        return try {
            val arr = json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
            arr.mapNotNull { elem ->
                runCatching { json.decodeFromJsonElement<MidiMapping>(elem) }.getOrNull()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun readMappingsLocked(): List<MidiMapping> {
        val prefs = context.mappingStore.data.first()
        return decodeMappingsSafely(prefs[MAPPINGS_KEY])
    }

    private suspend fun writeMappingsLocked(mappings: List<MidiMapping>) {
        context.mappingStore.edit { prefs ->
            prefs[MAPPINGS_KEY] = json.encodeToString(mappings)
        }
    }
}

/** Application-scoped [DataStore] for MIDI mappings. */
private val Context.mappingStore: DataStore<Preferences> by preferencesDataStore(name = "midi_mappings")
