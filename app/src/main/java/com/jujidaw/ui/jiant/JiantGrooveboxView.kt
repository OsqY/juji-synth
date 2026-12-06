package com.jujidaw.ui.jiant

import android.content.Context
import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.jiant.JiantModuleBackend
import com.jujidaw.audio.jiant.JiantNativeBridge
import com.jujidaw.audio.jiant.JiantTelemetry
import com.jujidaw.model.PPQ
import com.jujidaw.model.TICKS_PER_STEP
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.project.PadSelectionStore
import com.jujidaw.project.PadSessionStore
import com.jujidaw.project.PadSettings
import com.jujidaw.project.ProjectAutosave
import com.jujidaw.project.ProjectPathPolicy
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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Selectable surface modes when a JIANT FM-1 channel is active in Shape. */
enum class JiantSurfaceMode { GROOVEBOX, QUICK_CCS }

/** Resample export destination inside Juji DAW. */
internal enum class JiantResampleDestination { ACTIVE_PAD, ARRANGE }

/** Physical mini-keybed descriptor on the FM-1 panel (`F3..G5`, 27 keys). */
internal data class JiantMiniKeySpec(
    val index: Int,
    val midiNote: Int,
    val label: String,
    val isBlack: Boolean,
    val whiteSlot: Int,
)

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

internal val JIANT_MINI_KEYS: List<JiantMiniKeySpec> =
    buildList(JiantNativeBridge.KEY_COUNT) {
        var whiteIdx = -1
        for (index in 0 until JiantNativeBridge.KEY_COUNT) {
            val midiNote = 53 + index // 53 = F3, 79 = G5
            val semitone = midiNote % 12
            val octave = (midiNote / 12) - 1
            val name = NOTE_NAMES[semitone]
            val isBlack = name.contains('#')
            if (!isBlack) {
                whiteIdx++
            }
            add(
                JiantMiniKeySpec(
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
internal fun computeResampleTargetFrames(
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
internal fun computeResampleDurationTicks(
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

private data class JiantEncoderSpec(
    val role: Int,
    val label: String,
    val testTag: String,
)

private data class JiantButtonSpec(
    val bit: Int,
    val label: String,
    val testTag: String,
)

private val ENCODERS_TOP =
    listOf(
        JiantEncoderSpec(JiantNativeBridge.ENC_SELECT, "SELECT", "jiant-enc-select"),
        JiantEncoderSpec(JiantNativeBridge.ENC_ALGO, "TRK/ALGO", "jiant-enc-algo"),
        JiantEncoderSpec(JiantNativeBridge.ENC_PRESET, "PRESET", "jiant-enc-preset"),
    )

private val ENCODERS_PERF =
    listOf(
        JiantEncoderSpec(JiantNativeBridge.ENC_K1, "K1", "jiant-enc-k1"),
        JiantEncoderSpec(JiantNativeBridge.ENC_K2, "K2", "jiant-enc-k2"),
        JiantEncoderSpec(JiantNativeBridge.ENC_K3, "K3", "jiant-enc-k3"),
        JiantEncoderSpec(JiantNativeBridge.ENC_K4, "K4", "jiant-enc-k4"),
    )

private val ALL_PANEL_BUTTONS =
    listOf(
        JiantButtonSpec(JiantNativeBridge.BTN_HOME, "HOME", "jiant-btn-home"),
        JiantButtonSpec(JiantNativeBridge.BTN_EDIT, "EDIT", "jiant-btn-edit"),
        JiantButtonSpec(JiantNativeBridge.BTN_ENV, "ENV", "jiant-btn-env"),
        JiantButtonSpec(JiantNativeBridge.BTN_LFO, "LFO", "jiant-btn-lfo"),
        JiantButtonSpec(JiantNativeBridge.BTN_FX, "FX", "jiant-btn-fx"),
        JiantButtonSpec(JiantNativeBridge.BTN_SCL, "SCL", "jiant-btn-scl"),
        JiantButtonSpec(JiantNativeBridge.BTN_GLO, "GLO", "jiant-btn-glo"),
        JiantButtonSpec(JiantNativeBridge.BTN_SEQ, "SEQ", "jiant-btn-seq"),
        JiantButtonSpec(JiantNativeBridge.BTN_ARP, "ARP", "jiant-btn-arp"),
        JiantButtonSpec(JiantNativeBridge.BTN_SAVE, "SAVE", "jiant-btn-save"),
        JiantButtonSpec(JiantNativeBridge.BTN_OCTDN, "OCT-", "jiant-btn-octdn"),
        JiantButtonSpec(JiantNativeBridge.BTN_OCTUP, "OCT+", "jiant-btn-octup"),
        JiantButtonSpec(JiantNativeBridge.BTN_REC, "REC", "jiant-btn-rec"),
        JiantButtonSpec(JiantNativeBridge.BTN_PLAY, "PLAY", "jiant-btn-play"),
    )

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
private fun Modifier.jiantHoldTouch(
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
 * Hybrid FM-1 Groovebox Rack view for the JIANT firmware module inside Shape.
 * Hosts the live 240×240 firmware OLED display, 7 rotary encoders, 14 LED panel
 * buttons, 27-key illuminated mini-keybed, plus native DAW Clock Sync, Quick GENE,
 * and one-tap Resample-to-Pad / Arrange export.
 */
@Composable
fun JiantGrooveboxView(
    trackIndex: Int,
    assignedChannel: Int,
    onAssignChannel: (Int) -> Unit,
    onResampleToArrange: ((trackIndex: Int, wavPath: String, durationTicks: Long) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? JujiDawApp }
    val appContext = remember(context) { context.applicationContext }
    val uiScope = rememberCoroutineScope()
    val persistScope = remember(app, uiScope) { app?.applicationScope ?: uiScope }

    val selectedPad by PadSelectionStore.selectedPad.collectAsStateWithLifecycle()
    val safeChannel = assignedChannel.coerceIn(0, JiantModuleBackend.CHANNEL_COUNT - 1)

    val pixelBuf = remember { IntArray(JiantNativeBridge.SCREEN_PIXELS) }
    val oledBitmap = remember {
        Bitmap.createBitmap(
            JiantNativeBridge.SCREEN_WIDTH,
            JiantNativeBridge.SCREEN_HEIGHT,
            Bitmap.Config.ARGB_8888,
        )
    }
    val telemetryScratch = remember { IntArray(6) }

    val frameTickState = remember { mutableLongStateOf(0L) }
    var telemetry by remember { mutableStateOf(JiantTelemetry()) }
    var clockSyncEnabled by remember { mutableStateOf(JiantNativeBridge.isClockSyncEnabled()) }

    val heldButtonsMask = remember { AtomicInteger(0) }
    val heldKeysMask = remember { AtomicInteger(0) }
    var uiHeldButtons by remember { mutableIntStateOf(0) }
    var uiHeldKeys by remember { mutableIntStateOf(0) }
    var keysExpanded by rememberSaveable { mutableStateOf(true) }

    var showGeneDialog by rememberSaveable { mutableStateOf(false) }
    var showResampleDialog by rememberSaveable { mutableStateOf(false) }

    var isResampling by remember { mutableStateOf(false) }
    var resampleProgress by remember { mutableIntStateOf(0) }
    var resampleTarget by remember { mutableIntStateOf(0) }
    var pendingDestination by remember { mutableStateOf<JiantResampleDestination?>(null) }
    var isSavingResample by remember { mutableStateOf(false) }
    var captureBpm by remember { mutableFloatStateOf(120f) }
    var captureSampleRate by remember { mutableIntStateOf(48000) }
    var captureTrackIndex by remember { mutableIntStateOf(trackIndex) }
    var capturePadIndex by remember { mutableIntStateOf(selectedPad) }
    var autoStartedTransport by remember { mutableStateOf(false) }
    var autoStartedJiantPlay by remember { mutableStateOf(false) }

    val latestOnResampleToArrange by rememberUpdatedState(onResampleToArrange)
    val latestSafeChannel by rememberUpdatedState(safeChannel)
    val latestOnAssignChannel by rememberUpdatedState(onAssignChannel)
    val latestTrackIndex by rememberUpdatedState(trackIndex)

    LaunchedEffect(safeChannel) {
        JiantNativeBridge.selectTrack(safeChannel)
    }

    fun resetKeys() {
        heldKeysMask.set(0)
        uiHeldKeys = 0
        JiantNativeBridge.setKeys(0)
    }

    fun resetButtons() {
        heldButtonsMask.set(0)
        uiHeldButtons = 0
        JiantNativeBridge.setButtons(0)
    }

    fun launchFinalizeResample(
        dest: JiantResampleDestination,
        framesFallback: Int,
    ) {
        if (isSavingResample) return
        isSavingResample = true
        pendingDestination = null
        val targetTrackSnapshot = captureTrackIndex
        val targetPadSnapshot = capturePadIndex
        val bpmSnapshot = captureBpm
        val sampleRateSnapshot = captureSampleRate
        val arrangeCallbackSnapshot = latestOnResampleToArrange
        val stopTransportAfter = autoStartedTransport
        val stopJiantAfter = autoStartedJiantPlay
        autoStartedTransport = false
        autoStartedJiantPlay = false

        // Run finalization in app-lifetime scope so leaving Shape mid-save never drops an Arrange clip.
        persistScope.launch(Dispatchers.Main) {
            try {
                if (stopTransportAfter) {
                    app?.transportController?.stop()
                }
                if (stopJiantAfter) {
                    JiantNativeBridge.setPlay(false)
                }
                JiantNativeBridge.stopResample()
                val actualFrames =
                    JiantNativeBridge.resampleProgressFrames().takeIf { it > 0 } ?: framesFallback
                val saved =
                    persistResampledClip(
                        context = appContext,
                        app = app,
                        destination = dest,
                        padIndex = targetPadSnapshot,
                    )
                if (!saved.ok) {
                    Toast.makeText(
                        appContext,
                        saved.errorMessage ?: "Resample capture failed",
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@launch
                }
                when (dest) {
                    JiantResampleDestination.ACTIVE_PAD -> {
                        val padLabel = formatPadLabel(saved.padIndex)
                        Toast.makeText(
                            appContext,
                            "Resampled to $padLabel",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    JiantResampleDestination.ARRANGE -> {
                        val durationTicks =
                            computeResampleDurationTicks(
                                frames = actualFrames,
                                bpm = bpmSnapshot,
                                sampleRate = sampleRateSnapshot,
                            )
                        arrangeCallbackSnapshot?.invoke(
                            targetTrackSnapshot,
                            saved.wavAbsolutePath,
                            durationTicks,
                        )
                    }
                }
            } finally {
                isSavingResample = false
            }
        }
    }

    DisposableEffect(Unit) {
        JiantNativeBridge.setScreenActive(true)
        onDispose {
            resetButtons()
            resetKeys()
            if (JiantNativeBridge.isResampling() || pendingDestination != null) {
                pendingDestination = null
                if (autoStartedTransport) {
                    app?.transportController?.stop()
                    autoStartedTransport = false
                }
                if (autoStartedJiantPlay) {
                    JiantNativeBridge.setPlay(false)
                    autoStartedJiantPlay = false
                }
                if (JiantNativeBridge.isResampling()) {
                    JiantNativeBridge.stopResample()
                }
            }
            JiantNativeBridge.setScreenActive(false)
        }
    }

    LaunchedEffect(Unit) {
        var lastGen = 0L
        var lastObservedSelectedTrack = -1
        var lastObservedProgram = -2
        while (true) {
            val nextGen = JiantNativeBridge.copyScreenArgb(pixelBuf, lastGen)
            if (nextGen != 0L) {
                lastGen = nextGen
                oledBitmap.setPixels(
                    pixelBuf,
                    0,
                    JiantNativeBridge.SCREEN_WIDTH,
                    0,
                    0,
                    JiantNativeBridge.SCREEN_WIDTH,
                    JiantNativeBridge.SCREEN_HEIGHT,
                )
                frameTickState.longValue++
            }
            JiantNativeBridge.pollTelemetry(telemetryScratch)?.let { next ->
                telemetry = next
                if (SynthEngine.isLoaded) {
                    if (lastObservedSelectedTrack != -1 &&
                        next.selectedTrack != lastObservedSelectedTrack &&
                        next.selectedTrack in 0 until JiantModuleBackend.CHANNEL_COUNT
                    ) {
                        if (next.selectedTrack != latestSafeChannel &&
                            !JiantModuleBackend.isChannelOccupied(
                                next.selectedTrack,
                                excludingTrackIndex = latestTrackIndex,
                            )
                        ) {
                            latestOnAssignChannel(next.selectedTrack)
                        }
                    }
                    lastObservedSelectedTrack = next.selectedTrack

                    val liveProg = JiantNativeBridge.channelProgram(latestSafeChannel)
                    if (lastObservedProgram != -2 && liveProg != lastObservedProgram) {
                        TrackInstrumentRegistry.notifyModuleStateChanged()
                    }
                    lastObservedProgram = liveProg
                }
            }
            if (SynthEngine.isLoaded) {
                clockSyncEnabled = JiantNativeBridge.isClockSyncEnabled()
            }
            val active = JiantNativeBridge.isResampling()
            val prog = JiantNativeBridge.resampleProgressFrames()
            val target = JiantNativeBridge.resampleTargetFrames()
            isResampling = active
            resampleProgress = prog
            resampleTarget = target

            val readyToSave = pendingDestination
            if (!active && prog > 0 && readyToSave != null && !isSavingResample) {
                launchFinalizeResample(readyToSave, prog)
            }
            delay(33L)
        }
    }

    val updateButtonMask: (Int, Boolean) -> Unit = remember {
        { bit, down ->
            val bitMask = 1 shl bit
            val next =
                heldButtonsMask.updateAndGet { cur ->
                    if (down) cur or bitMask else cur and bitMask.inv()
                }
            uiHeldButtons = next
            JiantNativeBridge.setButtons(next)
        }
    }

    val updateKeyMask: (Int, Boolean) -> Unit = remember {
        { keyIndex, down ->
            val bitMask = 1 shl keyIndex
            val next =
                heldKeysMask.updateAndGet { cur ->
                    if (down) cur or bitMask else cur and bitMask.inv()
                }
            uiHeldKeys = next
            JiantNativeBridge.setKeys(next)
        }
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0)
                .verticalScroll(rememberScrollState())
                .padding(Spacing.sm)
                .testTag("jiant-groovebox-root"),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        JiantDawBridgeBar(
            trackIndex = trackIndex,
            assignedChannel = safeChannel,
            telemetry = telemetry,
            clockSyncEnabled = clockSyncEnabled,
            isResampling = isResampling,
            isSavingResample = isSavingResample,
            resampleProgress = resampleProgress,
            resampleTarget = resampleTarget,
            onAssignChannel = onAssignChannel,
            onToggleClockSync = {
                val next = !clockSyncEnabled
                if (JiantNativeBridge.setClockSync(next) || !SynthEngine.isLoaded) {
                    clockSyncEnabled = next
                } else {
                    Toast.makeText(context, "JIANT core not booted", Toast.LENGTH_SHORT).show()
                }
            },
            onOpenGene = { showGeneDialog = true },
            onResampleClick = {
                val activeDest = pendingDestination
                if (isResampling && activeDest != null) {
                    launchFinalizeResample(activeDest, resampleProgress)
                } else {
                    showResampleDialog = true
                }
            },
        )

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val wideRack = maxWidth >= 620.dp
            val oledSide = if (maxWidth < 380.dp) 216.dp else 240.dp
            if (wideRack) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.Top,
                ) {
                    JiantOledDisplay(
                        bitmap = oledBitmap,
                        frameTickState = frameTickState,
                        size = oledSide,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        JiantEncoderRack(onTurnEncoder = JiantNativeBridge::turnEncoder)
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    JiantOledDisplay(
                        bitmap = oledBitmap,
                        frameTickState = frameTickState,
                        size = oledSide,
                    )
                    JiantEncoderRack(onTurnEncoder = JiantNativeBridge::turnEncoder)
                }
            }
        }

        JiantPanelButtonGrid(
            ledButtons = telemetry.ledButtons,
            heldButtons = uiHeldButtons,
            playing = telemetry.playing,
            pulseScope = uiScope,
            onPressChange = updateButtonMask,
        )

        JiantMiniKeyboard(
            expanded = keysExpanded,
            onToggleExpanded = {
                if (keysExpanded) {
                    resetKeys()
                }
                keysExpanded = !keysExpanded
            },
            ledKeys = telemetry.ledKeys,
            heldKeys = uiHeldKeys,
            pulseScope = uiScope,
            onKeyPressChange = updateKeyMask,
        )
    }

    if (showGeneDialog) {
        JiantGeneDialog(
            onDismiss = { showGeneDialog = false },
            onConfirm = { genre, seed, energy, form ->
                val ok = JiantNativeBridge.generate(genre, seed, energy, form)
                showGeneDialog = false
                val msg =
                    if (ok || !SynthEngine.isLoaded) {
                        "Generated JIANT pattern"
                    } else {
                        "JIANT core not booted"
                    }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            },
        )
    }

    if (showResampleDialog) {
        JiantResampleDialog(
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
                val computedFrames = computeResampleTargetFrames(bars, bpm, beatsPerBar, sampleRate)
                val nativeTarget =
                    if (computedFrames > 0) computedFrames else sampleRate * 60
                captureBpm = bpm
                captureSampleRate = sampleRate
                captureTrackIndex = trackIndex
                capturePadIndex = selectedPad.coerceIn(0, 31)
                autoStartedTransport = false
                autoStartedJiantPlay = false
                pendingDestination = dest
                val started = JiantNativeBridge.startResample(nativeTarget)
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
                    } else if (!telemetry.playing) {
                        JiantNativeBridge.setPlay(true)
                        autoStartedJiantPlay = true
                    }
                }
            },
        )
    }
}

private data class ResamplePersistResult(
    val ok: Boolean,
    val wavAbsolutePath: String = "",
    val padIndex: Int = 0,
    val errorMessage: String? = null,
)

private suspend fun persistResampledClip(
    context: Context,
    app: JujiDawApp?,
    destination: JiantResampleDestination,
    padIndex: Int,
): ResamplePersistResult =
    withContext(Dispatchers.IO) {
        val projectName = app?.currentProjectName ?: ProjectAutosave.AUTOSAVE_NAME
        if (destination == JiantResampleDestination.ARRANGE && app != null && app.currentProjectName == null) {
            app.currentProjectName = projectName
        }
        val appFilesDir = context.getExternalFilesDir(null) ?: context.filesDir
        val projectsRoot = appFilesDir.resolve("projects").apply { mkdirs() }
        val projectDir =
            ProjectPathPolicy.projectDirectory(projectsRoot, projectName)
                ?: return@withContext ResamplePersistResult(
                    ok = false,
                    errorMessage = "Invalid project directory",
                )
        val samplesDir = projectDir.resolve("samples").apply { mkdirs() }
        val wavFile = File(samplesDir, "jiant_resample_${System.currentTimeMillis()}.wav")

        if (!JiantNativeBridge.finishResampleToWav(wavFile.absolutePath)) {
            return@withContext ResamplePersistResult(
                ok = false,
                errorMessage = "Failed to export JIANT WAV",
            )
        }

        if (destination == JiantResampleDestination.ACTIVE_PAD) {
            val safePad = padIndex.coerceIn(0, 31)
            if (SynthEngine.isLoaded) {
                SynthEngine.releasePad(safePad)
                val loaded = SynthEngine.loadSampleToPad(wavFile.absolutePath, safePad)
                if (!loaded) {
                    return@withContext ResamplePersistResult(
                        ok = false,
                        errorMessage = "Failed to load resampled WAV into pad",
                    )
                }
                SynthEngine.setPadSynthEnabled(safePad, false)
                SynthEngine.setPadParam(safePad, PadParamIds.SYNTH_MODE, 0f)
            }
            PadFeluccaSessionStore.clearPad(safePad)
            PadSelectionStore.notifySynthDisabled(safePad)

            // Store canonical absolute path matching ProjectAutosave.applyPadSettings so
            // PadsViewModel.reconcilePadStore loads cleanly even on deferred ViewModel init.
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
            return@withContext ResamplePersistResult(
                ok = true,
                wavAbsolutePath = wavFile.absolutePath,
                padIndex = safePad,
            )
        }

        ResamplePersistResult(
            ok = true,
            wavAbsolutePath = wavFile.absolutePath,
        )
    }

@Composable
private fun JiantDawBridgeBar(
    trackIndex: Int,
    assignedChannel: Int,
    telemetry: JiantTelemetry,
    clockSyncEnabled: Boolean,
    isResampling: Boolean,
    isSavingResample: Boolean,
    resampleProgress: Int,
    resampleTarget: Int,
    onAssignChannel: (Int) -> Unit,
    onToggleClockSync: () -> Unit,
    onOpenGene: () -> Unit,
    onResampleClick: () -> Unit,
) {
    val colors = SootTheme.colors
    val title =
        if (SynthEngine.isLoaded &&
            telemetry.selectedTrack in 0 until JiantModuleBackend.CHANNEL_COUNT &&
            telemetry.selectedTrack != assignedChannel
        ) {
            "JIANT FM-1 · CH ${assignedChannel + 1} (OLED T${telemetry.selectedTrack + 1})"
        } else {
            "JIANT FM-1 · CH ${assignedChannel + 1}"
        }
    SootSectionCard(
        title = title,
        modifier = Modifier.testTag("jiant-daw-bridge"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                for (ch in 0 until JiantModuleBackend.CHANNEL_COUNT) {
                    val selected = ch == assignedChannel
                    val occupied =
                        JiantModuleBackend.isChannelOccupied(ch, excludingTrackIndex = trackIndex)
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
                                .testTag("jiant-ch-${ch + 1}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (occupied && !selected) "CH${ch + 1}*" else "CH${ch + 1}",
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
            Text(
                text = "${telemetry.bpm} BPM · ${telemetry.voicesSounding}v",
                style = MonoMedium,
                color = colors.textSecondary,
                maxLines = 1,
                modifier = Modifier.testTag("jiant-telemetry"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            JiantBridgeActionButton(
                label = if (clockSyncEnabled) "SYNC ON" else "SYNC",
                active = clockSyncEnabled,
                activeFill = colors.signalTeal.copy(alpha = 0.22f),
                activeBorder = colors.signalTeal,
                activeText = colors.signalTeal,
                testTag = "jiant-clock-sync-toggle",
                onClick = onToggleClockSync,
                modifier = Modifier.weight(1f),
            )
            JiantBridgeActionButton(
                label = "GENE",
                active = false,
                activeFill = colors.amberSubtle,
                activeBorder = colors.amber,
                activeText = colors.amber,
                testTag = "jiant-gene-button",
                onClick = onOpenGene,
                modifier = Modifier.weight(1f),
            )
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
            JiantBridgeActionButton(
                label = resampleLabel,
                active = isResampling,
                activeFill = colors.stateRecord.copy(alpha = 0.24f),
                activeBorder = colors.stateRecord,
                activeText = colors.stateRecord,
                testTag = if (isResampling) "jiant-resample-stop" else "jiant-resample-button",
                enabled = !isSavingResample,
                onClick = onResampleClick,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun JiantBridgeActionButton(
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
private fun JiantOledDisplay(
    bitmap: Bitmap,
    frameTickState: LongState,
    size: Dp,
) {
    val colors = SootTheme.colors
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val hasFrames = frameTickState.longValue > 0L
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.soot0)
                .border(BorderHairline, colors.hairline, RoundedCornerShape(6.dp))
                .padding(4.dp)
                .testTag("jiant-oled-display"),
        contentAlignment = Alignment.Center,
    ) {
        if (hasFrames) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                @Suppress("UNUSED_EXPRESSION")
                frameTickState.longValue
                drawImage(
                    image = imageBitmap,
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
                    text = "JIANT FM-1",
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
private fun JiantEncoderRack(
    onTurnEncoder: (role: Int, steps: Int) -> Boolean,
) {
    val colors = SootTheme.colors
    SootSectionCard(title = "ENCODERS") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            ENCODERS_TOP.forEach { spec ->
                JiantEncoderControl(
                    spec = spec,
                    ringColor = colors.amber,
                    onStep = { steps -> onTurnEncoder(spec.role, steps) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(modifier = Modifier.height(Spacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            ENCODERS_PERF.forEach { spec ->
                JiantEncoderControl(
                    spec = spec,
                    ringColor = colors.signalTeal,
                    onStep = { steps -> onTurnEncoder(spec.role, steps) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun JiantEncoderControl(
    spec: JiantEncoderSpec,
    ringColor: Color,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val density = LocalDensity.current
    val stepPx = with(density) { 14.dp.toPx() }.coerceAtLeast(12f)
    var dialAngleDeg by remember(spec.role) { mutableFloatStateOf(-90f) }

    Column(
        modifier =
            modifier
                .defaultMinSize(minWidth = TouchTargetMin, minHeight = 56.dp)
                .clip(ControlShape)
                .pointerInput(spec.role, stepPx) {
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
                                    dialAngleDeg += delta * 18f
                                    onStep(delta)
                                }
                                break
                            }
                            val dxTotal = abs(change.position.x - down.position.x)
                            val dyTotal = abs(change.position.y - down.position.y)
                            if (dxTotal > slop || dyTotal > slop) {
                                movedPastSlop = true
                            }
                            if (movedPastSlop && dyTotal >= dxTotal) {
                                change.consume()
                                val dy = prevY - change.position.y
                                accumY += dy
                                val steps = (accumY / stepPx).toInt()
                                if (steps != 0) {
                                    accumY -= steps * stepPx
                                    dialAngleDeg += steps * 18f
                                    onStep(steps)
                                }
                            }
                            prevY = change.position.y
                        }
                    }
                }
                .padding(vertical = 4.dp)
                .testTag(spec.testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(modifier = Modifier.size(34.dp)) {
            val radius = size.minDimension / 2f - 2.dp.toPx()
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                color = colors.soot0,
                radius = radius,
                center = center,
            )
            drawCircle(
                color = ringColor.copy(alpha = 0.65f),
                radius = radius,
                center = center,
                style = Stroke(width = 1.5.dp.toPx()),
            )
            val rad = (dialAngleDeg * PI / 180.0).toFloat()
            val end =
                Offset(
                    x = center.x + cos(rad) * (radius - 2.dp.toPx()),
                    y = center.y + sin(rad) * (radius - 2.dp.toPx()),
                )
            drawLine(
                color = ringColor,
                start = center,
                end = end,
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        Text(
            text = spec.label,
            style = CaptionSmall,
            color = colors.textPrimary,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun JiantPanelButtonGrid(
    ledButtons: Int,
    heldButtons: Int,
    playing: Boolean,
    pulseScope: CoroutineScope,
    onPressChange: (bit: Int, down: Boolean) -> Unit,
) {
    SootSectionCard(title = "PANEL") {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            // Ensure every button stays >= 44.dp wide: 7 per row requires >= 332.dp inside card;
            // narrower portrait cards wrap 5 + 5 + 4 (~60.dp+ wide per button at 360.dp root width).
            val perRow = if (maxWidth >= 336.dp) 7 else 5
            val rows = remember(perRow) { ALL_PANEL_BUTTONS.chunked(perRow) }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                rows.forEach { rowSpecs ->
                    JiantPanelButtonRow(
                        specs = rowSpecs,
                        ledButtons = ledButtons,
                        heldButtons = heldButtons,
                        playing = playing,
                        pulseScope = pulseScope,
                        onPressChange = onPressChange,
                    )
                }
            }
        }
    }
}

@Composable
private fun JiantPanelButtonRow(
    specs: List<JiantButtonSpec>,
    ledButtons: Int,
    heldButtons: Int,
    playing: Boolean,
    pulseScope: CoroutineScope,
    onPressChange: (bit: Int, down: Boolean) -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        specs.forEach { spec ->
            val bitMask = 1 shl spec.bit
            val isHeld = (heldButtons and bitMask) != 0
            val isLedLit =
                (ledButtons and bitMask) != 0 ||
                    (spec.bit == JiantNativeBridge.BTN_PLAY && playing)
            val lit = isHeld || isLedLit
            val ledColor =
                when {
                    !lit -> colors.soot3
                    spec.bit == JiantNativeBridge.BTN_PLAY -> colors.statePlay
                    spec.bit == JiantNativeBridge.BTN_REC -> colors.stateRecord
                    else -> colors.amber
                }
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clip(ControlShape)
                        .background(if (isHeld) colors.soot3 else colors.soot2)
                        .border(
                            BorderHairline,
                            if (lit) ledColor else colors.hairline,
                            ControlShape,
                        )
                        .semantics { role = Role.Button }
                        .jiantHoldTouch(spec.bit, pulseScope, onPressChange)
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
                    text = spec.label,
                    style = CaptionSmall,
                    color = if (lit) colors.textPrimary else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun JiantMiniKeyboard(
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    ledKeys: Int,
    heldKeys: Int,
    pulseScope: CoroutineScope,
    onKeyPressChange: (keyIndex: Int, down: Boolean) -> Unit,
) {
    val colors = SootTheme.colors
    val whiteKeys = remember { JIANT_MINI_KEYS.filter { !it.isBlack } }
    val blackKeys = remember { JIANT_MINI_KEYS.filter { it.isBlack } }
    val keyScrollState = rememberScrollState()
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
                .testTag("jiant-mini-keyboard"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                text = "KEYS · F3–G5",
                style = TitleSmall,
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            if (expanded) {
                JiantBridgeActionButton(
                    label = "<",
                    active = false,
                    activeFill = colors.amberSubtle,
                    activeBorder = colors.amber,
                    activeText = colors.amber,
                    testTag = "jiant-keys-scroll-left",
                    onClick = {
                        pulseScope.launch {
                            keyScrollState.animateScrollTo((keyScrollState.value - panStepPx).coerceAtLeast(0))
                        }
                    },
                )
                JiantBridgeActionButton(
                    label = ">",
                    active = false,
                    activeFill = colors.amberSubtle,
                    activeBorder = colors.amber,
                    activeText = colors.amber,
                    testTag = "jiant-keys-scroll-right",
                    onClick = {
                        pulseScope.launch {
                            keyScrollState.animateScrollTo(
                                (keyScrollState.value + panStepPx).coerceAtMost(keyScrollState.maxValue),
                            )
                        }
                    },
                )
            }
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clip(ControlShape)
                        .background(colors.soot2)
                        .border(BorderHairline, colors.hairline, ControlShape)
                        .clickable(role = Role.Button, onClick = onToggleExpanded)
                        .padding(horizontal = Spacing.sm)
                        .testTag("jiant-keys-toggle"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (expanded) "HIDE" else "SHOW",
                    style = LabelSmall,
                    color = colors.textPrimary,
                )
            }
        }

        if (expanded) {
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
                                    .jiantHoldTouch(spec.index, pulseScope, onKeyPressChange)
                                    .padding(bottom = 4.dp)
                                    .testTag("jiant-key-${spec.index}"),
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
                                    .jiantHoldTouch(spec.index, pulseScope, onKeyPressChange)
                                    .testTag("jiant-key-${spec.index}"),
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
private fun JiantGeneDialog(
    onDismiss: () -> Unit,
    onConfirm: (genre: Int, seed: Int, energy: Int, form: Int) -> Unit,
) {
    val colors = SootTheme.colors
    val genres = remember { JiantNativeBridge.loadGenres() }
    var selectedGenre by remember { mutableIntStateOf(0) }
    var energy by remember { mutableIntStateOf(60) }
    var selectedForm by remember { mutableIntStateOf(0) }
    var seed by remember { mutableIntStateOf(0) }

    val formOptions = listOf("LOOP", "PARTS", "SONG")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.soot1,
        modifier = Modifier.testTag("jiant-gene-dialog"),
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
                        JiantBridgeActionButton(
                            label = name,
                            active = selected,
                            activeFill = colors.amberSubtle,
                            activeBorder = colors.amber,
                            activeText = colors.amber,
                            testTag = "jiant-gene-genre-$idx",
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
                    modifier = Modifier.testTag("jiant-gene-energy"),
                )

                Text(text = "FORM", style = LabelSmall, color = colors.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    formOptions.forEachIndexed { idx, label ->
                        JiantBridgeActionButton(
                            label = label,
                            active = selectedForm == idx,
                            activeFill = colors.amberSubtle,
                            activeBorder = colors.amber,
                            activeText = colors.amber,
                            testTag = "jiant-gene-form-$idx",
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
                    JiantBridgeActionButton(
                        label = "AUTO",
                        active = seed == 0,
                        activeFill = colors.soot3,
                        activeBorder = colors.amber,
                        activeText = colors.amber,
                        testTag = "jiant-gene-seed-auto",
                        onClick = { seed = 0 },
                    )
                    JiantBridgeActionButton(
                        label = "ROLL",
                        active = seed != 0,
                        activeFill = colors.soot3,
                        activeBorder = colors.signalTeal,
                        activeText = colors.signalTeal,
                        testTag = "jiant-gene-seed-roll",
                        onClick = { seed = Random.nextInt(1, 10000) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selectedGenre, seed, energy, selectedForm) },
                modifier = Modifier.testTag("jiant-gene-confirm"),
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
private fun JiantResampleDialog(
    padLabel: String,
    trackLabel: String,
    arrangeAvailable: Boolean,
    onDismiss: () -> Unit,
    onStartCapture: (bars: Int, destination: JiantResampleDestination, autoPlay: Boolean) -> Unit,
) {
    val colors = SootTheme.colors
    var selectedBars by remember { mutableIntStateOf(2) }
    var destination by remember { mutableStateOf(JiantResampleDestination.ACTIVE_PAD) }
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
        modifier = Modifier.testTag("jiant-resample-dialog"),
        title = {
            Text(
                text = "RESAMPLE JIANT AUDIO",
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
                        JiantBridgeActionButton(
                            label = label,
                            active = selectedBars == bars,
                            activeFill = colors.amberSubtle,
                            activeBorder = colors.amber,
                            activeText = colors.amber,
                            testTag = "jiant-resample-len-$bars",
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
                    JiantBridgeActionButton(
                        label = padLabel,
                        active = destination == JiantResampleDestination.ACTIVE_PAD,
                        activeFill = colors.signalTeal.copy(alpha = 0.22f),
                        activeBorder = colors.signalTeal,
                        activeText = colors.signalTeal,
                        testTag = "jiant-resample-dest-pad",
                        onClick = { destination = JiantResampleDestination.ACTIVE_PAD },
                        modifier = Modifier.weight(1f),
                    )
                    JiantBridgeActionButton(
                        label = trackLabel,
                        active = destination == JiantResampleDestination.ARRANGE,
                        activeFill = colors.signalTeal.copy(alpha = 0.22f),
                        activeBorder = colors.signalTeal,
                        activeText = colors.signalTeal,
                        testTag = "jiant-resample-dest-arrange",
                        enabled = arrangeAvailable,
                        onClick = { destination = JiantResampleDestination.ARRANGE },
                        modifier = Modifier.weight(1f),
                    )
                }

                JiantBridgeActionButton(
                    label = if (autoPlay) "AUTO-START PLAY: ON" else "AUTO-START PLAY: OFF",
                    active = autoPlay,
                    activeFill = colors.amberSubtle,
                    activeBorder = colors.amber,
                    activeText = colors.amber,
                    testTag = "jiant-resample-autoplay",
                    onClick = { autoPlay = !autoPlay },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onStartCapture(selectedBars, destination, autoPlay) },
                modifier = Modifier.testTag("jiant-resample-start"),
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
