package com.milad.micloner.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * v1.5.0 settings (SharedPreferences "v150", exposed as StateFlows for Compose). Kept apart from the DataStore
 * AppSettings so older backups/imports are untouched; [exportJson]/[importJson] carry them in .micloner backups.
 */
class V150Prefs(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("v150", Context.MODE_PRIVATE)

    private fun bool(k: String, d: Boolean) = MutableStateFlow(p.getBoolean(k, d))
    private fun str(k: String, d: String) = MutableStateFlow(p.getString(k, d) ?: d)

    /** #89 root channel (default off). */
    private val _root = bool("root", false)
    val root: StateFlow<Boolean> = _root.asStateFlow()
    fun setRoot(v: Boolean) { p.edit().putBoolean("root", v).apply(); _root.value = v }

    /** #70 in-app text size, 0.85 … 1.40 (1.0 = phone setting). */
    private val _textScale = MutableStateFlow(p.getFloat("textScale", 1f))
    val textScale: StateFlow<Float> = _textScale.asStateFlow()
    fun setTextScale(v: Float) { val c = v.coerceIn(0.85f, 1.4f); p.edit().putFloat("textScale", c).apply(); _textScale.value = c }

    /** #69 active theme: a built-in preset id or "my:<id>". */
    private val _theme = str("theme", "ayineh")
    val theme: StateFlow<String> = _theme.asStateFlow()
    fun setTheme(v: String) { p.edit().putString("theme", v).apply(); _theme.value = v }

    /** #69 "My themes" (JSON array owned by ui.theme.ThemePresets). */
    private val _myThemes = str("myThemes", "[]")
    val myThemes: StateFlow<String> = _myThemes.asStateFlow()
    fun setMyThemes(json: String) { p.edit().putString("myThemes", json).apply(); _myThemes.value = json }

    /** #67 launcher icon alias suffix ("default", "firouzeh", …). */
    private val _icon = str("launcherIcon", "default")
    val launcherIcon: StateFlow<String> = _icon.asStateFlow()
    fun setLauncherIcon(v: String) { p.edit().putString("launcherIcon", v).apply(); _icon.value = v }

    /** #68 Home: dashboard update card — "Close" remembers this exact set; "Remind me later" snoozes until a time. */
    private val _dismissed = MutableStateFlow(p.getStringSet("updDismissed", emptySet())!!.toSet())
    val updatesDismissed: StateFlow<Set<String>> = _dismissed.asStateFlow()
    fun dismissUpdates(keys: Set<String>) { p.edit().putStringSet("updDismissed", keys).apply(); _dismissed.value = keys }
    private val _snooze = MutableStateFlow(p.getLong("updSnooze", 0L))
    val updatesSnoozedUntil: StateFlow<Long> = _snooze.asStateFlow()
    fun snoozeUpdates(until: Long) { p.edit().putLong("updSnooze", until).apply(); _snooze.value = until }

    /** #68 which tab opens first ("apps" keeps the 1.4 behaviour). */
    private val _start = str("startTab", "apps")
    val startTab: StateFlow<String> = _start.asStateFlow()
    fun setStartTab(v: String) { p.edit().putString("startTab", v).apply(); _start.value = v }

    /** #58 backup compression: "zstd" (default) or "gzip" (readable by Mi Cloner 1.2–1.4). */
    private val _comp = str("backupCompression", "zstd")
    val backupCompression: StateFlow<String> = _comp.asStateFlow()
    fun setBackupCompression(v: String) { p.edit().putString("backupCompression", v).apply(); _comp.value = v }

    /**
     * #59 password protection for backups: "argon2id" or "pbkdf2" (readable by Mi Cloner 1.2–1.4).
     * v2.0.0: Argon2id (and zstd above) are the defaults on a fresh install; a choice the user saved is kept as it is.
     */
    private val _kdf = str("backupKdf", "argon2id")
    val backupKdf: StateFlow<String> = _kdf.asStateFlow()
    fun setBackupKdf(v: String) { p.edit().putString("backupKdf", v).apply(); _kdf.value = v }

    /** #65 default clone-name template for quick / batch clones ("{app}" = 1.4 behaviour). */
    private val _nameTpl = str("nameTemplate", "{app}")
    val nameTemplate: StateFlow<String> = _nameTpl.asStateFlow()
    fun setNameTemplate(v: String) { val t = v.take(60).ifBlank { "{app}" }; p.edit().putString("nameTemplate", t).apply(); _nameTpl.value = t }

    // ---- v2.0.0 layout style ("environment"): every value is applied app-wide at once (live preview) ----------------

    /** Apps screen: "grid" (icons, default) or "list" (Morphe-style cards with name, package and version). */
    private val _appsLayout = str("appsLayout", "grid")
    val appsLayout: StateFlow<String> = _appsLayout.asStateFlow()
    fun setAppsLayout(v: String) { p.edit().putString("appsLayout", v).apply(); _appsLayout.value = v }

    /** Spacing: "compact", "comfortable" (default) or "roomy". */
    private val _density = str("uiDensity", "comfortable")
    val density: StateFlow<String> = _density.asStateFlow()
    fun setDensity(v: String) { p.edit().putString("uiDensity", v).apply(); _density.value = v }

    /** Corners: "round" (default), "soft" or "sharp" — on top of the theme's own corner setting. */
    private val _corners = str("uiCorners", "round")
    val corners: StateFlow<String> = _corners.asStateFlow()
    fun setCorners(v: String) { p.edit().putString("uiCorners", v).apply(); _corners.value = v }

    /** Cards: "tonal" (filled, default), "outlined" or "elevated". */
    private val _cards = str("uiCards", "tonal")
    val cards: StateFlow<String> = _cards.asStateFlow()
    fun setCards(v: String) { p.edit().putString("uiCards", v).apply(); _cards.value = v }

    // ---- v2.1.0 readability & motion, Clones order, backup reminder ---------------------------------------------

    /**
     * Contrast: "system" (default — follows Android 14+'s Settings → Accessibility → Contrast; Standard on older phones),
     * "standard", "medium" or "high". Applied to every theme, including the phone's wallpaper colours.
     */
    private val _contrast = str("uiContrast", "system")
    val contrast: StateFlow<String> = _contrast.asStateFlow()
    fun setContrast(v: String) { p.edit().putString("uiContrast", v).apply(); _contrast.value = v }

    /** Motion of buttons, switches and sheets: "expressive" (springy, default) or "standard" (calmer). */
    private val _motion = str("uiMotion", "expressive")
    val motion: StateFlow<String> = _motion.asStateFlow()
    fun setMotion(v: String) { p.edit().putString("uiMotion", v).apply(); _motion.value = v }

    /** App font: "vazirmatn" (default) or "system" (the phone's own font). */
    private val _font = str("uiFont", "vazirmatn")
    val font: StateFlow<String> = _font.asStateFlow()
    fun setFont(v: String) { p.edit().putString("uiFont", v).apply(); _font.value = v }

    /** v2.3.0 soft drifting bubbles behind every main screen (on by default). */
    private val _bubbles = bool("uiBubbles", true)
    val bubbles: StateFlow<Boolean> = _bubbles.asStateFlow()
    fun setBubbles(v: Boolean) { p.edit().putBoolean("uiBubbles", v).apply(); _bubbles.value = v }

    /** v2.3.0 how visible the bubbles are: "normal" (default) or "low". */
    private val _bubbleLevel = str("uiBubbleLevel", "normal")
    val bubbleLevel: StateFlow<String> = _bubbleLevel.asStateFlow()
    fun setBubbleLevel(v: String) { p.edit().putString("uiBubbleLevel", v).apply(); _bubbleLevel.value = v }

    /** Clones tab: reverse the chosen order (Z→A, oldest first …). */
    private val _cloneSortDesc = bool("cloneSortDesc", false)
    val cloneSortDesc: StateFlow<Boolean> = _cloneSortDesc.asStateFlow()
    fun setCloneSortDesc(v: Boolean) { p.edit().putBoolean("cloneSortDesc", v).apply(); _cloneSortDesc.value = v }

    /** Time of the last successful .micloner backup made on this phone (0 = none yet). Not carried in backups. */
    private val _lastBackup = MutableStateFlow(p.getLong("lastBackupAt", 0L))
    val lastBackupAt: StateFlow<Long> = _lastBackup.asStateFlow()
    fun setLastBackupAt(v: Long) { p.edit().putLong("lastBackupAt", v).apply(); _lastBackup.value = v }

    /** Home backup reminder: "Later" hides it until this time. Not carried in backups. */
    private val _backupNudge = MutableStateFlow(p.getLong("backupNudgeUntil", 0L))
    val backupNudgeUntil: StateFlow<Long> = _backupNudge.asStateFlow()
    fun snoozeBackupNudge(until: Long) { p.edit().putLong("backupNudgeUntil", until).apply(); _backupNudge.value = until }

    fun exportJson(): String = org.json.JSONObject()
        .put("textScale", _textScale.value.toDouble()).put("theme", _theme.value).put("myThemes", _myThemes.value)
        .put("launcherIcon", _icon.value).put("startTab", _start.value)
        .put("backupCompression", _comp.value).put("backupKdf", _kdf.value).put("nameTemplate", _nameTpl.value)
        .put("appsLayout", _appsLayout.value).put("uiDensity", _density.value).put("uiCorners", _corners.value).put("uiCards", _cards.value)
        .put("uiContrast", _contrast.value).put("uiMotion", _motion.value).put("uiFont", _font.value).put("cloneSortDesc", _cloneSortDesc.value)
        .put("uiBubbles", _bubbles.value).put("uiBubbleLevel", _bubbleLevel.value).toString()

    fun importJson(json: String) {
        val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return
        if (o.has("textScale")) setTextScale(o.optDouble("textScale", 1.0).toFloat())
        if (o.has("theme")) setTheme(o.optString("theme", "ayineh"))
        if (o.has("myThemes")) setMyThemes(o.optString("myThemes", "[]"))
        if (o.has("startTab")) setStartTab(o.optString("startTab", "apps"))
        if (o.has("backupCompression")) setBackupCompression(o.optString("backupCompression", "zstd"))
        if (o.has("backupKdf")) setBackupKdf(o.optString("backupKdf", "argon2id"))
        if (o.has("nameTemplate")) setNameTemplate(o.optString("nameTemplate", "{app}"))
        if (o.has("launcherIcon")) setLauncherIcon(o.optString("launcherIcon", "default"))
        if (o.has("appsLayout")) setAppsLayout(o.optString("appsLayout", "grid"))
        if (o.has("uiDensity")) setDensity(o.optString("uiDensity", "comfortable"))
        if (o.has("uiCorners")) setCorners(o.optString("uiCorners", "round"))
        if (o.has("uiCards")) setCards(o.optString("uiCards", "tonal"))
        if (o.has("uiContrast")) setContrast(o.optString("uiContrast", "system"))
        if (o.has("uiMotion")) setMotion(o.optString("uiMotion", "expressive"))
        if (o.has("uiFont")) setFont(o.optString("uiFont", "vazirmatn"))
        if (o.has("cloneSortDesc")) setCloneSortDesc(o.optBoolean("cloneSortDesc", false))
        if (o.has("uiBubbles")) setBubbles(o.optBoolean("uiBubbles", true))
        if (o.has("uiBubbleLevel")) setBubbleLevel(o.optString("uiBubbleLevel", "normal"))
    }
}
