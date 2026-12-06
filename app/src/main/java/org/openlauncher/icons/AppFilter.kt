package org.openlauncher.icons

/**
 * Parsed ADW-format `appfilter.xml` of an icon pack:
 *
 * ```
 * <resources>
 *   <iconback img1="iconback" />  <iconmask img1="iconmask" />  <iconupon img1="iconupon" />
 *   <scale factor="0.8" />
 *   <item component="ComponentInfo{com.example/com.example.Main}" drawable="example" />
 * </resources>
 * ```
 *
 * Keys of [components] are "package/class" with the class fully qualified.
 */
data class AppFilter(
    val components: Map<String, String>,
    val iconBacks: List<String> = emptyList(),
    val iconMask: String? = null,
    val iconUpon: String? = null,
    val scale: Float = 1f,
) {
    fun drawableFor(packageName: String, className: String): String? = components["$packageName/$className"]

    /** Every distinct drawable name the pack maps, in first-seen order (for the icon picker). */
    val drawables: List<String> get() = components.values.distinct()

    companion object {
        val EMPTY = AppFilter(emptyMap())
    }
}

/** One start tag: element name and its attributes. */
data class XmlTag(val name: String, val attrs: Map<String, String>)

object AppFilterParser {

    /** Builds an [AppFilter] from the start tags of the document, in order. */
    fun parse(tags: Sequence<XmlTag>): AppFilter {
        val components = LinkedHashMap<String, String>()
        val backs = ArrayList<String>()
        var mask: String? = null
        var upon: String? = null
        var scale = 1f
        for (tag in tags) {
            when (tag.name) {
                "item" -> {
                    val comp = tag.attrs["component"] ?: continue
                    val drawable = tag.attrs["drawable"]?.takeIf { it.isNotBlank() } ?: continue
                    val key = parseComponent(comp) ?: continue
                    // First mapping wins; packs often list duplicates.
                    components.putIfAbsent(key, drawable)
                }
                "iconback" -> tag.attrs.entries.filter { it.key.startsWith("img") }.sortedBy { it.key }
                    .mapTo(backs) { it.value }
                "iconmask" -> mask = tag.attrs["img1"] ?: tag.attrs["img"]
                "iconupon" -> upon = tag.attrs["img1"] ?: tag.attrs["img"]
                "scale" -> scale = tag.attrs["factor"]?.toFloatOrNull()?.takeIf { it > 0f } ?: 1f
            }
        }
        return AppFilter(components, backs.filter { it.isNotBlank() }, mask, upon, scale)
    }

    /**
     * "ComponentInfo{pkg/cls}" → "pkg/cls"; a class starting with "." is relative to the package.
     * Returns null for malformed values (packs ship plenty).
     */
    fun parseComponent(value: String): String? {
        val s = value.trim()
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val inner = s.substring(start + 1, end).trim()
        val slash = inner.indexOf('/')
        if (slash <= 0 || slash == inner.length - 1) return null
        val pkg = inner.substring(0, slash).trim()
        var cls = inner.substring(slash + 1).trim()
        if (pkg.isEmpty() || cls.isEmpty()) return null
        if (cls.startsWith(".")) cls = pkg + cls
        return "$pkg/$cls"
    }
}
