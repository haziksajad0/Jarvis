package com.example.device

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "JarvisAccessibility"

data class ActiveScreenSnapshot(
    val packageName: String = "",
    val visibleTexts: List<String> = emptyList(),
    val clickableLabels: List<String> = emptyList(),
    val updatedAtMs: Long = 0L
) {
    fun toCompactSummary(): String {
        if (packageName.isBlank() && visibleTexts.isEmpty()) {
            return "No active screen context captured yet."
        }
        val app = packageName.substringAfterLast('.').ifBlank { packageName }
        val textPreview = visibleTexts.take(10).joinToString(" | ")
        val actionsPreview = clickableLabels.take(8).joinToString(", ")
        return buildString {
            append("Active app: $app ($packageName)")
            if (textPreview.isNotBlank()) append(". Visible text: $textPreview")
            if (actionsPreview.isNotBlank()) append(". Interactive elements: $actionsPreview")
        }
    }
}

object JarvisAccessibilityBridge {
    @Volatile
    private var serviceInstance: JarvisAccessibilityService? = null

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _screenSnapshot = MutableStateFlow(ActiveScreenSnapshot())
    val screenSnapshot: StateFlow<ActiveScreenSnapshot> = _screenSnapshot.asStateFlow()

    internal fun attach(service: JarvisAccessibilityService) {
        serviceInstance = service
        _isConnected.value = true
    }

    internal fun detach(service: JarvisAccessibilityService) {
        if (serviceInstance === service) {
            serviceInstance = null
        }
        _isConnected.value = false
    }

    internal fun updateSnapshot(snapshot: ActiveScreenSnapshot) {
        _screenSnapshot.value = snapshot
    }

    fun isServiceActive(): Boolean = serviceInstance != null && _isConnected.value

    fun readCurrentScreenNow(): ActiveScreenSnapshot? {
        val svc = serviceInstance ?: return null
        return svc.captureCurrentScreen()?.also { _screenSnapshot.value = it }
    }

    fun performNavigation(actionName: String): Pair<Boolean, String> {
        val svc = serviceInstance
            ?: return false to "Accessibility Service is not enabled."
        val globalAction = when (actionName.uppercase()) {
            "BACK" -> AccessibilityService.GLOBAL_ACTION_BACK
            "HOME" -> AccessibilityService.GLOBAL_ACTION_HOME
            "RECENTS", "RECENT_APPS", "OVERVIEW" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS", "NOTIFICATION_SHADE" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "QUICK_SETTINGS" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            "SCREENSHOT" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT
                } else {
                    return false to "Take Screenshot accessibility action requires Android 9+."
                }
            }
            else -> return false to "Unsupported screen navigation action: $actionName"
        }
        val ok = runCatching { svc.performGlobalAction(globalAction) }.getOrDefault(false)
        return if (ok) {
            true to "Executed Android system navigation: ${actionName.uppercase()}."
        } else {
            false to "Android rejected global navigation action: ${actionName.uppercase()}."
        }
    }

    fun clickVisibleElement(labelQuery: String): Pair<Boolean, String> {
        val svc = serviceInstance
            ?: return false to "Accessibility Service is not enabled."
        val query = labelQuery.trim()
        if (query.isBlank()) {
            return false to "Specify which visible element to tap."
        }
        return svc.clickElementByText(query)
    }

    fun scrollCurrentScreen(direction: String): Pair<Boolean, String> {
        val svc = serviceInstance
            ?: return false to "Accessibility Service is not enabled."
        val forward = !direction.equals("UP", ignoreCase = true) &&
            !direction.equals("BACKWARD", ignoreCase = true)
        return svc.scrollActiveWindow(forward)
    }
}

class JarvisAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        JarvisAccessibilityBridge.attach(this)
        captureCurrentScreen()?.let { JarvisAccessibilityBridge.updateSnapshot(it) }
        Log.d(TAG, "JarvisAccessibilityService connected.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        // Avoid noisy self-loops while still tracking external Android screens cleanly
        if (pkg.isNotBlank()) {
            captureCurrentScreen(pkg)?.let { JarvisAccessibilityBridge.updateSnapshot(it) }
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "JarvisAccessibilityService interrupted by system.")
    }

    override fun onDestroy() {
        JarvisAccessibilityBridge.detach(this)
        super.onDestroy()
    }

    internal fun captureCurrentScreen(fallbackPackage: String = ""): ActiveScreenSnapshot? {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return null
        val texts = LinkedHashSet<String>()
        val clickables = LinkedHashSet<String>()
        val pkg = root.packageName?.toString().orEmpty().ifBlank { fallbackPackage }

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 14 || texts.size >= 30) return
            val label = node.text?.toString()?.trim().orEmpty()
                .ifBlank { node.contentDescription?.toString()?.trim().orEmpty() }
            if (label.isNotBlank() && label.length <= 120) {
                texts.add(label)
                if (node.isClickable) {
                    clickables.add(label)
                }
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChild(i), depth + 1)
            }
        }

        traverse(root, 0)
        return ActiveScreenSnapshot(
            packageName = pkg,
            visibleTexts = texts.toList(),
            clickableLabels = clickables.toList(),
            updatedAtMs = System.currentTimeMillis()
        )
    }

    internal fun clickElementByText(query: String): Pair<Boolean, String> {
        val root = runCatching { rootInActiveWindow }.getOrNull()
            ?: return false to "Could not inspect the active Android window."

        val directMatches = runCatching { root.findAccessibilityNodeInfosByText(query) }
            .getOrDefault(emptyList())

        for (node in directMatches) {
            val clickableTarget = findClickableAncestor(node)
            if (clickableTarget != null && clickableTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true to "Clicked \"$query\" on the active screen."
            }
        }

        // Fallback search by contentDescription
        val descMatch = findNodeByContentDescription(root, query)
        if (descMatch != null) {
            val clickableTarget = findClickableAncestor(descMatch)
            if (clickableTarget != null && clickableTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true to "Clicked \"$query\" via content description."
            }
        }

        return false to "No clickable element matching \"$query\" found on the current screen."
    }

    internal fun scrollActiveWindow(forward: Boolean): Pair<Boolean, String> {
        val root = runCatching { rootInActiveWindow }.getOrNull()
            ?: return false to "Could not inspect the active Android window."
        val scrollable = findScrollableNode(root)
            ?: return false to "No scrollable container found on the current screen."
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val ok = scrollable.performAction(action)
        val dirLabel = if (forward) "down" else "up"
        return if (ok) {
            true to "Scrolled $dirLabel on the active screen."
        } else {
            false to "Could not scroll $dirLabel further on the active screen."
        }
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var current = node
        var hops = 0
        while (current != null && hops < 6) {
            if (current.isClickable && current.isEnabled) return current
            current = current.parent
            hops++
        }
        return null
    }

    private fun findNodeByContentDescription(
        node: AccessibilityNodeInfo?,
        query: String,
        depth: Int = 0
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        val cd = node.contentDescription?.toString().orEmpty()
        if (cd.contains(query, ignoreCase = true)) return node
        for (i in 0 until node.childCount) {
            val found = findNodeByContentDescription(node.getChild(i), query, depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val found = findScrollableNode(node.getChild(i), depth + 1)
            if (found != null) return found
        }
        return null
    }
}
