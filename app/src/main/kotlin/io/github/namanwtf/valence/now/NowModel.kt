package io.github.namanwtf.valence.now

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction
import io.github.namanwtf.cosmos.CardRules
import io.github.namanwtf.cosmos.FeedRules
import io.github.namanwtf.cosmos.Item
import java.time.ZoneId
import java.util.Calendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Memories found by a search, and the provider's package to open them in (null for samples). */
data class MemoryHits(val items: List<Item>, val provider: String?) {
    companion object {
        val NONE = MemoryHits(emptyList(), null)
    }
}

/** What the Now page shows. */
data class NowUi(
    val loading: Boolean = false,
    val result: NowResult? = null,
    /** At most five cards, after dismissals, snoozes and expiry. */
    val cards: List<Card> = emptyList(),
    /** Sensitive cards the user tapped to read, until the page is left. */
    val revealed: Set<String> = emptySet(),
    /** A short line after an action ("Confirm it in Engram"), shown once. */
    val note: String? = null,
    /** The Discover feed: the memories read so far, laid out in sections (see [FeedRules.sections]). */
    val sections: List<FeedRules.Section> = emptyList(),
    /** Another page may be read when the end of the feed comes into view. */
    val feedMore: Boolean = false,
    val feedLoading: Boolean = false,
    /** The last page could not be read: the end of the feed offers to try again. */
    val feedFailed: Boolean = false,
    /** Counts the pages read, so the end of the feed asks for the next one even when a page added nothing to show. */
    val feedPages: Int = 0,
    /**
     * Changes each time the page comes back on screen, and when the screen goes off: pictures are asked for again (from
     * memory when they are still there), and the next drawing after the screen comes back drops the ones read before.
     */
    val round: Int = 0,
    /** The provider's package, opened when a memory is tapped; null for samples. */
    val provider: String? = null,
)

/**
 * The Now page's state. Cards are asked for when the page is shown ([refresh]) and kept for a minute, then the feed's first
 * page; more pages and pictures are read only while the page is on screen. One request goes to the provider at a time.
 */
class NowModel(
    private val scope: CoroutineScope,
    /** The source to ask, found off the main thread each time (a package-manager query; null when there is none). */
    private val source: suspend () -> NowSource?,
    private val memory: NowMemory,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _ui = MutableStateFlow(NowUi())
    val ui: StateFlow<NowUi> = _ui
    private var lastLoad = 0L
    private var job: Job? = null
    private var feedJob: Job? = null
    private var feedItems: List<Item> = emptyList()
    private var feedCursor: String? = null
    private var feedPages = 0
    private var feedRead = 0 // pages read since the feed's first: a provider sending empty pages forever is asked [MAX_PAGES] times

    /** Changes with each refresh and stop: a page asked for before it is not applied after it. */
    private var feedEpoch = 0

    /** Changes with each stop only: a picture read before the screen went off is not kept (a refresh keeps pictures). */
    private var stops = 0

    /** The source the last refresh found, for the pages and pictures after it (null until then). It binds only while [active]. */
    private var lastSource: NowSource? = null

    /** Loads given up on by [stop]: their provider calls may still be running, so the next refresh waits for them. */
    private var draining: List<Job> = emptyList()

    /** Whether the page is on screen: from [refresh] until [onHidden] or [stop]. */
    private val shown = MutableStateFlow(false)

    // pictures of memories, decoded, in memory only (the provider sends them decrypted: they never go to disk)
    private val pictures = object : LruCache<String, ImageBitmap>(pictureCacheBytes()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val reading = Semaphore(2) // the provider sends at most four files at once (and a read given up on closes at once)

    /**
     * Called when the page becomes visible. Asks the source again if the last cards are older than a minute; an answer that
     * was not cards (locked, not allowed, unreachable) is never kept, so the page asks again each time it is shown.
     */
    fun refresh(force: Boolean = false) {
        active = true
        // back from another page or a stopped screen: a new round (not on a pull while shown, which would only churn reads)
        if (!shown.value) _ui.update { it.copy(round = it.round + 1) }
        shown.value = true
        val now = clock()
        if (!force && now - lastLoad < FRESH_FOR && _ui.value.result is NowResult.Cards) {
            applyRules()
            applyFeed() // the sections again, in case the day changed
            return
        }
        if (job?.isActive == true) return
        // a page still being read is given up on, and waited for: the provider answers one list per caller at a time
        val earlier = draining + listOfNotNull(feedJob)
        draining = emptyList()
        feedJob = null
        val epoch = ++feedEpoch
        _ui.update { it.copy(loading = true) }
        job = scope.launch {
            earlier.forEach { it.cancelAndJoin() }
            val src = source()
            lastSource = src
            val result = if (src == null) NowResult.NoProvider
            else try {
                src.cards()
            } catch (e: CancellationException) {
                throw e // stopped: keep what was there
            } catch (e: Exception) {
                NowResult.Failed(e::class.java.simpleName)
            }
            _ui.update { it.copy(loading = false, result = result, provider = src?.packageName) }
            applyRules()
            // the feed comes after the cards, one request at a time
            if (src != null && result is NowResult.Cards) loadFeed(src, first = true, epoch) else clearFeed()
            lastLoad = clock() // only once the first page is in: a load cut short is not kept for a minute
        }
    }

    /** The end of the feed came into view: the next page is read, if there is one. */
    fun loadMore() {
        if (!active || !shown.value || job?.isActive == true || feedJob?.isActive == true) return
        if (!FeedRules.mayLoadMore(feedItems.size, feedCursor)) return
        if (feedRead >= MAX_PAGES) return
        val src = lastSource ?: return
        val epoch = feedEpoch
        val earlier = draining
        draining = emptyList()
        feedJob = scope.launch {
            earlier.forEach { it.cancelAndJoin() } // a load a stop gave up on may still be running in the provider
            loadFeed(src, first = false, epoch)
        }
    }

    /** "Try again" at the end of the feed: the page that failed, or the whole page if the first one did. */
    fun retryFeed() {
        if (feedCursor == null) refresh(force = true) else loadMore()
    }

    private suspend fun loadFeed(src: NowSource, first: Boolean, epoch: Int, restart: Boolean = false) {
        _ui.update { it.copy(feedLoading = true, feedFailed = false) }
        val page = try {
            src.feed(if (first) null else feedCursor)
        } catch (e: CancellationException) {
            _ui.update { it.copy(feedLoading = false) }
            throw e
        } catch (e: Exception) {
            FeedResult.Unavailable(NowResult.Failed(e::class.java.simpleName))
        }
        if (epoch != feedEpoch) return // a refresh or stop came meanwhile: its own first page replaces this one
        var failed = false
        when (page) {
            is FeedResult.Page -> {
                feedItems = if (first) page.items else feedItems + page.items
                feedCursor = page.nextCursor
                // a restart after a forgotten cursor still counts, so a provider forgetting every one is not asked forever
                feedRead = if (first && !restart) 1 else feedRead + 1
            }
            // the provider restarted and forgot the cursor: read the feed again from its newest
            FeedResult.Expired -> if (!first) return loadFeed(src, first = true, epoch, restart = true)
            // a page that could not be read leaves what is shown, and the end of the feed offers to try again
            is FeedResult.Unavailable -> {
                failed = true
                if (first) feedCursor = null
            }
        }
        feedPages += 1
        _ui.update { it.copy(feedLoading = false, feedFailed = failed, feedPages = feedPages) }
        applyFeed()
    }

    private fun clearFeed() {
        feedItems = emptyList()
        feedCursor = null
        pictures.evictAll() // locked, not allowed or gone: nothing it sent stays in memory
        _ui.update { it.copy(sections = emptyList(), feedMore = false, feedFailed = false) }
    }

    private fun applyFeed() {
        val hidden = memory.hiddenUntil().keys.filter { it.startsWith(ITEM) }.mapTo(HashSet()) { it.removePrefix(ITEM) }
        val sections = FeedRules.sections(feedItems, clock(), ZoneId.systemDefault(), hidden)
        _ui.update { it.copy(sections = sections, feedMore = FeedRules.mayLoadMore(feedItems.size, feedCursor) && feedRead < MAX_PAGES) }
    }

    /** Hides a memory from the feed, on this phone only (it stays in Engram). */
    fun hide(item: Item) {
        memory.dismiss(ITEM + item.id)
        applyFeed()
    }

    /**
     * The picture of [item], scaled to fill a [width] by [height] box, read from the provider when first asked and kept in
     * memory; null if it has none or it cannot be read now. Waits while the page is off screen (it may be composed beside
     * the home page), so nothing is read for a page nobody is looking at.
     */
    suspend fun picture(item: Item, width: Int, height: Int): ImageBitmap? {
        val att = FeedRules.picture(item) ?: return null
        pictures.get(att.uri)?.let { return it }
        shown.first { it }
        val epoch = stops
        val src = lastSource ?: return null
        return reading.withPermit {
            pictures.get(att.uri) ?: run {
                // left or stopped while waiting for a turn: the next round asks again
                if (!shown.value || epoch != stops) return@run null
                val bytes = try {
                    src.picture(att.uri, FeedRules.MAX_IMAGE_BYTES)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                } ?: return@run null
                if (epoch != stops) return@run null // the screen went off meanwhile: not kept
                withContext(Dispatchers.Default) { decodeScaled(bytes, width, height) }?.takeIf { epoch == stops }?.also { pictures.put(att.uri, it) }
            }
        }
    }

    /** The picture of [item] if it is in memory now. */
    fun cachedPicture(item: Item): ImageBitmap? = FeedRules.picture(item)?.let { pictures.get(it.uri) }

    /** The page was left: sensitive cards are hidden again, and no more pages or pictures are read until it is back. */
    fun onHidden() {
        shown.value = false
        _ui.update { it.copy(revealed = emptySet(), note = null) }
    }

    /**
     * Whether the source may be reached: from [start] or [refresh] (a started home screen) until [stop]. The provider is
     * bound only while this is true, and only when something asks it.
     */
    @Volatile
    var active = false
        private set

    /** The home screen started: the provider may be asked (by the drawer's search too), until [stop]. */
    fun start() {
        active = true
        searchRefused = false // Engram may have been told to allow Valence meanwhile: search asks once more
    }

    /** Engram refused a search (not allowed, or waiting for the user to allow it): not asked again until the next start. */
    @Volatile private var searchRefused = false

    /**
     * Memories matching [query], at most [limit], and the provider to open them in; none when there is no provider or it
     * cannot be asked now (the home screen is stopped, Engram is locked or does not allow it). Sensitive memories and the
     * ones hidden from Now are left out, as in the feed.
     */
    suspend fun search(query: String, limit: Int): MemoryHits {
        if (!active || query.isBlank()) return MemoryHits.NONE
        // Engram said no, or waits for the user to allow it: it is not woken for every search until the next start
        if (searchRefused) return MemoryHits.NONE
        val src = source() ?: return MemoryHits.NONE
        val r = try {
            src.search(query, limit * 3) // room for the ones left out below
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return MemoryHits.NONE
        }
        val refusal = (r as? FeedResult.Unavailable)?.reason
        if (refusal is NowResult.NotAllowed || refusal is NowResult.NeedsApproval) searchRefused = true
        val hidden = memory.hiddenUntil().keys
        val items = (r as? FeedResult.Page)?.items.orEmpty()
            .filter { it.sensitivity != io.github.namanwtf.cosmos.Sensitivity.SENSITIVE && ITEM + it.id !in hidden }
            .distinctBy { it.id }
            .take(limit)
        return MemoryHits(items, src.packageName)
    }

    /** The home screen stopped: a load still under way is cancelled, and nothing binds until it starts again. */
    fun stop() {
        active = false
        shown.value = false
        feedEpoch += 1
        stops += 1
        draining = draining.filter { it.isActive } + listOfNotNull(job, feedJob)
        draining.forEach { it.cancel() }
        job = null
        feedJob = null
        pictures.evictAll() // the screen is off: no picture Engram sent stays in memory (the cards let go of theirs too)
        _ui.update { it.copy(loading = false, feedLoading = false, round = it.round + 1) }
    }

    /** A tapped memory can be opened in its provider (not for samples). */
    val canOpen: Boolean get() = ui.value.provider != null

    fun reveal(id: String) = _ui.update { it.copy(revealed = it.revealed + id) }

    fun dismiss(card: Card) {
        memory.dismiss(card.id)
        applyRules()
    }

    fun snooze(card: Card, until: Long) {
        memory.snooze(card.id, until)
        applyRules()
    }

    fun act(card: Card, action: CardAction) {
        scope.launch {
            val src = source() ?: return@launch
            when (val out = runCatching { src.act(card, action) }.getOrElse { ActOutcome.Failed(it.message ?: "failed") }) {
                ActOutcome.Done -> {
                    memory.dismiss(card.id)
                    applyRules()
                    _ui.update { it.copy(note = "Done: ${action.label.ifEmpty { "action" }}") }
                }
                ActOutcome.ConfirmInProvider -> _ui.update { it.copy(note = "Waiting for you to confirm it in Engram") }
                is ActOutcome.Failed -> _ui.update { it.copy(note = "That did not work: ${out.message}") }
            }
        }
    }

    fun clearNote() = _ui.update { it.copy(note = null) }

    private fun applyRules() {
        val result = _ui.value.result as? NowResult.Cards
        val shown = if (result == null) emptyList() else CardRules.forNowScreen(result.cards, clock(), snoozedUntil = memory.hiddenUntil())
        _ui.update { it.copy(cards = shown) }
    }

    companion object {
        const val FRESH_FOR = 60_000L

        /** The most feed pages read after one first page, whatever they hold. */
        const val MAX_PAGES = 30
        private const val ITEM = "item:"

        private fun pictureCacheBytes(): Int = (Runtime.getRuntime().maxMemory() / 16).coerceAtMost(48L * 1024 * 1024).toInt()

        /**
         * Decodes [bytes] scaled down by powers of two to just fill a [width] by [height] box (the picture is cropped to it),
         * and never to more than twice the box's pixels, so a long screenshot stays small; null if they are not a picture.
         */
        internal fun sampleFor(w: Int, h: Int, width: Int, height: Int): Int {
            var sample = 1
            while (w / (sample * 2) >= width && h / (sample * 2) >= height) sample *= 2
            while ((w / sample).toLong() * (h / sample) > 2L * width * height) sample *= 2
            return sample
        }

        private fun decodeScaled(bytes: ByteArray, width: Int, height: Int): ImageBitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = sampleFor(bounds.outWidth, bounds.outHeight, width.coerceAtLeast(1), height.coerceAtLeast(1))
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
        }

        /** Snooze choices: an hour, this evening (18:00, or three hours if it is later), tomorrow morning (09:00). */
        fun snoozeChoices(now: Long): List<Pair<String, Long>> {
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val evening = (cal.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 18); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
            val tomorrow = (cal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            }.timeInMillis
            return listOf(
                "For an hour" to now + 3_600_000L,
                (if (evening > now + 3_600_000L) "Until this evening" to evening else "For three hours" to now + 3 * 3_600_000L),
                "Until tomorrow morning" to tomorrow,
            )
        }
    }
}
