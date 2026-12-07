package org.openlauncher.quickstart.importer

/**
 * Reads the parts of an `Intent.toUri(0)` string that layout import needs, without
 * android.content.Intent (a stub in unit tests, and lenient parsing matters for files written by
 * other launchers).
 *
 * Format: `[data]#Intent;action=…;category=…;package=…;component=pkg/cls;S.key=value;end`, with
 * values percent-encoded.
 */
data class IntentUri(
    val action: String? = null,
    /** Flattened component with the class expanded ("pkg/pkg.Cls"), or null. */
    val component: String? = null,
    val packageName: String? = null,
    /** String extras ("S." entries), decoded. */
    val extras: Map<String, String> = emptyMap(),
) {
    /** The package this intent targets: the component's, else the explicit package. */
    val targetPackage: String? get() = component?.substringBefore('/') ?: packageName

    /** Launcher3 stores a deep shortcut's id in the "shortcut_id" extra. */
    val shortcutId: String? get() = extras[EXTRA_SHORTCUT_ID]

    companion object {
        const val EXTRA_SHORTCUT_ID = "shortcut_id"
        private const val MARKER = "#Intent;"

        fun parse(uri: String?): IntentUri? {
            if (uri.isNullOrBlank()) return null
            val start = uri.indexOf(MARKER)
            if (start < 0) return null
            var action: String? = null
            var component: String? = null
            var pkg: String? = null
            val extras = LinkedHashMap<String, String>()
            val body = uri.substring(start + MARKER.length)
            for (part in body.split(';')) {
                if (part == "end") break
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val key = part.substring(0, eq)
                val value = decode(part.substring(eq + 1))
                when {
                    key == "action" -> action = value
                    key == "component" -> component = expandComponent(value)
                    key == "package" -> pkg = value
                    key.startsWith("S.") -> extras[key.substring(2)] = value
                }
            }
            return IntentUri(action, component, pkg, extras)
        }

        /** "pkg/.Cls" → "pkg/pkg.Cls"; null when it is not a component. */
        fun expandComponent(value: String): String? {
            val slash = value.indexOf('/')
            if (slash <= 0 || slash == value.length - 1) return null
            val pkg = value.substring(0, slash)
            val cls = value.substring(slash + 1)
            return "$pkg/" + if (cls.startsWith(".")) pkg + cls else cls
        }

        /**
         * Some launchers wrote `intent:#Intent;…` (URI_INTENT_SCHEME without data). OpenLauncher
         * stores plain `#Intent;…` for legacy shortcuts; strip the scheme so it launches as one.
         */
        fun normalize(uri: String): String = if (uri.startsWith("intent:$MARKER")) uri.removePrefix("intent:") else uri

        /** Percent-decoding as android.net.Uri.decode does it ('+' stays '+'). */
        fun decode(s: String): String {
            if ('%' !in s) return s
            val out = java.io.ByteArrayOutputStream()
            var i = 0
            var plainStart = 0
            while (i < s.length) {
                val hex = if (s[i] == '%' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
                if (hex == null) { i++; continue }
                out.write(s.substring(plainStart, i).toByteArray(Charsets.UTF_8))
                out.write(hex)
                i += 3
                plainStart = i
            }
            out.write(s.substring(plainStart).toByteArray(Charsets.UTF_8))
            return out.toString("UTF-8")
        }
    }
}
