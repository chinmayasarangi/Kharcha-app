package com.kharcha.app

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kharcha.app.ui.AppRoot
import com.kharcha.app.ui.LockScreen
import com.kharcha.app.ui.theme.KharchaTheme
import com.kharcha.app.work.Notifier

class MainActivity : FragmentActivity() {

    private var locked by mutableStateOf(false)
    private var pendingRoute by mutableStateOf<String?>(null)
    private var lastForegroundSync = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        // Taken once; the navigation library would otherwise act on whatever address another app put in the intent.
        if (savedInstanceState == null) pendingRoute = Notifier.routeOf(intent)
        intent = Intent(this, MainActivity::class.java)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as KharchaApp
        // Kept for the life of the process: turning the phone keeps the app open, coming back after it was closed doesn't.
        locked = app.prefs.current.appLock && !app.unlocked
        setContent {
            val settings by app.prefs.settings.collectAsStateWithLifecycle()
            com.kharcha.app.util.Fmt.currency = settings.currency
            androidx.compose.runtime.LaunchedEffect(settings.appLock) { hidePreview(settings.appLock) }
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val dark = settings.theme >= 2 || (settings.theme == 0 && systemDark)
            androidx.compose.runtime.DisposableEffect(dark) {
                val clear = android.graphics.Color.TRANSPARENT
                enableEdgeToEdge(
                    statusBarStyle = if (dark) androidx.activity.SystemBarStyle.dark(clear) else androidx.activity.SystemBarStyle.light(clear, clear),
                    navigationBarStyle = if (dark) androidx.activity.SystemBarStyle.dark(clear) else androidx.activity.SystemBarStyle.light(clear, clear),
                )
                onDispose {}
            }
            KharchaTheme(settings.theme) {
                if (locked && settings.appLock) {
                    LockScreen(onUnlock = { authenticate() })
                } else {
                    AppRoot(
                        startRoute = pendingRoute,
                        onRouteConsumed = { pendingRoute = null },
                        onEnableLock = { enabled, done -> if (enabled) authenticate(noScreenLock = { done(false) }) { done(true) } else done(false) },
                    )
                }
            }
        }
        if (locked) authenticate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Notifier.routeOf(intent)?.let { pendingRoute = it }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) (application as KharchaApp).leftAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        val app = application as KharchaApp
        app.alertPrefs.refresh()
        // Pick up changes made on the other phone whenever the app is opened.
        if (SystemClock.elapsedRealtime() - lastForegroundSync > 120_000) {
            lastForegroundSync = SystemClock.elapsedRealtime()
            com.kharcha.app.sync.SyncManager.syncNowInBackground(app)
        }
        // Re-lock after one minute in the background (short trips to file pickers don't re-lock).
        if (app.prefs.current.appLock && app.leftAt > 0 && SystemClock.elapsedRealtime() - app.leftAt > 60_000) {
            app.unlocked = false
            locked = true
            authenticate()
        }
    }

    /** Keeps the app's contents out of the recent-apps preview while the app lock is on. */
    private fun hidePreview(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!on)
        else if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun unlock() {
        (application as KharchaApp).unlocked = true
        locked = false
    }

    private fun authenticate(noScreenLock: () -> Unit = {}, onSuccess: () -> Unit = {}) {
        if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            // The phone itself has no lock: nothing to authenticate against. Any other problem keeps the app locked.
            unlock()
            noScreenLock()
            return
        }
        // Android 11+ can insist on a secure fingerprint or face reader; the phone's PIN always works too.
        val authenticators = (if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_STRONG else BIOMETRIC_WEAK) or DEVICE_CREDENTIAL
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    unlock()
                    onSuccess()
                }
            })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Kharcha")
                .setSubtitle("Use fingerprint, face or screen lock")
                .setAllowedAuthenticators(authenticators)
                .build()
        )
    }
}
