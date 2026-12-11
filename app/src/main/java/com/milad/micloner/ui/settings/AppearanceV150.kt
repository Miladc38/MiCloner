package com.milad.micloner.ui.settings

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import com.milad.micloner.R
import com.milad.micloner.core.LauncherIcons
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.SectionCard

/** v1.5.0 #67: pick Mi Cloner's own home-screen icon. */
@Composable
fun LauncherIconCard() {
    val graph = LocalGraph.current
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val current by graph.v150.launcherIcon.collectAsState()
    SectionCard(stringResource(R.string.li_title), icon = R.drawable.ms_apps) {
        Text(stringResource(R.string.li_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(LauncherIcons.ALL, key = { it.key }) { ic ->
                val sel = ic.key == current
                val scale by animateFloatAsState(if (sel) 1.08f else 0.92f, spring(dampingRatio = 0.45f, stiffness = 500f), label = "li")
                Column(Modifier.width(68.dp).clickable {
                    if (!sel) {
                        graph.v150.setLauncherIcon(ic.key)
                        LauncherIcons.apply(ctx, graph, ic.key)
                        Toast.makeText(ctx, R.string.li_changed, Toast.LENGTH_LONG).show()
                    }
                }, horizontalAlignment = Alignment.CenterHorizontally) {
                    val d = remember(ic.key) { ContextCompat.getDrawable(ctx, ic.mipmap) }
                    Box(Modifier.size(60.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                        .border(if (sel) 3.dp else 0.dp, c.primary, RoundedCornerShape(22.dp)).padding(4.dp)) {
                        Image(rememberDrawablePainter(d), null, Modifier.size(52.dp).clip(RoundedCornerShape(18.dp)))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(ic.name), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (sel) c.primary else c.onSurfaceVariant)
                }
            }
        }
    }
}

/** v1.5.0 #68: which page opens first — Home dashboard or Apps (the 1.4 behaviour, default). */
@Composable
fun StartPageCard() {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val start by graph.v150.startTab.collectAsState()
    SectionCard(stringResource(R.string.sp_title), icon = R.drawable.ms_home) {
        Text(stringResource(R.string.sp_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        val opts = listOf("home" to R.string.nav_home, "apps" to R.string.nav_apps)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            opts.forEachIndexed { i, (k, res) ->
                SegmentedButton(selected = start == k, onClick = { graph.v150.setStartTab(k) }, shape = SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(stringResource(res)) }
            }
        }
    }
}
