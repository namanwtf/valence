package io.github.namanwtf.valence.search

import io.github.namanwtf.valence.core.search.AppSearch
import io.github.namanwtf.valence.core.search.Candidate
import io.github.namanwtf.valence.data.AppInfo

/** One thing search found, with the matched ranges of its label (for bold letters). */
data class Found<T>(val value: T, val ranges: List<IntRange>)

/** What a query finds: apps first, then pages of the phone's settings. */
data class SearchResults(val apps: List<Found<AppInfo>>, val settings: List<Found<SettingsPage>>) {
    val isEmpty: Boolean get() = apps.isEmpty() && settings.isEmpty()


    companion object {
        val NONE = SearchResults(emptyList(), emptyList())
    }
}

/**
 * The drawer's search, built once per app list (off the main thread) and then queried on every keystroke. Hidden apps are
 * not in it: hiding an app hides it from search too. The words of an app's package name also match ("whatsapp" finds an
 * app labelled differently), below every label match.
 */
class SearchIndex(apps: List<AppInfo>) {
    private val appSearch = AppSearch(apps.map { Candidate(it.label, listOfNotNull(it.key.packageName, it.androidLabel.takeIf { a -> a != it.label }), it) })

    fun find(query: String): SearchResults {
        if (query.isBlank()) return SearchResults.NONE
        val apps = appSearch.search(query, limit = APP_LIMIT).map { Found(it.value, it.ranges) }
        // settings pages are for a word or more: a letter or two would only push noise under the apps
        val settings = if (query.trim().length < 3) emptyList() else settingsSearch.search(query, limit = SETTINGS_LIMIT).map { Found(it.value, it.ranges) }
        return SearchResults(apps, settings)
    }

    companion object {
        const val APP_LIMIT = 40
        const val SETTINGS_LIMIT = 4
        private val settingsSearch by lazy { AppSearch(SettingsPage.all.map { Candidate(it.label, it.keywords, it) }) }
        val EMPTY = SearchIndex(emptyList())
    }
}

/** A shortcut with the label of its app, as search shows it ("New message", from Messages). */
class ShortcutHit(val shortcut: io.github.namanwtf.valence.data.AppShortcut, val app: AppInfo)

/**
 * The shortcuts search looks through: those of the apps the drawer shows (a hidden app's shortcuts are hidden too), read
 * when a search starts. A shortcut's own label matches; its app's name matches below it ("maps" finds "Home" from Maps).
 */
class ShortcutIndex(hits: List<ShortcutHit>) {
    private val search = AppSearch(hits.map { Candidate(it.shortcut.label, listOfNotNull(it.app.label, it.app.androidLabel.takeIf { a -> a != it.app.label }), it) })

    // a shortcut is for a word or more, as settings are: a letter or two would only push noise under the apps
    fun find(query: String): List<Found<ShortcutHit>> =
        if (query.trim().length < 3) emptyList() else search.search(query, limit = LIMIT).map { Found(it.value, it.ranges) }

    companion object {
        const val LIMIT = 4
        val EMPTY = ShortcutIndex(emptyList())
    }
}
