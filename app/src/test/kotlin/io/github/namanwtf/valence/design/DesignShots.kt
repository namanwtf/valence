package io.github.namanwtf.valence.design

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.MediaStore
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Process
import android.os.UserHandle
import android.view.View
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.namanwtf.valence.HomeActivity
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.settings.SettingsActivity
import io.github.namanwtf.valence.core.AppItem
import io.github.namanwtf.valence.core.FolderItem
import io.github.namanwtf.valence.core.HomeEdits
import java.util.UUID
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.io.File

/**
 * Pictures of the real screens on a staged phone (a wallpaper, twenty-one apps, the sample Discover feed), for design review.
 * Run only on request: tools/design-shots.sh. Without the folder property every test here is skipped.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-xxhdpi", shadows = [DesignShots.FakeIcons::class])
abstract class DesignShots {
    /** The staged apps' icons: Robolectric would give every app the default one. */
    @Implements(LauncherActivityInfo::class)
    class FakeIcons {
        @RealObject private lateinit var real: LauncherActivityInfo

        @Implementation
        fun getIcon(@Suppress("UNUSED_PARAMETER") density: Int): Drawable? = icons[real.componentName.packageName]

        companion object { val icons = mutableMapOf<String, Drawable>() }
    }

    protected val out: String? = System.getProperty("valence.shots")
    private val context: Context = ApplicationProvider.getApplicationContext()

    private data class FakeApp(val label: String, val color: Int, val glyph: String, val pkg: String = "com.example." + label.lowercase())

    private val apps = listOf(
        FakeApp("Phone", 0xFF1E8E3E.toInt(), "☎"), FakeApp("Messages", 0xFF1A73E8.toInt(), "✉"),
        FakeApp("Camera", 0xFF5F6368.toInt(), "◉"), FakeApp("Photos", 0xFFF29900.toInt(), "✿"),
        FakeApp("Browser", 0xFF4285F4.toInt(), "◎"), FakeApp("Clock", 0xFF3C4043.toInt(), "◷"),
        FakeApp("Calendar", 0xFF1967D2.toInt(), "13"), FakeApp("Maps", 0xFF34A853.toInt(), "➤"),
        FakeApp("Music", 0xFFE91E63.toInt(), "♪"), FakeApp("Mail", 0xFFD93025.toInt(), "@"),
        FakeApp("Files", 0xFF0B57D0.toInt(), "▤"), FakeApp("Notes", 0xFFFBBC04.toInt(), "✎"),
        FakeApp("Weather", 0xFF4FC3F7.toInt(), "☀"), FakeApp("Settings", 0xFF5F6368.toInt(), "⚙"),
        FakeApp("Calculator", 0xFF00897B.toInt(), "±"), FakeApp("Contacts", 0xFF7B1FA2.toInt(), "☺"),
        FakeApp("Wallet", 0xFF202124.toInt(), "▭"), FakeApp("Podcasts", 0xFF8430CE.toInt(), "◍"),
        FakeApp("Translate", 0xFF1A73E8.toInt(), "文"), FakeApp("Recorder", 0xFFC5221F.toInt(), "●"),
        // Atom, so the search bar shows its button: its debug package, which a debug build trusts by name unless
        // ATOM_DEBUG_CERT_SHA256 is set (CI sets only the release pin, which the staged app could not pass)
        FakeApp("Atom", 0xFF6750A4.toInt(), "✦", pkg = "io.github.namanwtf.atom.debug"),
    )

    // what the first layout looks for (DefaultLayout): the dock is made of these
    private val defaults = mapOf(
        "Phone" to Intent(Intent.ACTION_DIAL),
        "Messages" to Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
        "Browser" to Intent(Intent.ACTION_VIEW, Uri.parse("https://")).addCategory(Intent.CATEGORY_BROWSABLE),
        "Camera" to Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        "Photos" to Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
        "Mail" to Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL),
    )

    @Before
    fun stage() {
        assumeTrue(out != null)
        File(out!!).mkdirs()
        context.getSharedPreferences("valence", Context.MODE_PRIVATE).edit().putBoolean("demoCards", true).commit()
        val roles = shadowOf(context.getSystemService(RoleManager::class.java))
        roles.addAvailableRole(RoleManager.ROLE_HOME)
        roles.addHeldRole(RoleManager.ROLE_HOME)
        val user = Process.myUserHandle()
        val launcherApps = shadowOf(context.getSystemService(LauncherApps::class.java))
        val pm = shadowOf(context.packageManager)
        for (app in apps) {
            val pkg = app.pkg
            val ai = ApplicationInfo().apply { packageName = pkg; enabled = true; nonLocalizedLabel = app.label }
            pm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ai })
            val activity = ActivityInfo().apply {
                packageName = pkg; name = "$pkg.Main"; applicationInfo = ai; nonLocalizedLabel = app.label; enabled = true; exported = true
            }
            FakeIcons.icons[pkg] = icon(app)
            defaults[app.label]?.let { intent -> pm.addResolveInfoForIntent(intent, ResolveInfo().apply { activityInfo = activity }) }
            val internalType = Class.forName("android.content.pm.LauncherActivityInfoInternal")
            val incremental = Class.forName("android.content.pm.IncrementalStatesInfo")
            val internal = ReflectionHelpers.callConstructor(
                internalType,
                ClassParameter.from(ActivityInfo::class.java, activity),
                ClassParameter(incremental, null),
                ClassParameter.from(UserHandle::class.java, user),
                ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            val info = ReflectionHelpers.callConstructor(
                LauncherActivityInfo::class.java,
                ClassParameter.from(Context::class.java, context),
                ClassParameter(internalType, internal),
            )
            launcherApps.addActivity(user, info)
        }
    }

    /** An adaptive icon: a coloured square and a white glyph, as a real app's would be masked. */
    private fun icon(app: FakeApp): AdaptiveIconDrawable {
        val size = 324
        val fg = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(fg).drawText(app.glyph, size / 2f, size / 2f + 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); textSize = 120f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
        })
        return AdaptiveIconDrawable(ColorDrawable(app.color), BitmapDrawable(context.resources, fg))
    }

    /** A soft wallpaper, as a phone would have behind the home screen. */
    private fun wallpaper(w: Int, h: Int, dark: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val (top, bottom) = if (dark) 0xFF1B2440.toInt() to 0xFF3A1F3D.toInt() else 0xFFE8D7F1.toInt() to 0xFFB9D3EE.toInt()
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP) })
        val glow = if (dark) 0x665B6EE1 else 0x66FFFFFF
        c.drawCircle(w * 0.8f, h * 0.25f, w * 0.7f, Paint().apply { shader = RadialGradient(w * 0.8f, h * 0.25f, w * 0.7f, glow, 0, Shader.TileMode.CLAMP) })
        return bmp
    }

    protected fun settle(rounds: Int = 30) {
        repeat(rounds) { ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(15) }
    }

    protected fun shoot(name: String, view: View, dark: Boolean = true) {
        val bmp = wallpaper(view.width, view.height, dark)
        view.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected var folderId: String? = null

    /** A home screen someone has used for a while: a row of apps, a folder, and the first-run dock. */
    protected fun liveIn(vm: HomeViewModel) {
        val edits = HomeEdits { UUID.randomUUID().toString() }
        val apps = vm.drawerApps.value.associateBy { it.label }
        val screen = vm.ui.value.screen
        vm.edit { d ->
            // staged once: a test that starts on a home already lived in keeps it
            if (d.items.values.any { it is FolderItem }) return@edit null
            var doc = d
            for (label in listOf("Maps", "Calendar", "Music", "Notes", "Weather", "Clock", "Files", "Wallet")) {
                doc = edits.addApp(doc, screen, apps.getValue(label).key)
            }
            val layout = doc.screen(screen)
            fun idOf(label: String) = layout.placed.first { (doc.items[it.itemId] as? AppItem)?.app == apps.getValue(label).key }.itemId
            doc = edits.dropOnto(doc, screen, idOf("Files"), idOf("Wallet"), "Tools") ?: doc
            val folder = doc.screen(screen).placed.first { doc.items[it.itemId] is FolderItem }.itemId
            doc = edits.dropOnto(doc, screen, idOf("Clock"), folder, "Tools") ?: doc
            folderId = doc.items.values.first { it is FolderItem }.id
            doc
        }
    }

    protected fun home(block: (HomeActivity, HomeViewModel) -> Unit) {
        ActivityScenario.launch(HomeActivity::class.java).use { s ->
            settle()
            s.onActivity { a -> block(a, ViewModelProvider(a)[HomeViewModel::class.java]) }
        }
    }
}

/** Folded, light: the first run, a lived-in home, a folder, the drawer, search, Discover. */
class PhoneShots : DesignShots() {
    @Test
    fun screens() = home { a, vm ->
        val root = a.window.decorView
        settle()
        shoot("01-home-first-run", root)
        liveIn(vm)
        settle()
        shoot("02-home", root)
        vm.openFolder(folderId)
        settle()
        shoot("04-folder", root)
        vm.openFolder(null)
        vm.openDrawer()
        settle()
        shoot("05-drawer", root)
        vm.setQuery("ca")
        settle()
        shoot("06-search", root)
        vm.setQuery("")
        vm.closeDrawer()
        settle()
        vm.showNow(vm.ui.value.screen)
        settle(50)
        shoot("07-discover", root)
    }
}

/** Folded, dark theme. */
@Config(qualifiers = "+night")
class DarkShots : DesignShots() {
    @Test
    fun screens() = home { a, vm ->
        val root = a.window.decorView
        liveIn(vm)
        settle()
        shoot("11-dark-home", root)
        vm.openFolder(folderId)
        settle()
        shoot("12-dark-folder", root)
        vm.openFolder(null)
        vm.openDrawer()
        settle()
        shoot("13-dark-drawer", root)
        vm.closeDrawer()
        settle()
        vm.showNow(vm.ui.value.screen)
        settle(50)
        shoot("14-dark-discover", root)
    }
}

/** Unfolded: two panes. */
@Config(qualifiers = "w841dp-h900dp-xhdpi")
class InnerShots : DesignShots() {
    @Test
    fun screens() = home { a, vm ->
        liveIn(vm)
        settle()
        shoot("09-inner-home", a.window.decorView)
        vm.showNow(vm.ui.value.screen)
        settle(50)
        shoot("10-inner-discover", a.window.decorView)
    }
}

/** The settings screen. */
class SettingsShots : DesignShots() {
    @Test
    fun screens() {
        ActivityScenario.launch(SettingsActivity::class.java).use { s ->
            settle()
            s.onActivity { a -> shoot("08-settings", a.window.decorView, dark = false) }
        }
    }
}
