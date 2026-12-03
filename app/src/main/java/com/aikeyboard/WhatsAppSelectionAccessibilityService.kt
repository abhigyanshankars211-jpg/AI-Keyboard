package com.aikeyboard

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Cross-app helper: stores only text explicitly selected, selected as a view,
 * or long-pressed by the user. It does not crawl windows or read conversations.
 */
class WhatsAppSelectionAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val accepted = event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED
        if (!accepted) return

        val source = event.source ?: return
        try {
            if (source.isPassword) return
            val fullText = source.text?.toString().orEmpty()
            val selected = if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) {
                val start = event.fromIndex.takeIf { it >= 0 } ?: source.textSelectionStart
                val end = event.toIndex.takeIf { it >= 0 } ?: source.textSelectionEnd
                if (start >= 0 && end > start && end <= fullText.length) {
                    fullText.substring(start, end).trim()
                } else ""
            } else {
                fullText.trim().ifBlank {
                    event.text.joinToString(" ").trim().ifBlank {
                        source.contentDescription?.toString()?.trim().orEmpty()
                    }
                }
            }
            if (selected.isBlank() || selected.length > 5000) return

            getSharedPreferences("ai_keyboard_accessibility", MODE_PRIVATE)
                .edit()
                .putString("selected_message", selected)
                .putLong("captured_at", System.currentTimeMillis())
                .putString("source_package", event.packageName?.toString().orEmpty())
                .apply()
        } catch (_: Exception) {
            // Some apps intentionally expose no selected text to accessibility.
        } finally {
            source.recycle()
        }
    }

    override fun onInterrupt() = Unit
}
