package com.milad.micloner.core

import android.content.Context
import com.milad.micloner.R
import org.json.JSONObject

/**
 * v1.5.0 #2 per-app recipes ("Recommended for this app"): assets/recipes.json maps popular apps (exact package
 * names or prefixes) to a set of clone options plus short tips. Applying a recipe only changes the options it names.
 */
data class Recipe(
    val id: String,
    val emoji: String,
    val title: String,
    val summary: String,
    val packages: Set<String>,
    val prefixes: List<String>,
    /** CloneOptions JSON keys → values. */
    val options: JSONObject,
    val tips: List<String>,
) {
    fun matches(pkg: String): Boolean = pkg in packages || prefixes.any { pkg.startsWith(it) }

    /** The options with this recipe's values written over them. */
    fun applyTo(o: CloneOptions): CloneOptions {
        val j = JSONObject(o.toJson())
        options.keys().forEach { k -> j.put(k, options.get(k)) }
        j.put("recipe", id)
        return CloneOptions.fromJson(j.toString()) ?: o
    }

    /** True when every option of the recipe already has its value. */
    fun isApplied(o: CloneOptions): Boolean {
        val j = JSONObject(o.toJson())
        return options.keys().asSequence().all { k -> j.opt(k)?.toString() == options.get(k).toString() }
    }

    /** Human labels (string res) of what the recipe turns on / sets, in recipe order. */
    fun changeLabels(): List<Int> = options.keys().asSequence().mapNotNull { k ->
        val v = options.get(k)
        if (v == false && k !in KEEP_WHEN_FALSE) null else LABELS[k]?.let { res -> if (k == "battery") batteryRes(v.toString()) ?: res else res }
    }.toList()

    companion object {
        private val LABELS = mapOf(
            "battery" to R.string.battery_title, "keepDataOnUninstall" to R.string.opt_keep_data, "noBootStart" to R.string.opt_no_boot,
            "shareMenu" to R.string.opt_share_menu, "appShortcuts" to R.string.opt_app_shortcuts, "analyticsOff" to R.string.opt_analytics_off,
            "hideOtherApps" to R.string.opt_hide_other_apps, "noAutofill" to R.string.opt_no_autofill, "hideRecentsPreview" to R.string.opt_hide_recents_preview,
            "clearNotifsOnExit" to R.string.opt_clear_notifs, "keepScreenOn" to R.string.opt_keep_screen_on, "fullscreen" to R.string.opt_fullscreen,
            "cutout" to R.string.opt_cutout, "dropAbis" to R.string.opt_drop_abis, "incognito" to R.string.opt_incognito,
            "noScreenshots" to R.string.opt_no_screenshots, "privateComponents" to R.string.opt_private_components,
            "spoofAndroidId" to R.string.opt_spoof_android_id, "hideDevOptions" to R.string.opt_hide_dev_options,
            "hideVpn" to R.string.opt_hide_vpn, "hideMockLocation" to R.string.opt_hide_mock_location,
            "spoofInstaller" to R.string.opt_spoof_installer, "hideAccessibility" to R.string.opt_hide_accessibility,
            "fakeBattery" to R.string.opt_fake_battery, "disableSentry" to R.string.opt_disable_sentry,
            "blockWakeLocks" to R.string.opt_block_wakelocks, "disableVibration" to R.string.opt_disable_vibration,
            "disableAudioFocus" to R.string.opt_disable_audio_focus, "exitTimerMinutes" to R.string.opt_exit_timer,
            "manifestOnly" to R.string.method_manifest_only, "noRelayoutOnRotate" to R.string.opt_no_relayout_rotate,
            "trustUserCa" to R.string.opt_trust_user_ca, "clearWebCookiesOnExit" to R.string.opt_clear_web_cookies,
            "blockPlayStore" to R.string.opt_block_play_store,
        )
        private val KEEP_WHEN_FALSE = emptySet<String>()
        private fun batteryRes(v: String) = when (v) { "unrestricted" -> R.string.rcp_battery_unrestricted; "optimized" -> R.string.rcp_battery_optimized; "restricted" -> R.string.rcp_battery_restricted; else -> null }

        @Volatile private var cache: Pair<String, List<Recipe>>? = null

        /** Recipes in the app's language ("fa" or English). */
        fun all(context: Context): List<Recipe> {
            val lang = if (context.resources.configuration.locales[0].language == "fa") "fa" else "en"
            cache?.let { if (it.first == lang) return it.second }
            val list = runCatching {
                val root = JSONObject(context.assets.open("recipes.json").bufferedReader().use { it.readText() })
                parse(root, lang)
            }.getOrDefault(emptyList())
            cache = lang to list
            return list
        }

        fun parse(root: JSONObject, lang: String): List<Recipe> {
            val a = root.getJSONArray("recipes")
            fun JSONObject.loc(k: String) = optJSONObject(k)?.let { it.optString(lang).ifEmpty { it.optString("en") } } ?: ""
            return List(a.length()) { i ->
                val o = a.getJSONObject(i)
                val pk = o.optJSONArray("packages"); val pf = o.optJSONArray("prefixes"); val tp = o.optJSONArray("tips")
                Recipe(
                    id = o.getString("id"), emoji = o.optString("emoji"), title = o.loc("title"), summary = o.loc("summary"),
                    packages = if (pk == null) emptySet() else List(pk.length()) { pk.getString(it) }.toSet(),
                    prefixes = if (pf == null) emptyList() else List(pf.length()) { pf.getString(it) },
                    options = o.optJSONObject("options") ?: JSONObject(),
                    tips = if (tp == null) emptyList() else List(tp.length()) { tp.getJSONObject(it).let { t -> t.optString(lang).ifEmpty { t.optString("en") } } },
                )
            }
        }

        fun forPackage(context: Context, pkg: String): Recipe? = all(context).firstOrNull { it.matches(pkg) }
    }
}
