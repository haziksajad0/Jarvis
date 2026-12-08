package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.LiveVoiceState
import com.example.data.db.ChatMessageEntity
import com.example.data.db.ConversationSessionEntity
import com.example.ui.components.HudGlassCard
import com.example.ui.theme.CriticalCrimson
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.ReactorCyan
import com.example.ui.theme.TacticalAmber

@Composable
fun CommsScreen(
    sessions: List<ConversationSessionEntity>,
    activeSessionId: Long?,
    messages: List<ChatMessageEntity>,
    isThinking: Boolean,
    streamingReply: String,
    isListeningStt: Boolean,
    liveVoiceState: LiveVoiceState,
    onSelectSession: (Long) -> Unit,
    onNewSession: () -> Unit,
    onDeleteSession: (Long) -> Unit,
    onSendPrompt: (String) -> Unit,
    onVoiceCommandClick: () -> Unit,
    onToggleLiveVoice: () -> Unit,
    modifier: Modifier = Modifier
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, streamingReply) {
        val total = messages.size + if (streamingReply.isNotBlank()) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    val starterPrompts = listOf(
        "Set an alarm for 07:00 AM",
        "Open YouTube and search lo-fi",
        "मेरा बैटरी और सिस्टम स्टेटस बताओ",
        "آج کے نوٹیفیکیشن پڑھ کر سنائیں",
        "Remember that my home city is Mumbai",
        "Navigate to nearest coffee shop on Maps"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // Session Bar + New Channel + Live Voice Quick Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(sessions, key = { it.id }) { session ->
                    FilterChip(
                        selected = session.id == activeSessionId,
                        onClick = { onSelectSession(session.id) },
                        label = {
                            Text(
                                text = session.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 130.dp)
                            )
                        },
                        trailingIcon = if (sessions.size > 1) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.cd_delete_item),
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { onDeleteSession(session.id) }
                                )
                            }
                        } else null
                    )
                }
            }
            IconButton(
                onClick = onNewSession,
                modifier = Modifier.testTag("new_session_button")
            ) {
                Icon(
                    imageVector = Icons.Default.AddComment,
                    contentDescription = stringResource(R.string.cd_new_session),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(
                onClick = onToggleLiveVoice,
                modifier = Modifier.testTag("comms_live_voice_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Waves,
                    contentDescription = "Toggle Gemini Live Voice",
                    tint = if (liveVoiceState is LiveVoiceState.Active) EmeraldOnline else MaterialTheme.colorScheme.secondary
                )
            }
        }

        if (liveVoiceState is LiveVoiceState.Active) {
            Spacer(modifier = Modifier.height(6.dp))
            HudGlassCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = EmeraldOnline.copy(alpha = 0.6f)
            ) {
                Text(
                    text = "GEMINI LIVE VOICE ACTIVE (${liveVoiceState.voiceName}) — Speak naturally anytime.",
                    style = MaterialTheme.typography.labelMedium,
                    color = EmeraldOnline
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Chat Stream
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 6.dp)
        ) {
            if (messages.isEmpty() && !isThinking) {
                item {
                    HudGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = ReactorCyan.copy(alpha = 0.4f)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "COMMS CHANNEL READY",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Speak or type in English, Hindi, or Urdu. Ask JARVIS questions, control phone apps, draft messages, or save personal preferences.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(starterPrompts) { suggestion ->
                                AssistChip(
                                    onClick = { onSendPrompt(suggestion) },
                                    label = { Text(suggestion, maxLines = 1) },
                                    colors = AssistChipDefaults.assistChipColors(
                                        labelColor = MaterialTheme.colorScheme.onSurface
                                    )
                                )
                            }
                        }
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                ChatBubbleItem(message = msg)
            }

            if (isThinking) {
                item {
                    HudGlassCard(
                        modifier = Modifier.fillMaxWidth(0.9f),
                        borderColor = ReactorCyan.copy(alpha = 0.6f)
                    ) {
                        Text(
                            text = "JARVIS // COMPUTING",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        if (streamingReply.isNotBlank()) {
                            Text(
                                text = streamingReply,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Command Input Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledIconButton(
                onClick = onVoiceCommandClick,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("comms_mic_button"),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (isListeningStt) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    contentColor = if (isListeningStt) CriticalCrimson else MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(
                    imageVector = if (isListeningStt) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = stringResource(R.string.cd_voice_input)
                )
            }

            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier
                    .weight(1f)
                    .testTag("comms_command_input"),
                placeholder = {
                    Text(
                        text = if (isListeningStt) "Listening..." else "Command JARVIS (EN / HI / UR)...",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (inputText.isNotBlank()) {
                            onSendPrompt(inputText)
                            inputText = ""
                        }
                    }
                )
            )

            FilledIconButton(
                onClick = {
                    if (inputText.isNotBlank()) {
                        onSendPrompt(inputText)
                        inputText = ""
                    }
                },
                enabled = inputText.isNotBlank() && !isThinking,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("comms_send_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = stringResource(R.string.cd_send_command)
                )
            }
        }
    }
}

@Composable
private fun ChatBubbleItem(message: ChatMessageEntity) {
    val isUser = message.sender == "USER"
    val isSystem = message.sender == "SYSTEM"

    val alignment = when {
        isUser -> Alignment.End
        else -> Alignment.Start
    }
    val bubbleColor = when {
        isUser -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        isSystem -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
    }
    val borderColor = when {
        isUser -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        isSystem -> CriticalCrimson.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.outline
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = alignment
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 320.dp),
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            color = bubbleColor,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isUser) "COMMANDER" else if (isSystem) "SYSTEM" else "J.A.R.V.I.S.",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSystem) CriticalCrimson else MaterialTheme.colorScheme.primary
                    )
                    if (!isUser && !isSystem) {
                        Text(
                            text = message.detectedLanguage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (!message.actionSummary.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val badgeColor = when (message.actionStatus) {
                        "EXECUTED" -> EmeraldOnline
                        "PENDING_CONFIRMATION", "PERMISSION REQUIRED", "APPLICATION NOT INSTALLED" -> TacticalAmber
                        "CANCELLED" -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> CriticalCrimson
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = badgeColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "${message.actionStatus}: ${message.actionSummary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
