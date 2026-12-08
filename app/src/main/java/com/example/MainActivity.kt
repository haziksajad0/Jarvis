package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.data.preferences.JarvisPreferencesRepository
import com.example.security.configureAppCheck
import com.example.ui.JarvisApp
import com.example.ui.theme.JarvisAiTheme
import com.example.voice.JarvisVoiceService
import com.example.voice.VoiceServiceBus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModel creation
        configureAppCheck(this, intent)

        // STEP 2: Full edge-to-edge dark HUD system bars
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        handleResumeWakeIntent(intent)

        // STEP 3: Render Jarvis AI HUD
        setContent {
            JarvisAiTheme {
                JarvisApp()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleResumeWakeIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        VoiceServiceBus.setUiForeground(true)
    }

    override fun onPause() {
        VoiceServiceBus.setUiForeground(false)
        super.onPause()
    }

    private fun handleResumeWakeIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_RESUME_WAKE_SERVICE, false) == true) {
            lifecycleScope.launch {
                val settings = JarvisPreferencesRepository(applicationContext).settingsFlow.first()
                JarvisVoiceService.startWakeWordListening(applicationContext, settings.wakeWord)
            }
        }
    }

    companion object {
        const val EXTRA_RESUME_WAKE_SERVICE = "com.example.EXTRA_RESUME_WAKE_SERVICE"
    }
}
