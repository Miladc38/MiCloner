package com.milad.micloner.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.store: DataStore<Preferences> by preferencesDataStore(name = "micloner")

/** Everything needed to rebuild a clone later (e.g. after the original app updates). */
data class CloneRecord(
    val clonePackage: String,
    val sourcePackage: String,
    val sourceLabel: String,
    val label: String,
    val index: Int,
    val sourceVersionCode: Long,
    val sourceVersionName: String?,
    val createdAt: Long,
    val updatedAt: Long,
    /** Edited launcher icon (192px PNG) kept in files/icons, reused on re-clone. */
    val iconFile: String?,
    val removedPermissions: List<String>,
    val disableBackup: Boolean,
    val excludeFromRecents: Boolean,
    val forceOrientation: Int?,
    val resizeable: Boolean?,
    /** Source was a user-picked APK file rather than an installed app. */
    val fromFile: Boolean = false,
    /** Colour group (see [CloneGroup]) or null. */
    val groupId: String? = null,
    /** Launch lock: null, [LOCK_BIOMETRIC] or [LOCK_PIN]. Locked clones have no launcher entry of their own. */
    val lock: String? = null,
    /** Icon editor settings (opaque JSON owned by the app module), to reopen the editor prefilled. */
    val styleJson: String? = null,
    /** Manual "strip debuggable" choice. */
    val stripDebuggable: Boolean = true,
    /** Built with Mi Cloner's data export/import helper (v1.2.0+, on by default). */
    val dataHelper: Boolean = true,
    /** Cloning method version (engine ENGINE_VERSION); records from ≤ 1.2.0 have 1 → offered a rebuild. */
    val engineVersion: Int = 1,
    /** v1.3: package-derived strings rewritten in dex / res/xml / manifest (research/07 A.5). */
    val deepRewrite: Boolean = false,
    /** v1.3: ManifestTweaks.LINKS_* (0 keep = behaviour of older clones). */
    val linkMode: Int = 0,
    /** v1.3: own signing key id ([com.milad.micloner.core.CloneKeys]); null = Mi Cloner's shared key. */
    val keyId: String? = null,
    /** v1.3: device profile (identity.json) or null = real device. */
    val identityJson: String? = null,
    /** v1.3: aggressive same-length package patch inside native libraries. */
    val patchNativeLibs: Boolean = false,
    /** v1.3: "compatible" / "cloneN" / "custom" (informational). */
    val packageMode: String? = null,
    /** v1.3: clone-menu options (JSON owned by the app module: core.CloneOptions); null = built before 1.3.0. */
    val optionsJson: String? = null,
    /** v1.3.1 S2: free-text note (≤ 500 chars), searchable, kept on rebuild and in backups. */
    val note: String? = null,
    // ---- v1.3.2 (research/10) ----
    /** Stable id written into the clone (meta-data com.milad.micloner.CLONE + assets/micloner/clone.json). */
    val cloneId: String? = null,
    /** SHA-256 (hex) of the certificate the clone was signed with. */
    val keySha256: String? = null,
    /** "derived-v1" (re-creatable on this phone), "random" (1.3.0/1.3.1 own key) or "shared". */
    val keyKind: String? = null,
    /** How this record came back: null (built here), "marker" (clone.json) or "legacy" (1.0–1.3.1 clone, partial). */
    val recovered: String? = null,
    /** Legacy recovery: the original options are unknown — "rebuild to restore". */
    val optionsUnknown: Boolean = false,
    /** The key that signed the installed clone is not available (updates need a rebuild with a new key). */
    val keyMissing: Boolean = false,
    /** S13: "skip this version" of the original (versionCode) and "pin version" (no updates at all). */
    val skipVersionCode: Long? = null,
    val pinnedVersion: Boolean = false,
    /** S14: when the clone was uninstalled through Mi Cloner (kept 30 days in "Recently deleted"). */
    val deletedAt: Long? = null,
    /** v1.4.1: free tags (several per clone, research/12 #1). */
    val tags: List<String> = emptyList(),
    /** v1.7.1 #4: hidden from the Clones list ("Hide from list"); shown again under Hidden. Device-local. */
    val hidden: Boolean = false,
) {
    val locked: Boolean get() = lock != null
    val isDeleted: Boolean get() = deletedAt != null

    /** What goes into the clone's own clone.json: no device paths, no transient state, no secrets. */
    fun toCloneJson(): JSONObject = toJson().apply {
        remove("iconFile"); remove("keyMissing"); remove("deletedAt"); remove("recovered"); remove("hidden")
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("clonePackage", clonePackage); put("sourcePackage", sourcePackage)
        put("sourceLabel", sourceLabel); put("label", label); put("index", index)
        put("sourceVersionCode", sourceVersionCode); put("sourceVersionName", sourceVersionName ?: JSONObject.NULL)
        put("createdAt", createdAt); put("updatedAt", updatedAt)
        put("iconFile", iconFile ?: JSONObject.NULL)
        put("removedPermissions", JSONArray(removedPermissions))
        put("disableBackup", disableBackup); put("excludeFromRecents", excludeFromRecents)
        put("forceOrientation", forceOrientation ?: JSONObject.NULL)
        put("resizeable", resizeable ?: JSONObject.NULL)
        put("fromFile", fromFile)
        put("groupId", groupId ?: JSONObject.NULL)
        put("lock", lock ?: JSONObject.NULL)
        put("styleJson", styleJson ?: JSONObject.NULL)
        put("stripDebuggable", stripDebuggable)
        put("dataHelper", dataHelper)
        put("engineVersion", engineVersion)
        put("deepRewrite", deepRewrite); put("linkMode", linkMode)
        put("keyId", keyId ?: JSONObject.NULL); put("identityJson", identityJson ?: JSONObject.NULL)
        put("patchNativeLibs", patchNativeLibs); put("packageMode", packageMode ?: JSONObject.NULL)
        put("optionsJson", optionsJson ?: JSONObject.NULL)
        put("note", note ?: JSONObject.NULL)
        put("cloneId", cloneId ?: JSONObject.NULL); put("keySha256", keySha256 ?: JSONObject.NULL)
        put("keyKind", keyKind ?: JSONObject.NULL); put("recovered", recovered ?: JSONObject.NULL)
        put("optionsUnknown", optionsUnknown); put("keyMissing", keyMissing)
        put("skipVersionCode", skipVersionCode ?: JSONObject.NULL); put("pinnedVersion", pinnedVersion)
        put("deletedAt", deletedAt ?: JSONObject.NULL)
        put("tags", JSONArray(tags))
        if (hidden) put("hidden", true)
    }

    companion object {
        fun fromJson(o: JSONObject) = CloneRecord(
            clonePackage = o.getString("clonePackage"),
            sourcePackage = o.getString("sourcePackage"),
            sourceLabel = o.optString("sourceLabel", o.getString("sourcePackage")),
            label = o.getString("label"),
            index = o.optInt("index", 1),
            sourceVersionCode = o.optLong("sourceVersionCode"),
            sourceVersionName = o.optString("sourceVersionName").takeIf { !o.isNull("sourceVersionName") },
            createdAt = o.optLong("createdAt"),
            updatedAt = o.optLong("updatedAt"),
            iconFile = o.optString("iconFile").takeIf { !o.isNull("iconFile") && it.isNotEmpty() },
            removedPermissions = o.optJSONArray("removedPermissions")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
            disableBackup = o.optBoolean("disableBackup"),
            excludeFromRecents = o.optBoolean("excludeFromRecents"),
            forceOrientation = if (o.isNull("forceOrientation") || !o.has("forceOrientation")) null else o.getInt("forceOrientation"),
            resizeable = if (o.isNull("resizeable") || !o.has("resizeable")) null else o.getBoolean("resizeable"),
            fromFile = o.optBoolean("fromFile"),
            groupId = o.optString("groupId").takeIf { !o.isNull("groupId") && it.isNotEmpty() },
            lock = o.optString("lock").takeIf { !o.isNull("lock") && it.isNotEmpty() },
            styleJson = o.optString("styleJson").takeIf { !o.isNull("styleJson") && it.isNotEmpty() },
            stripDebuggable = o.optBoolean("stripDebuggable", true),
            dataHelper = o.optBoolean("dataHelper", true),
            engineVersion = o.optInt("engineVersion", 1),
            deepRewrite = o.optBoolean("deepRewrite", false),
            linkMode = o.optInt("linkMode", 0),
            keyId = o.optString("keyId").takeIf { !o.isNull("keyId") && it.isNotEmpty() },
            identityJson = o.optString("identityJson").takeIf { !o.isNull("identityJson") && it.isNotEmpty() },
            patchNativeLibs = o.optBoolean("patchNativeLibs", false),
            packageMode = o.optString("packageMode").takeIf { !o.isNull("packageMode") && it.isNotEmpty() },
            optionsJson = o.optString("optionsJson").takeIf { !o.isNull("optionsJson") && it.isNotEmpty() },
            note = o.optString("note").takeIf { !o.isNull("note") && it.isNotEmpty() },
            cloneId = o.optString("cloneId").takeIf { !o.isNull("cloneId") && it.isNotEmpty() },
            keySha256 = o.optString("keySha256").takeIf { !o.isNull("keySha256") && it.isNotEmpty() },
            keyKind = o.optString("keyKind").takeIf { !o.isNull("keyKind") && it.isNotEmpty() },
            recovered = o.optString("recovered").takeIf { !o.isNull("recovered") && it.isNotEmpty() },
            optionsUnknown = o.optBoolean("optionsUnknown", false),
            keyMissing = o.optBoolean("keyMissing", false),
            skipVersionCode = if (o.isNull("skipVersionCode") || !o.has("skipVersionCode")) null else o.optLong("skipVersionCode"),
            pinnedVersion = o.optBoolean("pinnedVersion", false),
            deletedAt = if (o.isNull("deletedAt") || !o.has("deletedAt")) null else o.optLong("deletedAt"),
            tags = o.optJSONArray("tags")?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList(),
            hidden = o.optBoolean("hidden", false),
        )
        const val LOCK_BIOMETRIC = "biometric"
        const val LOCK_PIN = "pin"
    }
}

class CloneRepository(private val context: Context) {
    private val key = stringPreferencesKey("clones_json")

    val clones: Flow<List<CloneRecord>> = context.store.data.map { prefs -> decode(prefs[key]) }

    private fun decode(s: String?): List<CloneRecord> {
        if (s.isNullOrBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(s)
            List(a.length()) { CloneRecord.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList()).sortedByDescending { it.updatedAt }
    }

    private fun encode(list: List<CloneRecord>) = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    suspend fun upsert(record: CloneRecord) {
        context.store.edit { p ->
            val list = decode(p[key]).filter { it.clonePackage != record.clonePackage } + record
            p[key] = encode(list)
        }
    }

    suspend fun remove(clonePackage: String) {
        context.store.edit { p -> p[key] = encode(decode(p[key]).filter { it.clonePackage != clonePackage }) }
    }

    /** Lowest free clone index for an app, given which clone packages exist (installed or recorded). */
    fun nextIndex(sourcePackage: String, taken: Set<String>): Int {
        var i = 1
        while ("$sourcePackage.clone$i" in taken) i++
        return i
    }

    suspend fun setGroup(clonePackages: Collection<String>, groupId: String?) {
        context.store.edit { p ->
            p[key] = encode(decode(p[key]).map { if (it.clonePackage in clonePackages) it.copy(groupId = groupId) else it })
        }
    }

    suspend fun clearGroup(groupId: String) {
        context.store.edit { p -> p[key] = encode(decode(p[key]).map { if (it.groupId == groupId) it.copy(groupId = null) else it }) }
    }

    suspend fun update(clonePackage: String, f: (CloneRecord) -> CloneRecord) {
        context.store.edit { p -> p[key] = encode(decode(p[key]).map { if (it.clonePackage == clonePackage) f(it) else it }) }
    }

    suspend fun replaceAll(list: List<CloneRecord>) { context.store.edit { p -> p[key] = encode(list) } }

    /** v1.3.2: atomic read-modify-write of the whole list (recovery merge). */
    suspend fun mutate(f: (List<CloneRecord>) -> List<CloneRecord>) { context.store.edit { p -> p[key] = encode(f(decode(p[key]))) } }

    suspend fun snapshot(): List<CloneRecord> = decode(context.store.data.first()[key])

    /** Raw export of all records (used by backup). */
    suspend fun exportJson(): String {
        return context.store.data.first()[key] ?: "[]"
    }

    suspend fun importJson(json: String) {
        val incoming = decode(json)
        context.store.edit { p ->
            val merged = (decode(p[key]).associateBy { it.clonePackage } + incoming.associateBy { it.clonePackage }).values
            p[key] = encode(merged.toList())
        }
    }
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val amoled: Boolean = false,
    val dynamicColor: Boolean = false,
    val showSystemApps: Boolean = false,
    val frozenInSandbox: Set<String> = emptySet(),
    /** "salt:sha256" of the clone-lock PIN, or null when no PIN is set. */
    val lockPin: String? = null,
    /** Install/uninstall clones through Shizuku when it is running and permitted. */
    val useShizuku: Boolean = true,
    /** "auto" (shell install, falls back to approving Mi Cloner's own session), "shell" or "approve". */
    val shizukuMode: String = "auto",
    /** v1.3.1: show the "Possible issues" chip in the clone editor. */
    val showCompatWarnings: Boolean = true,
    /** v1.3.1: apps the user said "don't warn for this app again". */
    val compatMuted: Set<String> = emptySet(),
    /** v1.3.1 S1: Apps sort (NAME / UPDATED / SIZE) and pinned (favourite) apps shown first. */
    val appSort: String = "NAME",
    val pinnedApps: Set<String> = emptySet(),
    /** v1.3.1 S2: Clones sort (NAME / CREATED / UPDATED). */
    val cloneSort: String = "NAME",
    // ---- v1.3.2 ----
    /** SAF tree (persisted) for Documents/MiCloner when MediaStore can't be used (after a reinstall). */
    val backupFolderUri: String? = null,
    /** A vault password is set (the password itself is never stored). */
    val vaultPassword: Boolean = false,
    /** First-run recovery questions answered (restore offer / folder hint). */
    val recoveryAsked: Boolean = false,
    /** S3 default template for new clones (null = Mi Cloner defaults). */
    val defaultTemplate: String? = null,
    /** S13 auto-update clones in the background through Shizuku (default off) + constraints. */
    val autoUpdate: Boolean = false,
    val autoUpdateUnmetered: Boolean = true,
    val autoUpdateCharging: Boolean = false,
    /** S14 keep the previous APK set of each clone for rollback (default on). */
    val keepRollback: Boolean = true,
    /** S17 first-run hints already shown. */
    val hintsSeen: Set<String> = emptySet(),
    /** S8 last icon pack used. */
    val lastIconPack: String? = null,
    /** S1 Apps filter sheet (has clones / split / favourites / warnings). */
    val appFilters: Set<String> = emptySet(),
    // ---- v1.4.0 ----
    /** Apps sort direction (false = ascending/natural). */
    val appSortDesc: Boolean = false,
    /** Self-update: check GitHub releases (default on; the only network use of Mi Cloner). */
    val updateChecks: Boolean = true,
    val lastUpdateCheck: Long = 0,
    /** Self-update: "Skip this version" tag and "Later" (remind after this time). */
    val skippedUpdate: String? = null,
    val remindUpdateAfter: Long = 0,
    /** First-launch notification card answered (shown once; re-offered in Settings). */
    val notifAsked: Boolean = false,
    /** Experimental flags (Settings → Advanced): antisplit (#30). */
    val experimentalAntisplit: Boolean = false,
    // ---- v1.4.1 ----
    /** Android 14+: Mi Cloner asks to be the update owner of new clones (default on). */
    val updateOwnership: Boolean = true,
    /** #28 Sandbox: apps frozen again when the screen turns off (after "Unfreeze & open"). */
    val sandboxAutoFreeze: Set<String> = emptySet(),
    /** #28 Sandbox profile rules (applied inside the profile; the switch shows what was last sent). */
    val sandboxNoCopyPaste: Boolean = false,
    val sandboxNoShareIn: Boolean = false,
)

class SettingsRepository(private val context: Context) {
    private val kTheme = stringPreferencesKey("theme")
    private val kAmoled = booleanPreferencesKey("amoled")
    private val kDynamic = booleanPreferencesKey("dynamic")
    private val kSystem = booleanPreferencesKey("show_system")
    private val kFrozen = stringSetPreferencesKey("sandbox_frozen")
    private val kPin = stringPreferencesKey("lock_pin")
    private val kShizuku = booleanPreferencesKey("use_shizuku")
    private val kShizukuMode = stringPreferencesKey("shizuku_mode")
    private val kCompatWarn = booleanPreferencesKey("compat_warnings")
    private val kCompatMuted = stringSetPreferencesKey("compat_muted")
    private val kAppSort = stringPreferencesKey("app_sort")
    private val kPinned = stringSetPreferencesKey("pinned_apps")
    private val kCloneSort = stringPreferencesKey("clone_sort")
    private val kBackupUri = stringPreferencesKey("backup_folder_uri")
    private val kVaultPw = booleanPreferencesKey("vault_password")
    private val kRecoveryAsked = booleanPreferencesKey("recovery_asked")
    private val kDefaultTemplate = stringPreferencesKey("default_template")
    private val kAutoUpdate = booleanPreferencesKey("auto_update")
    private val kAutoUnmetered = booleanPreferencesKey("auto_update_unmetered")
    private val kAutoCharging = booleanPreferencesKey("auto_update_charging")
    private val kKeepRollback = booleanPreferencesKey("keep_rollback")
    private val kHints = stringSetPreferencesKey("hints_seen")
    private val kIconPack = stringPreferencesKey("last_icon_pack")
    private val kAppFilters = stringSetPreferencesKey("app_filters")
    private val kAppSortDesc = booleanPreferencesKey("app_sort_desc")
    private val kUpdChecks = booleanPreferencesKey("update_checks")
    private val kUpdLast = longPreferencesKey("update_last")
    private val kUpdSkip = stringPreferencesKey("update_skip")
    private val kUpdRemind = longPreferencesKey("update_remind")
    private val kNotifAsked = booleanPreferencesKey("notif_asked")
    private val kExpAntisplit = booleanPreferencesKey("exp_antisplit")
    private val kUpdOwner = booleanPreferencesKey("update_ownership")
    private val kSbAuto = stringSetPreferencesKey("sandbox_auto_freeze")
    private val kSbCopy = booleanPreferencesKey("sandbox_no_copy_paste")
    private val kSbShare = booleanPreferencesKey("sandbox_no_share_in")

    val settings: Flow<AppSettings> = context.store.data.map { p ->
        AppSettings(
            theme = runCatching { ThemeMode.valueOf(p[kTheme] ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM),
            amoled = p[kAmoled] ?: false,
            dynamicColor = p[kDynamic] ?: false,
            showSystemApps = p[kSystem] ?: false,
            frozenInSandbox = p[kFrozen] ?: emptySet(),
            lockPin = p[kPin],
            useShizuku = p[kShizuku] ?: true,
            shizukuMode = p[kShizukuMode] ?: "auto",
            showCompatWarnings = p[kCompatWarn] ?: true,
            compatMuted = p[kCompatMuted] ?: emptySet(),
            appSort = p[kAppSort] ?: "NAME",
            pinnedApps = p[kPinned] ?: emptySet(),
            cloneSort = p[kCloneSort] ?: "NAME",
            backupFolderUri = p[kBackupUri],
            vaultPassword = p[kVaultPw] ?: false,
            recoveryAsked = p[kRecoveryAsked] ?: false,
            defaultTemplate = p[kDefaultTemplate],
            appSortDesc = p[kAppSortDesc] ?: false,
            updateChecks = p[kUpdChecks] ?: true,
            lastUpdateCheck = p[kUpdLast] ?: 0L,
            skippedUpdate = p[kUpdSkip],
            remindUpdateAfter = p[kUpdRemind] ?: 0L,
            notifAsked = p[kNotifAsked] ?: false,
            experimentalAntisplit = p[kExpAntisplit] ?: false,
            updateOwnership = p[kUpdOwner] ?: true,
            sandboxAutoFreeze = p[kSbAuto] ?: emptySet(),
            sandboxNoCopyPaste = p[kSbCopy] ?: false,
            sandboxNoShareIn = p[kSbShare] ?: false,
            autoUpdate = p[kAutoUpdate] ?: false,
            autoUpdateUnmetered = p[kAutoUnmetered] ?: true,
            autoUpdateCharging = p[kAutoCharging] ?: false,
            keepRollback = p[kKeepRollback] ?: true,
            hintsSeen = p[kHints] ?: emptySet(),
            lastIconPack = p[kIconPack],
            appFilters = p[kAppFilters] ?: emptySet(),
        )
    }

    suspend fun setBackupFolder(uri: String?) = context.store.edit { if (uri == null) it.remove(kBackupUri) else it[kBackupUri] = uri }
    suspend fun setVaultPassword(v: Boolean) = context.store.edit { it[kVaultPw] = v }
    suspend fun setRecoveryAsked(v: Boolean) = context.store.edit { it[kRecoveryAsked] = v }
    suspend fun setDefaultTemplate(id: String?) = context.store.edit { if (id == null) it.remove(kDefaultTemplate) else it[kDefaultTemplate] = id }
    suspend fun setAutoUpdate(v: Boolean) = context.store.edit { it[kAutoUpdate] = v }
    suspend fun setAutoUpdateUnmetered(v: Boolean) = context.store.edit { it[kAutoUnmetered] = v }
    suspend fun setAutoUpdateCharging(v: Boolean) = context.store.edit { it[kAutoCharging] = v }
    suspend fun setKeepRollback(v: Boolean) = context.store.edit { it[kKeepRollback] = v }
    suspend fun markHint(id: String) = context.store.edit { it[kHints] = (it[kHints] ?: emptySet()) + id }
    suspend fun resetHints() = context.store.edit { it.remove(kHints) }
    suspend fun setLastIconPack(pkg: String?) = context.store.edit { if (pkg == null) it.remove(kIconPack) else it[kIconPack] = pkg }
    suspend fun setAppFilters(v: Set<String>) = context.store.edit { it[kAppFilters] = v }
    suspend fun setAppSortDesc(v: Boolean) = context.store.edit { it[kAppSortDesc] = v }
    suspend fun setUpdateChecks(v: Boolean) = context.store.edit { it[kUpdChecks] = v }
    suspend fun setLastUpdateCheck(t: Long) = context.store.edit { it[kUpdLast] = t }
    suspend fun setSkippedUpdate(tag: String?) = context.store.edit { if (tag == null) it.remove(kUpdSkip) else it[kUpdSkip] = tag }
    suspend fun setRemindUpdateAfter(t: Long) = context.store.edit { it[kUpdRemind] = t }
    suspend fun setNotifAsked(v: Boolean) = context.store.edit { it[kNotifAsked] = v }
    suspend fun setExperimentalAntisplit(v: Boolean) = context.store.edit { it[kExpAntisplit] = v }
    suspend fun setUpdateOwnership(v: Boolean) = context.store.edit { it[kUpdOwner] = v }
    suspend fun setSandboxAutoFreeze(pkg: String, on: Boolean) = context.store.edit {
        val cur = it[kSbAuto] ?: emptySet(); it[kSbAuto] = if (on) cur + pkg else cur - pkg
    }
    suspend fun setSandboxNoCopyPaste(v: Boolean) = context.store.edit { it[kSbCopy] = v }
    suspend fun setSandboxNoShareIn(v: Boolean) = context.store.edit { it[kSbShare] = v }

    suspend fun setLockPin(hash: String?) = context.store.edit { if (hash == null) it.remove(kPin) else it[kPin] = hash }

    suspend fun exportJson(): String {
        val s = settings.first()
        return JSONObject().put("theme", s.theme.name).put("amoled", s.amoled).put("dynamic", s.dynamicColor)
            .put("showSystem", s.showSystemApps).put("lockPin", s.lockPin ?: JSONObject.NULL)
            .put("compatWarnings", s.showCompatWarnings).put("compatMuted", org.json.JSONArray(s.compatMuted.toList()))
            .put("appSort", s.appSort).put("pinnedApps", org.json.JSONArray(s.pinnedApps.toList())).put("cloneSort", s.cloneSort)
            .put("useShizuku", s.useShizuku).put("shizukuMode", s.shizukuMode)
            .put("defaultTemplate", s.defaultTemplate ?: JSONObject.NULL).put("autoUpdate", s.autoUpdate)
            .put("autoUpdateUnmetered", s.autoUpdateUnmetered).put("autoUpdateCharging", s.autoUpdateCharging)
            .put("keepRollback", s.keepRollback).toString()
    }

    suspend fun importJson(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        context.store.edit {
            it[kTheme] = o.optString("theme", "SYSTEM"); it[kAmoled] = o.optBoolean("amoled")
            it[kDynamic] = o.optBoolean("dynamic"); it[kSystem] = o.optBoolean("showSystem")
            if (!o.isNull("lockPin") && o.optString("lockPin").isNotEmpty()) it[kPin] = o.getString("lockPin")
            if (o.has("compatWarnings")) it[kCompatWarn] = o.optBoolean("compatWarnings", true)
            o.optJSONArray("compatMuted")?.let { a -> it[kCompatMuted] = List(a.length()) { i -> a.getString(i) }.toSet() }
            if (o.has("appSort")) it[kAppSort] = o.optString("appSort", "NAME")
            o.optJSONArray("pinnedApps")?.let { a -> it[kPinned] = List(a.length()) { i -> a.getString(i) }.toSet() }
            if (o.has("cloneSort")) it[kCloneSort] = o.optString("cloneSort", "NAME")
            if (o.has("useShizuku")) it[kShizuku] = o.optBoolean("useShizuku", true)
            if (o.has("shizukuMode")) it[kShizukuMode] = o.optString("shizukuMode", "auto")
            if (o.has("defaultTemplate") && !o.isNull("defaultTemplate")) it[kDefaultTemplate] = o.getString("defaultTemplate")
            if (o.has("autoUpdate")) it[kAutoUpdate] = o.optBoolean("autoUpdate")
            if (o.has("autoUpdateUnmetered")) it[kAutoUnmetered] = o.optBoolean("autoUpdateUnmetered", true)
            if (o.has("autoUpdateCharging")) it[kAutoCharging] = o.optBoolean("autoUpdateCharging")
            if (o.has("keepRollback")) it[kKeepRollback] = o.optBoolean("keepRollback", true)
        }
    }

    suspend fun setAppSort(v: String) = context.store.edit { it[kAppSort] = v }
    suspend fun setCloneSort(v: String) = context.store.edit { it[kCloneSort] = v }
    suspend fun setPinned(pkgs: Collection<String>, pinned: Boolean) = context.store.edit {
        val cur = it[kPinned] ?: emptySet()
        it[kPinned] = if (pinned) cur + pkgs else cur - pkgs.toSet()
    }
    suspend fun setShowCompatWarnings(v: Boolean) = context.store.edit { it[kCompatWarn] = v }
    suspend fun muteCompat(pkg: String, muted: Boolean) = context.store.edit {
        val cur = it[kCompatMuted] ?: emptySet()
        it[kCompatMuted] = if (muted) cur + pkg else cur - pkg
    }
    suspend fun setUseShizuku(v: Boolean) = context.store.edit { it[kShizuku] = v }
    suspend fun setShizukuMode(v: String) = context.store.edit { it[kShizukuMode] = v }
    suspend fun setTheme(t: ThemeMode) = context.store.edit { it[kTheme] = t.name }
    suspend fun setAmoled(v: Boolean) = context.store.edit { it[kAmoled] = v }
    suspend fun setDynamic(v: Boolean) = context.store.edit { it[kDynamic] = v }
    suspend fun setShowSystem(v: Boolean) = context.store.edit { it[kSystem] = v }
    suspend fun setFrozen(pkg: String, frozen: Boolean) = context.store.edit {
        val cur = it[kFrozen] ?: emptySet()
        it[kFrozen] = if (frozen) cur + pkg else cur - pkg
    }
}


/** A named colour group ("folder") for clones. [order] is the user's manual order. */
data class CloneGroup(val id: String, val name: String, val color: Int, val order: Int) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("color", color).put("order", order)
    companion object {
        fun fromJson(o: JSONObject) = CloneGroup(o.getString("id"), o.getString("name"), o.optInt("color"), o.optInt("order"))
    }
}

class GroupRepository(private val context: Context) {
    private val key = stringPreferencesKey("groups_json")
    val groups: Flow<List<CloneGroup>> = context.store.data.map { decode(it[key]) }

    private fun decode(s: String?): List<CloneGroup> = runCatching {
        val a = JSONArray(s ?: "[]"); List(a.length()) { CloneGroup.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList()).sortedBy { it.order }

    private fun encode(list: List<CloneGroup>) =
        JSONArray().apply { list.forEachIndexed { i, g -> put(g.copy(order = i).toJson()) } }.toString()

    suspend fun add(name: String, color: Int): CloneGroup {
        val g = CloneGroup(java.util.UUID.randomUUID().toString().take(8), name, color, Int.MAX_VALUE)
        context.store.edit { p -> p[key] = encode(decode(p[key]) + g) }
        return g
    }

    /** v1.3.2 recovery: re-creates a group with its original id (from a clone's clone.json). */
    suspend fun ensure(g: CloneGroup) {
        context.store.edit { p -> val cur = decode(p[key]); if (cur.none { it.id == g.id }) p[key] = encode(cur + g.copy(order = Int.MAX_VALUE)) }
    }

    suspend fun update(g: CloneGroup) {
        context.store.edit { p -> p[key] = encode(decode(p[key]).map { if (it.id == g.id) g.copy(order = it.order) else it }) }
    }

    suspend fun remove(id: String) { context.store.edit { p -> p[key] = encode(decode(p[key]).filter { it.id != id }) } }

    /** Moves a group one step up (-1) or down (+1). */
    suspend fun move(id: String, delta: Int) {
        context.store.edit { p ->
            val list = decode(p[key]).toMutableList()
            val i = list.indexOfFirst { it.id == id }
            val j = i + delta
            if (i >= 0 && j in list.indices) { val t = list[i]; list[i] = list[j]; list[j] = t }
            p[key] = encode(list)
        }
    }

    suspend fun exportJson(): String = context.store.data.first()[key] ?: "[]"
    suspend fun importJson(json: String) { context.store.edit { p -> p[key] = encode(decode(json)) } }
}

/** A user-saved icon style preset; [styleJson] is owned by the app module. */
data class StylePreset(val id: String, val name: String, val styleJson: String) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("style", styleJson)
    companion object { fun fromJson(o: JSONObject) = StylePreset(o.getString("id"), o.getString("name"), o.getString("style")) }
}

class PresetRepository(private val context: Context) {
    private val key = stringPreferencesKey("presets_json")
    val presets: Flow<List<StylePreset>> = context.store.data.map { decode(it[key]) }

    private fun decode(s: String?): List<StylePreset> = runCatching {
        val a = JSONArray(s ?: "[]"); List(a.length()) { StylePreset.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun encode(list: List<StylePreset>) = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    suspend fun add(name: String, styleJson: String) {
        val p0 = StylePreset(java.util.UUID.randomUUID().toString().take(8), name, styleJson)
        context.store.edit { p -> p[key] = encode(decode(p[key]) + p0) }
    }

    suspend fun remove(id: String) { context.store.edit { p -> p[key] = encode(decode(p[key]).filter { it.id != id }) } }
    suspend fun exportJson(): String = context.store.data.first()[key] ?: "[]"
    suspend fun importJson(json: String) {
        val incoming = decode(json)
        context.store.edit { p -> p[key] = encode((decode(p[key]).associateBy { it.id } + incoming.associateBy { it.id }).values.toList()) }
    }
}


/** v1.3.2 S3: a reusable set of clone settings (options, icon style, flags). Never name, package, key or identity seed. */
data class CloneTemplate(val id: String, val name: String, val optionsJson: String?, val styleJson: String?, val flagsJson: String) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("options", optionsJson ?: JSONObject.NULL)
        .put("style", styleJson ?: JSONObject.NULL).put("flags", flagsJson)
    companion object {
        fun fromJson(o: JSONObject) = CloneTemplate(o.getString("id"), o.getString("name"),
            o.optString("options").takeIf { !o.isNull("options") && it.isNotEmpty() },
            o.optString("style").takeIf { !o.isNull("style") && it.isNotEmpty() }, o.optString("flags", "{}"))
    }
}

class TemplateRepository(private val context: Context) {
    private val key = stringPreferencesKey("templates_json")
    val templates: Flow<List<CloneTemplate>> = context.store.data.map { decode(it[key]) }

    private fun decode(s: String?): List<CloneTemplate> = runCatching {
        val a = JSONArray(s ?: "[]"); List(a.length()) { CloneTemplate.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun encode(list: List<CloneTemplate>) = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    suspend fun save(t: CloneTemplate) {
        context.store.edit { p -> p[key] = encode(decode(p[key]).filter { it.id != t.id } + t) }
    }
    suspend fun remove(id: String) { context.store.edit { p -> p[key] = encode(decode(p[key]).filter { it.id != id }) } }
    suspend fun rename(id: String, name: String) { context.store.edit { p -> p[key] = encode(decode(p[key]).map { if (it.id == id) it.copy(name = name) else it }) } }
    suspend fun exportJson(): String = context.store.data.first()[key] ?: "[]"
    suspend fun importJson(json: String) {
        val incoming = decode(json)
        context.store.edit { p -> p[key] = encode((decode(p[key]).associateBy { it.id } + incoming.associateBy { it.id }).values.toList()) }
    }
}
