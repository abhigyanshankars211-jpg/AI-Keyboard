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
        val selectedViewEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED
        val longPressEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        val quotedReplyChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        if (!selectionEvent && !selectedViewEvent && !longPressEvent && !quotedReplyChange) return

        val source = event.source ?: return
        try {
            if (source.isPassword) return

            val directText = source.text?.toString().orEmpty()
            val candidates = mutableListOf<String>()
            val captureType: String

            if (selectionEvent || selectedViewEvent) {
                // Both selection-changed and selected events can be emitted by
                // different Android text widgets. Never substitute the whole
                // message when a precise highlighted range is unavailable.
                val start = event.fromIndex.takeIf { it >= 0 } ?: source.textSelectionStart
                val end = event.toIndex.takeIf { it >= 0 } ?: source.textSelectionEnd
                if (start < 0 || end <= start || end > directText.length) return
                candidates.add(directText.substring(start, end))
                captureType = "selection"
            } else if (longPressEvent) {
                // WhatsApp and several chat apps expose the pressed bubble rather
                // than a text-selection range. Prefer text on the event node; if
                // it is a wrapper, inspect only its bounded local subtree/ancestors.
                if (source.isEditable) return
                val direct = directText.ifBlank {
                    source.contentDescription?.toString().orEmpty()
                }.trim()
                if (direct.isNotBlank()) {
                    candidates.add(direct)
                } else {
                    collectLongPressedNodeText(source, candidates)
                }
                captureType = "long_press"
            } else {
                // Some apps report the composer (an editable node) as the source
                // when a quoted-reply preview appears. In that case inspect only
                // the immediately preceding sibling in the composer container:
                // this is where native reply previews are commonly exposed.
                // Never inspect the window root, later siblings, or chat history.
                if (source.isEditable) {
                    collectImmediateReplyPreviewSibling(source, candidates)
                } else {
                    collectNodeText(source, candidates, depth = 0, visited = intArrayOf(0))
                }
                captureType = "reply_preview"
            }

            val message = candidates
                .map { it.replace(Regex("\\s+"), " ").trim() }
                .filter { it.length in 1..5000 }
                .distinct()
                .maxByOrNull { it.length }
                ?: return

            val prefs = getSharedPreferences("ai_keyboard_accessibility", MODE_PRIVATE)
            val previousType = prefs.getString("capture_type", "").orEmpty()
            val previousAt = prefs.getLong("captured_at", 0L)
            val previousIsFreshSelection = previousType == "selection" &&
                System.currentTimeMillis() - previousAt in 0L..120_000L
            // Once exact highlighted text is captured, ignore subsequent generic
            // long-press/reply-preview events. They often expose a neighbouring
            // message or the composer rather than the highlighted substring.
            if (previousIsFreshSelection && captureType != "selection") return

            prefs.edit()
                .putString("selected_message", message)
                .putString("capture_type", captureType)
                .putLong("captured_at", System.currentTimeMillis())
                .putString("source_package", event.packageName?.toString().orEmpty())
                .apply()
        } catch (_: Exception) {
            // Apps may intentionally expose no selected/quoted text to accessibility.
        } finally {
            source.recycle()
        }
    }

    /**
     * Some chat apps report a non-text wrapper for TYPE_VIEW_LONG_CLICKED.
     * Inspect only that node and at most two parent levels, never the window root.
     */
    private fun collectLongPressedNodeText(
        source: AccessibilityNodeInfo,
        output: MutableList<String>
    ) {
        collectNodeText(source, output, depth = 0, visited = intArrayOf(0))
        if (output.isNotEmpty()) return

        var current: AccessibilityNodeInfo? = source.parent
        var levels = 0
        try {
            while (current != null && levels < 2 && output.isEmpty()) {
                collectNodeText(current, output, depth = 0, visited = intArrayOf(0))
                val next = if (output.isEmpty()) current.parent else null
                current.recycle()
                current = next
                levels++
            }
        } finally {
            current?.recycle()
        }
    }

    /**
     * When the changed node is the composer, inspect only its immediately
     * preceding sibling (the native quoted-reply preview in common layouts).
     */
    private fun collectImmediateReplyPreviewSibling(
        editableSource: AccessibilityNodeInfo,
        output: MutableList<String>
    ) {
        val parent = editableSource.parent ?: return
        try {
            var editableIndex = -1
            for (index in 0 until parent.childCount) {
                val child = parent.getChild(index) ?: continue
                try {
                    if (child.isEditable) {
                        editableIndex = index
                        break
                    }
                } finally {
                    child.recycle()
                }
            }
            if (editableIndex <= 0) return
            val preview = parent.getChild(editableIndex - 1) ?: return
            try {
                if (!preview.isEditable && !preview.isPassword) {
                    collectNodeText(preview, output, depth = 0, visited = intArrayOf(0))
                }
            } finally {
                preview.recycle()
            }
        } finally {
            parent.recycle()
        }
    }

    /** Bounded traversal of one event node or one reply-preview sibling; never the window root. */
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
