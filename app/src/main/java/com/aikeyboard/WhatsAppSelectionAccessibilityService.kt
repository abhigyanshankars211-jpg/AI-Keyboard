package com.aikeyboard

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Optional, user-enabled helper. Across apps, captures only an explicitly selected
 * text range exposed by Android. It does not walk the view tree or read whole screens.
 */
class WhatsAppSelectionAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return

        val source = event.source ?: return
        try {
            if (source.isPassword) return
            val text = source.text?.toString() ?: return
            val start = event.fromIndex.takeIf { it >= 0 } ?: source.textSelectionStart
            val end = event.toIndex.takeIf { it >= 0 } ?: source.textSelectionEnd
            if (start < 0 || end <= start || end > text.length) return

            val selected = text.substring(start, end).trim()
            if (selected.isBlank() || selected.length > 5000) return

            getSharedPreferences("ai_keyboard_accessibility", MODE_PRIVATE)
                .edit()
                .putString("selected_message", selected)
                .putLong("captured_at", System.currentTimeMillis())
                .apply()
        } catch (_: Exception) {
            // Some apps do not expose selection text to accessibility services.
        } finally {
            source.recycle()
        }
    }

    override fun onInterrupt() = Unit
}
