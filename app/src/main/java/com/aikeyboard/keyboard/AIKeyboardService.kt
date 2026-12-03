package com.aikeyboard.keyboard

import android.app.AlertDialog
import android.app.ProgressDialog
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.graphics.Color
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
import android.widget.EditText
import android.widget.LinearLayout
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
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val panelColor = Color.rgb(25, 27, 40)
    private val keyColor = Color.rgb(51, 56, 69)
    private val specialColor = Color.rgb(66, 71, 105)
    private val labelColor = Color.rgb(239, 241, 250)

    override fun onDestroy() {
        spellCheckerSession?.close()
        spellCheckerSession = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        updateSuggestions()
    }

    override fun onCreateInputView(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(7))
            setBackgroundColor(panelColor)
            setOnApplyWindowInsetsListener { view, insets ->
                val bottomInset = insets.systemWindowInsetBottom
                view.setPadding(dp(5), dp(5), dp(5), dp(7) + bottomInset)
                insets
            }
        }

        val toolbarActions = listOf<() -> Unit>(
            {
                Toast.makeText(this@AIKeyboardService, "AI prompt opened", Toast.LENGTH_SHORT).show()
                showAiPrompt()
            },
            { runWritingAction("Rewrite the selected text clearly and naturally.") },
            { Toast.makeText(this@AIKeyboardService, "Voice input is coming soon.", Toast.LENGTH_SHORT).show() }
        )
        val toolbarLabels = listOf("✦ AI", "Rewrite", "🎙")
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = false
            isFocusable = false
            toolbarLabels.forEachIndexed { index, label ->
                val actionButton = android.widget.Button(this@AIKeyboardService).apply {
                    text = label
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setTextColor(labelColor)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    background = roundedKey(specialColor, 10)
                    isAllCaps = false
                    isClickable = true
                    isFocusable = true
                    isEnabled = true
                    minHeight = 0
                    minimumHeight = 0
                    minWidth = 0
                    minimumWidth = 0
                    stateListAnimator = null
                    setPadding(dp(4), 0, dp(4), 0)
                    contentDescription = when (index) {
                        0 -> "Open AI prompt"
                        1 -> "Rewrite text with AI"
                        else -> "Voice input"
                    }
                    setOnClickListener { view ->
                        view.isPressed = true
                        toolbarActions[index].invoke()
                    }
                }
                addView(actionButton, toolParams())
            }
        }
        panel.addView(toolbar, LinearLayout.LayoutParams.MATCH_PARENT, dp(48))

        suggestionContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        repeat(3) {
            val suggestion = TextView(this).apply {
                textSize = 14f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(labelColor)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                isClickable = true
                setOnClickListener {
                    val word = text?.toString().orEmpty()
                    if (word.isNotBlank()) replaceCurrentWord(word)
                }
            }
            suggestionViews.add(suggestion)
            suggestionContainer.addView(suggestion, LinearLayout.LayoutParams(0, dp(38), 1f))
        }
        panel.addView(suggestionContainer)

        keysContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(keysContainer)
        renderKeys()
        ensureSpellCheckerSession()
        updateSuggestions()
        return panel
    }

    private fun ensureSpellCheckerSession() {
        if (spellCheckerSession != null) return
        try {
            val manager = getSystemService(TEXT_SERVICES_MANAGER_SERVICE) as? TextServicesManager ?: return
            spellCheckerSession = manager.newSpellCheckerSession(
                null,
                Locale.getDefault(),
                object : SpellCheckerSession.SpellCheckerSessionListener {
                    override fun onGetSuggestions(results: Array<SuggestionsInfo>) {
                        val result = results.firstOrNull() ?: return
                        val sequence = result.sequence
                        val word = requestedWord
                        val options = (0 until result.suggestionsCount)
                            .mapNotNull { result.getSuggestionAt(it) }
                            .filter { it.isNotBlank() && !it.equals(word, ignoreCase = true) }
                            .distinct()
                            .take(3)
                        Handler(Looper.getMainLooper()).post {
                            if (sequence == suggestionRequestSequence &&
                                word.isNotBlank() &&
                                word == currentWordBeforeCursor()
                            ) {
                                showSuggestionOptions(options)
                            }
                        }
                    }

                    override fun onGetSentenceSuggestions(results: Array<android.view.textservice.SentenceSuggestionsInfo>) {
                        // Suggestions are requested one word at a time.
                    }
                },
                true
            )
        } catch (_: Exception) {
            spellCheckerSession = null
        }
    }

    private fun currentWordBeforeCursor(): String {
        val before = currentInputConnection?.getTextBeforeCursor(100, 0)?.toString().orEmpty()
        return Regex("[\\p{L}']+$").find(before)?.value.orEmpty()
    }

    private fun updateSuggestions() {
        if (!::suggestionContainer.isInitialized) return
        if (isSensitiveField() || symbols || currentInputConnection == null) {
            requestedWord = ""
            suggestionRequestSequence += 1
            showSuggestionOptions(emptyList())
            return
        }
        val word = currentWordBeforeCursor()
        if (word.length < 2) {
            requestedWord = ""
            showSuggestionOptions(emptyList())
            return
        }
        requestedWord = word
        suggestionRequestSequence += 1
        ensureSpellCheckerSession()
        try {
            spellCheckerSession?.getSuggestions(TextInfo(word, 0, suggestionRequestSequence), 3)
        } catch (_: Exception) {
            showSuggestionOptions(emptyList())
        }
    }

    private fun showSuggestionOptions(options: List<String>) {
        if (!::suggestionContainer.isInitialized) return
        if (options.isEmpty()) {
            suggestionContainer.visibility = View.GONE
            suggestionViews.forEach { it.text = "" }
            return
        }
        suggestionContainer.visibility = View.VISIBLE
        suggestionViews.forEachIndexed { index, view ->
            view.text = options.getOrNull(index).orEmpty()
            view.visibility = if (index < options.size) View.VISIBLE else View.INVISIBLE
        }
    }

    private fun replaceCurrentWord(replacement: String) {
        val connection = currentInputConnection ?: return
        val word = currentWordBeforeCursor()
        if (word.isBlank()) return
        connection.beginBatchEdit()
        try {
            connection.deleteSurroundingText(word.length, 0)
            connection.commitText(replacement, 1)
        } finally {
            connection.endBatchEdit()
        }
        updateSuggestions()
    }

    private fun deleteBackward() {
        val connection = currentInputConnection ?: return
        connection.beginBatchEdit()
        try {
            val selectedText = connection.getSelectedText(0)
            if (!selectedText.isNullOrEmpty()) {
                connection.commitText("", 1)
            } else {
                val deleted = connection.deleteSurroundingTextInCodePoints(1, 0)
                if (!deleted) {
                    connection.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DEL))
                    connection.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DEL))
                }
            }
        } finally {
            connection.endBatchEdit()
        }
        updateSuggestions()
    }

    private fun isSensitiveField(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        val fieldClass = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        if (fieldClass == InputType.TYPE_CLASS_TEXT) {
            return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        }
        return fieldClass == InputType.TYPE_CLASS_NUMBER &&
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    private fun runWritingAction(instruction: String) {
        Toast.makeText(this, "Rewrite tapped", Toast.LENGTH_SHORT).show()
        if (isSensitiveField()) {
            Toast.makeText(this, "AI is disabled in password fields for your privacy.", Toast.LENGTH_LONG).show()
            return
        }
        val connection = currentInputConnection
        if (connection == null) {
            Toast.makeText(this, "Open a text field first, then try Rewrite.", Toast.LENGTH_LONG).show()
            return
        }
        val selectedText = connection.getSelectedText(0)?.toString().orEmpty()
        if (selectedText.isNotBlank()) {
            requestAi(selectedText, instruction, replaceBeforeCursor = false)
            return
        }
        val textBeforeCursor = connection.getTextBeforeCursor(500, 0)?.toString().orEmpty()
        if (textBeforeCursor.isBlank()) {
            Toast.makeText(this, "Type something first or select text to rewrite.", Toast.LENGTH_LONG).show()
            return
        }
        requestAi(textBeforeCursor, instruction, replaceBeforeCursor = true)
    }

    private fun attachDialogToKeyboard(dialog: android.app.Dialog) {
        val imeToken = window?.window?.decorView?.windowToken
        dialog.window?.apply {
            setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
            if (imeToken != null) {
                attributes = attributes.apply { token = imeToken }
            }
        }
    }

    private fun showAiPrompt(defaultInstruction: String = "Help me write or improve this text. Return the result only.") {
        Toast.makeText(this, "AI tapped", Toast.LENGTH_SHORT).show()
        if (isSensitiveField()) {
            Toast.makeText(this, "AI is disabled in password fields for your privacy.", Toast.LENGTH_LONG).show()
            return
        }
        val selected = currentInputConnection?.getSelectedText(0)?.toString().orEmpty()
        val input = EditText(this).apply {
            setText(selected)
            hint = "Type a prompt or select text in the app first"
            minLines = 3
            maxLines = 7
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(TextView(this@AIKeyboardService).apply {
                text = "Only the text you submit here is sent to AI."
                textSize = 12f
                setTextColor(Color.DKGRAY)
            })
            addView(input)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Ask OpenAI")
            .setView(wrapper)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Generate", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val prompt = input.text.toString().trim()
                if (prompt.isBlank()) input.error = "Enter text first"
                else {
                    dialog.dismiss()
                    requestAi(prompt, defaultInstruction)
                }
            }
        }
        attachDialogToKeyboard(dialog)
        dialog.show()
    }

    private fun requestAi(prompt: String, instruction: String, replaceBeforeCursor: Boolean = false) {
        val prefs = getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
        val backendUrl = prefs.getString("backend_url", "").orEmpty()
        val token = com.aikeyboard.SecureTokenStore(this).read().orEmpty()
        if (backendUrl.isBlank() || token.isBlank()) {
            Toast.makeText(this, "Save your backend URL and sign in first.", Toast.LENGTH_LONG).show()
            return
        }
        val loading = ProgressDialog(this).apply {
            setMessage("Rewriting with AI…")
            setCancelable(false)
        }
        attachDialogToKeyboard(loading)
        loading.show()
        serviceScope.launch {
            try {
                val result = OpenAIProvider(backendUrl) { token }.generate(AIRequest(prompt = prompt, instruction = instruction))
                if (loading.isShowing) loading.dismiss()
                when (result) {
                    is AIResult.Success -> showAiResult(result.text, prompt, replaceBeforeCursor)
                    is AIResult.Failure -> showAiError(result.message)
                }
            } catch (error: Exception) {
                if (loading.isShowing) loading.dismiss()
                showAiError(error.message ?: "Rewrite failed. Please try again.")
            }
        }
    }

    private fun showAiError(message: String) {
        val dialog = AlertDialog.Builder(this)
            .setTitle("AI request failed")
            .setMessage(message)
            .setPositiveButton("OK", null)
            .create()
        attachDialogToKeyboard(dialog)
        dialog.show()
    }

    private fun showAiResult(text: String, originalPrompt: String, replaceBeforeCursor: Boolean) {
        val output = TextView(this).apply {
            this.text = text
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(18, 18, 18))
            addView(output)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("OpenAI result")
            .setView(scroll)
            .setNegativeButton("Close", null)
            .setNeutralButton("Copy", null)
            .setPositiveButton("Insert", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val connection = currentInputConnection
                if (connection == null) {
                    Toast.makeText(this@AIKeyboardService, "The text field is no longer available.", Toast.LENGTH_LONG).show()
                } else {
                    if (replaceBeforeCursor) connection.deleteSurroundingText(originalPrompt.length, 0)
                    connection.commitText(text, 1)
                    dialog.dismiss()
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("AI response", text))
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
            }
        }
        attachDialogToKeyboard(dialog)
        dialog.show()
        applyDarkDialog(dialog)
    }

    private fun applyDarkDialog(dialog: AlertDialog) {
        val darkBackground = Color.rgb(18, 18, 18)
        val whiteText = Color.WHITE
        val accent = Color.rgb(130, 180, 255)
        dialog.window?.setBackgroundDrawable(
            GradientDrawable().apply {
                setColor(darkBackground)
                cornerRadius = dp(22).toFloat()
            }
        )
        val titleId = resources.getIdentifier("alertTitle", "id", "android")
        if (titleId != 0) dialog.findViewById<TextView>(titleId)?.setTextColor(whiteText)
        dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(whiteText)
        listOf(
            AlertDialog.BUTTON_POSITIVE,
            AlertDialog.BUTTON_NEGATIVE,
            AlertDialog.BUTTON_NEUTRAL
        ).forEach { which ->
            dialog.getButton(which)?.setTextColor(accent)
        }
    }

    private fun renderKeys() {
        keysContainer.removeAllViews()
        val rows = if (symbols) {
            listOf("1234567890", "@#$%&*-+()", "\"!?/;:\"'.,\"")
        } else {
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        }
        rows.forEachIndexed { index, row ->
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            if (index == 2 && !symbols) line.addView(keyButton("⬆", special = true) {
                shifted = !shifted
                renderKeys()
            }, keyParams(1.35f))
            row.forEach { character ->
                val keyLabel = if (shifted && !symbols) character.uppercaseChar().toString() else character.toString()
                line.addView(keyButton(keyLabel) { commit(keyLabel) }, keyParams(1f))
            }
            if (index == 2 && !symbols) line.addView(keyButton("⌫", special = true) {
                deleteBackward()
            }, keyParams(1.35f))
            keysContainer.addView(line, LinearLayout.LayoutParams.MATCH_PARENT, dp(53))
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottom.addView(keyButton(if (symbols) "ABC" else "?123", special = true) {
            symbols = !symbols
            shifted = false
            renderKeys()
        }, keyParams(1.45f))
        bottom.addView(keyButton(",", special = true) { commit(",") }, keyParams(0.78f))
        bottom.addView(keyButton("☺") { commit("😊") }, keyParams(0.95f))
        bottom.addView(keyButton("") {
            currentInputConnection?.commitText(" ", 1)
            updateSuggestions()
        }, keyParams(4.1f))
        bottom.addView(keyButton(".") { commit(".") }, keyParams(0.78f))
        bottom.addView(keyButton("↵", special = true) {
            val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_UNSPECIFIED
            if (action != EditorInfo.IME_ACTION_UNSPECIFIED && currentInputConnection?.performEditorAction(action) == true) return@keyButton
            currentInputConnection?.commitText("\n", 1)
        }, keyParams(1.3f))
        keysContainer.addView(bottom, LinearLayout.LayoutParams.MATCH_PARENT, dp(57))
    }

    private fun commit(value: String) {
        currentInputConnection?.commitText(value, 1)
        updateSuggestions()
        if (shifted) {
            shifted = false
            renderKeys()
        }
    }

    private fun keyButton(label: String, special: Boolean = false, action: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = if (label.length == 1) 21f else 14f
        gravity = Gravity.CENTER
        includeFontPadding = false
        setTextColor(labelColor)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = roundedKey(if (special) specialColor else keyColor, 10)
        setPadding(0, 0, 0, 0)
        minHeight = 0
        minimumHeight = 0
        minWidth = 0
        minimumWidth = 0
        isClickable = true
        isFocusable = false
        setOnClickListener { action() }
    }

    private fun roundedKey(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun keyParams(weight: Float) = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
        // Keep gaps small so each key gets a larger touch target.
        setMargins(dp(1), dp(2), dp(1), dp(2))
    }

    private fun toolParams() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
        setMargins(dp(3), dp(1), dp(3), dp(1))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
