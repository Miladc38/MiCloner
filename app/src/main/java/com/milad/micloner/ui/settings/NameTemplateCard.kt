package com.milad.micloner.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.engine.NameTemplate
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.SectionCard

/** v1.5.0 #65: default name for quick and batch clones, with placeholders and a live example. */
@Composable
fun NameTemplateCard() {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val saved by graph.v150.nameTemplate.collectAsState()
    var t by remember(saved) { mutableStateOf(saved) }
    SectionCard(stringResource(R.string.nt_title), icon = R.drawable.ms_text_fields) {
        Text(stringResource(R.string.nt_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(t, { t = it.take(60); graph.v150.setNameTemplate(t) }, singleLine = true, shape = MaterialTheme.shapes.medium,
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr), modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.nt_field)) })
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(NameTemplate.PRESETS) { p -> FilterChip(t == p, { t = p; graph.v150.setNameTemplate(p) }, label = { Text(p, style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr)) }, shape = CircleShape) }
        }
        Spacer(Modifier.height(8.dp))
        val example = NameTemplate.render(t, com.milad.micloner.core.nameVars("Telegram", 2, "11.5", tag = stringResource(R.string.nt_example_tag), group = stringResource(R.string.nt_example_group)))
        Text(stringResource(R.string.nt_example, example), style = MaterialTheme.typography.bodyMedium, color = c.onSurface,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHighest).padding(12.dp))
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.nt_keys), style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr), color = c.onSurfaceVariant)
    }
}
