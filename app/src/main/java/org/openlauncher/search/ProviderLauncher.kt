package org.openlauncher.search

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.View
import org.openlauncher.search.logic.SearchProvider
import org.openlauncher.util.AppActions
import java.util.Locale

/** Hands a query to a "Search with" provider: its app when installed, else the web URL. */
object ProviderLauncher {

    private fun lang() = Locale.getDefault().language.ifEmpty { "en" }

    fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getApplicationInfo(pkg, 0).enabled
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** The provider's own app intent, or null when the app is missing or can't take the query. */
    fun appIntent(context: Context, p: SearchProvider, query: String): Intent? {
        val pkg = p.appPackage ?: return null
        if (!isInstalled(context, pkg)) return null
        val intent = when (p.appIntent) {
            SearchProvider.AppIntent.NONE -> return null
            SearchProvider.AppIntent.VIEW_WEB_URL -> Intent(Intent.ACTION_VIEW, Uri.parse(p.webUrlFor(query, lang())))
            SearchProvider.AppIntent.VIEW_APP_URL -> Intent(Intent.ACTION_VIEW, Uri.parse(p.appUrlFor(query, lang()) ?: return null))
            SearchProvider.AppIntent.WEB_SEARCH -> Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
            SearchProvider.AppIntent.SEARCH -> Intent(Intent.ACTION_SEARCH).putExtra(SearchManager.QUERY, query)
        }.setPackage(pkg)
        return if (intent.resolveActivity(context.packageManager) != null) intent else null
    }

    fun webIntent(p: SearchProvider, query: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(p.webUrlFor(query, lang()))).addCategory(Intent.CATEGORY_BROWSABLE)

    fun search(context: Context, p: SearchProvider, query: String, source: View? = null): Boolean {
        val q = query.trim()
        appIntent(context, p, q)?.let { if (AppActions.startIntent(context, it, source)) return true }
        return AppActions.startIntent(context, webIntent(p, q), source)
    }

    /** The provider app's icon when installed, else null (callers draw a letter badge). */
    fun icon(context: Context, p: SearchProvider): Drawable? {
        val pkg = p.appPackage ?: return null
        return try {
            context.packageManager.getApplicationIcon(pkg)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }
}
