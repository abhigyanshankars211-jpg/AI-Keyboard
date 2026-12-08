package com.aikeyboard

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

class ImageCompressActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(10, 14, 25)
        window.navigationBarColor = Color.rgb(10, 14, 25)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            setBackgroundColor(Color.rgb(10, 14, 25))
        }
        root.addView(TextView(this).apply {
            text = "Gyan AI • Image Compress"
            textSize = 23f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Select one or more images. Compression runs on your device; images are not uploaded."
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(8), 0, dp(22))
        })
        root.addView(toolButton("Choose Images", "Compress selected images to optimized JPEG files.") {
            if (!busy) chooseImages()
        })
        progress = ProgressBar(this).apply { visibility = View.GONE }
        root.addView(progress)
        status = TextView(this).apply {
            text = "Choose images to begin."
            textSize = 13f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(18), 0, 0)
        }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "Back"
            isAllCaps = false
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(24) })
        setContentView(root)
    }

    private fun toolButton(title: String, description: String, action: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            setBackgroundColor(Color.rgb(25, 33, 53))
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
            addView(TextView(this@ImageCompressActivity).apply {
                text = title
                textSize = 17f
                setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            addView(TextView(this@ImageCompressActivity).apply {
                text = description
                textSize = 13f
                setTextColor(Color.LTGRAY)
                setPadding(0, dp(6), 0, 0)
            })
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        }

    private fun chooseImages() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, 5101)
    }

    @Deprecated("Handled for compatibility with the current project setup")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 5101 || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri) }
        if (uris.isEmpty()) data.data?.let { uris.add(it) }
        if (uris.isNotEmpty()) compress(uris)
    }

    private fun compress(uris: List<Uri>) {
        busy = true
        progress.visibility = View.VISIBLE
        status.text = "Compressing ${uris.size} image(s)…"
        thread {
            val outputs = mutableListOf<File>()
            var totalBefore = 0L
            var totalAfter = 0L
            var error: String? = null
            try {
                val folder = File(cacheDir, "compressed_images").apply { mkdirs() }
                uris.forEachIndexed { index, uri ->
                    val originalBytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Could not read image ${index + 1}.")
                    totalBefore += originalBytes.size
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(originalBytes, 0, originalBytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalStateException("Invalid image ${index + 1}.")
                    val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 2000)
                    val bitmap = BitmapFactory.decodeByteArray(originalBytes, 0, originalBytes.size,
                        BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 })
                        ?: throw IllegalStateException("Could not decode image ${index + 1}.")
                    val outputBitmap = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.RGB_565)
                    Canvas(outputBitmap).apply {
                        drawColor(Color.WHITE)
                        drawBitmap(bitmap, 0f, 0f, null)
                    }
                    bitmap.recycle()
                    val bytes = ByteArrayOutputStream().use { stream ->
                        outputBitmap.compress(Bitmap.CompressFormat.JPEG, 72, stream)
                        stream.toByteArray()
                    }
                    outputBitmap.recycle()
                    val file = File(folder, "GyanAI_Compressed_${System.currentTimeMillis()}_${index + 1}.jpg")
                    FileOutputStream(file).use { it.write(bytes) }
                    outputs.add(file)
                    totalAfter += file.length()
                }
            } catch (e: Exception) {
                error = e.message ?: "Image compression failed."
            }
            runOnUiThread {
                busy = false
                progress.visibility = View.GONE
                if (error != null) status.text = error
                else {
                    val saved = if (totalBefore > 0) (100.0 * (totalBefore - totalAfter) / totalBefore).toInt() else 0
                    status.text = "${outputs.size} image(s) compressed. Total size reduced by ${saved}%."
                    shareFiles(outputs)
                }
            }
        }
    }

    private fun shareFiles(files: List<File>) {
        try {
            val uris = ArrayList<Uri>()
            files.forEach { uris.add(FileProvider.getUriForFile(this, "${packageName}.fileprovider", it)) }
            val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/jpeg"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Save or share compressed images"))
        } catch (e: Exception) {
            Toast.makeText(this, "Compressed ${files.size} image(s).", Toast.LENGTH_LONG).show()
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
