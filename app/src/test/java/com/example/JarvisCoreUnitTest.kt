package com.example

import com.example.ai.JarvisActionType
import com.example.ai.JarvisCommandAction
import com.example.device.ActionExecutionStatus
import com.example.device.ActiveScreenSnapshot
import com.example.device.JarvisAccessibilityBridge
import com.example.voice.VoiceServiceBus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisCoreUnitTest {

    @Test
    fun sensitiveActionsAlwaysRequireUserConfirmation() {
        assertTrue(JarvisActionType.MAKE_CALL.requiresConfirmation)
        assertTrue(JarvisActionType.PREPARE_SMS.requiresConfirmation)
        assertTrue(JarvisActionType.SEND_WHATSAPP.requiresConfirmation)
        assertTrue(JarvisActionType.SEND_EMAIL.requiresConfirmation)
        assertTrue(JarvisActionType.CLICK_ON_SCREEN.requiresConfirmation)
        assertTrue(JarvisActionType.SMART_HOME_CONTROL.requiresConfirmation)

        assertFalse(JarvisActionType.OPEN_APP.requiresConfirmation)
        assertFalse(JarvisActionType.OPEN_CAMERA.requiresConfirmation)
        assertFalse(JarvisActionType.OPEN_CONTACTS.requiresConfirmation)
        assertFalse(JarvisActionType.NAVIGATE_SCREEN.requiresConfirmation)
    }

    @Test
    fun actionExecutionStatusesUseTruthfulLabels() {
        assertEquals("EXECUTED", ActionExecutionStatus.EXECUTED.displayLabel)
        assertEquals("FAILED", ActionExecutionStatus.FAILED.displayLabel)
        assertEquals("PERMISSION REQUIRED", ActionExecutionStatus.PERMISSION_REQUIRED.displayLabel)
        assertEquals("APPLICATION NOT INSTALLED", ActionExecutionStatus.APPLICATION_NOT_INSTALLED.displayLabel)
        assertEquals("CANCELLED", ActionExecutionStatus.CANCELLED.displayLabel)
    }

    @Test
    fun actionTypeParsingHandlesCaseWhitespaceAndUnknownValues() {
        assertEquals(JarvisActionType.SEND_WHATSAPP, JarvisActionType.fromString("send_whatsapp"))
        assertEquals(JarvisActionType.NAVIGATE_SCREEN, JarvisActionType.fromString("  NAVIGATE_SCREEN  "))
        assertEquals(JarvisActionType.READ_CURRENT_SCREEN, JarvisActionType.fromString("read_current_screen"))
        assertEquals(JarvisActionType.CLICK_ON_SCREEN, JarvisActionType.fromString("CLICK_ON_SCREEN"))
        assertEquals(JarvisActionType.SCROLL_SCREEN, JarvisActionType.fromString("scroll_screen"))
        assertEquals(JarvisActionType.OPEN_CONTACTS, JarvisActionType.fromString("open_contacts"))
        assertEquals(JarvisActionType.CONNECT_WIFI, JarvisActionType.fromString("connect_wifi"))
        assertEquals(JarvisActionType.CONNECT_BLUETOOTH, JarvisActionType.fromString("CONNECT_BLUETOOTH"))
        assertEquals(JarvisActionType.SCAN_BLUETOOTH, JarvisActionType.fromString("scan_bluetooth"))
        assertEquals(JarvisActionType.READ_HARDWARE_SENSORS, JarvisActionType.fromString("read_hardware_sensors"))
        assertEquals(JarvisActionType.NONE, JarvisActionType.fromString("UNKNOWN_ACTION"))
        assertEquals(JarvisActionType.NONE, JarvisActionType.fromString(""))
        assertEquals(JarvisActionType.NONE, JarvisActionType.fromString(null))

        val clickAction = JarvisCommandAction(
            type = JarvisActionType.CLICK_ON_SCREEN,
            target = "Send",
            summary = "Tap Send"
        )
        assertTrue(clickAction.requiresUserConfirmation)
        assertEquals("Send", clickAction.target)
    }

    @Test
    fun accessibilityBridgeReportsInactiveWhenNotConnected() {
        assertFalse(JarvisAccessibilityBridge.isServiceActive())
        val (navOk, navMsg) = JarvisAccessibilityBridge.performNavigation("HOME")
        assertFalse(navOk)
        assertTrue(navMsg.contains("not enabled", ignoreCase = true))

        val (clickOk, clickMsg) = JarvisAccessibilityBridge.clickVisibleElement("Send")
        assertFalse(clickOk)
        assertTrue(clickMsg.contains("not enabled", ignoreCase = true))

        val (scrollOk, _) = JarvisAccessibilityBridge.scrollCurrentScreen("DOWN")
        assertFalse(scrollOk)
    }

    @Test
    fun activeScreenSnapshotSummarizesVisibleContext() {
        val snap = ActiveScreenSnapshot(
            packageName = "com.whatsapp",
            visibleTexts = listOf("Chats", "Mom", "Search"),
            clickableLabels = listOf("Search", "New chat"),
            updatedAtMs = 12345L
        )
        val summary = snap.toCompactSummary()
        assertTrue(summary.contains("whatsapp"))
        assertTrue(summary.contains("Chats"))
        assertTrue(summary.contains("New chat"))
    }

    @Test
    fun voiceServiceBusStartsHonestlyInactive() {
        assertFalse(VoiceServiceBus.serviceRunning.value)
        assertFalse(VoiceServiceBus.microphoneActive.value)
    }
}
