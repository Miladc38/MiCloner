package com.milad.micloner.ui.editor

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import com.milad.micloner.R
import com.milad.micloner.ui.LocalGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

/**
 * v1.4.0 S8: icon packs (ADW / Nova theme intents). Reads the pack's appfilter.xml (res/xml → assets) to map
 * launcher components to drawables, suggests the match for the app being cloned, and lets the user browse all icons.
 */
object IconPacks {
    data class Pack(val pkg: String, val label: String)
    private val ACTIONS = listOf("org.adw.launcher.THEMES", "org.adw.ActivityStarter.THEMES", "com.novalauncher.THEME", "com.teslacoilsw.launcher.THEME")

    fun list(context: Context): List<Pack> {
        val pm = context.packageManager
        return ACTIONS.flatMap { a ->
            runCatching { @Suppress("DEPRECATION") pm.queryIntentActivities(Intent(a), PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
        }.map { it.activityInfo.packageName }.distinct()
            .map { Pack(it, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() }.getOrDefault(it)) }
            .sortedBy { it.label.lowercase() }
    }

    /** component ("pkg/cls") → drawable name, in appfilter order. */
    @SuppressLint("DiscouragedApi")
    fun appFilter(context: Context, pack: String): Map<String, String> {
        val res = runCatching { context.packageManager.getResourcesForApplication(pack) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        fun parse(p: XmlPullParser) {
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && p.name == "item") {
                    val comp = p.getAttributeValue(null, "component") ?: ""
                    val dr = p.getAttributeValue(null, "drawable")
                    val m = Regex("""ComponentInfo\{([^}]+)\}""").find(comp)
                    if (m != null && dr != null) out.putIfAbsent(m.groupValues[1], dr)
                }
                ev = p.next()
            }
        }
        val id = res.getIdentifier("appfilter", "xml", pack)
        if (id != 0) runCatching { parse(res.getXml(id)) }
        if (out.isEmpty()) runCatching {
            res.assets.open("appfilter.xml").use { s ->
                val p = android.util.Xml.newPullParser(); p.setInput(s, null); parse(p)
            }
        }
        return out
    }

    @SuppressLint("DiscouragedApi")
    fun load(context: Context, pack: String, drawable: String, px: Int = 432): Bitmap? = runCatching {
        val res: Resources = context.packageManager.getResourcesForApplication(pack)
        val id = res.getIdentifier(drawable, "drawable", pack).takeIf { it != 0 } ?: res.getIdentifier(drawable, "mipmap", pack)
        if (id == 0) return null
        ResourcesCompat.getDrawable(res, id, null)?.toBitmap(px, px, Bitmap.Config.ARGB_8888)
    }.getOrNull()

    /** The pack's icon for [pkg]'s launcher activity (exact component first, then any entry of that package). */
    fun suggest(context: Context, map: Map<String, String>, pkg: String): String? {
        val launcher = context.packageManager.getLaunchIntentForPackage(pkg)?.component
        launcher?.let { c -> map["${c.packageName}/${c.className}"]?.let { return it } }
        return map.entries.firstOrNull { it.key.substringBefore('/') == pkg }?.value
    }
}

@Composable
fun IconPackDialog(sourcePackage: String, onDismiss: () -> Unit, onPicked: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val settings by graph.settings.settings.collectAsState(null)
    val packs by produceState<List<IconPacks.Pack>?>(null) { value = withContext(Dispatchers.IO) { IconPacks.list(context) } }
    var pack by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(packs, settings?.lastIconPack) {
        if (pack == null) pack = packs?.firstOrNull { it.pkg == settings?.lastIconPack }?.pkg ?: packs?.firstOrNull()?.pkg
    }
    val map by produceState<Map<String, String>?>(null, pack) { value = pack?.let { p -> withContext(Dispatchers.IO) { IconPacks.appFilter(context, p) } } }
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ip_title)) },
        text = {
            Column(Modifier.heightIn(max = 520.dp)) {
                val ps = packs
                when {
                    ps == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    ps.isEmpty() -> Text(stringResource(R.string.ip_none))
                    else -> {
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ps.size) { i -> FilterChip(selected = pack == ps[i].pkg, onClick = { pack = ps[i].pkg }, label = { Text(ps[i].label) }) }
                        }
                        val m = map
                        if (m == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                        else {
                            val suggested = remember(m) { IconPacks.suggest(context, m, sourcePackage) }
                            Text(stringResource(if (suggested != null) R.string.ip_match else R.string.ip_no_match), style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(top = 8.dp))
                            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(stringResource(R.string.ip_search)) },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                            val names = remember(m, query, suggested) {
                                val all = m.values.distinct()
                                val f = if (query.isBlank()) all else all.filter { it.contains(query.trim().lowercase()) }
                                (listOfNotNull(suggested) + f.filter { it != suggested }).take(240)
                            }
                            LazyVerticalGrid(GridCells.Adaptive(64.dp), Modifier.heightIn(max = 340.dp)) {
                                items(names, key = { it }) { n ->
                                    val p = pack!!
                                    val bmp by produceState<Bitmap?>(null, p, n) { value = withContext(Dispatchers.IO) { IconPacks.load(context, p, n, 144) } }
                                    Column(Modifier.padding(4.dp).clip(RoundedCornerShape(14.dp)).clickable {
                                        scope.launch {
                                            val full = withContext(Dispatchers.IO) { IconPacks.load(context, p, n) }
                                            if (full != null) { graph.settings.setLastIconPack(p); onPicked(full) }
                                        }
                                    }.padding(4.dp)) {
                                        bmp?.let { Image(it.asImageBitmap(), n, Modifier.size(52.dp)) } ?: Spacer(Modifier.size(52.dp))
                                        if (n == suggested) Text("★", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
