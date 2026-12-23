package com.milad.micloner.ui.progress

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.BuildProgress

internal fun errorTitleRes(code: String?): Int = when (code) {
    "key" -> R.string.err_key
    "key_missing" -> R.string.err_key_missing
    "source" -> R.string.err_source
    "engine_bad_input" -> R.string.err_engine_bad_input
    "engine_parse" -> R.string.err_engine_parse
    "engine_patch" -> R.string.err_engine_patch
    "engine_sign" -> R.string.err_engine_sign
    "engine_io" -> R.string.err_engine_io
    "engine_storage" -> R.string.err_engine_storage
    "engine_memory" -> R.string.err_engine_memory
    "engine_cancelled" -> R.string.err_engine_cancelled
    "install_conflicting_provider" -> R.string.err_install_conflicting_provider
    "install_duplicate_permission" -> R.string.err_install_duplicate_permission
    "install_update_incompatible" -> R.string.err_install_update_incompatible
    "install_deprecated_sdk" -> R.string.err_install_deprecated_sdk
    "install_storage" -> R.string.err_install_storage
    "install_aborted" -> R.string.err_install_aborted
    "install_blocked" -> R.string.err_install_blocked
    "install_incompatible" -> R.string.err_install_incompatible
    "install_conflict" -> R.string.err_install_conflict
    "install_invalid" -> R.string.err_install_invalid
    else -> R.string.err_install_failure
}

@Composable
internal fun ErrorCard(code: String?, detail: String?, needBytes: Long = 0L, freeBytes: Long = 0L) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val res = errorTitleRes(code)
    val storage = code == "engine_storage" || code == "install_storage"
    // v2.2.0 what to do about it, in words (the raw detail stays behind "Details")
    val advice = when {
        code == "engine_storage" && needBytes > 0 && freeBytes > 0 ->
            stringResource(R.string.err_storage_detail, BuildProgress.size(context, needBytes), BuildProgress.size(context, freeBytes))
        storage -> stringResource(R.string.err_storage_generic)
        code == "engine_memory" -> stringResource(R.string.err_memory_detail)
        else -> null
    }
    Surface(color = c.errorContainer, contentColor = c.onErrorContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ms_warning), null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(res), style = MaterialTheme.typography.titleSmall)
            }
            if (advice != null) {
                Spacer(Modifier.height(8.dp))
                Text(advice, style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (storage) {
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) { Text(stringResource(R.string.free_up_space)) }
                }
                if (!detail.isNullOrBlank()) TextButton(onClick = { expanded = !expanded }) { Text(stringResource(R.string.details)) }
            }
            if (!detail.isNullOrBlank()) {
                AnimatedVisibility(expanded) {
                    Text(detail, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
                }
            }
        }
    }
}
