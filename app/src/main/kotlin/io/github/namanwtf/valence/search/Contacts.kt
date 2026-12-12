package io.github.namanwtf.valence.search

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

/**
 * People in the phone's contacts whose name matches a search, read only while a search is typed and only when "Contacts
 * in search" is on and READ_CONTACTS was given. Names stay on the phone: nothing is kept, logged or sent.
 */
object Contacts {
    data class Person(val id: Long, val lookupKey: String, val name: String, val photo: Uri?)

    const val MAX = 4

    fun allowed(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** At most [MAX] people matching [query], the contacts app's own best matches first; empty if not allowed. Off the main thread. */
    fun find(context: Context, query: String): List<Person> {
        if (query.isBlank() || !allowed(context)) return emptyList()
        val uri = ContactsContract.Contacts.CONTENT_FILTER_URI.buildUpon()
            .appendPath(query.trim())
            .appendQueryParameter(ContactsContract.LIMIT_PARAM_KEY, MAX.toString())
            .build()
        val columns = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
        )
        return runCatching {
            context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
                val out = ArrayList<Person>()
                while (out.size < MAX && c.moveToNext()) {
                    val name = c.getString(2) ?: continue
                    out += Person(c.getLong(0), c.getString(1).orEmpty(), name, c.getString(3)?.let(Uri::parse))
                }
                out
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    /** Opens the person in the contacts app. */
    fun intent(p: Person): Intent =
        Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(p.id, p.lookupKey)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
