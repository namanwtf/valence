package io.github.namanwtf.valence.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/** The outline every icon is cut to. SYSTEM is the phone's own adaptive-icon shape. */
enum class IconShape { SYSTEM, CIRCLE, SQUIRCLE, ROUNDED_SQUARE }

/** Colours of themed (monochrome) icons, from the wallpaper's palette. */
data class ThemedColors(val background: Int, val foreground: Int)

/** Draws app icons into bitmaps: the adaptive layers cut to the chosen shape, or a themed monochrome version. */
class IconRenderer(private val context: Context) {
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val contentPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) }

    /** Draws [source] at [sizePx], cut to [shape] with anti-aliased edges. */
    fun render(source: Drawable, sizePx: Int, shape: IconShape, themed: ThemedColors?, legacyBackground: Int): Bitmap {
        val content = createBitmap(sizePx, sizePx)
        draw(Canvas(content), source, sizePx, themed, legacyBackground)
        val out = createBitmap(sizePx, sizePx)
        val canvas = Canvas(out)
        synchronized(this) {
            canvas.drawPath(shapePath(shape, sizePx.toFloat()), maskPaint)
            canvas.drawBitmap(content, 0f, 0f, contentPaint)
        }
        content.recycle()
        return out
    }

    private fun draw(canvas: Canvas, source: Drawable, sizePx: Int, themed: ThemedColors?, legacyBackground: Int) {
        val d = source.mutate()
        if (d is AdaptiveIconDrawable) {
            // the layers are 108 units with the middle 72 visible: draw them 1.5x the icon size, centred
            val extra = sizePx / 4
            val mono = if (themed != null && Build.VERSION.SDK_INT >= 33) d.monochrome else null
            if (mono != null) {
                canvas.drawColor(themed!!.background)
                mono.mutate().setTint(themed.foreground)
                mono.setBounds(-extra, -extra, sizePx + extra, sizePx + extra)
                mono.draw(canvas)
            } else {
                d.background?.let { it.setBounds(-extra, -extra, sizePx + extra, sizePx + extra); it.draw(canvas) }
                d.foreground?.let { it.setBounds(-extra, -extra, sizePx + extra, sizePx + extra); it.draw(canvas) }
            }
        } else {
            // a legacy icon sits on a plain tile so every icon has the same shape
            canvas.drawColor(themed?.background ?: legacyBackground)
            val inset = (sizePx * 0.16f).toInt()
            if (themed != null) d.setTint(themed.foreground)
            d.setBounds(inset, inset, sizePx - inset, sizePx - inset)
            d.draw(canvas)
            if (themed != null) d.setTintList(null)
        }
    }

    /** Adds the work-profile badge, the way the system draws it. */
    fun badged(bitmap: Bitmap, user: android.os.UserHandle): Bitmap {
        val badged = context.packageManager.getUserBadgedIcon(BitmapDrawable(context.resources, bitmap), user)
        if (badged is BitmapDrawable && badged.bitmap === bitmap) return bitmap
        val out = createBitmap(bitmap.width, bitmap.height)
        badged.setBounds(0, 0, out.width, out.height)
        badged.draw(Canvas(out))
        return out
    }

    companion object {
        fun shapePath(shape: IconShape, size: Float): Path = when (shape) {
            IconShape.SYSTEM -> systemMask(size)
            IconShape.CIRCLE -> Path().apply { addCircle(size / 2, size / 2, size / 2, Path.Direction.CW) }
            IconShape.ROUNDED_SQUARE -> Path().apply { addRoundRect(RectF(0f, 0f, size, size), size * 0.22f, size * 0.22f, Path.Direction.CW) }
            IconShape.SQUIRCLE -> superellipse(size, 4.2)
        }

        private fun systemMask(size: Float): Path {
            val mask = Path(AdaptiveIconDrawable(null, null).iconMask)
            val bounds = RectF().also { mask.computeBounds(it, true) }
            if (bounds.width() <= 0f) return Path().apply { addCircle(size / 2, size / 2, size / 2, Path.Direction.CW) }
            mask.transform(Matrix().apply { setRectToRect(bounds, RectF(0f, 0f, size, size), Matrix.ScaleToFit.FILL) })
            return mask
        }

        private fun superellipse(size: Float, n: Double): Path {
            val r = size / 2.0
            val path = Path()
            val steps = 96
            for (i in 0..steps) {
                val t = 2 * Math.PI * i / steps
                val c = kotlin.math.cos(t)
                val s = kotlin.math.sin(t)
                val x = r + r * sign(c) * abs(c).pow(2 / n)
                val y = r + r * sign(s) * abs(s).pow(2 / n)
                if (i == 0) path.moveTo(x.toFloat(), y.toFloat()) else path.lineTo(x.toFloat(), y.toFloat())
            }
            path.close()
            return path
        }
    }
}

/**
 * Rendered icons in memory, by app and look. Icons are made off the main thread (at most two at a time) and kept, so folding,
 * unfolding or reopening the drawer never reloads them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IconCache(private val context: Context, private val catalog: AppCatalog) {
    private val renderer = IconRenderer(context)
    private val cache = object : LruCache<String, ImageBitmap>(maxBytes()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val worker = Dispatchers.Default.limitedParallelism(2)

    data class IconLook(val sizePx: Int, val shape: IconShape, val themed: ThemedColors?, val legacyBackground: Int)

    private fun keyOf(app: AppInfo, look: IconLook) = "${app.key}|${look.sizePx}|${look.shape}|${look.themed}|${look.legacyBackground}"

    fun peek(app: AppInfo, look: IconLook): ImageBitmap? = cache.get(keyOf(app, look))

    suspend fun icon(app: AppInfo, look: IconLook): ImageBitmap {
        val key = keyOf(app, look)
        cache.get(key)?.let { return it }
        return withContext(worker) {
            cache.get(key) ?: run {
                val density = context.resources.displayMetrics.densityDpi
                val drawable = app.activity.getIcon(density) ?: context.packageManager.defaultActivityIcon
                var bmp = renderer.render(drawable, look.sizePx, look.shape, look.themed, look.legacyBackground)
                if (app.isWork) bmp = renderer.badged(bmp, app.user)
                bmp.asImageBitmap().also { cache.put(key, it) }
            }
        }
    }

    /** Renders a shortcut or other drawable with the same look (not cached by app). */
    fun renderDrawable(drawable: Drawable, look: IconLook): ImageBitmap =
        renderer.render(drawable, look.sizePx, look.shape, look.themed, look.legacyBackground).asImageBitmap()

    fun clear() = cache.evictAll()

    private companion object {
        fun maxBytes(): Int = (Runtime.getRuntime().maxMemory() / 16).coerceAtMost(48L * 1024 * 1024).toInt()
    }
}
