package io.github.namanwtf.valence.data

import io.github.namanwtf.valence.core.Gesture
import io.github.namanwtf.valence.core.GestureAction
import android.content.Context
import android.net.Uri
import android.util.Log
import io.github.namanwtf.valence.Graph
import io.github.namanwtf.valence.core.backup.Backup
import io.github.namanwtf.valence.core.backup.BackupFile
import io.github.namanwtf.valence.core.backup.BackupRead
import io.github.namanwtf.valence.core.backup.BackupSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDate

/**
 * Backups the person makes and restores by hand, to and from a file they pick (Storage Access Framework: no storage
 * permission). Nothing is backed up by itself or to a cloud: Android backup stays off. See [BackupFile] for the format.
 */
object Backups {
    private const val TAG = "Valence"

    /** At most this many hidden apps are taken from a file: far more than anyone hides. */
    private const val MAX_HIDDEN = 5_000
    private val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    /** The name offered for a new backup, e.g. `valence-backup-2026-12-12.json`. */
    fun defaultName(day: LocalDate = LocalDate.now()) = "valence-backup-$day.json"

    /** The settings a backup carries. Test-build and first-run flags (sample cards, the compatibility report) stay out. */
    fun settingsOf(look: Look) = BackupSettings(
        themeMode = look.themeMode.name,
        appFont = look.appFont.name,
        accentColor = look.accentColor,
        iconShape = look.iconShape.name,
        themedIcons = look.themedIcons,
        showLabels = look.showLabels,
        dockLabels = look.dockLabels,
        drawerLabels = look.drawerLabels,
        labelSizePercent = look.labelSizePercent,
        twoLineLabels = look.twoLineLabels,
        iconSizePercent = look.iconSizePercent,
        iconPack = look.iconPack.orEmpty(),
        hiddenApps = look.hiddenApps.sorted(),
        // for older versions, which know only the swipe down (and before that only on or off): both of these pull the shade
        // down. A swipe down they have no word for is left out, so they keep their own
        swipeDownForNotifications = SwipeDown.of(look.action(Gesture.SWIPE_DOWN))?.let { it == SwipeDown.NOTIFICATIONS || it == SwipeDown.QUICK_SETTINGS },
        swipeDown = SwipeDown.of(look.action(Gesture.SWIPE_DOWN))?.name,
        gestures = GestureAction.encodeAll(Gesture.entries.associateWith { look.action(it) }),
        searchAtBottom = look.searchAtBottom,
        searchBar = look.searchBar,
        searchStyle = look.searchStyle.name,
        hideStatusBar = look.hideStatusBar,
        dockBackground = look.dockBackground,
        dockOpacity = look.dockOpacity,
        dockPredictions = look.dockPredictions,
        nowPage = look.nowPage,
        suggestions = look.suggestions,
        memorySearch = look.memorySearch,
        drawerSort = look.drawerSort.name,
        drawerColumns = look.drawerColumns,
        drawerOpacity = look.drawerOpacity,
        lockLayout = look.lockLayout,
        wallpaperScroll = look.wallpaperScroll,
        infiniteScroll = look.infiniteScroll,
        addNewApps = look.addNewApps,
        dotCount = look.dotCount,
        dotColor = look.dotColor,
        notifPreviews = look.notifPreviews,
        folderColumns = look.folderColumns,
        folderOpacity = look.folderOpacity,
        folderTint = look.folderTint.name,
        folderPreview = look.folderPreview.name,
        // always written, empty too: restoring a backup without renames clears the phone's
        appNames = look.appNames,
        iconChoices = look.iconChoices,
    )

    /**
     * [look] with the backup's settings: a setting the file does not have, or has in a form this version cannot use, keeps its
     * current value.
     */
    fun applyTo(look: Look, s: BackupSettings) = look.copy(
        themeMode = s.themeMode?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: look.themeMode,
        appFont = s.appFont?.let { name -> AppFont.entries.firstOrNull { it.name == name } } ?: look.appFont,
        // absent (an older backup, or "from wallpaper") keeps the current choice, as every other field does
        accentColor = s.accentColor ?: look.accentColor,
        iconShape = s.iconShape?.let { name -> IconShape.entries.firstOrNull { it.name == name } } ?: look.iconShape,
        themedIcons = s.themedIcons ?: look.themedIcons,
        showLabels = s.showLabels ?: look.showLabels,
        dockLabels = s.dockLabels ?: look.dockLabels,
        drawerLabels = s.drawerLabels ?: look.drawerLabels,
        labelSizePercent = s.labelSizePercent?.coerceIn(80, 120) ?: look.labelSizePercent,
        twoLineLabels = s.twoLineLabels ?: look.twoLineLabels,
        iconSizePercent = s.iconSizePercent?.coerceIn(80, 120) ?: look.iconSizePercent,
        iconPack = when (val pack = s.iconPack) {
            null -> look.iconPack
            "" -> null
            else -> pack.takeIf { it.length <= 255 && PACKAGE_NAME.matches(it) } ?: look.iconPack
        },
        hiddenApps = s.hiddenApps?.asSequence()?.filter { it.isNotEmpty() && it.length <= 1024 }?.take(MAX_HIDDEN)?.toSet() ?: look.hiddenApps,
        gestures = when (val g = s.gestures) {
            // each gesture the file names in a form this version knows; any other keeps the phone's
            null -> {
                // a backup from before every gesture could be chosen: only its swipe down
                val down = s.swipeDown?.let { name -> SwipeDown.entries.firstOrNull { it.name == name } }
                    ?: s.swipeDownForNotifications?.let { if (it) SwipeDown.NOTIFICATIONS else SwipeDown.NOTHING }
                if (down == null) look.gestures else look.gestures + (Gesture.SWIPE_DOWN to down.action)
            }
            else -> look.gestures + GestureAction.parseAll(g)
        },
        searchAtBottom = s.searchAtBottom ?: look.searchAtBottom,
        searchBar = s.searchBar ?: look.searchBar,
        searchStyle = s.searchStyle?.let { name -> SearchBarStyle.entries.firstOrNull { it.name == name } } ?: look.searchStyle,
        hideStatusBar = s.hideStatusBar ?: look.hideStatusBar,
        dockBackground = s.dockBackground ?: look.dockBackground,
        dockOpacity = s.dockOpacity?.coerceIn(0, 100) ?: look.dockOpacity,
        dockPredictions = s.dockPredictions ?: look.dockPredictions,
        nowPage = s.nowPage ?: look.nowPage,
        suggestions = s.suggestions ?: look.suggestions,
        memorySearch = s.memorySearch ?: look.memorySearch,
        drawerSort = s.drawerSort?.let { name -> DrawerSort.entries.firstOrNull { it.name == name } } ?: look.drawerSort,
        // 0 (or anything outside the offered range) means "by screen width"; kept as 0
        drawerColumns = s.drawerColumns?.let { if (it in DRAWER_COLUMNS) it else 0 } ?: look.drawerColumns,
        drawerOpacity = s.drawerOpacity?.coerceIn(MIN_DRAWER_OPACITY, 100) ?: look.drawerOpacity,
        lockLayout = s.lockLayout ?: look.lockLayout,
        wallpaperScroll = s.wallpaperScroll ?: look.wallpaperScroll,
        infiniteScroll = s.infiniteScroll ?: look.infiniteScroll,
        addNewApps = s.addNewApps ?: look.addNewApps,
        dotCount = s.dotCount ?: look.dotCount,
        dotColor = s.dotColor ?: look.dotColor,
        notifPreviews = s.notifPreviews ?: look.notifPreviews,
        folderColumns = s.folderColumns?.let { if (it in FOLDER_COLUMNS) it else 0 } ?: look.folderColumns,
        folderOpacity = s.folderOpacity?.coerceIn(MIN_FOLDER_OPACITY, 100) ?: look.folderOpacity,
        folderTint = s.folderTint?.let { name -> FolderTint.entries.firstOrNull { it.name == name } } ?: look.folderTint,
        folderPreview = s.folderPreview?.let { name -> FolderPreview.entries.firstOrNull { it.name == name } } ?: look.folderPreview,
        appNames = s.appNames?.asSequence()
            ?.filter { (k, v) -> k.isNotEmpty() && k.length <= 1024 && v.isNotBlank() && '\u001F' !in v && '\u001F' !in k }
            ?.take(MAX_HIDDEN)?.associate { (k, v) -> k to cleanAppName(v) }?.filterValues { it.isNotEmpty() } ?: look.appNames,
        // only choices that read back as a pack and a drawable; a pack not installed here falls back to the normal icon
        iconChoices = s.iconChoices?.asSequence()
            ?.filter { (k, v) -> k.isNotEmpty() && k.length <= 1024 && '\u001F' !in k && IconChoice.parse(v) != null }
            ?.take(MAX_HIDDEN)?.associate { it.toPair() } ?: look.iconChoices,
    )

    /** Writes the current layout and settings to [uri]. Returns false when the file could not be written. */
    suspend fun save(context: Context, graph: Graph, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val text = BackupFile.encode(graph.home.doc.value, settingsOf(graph.prefs.look.value), LocalDate.now().toString())
        try {
            val out = try {
                context.contentResolver.openOutputStream(uri, "wt")
            } catch (e: IllegalArgumentException) { // a provider that does not know "truncate"
                context.contentResolver.openOutputStream(uri, "w")
            } catch (e: FileNotFoundException) {
                context.contentResolver.openOutputStream(uri, "w")
            } ?: return@withContext false
            out.use { it.write(text.encodeToByteArray()) }
            true
        } catch (e: IOException) {
            Log.w(TAG, "backup could not be written (${e.javaClass.simpleName})")
            false
        } catch (e: RuntimeException) { // a document provider's own errors (security, state, unsupported mode)
            Log.w(TAG, "backup could not be written (${e.javaClass.simpleName})")
            false
        }
    }

    /** What reading [uri] gave; null when the file could not be opened at all. Reads at most [BackupFile.MAX_BYTES]. */
    suspend fun read(context: Context, uri: Uri): BackupRead? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { BackupFile.read(it, LayoutStore::newId) }
        } catch (e: IOException) {
            Log.w(TAG, "backup could not be read (${e.javaClass.simpleName})")
            null
        } catch (e: RuntimeException) { // a document provider's own errors (security, state, unsupported mode)
            Log.w(TAG, "backup could not be read (${e.javaClass.simpleName})")
            null
        }
    }

    /**
     * Replaces the layout and the settings with the backup's, through the same objects the home screen watches, so an open home
     * screen changes at once. An icon pack that is not on this phone becomes none. Apps that are not installed stay in the
     * layout; the home screen skips them until they are.
     */
    suspend fun restore(graph: Graph, backup: Backup) = withContext(Dispatchers.IO) {
        val restored = applyTo(graph.prefs.look.value, backup.settings)
        val pack = restored.iconPack?.takeIf { graph.iconPacks.isInstalled(it) }
        graph.home.replace(backup.home)
        graph.prefs.update { applyTo(it, backup.settings).copy(iconPack = pack) }
        graph.icons.clear()
        // the app list shows the restored names at once, also when the home screen is not running
        graph.catalog.setNames(graph.prefs.look.value.appNames)
    }
}
