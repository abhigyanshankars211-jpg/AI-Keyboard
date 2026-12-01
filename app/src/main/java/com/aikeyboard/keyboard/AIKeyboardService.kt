package com.aikeyboard.keyboard

import android.inputmethodservice.InputMethodService
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.aikeyboard.ai.AIRequest
import com.aikeyboard.ai.AIResult
import com.aikeyboard.ai.OpenAIProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AIKeyboardService : InputMethodService() {
    private var shifted = false
    private var symbols = false
    private lateinit var keysContainer: LinearLayout
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4, 6, 4, 8)
            setBackgroundColor(Color.rgb(24, 27, 33))
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        toolbar.addView(toolButton("AI") { showAiPrompt() }, weightedParams())
        toolbar.addView(toolButton("Rewrite") { runWritingAction("Rewrite the selected text clearly and naturally.") }, weightedParams())
        toolbar.addView(toolButton("🎙") {
            Toast.makeText(this, "Voice input is coming soon.", Toast.LENGTH_SHORT).show()
        }, weightedParams())
        panel.addView(toolbar, LinearLayout.LayoutParams.MATCH_PARENT, dp(46))

        keysContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(keysContainer)
        renderKeys()
        return panel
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
        if (isSensitiveField()) {
            Toast.makeText(this, "AI is disabled in password fields for your privacy.", Toast.LENGTH_LONG).show()
            return
        }
        val selected = currentInputConnection?.getSelectedText(0)?.toString().orEmpty()
        if (selected.isBlank()) {
            showAiPrompt(instruction)
            return
        }
        requestAi(selected, instruction)
    }

    private fun showAiPrompt(defaultInstruction: String = "Help me write or improve this text. Return the result only.") {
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
                setTextColor(Color.LTGRAY)
            })
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Ask OpenAI")
            .setView(wrapper)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Generate", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val prompt = input.text.toString().trim()
                        if (prompt.isBlank()) {
                            input.error = "Enter text first"
                        } else {
                            dialog.dismiss()
                            requestAi(prompt, defaultInstruction)
                        }
                    }
                }
                dialog.window?.setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
                dialog.show()
            }
    }

    private fun requestAi(prompt: String, instruction: String) {
        val prefs = getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
        val backendUrl = prefs.getString("backend_url", "").orEmpty()
        val token = prefs.getString("session_token", "").orEmpty()
        if (backendUrl.isBlank() || token.isBlank()) {
            Toast.makeText(this, "Set your backend URL and session token in AI Keyboard settings first.", Toast.LENGTH_LONG).show()
            return
        }

        val loading = android.app.ProgressDialog(this).apply {
            setMessage("Connecting to OpenAI…")
            setCancelable(false)
            window?.setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
            show()
        }
        serviceScope.launch {
            val result = OpenAIProvider(backendUrl) { token }.generate(
                AIRequest(prompt = prompt, instruction = instruction, model = "gpt-5.5")
            )
            loading.dismiss()
            when (result) {
                is AIResult.Success -> showAiResult(result.text)
                is AIResult.Failure -> Toast.makeText(this@AIKeyboardService, result.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showAiResult(text: String) {
        val output = TextView(this).apply {
            this.text = text
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val scroll = ScrollView(this).apply { addView(output) }
        AlertDialog.Builder(this)
            .setTitle("OpenAI result")
            .setView(scroll)
            .setNegativeButton("Close", null)
            .setNeutralButton("Copy", null)
            .setPositiveButton("Insert", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        currentInputConnection?.commitText(text, 1)
                        dialog.dismiss()
                    }
                    dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("AI response", text))
                        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
                    }
                }
                dialog.window?.setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
                dialog.show()
            }
    }

    private fun renderKeys() {
        keysContainer.removeAllViews()
        val rows = if (symbols) {
            listOf("1234567890", "@#$%&*-+()", "!?/;:\"'.,")
        } else {
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        }

        rows.forEachIndexed { index, row ->
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            if (index == 2 && !symbols) {
                line.addView(keyButton("⇧") { shifted = !shifted; renderKeys() }, keyParams(1.25f))
            }
            row.forEach { character ->
                val label = if (shifted && !symbols) character.uppercaseChar().toString() else character.toString()
                line.addView(keyButton(label) { commit(label) }, keyParams(1f))
            }
            if (index == 2 && !symbols) {
                line.addView(keyButton("⌫") { currentInputConnection?.deleteSurroundingText(1, 0) }, keyParams(1.25f))
            }
            keysContainer.addView(line, LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
        }

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottom.addView(keyButton(if (symbols) "ABC" else "?123") {
            symbols = !symbols
            renderKeys()
        }, keyParams(1.35f))
        bottom.addView(keyButton(",") { commit(",") }, keyParams(0.8f))
        bottom.addView(keyButton("English") { }, keyParams(1f))
        bottom.addView(keyButton("space") { currentInputConnection?.commitText(" ", 1) }, keyParams(4f))
        bottom.addView(keyButton(".") { commit(".") }, keyParams(0.8f))
        bottom.addView(keyButton("↵") {
            currentInputConnection?.performEditorAction(currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_UNSPECIFIED)
        }, keyParams(1.1f))
        keysContainer.addView(bottom, LinearLayout.LayoutParams.MATCH_PARENT, dp(50))
    }

    private fun commit(value: String) {
        currentInputConnection?.commitText(value, 1)
        if (shifted) {
            shifted = false
            renderKeys()
        }
    }

    private fun toolButton(label: String, action: () -> Unit) = keyButton(label, action)

    private fun keyButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(54, 61, 72))
            setPadding(0, 0, 0, 0)
            minWidth = 0
            minimumWidth = 0
            minimumHeight = 0
            setOnClickListener { action() }
        }

    private fun keyParams(weight: Float) =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
            setMargins(dp(2), dp(2), dp(2), dp(2))
        }

    private fun weightedParams() =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
