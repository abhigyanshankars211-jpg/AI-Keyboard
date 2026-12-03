package com.aikeyboard

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Captures text only from an explicitly long-pressed message or text selection.
 * It never scans the active window or reads entire conversations.
 */
class WhatsAppSelectionAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val isExplicitSelection =
            event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
        val isLongPressedMessage =
            event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        if (!isExplicitSelection && !isLongPressedMessage) return

        val source = event.source ?: return
        try {
            if (source.isPassword) return
            val nodeText = source.text?.toString().orEmpty()
            val selected = if (isExplicitSelection) {
                val start = event.fromIndex.takeIf { it >= 0 } ?: source.textSelectionStart
                val end = event.toIndex.takeIf { it >= 0 } ?: source.textSelectionEnd
                if (start < 0 || end <= start || end > nodeText.length) return
                nodeText.substring(start, end).trim()
            } else {
                // On chat apps, long-pressing a message often selects the message
                // bubble without generating a text-selection-changed event.
                nodeText.trim().ifBlank { source.contentDescription?.toString()?.trim().orEmpty() }
            }
            if (selected.isBlank() || selected.length > 5000) return

            getSharedPreferences("ai_keyboard_accessibility", MODE_PRIVATE)
                .edit()
                .putString("selected_message", selected)
                .putLong("captured_at", System.currentTimeMillis())
                .apply()
        } catch (_: Exception) {
            // Apps may expose no text for a selected message.
        } finally {
            source.recycle()
        }
    }

    override fun onInterrupt() = Unit
}
