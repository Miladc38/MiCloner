package com.milad.micloner.ui.clones

import android.content.Context
import android.content.SharedPreferences
import com.milad.micloner.data.CloneRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * v1.7.4 launcher folders: how the Clones tab and Apps → Cloned put clones into folders.
 *
 * Every clone starts in the folder of its source app (id `src:<package>`), so clones of one app share a folder as
 * before. On top of that the user can:
 *  - rename a folder, give it a colour, pin it first, choose the order inside ([FolderMeta]);
 *  - take one clone out of its folder or put it into another one ([FolderState.assign], clone package → folder id,
 *    or [NONE] for "no folder");
 *  - ungroup a source-app folder (its clones go back to plain tiles, also future clones of that app);
 *  - make a folder of their own (id `u:<random>`) that can hold clones of different apps.
 *
 * Kept on this phone only (UI preference, like the "Folders per app" switch); clones and backups are not touched.
 */
internal data class FolderMeta(
    val name: String? = null,
    val color: Int? = null,
    val pinned: Boolean = false,
    val sort: String = FolderStore.SORT_LIST,
    val ungrouped: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        name?.let { put("name", it) }; color?.let { put("color", it) }
        if (pinned) put("pinned", true); if (sort != FolderStore.SORT_LIST) put("sort", sort); if (ungrouped) put("ungrouped", true)
    }
    val isDefault get() = this == FolderMeta()
    companion object {
        fun fromJson(o: JSONObject) = FolderMeta(
            name = o.optString("name").takeIf { o.has("name") && it.isNotBlank() },
            color = if (o.has("color")) o.optInt("color") else null,
            pinned = o.optBoolean("pinned"),
            sort = o.optString("sort", FolderStore.SORT_LIST),
            ungrouped = o.optBoolean("ungrouped"),
        )
    }
}

internal data class FolderState(
    val enabled: Boolean = true,
    val meta: Map<String, FolderMeta> = emptyMap(),
    val assign: Map<String, String> = emptyMap(),
) {
    fun metaOf(id: String) = meta[id] ?: FolderMeta()

    /** The folder a clone sits in, or null for a plain tile. */
    fun folderOf(r: CloneRecord): String? =
        com.milad.micloner.engine.FolderRules.folderOf(r.clonePackage, r.sourcePackage, assign) { meta[it]?.ungrouped == true }

    /**
     * v1.7.5 #2: whether these members make a visible folder. A source-app folder shows from two clones, or from one
     * clone the user put there on purpose; a folder of the user's own shows from one.
     */
    fun shows(id: String, members: Collection<CloneRecord>): Boolean =
        com.milad.micloner.engine.FolderRules.shows(id, members.map { it.clonePackage }, assign)
}

internal class FolderStore private constructor(private val prefs: SharedPreferences) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<FolderState> = _state

    private fun load(): FolderState {
        val meta = runCatching {
            val o = JSONObject(prefs.getString(K_META, "{}") ?: "{}")
            o.keys().asSequence().associateWith { FolderMeta.fromJson(o.getJSONObject(it)) }
        }.getOrDefault(emptyMap())
        val assign = runCatching {
            val o = JSONObject(prefs.getString(K_ASSIGN, "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())
        return FolderState(prefs.getBoolean(K_ENABLED, true), meta, assign)
    }

    @Synchronized
    private fun update(f: (FolderState) -> FolderState) {
        val s = f(_state.value)
        val cleanMeta = s.meta.filterValues { !it.isDefault }
        val out = s.copy(meta = cleanMeta)
        _state.value = out
        prefs.edit()
            .putBoolean(K_ENABLED, out.enabled)
            .putString(K_META, JSONObject().apply { cleanMeta.forEach { (k, v) -> put(k, v.toJson()) } }.toString())
            .putString(K_ASSIGN, JSONObject().apply { out.assign.forEach { (k, v) -> put(k, v) } }.toString())
            .apply()
    }

    private fun FolderState.withMeta(id: String, f: (FolderMeta) -> FolderMeta) = copy(meta = meta + (id to f(metaOf(id))))

    fun setEnabled(on: Boolean) = update { it.copy(enabled = on) }
    fun rename(id: String, name: String?) = update { it.withMeta(id) { m -> m.copy(name = name?.trim()?.takeIf { n -> n.isNotEmpty() }) } }
    fun setColor(id: String, color: Int?) = update { it.withMeta(id) { m -> m.copy(color = color) } }
    fun setPinned(id: String, pinned: Boolean) = update { it.withMeta(id) { m -> m.copy(pinned = pinned) } }
    fun setSort(id: String, sort: String) = update { it.withMeta(id) { m -> m.copy(sort = sort) } }

    /** Adds and removes members of one folder in one step (the Edit folder / members picker). */
    fun setMembers(id: String, add: Collection<String>, remove: Collection<String>) = update { s ->
        val a = s.assign.toMutableMap()
        remove.forEach { a[it] = NONE }
        add.forEach { a[it] = id }
        s.copy(assign = a)
    }

    /** v2.0.0: a permanently deleted clone leaves no folder assignment behind. */
    fun forget(clonePackages: Collection<String>) {
        val set = clonePackages.toSet()
        if (state.value.assign.keys.any { it in set }) update { s -> s.copy(assign = s.assign - set) }
    }

    /** Moves one clone into [id] (null = no folder). */
    fun moveTo(clonePackage: String, id: String?) = moveMany(listOf(clonePackage), id)

    /** v1.7.5 #2 #4: moves one or many clones into [id] (null = no folder); a folder with one clone is valid. */
    fun moveMany(clonePackages: Collection<String>, id: String?) = update { s ->
        val m = if (id != null && isAuto(id)) s.meta + (id to s.metaOf(id).copy(ungrouped = false)) else s.meta
        s.copy(assign = com.milad.micloner.engine.FolderRules.moveTo(s.assign, clonePackages, id), meta = m)
    }

    /** Back to plain tiles: a source-app folder stays ungrouped (new clones of that app too), a folder of the user's own is removed. */
    fun ungroup(id: String, members: Collection<String>) = update { s ->
        val a = s.assign.toMutableMap()
        members.forEach { a[it] = NONE }
        // explicit members elsewhere (other groups / hidden) leave the folder too
        a.entries.filter { it.value == id }.forEach { a[it.key] = NONE }
        val m = if (isAuto(id)) s.meta + (id to s.metaOf(id).copy(ungrouped = true, pinned = false)) else s.meta - id
        s.copy(assign = a, meta = m)
    }

    /** Puts every clone of [sourcePackage] back into its source-app folder (undo of [ungroup]). */
    fun regroup(sourcePackage: String, members: Collection<String>) = update { s ->
        val id = autoId(sourcePackage)
        val a = s.assign.toMutableMap()
        members.forEach { if (a[it] == NONE) a.remove(it) }
        s.copy(assign = a, meta = s.meta + (id to s.metaOf(id).copy(ungrouped = false)))
    }

    /** A new folder of the user's own; returns its id. */
    fun create(name: String, color: Int?, members: Collection<String>): String {
        val id = "u:" + java.util.UUID.randomUUID().toString().take(8)
        update { s ->
            val a = s.assign.toMutableMap(); members.forEach { a[it] = id }
            s.copy(assign = a, meta = s.meta + (id to FolderMeta(name = name.trim(), color = color)))
        }
        return id
    }

    companion object {
        const val NONE = "-"
        const val SORT_LIST = "LIST"
        const val SORT_NAME = "NAME"
        const val SORT_NEWEST = "NEWEST"
        const val SORT_OLDEST = "OLDEST"
        private const val K_ENABLED = "folders"
        private const val K_META = "folder_meta"
        private const val K_ASSIGN = "folder_assign"

        fun autoId(sourcePackage: String) = "src:$sourcePackage"
        fun isAuto(id: String) = id.startsWith("src:")
        fun sourceOf(id: String) = if (isAuto(id)) id.removePrefix("src:") else null

        @Volatile private var instance: FolderStore? = null
        fun get(context: Context): FolderStore = instance ?: synchronized(this) {
            instance ?: FolderStore(context.applicationContext.getSharedPreferences("clones_ui", Context.MODE_PRIVATE)).also { instance = it }
        }
    }
}

/**
 * Grid entries for a list of clones: plain tiles and folders, in list order (a folder sits where its first clone
 * would be). A source-app folder needs two clones; a folder of the user's own shows from one. Pinned folders first.
 */
internal fun buildEntries(cells: List<CloneCell>, st: FolderState): List<GridEntry> {
    if (!st.enabled) return cells.map { GridEntry.Single(it) }
    val byFolder = cells.groupBy { st.folderOf(it.record) }
    val seen = HashSet<String>()
    val out = ArrayList<GridEntry>()
    for (c in cells) {
        val id = st.folderOf(c.record)
        if (id == null) { out += GridEntry.Single(c); continue }
        val members = byFolder.getValue(id)
        if (!st.shows(id, members.map { it.record })) { out += GridEntry.Single(c); continue }
        if (seen.add(id)) out += folderEntry(id, members, st.metaOf(id))
    }
    val (pinned, rest) = out.partition { it is GridEntry.Folder && it.pinned }
    return pinned + rest
}

private val collator: java.text.Collator by lazy { java.text.Collator.getInstance().apply { strength = java.text.Collator.PRIMARY } }

internal fun folderEntry(id: String, members: List<CloneCell>, meta: FolderMeta): GridEntry.Folder {
    val sorted = when (meta.sort) {
        FolderStore.SORT_NAME -> members.sortedWith { a, b -> collator.compare(a.record.label, b.record.label) }
        FolderStore.SORT_NEWEST -> members.sortedByDescending { it.record.createdAt }
        FolderStore.SORT_OLDEST -> members.sortedBy { it.record.createdAt }
        else -> members
    }
    val sources = members.mapTo(LinkedHashSet()) { it.record.sourcePackage }
    val src = FolderStore.sourceOf(id) ?: sources.singleOrNull()
    val label = meta.name ?: members.firstOrNull { it.record.sourcePackage == src }?.record?.sourceLabel ?: members.first().record.sourceLabel
    return GridEntry.Folder(id, src, label, sorted, meta.color, meta.pinned, meta.sort, renamed = meta.name != null)
}

/** The opened folder, looked up again in the current list (it follows renames, sorting and membership changes). */
internal fun resolveFolder(id: String, pool: List<CloneCell>, st: FolderState): GridEntry.Folder? {
    val members = pool.filter { st.folderOf(it.record) == id }
    if (!st.shows(id, members.map { it.record })) return null
    return folderEntry(id, members, st.metaOf(id))
}
