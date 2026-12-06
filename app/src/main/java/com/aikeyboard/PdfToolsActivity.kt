package com.aikeyboard

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

class PdfToolsActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(10, 14, 25)
        window.navigationBarColor = android.graphics.Color.rgb(10, 14, 25)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            setBackgroundColor(android.graphics.Color.rgb(10, 14, 25))
        }
        val title = TextView(this).apply {
            text = "Gyan AI • PDF Tools"
            textSize = 23f
            setTextColor(android.graphics.Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        root.addView(title)
        val subtitle = TextView(this).apply {
            text = "Convert documents on your device. Your files are not uploaded to an AI server."
            textSize = 14f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, dp(8), 0, dp(22))
        }
        root.addView(subtitle)

        root.addView(toolButton("Image to PDF", "Select multiple images and combine them into one PDF.") {
            if (!busy) pickImages()
        })
        root.addView(toolButton("PDF to Images", "Convert each PDF page into a PNG image.") {
            if (!busy) pickPdf()
        })
        root.addView(toolButton("Compress PDF", "Reduce file size. This image-based compression may make text non-selectable.") {
            if (!busy) confirmCompression()
        })
        root.addView(toolButton("Image Compressor", "Compress multiple photos while keeping visual quality high. Processed offline.") {
            if (!busy) pickImagesForCompression()
        })

        progress = ProgressBar(this).apply { visibility = View.GONE }
        root.addView(progress)
        status = TextView(this).apply {
            text = "Choose a PDF tool to get started."
            textSize = 13f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, dp(18), 0, 0)
        }
        root.addView(status)
        val back = Button(this).apply {
            text = "Back"
            isAllCaps = false
            setOnClickListener { finish() }
        }
        val backParams = LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(24) }
        root.addView(back, backParams)
        setContentView(root)
    }

    private fun toolButton(title: String, description: String, action: () -> Unit): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            setBackgroundColor(android.graphics.Color.rgb(25, 33, 53))
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        val heading = TextView(this).apply {
            text = title
            textSize = 17f
            setTextColor(android.graphics.Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val detail = TextView(this).apply {
            text = description
            textSize = 13f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(heading)
        card.addView(detail)
        return card.also {
            it.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        }
    }

    private fun pickImages() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, REQUEST_IMAGES)
    }

    private fun pickImagesForCompression() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, REQUEST_IMAGE_COMPRESS)
    }

    private fun confirmCompression() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Compress PDF")
            .setMessage("This mode reduces file size by converting each page into an optimized image. Text may no longer be selectable or searchable. Continue?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Choose PDF") { _, _ -> pickPdfForCompression() }
            .show()
    }

    private fun pickPdfForCompression() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }
        startActivityForResult(intent, REQUEST_COMPRESS)
    }

    private fun pickPdf() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }
        startActivityForResult(intent, REQUEST_PDF)
    }

    @Deprecated("Handled for compatibility with the current project setup")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQUEST_IMAGES -> {
                val uris = mutableListOf<Uri>()
                data.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
                }
                if (uris.isEmpty()) data.data?.let { uris.add(it) }
                if (uris.isEmpty()) return
                convertImagesToPdf(uris)
            }
            REQUEST_PDF -> data.data?.let { convertPdfToImages(it) }
            REQUEST_COMPRESS -> data.data?.let { compressPdf(it) }
            REQUEST_IMAGE_COMPRESS -> {
                val uris = mutableListOf<Uri>()
                data.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
                }
                if (uris.isEmpty()) data.data?.let { uris.add(it) }
                if (uris.isNotEmpty()) compressImages(uris)
            }
        }
    }

    private fun compressImages(uris: List<Uri>) {
        setBusy(true, "Compressing ${uris.size} image(s) with high visual quality…")
        thread {
            val outputs = mutableListOf<File>()
            var totalOriginal = 0L
            var totalCompressed = 0L
            var error: String? = null
            try {
                val folder = File(cacheDir, "images").apply { mkdirs() }
                uris.forEachIndexed { index, uri ->
                    val originalSize = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                    if (originalSize > 0L) totalOriginal += originalSize

                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    val boundsStream = contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Could not open selected image ${index + 1}.")
                    boundsStream.use { input ->
                        // inJustDecodeBounds intentionally returns null; dimensions are populated in Options.
                        BitmapFactory.decodeStream(input, null, bounds)
                    }
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        throw IllegalStateException("Unsupported or invalid image ${index + 1}.")
                    }
                    val maxDimension = 2560
                    var sample = 1
                    while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
                        sample *= 2
                    }
                    val bitmap = contentResolver.openInputStream(uri)?.use { input ->
                        BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        })
                    } ?: throw IllegalStateException("Could not decode image ${index + 1}.")
                    try {
                        val outputFile = File(folder, "GyanAI_Compressed_Image_${System.currentTimeMillis()}_${index + 1}.webp")
                        var quality = 84
                        var bytes = ByteArray(0)
                        while (quality >= 72) {
                            bytes = java.io.ByteArrayOutputStream().use { stream ->
                                bitmap.compress(Bitmap.CompressFormat.WEBP, quality, stream)
                                stream.toByteArray()
                            }
                            if (originalSize <= 0L || bytes.size < originalSize || quality == 72) break
                            quality -= 6
                        }
                        FileOutputStream(outputFile).use { it.write(bytes) }
                        outputs.add(outputFile)
                        totalCompressed += outputFile.length()
                    } finally {
                        bitmap.recycle()
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Could not compress selected images."
            }
            runOnUiThread {
                if (error != null) {
                    setBusy(false, error!!)
                } else if (outputs.isNotEmpty()) {
                    val saved = if (totalOriginal > 0L) (100.0 * (totalOriginal - totalCompressed) / totalOriginal).toInt() else 0
                    val message = if (saved > 0) {
                        "${outputs.size} image(s) compressed. Total size reduced by about $saved%."
                    } else {
                        "${outputs.size} image(s) optimized. Some formats may not become smaller."
                    }
                    setBusy(false, message)
                    shareFiles(outputs, "image/webp")
                } else {
                    setBusy(false, "No images were compressed.")
                }
            }
        }
    }

    private fun convertImagesToPdf(uris: List<Uri>) {
        setBusy(true, "Creating PDF from ${uris.size} image(s)…")
        thread {
            var output: File? = null
            var error: String? = null
            try {
                val folder = File(cacheDir, "pdf").apply { mkdirs() }
                val outputFile = File(folder, "GyanAI_Images_${System.currentTimeMillis()}.pdf")
                output = outputFile
                val document = PdfDocument()
                try {
                    uris.forEachIndexed { index, uri ->
                        val bitmap = contentResolver.openInputStream(uri)?.use { input ->
                            BitmapFactory.decodeStream(input)
                        } ?: throw IllegalStateException("Could not read selected image.")
                        try {
                            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, index + 1).create()
                            val page = document.startPage(pageInfo)
                            val margin = 28f
                            val scale = minOf((PAGE_WIDTH - margin * 2) / bitmap.width, (PAGE_HEIGHT - margin * 2) / bitmap.height)
                            val width = bitmap.width * scale
                            val height = bitmap.height * scale
                            val left = (PAGE_WIDTH - width) / 2f
                            val top = (PAGE_HEIGHT - height) / 2f
                            val destination = Rect(left.toInt(), top.toInt(), (left + width).toInt(), (top + height).toInt())
                            page.canvas.drawBitmap(bitmap, null, destination, null)
                            document.finishPage(page)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    FileOutputStream(outputFile).use { document.writeTo(it) }
                } finally {
                    document.close()
                }
            } catch (e: Exception) {
                error = e.message ?: "Could not create PDF."
            }
            val result = output
            runOnUiThread {
                setBusy(false, error ?: "PDF created successfully.")
                if (error == null && result != null) shareFile(result, "application/pdf")
            }
        }
    }

    private fun compressPdf(uri: Uri) {
        setBusy(true, "Optimizing PDF pages on this device…")
        thread {
            var output: File? = null
            var error: String? = null
            var pageCount = 0
            var originalBytes = 0L
            var descriptor: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val column = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (column >= 0 && !cursor.isNull(column)) originalBytes = cursor.getLong(column)
                    }
                }
                descriptor = contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("Could not open this PDF.")
                renderer = PdfRenderer(descriptor)
                if (renderer.pageCount > MAX_PDF_PAGES) {
                    throw IllegalStateException("This first version supports up to $MAX_PDF_PAGES pages at a time.")
                }
                pageCount = renderer.pageCount
                val folder = File(cacheDir, "pdf").apply { mkdirs() }
                val outputFile = File(folder, "GyanAI_Compressed_${System.currentTimeMillis()}.pdf")
                val document = PdfDocument()
                try {
                    for (index in 0 until renderer.pageCount) {
                        val page = renderer.openPage(index)
                        try {
                            val renderWidth = 1100
                            val renderHeight = (renderWidth.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(renderWidth, renderHeight, Bitmap.Config.RGB_565)
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val imageBytes = java.io.ByteArrayOutputStream().use { stream ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 62, stream)
                                stream.toByteArray()
                            }
                            bitmap.recycle()
                            val compressedBitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                                ?: throw IllegalStateException("Could not optimize PDF page ${index + 1}.")
                            try {
                                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, index + 1).create()
                                val pdfPage = document.startPage(pageInfo)
                                val margin = 12f
                                val scale = minOf((PAGE_WIDTH - margin * 2) / compressedBitmap.width, (PAGE_HEIGHT - margin * 2) / compressedBitmap.height)
                                val width = compressedBitmap.width * scale
                                val height = compressedBitmap.height * scale
                                val left = (PAGE_WIDTH - width) / 2f
                                val top = (PAGE_HEIGHT - height) / 2f
                                val destination = Rect(left.toInt(), top.toInt(), (left + width).toInt(), (top + height).toInt())
                                pdfPage.canvas.drawBitmap(compressedBitmap, null, destination, null)
                                document.finishPage(pdfPage)
                            } finally {
                                compressedBitmap.recycle()
                            }
                        } finally {
                            page.close()
                        }
                    }
                    FileOutputStream(outputFile).use { document.writeTo(it) }
                } finally {
                    document.close()
                }
                output = outputFile
            } catch (e: Exception) {
                error = e.message ?: "Could not compress this PDF."
            } finally {
                renderer?.close()
                descriptor?.close()
            }
            val result = output
            runOnUiThread {
                if (error != null) {
                    setBusy(false, error!!)
                } else if (result != null) {
                    val original = if (originalBytes > 0L) originalBytes else -1L
                    val compressed = result.length()
                    val message = if (original > 0L) {
                        val saved = (100.0 * (original - compressed) / original).toInt()
                        if (saved > 0) "Compressed $pageCount page(s). File size reduced by $saved%."
                        else "Optimized $pageCount page(s). This PDF did not get smaller; scanned/image-heavy files compress best."
                    } else "Optimized $pageCount page(s)."
                    setBusy(false, message)
                    shareFile(result, "application/pdf")
                } else {
                    setBusy(false, "Could not create compressed PDF.")
                }
            }
        }
    }

    private fun convertPdfToImages(uri: Uri) {
        setBusy(true, "Converting PDF pages to images…")
        thread {
            val outputs = mutableListOf<File>()
            var error: String? = null
            var pageCount = 0
            var descriptor: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                descriptor = contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("Could not open this PDF.")
                renderer = PdfRenderer(descriptor)
                if (renderer.pageCount > MAX_PDF_PAGES) {
                    throw IllegalStateException("This first version supports up to $MAX_PDF_PAGES pages at a time.")
                }
                val folder = File(cacheDir, "pdf").apply { mkdirs() }
                pageCount = renderer.pageCount
                for (index in 0 until renderer.pageCount) {
                    val page = renderer.openPage(index)
                    try {
                        val width = 1400
                        val height = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val file = File(folder, "GyanAI_Page_${index + 1}_${System.currentTimeMillis()}.png")
                        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        bitmap.recycle()
                        outputs.add(file)
                    } finally {
                        page.close()
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Could not convert this PDF."
            } finally {
                renderer?.close()
                descriptor?.close()
            }
            runOnUiThread {
                setBusy(false, error ?: "$pageCount page(s) converted to PNG.")
                if (error == null && outputs.isNotEmpty()) shareFiles(outputs, "image/png")
            }
        }
    }

    private fun shareFile(file: File, mimeType: String) {
        try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Save or share PDF"))
        } catch (e: Exception) {
            Toast.makeText(this, "File created at: ${file.absolutePath}", Toast.LENGTH_LONG).show()
        }
    }

    private fun shareFiles(files: List<File>, mimeType: String) {
        try {
            val uris = ArrayList<Uri>()
            files.forEach { uris.add(FileProvider.getUriForFile(this, "${packageName}.fileprovider", it)) }
            val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mimeType
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Save or share converted images"))
        } catch (e: Exception) {
            Toast.makeText(this, "Converted ${files.size} image(s).", Toast.LENGTH_LONG).show()
        }
    }

    private fun setBusy(value: Boolean, message: String) {
        busy = value
        progress.visibility = if (value) View.VISIBLE else View.GONE
        status.text = message
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_IMAGES = 4101
        private const val REQUEST_PDF = 4102
        private const val REQUEST_COMPRESS = 4103
        private const val REQUEST_IMAGE_COMPRESS = 4104
        private const val PAGE_WIDTH = 595
        private const val PAGE_HEIGHT = 842
        private const val MAX_PDF_PAGES = 30
    }
}
