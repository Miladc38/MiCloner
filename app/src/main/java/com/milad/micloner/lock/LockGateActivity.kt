package com.milad.micloner.lock

import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.milad.micloner.MiClonerApp
import com.milad.micloner.R
import com.milad.micloner.core.LockShortcuts
import com.milad.micloner.core.PinHash
import com.milad.micloner.data.AppSettings
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.PinPad
import com.milad.micloner.ui.theme.MiClonerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Entry point of a locked clone (its pinned home-screen shortcut). Asks for biometrics / screen lock or the
 * Mi Cloner PIN, then starts the clone's hidden launcher activity by explicit component.
 */
class LockGateActivity : AppCompatActivity() {
    private var showPin by mutableStateOf(false)
    private var record by mutableStateOf<CloneRecord?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as MiClonerApp).graph
        val pkg = intent.getStringExtra(EXTRA_PKG)
        if (pkg == null) { finish(); return }
        setContent {
            val settings by graph.settings.settings.collectAsStateWithLifecycle(AppSettings())
            // v2.1.0: the lock screen follows the chosen theme, text size, corners, contrast and font like the rest of the app
            val themeId by graph.v150.theme.collectAsStateWithLifecycle()
            val myThemes by graph.v150.myThemes.collectAsStateWithLifecycle()
            val textScale by graph.v150.textScale.collectAsStateWithLifecycle()
            val corners by graph.v150.corners.collectAsStateWithLifecycle()
            val contrast by graph.v150.contrast.collectAsStateWithLifecycle()
            val motion by graph.v150.motion.collectAsStateWithLifecycle()
            val font by graph.v150.font.collectAsStateWithLifecycle()
            MiClonerTheme(settings, themeId, myThemes, textScale, com.milad.micloner.ui.theme.MiLayout(corners = corners),
                com.milad.micloner.ui.theme.MiAppearance(contrast, motion, font)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    val enter = remember { Animatable(0f) }
                    LaunchedEffect(showPin) { if (showPin) enter.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 380f)) }
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f * enter.value))
                            .clickable(remember { MutableInteractionSource() }, null) { finish() },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        val r = record
                        if (showPin && r != null) {
                            var error by remember { mutableStateOf<String?>(null) }
                            val wrongText = stringResource(R.string.lock_wrong_pin)
                            Column(
                                Modifier.fillMaxWidth()
                                    .graphicsLayer { translationY = (1f - enter.value) * 400.dp.toPx() }
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                                    .clickable(remember { MutableInteractionSource() }, null) {}
                                    .navigationBarsPadding().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                AppIcon(r.clonePackage, 64.dp)
                                Spacer(Modifier.height(12.dp))
                                PinPad(
                                    title = r.label,
                                    subtitle = stringResource(R.string.lock_enter_pin),
                                    error = error,
                                    onSubmit = { p ->
                                        val ok = PinHash.verify(p, settings.lockPin)
                                        if (ok) launchClone(r.clonePackage) else error = wrongText
                                        ok
                                    },
                                )
                                if (r.lock == CloneRecord.LOCK_BIOMETRIC) {
                                    TextButton(onClick = { showPin = false; biometric(r) }) { Text(stringResource(R.string.lock_use_biometric)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        lifecycleScope.launch {
            val r = graph.clones.clones.first().firstOrNull { it.clonePackage == pkg }
            val pin = graph.settings.settings.first().lockPin
            when {
                r == null || !r.locked -> launchClone(pkg)
                r.lock == CloneRecord.LOCK_PIN && pin != null -> { record = r; showPin = true }
                r.lock == CloneRecord.LOCK_BIOMETRIC && canBiometric() -> { record = r; biometric(r) }
                pin != null -> { record = r; showPin = true }
                else -> {
                    Toast.makeText(this@LockGateActivity, R.string.lock_no_method, Toast.LENGTH_LONG).show()
                    launchClone(pkg)
                }
            }
        }
    }

    private fun canBiometric(): Boolean =
        BiometricManager.from(this).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    private fun biometric(r: CloneRecord) {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = launchClone(r.clonePackage)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // Fall back to the Mi Cloner PIN when one exists; otherwise just close.
                lifecycleScope.launch {
                    val app = application as MiClonerApp
                    if (app.graph.settings.settings.first().lockPin != null) showPin = true else finish()
                }
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.lock_prompt_title, r.label))
            .setSubtitle(getString(R.string.lock_prompt_sub))
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(info)
    }

    private fun launchClone(pkg: String) {
        val i = LockShortcuts.launchIntent(this, pkg)
        if (i == null || runCatching { startActivity(i) }.isFailure) {
            Toast.makeText(this, R.string.clone_not_installed, Toast.LENGTH_SHORT).show()
        }
        finish()
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        else @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    companion object { const val EXTRA_PKG = "pkg" }
}
