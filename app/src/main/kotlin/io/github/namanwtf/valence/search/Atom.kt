package io.github.namanwtf.valence.search

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.namanwtf.valence.BuildConfig

/**
 * Hand-offs to Atom, the Cosmos assistant, by plain intents Atom already accepts: shared text prefills its composer, and
 * the assist action opens it. Nothing goes to Atom unless the user taps; Valence keeps no copy.
 */
object Atom {
    /** Atom's release package; only a debug build of Valence also looks for Atom's debug build (and can see it). */
    private val packages =
        if (BuildConfig.DEBUG) listOf("io.github.namanwtf.atom", "io.github.namanwtf.atom.debug") else listOf("io.github.namanwtf.atom")

    /** Atom's package when it is installed and enabled (the release build first), else null. */
    fun installed(context: Context): String? = packages.firstOrNull { pkg ->
        @Suppress("DEPRECATION") // the flags overload needs API 33
        runCatching { context.packageManager.getApplicationInfo(pkg, 0).enabled }.getOrDefault(false)
    }

    /** Opens Atom with [text] in its composer, not sent: the user reads it and sends it there. */
    fun ask(context: Context, pkg: String, text: String) = start(
        context,
        Intent(Intent.ACTION_SEND).setPackage(pkg).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
    )

    /** Opens Atom as the assistant. */
    fun open(context: Context, pkg: String) = start(context, Intent(Intent.ACTION_ASSIST).setPackage(pkg))

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        Log.i("Valence", "Atom did not take the hand-off")
        false
    } catch (e: SecurityException) {
        Log.i("Valence", "Atom did not take the hand-off")
        false
    }
}
