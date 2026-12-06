package com.jujidaw.ui.modules

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jujidaw.data.MidiMappingStore
import com.jujidaw.midi.MidiRouter
import com.jujidaw.model.MidiTarget
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.ModulePageDescriptor
import com.jujidaw.project.ModuleParamDescriptor
import com.jujidaw.project.ModulePresetEntry
import com.jujidaw.project.SoundModuleBackend
import com.jujidaw.project.SoundModuleDescriptor
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.ui.create.SoundCatalogueHost
import com.jujidaw.ui.create.buildModuleCatalogue
import com.jujidaw.ui.synth.SynthScreen
import com.jujidaw.ui.theme.JujiDawTheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private class FakeSoundModuleBackend : SoundModuleBackend {
    override val moduleId: String = "mock-fm"
    override val displayName: String = "Mock FM"

    val attachedChannels = mutableMapOf<Int, Int>()
    val channelPrograms = mutableMapOf<Int, Int>()
    val channelCcs = mutableMapOf<Int, MutableMap<Int, Int>>()
    val sentCcLog = mutableListOf<Triple<Int, Int, Int>>()

    private val desc =
        SoundModuleDescriptor(
            moduleId = moduleId,
            displayName = displayName,
            shortName = "MOCK",
            channelCount = 6,
            pages =
                listOf(
                    ModulePageDescriptor("osc", "Osc"),
                    ModulePageDescriptor("filter", "Filter"),
                ),
            parameters =
                listOf(
                    ModuleParamDescriptor(cc = 16, label = "Harmonic", shortLabel = "HARM", pageId = "osc", defaultValue = 64),
                    ModuleParamDescriptor(cc = 17, label = "Detune", shortLabel = "DTUN", pageId = "osc", defaultValue = 32),
                    ModuleParamDescriptor(cc = 74, label = "Cutoff", shortLabel = "CUT", pageId = "filter", defaultValue = 96),
                ),
            presets =
                listOf(
                    ModulePresetEntry(program = 0, name = "Init FM", category = "Keys"),
                    ModulePresetEntry(program = 1, name = "Deep Bass", category = "Bass"),
                ),
        )

    override fun descriptor(): SoundModuleDescriptor = desc

    override fun currentCcValues(
        trackIndex: Int,
        channel: Int,
    ): Map<Int, Int> = channelCcs[channel]?.toMap().orEmpty()

    override fun currentProgram(
        trackIndex: Int,
        channel: Int,
    ): Int = channelPrograms[channel] ?: 0

    override fun isChannelOccupied(
        channel: Int,
        excludingTrackIndex: Int?,
    ): Boolean = attachedChannels.any { (track, ch) -> ch == channel && track != excludingTrackIndex }

    override fun attachTrack(
        trackIndex: Int,
        channel: Int,
    ): Boolean {
        if (channel !in 0 until desc.channelCount) return false
        attachedChannels[trackIndex] = channel
        return true
    }

    override fun detachTrack(trackIndex: Int) {
        attachedChannels.remove(trackIndex)
    }

    override fun noteOn(
        trackIndex: Int,
        note: Int,
        velocity: Int,
        channel: Int,
    ): Boolean = true

    override fun noteOff(
        trackIndex: Int,
        note: Int,
        channel: Int,
    ): Boolean = true

    override fun sendCc(
        trackIndex: Int,
        ccNumber: Int,
        value: Float,
        channel: Int,
    ): Boolean {
        val raw = (value.coerceIn(0f, 1f) * 127f).roundToInt().coerceIn(0, 127)
        channelCcs.getOrPut(channel) { mutableMapOf() }[ccNumber] = raw
        sentCcLog.add(Triple(channel, ccNumber, raw))
        return true
    }

    override fun programChange(
        trackIndex: Int,
        program: Int,
        channel: Int,
    ): Boolean {
        channelPrograms[channel] = program
        return true
    }
}

class ModuleDeviceUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var backend: FakeSoundModuleBackend

    @Before
    fun setUp() {
        TrackInstrumentRegistry.clear()
        FeluccaTrackSessionStore.clear()
        backend = FakeSoundModuleBackend()
        TrackInstrumentRegistry.registerModule(backend)
    }

    @After
    fun tearDown() {
        TrackInstrumentRegistry.unregisterModule(backend.moduleId)
        TrackInstrumentRegistry.clear()
        FeluccaTrackSessionStore.clear()
    }

    @Test
    fun synthScreenSwitchesToRegisteredModuleAndDispatchesChannelPresetAndCc() {
        composeRule.setContent {
            JujiDawTheme {
                SynthScreen()
            }
        }

        composeRule.onNodeWithTag("shape-instrument-module-mock-fm").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("shape-instrument-module-mock-fm").assertIsSelected()
        composeRule.onNodeWithTag("module-device-root").assertIsDisplayed()

        composeRule.runOnIdle {
            assertEquals(TrackSoundSource.FirmwareModule("mock-fm", 0), TrackInstrumentRegistry.sourceForTrack(0))
        }

        composeRule.onNodeWithTag("module-device-ch-2").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("module-device-ch-2").assertIsSelected()
        composeRule.runOnIdle {
            assertEquals(TrackSoundSource.FirmwareModule("mock-fm", 2), TrackInstrumentRegistry.sourceForTrack(0))
            assertEquals(2, backend.attachedChannels[0])
        }

        composeRule.onNodeWithTag("module-device-preset-name").assertTextContains("Init FM", substring = true)
        composeRule.onNodeWithTag("module-device-preset-next").performClick()
        composeRule.onNodeWithTag("module-device-preset-name").assertTextContains("Deep Bass", substring = true)
        composeRule.runOnIdle {
            assertEquals(1, backend.channelPrograms[2])
        }

        composeRule.onNodeWithTag("module-device-page-filter").performClick()
        composeRule.onNodeWithTag("module-device-page-filter").assertIsSelected()
        composeRule.onNodeWithTag("module-device-cc-74").assertIsDisplayed().performTouchInput {
            swipeUp(startY = height * 0.40f, endY = -height.toFloat())
        }

        composeRule.runOnIdle {
            assertTrue(
                "Expected CC 74 to be sent on channel 2, log=${backend.sentCcLog}",
                backend.sentCcLog.any { (ch, cc, _) -> ch == 2 && cc == 74 },
            )
        }
    }

    @Test
    fun soundCatalogueShowsModuleSourceChipAndSelectsProgram() {
        val items = buildModuleCatalogue(listOf(backend.descriptor()))
        var selectedProgram = -1
        var dismissed = false

        composeRule.setContent {
            JujiDawTheme {
                SoundCatalogueHost(
                    visible = true,
                    presets = emptyList(),
                    activePresetName = "Init",
                    selectedCategory = "All",
                    targetLabel = "Track 1",
                    onSelectCategory = {},
                    onSelectPreset = {},
                    onDismiss = { dismissed = true },
                    moduleItems = items,
                    onSelectModuleItem = { item -> selectedProgram = item.program },
                )
            }
        }

        composeRule.onNodeWithTag("sound-catalogue-source-all").assertIsDisplayed()
        composeRule.onNodeWithTag("sound-catalogue-source-synth").assertIsDisplayed()
        composeRule.onNodeWithTag("sound-catalogue-source-felucca").assertDoesNotExist()
        composeRule.onNodeWithTag("sound-catalogue-source-module-mock-fm").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("sound-catalogue-module-mock-fm-1").assertIsDisplayed().performClick()

        composeRule.runOnIdle {
            assertTrue(dismissed)
            assertEquals(1, selectedProgram)
        }
    }

    @Test
    fun moduleDeviceViewHandlesMidiLearnSafelyAcrossThreads() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val router = MidiRouter(MidiMappingStore(context))
        var learnMode by mutableStateOf(true)

        composeRule.setContent {
            JujiDawTheme {
                ModuleDeviceView(
                    trackIndex = 0,
                    moduleId = backend.moduleId,
                    assignedChannel = 0,
                    onAssignChannel = {},
                    midiLearnMode = learnMode,
                    onMidiLearnModeChange = { learnMode = it },
                    backend = backend,
                    midiRouter = router,
                )
            }
        }

        composeRule.onNodeWithTag("module-device-cc-16").assertIsDisplayed().performClick()
        composeRule.runOnIdle {
            assertEquals(
                MidiTarget.ModuleCcTarget("mock-fm", 0, 16),
                router.learnTarget,
            )
        }

        val latch = CountDownLatch(1)
        var workerError: Throwable? = null
        Thread {
            try {
                router.processCc(ccNumber = 21, value = 100f / 127f, channel = 0)
            } catch (t: Throwable) {
                workerError = t
            } finally {
                latch.countDown()
            }
        }.start()
        assertTrue("Timed out waiting for MIDI thread", latch.await(3, TimeUnit.SECONDS))
        assertEquals(null, workerError)

        composeRule.waitUntil(timeoutMillis = 3000L) { !learnMode }
        assertFalse(learnMode)
        assertNotNull(backend)
    }

    @Test
    fun rendersUnclippedInPortrait360dp() {
        composeRule.setContent {
            JujiDawTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 800.dp)) {
                    ModuleDeviceView(
                        trackIndex = 0,
                        moduleId = backend.moduleId,
                        assignedChannel = 0,
                        onAssignChannel = {},
                        midiLearnMode = false,
                        onMidiLearnModeChange = {},
                        backend = backend,
                    )
                }
            }
        }

        val rootBounds = composeRule.onNodeWithTag("module-device-root").assertIsDisplayed().getUnclippedBoundsInRoot()
        for (cc in listOf(16, 17)) {
            val bounds =
                composeRule.onNodeWithTag("module-device-cc-$cc").performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("Dial cc=$cc right=${bounds.right} exceeded root=${rootBounds.right}", bounds.right <= rootBounds.right + 1.dp)
            assertTrue("Dial cc=$cc left=${bounds.left} < root=${rootBounds.left}", bounds.left >= rootBounds.left - 1.dp)
        }
    }
}
