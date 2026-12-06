package com.aikeyboard.keyboard

import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.ClipboardManager
import org.json.JSONArray
import org.json.JSONObject
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.MotionEvent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.textservice.SuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.aikeyboard.ai.AIRequest
import com.aikeyboard.ai.AIResult
import com.aikeyboard.ai.OpenAIProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class AIKeyboardService : InputMethodService() {
    private var shifted = false
    private var symbols = false
    private lateinit var keysContainer: LinearLayout
    private lateinit var suggestionContainer: LinearLayout
    private val suggestionViews = mutableListOf<TextView>()
    private var spellCheckerSession: SpellCheckerSession? = null
    private var requestedWord: String = ""
    private var suggestionRequestSequence: Int = 0
    private val suggestionHandler = Handler(Looper.getMainLooper())
    private var pendingSuggestionRequest: Runnable? = null
    private val autoSpaceHandler = Handler(Looper.getMainLooper())
    private var pendingAutoSpace: Runnable? = null
    private val backspaceHandler = Handler(Looper.getMainLooper())
    private var backspaceRepeatTask: Runnable? = null
    private val letterKeyViews = mutableListOf<TextView>()
    private var beforeCursorWord: String? = null
    private var ignoreExternalSelectionUntil = 0L
    private var pendingGestureUndo: (() -> Unit)? = null
    private var aiPromptInput: EditText? = null
    private var clipboardListenerRegistered = false
    private val clipboardManager by lazy { getSystemService(CLIPBOARD_SERVICE) as ClipboardManager }
    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val panelColor = Color.rgb(25, 27, 40)
    private val keyColor = Color.rgb(51, 56, 69)
    private val specialColor = Color.rgb(66, 71, 105)
    private val labelColor = Color.rgb(239, 241, 250)

    override fun onDestroy() {
        if (clipboardListenerRegistered) clipboardManager.removePrimaryClipChangedListener(clipboardListener)
        clipboardListenerRegistered = false
        pendingSuggestionRequest?.let { suggestionHandler.removeCallbacks(it) }
        pendingSuggestionRequest = null
        pendingAutoSpace?.let { autoSpaceHandler.removeCallbacks(it) }
        pendingAutoSpace = null
        backspaceRepeatTask?.let { backspaceHandler.removeCallbacks(it) }
        backspaceRepeatTask = null
        spellCheckerSession?.close()
        spellCheckerSession = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (!isSensitiveField()) {
            if (!clipboardListenerRegistered) {
                clipboardManager.addPrimaryClipChangedListener(clipboardListener)
                clipboardListenerRegistered = true
            }
        } else if (clipboardListenerRegistered) {
            clipboardManager.removePrimaryClipChangedListener(clipboardListener)
            clipboardListenerRegistered = false
        }
        ignoreExternalSelectionUntil = 0L
        beforeCursorWord = if (isSensitiveField() || currentInputConnection == null) "" else try { currentWordBeforeCursor() } catch (_: Exception) { null }
        updateSuggestions()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (android.os.SystemClock.uptimeMillis() < ignoreExternalSelectionUntil) return
        beforeCursorWord = null
    }

    override fun onFinishInput() {
        if (clipboardListenerRegistered) clipboardManager.removePrimaryClipChangedListener(clipboardListener)
        clipboardListenerRegistered = false
        pendingAutoSpace?.let { autoSpaceHandler.removeCallbacks(it) }
        pendingAutoSpace = null
        ignoreExternalSelectionUntil = 0L
        beforeCursorWord = null
        super.onFinishInput()
    }
}