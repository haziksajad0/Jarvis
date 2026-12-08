package com.example

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.ai.JarvisCommandAction
import com.example.data.JarvisRepository
import com.example.data.db.JarvisDatabase
import com.example.data.preferences.JarvisPreferencesRepository
import com.example.device.ConnectivityController
import com.example.device.JarvisCommandExecutor
import com.example.security.configureAppCheck
import com.example.ui.theme.JarvisAiTheme
import com.example.ui.theme.ReactorCyan
import kotlinx.coroutines.launch

/**
 * Wakes the display when a voice command arrives while the phone screen is off/locked,
 * requests Android's official secure unlock (Fingerprint / Face / PIN via KeyguardManager),
 * and immediately executes the queued command (e.g., opening Instagram) once unlocked.
 *
 * Note: Android 15 strictly forbids apps from storing or auto-typing lockscreen PINs.
 */
class JarvisWakeUnlockActivity : ComponentActivity() {

    private var statusMessage by mutableStateOf("Waiting for you to unlock your phone...")
    private var commandSummary by mutableStateOf("")
    private var pendingAction: JarvisCommandAction? = null
    private var executedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureAppCheck(this, intent)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val actionJson = intent?.getStringExtra(EXTRA_ACTION_JSON)
        pendingAction = JarvisCommandAction.fromJsonString(actionJson)
        commandSummary = pendingAction?.summary?.ifBlank { "Execute voice command" }
            ?: intent?.getStringExtra(EXTRA_SUMMARY).orEmpty().ifBlank { "Jarvis Command Ready" }

        setContent {
            JarvisAiTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                        border = BorderStroke(1.2.dp, ReactorCyan.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "JARVIS VOICE COMMAND",
                                style = MaterialTheme.typography.labelLarge,
                                color = ReactorCyan
                            )
                            Text(
                                text = commandSummary,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = statusMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Button(
                                onClick = { requestSecureUnlockAndExecute() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Unlock & Run Command")
                            }
                            OutlinedButton(
                                onClick = { finish() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Cancel")
                            }
                        }
                    }
                }
            }
        }

        requestSecureUnlockAndExecute()
    }

    private fun requestSecureUnlockAndExecute() {
        val action = pendingAction
        if (action == null) {
            finish()
            return
        }
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km != null && km.isKeyguardLocked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            statusMessage = "Please unlock with Fingerprint, Face, or PIN to continue."
            km.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        executeQueuedAction(action)
                    }

                    override fun onDismissCancelled() {
                        statusMessage = "Unlock cancelled. Tap 'Unlock & Run Command' to retry."
                    }

                    override fun onDismissError() {
                        statusMessage = "Could not dismiss lockscreen. Please unlock manually."
                    }
                }
            )
        } else {
            executeQueuedAction(action)
        }
    }

    private fun executeQueuedAction(action: JarvisCommandAction) {
        if (executedOnce) return
        executedOnce = true
        statusMessage = "Executing: ${action.summary}..."
        lifecycleScope.launch {
            val repo = JarvisRepository(
                database = JarvisDatabase.getInstance(applicationContext),
                preferences = JarvisPreferencesRepository(applicationContext)
            )
            val connectivity = ConnectivityController(applicationContext)
            val executor = JarvisCommandExecutor(applicationContext, connectivity)
            try {
                val endpoints = repo.getAllSmartHomeEndpointsSync()
                val outcome = executor.execute(action, endpoints)
                repo.logExecution(
                    actionType = action.type.name,
                    summary = "[Unlocked] ${outcome.message}",
                    status = outcome.status.displayLabel
                )
            } finally {
                connectivity.release()
            }
            finish()
        }
    }

    companion object {
        const val EXTRA_ACTION_JSON = "com.example.EXTRA_ACTION_JSON"
        const val EXTRA_SUMMARY = "com.example.EXTRA_SUMMARY"

        fun createIntent(context: Context, action: JarvisCommandAction): Intent {
            return Intent(context, JarvisWakeUnlockActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                putExtra(EXTRA_ACTION_JSON, action.toJsonString())
                putExtra(EXTRA_SUMMARY, action.summary)
            }
        }
    }
}
