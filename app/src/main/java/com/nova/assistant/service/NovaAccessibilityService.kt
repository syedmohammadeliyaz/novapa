package com.nova.assistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * The UI-automation engine. It can describe the current screen and perform
 * taps / typing / scrolling on whatever app is in the foreground — this is how
 * the assistant "reads the VLC playlist and plays a song", "opens a specific
 * mail in apps that have no API", etc.
 *
 * Exposed to the rest of the app through a static reference because Android owns
 * the service lifecycle.
 */
class NovaAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* passive */ }
    override fun onInterrupt() {}

    /** Foreground package name, or empty. */
    fun currentPackage(): String =
        rootInActiveWindow?.packageName?.toString().orEmpty()

    /** Flatten the visible screen into readable lines. */
    fun describeScreen(limit: Int = 25): List<String> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = mutableListOf<String>()
        collectText(root, out)
        return out.filter { it.isNotBlank() }.distinct().take(limit)
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null) return
        val label = node.text?.toString() ?: node.contentDescription?.toString()
        if (!label.isNullOrBlank()) out.add(label.trim())
        for (i in 0 until node.childCount) collectText(node.getChild(i), out)
    }

    /** Tap the first node whose text/desc contains [needle] (case-insensitive). */
    fun tapByText(needle: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val match = findNode(root) { n ->
            val t = (n.text ?: n.contentDescription)?.toString()?.lowercase()
            t != null && t.contains(needle.lowercase())
        } ?: return false

        // Prefer a clickable ancestor.
        var target: AccessibilityNodeInfo? = match
        while (target != null && !target.isClickable) target = target.parent
        return if (target != null && target.isClickable) {
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            val rect = Rect().also { match.getBoundsInScreen(it) }
            tapAt(rect.centerX().toFloat(), rect.centerY().toFloat())
        }
    }

    /** Type into the currently focused editable field. */
    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val field = findNode(root) { it.isEditable }
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return false
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text
            )
        }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scroll(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findNode(root) { it.isScrollable } ?: return false
        val action = if (forward)
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        else
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return scrollable.performAction(action)
    }

    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    private fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun findNode(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            findNode(node.getChild(i), predicate)?.let { return it }
        }
        return null
    }

    companion object {
        @Volatile
        var instance: NovaAccessibilityService? = null
            private set

        fun isReady(): Boolean = instance != null
    }
}
