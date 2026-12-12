package io.github.namanwtf.valence.core.compat

/** How the phone is navigated, as seen from the home window's insets. */
enum class Navigation { GESTURES, BUTTONS, UNKNOWN }

/**
 * What the home screen can see about this phone without any permission: the platform, the maker, the window, and the system
 * bars' insets (in dp) at the bottom of the home window.
 */
data class PhoneFacts(
    val sdk: Int,
    val manufacturer: String,
    val model: String,
    /** The OEM's build string (Build.DISPLAY), where skins such as MagicOS name themselves. */
    val display: String,
    val largeScreen: Boolean,
    /** Bottom inset of the navigation bars (the gesture handle, the buttons, or a taskbar). */
    val navBarBottomDp: Float,
    /** Bottom inset of tappable system UI: buttons or a taskbar. Zero with gesture navigation. */
    val tappableBottomDp: Float,
    /** Whether Valence is the default home app. */
    val isDefaultHome: Boolean,
    /**
     * The phone's own navigation setting (`Settings.Secure` "navigation_mode": 0 three buttons, 1 two buttons, 2 gestures),
     * or [Compat.NAV_MODE_UNKNOWN] when the phone does not say.
     */
    val navigationMode: Int = Compat.NAV_MODE_UNKNOWN,
)

enum class Level { OK, LIMITED, ACTION, INFO }

/** One line of the compatibility report: what was found, and what it means for Valence, in plain words. */
data class CompatLine(val topic: String, val level: Level, val finding: String, val advice: String? = null)

/**
 * The first-run compatibility check: honest about what Valence can and cannot do on this phone. Nothing is guessed as
 * "works" that was not seen; where only the phone can tell, the line says what to try.
 */
object Compat {
    /** A taskbar is at least this tall; a gesture handle is far shorter. */
    const val TASKBAR_MIN_DP = 40f

    const val NAV_MODE_UNKNOWN = -1
    const val NAV_MODE_THREE_BUTTONS = 0
    const val NAV_MODE_TWO_BUTTONS = 1
    const val NAV_MODE_GESTURES = 2

    /**
     * The phone's navigation setting when it says; else a guess from the insets, made only where they cannot mislead: a
     * persistent taskbar is tappable under gesture navigation too, so with a taskbar and no setting the answer is UNKNOWN.
     */
    fun navigation(f: PhoneFacts): Navigation = when (f.navigationMode) {
        NAV_MODE_THREE_BUTTONS, NAV_MODE_TWO_BUTTONS -> Navigation.BUTTONS
        NAV_MODE_GESTURES -> Navigation.GESTURES
        else -> when {
            f.navBarBottomDp <= 0f -> Navigation.UNKNOWN
            f.tappableBottomDp <= 0f -> Navigation.GESTURES
            taskbarShown(f) -> Navigation.UNKNOWN
            else -> Navigation.BUTTONS
        }
    }

    /** A taskbar is shown on the home screen: a large screen with a tall, tappable bar at the bottom. */
    fun taskbarShown(f: PhoneFacts): Boolean = f.largeScreen && f.tappableBottomDp >= TASKBAR_MIN_DP

    fun skin(f: PhoneFacts): String? = when {
        f.display.contains("MagicOS", ignoreCase = true) || f.manufacturer.equals("HONOR", ignoreCase = true) -> "MagicOS"
        f.manufacturer.equals("Xiaomi", ignoreCase = true) || f.manufacturer.equals("Redmi", ignoreCase = true) -> "HyperOS"
        f.manufacturer.equals("Google", ignoreCase = true) -> null
        else -> null
    }

    fun report(f: PhoneFacts): List<CompatLine> = buildList {
        if (!f.isDefaultHome) {
            add(CompatLine("Home app", Level.ACTION, "Valence is not your home app yet.", "Choose Valence when Android asks, or in Settings, Apps, Default apps, Home app."))
        } else {
            add(CompatLine("Home app", Level.OK, "Valence is your home app."))
        }
        when (navigation(f)) {
            Navigation.GESTURES -> add(
                CompatLine(
                    "Gestures", Level.OK, "Gesture navigation is on. Valence keeps its dock and search clear of the gesture area.",
                    "Swipe up from the bottom edge goes home and shows recent apps. If it does not on this phone, the phone limits gestures for other home apps: switch to buttons in the phone's settings.",
                ),
            )
            Navigation.BUTTONS -> add(CompatLine("Navigation", Level.OK, "Button navigation is on. Home, back and recent apps work as usual."))
            Navigation.UNKNOWN -> add(
                CompatLine(
                    "Navigation", Level.INFO,
                    if (f.navBarBottomDp <= 0f) "No navigation bar was seen at the bottom of the screen."
                    else "This phone did not say whether gestures or buttons are on.",
                ),
            )
        }
        add(
            CompatLine(
                "Recent apps", Level.LIMITED, "The recent apps screen belongs to the phone's own launcher; Valence does not replace it.",
                "Some phones animate the way back home less smoothly with another home app. That is the phone's choice and nothing is lost.",
            ),
        )
        if (f.largeScreen) {
            if (taskbarShown(f)) {
                add(CompatLine("Taskbar", Level.OK, "The phone shows its taskbar. Valence leaves room for it and never draws over it."))
            } else {
                add(
                    CompatLine(
                        "Taskbar", Level.INFO, "No taskbar is shown on the home screen.",
                        "Android shows the taskbar inside apps when the phone supports it. Valence's own optional dock for apps is planned and stays off unless you turn it on.",
                    ),
                )
            }
        }
        when (skin(f)) {
            "MagicOS" -> add(
                CompatLine(
                    "MagicOS", Level.INFO, "This is an Honor phone.",
                    "After a system update, check that Valence is still the home app. Root is never needed.",
                ),
            )
            "HyperOS" -> add(CompatLine("HyperOS", Level.INFO, "This is a Xiaomi phone.", "On some versions gestures need the phone's own home app; buttons always work."))
        }
        if (f.sdk < 33) add(CompatLine("Themed icons", Level.LIMITED, "Themed icons need Android 13; this phone has an older version."))
    }
}
