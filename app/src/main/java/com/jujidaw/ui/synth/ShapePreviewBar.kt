package com.jujidaw.ui.synth

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Piano
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val SHAPE_PREVIEW_SINGLE_NOTE = 60 // C4
internal val SHAPE_PREVIEW_CHORD_NOTES = listOf(60, 63, 67) // C minor triad

private val PreviewControlShape = RoundedCornerShape(RadiusSm)

private val WHITE_KEY_SEMITONES = intArrayOf(0, 2, 4, 5, 7, 9, 11, 12)
private val BLACK_KEY_SPECS =
    listOf(
        0 to 1, // C#
        1 to 3, // D#
        3 to 6, // F#
        4 to 8, // G#
        5 to 10, // A#
    )

internal fun clampPreviewBaseOctave(octave: Int): Int = octave.coerceIn(2, 5)

/**
 * Pure session state tracker for Shape quick preview and the collapsible 1-octave mini-keyboard,
 * ensuring held / latched notes always have paired note-off cleanup on release or dispose.
 */
internal class ShapePreviewSession(
    private val onNoteOn: (note: Int, velocity: Int) -> Unit,
    private val onNoteOff: (note: Int) -> Unit,
) {
    private val _heldCounts = linkedMapOf<Int, Int>()
    val heldNotes: Set<Int> get() = _heldCounts.keys.toSet()

    var holdEnabled: Boolean = false
        private set

    fun setHoldEnabled(enabled: Boolean) {
        if (holdEnabled == enabled) return
        holdEnabled = enabled
        if (!enabled) {
            releaseAll()
        }
    }

    fun pressNote(
        note: Int,
        velocity: Int = 100,
    ) {
        val clamped = note.coerceIn(0, 127)
        val prevCount = _heldCounts[clamped] ?: 0
        if (holdEnabled && prevCount > 0) {
            onNoteOff(clamped)
            _heldCounts[clamped] = 1
            onNoteOn(clamped, velocity.coerceIn(1, 127))
            return
        }
        val count = prevCount + 1
        _heldCounts[clamped] = count
        if (count == 1) {
            onNoteOn(clamped, velocity.coerceIn(1, 127))
        }
    }

    fun releaseNote(note: Int) {
        val clamped = note.coerceIn(0, 127)
        val count = _heldCounts[clamped] ?: return
        if (holdEnabled) return
        if (count > 1) {
            _heldCounts[clamped] = count - 1
            return
        }
        _heldCounts.remove(clamped)
        onNoteOff(clamped)
    }

    fun pressChord(
        notes: List<Int>,
        velocity: Int = 100,
    ) {
        notes.forEach { pressNote(it, velocity) }
    }

    fun releaseChord(notes: List<Int>) {
        if (holdEnabled) return
        notes.forEach { releaseNote(it) }
    }

    fun releaseAll() {
        val toRelease = _heldCounts.keys.toList()
        _heldCounts.clear()
        toRelease.forEach { onNoteOff(it) }
    }
}

/**
 * Compact toolbar audition controls mounted in Shape beside the instrument switcher:
 * - Quick Preview (`shape-preview-button`): tap plays a 350ms C4 preview; hold sustains a C-minor triad.
 * - Mini Keys toggle (`shape-mini-keys-toggle`): expands/collapses the bottom 1-octave mini-keyboard.
 */
@Composable
internal fun ShapePreviewToolbarControls(
    miniKeysExpanded: Boolean,
    onToggleMiniKeys: () -> Unit,
    onNoteOn: (Int, Int) -> Unit,
    onNoteOff: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val scope = rememberCoroutineScope()
    val latestOnNoteOn by rememberUpdatedState(onNoteOn)
    val latestOnNoteOff by rememberUpdatedState(onNoteOff)
    var isHoldingChord by remember { mutableStateOf(false) }
    var quickTapJob by remember { mutableStateOf<Job?>(null) }
    var quickTapGeneration by remember { mutableLongStateOf(0L) }
    var quickTapNoteActive by remember { mutableStateOf(false) }

    fun stopQuickTapSynchronously() {
        quickTapGeneration++
        quickTapJob?.cancel()
        quickTapJob = null
        if (quickTapNoteActive) {
            quickTapNoteActive = false
            latestOnNoteOff(SHAPE_PREVIEW_SINGLE_NOTE)
        }
    }

    fun triggerQuickTap() {
        stopQuickTapSynchronously()
        val generation = ++quickTapGeneration
        quickTapNoteActive = true
        latestOnNoteOn(SHAPE_PREVIEW_SINGLE_NOTE, 100)
        quickTapJob =
            scope.launch {
                delay(350L)
                if (quickTapGeneration == generation && quickTapNoteActive) {
                    quickTapNoteActive = false
                    latestOnNoteOff(SHAPE_PREVIEW_SINGLE_NOTE)
                }
            }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopQuickTapSynchronously()
            if (isHoldingChord) {
                isHoldingChord = false
                SHAPE_PREVIEW_CHORD_NOTES.forEach { latestOnNoteOff(it) }
            }
        }
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                    .clip(PreviewControlShape)
                    .background(if (isHoldingChord) colors.amberSubtle else colors.soot0)
                    .border(
                        BorderHairline,
                        if (isHoldingChord) colors.amber else colors.hairline,
                        PreviewControlShape,
                    )
                    .semantics {
                        role = Role.Button
                        contentDescription = "Preview sound (tap C4, hold Cm triad)"
                        onClick(label = "Preview C4") {
                            triggerQuickTap()
                            true
                        }
                    }
                    .pointerInputPreview(
                        scope = scope,
                        onDownChordHoldStart = {
                            stopQuickTapSynchronously()
                            isHoldingChord = true
                            SHAPE_PREVIEW_CHORD_NOTES.forEach { latestOnNoteOn(it, 96) }
                        },
                        onQuickTap = ::triggerQuickTap,
                        onChordHoldEnd = {
                            if (isHoldingChord) {
                                isHoldingChord = false
                                SHAPE_PREVIEW_CHORD_NOTES.forEach { latestOnNoteOff(it) }
                            }
                        },
                    )
                    .padding(horizontal = Spacing.xs)
                    .testTag("shape-preview-button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.PlayArrow,
                contentDescription = null,
                tint = if (isHoldingChord) colors.amber else colors.textPrimary,
                modifier = Modifier.size(18.dp),
            )
        }

        val miniKeysTooltip = if (miniKeysExpanded) "Hide mini keyboard" else "Show mini keyboard"
        SootTooltipBox(tooltipText = miniKeysTooltip) {
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clip(PreviewControlShape)
                        .background(if (miniKeysExpanded) colors.amberSubtle else colors.soot0)
                        .border(
                            BorderHairline,
                            if (miniKeysExpanded) colors.amber else colors.hairline,
                            PreviewControlShape,
                        )
                        .clickable(role = Role.Button, onClick = onToggleMiniKeys)
                        .semantics {
                            contentDescription = miniKeysTooltip
                            stateDescription = if (miniKeysExpanded) "Expanded" else "Collapsed"
                            selected = miniKeysExpanded
                        }
                        .padding(horizontal = Spacing.xs)
                        .testTag("shape-mini-keys-toggle"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Piano,
                    contentDescription = null,
                    tint = if (miniKeysExpanded) colors.amber else colors.textPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun Modifier.pointerInputPreview(
    scope: kotlinx.coroutines.CoroutineScope,
    onDownChordHoldStart: () -> Unit,
    onQuickTap: () -> Unit,
    onChordHoldEnd: () -> Unit,
): Modifier =
    pointerInput(Unit) {
        val holdThresholdMs = 220L
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            var stillPressed = true
            var holdStarted = false
            var endedCleanly = false
            val holdTimerJob =
                scope.launch {
                    delay(holdThresholdMs)
                    if (stillPressed) {
                        holdStarted = true
                        onDownChordHoldStart()
                    }
                }
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        change?.consume()
                        endedCleanly = true
                        break
                    }
                    change.consume()
                }
            } finally {
                stillPressed = false
                holdTimerJob.cancel()
                if (holdStarted) {
                    onChordHoldEnd()
                } else if (endedCleanly) {
                    onQuickTap()
                }
            }
        }
    }

/**
 * Collapsible 1-octave Soot mini-keyboard (`C..C`) with octave shift (`C2..C5`) and `Hold` latch,
 * allowing real-time sound audition while tweaking Juji Synth or Felucca controls.
 */
@Composable
internal fun ShapeMiniKeyboardStrip(
    onNoteOn: (Int, Int) -> Unit,
    onNoteOff: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    resetKey: Any = Unit,
) {
    val colors = SootTheme.colors
    var baseOctave by rememberSaveable { mutableIntStateOf(3) }
    var holdEnabled by rememberSaveable { mutableStateOf(false) }
    var activeKeys by remember { mutableStateOf<Set<Int>>(emptySet()) }

    val latestOnNoteOn by rememberUpdatedState(onNoteOn)
    val latestOnNoteOff by rememberUpdatedState(onNoteOff)
    val session =
        remember {
            ShapePreviewSession(
                onNoteOn = { note, vel -> latestOnNoteOn(note, vel) },
                onNoteOff = { note -> latestOnNoteOff(note) },
            )
        }

    LaunchedEffect(holdEnabled) {
        session.setHoldEnabled(holdEnabled)
        activeKeys = session.heldNotes
    }

    LaunchedEffect(resetKey) {
        session.releaseAll()
        activeKeys = emptySet()
    }

    DisposableEffect(Unit) {
        onDispose {
            session.releaseAll()
            activeKeys = emptySet()
        }
    }

    val rootMidiNote = (clampPreviewBaseOctave(baseOctave) + 1) * 12

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(colors.soot1)
                .border(BorderHairline, colors.hairline)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                .testTag("shape-mini-keyboard"),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniKeyActionChip(
                onClick = {
                    session.releaseAll()
                    activeKeys = emptySet()
                    baseOctave = clampPreviewBaseOctave(baseOctave - 1)
                },
                description = "Octave down",
                tag = "shape-mini-oct-down",
            ) {
                Icon(Icons.Outlined.ChevronLeft, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
            }
            Text(
                text = "C${clampPreviewBaseOctave(baseOctave)}",
                style = MonoMedium,
                color = colors.amber,
                modifier = Modifier.padding(horizontal = Spacing.xs),
            )
            MiniKeyActionChip(
                onClick = {
                    session.releaseAll()
                    activeKeys = emptySet()
                    baseOctave = clampPreviewBaseOctave(baseOctave + 1)
                },
                description = "Octave up",
                tag = "shape-mini-oct-up",
            ) {
                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
            }

            Spacer(Modifier.weight(1f))

            MiniKeyActionChip(
                active = holdEnabled,
                onClick = {
                    val next = !holdEnabled
                    holdEnabled = next
                    session.setHoldEnabled(next)
                    activeKeys = session.heldNotes
                },
                description = "Hold audition notes",
                tag = "shape-mini-hold",
                modifier = Modifier.widthIn(min = 56.dp),
            ) {
                Text(
                    text = if (holdEnabled) "HOLD ON" else "HOLD",
                    style = LabelSmall,
                    color = if (holdEnabled) colors.amber else colors.textPrimary,
                )
            }

            MiniKeyActionChip(
                onClick = {
                    session.releaseAll()
                    activeKeys = emptySet()
                    onClose()
                },
                description = "Close mini keyboard",
                tag = "shape-mini-close",
            ) {
                Icon(Icons.Outlined.Close, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
            }
        }

        val whiteKeyBg = colors.soot2
        val whiteKeyActiveBg = colors.amberSubtle
        val blackKeyBg = colors.soot0
        val blackKeyActiveBg = colors.amber
        val keyBorder = colors.hairline

        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(80.dp)
                    .clip(PreviewControlShape)
                    .border(BorderHairline, colors.hairline, PreviewControlShape)
                    .pointerInput(rootMidiNote) {
                        val pointerNotes = mutableMapOf<PointerId, Int>()
                        try {
                            awaitEachGesture {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val seenPointers = mutableSetOf<PointerId>()
                                    event.changes.forEach { change ->
                                        seenPointers += change.id
                                        if (change.pressed) {
                                            val note =
                                                hitTestMiniPianoKey(
                                                    x = change.position.x,
                                                    y = change.position.y,
                                                    width = size.width.toFloat(),
                                                    height = size.height.toFloat(),
                                                    baseNote = rootMidiNote,
                                                )
                                            val previous = pointerNotes[change.id]
                                            if (note != previous) {
                                                if (previous != null) {
                                                    session.releaseNote(previous)
                                                }
                                                if (note != null) {
                                                    session.pressNote(note, velocity = 104)
                                                    pointerNotes[change.id] = note
                                                } else {
                                                    pointerNotes.remove(change.id)
                                                }
                                                activeKeys = session.heldNotes
                                            }
                                            change.consume()
                                        } else {
                                            pointerNotes.remove(change.id)?.let { oldNote ->
                                                session.releaseNote(oldNote)
                                                activeKeys = session.heldNotes
                                            }
                                            change.consume()
                                        }
                                    }
                                    val missing = pointerNotes.keys.filter { it !in seenPointers }
                                    missing.forEach { id ->
                                        pointerNotes.remove(id)?.let { oldNote ->
                                            session.releaseNote(oldNote)
                                        }
                                    }
                                    if (missing.isNotEmpty()) {
                                        activeKeys = session.heldNotes
                                    }
                                    if (event.changes.none { it.pressed }) {
                                        break
                                    }
                                }
                            }
                        } finally {
                            pointerNotes.values.toList().forEach { note ->
                                session.releaseNote(note)
                            }
                            pointerNotes.clear()
                            activeKeys = session.heldNotes
                        }
                    },
        ) {
            val whiteW = size.width / WHITE_KEY_SEMITONES.size
            val gap = 1.5.dp.toPx()
            WHITE_KEY_SEMITONES.forEachIndexed { idx, semi ->
                val note = rootMidiNote + semi
                val isDown = note in activeKeys
                val left = idx * whiteW + gap * 0.5f
                val keyW = (whiteW - gap).coerceAtLeast(1f)
                drawRoundRect(
                    color = if (isDown) whiteKeyActiveBg else whiteKeyBg,
                    topLeft = Offset(left, 0f),
                    size = Size(keyW, size.height),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                )
                drawRect(
                    color = keyBorder,
                    topLeft = Offset(left, 0f),
                    size = Size(keyW, size.height),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                )
            }

            val blackW = whiteW * 0.62f
            val blackH = size.height * 0.58f
            BLACK_KEY_SPECS.forEach { (afterWhiteIdx, semi) ->
                val note = rootMidiNote + semi
                val isDown = note in activeKeys
                val left = (afterWhiteIdx + 1) * whiteW - blackW * 0.5f
                drawRoundRect(
                    color = if (isDown) blackKeyActiveBg else blackKeyBg,
                    topLeft = Offset(left, 0f),
                    size = Size(blackW, blackH),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                )
            }
        }
    }
}

private fun hitTestMiniPianoKey(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    baseNote: Int,
): Int? {
    if (width <= 0f || height <= 0f || x < 0f || x > width || y < 0f || y > height) return null
    val whiteW = width / WHITE_KEY_SEMITONES.size
    val blackW = whiteW * 0.62f
    val blackH = height * 0.58f
    if (y <= blackH) {
        BLACK_KEY_SPECS.forEach { (afterWhiteIdx, semi) ->
            val left = (afterWhiteIdx + 1) * whiteW - blackW * 0.5f
            if (x >= left && x <= left + blackW) {
                return (baseNote + semi).coerceIn(0, 127)
            }
        }
    }
    val whiteIdx = (x / whiteW).toInt().coerceIn(0, WHITE_KEY_SEMITONES.lastIndex)
    return (baseNote + WHITE_KEY_SEMITONES[whiteIdx]).coerceIn(0, 127)
}

@Composable
private fun MiniKeyActionChip(
    onClick: () -> Unit,
    description: String,
    tag: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = SootTheme.colors
    SootTooltipBox(tooltipText = description) {
        Box(
            modifier =
                modifier
                    .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                    .clip(PreviewControlShape)
                    .background(if (active) colors.amberSubtle else colors.soot0)
                    .border(BorderHairline, if (active) colors.amber else colors.hairline, PreviewControlShape)
                    .clickable(role = Role.Button, onClick = onClick)
                    .semantics {
                        contentDescription = description
                        selected = active
                    }
                    .padding(horizontal = Spacing.sm)
                    .testTag(tag),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}
