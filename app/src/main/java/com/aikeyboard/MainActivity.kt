package com.aikeyboard

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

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
            text = "Your keyboard. Every AI. One place.\n\n1. Enable AI Keyboard in Android settings.\n2. Select it as your current keyboard.\n3. Configure your secure AI backend below."
            textSize = 15f
            setPadding(0, 18, 0, 20)
        }
        val backendInput = EditText(this).apply {
            hint = "Backend URL (https://your-domain.com)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        val tokenInput = EditText(this).apply {
            hint = "Short-lived app session token"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val prefs = getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE)
        backendInput.setText(prefs.getString("backend_url", ""))
        tokenInput.setText(prefs.getString("session_token", ""))

        val save = Button(this).apply {
            text = "Save AI connection"
            setOnClickListener {
                val url = backendInput.text.toString().trim()
                val token = tokenInput.text.toString().trim()
                if (!url.startsWith("https://")) {
                    backendInput.error = "Use a secure HTTPS URL"
                    return@setOnClickListener
                }
                if (token.isBlank()) {
                    tokenInput.error = "A valid session token is required"
                    return@setOnClickListener
                }
                prefs.edit()
                    .putString("backend_url", url)
                    .putString("session_token", token)
                    .apply()
                Toast.makeText(this@MainActivity, "AI connection settings saved on this device.", Toast.LENGTH_SHORT).show()
            }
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
        root.addView(backendInput)
        root.addView(tokenInput)
        root.addView(save)
        root.addView(enable)
        root.addView(select)
        setContentView(root)
    }
}
