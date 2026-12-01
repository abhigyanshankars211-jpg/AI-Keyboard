package com.aikeyboard

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 28)
        }

        val title = TextView(this).apply {
            text = "AI Keyboard"
            textSize = 28f
        }
        val description = TextView(this).apply {
            text = "Your keyboard. Every AI. One place.\n\nStep 1: Enable AI Keyboard in Android settings.\nStep 2: Select it as your current keyboard."
            textSize = 16f
            setPadding(0, 18, 0, 24)
        }
        val enable = Button(this).apply {
            text = "Enable AI Keyboard"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }
        val select = Button(this).apply {
            text = "Choose AI Keyboard"
            setOnClickListener {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        }
        root.addView(title)
        root.addView(description)
        root.addView(enable)
        root.addView(select)
        setContentView(root)
    }
}
