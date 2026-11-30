package com.hebi.tripcanvas.wallpaper

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.LocaleList
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.toArgb
import com.hebi.tripcanvas.designsystem.theme.DarkTripPalette
import com.hebi.tripcanvas.designsystem.theme.LightTripPalette
import java.io.IOException
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.roundToInt

internal data class WallpaperImageLine(
    val primary: String,
    val secondary: String? = null,
    val primaryLocale: Locale? = null
)

internal data class WallpaperImageSpec(
    val heading: String,
    val tripTitle: String?,
    val lines: List<WallpaperImageLine>,
    val dark: Boolean
)

internal object WallpaperImage {
    const val Width = 1080
    const val Height = 2400
    const val TopSafeFraction = 0.31f
    const val BottomSafeFraction = 0.16f
    const val SideSafeFraction = 0.09f

    private data class TextBlock(val layout: StaticLayout, val top: Int)

    fun render(spec: WallpaperImageSpec, scale: Float = 1f): Bitmap? {
        require(scale > 0f && scale <= 1f)
        val palette = if (spec.dark) DarkTripPalette else LightTripPalette
        val primary = palette.textPrimary.toArgb()
        val secondary = palette.textSecondary.toArgb()
        val deviceLocales = LocaleList.getAdjustedDefault()
        val koreanLocales = LocaleList(Locale.KOREAN)
        val headingPaint = paint(primary, 72f, Typeface.DEFAULT_BOLD, koreanLocales)
        val titlePaint = paint(secondary, 48f, Typeface.DEFAULT, deviceLocales)
        val primaryPaints = mutableMapOf<Locale?, TextPaint>()
        val secondaryPaint = paint(secondary, 40f, Typeface.DEFAULT, koreanLocales)
        val inset = ceil(Width * SideSafeFraction).toInt() + 6
        val textWidth = Width - inset * 2
        val safeTop = Height * TopSafeFraction
        val safeHeight = (Height * (1f - TopSafeFraction - BottomSafeFraction)).roundToInt()
        val blocks = mutableListOf<TextBlock>()
        var height = 0

        fun append(value: String?, paint: TextPaint, gap: Int): Boolean {
            val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return true
            val top = height + if (blocks.isEmpty()) 0 else gap
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setIncludePad(true)
                .apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        setUseLineSpacingFromFallbacks(true)
                    }
                }
                .build()
            if (top + layout.height > safeHeight ||
                (0 until layout.lineCount).any {
                    layout.getLineLeft(it) < 0f || layout.getLineRight(it) > textWidth
                }
            ) return false
            blocks.add(TextBlock(layout, top))
            height = top + layout.height
            return true
        }

        if (!append(spec.heading, headingPaint, 0) || !append(spec.tripTitle, titlePaint, 14)) {
            return null
        }
        for ((index, line) in spec.lines.withIndex()) {
            val primaryPaint = primaryPaints.getOrPut(line.primaryLocale) {
                val locales = line.primaryLocale?.let { LocaleList(it) } ?: deviceLocales
                paint(primary, 52f, Typeface.DEFAULT_BOLD, locales)
            }
            if (!append(line.primary, primaryPaint, if (index == 0) 62 else 40) ||
                !append(line.secondary, secondaryPaint, 5)
            ) return null
        }

        // Preview and export measure against the same full-resolution canvas.
        val bitmap = Bitmap.createBitmap(
            (Width * scale).roundToInt().coerceAtLeast(1),
            (Height * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        bitmap.setHasAlpha(false)
        val canvas = Canvas(bitmap)
        canvas.drawColor(palette.background.toArgb())
        canvas.scale(scale, scale)
        val contentTop = safeTop + (safeHeight - height) / 2f
        for (block in blocks) {
            canvas.save()
            canvas.translate(inset.toFloat(), contentTop + block.top)
            block.layout.draw(canvas)
            canvas.restore()
        }
        return bitmap
    }

    private fun paint(color: Int, size: Float, face: Typeface, locales: LocaleList) =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color
            textSize = size
            typeface = face
            textLocales = locales
        }
}

internal object WallpaperImageStore {
    fun fileName(): String = "TripCanvas-Wallpaper-${UUID.randomUUID()}.png"

    @RequiresApi(Build.VERSION_CODES.Q)
    fun saveToGallery(context: Context, bitmap: Bitmap): Uri {
        val resolver = context.contentResolver
        val media = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName())
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/TripCanvas")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(media, values) ?: throw IOException("Could not create gallery image")
        var published = false
        try {
            openForWriting(resolver, uri).use { writePng(bitmap, it) }
            val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            if (resolver.update(uri, ready, null, null) != 1) {
                throw IOException("Could not publish gallery image")
            }
            published = true
            return uri
        } finally {
            if (!published) runCatching { resolver.delete(uri, null, null) }
        }
    }

    // Only call with the new document returned by the system CreateDocument picker.
    fun writeDocument(context: Context, uri: Uri, bitmap: Bitmap) {
        require(DocumentsContract.isDocumentUri(context, uri))
        val resolver = context.contentResolver
        val empty = isEmptyDocument(resolver, uri)
            ?: throw IOException("Could not check document contents")
        if (!empty) throw IOException("Document already has contents")

        var written = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            openForWriting(resolver, uri).use { writePng(bitmap, DigestOutputStream(it, digest)) }
            val expected = digest.digest()
            val saved = resolver.openInputStream(uri) ?: throw IOException("Could not reopen document")
            DigestInputStream(saved, digest).use {
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (it.read(buffer) != -1) {
                    // Reading to EOF updates the digest with the saved bytes.
                }
            }
            if (!MessageDigest.isEqual(expected, digest.digest())) {
                throw IOException("Saved document could not be verified")
            }
            written = true
        } finally {
            if (!written) runCatching { DocumentsContract.deleteDocument(resolver, uri) }
        }
    }

    // Only call for a document just created by the system picker.
    fun discardEmptyDocument(context: Context, uri: Uri) {
        runCatching {
            val resolver = context.contentResolver
            if (DocumentsContract.isDocumentUri(context, uri) && isEmptyDocument(resolver, uri) == true) {
                DocumentsContract.deleteDocument(resolver, uri)
            }
        }
    }

    private fun isEmptyDocument(resolver: ContentResolver, uri: Uri): Boolean? =
        resolver.openInputStream(uri)?.use { it.read() == -1 }

    private fun openForWriting(resolver: ContentResolver, uri: Uri): OutputStream =
        resolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open image destination")

    private fun writePng(bitmap: Bitmap, output: OutputStream) {
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
            throw IOException("Could not encode PNG")
        }
        output.flush()
    }
}
