package io.github.namanwtf.valence.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Log
import io.github.namanwtf.valence.core.iconpack.AppFilter
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.Collator

/** An installed icon pack, as the picker lists it. */
data class IconPackInfo(val packageName: String, val label: String)

/**
 * An icon pack that was read: its resources and its appfilter. Drawables are looked up by name on first use and the ids kept,
 * so a name is resolved once. Thread-safe.
 */
class LoadedPack(val packageName: String, private val res: Resources, val filter: AppFilter) {
    private val ids = HashMap<String, Int>()

    /**
     * The icons the pack offers to choose from, by drawable name, in the pack's own order: its `drawable.xml` list (packs
     * keep alternatives there), else every icon its appfilter names. Read once; blocking.
     */
    val iconNames: List<String> by lazy { IconPacks.iconList(res, packageName) ?: IconPacks.cleanNames(filter.drawables.values.asSequence()) }

    /** Whether the pack has a drawable called [name]. */
    fun has(name: String): Boolean = idOf(name) != 0

    /** The pack's drawable [name] at [density], or null when it has none or it cannot be loaded. */
    fun drawable(name: String, density: Int): Drawable? {
        val id = idOf(name).takeIf { it != 0 } ?: return null
        return try {
            res.getDrawableForDensity(id, density, null)
        } catch (e: Resources.NotFoundException) {
            null
        } catch (e: RuntimeException) { // a broken image in the pack costs that icon only
            null
        } catch (e: OutOfMemoryError) { // so does an image far too large to be an icon
            null
        }
    }

    // icon packs name their drawables in appfilter.xml: looking them up by name is the only way there is
    @SuppressLint("DiscouragedApi")
    private fun idOf(name: String): Int = synchronized(ids) {
        ids.getOrPut(name) {
            val clean = name.removePrefix("@drawable/").trim()
            if (clean.isEmpty()) 0 else runCatching { res.getIdentifier(clean, "drawable", packageName) }.getOrDefault(0)
        }
    }
}

/**
 * Finds icon packs and reads them. Packs are found by the intents Nova, ADW and Apex packs answer (declared in the manifest's
 * `<queries>`, so no QUERY_ALL_PACKAGES); a pack is read through its own resources: the compiled `res/xml/appfilter.xml`, or
 * the plain `assets/appfilter.xml`. Every call here is blocking: call them off the main thread.
 *
 * Logs never name a pack or an app.
 */
class IconPacks(private val context: Context) {
    private val pm = context.packageManager

    /** The installed icon packs, sorted by name. */
    fun installed(): List<IconPackInfo> {
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        return ACTIONS.flatMap { query(Intent(it)) }
            .mapNotNull { it.activityInfo?.applicationInfo }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .map { IconPackInfo(it.packageName, runCatching { it.loadLabel(pm).toString() }.getOrDefault(it.packageName).trim().ifEmpty { it.packageName }) }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    fun isInstalled(packageName: String): Boolean = try {
        pm.getApplicationInfo(packageName, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** The pack's own app icon, for the picker. */
    fun iconOf(packageName: String): Drawable? = runCatching { pm.getApplicationIcon(packageName) }.getOrNull()

    /** Reads [packageName]'s appfilter; null when the pack is gone or cannot be read (logged, without its name). */
    fun load(packageName: String): LoadedPack? = try {
        val res = context.createPackageContext(packageName, 0).resources
        val filter = readCompiled(res, packageName) ?: readAsset(res) ?: throw IllegalStateException("no appfilter")
        LoadedPack(packageName, res, filter)
    } catch (e: PackageManager.NameNotFoundException) {
        Log.w(TAG, "the chosen icon pack is not installed: using the normal icons")
        null
    } catch (e: Exception) {
        // the exception's message can carry the package name: log only its kind
        Log.w(TAG, "the chosen icon pack could not be read (${e.javaClass.simpleName}): using the normal icons")
        null
    }

    @SuppressLint("DiscouragedApi") // a pack's appfilter is found by name, as every launcher does
    private fun readCompiled(res: Resources, packageName: String): AppFilter? {
        val id = res.getIdentifier("appfilter", "xml", packageName)
        if (id == 0) return null
        val parser = res.getXml(id)
        try {
            return AppFilter.fromElements(elements(parser).asSequence())
        } finally {
            parser.close()
        }
    }

    private fun readAsset(res: Resources): AppFilter? {
        val bytes = try {
            res.assets.open("appfilter.xml").use { readAtMost(it, MAX_ASSET_BYTES) }
        } catch (e: java.io.FileNotFoundException) {
            return null
        } ?: throw IllegalStateException("appfilter too large")
        return AppFilter.parse(bytes.decodeToString())
    }

    private fun query(intent: Intent): List<ResolveInfo> = runCatching {
        if (Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        else @Suppress("DEPRECATION") pm.queryIntentActivities(intent, 0)
    }.getOrDefault(emptyList())

    companion object {
        private const val TAG = "Valence"

        /** The intents icon packs answer; the same list is in the manifest's `<queries>`. */
        val ACTIONS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.anddoes.launcher.THEME")

        /** More than any real pack's appfilter (the largest are a few megabytes as text). */
        private const val MAX_ASSET_BYTES = 8 * 1024 * 1024
        private const val MAX_ELEMENTS = 200_000

        /** More icons than any pack offers; the picker shows at most these. */
        const val MAX_ICONS = 20_000

        // bounded, so a hostile file cannot make it backtrack for long
        private val ITEM_DRAWABLE = Regex("""<item[^>]{0,512}?\sdrawable\s*=\s*"([^"<>]{1,300})"""")

        /** The drawable names in a plain `drawable.xml`'s text. */
        internal fun namesInText(text: String): Sequence<String> = ITEM_DRAWABLE.findAll(text).map { it.groupValues[1] }

        /**
         * [raw] names as an icon can be chosen by: "@drawable/" dropped, only real drawable names kept (anything else could
         * not be stored, see [IconChoice]), each once, at most [MAX_ICONS]; empty when none is left.
         */
        internal fun cleanNames(raw: Sequence<String>): List<String> =
            raw.map { it.trim().removePrefix("@drawable/").trim() }.filter(IconChoice::isDrawableName).distinct().take(MAX_ICONS).toList()

        /** The pack's `drawable.xml` list (compiled, or as a plain asset), or null when it has none or it cannot be read. */
        @SuppressLint("DiscouragedApi") // found by name, as every launcher does
        internal fun iconList(res: Resources, packageName: String): List<String>? = try {
            val id = res.getIdentifier("drawable", "xml", packageName)
            val names = if (id != 0) {
                val parser = res.getXml(id)
                try {
                    elements(parser).filter { it.first == "item" }.mapNotNull { it.second["drawable"] }
                } finally {
                    parser.close()
                }
            } else {
                val bytes = try {
                    res.assets.open("drawable.xml").use { readAtMost(it, MAX_ASSET_BYTES) }
                } catch (e: java.io.FileNotFoundException) {
                    null
                }
                bytes?.decodeToString()?.let { text -> namesInText(text).toList() }
            }
            names?.let { cleanNames(it.asSequence()) }?.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            null
        }

        /** The start tags of a compiled XML file with their attributes, at most [MAX_ELEMENTS]. */
        private fun elements(parser: XmlResourceParser): List<Pair<String, Map<String, String>>> {
            val out = ArrayList<Pair<String, Map<String, String>>>()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && out.size < MAX_ELEMENTS) {
                if (event == XmlPullParser.START_TAG) {
                    val attributes = HashMap<String, String>(parser.attributeCount * 2)
                    for (i in 0 until parser.attributeCount) {
                        val name = parser.getAttributeName(i) ?: continue
                        val value = parser.getAttributeValue(i) ?: continue
                        attributes.putIfAbsent(name, value)
                    }
                    out += (parser.name ?: "") to attributes
                }
                event = parser.next()
            }
            return out
        }

        private fun readAtMost(stream: InputStream, cap: Int): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = stream.read(buf)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > cap) return null
                out.write(buf, 0, n)
            }
        }
    }
}
