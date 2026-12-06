package org.openlauncher.widgets

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * The internal intent used by Launcher-action and Apps-or-folder shortcuts:
 *
 *     openlauncher://action/<url-encoded action value>
 *
 * The value is anything `launcher.actions.run(value)` accepts (a LauncherAction id, "app:...",
 * "shortcut:...", "intent:...", "jump_to_page:n"), plus "folder:<layout item id>" for a folder
 * chosen in the Apps-or-folder item. INTENT_SHORTCUT items store [intentUri]: that URI plus an
 * Intent.toUri-style "#Intent;component=...;end" suffix naming [ActionShortcutActivity]. The home
 * tap handler should call [parse] first and route a non-null value to
 * `WidgetControllerImpl.runInternalAction` (or `launcher.actions.run`). If it doesn't,
 * Intent.parseUri() yields an explicit intent to the trampoline activity, which runs it anyway.
 * (Explicit because Android 14+ doesn't deliver implicit intents to unexported components.)
 */
object InternalActionUri {
    const val SCHEME = "openlauncher"
    const val HOST = "action"
    const val PREFIX = "$SCHEME://$HOST/"
    const val FOLDER_PREFIX = "folder:"

    const val TRAMPOLINE_CLASS = "org.openlauncher.widgets.ActionShortcutActivity"

    fun build(value: String): String = PREFIX + URLEncoder.encode(value, "UTF-8")

    /** The intentUri to store: [build] plus an explicit component for Intent.parseUri. */
    fun intentUri(value: String, packageName: String): String =
        build(value) + "#Intent;component=$packageName/$TRAMPOLINE_CLASS;end"

    /** Returns the action value, or null when [uri] is not an internal action URI. */
    fun parse(uri: String?): String? {
        if (uri == null || !uri.startsWith(PREFIX)) return null
        val raw = uri.substring(PREFIX.length).substringBefore('#').substringBefore('?')
        if (raw.isEmpty()) return null
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull()
    }
}
