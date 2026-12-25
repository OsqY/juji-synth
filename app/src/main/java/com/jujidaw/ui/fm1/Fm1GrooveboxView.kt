package com.jujidaw.ui.fm1

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.fm1.Fm1ButtonSpec
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1InputMode
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.Fm1Telemetry
import com.jujidaw.data.MidiMapping
import com.jujidaw.data.formatMidiInputBadge
import com.jujidaw.midi.MidiRouter
import com.jujidaw.model.MidiTarget
import com.jujidaw.model.PPQ
import com.jujidaw.model.TICKS_PER_STEP
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.project.PadSelectionStore
import com.jujidaw.project.PadSessionStore
import com.jujidaw.project.PadSettings
import com.jujidaw.project.ProjectAutosave
import com.jujidaw.project.ProjectPathPolicy
import com.jujidaw.project.StudioSessionStore
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.ui.components.SootSectionCard
import com.jujidaw.ui.pads.PadParamIds
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.KeyBlack
import com.jujidaw.ui.theme.KeyWhite
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TitleSmall
import com.jujidaw.ui.theme.TouchTargetMin
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Fm1LearnFeedback(
    val seq: Long,
    val message: String,
    val target: MidiTarget,
)

/** Resample export destination inside Juji DAW for any FM-1 firmware box. */
internal enum class Fm1ResampleDestination { ACTIVE_PAD, ARRANGE }

/** Physical mini-keybed descriptor on the FM-1 panel (`F3..G5`, 27 keys). */
internal data class Fm1MiniKeySpec(
    val index: Int,
    val midiNote: Int,
    val label: String,
    val isBlack: Boolean,
    val whiteSlot: Int,
)

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

internal val FM1_MINI_KEYS: List<Fm1MiniKeySpec> =
    buildList(Fm1NativeBridge.KEY_COUNT) {
        var whiteIdx = -1
        for (index in 0 until Fm1NativeBridge.KEY_COUNT) {
            val midiNote = 53 + index // 53 = F3, 79 = G5
            val semitone = midiNote % 12
            val octave = (midiNote / 12) - 1
            val name = NOTE_NAMES[semitone]
            val isBlack = name.contains('#')
            if (!isBlack) {
                whiteIdx++
            }
            add(
                Fm1MiniKeySpec(
                    index = index,
                    midiNote = midiNote,
                    label = "$name$octave",
                    isBlack = isBlack,
                    whiteSlot = whiteIdx.coerceAtLeast(0),
                ),
            )
        }
    }

/**
 * Compute desired native capture length in PCM frames from musical bars, BPM, beats/bar,
 * and host sample rate. Returns `0` for `bars <= 0` (Free capture sentinel).
 */
internal fun computeFm1ResampleTargetFrames(
    bars: Int,
    bpm: Float,
    beatsPerBar: Int,
    sampleRate: Int,
): Int {
    if (bars <= 0) return 0
    val safeBpm = bpm.coerceIn(30f, 300f).toDouble()
    val safeBeats = beatsPerBar.coerceIn(1, 16).toDouble()
    val safeRate = sampleRate.coerceIn(8000, 192000)
    val seconds = bars.toDouble() * safeBeats * 60.0 / safeBpm
    return (seconds * safeRate.toDouble()).roundToInt().coerceIn(1, safeRate * 60)
}

/**
 * Convert captured PCM frames back into musical PPQ ticks for Arrange clip placement.
 */
internal fun computeFm1ResampleDurationTicks(
    frames: Int,
    bpm: Float,
    sampleRate: Int,
): Long {
    if (frames <= 0) return TICKS_PER_STEP.toLong()
    val safeBpm = bpm.coerceIn(30f, 300f).toDouble()
    val safeRate = sampleRate.coerceIn(8000, 192000).toDouble()
    val beats = (frames.toDouble() / safeRate) * (safeBpm / 60.0)
    return (beats * PPQ.toDouble()).roundToLong().coerceAtLeast(TICKS_PER_STEP.toLong())
}

private val ControlShape = RoundedCornerShape(RadiusSm)

private fun formatPadLabel(globalIndex: Int): String {
    val safe = globalIndex.coerceIn(0, 31)
    val bank = if (safe < 16) "A" else "B"
    return "Pad $bank${safe % 16 + 1}"
}

/**
 * Scroll-safe press-and-hold pointer modifier for hardware buttons and mini-keys.
 * Waits up to 32 ms inside `touchSlop` before asserting hold so parent vertical or
 * horizontal scrolls win cleanly without triggering spurious firmware presses; fast
 * taps (< 32 ms) still emit a clean ~28 ms pulse.
 */
private fun Modifier.fm1HoldTouch(
    itemId: Int,
    pulseScope: CoroutineScope,
    onPressChange: (id: Int, down: Boolean) -> Unit,
): Modifier =
    this.pointerInput(itemId, onPressChange) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var aborted = false
            var releasedEarly = false
            withTimeoutOrNull(32L) {
                while (true) {
                    val event = awaitPointerEvent()
                    val change =
                        event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                    if (change == null ||
                        change.isConsumed ||
                        (change.position - down.position).getDistance() > touchSlop
                    ) {
                        aborted = true
                        break
                    }
                    if (!change.pressed) {
                        releasedEarly = true
                        break
                    }
                }
            }
            if (aborted) return@awaitEachGesture
            if (releasedEarly) {
                pulseScope.launch {
                    onPressChange(itemId, true)
                    try {
                        delay(28L)
                    } finally {
                        withContext(NonCancellable) {
                            onPressChange(itemId, false)
                        }
                    }
                }
                return@awaitEachGesture
            }
            onPressChange(itemId, true)
            try {
                do {
                    val event = awaitPointerEvent()
                } while (
                    event.changes.any {
                        it.id == down.id && it.pressed && !it.isConsumed
                    }
                )
            } finally {
                onPressChange(itemId, false)
            }
        }
    }

/**
 * Parameterized Groovebox hardware rack surface shared across all M-VAVE FM-1
 * firmware modules (`JIANT`, `FiMba-1`, `X0X`, `Hortator`, `sloopDX`).
 * Hosts the live 240×240 OLED display, 7 rotary encoders, 14 LED panel buttons,
 * 27-key illuminated mini-keybed, DAW Clock Sync, Resample-to-Pad/Arrange export,
 * and optional box-specific actions (`GENE`, custom loaders).
 */
@Composable
fun Fm1GrooveboxView(
    config: Fm1DeviceConfig,
    trackIndex: Int,
    assignedChannel: Int,
    onAssignChannel: (Int) -> Unit,
    onResampleToArrange: ((trackIndex: Int, wavPath: String, durationTicks: Long) -> Unit)? = null,
    onCustomAction: (() -> Unit)? = null,
    midiLearnMode: Boolean = false,
    onMidiLearnModeChange: ((Boolean) -> Unit)? = null,
    fullscreenMode: Boolean = false,
    onFullscreenChange: ((Boolean) -> Unit)? = null,
    midiRouter: MidiRouter? = null,
    showChannelStrip: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? JujiDawApp }
    val resolvedRouter = midiRouter ?: remember(app) { app?.midiRouter }
    val appContext = remember(context) { context.applicationContext }
    val uiScope = rememberCoroutineScope()
    val persistScope = remember(app, uiScope) { app?.applicationScope ?: uiScope }

    val selectedPad by PadSelectionStore.selectedPad.collectAsStateWithLifecycle()
    val maxChannels = config.channelCount.coerceAtLeast(1)
    val safeChannel = assignedChannel.coerceIn(0, maxChannels - 1)
    val tagPrefix = config.testTagPrefix

    var localLearnMode by rememberSaveable(config.moduleId) { mutableStateOf(false) }
    var localFullscreen by rememberSaveable(config.moduleId) { mutableStateOf(false) }
    val effectiveLearnMode = if (onMidiLearnModeChange != null) midiLearnMode else localLearnMode
    val setLearnMode: (Boolean) -> Unit = { next ->
        if (onMidiLearnModeChange != null) onMidiLearnModeChange(next) else localLearnMode = next
    }
    val effectiveFullscreen = if (onFullscreenChange != null) fullscreenMode else localFullscreen

    val allMappings by (
        resolvedRouter?.mappings?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf(emptyList<MidiMapping>()) }
        )
    val bankMappings =
        remember(allMappings, config.moduleId) {
            allMappings.filter { it.effectiveBankId() == config.moduleId }
        }
    val encoderBadgeByRole =
        remember(bankMappings, config.moduleId) {
            buildMap {
                bankMappings.forEach { m ->
                    val t = m.effectiveTarget()
                    if (t is MidiTarget.Fm1EncoderTarget && t.moduleId == config.moduleId) {
                        put(t.role, m.inputBadge())
                    }
                }
            }
        }
    val buttonBadgeByBit =
        remember(bankMappings, config.moduleId) {
            buildMap {
                bankMappings.forEach { m ->
                    val t = m.effectiveTarget()
                    if (t is MidiTarget.Fm1ButtonTarget && t.moduleId == config.moduleId) {
                        put(t.bit, m.inputBadge())
                    }
                }
            }
        }
    val routerLearnTarget by (
        resolvedRouter?.learnTargetFlow?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf<MidiTarget?>(null) }
        )
    var localArmedTarget by remember(config.moduleId) { mutableStateOf<MidiTarget?>(null) }
    val armedLearnTarget = if (resolvedRouter != null) routerLearnTarget else localArmedTarget
    val lastIncomingMidi by (
        resolvedRouter?.lastIncomingMidiEvent?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf<String?>(null) }
        )
    val encoderAngles by Fm1NativeBridge.encoderAnglesFlow.collectAsStateWithLifecycle()
    val midiHeldButtonMasks by Fm1NativeBridge.midiHeldButtonsFlow.collectAsStateWithLifecycle()

    val pixelBuf = remember(config.moduleId) { IntArray(Fm1NativeBridge.SCREEN_PIXELS) }
    val oledBitmapA = remember(config.moduleId) {
        Bitmap.createBitmap(
            Fm1NativeBridge.SCREEN_WIDTH,
            Fm1NativeBridge.SCREEN_HEIGHT,
            Bitmap.Config.ARGB_8888,
        )
    }
    val oledBitmapB = remember(config.moduleId) {
        Bitmap.createBitmap(
            Fm1NativeBridge.SCREEN_WIDTH,
            Fm1NativeBridge.SCREEN_HEIGHT,
            Bitmap.Config.ARGB_8888,
        )
    }
    val imageBitmapA = remember(oledBitmapA) { oledBitmapA.asImageBitmap() }
    val imageBitmapB = remember(oledBitmapB) { oledBitmapB.asImageBitmap() }
    val activeImageBitmapState = remember(config.moduleId) { mutableStateOf(imageBitmapA) }
    val snapshotScratch = remember(config.moduleId) { IntArray(11) }

    val frameTickState = remember(config.moduleId) { mutableLongStateOf(0L) }
    val telemetryState = remember(config.moduleId) { mutableStateOf(Fm1Telemetry()) }
    var clockSyncEnabled by remember(config.moduleId) {
        mutableStateOf(Fm1NativeBridge.isClockSyncEnabled(config.moduleId))
    }

    val heldButtonsMask = remember(config.moduleId) { AtomicInteger(0) }
    val heldKeysMask = remember(config.moduleId) { AtomicInteger(0) }
    var uiHeldButtons by remember(config.moduleId) { mutableIntStateOf(0) }
    val combinedHeldButtons = uiHeldButtons or (midiHeldButtonMasks[config.moduleId] ?: 0)
    var uiHeldKeys by remember(config.moduleId) { mutableIntStateOf(0) }
    var keysExpandedPortrait by rememberSaveable(config.moduleId) {
        mutableStateOf(defaultFm1KeysExpanded(isLandscapeRail = false))
    }
    var keysExpandedLandscape by rememberSaveable(config.moduleId) {
        mutableStateOf(defaultFm1KeysExpanded(isLandscapeRail = true))
    }
    var inputMode by rememberSaveable(config.moduleId) {
        mutableStateOf(config.defaultInputMode)
    }
    var padBank by rememberSaveable(config.moduleId) {
        mutableIntStateOf(0)
    }
    var pinOledTop by rememberSaveable(config.moduleId) { mutableStateOf(false) }
    var deckTab by rememberSaveable(config.moduleId) { mutableIntStateOf(0) } // 0 = ENCODERS, 1 = PANEL

    var showGeneDialog by rememberSaveable(config.moduleId) { mutableStateOf(false) }
    var showResampleDialog by rememberSaveable(config.moduleId) { mutableStateOf(false) }
    var stagedResample by remember(config.moduleId) { mutableStateOf<StagedResampleClip?>(null) }
    var isCommittingResample by remember(config.moduleId) { mutableStateOf(false) }

    var isResampling by remember(config.moduleId) { mutableStateOf(false) }
    var resampleProgress by remember(config.moduleId) { mutableIntStateOf(0) }
    var resampleTarget by remember(config.moduleId) { mutableIntStateOf(0) }
    var pendingDestination by remember(config.moduleId) { mutableStateOf<Fm1ResampleDestination?>(null) }
    var isSavingResample by remember(config.moduleId) { mutableStateOf(false) }
    var captureBpm by remember(config.moduleId) { mutableFloatStateOf(120f) }
    var captureSampleRate by remember(config.moduleId) { mutableIntStateOf(48000) }
    var captureTrackIndex by remember(config.moduleId) { mutableIntStateOf(trackIndex) }
    var capturePadIndex by remember(config.moduleId) { mutableIntStateOf(selectedPad) }
    var autoStartedTransport by remember(config.moduleId) { mutableStateOf(false) }
    var autoStartedBoxPlay by remember(config.moduleId) { mutableStateOf(false) }

    val latestOnResampleToArrange by rememberUpdatedState(onResampleToArrange)
    val latestSafeChannel by rememberUpdatedState(safeChannel)
    val latestOnAssignChannel by rememberUpdatedState(onAssignChannel)
    val latestTrackIndex by rememberUpdatedState(trackIndex)
    val backend = remember(config.moduleId) { TrackInstrumentRegistry.moduleBackend(config.moduleId) }

    LaunchedEffect(config.moduleId, safeChannel) {
        Fm1NativeBridge.ensureBooted(config.moduleId)
        if (config.supportsTrackSelect) {
            Fm1NativeBridge.selectTrack(config.moduleId, safeChannel)
        }
    }

    fun resetKeys() {
        heldKeysMask.set(0)
        uiHeldKeys = 0
        Fm1NativeBridge.setKeys(config.moduleId, 0)
    }

    fun resetButtons() {
        heldButtonsMask.set(0)
        uiHeldButtons = 0
        Fm1NativeBridge.setTouchButtons(config.moduleId, 0)
    }

    val setFullscreen: (Boolean) -> Unit = { next ->
        if (next) {
            resetKeys()
        }
        if (onFullscreenChange != null) {
            onFullscreenChange(next)
        } else {
            localFullscreen = next
        }
    }

    LaunchedEffect(effectiveFullscreen) {
        if (effectiveFullscreen) {
            resetKeys()
        }
    }

    val learnFeedbackSeq = remember(config.moduleId) { AtomicLong(0L) }
    val learnFeedbackFlow = remember(config.moduleId) { MutableStateFlow<Fm1LearnFeedback?>(null) }

    LaunchedEffect(learnFeedbackFlow) {
        learnFeedbackFlow.collectLatest { event ->
            if (event != null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        event.message,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    DisposableEffect(resolvedRouter, config.moduleId, effectiveLearnMode) {
        resolvedRouter?.setLearnSessionActive(config.moduleId, effectiveLearnMode)
        Fm1NativeBridge.clearMidiButtons(config.moduleId)
        if (!effectiveLearnMode) {
            localArmedTarget = null
            val active = resolvedRouter?.learnTarget
            val ownsActive =
                (active is MidiTarget.Fm1EncoderTarget && active.moduleId == config.moduleId) ||
                    (active is MidiTarget.Fm1ButtonTarget && active.moduleId == config.moduleId)
            if (ownsActive) {
                resolvedRouter?.stopLearn()
            }
        }
        onDispose {
            resolvedRouter?.setLearnSessionActive(config.moduleId, false)
            Fm1NativeBridge.clearMidiButtons(config.moduleId)
        }
    }

    DisposableEffect(resolvedRouter, config.moduleId) {
        val router = resolvedRouter
        if (router != null) {
            val listener: (String, MidiTarget) -> Unit = { badge, target ->
                val matchesModule =
                    (target is MidiTarget.Fm1EncoderTarget && target.moduleId == config.moduleId) ||
                        (target is MidiTarget.Fm1ButtonTarget && target.moduleId == config.moduleId)
                if (matchesModule) {
                    learnFeedbackFlow.value =
                        Fm1LearnFeedback(
                            seq = learnFeedbackSeq.incrementAndGet(),
                            message = "Mapped $badge -> ${target.displayLabel}",
                            target = target,
                        )
                }
            }
            router.addLearnBadgeListener(listener)
            onDispose {
                router.removeLearnBadgeListener(listener)
                val active = router.learnTarget
                val ownsActive =
                    (active is MidiTarget.Fm1EncoderTarget && active.moduleId == config.moduleId) ||
                        (active is MidiTarget.Fm1ButtonTarget && active.moduleId == config.moduleId)
                if (ownsActive) {
                    router.stopLearn()
                }
            }
        } else {
            onDispose {}
        }
    }

    fun launchFinalizeResample(
        dest: Fm1ResampleDestination,
        framesFallback: Int,
    ) {
        if (isSavingResample) return
        isSavingResample = true
        pendingDestination = null
        val targetTrackSnapshot = captureTrackIndex
        val bpmSnapshot = captureBpm
        val sampleRateSnapshot = captureSampleRate
        val beatsPerBarSnapshot = app?.transportController?.transportState?.timeSignature?.numerator ?: 4
        val stopTransportAfter = autoStartedTransport
        val stopBoxAfter = autoStartedBoxPlay
        autoStartedTransport = false
        autoStartedBoxPlay = false
        val modId = config.moduleId
        val shortName = config.shortName

        persistScope.launch(Dispatchers.Main) {
            try {
                if (stopTransportAfter) {
                    app?.transportController?.stop()
                }
                if (stopBoxAfter) {
                    Fm1NativeBridge.setPlay(modId, false)
                }
                Fm1NativeBridge.stopResample(modId)
                val actualFrames =
                    Fm1NativeBridge.resampleProgressFrames(modId).takeIf { it > 0 } ?: framesFallback
                val staged =
                    stageFm1ResampleToTemp(
                        context = appContext,
                        app = app,
                        moduleId = modId,
                        moduleShortName = shortName,
                        fallbackFrames = actualFrames,
                        fallbackSampleRate = sampleRateSnapshot,
                        bpm = bpmSnapshot,
                        beatsPerBar = beatsPerBarSnapshot,
                        defaultDestination = dest,
                        sourceTrackIndex = targetTrackSnapshot,
                    )
                if (staged == null) {
                    Toast.makeText(
                        appContext,
                        "Resample capture failed",
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@launch
                }
                stagedResample = staged
            } finally {
                isSavingResample = false
            }
        }
    }

    DisposableEffect(config.moduleId) {
        Fm1NativeBridge.setScreenActive(config.moduleId, true)
        onDispose {
            resetButtons()
            resetKeys()
            if (Fm1NativeBridge.isResampling(config.moduleId) || pendingDestination != null) {
                pendingDestination = null
                if (autoStartedTransport) {
                    app?.transportController?.stop()
                    autoStartedTransport = false
                }
                if (autoStartedBoxPlay) {
                    Fm1NativeBridge.setPlay(config.moduleId, false)
                    autoStartedBoxPlay = false
                }
                if (Fm1NativeBridge.isResampling(config.moduleId)) {
                    Fm1NativeBridge.stopResample(config.moduleId)
                }
            }
            stagedResample?.let { orphaned ->
                stagedResample = null
                persistScope.launch(Dispatchers.IO) {
                    File(orphaned.tempWavPath).delete()
                }
            }
            Fm1NativeBridge.setScreenActive(config.moduleId, false)
        }
    }

    LaunchedEffect(config.moduleId) {
        var lastGen = 0L
        var lastObservedSelectedTrack = -1
        var lastObservedProgram = -2
        var useBNext = true
        while (true) {
            val backBitmap = if (useBNext) oledBitmapB else oledBitmapA
            val (nextGen, snapshot) =
                withContext(Dispatchers.Default) {
                    val gen = Fm1NativeBridge.copyScreenArgb(config.moduleId, pixelBuf, lastGen)
                    if (gen != 0L) {
                        backBitmap.setPixels(
                            pixelBuf,
                            0,
                            Fm1NativeBridge.SCREEN_WIDTH,
                            0,
                            0,
                            Fm1NativeBridge.SCREEN_WIDTH,
                            Fm1NativeBridge.SCREEN_HEIGHT,
                        )
                    }
                    val snap =
                        Fm1NativeBridge.pollUiSnapshot(
                            config.moduleId,
                            latestSafeChannel,
                            snapshotScratch,
                        )
                    gen to snap
                }

            if (nextGen != 0L) {
                lastGen = nextGen
                activeImageBitmapState.value = if (useBNext) imageBitmapB else imageBitmapA
                useBNext = !useBNext
                frameTickState.longValue++
            }
            snapshot?.let { snap ->
                val next = snap.telemetry
                if (next != telemetryState.value) {
                    telemetryState.value = next
                }
                if (SynthEngine.isLoaded) {
                    if (config.supportsTrackSelect &&
                        lastObservedSelectedTrack != -1 &&
                        next.selectedTrack != lastObservedSelectedTrack &&
                        next.selectedTrack in 0 until maxChannels
                    ) {
                        val occupied =
                            backend?.isChannelOccupied(
                                next.selectedTrack,
                                excludingTrackIndex = latestTrackIndex,
                            ) ?: false
                        if (next.selectedTrack != latestSafeChannel && !occupied) {
                            latestOnAssignChannel(next.selectedTrack)
                        }
                    }
                    lastObservedSelectedTrack = next.selectedTrack

                    if (config.supportsProgramChange) {
                        val liveProg = snap.channelProgram
                        if (lastObservedProgram != -2 && liveProg != lastObservedProgram) {
                            TrackInstrumentRegistry.notifyModuleStateChanged()
                        }
                        lastObservedProgram = liveProg
                    }
                    if (snap.clockSyncEnabled != clockSyncEnabled) {
                        clockSyncEnabled = snap.clockSyncEnabled
                    }
                }
                if (snap.isResampling != isResampling) {
                    isResampling = snap.isResampling
                }
                if (snap.resampleProgressFrames != resampleProgress) {
                    resampleProgress = snap.resampleProgressFrames
                }
                if (snap.resampleTargetFrames != resampleTarget) {
                    resampleTarget = snap.resampleTargetFrames
                }

                val readyToSave = pendingDestination
                if (!snap.isResampling && snap.resampleProgressFrames > 0 && readyToSave != null && !isSavingResample) {
                    launchFinalizeResample(readyToSave, snap.resampleProgressFrames)
                }
            }
            delay(33L)
        }
    }

    val updateButtonMask: (Int, Boolean) -> Unit = remember(config.moduleId) {
        { bit, down ->
            val bitMask = 1 shl bit
            val next =
                heldButtonsMask.updateAndGet { cur ->
                    if (down) cur or bitMask else cur and bitMask.inv()
                }
            uiHeldButtons = next
            Fm1NativeBridge.setTouchButtons(config.moduleId, next)
        }
    }

    val updateKeyMask: (Int, Boolean) -> Unit = remember(config.moduleId) {
        { keyIndex, down ->
            val bitMask = 1 shl keyIndex
            val next =
                heldKeysMask.updateAndGet { cur ->
                    if (down) cur or bitMask else cur and bitMask.inv()
                }
            uiHeldKeys = next
            Fm1NativeBridge.setKeys(config.moduleId, next)
        }
    }

    val armLearnTarget: (MidiTarget) -> Unit = remember(config.moduleId, resolvedRouter) {
        { target ->
            if (resolvedRouter != null) {
                resolvedRouter.startLearn(target)
            } else {
                localArmedTarget = target
            }
        }
    }
    val armedLearnRole = (armedLearnTarget as? MidiTarget.Fm1EncoderTarget)?.takeIf { it.moduleId == config.moduleId }?.role
    val armedLearnBit = (armedLearnTarget as? MidiTarget.Fm1ButtonTarget)?.takeIf { it.moduleId == config.moduleId }?.bit
    val armedMapping = armedLearnTarget?.let { armed -> bankMappings.firstOrNull { it.effectiveTarget() == armed } }
    val armedMappedBadge =
        when (val armed = armedLearnTarget) {
            is MidiTarget.Fm1EncoderTarget -> encoderBadgeByRole[armed.role]
            is MidiTarget.Fm1ButtonTarget -> buttonBadgeByBit[armed.bit]
            else -> armedMapping?.inputBadge()
        }
    val canTogglePulseOnArmed =
        armedLearnTarget is MidiTarget.Fm1ButtonTarget &&
            armedMapping != null &&
            armedMapping.isContinuousCcMapping()

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0)
                .testTag("$tagPrefix-groovebox-root"),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            if (effectiveFullscreen) {
                Fm1FullscreenSurface(
                    config = config,
                    assignedChannel = safeChannel,
                    telemetryState = telemetryState,
                    bitmapState = activeImageBitmapState,
                    frameTickState = frameTickState,
                    uiHeldButtons = combinedHeldButtons,
                    midiLearnMode = effectiveLearnMode,
                    armedLearnTarget = armedLearnTarget,
                    armedMappedBadge = armedMappedBadge,
                    armedButtonPulseMode = armedMapping?.pulseOnAnyCcEdge ?: false,
                    canTogglePulse = canTogglePulseOnArmed,
                    armedLearnBit = armedLearnBit,
                    buttonBadgeByBit = buttonBadgeByBit,
                    mappedCount = bankMappings.size,
                    lastIncomingMidi = lastIncomingMidi,
                    pulseScope = uiScope,
                    onToggleMidiLearn = { setLearnMode(!effectiveLearnMode) },
                    onExitFullscreen = { setFullscreen(false) },
                    onTogglePulse = {
                        val btn = armedLearnTarget as? MidiTarget.Fm1ButtonTarget
                        if (btn != null) resolvedRouter?.toggleButtonPulseMode(btn)
                    },
                    onUnmapTarget = { target ->
                        resolvedRouter?.removeMappingForTarget(target)
                        resolvedRouter?.stopLearn()
                        localArmedTarget = null
                    },
                    onClearBank = {
                        resolvedRouter?.clearBankMappings(config.moduleId)
                        resolvedRouter?.stopLearn()
                        localArmedTarget = null
                    },
                    onPressChange = updateButtonMask,
                    onSelectLearnButton = { spec ->
                        armLearnTarget(MidiTarget.Fm1ButtonTarget(config.moduleId, spec.bit))
                    },
                )
            } else {
                val landscapeRack = useFm1LandscapeRail(maxWidth.value.toInt(), maxHeight.value.toInt())
                val oledSide = if (maxWidth < 380.dp) 216.dp else 240.dp
                val pinnedPortraitOled = !landscapeRack && pinOledTop
                val resampleLabel =
                    when {
                        isSavingResample -> "SAVING"
                        isResampling -> {
                            val pct =
                                if (resampleTarget > 0) {
                                    ((resampleProgress * 100L) / resampleTarget).coerceIn(0, 100)
                                } else {
                                    0
                                }
                            "STOP $pct%"
                        }
                        else -> "RESAMPLE"
                    }
                val toggleClockSync: () -> Unit = {
                    val next = !clockSyncEnabled
                    if (Fm1NativeBridge.setClockSync(config.moduleId, next) || !SynthEngine.isLoaded) {
                        clockSyncEnabled = next
                    } else {
                        Toast.makeText(context, "${config.shortName} core not booted", Toast.LENGTH_SHORT).show()
                    }
                }
                val triggerResample: () -> Unit = {
                    val activeDest = pendingDestination
                    if (isResampling && activeDest != null) {
                        launchFinalizeResample(activeDest, resampleProgress)
                    } else {
                        showResampleDialog = true
                    }
                }

                val hardwareDeck: @Composable () -> Unit = {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(ControlShape)
                                .background(colors.soot1)
                                .border(BorderHairline, colors.hairline, ControlShape)
                                .padding(Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(ControlShape)
                                    .background(colors.soot0)
                                    .border(BorderHairline, colors.hairline, ControlShape),
                        ) {
                            listOf(
                                0 to "ENCODERS",
                                1 to "PANEL",
                            ).forEach { (tabIdx, label) ->
                                val selected = deckTab == tabIdx
                                Box(
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = TouchTargetMin)
                                            .background(if (selected) colors.soot2 else colors.soot0)
                                            .then(
                                                if (selected) {
                                                    Modifier.border(BorderHairline, colors.amber, ControlShape)
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .clickable(role = Role.Tab) { deckTab = tabIdx }
                                            .testTag(
                                                if (tabIdx == 0) "$tagPrefix-tab-encoders" else "$tagPrefix-tab-panel",
                                            ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = LabelSmall,
                                        color = if (selected) colors.amber else colors.textSecondary,
                                    )
                                }
                            }
                        }

                        if (deckTab == 0) {
                            Fm1EncoderRack(
                                config = config,
                                midiLearnMode = effectiveLearnMode,
                                armedLearnRole = armedLearnRole,
                                encoderBadgeByRole = encoderBadgeByRole,
                                encoderAngles = encoderAngles,
                                onTurnEncoder = { role, steps ->
                                    val ok = Fm1NativeBridge.turnEncoder(config.moduleId, role, steps)
                                    if (ok) {
                                        com.jujidaw.engine.AutomationRecorderHub.recordFm1EncoderStep(
                                            trackIndex = trackIndex,
                                            role = role,
                                            steps = steps,
                                        )
                                    }
                                    ok
                                },
                                onSelectLearnEncoder = { spec ->
                                    armLearnTarget(MidiTarget.Fm1EncoderTarget(config.moduleId, spec.role))
                                },
                            )
                        } else {
                            Fm1PanelButtonGrid(
                                config = config,
                                ledButtons = telemetryState.value.ledButtons,
                                heldButtons = combinedHeldButtons,
                                playing = telemetryState.value.playing,
                                midiLearnMode = effectiveLearnMode,
                                armedLearnBit = armedLearnBit,
                                buttonBadgeByBit = buttonBadgeByBit,
                                pulseScope = uiScope,
                                onPressChange = updateButtonMask,
                                onSelectLearnButton = { spec ->
                                    armLearnTarget(MidiTarget.Fm1ButtonTarget(config.moduleId, spec.bit))
                                },
                            )
                        }
                    }
                }

                if (landscapeRack) {
                    val landscapeOledSide = computeFm1LandscapeOledDp(maxHeight.value.toInt()).dp
                    Row(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(Spacing.xs),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Column(
                            modifier = Modifier.width(landscapeOledSide),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            Fm1OledDisplay(
                                config = config,
                                bitmapState = activeImageBitmapState,
                                frameTickState = frameTickState,
                                size = landscapeOledSide,
                            )
                            Row(
                                modifier =
                                    Modifier
                                        .width(landscapeOledSide)
                                        .height(TouchTargetMin),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Fm1BridgeActionButton(
                                    label = if (clockSyncEnabled) "SYNC ON" else "SYNC",
                                    active = clockSyncEnabled,
                                    activeFill = colors.amberSubtle,
                                    activeBorder = colors.amber,
                                    activeText = colors.amber,
                                    enabled = config.supportsClockSync,
                                    testTag = "$tagPrefix-clock-sync-toggle",
                                    onClick = toggleClockSync,
                                    modifier = Modifier.weight(1f),
                                )
                                Fm1BridgeActionButton(
                                    label = if (isResampling) resampleLabel else "REC",
                                    active = config.supportsResample,
                                    activeFill = if (isResampling) colors.stateRecord.copy(alpha = 0.18f) else colors.soot1,
                                    activeBorder = if (isResampling) colors.stateRecord else colors.signalTeal,
                                    activeText = if (isResampling) colors.stateRecord else colors.signalTeal,
                                    enabled = config.supportsResample && !isSavingResample,
                                    testTag = if (isResampling) "$tagPrefix-resample-stop" else "$tagPrefix-resample-button",
                                    onClick = triggerResample,
                                    modifier = Modifier.weight(1f),
                                )
                                Fm1BridgeActionButton(
                                    label = "FULL",
                                    active = false,
                                    activeFill = colors.amberSubtle,
                                    activeBorder = colors.amber,
                                    activeText = colors.amber,
                                    testTag = "$tagPrefix-fullscreen-toggle",
                                    onClick = { setFullscreen(true) },
                                    modifier = Modifier.weight(1f),
                                )
                                if (config.supportsGene) {
                                    Fm1BridgeActionButton(
                                        label = "GENE",
                                        active = false,
                                        activeFill = colors.amberSubtle,
                                        activeBorder = colors.amber,
                                        activeText = colors.amber,
                                        testTag = "$tagPrefix-gene-button",
                                        onClick = { showGeneDialog = true },
                                    )
                                } else if (config.customActionLabel != null && onCustomAction != null) {
                                    Fm1BridgeActionButton(
                                        label = config.customActionLabel,
                                        active = false,
                                        activeFill = colors.amberSubtle,
                                        activeBorder = colors.amber,
                                        activeText = colors.amber,
                                        testTag = "$tagPrefix-custom-action",
                                        onClick = onCustomAction,
                                    )
                                }
                            }
                        }

                        Column(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            if (effectiveLearnMode) {
                                Fm1MidiLearnBanner(
                                    config = config,
                                    armedLearnTarget = armedLearnTarget,
                                    armedMappedBadge = armedMappedBadge,
                                    armedButtonPulseMode = armedMapping?.pulseOnAnyCcEdge ?: false,
                                    canTogglePulse = canTogglePulseOnArmed,
                                    mappedCount = bankMappings.size,
                                    lastIncomingMidi = lastIncomingMidi,
                                    onTogglePulse = {
                                        val btn = armedLearnTarget as? MidiTarget.Fm1ButtonTarget
                                        if (btn != null) resolvedRouter?.toggleButtonPulseMode(btn)
                                    },
                                    onUnmapArmed = {
                                        armedLearnTarget?.let { target ->
                                            resolvedRouter?.removeMappingForTarget(target)
                                            resolvedRouter?.stopLearn()
                                            localArmedTarget = null
                                        }
                                    },
                                    onClearBank = {
                                        resolvedRouter?.clearBankMappings(config.moduleId)
                                        resolvedRouter?.stopLearn()
                                        localArmedTarget = null
                                    },
                                )
                            }

                            hardwareDeck()

                            Fm1MiniKeyboard(
                                config = config,
                                expanded = keysExpandedLandscape,
                                onToggleExpanded = {
                                    if (keysExpandedLandscape) {
                                        resetKeys()
                                    }
                                    keysExpandedLandscape = !keysExpandedLandscape
                                },
                                inputMode = inputMode,
                                onInputModeChange = { nextMode ->
                                    if (nextMode != inputMode) {
                                        resetKeys()
                                        inputMode = nextMode
                                    }
                                },
                                padBank = padBank,
                                onPadBankChange = { nextBank ->
                                    if (nextBank != padBank) {
                                        resetKeys()
                                        padBank = nextBank
                                    }
                                },
                                compactHeight = true,
                                ledKeys = telemetryState.value.ledKeys,
                                heldKeys = uiHeldKeys,
                                pulseScope = uiScope,
                                onKeyPressChange = updateKeyMask,
                            )
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (pinnedPortraitOled) {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .background(colors.soot1)
                                        .border(BorderHairline, colors.hairline)
                                        .padding(Spacing.xs),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                Fm1OledFrame(
                                    config = config,
                                    bitmapState = activeImageBitmapState,
                                    frameTickState = frameTickState,
                                    oledSide = 180.dp,
                                    showPinButton = true,
                                    pinned = true,
                                    onTogglePin = { pinOledTop = false },
                                )
                            }
                        }

                        Column(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(Spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            Fm1DawBridgeBar(
                                config = config,
                                trackIndex = trackIndex,
                                assignedChannel = safeChannel,
                                backendIsChannelOccupied = { ch ->
                                    backend?.isChannelOccupied(ch, excludingTrackIndex = trackIndex) ?: false
                                },
                                telemetry = telemetryState.value,
                                clockSyncEnabled = clockSyncEnabled,
                                isResampling = isResampling,
                                isSavingResample = isSavingResample,
                                resampleProgress = resampleProgress,
                                resampleTarget = resampleTarget,
                                showChannelStrip = showChannelStrip,
                                onAssignChannel = onAssignChannel,
                                onToggleClockSync = toggleClockSync,
                                onOpenGene = { showGeneDialog = true },
                                onCustomAction = onCustomAction,
                                onResampleClick = triggerResample,
                            )

                            if (effectiveLearnMode) {
                                Fm1MidiLearnBanner(
                                    config = config,
                                    armedLearnTarget = armedLearnTarget,
                                    armedMappedBadge = armedMappedBadge,
                                    armedButtonPulseMode = armedMapping?.pulseOnAnyCcEdge ?: false,
                                    canTogglePulse = canTogglePulseOnArmed,
                                    mappedCount = bankMappings.size,
                                    lastIncomingMidi = lastIncomingMidi,
                                    onTogglePulse = {
                                        val btn = armedLearnTarget as? MidiTarget.Fm1ButtonTarget
                                        if (btn != null) resolvedRouter?.toggleButtonPulseMode(btn)
                                    },
                                    onUnmapArmed = {
                                        armedLearnTarget?.let { target ->
                                            resolvedRouter?.removeMappingForTarget(target)
                                            resolvedRouter?.stopLearn()
                                            localArmedTarget = null
                                        }
                                    },
                                    onClearBank = {
                                        resolvedRouter?.clearBankMappings(config.moduleId)
                                        resolvedRouter?.stopLearn()
                                        localArmedTarget = null
                                    },
                                )
                            }

                            val heroOledSide = if (oledSide < 220.dp) 204.dp else 220.dp
                            if (!pinnedPortraitOled) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier =
                                            Modifier
                                                .weight(1f)
                                                .height(heroOledSide),
                                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                                    ) {
                                        Fm1SideRailPad(
                                            label = if (clockSyncEnabled) "SYNC ON" else "SYNC",
                                            ledActive = clockSyncEnabled,
                                            ledColor = colors.amber,
                                            enabled = config.supportsClockSync,
                                            testTag = "$tagPrefix-clock-sync-toggle",
                                            onClick = toggleClockSync,
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                        )
                                        Fm1SideRailPad(
                                            label = resampleLabel,
                                            ledActive = config.supportsResample,
                                            ledColor = if (isResampling) colors.stateRecord else colors.signalTeal,
                                            enabled = config.supportsResample && !isSavingResample,
                                            testTag = if (isResampling) "$tagPrefix-resample-stop" else "$tagPrefix-resample-button",
                                            onClick = triggerResample,
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                        )
                                    }

                                    Fm1OledDisplay(
                                        config = config,
                                        bitmapState = activeImageBitmapState,
                                        frameTickState = frameTickState,
                                        size = heroOledSide,
                                    )

                                    Column(
                                        modifier =
                                            Modifier
                                                .weight(1f)
                                                .height(heroOledSide),
                                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                                    ) {
                                        Fm1SideRailPad(
                                            label = "FULL",
                                            ledActive = false,
                                            ledColor = colors.amber,
                                            enabled = true,
                                            testTag = "$tagPrefix-fullscreen-toggle",
                                            onClick = { setFullscreen(true) },
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                        )
                                        Fm1SideRailPad(
                                            label = if (pinOledTop) "UNPIN" else "PIN",
                                            ledActive = pinOledTop,
                                            ledColor = colors.amber,
                                            enabled = true,
                                            testTag = "$tagPrefix-oled-pin",
                                            onClick = { pinOledTop = !pinOledTop },
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                        )
                                    }
                                }
                            }

                            hardwareDeck()

                            Fm1MiniKeyboard(
                                config = config,
                                expanded = keysExpandedPortrait,
                                onToggleExpanded = {
                                    if (keysExpandedPortrait) {
                                        resetKeys()
                                    }
                                    keysExpandedPortrait = !keysExpandedPortrait
                                },
                                inputMode = inputMode,
                                onInputModeChange = { nextMode ->
                                    if (nextMode != inputMode) {
                                        resetKeys()
                                        inputMode = nextMode
                                    }
                                },
                                padBank = padBank,
                                onPadBankChange = { nextBank ->
                                    if (nextBank != padBank) {
                                        resetKeys()
                                        padBank = nextBank
                                    }
                                },
                                compactHeight = false,
                                ledKeys = telemetryState.value.ledKeys,
                                heldKeys = uiHeldKeys,
                                pulseScope = uiScope,
                                onKeyPressChange = updateKeyMask,
                            )
                        }
                    }
                }
            }
        }
    }

    if (config.supportsGene && showGeneDialog) {
        Fm1GeneDialog(
            config = config,
            onDismiss = { showGeneDialog = false },
            onConfirm = { genre, seed, energy, form ->
                val ok = Fm1NativeBridge.generate(config.moduleId, genre, seed, energy, form)
                showGeneDialog = false
                val msg =
                    if (ok || !SynthEngine.isLoaded) {
                        "Generated ${config.shortName} pattern"
                    } else {
                        "${config.shortName} core not booted"
                    }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            },
        )
    }

    if (config.supportsResample && showResampleDialog) {
        Fm1ResampleDialog(
            config = config,
            padLabel = formatPadLabel(selectedPad),
            trackLabel = "Track ${trackIndex + 1}",
            arrangeAvailable = onResampleToArrange != null,
            onDismiss = { showResampleDialog = false },
            onStartCapture = { bars, dest, autoPlay ->
                val transport = app?.transportController?.transportState
                val bpm = transport?.tempoBpm ?: 120f
                val beatsPerBar = transport?.timeSignature?.numerator ?: 4
                val sampleRate =
                    if (SynthEngine.isLoaded) {
                        SynthEngine.getNativeSampleRate().takeIf { it > 0 } ?: 48000
                    } else {
                        48000
                    }
                val computedFrames = computeFm1ResampleTargetFrames(bars, bpm, beatsPerBar, sampleRate)
                val nativeTarget =
                    if (computedFrames > 0) computedFrames else sampleRate * 60
                captureBpm = bpm
                captureSampleRate = sampleRate
                captureTrackIndex = trackIndex
                capturePadIndex = selectedPad.coerceIn(0, 31)
                autoStartedTransport = false
                autoStartedBoxPlay = false
                pendingDestination = dest
                val started = Fm1NativeBridge.startResample(config.moduleId, nativeTarget)
                showResampleDialog = false
                if (!started) {
                    pendingDestination = null
                    Toast.makeText(
                        context,
                        "Audio engine must be running to resample",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else if (autoPlay) {
                    if (clockSyncEnabled && app != null) {
                        if (!app.transportController.transportState.playing) {
                            app.transportController.play()
                            autoStartedTransport = true
                        }
                    } else if (!telemetryState.value.playing) {
                        Fm1NativeBridge.setPlay(config.moduleId, true)
                        autoStartedBoxPlay = true
                    }
                }
            },
        )
    }

    stagedResample?.let { clip ->
        Fm1ResampleReadySheet(
            config = config,
            clip = clip,
            selectedPad = selectedPad,
            arrangeAvailable = latestOnResampleToArrange != null,
            isCommitting = isCommittingResample,
            onAssignToPad = { targetPad, clipName, startFrame, endFrame ->
                if (isCommittingResample) return@Fm1ResampleReadySheet
                isCommittingResample = true
                persistScope.launch(Dispatchers.Main) {
                    try {
                        val committedFile =
                            commitResampledWavToProject(
                                context = appContext,
                                app = app,
                                tempWavPath = clip.tempWavPath,
                                clipName = clipName,
                                startFrame = startFrame,
                                endFrame = endFrame,
                            )
                        if (committedFile == null) {
                            Toast.makeText(appContext, "Failed to save resampled WAV", Toast.LENGTH_SHORT).show()
                            return@launch
                        }
                        commitResampleToPad(
                            controller = StudioSessionStore.controller,
                            padIndex = targetPad,
                            wavAbsolutePath = committedFile.absolutePath,
                            clipName = clipName,
                        )
                        PadSelectionStore.select(targetPad)
                        if (app != null) {
                            val projName = app.currentProjectName ?: ProjectAutosave.AUTOSAVE_NAME
                            ProjectAutosave.scheduleAutoSave(appContext, app.transportController, projName)
                        }
                        stagedResample = null
                        Toast.makeText(
                            appContext,
                            "Assigned $clipName to ${formatPadSlotShort(targetPad)}",
                            Toast.LENGTH_SHORT,
                        ).show()
                    } finally {
                        isCommittingResample = false
                    }
                }
            },
            onDropOnTimeline = { targetTrack, clipName, startFrame, endFrame ->
                if (isCommittingResample) return@Fm1ResampleReadySheet
                isCommittingResample = true
                val arrangeCallback = latestOnResampleToArrange
                persistScope.launch(Dispatchers.Main) {
                    try {
                        val committedFile =
                            commitResampledWavToProject(
                                context = appContext,
                                app = app,
                                tempWavPath = clip.tempWavPath,
                                clipName = clipName,
                                startFrame = startFrame,
                                endFrame = endFrame,
                            )
                        if (committedFile == null) {
                            Toast.makeText(appContext, "Failed to save resampled WAV", Toast.LENGTH_SHORT).show()
                            return@launch
                        }
                        val trimmedFrames = (endFrame - startFrame).coerceAtLeast(1)
                        val durationTicks =
                            computeFm1ResampleDurationTicks(
                                frames = trimmedFrames,
                                bpm = clip.bpm,
                                sampleRate = clip.sampleRate,
                            )
                        arrangeCallback?.invoke(
                            targetTrack,
                            committedFile.absolutePath,
                            durationTicks,
                        )
                        if (app != null) {
                            val projName = app.currentProjectName ?: ProjectAutosave.AUTOSAVE_NAME
                            ProjectAutosave.scheduleAutoSave(appContext, app.transportController, projName)
                        }
                        stagedResample = null
                    } finally {
                        isCommittingResample = false
                    }
                }
            },
            onDiscard = {
                val toDelete = clip.tempWavPath
                stagedResample = null
                persistScope.launch(Dispatchers.IO) {
                    File(toDelete).delete()
                }
            },
        )
    }
}

private suspend fun stageFm1ResampleToTemp(
    context: Context,
    app: JujiDawApp?,
    moduleId: String,
    moduleShortName: String,
    fallbackFrames: Int,
    fallbackSampleRate: Int,
    bpm: Float,
    beatsPerBar: Int,
    defaultDestination: Fm1ResampleDestination,
    sourceTrackIndex: Int,
): StagedResampleClip? =
    withContext(Dispatchers.IO) {
        val stagingDir = File(context.cacheDir, "fm1_resample_staging").apply { mkdirs() }
        val tempFile = File(stagingDir, "${moduleId}_${System.currentTimeMillis()}.wav")
        if (!Fm1NativeBridge.finishResampleToWav(moduleId, tempFile.absolutePath)) {
            tempFile.delete()
            return@withContext null
        }
        val meta = WavTrimWriter.readMetadata(tempFile)
        val totalFrames = meta?.totalFrames ?: fallbackFrames.coerceAtLeast(1)
        val sampleRate = meta?.sampleRate ?: fallbackSampleRate.coerceIn(8000, 192000)
        val channels = meta?.channels ?: 2

        val projectName = app?.currentProjectName ?: ProjectAutosave.AUTOSAVE_NAME
        val appFilesDir = context.getExternalFilesDir(null) ?: context.filesDir
        val samplesDir =
            ProjectPathPolicy.projectDirectory(appFilesDir.resolve("projects"), projectName)
                ?.resolve("samples")
        val existingNames =
            samplesDir?.listFiles()
                ?.map { it.nameWithoutExtension }
                ?.toSet()
                .orEmpty()
        val defaultName = nextAutoNumberedClipName(moduleId, existingNames)

        StagedResampleClip(
            moduleId = moduleId,
            moduleShortName = moduleShortName,
            defaultClipName = defaultName,
            tempWavPath = tempFile.absolutePath,
            totalFrames = totalFrames,
            sampleRate = sampleRate,
            channels = channels,
            bpm = bpm,
            beatsPerBar = beatsPerBar,
            defaultDestination = defaultDestination,
            sourceTrackIndex = sourceTrackIndex,
        )
    }

private suspend fun commitResampledWavToProject(
    context: Context,
    app: JujiDawApp?,
    tempWavPath: String,
    clipName: String,
    startFrame: Int,
    endFrame: Int,
): File? =
    withContext(Dispatchers.IO) {
        val srcFile = File(tempWavPath)
        if (!srcFile.isFile) return@withContext null
        val projectName = app?.currentProjectName ?: ProjectAutosave.AUTOSAVE_NAME
        if (app != null && app.currentProjectName == null) {
            app.currentProjectName = projectName
        }
        val appFilesDir = context.getExternalFilesDir(null) ?: context.filesDir
        val projectsRoot = appFilesDir.resolve("projects").apply { mkdirs() }
        val projectDir = ProjectPathPolicy.projectDirectory(projectsRoot, projectName) ?: return@withContext null
        val samplesDir = projectDir.resolve("samples").apply { mkdirs() }
        val safeBase = sanitizeResampleClipName(clipName, "resample_${System.currentTimeMillis()}")
        var dstFile = File(samplesDir, "$safeBase.wav")
        var suffix = 2
        while (dstFile.exists()) {
            dstFile = File(samplesDir, "${safeBase}_$suffix.wav")
            suffix++
        }
        val trimmedOk = WavTrimWriter.trimStereoWav(srcFile, dstFile, startFrame, endFrame)
        if (!trimmedOk) {
            dstFile.delete()
            return@withContext null
        }
        srcFile.delete()
        dstFile
    }

@Composable
private fun Fm1ResampleReadySheet(
    config: Fm1DeviceConfig,
    clip: StagedResampleClip,
    selectedPad: Int,
    arrangeAvailable: Boolean,
    isCommitting: Boolean,
    onAssignToPad: (targetPad: Int, clipName: String, startFrame: Int, endFrame: Int) -> Unit,
    onDropOnTimeline: (targetTrack: Int, clipName: String, startFrame: Int, endFrame: Int) -> Unit,
    onDiscard: () -> Unit,
) {
    val colors = SootTheme.colors
    val p = config.testTagPrefix
    val scope = rememberCoroutineScope()

    val padList by PadSessionStore.state.collectAsStateWithLifecycle()
    val trackSources by TrackInstrumentRegistry.trackSources.collectAsStateWithLifecycle()

    val initialPadRes = remember(clip.tempWavPath) { resolveNextEmptyPadIndex(padList, selectedPad) }
    var targetPad by remember(clip.tempWavPath) { mutableIntStateOf(initialPadRes.padIndex) }
    val targetPadOccupied =
        remember(targetPad, padList) {
            val pad = padList.getOrNull(targetPad)
            pad != null && (pad.samplePath.isNotBlank() || pad.params.synthMode)
        }
    var targetTrack by remember(clip.tempWavPath) {
        mutableIntStateOf(resolveResampleTimelineTrack(clip.sourceTrackIndex, trackSources))
    }

    var clipName by remember(clip.tempWavPath) { mutableStateOf(clip.defaultClipName) }
    var startFraction by remember(clip.tempWavPath) { mutableFloatStateOf(0f) }
    var endFraction by remember(clip.tempWavPath) { mutableFloatStateOf(1f) }
    var barSnap by remember(clip.tempWavPath) { mutableStateOf(false) }

    var padMenuExpanded by remember { mutableStateOf(false) }
    var trackMenuExpanded by remember { mutableStateOf(false) }

    val trimRange =
        remember(clip.totalFrames, startFraction, endFraction) {
            computeTrimmedFrameRange(clip.totalFrames, startFraction, endFraction)
        }
    val durationLabel =
        remember(trimRange, clip.sampleRate, clip.bpm, clip.beatsPerBar) {
            formatResampleDuration(trimRange.frameCount, clip.sampleRate, clip.bpm, clip.beatsPerBar)
        }

    var isAuditioning by remember { mutableStateOf(false) }
    var auditionJob by remember { mutableStateOf<Job?>(null) }
    var activeAudioTrack by remember { mutableStateOf<AudioTrack?>(null) }

    fun stopAudition() {
        auditionJob?.cancel()
        auditionJob = null
        val trackToStop = activeAudioTrack
        activeAudioTrack = null
        isAuditioning = false
        if (trackToStop != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    trackToStop.pause()
                    trackToStop.flush()
                    trackToStop.stop()
                } catch (_: Exception) {
                } finally {
                    try {
                        trackToStop.release()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    fun startAudition() {
        stopAudition()
        isAuditioning = true
        val startF = trimRange.startFrame
        val endF = trimRange.endFrame
        auditionJob =
            scope.launch(Dispatchers.IO) {
                var audioTrack: AudioTrack? = null
                try {
                    val slice = WavTrimWriter.readPcmSliceBytes(File(clip.tempWavPath), startF, endF)
                    if (slice == null) {
                        withContext(Dispatchers.Main) { isAuditioning = false }
                        return@launch
                    }
                    val (meta, pcm) = slice
                    val channelMask =
                        if (meta.channels == 1) {
                            AudioFormat.CHANNEL_OUT_MONO
                        } else {
                            AudioFormat.CHANNEL_OUT_STEREO
                        }
                    val minBuf =
                        AudioTrack.getMinBufferSize(
                            meta.sampleRate,
                            channelMask,
                            AudioFormat.ENCODING_PCM_16BIT,
                        ).coerceAtLeast(4096)
                    val built =
                        AudioTrack.Builder()
                            .setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build(),
                            )
                            .setAudioFormat(
                                AudioFormat.Builder()
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setSampleRate(meta.sampleRate)
                                    .setChannelMask(channelMask)
                                    .build(),
                            )
                            .setBufferSizeInBytes(minBuf)
                            .setTransferMode(AudioTrack.MODE_STREAM)
                            .build()
                    audioTrack = built
                    activeAudioTrack = built
                    built.play()

                    var offset = 0
                    val chunkSize = minBuf
                    while (isActive && offset < pcm.size) {
                        val toWrite = minOf(chunkSize, pcm.size - offset)
                        val written = built.write(pcm, offset, toWrite)
                        if (written <= 0) break
                        offset += written
                    }
                    val drainMs = ((pcm.size.toLong() * 1000L) / (meta.sampleRate.toLong() * meta.channels * 2L)).coerceIn(0L, 400L)
                    if (isActive && drainMs > 0L) delay(drainMs.coerceAtMost(120L))
                } catch (_: Exception) {
                } finally {
                    val toRelease = audioTrack
                    if (activeAudioTrack === toRelease) {
                        activeAudioTrack = null
                    }
                    if (toRelease != null) {
                        try {
                            toRelease.pause()
                            toRelease.flush()
                            toRelease.stop()
                        } catch (_: Exception) {
                        } finally {
                            try {
                                toRelease.release()
                            } catch (_: Exception) {
                            }
                        }
                    }
                    withContext(Dispatchers.Main) {
                        isAuditioning = false
                    }
                }
            }
    }

    DisposableEffect(clip.tempWavPath) {
        onDispose {
            stopAudition()
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!isCommitting) {
                stopAudition()
                onDiscard()
            }
        },
        containerColor = colors.soot1,
        modifier =
            Modifier
                .border(BorderHairline, colors.hairline, RoundedCornerShape(RadiusSm))
                .testTag("$p-resample-ready-sheet"),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    text = "RESAMPLE READY",
                    style = TitleSmall,
                    color = colors.amber,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier =
                        Modifier
                            .clip(ControlShape)
                            .background(colors.soot0)
                            .border(BorderHairline, colors.signalTeal, ControlShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (clip.channels >= 2) "STEREO" else "MONO",
                        style = CaptionSmall,
                        color = colors.signalTeal,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                OutlinedTextField(
                    value = clipName,
                    onValueChange = { clipName = it.take(40) },
                    singleLine = true,
                    textStyle = MonoMedium.copy(color = colors.textPrimary),
                    label = { Text("CLIP NAME", style = CaptionSmall, color = colors.textSecondary) },
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.amber,
                            unfocusedBorderColor = colors.hairline,
                            focusedContainerColor = colors.soot0,
                            unfocusedContainerColor = colors.soot0,
                            cursorColor = colors.amber,
                        ),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("$p-resample-name"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        text = durationLabel,
                        style = MonoMedium,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Fm1BridgeActionButton(
                        label = if (isAuditioning) "STOP" else "PLAY",
                        active = isAuditioning,
                        activeFill = colors.amberSubtle,
                        activeBorder = colors.amber,
                        activeText = colors.amber,
                        testTag = "$p-resample-audition",
                        onClick = {
                            if (isAuditioning) stopAudition() else startAudition()
                        },
                    )
                    Fm1BridgeActionButton(
                        label = "BAR SNAP",
                        active = barSnap,
                        activeFill = colors.soot2,
                        activeBorder = colors.signalTeal,
                        activeText = colors.signalTeal,
                        testTag = "$p-resample-barsnap",
                        onClick = { barSnap = !barSnap },
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "START ${String.format(Locale.US, "%.2fs", trimRange.startFrame.toFloat() / clip.sampleRate)}",
                        style = CaptionSmall,
                        color = colors.textSecondary,
                    )
                    Slider(
                        value = startFraction,
                        onValueChange = { raw ->
                            stopAudition()
                            val rawFrame = (raw * clip.totalFrames).roundToInt()
                            val snapped =
                                if (barSnap) {
                                    snapFrameToBeatGrid(
                                        rawFrame,
                                        clip.totalFrames,
                                        clip.bpm,
                                        clip.sampleRate,
                                        clip.beatsPerBar,
                                        snapToBar = true,
                                    )
                                } else {
                                    rawFrame
                                }
                            val nextRange =
                                computeTrimmedFrameRange(
                                    clip.totalFrames,
                                    snapped.toFloat() / clip.totalFrames,
                                    endFraction,
                                )
                            startFraction = nextRange.startFrame.toFloat() / clip.totalFrames
                        },
                        valueRange = 0f..1f,
                        colors =
                            SliderDefaults.colors(
                                thumbColor = colors.signalTeal,
                                activeTrackColor = colors.signalTeal,
                                inactiveTrackColor = colors.soot3,
                            ),
                    )
                    Text(
                        text = "END ${String.format(Locale.US, "%.2fs", trimRange.endFrame.toFloat() / clip.sampleRate)}",
                        style = CaptionSmall,
                        color = colors.textSecondary,
                    )
                    Slider(
                        value = endFraction,
                        onValueChange = { raw ->
                            stopAudition()
                            val rawFrame = (raw * clip.totalFrames).roundToInt()
                            val snapped =
                                if (barSnap) {
                                    snapFrameToBeatGrid(
                                        rawFrame,
                                        clip.totalFrames,
                                        clip.bpm,
                                        clip.sampleRate,
                                        clip.beatsPerBar,
                                        snapToBar = true,
                                    )
                                } else {
                                    rawFrame
                                }
                            val nextRange =
                                computeTrimmedFrameRange(
                                    clip.totalFrames,
                                    startFraction,
                                    snapped.toFloat() / clip.totalFrames,
                                )
                            endFraction = nextRange.endFrame.toFloat() / clip.totalFrames
                        },
                        valueRange = 0f..1f,
                        colors =
                            SliderDefaults.colors(
                                thumbColor = colors.amber,
                                activeTrackColor = colors.amber,
                                inactiveTrackColor = colors.soot3,
                            ),
                    )
                }

                // Assign to Pad row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Box {
                        Fm1BridgeActionButton(
                            label = "${formatPadSlotShort(targetPad)} ▾",
                            active = targetPadOccupied,
                            activeFill = colors.soot0,
                            activeBorder = if (targetPadOccupied) colors.stateRecord else colors.hairline,
                            activeText = if (targetPadOccupied) colors.stateRecord else colors.textPrimary,
                            testTag = "$p-resample-pad-picker",
                            onClick = { padMenuExpanded = true },
                        )
                        DropdownMenu(
                            expanded = padMenuExpanded,
                            onDismissRequest = { padMenuExpanded = false },
                            modifier = Modifier.background(colors.soot1),
                        ) {
                            for (idx in 0 until 32) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = formatPadSlotShort(idx),
                                            style = MonoMedium,
                                            color = if (idx == targetPad) colors.amber else colors.textPrimary,
                                        )
                                    },
                                    onClick = {
                                        targetPad = idx
                                        padMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                    if (targetPadOccupied) {
                        Text(
                            text = "OVERWRITE",
                            style = CaptionSmall,
                            color = colors.stateRecord,
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Fm1BridgeActionButton(
                        label = if (isCommitting) "SAVING..." else "Assign to Pad",
                        active = clip.defaultDestination == Fm1ResampleDestination.ACTIVE_PAD,
                        activeFill = colors.amber,
                        activeBorder = colors.amber,
                        activeText = colors.onAmber,
                        enabled = !isCommitting,
                        testTag = "$p-resample-commit-pad",
                        onClick = {
                            stopAudition()
                            val cleanName = sanitizeResampleClipName(clipName, clip.defaultClipName)
                            onAssignToPad(targetPad, cleanName, trimRange.startFrame, trimRange.endFrame)
                        },
                    )
                }

                // Drop on Timeline row
                if (arrangeAvailable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Box {
                            Fm1BridgeActionButton(
                                label = "T${targetTrack + 1} ▾",
                                active = false,
                                activeFill = colors.soot0,
                                activeBorder = colors.hairline,
                                activeText = colors.textPrimary,
                                testTag = "$p-resample-track-picker",
                                onClick = { trackMenuExpanded = true },
                            )
                            DropdownMenu(
                                expanded = trackMenuExpanded,
                                onDismissRequest = { trackMenuExpanded = false },
                                modifier = Modifier.background(colors.soot1),
                            ) {
                                for (t in 0 until 16) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "Track ${t + 1}",
                                                style = MonoMedium,
                                                color = if (t == targetTrack) colors.amber else colors.textPrimary,
                                            )
                                        },
                                        onClick = {
                                            targetTrack = t
                                            trackMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Fm1BridgeActionButton(
                            label = if (isCommitting) "SAVING..." else "Drop on Timeline",
                            active = clip.defaultDestination == Fm1ResampleDestination.ARRANGE,
                            activeFill = colors.signalTeal,
                            activeBorder = colors.signalTeal,
                            activeText = colors.soot0,
                            enabled = !isCommitting,
                            testTag = "$p-resample-commit-timeline",
                            onClick = {
                                stopAudition()
                                val cleanName = sanitizeResampleClipName(clipName, clip.defaultClipName)
                                onDropOnTimeline(targetTrack, cleanName, trimRange.startFrame, trimRange.endFrame)
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                enabled = !isCommitting,
                onClick = {
                    stopAudition()
                    onDiscard()
                },
                modifier = Modifier.testTag("$p-resample-discard"),
            ) {
                Text("Discard", color = colors.stateRecord, style = LabelSmall)
            }
        },
    )
}

private data class Fm1ResamplePersistResult(
    val ok: Boolean,
    val wavAbsolutePath: String = "",
    val padIndex: Int = 0,
    val errorMessage: String? = null,
)

private suspend fun persistFm1ResampledClip(
    context: Context,
    app: JujiDawApp?,
    moduleId: String,
    destination: Fm1ResampleDestination,
    padIndex: Int,
): Fm1ResamplePersistResult =
    withContext(Dispatchers.IO) {
        val projectName = app?.currentProjectName ?: ProjectAutosave.AUTOSAVE_NAME
        if (destination == Fm1ResampleDestination.ARRANGE && app != null && app.currentProjectName == null) {
            app.currentProjectName = projectName
        }
        val appFilesDir = context.getExternalFilesDir(null) ?: context.filesDir
        val projectsRoot = appFilesDir.resolve("projects").apply { mkdirs() }
        val projectDir =
            ProjectPathPolicy.projectDirectory(projectsRoot, projectName)
                ?: return@withContext Fm1ResamplePersistResult(
                    ok = false,
                    errorMessage = "Invalid project directory",
                )
        val samplesDir = projectDir.resolve("samples").apply { mkdirs() }
        val wavFile = File(samplesDir, "${moduleId}_resample_${System.currentTimeMillis()}.wav")

        if (!Fm1NativeBridge.finishResampleToWav(moduleId, wavFile.absolutePath)) {
            return@withContext Fm1ResamplePersistResult(
                ok = false,
                errorMessage = "Failed to export ${moduleId.uppercase()} WAV",
            )
        }

        if (destination == Fm1ResampleDestination.ACTIVE_PAD) {
            val safePad = padIndex.coerceIn(0, 31)
            if (SynthEngine.isLoaded) {
                SynthEngine.releasePad(safePad)
                val loaded = SynthEngine.loadSampleToPad(wavFile.absolutePath, safePad)
                if (!loaded) {
                    return@withContext Fm1ResamplePersistResult(
                        ok = false,
                        errorMessage = "Failed to load resampled WAV into pad",
                    )
                }
                SynthEngine.setPadSynthEnabled(safePad, false)
                SynthEngine.setPadParam(safePad, PadParamIds.SYNTH_MODE, 0f)
            }
            PadFeluccaSessionStore.clearPad(safePad)
            PadSelectionStore.notifySynthDisabled(safePad)

            val existing = PadSessionStore.snapshot().getOrNull(safePad) ?: PadSettings()
            PadSessionStore.setPad(
                safePad,
                existing.copy(
                    samplePath = wavFile.absolutePath,
                    name = wavFile.nameWithoutExtension,
                    synthPresetName = "",
                    params = existing.params.copy(synthMode = false),
                ),
            )
            if (app != null) {
                ProjectAutosave.scheduleAutoSave(context, app.transportController, projectName)
            }
            return@withContext Fm1ResamplePersistResult(
                ok = true,
                wavAbsolutePath = wavFile.absolutePath,
                padIndex = safePad,
            )
        }

        Fm1ResamplePersistResult(
            ok = true,
            wavAbsolutePath = wavFile.absolutePath,
        )
    }

@Composable
private fun Fm1SideRailPad(
    label: String,
    ledActive: Boolean,
    ledColor: Color,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Column(
        modifier =
            modifier
                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                .clip(ControlShape)
                .background(colors.soot1)
                .border(BorderHairline, if (ledActive) ledColor.copy(alpha = 0.7f) else colors.hairline, ControlShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 10.dp)
                .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier =
                Modifier
                    .width(28.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(if (ledActive) ledColor else colors.soot3),
        )
        Text(
            text = label,
            style = LabelSmall,
            color = if (enabled) colors.textPrimary else colors.textDisabled,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(3.dp))
    }
}

@Composable
private fun Fm1DawBridgeBar(
    config: Fm1DeviceConfig,
    trackIndex: Int,
    assignedChannel: Int,
    backendIsChannelOccupied: (Int) -> Boolean,
    telemetry: Fm1Telemetry,
    clockSyncEnabled: Boolean,
    isResampling: Boolean,
    isSavingResample: Boolean,
    resampleProgress: Int,
    resampleTarget: Int,
    showChannelStrip: Boolean,
    onAssignChannel: (Int) -> Unit,
    onToggleClockSync: () -> Unit,
    onOpenGene: () -> Unit,
    onCustomAction: (() -> Unit)?,
    onResampleClick: () -> Unit,
) {
    val colors = SootTheme.colors
    val p = config.testTagPrefix
    val maxChannels = config.channelCount.coerceAtLeast(1)
    val hasUtilityActions = config.supportsGene || (config.customActionLabel != null && onCustomAction != null)
    if (!showChannelStrip && !hasUtilityActions) {
        return
    }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(ControlShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairline, ControlShape)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                .testTag("$p-daw-bridge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        if (showChannelStrip && maxChannels > 1) {
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (ch in 0 until maxChannels) {
                    val selected = ch == assignedChannel
                    val occupied = backendIsChannelOccupied(ch)
                    val baseLabel = config.channelBadgeLabel(ch)
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                                .clip(ControlShape)
                                .background(
                                    when {
                                        selected -> colors.amber
                                        occupied -> colors.soot0
                                        else -> colors.soot2
                                    },
                                )
                                .border(
                                    BorderHairline,
                                    if (selected) colors.amber else colors.hairline,
                                    ControlShape,
                                )
                                .clickable(enabled = !occupied && !selected, role = Role.Button) {
                                    onAssignChannel(ch)
                                }
                                .padding(horizontal = Spacing.sm)
                                .testTag("$p-ch-${ch + 1}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (occupied && !selected) "$baseLabel*" else baseLabel,
                            style = LabelSmall,
                            color =
                                when {
                                    selected -> colors.onAmber
                                    occupied -> colors.textDisabled
                                    else -> colors.textPrimary
                                },
                        )
                    }
                }
            }
        } else {
            Text(
                text = "${telemetry.bpm} BPM · ${telemetry.voicesSounding}v",
                style = MonoMedium,
                color = colors.textSecondary,
                maxLines = 1,
                modifier = Modifier.weight(1f).testTag("$p-telemetry"),
            )
        }
        if (config.supportsGene) {
            Fm1BridgeActionButton(
                label = "GENE",
                active = false,
                activeFill = colors.amberSubtle,
                activeBorder = colors.amber,
                activeText = colors.amber,
                testTag = "$p-gene-button",
                onClick = onOpenGene,
            )
        }
        val customLabel = config.customActionLabel
        if (customLabel != null && onCustomAction != null) {
            Fm1BridgeActionButton(
                label = customLabel,
                active = false,
                activeFill = colors.amberSubtle,
                activeBorder = colors.amber,
                activeText = colors.amber,
                testTag = "$p-custom-button",
                onClick = onCustomAction,
            )
        }
    }
}

@Composable
private fun Fm1MidiLearnBanner(
    config: Fm1DeviceConfig,
    armedLearnTarget: MidiTarget?,
    armedMappedBadge: String?,
    armedButtonPulseMode: Boolean,
    canTogglePulse: Boolean,
    mappedCount: Int,
    lastIncomingMidi: String?,
    onTogglePulse: () -> Unit,
    onUnmapArmed: () -> Unit,
    onClearBank: () -> Unit,
) {
    val colors = SootTheme.colors
    val p = config.testTagPrefix
    val lastSuffix = if (!lastIncomingMidi.isNullOrBlank()) " · In: $lastIncomingMidi" else ""
    val statusText =
        if (armedLearnTarget != null) {
            val existingSuffix = if (armedMappedBadge != null) " (currently $armedMappedBadge)" else ""
            val hint =
                if (armedLearnTarget is MidiTarget.Fm1ButtonTarget) {
                    "press transport/button, pad, or move knob"
                } else {
                    "move a knob, CC, or Pitch Bend strip"
                }
            "ARMED: ${armedLearnTarget.displayLabel}$existingSuffix — $hint$lastSuffix"
        } else {
            "MIDI LEARN (${config.shortName} bank · $mappedCount mapped): tap encoder or button, then move hardware$lastSuffix"
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(ControlShape)
                .background(colors.midiLearn.copy(alpha = 0.14f))
                .border(BorderHairline, colors.midiLearn, ControlShape)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                .testTag("$p-midi-learn-banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(
            text = statusText,
            style = CaptionSmall,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (canTogglePulse) {
            Fm1BridgeActionButton(
                label = if (armedButtonPulseMode) "PULSE" else "HOLD",
                active = armedButtonPulseMode,
                activeFill = colors.signalTeal.copy(alpha = 0.22f),
                activeBorder = colors.signalTeal,
                activeText = colors.signalTeal,
                testTag = "$p-midi-learn-pulse-toggle",
                onClick = onTogglePulse,
            )
        }
        if (armedLearnTarget != null && armedMappedBadge != null) {
            Fm1BridgeActionButton(
                label = "UNMAP",
                active = true,
                activeFill = colors.soot2,
                activeBorder = colors.midiLearn,
                activeText = colors.midiLearn,
                testTag = "$p-midi-learn-unmap",
                onClick = onUnmapArmed,
            )
        }
        if (mappedCount > 0) {
            Fm1BridgeActionButton(
                label = "CLR BANK",
                active = false,
                activeFill = colors.soot2,
                activeBorder = colors.hairline,
                activeText = colors.textSecondary,
                testTag = "$p-midi-learn-clear-bank",
                onClick = onClearBank,
            )
        }
    }
}

@Composable
private fun Fm1FullscreenSurface(
    config: Fm1DeviceConfig,
    assignedChannel: Int,
    telemetryState: State<Fm1Telemetry>,
    bitmapState: State<ImageBitmap>,
    frameTickState: LongState,
    uiHeldButtons: Int,
    midiLearnMode: Boolean,
    armedLearnTarget: MidiTarget?,
    armedMappedBadge: String?,
    armedButtonPulseMode: Boolean,
    canTogglePulse: Boolean,
    armedLearnBit: Int?,
    buttonBadgeByBit: Map<Int, String>,
    mappedCount: Int,
    lastIncomingMidi: String?,
    pulseScope: CoroutineScope,
    onToggleMidiLearn: () -> Unit,
    onExitFullscreen: () -> Unit,
    onTogglePulse: () -> Unit,
    onUnmapTarget: (MidiTarget) -> Unit,
    onClearBank: () -> Unit,
    onPressChange: (bit: Int, down: Boolean) -> Unit,
    onSelectLearnButton: (Fm1ButtonSpec) -> Unit,
) {
    val colors = SootTheme.colors
    val p = config.testTagPrefix
    val chBadge = config.channelBadgeLabel(assignedChannel)
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.soot0)
                .padding(Spacing.sm)
                .testTag("$p-fullscreen-root"),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(ControlShape)
                    .background(colors.soot1)
                    .border(BorderHairline, colors.hairline, ControlShape)
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                    .testTag("$p-fullscreen-bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                text = "${config.displayName} · $chBadge",
                style = LabelSmall,
                color = colors.amber,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${telemetryState.value.bpm} BPM",
                style = MonoMedium,
                color = colors.textSecondary,
                maxLines = 1,
            )
            Fm1BridgeActionButton(
                label = "MIDI",
                active = midiLearnMode,
                activeFill = colors.midiLearn.copy(alpha = 0.22f),
                activeBorder = colors.midiLearn,
                activeText = colors.midiLearn,
                testTag = "$p-fullscreen-midi",
                onClick = onToggleMidiLearn,
            )
            Fm1BridgeActionButton(
                label = "EXIT FULL",
                active = false,
                activeFill = colors.amberSubtle,
                activeBorder = colors.amber,
                activeText = colors.amber,
                testTag = "$p-fullscreen-exit",
                onClick = onExitFullscreen,
            )
        }

        if (midiLearnMode) {
            Fm1MidiLearnBanner(
                config = config,
                armedLearnTarget = armedLearnTarget,
                armedMappedBadge = armedMappedBadge,
                armedButtonPulseMode = armedButtonPulseMode,
                canTogglePulse = canTogglePulse,
                mappedCount = mappedCount,
                lastIncomingMidi = lastIncomingMidi,
                onTogglePulse = onTogglePulse,
                onUnmapArmed = {
                    armedLearnTarget?.let(onUnmapTarget)
                },
                onClearBank = onClearBank,
            )
        }

        BoxWithConstraints(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
        ) {
            val wideFullscreen = maxWidth >= 600.dp
            if (wideFullscreen) {
                val oledSize =
                    minOf(maxHeight - 8.dp, maxWidth * 0.42f)
                        .coerceIn(180.dp, 340.dp)
                Row(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Fm1OledDisplay(
                        config = config,
                        bitmapState = bitmapState,
                        frameTickState = frameTickState,
                        size = oledSize,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Fm1PanelButtonGrid(
                            config = config,
                            ledButtons = telemetryState.value.ledButtons,
                            heldButtons = uiHeldButtons,
                            playing = telemetryState.value.playing,
                            midiLearnMode = midiLearnMode,
                            armedLearnBit = armedLearnBit,
                            buttonBadgeByBit = buttonBadgeByBit,
                            pulseScope = pulseScope,
                            onPressChange = onPressChange,
                            onSelectLearnButton = onSelectLearnButton,
                        )
                    }
                }
            } else {
                val oledSize =
                    minOf(maxWidth - 16.dp, (maxHeight - 210.dp).coerceAtLeast(180.dp))
                        .coerceIn(180.dp, 300.dp)
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Fm1OledDisplay(
                        config = config,
                        bitmapState = bitmapState,
                        frameTickState = frameTickState,
                        size = oledSize,
                    )
                    Fm1PanelButtonGrid(
                        config = config,
                        ledButtons = telemetryState.value.ledButtons,
                        heldButtons = uiHeldButtons,
                        playing = telemetryState.value.playing,
                        midiLearnMode = midiLearnMode,
                        armedLearnBit = armedLearnBit,
                        buttonBadgeByBit = buttonBadgeByBit,
                        pulseScope = pulseScope,
                        onPressChange = onPressChange,
                        onSelectLearnButton = onSelectLearnButton,
                    )
                }
            }
        }
    }
}

@Composable
internal fun Fm1BridgeActionButton(
    label: String,
    active: Boolean,
    activeFill: Color,
    activeBorder: Color,
    activeText: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            modifier
                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                .clip(ControlShape)
                .background(if (active) activeFill else colors.soot2)
                .border(
                    BorderHairline,
                    if (active) activeBorder else colors.hairline,
                    ControlShape,
                )
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = Spacing.sm)
                .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = LabelSmall,
            color = if (active) activeText else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Fm1OledFrame(
    config: Fm1DeviceConfig,
    bitmapState: State<ImageBitmap>,
    frameTickState: LongState,
    oledSide: Dp,
    showPinButton: Boolean,
    pinned: Boolean,
    onTogglePin: () -> Unit,
) {
    val colors = SootTheme.colors
    Box(contentAlignment = Alignment.TopEnd) {
        Fm1OledDisplay(
            config = config,
            bitmapState = bitmapState,
            frameTickState = frameTickState,
            size = oledSide,
        )
        if (showPinButton) {
            Box(
                modifier =
                    Modifier
                        .padding(6.dp)
                        .clip(ControlShape)
                        .background(if (pinned) colors.amber else colors.soot1.copy(alpha = 0.86f))
                        .border(BorderHairline, if (pinned) colors.amber else colors.hairline, ControlShape)
                        .clickable(role = Role.Button, onClick = onTogglePin)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .testTag("${config.testTagPrefix}-oled-pin"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (pinned) "UNPIN" else "PIN",
                    style = CaptionSmall,
                    color = if (pinned) colors.onAmber else colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun Fm1OledDisplay(
    config: Fm1DeviceConfig,
    bitmapState: State<ImageBitmap>,
    frameTickState: LongState,
    size: Dp,
) {
    val colors = SootTheme.colors
    val hasFrames by remember(frameTickState) { derivedStateOf { frameTickState.longValue > 0L } }
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.soot0)
                .border(BorderHairline, colors.hairline, RoundedCornerShape(6.dp))
                .padding(4.dp)
                .testTag("${config.testTagPrefix}-oled-display"),
        contentAlignment = Alignment.Center,
    ) {
        if (hasFrames) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                @Suppress("UNUSED_EXPRESSION")
                frameTickState.longValue
                drawImage(
                    image = bitmapState.value,
                    dstSize =
                        IntSize(
                            this.size.width.roundToInt().coerceAtLeast(1),
                            this.size.height.roundToInt().coerceAtLeast(1),
                        ),
                    filterQuality = FilterQuality.None,
                )
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    text = config.displayName,
                    style = TitleSmall,
                    color = colors.amber,
                )
                Text(
                    text = "240×240 OLED",
                    style = MonoMedium,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun Fm1EncoderRack(
    config: Fm1DeviceConfig,
    midiLearnMode: Boolean,
    armedLearnRole: Int?,
    encoderBadgeByRole: Map<Int, String>,
    encoderAngles: Map<Pair<String, Int>, Float>,
    onTurnEncoder: (role: Int, steps: Int) -> Boolean,
    onSelectLearnEncoder: (Fm1EncoderSpec) -> Unit,
) {
    val colors = SootTheme.colors
    SootSectionCard(title = "ENCODERS") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            config.topEncoders.forEach { spec ->
                key(config.moduleId, spec.role) {
                    Fm1EncoderControl(
                        moduleId = config.moduleId,
                        spec = spec,
                        ringColor = colors.amber,
                        midiLearnMode = midiLearnMode,
                        isArmedLearn = midiLearnMode && armedLearnRole == spec.role,
                        mappedBadge = encoderBadgeByRole[spec.role],
                        dialAngleDeg = encoderAngles[config.moduleId to spec.role] ?: -90f,
                        onStep = { steps -> onTurnEncoder(spec.role, steps) },
                        onSelectLearn = { onSelectLearnEncoder(spec) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(Spacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            config.perfEncoders.forEach { spec ->
                key(config.moduleId, spec.role) {
                    Fm1EncoderControl(
                        moduleId = config.moduleId,
                        spec = spec,
                        ringColor = colors.signalTeal,
                        midiLearnMode = midiLearnMode,
                        isArmedLearn = midiLearnMode && armedLearnRole == spec.role,
                        mappedBadge = encoderBadgeByRole[spec.role],
                        dialAngleDeg = encoderAngles[config.moduleId to spec.role] ?: -90f,
                        onStep = { steps -> onTurnEncoder(spec.role, steps) },
                        onSelectLearn = { onSelectLearnEncoder(spec) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun Fm1EncoderControl(
    moduleId: String,
    spec: Fm1EncoderSpec,
    ringColor: Color,
    midiLearnMode: Boolean,
    isArmedLearn: Boolean,
    mappedBadge: String?,
    dialAngleDeg: Float,
    onStep: (Int) -> Unit,
    onSelectLearn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val density = LocalDensity.current
    val stepPx = with(density) { 14.dp.toPx() }.coerceAtLeast(12f)
    val latestOnSelectLearn by rememberUpdatedState(onSelectLearn)
    val latestOnStep by rememberUpdatedState(onStep)
    var isDragging by remember(moduleId, spec.role) { mutableStateOf(false) }
    var dragSteps by remember(moduleId, spec.role) { mutableIntStateOf(0) }
    val activeRingColor =
        when {
            isArmedLearn -> colors.midiLearn
            midiLearnMode && mappedBadge != null -> colors.signalTeal
            else -> ringColor
        }

    Column(
        modifier =
            modifier
                .defaultMinSize(minWidth = TouchTargetMin, minHeight = 56.dp)
                .clip(ControlShape)
                .then(
                    if (isArmedLearn) {
                        Modifier
                            .background(colors.midiLearn.copy(alpha = 0.14f))
                            .border(BorderHairline, colors.midiLearn, ControlShape)
                    } else if (isDragging) {
                        Modifier
                            .background(colors.signalTeal.copy(alpha = 0.14f))
                            .border(BorderHairline, colors.signalTeal.copy(alpha = 0.7f), ControlShape)
                    } else if (midiLearnMode && mappedBadge != null) {
                        Modifier.border(BorderHairline, colors.signalTeal.copy(alpha = 0.6f), ControlShape)
                    } else {
                        Modifier
                    },
                )
                .then(
                    if (midiLearnMode) {
                        Modifier.clickable(role = Role.Button) { latestOnSelectLearn() }
                    } else {
                        Modifier.pointerInput(moduleId, spec.role, stepPx) {
                            val slop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var prevY = down.position.y
                                var accumY = 0f
                                var movedPastSlop = false
                                var consumedByOther = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change =
                                        event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                    if (change == null) {
                                        consumedByOther = true
                                        break
                                    }
                                    if (change.isConsumed) {
                                        consumedByOther = true
                                        break
                                    }
                                    if (!change.pressed) {
                                        if (!movedPastSlop && !consumedByOther) {
                                            val delta = if (down.position.x < size.width / 2f) -1 else 1
                                            latestOnStep(delta)
                                        }
                                        isDragging = false
                                        dragSteps = 0
                                        break
                                    }
                                    val dxTotal = abs(change.position.x - down.position.x)
                                    val dyTotal = abs(change.position.y - down.position.y)
                                    if (dxTotal > slop || dyTotal > slop) {
                                        movedPastSlop = true
                                    }
                                    if (movedPastSlop && dyTotal >= dxTotal) {
                                        isDragging = true
                                        change.consume()
                                        val dy = prevY - change.position.y
                                        accumY += dy
                                        val steps = (accumY / stepPx).toInt()
                                        if (steps != 0) {
                                            accumY -= steps * stepPx
                                            dragSteps += steps
                                            latestOnStep(steps)
                                        }
                                    }
                                    prevY = change.position.y
                                }
                            }
                        }
                    },
                )
                .padding(vertical = 4.dp)
                .testTag(spec.testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(38.dp)) {
                val radius = size.minDimension / 2f - 2.dp.toPx()
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    color = colors.soot0,
                    radius = radius,
                    center = center,
                )
                drawCircle(
                    color = activeRingColor.copy(alpha = if (isArmedLearn || isDragging) 1f else 0.72f),
                    radius = radius,
                    center = center,
                    style = Stroke(width = if (isArmedLearn || isDragging) 2.5.dp.toPx() else 2.dp.toPx()),
                )
                val rad = (dialAngleDeg * PI / 180.0).toFloat()
                val end =
                    Offset(
                        x = center.x + cos(rad) * (radius - 2.dp.toPx()),
                        y = center.y + sin(rad) * (radius - 2.dp.toPx()),
                    )
                drawLine(
                    color = activeRingColor,
                    start = center,
                    end = end,
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            if (isDragging && dragSteps != 0) {
                Text(
                    text = if (dragSteps > 0) "↕+$dragSteps" else "↕$dragSteps",
                    style = CaptionSmall,
                    color = colors.signalTeal,
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.soot0.copy(alpha = 0.92f))
                            .padding(horizontal = 3.dp, vertical = 1.dp),
                )
            }
        }
        Text(
            text = if (midiLearnMode && mappedBadge != null) "${spec.label} · $mappedBadge" else spec.label,
            style = CaptionSmall,
            color = if (isArmedLearn) colors.midiLearn else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Fm1PanelButtonGrid(
    config: Fm1DeviceConfig,
    ledButtons: Int,
    heldButtons: Int,
    playing: Boolean,
    midiLearnMode: Boolean,
    armedLearnBit: Int?,
    buttonBadgeByBit: Map<Int, String>,
    pulseScope: CoroutineScope,
    onPressChange: (bit: Int, down: Boolean) -> Unit,
    onSelectLearnButton: (Fm1ButtonSpec) -> Unit,
) {
    SootSectionCard(title = "PANEL") {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val perRow = if (maxWidth >= 336.dp) 7 else 5
            val rows = remember(config.buttons, perRow) { config.buttons.chunked(perRow) }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                rows.forEach { rowSpecs ->
                    Fm1PanelButtonRow(
                        moduleId = config.moduleId,
                        specs = rowSpecs,
                        ledButtons = ledButtons,
                        heldButtons = heldButtons,
                        playing = playing,
                        midiLearnMode = midiLearnMode,
                        armedLearnBit = armedLearnBit,
                        buttonBadgeByBit = buttonBadgeByBit,
                        pulseScope = pulseScope,
                        onPressChange = onPressChange,
                        onSelectLearnButton = onSelectLearnButton,
                    )
                }
            }
        }
    }
}

@Composable
private fun Fm1PanelButtonRow(
    moduleId: String,
    specs: List<Fm1ButtonSpec>,
    ledButtons: Int,
    heldButtons: Int,
    playing: Boolean,
    midiLearnMode: Boolean,
    armedLearnBit: Int?,
    buttonBadgeByBit: Map<Int, String>,
    pulseScope: CoroutineScope,
    onPressChange: (bit: Int, down: Boolean) -> Unit,
    onSelectLearnButton: (Fm1ButtonSpec) -> Unit,
) {
    val colors = SootTheme.colors
    val latestOnSelectLearnButton by rememberUpdatedState(onSelectLearnButton)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        specs.forEach { spec ->
            key(moduleId, spec.bit) {
                val bitMask = 1 shl spec.bit
                val isHeld = !midiLearnMode && (heldButtons and bitMask) != 0
                val isLedLit =
                    !midiLearnMode &&
                        ((ledButtons and bitMask) != 0 || (spec.bit == Fm1NativeBridge.BTN_PLAY && playing))
                val isArmed = midiLearnMode && armedLearnBit == spec.bit
                val mappedBadge = buttonBadgeByBit[spec.bit]
                val lit = isHeld || isLedLit
                val ledColor =
                    when {
                        isArmed -> colors.midiLearn
                        midiLearnMode && mappedBadge != null -> colors.signalTeal
                        midiLearnMode -> colors.soot3
                        !lit -> colors.soot3
                        spec.bit == Fm1NativeBridge.BTN_PLAY -> colors.statePlay
                        spec.bit == Fm1NativeBridge.BTN_REC -> colors.stateRecord
                        else -> colors.amber
                    }
                val borderColor =
                    when {
                        isArmed -> colors.midiLearn
                        midiLearnMode && mappedBadge != null -> colors.signalTeal
                        midiLearnMode -> colors.hairline
                        lit -> ledColor
                        else -> colors.hairline
                    }
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                            .clip(ControlShape)
                            .background(
                                when {
                                    isArmed -> colors.midiLearn.copy(alpha = 0.16f)
                                    isHeld -> colors.soot3
                                    else -> colors.soot2
                                },
                            )
                            .border(
                                BorderHairline,
                                borderColor,
                                ControlShape,
                            )
                            .semantics { role = Role.Button }
                            .then(
                                if (midiLearnMode) {
                                    Modifier.clickable(role = Role.Button) { latestOnSelectLearnButton(spec) }
                                } else {
                                    Modifier.fm1HoldTouch(spec.bit, pulseScope, onPressChange)
                                },
                            )
                            .padding(horizontal = 2.dp, vertical = 6.dp)
                            .testTag(spec.testTag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth(0.6f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(ledColor),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (midiLearnMode && mappedBadge != null) mappedBadge else spec.label,
                        style = CaptionSmall,
                        color =
                            when {
                                isArmed -> colors.midiLearn
                                lit || (midiLearnMode && mappedBadge != null) -> colors.textPrimary
                                else -> colors.textSecondary
                            },
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun Fm1MiniKeyboard(
    config: Fm1DeviceConfig,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    inputMode: Fm1InputMode,
    onInputModeChange: (Fm1InputMode) -> Unit,
    padBank: Int,
    onPadBankChange: (Int) -> Unit,
    compactHeight: Boolean,
    ledKeys: Int,
    heldKeys: Int,
    pulseScope: CoroutineScope,
    onKeyPressChange: (keyIndex: Int, down: Boolean) -> Unit,
) {
    val colors = SootTheme.colors
    val p = config.testTagPrefix
    val whiteKeys = remember { FM1_MINI_KEYS.filter { !it.isBlack } }
    val blackKeys = remember { FM1_MINI_KEYS.filter { it.isBlack } }
    val keyScrollState = remember(config.moduleId) { ScrollState(0) }
    val loopScrollState = remember(config.moduleId) { ScrollState(0) }
    val padRows =
        remember(config.padGridUsesWhiteKeys, padBank) {
            buildFm1MpcPadRows(useWhiteKeys = config.padGridUsesWhiteKeys, bankIndex = padBank)
        }
    val loopPads = remember { buildFm1BlackKeyLoops() }
    val density = LocalDensity.current
    val whiteKeyWidth = 48.dp
    val blackTouchWidth = 44.dp
    val blackCapWidth = 30.dp
    val totalWidth = whiteKeyWidth * whiteKeys.size
    val panStepPx = with(density) { (whiteKeyWidth * 4).toPx() }.roundToInt()

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(ControlShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairline, ControlShape)
                .padding(Spacing.sm)
                .testTag("$p-mini-keyboard"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                text = if (inputMode == Fm1InputMode.PADS) "PADS · 4×4" else "KEYS · F3–G5",
                style = TitleSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier =
                    Modifier
                        .clip(ControlShape)
                        .background(colors.soot0)
                        .border(BorderHairline, colors.hairline, ControlShape),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(
                    Fm1InputMode.KEYS to "KEYS",
                    Fm1InputMode.PADS to "PADS",
                ).forEach { (mode, label) ->
                    val active = inputMode == mode
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minHeight = TouchTargetMin)
                                .background(if (active) colors.amberSubtle else colors.soot0)
                                .clickable(role = Role.Button) { onInputModeChange(mode) }
                                .padding(horizontal = Spacing.xs)
                                .testTag("$p-input-mode-${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = LabelSmall,
                            color = if (active) colors.amber else colors.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (expanded && inputMode == Fm1InputMode.KEYS) {
                Fm1BridgeActionButton(
                    label = "<",
                    active = false,
                    activeFill = colors.amberSubtle,
                    activeBorder = colors.amber,
                    activeText = colors.amber,
                    testTag = "$p-keys-scroll-left",
                    onClick = {
                        pulseScope.launch {
                            keyScrollState.animateScrollTo((keyScrollState.value - panStepPx).coerceAtLeast(0))
                        }
                    },
                )
                Fm1BridgeActionButton(
                    label = ">",
                    active = false,
                    activeFill = colors.amberSubtle,
                    activeBorder = colors.amber,
                    activeText = colors.amber,
                    testTag = "$p-keys-scroll-right",
                    onClick = {
                        pulseScope.launch {
                            keyScrollState.animateScrollTo(
                                (keyScrollState.value + panStepPx).coerceAtMost(keyScrollState.maxValue),
                            )
                        }
                    },
                )
            } else if (expanded && inputMode == Fm1InputMode.PADS && !config.padGridUsesWhiteKeys) {
                Row(
                    modifier =
                        Modifier
                            .clip(ControlShape)
                            .background(colors.soot0)
                            .border(BorderHairline, colors.hairline, ControlShape),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(0 to "A", 1 to "B").forEach { (bank, label) ->
                        val active = padBank == bank
                        Box(
                            modifier =
                                Modifier
                                    .defaultMinSize(minWidth = 34.dp, minHeight = TouchTargetMin)
                                    .background(if (active) colors.soot2 else colors.soot0)
                                    .clickable(role = Role.Button) { onPadBankChange(bank) }
                                    .padding(horizontal = 6.dp)
                                    .testTag("$p-pads-bank-${label.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = LabelSmall,
                                color = if (active) colors.signalTeal else colors.textSecondary,
                            )
                        }
                    }
                }
            }
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clip(ControlShape)
                        .background(colors.soot2)
                        .border(BorderHairline, colors.hairline, ControlShape)
                        .clickable(role = Role.Button, onClick = onToggleExpanded)
                        .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                        .padding(horizontal = Spacing.sm)
                        .testTag("$p-keys-toggle"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (expanded) "HIDE" else "SHOW",
                    style = LabelSmall,
                    color = colors.textPrimary,
                )
            }
        }

        if (expanded && inputMode == Fm1InputMode.PADS) {
            val padHeight = if (compactHeight) 46.dp else 56.dp
            val rowAccents =
                listOf(
                    colors.signalTeal,
                    colors.textSecondary,
                    colors.amber.copy(alpha = 0.72f),
                    colors.amber,
                )
            Spacer(modifier = Modifier.height(Spacing.xs))
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("$p-mpc-pad-grid"),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                padRows.forEachIndexed { rowIdx, rowSlots ->
                    val accentColor = rowAccents.getOrElse(rowIdx) { colors.amber }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        rowSlots.forEach { slot ->
                            val bit = 1 shl slot.keyIndex
                            val held = (heldKeys and bit) != 0
                            val ledLit = (ledKeys and bit) != 0 || held
                            Box(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .height(padHeight)
                                        .clip(ControlShape)
                                        .background(
                                            if (held) colors.amber.copy(alpha = 0.28f) else colors.soot2,
                                        )
                                        .border(
                                            BorderHairline,
                                            if (ledLit) colors.amber else colors.hairline,
                                            ControlShape,
                                        )
                                        .fm1HoldTouch(slot.keyIndex, pulseScope, onKeyPressChange)
                                        .testTag("$p-pad-${slot.padNumber}"),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .height(2.dp)
                                            .background(if (held) colors.amber else accentColor.copy(alpha = 0.7f)),
                                )
                                Box(
                                    modifier =
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 6.dp, end = 6.dp)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (ledLit) colors.amber else colors.soot3),
                                )
                                Column(
                                    modifier =
                                        Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = slot.label,
                                        style = MonoMedium,
                                        color = if (held) colors.amber else colors.textPrimary,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = slot.sublabel,
                                        style = CaptionSmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                if (config.padGridUsesWhiteKeys) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(loopScrollState)
                                .testTag("$p-loops-strip"),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "LOOPS",
                            style = CaptionSmall,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(end = 2.dp),
                        )
                        loopPads.forEach { slot ->
                            val bit = 1 shl slot.keyIndex
                            val held = (heldKeys and bit) != 0
                            val ledLit = (ledKeys and bit) != 0 || held
                            Box(
                                modifier =
                                    Modifier
                                        .defaultMinSize(minWidth = 42.dp, minHeight = 36.dp)
                                        .clip(ControlShape)
                                        .background(if (held) colors.signalTeal.copy(alpha = 0.25f) else colors.soot0)
                                        .border(
                                            BorderHairline,
                                            if (ledLit) colors.signalTeal else colors.hairline,
                                            ControlShape,
                                        )
                                        .fm1HoldTouch(slot.keyIndex, pulseScope, onKeyPressChange)
                                        .padding(horizontal = 6.dp)
                                        .testTag("$p-loop-${slot.padNumber}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = slot.label,
                                    style = LabelSmall,
                                    color = if (ledLit) colors.signalTeal else colors.textSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        } else if (expanded) {
            Spacer(modifier = Modifier.height(Spacing.xs))
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(keyScrollState),
            ) {
                Box(
                    modifier =
                        Modifier
                            .width(totalWidth)
                            .height(98.dp),
                ) {
                    whiteKeys.forEach { spec ->
                        val bit = 1 shl spec.index
                        val held = (heldKeys and bit) != 0
                        val ledLit = (ledKeys and bit) != 0 || held
                        Box(
                            modifier =
                                Modifier
                                    .offset(x = whiteKeyWidth * spec.whiteSlot, y = 0.dp)
                                    .width(whiteKeyWidth - 2.dp)
                                    .height(98.dp)
                                    .clip(RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp))
                                    .background(if (held) colors.amber.copy(alpha = 0.85f) else KeyWhite)
                                    .border(
                                        BorderHairline,
                                        if (ledLit) colors.amber else colors.soot0,
                                        RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp),
                                    )
                                    .fm1HoldTouch(spec.index, pulseScope, onKeyPressChange)
                                    .padding(bottom = 4.dp)
                                    .testTag("$p-key-${spec.index}"),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 14.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (ledLit) colors.amber else colors.soot3.copy(alpha = 0.25f)),
                            )
                            Text(
                                text = spec.label,
                                style = CaptionSmall,
                                color = colors.soot0,
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }

                    blackKeys.forEach { spec ->
                        val bit = 1 shl spec.index
                        val held = (heldKeys and bit) != 0
                        val ledLit = (ledKeys and bit) != 0 || held
                        val xOffset = whiteKeyWidth * (spec.whiteSlot + 1) - (blackTouchWidth / 2)
                        Box(
                            modifier =
                                Modifier
                                    .offset(x = xOffset, y = 0.dp)
                                    .width(blackTouchWidth)
                                    .height(58.dp)
                                    .fm1HoldTouch(spec.index, pulseScope, onKeyPressChange)
                                    .testTag("$p-key-${spec.index}"),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .width(blackCapWidth)
                                        .height(56.dp)
                                        .clip(RoundedCornerShape(bottomStart = 3.dp, bottomEnd = 3.dp))
                                        .background(if (held) colors.amber else KeyBlack)
                                        .border(
                                            BorderHairline,
                                            if (ledLit) colors.amber else colors.hairline,
                                            RoundedCornerShape(bottomStart = 3.dp, bottomEnd = 3.dp),
                                        ),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 6.dp)
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(if (ledLit) colors.signalTeal else colors.soot3),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Fm1GeneDialog(
    config: Fm1DeviceConfig,
    onDismiss: () -> Unit,
    onConfirm: (genre: Int, seed: Int, energy: Int, form: Int) -> Unit,
) {
    val colors = SootTheme.colors
    val p = config.testTagPrefix
    val genres = remember(config.moduleId) { Fm1NativeBridge.loadGenres(config.moduleId) }
    var selectedGenre by remember { mutableIntStateOf(0) }
    var energy by remember { mutableIntStateOf(60) }
    var selectedForm by remember { mutableIntStateOf(0) }
    var seed by remember { mutableIntStateOf(0) }

    val formOptions = listOf("LOOP", "PARTS", "SONG")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.soot1,
        modifier = Modifier.testTag("$p-gene-dialog"),
        title = {
            Text(
                text = "QUICK GENE",
                style = TitleSmall,
                color = colors.amber,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(text = "GENRE", style = LabelSmall, color = colors.textSecondary)
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    genres.forEachIndexed { idx, name ->
                        val selected = idx == selectedGenre
                        Fm1BridgeActionButton(
                            label = name,
                            active = selected,
                            activeFill = colors.amberSubtle,
                            activeBorder = colors.amber,
                            activeText = colors.amber,
                            testTag = "$p-gene-genre-$idx",
                            onClick = { selectedGenre = idx },
                        )
                    }
                }

                Text(
                    text = "ENERGY: $energy%",
                    style = LabelSmall,
                    color = colors.textSecondary,
                )
                Slider(
                    value = energy.toFloat(),
                    onValueChange = { energy = it.roundToInt().coerceIn(0, 100) },
                    valueRange = 0f..100f,
                    colors =
                        SliderDefaults.colors(
                            thumbColor = colors.amber,
                            activeTrackColor = colors.amber,
                            inactiveTrackColor = colors.soot3,
                        ),
                    modifier = Modifier.testTag("$p-gene-energy"),
                )

                Text(text = "FORM", style = LabelSmall, color = colors.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    formOptions.forEachIndexed { idx, label ->
                        Fm1BridgeActionButton(
                            label = label,
                            active = selectedForm == idx,
                            activeFill = colors.amberSubtle,
                            activeBorder = colors.amber,
                            activeText = colors.amber,
                            testTag = "$p-gene-form-$idx",
                            onClick = { selectedForm = idx },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        text = if (seed == 0) "SEED: AUTO" else "SEED: $seed",
                        style = BodyMedium,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Fm1BridgeActionButton(
                        label = "AUTO",
                        active = seed == 0,
                        activeFill = colors.soot3,
                        activeBorder = colors.amber,
                        activeText = colors.amber,
                        testTag = "$p-gene-seed-auto",
                        onClick = { seed = 0 },
                    )
                    Fm1BridgeActionButton(
                        label = "ROLL",
                        active = seed != 0,
                        activeFill = colors.soot3,
                        activeBorder = colors.signalTeal,
                        activeText = colors.signalTeal,
                        testTag = "$p-gene-seed-roll",
                        onClick = { seed = Random.nextInt(1, 10000) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selectedGenre, seed, energy, selectedForm) },
                modifier = Modifier.testTag("$p-gene-confirm"),
            ) {
                Text("Generate", color = colors.amber, style = LabelSmall)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.textSecondary, style = LabelSmall)
            }
        },
    )
}

@Composable
private fun Fm1ResampleDialog(
    config: Fm1DeviceConfig,
    padLabel: String,
    trackLabel: String,
    arrangeAvailable: Boolean,
    onDismiss: () -> Unit,
    onStartCapture: (bars: Int, destination: Fm1ResampleDestination, autoPlay: Boolean) -> Unit,
) {
    val colors = SootTheme.colors
    val p = config.testTagPrefix
    var selectedBars by remember { mutableIntStateOf(2) }
    var destination by remember { mutableStateOf(Fm1ResampleDestination.ACTIVE_PAD) }
    var autoPlay by remember { mutableStateOf(true) }

    val lengths =
        listOf(
            1 to "1 Bar",
            2 to "2 Bars",
            4 to "4 Bars",
            0 to "Free",
        )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.soot1,
        modifier = Modifier.testTag("$p-resample-dialog"),
        title = {
            Text(
                text = "RESAMPLE ${config.shortName} AUDIO",
                style = TitleSmall,
                color = colors.amber,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(text = "LENGTH", style = LabelSmall, color = colors.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    lengths.forEach { (bars, label) ->
                        Fm1BridgeActionButton(
                            label = label,
                            active = selectedBars == bars,
                            activeFill = colors.amberSubtle,
                            activeBorder = colors.amber,
                            activeText = colors.amber,
                            testTag = "$p-resample-len-$bars",
                            onClick = { selectedBars = bars },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Text(text = "DESTINATION", style = LabelSmall, color = colors.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Fm1BridgeActionButton(
                        label = padLabel,
                        active = destination == Fm1ResampleDestination.ACTIVE_PAD,
                        activeFill = colors.signalTeal.copy(alpha = 0.22f),
                        activeBorder = colors.signalTeal,
                        activeText = colors.signalTeal,
                        testTag = "$p-resample-dest-pad",
                        onClick = { destination = Fm1ResampleDestination.ACTIVE_PAD },
                        modifier = Modifier.weight(1f),
                    )
                    Fm1BridgeActionButton(
                        label = trackLabel,
                        active = destination == Fm1ResampleDestination.ARRANGE,
                        activeFill = colors.signalTeal.copy(alpha = 0.22f),
                        activeBorder = colors.signalTeal,
                        activeText = colors.signalTeal,
                        testTag = "$p-resample-dest-arrange",
                        enabled = arrangeAvailable,
                        onClick = { destination = Fm1ResampleDestination.ARRANGE },
                        modifier = Modifier.weight(1f),
                    )
                }

                Fm1BridgeActionButton(
                    label = if (autoPlay) "AUTO-START PLAY: ON" else "AUTO-START PLAY: OFF",
                    active = autoPlay,
                    activeFill = colors.amberSubtle,
                    activeBorder = colors.amber,
                    activeText = colors.amber,
                    testTag = "$p-resample-autoplay",
                    onClick = { autoPlay = !autoPlay },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onStartCapture(selectedBars, destination, autoPlay) },
                modifier = Modifier.testTag("$p-resample-start"),
            ) {
                Text("Start Capture", color = colors.amber, style = LabelSmall)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.textSecondary, style = LabelSmall)
            }
        },
    )
}
