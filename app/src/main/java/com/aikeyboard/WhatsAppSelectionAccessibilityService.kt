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

        val source = event.source
        val eventText = event.text.joinToString(" ").trim()
        try {
            if (event.isPassword || source?.isPassword == true) return

            val directText = source?.text?.toString().orEmpty()
            val eventTexts = event.text.map { it?.toString().orEmpty() }
                .filter { it.isNotBlank() }
            val nodeText = directText.ifBlank { eventTexts.firstOrNull().orEmpty() }
            val candidates = mutableListOf<String>()
            val captureType: String

            if (selectionEvent || selectedViewEvent) {
                // Selection offsets are reported relative to the text carried
                // by the accessibility event on many Android views. Prefer that
                // exact event payload when it contains the requested range;
                // otherwise use the source node's text. This avoids dropping a
                // valid selection when source.text is stale or differs from
                // event.text (a common cross-app accessibility inconsistency).
                var start = event.fromIndex.takeIf { it >= 0 } ?: -1
                var end = event.toIndex.takeIf { it >= 0 } ?: -1
                if (start < 0 || end <= start) {
                    start = source?.textSelectionStart ?: -1
                    end = source?.textSelectionEnd ?: -1
                }
                if (start < 0 || end <= start) return

                val selectedRange = eventTexts.firstOrNull { end <= it.length }
                    ?.substring(start, end)
                    ?: directText.takeIf { end <= it.length }?.substring(start, end)
                    ?: return
                if (selectedRange.isBlank()) return
                candidates.add(selectedRange)
                captureType = "selection"
            } else if (longPressEvent) {
                // A long-click event is itself explicit user intent. If Android
                // omits its source node, use only text attached to that event.
                if (source?.isEditable == true) return
                val direct = nodeText.ifBlank {
                    source?.contentDescription?.toString().orEmpty()
                }.trim()
                if (direct.isNotBlank()) {
                    candidates.add(direct)
                } else if (source != null) {
                    collectLongPressedNodeText(source, candidates)
                }
                captureType = "long_press"
            } else {
                // Some apps report the composer (an editable node) as the source
                // when a quoted-reply preview appears. In that case inspect only
                // the immediately preceding sibling in the composer container:
                // this is where native reply previews are commonly exposed.
                // Never inspect the window root, later siblings, or chat history.
                if (source == null) return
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
            source?.recycle()
        }
    }

    /**
     * Some chat apps report a non-text wrapper for TYPE_VIEW_LONG_CLICKED.
     * Inspect only the pressed node's own bounded subtree. Do not walk to
     * parents, where unrelated conversation messages could be exposed.
     */
    private fun collectLongPressedNodeText(
        source: AccessibilityNodeInfo,
        output: MutableList<String>
    ) {
        collectNodeText(source, output, depth = 0, visited = intArrayOf(0))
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
