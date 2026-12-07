package org.openlauncher.drawer

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.openlauncher.model.AppKey
import java.util.UUID

/** A user-made drawer group: a drawer-only folder or a tab. Members are [AppKey.flatten] strings. */
data class DrawerGroup(val id: String, val name: String, val kind: Kind, val members: List<String>) {
    enum class Kind { FOLDER, TAB }
}

/**
 * Per-folder look for drawer folders, keyed by [DrawerFolder.id] (a group id or "cat:NAME"):
 * a custom icon reference (Edit dialog), and for category folders a custom name and Remove.
 */
data class DrawerFolderMeta(val name: String? = null, val icon: String? = null, val hidden: Boolean = false) {
    val isEmpty: Boolean get() = name == null && icon == null && !hidden
}

/**
 * Drawer groups and manual category overrides, stored as JSON in the drawer's own
 * SharedPreferences file (the layout database is for the home screen only).
 *
 * Public API for other packages (e.g. the popup's Edit dialog group checklist):
 * `DrawerGroupStore.get(context).groups`, [setMembership], [create], [setCategoryOverride].
 */
class DrawerGroupStore private constructor(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private val _groups = MutableStateFlow<List<DrawerGroup>>(emptyList())
    val groups: StateFlow<List<DrawerGroup>> = _groups

    private val _overrides = MutableStateFlow<Map<String, DrawerCategory>>(emptyMap())
    /** Manual category per app ([AppKey.flatten] → category), overriding the manifest category. */
    val categoryOverrides: StateFlow<Map<String, DrawerCategory>> = _overrides

    private val _excluded = MutableStateFlow<Set<String>>(emptySet())
    /** Apps taken out of every category folder by Select apps (they stay in the drawer list). */
    val categoryExcluded: StateFlow<Set<String>> = _excluded

    private val _meta = MutableStateFlow<Map<String, DrawerFolderMeta>>(emptyMap())
    val folderMeta: StateFlow<Map<String, DrawerFolderMeta>> = _meta

    init { load() }

    fun create(name: String, kind: DrawerGroup.Kind, members: List<String> = emptyList()): DrawerGroup {
        val g = DrawerGroup(UUID.randomUUID().toString(), name, kind, members.distinct())
        commit(_groups.value + g)
        return g
    }

    fun rename(id: String, name: String) = commit(_groups.value.map { if (it.id == id) it.copy(name = name) else it })

    fun delete(id: String) {
        if (id in _meta.value) _meta.value = _meta.value - id
        commit(_groups.value.filterNot { it.id == id })
    }

    fun reorder(ids: List<String>) = commit(_groups.value.sortedBy { g -> ids.indexOf(g.id).let { if (it < 0) Int.MAX_VALUE else it } })

    fun setMembers(id: String, members: List<String>) =
        commit(_groups.value.map { if (it.id == id) it.copy(members = members.distinct()) else it })

    fun setMembership(app: AppKey, groupId: String, member: Boolean) {
        val k = app.flatten()
        commit(_groups.value.map { g ->
            if (g.id != groupId) g
            else if (member) g.copy(members = (g.members + k).distinct())
            else g.copy(members = g.members - k)
        })
    }

    fun groupsContaining(app: AppKey): List<DrawerGroup> = app.flatten().let { k -> _groups.value.filter { k in it.members } }

    fun setCategoryOverride(app: AppKey, category: DrawerCategory?) {
        val next = _overrides.value.toMutableMap()
        if (category == null) next.remove(app.flatten()) else next[app.flatten()] = category
        _overrides.value = next
        save()
    }

    /** Replaces the manual category state at once (category folder Select apps). */
    fun setCategoryManual(manual: DrawerCategories.Manual) {
        _overrides.value = manual.overrides
        _excluded.value = manual.excluded
        save()
    }

    fun setFolderMeta(folderId: String, meta: DrawerFolderMeta) {
        _meta.value = if (meta.isEmpty) _meta.value - folderId else _meta.value + (folderId to meta)
        save()
    }

    /** Brings back removed category folders (when category folders are switched back on). */
    fun showHiddenCategories() {
        if (_meta.value.values.none { it.hidden }) return
        _meta.value = _meta.value.mapValues { it.value.copy(hidden = false) }.filterValues { !it.isEmpty }
        save()
    }

    private fun commit(next: List<DrawerGroup>) {
        _groups.value = next
        save()
    }

    /** Re-reads the file (after a backup restore or reset rewrote it). */
    fun load() {
        val raw = sp.getString(KEY, null) ?: return
        runCatching {
            val o = JSONObject(raw)
            val arr = o.optJSONArray("groups") ?: JSONArray()
            val list = ArrayList<DrawerGroup>()
            for (i in 0 until arr.length()) {
                val g = arr.getJSONObject(i)
                val m = g.optJSONArray("members") ?: JSONArray()
                list += DrawerGroup(
                    id = g.getString("id"),
                    name = g.optString("name"),
                    kind = runCatching { DrawerGroup.Kind.valueOf(g.optString("kind")) }.getOrDefault(DrawerGroup.Kind.FOLDER),
                    members = (0 until m.length()).map { m.getString(it) },
                )
            }
            val ov = HashMap<String, DrawerCategory>()
            o.optJSONObject("overrides")?.let { obj ->
                obj.keys().forEach { k -> runCatching { DrawerCategory.valueOf(obj.getString(k)) }.getOrNull()?.let { ov[k] = it } }
            }
            val ex = o.optJSONArray("excluded")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()
            val meta = HashMap<String, DrawerFolderMeta>()
            o.optJSONObject("folders")?.let { obj ->
                obj.keys().forEach { k ->
                    val f = obj.optJSONObject(k) ?: return@forEach
                    val m = DrawerFolderMeta(
                        name = f.optString("name").takeIf { f.has("name") },
                        icon = f.optString("icon").takeIf { f.has("icon") },
                        hidden = f.optBoolean("hidden"),
                    )
                    if (!m.isEmpty) meta[k] = m
                }
            }
            _groups.value = list
            _overrides.value = ov
            _excluded.value = ex
            _meta.value = meta
        }
    }

    private fun save() {
        val arr = JSONArray()
        _groups.value.forEach { g ->
            arr.put(JSONObject().put("id", g.id).put("name", g.name).put("kind", g.kind.name).put("members", JSONArray(g.members)))
        }
        val ov = JSONObject()
        _overrides.value.forEach { (k, v) -> ov.put(k, v.name) }
        val folders = JSONObject()
        _meta.value.forEach { (k, m) ->
            val f = JSONObject()
            m.name?.let { f.put("name", it) }
            m.icon?.let { f.put("icon", it) }
            if (m.hidden) f.put("hidden", true)
            folders.put(k, f)
        }
        val o = JSONObject().put("version", 1).put("groups", arr).put("overrides", ov)
            .put("excluded", JSONArray(_excluded.value.toList())).put("folders", folders)
        sp.edit().putString(KEY, o.toString()).apply()
    }

    companion object {
        const val FILE = "openlauncher_drawer_groups"
        private const val KEY = "data"

        @Volatile private var instance: DrawerGroupStore? = null

        fun get(context: Context): DrawerGroupStore =
            instance ?: synchronized(this) { instance ?: DrawerGroupStore(context).also { instance = it } }
    }
}
