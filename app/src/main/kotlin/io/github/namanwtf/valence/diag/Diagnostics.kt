package io.github.namanwtf.valence.diag

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.github.namanwtf.cosmos.CosmosLink
import io.github.namanwtf.cosmos.TrustConfig
import io.github.namanwtf.valence.BuildConfig
import io.github.namanwtf.valence.link.Providers
import io.github.namanwtf.valence.link.signers

/**
 * A plain-text snapshot of what the system itself tells Valence about the home role and the Cosmos providers, so a problem on an
 * unusual skin can be diagnosed without adb: the person opens it in settings, copies it, and shares it. It reads only what any
 * app may read about itself and about apps it can already see; it sends nothing anywhere (Valence has no internet permission).
 */
object Diagnostics {

    fun report(context: Context): String {
        val pm = context.packageManager
        val sb = StringBuilder()

        sb.appendLine("Valence diagnostics")
        sb.appendLine("version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), build ${BuildConfig.BUILD_TYPE}")
        sb.appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
        sb.appendLine("android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.DISPLAY}")
        sb.appendLine()

        sb.appendLine("-- Home launcher --")
        val roles = context.getSystemService(RoleManager::class.java)
        sb.appendLine("ROLE_HOME available: ${roles?.isRoleAvailable(RoleManager.ROLE_HOME)}")
        sb.appendLine("ROLE_HOME held by Valence: ${roles?.isRoleHeld(RoleManager.ROLE_HOME)}")

        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val current = runCatching { pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull()
        sb.appendLine("current default home: ${current?.activityInfo?.packageName ?: "none"}")

        val candidates = runCatching { pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull().orEmpty()
        sb.appendLine("home candidates the system lists (${candidates.size}):")
        for (c in candidates) sb.appendLine("  - ${c.activityInfo.packageName}/${c.activityInfo.name}")
        sb.appendLine("Valence listed as a home candidate: ${candidates.any { it.activityInfo.packageName == context.packageName }}")

        val home = ComponentName(context, "io.github.namanwtf.valence.HomeActivity")
        // 0 = default (manifest), 1 = explicitly enabled, 2 = explicitly disabled
        val enabled = runCatching { pm.getComponentEnabledSetting(home) }.getOrNull()
        sb.appendLine("Valence HomeActivity enabled-setting: $enabled (0=manifest default, 2=disabled)")
        sb.appendLine()

        sb.appendLine("-- Cosmos / Engram --")
        val pins = runCatching { TrustConfig.parse(BuildConfig.COSMOS_TRUST, forRelease = !BuildConfig.DEBUG)?.packages }.getOrNull()
        sb.appendLine("trusted provider packages pinned in this build: ${pins ?: "none"}")
        sb.appendLine("provider lookup result: ${runCatching { Providers(context).find() }.getOrNull()}")

        val linkServices = runCatching { pm.queryIntentServices(Intent(CosmosLink.ACTION_LINK), PackageManager.GET_META_DATA) }.getOrNull().orEmpty()
        sb.appendLine("apps answering the Cosmos Link action (${linkServices.size}):")
        for (r in linkServices) {
            val s = r.serviceInfo ?: continue
            val ver = s.metaData?.getInt(CosmosLink.META_PROVIDER, -1)
            sb.appendLine("  - ${s.packageName}/${s.name} exported=${s.exported} providerMeta=$ver (expected ${CosmosLink.VERSION}) certs=${signers(pm, s.packageName)}")
        }
        for (pkg in listOf("io.github.namanwtf.engram", "io.github.namanwtf.engram.debug")) {
            val installed = runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
            sb.append("$pkg installed: $installed")
            if (installed) sb.append(" certs=${signers(pm, pkg)}")
            sb.appendLine()
        }

        return sb.toString().trimEnd()
    }
}
