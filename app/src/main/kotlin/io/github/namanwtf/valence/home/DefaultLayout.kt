package io.github.namanwtf.valence.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import io.github.namanwtf.valence.core.AppKey
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.HomeEdits
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.data.AppCatalog

/**
 * The first layout: a calm, nearly empty home with the phone's own default apps in the dock (phone, messages, browser,
 * camera; on the inner screen also gallery and email). Nothing else is added: the drawer is one swipe away.
 */
object DefaultLayout {
    private fun defaults(context: Context): List<Intent> = listOf(
        Intent(Intent.ACTION_DIAL),
        Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
        Intent(Intent.ACTION_VIEW, Uri.parse("https://")).addCategory(Intent.CATEGORY_BROWSABLE),
        Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
        Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL),
    )

    fun build(context: Context, catalog: AppCatalog, edits: HomeEdits): HomeDoc {
        val pm = context.packageManager
        val own = android.os.Process.myUserHandle()
        val serial = catalog.serialOf(own)
        val apps = defaults(context).mapNotNull { intent ->
            val pkg = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            // "android" is the system's chooser: there is no default app for this
            if (pkg == null || pkg == "android") return@mapNotNull null
            catalog.mainActivityOf(pkg, own)?.let { AppKey(it.componentName.flattenToShortString(), serial) }
        }.distinct()
        var doc = HomeDoc()
        for (screen in ScreenClass.entries) {
            val slots = doc.screen(screen).dockSlots
            apps.take(slots).forEachIndexed { slot, key ->
                doc = edits.addApp(doc, screen, key)
                val id = doc.screen(screen).placed.last().itemId
                doc = edits.toDock(doc, screen, id, slot) ?: doc
            }
        }
        return doc
    }
}
