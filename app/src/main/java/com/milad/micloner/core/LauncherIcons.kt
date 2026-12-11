package com.milad.micloner.core

import android.content.Context
import com.milad.micloner.R

/** v1.5.0 #67 alternative Mi Cloner launcher icons (activity-alias set, TwinnDroid-style; own implementation). */
object LauncherIcons {
    data class Icon(val key: String, val alias: String, val mipmap: Int, val name: Int)

    val ALL = listOf(
        Icon("default", "com.milad.micloner.Launcher", R.mipmap.ic_launcher, R.string.li_default),
        Icon("firouzeh", "com.milad.micloner.LauncherFirouzeh", R.mipmap.ic_launcher_firouzeh, R.string.th_firouzeh),
        Icon("zafaran", "com.milad.micloner.LauncherZafaran", R.mipmap.ic_launcher_zafaran, R.string.th_zafaran),
        Icon("anar", "com.milad.micloner.LauncherAnar", R.mipmap.ic_launcher_anar, R.string.th_anar),
        Icon("jangal", "com.milad.micloner.LauncherJangal", R.mipmap.ic_launcher_jangal, R.string.th_jangal),
        Icon("shab", "com.milad.micloner.LauncherShab", R.mipmap.ic_launcher_shab, R.string.li_shab),
        Icon("porcelain", "com.milad.micloner.LauncherPorcelain", R.mipmap.ic_launcher_porcelain, R.string.li_porcelain),
    )

    fun byKey(k: String) = ALL.firstOrNull { it.key == k } ?: ALL.first()

    /** Enables the chosen alias and disables the rest (a copy inside an old work profile keeps all of them off). */
    fun apply(c: Context, graph: AppGraph, key: String) {
        runCatching { graph.legacyProfile.syncComponents(byKey(key).alias, ALL.map { it.alias }) }
            .onFailure { DiagnosticsLog.event(c, "icon", "launcher icon switch failed: ${it.message}", it) }
    }
}
