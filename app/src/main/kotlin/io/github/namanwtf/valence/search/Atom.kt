package io.github.namanwtf.valence.search

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.namanwtf.cosmos.TrustConfig
import io.github.namanwtf.cosmos.TrustPolicy
import io.github.namanwtf.valence.BuildConfig
import io.github.namanwtf.valence.link.signers

/**
 * Hand-offs to Atom, the Cosmos assistant, by plain intents Atom already accepts: shared text prefills its composer, and
 * the assist action opens it. Nothing goes to Atom unless the user taps; Valence keeps no copy.
 *
 * What the user typed goes only to the real Atom: an app is taken for Atom when its package is Atom's and its signers are
 * all pinned at build time (ATOM_CERT_SHA256), checked when Atom is looked for and again on the tap.
 */
object Atom {
    private const val RELEASE = "io.github.namanwtf.atom"

    /** Atom's release package; only a debug build of Valence also looks for Atom's debug build (and can see it). */
    private val packages = if (BuildConfig.DEBUG) listOf(RELEASE, "$RELEASE.debug") else listOf(RELEASE)

    private val policy: TrustPolicy? = TrustConfig.parse(BuildConfig.ATOM_TRUST, forRelease = !BuildConfig.DEBUG)

    /**
     * Whether [pkg] may be handed the user's words. A pinned package must present at least one signer, and every one of them
     * must be pinned. One that is not pinned is trusted by name in a debug build only (a developer's own Atom); a release or
     * qa build trusts no Atom it cannot check, so without the fingerprint it offers no hand-off at all.
     */
    internal fun allows(policy: TrustPolicy?, pkg: String, debug: Boolean, certificates: () -> List<String>): Boolean =
        if (policy != null && pkg in policy.packages) policy.isTrusted(pkg, certificates()) else debug

    private fun trusted(context: Context, pkg: String): Boolean =
        allows(policy, pkg, BuildConfig.DEBUG) { signers(context.packageManager, pkg) }

    /** Atom's package when it is installed, enabled and trusted (the release build first), else null. */
    fun installed(context: Context): String? = packages.firstOrNull { pkg ->
        @Suppress("DEPRECATION") // the flags overload needs API 33
        val enabled = runCatching { context.packageManager.getApplicationInfo(pkg, 0).enabled }.getOrDefault(false)
        enabled && trusted(context, pkg).also { ok ->
            if (!ok) Log.w(TAG, "an app with Atom's name is installed but is not signed as Atom: not offered")
        }
    }

    /** Opens Atom with [text] in its composer, not sent: the user reads it and sends it there. */
    fun ask(context: Context, pkg: String, text: String) = start(
        context,
        pkg,
        Intent(Intent.ACTION_SEND).setPackage(pkg).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
    )

    /** Opens Atom as the assistant. */
    fun open(context: Context, pkg: String) = start(context, pkg, Intent(Intent.ACTION_ASSIST).setPackage(pkg))

    private fun start(context: Context, pkg: String, intent: Intent): Boolean {
        // checked again on the tap: the app may have been replaced since Atom was looked for
        if (!trusted(context, pkg)) {
            Log.w(TAG, "the app with Atom's name is no longer signed as Atom: nothing handed off")
            return false
        }
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            Log.i(TAG, "Atom did not take the hand-off")
            false
        } catch (e: SecurityException) {
            Log.i(TAG, "Atom did not take the hand-off")
            false
        }
    }

    private const val TAG = "Valence"
}
