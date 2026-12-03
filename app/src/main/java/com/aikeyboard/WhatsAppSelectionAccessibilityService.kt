package com.aikeyboard

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Cross-app Smart Reply context helper.
 * Captures explicit selections/long-presses, and quoted-message preview text
 * exposed by an app after its native swipe-to-reply gesture.
 * It never traverses the active window or reads conversation history.
 */
class WhatsAppSelectionAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val selectionEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
        val longPressEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        val selectedViewEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED
        val quotedReplyChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        if (!selectionEvent && !longPressEvent && !selectedViewEvent && !quotedReplyChange) return

        val source = event.source ?: return
        try {
            if (source.isPassword || source.isEditable) return

            val candidates = mutableListOf<String>()
            val directText = source.text?.toString()?.trim().orEmpty()
            if (directText.isNotBlank()) candidates.add(directText)
            val description = source.contentDescription?.toString()?.trim().orEmpty()
            if (description.isNotBlank()) candidates.add(description)
            event.text.mapNotNull { it?.toString()?.trim() }
                .filter { it.isNotBlank() }
                .forEach(candidates::add)

            if (selectionEvent) {
                val start = event.fromIndex.takeIf { it >= 0 } ?: source.textSelectionStart
                val end = event.toIndex.takeIf { it >= 0 } ?: source.textSelectionEnd
                if (start >= 0 && end > start && end <= directText.length) {
                    candidates.add(directText.substring(start, end).trim())
                }
            } else {
                // A swipe-to-reply gesture commonly inserts a quoted-message preview
                // beside the composer. Read only this changed node's bounded subtree,
                // skipping editable fields so the user's draft is never captured.
                collectNodeText(source, candidates, depth = 0, visited = intArrayOf(0))
            }

            val message = candidates
                .map { it.replace(Regex("\\s+"), " ").trim() }
                .filter { it.length in 2..5000 }
                .distinct()
                .maxByOrNull { it.length }
                ?: return

            getSharedPreferences("ai_keyboard_accessibility", MODE_PRIVATE)
                .edit()
                .putString("selected_message", message)
                .putLong("captured_at", System.currentTimeMillis())
                .putString("source_package", event.packageName?.toString().orEmpty())
                .apply()
        } catch (_: Exception) {
            // Apps may intentionally expose no selected/quoted text to accessibility.
        } finally {
            source.recycle()
        }
    }

    /** Bounded traversal of the event's changed/selected node only; never the window root. */
    private fun collectNodeText(
        node: AccessibilityNodeInfo,
        output: MutableList<String>,
        depth: Int,
        visited: IntArray
    ) {
        if (depth > 3 || visited[0] >= 24 || node.isPassword || node.isEditable) return
        visited[0]++

        node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(output::add)
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(output::add)

        for (index in 0 until node.childCount) {
            if (visited[0] >= 24) break
            val child = node.getChild(index) ?: continue
            try {
                collectNodeText(child, output, depth + 1, visited)
            } finally {
                child.recycle()
            }
        }
    }

    override fun onInterrupt() = Unit
}
