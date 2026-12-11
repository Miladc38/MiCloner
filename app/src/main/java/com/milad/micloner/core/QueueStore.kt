package com.milad.micloner.core

import com.milad.micloner.engine.ManifestTweaks
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Saves the remaining clone queue as JSON so a large batch can resume after the process was killed. */
object QueueStore {
    fun save(file: File, dir: File, kind: BatchKind, list: List<CloneParams>) {
        val icons = File(dir, "icons").apply { mkdirs() }
        val arr = JSONArray()
        for (p in list) {
            val iconFile = p.iconFile ?: p.icon?.let { bmp ->
                File(icons, "${p.clonePackage}.png").also { f -> if (!f.isFile) f.writeBytes(IconRenderer.toPng(bmp)) }
            }
            arr.put(JSONObject().apply {
                put("sourcePackage", p.sourcePackage); put("sourceLabel", p.sourceLabel)
                put("sourceApks", JSONArray(p.sourceApks.map { it.path }))
                put("sourceVersionCode", p.sourceVersionCode); put("sourceVersionName", p.sourceVersionName ?: JSONObject.NULL)
                put("clonePackage", p.clonePackage); put("index", p.index); put("label", p.label)
                put("removedPermissions", JSONArray(p.removedPermissions.toList()))
                put("disableBackup", p.tweaks.disableBackup); put("stripDebuggable", p.tweaks.stripDebuggable)
                put("excludeFromRecents", p.tweaks.excludeFromRecents)
                put("forceOrientation", p.tweaks.forceOrientation ?: JSONObject.NULL)
                put("resizeable", p.tweaks.resizeable ?: JSONObject.NULL)
                put("fromFile", p.fromFile); put("isUpdate", p.isUpdate)
                put("groupId", p.groupId ?: JSONObject.NULL); put("lock", p.lock ?: JSONObject.NULL)
                put("styleJson", p.styleJson ?: JSONObject.NULL); put("dataHelper", p.dataHelper)
                put("iconBase", p.iconBase?.path ?: JSONObject.NULL); put("iconFile", iconFile?.path ?: JSONObject.NULL)
                put("linkMode", p.tweaks.linkMode); put("compatName", p.compatName); put("deepRewrite", p.deepRewrite)
                put("ownKey", p.ownKey); put("keyId", p.keyId ?: JSONObject.NULL)
                put("identityJson", p.identityJson ?: JSONObject.NULL); put("profileBrand", p.profileBrand ?: JSONObject.NULL)
                put("profileModel", p.profileModel ?: JSONObject.NULL); put("patchNativeLibs", p.patchNativeLibs)
                put("options", p.options.toJson())
            })
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONObject().put("kind", kind.name).put("items", arr).toString())
        tmp.renameTo(file)
    }

    fun load(file: File): Pair<BatchKind, List<CloneParams>>? {
        if (!file.isFile) return null
        val o = JSONObject(file.readText())
        val kind = runCatching { BatchKind.valueOf(o.getString("kind")) }.getOrDefault(BatchKind.CREATE)
        val a = o.getJSONArray("items")
        fun JSONObject.str(k: String) = if (isNull(k) || !has(k)) null else getString(k)
        val list = List(a.length()) { i ->
            val j = a.getJSONObject(i)
            CloneParams(
                sourcePackage = j.getString("sourcePackage"), sourceLabel = j.getString("sourceLabel"),
                sourceApks = j.getJSONArray("sourceApks").let { arr -> List(arr.length()) { File(arr.getString(it)) } },
                sourceVersionCode = j.optLong("sourceVersionCode"), sourceVersionName = j.str("sourceVersionName"),
                clonePackage = j.getString("clonePackage"), index = j.getInt("index"), label = j.getString("label"),
                icon = null,
                removedPermissions = j.getJSONArray("removedPermissions").let { arr -> List(arr.length()) { arr.getString(it) }.toSet() },
                tweaks = ManifestTweaks(
                    disableBackup = j.optBoolean("disableBackup"), stripDebuggable = j.optBoolean("stripDebuggable", true),
                    excludeFromRecents = j.optBoolean("excludeFromRecents"),
                    forceOrientation = if (j.isNull("forceOrientation")) null else j.getInt("forceOrientation"),
                    resizeable = if (j.isNull("resizeable")) null else j.getBoolean("resizeable"),
                    linkMode = j.optInt("linkMode", 0),
                ),
                fromFile = j.optBoolean("fromFile"), isUpdate = j.optBoolean("isUpdate"),
                groupId = j.str("groupId"), lock = j.str("lock"), styleJson = j.str("styleJson"),
                dataHelper = j.optBoolean("dataHelper", true),
                iconBase = j.str("iconBase")?.let { File(it) }, iconFile = j.str("iconFile")?.let { File(it) },
                compatName = j.optBoolean("compatName"), deepRewrite = j.optBoolean("deepRewrite"),
                ownKey = j.optBoolean("ownKey"), keyId = j.str("keyId"),
                identityJson = j.str("identityJson"), profileBrand = j.str("profileBrand"), profileModel = j.str("profileModel"),
                patchNativeLibs = j.optBoolean("patchNativeLibs"),
                options = CloneOptions.fromJson(j.str("options")) ?: CloneOptions.LEGACY,
            )
        }
        return if (list.isEmpty()) null else kind to list
    }
}
