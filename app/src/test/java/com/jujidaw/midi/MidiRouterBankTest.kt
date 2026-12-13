package com.jujidaw.midi

import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.data.CHANNEL_PRESSURE_VIRTUAL_CC
import com.jujidaw.data.MIDI_BANK_GLOBAL
import com.jujidaw.data.MIDI_BANK_SUBTRACTIVE
import com.jujidaw.data.MidiMapping
import com.jujidaw.data.MidiMappingRepository
import com.jujidaw.data.PITCH_BEND_VIRTUAL_CC
import com.jujidaw.data.midiBankForTarget
import com.jujidaw.model.MidiTarget
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.ui.keyboard.KeyboardTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryMidiMappingRepository : MidiMappingRepository {
    private val state = MutableStateFlow<List<MidiMapping>>(emptyList())
    override val mappingsFlow: Flow<List<MidiMapping>> = state.asStateFlow()

    override suspend fun saveMappings(mappings: List<MidiMapping>) {
        state.value = mappings
    }

    override suspend fun clearMappings() {
        state.value = emptyList()
    }

    override suspend fun clearBankMappings(bankId: String) {
        state.value = state.value.filterNot { it.effectiveBankId() == bankId }
    }

    override suspend fun addMapping(mapping: MidiMapping) {
        val bank = mapping.effectiveBankId()
        val normalized = mapping.copy(bankId = bank)
        state.value = state.value.filterNot { it.conflictsInSameBankWith(normalized) } + normalized
    }

    override suspend fun removeMappingByTarget(target: MidiTarget) {
        state.value = state.value.filterNot { it.effectiveTarget() == target }
    }

    override suspend fun removeMapping(
        ccNumber: Int,
        bankId: String?,
    ) {
        state.value =
            state.value.filterNot {
                it.ccNumber == ccNumber && (bankId == null || it.effectiveBankId() == bankId)
            }
    }

    override suspend fun findMapping(
        ccNumber: Int,
        bankId: String?,
    ): MidiMapping? =
        state.value.firstOrNull {
            it.ccNumber == ccNumber && (bankId == null || it.effectiveBankId() == bankId)
        }

    override suspend fun loadMappings(): List<MidiMapping> = state.value
}

class MidiRouterBankTest {
    @Test
    fun sameCcMapsIndependentlyAcrossAllFiveFm1EnginesWithoutCollision() =
        runBlocking {
            val repo = InMemoryMidiMappingRepository()
            var activeTrack = 0
            val trackSources =
                mutableMapOf<Int, TrackSoundSource>(
                    0 to TrackSoundSource.FirmwareModule("x0x", 0),
                    1 to TrackSoundSource.FirmwareModule("hortator", 0),
                    2 to TrackSoundSource.FirmwareModule("dxsloop", 0),
                    3 to TrackSoundSource.FirmwareModule("fimba", 0),
                    4 to TrackSoundSource.FirmwareModule("jiant", 0),
                )
            val encoderEvents = mutableListOf<Triple<String, Int, Int>>()
            val buttonEvents = mutableListOf<Triple<String, Int, Boolean>>()
            val moduleCcEvents = mutableListOf<Triple<String, Int, Float>>()

            val router =
                MidiRouter(
                    mappingStore = repo,
                    activeTrackProvider = { activeTrack },
                    trackSourceProvider = { trackSources[it] ?: TrackSoundSource.Subtractive },
                    moduleCcSender = { mod, _, cc, v ->
                        moduleCcEvents += Triple(mod, cc, v)
                        true
                    },
                    fm1EncoderTurner = { mod, role, steps ->
                        encoderEvents += Triple(mod, role, steps)
                        true
                    },
                    fm1ButtonSetter = { mod, bit, down ->
                        buttonEvents += Triple(mod, bit, down)
                        true
                    },
                )

            // 1. Learn CC 21 on X0X -> ENC_K1 (primed at 0.0f without jumping on capture)
            activeTrack = 0
            router.startLearn(MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K1))
            router.processCc(ccNumber = 21, value = 0.0f)
            assertTrue("Learning encoder must not emit steps on capture", encoderEvents.isEmpty())

            // 2. Learn CC 21 on Hortator -> Quick CC 74 Cutoff
            activeTrack = 1
            router.startLearn(MidiTarget.ModuleCcTarget("hortator", 0, 74))
            router.processCc(ccNumber = 21, value = 0.5f)
            assertEquals(listOf(Triple("hortator", 74, 0.5f)), moduleCcEvents)
            moduleCcEvents.clear()

            // 3. Learn CC 21 on sloopDX -> BTN_PLAY (must not fire button press during learn)
            activeTrack = 2
            router.startLearn(MidiTarget.Fm1ButtonTarget("dxsloop", Fm1NativeBridge.BTN_PLAY))
            router.processCc(ccNumber = 21, value = 1.0f)
            assertTrue("Learning button must not fire press during capture", buttonEvents.isEmpty())

            // 4. Learn CC 21 on FiMba-1 -> Quick CC 73 Hardness
            activeTrack = 3
            router.startLearn(MidiTarget.ModuleCcTarget("fimba", 0, 73))
            router.processCc(ccNumber = 21, value = 0.75f)
            moduleCcEvents.clear()

            // 5. Learn CC 21 on JIANT -> ENC_SELECT
            activeTrack = 4
            router.startLearn(MidiTarget.Fm1EncoderTarget("jiant", Fm1NativeBridge.ENC_SELECT))
            router.processCc(ccNumber = 21, value = 0.5f)

            // All 5 banks coexist simultaneously
            assertEquals(5, router.mappings.value.size)

            // Verify switching active engine dispatches CC 21 strictly to that engine's bank
            activeTrack = 0 // x0x -> K1 encoder delta (+10 raw units -> +5 steps)
            router.processCc(ccNumber = 21, value = 10f / 127f)
            assertEquals(listOf(Triple("x0x", Fm1NativeBridge.ENC_K1, 5)), encoderEvents)
            assertTrue(moduleCcEvents.isEmpty())
            assertTrue(buttonEvents.isEmpty())

            encoderEvents.clear()
            activeTrack = 1 // hortator -> Quick CC 74
            router.processCc(ccNumber = 21, value = 0.25f)
            assertEquals(listOf(Triple("hortator", 74, 0.25f)), moduleCcEvents)
            assertTrue(encoderEvents.isEmpty())

            moduleCcEvents.clear()
            activeTrack = 2 // dxsloop -> BTN_PLAY press & release
            router.processCc(ccNumber = 21, value = 1.0f)
            router.processCc(ccNumber = 21, value = 0.0f)
            assertEquals(
                listOf(
                    Triple("dxsloop", Fm1NativeBridge.BTN_PLAY, true),
                    Triple("dxsloop", Fm1NativeBridge.BTN_PLAY, false),
                ),
                buttonEvents,
            )

            buttonEvents.clear()
            activeTrack = 3 // fimba -> Quick CC 73
            router.processCc(ccNumber = 21, value = 0.9f)
            assertEquals(listOf(Triple("fimba", 73, 0.9f)), moduleCcEvents)

            moduleCcEvents.clear()
            activeTrack = 4 // jiant -> SELECT encoder delta (-4 raw units -> -2 steps)
            router.processCc(ccNumber = 21, value = (64f - 4f) / 127f)
            assertEquals(listOf(Triple("jiant", Fm1NativeBridge.ENC_SELECT, -2)), encoderEvents)

            // Simulate next app session loading from the same repository
            Thread.sleep(50L)
            val nextSessionRouter =
                MidiRouter(
                    mappingStore = repo,
                    activeTrackProvider = { activeTrack },
                    trackSourceProvider = { trackSources[it] ?: TrackSoundSource.Subtractive },
                    moduleCcSender = { mod, _, cc, v ->
                        moduleCcEvents += Triple(mod, cc, v)
                        true
                    },
                )
            nextSessionRouter.load()
            Thread.sleep(50L)
            moduleCcEvents.clear()
            activeTrack = 1 // hortator
            nextSessionRouter.processCc(ccNumber = 21, value = 0.6f)
            assertEquals(listOf(Triple("hortator", 74, 0.6f)), moduleCcEvents)
        }

    @Test
    fun boxesFocusOverridesActiveBankAndRestoresWhenCleared() =
        runBlocking {
            val repo = InMemoryMidiMappingRepository()
            repo.addMapping(MidiMapping(ccNumber = 19, target = MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_REC)))
            repo.addMapping(MidiMapping(ccNumber = 19, target = MidiTarget.ModuleCcTarget("fimba", 0, 91)))

            val ccEvents = mutableListOf<Triple<String, Int, Float>>()
            val btnEvents = mutableListOf<Triple<String, Int, Boolean>>()
            val router =
                MidiRouter(
                    mappingStore = repo,
                    activeTrackProvider = { 0 },
                    trackSourceProvider = { TrackSoundSource.FirmwareModule("x0x", 0) },
                    moduleCcSender = { mod, _, cc, v ->
                        ccEvents += Triple(mod, cc, v)
                        true
                    },
                    fm1ButtonSetter = { mod, bit, down ->
                        btnEvents += Triple(mod, bit, down)
                        true
                    },
                )
            router.replaceMappings(repo.loadMappings())

            // Active track is X0X, so CC 19 triggers X0X REC
            router.processCc(19, 1.0f)
            assertEquals(listOf(Triple("x0x", Fm1NativeBridge.BTN_REC, true)), btnEvents)
            btnEvents.clear()

            // Browsing FiMba-1 in Boxes switches bank focus to FiMba-1 (and releases held X0X button)
            router.focusedModuleBankId = "fimba"
            router.focusedTrackIndex = 2
            assertEquals("fimba", router.activeEngineBankId())
            assertEquals(listOf(Triple("x0x", Fm1NativeBridge.BTN_REC, false)), btnEvents)
            btnEvents.clear()
            router.processCc(19, 0.4f)
            assertEquals(listOf(Triple("fimba", 91, 0.4f)), ccEvents)
            assertTrue(btnEvents.isEmpty())

            // Leaving Boxes restores track-based bank ("x0x")
            router.focusedModuleBankId = null
            router.focusedTrackIndex = null
            assertEquals("x0x", router.activeEngineBankId())
        }

    @Test
    fun clearBankAndRemoveTargetPreserveOtherEngineBanks() =
        runBlocking {
            val repo = InMemoryMidiMappingRepository()
            val x0xTarget = MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K1)
            val x0xBtn = MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_PLAY)
            val hortatorTarget = MidiTarget.Fm1ButtonTarget("hortator", Fm1NativeBridge.BTN_HOME)
            val subTarget = MidiTarget.SynthParam(10)
            repo.addMapping(MidiMapping(ccNumber = 20, target = x0xTarget))
            repo.addMapping(MidiMapping(ccNumber = 21, target = x0xBtn))
            repo.addMapping(MidiMapping(ccNumber = 20, target = hortatorTarget))
            repo.addMapping(MidiMapping(ccNumber = 20, target = subTarget))

            val router = MidiRouter(repo)
            router.replaceMappings(repo.loadMappings())

            router.removeMappingForTarget(x0xTarget)
            assertNull(router.mappings.value.firstOrNull { it.effectiveTarget() == x0xTarget })
            assertEquals(3, router.mappings.value.size)

            router.clearBankMappings("x0x")
            assertEquals(2, router.mappings.value.size)
            assertTrue(router.mappings.value.any { it.effectiveBankId() == "hortator" })
            assertTrue(router.mappings.value.any { it.effectiveBankId() == MIDI_BANK_SUBTRACTIVE })
        }

    @Test
    fun newTargetsSerializeAndComputeBankIdsAndDisplayLabelsAccurately() {
        val json = Json { classDiscriminator = "type" }
        val encoderTarget: MidiTarget = MidiTarget.Fm1EncoderTarget("dxsloop", Fm1NativeBridge.ENC_K2)
        val buttonTarget: MidiTarget = MidiTarget.Fm1ButtonTarget("hortator", Fm1NativeBridge.BTN_HOME)

        val decEnc = json.decodeFromString<MidiTarget>(json.encodeToString(encoderTarget))
        val decBtn = json.decodeFromString<MidiTarget>(json.encodeToString(buttonTarget))
        assertEquals(encoderTarget, decEnc)
        assertEquals(buttonTarget, decBtn)
        assertEquals("DXSLOOP K2", decEnc.displayLabel)
        assertEquals("HORTATOR HOME", decBtn.displayLabel)

        assertEquals("dxsloop", midiBankForTarget(encoderTarget))
        assertEquals("hortator", midiBankForTarget(buttonTarget))
        assertEquals(MIDI_BANK_GLOBAL, midiBankForTarget(MidiTarget.MasterFader))
        assertEquals("x0x", MidiMapping(ccNumber = 12, target = MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_PLAY)).effectiveBankId())
        assertFalse(MidiMapping(ccNumber = 74).effectiveBankId().isBlank())
    }

    @Test
    fun switchingBankClearingOrNaNInputsReleaseHeldButtonsWithoutStuckBitsOrExceptions() {
        val repo = InMemoryMidiMappingRepository()
        val btnEvents = mutableListOf<Triple<String, Int, Boolean>>()
        val encEvents = mutableListOf<Triple<String, Int, Int>>()
        var activeTrack = 0
        val sources =
            mapOf<Int, TrackSoundSource>(
                0 to TrackSoundSource.FirmwareModule("x0x", 0),
                1 to TrackSoundSource.FirmwareModule("hortator", 0),
            )
        val router =
            MidiRouter(
                mappingStore = repo,
                activeTrackProvider = { activeTrack },
                trackSourceProvider = { sources[it] ?: TrackSoundSource.Subtractive },
                fm1ButtonSetter = { mod, bit, down ->
                    btnEvents += Triple(mod, bit, down)
                    true
                },
                fm1EncoderTurner = { mod, role, steps ->
                    encEvents += Triple(mod, role, steps)
                    true
                },
            )
        router.load()

        // Map CC 30 -> X0X PLAY button and hold it down, then switch focused bank to Hortator.
        router.startLearn(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_PLAY))
        router.processCc(30, 1.0f)
        router.processCc(30, 1.0f) // pressed
        router.focusedModuleBankId = "hortator" // switching focus must release held X0X button
        assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_PLAY, false)))

        // Map CC 31 -> X0X REC button, hold it down, then overwrite CC 31 via learn -> must release REC
        btnEvents.clear()
        router.focusedModuleBankId = "x0x"
        router.startLearn(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_REC))
        router.processCc(31, 1.0f)
        router.processCc(31, 1.0f) // pressed
        router.startLearn(MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K2))
        router.processCc(31, 0.5f)
        assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_REC, false)))

        // Clearing bank after holding PLAY releases it; sequential learn immediately after remains present
        btnEvents.clear()
        router.processCc(30, 1.0f) // hold PLAY again
        router.clearBankMappings("x0x")
        assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_PLAY, false)))
        router.startLearn(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_HOME))
        router.processCc(32, 0.0f)
        Thread.sleep(60L)
        assertTrue(
            router.mappings.value.any {
                it.ccNumber == 32 &&
                    it.effectiveTarget() == MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_HOME)
            },
        )

        // Malformed NaN / Inf CC values never crash encoder/button dispatch
        router.applyValueToTarget(MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K1), Float.NaN, sourceCc = 40)
        router.applyValueToTarget(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_HOME), Float.POSITIVE_INFINITY, sourceCc = 32)
        assertEquals(Triple("x0x", Fm1NativeBridge.BTN_HOME, false), btnEvents.last())
        assertTrue(encEvents.isEmpty())
    }

    @Test
    fun padNotesLearnPanelButtonsWithoutStealingKeysFocusedBoxPlaysNotesAndPitchBendStripMapsOrBends() {
        val repo = InMemoryMidiMappingRepository()
        val btnEvents = mutableListOf<Triple<String, Int, Boolean>>()
        val noteOnEvents = mutableListOf<Triple<Int, Int, Int>>()
        val noteOffEvents = mutableListOf<Pair<Int, Int>>()
        val pbEvents = mutableListOf<Pair<Int, Float>>()
        val moduleCcEvents = mutableListOf<Triple<String, Int, Float>>()

        val sources =
            mapOf<Int, TrackSoundSource>(
                0 to TrackSoundSource.Subtractive,
                2 to TrackSoundSource.FirmwareModule("x0x", 0),
                3 to TrackSoundSource.FirmwareModule("fimba", 0),
            )
        val router =
            MidiRouter(
                mappingStore = repo,
                activeTrackProvider = { 0 },
                trackSourceProvider = { sources[it] ?: TrackSoundSource.Subtractive },
                moduleCcSender = { mod, _, cc, v ->
                    moduleCcEvents += Triple(mod, cc, v)
                    true
                },
                pitchBendSender = { trk, v ->
                    pbEvents += trk to v
                    true
                },
                fm1ButtonSetter = { mod, bit, down ->
                    btnEvents += Triple(mod, bit, down)
                    true
                },
                noteOnHook = { trk, note, vel ->
                    noteOnEvents += Triple(trk, note, vel)
                    true
                },
                noteOffHook = { trk, note ->
                    noteOffEvents += trk to note
                    true
                },
            )
        router.load()

        // Viewing X0X on Track 2 inside Boxes routes hardware keys to Track 2 even if activeTrack=0 & keyboardTarget=SamplerA
        router.keyboardTarget = KeyboardTarget.SamplerA
        router.focusedModuleBankId = "x0x"
        router.focusedTrackIndex = 2

        router.processNoteOn(note = 60, velocity = 100, channel = 0)
        router.processNoteOff(note = 60, channel = 0)
        assertEquals(listOf(Triple(2, 60, 100)), noteOnEvents)
        assertEquals(listOf(2 to 60), noteOffEvents)
        noteOnEvents.clear()
        noteOffEvents.clear()

        // Learn hardware drum pad (Channel 10 = 9, Note 60) -> X0X PLAY button without triggering button or musical note
        router.startLearn(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_PLAY))
        router.processNoteOn(note = 60, velocity = 120, channel = 9)
        assertTrue(btnEvents.isEmpty())
        assertTrue(noteOnEvents.isEmpty())
        val padMapping =
            router.mappings.value.single {
                it.effectiveTarget() == MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_PLAY)
            }
        assertEquals("N60", padMapping.inputBadge())

        // Map a second pad note (Ch10 N61 -> X0X REC) and confirm N60 + N61 pad mappings coexist in the x0x bank
        router.startLearn(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_REC))
        router.processNoteOn(note = 61, velocity = 110, channel = 9)
        assertTrue(
            router.mappings.value.any {
                it.triggerNote == 60 && it.effectiveTarget() == MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_PLAY)
            },
        )
        assertTrue(
            router.mappings.value.any {
                it.triggerNote == 61 && it.effectiveTarget() == MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_REC)
            },
        )

        // Pressing Pad on Ch10 triggers X0X PLAY; pressing Note 60 on Keyboard Ch0 still plays X0X keys!
        router.processNoteOn(note = 60, velocity = 127, channel = 9)
        router.processNoteOff(note = 60, channel = 9)
        assertEquals(
            listOf(
                Triple("x0x", Fm1NativeBridge.BTN_PLAY, true),
                Triple("x0x", Fm1NativeBridge.BTN_PLAY, false),
            ),
            btnEvents,
        )
        assertTrue(noteOnEvents.isEmpty())

        router.processNoteOn(note = 60, velocity = 95, channel = 0)
        assertEquals(listOf(Triple(2, 60, 95)), noteOnEvents)

        // Tactile Pitch Bend strip bends pitch natively when unmapped on X0X, and maps to "PB" when learned on FiMba
        router.processPitchBend(value = 0.5f, channel = 0)
        assertEquals(listOf(2 to 0.5f), pbEvents)
        pbEvents.clear()

        router.focusedModuleBankId = "fimba"
        router.focusedTrackIndex = 3
        router.startLearn(MidiTarget.ModuleCcTarget("fimba", 0, 74))
        router.processPitchBend(value = 0.5f, channel = 0)
        assertEquals(listOf(Triple("fimba", 74, 0.75f)), moduleCcEvents)
        val pbMapping =
            router.mappings.value.single {
                it.effectiveTarget() == MidiTarget.ModuleCcTarget("fimba", 0, 74)
            }
        assertEquals(PITCH_BEND_VIRTUAL_CC, pbMapping.ccNumber)
        assertEquals("PB", pbMapping.inputBadge())
        assertTrue(pbEvents.isEmpty())
    }

    @Test
    fun nonKnobTransportButtonsAndAntiJitterSettlingAndLiveUiFlowsWorkCleanly() {
        val repo = InMemoryMidiMappingRepository()
        var fakeNowMs = 1000L
        val btnEvents = mutableListOf<Triple<String, Int, Boolean>>()
        val pcEvents = mutableListOf<Pair<Int, Int>>()

        val router =
            MidiRouter(
                mappingStore = repo,
                activeTrackProvider = { 0 },
                trackSourceProvider = { TrackSoundSource.FirmwareModule("x0x", 0) },
                programChangeSender = { trk, prog ->
                    pcEvents += trk to prog
                    true
                },
                fm1ButtonSetter = { mod, bit, down ->
                    btnEvents += Triple(mod, bit, down)
                    Fm1NativeBridge.setMidiButtonPressed(mod, bit, down)
                    true
                },
                clockTimeMs = { fakeNowMs },
                pulseDurationMs = 20L,
            )
        router.load()

        // 1. Live encoder UI angle updates when MIDI drives an encoder
        val baselineAngle = Fm1NativeBridge.encoderAnglesFlow.value["x0x" to Fm1NativeBridge.ENC_K1] ?: -90f
        router.startLearn(MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K1))
        router.processCc(ccNumber = 14, value = 64f / 127f)
        // Trailing ADC jitter (+/-2 raw counts) within 1.5s on CC 14 must NOT hijack K2 when K2 is armed
        router.startLearn(MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K2))
        fakeNowMs += 200L
        router.processCc(ccNumber = 14, value = 66f / 127f) // drives K1 (+1 step), K2 stays armed!
        assertEquals(MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K2), router.learnTarget)
        val afterTurnAngle = Fm1NativeBridge.encoderAnglesFlow.value["x0x" to Fm1NativeBridge.ENC_K1] ?: -90f
        assertEquals(baselineAngle + 18f, afterTurnAngle, 0.01f)

        // Turning a different knob CC 15 maps K2 cleanly while preserving K1=CC14
        router.processCc(ccNumber = 15, value = 0.5f)
        assertNull(router.learnTarget)
        val k1Map = router.mappings.value.single { it.effectiveTarget() == MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K1) }
        val k2Map = router.mappings.value.single { it.effectiveTarget() == MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K2) }
        assertEquals(14, k1Map.ccNumber)
        assertEquals(15, k2Map.ccNumber)

        // 2. MMC transport Play button -> BTN_PLAY pulses down + auto-releases & mirrors midiHeldButtonsFlow
        router.startLearn(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_PLAY))
        router.processMmc(0x02) // MMC Play
        assertEquals(
            "MMC PL",
            router.mappings.value.single { it.effectiveTarget() == MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_PLAY) }.inputBadge(),
        )
        btnEvents.clear()
        router.processMmc(0x02)
        assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_PLAY, true)))
        assertTrue(((Fm1NativeBridge.midiHeldButtonsFlow.value["x0x"] ?: 0) and (1 shl Fm1NativeBridge.BTN_PLAY)) != 0)
        Thread.sleep(60L)
        assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_PLAY, false)))
        assertEquals(0, (Fm1NativeBridge.midiHeldButtonsFlow.value["x0x"] ?: 0) and (1 shl Fm1NativeBridge.BTN_PLAY))

        // 3. RealTime Start (0xFA) & Program Change button & Active-low/Toggle CC button
        router.startLearn(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_REC))
        router.processSystemTransport(0xFA)
        assertEquals(
            "RT ST",
            router.mappings.value.single { it.effectiveTarget() == MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_REC) }.inputBadge(),
        )
        btnEvents.clear()
        router.processSystemTransport(0xFA)
        assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_REC, true)))
        Thread.sleep(60L)
        assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_REC, false)))

        router.startLearn(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_HOME))
        router.processProgramChange(5, channel = 0)
        btnEvents.clear()
        router.processProgramChange(5, channel = 0)
        assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_HOME, true)))
        router.processProgramChange(6, channel = 0) // unmapped PC falls through to preset change
        assertEquals(listOf(0 to 6), pcEvents)

        // Toggle / active-low CC button (learned at 0f auto-enables pulseOnAnyCcEdge)
        val fxTarget = MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_FX)
        router.startLearn(fxTarget)
        router.processCc(115, 0f)
        assertTrue(router.mappings.value.single { it.effectiveTarget() == fxTarget }.pulseOnAnyCcEdge)
        btnEvents.clear()
        router.processCc(115, 1f)
        assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_FX, true)))
        Thread.sleep(60L)
        assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_FX, false)))

        // Re-learning the SAME CC button immediately (within 1.5s, same val=1f) to BTN_EDIT must NOT be jitter-blocked!
        val playCcTarget = MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_OCTUP)
        val editCcTarget = MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_EDIT)
        router.startLearn(playCcTarget)
        router.processCc(116, 1.0f)
        router.startLearn(editCcTarget)
        fakeNowMs += 100L
        router.processCc(116, 1.0f)
        assertNull(router.learnTarget)
        assertEquals(editCcTarget, router.mappings.value.single { it.ccNumber == 116 }.effectiveTarget())

        // Toggling PULSE <-> HOLD mode flips pulseOnAnyCcEdge on CC button mappings
        router.toggleButtonPulseMode(editCcTarget)
        assertTrue(router.mappings.value.single { it.effectiveTarget() == editCcTarget }.pulseOnAnyCcEdge)
        router.toggleButtonPulseMode(editCcTarget)
        assertFalse(router.mappings.value.single { it.effectiveTarget() == editCcTarget }.pulseOnAnyCcEdge)

        // JSON serialization preserves triggerMmc, triggerRealtime, triggerProgram, triggerSysEx, triggerSong, pulseOnAnyCcEdge, and PerformFx
        val withExtra =
            router.mappings.value +
                MidiMapping(
                    ccNumber = CHANNEL_PRESSURE_VIRTUAL_CC,
                    target = MidiTarget.PerformFx("stutter"),
                ) +
                MidiMapping(
                    ccNumber = -1,
                    target = MidiTarget.Fm1ButtonTarget("jiant", Fm1NativeBridge.BTN_SAVE),
                    triggerSysEx = "00203301",
                )
        val json = Json { classDiscriminator = "type"; ignoreUnknownKeys = true }
        val roundTripped = json.decodeFromString<List<MidiMapping>>(json.encodeToString(withExtra))
        assertEquals(withExtra.toSet(), roundTripped.toSet())
    }

    @Test
    fun delayedPotJitterNeverHijacksSecondEncoderAndSysExLoadMergeAndChannelFollowWork() =
        runBlocking {
            val delayedRepo =
                object : MidiMappingRepository {
                    private val backed = InMemoryMidiMappingRepository()

                    override val mappingsFlow: Flow<List<MidiMapping>> = backed.mappingsFlow

                    override suspend fun saveMappings(mappings: List<MidiMapping>) = backed.saveMappings(mappings)

                    override suspend fun clearMappings() = backed.clearMappings()

                    override suspend fun clearBankMappings(bankId: String) = backed.clearBankMappings(bankId)

                    override suspend fun addMapping(mapping: MidiMapping) = backed.addMapping(mapping)

                    override suspend fun removeMappingByTarget(target: MidiTarget) = backed.removeMappingByTarget(target)

                    override suspend fun removeMapping(ccNumber: Int, bankId: String?) = backed.removeMapping(ccNumber, bankId)

                    override suspend fun findMapping(ccNumber: Int, bankId: String?) = backed.findMapping(ccNumber, bankId)

                    override suspend fun loadMappings(): List<MidiMapping> {
                        delay(40L)
                        return backed.loadMappings()
                    }
                }
            delayedRepo.addMapping(
                MidiMapping(ccNumber = 19, target = MidiTarget.Fm1EncoderTarget("jiant", Fm1NativeBridge.ENC_K1)),
            )

            var fakeNowMs = 1000L
            var activeTrack = 0
            val moduleCcChannels = mutableListOf<Triple<String, Int, Int>>()
            val btnEvents = mutableListOf<Triple<String, Int, Boolean>>()
            val router =
                MidiRouter(
                    mappingStore = delayedRepo,
                    activeTrackProvider = { activeTrack },
                    trackSourceProvider = { trk ->
                        when (trk) {
                            0 -> TrackSoundSource.FirmwareModule("x0x", 0)
                            1 -> TrackSoundSource.FirmwareModule("x0x", 2)
                            else -> TrackSoundSource.Subtractive
                        }
                    },
                    moduleCcSender = { mod, ch, cc, _ ->
                        moduleCcChannels += Triple(mod, ch, cc)
                        true
                    },
                    fm1ButtonSetter = { mod, bit, down ->
                        btnEvents += Triple(mod, bit, down)
                        true
                    },
                    clockTimeMs = { fakeNowMs },
                    pulseDurationMs = 20L,
                )

            // Mutate BEFORE slow disk load() finishes; persisted 'jiant' bank must merge instead of vanishing!
            router.load()
            router.startLearn(MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K1))
            router.processCc(ccNumber = 14, value = 64f / 127f)
            Thread.sleep(100L)
            assertTrue(router.mappings.value.any { it.effectiveBankId() == "jiant" })
            assertTrue(router.mappings.value.any { it.effectiveBankId() == "x0x" })

            // Turn Knob 1 (CC 14) slightly higher (64 -> 72), wait 3s (beyond old 1.5s!), then tap K2
            fakeNowMs += 200L
            router.processCc(ccNumber = 14, value = 72f / 127f)
            fakeNowMs += 3000L
            router.startLearn(MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K2))
            // +/-4 LSB pot jitter around 72 after arming K2 must NOT steal K2!
            router.processCc(ccNumber = 14, value = 76f / 127f)
            assertEquals(MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K2), router.learnTarget)

            // Moving a different knob CC 15 maps K2 cleanly while keeping K1 on CC 14
            router.processCc(ccNumber = 15, value = 0.5f)
            assertNull(router.learnTarget)
            assertEquals(14, router.mappings.value.single { it.effectiveTarget() == MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K1) }.ccNumber)
            assertEquals(15, router.mappings.value.single { it.effectiveTarget() == MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K2) }.ccNumber)

            // Vendor SysEx button & Song Select button map and pulse FM-1 buttons
            router.startLearn(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_SAVE))
            router.processSysEx("00203301")
            btnEvents.clear()
            router.processSysEx("00203301")
            assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_SAVE, true)))
            Thread.sleep(60L)
            assertTrue(btnEvents.contains(Triple("x0x", Fm1NativeBridge.BTN_SAVE, false)))

            // Quick CC mapped on Track 0 (channel 0) follows Track 1 (x0x channel 2) when active
            router.startLearn(MidiTarget.ModuleCcTarget("x0x", 0, 74))
            router.processCc(ccNumber = 71, value = 0.25f)
            moduleCcChannels.clear()
            activeTrack = 1 // x0x on channel 2
            router.processCc(ccNumber = 71, value = 0.75f)
            assertEquals(listOf(Triple("x0x", 2, 74)), moduleCcChannels)
            assertTrue((router.lastIncomingMidiEvent.value ?: "").startsWith("CC71"))
        }

    @Test
    fun sameCcAcrossDifferentChannelsMapsDistinctEncodersIndependently() =
        runBlocking {
            val repo = InMemoryMidiMappingRepository()
            val encoderEvents = mutableListOf<Triple<String, Int, Int>>()
            val router =
                MidiRouter(
                    mappingStore = repo,
                    activeTrackProvider = { 0 },
                    trackSourceProvider = { TrackSoundSource.FirmwareModule("jiant", 0) },
                    fm1EncoderTurner = { mod, role, steps ->
                        encoderEvents += Triple(mod, role, steps)
                        true
                    },
                )
            router.load()

            // Graphite M25 factory preset: E1..E3 all send CC 10 on Channels 1..3 (0..2).
            router.startLearn(MidiTarget.Fm1EncoderTarget("jiant", Fm1NativeBridge.ENC_SELECT))
            router.processCc(ccNumber = 10, value = 64f / 127f, channel = 0)
            router.startLearn(MidiTarget.Fm1EncoderTarget("jiant", Fm1NativeBridge.ENC_ALGO))
            router.processCc(ccNumber = 10, value = 64f / 127f, channel = 1)
            router.startLearn(MidiTarget.Fm1EncoderTarget("jiant", Fm1NativeBridge.ENC_PRESET))
            router.processCc(ccNumber = 10, value = 64f / 127f, channel = 2)

            val jiantMappings = router.mappings.value.filter { it.effectiveBankId() == "jiant" }
            assertEquals(3, jiantMappings.size)
            assertEquals(
                "CC10·1",
                jiantMappings.single { it.effectiveTarget() == MidiTarget.Fm1EncoderTarget("jiant", Fm1NativeBridge.ENC_SELECT) }.inputBadge(),
            )
            assertEquals(
                "CC10·2",
                jiantMappings.single { it.effectiveTarget() == MidiTarget.Fm1EncoderTarget("jiant", Fm1NativeBridge.ENC_ALGO) }.inputBadge(),
            )
            assertEquals(
                "CC10·3",
                jiantMappings.single { it.effectiveTarget() == MidiTarget.Fm1EncoderTarget("jiant", Fm1NativeBridge.ENC_PRESET) }.inputBadge(),
            )

            // Turning Knob 1 (CC 10 Ch 1) drives ONLY ENC_SELECT.
            encoderEvents.clear()
            router.processCc(ccNumber = 10, value = 70f / 127f, channel = 0)
            assertEquals(listOf(Triple("jiant", Fm1NativeBridge.ENC_SELECT, 3)), encoderEvents)

            // Turning Knob 2 (CC 10 Ch 2) drives ONLY ENC_ALGO.
            encoderEvents.clear()
            router.processCc(ccNumber = 10, value = 70f / 127f, channel = 1)
            assertEquals(listOf(Triple("jiant", Fm1NativeBridge.ENC_ALGO, 3)), encoderEvents)

            // Turning Knob 3 (CC 10 Ch 3) drives ONLY ENC_PRESET.
            encoderEvents.clear()
            router.processCc(ccNumber = 10, value = 70f / 127f, channel = 2)
            assertEquals(listOf(Triple("jiant", Fm1NativeBridge.ENC_PRESET, 3)), encoderEvents)

            // Reloading into a fresh MidiRouter session preserves all 3 distinct channel mappings.
            Thread.sleep(60L)
            val reloadedEvents = mutableListOf<Triple<String, Int, Int>>()
            val reloaded =
                MidiRouter(
                    mappingStore = repo,
                    activeTrackProvider = { 0 },
                    trackSourceProvider = { TrackSoundSource.FirmwareModule("jiant", 0) },
                    fm1EncoderTurner = { mod, role, steps ->
                        reloadedEvents += Triple(mod, role, steps)
                        true
                    },
                )
            reloaded.load()
            Thread.sleep(60L)
            assertEquals(3, reloaded.mappings.value.filter { it.effectiveBankId() == "jiant" }.size)
            reloaded.processCc(ccNumber = 10, value = 64f / 127f, channel = 1)
            reloaded.processCc(ccNumber = 10, value = 70f / 127f, channel = 1)
            assertEquals(listOf(Triple("jiant", Fm1NativeBridge.ENC_ALGO, 3)), reloadedEvents)

            // Legacy wildcard mapping (triggerChannel = null) still matches any channel until replaced.
            val legacyRouter =
                MidiRouter(
                    mappingStore = InMemoryMidiMappingRepository(),
                    activeTrackProvider = { 0 },
                    trackSourceProvider = { TrackSoundSource.FirmwareModule("x0x", 0) },
                    fm1EncoderTurner = { mod, role, steps ->
                        reloadedEvents += Triple(mod, role, steps)
                        true
                    },
                )
            legacyRouter.replaceMappings(
                listOf(MidiMapping(ccNumber = 10, triggerChannel = null, target = MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K1))),
            )
            reloadedEvents.clear()
            legacyRouter.processCc(ccNumber = 10, value = 64f / 127f, channel = 4)
            legacyRouter.processCc(ccNumber = 10, value = 70f / 127f, channel = 4)
            assertEquals(listOf(Triple("x0x", Fm1NativeBridge.ENC_K1, 3)), reloadedEvents)
        }

    @Test
    fun buttonLearnFlowClearsSuppressesLiveHoldDuringLearnAndBlocksTrailingReleaseHijack() =
        runBlocking {
            val repo = InMemoryMidiMappingRepository()
            var fakeNowMs = 1000L
            val btnEvents = mutableListOf<Triple<String, Int, Boolean>>()
            val noteOffEvents = mutableListOf<Pair<Int, Int>>()
            val router =
                MidiRouter(
                    mappingStore = repo,
                    activeTrackProvider = { 0 },
                    trackSourceProvider = { TrackSoundSource.FirmwareModule("jiant", 0) },
                    fm1ButtonSetter = { mod, bit, down ->
                        btnEvents += Triple(mod, bit, down)
                        Fm1NativeBridge.setMidiButtonPressed(mod, bit, down)
                        true
                    },
                    noteOffHook = { trk, note ->
                        noteOffEvents += trk to note
                        true
                    },
                    clockTimeMs = { fakeNowMs },
                )
            router.load()
            router.setLearnSessionActive("jiant", true)

            val gloTarget = MidiTarget.Fm1ButtonTarget("jiant", Fm1NativeBridge.BTN_GLO)
            val lfoTarget = MidiTarget.Fm1ButtonTarget("jiant", Fm1NativeBridge.BTN_LFO)

            // 1. learnTargetFlow updates immediately on startLearn and clears to null on capture.
            router.startLearn(gloTarget)
            assertEquals(gloTarget, router.learnTargetFlow.value)
            router.processCc(ccNumber = 20, value = 1.0f, channel = 0)
            assertNull(router.learnTargetFlow.value)
            assertTrue("Mapped button must not fire while learn session is active", btnEvents.isEmpty())
            assertEquals(0, Fm1NativeBridge.midiHeldButtonsFlow.value["jiant"] ?: 0)

            // 2. Pressing a newly mapped button while learn session is active does not hold it in firmware.
            router.processCc(ccNumber = 20, value = 1.0f, channel = 0)
            assertTrue(btnEvents.isEmpty())
            assertEquals(0, Fm1NativeBridge.midiHeldButtonsFlow.value["jiant"] ?: 0)

            // 3. Arming LFO and releasing Button 1 (CC 20 -> 0.0f) must NOT hijack LFO.
            router.startLearn(lfoTarget)
            fakeNowMs += 100L
            router.processCc(ccNumber = 20, value = 0.0f, channel = 0)
            assertEquals(lfoTarget, router.learnTargetFlow.value)

            // 4. Mapping GLO via Pad NoteOn(36, ch=9), arming LFO, and receiving trailing PolyAftertouch,
            // ChannelPressure, and NoteOff(36, ch=9) must NOT hijack LFO or emit spurious synth noteOff.
            router.startLearn(gloTarget)
            router.processNoteOn(note = 36, velocity = 110, channel = 9)
            assertNull(router.learnTargetFlow.value)
            router.startLearn(lfoTarget)
            fakeNowMs += 50L
            router.processPolyAftertouch(note = 36, pressure = 40, channel = 9)
            router.processChannelPressure(value = 0.2f, channel = 9)
            router.processNoteOff(note = 36, channel = 9)
            assertEquals(lfoTarget, router.learnTargetFlow.value)
            assertTrue(noteOffEvents.isEmpty())
            router.setLearnSessionActive("jiant", false)
        }

    @Test
    fun buildNativeRoutingPayloadReflectsLearnStateAndTelemetryMirrorsUi() {
        val router = MidiRouter(InMemoryMidiMappingRepository())
        val payloadIdle = router.buildNativeRoutingPayload()
        assertFalse(payloadIdle.learnActive)

        router.startLearn(MidiTarget.SynthParam(0))
        val payloadLearning = router.buildNativeRoutingPayload()
        assertTrue(payloadLearning.learnActive)
        router.stopLearn()

        // Native-handled CC telemetry updates lastIncomingMidiEvent without crashing
        router.processNativeTelemetryEvent(
            kind = 2,
            channel = 0,
            data1 = 74,
            data2 = 100,
            pitchBend14 = 8192,
            handledNatively = true,
        )
        assertEquals("CC74=100 ch1", router.lastIncomingMidiEvent.value)
    }
}
