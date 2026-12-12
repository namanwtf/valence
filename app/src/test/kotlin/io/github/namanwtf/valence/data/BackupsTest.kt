package io.github.namanwtf.valence.data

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
        iconShape = IconShape.CIRCLE,
        themedIcons = true,
        showLabels = false,
        iconSizePercent = 115,
        iconPack = "com.example.pack",
        hiddenApps = setOf("com.a/.Main#0", "com.b/.Main#10"),
        swipeDownForNotifications = false,
        searchAtBottom = true,
        nowPage = false,
        suggestions = false,
        memorySearch = false,
        lockLayout = true,
        wallpaperScroll = false,
        appNames = mapOf("com.a/.Main#0" to "Mail", "com.b/.Main#10" to "Work chat"),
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
}
