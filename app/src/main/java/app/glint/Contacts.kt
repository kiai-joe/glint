package app.glint

import android.annotation.SuppressLint
import android.content.Context
import android.provider.ContactsContract

/**
 * The user's starred contacts, as matching keys: lowercased display names and digits-only
 * phone numbers ("+254 712 345 678" → "254712345678"). Cached briefly so a burst of
 * notifications costs one query, not one per message.
 */
@SuppressLint("MissingPermission") // EditActivity asks for READ_CONTACTS before the filter turns on
object Contacts {
    private var cacheAt = 0L
    private var cache = emptySet<String>()

    /** True when Glint may read contacts. */
    fun allowed(c: Context): Boolean =
        c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED

    /**
     * Keys of starred contacts, or null when Glint can't read contacts (permission refused or
     * revoked). Callers treat null as "this filter can't work right now", never as "nobody".
     */
    @Synchronized
    fun starred(c: Context): Set<String>? {
        if (!allowed(c)) return null
        val now = System.currentTimeMillis()
        if (cacheAt != 0L && now - cacheAt < 60_000) return cache
        val keys = runCatching { read(c) }.getOrNull() ?: return null
        cache = keys; cacheAt = now
        return keys
    }

    /** Forget the cache (after a permission grant, so the next lookup sees the real list). */
    @Synchronized
    fun refresh() { cacheAt = 0 }

    private fun read(c: Context): Set<String> {
        val out = HashSet<String>()
        val cr = c.contentResolver
        cr.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME),
            "${ContactsContract.Contacts.STARRED} = 1", null, null
        )?.use { cur ->
            while (cur.moveToNext()) {
                cur.getString(1)?.takeIf { it.isNotBlank() }?.let { out.add(it.trim().lowercase()) }
            }
        }
        // every starred contact's numbers in one query, not one query per contact
        cr.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.STARRED} = 1", null, null
        )?.use { pc ->
            while (pc.moveToNext()) {
                pc.getString(0)?.let { n ->
                    val digits = n.filter { it.isDigit() }
                    if (digits.length >= 5) out.add(digits)
                }
            }
        }
        return out
    }
}
