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
    // Letter keys kept so Shift only relabels them instead of rebuilding the keyboard.
    private val letterKeyViews = mutableListOf<TextView>()
    // Local mirror of the word before the cursor. Avoids an editor IPC on every tap.
    private var beforeCursorWord: String? = null
    private var ignoreExternalSelectionUntil = 0L
    // Set by commit(); the pressed key copies it so two-thumb taps do not share one undo.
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
