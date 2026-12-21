package io.github.pslyman.stylerunner

import android.app.WallpaperManager
import android.app.WallpaperColors
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt

internal class AppearanceImages(context: Context) {
    private val resolver = context.contentResolver
    private val folder = File(context.filesDir, "appearance")
    private val wallpaper = WallpaperManager.getInstance(context)

    fun systemWallpaperId() = wallpaper.getWallpaperId(WallpaperManager.FLAG_SYSTEM)

    fun open(id: String) = file(id)?.takeIf(File::isFile)?.inputStream()

    fun restore(bytes: ByteArray): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outMimeType == "image/png" && bounds.outWidth in 1..2560 && bounds.outHeight in 1..2560)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot create appearance directory")
        val id = UUID.randomUUID().toString()
        val target = checkNotNull(file(id))
        try {
            target.writeBytes(bytes)
        } catch (failure: IOException) {
            target.delete()
            throw failure
        }
        return id
    }

    // The caller runs decoding and file writes on an IO dispatcher.
    fun import(uri: Uri, maxEdge: Int): String? {
        val id = UUID.randomUUID().toString()
        val file = File(folder, "$id.png")
        var saved = false
        try {
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longestEdge = maxOf(info.size.width, info.size.height)
                if (longestEdge > maxEdge) {
                    val scale = maxEdge.toFloat() / longestEdge
                    decoder.setTargetSize(
                        (info.size.width * scale).roundToInt().coerceAtLeast(1),
                        (info.size.height * scale).roundToInt().coerceAtLeast(1),
                    )
                }
            }
            folder.mkdirs()
            saved = file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return id.takeIf { saved }
        } catch (_: IOException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: SecurityException) {
            return null
        } finally {
            if (!saved) file.delete()
        }
    }

    fun load(id: String): Bitmap? = file(id)?.let { BitmapFactory.decodeFile(it.path) }

    fun localWallpaperColors(background: HomeBackground): WallpaperColors? {
        val id = background.visibleImage ?: return null
        val image = file(id) ?: return null
        val sample = BitmapFactory.decodeFile(image.path, BitmapFactory.Options().apply { inSampleSize = 16 })
            ?: return null
        try {
            if (!sample.hasAlpha()) return WallpaperColors.fromBitmap(sample)
            val composite = createBitmap(sample.width, sample.height).apply {
                eraseColor(background.color)
                Canvas(this).drawBitmap(sample, 0f, 0f, null)
            }
            return try {
                WallpaperColors.fromBitmap(composite)
            } finally {
                composite.recycle()
            }
        } finally {
            sample.recycle()
        }
    }

    fun applySystemWallpaper(background: HomeBackground): Boolean {
        if (!wallpaper.isWallpaperSupported || !wallpaper.isSetWallpaperAllowed) return false
        val source = background.visibleImage?.let { load(it) ?: return false }
        val bitmap = when {
            source == null -> createBitmap(64, 64).apply { eraseColor(background.color) }
            !source.hasAlpha() -> source
            else -> createBitmap(source.width, source.height).apply {
                eraseColor(background.color)
                Canvas(this).drawBitmap(source, 0f, 0f, null)
            }
        }
        return try {
            wallpaper.setBitmap(bitmap, null, true, WallpaperManager.FLAG_SYSTEM) > 0
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun loadMaskedIcon(id: String, resources: Resources): BitmapDrawable? {
        val source = load(id) ?: return null
        val edge = minOf(source.width, source.height, 256)
        val masked = createBitmap(edge, edge)
        val mask = AdaptiveIconDrawable(null, null).apply { setBounds(0, 0, edge, edge) }
        val square = minOf(source.width, source.height)
        val left = (source.width - square) / 2
        val top = (source.height - square) / 2
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        // SRC_IN gives the system mask an anti-aliased edge and preserves source transparency.
        Canvas(masked).apply {
            drawPath(mask.iconMask, paint)
            paint.blendMode = android.graphics.BlendMode.SRC_IN
            drawBitmap(source, Rect(left, top, left + square, top + square), mask.bounds, paint)
        }
        return masked.toDrawable(resources)
    }

    fun remove(id: String?) {
        id?.let(::file)?.delete()
    }

    private fun file(id: String): File? =
        if (id.length == 36 && id.all { it in '0'..'9' || it in 'a'..'f' || it == '-' }) {
            File(folder, "$id.png")
        } else null
}
