package io.github.namanwtf.valence.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import io.github.namanwtf.valence.core.iconpack.PackIcon
import io.github.namanwtf.valence.core.iconpack.PackIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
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
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val cutPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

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
            val mono = if (themed != null && Build.VERSION.SDK_INT >= 33) d.monochrome?.mutate() else null
            // A genuine monochrome icon is a centred glyph that leaves a clear margin. Some skins (e.g. MagicOS) synthesise a
            // monochrome layer for EVERY app — either empty, or a solid shape filling the whole tile — and both come out as a
            // plain tinted circle with no recognisable glyph. So theme an app only when its monochrome is a real glyph:
            // present, and not covering essentially the whole tile. Otherwise draw the app's own icon, the way Pixel leaves
            // un-themed apps in full colour. (visibleBounds measures the layer's fraction of its square; see the legacy path.)
            val monoExtent = mono?.let { visibleBounds(it) }?.let { b -> maxOf(b.width(), b.height()) }
            if (mono != null && monoExtent != null && monoExtent <= 0.92f) {
                canvas.drawColor(themed!!.background)
                mono.setTint(themed.foreground)
                mono.setBounds(-extra, -extra, sizePx + extra, sizePx + extra)
                mono.draw(canvas)
            } else {
                d.background?.let { it.setBounds(-extra, -extra, sizePx + extra, sizePx + extra); it.draw(canvas) }
                d.foreground?.let { it.setBounds(-extra, -extra, sizePx + extra, sizePx + extra); it.draw(canvas) }
            }
        } else {
            // a legacy icon sits on a plain tile so every icon has the same shape
            canvas.drawColor(themed?.background ?: legacyBackground)
            // normalise the glyph to a steady footprint (like Launcher3's IconNormalizer): a sparse legacy icon — a mic, a
            // SIM badge — is scaled up so it is not dwarfed beside full-bleed adaptive icons, and a full one is scaled down so
            // it keeps a safe margin inside the mask. Falls back to a fixed inset when the glyph has no measurable content.
            val bounds = visibleBounds(d)
            if (themed != null) d.setTint(themed.foreground)
            if (bounds != null) {
                val visible = maxOf(bounds.width(), bounds.height()).coerceAtLeast(0.01f)
                val scale = (LEGACY_FOOTPRINT / visible).coerceIn(0.3f, 2f)
                canvas.save()
                canvas.translate(sizePx / 2f, sizePx / 2f)
                canvas.scale(scale, scale)
                canvas.translate(-bounds.centerX() * sizePx, -bounds.centerY() * sizePx)
                d.setBounds(0, 0, sizePx, sizePx)
                d.draw(canvas)
                canvas.restore()
            } else {
                val inset = (sizePx * 0.16f).toInt()
                d.setBounds(inset, inset, sizePx - inset, sizePx - inset)
                d.draw(canvas)
            }
            if (themed != null) d.setTintList(null)
        }
    }

    /**
     * The visible (non-transparent) bounds of a legacy drawable, as fractions 0..1 of its square, or null when it draws
     * nothing. Measured once at a small size (the alpha channel only), so it is cheap and off the main thread.
     */
    private fun visibleBounds(d: Drawable): RectF? {
        val n = 48
        val bmp = createBitmap(n, n, Bitmap.Config.ALPHA_8)
        val saved = Rect(d.bounds)
        d.setBounds(0, 0, n, n)
        d.draw(Canvas(bmp))
        d.bounds = saved
        val px = ByteArray(n * n)
        bmp.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(px))
        bmp.recycle()
        var left = n; var top = n; var right = -1; var bottom = -1
        for (y in 0 until n) {
            val row = y * n
            for (x in 0 until n) if ((px[row + x].toInt() and 0xFF) >= 16) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        if (right < left || bottom < top) return null
        return RectF(left / n.toFloat(), top / n.toFloat(), (right + 1) / n.toFloat(), (bottom + 1) / n.toFloat())
    }

    /**
     * Draws an icon pack's own drawable at [sizePx]. The pack chose its shape, so a plain image is drawn as it is, edge to edge;
     * an adaptive one is cut to [shape] like any app icon.
     */
    fun renderPackIcon(source: Drawable, sizePx: Int, shape: IconShape, legacyBackground: Int): Bitmap {
        if (source is AdaptiveIconDrawable) return render(source, sizePx, shape, null, legacyBackground)
        val out = createBitmap(sizePx, sizePx)
        val d = source.mutate()
        d.setBounds(0, 0, sizePx, sizePx)
        d.draw(Canvas(out))
        return out
    }

    /**
     * Dresses an app's own icon ([appIcon], already drawn) the way an icon pack asks for apps it has no icon for: on the pack's
     * [back], scaled by [scale] and centred, the parts under the pack's [mask] cut away, and the pack's [upon] on top.
     */
    fun dress(appIcon: Bitmap, sizePx: Int, back: Drawable?, mask: Drawable?, upon: Drawable?, scale: Float): Bitmap {
        val layer = createBitmap(sizePx, sizePx)
        val layerCanvas = Canvas(layer)
        val b = PackIcons.scaledBounds(sizePx, scale)
        layerCanvas.drawBitmap(appIcon, null, Rect(b[0], b[1], b[2], b[3]), bitmapPaint)
        if (mask != null) {
            val maskBitmap = createBitmap(sizePx, sizePx)
            mask.mutate().setBounds(0, 0, sizePx, sizePx)
            mask.draw(Canvas(maskBitmap))
            synchronized(this) { layerCanvas.drawBitmap(maskBitmap, 0f, 0f, cutPaint) }
            maskBitmap.recycle()
        }
        val out = createBitmap(sizePx, sizePx)
        val canvas = Canvas(out)
        back?.mutate()?.let { it.setBounds(0, 0, sizePx, sizePx); it.draw(canvas) }
        canvas.drawBitmap(layer, 0f, 0f, bitmapPaint)
        layer.recycle()
        upon?.mutate()?.let { it.setBounds(0, 0, sizePx, sizePx); it.draw(canvas) }
        return out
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
        /** The share of the tile a normalised legacy glyph fills (its larger side). 0.70 keeps a square's corners inside a circle mask. */
        private const val LEGACY_FOOTPRINT = 0.70f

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
            // Android's own default mask is a square with barely rounded corners; phones that never set a shape (their
            // launcher draws its own) would show square icons. Valence draws its squircle there instead.
            if (isNearlySquare(mask, bounds)) return superellipse(size, 4.2)
            mask.transform(Matrix().apply { setRectToRect(bounds, RectF(0f, 0f, size, size), Matrix.ScaleToFit.FILL) })
            return mask
        }

        @Volatile private var nearlySquare: Boolean? = null

        /**
         * Whether the mask fills almost all of its square: over 99%, which is Android's default (about 99.5%) or a plain
         * square. A rounded square a system style offers (about 98.8%), a squircle (about 93%) or a circle (79%) is kept.
         * Worked out once.
         */
        private fun isNearlySquare(mask: Path, bounds: RectF): Boolean = nearlySquare ?: run {
            val n = 128
            val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ALPHA_8)
            val scaled = Path(mask).apply { transform(Matrix().apply { setRectToRect(bounds, RectF(0f, 0f, n.toFloat(), n.toFloat()), Matrix.ScaleToFit.FILL) }) }
            Canvas(bmp).drawPath(scaled, Paint().apply { isAntiAlias = false })
            val pixels = ByteArray(n * n).also { bmp.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(it)) }
            bmp.recycle()
            (pixels.count { it.toInt() != 0 } > n * n * 0.99).also { nearlySquare = it }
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
 *
 * With an icon pack ([IconLook.pack]) an app gets the pack's icon, else its own icon dressed with the pack's background rules,
 * else its normal icon (themed or plain). The pack is read once, off the main thread, when the first icon needs it; choosing
 * another pack (or none) empties the cache. A pack that is gone or cannot be read is reported to [onPackUnavailable] and
 * icons are drawn as without a pack.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IconCache(
    private val context: Context,
    private val catalog: AppCatalog,
    private val packs: IconPacks = IconPacks(context),
    private val onPackUnavailable: (String) -> Unit = {},
) {
    private val renderer = IconRenderer(context)
    private val cache = object : LruCache<String, ImageBitmap>(maxBytes()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val worker = Dispatchers.Default.limitedParallelism(2)

    /** The pack icons are drawn from: its package, and what reading it gave (null: it could not be read). */
    private class Active(val packageName: String?, val pack: LoadedPack?)

    @Volatile private var active = Active(null, null)
    private val switching = Mutex()

    /**
     * [pack]: the icon pack's package, or null for Valence's own icons. [choices]: icons the person chose for single apps
     * (app key to `pack/drawable`, see [IconChoice]), which win over everything else.
     */
    data class IconLook(
        val sizePx: Int,
        val shape: IconShape,
        val themed: ThemedColors?,
        val legacyBackground: Int,
        val pack: String? = null,
        val choices: Map<String, String> = emptyMap(),
    )

    // Starts with the app's package and "/" (see forget). The installed build is part of it, so an app read again after an
    // update misses the cache and draws its new icon; with a pack the day is too: calendar icons show the date.
    private fun keyOf(app: AppInfo, look: IconLook) =
        "${app.key}|${app.build}|${look.sizePx}|${look.shape}|${look.themed}|${look.legacyBackground}" +
            (look.pack?.let { "|$it|${LocalDate.now().dayOfMonth}" } ?: "") +
            (look.choices[app.key.toString()]?.let { "|chosen:$it" } ?: "")

    fun peek(app: AppInfo, look: IconLook): ImageBitmap? = cache.get(keyOf(app, look))

    /**
     * An app's icon drawable, trying the launcher's own icon first and then PackageManager. Some skins (notably MagicOS) hand a
     * non-default-launcher app nothing from LauncherActivityInfo.getIcon, so every app collapsed to the same platform default;
     * PackageManager.getActivityIcon / getApplicationIcon usually still return the real icon in that state. The platform default
     * is used only when every source fails.
     */
    private fun loadIconDrawable(app: AppInfo, density: Int): Drawable {
        val pm = context.packageManager
        return runCatching { app.activity.getIcon(density) }.getOrNull()
            ?: runCatching { pm.getActivityIcon(app.component) }.getOrNull()
            ?: runCatching { pm.getApplicationIcon(app.component.packageName) }.getOrNull()
            ?: pm.defaultActivityIcon
    }

    suspend fun icon(app: AppInfo, look: IconLook): ImageBitmap {
        val key = keyOf(app, look)
        cache.get(key)?.let { return it }
        val pack = packFor(look.pack)
        val choice = look.choices[app.key.toString()]?.let(IconChoice::parse)
        val chosenPack = choice?.let { packOf(it.pack) }
        return withContext(worker) {
            cache.get(key) ?: run {
                val density = context.resources.displayMetrics.densityDpi
                val drawable = loadIconDrawable(app, density)
                // the person's choice for this app first; a choice whose pack or drawable is gone falls back quietly
                var bmp = choice?.let { c -> chosenPack?.let { fromChoice(it, c.drawable, look, density) } }
                    ?: pack?.let { fromPack(it, app, drawable, look, density) }
                    ?: renderer.render(drawable, look.sizePx, look.shape, look.themed, look.legacyBackground)
                if (app.isWork) bmp = renderer.badged(bmp, app.user)
                bmp.asImageBitmap().also { cache.put(key, it) }
            }
        }
    }

    /** The pack's icon for [app], or null when the pack has nothing for it (it then keeps its normal icon). */
    private fun fromPack(pack: LoadedPack, app: AppInfo, own: Drawable, look: IconLook, density: Int): Bitmap? = try {
        when (val p = PackIcons.resolve(pack.filter, app.component.flattenToString(), LocalDate.now().dayOfMonth, pack::has)) {
            is PackIcon.Drawn -> pack.drawable(p.drawable, density)?.let { renderer.renderPackIcon(it, look.sizePx, look.shape, look.legacyBackground) }
            is PackIcon.Dressed -> {
                val plain = renderer.render(own, look.sizePx, look.shape, null, look.legacyBackground)
                renderer.dress(
                    plain, look.sizePx,
                    back = p.back?.let { pack.drawable(it, density) },
                    mask = p.mask?.let { pack.drawable(it, density) },
                    upon = p.upon?.let { pack.drawable(it, density) },
                    scale = p.scale,
                ).also { plain.recycle() }
            }
            PackIcon.None -> null
        }
    } catch (e: RuntimeException) { // one bad drawable in a pack costs that icon only
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    private fun fromChoice(pack: LoadedPack, drawable: String, look: IconLook, density: Int): Bitmap? = try {
        pack.drawable(drawable, density)?.let { renderer.renderPackIcon(it, look.sizePx, look.shape, look.legacyBackground) }
    } catch (e: RuntimeException) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    // packs icons on screen were chosen from, read once each (null: gone or unreadable); the active pack is shared.
    // A generation, moved on by forget and clear, keeps a read that was under way then from being kept.
    private val chosenPacks = HashMap<String, LoadedPack?>()
    // each one's install stamp as it was read (null: not installed), to see a change made while the home screen was away
    private val chosenStamps = HashMap<String, Long?>()
    private var chosenGeneration = 0
    private val choosing = Mutex()

    /** The pack [packageName] for a chosen icon, read on first use and kept. */
    suspend fun packOf(packageName: String): LoadedPack? {
        active.let { if (it.packageName == packageName && it.pack != null) return it.pack }
        return choosing.withLock {
            val generation = synchronized(chosenPacks) {
                if (packageName in chosenPacks) return@withLock chosenPacks[packageName]
                chosenGeneration
            }
            val (loaded, stamp) = withContext(Dispatchers.IO) { stampOf(packageName).let { packs.load(packageName) to it } }
            synchronized(chosenPacks) {
                if (generation == chosenGeneration) {
                    chosenPacks[packageName] = loaded
                    chosenStamps[packageName] = stamp
                }
            }
            loaded
        }
    }

    private fun stampOf(packageName: String): Long? = try {
        context.packageManager.getPackageInfo(packageName, 0).lastUpdateTime
    } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
        null
    }

    /**
     * Packs icons were chosen from that were installed, updated or removed while nothing listened (the home screen was
     * stopped): their icons are drawn again. Blocking; called when the home screen comes back.
     */
    fun recheckChosen() {
        val seen = synchronized(chosenPacks) { HashMap(chosenStamps) }
        for ((pack, stamp) in seen) if (stampOf(pack) != stamp) forget(pack)
    }

    /**
     * The pack [packageName] for the icon picker: one already read is shared, any other is read now and not kept, so
     * browsing packs leaves none of them in memory and does not hold up the icons on screen.
     */
    suspend fun browse(packageName: String): LoadedPack? {
        active.let { if (it.packageName == packageName && it.pack != null) return it.pack }
        synchronized(chosenPacks) { chosenPacks[packageName]?.let { return it } }
        return withContext(Dispatchers.IO) { packs.load(packageName) }
    }

    // the picker's icons, so scrolling back does not draw them again; small, and apart from the icons on screen
    private val previews = object : LruCache<String, ImageBitmap>(PREVIEW_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** The icon [drawable] of [pack] as the picker shows it, in the icons' shape; null when it cannot be drawn. */
    suspend fun preview(pack: LoadedPack, drawable: String, look: IconLook): ImageBitmap? {
        val key = "${pack.packageName}/$drawable|${look.sizePx}|${look.shape}|${look.legacyBackground}"
        previews.get(key)?.let { return it }
        return withContext(worker) {
            val density = context.resources.displayMetrics.densityDpi
            fromChoice(pack, drawable, look, density)?.asImageBitmap()?.also { previews.put(key, it) }
        }
    }

    /** The loaded pack for [packageName], reading it on first use; changing pack empties the cache. */
    private suspend fun packFor(packageName: String?): LoadedPack? {
        active.let { if (it.packageName == packageName) return it.pack }
        return switching.withLock {
            active.let { if (it.packageName == packageName) return@withLock it.pack }
            val pack = packageName?.let { withContext(Dispatchers.IO) { packs.load(it) } }
            cache.evictAll()
            active = Active(packageName, pack)
            if (packageName != null && pack == null) onPackUnavailable(packageName)
            pack
        }
    }

    // under the app's package, so an updated app draws its shortcuts again too; a changed shortcut has a new timestamp
    private fun keyOf(s: AppShortcut, look: IconLook) =
        "${s.packageName}/#shortcut:${s.id}#${s.serial}|${s.info.lastChangedTimestamp}|${look.sizePx}|${look.shape}|${look.legacyBackground}"

    fun peek(shortcut: AppShortcut, look: IconLook): ImageBitmap? = cache.get(keyOf(shortcut, look))

    /** A shortcut's icon, in the icons' shape (never themed: shortcuts carry no monochrome layer); null if it has none. */
    suspend fun icon(shortcut: AppShortcut, look: IconLook, load: () -> Drawable?): ImageBitmap? {
        val key = keyOf(shortcut, look)
        cache.get(key)?.let { return it }
        return withContext(worker) {
            cache.get(key) ?: run {
                val drawable = load() ?: return@run null
                val bmp = try {
                    renderer.render(drawable, look.sizePx, look.shape, null, look.legacyBackground)
                } catch (e: RuntimeException) {
                    return@run null
                }
                // no work badge here: the app's own icon at the shortcut's corner carries it
                bmp.asImageBitmap().also { cache.put(key, it) }
            }
        }
    }

    /** Renders a shortcut or other drawable with the same look (not cached by app). */
    fun renderDrawable(drawable: Drawable, look: IconLook): ImageBitmap =
        renderer.render(drawable, look.sizePx, look.shape, look.themed, look.legacyBackground).asImageBitmap()

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    // the day the icons were drawn for: a pack's calendar icon shows the date
    @Volatile private var day = LocalDate.now().dayOfMonth

    /** A new day (midnight, or the home screen shown again on another day): with a pack, the calendar icons are drawn again. */
    fun checkDay() {
        val today = LocalDate.now().dayOfMonth
        if (today == day) return
        day = today
        if (active.packageName != null) _version.update { it + 1 }
    }

    /** An app was installed again or updated: its icons are drawn again, from its new resources. */
    fun forget(packageName: String) {
        // the chosen icon pack itself was updated: read it again, for every icon
        if (active.packageName == packageName) clear()
        // a pack icons were chosen from was updated or removed: read it again (or fall back) for those icons
        if (forgetChosen(packageName)) cache.evictAll()
        val prefix = "$packageName/"
        for (key in previews.snapshot().keys) if (key.startsWith(prefix)) previews.remove(key)
        for (key in cache.snapshot().keys) if (key.startsWith(prefix)) cache.remove(key)
        _version.update { it + 1 }
    }

    /** Empties the cache and forgets the pack, so the next icon reads it again (after a pack is chosen or a backup restored). */
    fun clear() {
        cache.evictAll()
        active = Active(null, null)
        synchronized(chosenPacks) {
            chosenPacks.clear()
            chosenStamps.clear()
            chosenGeneration++
        }
        previews.evictAll()
    }

    private fun forgetChosen(packageName: String): Boolean = synchronized(chosenPacks) {
        chosenGeneration++
        val had = packageName in chosenPacks
        chosenPacks.remove(packageName)
        chosenStamps.remove(packageName)
        had
    }

    private companion object {
        const val PREVIEW_BYTES = 6 * 1024 * 1024

        fun maxBytes(): Int = (Runtime.getRuntime().maxMemory() / 16).coerceAtMost(48L * 1024 * 1024).toInt()
    }
}
