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
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.aikeyboard.ai.SupabaseAuthClient
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var backendInput: EditText
    private lateinit var supabaseUrlInput: EditText
    private lateinit var anonKeyInput: EditText
    private lateinit var emailInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var status: TextView
    private val prefs by lazy { getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE) }
    private val tokenStore by lazy { SecureTokenStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 28)
        }
        val title = TextView(this).apply {
            text = "AI Keyboard"
            textSize = 28f
        }
        val description = TextView(this).apply {
            text = "Your keyboard. Every AI. One place.\nEnable the keyboard, connect your backend and sign in."
            textSize = 15f
            setPadding(0, 12, 0, 18)
        }
        backendInput = field("Backend URL (https://your-app.vercel.app)", InputType.TYPE_TEXT_VARIATION_URI)
        backendInput.setText(prefs.getString("backend_url", ""))
        supabaseUrlInput = field("Supabase project URL", InputType.TYPE_TEXT_VARIATION_URI)
        supabaseUrlInput.setText(prefs.getString("supabase_url", ""))
        anonKeyInput = field("Supabase publishable / anon key", InputType.TYPE_CLASS_TEXT)
        anonKeyInput.setText(prefs.getString("supabase_anon_key", ""))

        val saveConfig = Button(this).apply {
            text = "Save connection settings"
            setOnClickListener {
                val backend = backendInput.text.toString().trim()
                val supabase = supabaseUrlInput.text.toString().trim()
                val anon = anonKeyInput.text.toString().trim()
                if (!backend.startsWith("https://")) {
                    backendInput.error = "Enter an HTTPS backend URL"
                    return@setOnClickListener
                }
                if (!supabase.startsWith("https://") || anon.isBlank()) {
                    supabaseUrlInput.error = "Enter Supabase HTTPS URL and public anon key"
                    return@setOnClickListener
                }
                prefs.edit().putString("backend_url", backend)
                    .putString("supabase_url", supabase)
                    .putString("supabase_anon_key", anon).apply()
                status.text = "Connection settings saved."
            }
        }

        val authTitle = TextView(this).apply {
            text = "AI Keyboard account"
            textSize = 20f
            setPadding(0, 22, 0, 8)
        }
        emailInput = field("Email address", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        passwordInput = field("Password (minimum 8 characters)", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        status = TextView(this).apply {
            text = if (tokenStore.read().isNullOrBlank()) "Not signed in" else "Signed in on this device"
            setPadding(0, 12, 0, 12)
        }
        val signIn = Button(this).apply {
            text = "Sign in"
            setOnClickListener { authenticate(createAccount = false) }
        }
        val signUp = Button(this).apply {
            text = "Create account"
            setOnClickListener { authenticate(createAccount = true) }
        }
        val signOut = Button(this).apply {
            text = "Sign out"
            setOnClickListener {
                tokenStore.clear()
                status.text = "Signed out."
                Toast.makeText(this@MainActivity, "Session removed from this device.", Toast.LENGTH_SHORT).show()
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

        listOf(title, description, backendInput, supabaseUrlInput, anonKeyInput, saveConfig,
            authTitle, emailInput, passwordInput, signIn, signUp, signOut, status, enable, select)
            .forEach { root.addView(it) }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun field(hintText: String, variation: Int): EditText =
        EditText(this).apply {
            hint = hintText
            inputType = InputType.TYPE_CLASS_TEXT or variation
            setSingleLine(true)
        }

    private fun authenticate(createAccount: Boolean) {
        val supabaseUrl = supabaseUrlInput.text.toString().trim()
        val anonKey = anonKeyInput.text.toString().trim()
        val email = emailInput.text.toString().trim()
        val password = passwordInput.text.toString()
        if (!supabaseUrl.startsWith("https://") || anonKey.isBlank()) {
            status.text = "Save your Supabase project settings first."
            return
        }
        if (email.isBlank() || !email.contains("@")) {
            emailInput.error = "Enter a valid email"
            return
        }
        if (password.length < 8) {
            passwordInput.error = "Use at least 8 characters"
            return
        }
        status.text = if (createAccount) "Creating account…" else "Signing in…"
        thread {
            val result = SupabaseAuthClient(supabaseUrl, anonKey).let {
                if (createAccount) it.signUp(email, password) else it.signIn(email, password)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result.success && !result.accessToken.isNullOrBlank()) {
                    tokenStore.save(result.accessToken)
                    status.text = "Signed in successfully. Your AI Keyboard account is connected."
                    passwordInput.text.clear()
                } else {
                    status.text = result.message ?: "Authentication did not complete."
                }
            }
        }
    }
}
