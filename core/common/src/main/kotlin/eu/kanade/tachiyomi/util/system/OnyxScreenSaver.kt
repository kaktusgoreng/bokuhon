package eu.kanade.tachiyomi.util.system

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.onyx.android.sdk.api.device.screensaver.ScreenResourceManager
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Puts the cover of the entry being read, or a grid of the entries with the most unread chapters,
 * on the sleep screen of a BOOX panel.
 *
 * Only BOOX exposes a way to set that image; everywhere else this does nothing.
 */
object OnyxScreenSaver {
    private const val FILE_PREFIX = "bokuhon-screensaver-"
    private const val COLUMNS = 4
    private const val ROWS = 3

    fun setCover(context: Context, coverFile: File?) {
        if (!DeviceUtil.isOnyx || coverFile?.exists() != true) return

        runCatching {
            val image = renderCover(context, coverFile) ?: return
            publishAndSet(context, image)
        }.onFailure {
            logcat(LogPriority.WARN, it) { "Could not put the cover on the sleep screen" }
        }
    }

    fun setGrid(context: Context, coverFiles: List<File>) {
        if (!DeviceUtil.isOnyx || coverFiles.isEmpty()) return

        runCatching {
            val image = renderGrid(context, coverFiles) ?: return
            publishAndSet(context, image)
        }.onFailure {
            logcat(LogPriority.WARN, it) { "Could not put the library on the sleep screen" }
        }
    }

    private fun publishAndSet(context: Context, image: Bitmap) {
        val file = publish(context, image) ?: return
        image.recycle()
        ScreenResourceManager.setScreensaver(context, file.absolutePath, true)
    }

    /**
     * Writes the image into Pictures through MediaStore: the firmware cannot read the app's own
     * files dir and shows a blank screen instead, but it does read public pictures.
     */
    private fun publish(context: Context, image: Bitmap): File? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null

        // A fresh name every time: a pre-existing file under an old name is owned by the
        // firmware's user, and writing through a colliding MediaStore entry lands nowhere.
        val name = FILE_PREFIX + System.currentTimeMillis() + ".png"
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
        }
        // Drop the previous screensaver files so Pictures does not accumulate one per update.
        resolver.delete(
            collection,
            "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? AND ${MediaStore.Images.Media.RELATIVE_PATH} = ?",
            arrayOf("$FILE_PREFIX%", "${Environment.DIRECTORY_PICTURES}/"),
        )
        val uri = resolver.insert(collection, values) ?: return null
        resolver.openOutputStream(uri)?.use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }

        @Suppress("DEPRECATION")
        val file = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), name)
        return file.takeIf { it.length() > 0 }
    }

    /** The cover, grey, on white, sized to the panel with a plain strip left for the lock bar. */
    private fun renderCover(context: Context, coverFile: File): Bitmap? {
        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        if (width <= 0 || height <= 0) return null

        val cover = decode(coverFile, width, height) ?: return null

        val margin = (16 * metrics.density).toInt()
        val bar = (56 * metrics.density).toInt()
        val area = RectF(
            margin.toFloat(),
            margin.toFloat(),
            (width - margin).toFloat(),
            (height - bar).toFloat(),
        )

        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(Color.WHITE)

        val scale = min(area.width() / cover.width, area.height() / cover.height)
        val drawnWidth = cover.width * scale
        val drawnHeight = cover.height * scale
        val left = (width - drawnWidth) / 2f
        val top = area.top + (area.height() - drawnHeight) / 2f
        canvas.drawBitmap(cover, null, RectF(left, top, left + drawnWidth, top + drawnHeight), paint())
        cover.recycle()
        return image
    }

    /** The covers only, grey, in a grid that leaves the lock bar's strip plain. */
    private fun renderGrid(context: Context, coverFiles: List<File>): Bitmap? {
        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        if (width <= 0 || height <= 0) return null

        val margin = (12 * metrics.density).toInt()
        val gutter = (8 * metrics.density).toInt()
        val bar = (56 * metrics.density).toInt()
        val cellWidth = (width - 2 * margin - (COLUMNS - 1) * gutter) / COLUMNS
        val cellHeight = (height - bar - 2 * margin - (ROWS - 1) * gutter) / ROWS
        if (cellWidth <= 0 || cellHeight <= 0) return null

        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(Color.WHITE)
        val brush = paint()
        var drawn = 0

        coverFiles.take(COLUMNS * ROWS).forEachIndexed { index, file ->
            val cover = decode(file, cellWidth, cellHeight) ?: return@forEachIndexed
            drawn++
            val column = index % COLUMNS
            val row = index / COLUMNS
            val left = margin + column * (cellWidth + gutter)
            val top = margin + row * (cellHeight + gutter)
            canvas.drawBitmap(
                cover,
                centerCropSource(cover, cellWidth, cellHeight),
                RectF(
                    left.toFloat(),
                    top.toFloat(),
                    (left + cellWidth).toFloat(),
                    (top + cellHeight).toFloat(),
                ),
                brush,
            )
            cover.recycle()
        }
        return image.takeIf { drawn > 0 }
    }

    private fun paint() = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    }

    /** The largest centred part of [cover] that has the cell's aspect, so nothing is stretched. */
    private fun centerCropSource(cover: Bitmap, cellWidth: Int, cellHeight: Int): Rect {
        val sourceAspect = cover.width.toFloat() / cover.height
        val cellAspect = cellWidth.toFloat() / cellHeight
        return if (sourceAspect > cellAspect) {
            val width = (cover.height * cellAspect).toInt()
            val left = (cover.width - width) / 2
            Rect(left, 0, left + width, cover.height)
        } else {
            val height = (cover.width / cellAspect).toInt()
            val top = (cover.height - height) / 2
            Rect(0, top, cover.width, top + height)
        }
    }

    private fun decode(file: File, targetWidth: Int, targetHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sample = max(1, min(bounds.outWidth / max(targetWidth, 1), bounds.outHeight / max(targetHeight, 1)))
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
