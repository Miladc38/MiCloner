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

    /** #59 password protection for backups: "pbkdf2" (default, compatible) or "argon2id". */
    private val _kdf = str("backupKdf", "pbkdf2")
    val backupKdf: StateFlow<String> = _kdf.asStateFlow()
    fun setBackupKdf(v: String) { p.edit().putString("backupKdf", v).apply(); _kdf.value = v }

    /** #65 default clone-name template for quick / batch clones ("{app}" = 1.4 behaviour). */
    private val _nameTpl = str("nameTemplate", "{app}")
    val nameTemplate: StateFlow<String> = _nameTpl.asStateFlow()
    fun setNameTemplate(v: String) { val t = v.take(60).ifBlank { "{app}" }; p.edit().putString("nameTemplate", t).apply(); _nameTpl.value = t }

    fun exportJson(): String = org.json.JSONObject()
        .put("textScale", _textScale.value.toDouble()).put("theme", _theme.value).put("myThemes", _myThemes.value)
        .put("launcherIcon", _icon.value).put("startTab", _start.value)
        .put("backupCompression", _comp.value).put("backupKdf", _kdf.value).put("nameTemplate", _nameTpl.value).toString()

    fun importJson(json: String) {
        val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return
        if (o.has("textScale")) setTextScale(o.optDouble("textScale", 1.0).toFloat())
        if (o.has("theme")) setTheme(o.optString("theme", "ayineh"))
        if (o.has("myThemes")) setMyThemes(o.optString("myThemes", "[]"))
        if (o.has("startTab")) setStartTab(o.optString("startTab", "apps"))
        if (o.has("backupCompression")) setBackupCompression(o.optString("backupCompression", "zstd"))
        if (o.has("backupKdf")) setBackupKdf(o.optString("backupKdf", "pbkdf2"))
        if (o.has("nameTemplate")) setNameTemplate(o.optString("nameTemplate", "{app}"))
        if (o.has("launcherIcon")) setLauncherIcon(o.optString("launcherIcon", "default"))
    }
}
