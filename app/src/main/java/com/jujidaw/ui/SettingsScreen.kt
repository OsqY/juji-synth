package com.jujidaw.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jujidaw.data.RecordingPrefsStore
import com.jujidaw.data.SettingsDataStore
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusLg
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TitleLarge
import com.jujidaw.ui.theme.TouchTargetMin
import kotlinx.coroutines.launch

private val SettingsContainerShape = RoundedCornerShape(RadiusLg)
private val SettingsOptionShape = RoundedCornerShape(RadiusSm)

/**
 * Deep Soot audio settings panel displayed in the utility drawer or standalone modal.
 * Provides radio-button selection for sample rate, buffer size, and output mode,
 * persisted via [SettingsDataStore] when provided.
 */
@Composable
fun SettingsScreen(
    onDismiss: () -> Unit,
    settingsDataStore: SettingsDataStore? = null,
    onSettingsApplied: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    var selectedSampleRate by remember { mutableIntStateOf(44100) }
    var selectedBufferSize by remember { mutableIntStateOf(256) }
    var selectedOutputMode by remember { mutableStateOf("stereo") }
    var selectedCountIn by remember { mutableStateOf(RecordingPrefsStore.countInEnabled.value) }

    val scope = rememberCoroutineScope()

    LaunchedEffect(settingsDataStore) {
        val settings = settingsDataStore?.getSettings()
        if (settings != null) {
            selectedSampleRate = settings.sampleRate
            selectedBufferSize = settings.bufferSize
            selectedOutputMode = settings.outputMode
            selectedCountIn = settings.countInEnabled
        }
    }

    fun persist() {
        RecordingPrefsStore.countInEnabled.value = selectedCountIn
        scope.launch {
            settingsDataStore?.saveSettings(
                sampleRate = selectedSampleRate,
                bufferSize = selectedBufferSize,
                outputMode = selectedOutputMode,
                countInEnabled = selectedCountIn,
            )
            onSettingsApplied()
        }
    }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .clip(SettingsContainerShape)
                .background(colors.soot0)
                .border(BorderHairline, colors.hairline, SettingsContainerShape)
                .padding(Spacing.md)
                .testTag("settings-root"),
    ) {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "AUDIO ENGINE",
                    color = colors.amber,
                    style = TitleLarge,
                )
                Box(
                    modifier =
                        Modifier
                            .size(TouchTargetMin)
                            .clip(SettingsOptionShape)
                            .background(colors.soot1)
                            .border(BorderHairline, colors.hairline, SettingsOptionShape)
                            .clickable(role = Role.Button, onClick = onDismiss)
                            .testTag("settings-close"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close audio settings",
                        tint = colors.textPrimary,
                    )
                }
            }

            Spacer(Modifier.height(Spacing.md))

            SettingsSection(title = "Sample Rate") {
                SettingsRadioOption(
                    label = "44100 Hz",
                    selected = selectedSampleRate == 44100,
                    tag = "settings-rate-44100",
                    onClick = {
                        selectedSampleRate = 44100
                        persist()
                    },
                )
                SettingsRadioOption(
                    label = "48000 Hz",
                    selected = selectedSampleRate == 48000,
                    tag = "settings-rate-48000",
                    onClick = {
                        selectedSampleRate = 48000
                        persist()
                    },
                )
            }

            Spacer(Modifier.height(Spacing.md))

            SettingsSection(title = "Buffer Size") {
                SettingsRadioOption(
                    label = "128 samples",
                    selected = selectedBufferSize == 128,
                    tag = "settings-buffer-128",
                    onClick = {
                        selectedBufferSize = 128
                        persist()
                    },
                )
                SettingsRadioOption(
                    label = "256 samples",
                    selected = selectedBufferSize == 256,
                    tag = "settings-buffer-256",
                    onClick = {
                        selectedBufferSize = 256
                        persist()
                    },
                )
                SettingsRadioOption(
                    label = "512 samples",
                    selected = selectedBufferSize == 512,
                    tag = "settings-buffer-512",
                    onClick = {
                        selectedBufferSize = 512
                        persist()
                    },
                )
            }

            Spacer(Modifier.height(Spacing.md))

            SettingsSection(title = "Output Mode") {
                SettingsRadioOption(
                    label = "Mono",
                    selected = selectedOutputMode == "mono",
                    tag = "settings-output-mono",
                    onClick = {
                        selectedOutputMode = "mono"
                        persist()
                    },
                )
                SettingsRadioOption(
                    label = "Stereo",
                    selected = selectedOutputMode == "stereo",
                    tag = "settings-output-stereo",
                    onClick = {
                        selectedOutputMode = "stereo"
                        persist()
                    },
                )
            }

            Spacer(Modifier.height(Spacing.md))

            SettingsSection(title = "Record Count-In") {
                SettingsRadioOption(
                    label = "Off (Immediate)",
                    selected = !selectedCountIn,
                    tag = "settings-countin-off",
                    onClick = {
                        selectedCountIn = false
                        persist()
                    },
                )
                SettingsRadioOption(
                    label = "1 Bar",
                    selected = selectedCountIn,
                    tag = "settings-countin-1bar",
                    onClick = {
                        selectedCountIn = true
                        persist()
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = SootTheme.colors
    Column {
        Text(
            text = title,
            color = colors.textSecondary,
            style = LabelSmall,
            modifier = Modifier.padding(bottom = Spacing.xs),
        )
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs), content = content)
    }
}

@Composable
private fun SettingsRadioOption(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = TouchTargetMin)
                .clip(SettingsOptionShape)
                .background(if (selected) colors.amberSubtle else colors.soot1)
                .border(
                    BorderHairline,
                    if (selected) colors.amber else colors.hairlineSubtle,
                    SettingsOptionShape,
                ).selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
                .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(
            modifier =
                Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (selected) 2.dp else BorderHairline,
                        color = if (selected) colors.amber else colors.hairline,
                        shape = CircleShape,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(colors.amber),
                )
            }
        }
        Text(
            text = label,
            color = if (selected) colors.amber else colors.textPrimary,
            style = MonoMedium,
        )
    }
}
