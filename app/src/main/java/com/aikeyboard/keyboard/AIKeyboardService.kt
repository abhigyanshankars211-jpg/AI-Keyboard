package com.aikeyboard.keyboard

import android.inputmethodservice.InputMethodService
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputConnection
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast

class AIKeyboardService : InputMethodService() {
    private var shifted = false
    private var symbols = false
    private lateinit var keysContainer: LinearLayout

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
        toolbar.addView(toolButton("AI") {
            Toast.makeText(this, "AI assistant is coming in the next development phase.", Toast.LENGTH_SHORT).show()
        }, weightedParams())
        toolbar.addView(toolButton("Rewrite") {
            Toast.makeText(this, "AI writing tools are coming soon.", Toast.LENGTH_SHORT).show()
        }, weightedParams())
        toolbar.addView(toolButton("🎙") {
            Toast.makeText(this, "Voice input is coming soon.", Toast.LENGTH_SHORT).show()
        }, weightedParams())
        panel.addView(toolbar, LinearLayout.LayoutParams.MATCH_PARENT, dp(46))

        keysContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(keysContainer)
        renderKeys()
        return panel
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
        bottom.addView(keyButton("↵") { currentInputConnection?.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER)) }, keyParams(1.1f))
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
