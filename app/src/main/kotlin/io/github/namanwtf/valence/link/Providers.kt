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
import java.security.MessageDigest

/**
 * Finds the Cosmos Link providers Valence may bind to (spec section 4.3): the services that answer the Link action, declare
 * the provider meta-data, and belong to a package whose signing certificates are all pinned in the trust config built into
 * this APK. Anything else is never bound, so a look-alike app cannot answer in Engram's place.
 */
class Providers(private val context: Context) {
    private val policy: TrustPolicy? = TrustConfig.parse(BuildConfig.COSMOS_TRUST, forRelease = !BuildConfig.DEBUG)

    /** Whether any provider is pinned at all (a build without the fingerprints trusts none). */
    val anyPinned: Boolean get() = policy?.packages?.isNotEmpty() == true

    /** The first trusted provider's service, or null. Cheap: one package-manager query, no binding. */
    fun find(): ComponentName? {
        val policy = policy ?: return null
        val pm = context.packageManager
        val services = pm.queryIntentServices(Intent(CosmosLink.ACTION_LINK), PackageManager.GET_META_DATA)
        for (r in services) {
            val s = r.serviceInfo ?: continue
            if (!s.exported || s.packageName !in policy.packages) continue
            if (s.metaData?.getInt(CosmosLink.META_PROVIDER, 0) != CosmosLink.VERSION) continue
            if (!policy.isTrusted(s.packageName, certificates(pm, s.packageName))) {
                Log.w(TAG, "${s.packageName} answers the Link action but its certificate is not the pinned one: not bound")
                continue
            }
            return ComponentName(s.packageName, s.name)
        }
        return null
    }

    /** SHA-256 of the package's current signers (not its signing history: a key rotated away must not count). */
    private fun certificates(pm: PackageManager, pkg: String): List<String> = try {
        val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo ?: return emptyList()
        info.apkContentsSigners.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    } catch (e: PackageManager.NameNotFoundException) {
        emptyList()
    }

    private companion object {
        const val TAG = "ValenceLink"
    }
}
