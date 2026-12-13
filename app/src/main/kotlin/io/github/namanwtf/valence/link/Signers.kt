package io.github.namanwtf.valence.link

import android.content.pm.PackageManager
import java.security.MessageDigest

/**
 * SHA-256 of [pkg]'s current signers, as lowercase hex, or empty if the package is not there. Its current signers, not its
 * signing history: a key rotated away must not count (see cosmos `TrustPolicy.isTrusted`).
 */
internal fun signers(pm: PackageManager, pkg: String): List<String> = try {
    val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
    info?.apkContentsSigners.orEmpty().map { sig ->
        MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
    }
} catch (e: PackageManager.NameNotFoundException) {
    emptyList()
}
