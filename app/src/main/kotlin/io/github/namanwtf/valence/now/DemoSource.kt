package io.github.namanwtf.valence.now

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import io.github.namanwtf.cosmos.Attachment
import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction
import io.github.namanwtf.cosmos.CardKind
import io.github.namanwtf.cosmos.Item
import io.github.namanwtf.cosmos.ItemKind
import io.github.namanwtf.cosmos.Sensitivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Made-up cards for trying the Now page without Engram (test builds only, behind a setting). Nothing here is real. */
class DemoSource(private val clock: () -> Long = System::currentTimeMillis) : NowSource {
    override val packageName: String? = null

    override suspend fun cards(): NowResult {
        val now = clock()
        val hour = 3_600_000L
        return NowResult.Cards(
            listOf(
                Card(
                    id = "demo-reply", kind = CardKind.REPLY_OWED, title = "Reply to Priya", subtitle = "“Are we still on for Saturday?”",
                    reason = "She asked a question two days ago and you have not answered", sourceRef = "demo:1", priority = 80,
                    sensitivity = Sensitivity.PERSONAL, actions = listOf(CardAction("draft", "Draft a reply", needsConfirm = true)),
                ),
                Card(
                    id = "demo-follow", kind = CardKind.FOLLOW_UP, title = "Send the slides to Arun", subtitle = "You said you would after Tuesday's call",
                    reason = "A promise in your notes, due today", sourceRef = "demo:2", priority = 70, sensitivity = Sensitivity.GENERAL,
                    expiresAt = now + 12 * hour, actions = listOf(CardAction("done", "Mark done")),
                ),
                Card(
                    id = "demo-travel", kind = CardKind.TRAVEL, title = "Flight to Bengaluru, 18:40", subtitle = "Terminal 2 · leave by 16:30",
                    reason = "A booking email you saved, departing in 7 hours", sourceRef = "demo:3", priority = 90,
                    sensitivity = Sensitivity.GENERAL, expiresAt = now + 7 * hour,
                ),
                Card(
                    id = "demo-sensitive", kind = CardKind.OTHER, title = "Results from the clinic", subtitle = "Ready to collect",
                    reason = "A message you marked sensitive", sourceRef = "demo:4", priority = 60, sensitivity = Sensitivity.SENSITIVE,
                ),
            ),
        )
    }

    override suspend fun act(card: Card, action: CardAction): ActOutcome =
        if (action.needsConfirm) ActOutcome.ConfirmInProvider else ActOutcome.Done

    /** Two pages of made-up memories, so paging and the feed's end can be tried. */
    override suspend fun feed(cursor: String?): FeedResult {
        val now = clock()
        val hour = 3_600_000L
        val day = 24 * hour
        fun pic(n: Int) = listOf(Attachment("demo://picture/$n", "image/png", 40_000))
        val first = listOf(
            Item("demo-m1", ItemKind.WEB, "share", now - 2 * hour, "How to keep sourdough starter alive", "Saved from https://www.example.com/bread — feed it twice a day, keep it at 24 °C.", sensitivity = Sensitivity.GENERAL),
            Item("demo-m2", ItemKind.SCREENSHOT, "screenshot", now - 5 * hour, "Boarding pass", "Seat 14C · Gate 22", sensitivity = Sensitivity.GENERAL, attachments = pic(1)),
            Item("demo-m3", ItemKind.EVENT, "calendar", now - 3 * day, "Dinner with Meera", "Thali House, 20:00", people = listOf("Meera"), dueAt = now + day + 2 * hour, sensitivity = Sensitivity.GENERAL),
            Item("demo-m4", ItemKind.NOTE, "note", now - day - hour, "Gift ideas", "A film camera for Dad; the blue scarf for Asha.", people = listOf("Asha"), sensitivity = Sensitivity.PERSONAL),
            Item("demo-m5", ItemKind.PHOTO, "share", now - day - 4 * hour, "Whiteboard after the planning call", "", sensitivity = Sensitivity.GENERAL, attachments = pic(2)),
        )
        val second = listOf(
            Item("demo-m6", ItemKind.VOICE, "voice", now - 4 * day, "Voice note", "Remember to renew the passport before March.", dueAt = now + 9 * day, sensitivity = Sensitivity.PERSONAL),
            Item("demo-m7", ItemKind.WEB, "share", now - 6 * day, "Monsoon trekking routes near Pune", "https://trails.example.org/sahyadri", sensitivity = Sensitivity.GENERAL),
            Item("demo-m8", ItemKind.MESSAGE, "notification", now - 12 * day, "Arun", "The slides are in the shared folder.", people = listOf("Arun"), sensitivity = Sensitivity.PERSONAL),
        )
        return if (cursor == null) FeedResult.Page(first, "demo-2") else FeedResult.Page(second, null)
    }

    /** The made-up memories whose title or text has every word of [query]. */
    override suspend fun search(query: String, limit: Int): FeedResult {
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        val all = (feed(null) as FeedResult.Page).items + (feed("demo-2") as FeedResult.Page).items
        return FeedResult.Page(all.filter { i -> words.all { w -> (i.title + " " + i.text).lowercase().contains(w) } }.take(limit), null)
    }

    /** A made-up picture: a soft gradient, different for each sample. */
    override suspend fun picture(uri: String, maxBytes: Long): ByteArray? = withContext(Dispatchers.Default) {
        val n = uri.substringAfterLast('/').toIntOrNull() ?: 0
        val bitmap = createBitmap(640, 360)
        val colors = if (n % 2 == 0) intArrayOf(0xFF6750A4.toInt(), 0xFF7D5260.toInt()) else intArrayOf(0xFF006A6A.toInt(), 0xFF4A6363.toInt())
        Canvas(bitmap).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 640f, 360f, colors[0], colors[1], Shader.TileMode.CLAMP) })
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }
}
