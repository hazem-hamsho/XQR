package com.secureqr.android

import android.annotation.SuppressLint
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.secureqr.core.AppLockPolicy
import java.io.File
import java.lang.ref.WeakReference

internal enum class AppLockError { NOT_CONFIGURED, AUTH_FAILED, CANCELED, STORAGE, UNAVAILABLE }

/** Main-thread adapter. It never persists a grant or accesses institution/message storage. */
internal class AppLockController(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val policy = try {
        AppLockPolicy(AppLockPreferences.read(app), true)
    } catch (_: Exception) {
        AppLockPolicy(true, false)
    }
    private val main = Handler(Looper.getMainLooper())
    private var host = WeakReference<FragmentActivity>(null)
    private var observer: LifecycleEventObserver? = null
    private var prompt: BiometricPrompt? = null
    private var foregroundEpoch = 0L
    private var autoAttempted = false

    var enabled by mutableStateOf(policy.enabled())
        private set
    var locked by mutableStateOf(policy.locked())
        private set
    var busy by mutableStateOf(policy.busy())
        private set
    var error by mutableStateOf(if (policy.storageHealthy()) null else AppLockError.STORAGE)
        private set

    /** Call from each Activity's onCreate, including after configuration recreation. */
    fun bind(activity: FragmentActivity) {
        if (host.get() === activity) return
        detachHost()
        foregroundEpoch++
        host = WeakReference(activity)
        if (policy.busy()) {
            // AndroidX retains the native request; a new wrapper reconnects its callback.
            prompt = createPrompt(activity, policy.activeTicket())
        }
        val listener = LifecycleEventObserver { source, event ->
            if (host.get() !== source) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (policy.busy()) autoAttempted = true else scheduleAutoUnlock(activity)
                }
                Lifecycle.Event.ON_STOP -> {
                    policy.background()
                    foregroundEpoch++
                    if (!policy.busy()) autoAttempted = false
                    publish()
                    // Do not cancel an active request: credentials can use another Activity.
                }
                Lifecycle.Event.ON_DESTROY -> {
                    if (!activity.isChangingConfigurations) {
                        policy.invalidate()
                        prompt?.cancelAuthentication()
                    }
                    prompt = null
                    detachHost()
                    publish()
                }
                else -> Unit
            }
        }
        observer = listener
        activity.lifecycle.addObserver(listener)
    }

    fun unlock() = request(AppLockPolicy.Action.UNLOCK)
    fun enable() = request(AppLockPolicy.Action.ENABLE)
    fun disable() = request(AppLockPolicy.Action.DISABLE)

    fun clearError() {
        error = if (policy.storageHealthy()) null else AppLockError.STORAGE
    }

    private fun scheduleAutoUnlock(activity: FragmentActivity) {
        if (!policy.locked() || !policy.storageHealthy() || autoAttempted) return
        autoAttempted = true
        val epoch = foregroundEpoch
        // Authentication adds a Fragment. Wait until lifecycle transaction dispatch is over.
        main.post {
            if (host.get() === activity && epoch == foregroundEpoch && isHostStarted()
                && policy.locked() && !policy.busy()
            ) request(AppLockPolicy.Action.UNLOCK)
        }
    }

    private fun request(action: AppLockPolicy.Action) {
        if (AppLockPreferences.failed) policy.storageFailed()
        if (!policy.storageHealthy()) {
            error = AppLockError.STORAGE
            publish()
            return
        }
        if (policy.busy()) return
        if (action == AppLockPolicy.Action.ENABLE && policy.enabled()) return
        if (action != AppLockPolicy.Action.ENABLE && !policy.enabled()) return
        if (action == AppLockPolicy.Action.UNLOCK && !policy.locked()) return
        val activity = host.get()
        if (activity == null || !isHostStarted() || activity.supportFragmentManager.isStateSaved) {
            error = AppLockError.UNAVAILABLE
            return
        }
        val unavailable = availabilityError()
        if (unavailable != null) {
            error = unavailable
            return
        }
        autoAttempted = true
        error = null
        val ticket = policy.begin(action)
        publish()
        try {
            prompt = createPrompt(activity, ticket)
            prompt!!.authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle(app.getString(R.string.app_lock_prompt_title))
                    .setSubtitle(app.getString(R.string.app_lock_prompt_subtitle))
                    .setAllowedAuthenticators(authenticators())
                    .build(),
            )
        } catch (_: Exception) {
            if (policy.reject(ticket)) {
                prompt = null
                error = AppLockError.UNAVAILABLE
                publish()
            }
        }
    }

    private fun createPrompt(activity: FragmentActivity, ticket: Long): BiometricPrompt =
        BiometricPrompt(activity, ContextCompat.getMainExecutor(app), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (ticket != policy.activeTicket()) return
                if (AppLockPreferences.failed) {
                    policy.storageFailed()
                    error = AppLockError.STORAGE
                } else {
                    val completion = policy.authenticated(ticket, isHostStarted()) { value ->
                        AppLockPreferences.write(app, value)
                    }
                    error = when (completion) {
                        AppLockPolicy.Completion.APPLIED -> null
                        AppLockPolicy.Completion.BACKGROUND -> AppLockError.AUTH_FAILED
                        AppLockPolicy.Completion.STORAGE_FAILED -> AppLockError.STORAGE
                        else -> return
                    }
                }
                prompt = null
                if (!isHostStarted()) autoAttempted = false
                publish()
            }

            override fun onAuthenticationFailed() {
                // A nonmatching biometric is nonterminal; the native prompt remains active.
                if (ticket == policy.activeTicket()) error = AppLockError.AUTH_FAILED
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (!policy.reject(ticket)) return
                prompt = null
                val canceled = errorCode == BiometricPrompt.ERROR_CANCELED
                    || errorCode == BiometricPrompt.ERROR_USER_CANCELED
                    || errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                // Credential cancellation may be delivered before ON_START. Keep manual retry
                // for that return too, rather than immediately reopening the canceled prompt.
                if (!isHostStarted() && !canceled) autoAttempted = false
                error = when (errorCode) {
                    BiometricPrompt.ERROR_CANCELED,
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> AppLockError.CANCELED
                    BiometricPrompt.ERROR_NO_BIOMETRICS,
                    BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> AppLockError.NOT_CONFIGURED
                    BiometricPrompt.ERROR_HW_NOT_PRESENT,
                    BiometricPrompt.ERROR_HW_UNAVAILABLE -> AppLockError.UNAVAILABLE
                    else -> AppLockError.AUTH_FAILED
                }
                publish()
            }
        })

    private fun authenticators(): Int =
        (if (Build.VERSION.SDK_INT >= 30) BiometricManager.Authenticators.BIOMETRIC_STRONG
        else BiometricManager.Authenticators.BIOMETRIC_WEAK) or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    private fun availabilityError(): AppLockError? = try {
        when (BiometricManager.from(app).canAuthenticate(authenticators())) {
            BiometricManager.BIOMETRIC_SUCCESS -> null
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> AppLockError.NOT_CONFIGURED
            else -> if (app.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == false) {
                AppLockError.NOT_CONFIGURED
            } else {
                AppLockError.UNAVAILABLE
            }
        }
    } catch (_: Exception) {
        AppLockError.UNAVAILABLE
    }

    private fun isHostStarted(): Boolean = host.get()?.let {
        !it.isFinishing && !it.isDestroyed && it.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    } == true

    private fun publish() {
        enabled = policy.enabled()
        locked = policy.locked()
        busy = policy.busy()
    }

    private fun detachHost() {
        val previous = host.get()
        observer?.let { previous?.lifecycle?.removeObserver(it) }
        observer = null
        host.clear()
    }

    override fun onCleared() {
        policy.invalidate()
        prompt?.cancelAuthentication()
        prompt = null
        main.removeCallbacksAndMessages(null)
        detachHost()
        super.onCleared()
    }
}

/** Separate flag storage; a failed commit must never expose its in-memory false as success. */
private object AppLockPreferences {
    private const val STORE = "app_lock_v1"
    private const val SCHEMA = "schema"
    private const val ENABLED = "enabled"
    private const val FAILED_COMMIT = "failed_commit"
    private val monitor = Any()
    @Volatile var failed = false
        private set

    fun read(context: Context): Boolean = synchronized(monitor) {
        try {
            readChecked(context)
        } catch (failure: Exception) {
            failed = true
            throw failure
        }
    }

    private fun readChecked(context: Context): Boolean {
        check(!failed) { "App lock storage unavailable" }
        val prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        val entries = prefs.all
        val file = File(context.applicationInfo.dataDir, "shared_prefs/$STORE.xml")
        val backup = File(context.applicationInfo.dataDir, "shared_prefs/$STORE.xml.bak")
        if (entries.isEmpty() && !file.exists() && !backup.exists()) return false
        // SharedPreferences can turn a malformed XML file into an empty map; never treat it as off.
        check(entries.keys == setOf(SCHEMA, ENABLED, FAILED_COMMIT)
            && entries[SCHEMA] == 1 && entries[ENABLED] is Boolean && entries[FAILED_COMMIT] == false
        ) { "Invalid app lock settings" }
        return entries[ENABLED] as Boolean
    }

    @SuppressLint("ApplySharedPref")
    fun write(context: Context, enabled: Boolean): Boolean = synchronized(monitor) {
        var prefs: android.content.SharedPreferences? = null
        try {
            prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
            readChecked(context)
            check(prefs.edit().putInt(SCHEMA, 1).putBoolean(ENABLED, enabled)
                .putBoolean(FAILED_COMMIT, false).commit()) { "App lock commit failed" }
            true
        } catch (_: Exception) {
            // commit(false) can still modify SharedPreferences memory before failing on disk.
            failed = true
            try {
                prefs?.edit()?.putBoolean(FAILED_COMMIT, true)?.commit()
            } catch (_: Exception) {
                // The process latch remains closed even if the marker cannot be saved.
            }
            false
        }
    }
}
