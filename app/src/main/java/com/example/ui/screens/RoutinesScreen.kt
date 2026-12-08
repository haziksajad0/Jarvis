package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.JarvisActionType
import com.example.ai.JarvisCommandAction
import com.example.data.db.AutomationRoutineEntity
import com.example.data.db.ExecutionLogEntity
import com.example.ui.components.HudGlassCard
import com.example.ui.components.HudStatusDot
import com.example.ui.theme.CriticalCrimson
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.ReactorCyan
import com.example.ui.theme.TacticalAmber

@Composable
fun RoutinesScreen(
    routines: List<AutomationRoutineEntity>,
    recentLogs: List<ExecutionLogEntity>,
    onRunRoutine: (AutomationRoutineEntity) -> Unit,
    onToggleRoutine: (AutomationRoutineEntity, Boolean) -> Unit,
    onDeleteRoutine: (Long) -> Unit,
    onCreateRoutine: (
        name: String,
        description: String,
        triggerType: String,
        triggerValue: String,
        actions: List<JarvisCommandAction>,
        requiresConfirmation: Boolean
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    var showBuilderDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showBuilderDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_routine_fab")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.cd_add_routine)
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column {
                    Text(
                        text = "AUTOMATION ENGINE",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Trigger multi-step routines via voice phrases, WorkManager schedules, battery thresholds, or manual tap.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (routines.isEmpty()) {
                item {
                    HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No routines configured yet. Tap + to create your first automation.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(routines, key = { it.id }) { routine ->
                val actions = remember(routine.actionsJson) {
                    JarvisCommandAction.listFromJsonArrayString(routine.actionsJson)
                }
                HudGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = if (routine.isEnabled) ReactorCyan.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (routine.triggerType == "SCHEDULED_TIME") Icons.Default.Schedule else Icons.Default.Bolt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = routine.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            HudStatusDot(
                                color = if (routine.isEnabled) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant,
                                label = "${routine.triggerType.replace('_', ' ')}: ${routine.triggerValue.ifBlank { "Manual" }}"
                            )
                        }
                        Switch(
                            checked = routine.isEnabled,
                            onCheckedChange = { onToggleRoutine(routine, it) },
                            modifier = Modifier.testTag("routine_toggle_${routine.id}")
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = routine.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (actions.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        actions.forEachIndexed { idx, act ->
                            Text(
                                text = "${idx + 1}. ${act.summary}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onRunRoutine(routine) },
                            modifier = Modifier.testTag("run_routine_${routine.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.cd_run_routine),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Execute Now")
                        }

                        IconButton(
                            onClick = { onDeleteRoutine(routine.id) },
                            modifier = Modifier.testTag("delete_routine_${routine.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = stringResource(R.string.cd_delete_item),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
                HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "EXECUTION AUDIT TRAIL",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (recentLogs.isEmpty()) {
                        Text(
                            text = "Routine and command executions will appear here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        recentLogs.take(8).forEach { log ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = log.actionSummary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = log.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (log.status) {
                                        "EXECUTED" -> EmeraldOnline
                                        "CANCELLED", "PERMISSION REQUIRED", "APPLICATION NOT INSTALLED" -> TacticalAmber
                                        else -> CriticalCrimson
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBuilderDialog) {
        CreateRoutineDialog(
            onDismiss = { showBuilderDialog = false },
            onSave = { name, desc, triggerType, triggerValue, action, confirm ->
                onCreateRoutine(name, desc, triggerType, triggerValue, listOf(action), confirm)
                showBuilderDialog = false
            }
        )
    }
}

@Composable
private fun CreateRoutineDialog(
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        description: String,
        triggerType: String,
        triggerValue: String,
        action: JarvisCommandAction,
        requiresConfirmation: Boolean
    ) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var triggerType by remember { mutableStateOf("VOICE_PHRASE") }
    var triggerValue by remember { mutableStateOf("study mode") }
    var actionType by remember { mutableStateOf(JarvisActionType.OPEN_APP) }
    var actionTarget by remember { mutableStateOf("YouTube") }
    var actionValue by remember { mutableStateOf("") }
    var requireConfirm by remember { mutableStateOf(false) }

    val triggerTypes = listOf("VOICE_PHRASE", "SCHEDULED_TIME", "BATTERY_LOW", "MANUAL")
    val quickActionTypes = listOf(
        JarvisActionType.OPEN_APP,
        JarvisActionType.SET_VOLUME,
        JarvisActionType.SET_ALARM,
        JarvisActionType.OPEN_SETTINGS_PANEL,
        JarvisActionType.OPEN_MAPS,
        JarvisActionType.MEDIA_CONTROL,
        JarvisActionType.READ_NOTIFICATIONS,
        JarvisActionType.SMART_HOME_CONTROL
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "New Automation Routine",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Routine Name") },
                    placeholder = { Text("e.g., Focus Mode") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("routine_name_input")
                )

                Text("Trigger Condition", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(triggerTypes) { tt ->
                        FilterChip(
                            selected = triggerType == tt,
                            onClick = {
                                triggerType = tt
                                triggerValue = when (tt) {
                                    "SCHEDULED_TIME" -> "08:00"
                                    "BATTERY_LOW" -> "20"
                                    "VOICE_PHRASE" -> "focus mode"
                                    else -> "Tap"
                                }
                            },
                            label = { Text(tt.replace('_', ' ')) }
                        )
                    }
                }

                if (triggerType != "MANUAL") {
                    OutlinedTextField(
                        value = triggerValue,
                        onValueChange = { triggerValue = it },
                        label = {
                            Text(
                                when (triggerType) {
                                    "SCHEDULED_TIME" -> "Daily Time (HH:mm)"
                                    "BATTERY_LOW" -> "Battery % Threshold"
                                    else -> "Voice Trigger Phrase"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text("Action Step", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(quickActionTypes) { at ->
                        FilterChip(
                            selected = actionType == at,
                            onClick = { actionType = at },
                            label = { Text(at.name.replace('_', ' ')) }
                        )
                    }
                }

                OutlinedTextField(
                    value = actionTarget,
                    onValueChange = { actionTarget = it },
                    label = { Text("Target (App, Time, Place, or Device)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = actionValue,
                    onValueChange = { actionValue = it },
                    label = { Text("Optional Value (Volume %, Label, State)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = requireConfirm,
                        onCheckedChange = { requireConfirm = it }
                    )
                    Text(
                        text = "Ask confirmation before executing",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        val summary = "${actionType.name.replace('_', ' ')}: ${actionTarget.ifBlank { actionValue }}"
                        val act = JarvisCommandAction(
                            type = actionType,
                            target = actionTarget.trim(),
                            value = actionValue.trim(),
                            summary = summary.trim()
                        )
                        onSave(name.trim(), summary, triggerType, triggerValue.trim(), act, requireConfirm)
                    }
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("save_routine_button")
            ) {
                Text("Save Routine")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
