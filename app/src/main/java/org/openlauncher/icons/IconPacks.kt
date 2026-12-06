package org.openlauncher.icons

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Xml
import org.xmlpull.v1.XmlPullParser

/** An installed ADW-format icon pack. */
data class IconPackInfo(val packageName: String, val label: String)

/** A loaded icon pack: its resources and parsed appfilter. */
class IconPack(val packageName: String, private val res: Resources, val filter: AppFilter) {

    @SuppressLint("DiscouragedApi") // icon packs are addressed by drawable name by design
    fun drawable(name: String, densityDpi: Int): Drawable? {
        val id = res.getIdentifier(name, "drawable", packageName).takeIf { it != 0 }
            ?: res.getIdentifier(name, "mipmap", packageName).takeIf { it != 0 }
            ?: return null
        return runCatching { res.getDrawableForDensity(id, densityDpi, null) }.getOrNull()
    }

    fun iconFor(packageName: String, className: String, densityDpi: Int): Drawable? =
        filter.drawableFor(packageName, className)?.let { drawable(it, densityDpi) }
}

/** Discovers and loads icon packs (ADW, GO and Nova theme intents all use appfilter.xml). */
object IconPacks {
    private val THEME_ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.gau.go.launcherex.theme",
        "com.novalauncher.THEME",
        "org.adw.launcher.icons.ACTION_PICK_ICON",
    )

    fun installed(context: Context): List<IconPackInfo> {
        val pm = context.packageManager
        val seen = LinkedHashMap<String, IconPackInfo>()
        for (action in THEME_ACTIONS) {
            val ris = runCatching { pm.queryIntentActivities(Intent(action), PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
            for (ri in ris) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg in seen) continue
                val label = runCatching { ri.activityInfo.applicationInfo.loadLabel(pm).toString() }.getOrDefault(pkg)
                seen[pkg] = IconPackInfo(pkg, label)
            }
        }
        return seen.values.sortedBy { it.label.lowercase() }
    }

    /** Loads [packageName]'s appfilter from res/xml or assets; null when the pack is gone or broken. */
    @SuppressLint("DiscouragedApi")
    fun load(context: Context, packageName: String): IconPack? {
        val res = runCatching { context.packageManager.getResourcesForApplication(packageName) }.getOrNull() ?: return null
        val filter = runCatching {
            val xmlId = res.getIdentifier("appfilter", "xml", packageName)
            if (xmlId != 0) {
                res.getXml(xmlId).use { AppFilterParser.parse(tags(it)) }
            } else {
                res.assets.open("appfilter.xml").use { input ->
                    val parser = Xml.newPullParser()
                    parser.setInput(input, null)
                    AppFilterParser.parse(tags(parser))
                }
            }
        }.getOrNull() ?: AppFilter.EMPTY
        return IconPack(packageName, res, filter)
    }

    /** Start tags of a pull parser as a lazy sequence; stops quietly on malformed XML. */
    fun tags(parser: XmlPullParser): Sequence<XmlTag> = sequence {
        while (true) {
            val event = try { parser.next() } catch (e: Exception) { break }
            if (event == XmlPullParser.END_DOCUMENT) break
            if (event != XmlPullParser.START_TAG) continue
            val attrs = HashMap<String, String>(parser.attributeCount)
            for (i in 0 until parser.attributeCount) attrs[parser.getAttributeName(i)] = parser.getAttributeValue(i)
            yield(XmlTag(parser.name, attrs))
        }
    }

    private inline fun <T> android.content.res.XmlResourceParser.use(block: (android.content.res.XmlResourceParser) -> T): T =
        try { block(this) } finally { close() }
}
