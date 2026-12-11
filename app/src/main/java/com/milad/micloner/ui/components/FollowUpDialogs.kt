package com.milad.micloner.ui.components

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.milad.micloner.R

/** v1.7.5 #12: no fingerprint / face on this phone yet — the option stays off; one tap opens the phone's setup. */
@Composable
fun BiometricUnavailableDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_fingerprint), null) },
        title = { Text(stringResource(R.string.fu_bio_none_title)) },
        text = { Text(stringResource(R.string.fu_bio_none_body), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(shape = CircleShape, onClick = {
                onDismiss()
                val i = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_BIOMETRIC_ENROLL) else Intent(Settings.ACTION_SECURITY_SETTINGS)
                runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }) { Text(stringResource(R.string.fu_open_settings)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * v1.7.5 #12: "This change needs a quick rebuild" — nothing is saved here. Continue opens the editor with the
 * change; it counts only when that rebuild is installed (Back in the editor leaves the clone as it is).
 */
@Composable
fun NeedsRebuildDialog(title: String, body: String, onDismiss: () -> Unit, onContinue: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_refresh), null) },
        title = { Text(title) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { Button(shape = CircleShape, onClick = onContinue) { Text(stringResource(R.string.fu_rebuild_continue)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
