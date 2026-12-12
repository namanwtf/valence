package io.github.namanwtf.cosmos

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.intOrNull

/**
 * The caller's check of a provider before it binds (spec §4.3): the package that answers the Cosmos Link intent, and the
 * SHA-256 of each of its signing certificates, must be on a pinned list. [pinned] maps a package name to its allowed
 * fingerprints, in any form [normalize] accepts; malformed fingerprints are dropped.
 */
class TrustPolicy(pinned: Map<String, Set<String>>) {
    private val pinned: Map<String, Set<String>> =
        pinned.mapValues { (_, fingerprints) -> fingerprints.mapNotNull(::normalize).toSet() }.filterValues { it.isNotEmpty() }

    /** The pinned packages, for the `<queries>`-filtered discovery to look for. */
    val packages: Set<String> get() = pinned.keys

    /**
     * True only if [packageName] is pinned, at least one certificate is presented, and every one of [certSha256s] is pinned
     * for that package. Requiring all of them means an app with an extra, unknown signer is not trusted.
     *
     * Pass the SHA-256 of the package's current signers, `SigningInfo.apkContentsSigners`, not its signing history
     * (`signingCertificateHistory`): a rotated-away key in the history must not make the package trusted.
     */
    fun isTrusted(packageName: String, certSha256s: Collection<String>): Boolean {
        val allowed = pinned[packageName] ?: return false
        return certSha256s.isNotEmpty() && certSha256s.all { cert -> normalize(cert)?.let { it in allowed } == true }
    }

    companion object {
        private val HEX64 = Regex("[0-9a-f]{64}")
        private val SEPARATORS = Regex("[:\\s]")

        /**
         * A SHA-256 fingerprint as 64 lowercase hex digits, from the forms tools print it in (`AA:BB:..`, spaced, either
         * case), or null if it is not one.
         */
        fun normalize(fingerprint: String): String? =
            fingerprint.replace(SEPARATORS, "").lowercase().takeIf { HEX64.matches(it) }
    }
}

/** The pinned-provider config file the app ships (the same shape as Engram's `config/cosmos-trust.json`). */
object TrustConfig {
    /**
     * Reads `{"v":1,"providers":[{"package":"...","sha256":["..."],"debugOnly":false}]}` into a [TrustPolicy].
     * With [forRelease], an entry is kept only if `debugOnly` is missing or exactly `false`; any other value drops it, so a
     * typo cannot let a debug certificate into a release build. Entries of one package are merged;
     * malformed fingerprints and entries without a package are ignored, as are unknown fields. Returns null if the text is
     * not such a config at all (not JSON, no `"v":1`, no `providers` array): the caller must then trust no provider.
     */
    fun parse(text: String, forRelease: Boolean): TrustPolicy? {
        val root = runCatching { CosmosJson.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        if ((root["v"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull != CosmosLink.VERSION) return null
        val providers = root["providers"] as? JsonArray ?: return null
        val pinned = mutableMapOf<String, MutableSet<String>>()
        for (entry in providers) {
            if (entry !is JsonObject) continue
            val pkg = (entry["package"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            if (pkg.isNullOrEmpty()) continue
            if (forRelease && !isReleaseEntry(entry["debugOnly"])) continue
            val fingerprints = (entry["sha256"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.let(TrustPolicy::normalize) }
            pinned.getOrPut(pkg) { mutableSetOf() } += fingerprints
        }
        return TrustPolicy(pinned)
    }

    /** Fails closed: only a missing `debugOnly` or the JSON literal `false` is a release entry; `1`, `"no"`, `{}` are not. */
    private fun isReleaseEntry(debugOnly: JsonElement?): Boolean =
        debugOnly == null || (debugOnly is JsonPrimitive && !debugOnly.isString && debugOnly.content == "false")
}
