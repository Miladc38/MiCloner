package com.milad.micloner.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.ui.LocalGraph
import kotlinx.coroutines.launch

/**
 * v1.4.0 S17: one-time first-run hint. Dismissed hints are remembered (settings.hintsSeen);
 * Settings → Advanced → "Show hints again" brings them back. Announced politely to TalkBack.
 */
@Composable
fun FirstRunHint(id: String, text: Int, modifier: Modifier = Modifier) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val settings by graph.settings.settings.collectAsState(null)
    val s = settings ?: return
    val c = MaterialTheme.colorScheme
    AnimatedVisibility(id !in s.hintsSeen, modifier = modifier) {
        Surface(color = c.secondaryContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ms_tips_and_updates), null, tint = c.onSecondaryContainer, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(text), style = MaterialTheme.typography.bodyMedium, color = c.onSecondaryContainer,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                IconButton(onClick = { scope.launch { graph.settings.markHint(id) } }) {
                    Icon(painterResource(R.drawable.ms_close), stringResource(R.string.hint_dismiss), tint = c.onSecondaryContainer)
                }
            }
        }
    }
}
