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
import android.os.Handler
import android.os.Looper
import android.view.animation.LinearInterpolator
import android.speech.tts.TextToSpeech
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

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
    private var wordVoiceTts: TextToSpeech? = null
    private var wordVoiceTtsReady = false
    private var pendingWordVoice: String? = null
    private var lastWordVoiceTrigger: String = ""
    private var lastWordVoiceAt: Long = 0L
    private var catSendAnimator: ValueAnimator? = null
    private var celebrationView: CelebrationView? = null
    private var celebrationAnimator: ValueAnimator? = null
    private var pendingOutgoingMessage: String = ""
    private var lastCelebrationKey: String = ""
    private var lastCelebrationAt: Long = 0L
    private var buddyAnimator: ValueAnimator? = null
    private var buddyParams: WindowManager.LayoutParams? = null
    private val buddyHandler = Handler(Looper.getMainLooper())
    private val buddyIdleTask = Runnable { stopBuddyWalking() }
    private val buddyWindowManager by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }

    override fun onServiceConnected() {
        super.onServiceConnected()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val selectionEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED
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
        // A right-swipe reply gesture is app-rendered as a quoted preview beside
        // the active composer. Capture only that bounded preview, never chat history.
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            try {
                if (source != null) {
                    captureQuotedReplyPreview(event, source)
                    if (!source.isEditable && !source.isPassword && !event.isPassword) {
                        triggerSpecialCelebration(source.text?.toString().orEmpty())
                    }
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

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            try {
                if (source != null) captureQuotedReplyPreview(event, source)
            } finally {
                source?.recycle()
            }
            return
        }

        // Accept either an actual highlighted text range OR an explicit
        // long-press on a single message bubble (WhatsApp selects whole bubbles).
        // For long-press, read only the pressed node itself: never walk siblings,
        // parents, the window root, or nearby chat history.
        val messageLongPress = event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        if (!selectionEvent && !messageLongPress) {
            source?.recycle()
            return
        }

        try {
            val prefs = getSharedPreferences("ai_keyboard_accessibility", MODE_PRIVATE)
            if (event.isPassword || source?.isPassword == true || source?.isEditable == true) {
                prefs.edit().remove("selected_message").remove("captured_at")
                    .remove("capture_type").remove("source_package").apply()
                return
            }

            val selectedText = if (messageLongPress) {
                // Some apps expose the pressed bubble as a wrapper node. Read only
                // that node and its bounded descendants, never its parents/siblings.
                val pressedNodeText = mutableListOf<String>()
                source?.let { collectLongPressedNodeText(it, pressedNodeText) }
                (pressedNodeText.maxByOrNull { it.length }
                    ?: source?.text?.toString()
                    ?: source?.contentDescription?.toString().orEmpty())
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(5000)
            } else {
                val eventText = event.text.joinToString(" ").trim()
                val nodeText = source?.text?.toString().orEmpty()
                val rawStart = event.fromIndex.takeIf { it >= 0 }
                    ?: source?.textSelectionStart ?: -1
                val rawEnd = event.toIndex.takeIf { it >= 0 }
                    ?: source?.textSelectionEnd ?: -1
                // Android can report a reversed range when the user drags the
                // selection handles in the opposite direction.
                val startIndex = minOf(rawStart, rawEnd)
                val endIndex = maxOf(rawStart, rawEnd)
                val selectedRange = if (rawStart >= 0 && rawEnd >= 0 &&
                    startIndex < endIndex && endIndex <= nodeText.length
                ) nodeText.substring(startIndex, endIndex).trim() else ""
                (selectedRange.ifBlank { eventText })
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(5000)
            }

            if (selectedText.isBlank()) {
                prefs.edit().remove("selected_message").remove("captured_at")
                    .remove("capture_type").remove("source_package").apply()
                return
            }

            prefs.edit()
                .putString("selected_message", selectedText)
                .putString("capture_type", if (messageLongPress) "message_selection" else "selection")
                .putLong("captured_at", System.currentTimeMillis())
                .putString("source_package", event.packageName?.toString().orEmpty())
                .apply()
        } catch (_: Exception) {
            // Some apps do not expose selected text through accessibility.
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
     * Locate the quoted-reply preview in the composer container. Only the
     * nearest few siblings before the editable field are inspected; this avoids
     * traversing the conversation list or unrelated parts of the app window.
     */
    private fun collectImmediateReplyPreviewSibling(
        editableSource: AccessibilityNodeInfo,
        output: MutableList<String>
    ) {
        if (!editableSource.isEditable || editableSource.isPassword) return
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
            for (index in (editableIndex - 1) downTo maxOf(0, editableIndex - 3)) {
                val preview = parent.getChild(index) ?: continue
                try {
                    if (preview.isEditable || preview.isPassword) continue
                    val candidate = mutableListOf<String>()
                    collectNodeText(preview, candidate, depth = 0, visited = intArrayOf(0))
                    val meaningful = candidate.map { it.trim() }.filter {
                        it.length > 1 && !it.equals("reply", true) &&
                            !it.equals("replying to", true) &&
                            !it.equals("cancel", true) &&
                            !it.equals("message", true) &&
                            !it.equals("type a message", true)
                    }
                    if (meaningful.isNotEmpty()) {
                        output.addAll(meaningful)
                        return
                    }
                } finally {
                    preview.recycle()
                }
            }
        } finally {
            parent.recycle()
        }
    }

    private fun captureQuotedReplyPreview(
        event: AccessibilityEvent,
        source: AccessibilityNodeInfo
    ) {
        if (!source.isEditable || source.isPassword || event.isPassword) return
        val candidates = mutableListOf<String>()
        collectImmediateReplyPreviewSibling(source, candidates)
        val quotedText = candidates.distinct()
            .filter { it.length > 1 }
            .maxByOrNull { it.length }
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(5000)
            .orEmpty()
        if (quotedText.isBlank()) return
        getSharedPreferences("ai_keyboard_accessibility", MODE_PRIVATE)
            .edit()
            .putString("selected_message", quotedText)
            .putString("capture_type", "quoted_reply")
            .putLong("captured_at", System.currentTimeMillis())
            .putString("source_package", event.packageName?.toString().orEmpty())
            .apply()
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

    private fun speakCompletedWordOnce(word: String, triggerText: String) {
        val prefs = getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
        if (!prefs.getBoolean("word_popup_voice_enabled", false) || word.isBlank()) return

        val now = System.currentTimeMillis()
        if (triggerText == lastWordVoiceTrigger && now - lastWordVoiceAt < 1800L) return
        lastWordVoiceTrigger = triggerText
        lastWordVoiceAt = now

        val existing = wordVoiceTts
        if (existing != null && wordVoiceTtsReady) {
            if (prefs.getBoolean("word_popup_voice_enabled", false)) {
                existing.speak(word, TextToSpeech.QUEUE_FLUSH, null, "word_popup_voice")
            }
            return
        }

        pendingWordVoice = word
        if (existing == null) {
            wordVoiceTts = TextToSpeech(this) { status ->
                val tts = wordVoiceTts
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    val languageStatus = tts.setLanguage(Locale.getDefault())
                    if (languageStatus == TextToSpeech.LANG_MISSING_DATA ||
                        languageStatus == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        tts.setLanguage(Locale.US)
                    }
                    wordVoiceTtsReady = true
                    val pending = pendingWordVoice
                    pendingWordVoice = null
                    if (pending != null && getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
                            .getBoolean("word_popup_voice_enabled", false)
                    ) {
                        tts.speak(pending, TextToSpeech.QUEUE_FLUSH, null, "word_popup_voice")
                    }
                } else {
                    pendingWordVoice = null
                }
            }
        }
    }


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
        speakCompletedWordOnce(word, text.substring(0, cursor))
        val bounds = Rect()
        source.getBoundsInScreen(bounds)
        if (bounds.width() < dp(100) || bounds.top < dp(40)) return
        hidePopUpWord()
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
        hideBuddy()
        hideFallingWord()
        hidePopUpWord()
        wordVoiceTts?.stop()
        wordVoiceTts?.shutdown()
        wordVoiceTts = null
        wordVoiceTtsReady = false
        pendingWordVoice = null
        hideFullScreenCelebration()
        catSendAnimator?.cancel()
        super.onDestroy()
    }
}
