package com.aikeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.aikeyboard.ai.FirebaseAuthClient
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var backendInput: EditText
    private lateinit var firebaseApiKeyInput: EditText
    private lateinit var emailInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var status: TextView

    private val prefs by lazy { getSharedPreferences("ai_keyboard_settings", MODE_PRIVATE) }
    private val tokenStore by lazy { SecureTokenStore(this) }

    private val page = Color.rgb(10, 14, 25)
    private val surface = Color.rgb(20, 27, 44)
    private val fieldSurface = Color.rgb(13, 19, 33)
    private val primary = Color.rgb(116, 103, 255)
    private val accent = Color.rgb(63, 205, 180)
    private val textMain = Color.rgb(244, 246, 252)
    private val textMuted = Color.rgb(158, 169, 190)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = page
        window.navigationBarColor = page
        window.decorView.systemUiVisibility = 0

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(76))
            setBackgroundColor(page)
        }

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = TextView(this).apply {
            text = "AI"
            textSize = 20f
            typeface = Typeface.create("Roboto", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = rounded(primary, 16)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        brand.addView(label("AI Keyboard", 22f, textMain, true))
        brand.addView(label("SMART TYPING • POWERED BY AI", 10f, accent, true))
        brandRow.addView(logo)
        brandRow.addView(brand)
        content.addView(brandRow)

        content.addView(label(
            "Your keyboard. Every AI. One place.",
            16f, textMuted, false
        ), marginParams(top = 18, bottom = 18))

        val setupCard = card()
        setupCard.addView(sectionTitle("CONNECT YOUR AI"))
        setupCard.addView(label("Connect your Vercel backend and Firebase project.", 13f, textMuted, false),
            marginParams(top = 5, bottom = 14))

        backendInput = field("Backend URL  •  https://ai-keyboard-opal.vercel.app", InputType.TYPE_TEXT_VARIATION_URI)
        val savedBackendUrl = prefs.getString("backend_url", null)
        val productionBackendUrl = BuildConfig.BACKEND_BASE_URL.ifBlank { "https://ai-keyboard-opal.vercel.app" }
        val effectiveBackendUrl = if (savedBackendUrl.isNullOrBlank() ||
            (savedBackendUrl.contains("ai-keyboard-opal.vercel.app") || savedBackendUrl.contains("ai-keyboard-abhigyanshankars211-jpg.vercel.app"))) {
            productionBackendUrl
        } else savedBackendUrl
        backendInput.setText(effectiveBackendUrl)
        if (effectiveBackendUrl != savedBackendUrl) {
            prefs.edit().putString("backend_url", effectiveBackendUrl).apply()
        }
        firebaseApiKeyInput = field("Firebase Web API key", InputType.TYPE_CLASS_TEXT)
        firebaseApiKeyInput.setText(BuildConfig.FIREBASE_WEB_API_KEY)
        prefs.edit().putString("firebase_web_api_key", BuildConfig.FIREBASE_WEB_API_KEY)
            .putString("backend_url", productionBackendUrl).apply()

        setupCard.addView(backendInput, marginParams(bottom = 10))
        setupCard.addView(firebaseApiKeyInput, marginParams(bottom = 14))

        val saveConfig = actionButton("Save connection settings", primary, Color.WHITE) {
            val backend = backendInput.text.toString().trim()
            val firebaseKey = firebaseApiKeyInput.text.toString().trim()
            if (!backend.startsWith("https://")) {
                backendInput.error = "Enter a secure HTTPS backend URL"
                return@actionButton
            }
            if (firebaseKey.isBlank()) {
                firebaseApiKeyInput.error = "Enter your Firebase Web API key"
                return@actionButton
            }
            try {
                prefs.edit().putString("backend_url", backend)
                    .putString("firebase_web_api_key", firebaseKey).apply()
                Toast.makeText(this, "Connection settings saved.", Toast.LENGTH_SHORT).show()
                if (::status.isInitialized) {
                    setStatus("Connection settings saved on this device.", true)
                }
            } catch (error: Exception) {
                Toast.makeText(this, "Could not save settings: ${error.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
            }
        }
        setupCard.addView(saveConfig)
        // Customer build: connection details are preconfigured and never shown to users.
        setupCard.visibility = android.view.View.GONE
        content.addView(setupCard, marginParams(bottom = 16))

        val accountCard = card()
        accountCard.addView(sectionTitle("YOUR ACCOUNT"))
        accountCard.addView(label("Sign in or create an account to use AI features.", 13f, textMuted, false),
            marginParams(top = 5, bottom = 14))

        emailInput = field("Email address", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        passwordInput = field("Password  •  minimum 8 characters", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        accountCard.addView(emailInput, marginParams(bottom = 10))
        accountCard.addView(passwordInput, marginParams(bottom = 14))

        val signIn = actionButton("Sign in", primary, Color.WHITE) { authenticate(createAccount = false) }
        val signUp = actionButton("Create account", Color.rgb(43, 49, 75), Color.WHITE) { authenticate(createAccount = true) }
        val signOut = actionButton("Sign out", Color.rgb(35, 42, 61), textMuted) {
            tokenStore.clear()
            setStatus("Signed out. Your saved session was cleared.", false)
            Toast.makeText(this, "Signed out", Toast.LENGTH_SHORT).show()
        }
        accountCard.addView(signIn, marginParams(bottom = 9))
        accountCard.addView(signUp, marginParams(bottom = 9))
        accountCard.addView(signOut, marginParams(bottom = 12))

        status = label(
            if (tokenStore.read().isNullOrBlank()) "●  Not signed in" else "●  Signed in on this device",
            12f, textMuted, false
        )
        status.setPadding(dp(12), dp(11), dp(12), dp(11))
        status.background = rounded(fieldSurface, 12)
        accountCard.addView(status)
        content.addView(accountCard, marginParams(bottom = 16))

        val typingCard = card()
        typingCard.addView(sectionTitle("TYPING PREFERENCES"))
        typingCard.addView(label("Automatically add a space after a short pause when you finish a word. Supports English, Hindi and Hinglish text.", 13f, textMuted, false),
            marginParams(top = 6, bottom = 10))
        val autoSpaceSwitch = Switch(this).apply {
            text = "Auto Space"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("auto_space_enabled", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("auto_space_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Auto Space ON" else "Auto Space OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(autoSpaceSwitch)
        typingCard.addView(label(
            "Flash each pressed key with a gentle pastel rainbow colour, then smoothly return to the original keyboard colour.",
            13f, textMuted, false
        ), marginParams(top = 14, bottom = 10))
        val softRainbowSwitch = Switch(this).apply {
            text = "Soft Rainbow Key Effect"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("soft_rainbow_keys_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("soft_rainbow_keys_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Soft Rainbow ON" else "Soft Rainbow OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(softRainbowSwitch)
        typingCard.addView(label(
            "Play a soft piano-like note when you tap alphabet keys. Sound is generated on-device and works offline.",
            13f, textMuted, false
        ), marginParams(top = 14, bottom = 10))
        val pianoToneSwitch = Switch(this).apply {
            text = "Piano Key Tone"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("piano_tone_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("piano_tone_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Piano Tone ON" else "Piano Tone OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(pianoToneSwitch)
        typingCard.addView(label(
            "When enabled, Gyan AI checks a completed sentence after you type . ! or ?. The sentence is sent to your configured AI service only while this option is ON. Suggestions never replace your text unless you tap them. Disabled in password and other sensitive fields.",
            13f, textMuted, false
        ), marginParams(top = 14, bottom = 10))
        val grammarSwitch = Switch(this).apply {
            text = "Smart Grammar Suggestions (AI)"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("smart_grammar_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("smart_grammar_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Smart Grammar ON" else "Smart Grammar OFF", Toast.LENGTH_SHORT).show()
            }
        }
        val alphabetVoiceSwitch = Switch(this).apply {
            text = "Alphabet Voice (A–Z)"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("key_pronunciation_alphabet_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("key_pronunciation_alphabet_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Alphabet Voice ON" else "Alphabet Voice OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(alphabetVoiceSwitch)
        typingCard.addView(label(
            "Speak the name of each pressed number key (0–9). This setting works independently of Alphabet Voice and Piano Key Tone.",
            13f, textMuted, false
        ), marginParams(top = 12, bottom = 8))
        val numberVoiceSwitch = Switch(this).apply {
            text = "Number Voice (0–9)"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("key_pronunciation_number_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("key_pronunciation_number_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Number Voice ON" else "Number Voice OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(label(
            "Speak the name of each pressed number key (0–9). This setting works independently of Alphabet Voice and Piano Key Tone.",
            13f, textMuted, false
        ), marginParams(top = 12, bottom = 8))
        val numberVoiceSwitch = Switch(this).apply {
            text = "Number Voice (0–9)"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("key_pronunciation_number_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("key_pronunciation_number_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Number Voice ON" else "Number Voice OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(numberVoiceSwitch)
        typingCard.addView(grammarSwitch)
        typingCard.addView(label(
            "Highlight the incorrect grammar word in red in the keyboard suggestion area. Availability of inline colouring inside other apps depends on the app.",
            13f, textMuted, false
        ), marginParams(top = 14, bottom = 8))
        val grammarHighlightSwitch = Switch(this).apply {
            text = "Grammar Error Highlight (Red)"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("grammar_red_highlight_enabled", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("grammar_red_highlight_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Grammar Red Highlight ON" else "Grammar Red Highlight OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(grammarHighlightSwitch)
        val spellingHighlightSwitch = Switch(this).apply {
            text = "English Spelling Highlight (Yellow)"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("spelling_yellow_highlight_enabled", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("spelling_yellow_highlight_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Spelling Highlight ON" else "Spelling Highlight OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(spellingHighlightSwitch)
        val autoCorrectSwitch = Switch(this).apply {
            text = "English AutoCorrect"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("english_autocorrect_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("english_autocorrect_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "English AutoCorrect ON" else "English AutoCorrect OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(autoCorrectSwitch)
        typingCard.addView(label(
            "Show an English word's Hindi meaning with Roman Hindi pronunciation when you finish it with a space or punctuation. First-time meanings are fetched online and saved on this device for future offline use. Only completed words without a saved meaning are sent to the translation service; disabled in password fields.",
            13f, textMuted, false
        ), marginParams(top = 14, bottom = 8))
        val liveMeaningSwitch = Switch(this).apply {
            text = "Live Word Meaning (Offline Saved)"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("live_word_meaning_enabled", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("live_word_meaning_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Live Word Meaning ON" else "Live Word Meaning OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(liveMeaningSwitch)
        typingCard.addView(label(
            "Show one common English meaning for supported Hinglish/Roman Hindi words when completed with a space or punctuation. Uses an on-device word list and works offline; unsupported words are left unchanged.",
            13f, textMuted, false
        ), marginParams(top = 14, bottom = 8))
        val hinglishMeaningSwitch = Switch(this).apply {
            text = "Hinglish → English Meaning"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("hinglish_english_meaning_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("hinglish_english_meaning_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Hinglish → English ON" else "Hinglish → English OFF", Toast.LENGTH_SHORT).show()
            }
        }
        typingCard.addView(hinglishMeaningSwitch)
        content.addView(typingCard, marginParams(bottom = 16))

        val buddyCard = card()
        buddyCard.addView(sectionTitle("KEYBOARD BUDDY"))
        buddyCard.addView(label(
            "Show the tiny walking character only while the keyboard is open in supported apps.",
            13f, textMuted, false
        ), marginParams(top = 6, bottom = 10))
        val buddySwitch = Switch(this).apply {
            text = "Keyboard Buddy"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("keyboard_buddy_enabled", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("keyboard_buddy_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Keyboard Buddy ON" else "Keyboard Buddy OFF", Toast.LENGTH_SHORT).show()
            }
        }
        buddyCard.addView(buddySwitch)
        content.addView(buddyCard, marginParams(bottom = 16))

        val fallingWordsCard = card()
        fallingWordsCard.addView(sectionTitle("FALLING WORDS"))
        fallingWordsCard.addView(label(
            "Animate each completed word as it falls into the message field. The text is inserted normally without delaying typing.",
            13f, textMuted, false
        ), marginParams(top = 6, bottom = 10))
        val fallingWordsSwitch = Switch(this).apply {
            text = "Falling Words"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("falling_words_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("falling_words_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Falling Words ON" else "Falling Words OFF", Toast.LENGTH_SHORT).show()
            }
        }
        fallingWordsCard.addView(fallingWordsSwitch)
        content.addView(fallingWordsCard, marginParams(bottom = 16))


        val animationCard = card()
        animationCard.addView(sectionTitle("NEW ANIMATIONS"))
        animationCard.addView(label(
            "Show completed words popping upward above the message box. Independent of the existing Falling Words setting.",
            13f, textMuted, false
        ), marginParams(top = 6, bottom = 10))
        val popUpSwitch = Switch(this).apply {
            text = "Word Pop-up"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("word_popup_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("word_popup_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Word Pop-up ON" else "Word Pop-up OFF", Toast.LENGTH_SHORT).show()
            }
        }
        animationCard.addView(popUpSwitch)
        animationCard.addView(label(
            "Speak each completed word once when its Word Pop-up animation starts. Uses the device's text-to-speech voice and does not change the animation.",
            13f, textMuted, false
        ), marginParams(top = 12, bottom = 8))
        val wordVoiceSwitch = Switch(this).apply {
            text = "Word Voice (Speak Full Word)"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("word_popup_voice_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("word_popup_voice_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Word Voice ON" else "Word Voice OFF", Toast.LENGTH_SHORT).show()
            }
        }
        animationCard.addView(wordVoiceSwitch)
        animationCard.addView(label(
            "Make the cat jump and burst into golden sparkles when a supported app exposes its Send button click event.",
            13f, textMuted, false
        ), marginParams(top = 12, bottom = 10))
        val catBurstSwitch = Switch(this).apply {
            text = "Cat Send Celebration"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("cat_send_burst_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("cat_send_burst_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Cat Send Celebration ON" else "Cat Send Celebration OFF", Toast.LENGTH_SHORT).show()
            }
        }
        animationCard.addView(catBurstSwitch)
        animationCard.addView(label(
            "Play a full-screen fire and sparkle effect when a special phrase is sent or received in supported chat apps.",
            13f, textMuted, false
        ), marginParams(top = 14, bottom = 10))
        val gyanCelebrationSwitch = Switch(this).apply {
            text = "Gyan Celebration"
            textSize = 15f
            setTextColor(textMain)
            isChecked = prefs.getBoolean("gyan_celebration_enabled", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("gyan_celebration_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Gyan Celebration ON" else "Gyan Celebration OFF", Toast.LENGTH_SHORT).show()
            }
        }
        animationCard.addView(gyanCelebrationSwitch)
        content.addView(animationCard, marginParams(bottom = 16))

        val keyboardCard = card()
        keyboardCard.addView(sectionTitle("ENABLE YOUR KEYBOARD"))
        keyboardCard.addView(label("Activate AI Keyboard in Android settings, then select it as your current keyboard.", 13f, textMuted, false),
            marginParams(top = 5, bottom = 14))
        keyboardCard.addView(actionButton("Enable AI Keyboard", accent, Color.rgb(8, 24, 30)) {
            openInputMethodSettings()
        }, marginParams(bottom = 9))
        keyboardCard.addView(actionButton("Choose AI Keyboard", surface, textMain) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        })
        content.addView(keyboardCard, marginParams(bottom = 16))

        val accessibilityCard = card()
        accessibilityCard.addView(sectionTitle("CROSS-APP SMART REPLY"))
        accessibilityCard.addView(label(
            "Optional Accessibility access. Works across apps when Android exposes an explicitly selected text range. It captures only that selected range, not whole screens or conversations, and skips password fields. It does not send messages. Some apps do not expose selected text, so availability varies.",
            13f, textMuted, false
        ), marginParams(top = 7, bottom = 12))
        accessibilityCard.addView(actionButton("Enable cross-app text selection", primary, Color.WHITE) {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "Open Android Settings > Accessibility > AI Keyboard message selection.", Toast.LENGTH_LONG).show()
            }
        })
        content.addView(accessibilityCard)

        val footer = label("Your keystrokes are not sent to AI automatically. Only text you submit to an AI action is shared.", 11f, textMuted, false)
        footer.gravity = Gravity.CENTER
        content.addView(footer, marginParams(top = 18))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, 0, 0, dp(28))
            setBackgroundColor(page)
            addView(content)
        }
        setContentView(scroll)
    }

    private fun openInputMethodSettings() {
        val settingsIntent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
        try {
            if (settingsIntent.resolveActivity(packageManager) != null) {
                startActivity(settingsIntent)
            } else {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (error: Exception) {
                Toast.makeText(
                    this,
                    "Android Settings could not be opened. Go to Settings > System settings > Keyboard & input method.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun authenticate(createAccount: Boolean) {
        val firebaseApiKey = BuildConfig.FIREBASE_WEB_API_KEY.trim()
        val email = emailInput.text.toString().trim()
        val password = passwordInput.text.toString()
        if (firebaseApiKey.isBlank()) {
            setStatus("App configuration is incomplete. Please install the latest official build.", false)
            return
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
        setStatus(if (createAccount) "Creating your account…" else "Signing in…", false)
        thread {
            val result = FirebaseAuthClient(firebaseApiKey).let {
                if (createAccount) it.signUp(email, password) else it.signIn(email, password)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result.success && !result.accessToken.isNullOrBlank()) {
                    tokenStore.save(result.accessToken)
                    passwordInput.text.clear()
                    setStatus("Signed in successfully. Your account is connected.", true)
                } else {
                    setStatus(result.message ?: "Authentication did not complete.", false)
                }
            }
        }
    }

    private fun setStatus(message: String, success: Boolean) {
        status.text = (if (success) "●  " else "•  ") + message
        status.setTextColor(if (success) accent else textMuted)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(17), dp(16), dp(16))
        background = rounded(surface, 20)
    }

    private fun sectionTitle(value: String) =
        label(value, 11f, accent, true)

    private fun label(value: String, size: Float, color: Int, bold: Boolean) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            includeFontPadding = false
        }

    private fun field(hintText: String, variation: Int) =
        EditText(this).apply {
            hint = hintText
            textSize = 14f
            setTextColor(textMain)
            setHintTextColor(textMuted)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            inputType = InputType.TYPE_CLASS_TEXT or variation
            setSingleLine(true)
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = rounded(fieldSurface, 12, Color.rgb(48, 59, 82))
            minimumHeight = dp(50)
        }

    private fun actionButton(
        title: String,
        backgroundColor: Int,
        foregroundColor: Int,
        action: () -> Unit
    ) = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 14f
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setTextColor(foregroundColor)
        background = rounded(backgroundColor, 13)
        stateListAnimator = null
        minimumHeight = dp(50)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        setOnClickListener { action() }
    }

    private fun rounded(color: Int, radius: Int, stroke: Int? = null) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun marginParams(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
