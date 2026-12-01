package com.jujidaw.ui.project

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jujidaw.diagnostics.RuntimeHealth
import com.jujidaw.project.ProjectInfo
import com.jujidaw.ui.components.SootConfirmDialog
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoLarge
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusMd
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TitleLarge
import com.jujidaw.ui.theme.TouchTargetMin
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ProjectButtonShape = RoundedCornerShape(RadiusSm)
private val ProjectPanelShape = RoundedCornerShape(RadiusMd)

private val projectDateFormatter: ThreadLocal<SimpleDateFormat> =
    object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    }

/**
 * Deep Soot Project Management screen (mounted inside Utility Drawer or standalone).
 *
 * - List saved projects with name, date, and size.
 * - New / Save / Load / Delete / Rename actions.
 * - WAV mix and stem export buttons.
 * - Audio clip import via file picker and timeline recording controls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectScreen(
    modifier: Modifier = Modifier,
    viewModel: ProjectViewModel = viewModel(),
) {
    val colors = SootTheme.colors
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showDiagnostics by remember { mutableStateOf(false) }
    var showTools by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.init(context)
    }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.consumeToast()
        }
    }

    val pickAudio =
        rememberLauncherForActivityResult(
            ActivityResultContracts.GetContent(),
        ) { uri ->
            viewModel.importAudioClip(uri, context)
        }

    val pickExportDir =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                val path =
                    uri.path?.let { p ->
                        val segments = p.split("%3A", ":")
                        if (segments.size >= 2) "/storage/emulated/0/${segments.last()}" else null
                    }
                if (path != null) {
                    viewModel.exportMix("$path/juji_daw_mix.wav")
                }
            }
        }

    val pickStemsDir =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                val path =
                    uri.path?.let { p ->
                        val segments = p.split("%3A", ":")
                        if (segments.size >= 2) "/storage/emulated/0/${segments.last()}" else null
                    }
                if (path != null) {
                    viewModel.exportStems(path)
                }
            }
        }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0)
                .padding(Spacing.sm)
                .testTag("project-root"),
    ) {
        ProjectToolbar(
            currentProject = state.currentProjectName,
            isExporting = state.isExporting,
            exportProgress = state.exportProgress,
            onNew = viewModel::showNewDialog,
            onSave = viewModel::saveProject,
            toolsVisible = showTools,
            onToggleTools = { showTools = !showTools },
        )

        if (showTools) {
            Spacer(modifier = Modifier.height(Spacing.sm))
            ProjectTools(
                currentProject = state.currentProjectName,
                isExporting = state.isExporting,
                exportProgress = state.exportProgress,
                onExportMix = { pickExportDir.launch(null) },
                onExportStems = { pickStemsDir.launch(null) },
                onImportAudio = { pickAudio.launch("audio/*") },
                onDiagnostics = { showDiagnostics = true },
                trackIndex = state.recordingTrackIndex,
                isRecording = state.isTimelineRecording,
                onTrackChange = viewModel::setRecordingTrack,
                onStartRecording = viewModel::startTimelineRecording,
                onStopRecording = viewModel::stopTimelineRecording,
            )
        }

        Spacer(modifier = Modifier.height(Spacing.sm))

        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("project-browser"),
        ) {
            if (state.isLoading) {
                CircularProgressIndicator(
                    color = colors.amber,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(32.dp).align(Alignment.Center),
                )
            } else if (state.projects.isEmpty()) {
                EmptyState(modifier = Modifier.fillMaxSize())
            } else {
                ProjectList(
                    projects = state.projects,
                    currentProjectName = state.currentProjectName,
                    onLoad = viewModel::requestLoadProject,
                    onDelete = viewModel::showDeleteConfirm,
                    onRename = viewModel::showRenameDialog,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (state.showNewDialog) {
        NewProjectDialog(
            currentProjectName = state.currentProjectName,
            hasSessionWork = viewModel.hasSessionWork(),
            existingProjectNames = state.projects.map { it.name }.toSet(),
            onConfirm = viewModel::createNewProject,
            onDismiss = viewModel::dismissNewDialog,
        )
    }

    state.pendingLoadProject?.let { pending ->
        val activeName = state.currentProjectName
        SootConfirmDialog(
            title = "Load '${pending.name}'?",
            message =
                if (activeName != null) {
                    "Save changes to '$activeName' before loading '${pending.name}'?"
                } else {
                    "Loading '${pending.name}' will replace your unsaved session work."
                },
            confirmLabel = if (activeName != null) "Discard & Load" else "Load",
            onConfirm = { viewModel.loadProject(pending, saveCurrentFirst = false) },
            neutralLabel = if (activeName != null) "Save & Load" else null,
            onNeutral = if (activeName != null) { { viewModel.loadProject(pending, saveCurrentFirst = true) } } else null,
            isDestructive = true,
            onDismiss = viewModel::dismissPendingLoad,
        )
    }

    if (state.showDeleteConfirm) {
        val info = state.projectToDelete
        if (info != null) {
            DeleteConfirmDialog(
                projectName = info.name,
                onConfirm = viewModel::deleteProject,
                onDismiss = viewModel::dismissDeleteConfirm,
            )
        }
    }

    if (state.showRenameDialog) {
        val info = state.projectToRename
        if (info != null) {
            RenameDialog(
                currentName = info.name,
                onConfirm = viewModel::renameProject,
                onDismiss = viewModel::dismissRenameDialog,
            )
        }
    }

    if (showDiagnostics) {
        DiagnosticsDialog(
            context = context,
            onDismiss = { showDiagnostics = false },
        )
    }
}

@Composable
private fun ProjectToolbar(
    currentProject: String?,
    isExporting: Boolean,
    exportProgress: Float,
    onNew: () -> Unit,
    onSave: () -> Unit,
    toolsVisible: Boolean,
    onToggleTools: () -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(TouchTargetMin)
                .clip(ProjectButtonShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, ProjectButtonShape)
                .padding(horizontal = Spacing.xs)
                .testTag("project-toolbar"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (isExporting) "Export ${(exportProgress * 100).toInt()}%" else currentProject ?: "NO PROJECT",
            color = if (currentProject != null) colors.amber else colors.textSecondary,
            style = MonoLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = Spacing.xs),
        )
        ProjectIconButton(
            icon = Icons.Outlined.Add,
            contentDescription = "New project",
            onClick = onNew,
            modifier = Modifier.testTag("project-new"),
        )
        ProjectActionButton(
            label = "SAVE",
            color = colors.signalTeal,
            onClick = onSave,
            enabled = currentProject != null,
            tooltipText = "Save active project",
        )
        ProjectIconButton(
            icon = Icons.Outlined.Tune,
            contentDescription = if (toolsVisible) "Hide project tools" else "Show project tools",
            onClick = onToggleTools,
            active = toolsVisible,
            selectionAware = true,
            modifier = Modifier.testTag("project-tools-toggle"),
        )
    }
}

@Composable
private fun ProjectTools(
    currentProject: String?,
    isExporting: Boolean,
    exportProgress: Float,
    onExportMix: () -> Unit,
    onExportStems: () -> Unit,
    onImportAudio: () -> Unit,
    onDiagnostics: () -> Unit,
    trackIndex: Int,
    isRecording: Boolean,
    onTrackChange: (Int) -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
) {
    val colors = SootTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth().testTag("project-tools"),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(TouchTargetMin).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProjectActionButton(
                label = "IMPORT",
                color = colors.signalTeal,
                onClick = onImportAudio,
                enabled = currentProject != null,
                tooltipText = "Import audio file to timeline",
            )
            if (isExporting) {
                Text(
                    text = "Export ${(exportProgress * 100).toInt()}%",
                    color = colors.amber,
                    style = LabelSmall,
                    modifier = Modifier.padding(horizontal = Spacing.sm),
                )
            } else {
                ProjectActionButton(
                    label = "MIX",
                    color = colors.amber,
                    onClick = onExportMix,
                    enabled = currentProject != null,
                    tooltipText = "Export master mixdown WAV",
                )
                ProjectActionButton(
                    label = "STEMS",
                    color = colors.amber,
                    onClick = onExportStems,
                    enabled = currentProject != null,
                    tooltipText = "Export individual track stems",
                )
            }
            ProjectActionButton(
                label = "DIAG",
                color = colors.textPrimary,
                onClick = onDiagnostics,
                tooltipText = "Open audio & runtime diagnostics",
                modifier = Modifier.testTag("project-diagnostics"),
            )
        }
        RecordingBar(
            trackIndex = trackIndex,
            isRecording = isRecording,
            onTrackChange = onTrackChange,
            onStart = onStartRecording,
            onStop = onStopRecording,
        )
    }
}

@Composable
private fun ProjectActionButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tooltipText: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val button: @Composable () -> Unit = {
        Box(
            modifier =
                modifier
                    .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                    .clip(ProjectButtonShape)
                    .background(if (enabled) colors.soot0 else colors.soot1)
                    .border(
                        BorderHairline,
                        if (enabled) colors.hairline else colors.hairlineSubtle,
                        ProjectButtonShape,
                    ).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                    .padding(horizontal = Spacing.sm),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (enabled) color else colors.textDisabled,
                style = LabelSmall,
                maxLines = 1,
            )
        }
    }
    if (tooltipText != null) {
        SootTooltipBox(tooltipText = tooltipText, content = button)
    } else {
        button()
    }
}

@Composable
private fun ProjectIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    selectionAware: Boolean = false,
) {
    val colors = SootTheme.colors
    SootTooltipBox(tooltipText = contentDescription) {
        Box(
            modifier =
                modifier
                    .size(TouchTargetMin)
                    .clip(ProjectButtonShape)
                    .background(if (active) colors.amberSubtle else colors.soot0)
                    .border(BorderHairline, if (active) colors.amber else colors.hairline, ProjectButtonShape)
                    .then(
                        if (selectionAware) {
                            Modifier.selectable(selected = active, onClick = onClick, role = Role.Button)
                        } else {
                            Modifier.clickable(role = Role.Button, onClick = onClick)
                        },
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) colors.amber else colors.textPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun RecordingBar(
    trackIndex: Int,
    isRecording: Boolean,
    onTrackChange: (Int) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(TouchTargetMin)
                .clip(ProjectButtonShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, ProjectButtonShape)
                .padding(horizontal = Spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "REC",
            color = if (isRecording) colors.stateRecord else colors.textSecondary,
            style = LabelSmall,
            modifier = Modifier.padding(start = Spacing.xs),
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(TouchTargetMin)
                        .clip(ProjectButtonShape)
                        .background(colors.soot0)
                        .border(BorderHairline, colors.hairlineSubtle, ProjectButtonShape)
                        .semantics { contentDescription = "Previous recording track" }
                        .clickable(role = Role.Button) { onTrackChange((trackIndex - 1).coerceAtLeast(0)) },
                contentAlignment = Alignment.Center,
            ) {
                Text("-", color = colors.textPrimary, style = LabelSmall)
            }
            Text(
                text = "T${(trackIndex + 1).toString().padStart(2, '0')}",
                color = if (isRecording) colors.stateRecord else colors.textPrimary,
                style = MonoLarge,
                modifier = Modifier.width(40.dp),
                maxLines = 1,
            )
            Box(
                modifier =
                    Modifier
                        .size(TouchTargetMin)
                        .clip(ProjectButtonShape)
                        .background(colors.soot0)
                        .border(BorderHairline, colors.hairlineSubtle, ProjectButtonShape)
                        .semantics { contentDescription = "Next recording track" }
                        .clickable(role = Role.Button) { onTrackChange((trackIndex + 1).coerceAtMost(15)) },
                contentAlignment = Alignment.Center,
            ) {
                Text("+", color = colors.textPrimary, style = LabelSmall)
            }
        }

        Box(
            modifier =
                Modifier
                    .height(TouchTargetMin)
                    .widthIn(min = 64.dp)
                    .clip(ProjectButtonShape)
                    .background(if (isRecording) colors.stateRecord else colors.soot0)
                    .border(BorderHairline, colors.stateRecord, ProjectButtonShape)
                    .clickable(role = Role.Button) { if (isRecording) onStop() else onStart() }
                    .testTag("project-record"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (isRecording) "STOP" else "REC",
                color = if (isRecording) colors.onStateRecord else colors.stateRecord,
                style = LabelSmall,
            )
        }
    }
}

@Composable
private fun ProjectList(
    projects: List<ProjectInfo>,
    currentProjectName: String?,
    onLoad: (ProjectInfo) -> Unit,
    onDelete: (ProjectInfo) -> Unit,
    onRename: (ProjectInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        items(projects, key = { it.name }) { info ->
            ProjectCard(
                info = info,
                isCurrent = info.name == currentProjectName,
                onLoad = { onLoad(info) },
                onDelete = { onDelete(info) },
                onRename = { onRename(info) },
            )
        }
    }
}

@Composable
private fun ProjectCard(
    info: ProjectInfo,
    isCurrent: Boolean,
    onLoad: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(ProjectButtonShape)
                .background(if (isCurrent) colors.amberSubtle else colors.soot1)
                .border(
                    width = BorderHairline,
                    color = if (isCurrent) colors.amber else colors.hairlineSubtle,
                    shape = ProjectButtonShape,
                ).clickable(onClick = onLoad)
                .padding(Spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = info.name,
                    color = colors.textPrimary,
                    style = BodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${formatDate(info.lastModified)}  |  ${formatSize(info.fileSize)}",
                    color = colors.textSecondary,
                    style = MonoMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                if (!isCurrent) {
                    SmallActionButton("LOAD", colors.signalTeal, onLoad)
                }
                SmallActionButton("RENAME", colors.amber, onRename)
                SmallActionButton("DELETE", colors.stateRecord, onDelete)
            }
        }
    }
}

@Composable
private fun SmallActionButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            Modifier
                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                .clip(ProjectButtonShape)
                .background(colors.soot0)
                .border(BorderHairline, color.copy(alpha = 0.7f), ProjectButtonShape)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = color,
            style = LabelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    val colors = SootTheme.colors
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "No projects yet",
                color = colors.textSecondary,
                style = BodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "Tap New to create your first project",
                color = colors.textDisabled,
                style = CaptionSmall,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
    }
}

@Composable
private fun NewProjectDialog(
    currentProjectName: String?,
    hasSessionWork: Boolean,
    existingProjectNames: Set<String>,
    onConfirm: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SootTheme.colors
    var name by remember { mutableStateOf("") }
    val trimmed = name.trim()
    val duplicateExists =
        trimmed.isNotEmpty() && existingProjectNames.any { it.equals(trimmed, ignoreCase = true) }
    val matchesCurrent =
        currentProjectName != null && trimmed.equals(currentProjectName, ignoreCase = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.soot2,
        shape = ProjectPanelShape,
        modifier = Modifier.testTag("project-new-dialog"),
        title = {
            Text("New Project", color = colors.amber, style = TitleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Project name", color = colors.textSecondary) },
                    singleLine = true,
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.amber,
                            unfocusedBorderColor = colors.hairline,
                            cursorColor = colors.amber,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary,
                        ),
                )
                if (matchesCurrent) {
                    Text(
                        text = "Matches the active project '$currentProjectName'. Choose another name or use Discard & New.",
                        color = colors.stateRecord,
                        style = BodyMedium,
                    )
                } else if (duplicateExists) {
                    Text(
                        text = "A project named '$trimmed' already exists and will be replaced.",
                        color = colors.stateRecord,
                        style = BodyMedium,
                    )
                } else if (hasSessionWork) {
                    Text(
                        text =
                            if (currentProjectName != null) {
                                "Creating a blank project clears the current workspace for '$currentProjectName'."
                            } else {
                                "Creating a blank project discards unsaved session work."
                            },
                        color = colors.textSecondary,
                        style = BodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                if (currentProjectName != null) {
                    TextButton(
                        onClick = { onConfirm(trimmed, true) },
                        enabled = trimmed.isNotEmpty() && !matchesCurrent,
                    ) {
                        Text(
                            "Save & New",
                            color = if (trimmed.isNotEmpty() && !matchesCurrent) colors.amber else colors.textDisabled,
                            style = LabelSmall,
                        )
                    }
                }
                TextButton(
                    onClick = { onConfirm(trimmed, false) },
                    enabled = trimmed.isNotEmpty(),
                ) {
                    Text(
                        text = if (hasSessionWork) "Discard & New" else "Create",
                        color = if (hasSessionWork) colors.stateRecord else colors.amber,
                        style = LabelSmall,
                    )
                }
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
private fun DeleteConfirmDialog(
    projectName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SootTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.soot2,
        shape = ProjectPanelShape,
        title = { Text("Delete Project", color = colors.stateRecord, style = TitleLarge) },
        text = {
            Text(
                "Delete \"$projectName\"? This cannot be undone.",
                color = colors.textPrimary,
                style = BodyMedium,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Delete", color = colors.stateRecord, style = LabelSmall)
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
private fun RenameDialog(
    currentName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SootTheme.colors
    var newName by remember { mutableStateOf(currentName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.soot2,
        shape = ProjectPanelShape,
        title = { Text("Rename Project", color = colors.amber, style = TitleLarge) },
        text = {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("New name", color = colors.textSecondary) },
                singleLine = true,
                colors =
                    OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.amber,
                        unfocusedBorderColor = colors.hairline,
                        cursorColor = colors.amber,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                    ),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(newName) },
                enabled = newName.isNotBlank() && newName != currentName,
            ) {
                Text("Rename", color = colors.amber, style = LabelSmall)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.textSecondary, style = LabelSmall)
            }
        },
    )
}

/**
 * Dialog that runs [RuntimeHealth.check] and displays the results.
 */
@Composable
private fun DiagnosticsDialog(
    context: Context,
    onDismiss: () -> Unit,
) {
    val colors = SootTheme.colors
    val report = remember { RuntimeHealth.check(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.soot2,
        shape = ProjectPanelShape,
        title = {
            Text(
                text = if (report.ok) "All Checks Passed" else "Diagnostics",
                color = if (report.ok) colors.statePlay else colors.amber,
                style = TitleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                report.messages.forEach { msg ->
                    val isPass = msg.startsWith("PASS")
                    Text(
                        text = msg,
                        color = if (isPass) colors.statePlay else colors.stateRecord,
                        style = MonoMedium,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("OK", color = colors.amber, style = LabelSmall)
            }
        },
    )
}

private fun formatDate(millis: Long): String {
    val fmt = projectDateFormatter.get() ?: SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return fmt.format(Date(millis))
}

private fun formatSize(bytes: Long): String =
    when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "${String.format(Locale.US, "%.1f", bytes.toDouble() / (1024 * 1024))} MB"
    }
