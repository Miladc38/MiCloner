package com.milad.micloner.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import kotlinx.coroutines.flow.MutableStateFlow

/** v1.3.1 S4: "What's new" — shown once after an update, and from Settings → About. No network. */
object WhatsNew {
    const val VERSION = 27
    val open = MutableStateFlow(false)

    /** true once per update (not on a fresh install). */
    fun shouldShow(context: Context): Boolean = runCatching {
        val prefs = context.getSharedPreferences("boot", Context.MODE_PRIVATE)
        val seen = prefs.getInt("changelog_seen", 0)
        if (seen >= VERSION) return false
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        val updated = pi.firstInstallTime != pi.lastUpdateTime
        if (!updated) { markSeen(context); false } else true
    }.getOrDefault(false)

    fun markSeen(context: Context) {
        context.getSharedPreferences("boot", Context.MODE_PRIVATE).edit().putInt("changelog_seen", VERSION).apply()
    }

    private val ITEMS = listOf(
        R.string.wn_210_1, R.string.wn_210_2, R.string.wn_210_3, R.string.wn_210_4,
        R.string.wn_210_5, R.string.wn_210_6, R.string.wn_210_7,
    )

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Sheet(onDismiss: () -> Unit) {
        val c = MaterialTheme.colorScheme
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surfaceContainerLow) {
            Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 20.dp)) {
                Text(stringResource(R.string.wn_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                Text("2.1.0", style = MaterialTheme.typography.labelLarge, color = c.primary)
                Spacer(Modifier.height(12.dp))
                ITEMS.forEach { id ->
                    Row(Modifier.padding(vertical = 5.dp)) {
                        Text("•", color = c.tertiary, style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(id), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Button(onClick = onDismiss, shape = CircleShape, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.compat_ok)) }
            }
        }
    }
}
