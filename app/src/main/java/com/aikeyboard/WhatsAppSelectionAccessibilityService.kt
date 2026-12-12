package com.aikeyboard

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.speech.tts.TextToSpeech
import java.util.Locale
import android.os.Handler
import android.os.Looper
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin

private val REPLY_CHROME_LABELS = setOf(
    "you", "message", "reply", "replying", "replying to", "cancel", "close",
    "delivered", "read", "sent", "edited", "forwarded", "starred", "pdf",
    "document", "photo", "video", "gif", "sticker", "stickers", "emoji",
    "emojis", "camera", "attach", "gallery", "voice message", "type a message",
    "double tap to react", "tap to react"
)

/**
 * Cross-app Smart Reply context helper.
 * Captures explicit selections/long-presses, and quoted-message preview text
 * exposed by an app after its native swipe-to-reply gesture.
 * It never traverses the active window or reads conversation history.
 */
class WhatsAppSelectionAccessibilityService : AccessibilityService() {
    private var buddyView: BuddyView? = null
    private var fallingWordView: FallingWordView? = null
    private var fallingWordAnimator: ValueAnimator? = null
    private var fallingWordParams: WindowManager.LayoutParams? = null
    private var popUpWordView: PopUpWordView? = null
    private var popUpWordAnimator: ValueAnimator? = null
    private var catSendAnimator: ValueAnimator? = null
    private var celebrationView: CelebrationView? = null
    private var celebrationAnimator: ValueAnimator? = null
    private var pendingOutgoingMessage: String = ""
    private var lastCelebrationKey: String = ""
    private var lastCelebrationAt: Long = 0L
    private var wordVoiceTts: TextToSpeech? = null
    private var wordVoiceReady = false
    private var lastSpokenWord = ""
    private var lastSpokenAt = 0L
    private var buddyAnimator: ValueAnimator? = null
    private var buddyParams: WindowManager.LayoutParams? = null
    private val buddyHandler = Handler(Looper.getMainLooper())
    private val buddyIdleTask = Runnable { stopBuddyWalking() }
    private val buddyWindowManager by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            wordVoiceTts = TextToSpeech(this) { status ->
                wordVoiceReady = status == TextToSpeech.SUCCESS &&
                    (wordVoiceTts?.setLanguage(Locale.getDefault()) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
            }
        } catch (_: Exception) {
            wordVoiceReady = false
        }
    }

    private fun speakCompletedWord(word: String) {
        if (!getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
                .getBoolean("word_popup_voice_enabled", false) || !wordVoiceReady) return
        val now = android.os.SystemClock.uptimeMillis()
        if (word.equals(lastSpokenWord, true) && now - lastSpokenAt < 900L) return
        lastSpokenWord = word
        lastSpokenAt = now
        try {
            wordVoiceTts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, "word-popup-$now")
        } catch (_: Exception) {}
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val selectionEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
        val selectedViewEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED
        val longPressEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        val quotedReplyChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        val buddyUiEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (buddyUiEvent) {
            if (!isKeyboardVisible()) hideFallingWord()
            if (!isBuddyEnabled() || !isKeyboardVisible()) {
                hideBuddy()
            } else {
                updateBuddyAnchor()
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) startBuddyWalking()
            }
        }
        val source = event.source
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED &&
            source != null && source.isEditable && !source.isPassword && !event.isPassword
        ) {
            pendingOutgoingMessage = (source.text?.toString().orEmpty()
                .ifBlank { event.text.joinToString(" ") }).take(5000)
        }
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED &&
            isSendButtonEvent(event, source) && !event.isPassword
        ) {
            val outgoing = pendingOutgoingMessage
            pendingOutgoingMessage = ""
            triggerSpecialCelebration(outgoing)
        }
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED &&
            isSendButtonEvent(event, source) && isCatSendBurstEnabled() &&
            isBuddyEnabled() && isKeyboardVisible()
        ) celebrateCatSend()
        // Text-change events must be handled before the selection/reply filter.
        // Otherwise Falling Words never receives the event that completes a word.
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            try {
                if (source != null) {
                    if (!source.isEditable && !source.isPassword && !event.isPassword) {
                        triggerSpecialCelebration(source.text?.toString().orEmpty())
                    }
                    // These are alternative modes: never run both animations for one word.
                    if (isPopUpWordEnabled()) {
                        hideFallingWord()
                        animatePopUpCompletedWord(event, source)
                    } else {
                        hidePopUpWord()
                        animateCompletedWord(event, source)
                    }
                }
            } finally {
                source?.recycle()
            }
            return
        }
        if (!selectionEvent && !selectedViewEvent && !longPressEvent && !quotedReplyChange) {
            source?.recycle()
            return
        }

        val eventText = event.text.joinToString(" ").trim()
        try {
            if (event.isPassword || source?.isPassword == true) return
            if (quotedReplyChange && source != null && !source.isEditable) {
                triggerSpecialCelebration(source.text?.toString().orEmpty().ifBlank { source.contentDescription?.toString().orEmpty() })
            }

            val directText = source?.text?.toString().orEmpty()
            val nodeText = directText.ifBlank { eventText }
            val candidates = mutableListOf<String>()
            val captureType: String

            if (selectionEvent || selectedViewEvent) {
                // Use the exact highlighted range. Some apps provide useful
                // event text but no AccessibilityNodeInfo source.
                val start = event.fromIndex.takeIf { it >= 0 }
                    ?: source?.textSelectionStart ?: -1
                val end = event.toIndex.takeIf { it >= 0 }
                    ?: source?.textSelectionEnd ?: -1
                val exactRange = if (start >= 0 && end > start && end <= nodeText.length) {
                    nodeText.substring(start, end)
                } else ""
                // Some chat apps expose only the highlighted text in event.text
                // and omit the source node or selection indices.
                val selectedText = exactRange.ifBlank { eventText.trim() }
                if (selectedText.isBlank()) return
                // Selection chrome ("1", a file name, a clock) must not replace
                // the bubble the user actually long-pressed.
                if (isReplyChrome(normalizeReplyText(selectedText))) return
                candidates.add(selectedText)
                captureType = "selection"
            } else if (longPressEvent) {
                // A long-click event is itself explicit user intent. Read only
                // the pressed bubble, never a neighbouring message or file row.
                if (source?.isEditable == true) return
                val own = pickReplyMessage(
                    listOf(nodeText, source?.contentDescription?.toString().orEmpty())
                )
                if (own != null) {
                    candidates.add(own)
                } else if (source != null) {
                    val local = mutableListOf<String>()
                    collectLongPressedNodeText(source, local)
                    if (local.size <= 12) pickReplyMessage(local)?.let(candidates::add)
                }
                if (candidates.isEmpty()) return
                captureType = "long_press"
            } else {
                // Quoted-reply text lives in the small preview above the composer.
                // A content change on the chat list (PDF name, another bubble,
                // reaction bar) must not become the message Smart Reply answers.
                if (source == null) return
                collectQuotedReplyText(event, source, candidates)
                if (candidates.isEmpty()) return
                captureType = "reply_preview"
            }

            val message = if (captureType == "selection") {
                candidates
                    .map { it.replace(Regex("\\s+"), " ").trim() }
                    .filter { it.length in 1..5000 }
                    .distinct()
                    .maxByOrNull { it.length }
            } else {
                pickReplyMessage(candidates)
            } ?: return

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
     * Quoted-reply preview sits in the composer chrome, just above the input.
     * Read only that chip. Never walk the chat list, a PDF row, or the window root.
     */
    private fun collectQuotedReplyText(
        event: AccessibilityEvent,
        source: AccessibilityNodeInfo,
        output: MutableList<String>
    ) {
        if (source.isEditable && !source.isPassword) {
            collectQuoteAboveEditable(source, output)
            return
        }
        val root = eventWindowRoot(event) ?: return
        var focused: AccessibilityNodeInfo? = null
        try {
            focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focused != null && focused.isEditable && !focused.isPassword) {
                collectQuoteAboveEditable(focused, output)
            }
        } finally {
            focused?.recycle()
            root.recycle()
        }
    }

    private fun eventWindowRoot(event: AccessibilityEvent): AccessibilityNodeInfo? {
        val listed = windows
        if (listed != null) {
            for (window in listed) {
                if (window.id == event.windowId) return window.root
            }
        }
        return rootInActiveWindow
    }

    /**
     * Look just above the composer. The quote chip is a preceding sibling of the
     * input row (sometimes one wrapper higher). Stop at the message list so a
     * PDF row, another bubble, or the chat title cannot be captured.
     */
    private fun collectQuoteAboveEditable(
        editable: AccessibilityNodeInfo,
        output: MutableList<String>
    ) {
        var node: AccessibilityNodeInfo? = editable
        var depth = 0
        val owned = ArrayList<AccessibilityNodeInfo>()
        try {
            while (node != null && depth < 4) {
                val parent = node.parent ?: break
                owned.add(parent)
                val index = childIndex(parent, node)
                if (index > 0) {
                    val start = maxOf(0, index - 3)
                    for (siblingIndex in (index - 1) downTo start) {
                        val sibling = parent.getChild(siblingIndex) ?: continue
                        var stopAtList = false
                        try {
                            if (isMessageList(sibling)) {
                                stopAtList = true
                            } else {
                                val picked = quoteChipMessage(sibling)
                                if (picked != null) {
                                    output.add(picked)
                                    return
                                }
                            }
                        } finally {
                            sibling.recycle()
                        }
                        if (stopAtList) break
                    }
                }
                node = parent
                depth++
            }
        } finally {
            owned.forEach { runCatching { it.recycle() } }
        }
    }

    private fun isMessageList(node: AccessibilityNodeInfo): Boolean {
        val className = node.className?.toString().orEmpty()
        return node.isScrollable || className.contains("RecyclerView") ||
            className.contains("ListView") || className.contains("AbsListView")
    }

    private fun childIndex(parent: AccessibilityNodeInfo, target: AccessibilityNodeInfo): Int {
        for (index in 0 until parent.childCount) {
            val child = parent.getChild(index) ?: continue
            val same = child == target
            try {
                if (same) return index
            } finally {
                if (child !== target) child.recycle()
            }
        }
        return -1
    }

    /** A quote chip is a small non-scrolling group, not a button, list, or file row. */
    private fun quoteChipMessage(node: AccessibilityNodeInfo): String? {
        if (node.isEditable || node.isPassword || node.isScrollable) return null
        val className = node.className?.toString().orEmpty()
        if (className.contains("RecyclerView") || className.contains("ListView") ||
            className.contains("AbsListView") || className.contains("ScrollView") ||
            className.contains("Button") || className.contains("Image")
        ) return null
        val viewId = node.viewIdResourceName.orEmpty()
        if (viewId.contains("emoji", true) || viewId.contains("attach", true) ||
            viewId.contains("camera", true) || viewId.contains("gallery", true) ||
            viewId.contains("voice", true) || viewId.contains("mic", true)
        ) return null
        val local = mutableListOf<String>()
        collectNodeText(node, local, depth = 0, visited = intArrayOf(0))
        val distinct = local.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        // A quote chip has a few lines. A container with many texts is not the chip.
        if (distinct.isEmpty() || distinct.size > 6) return null
        return pickReplyMessage(distinct)
    }

    /**
     * Prefer the real message line. Drop sender labels, timestamps, delivery
     * ticks, and document chrome that are longer than a short chat bubble.
     */
    private fun pickReplyMessage(candidates: List<String>): String? {
        val usable = candidates
            .map { normalizeReplyText(it) }
            .filter { it.length in 1..5000 && !isReplyChrome(it) }
            .distinct()
        return usable.maxByOrNull { it.length }
    }

    private fun normalizeReplyText(raw: String): String {
        var text = raw.replace(Regex("\\s+"), " ").trim()
        text = text.replace(
            Regex("""(?i)(?:[,•·.]|\s)+\d{1,2}:\d{2}\s*(?:am|pm)?(?:[,.\s]+(?:read|delivered|sent|received))*\s*$"""),
            ""
        ).trim()
        text = text.replace(Regex("""(?i)^(?:you|replying to)\s*[:\-,]\s*"""), "").trim()
        return text.trim(' ', ',', '.', '·', '•', '-', ':')
    }

    private fun isReplyChrome(text: String): Boolean {
        val lower = text.lowercase()
        if (lower in REPLY_CHROME_LABELS) return true
        if (Regex("""[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-""").containsMatchIn(text)) return true
        if (lower.endsWith(".pdf") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".png") || lower.endsWith(".mp4") || lower.endsWith(".webp")
        ) return true
        if (Regex("""^\d{1,2}:\d{2}(\s*[ap]m)?$""", RegexOption.IGNORE_CASE).matches(text)) return true
        if (Regex("""\d+\s*pages?\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
            lower.contains("pdf")
        ) return true
        if (Regex("""\d+(\.\d+)?\s*(kb|mb|gb)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
            text.length < 48
        ) return true
        if (text.none { it.isLetter() }) return true
        return false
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

    private fun isFallingWordsEnabled(): Boolean =
        getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
            .getBoolean("falling_words_enabled", false)

    /**
     * Draws a short-lived visual copy of the newly completed word. The real
     * text is committed by the IME immediately; this overlay never edits it.
     */
    private fun animateCompletedWord(event: AccessibilityEvent, source: AccessibilityNodeInfo) {
        if (!isFallingWordsEnabled() || !isKeyboardVisible() ||
            !source.isEditable || source.isPassword || event.isPassword
        ) {
            hideFallingWord()
            return
        }
        val text = source.text?.toString().orEmpty()
        if (text.isBlank()) return
        val cursor = source.textSelectionStart.takeIf { it in 1..text.length }
            ?: (event.fromIndex + event.addedCount).takeIf { it in 1..text.length }
            ?: return
        // Animate only when a word has just been completed by a space.
        if (!text[cursor - 1].isWhitespace()) return
        val word = text.substring(0, cursor - 1)
            .takeLastWhile { Character.isLetterOrDigit(it) || it == '\'' || it == '’' }
            .take(28)
        if (word.isBlank()) return

        val bounds = Rect()
        source.getBoundsInScreen(bounds)
        if (bounds.width() < dp(100) || bounds.height() < dp(24)) return
        // AccessibilityNodeInfo does not expose portable caret geometry across
        // supported Android SDKs. Use a stable in-field landing point instead.
        val targetX = (bounds.width() * 0.78f)
            .coerceIn(dp(24).toFloat(), bounds.width() - dp(8).toFloat())
        val targetY = (bounds.height() * 0.62f)
            .coerceIn(dp(20).toFloat(), bounds.height() - dp(4).toFloat())

        hideFallingWord()
        val view = FallingWordView(word, targetX, targetY).also { fallingWordView = it }
        val params = WindowManager.LayoutParams(
            bounds.width(),
            bounds.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).also {
            it.gravity = Gravity.TOP or Gravity.LEFT
            it.x = bounds.left
            it.y = bounds.top
            fallingWordParams = it
        }
        try {
            buddyWindowManager.addView(view, params)
            fallingWordAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 620L
                interpolator = android.view.animation.OvershootInterpolator(1.15f)
                addUpdateListener {
                    view.progress = it.animatedValue as Float
                    view.invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (fallingWordView === view) hideFallingWord()
                    }
                })
                start()
            }
        } catch (_: Exception) {
            hideFallingWord()
        }
    }


    private fun isPopUpWordEnabled(): Boolean =
        getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
            .getBoolean("word_popup_enabled", false)

    private fun animatePopUpCompletedWord(event: AccessibilityEvent, source: AccessibilityNodeInfo) {
        if (!isPopUpWordEnabled() || !isKeyboardVisible() ||
            !source.isEditable || source.isPassword || event.isPassword
        ) {
            hidePopUpWord()
            return
        }
        val text = source.text?.toString().orEmpty()
        if (text.isBlank()) return
        val cursor = source.textSelectionStart.takeIf { it in 1..text.length }
            ?: (event.fromIndex + event.addedCount).takeIf { it in 1..text.length }
            ?: return
        if (!text[cursor - 1].isWhitespace()) return
        val word = text.substring(0, cursor - 1)
            .takeLastWhile { Character.isLetterOrDigit(it) || it == '\'' || it == '’' }
            .take(28)
        if (word.isBlank()) return
        val bounds = Rect()
        source.getBoundsInScreen(bounds)
        if (bounds.width() < dp(100) || bounds.top < dp(40)) return
        hidePopUpWord()
        speakCompletedWord(word)
        // Use a screen-height overlay so the word can travel all the way to the top,
        // rather than bursting inside the small popup area above the input field.
        val screenHeight = resources.displayMetrics.heightPixels
        val startBaseline = (bounds.top - dp(10)).coerceIn(dp(60), screenHeight - dp(40)).toFloat()
        val targetBaseline = dp(48).toFloat()
        val view = PopUpWordView(word, startBaseline, targetBaseline).also { popUpWordView = it }
        val params = WindowManager.LayoutParams(
            bounds.width(), screenHeight,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).also {
            it.gravity = Gravity.TOP or Gravity.LEFT
            it.x = bounds.left
            it.y = 0
        }
        try {
            buddyWindowManager.addView(view, params)
            popUpWordAnimator = ValueAnimator.ofFloat(0f, 1.65f).apply {
                duration = 2600L
                interpolator = LinearInterpolator()
                addUpdateListener {
                    view.progress = it.animatedValue as Float
                    view.invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (popUpWordView === view) hidePopUpWord()
                    }
                })
                start()
            }
        } catch (_: Exception) {
            hidePopUpWord()
        }
    }

    private fun hidePopUpWord() {
        popUpWordAnimator?.cancel()
        popUpWordAnimator = null
        popUpWordView?.let { view ->
            try { if (view.parent != null) buddyWindowManager.removeView(view) } catch (_: Exception) {}
        }
        popUpWordView = null
    }

    private inner class PopUpWordView(
        private val word: String,
        private val startBaseline: Float,
        private val targetBaseline: Float
    ) : View(this@WhatsAppSelectionAccessibilityService) {
        private val colors = intArrayOf(
            Color.rgb(255, 55, 95), Color.rgb(0, 205, 255),
            Color.rgb(190, 105, 255), Color.rgb(255, 175, 35),
            Color.rgb(80, 235, 145), Color.rgb(255, 105, 205),
            Color.rgb(125, 155, 255), Color.rgb(245, 235, 95)
        )
        private val wordColor = colors[Math.floorMod(word.hashCode(), colors.size)]
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = wordColor
            textSize = dp(19).toFloat()
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
            setShadowLayer(dp(8).toFloat(), 0f, 0f, wordColor)
        }
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(55, 12, 20)
            textSize = dp(19).toFloat()
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        var progress = 0f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val p = progress.coerceIn(0f, 1.65f)
            val centerX = width / 2f
            val risePhase = (p / 1.0f).coerceIn(0f, 1f)
            val baseline = startBaseline + (targetBaseline - startBaseline) * risePhase
            if (p < 1f) {
                val wordWidth = fill.measureText(word)
                val x = (centerX - wordWidth / 2f).coerceAtLeast(dp(5).toFloat())
                val scale = 0.76f + 0.24f * risePhase
                val alpha = (255 * (1f - risePhase * 0.08f)).toInt()
                canvas.save()
                canvas.rotate(-4f * (1f - risePhase), centerX, baseline)
                canvas.scale(scale, scale, centerX, baseline)
                fill.alpha = alpha
                outline.alpha = alpha
                canvas.drawText(word, x, baseline, outline)
                canvas.drawText(word, x, baseline, fill)
                canvas.restore()
            } else {
                val burst = ((p - 1f) / 0.65f).coerceIn(0f, 1f)
                val alpha = (255 * (1f - burst)).toInt()
                val originY = targetBaseline
                for (i in 0 until 24) {
                    val angle = (i * 2.3999632) + (Math.floorMod(word.hashCode(), 19) * 0.11)
                    val distance = dp(8) + dp(48) * burst * (0.45f + (i % 5) * 0.14f)
                    val x = centerX + cos(angle).toFloat() * distance
                    val y = originY + sin(angle).toFloat() * distance - dp(10) * burst
                    particlePaint.color = colors[(i + Math.floorMod(word.hashCode(), colors.size)) % colors.size]
                    particlePaint.alpha = alpha
                    val radius = dp(1 + (i % 2)).toFloat()
                    if (i % 3 == 0) {
                        canvas.drawRect(x - radius, y - radius, x + radius, y + radius, particlePaint)
                    } else {
                        canvas.drawCircle(x, y, radius, particlePaint)
                    }
                }
            }
        }
    }

    private val celebrationPhrases = listOf(
        "i love you",
        "pyar",
        "miss you",
        "congratulations",
        "yaad aarahi hai"
    )

    private fun triggerSpecialCelebration(message: String) {
        if (!getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
                .getBoolean("gyan_celebration_enabled", true)) return
        if (message.isBlank()) return
        val normalized = message.lowercase().replace(Regex("\\s+"), " ").trim()
        val matched = celebrationPhrases.firstOrNull { normalized.contains(it) } ?: return
        val now = System.currentTimeMillis()
        if (matched == lastCelebrationKey && now - lastCelebrationAt < 2500L) return
        lastCelebrationKey = matched
        lastCelebrationAt = now
        showFullScreenCelebration()
    }

    private fun showFullScreenCelebration() {
        celebrationAnimator?.cancel()
        celebrationView?.let { old ->
            try { if (old.parent != null) buddyWindowManager.removeView(old) } catch (_: Exception) {}
        }
        val view = CelebrationView().also { celebrationView = it }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).also {
            it.gravity = Gravity.TOP or Gravity.LEFT
        }
        try {
            buddyWindowManager.addView(view, params)
            celebrationAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 4200L
                addUpdateListener {
                    view.progress = it.animatedValue as Float
                    view.invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (celebrationView === view) {
                            try { if (view.parent != null) buddyWindowManager.removeView(view) } catch (_: Exception) {}
                            celebrationView = null
                            celebrationAnimator = null
                        }
                    }
                })
                start()
            }
        } catch (_: Exception) {
            celebrationView = null
            celebrationAnimator = null
        }
    }

    private inner class CelebrationView : View(this@WhatsAppSelectionAccessibilityService) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var progress = 0f
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val p = progress.coerceIn(0f, 1f)
            val fade = (255f * (1f - p * p)).toInt().coerceIn(0, 255)
            canvas.drawColor(Color.argb((24f * (1f - p)).toInt(), 8, 5, 18))
            val w = width.toFloat()
            val h = height.toFloat()
            val baseY = h * (0.88f + 0.05f * p)
            for (i in 0 until 34) {
                val seed = i * 1.73f
                val x = (w * ((i * 37 % 101) / 100f) + sin(p * 8f + seed) * dp(24)).coerceIn(0f, w)
                val rise = (p * (0.75f + (i % 7) * 0.035f)) % 1f
                val y = baseY - rise * h * 0.82f
                val radius = dp(2 + (i % 4)).toFloat() * (1f - p * 0.35f)
                paint.color = when (i % 4) {
                    0 -> Color.rgb(255, 75, 24)
                    1 -> Color.rgb(255, 170, 35)
                    2 -> Color.rgb(255, 225, 105)
                    else -> Color.rgb(255, 90, 145)
                }
                paint.alpha = fade
                canvas.drawCircle(x, y, radius.coerceAtLeast(1f), paint)
            }
            for (i in 0 until 52) {
                val seed = i * 2.41f
                val x = (w * ((i * 19 % 97) / 96f) + sin(seed + p * 12f) * dp(18)).coerceIn(0f, w)
                val y = h * (0.12f + ((i * 29 % 83) / 100f)) - p * h * 0.08f
                val twinkle = (0.35f + 0.65f * kotlin.math.abs(sin(seed + p * 18f))).coerceIn(0f, 1f)
                paint.color = if (i % 3 == 0) Color.WHITE else Color.rgb(255, 205, 85)
                paint.alpha = (fade * twinkle).toInt()
                paint.strokeWidth = 1.5f * resources.displayMetrics.density
                canvas.drawLine(x - dp(4), y, x + dp(4), y, paint)
                canvas.drawLine(x, y - dp(4), x, y + dp(4), paint)
                canvas.drawCircle(x, y, (1.5f * resources.displayMetrics.density), paint)
            }
            paint.alpha = 255
        }
    }

    private fun hideFullScreenCelebration() {
        celebrationAnimator?.cancel()
        celebrationAnimator = null
        celebrationView?.let { view ->
            try { if (view.parent != null) buddyWindowManager.removeView(view) } catch (_: Exception) {}
        }
        celebrationView = null
    }

    private fun isSendButtonEvent(event: AccessibilityEvent, source: AccessibilityNodeInfo?): Boolean {
        val labels = listOfNotNull(
            source?.text?.toString(),
            source?.contentDescription?.toString(),
            event.text.joinToString(" "),
            source?.viewIdResourceName
        ).map { it.trim().lowercase() }
        val hasSendLabel = labels.any {
            it.contains("send") || it.contains("message_send") || it.contains("send_message")
        }
        // Some chat apps expose the send control as an unlabeled ImageButton.
        // Accept that only when a matching phrase is already present in the draft.
        val unlabeledSendImage = source?.isClickable == true &&
            source.className?.toString()?.contains("ImageButton", ignoreCase = true) == true &&
            celebrationPhrases.any { pendingOutgoingMessage.lowercase().contains(it) }
        return hasSendLabel || unlabeledSendImage
    }

    private fun isCatSendBurstEnabled(): Boolean =
        getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
            .getBoolean("cat_send_burst_enabled", false)

    private fun celebrateCatSend() {
        val view = buddyView ?: return
        if (view.parent == null) return
        catSendAnimator?.cancel()
        catSendAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 650L
            addUpdateListener {
                view.sendCelebrationProgress = it.animatedValue as Float
                view.invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    view.sendCelebrationProgress = 0f
                    view.invalidate()
                    catSendAnimator = null
                }
            })
            start()
        }
    }

    private fun hideFallingWord() {
        fallingWordAnimator?.cancel()
        fallingWordAnimator = null
        fallingWordView?.let { view ->
            try { if (view.parent != null) buddyWindowManager.removeView(view) } catch (_: Exception) {}
        }
        fallingWordView = null
        fallingWordParams = null
    }

    private inner class FallingWordView(
        private val word: String,
        private val targetX: Float,
        private val targetY: Float
    ) : View(this@WhatsAppSelectionAccessibilityService) {
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 45, 75)
            textSize = dp(17).toFloat()
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
            setShadowLayer(dp(7).toFloat(), 0f, 0f, Color.rgb(255, 35, 65))
        }
        private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(55, 12, 20)
            textSize = dp(17).toFloat()
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 190, 70)
            style = Paint.Style.FILL
        }
        var progress = 0f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val startY = -dp(22).toFloat()
            val baseline = startY + (targetY - startY) * progress
            val width = textPaint.measureText(word)
            val x = (targetX - width).coerceAtLeast(dp(8).toFloat())
            val centerX = x + width / 2f
            val scale = 0.82f + 0.18f * progress.coerceIn(0f, 1f)
            val rotation = -9f * (1f - progress.coerceIn(0f, 1f))
            val alpha = (245 * (1f - progress.coerceIn(0f, 1f) * 0.08f)).toInt()

            canvas.save()
            canvas.rotate(rotation, centerX, baseline)
            canvas.scale(scale, scale, centerX, baseline)
            textPaint.alpha = alpha
            outlinePaint.alpha = alpha
            canvas.drawText(word, x, baseline, outlinePaint)
            canvas.drawText(word, x, baseline, textPaint)

            // Tiny golden sparkles trail the word as it drops into the field.
            val sparkleAlpha = (210 * (1f - progress.coerceIn(0f, 1f))).toInt()
            sparklePaint.alpha = sparkleAlpha
            val sparkleY = baseline - dp(12).toFloat()
            val drift = dp(10).toFloat() * (1f - progress.coerceIn(0f, 1f))
            canvas.drawCircle(centerX - dp(15) - drift, sparkleY, dp(2).toFloat(), sparklePaint)
            canvas.drawCircle(centerX + dp(13) + drift, sparkleY - dp(5), dp(2).toFloat(), sparklePaint)
            canvas.restore()
        }
    }

    private fun isBuddyEnabled(): Boolean =
        getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
            .getBoolean("keyboard_buddy_enabled", true)

    private fun isKeyboardVisible(): Boolean {
        return try {
            windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        } catch (_: Exception) {
            false
        }
    }

    private fun updateBuddyAnchor() {
        if (!isBuddyEnabled() || !isKeyboardVisible()) {
            hideBuddy()
            return
        }
        try {
            val root = rootInActiveWindow ?: return
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            try {
                if (focused == null || !focused.isEditable || focused.isPassword || !focused.isVisibleToUser) {
                    hideBuddy()
                    return
                }
                val bounds = Rect()
                focused.getBoundsInScreen(bounds)
                if (bounds.width() < dp(100) || bounds.top < dp(24)) {
                    hideBuddy()
                    return
                }
                val height = dp(28)
                val width = bounds.width()
                val view = buddyView ?: BuddyView().also { buddyView = it }
                val params = buddyParams ?: WindowManager.LayoutParams(
                    width, height,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).also { buddyParams = it }
                params.width = width
                params.height = height
                params.gravity = Gravity.TOP or Gravity.LEFT
                params.x = bounds.left
                // Keep the character above the field's top edge so it never covers typed text.
                params.y = bounds.top - height
                if (view.parent == null) {
                    buddyWindowManager.addView(view, params)
                } else {
                    buddyWindowManager.updateViewLayout(view, params)
                }
            } finally {
                focused?.recycle()
                root.recycle()
            }
        } catch (_: Exception) {
            // Some apps do not expose the focused editor to accessibility.
        }
    }

    private fun startBuddyWalking() {
        val view = buddyView ?: return
        val params = buddyParams ?: return
        if (view.parent == null) return
        // Keep the overlay fixed over the input box. Only move the cat inside it.
        buddyHandler.removeCallbacks(buddyIdleTask)
        view.isSitting = false
        if (buddyAnimator?.isRunning != true) {
            val travel = (params.width - dp(28)).coerceAtLeast(0).toFloat()
            buddyAnimator?.cancel()
            buddyAnimator = ValueAnimator.ofFloat(0f, travel).apply {
                duration = 2600L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    view.buddyOffset = it.animatedValue as Float
                    view.walkingFrame = (it.currentPlayTime / 180L) % 2L == 0L
                    view.invalidate()
                }
                start()
            }
        }
        // Continuous typing keeps the walk alive; pause only after typing stops.
        buddyHandler.postDelayed(buddyIdleTask, 1000L)
    }

    private fun stopBuddyWalking() {
        buddyAnimator?.cancel()
        buddyAnimator = null
        buddyView?.apply {
            isSitting = true
            walkingFrame = false
            invalidate()
        }
    }

    private fun hideBuddy() {
        buddyHandler.removeCallbacks(buddyIdleTask)
        buddyAnimator?.cancel()
        buddyAnimator = null
        buddyView?.let { view ->
            try { if (view.parent != null) buddyWindowManager.removeView(view) } catch (_: Exception) {}
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private inner class BuddyView : View(this@WhatsAppSelectionAccessibilityService) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var isSitting = true
        var buddyOffset = 0f
        var walkingFrame = false
        var sendCelebrationProgress = 0f
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val scale = resources.displayMetrics.density
            canvas.save()
            canvas.scale(scale, scale)
            canvas.translate(buddyOffset / scale, 0f)
            val cx = 14f
            val cy = 13f
            val celebration = sendCelebrationProgress.coerceIn(0f, 1f)
            if (celebration > 0f) {
                val jump = kotlin.math.sin(celebration * Math.PI).toFloat() * 17f
                canvas.translate(0f, -jump)
                if (celebration > 0.58f) {
                    val burst = ((celebration - 0.58f) / 0.42f).coerceIn(0f, 1f)
                    paint.color = Color.rgb(255, 196, 70)
                    paint.alpha = (255 * (1f - burst)).toInt()
                    val radius = 2f + burst * 3f
                    canvas.drawCircle(cx - 12f - burst * 8f, cy - 3f, radius, paint)
                    canvas.drawCircle(cx + 12f + burst * 8f, cy - 8f, radius, paint)
                    canvas.drawCircle(cx, cy - 19f - burst * 5f, radius, paint)
                    paint.alpha = 255
                }
            }
            // Tiny friendly 2D orange cat; transparent canvas keeps the text unobstructed.
            paint.color = Color.rgb(255, 174, 75)
            canvas.drawOval(cx - 8f, cy - 6f, cx + 8f, cy + 7f, paint)
            canvas.drawCircle(cx, cy - 6f, 6f, paint)
            val ear = android.graphics.Path().apply {
                moveTo(cx - 6f, cy - 9f); lineTo(cx - 5f, cy - 16f); lineTo(cx, cy - 10f); close()
                moveTo(cx + 1f, cy - 10f); lineTo(cx + 6f, cy - 16f); lineTo(cx + 7f, cy - 8f); close()
            }
            canvas.drawPath(ear, paint)
            paint.color = Color.rgb(65, 48, 42)
            canvas.drawCircle(cx - 2.5f, cy - 6f, 0.8f, paint)
            canvas.drawCircle(cx + 2.5f, cy - 6f, 0.8f, paint)
            canvas.drawCircle(cx, cy - 3f, 0.8f, paint)
            paint.strokeWidth = 1f
            paint.style = Paint.Style.STROKE
            canvas.drawLine(cx - 3f, cy + 6f, cx - 5f, cy + (if (isSitting) 9f else if (walkingFrame) 12f else 8f), paint)
            canvas.drawLine(cx + 3f, cy + 6f, cx + 5f, cy + (if (isSitting) 9f else if (walkingFrame) 8f else 12f), paint)
            paint.style = Paint.Style.FILL
            canvas.restore()
        }
    }

    override fun onInterrupt() {
        hideBuddy()
    }

    override fun onDestroy() {
        wordVoiceTts?.stop()
        wordVoiceTts?.shutdown()
        wordVoiceTts = null
        wordVoiceReady = false
        hideBuddy()
        hideFallingWord()
        hidePopUpWord()
        hideFullScreenCelebration()
        catSendAnimator?.cancel()
        super.onDestroy()
    }
}
