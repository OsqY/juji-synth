package com.jujidaw.ui.timeline

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jujidaw.audio.SynthEngine
import com.jujidaw.model.AudioClip
import com.jujidaw.model.Clip
import com.jujidaw.model.NoteClip
import com.jujidaw.model.PPQ
import com.jujidaw.model.Pattern
import com.jujidaw.model.PatternClip
import com.jujidaw.model.PadClip
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.ui.components.formatTrackInstrumentTag
import com.jujidaw.model.TICKS_PER_STEP
import com.jujidaw.project.PadSelectionStore
import com.jujidaw.project.PatternSelectionStore
import com.jujidaw.ui.theme.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal fun computeDraggedAutomationValue(
    currentValue: Float,
    laneHeightPx: Float,
    dragDeltaY: Float,
): Float {
    if (!laneHeightPx.isFinite() || laneHeightPx <= 0f) return currentValue.coerceIn(0f, 1f)
    val startYPx = (1f - currentValue.coerceIn(0f, 1f)) * laneHeightPx
    val newYPx = (startYPx + dragDeltaY).coerceIn(0f, laneHeightPx)
    return (1f - (newYPx / laneHeightPx)).coerceIn(0f, 1f)
}

internal val TimelineScrollPxSemanticsKey = SemanticsPropertyKey<Float>("TimelineScrollPx")


/**
 * Arrangement Timeline screen.
 *
 * Displays 16 track lanes with pattern/audio clips, a transport strip,
 * horizontal zoom/scroll, snap-to-grid editing, and an automation lane.
 *
 * TODO(integrator):
 *  - Wire track mute/solo/arm to C++ mixer when JNI API is added.
 *  - Replace audio-clip waveform placeholder with real decoded PCM overview.
 *  - Add a dedicated delete gesture for automation points (currently uses
 *    "DEL LAST" button in lane header).
 *  - Provide a shared [TransportController] instance if navigation switches
 *    between screens.
 */
@Composable
fun TimelineScreen(
    modifier: Modifier = Modifier,
    viewModel: TimelineViewModel = viewModel { TimelineViewModel() },
    showTransportControls: Boolean = true,
    isFullscreen: Boolean = false,
    suppressBackHandling: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null,
    onPadPreviewStart: (Int) -> Unit = { SynthEngine.triggerPad(it, 100) },
    onPadPreviewEnd: (Int) -> Unit = SynthEngine::releasePad,
) {
    val colors = SootTheme.colors
    val transport = viewModel.transportState.collectAsState().value
    val arrangement = viewModel.arrangement.collectAsState().value
    val patterns = viewModel.patterns.collectAsState().value
    val persistedZoom = viewModel.zoom.collectAsState().value
    val snap = viewModel.snap.collectAsState().value
    val selectedTrack = viewModel.selectedTrack.collectAsState().value
    val selectedParam = viewModel.selectedAutomationParam.collectAsState().value
    val automationPoints = viewModel.automationPoints.collectAsState().value
    val trackStates = viewModel.trackStates.collectAsState().value
    val selectedPatternId = PatternSelectionStore.selectedPattern.collectAsState().value
    val selectedPad = PadSelectionStore.selectedPad.collectAsState().value
    val tool = viewModel.tool.collectAsState().value
    val selectedClipIds = viewModel.selectedClipIds.collectAsState().value
    val deletedClipCount = viewModel.deletedClips.collectAsState().value.size
    val followPlayhead = viewModel.followPlayhead.collectAsState().value
    val toastMessage = viewModel.toastMessage.collectAsState().value
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val trackSources by TrackInstrumentRegistry.trackSources.collectAsStateWithLifecycle()
    val registeredModules by TrackInstrumentRegistry.registeredModulesFlow.collectAsStateWithLifecycle()
    val trackInstrumentTags =
        remember(trackSources, registeredModules, arrangement.clips) {
            List(16) { trackIdx ->
                val source = trackSources[trackIdx] ?: TrackInstrumentRegistry.sourceForTrack(trackIdx)
                val descriptor =
                    (source as? TrackSoundSource.FirmwareModule)?.let { fw ->
                        TrackInstrumentRegistry.moduleBackend(fw.moduleId)?.descriptor()
                    }
                val moduleShort = descriptor?.shortName
                val includeChannel = (descriptor?.channelCount ?: 1) > 1
                val hasPadClips =
                    arrangement.clips.any { it.trackIndex == trackIdx && (it is PadClip || it is PatternClip) }
                formatTrackInstrumentTag(source, moduleShort, hasPadClips, includeChannel = includeChannel)
            }
        }

    LaunchedEffect(toastMessage) {
        toastMessage?.let { msg ->
            android.widget.Toast.makeText(appContext, msg, android.widget.Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    var showControls by rememberSaveable { mutableStateOf(false) }
    var showAutomation by rememberSaveable { mutableStateOf(false) }
    var showSourceDrawer by rememberSaveable { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(persistedZoom) }
    var pinchActive by remember { mutableStateOf(false) }
    var loopPreviewStartTick by remember { mutableStateOf<Long?>(null) }
    var loopPreviewEndTick by remember { mutableStateOf<Long?>(null) }
    val displayLoopStartTick = loopPreviewStartTick ?: arrangement.loopStartTick
    val displayLoopEndTick = loopPreviewEndTick ?: arrangement.loopEndTick
    val focusRequester = remember { FocusRequester() }

    BackHandler(enabled = showSourceDrawer && !suppressBackHandling) {
        showSourceDrawer = false
    }

    LaunchedEffect(persistedZoom) {
        if (!pinchActive) zoom = persistedZoom
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    // Timeline mode disables the internal step sequencer
    DisposableEffect(Unit) {
        SynthEngine.setSequencerEnabled(false)
        onDispose { SynthEngine.setSequencerEnabled(true) }
    }

    val density = LocalDensity.current
    val baseBarWidthPx = with(density) { 96.dp.toPx() }
    val totalBars = 200
    val totalDurationTicks = (totalBars * PPQ * 4).toLong()
    val trackHeightPx = with(density) { 56.dp.toPx() }
    val headerWidth = 76.dp
    val rulerHeight = 24.dp
    val scrubHeight = 16.dp
    val rulerPx = with(density) { rulerHeight.toPx() }
    val scrubPx = with(density) { scrubHeight.toPx() }
    val timelineContentHeight = rulerHeight + scrubHeight + 56.dp * 16

    var scrollX by remember { mutableFloatStateOf(0f) }
    var measuredViewportWidthPx by remember { mutableFloatStateOf(0f) }
    val viewportWidthPx = measuredViewportWidthPx.coerceAtLeast(1f)
    val timelineTransform = remember(viewportWidthPx, scrollX, zoom, density.density) {
        TimelineTransform(
            viewportWidthPx = viewportWidthPx,
            horizontalScrollPx = scrollX,
            pixelsPerBeat = baseBarWidthPx / 4f,
            zoom = zoom,
            density = density.density,
        )
    }
    val barWidthPx = timelineTransform.barWidthPx
    val maxScrollX = timelineTransform.maxScroll(totalDurationTicks)
    val currentZoom by rememberUpdatedState(zoom)
    val currentScrollX by rememberUpdatedState(scrollX)
    val currentMaxScrollX by rememberUpdatedState(maxScrollX)
    val currentTimelineTransform by rememberUpdatedState(timelineTransform)
    val currentSnap by rememberUpdatedState(snap)
    val currentClips by rememberUpdatedState(arrangement.clips)

    val setZoomAtAnchor: (Float, Float) -> Unit = { requestedZoom, anchorViewportX ->
        val nextZoom = sanitizeTimelineZoom(requestedZoom, fallback = zoom)
        scrollX = timelineTransform
            .zoomAroundAnchor(anchorViewportX, zoom, nextZoom, totalDurationTicks)
            .horizontalScrollPx
        zoom = nextZoom
        viewModel.setZoom(nextZoom)
        viewModel.disableFollowPlayhead()
    }

    val playheadContentPx = timelineTransform.tickToContentPx(transport.position.toTicks())
    val playheadPx = timelineTransform.tickToViewportPx(transport.position.toTicks())
    LaunchedEffect(playheadPx, transport.playing, followPlayhead) {
        if (transport.playing && followPlayhead) {
            val target = (playheadContentPx - viewportWidthPx * 0.3f).coerceIn(0f, maxScrollX)
            scrollX = target
        }
    }

    LaunchedEffect(zoom, viewportWidthPx) {
        scrollX = scrollX.coerceIn(0f, maxScrollX)
    }

    var draggedClipId by remember { mutableStateOf<String?>(null) }
    var draggedClipIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var draggedClipOffset by remember { mutableStateOf(Offset.Zero) }
    var draggedPointerViewportX by remember { mutableFloatStateOf(Float.NaN) }
    var resizePreview by remember { mutableStateOf<ClipResizePreview?>(null) }
    var pendingDeleteClipIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val gestureStateHolder = remember { mutableStateOf<TimelineGestureState>(TimelineGestureState.Idle) }
    val autoScrollScope = rememberCoroutineScope()
    val autoScrollJob = remember { mutableStateOf<Job?>(null) }
    val currentDraggedClipId by rememberUpdatedState(draggedClipId)
    fun stopAutoScroll() {
        autoScrollJob.value?.cancel()
        autoScrollJob.value = null
    }
    fun transitionGesture(event: TimelineGestureEvent): TimelineGestureState {
        if (event == TimelineGestureEvent.Finish || event == TimelineGestureEvent.Cancel) {
            stopAutoScroll()
        }
        val nextState = reduceTimelineGestureState(gestureStateHolder.value, event)
        gestureStateHolder.value = nextState
        return nextState
    }
    DisposableEffect(Unit) {
        onDispose { stopAutoScroll() }
    }
    LaunchedEffect(tool) {
        if (draggedClipId != null) {
            transitionGesture(TimelineGestureEvent.Cancel)
            draggedClipId = null
            draggedClipIds = emptySet()
            draggedClipOffset = Offset.Zero
            draggedPointerViewportX = Float.NaN
        }
    }
    val autoScrollEdgeWidthPx = with(density) { 64.dp.toPx() }
    val autoScrollMaxVelocityPxPerSecond = with(density) { 720.dp.toPx() }
    fun startAutoScroll() {
        stopAutoScroll()
        autoScrollJob.value = autoScrollScope.launch {
            var previousFrameNanos = 0L
            while (isActive && draggedClipId != null && gestureStateHolder.value.ownsMove(draggedClipIds)) {
                val frameNanos = withFrameNanos { it }
                if (previousFrameNanos == 0L) {
                    previousFrameNanos = frameNanos
                    continue
                }
                val elapsedSeconds =
                    ((frameNanos - previousFrameNanos).coerceAtLeast(0L) / 1_000_000_000f).coerceAtMost(0.1f)
                previousFrameNanos = frameNanos
                val velocity = timelineEdgeAutoScrollVelocity(
                    pointerViewportX = draggedPointerViewportX,
                    viewportWidthPx = viewportWidthPx,
                    edgeWidthPx = autoScrollEdgeWidthPx,
                    maxVelocityPxPerSecond = autoScrollMaxVelocityPxPerSecond,
                )
                if (velocity == 0f) break
                val appliedDelta = timelineAutoScrollDelta(
                    currentScrollPx = scrollX,
                    velocityPxPerSecond = velocity,
                    elapsedSeconds = elapsedSeconds,
                    maxScrollPx = maxScrollX,
                )
                if (appliedDelta == 0f) break
                scrollX = (scrollX + appliedDelta).coerceIn(0f, maxScrollX)
                draggedClipOffset = draggedClipOffset.copy(x = draggedClipOffset.x + appliedDelta)
            }
        }
    }
    fun ensureAutoScrollForPointer() {
        val velocity = timelineEdgeAutoScrollVelocity(
            pointerViewportX = draggedPointerViewportX,
            viewportWidthPx = viewportWidthPx,
            edgeWidthPx = autoScrollEdgeWidthPx,
            maxVelocityPxPerSecond = autoScrollMaxVelocityPxPerSecond,
        )
        if (velocity == 0f) stopAutoScroll()
        else if (autoScrollJob.value?.isActive != true) startAutoScroll()
    }
    val viewportMeasured = measuredViewportWidthPx > 0f
    val visibleTicks = remember(timelineTransform) { timelineTransform.visibleTickRange() }
    val ticksPerBar = (PPQ * 4).toLong()
    val firstVisibleBar =
        if (viewportMeasured) (visibleTicks.first / ticksPerBar).toInt().coerceIn(0, totalBars) else 0
    val lastVisibleBar =
        if (viewportMeasured) {
            ((visibleTicks.last / ticksPerBar) + 1L).toInt().coerceIn(firstVisibleBar, totalBars)
        } else {
            totalBars
        }
    val firstVisibleTick = if (viewportMeasured) visibleTicks.first else 0L
    val lastVisibleTick =
        if (viewportMeasured) {
            timelineSaturatingAdd(visibleTicks.last, 1L).coerceAtLeast(firstVisibleTick)
        } else {
            Long.MAX_VALUE
        }
    val resizeClipId = resizePreview?.clipId
    val pinnedClipIds = remember(draggedClipIds, resizeClipId) {
        draggedClipIds + listOfNotNull(resizeClipId)
    }
    val visibleClips = remember(arrangement.clips, firstVisibleTick, lastVisibleTick, pinnedClipIds) {
        timelineVisibleClips(
            clips = arrangement.clips,
            firstVisibleTick = firstVisibleTick,
            lastVisibleTickExclusive = lastVisibleTick,
            pinnedClipIds = pinnedClipIds,
        )
    }
    val patternsById = remember(patterns) { patterns.associateBy { it.id } }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0)
                .then(
                    if (isFullscreen) {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                    } else {
                        Modifier.statusBarsPadding()
                    },
                ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .focusRequester(focusRequester)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) return@onPreviewKeyEvent false
                        when {
                            event.key == Key.Z && event.isShiftPressed -> {
                                viewModel.redo()
                                true
                            }
                            event.key == Key.Z -> {
                                viewModel.undo()
                                true
                            }
                            event.key == Key.Y -> {
                                viewModel.redo()
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable(),
        ) {
            if (!isFullscreen) {
                TimelineActionChrome(
                    tool = tool,
                    padIndex = selectedPad,
                    patternId = selectedPatternId,
                    showControls = showControls && showTransportControls,
                    allowControls = showTransportControls,
                    showAutomation = showAutomation,
                    onToolChange = viewModel::setTool,
                    onPadSelect = {
                        viewModel.selectPad(it)
                        viewModel.setTool(TimelineTool.DRAW_PAD)
                    },
                    onPatternSelect = {
                        viewModel.selectPattern(it)
                        viewModel.setTool(TimelineTool.DRAW_PATTERN)
                    },
                    onPadPreviewStart = onPadPreviewStart,
                    onPadPreviewEnd = onPadPreviewEnd,
                    onToggleControls = { showControls = !showControls },
                    onToggleAutomation = { showAutomation = !showAutomation },
                    onOpenSourceDrawer = { showSourceDrawer = true },
                    onToggleFullscreen = onToggleFullscreen,
                )

                if (showTransportControls && showControls) {
                    TimelineControlsBand(
                        transport = transport,
                        loopStartTick = displayLoopStartTick,
                        loopEndTick = displayLoopEndTick,
                        snap = snap,
                        zoom = zoom,
                        deletedClipCount = deletedClipCount,
                        followPlayhead = followPlayhead,
                        onToggleLoop = { viewModel.toggleLoop() },
                        onTogglePunch = { viewModel.togglePunch() },
                        onLoopStart = { viewModel.setLoopStartToPlayhead() },
                        onLoopEnd = { viewModel.setLoopEndToPlayhead() },
                        onResetLoop = { viewModel.resetLoop() },
                        onPunchIn = { viewModel.setPunchInToPlayhead() },
                        onPunchOut = { viewModel.setPunchOutToPlayhead() },
                        onSwingChange = viewModel::setSwing,
                        onNudge = { viewModel.nudgePlayhead(it) },
                        onSnapChange = { viewModel.setSnap(it) },
                        onZoomChange = { setZoomAtAnchor(it, viewportWidthPx / 2f) },
                        onFollowPlayheadChange = viewModel::setFollowPlayhead,
                        onRestoreDeleted = { viewModel.restoreLastDeletedClip() },
                    )
                }

                if (selectedClipIds.isNotEmpty()) {
                    val hasPatternSelected =
                        arrangement.clips.any { it.id in selectedClipIds && it is PatternClip }
                    TimelineSelectionStrip(
                        selectedCount = selectedClipIds.size,
                        canExplode = hasPatternSelected,
                        onExplode = viewModel::explodeSelectedPatterns,
                        onCopy = viewModel::copySelectedClips,
                        onPaste = { viewModel.pasteClipboard(transport.position.toTicks(), selectedTrack) },
                        onDuplicate = viewModel::duplicateSelectedClips,
                        onMute = viewModel::toggleMuteSelectedClips,
                        onDelete = viewModel::deleteSelectedClips,
                        onClear = viewModel::clearClipSelection,
                    )
                }
            }

            // Main area: track headers + timeline
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
            ) {
                // Track headers
                Row(
                    modifier =
                        Modifier
                            .width(headerWidth)
                            .height(timelineContentHeight)
                            .background(colors.soot1),
                ) {
                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Box(modifier = Modifier.fillMaxWidth().height(rulerHeight).background(colors.soot2))
                        Box(modifier = Modifier.fillMaxWidth().height(scrubHeight).background(colors.amberSubtle))
                        for (i in 0 until 16) {
                            key(i) {
                                TrackHeader(
                                    index = i,
                                    instrumentTag = trackInstrumentTags.getOrElse(i) { "Synth" },
                                    state = trackStates.getOrElse(i) { TimelineViewModel.TrackUiState() },
                                    isSelected = selectedTrack == i,
                                    onSelect = { viewModel.selectTrack(i) },
                                    onMute = { viewModel.toggleMuteTrack(i) },
                                    onSolo = { viewModel.toggleSoloTrack(i) },
                                    onArm = { viewModel.toggleArmTrack(i) },
                                )
                            }
                        }
                    }
                    Box(
                        modifier =
                            Modifier
                                .width(BorderHairline)
                                .fillMaxHeight()
                                .background(colors.hairline),
                    )
                }

                // Timeline content
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(timelineContentHeight)
                            .onSizeChanged { measuredViewportWidthPx = it.width.toFloat() }
                            .testTag("timeline-viewport")
                            .semantics { set(TimelineScrollPxSemanticsKey, scrollX) }
                            .background(colors.soot0)
                        .pointerInput(Unit) {
                            var gestureStartZoom = currentZoom
                            var gestureZoom = currentZoom
                            var anchorTick = 0f
                            detectTwoFingerTransformGestures(
                                onGestureStart = { centroid ->
                                    when (gestureStateHolder.value) {
                                        is TimelineGestureState.MovingClip -> {
                                            stopAutoScroll()
                                            draggedClipId = null
                                            draggedClipIds = emptySet()
                                            draggedClipOffset = Offset.Zero
                                            draggedPointerViewportX = Float.NaN
                                        }
                                        is TimelineGestureState.ResizingStart,
                                        is TimelineGestureState.ResizingEnd,
                                        -> resizePreview = null
                                        TimelineGestureState.DraggingLoopStart,
                                        TimelineGestureState.DraggingLoopEnd,
                                        -> {
                                            loopPreviewStartTick = null
                                            loopPreviewEndTick = null
                                        }
                                        else -> Unit
                                    }
                                    transitionGesture(TimelineGestureEvent.BeginPinch)
                                    pinchActive = true
                                    gestureStartZoom = currentZoom
                                    gestureZoom = gestureStartZoom
                                    val gestureTransform = currentTimelineTransform.copy(zoom = gestureStartZoom)
                                    anchorTick =
                                        (centroid.x + gestureTransform.horizontalScrollPx) /
                                            gestureTransform.pixelsPerTick
                                    viewModel.disableFollowPlayhead()
                                },
                                onGesture = { centroid, absoluteScale ->
                                    if (gestureStateHolder.value != TimelineGestureState.Pinching) return@detectTwoFingerTransformGestures
                                    val nextZoom = sanitizeTimelineZoom(
                                        gestureStartZoom * absoluteScale,
                                        fallback = gestureZoom,
                                    )
                                    gestureZoom = nextZoom
                                    val nextTransform = currentTimelineTransform.copy(
                                        zoom = nextZoom,
                                        horizontalScrollPx = currentScrollX,
                                    )
                                    scrollX =
                                        (anchorTick * nextTransform.pixelsPerTick - centroid.x)
                                            .coerceIn(0f, nextTransform.maxScroll(totalDurationTicks))
                                    zoom = nextZoom
                                },
                                onGestureEnd = {
                                    if (gestureStateHolder.value == TimelineGestureState.Pinching) {
                                        transitionGesture(TimelineGestureEvent.Finish)
                                    }
                                    viewModel.setZoom(gestureZoom)
                                    pinchActive = false
                                },
                            )
                        }
                        .pointerInput(Unit) {
                            var gestureScrollX = 0f
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    transitionGesture(TimelineGestureEvent.BeginScroll)
                                    gestureScrollX = currentScrollX
                                    viewModel.disableFollowPlayhead()
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    if (gestureStateHolder.value == TimelineGestureState.Scrolling && currentDraggedClipId == null) {
                                        gestureScrollX = (gestureScrollX - dragAmount).coerceIn(0f, currentMaxScrollX)
                                        scrollX = gestureScrollX
                                        change.consume()
                                    }
                                },
                                onDragEnd = {
                                    if (gestureStateHolder.value == TimelineGestureState.Scrolling) {
                                        transitionGesture(TimelineGestureEvent.Finish)
                                    }
                                },
                                onDragCancel = {
                                    if (gestureStateHolder.value == TimelineGestureState.Scrolling) {
                                        transitionGesture(TimelineGestureEvent.Cancel)
                                    }
                                },
                            )
                        },
            ) {
                var marqueeStart by remember { mutableStateOf<Offset?>(null) }
                var marqueeEnd by remember { mutableStateOf<Offset?>(null) }
                // Render in viewport coordinates. Keeping this layer viewport-sized
                // avoids asking Compose to measure the entire zoomed timeline.
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier =
                                Modifier
                                    .fillMaxSize()
                                    .testTag("timeline-grid")
                                    .pointerInput(tool) {
                                    if (tool == TimelineTool.SELECT) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                viewModel.disableFollowPlayhead()
                                                marqueeStart = it
                                                marqueeEnd = it
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                marqueeEnd = change.position
                                            },
                                            onDragEnd = {
                                                val start = marqueeStart
                                                val end = marqueeEnd
                                                if (start != null && end != null) {
                                                    val firstTrack = ((start.y - rulerPx - scrubPx) / trackHeightPx).toInt().coerceIn(0, 15)
                                                    val lastTrack = ((end.y - rulerPx - scrubPx) / trackHeightPx).toInt().coerceIn(0, 15)
                                                    viewModel.selectClipsInRange(
                                                        currentTimelineTransform.viewportPxToTick(start.x),
                                                        currentTimelineTransform.viewportPxToTick(end.x),
                                                        firstTrack,
                                                        lastTrack,
                                                    )
                                                }
                                                marqueeStart = null
                                                marqueeEnd = null
                                            },
                                        )
                                    }
                                },
                    ) {
                        // Grid + track dividers
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val loopLeftPx = timelineTransform.tickToViewportPx(displayLoopStartTick)
                            val loopRightPx = timelineTransform.tickToViewportPx(displayLoopEndTick)
                            if (loopRightPx > 0f && loopLeftPx < size.width && loopRightPx > loopLeftPx) {
                                val clampedLeft = loopLeftPx.coerceAtLeast(0f)
                                val clampedRight = loopRightPx.coerceAtMost(size.width)
                                if (arrangement.loopEnabled || loopPreviewStartTick != null || loopPreviewEndTick != null) {
                                    drawRect(
                                        color = colors.amber.copy(alpha = 0.07f),
                                        topLeft = Offset(clampedLeft, rulerPx + scrubPx),
                                        size = androidx.compose.ui.geometry.Size(clampedRight - clampedLeft, size.height - rulerPx - scrubPx),
                                    )
                                }
                                val edgeColor = if (arrangement.loopEnabled) colors.amber.copy(alpha = 0.45f) else colors.hairline
                                if (loopLeftPx in 0f..size.width) {
                                    drawLine(edgeColor, Offset(loopLeftPx, rulerPx), Offset(loopLeftPx, size.height), strokeWidth = 1.5f)
                                }
                                if (loopRightPx in 0f..size.width) {
                                    drawLine(edgeColor, Offset(loopRightPx, rulerPx), Offset(loopRightPx, size.height), strokeWidth = 1.5f)
                                }
                            }
                            for (t in 0 until 16) {
                                if (t % 2 == 1) {
                                    drawRect(
                                        color = colors.soot1.copy(alpha = 0.35f),
                                        topLeft = Offset(0f, t * trackHeightPx + rulerPx + scrubPx),
                                        size =
                                            androidx.compose.ui.geometry.Size(
                                                size.width,
                                                trackHeightPx,
                                            ),
                                    )
                                }
                            }
                            for (b in firstVisibleBar..lastVisibleBar) {
                                val x = timelineTransform.tickToViewportPx(b * ticksPerBar)
                                drawLine(
                                    color = colors.hairline,
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 1f,
                                )
                                for (beat in 1 until 4) {
                                    val bx = x + beat * barWidthPx / 4f
                                    drawLine(
                                        color = colors.hairlineSubtle,
                                        start = Offset(bx, 0f),
                                        end = Offset(bx, size.height),
                                        strokeWidth = 0.5f,
                                    )
                                }
                            }
                            if (snap != TimelineViewModel.Snap.FREE) {
                                val stepPx = timelineTransform.durationToPx(snap.ticks)
                                if (stepPx >= 5f) {
                                    val firstStep = (scrollX / stepPx).toInt().coerceAtLeast(0)
                                    val lastStep = kotlin.math.ceil(((scrollX + viewportWidthPx) / stepPx).toDouble()).toInt()
                                    for (step in firstStep..lastStep) {
                                        val x = step * stepPx - timelineTransform.horizontalScrollPx
                                        drawLine(
                                            color = colors.amber.copy(alpha = 0.16f),
                                            start = Offset(x, 0f),
                                            end = Offset(x, size.height),
                                            strokeWidth = 1f,
                                        )
                                    }
                                }
                            }
                            for (t in 0..16) {
                                val y = t * trackHeightPx + rulerPx + scrubPx
                                drawLine(
                                    color = colors.hairline,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = 1f,
                                )
                            }
                        }

                        val marqueeFrom = marqueeStart
                        val marqueeTo = marqueeEnd
                        if (marqueeFrom != null && marqueeTo != null) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val left = minOf(marqueeFrom.x, marqueeTo.x)
                                val top = minOf(marqueeFrom.y, marqueeTo.y)
                                val width = kotlin.math.abs(marqueeTo.x - marqueeFrom.x)
                                val height = kotlin.math.abs(marqueeTo.y - marqueeFrom.y)
                                drawRect(
                                    color = Primary.copy(alpha = 0.12f),
                                    topLeft = Offset(left, top),
                                    size = androidx.compose.ui.geometry.Size(width, height),
                                )
                                drawRect(
                                    color = Primary,
                                    topLeft = Offset(left, top),
                                    size = androidx.compose.ui.geometry.Size(width, height),
                                    style = Stroke(width = 1.dp.toPx()),
                                )
                            }
                        }

                        // Bar ruler + viewport-virtualized loop bracket & draggable handles
                        TimelineRuler(
                            transform = timelineTransform,
                            firstVisibleBar = firstVisibleBar,
                            lastVisibleBar = lastVisibleBar,
                            loopEnabled = arrangement.loopEnabled,
                            loopStartTick = displayLoopStartTick,
                            loopEndTick = displayLoopEndTick,
                            snapResolutionTicks = currentSnap.ticks,
                            gestureStateHolder = gestureStateHolder,
                            onTransitionGesture = ::transitionGesture,
                            onPreviewLoopRange = { start, end ->
                                loopPreviewStartTick = start
                                loopPreviewEndTick = end
                            },
                            onCommitLoopRange = {
                                val commitStart = loopPreviewStartTick ?: arrangement.loopStartTick
                                val commitEnd = loopPreviewEndTick ?: arrangement.loopEndTick
                                loopPreviewStartTick = null
                                loopPreviewEndTick = null
                                viewModel.setLoopRange(commitStart, commitEnd)
                            },
                            onCancelLoopDrag = {
                                loopPreviewStartTick = null
                                loopPreviewEndTick = null
                            },
                            modifier = Modifier.height(rulerHeight).fillMaxWidth().testTag("timeline-ruler"),
                        )

                        // Clips
                        for (clip in visibleClips) {
                            if (clip.id in pendingDeleteClipIds) continue
                            key(clip.id) {
                                val top = rulerPx + scrubPx + clip.trackIndex * trackHeightPx
                                val preview = resizePreview?.takeIf { it.clipId == clip.id }
                                val previewTicks = preview?.let {
                                    timelineResizeTicks(
                                        baseStartTick = clip.startTick,
                                        baseDurationTicks = clip.durationTicks,
                                        edge = it.edge,
                                        requestedDeltaTicks = timelineTransform.pxDeltaToTicks(it.deltaPx),
                                        snapResolution = snap.ticks,
                                        free = snap == TimelineViewModel.Snap.FREE,
                                    )
                                }
                                val renderedStartTick = previewTicks?.startTick ?: clip.startTick
                                val renderedDurationTicks = previewTicks?.durationTicks ?: clip.durationTicks
                                val left = timelineTransform.tickToViewportPx(renderedStartTick)
                                val width = timelineTransform.durationToPx(renderedDurationTicks)
                                // Keep the visual width musical. Enlarging pad
                                // clips here made adjacent sixteenth hits cover
                                // one another; selected clips get dedicated
                                // edge handles below instead.
                                val renderedWidth = width.coerceAtLeast(1f)
                                val isDragging = clip.id in draggedClipIds
                                ClipItem(
                                        clip = clip,
                                        pattern =
                                            (clip as? PatternClip)?.let { pc -> patternsById[pc.patternId] },
                                        modifier =
                                            Modifier
                                                .zIndex(if (clip.id in selectedClipIds || preview != null) 1f else 0f)
                                                .offset {
                                                    IntOffset(
                                                        (left + if (isDragging) draggedClipOffset.x else 0f).toInt(),
                                                        (top + if (isDragging) draggedClipOffset.y else 0f).toInt(),
                                                    )
                                                }
                                                .width(with(density) { renderedWidth.toDp() })
                                                .height(with(density) { trackHeightPx.toDp() }),
                                        onTap = {
                                            viewModel.disableFollowPlayhead()
                                            viewModel.selectClip(clip.id)
                                        },
                                        isSelected = clip.id in selectedClipIds,
                                        isDragging = isDragging,
                                        onDragStart = { pointerOffset ->
                                            val moveClipIds = timelineMoveClipIds(selectedClipIds, clip.id)
                                            if (clip.id !in selectedClipIds) viewModel.selectClip(clip.id)
                                            val nextState = transitionGesture(
                                                TimelineGestureEvent.BeginMove(moveClipIds),
                                            )
                                            if (nextState == TimelineGestureState.MovingClip(moveClipIds)) {
                                                viewModel.disableFollowPlayhead()
                                                draggedClipId = clip.id
                                                draggedClipIds = moveClipIds
                                                draggedClipOffset = Offset.Zero
                                                draggedPointerViewportX = left + pointerOffset.x
                                                ensureAutoScrollForPointer()
                                            }
                                        },
                                        onDrag = { delta ->
                                            if (
                                                draggedClipId == clip.id &&
                                                gestureStateHolder.value.ownsMove(draggedClipIds)
                                            ) {
                                                draggedClipOffset += delta
                                                draggedPointerViewportX += delta.x
                                                ensureAutoScrollForPointer()
                                            }
                                        },
                                        onDragEnd = {
                                            val ownsMove =
                                                draggedClipId == clip.id &&
                                                    gestureStateHolder.value.ownsMove(draggedClipIds)
                                            if (ownsMove) {
                                                val newTick = viewModel.snapTick(
                                                    timelineSaturatingAdd(
                                                        clip.startTick,
                                                        timelineTransform.pxDeltaToTicks(draggedClipOffset.x),
                                                    ).coerceAtLeast(0),
                                                )
                                                val newTrack = (clip.trackIndex + (draggedClipOffset.y / trackHeightPx).toInt()).coerceIn(0, 15)
                                                viewModel.moveClips(draggedClipIds, clip.id, newTick, newTrack)
                                            }
                                            if (draggedClipId == clip.id) {
                                                if (ownsMove) transitionGesture(TimelineGestureEvent.Finish)
                                                draggedClipId = null
                                                draggedClipIds = emptySet()
                                                draggedClipOffset = Offset.Zero
                                                draggedPointerViewportX = Float.NaN
                                            }
                                        },
                                        onDragCancel = {
                                            if (draggedClipId == clip.id) {
                                                if (gestureStateHolder.value.ownsMove(draggedClipIds)) {
                                                    transitionGesture(TimelineGestureEvent.Cancel)
                                                }
                                                draggedClipId = null
                                                draggedClipIds = emptySet()
                                                draggedClipOffset = Offset.Zero
                                                draggedPointerViewportX = Float.NaN
                                            }
                                        },
                                        onResizeStart = { edge ->
                                            viewModel.disableFollowPlayhead()
                                            val nextState = transitionGesture(
                                                when (edge) {
                                                    ClipResizeEdge.LEFT -> TimelineGestureEvent.BeginResizeStart(clip.id)
                                                    ClipResizeEdge.RIGHT -> TimelineGestureEvent.BeginResizeEnd(clip.id)
                                                },
                                            )
                                            if (
                                                nextState == when (edge) {
                                                    ClipResizeEdge.LEFT -> TimelineGestureState.ResizingStart(clip.id)
                                                    ClipResizeEdge.RIGHT -> TimelineGestureState.ResizingEnd(clip.id)
                                                }
                                            ) {
                                                resizePreview = ClipResizePreview(clip.id, edge, 0f)
                                            }
                                        },
                                        onResize = { delta ->
                                            resizePreview = resizePreview?.let { current ->
                                                if (
                                                    current.clipId == clip.id &&
                                                    gestureStateHolder.value.ownsResize(clip.id, current.edge)
                                                ) {
                                                    current.copy(deltaPx = current.deltaPx + delta)
                                                } else {
                                                    current
                                                }
                                            }
                                        },
                                        onResizeEnd = {
                                            val finished = resizePreview?.takeIf {
                                                it.clipId == clip.id && gestureStateHolder.value.ownsResize(clip.id, it.edge)
                                            }
                                            if (finished != null) {
                                                val finishedTicks = timelineResizeTicks(
                                                    baseStartTick = clip.startTick,
                                                    baseDurationTicks = clip.durationTicks,
                                                    edge = finished.edge,
                                                    requestedDeltaTicks = currentTimelineTransform.pxDeltaToTicks(finished.deltaPx),
                                                    snapResolution = currentSnap.ticks,
                                                    free = currentSnap == TimelineViewModel.Snap.FREE,
                                                )
                                                when (finished.edge) {
                                                    ClipResizeEdge.LEFT ->
                                                        viewModel.trimClipFromLeft(
                                                            clip.id,
                                                            finishedTicks.startTick,
                                                        )
                                                    ClipResizeEdge.RIGHT ->
                                                        viewModel.trimClip(
                                                            clip.id,
                                                            finishedTicks.durationTicks,
                                                        )
                                                }
                                            }
                                            if (finished != null) {
                                                transitionGesture(TimelineGestureEvent.Finish)
                                            }
                                            resizePreview = null
                                        },
                                        onResizeCancel = {
                                            if (resizePreview?.clipId == clip.id) {
                                                val cancelled = resizePreview
                                                if (
                                                    cancelled != null &&
                                                    gestureStateHolder.value.ownsResize(clip.id, cancelled.edge)
                                                ) {
                                                    transitionGesture(TimelineGestureEvent.Cancel)
                                                }
                                                resizePreview = null
                                            }
                                        },
                                    )
                            }
                        }

                        resizePreview?.let { activeResize ->
                            arrangement.clips.firstOrNull { it.id == activeResize.clipId }?.let { clip ->
                                val previewTicks = timelineResizeTicks(
                                    baseStartTick = clip.startTick,
                                    baseDurationTicks = clip.durationTicks,
                                    edge = activeResize.edge,
                                    requestedDeltaTicks = timelineTransform.pxDeltaToTicks(activeResize.deltaPx),
                                    snapResolution = snap.ticks,
                                    free = snap == TimelineViewModel.Snap.FREE,
                                )
                                val previewEdgeTick =
                                    if (activeResize.edge == ClipResizeEdge.LEFT) previewTicks.startTick else previewTicks.endTick
                                val previewEdgePx = timelineTransform.tickToViewportPx(previewEdgeTick)
                                Box(
                                    modifier =
                                        Modifier
                                            .offset {
                                                IntOffset(
                                                        previewEdgePx.toInt(),
                                                    (rulerPx + scrubPx + clip.trackIndex * trackHeightPx).toInt(),
                                                )
                                            }
                                            .testTag("timeline-clip-resize-preview-${clip.id}")
                                            .width(2.dp)
                                            .height(with(density) { trackHeightPx.toDp() })
                                            .background(Secondary),
                                )
                                val feedbackWidthPx = with(density) { 168.dp.toPx() }
                                val feedbackHeightPx = with(density) { 32.dp.toPx() }
                                val feedbackX =
                                    (previewEdgePx + if (activeResize.edge == ClipResizeEdge.LEFT) 8f else -feedbackWidthPx - 8f)
                                        .coerceIn(4f, (viewportWidthPx - feedbackWidthPx - 4f).coerceAtLeast(4f))
                                Box(
                                    modifier =
                                        Modifier
                                            .offset {
                                                IntOffset(
                                                    feedbackX.toInt(),
                                                    (rulerPx + scrubPx + clip.trackIndex * trackHeightPx - feedbackHeightPx - 4f)
                                                        .toInt()
                                                        .coerceAtLeast(0),
                                                )
                                            }
                                            .width(168.dp)
                                            .height(32.dp)
                                            .background(SurfaceContainerHighest, RoundedCornerShape(RadiusSm))
                                            .padding(horizontal = Spacing.xs, vertical = 2.dp)
                                            .testTag("timeline-clip-resize-feedback-${clip.id}"),
                                ) {
                                    Text(
                                        text =
                                            "Start ${formatTimelinePosition(previewTicks.startTick)} • " +
                                                "End ${formatTimelinePosition(previewTicks.endTick)}\n" +
                                                "Duration ${formatTimelineDuration(previewTicks.durationTicks)}",
                                        color = OnSurface,
                                        style = CaptionSmall,
                                        maxLines = 2,
                                    )
                                }
                            }
                        }

                        Box(
                            modifier =
                                Modifier
                                    .offset {
                                        IntOffset(
                                            playheadPx.toInt(),
                                            with(density) { (rulerHeight + scrubHeight).toPx().toInt() },
                                        )
                                    }.width(2.dp)
                                    .fillMaxHeight()
                                    .background(Primary)
                                    .testTag("timeline-playhead"),
                        )
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .offset { IntOffset(0, rulerPx.toInt()) }
                            .fillMaxWidth()
                            .height(scrubHeight)
                            .background(Primary.copy(alpha = 0.08f)),
                )

                // Ruler scrub and source placement live in viewport space. This
                // keeps their x-coordinate conversion independent of the
                // translated content layer and prevents column drift.
                Box(
                    modifier =
                        Modifier
                            .offset { IntOffset(0, rulerPx.toInt()) }
                            .fillMaxWidth()
                            .height(scrubHeight)
                            .pointerInput(Unit) {
                                    detectTapGestures {
                                        val nextState = transitionGesture(TimelineGestureEvent.BeginScrub)
                                        if (nextState == TimelineGestureState.Scrubbing) {
                                            viewModel.seekToTick(
                                                currentTimelineTransform.viewportPxToSnappedTick(it.x, currentSnap.ticks),
                                            )
                                            viewModel.disableFollowPlayhead()
                                            transitionGesture(TimelineGestureEvent.Finish)
                                        }
                                    }
                            }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = { offset ->
                                        val nextState = transitionGesture(TimelineGestureEvent.BeginScrub)
                                        if (nextState == TimelineGestureState.Scrubbing) {
                                            viewModel.seekToTick(
                                                currentTimelineTransform.viewportPxToSnappedTick(offset.x, currentSnap.ticks),
                                            )
                                            viewModel.disableFollowPlayhead()
                                        }
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        if (gestureStateHolder.value == TimelineGestureState.Scrubbing) {
                                            viewModel.seekToTick(
                                                currentTimelineTransform.viewportPxToSnappedTick(change.position.x, currentSnap.ticks),
                                            )
                                            change.consume()
                                        }
                                    },
                                    onDragEnd = {
                                        if (gestureStateHolder.value == TimelineGestureState.Scrubbing) {
                                            transitionGesture(TimelineGestureEvent.Finish)
                                        }
                                    },
                                    onDragCancel = {
                                        if (gestureStateHolder.value == TimelineGestureState.Scrubbing) {
                                            transitionGesture(TimelineGestureEvent.Cancel)
                                        }
                                    },
                                )
                            },
                )

                if (tool == TimelineTool.DRAW_PAD || tool == TimelineTool.DRAW_PATTERN) {
                    Box(
                        modifier =
                            Modifier
                                .offset { IntOffset(0, (rulerPx + scrubPx).toInt()) }
                                .fillMaxWidth()
                                .height(with(density) { (trackHeightPx * 16f).toDp() })
                                .pointerInput(tool) {
                                    detectTapGestures { offset ->
                                        viewModel.disableFollowPlayhead()
                                        val track = (offset.y / trackHeightPx).toInt().coerceIn(0, 15)
                                        val tick = currentTimelineTransform.viewportPxToSnappedTick(offset.x, currentSnap.ticks)
                                        viewModel.placeSelectedSource(track, tick)
                                    }
                                },
                        )
                }

                if (tool == TimelineTool.DELETE) {
                    Box(
                        modifier =
                            Modifier
                                .offset { IntOffset(0, (rulerPx + scrubPx).toInt()) }
                                .fillMaxWidth()
                                .height(with(density) { (trackHeightPx * 16f).toDp() })
                                .pointerInput(tool) {
                                    detectTimelineEraseGestures(
                                        resolveClipIds = { offset ->
                                            val track = (offset.y / trackHeightPx).toInt().coerceIn(0, 15)
                                            val tick = currentTimelineTransform.viewportPxToTick(offset.x)
                                            val hitSlopTicks =
                                                currentTimelineTransform
                                                    .pxDeltaToTicks(with(density) { 12.dp.toPx() })
                                                    .coerceAtLeast(1L)
                                            timelineClipIdsAtPoint(currentClips, track, tick, hitSlopTicks)
                                        },
                                        onPreview = {
                                            viewModel.disableFollowPlayhead()
                                            transitionGesture(TimelineGestureEvent.BeginDelete(it))
                                            pendingDeleteClipIds = it
                                        },
                                        onCommit = {
                                            viewModel.deleteClips(it)
                                            pendingDeleteClipIds = emptySet()
                                            transitionGesture(TimelineGestureEvent.Finish)
                                        },
                                        onCancel = {
                                            pendingDeleteClipIds = emptySet()
                                            transitionGesture(TimelineGestureEvent.Cancel)
                                        },
                                    )
                                }
                                .testTag("timeline-delete-tool"),
                    )
                }
            }
        }

        // Automation lane
        val param = selectedParam
        if (!isFullscreen && showAutomation && param != null) {
            AutomationLane(
                paramId = param,
                points = automationPoints,
                transform = timelineTransform,
                totalBars = totalBars,
                onAddPoint = { tick, value ->
                    viewModel.addAutomationPoint(param, tick, value)
                },
                onMovePoint = { id, tick, value ->
                    viewModel.moveAutomationPoint(id, tick, value)
                },
                onDeletePoint = { id -> viewModel.deleteAutomationPoint(id) },
                onClose = { viewModel.selectAutomationParam(null) },
                modifier = Modifier.height(140.dp).fillMaxWidth(),
            )
        }

        // Quick automation param selector (shown when lane is closed)
        if (!isFullscreen && showAutomation && selectedParam == null) {
            val writeArmed by com.jujidaw.engine.AutomationRecorderHub.writeArmed.collectAsStateWithLifecycle()
            val activeWriting by com.jujidaw.engine.AutomationRecorderHub.activeWritingParams.collectAsStateWithLifecycle()
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .background(colors.soot2)
                        .padding(horizontal = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                val pillShape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)
                Box(
                    modifier =
                        Modifier
                            .clip(pillShape)
                            .background(
                                when {
                                    activeWriting.isNotEmpty() -> colors.amber
                                    writeArmed -> colors.amberSubtle
                                    else -> colors.soot1
                                },
                            )
                            .border(
                                BorderHairline,
                                when {
                                    activeWriting.isNotEmpty() -> colors.amber
                                    writeArmed -> colors.amber
                                    else -> colors.hairline
                                },
                                pillShape,
                            )
                            .clickable { com.jujidaw.engine.AutomationRecorderHub.toggleWriteArmed() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("timeline-auto-write-toggle"),
                ) {
                    Text(
                        text = if (activeWriting.isNotEmpty()) "REC AUTO" else if (writeArmed) "AUTO WRITE" else "AUTO OFF",
                        color = if (activeWriting.isNotEmpty()) colors.onAmber else if (writeArmed) colors.amber else colors.textSecondary,
                        style = LabelSmall,
                    )
                }
                val defaultParams =
                    listOf(
                        "track.0.synth.filter.cutoff",
                        "track.0.synth.amp.level",
                        "track.0.synth.lfo1.rate",
                        "track.0.synth.master.volume",
                    )
                val recordedIds = arrangement.automation.map { it.paramId }.distinct()
                val allParamIds = (defaultParams + recordedIds).distinct()
                allParamIds.forEach { id ->
                    val label = com.jujidaw.engine.AutomationParamCatalog.displayLabel(id)
                    Box(
                        modifier =
                            Modifier
                                .height(32.dp)
                                .clip(RoundedCornerShape(RadiusSm))
                                .background(colors.soot0)
                                .border(BorderHairline, colors.hairline, RoundedCornerShape(RadiusSm))
                                .clickable { viewModel.selectAutomationParam(id) }
                                .padding(horizontal = Spacing.md),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, color = colors.textPrimary, style = CaptionSmall)
                    }
                }
            }
        }
        }

        if (isFullscreen && !showSourceDrawer) {
            TimelineFullscreenPill(
                tool = tool,
                onCycleTool = {
                    val nextTool =
                        when (tool) {
                            TimelineTool.SELECT -> TimelineTool.DRAW_PAD
                            TimelineTool.DRAW_PAD -> TimelineTool.DRAW_PATTERN
                            TimelineTool.DRAW_PATTERN -> TimelineTool.DELETE
                            TimelineTool.DELETE -> TimelineTool.SELECT
                        }
                    viewModel.setTool(nextTool)
                },
                onOpenSourceDrawer = { showSourceDrawer = true },
                onExitFullscreen = { onToggleFullscreen?.invoke() },
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }

        if (showSourceDrawer) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color(0x99000000))
                        .semantics { contentDescription = "Dismiss clips and patterns drawer" }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showSourceDrawer = false },
                        )
                        .testTag("timeline-source-drawer-scrim"),
            )
        }

        TimelineSourceDrawer(
            visible = showSourceDrawer,
            selectedTrack = selectedTrack,
            selectedPad = selectedPad,
            selectedPatternId = selectedPatternId,
            patterns = patterns,
            onSelectPadAndArmDraw = { pad ->
                viewModel.selectPad(pad)
                viewModel.setTool(TimelineTool.DRAW_PAD)
                showSourceDrawer = false
            },
            onSelectPatternAndArmDraw = { patternId ->
                viewModel.selectPattern(patternId)
                viewModel.setTool(TimelineTool.DRAW_PATTERN)
                showSourceDrawer = false
            },
            onPlacePatternAtPlayhead = { patternId ->
                viewModel.selectPattern(patternId)
                viewModel.addPatternClip(
                    trackIndex = selectedTrack,
                    startTick = transport.position.toTicks(),
                    patternId = patternId,
                )
                showSourceDrawer = false
            },
            onPadPreviewStart = onPadPreviewStart,
            onPadPreviewEnd = onPadPreviewEnd,
            onDismiss = { showSourceDrawer = false },
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

// ---------------------------------------------------------------------------
// Clip color mapping — curated matte Soot track hue per track index.
// ---------------------------------------------------------------------------

private fun clipBaseHue(clip: Clip): Color = clipHue(clip.trackIndex)

/**
 * Two-finger-only transform detector. A one-finger gesture is deliberately
 * left untouched so the sibling horizontal-scroll detector can handle it.
 */
private suspend fun PointerInputScope.detectTwoFingerTransformGestures(
    onGestureStart: (centroid: Offset) -> Unit,
    onGesture: (centroid: Offset, absoluteScale: Float) -> Unit,
    onGestureEnd: () -> Unit,
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var startDistance = 0f
        var transforming = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            if (pressed.size >= 2) {
                val first = pressed[0].position
                val second = pressed[1].position
                val centroid = (first + second) / 2f
                val dx = first.x - second.x
                val dy = first.y - second.y
                val distance = sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                if (!transforming || startDistance <= 0f) {
                    transforming = true
                    startDistance = distance.coerceAtLeast(0.001f)
                    onGestureStart(centroid)
                } else {
                    onGesture(centroid, (distance / startDistance).coerceIn(0.05f, 20f))
                }
                event.changes.forEach { it.consume() }
            } else if (transforming) {
                transforming = false
                onGestureEnd()
            }
        } while (event.changes.any { it.pressed })
        if (transforming) onGestureEnd()
    }
}

/** One-finger eraser stroke; a second finger cancels it so pinch zoom remains available. */
private suspend fun PointerInputScope.detectTimelineEraseGestures(
    resolveClipIds: (Offset) -> Set<String>,
    onPreview: (Set<String>) -> Unit,
    onCommit: (Set<String>) -> Unit,
    onCancel: () -> Unit,
) {
    try {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val erased = TimelineDeleteSession()
            onPreview(erased.add(resolveClipIds(down.position)))
            down.consume()
            var cancelled = false
            do {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size >= 2) {
                    if (!cancelled) onCancel()
                    cancelled = true
                } else if (!cancelled && pressed.size == 1) {
                    onPreview(erased.add(resolveClipIds(pressed.first().position)))
                    pressed.first().consume()
                }
            } while (event.changes.any { it.pressed })
            if (!cancelled) onCommit(erased.ids)
        }
    } finally {
        onCancel()
    }
}

// ---------------------------------------------------------------------------
// Track Header
// ---------------------------------------------------------------------------

@Composable
private fun TrackHeader(
    index: Int,
    instrumentTag: String,
    state: TimelineViewModel.TrackUiState,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onMute: () -> Unit,
    onSolo: () -> Unit,
    onArm: () -> Unit,
) {
    val colors = SootTheme.colors
    val trackHue = clipHue(index)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(if (isSelected) colors.amber.copy(alpha = 0.12f) else Color.Transparent)
                .clickable { onSelect() }
                .padding(end = Spacing.xs, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Box(
            modifier =
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(if (isSelected) trackHue else trackHue.copy(alpha = 0.55f)),
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "${index + 1}",
                    color = if (isSelected) colors.amber else colors.textSecondary,
                    style = CaptionSmall,
                    maxLines = 1,
                )
                Text(
                    text = instrumentTag,
                    color = if (isSelected) colors.textPrimary else colors.textSecondary,
                    style = CaptionSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .weight(1f)
                            .testTag("timeline-track-tag-$index"),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TrackButton("M", state.mute, colors.textSecondary, colors.soot0, onMute, Modifier.weight(1f).height(22.dp))
                TrackButton("S", state.solo, colors.stateSolo, colors.onStateSolo, onSolo, Modifier.weight(1f).height(22.dp))
                TrackButton("R", state.arm, colors.stateRecord, colors.onStateRecord, onArm, Modifier.weight(1f).height(22.dp))
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(RadiusXs))
                        .background(colors.soot0),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(state.level)
                            .background(if (state.level > 0.9f) colors.stateRecord else colors.statePlay),
                )
            }
        }
    }
}

@Composable
private fun TrackButton(
    label: String,
    active: Boolean,
    activeColor: Color,
    onColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(RadiusXs))
                .background(if (active) activeColor else colors.soot0)
                .border(
                    BorderHairline,
                    if (active) activeColor else colors.hairline,
                    RoundedCornerShape(RadiusXs),
                ).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (active) onColor else colors.textSecondary,
            style = LabelSmall,
        )
    }
}

// ---------------------------------------------------------------------------
// Timeline Ruler
// ---------------------------------------------------------------------------

@Composable
private fun TimelineRuler(
    transform: TimelineTransform,
    firstVisibleBar: Int,
    lastVisibleBar: Int,
    loopEnabled: Boolean,
    loopStartTick: Long,
    loopEndTick: Long,
    snapResolutionTicks: Long,
    gestureStateHolder: androidx.compose.runtime.MutableState<TimelineGestureState>,
    onTransitionGesture: (TimelineGestureEvent) -> TimelineGestureState,
    onPreviewLoopRange: (Long, Long) -> Unit,
    onCommitLoopRange: () -> Unit,
    onCancelLoopDrag: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val density = LocalDensity.current
    val latestTransform by rememberUpdatedState(transform)
    val latestStartTick by rememberUpdatedState(loopStartTick)
    val latestEndTick by rememberUpdatedState(loopEndTick)
    val latestSnapTicks by rememberUpdatedState(snapResolutionTicks.coerceAtLeast(TICKS_PER_STEP.toLong()))

    val loopStartPx = transform.tickToViewportPx(loopStartTick)
    val loopEndPx = transform.tickToViewportPx(loopEndTick)
    val handleHalfPx = with(density) { (TouchTargetMin / 2).toPx() }
    val handleColor = if (loopEnabled) colors.amber else colors.textSecondary

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val left = loopStartPx.coerceIn(0f, size.width)
            val right = loopEndPx.coerceIn(0f, size.width)
            if (right > left && loopEndPx >= 0f && loopStartPx <= size.width) {
                drawRect(
                    color = if (loopEnabled) colors.amber.copy(alpha = 0.24f) else colors.hairlineSubtle,
                    topLeft = Offset(left, 0f),
                    size = androidx.compose.ui.geometry.Size(right - left, size.height),
                )
                drawLine(
                    color = handleColor,
                    start = Offset(left, size.height - 2.dp.toPx()),
                    end = Offset(right, size.height - 2.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }

        for (b in firstVisibleBar until lastVisibleBar) {
            Text(
                text = "${b + 1}",
                color = colors.textSecondary,
                style = MonoMedium,
                modifier =
                    Modifier
                        .offset(x = with(density) { transform.tickToViewportPx(b * (PPQ * 4L)).toDp() })
                        .padding(start = Spacing.xs, top = Spacing.xs),
            )
        }

        val isDraggingStart = gestureStateHolder.value == TimelineGestureState.DraggingLoopStart
        if (isDraggingStart || loopStartPx in -handleHalfPx..(transform.viewportWidthPx + handleHalfPx)) {
            TimelineLoopHandle(
                label = "L",
                color = handleColor,
                description = "Drag loop start",
                tag = "timeline-loop-handle-start",
                xPx = loopStartPx - handleHalfPx,
                anchorTick = loopStartTick,
                onDragStart = { onTransitionGesture(TimelineGestureEvent.BeginDragLoopStart) == TimelineGestureState.DraggingLoopStart },
                onDragTotalPx = { anchorTick, totalDeltaPx ->
                    if (gestureStateHolder.value == TimelineGestureState.DraggingLoopStart) {
                        val deltaTicks = latestTransform.pxDeltaToTicks(totalDeltaPx)
                        val minSpan = latestSnapTicks
                        val maxStart = (latestEndTick - minSpan).coerceAtLeast(0L)
                        val proposedStart = snapTimelineTick((anchorTick + deltaTicks).coerceIn(0L, maxStart), minSpan)
                        val (s, e) = normalizeLoopRange(proposedStart, latestEndTick, minSpan)
                        onPreviewLoopRange(s, e)
                    }
                },
                onDragEnd = {
                    if (gestureStateHolder.value == TimelineGestureState.DraggingLoopStart) {
                        onCommitLoopRange()
                        onTransitionGesture(TimelineGestureEvent.Finish)
                    }
                },
                onDragCancel = {
                    if (gestureStateHolder.value == TimelineGestureState.DraggingLoopStart) {
                        onCancelLoopDrag()
                        onTransitionGesture(TimelineGestureEvent.Cancel)
                    }
                },
            )
        }

        val isDraggingEnd = gestureStateHolder.value == TimelineGestureState.DraggingLoopEnd
        if (isDraggingEnd || loopEndPx in -handleHalfPx..(transform.viewportWidthPx + handleHalfPx)) {
            TimelineLoopHandle(
                label = "R",
                color = handleColor,
                description = "Drag loop end",
                tag = "timeline-loop-handle-end",
                xPx = loopEndPx - handleHalfPx,
                anchorTick = loopEndTick,
                onDragStart = { onTransitionGesture(TimelineGestureEvent.BeginDragLoopEnd) == TimelineGestureState.DraggingLoopEnd },
                onDragTotalPx = { anchorTick, totalDeltaPx ->
                    if (gestureStateHolder.value == TimelineGestureState.DraggingLoopEnd) {
                        val deltaTicks = latestTransform.pxDeltaToTicks(totalDeltaPx)
                        val minSpan = latestSnapTicks
                        val minEnd = (latestStartTick + minSpan).coerceAtLeast(minSpan)
                        val proposedEnd = snapTimelineTick((anchorTick + deltaTicks).coerceAtLeast(minEnd), minSpan)
                        val (s, e) = normalizeLoopRange(latestStartTick, proposedEnd, minSpan)
                        onPreviewLoopRange(s, e)
                    }
                },
                onDragEnd = {
                    if (gestureStateHolder.value == TimelineGestureState.DraggingLoopEnd) {
                        onCommitLoopRange()
                        onTransitionGesture(TimelineGestureEvent.Finish)
                    }
                },
                onDragCancel = {
                    if (gestureStateHolder.value == TimelineGestureState.DraggingLoopEnd) {
                        onCancelLoopDrag()
                        onTransitionGesture(TimelineGestureEvent.Cancel)
                    }
                },
            )
        }
    }
}

@Composable
private fun TimelineLoopHandle(
    label: String,
    color: Color,
    description: String,
    tag: String,
    xPx: Float,
    anchorTick: Long,
    onDragStart: () -> Boolean,
    onDragTotalPx: (Long, Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val colors = SootTheme.colors
    val latestAnchorTick by rememberUpdatedState(anchorTick)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragTotalPx by rememberUpdatedState(onDragTotalPx)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnDragCancel by rememberUpdatedState(onDragCancel)
    var gestureAnchorTick by remember { mutableLongStateOf(0L) }
    var accumulatedDeltaPx by remember { mutableFloatStateOf(0f) }
    var isGestureOwner by remember { mutableStateOf(false) }

    Box(
        modifier =
            Modifier
                .offset { IntOffset(xPx.toInt(), 0) }
                .size(TouchTargetMin, 24.dp)
                .semantics { contentDescription = description }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isGestureOwner = latestOnDragStart()
                            if (isGestureOwner) {
                                gestureAnchorTick = latestAnchorTick
                                accumulatedDeltaPx = 0f
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (!isGestureOwner) return@detectHorizontalDragGestures
                            change.consume()
                            accumulatedDeltaPx += dragAmount
                            latestOnDragTotalPx(gestureAnchorTick, accumulatedDeltaPx)
                        },
                        onDragEnd = {
                            if (isGestureOwner) {
                                isGestureOwner = false
                                latestOnDragEnd()
                            }
                        },
                        onDragCancel = {
                            if (isGestureOwner) {
                                isGestureOwner = false
                                latestOnDragCancel()
                            }
                        },
                    )
                }
                .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(width = 16.dp, height = 20.dp)
                    .clip(RoundedCornerShape(RadiusXs))
                    .background(colors.soot2)
                    .border(BorderHairline, color, RoundedCornerShape(RadiusXs)),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = label, color = color, style = CaptionSmall)
        }
    }
}

// ---------------------------------------------------------------------------
// Clip Item
// ---------------------------------------------------------------------------

private enum class ClipDragMode {
    MOVE,
    RESIZE_LEFT,
    RESIZE_RIGHT,
}

private data class ClipResizePreview(
    val clipId: String,
    val edge: ClipResizeEdge,
    val deltaPx: Float,
)

private fun formatTimelinePosition(tick: Long): String {
    val ticksPerBar = PPQ * 4L
    val bar = tick.coerceAtLeast(0L) / ticksPerBar + 1L
    val beat = (tick.coerceAtLeast(0L) % ticksPerBar) / PPQ + 1L
    return "$bar:$beat"
}

private fun formatTimelineDuration(durationTicks: Long): String {
    val duration = durationTicks.coerceAtLeast(1L)
    val ticksPerBar = PPQ * 4L
    return when {
        duration % ticksPerBar == 0L -> {
            val bars = duration / ticksPerBar
            "$bars ${if (bars == 1L) "bar" else "bars"}"
        }
        duration % PPQ == 0L -> {
            val beats = duration / PPQ
            "$beats ${if (beats == 1L) "beat" else "beats"}"
        }
        duration == TICKS_PER_STEP.toLong() -> "1/16"
        else -> "$duration ticks"
    }
}

@Composable
private fun ClipItem(
    clip: Clip,
    pattern: Pattern?,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
    isSelected: Boolean,
    isDragging: Boolean,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onResizeStart: (ClipResizeEdge) -> Unit,
    onResize: (deltaPx: Float) -> Unit,
    onResizeEnd: () -> Unit,
    onResizeCancel: () -> Unit,
) {
    val colors = SootTheme.colors
    val density = LocalDensity.current
    val edgeTouchPx = with(density) { 20.dp.toPx() }
    val handleBandPx = with(density) { 24.dp.toPx() }
    val currentSelected by rememberUpdatedState(isSelected)
    val hue = clipBaseHue(clip)
    val bg = if (clip.mute) hue.copy(alpha = 0.25f) else hue.copy(alpha = if (isDragging) 0.85f else 0.52f)
    val edge =
        when {
            isDragging -> colors.amber
            isSelected -> colors.amber
            clip.mute -> colors.hairline
            clip is AudioClip -> colors.signalTeal
            else -> hue
        }
    var dragMode by remember(clip.id) { mutableStateOf(ClipDragMode.MOVE) }
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(RadiusSm))
                .background(bg)
                .border(1.dp, edge, RoundedCornerShape(RadiusSm))
                .testTag("timeline-clip-${clip.id}")
                .pointerInput(clip.id) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                val inHandleBand = offset.y <= handleBandPx
                                val nearLeft = offset.x <= edgeTouchPx
                                val nearRight = offset.x >= size.width - edgeTouchPx
                                dragMode = when {
                                    !currentSelected || clip.mute -> ClipDragMode.MOVE
                                    inHandleBand && nearLeft && nearRight && offset.x <= size.width / 2f -> ClipDragMode.RESIZE_LEFT
                                    inHandleBand && nearLeft && nearRight -> ClipDragMode.RESIZE_RIGHT
                                    inHandleBand && nearLeft -> ClipDragMode.RESIZE_LEFT
                                    inHandleBand && nearRight -> ClipDragMode.RESIZE_RIGHT
                                    else -> ClipDragMode.MOVE
                                }
                                when (dragMode) {
                                    ClipDragMode.MOVE -> onDragStart(offset)
                                    ClipDragMode.RESIZE_LEFT -> onResizeStart(ClipResizeEdge.LEFT)
                                    ClipDragMode.RESIZE_RIGHT -> onResizeStart(ClipResizeEdge.RIGHT)
                                }
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                when (dragMode) {
                                    ClipDragMode.MOVE -> onDrag(amount)
                                    ClipDragMode.RESIZE_LEFT,
                                    ClipDragMode.RESIZE_RIGHT,
                                    -> onResize(amount.x)
                                }
                            },
                            onDragEnd = {
                                when (dragMode) {
                                    ClipDragMode.MOVE -> onDragEnd()
                                    ClipDragMode.RESIZE_LEFT,
                                    ClipDragMode.RESIZE_RIGHT,
                                    -> onResizeEnd()
                                }
                                dragMode = ClipDragMode.MOVE
                            },
                            onDragCancel = {
                                val cancelledMode = dragMode
                                dragMode = ClipDragMode.MOVE
                                if (cancelledMode == ClipDragMode.MOVE) onDragCancel() else onResizeCancel()
                            },
                        )
                }.clickable(onClick = onTap),
    ) {
            Text(
                text =
                    when (clip) {
                        is PatternClip -> pattern?.name ?: "P${clip.patternId + 1}"
                        is PadClip -> "P${clip.padIndex + 1}"
                        is AudioClip -> clip.audioFilePath.substringAfterLast('/').take(12)
                        is NoteClip -> timelineMidiNoteName(clip.midiNote)
                    },
                color = if (clip.mute) colors.textSecondary else colors.textPrimary,
                style = CaptionSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(Spacing.xs).align(Alignment.TopStart),
            )

            if (clip is AudioClip) {
                val hash = remember(clip.id) { clip.id.hashCode() }
                Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 12.dp, horizontal = Spacing.xs)) {
                    val bars = (size.width / 6).toInt().coerceAtLeast(4)
                    val w = size.width / bars
                    for (i in 0 until bars) {
                        val h = kotlin.math.abs((hash + i * 71) % 100) / 100f * size.height * 0.7f
                        drawRect(
                            color = colors.textPrimary.copy(alpha = 0.45f),
                            topLeft = Offset(i * w + 1f, (size.height - h) / 2),
                            size =
                                androidx.compose.ui.geometry
                                    .Size(w - 2f, h),
                        )
                    }
                }
            }

            if (!clip.mute && isSelected) {
                TimelineResizeHandle(
                    edge = ClipResizeEdge.LEFT,
                    clipId = clip.id,
                    color = edge,
                )
                TimelineResizeHandle(
                    edge = ClipResizeEdge.RIGHT,
                    clipId = clip.id,
                    color = edge,
                )
            }
    }
}

@Composable
private fun BoxScope.TimelineResizeHandle(
    edge: ClipResizeEdge,
    clipId: String,
    color: Color,
) {
    Box(
        modifier =
            Modifier
                .align(if (edge == ClipResizeEdge.LEFT) Alignment.TopStart else Alignment.TopEnd)
                .size(width = 12.dp, height = 24.dp)
                .testTag(
                    if (edge == ClipResizeEdge.LEFT) {
                        "timeline-clip-start-handle-$clipId"
                    } else {
                        "timeline-clip-end-handle-$clipId"
                    },
                )
                .background(color.copy(alpha = 0.85f), RoundedCornerShape(RadiusSm)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2f
            drawLine(
                color = OnSurface,
                start = Offset(centerX, 5.dp.toPx()),
                end = Offset(centerX, size.height - 5.dp.toPx()),
                strokeWidth = 1.5.dp.toPx(),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Automation Lane
// ---------------------------------------------------------------------------

@Composable
private fun AutomationLane(
    paramId: String,
    points: List<TimelineViewModel.UiAutomationPoint>,
    transform: TimelineTransform,
    totalBars: Int,
    onAddPoint: (Long, Float) -> Unit,
    onMovePoint: (Long, Long, Float) -> Unit,
    onDeletePoint: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.background(SurfaceContainerLow).padding(Spacing.sm)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "AUTO: $paramId",
                color = Primary,
                style = LabelSmall,
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    points.maxByOrNull { it.point.tick }?.let { onDeletePoint(it.id) }
                },
            ) {
                Text("DEL LAST", color = StateRecording, style = CaptionSmall)
            }
            TextButton(onClick = onClose) {
                Text("CLOSE", color = OnSurfaceVariant, style = CaptionSmall)
            }
        }
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(RadiusSm))
                    .background(Bg0),
        ) {
            val density = LocalDensity.current
            val hPx = with(density) { maxHeight.toPx() }
            val ticksPerBar = (PPQ * 4).toLong()
            val visibleTicks = transform.visibleTickRange()
            val firstVisibleBar = (visibleTicks.first / ticksPerBar).toInt().coerceIn(0, totalBars)
            val lastVisibleBar = ((visibleTicks.last / ticksPerBar) + 1L).toInt().coerceIn(firstVisibleBar, totalBars)

            Canvas(modifier = Modifier.fillMaxSize()) {
                for (b in firstVisibleBar..lastVisibleBar) {
                    val x = transform.tickToViewportPx(b * ticksPerBar)
                    drawLine(
                        OutlineVariant.copy(alpha = 0.15f),
                        Offset(x, 0f),
                        Offset(x, size.height),
                        1f,
                    )
                }
                val sorted = points.sortedBy { it.point.tick }
                if (sorted.size >= 2) {
                    for (i in 0 until sorted.size - 1) {
                        val p1 = sorted[i]
                        val p2 = sorted[i + 1]
                        val x1 = transform.tickToViewportPx(p1.point.tick)
                        val y1 = (1f - p1.point.value) * size.height
                        val x2 = transform.tickToViewportPx(p2.point.tick)
                        val y2 = (1f - p2.point.value) * size.height
                        drawLine(Primary, Offset(x1, y1), Offset(x2, y2), strokeWidth = 2f)
                    }
                }
                for (p in sorted) {
                    val x = transform.tickToViewportPx(p.point.tick)
                    val y = (1f - p.point.value) * size.height
                    drawCircle(Primary, radius = 5f, center = Offset(x, y))
                    drawCircle(OnSurface, radius = 2.5f, center = Offset(x, y))
                }
            }

            // Tap empty space to add
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .pointerInput(paramId) {
                            detectTapGestures { offset ->
                                val tick = transform.viewportPxToTick(offset.x)
                                val value = 1f - (offset.y / hPx).coerceIn(0f, 1f)
                                onAddPoint(tick, value.coerceIn(0f, 1f))
                            }
                        },
            )

            // Draggable point overlays
            val halfTargetPx = with(density) { 12.dp.toPx() }
            for (p in points) {
                val baseXPx = transform.tickToViewportPx(p.point.tick) - halfTargetPx
                val baseYPx = (1f - p.point.value) * hPx - halfTargetPx
                var dragOffset by remember(p.id) { mutableStateOf(Offset.Zero) }

                Box(
                    modifier =
                        Modifier
                            .offset {
                                IntOffset(
                                    x = (baseXPx + dragOffset.x).roundToInt(),
                                    y = (baseYPx + dragOffset.y).roundToInt(),
                                )
                            }.size(24.dp)
                            .pointerInput(p.id, transform, hPx, p.point) {
                                detectDragGestures(
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragOffset += dragAmount
                                    },
                                    onDragCancel = {
                                        dragOffset = Offset.Zero
                                    },
                                    onDragEnd = {
                                        val newTick =
                                            transform.viewportPxToTick(
                                                transform.tickToViewportPx(p.point.tick) + dragOffset.x,
                                            )
                                        val newValue =
                                            computeDraggedAutomationValue(
                                                currentValue = p.point.value,
                                                laneHeightPx = hPx,
                                                dragDeltaY = dragOffset.y,
                                            )
                                        onMovePoint(p.id, newTick, newValue)
                                        dragOffset = Offset.Zero
                                    },
                                )
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    // Invisible touch target; visuals drawn by Canvas above
                }
            }
        }
    }
}

private val TIMELINE_NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

private fun timelineMidiNoteName(midiNote: Int): String {
    val clamped = midiNote.coerceIn(0, 127)
    val octave = (clamped / 12) - 1
    return "${TIMELINE_NOTE_NAMES[clamped % 12]}$octave"
}
