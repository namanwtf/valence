package io.github.namanwtf.valence.link

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import io.github.namanwtf.cosmos.CosmosLink
import io.github.namanwtf.cosmos.TrustConfig
import io.github.namanwtf.cosmos.TrustPolicy
import io.github.namanwtf.valence.BuildConfig

/**
 * Finds the Cosmos Link providers Valence may bind to (spec section 4.3): the services that answer the Link action, declare
 * the provider meta-data, and belong to a package whose signing certificates are all pinned in the trust config built into
 * this APK. Anything else is never bound, so a look-alike app cannot answer in Engram's place.
 */
class Providers(private val context: Context) {
    private val policy: TrustPolicy? = TrustConfig.parse(BuildConfig.COSMOS_TRUST, forRelease = !BuildConfig.DEBUG)

    /** Whether any provider is pinned at all (a build without the fingerprints trusts none). */
    val anyPinned: Boolean get() = policy?.packages?.isNotEmpty() == true

    /** What a look for a provider found. */
    sealed interface Lookup {
        /** A trusted provider: its Link service, ready to bind to. */
        data class Found(val service: ComponentName) : Lookup

        /**
         * A v1 Link service is installed but Valence does not trust it: its package is not one Valence pins, or its signing
         * certificate is not the pinned one (typically a debug or side-loaded build). Worth telling the user apart from [None].
         */
        data object Untrusted : Lookup

        /** No Cosmos Link v1 provider is installed at all. */
        data object None : Lookup
    }

    /** Looks for the first trusted provider's service, saying why when there is none. Cheap: one package-manager query, no binding. */
    fun find(): Lookup {
        val policy = policy ?: return Lookup.None
        val pm = context.packageManager
        val services = pm.queryIntentServices(Intent(CosmosLink.ACTION_LINK), PackageManager.GET_META_DATA)
        var untrusted = false
        for (r in services) {
            val s = r.serviceInfo ?: continue
            if (!s.exported) continue
            if (s.metaData?.getInt(CosmosLink.META_PROVIDER, 0) != CosmosLink.VERSION) continue
            // a genuine Cosmos Link provider; is it one we pin, by package and by certificate?
            if (s.packageName !in policy.packages || !policy.isTrusted(s.packageName, signers(pm, s.packageName))) {
                Log.w(TAG, "a provider answers the Link action but is not the pinned one (package or certificate): not bound")
                untrusted = true
                continue
            }
            return Lookup.Found(ComponentName(s.packageName, s.name))
        }
        return if (untrusted) Lookup.Untrusted else Lookup.None
    }

    private companion object {
        const val TAG = "ValenceLink"
    }
}
