package io.github.namanwtf.valence.data

import io.github.namanwtf.valence.core.Gesture
import io.github.namanwtf.valence.core.GestureAction
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.backup.BackupFile
import io.github.namanwtf.valence.core.backup.BackupRead
import io.github.namanwtf.valence.core.backup.BackupSettings
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class BackupsTest {
    private val look = Look(
        themeMode = ThemeMode.BLACK,
        appFont = AppFont.SYSTEM,
        accentColor = 0xFF1A73E8.toInt(),
        iconShape = IconShape.CIRCLE,
        themedIcons = true,
        showLabels = false,
        dockLabels = true,
        drawerLabels = false,
        labelSizePercent = 110,
        twoLineLabels = true,
        iconSizePercent = 115,
        iconPack = "com.example.pack",
        hiddenApps = setOf("com.a/.Main#0", "com.b/.Main#10"),
        gestures = io.github.namanwtf.valence.core.GestureAction.DEFAULTS + (io.github.namanwtf.valence.core.Gesture.SWIPE_DOWN to io.github.namanwtf.valence.core.GestureAction(io.github.namanwtf.valence.core.GestureAction.Kind.SEARCH)),
        searchAtBottom = true,
        searchBar = false,
        hideStatusBar = true,
        dockBackground = true,
        dockOpacity = 40,
        dockPredictions = true,
        nowPage = false,
        suggestions = false,
        memorySearch = false,
        drawerSort = DrawerSort.NEWEST,
        drawerColumns = 6,
        drawerOpacity = 60,
        lockLayout = true,
        wallpaperScroll = false,
        infiniteScroll = true,
        searchStyle = SearchBarStyle.OUTLINE,
        addNewApps = false,
        dotCount = true,
        dotColor = true,
        notifPreviews = true,
        folderColumns = 5,
        folderOpacity = 70,
        folderTint = FolderTint.SECONDARY,
        folderPreview = FolderPreview.STACK,
        appNames = mapOf("com.a/.Main#0" to "Mail", "com.b/.Main#10" to "Work chat"),
        iconChoices = mapOf("com.a/.Main#0" to "com.example.pack/mail_alt"),
        demoCards = true,
        compatSeen = true,
    )

    @Test fun settingsRoundTripThroughTheFile() {
        val text = BackupFile.encode(HomeDoc(), Backups.settingsOf(look), null)
        val settings = assertIs<BackupRead.Ok>(BackupFile.decode(text.encodeToByteArray())).backup.settings
        // onto a phone with everything at its defaults: every backed-up setting comes over...
        val restored = Backups.applyTo(Look(), settings)
        assertEquals(look.copy(demoCards = false, compatSeen = false), restored)
        // ...and this phone's own flags are left alone
        assertEquals(true, Backups.applyTo(Look(compatSeen = true), settings).compatSeen)
    }

    @Test fun drawerSortAndOpacityAreCheckedOnRestore() {
        // an order this version does not know keeps the phone's; opacity is clamped to 0..100
        val odd = BackupSettings(drawerSort = "RANDOM", drawerOpacity = 250)
        assertEquals(DrawerSort.MOST_USED, Backups.applyTo(Look(drawerSort = DrawerSort.MOST_USED), odd).drawerSort)
        assertEquals(100, Backups.applyTo(Look(), odd).drawerOpacity)
        assertEquals(DrawerSort.NEWEST, Backups.applyTo(Look(), BackupSettings(drawerSort = "NEWEST")).drawerSort)
    }

    @Test fun themeAndFontAreCheckedOnRestore() {
        // a mode or font this version does not know keeps the phone's current one
        val odd = BackupSettings(themeMode = "NEON", appFont = "COMIC")
        assertEquals(ThemeMode.DARK, Backups.applyTo(Look(themeMode = ThemeMode.DARK), odd).themeMode)
        assertEquals(AppFont.SYSTEM, Backups.applyTo(Look(appFont = AppFont.SYSTEM), odd).appFont)
        assertEquals(ThemeMode.BLACK, Backups.applyTo(Look(), BackupSettings(themeMode = "BLACK")).themeMode)
        assertEquals(AppFont.SYSTEM, Backups.applyTo(Look(), BackupSettings(appFont = "SYSTEM")).appFont)
    }

    @Test fun folderSettingsAreCheckedOnRestore() {
        // a count or opacity out of range is clamped/Auto; an unknown tint or preview keeps the phone's
        val odd = BackupSettings(folderColumns = 99, folderOpacity = 5, folderTint = "NEON", folderPreview = "FAN")
        assertEquals(0, Backups.applyTo(Look(folderColumns = 4), odd).folderColumns)
        assertEquals(MIN_FOLDER_OPACITY, Backups.applyTo(Look(), odd).folderOpacity)
        assertEquals(FolderTint.PRIMARY, Backups.applyTo(Look(folderTint = FolderTint.PRIMARY), odd).folderTint)
        assertEquals(FolderPreview.STACK, Backups.applyTo(Look(folderPreview = FolderPreview.STACK), odd).folderPreview)
        assertEquals(FolderTint.TERTIARY, Backups.applyTo(Look(), BackupSettings(folderTint = "TERTIARY")).folderTint)
    }

    @Test fun drawerColumnsOutOfRangeMeanAuto() {
        // a count the setting does not offer (including a stored 0) means "by screen width", kept as 0
        assertEquals(0, Backups.applyTo(Look(drawerColumns = 5), BackupSettings(drawerColumns = 99)).drawerColumns)
        assertEquals(0, Backups.applyTo(Look(drawerColumns = 5), BackupSettings(drawerColumns = 0)).drawerColumns)
        assertEquals(7, Backups.applyTo(Look(), BackupSettings(drawerColumns = 7)).drawerColumns)
        assertEquals(5, Backups.applyTo(Look(drawerColumns = 5), BackupSettings()).drawerColumns)
    }

    @Test fun noIconPackIsWrittenAsNoneAndRestoredAsNone() {
        val settings = Backups.settingsOf(look.copy(iconPack = null))
        assertEquals("", settings.iconPack)
        assertNull(Backups.applyTo(look, settings).iconPack)
    }

    @Test fun whatTheFileLacksOrCannotBeUsedKeepsTheCurrentValue() {
        assertEquals(look, Backups.applyTo(look, BackupSettings()))
        val odd = BackupSettings(iconShape = "HEXAGON", iconSizePercent = 400, iconPack = "not a package; rm -rf")
        val restored = Backups.applyTo(look, odd)
        assertEquals(IconShape.CIRCLE, restored.iconShape)
        assertEquals(120, restored.iconSizePercent, "clamped to what the slider offers")
        assertEquals("com.example.pack", restored.iconPack)
    }

    @Test fun theFileIsNamedAfterTheDay() =
        assertEquals("valence-backup-2026-12-12.json", Backups.defaultName(LocalDate.of(2026, 12, 12)))

    @Test
    fun aBackupWithoutRenamesClearsThePhonesRenames() {
        val renamed = Look(appNames = mapOf("com.android.chrome/.Main#0" to "Web"))
        val plain = Backups.settingsOf(Look())
        assertEquals(emptyMap(), plain.appNames)
        assertEquals(emptyMap(), Backups.applyTo(renamed, plain).appNames)
        // a backup from before renaming has no names at all: the phone's are kept
        assertEquals(renamed.appNames, Backups.applyTo(renamed, BackupSettings()).appNames)
    }

    @Test
    fun restoredNamesAreCleanedAndOddOnesDropped() {
        val names = mapOf(
            "a/.A#0" to "  Web  ",
            "b/.B#0" to "   ",
            "c/.C#0" to "two\nlines",
            "d/.D\u001F#0" to "bad key",
            "e/.E#0" to "x".repeat(39) + "\uD83D\uDE00",
            "x".repeat(2000) to "long key",
        )
        val restored = Backups.applyTo(Look(), BackupSettings(appNames = names)).appNames
        assertEquals(mapOf("a/.A#0" to "Web", "c/.C#0" to "twolines", "e/.E#0" to "x".repeat(39)), restored)
    }

    @Test
    fun aBackupFromBeforeGesturesKeepsItsSwipeDown() {
        fun down(look: Look) = look.action(Gesture.SWIPE_DOWN)
        val none = GestureAction.NOTHING
        val notifs = GestureAction(GestureAction.Kind.NOTIFICATIONS)
        val qs = GestureAction(GestureAction.Kind.QUICK_SETTINGS)
        // a backup with no gestures map, from before the choice: only its old on/off
        assertEquals(none, down(Backups.applyTo(Look(), BackupSettings(swipeDownForNotifications = false))))
        assertEquals(notifs, down(Backups.applyTo(Look(gestures = mapOf(Gesture.SWIPE_DOWN to GestureAction(GestureAction.Kind.SEARCH))), BackupSettings(swipeDownForNotifications = true))))
        // a backup with the later swipe-down choice but no gestures map
        assertEquals(qs, down(Backups.applyTo(Look(), BackupSettings(swipeDownForNotifications = false, swipeDown = "QUICK_SETTINGS"))))
        // the gestures map wins over the old fields
        assertEquals(qs, down(Backups.applyTo(Look(), BackupSettings(swipeDown = "SEARCH", gestures = mapOf("swipeDown" to "QUICK_SETTINGS")))))
        // older versions still read the old switch and choice from a new backup
        assertEquals(false, Backups.settingsOf(Look(gestures = mapOf(Gesture.SWIPE_DOWN to GestureAction(GestureAction.Kind.SEARCH)))).swipeDownForNotifications)
        assertEquals("QUICK_SETTINGS", Backups.settingsOf(Look(gestures = mapOf(Gesture.SWIPE_DOWN to qs))).swipeDown)
    }

    @Test
    fun accentColourIsKeptOnRestore() {
        val blue = 0xFF1A73E8.toInt()
        // absent (older backup, or "from wallpaper") keeps the current choice
        assertEquals(blue, Backups.applyTo(Look(accentColor = blue), BackupSettings()).accentColor)
        assertNull(Backups.applyTo(Look(accentColor = null), BackupSettings()).accentColor)
        // a stored seed wins
        assertEquals(blue, Backups.applyTo(Look(), BackupSettings(accentColor = blue)).accentColor)
        assertEquals(blue, Backups.settingsOf(Look(accentColor = blue)).accentColor)
    }

    @Test
    fun searchBarStyleIsKeptOnRestore() {
        // a backup from before the style keeps the current choice; an unknown name is ignored
        assertEquals(SearchBarStyle.OUTLINE, Backups.applyTo(Look(searchStyle = SearchBarStyle.OUTLINE), BackupSettings()).searchStyle)
        assertEquals(SearchBarStyle.RECTANGLE, Backups.applyTo(Look(), BackupSettings(searchStyle = "RECTANGLE")).searchStyle)
        assertEquals(SearchBarStyle.PILL, Backups.applyTo(Look(), BackupSettings(searchStyle = "NONSENSE")).searchStyle)
        assertEquals("OUTLINE", Backups.settingsOf(Look(searchStyle = SearchBarStyle.OUTLINE)).searchStyle)
    }

    @Test
    fun notificationSettingsAreKeptOnRestore() {
        // a backup from before previews leaves the current choice alone
        assertEquals(true, Backups.applyTo(Look(notifPreviews = true), BackupSettings()).notifPreviews)
        assertEquals(false, Backups.applyTo(Look(notifPreviews = false), BackupSettings()).notifPreviews)
        // one that carries it wins
        assertEquals(true, Backups.applyTo(Look(), BackupSettings(notifPreviews = true)).notifPreviews)
        assertEquals(true, Backups.settingsOf(Look(notifPreviews = true)).notifPreviews)
    }

    @Test
    fun restoredIconChoicesAreCheckedAndAlwaysWritten() {
        val choices = mapOf(
            "a/.A#0" to "com.example.pack/maps_alt",
            "b/.B#0" to "com.example.pack/../../etc",
            "c/.C#0" to "not a package/icon",
            "d/.D#0" to "com.example.pack/",
        )
        val restored = Backups.applyTo(Look(), BackupSettings(iconChoices = choices)).iconChoices
        assertEquals(mapOf("a/.A#0" to "com.example.pack/maps_alt"), restored)
        assertEquals(emptyMap(), Backups.settingsOf(Look()).iconChoices)
        assertEquals(emptyMap(), Backups.applyTo(Look(iconChoices = restored), Backups.settingsOf(Look())).iconChoices)
    }
}
