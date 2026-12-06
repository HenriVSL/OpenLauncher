package org.openlauncher.search

import android.Manifest
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.ContactsContract
import org.openlauncher.data.WebSuggestions
import org.openlauncher.search.logic.WebSuggestionParser
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Local contacts lookup through ContactsContract. Blocking: call from a background dispatcher. */
object ContactsSource {

    data class Contact(
        val id: Long,
        val lookupKey: String,
        val name: String,
        val photoUri: String?,
        val number: String?,
    ) {
        fun lookupUri(): Uri = ContactsContract.Contacts.getLookupUri(id, lookupKey)
    }

    fun hasPermission(context: Context) =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun query(context: Context, query: String, limit: Int = 3): List<Contact> {
        if (query.isBlank() || !hasPermission(context)) return emptyList()
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(query.trim()))
        val projection = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
            ContactsContract.Contacts.HAS_PHONE_NUMBER,
        )
        val out = ArrayList<Contact>()
        try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val id = c.getLong(0)
                    val name = c.getString(2) ?: continue
                    val number = if (c.getInt(4) > 0) primaryNumber(context, id) else null
                    out += Contact(id, c.getString(1).orEmpty(), name, c.getString(3), number)
                }
            }
        } catch (e: SecurityException) {
            return emptyList()
        } catch (e: IllegalArgumentException) {
            return emptyList()
        }
        return out
    }

    private fun primaryNumber(context: Context, contactId: Long): String? {
        return context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID}=?",
            arrayOf(contactId.toString()),
            "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC, ${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC",
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }
}

/**
 * App shortcuts (manifest, dynamic and pinned) of every profile. Only the default launcher may
 * read them; otherwise the list is empty.
 */
object ShortcutSource {

    fun usageKey(info: ShortcutInfo) = org.openlauncher.drawer.DrawerLogic.shortcutUsageKey(info.`package`, info.id)

    fun loadAll(context: Context): List<ShortcutInfo> {
        val la = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        return try {
            if (!la.hasShortcutHostPermission()) return emptyList()
            val q = LauncherApps.ShortcutQuery().setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
            )
            val seen = HashSet<String>()
            la.profiles.flatMap { user -> la.getShortcuts(q, user).orEmpty() }
                .filter { it.isEnabled && seen.add("${it.userHandle.hashCode()}|${it.`package`}/${it.id}") }
        } catch (e: SecurityException) {
            emptyList()
        } catch (e: IllegalStateException) {
            emptyList()
        }
    }

    fun icon(context: Context, info: ShortcutInfo): Drawable? = try {
        context.getSystemService(LauncherApps::class.java)
            ?.getShortcutIconDrawable(info, context.resources.displayMetrics.densityDpi)
    } catch (e: Exception) {
        null
    }

    fun label(info: ShortcutInfo): String =
        (info.shortLabel ?: info.longLabel)?.toString()?.trim().orEmpty()

    fun start(context: Context, info: ShortcutInfo, bounds: android.graphics.Rect?): Boolean = try {
        context.getSystemService(LauncherApps::class.java).startShortcut(info, bounds, null)
        true
    } catch (e: Exception) {
        false
    }
}

/** Fetches web query completions. Blocking with short timeouts; any failure yields no rows. */
object WebSuggestionsClient {
    private const val TIMEOUT_MS = 2500

    fun fetch(service: WebSuggestions, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty() || service == WebSuggestions.NONE) return emptyList()
        val enc = URLEncoder.encode(q, "UTF-8")
        val lang = Locale.getDefault().language
        val url = when (service) {
            WebSuggestions.GOOGLE -> "${WebSuggestionParser.GOOGLE_URL}$enc&hl=$lang&ie=utf-8&oe=utf-8"
            WebSuggestions.DUCKDUCKGO -> "${WebSuggestionParser.DUCKDUCKGO_URL}$enc&kl=wt-wt"
            WebSuggestions.NONE -> return emptyList()
        }
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != 200) return emptyList()
            val charset = conn.contentType?.substringAfter("charset=", "")?.substringBefore(';')?.trim()
                ?.takeIf { it.isNotEmpty() } ?: "UTF-8"
            val body = conn.inputStream.use { it.readBytes() }.toString(charset(charset))
            when (service) {
                WebSuggestions.GOOGLE -> WebSuggestionParser.parseGoogle(body)
                WebSuggestions.DUCKDUCKGO -> WebSuggestionParser.parseDuckDuckGo(body)
                WebSuggestions.NONE -> emptyList()
            }
        } catch (e: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }
}
