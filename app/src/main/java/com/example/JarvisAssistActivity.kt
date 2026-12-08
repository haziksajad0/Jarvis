package com.example

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.device.JarvisAccessibilityBridge
import com.example.security.configureAppCheck
import com.example.ui.components.ActionAuthorizationDialog
import com.example.ui.components.HudStatusDot
import com.example.ui.components.MemoryApprovalDialog
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.JarvisAiTheme
import com.example.ui.theme.ReactorCyan
import com.example.ui.theme.TacticalAmber
import com.example.viewmodel.CoreVisualState
import com.example.viewmodel.JarvisViewModel

/**
 * Floating translucent Android Digital Assistant bottom sheet triggered by:
 * - Android ACTION_ASSIST / ACTION_VOICE_COMMAND (system assistant gesture / power button hold)
 * - JarvisQuickTileService from the Android Quick Settings shade
 *
 * Operates as a lightweight assistant overlay on top of the user's current app rather than a full-screen phone UI.
 */
class JarvisAssistActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val autoListen = intent?.getBooleanExtra(EXTRA_AUTO_LISTEN, false) == true ||
            intent?.action == Intent.ACTION_ASSIST ||
            intent?.action == Intent.ACTION_VOICE_COMMAND

        setContent {
            JarvisAiTheme {
                JarvisAssistOverlayContent(
                    autoListen = autoListen,
                    onDismiss = { finish() },
                    onExpandFullApp = {
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                        )
                        finish()
                    }
                )
            }
        }
    }

    companion object {
        const val EXTRA_AUTO_LISTEN = "com.example.EXTRA_AUTO_LISTEN"
    }
}

@Composable
private fun JarvisAssistOverlayContent(
    autoListen: Boolean,
    onDismiss: () -> Unit,
    onExpandFullApp: () -> Unit,
    viewModel: JarvisViewModel = viewModel()
) {
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val coreState by viewModel.coreVisualState.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val messages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val isThinking by viewModel.isThinking.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val isMicrophoneActive by viewModel.isMicrophoneActive.collectAsStateWithLifecycle()
    val pendingAction by viewModel.pendingAction.collectAsStateWithLifecycle()
    val pendingMemory by viewModel.pendingMemory.collectAsStateWithLifecycle()
    val banner by viewModel.banner.collectAsStateWithLifecycle()

    var commandInput by remember { mutableStateOf("") }
    var triggeredAutoListen by remember { mutableStateOf(false) }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
    }

    LaunchedEffect(autoListen, telemetry.permissions.recordAudio) {
        if (autoListen && !triggeredAutoListen && telemetry.permissions.recordAudio) {
            triggeredAutoListen = true
            viewModel.startClassicVoiceCapture()
        }
    }

    val latestAssistantText = remember(messages, streamingReply, isThinking) {
        when {
            streamingReply.isNotBlank() -> streamingReply
            isThinking -> "Processing your command..."
            else -> messages.lastOrNull { it.sender == "JARVIS" }?.text
                ?: "How can I help with your phone?"
        }
    }

    val statusColor = when (coreState) {
        CoreVisualState.LISTENING, CoreVisualState.LIVE_ACTIVE -> EmeraldOnline
        CoreVisualState.THINKING, CoreVisualState.AWAITING_AUTH -> TacticalAmber
        else -> ReactorCyan
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ComposeColor.Black.copy(alpha = 0.25f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    viewModel.stopAllVoiceActivity()
                    onDismiss()
                }
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { /* consume clicks inside sheet */ }
                ),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            border = BorderStroke(1.2.dp, ReactorCyan.copy(alpha = 0.55f)),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HudStatusDot(
                            color = statusColor,
                            label = if (isMicrophoneActive) "JARVIS LISTENING" else "JARVIS ASSISTANT"
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onExpandFullApp,
                            modifier = Modifier.testTag("assist_expand_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInFull,
                                contentDescription = "Open full Jarvis app",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                viewModel.stopAllVoiceActivity()
                                onDismiss()
                            },
                            modifier = Modifier.testTag("assist_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss Jarvis overlay",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Active screen context indicator if Accessibility is enabled
                if (telemetry.permissions.accessibilityService && JarvisAccessibilityBridge.isServiceActive()) {
                    Text(
                        text = "Screen context connected",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldOnline
                    )
                }

                // Live transcript or latest response
                if (partialTranscript.isNotBlank()) {
                    Text(
                        text = "\"$partialTranscript\"",
                        style = MaterialTheme.typography.titleMedium,
                        color = ReactorCyan,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = latestAssistantText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                banner?.let { b ->
                    Text(
                        text = b.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (b.isError) MaterialTheme.colorScheme.error else TacticalAmber,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                // Voice + Text Command Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isMicrophoneActive) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        border = BorderStroke(1.dp, statusColor),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("assist_mic_button")
                            .clickable {
                                if (!telemetry.permissions.recordAudio) {
                                    val perms = buildList {
                                        add(Manifest.permission.RECORD_AUDIO)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            add(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    }.toTypedArray()
                                    micPermLauncher.launch(perms)
                                } else if (isMicrophoneActive) {
                                    viewModel.stopAllVoiceActivity()
                                } else {
                                    viewModel.startClassicVoiceCapture()
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isMicrophoneActive) Icons.Default.StopCircle else Icons.Default.Mic,
                                contentDescription = stringResource(R.string.cd_voice_input),
                                tint = if (isMicrophoneActive) MaterialTheme.colorScheme.error else ReactorCyan,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = commandInput,
                        onValueChange = { commandInput = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.assist_overlay_hint),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (commandInput.isNotBlank()) {
                                    viewModel.sendUserPrompt(commandInput)
                                    commandInput = ""
                                }
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("assist_command_input")
                    )

                    IconButton(
                        onClick = {
                            if (commandInput.isNotBlank()) {
                                viewModel.sendUserPrompt(commandInput)
                                commandInput = ""
                            }
                        },
                        enabled = commandInput.isNotBlank(),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("assist_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.cd_send_command),
                            tint = if (commandInput.isNotBlank()) ReactorCyan else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    pendingAction?.let { pending ->
        ActionAuthorizationDialog(
            pending = pending,
            onApprove = viewModel::approvePendingAction,
            onCancel = viewModel::cancelPendingAction
        )
    }

    pendingMemory?.let { proposal ->
        MemoryApprovalDialog(
            proposal = proposal,
            onApprove = viewModel::approvePendingMemory,
            onDismiss = viewModel::dismissPendingMemory
        )
    }
}
