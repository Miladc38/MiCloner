package com.milad.micloner.ui.clones

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import com.milad.micloner.engine.FolderRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * v1.7.5 #9: automatic folder colour. A colour the user picked always wins; otherwise the folder takes the most
 * vivid colour of its app's icon (Palette, made readable by [FolderRules.normalize]), or, when the icon is grey /
 * white or the folder mixes apps, a stable palette colour chosen by the folder id. Computed once per folder and kept
 * in memory and in the phone's UI preferences, so it never flickers and stays the same after a restart.
 */
internal object FolderAutoColor {
    private val mem = ConcurrentHashMap<String, Int>()
    private const val PREFS_KEY = "folder_auto_colors_v1"

    /** What is known right away (cache or the palette colour), without touching an icon. */
    fun quick(context: Context, id: String): Int = mem[id] ?: prefs(context).getInt(id, 0).takeIf { it != 0 }?.also { mem[id] = it } ?: FolderRules.hashed(id)

    suspend fun resolve(context: Context, id: String, sourcePackage: String?, iconFile: String?): Int {
        mem[id]?.let { return it }
        val p = prefs(context)
        p.getInt(id, 0).takeIf { it != 0 }?.let { mem[id] = it; return it }
        val color = withContext(Dispatchers.Default) {
            val bmp = iconOf(context, sourcePackage, iconFile)
            val swatches = bmp?.let { b ->
                runCatching { Palette.from(b).maximumColorCount(16).generate() }.getOrNull()?.let { pal ->
                    listOfNotNull(pal.vibrantSwatch, pal.darkVibrantSwatch, pal.lightVibrantSwatch, pal.dominantSwatch, pal.mutedSwatch).map { it.rgb }
                }
            }.orEmpty()
            FolderRules.pick(swatches, id)
        }
        mem[id] = color
        // only an icon-based colour is worth remembering (an app that is not installed yet may get its icon later)
        if (bmp(context, sourcePackage, iconFile)) p.edit().putInt(id, color).apply()
        return color
    }

    private fun bmp(context: Context, sourcePackage: String?, iconFile: String?): Boolean =
        sourcePackage != null && (runCatching { context.packageManager.getApplicationInfo(sourcePackage, 0); true }.getOrDefault(false) || iconFile != null)

    private fun iconOf(context: Context, sourcePackage: String?, iconFile: String?): Bitmap? {
        if (sourcePackage == null) return null
        runCatching { context.packageManager.getApplicationIcon(sourcePackage).toBitmap(96, 96) }.getOrNull()?.let { return it }
        return iconFile?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS_KEY, Context.MODE_PRIVATE)
}

/** The colour a folder shows: the user's colour, else its automatic colour. */
@Composable
internal fun folderColorOf(folder: GridEntry.Folder): Int {
    folder.color?.let { return it }
    return autoFolderColor(folder.id, folder.sourcePackage, folder.cells.firstOrNull { it.record.sourcePackage == folder.sourcePackage }?.record?.iconFile)
}

@Composable
internal fun autoFolderColor(id: String, sourcePackage: String?, iconFile: String? = null): Int {
    val context = LocalContext.current
    val c by produceState(FolderAutoColor.quick(context, id), id, sourcePackage) {
        value = FolderAutoColor.resolve(context, id, sourcePackage, iconFile)
    }
    return c
}
