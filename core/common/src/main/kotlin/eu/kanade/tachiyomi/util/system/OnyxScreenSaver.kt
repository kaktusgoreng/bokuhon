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
import android.graphics.RectF
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.onyx.android.sdk.api.device.screensaver.ScreenResourceManager
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File
import kotlin.math.min

/**
 * Puts the cover of the entry being read on the sleep screen of a BOOX panel.
 *
 * Only BOOX exposes a way to set that image; everywhere else this does nothing.
 */
object OnyxScreenSaver {
    private const val FILE_PREFIX = "bokuhon-screensaver-"

    fun setCover(context: Context, coverFile: File?) {
        if (!DeviceUtil.isOnyx || coverFile?.exists() != true) return

        runCatching {
            val image = render(context, coverFile) ?: return
            val file = publish(context, image) ?: return
            image.recycle()
            ScreenResourceManager.setScreensaver(context, file.absolutePath, true)
        }.onFailure {
            logcat(LogPriority.WARN, it) { "Could not put the cover on the sleep screen" }
        }
    }

    /**
     * Writes the image into Pictures through MediaStore: the firmware cannot read the app's own
     * files dir and shows a blank screen instead, but it does read public pictures.
     */
    private fun publish(context: Context, image: Bitmap): File? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null

        // A fresh name every time: a pre-existing file under the old name is owned by the
        // firmware's user, and writing through a colliding MediaStore entry lands nowhere.
        val name = FILE_PREFIX + System.currentTimeMillis() + ".png"
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
        }
        val uri = resolver.insert(collection, values) ?: return null
        resolver.openOutputStream(uri)?.use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }

        @Suppress("DEPRECATION")
        val file = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), name)
        return file.takeIf { it.length() > 0 }
    }

    /** The cover, grey, on white, sized to the panel with a plain strip left for the lock bar. */
    private fun render(context: Context, coverFile: File): Bitmap? {
        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        if (width <= 0 || height <= 0) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(coverFile.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sample = maxOf(1, min(bounds.outWidth / width, bounds.outHeight / height))
        val cover = BitmapFactory.decodeFile(
            coverFile.path,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null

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

        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        val scale = min(area.width() / cover.width, area.height() / cover.height)
        val drawnWidth = cover.width * scale
        val drawnHeight = cover.height * scale
        val left = (width - drawnWidth) / 2f
        val top = area.top + (area.height() - drawnHeight) / 2f
        canvas.drawBitmap(cover, null, RectF(left, top, left + drawnWidth, top + drawnHeight), paint)
        cover.recycle()
        return image
    }
}
