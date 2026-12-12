package io.github.namanwtf.valence.now

import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.namanwtf.cosmos.CardRules
import io.github.namanwtf.cosmos.FeedRules
import io.github.namanwtf.cosmos.Item
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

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
    /** The provider's package, opened when a memory is tapped; null for samples. */
    val provider: String? = null,
)

/**
 * The Now page's state. Cards are asked for when the page is shown ([refresh]) and kept for a minute; nothing runs while the
 * page is not visible.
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

    // pictures of memories, decoded, in memory only (the provider sends them decrypted: they never go to disk)
    private val pictures = object : LruCache<String, ImageBitmap>(pictureCacheBytes()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val reading = Semaphore(2) // the provider sends at most four files at once

    /**
     * Called when the page becomes visible. Asks the source again if the last cards are older than a minute; an answer that
     * was not cards (locked, not allowed, unreachable) is never kept, so the page asks again each time it is shown.
     */
    fun refresh(force: Boolean = false) {
        active = true
        val now = clock()
        if (!force && now - lastLoad < FRESH_FOR && _ui.value.result is NowResult.Cards) {
            applyRules()
            return
        }
        if (job?.isActive == true) return
        _ui.update { it.copy(loading = true) }
        job = scope.launch {
            val src = source()
            val result = if (src == null) NowResult.NoProvider
            else try {
                src.cards()
            } catch (e: CancellationException) {
                throw e // stopped: keep what was there
            } catch (e: Exception) {
                NowResult.Failed(e::class.java.simpleName)
            }
            lastLoad = clock()
            _ui.update { it.copy(loading = false, result = result, provider = src?.packageName) }
            applyRules()
            // the feed comes after the cards, one request at a time (the provider answers one list per caller at once)
            if (src != null && result is NowResult.Cards) loadFeed(src, first = true) else clearFeed()
        }
    }

    /** The end of the feed came into view: the next page is read, if there is one. */
    fun loadMore() {
        if (!active || job?.isActive == true || feedJob?.isActive == true) return
        if (!FeedRules.mayLoadMore(feedItems.size, feedCursor)) return
        feedJob = scope.launch {
            val src = source() ?: return@launch
            loadFeed(src, first = false)
        }
    }

    private suspend fun loadFeed(src: NowSource, first: Boolean) {
        _ui.update { it.copy(feedLoading = true) }
        val page = try {
            src.feed(if (first) null else feedCursor)
        } catch (e: CancellationException) {
            _ui.update { it.copy(feedLoading = false) }
            throw e
        } catch (e: Exception) {
            FeedResult.Unavailable(NowResult.Failed(e::class.java.simpleName))
        }
        when (page) {
            is FeedResult.Page -> {
                feedItems = if (first) page.items else feedItems + page.items
                feedCursor = page.nextCursor
            }
            // a page that could not be read leaves what is shown; the next refresh tries again
            is FeedResult.Unavailable -> if (first) feedCursor = null
        }
        _ui.update { it.copy(feedLoading = false) }
        applyFeed()
    }

    private fun clearFeed() {
        feedItems = emptyList()
        feedCursor = null
        pictures.evictAll() // locked, not allowed or gone: nothing it sent stays in memory
        _ui.update { it.copy(sections = emptyList(), feedMore = false) }
    }

    private fun applyFeed() {
        val hidden = memory.hiddenUntil().keys.filter { it.startsWith(ITEM) }.mapTo(HashSet()) { it.removePrefix(ITEM) }
        val sections = FeedRules.sections(feedItems, clock(), ZoneId.systemDefault(), hidden)
        _ui.update { it.copy(sections = sections, feedMore = FeedRules.mayLoadMore(feedItems.size, feedCursor)) }
    }

    /** Hides a memory from the feed, on this phone only (it stays in Engram). */
    fun hide(item: Item) {
        memory.dismiss(ITEM + item.id)
        applyFeed()
    }

    /**
     * The picture of [item], at most [maxPx] wide, read from the provider when first asked and kept in memory; null if it
     * has none or it cannot be read now.
     */
    suspend fun picture(item: Item, maxPx: Int): ImageBitmap? {
        val att = FeedRules.picture(item) ?: return null
        pictures.get(att.uri)?.let { return it }
        if (!active) return null
        val src = source() ?: return null
        return reading.withPermit {
            pictures.get(att.uri) ?: run {
                val bytes = runCatching { src.picture(att.uri, FeedRules.MAX_IMAGE_BYTES) }.getOrNull() ?: return@run null
                withContext(Dispatchers.Default) { decodeScaled(bytes, maxPx) }?.also { pictures.put(att.uri, it) }
            }
        }
    }

    /** The page was left: sensitive cards are hidden again. */
    fun onHidden() = _ui.update { it.copy(revealed = emptySet(), note = null) }

    /**
     * Whether the page may reach its source: from [refresh] (the page shown on a started home screen) until [stop]. The
     * provider is bound only while this is true.
     */
    @Volatile
    var active = false
        private set

    /** The home screen stopped: a load still under way is cancelled, and nothing binds until the page is shown again. */
    fun stop() {
        active = false
        job?.cancel()
        job = null
        feedJob?.cancel()
        feedJob = null
        _ui.update { it.copy(loading = false, feedLoading = false) }
    }

    /** A tapped memory can be opened in its provider (not for samples). */
    val canOpen: Boolean get() = _ui.value.provider != null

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
        private const val ITEM = "item:"

        private fun pictureCacheBytes(): Int = (Runtime.getRuntime().maxMemory() / 16).coerceAtMost(48L * 1024 * 1024).toInt()

        /** Decodes [bytes] scaled down by powers of two to at most [maxPx] wide; null if they are not a picture. */
        private fun decodeScaled(bytes: ByteArray, maxPx: Int): ImageBitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxPx) sample *= 2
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
