package com.aikeyboard

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import com.aikeyboard.ai.AIRequest
import com.aikeyboard.ai.AIResult
import com.aikeyboard.ai.OpenAIProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MotionStudioActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prompt: EditText
    private lateinit var preview: WebView
    private lateinit var status: TextView
    private var generatedHtml: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(12, 16, 29)
        window.navigationBarColor = Color.rgb(12, 16, 29)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            setBackgroundColor(Color.rgb(12, 16, 29))
        }
        root.addView(TextView(this).apply {
            text = "✦  Gyan Motion Studio"
            textSize = 23f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(8))
        })
        root.addView(TextView(this).apply {
            text = "Describe an animation or interactive HTML experience."
            textSize = 13f
            setTextColor(Color.LTGRAY)
        })
        prompt = EditText(this).apply {
            hint = "Example: Create a glowing 3D butterfly with floating particles"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 15f
            minLines = 3
            maxLines = 5
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(Color.rgb(29, 36, 55))
        }
        root.addView(prompt, LinearLayout.LayoutParams(-1, dp(116)).apply { topMargin = dp(12) })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(action("Generate") { generate() }, weighted())
        actions.addView(action("Save HTML") { saveHtml() }, weighted())
        actions.addView(action("Share") { shareHtml() }, weighted())
        root.addView(actions, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })

        status = TextView(this).apply {
            text = "Ready — enter a prompt to create your animation."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(2, dp(8), 2, dp(8))
        }
        root.addView(status)

        preview = WebView(this).apply {
            setBackgroundColor(Color.rgb(8, 10, 18))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.blockNetworkLoads = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
            }
        }
        root.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        setContentView(root)
        showStarterPreview()
    }

    private fun generate() {
        val userPrompt = prompt.text.toString().trim()
        if (userPrompt.isBlank()) {
            prompt.error = "Describe the animation first"
            return
        }
        val token = SecureTokenStore(this).read().orEmpty()
        if (token.isBlank()) {
            status.text = "Please sign in to Gyan AI before generating."
            Toast.makeText(this, "Sign in required", Toast.LENGTH_SHORT).show()
            return
        }
        setBusy(true, "Generating your animation…")
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                OpenAIProvider(BuildConfig.BACKEND_BASE_URL, sessionToken = { token }).generate(
                    AIRequest(
                        prompt = userPrompt,
                        instruction = "Create one complete, self-contained HTML document for a polished, responsive animated visual experience. Put all CSS and JavaScript inline. Do not use external libraries, remote assets, network calls, forms that submit data, cookies, or browser storage. Use only HTML, CSS and vanilla JavaScript. Make it visually rich and mobile-friendly. Return ONLY the complete HTML document, with no Markdown fences or explanation."
                    )
                )
            }
            when (result) {
                is AIResult.Success -> {
                    val html = extractHtml(result.text)
                    if (!html.trimStart().startsWith("<!doctype html", true) &&
                        !html.trimStart().startsWith("<html", true)) {
                        setBusy(false, "The AI response was not valid HTML. Try a clearer prompt.")
                    } else {
                        generatedHtml = html
                        preview.loadDataWithBaseURL("https://gyan-motion.local/", html, "text/html", "UTF-8", null)
                        setBusy(false, "Animation generated. You can preview, save or share the HTML.")
                    }
                }
                is AIResult.Failure -> setBusy(false, result.message)
            }
        }
    }

    private fun extractHtml(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("```html")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        return cleaned
    }

    private fun saveHtml() {
        if (generatedHtml.isBlank()) {
            Toast.makeText(this, "Generate an animation first.", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/html"
            putExtra(Intent.EXTRA_TITLE, "Gyan-Motion-Animation.html")
        }
        startActivityForResult(intent, REQUEST_SAVE_HTML)
    }

    private fun shareHtml() {
        if (generatedHtml.isBlank()) {
            Toast.makeText(this, "Generate an animation first.", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val exportDir = File(cacheDir, "motion_exports").apply { mkdirs() }
            val htmlFile = File(exportDir, "Gyan-Motion-Animation.html")
            htmlFile.writeText(generatedHtml, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", htmlFile)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/html"
                putExtra(Intent.EXTRA_SUBJECT, "My Gyan Motion animation")
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(contentResolver, "Gyan Motion HTML", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Share animation HTML"))
        }.onFailure {
            Toast.makeText(this, "Could not prepare HTML for sharing: ${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SAVE_HTML && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            runCatching {
                contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(generatedHtml) }
                    ?: error("Could not open the selected location.")
                Toast.makeText(this, "HTML animation saved.", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(this, "Save failed: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showStarterPreview() {
        preview.loadDataWithBaseURL(
            "https://gyan-motion.local/",
            "<html><body style='margin:0;background:#080a12;color:#cbd5e1;font-family:sans-serif;display:grid;place-items:center;height:100vh;text-align:center'><div><h2>✦ Motion Preview</h2><p>Your generated animation will appear here.</p></div></body></html>",
            "text/html", "UTF-8", null
        )
    }

    private fun setBusy(busy: Boolean, message: String) {
        status.text = message
    }

    private fun action(label: String, click: () -> Unit) = Button(this).apply {
        text = label
        textSize = 12f
        setOnClickListener { click() }
    }

    private fun weighted() = LinearLayout.LayoutParams(0, -1, 1f).apply {
        marginEnd = dp(4)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        preview.destroy()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_SAVE_HTML = 7104
    }
}
