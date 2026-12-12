package io.github.namanwtf.valence.now

import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction
import io.github.namanwtf.cosmos.CardRules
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
            _ui.update { it.copy(loading = false, result = result) }
            applyRules()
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
        _ui.update { it.copy(loading = false) }
    }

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
