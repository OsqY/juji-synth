package com.jujidaw.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jujidaw.data.PresetDao
import com.jujidaw.data.PresetEntity
import com.jujidaw.data.factoryPresets
import com.jujidaw.ui.theme.*
import kotlinx.coroutines.launch

/**
 * Preset browser dialog showing categorized presets loaded from Room database.
 * Falls back to the canonical factory catalog when no DAO is provided.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PresetBrowser(
    onDismiss: () -> Unit,
    onSelectPreset: (String) -> Unit,
    presetDao: PresetDao? = null,
    selectedCategory: String = "All",
    onCategoryChange: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var dbPresets by remember { mutableStateOf<List<PresetEntity>?>(null) }

    LaunchedEffect(presetDao) {
        if (presetDao != null) {
            presetDao.getAllPresets().collect { list -> dbPresets = list }
        }
    }

    val allPresets = dbPresets ?: fallbackPresets

    val categories = remember(allPresets) {
        listOf("All") + allPresets.map { it.category }.distinct().sorted()
    }

    val scope = rememberCoroutineScope()

    val displayPresets = remember(selectedCategory, allPresets) {
        if (selectedCategory == "All") allPresets
        else allPresets.filter { it.category == selectedCategory }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 400.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(BgPanel)
            .padding(12.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("PRESETS", color = KnobCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                TextButton(onClick = onDismiss) {
                    Text("✕", color = TextSecondary, fontSize = 16.sp)
                }
            }
            Spacer(Modifier.height(8.dp))

            // Category tabs
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                categories.forEach { cat ->
                    val isSelected = cat == selectedCategory
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) KnobCyan else BgPanel.copy(alpha = 0.3f))
                            .clickable { onCategoryChange(cat) }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(cat, color = if (isSelected) Color.White else TextSecondary,
                            fontSize = 9.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            // Preset list
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(displayPresets, key = { if (it.id != 0L) it.id else it.name }) { preset ->
                    val isUserPreset = !preset.isFactory && presetDao != null
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isUserPreset) BgPanel.copy(alpha = 0.7f) else BgPanel)
                            .then(
                                if (isUserPreset) {
                                    Modifier.combinedClickable(
                                        onClick = { onSelectPreset(preset.name) },
                                        onLongClick = {
                                            scope.launch { presetDao.deletePreset(preset) }
                                        }
                                    )
                                } else {
                                    Modifier.clickable { onSelectPreset(preset.name) }
                                }
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(preset.name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                if (preset.isFactory) {
                                    Text("FACTORY", color = KnobCyan.copy(alpha = 0.5f), fontSize = 7.sp, fontWeight = FontWeight.Light)
                                } else {
                                    Text("USER", color = KnobGreen.copy(alpha = 0.6f), fontSize = 7.sp, fontWeight = FontWeight.Light)
                                }
                            }
                            Text(preset.description, color = TextMuted, fontSize = 9.sp)
                        }
                    }
                }
            }
        }
    }
}

val fallbackPresets: List<PresetEntity> = factoryPresets
