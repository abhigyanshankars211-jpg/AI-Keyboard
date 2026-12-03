package com.aikeyboard

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Optional, user-enabled helper. Subscribes only to WhatsApp long-press and
 * text-selection events and stores one candidate message locally for Smart Reply.
 */
class WhatsAppSelectionAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (event.packageName?.toString() != "com.whatsapp") return
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_LONG_CLICKED &&
            event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
        ) return

        val candidate = event.source?.let { findMessageText(it) }
            ?: event.text.firstOrNull()?.toString()
            ?: return
        val cleaned = candidate.trim()
        if (cleaned.isBlank() || cleaned.length > 5000) return

        getSharedPreferences("ai_keyboard_accessibility", MODE_PRIVATE)
            .edit()
            .putString("selected_message", cleaned)
            .putLong("captured_at", System.currentTimeMillis())
            .apply()
    }

    private fun findMessageText(start: AccessibilityNodeInfo): String? {
        var node: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(start)
        repeat(5) {
            val value = node?.text?.toString()?.trim()
            if (!value.isNullOrBlank() && value.length <= 5000) {
                node?.recycle()
                return value
            }
            val parent = node?.parent
            node?.recycle()
            node = parent
        }
        node?.recycle()
        return null
    }

    override fun onInterrupt() = Unit
}
