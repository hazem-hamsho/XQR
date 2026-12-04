package com.secureqr.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import com.secureqr.core.PqcQr
import com.secureqr.core.SecureQr
import com.secureqr.core.UnlockBackoff
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.AEADBadTagException

/** Access this guard on the same serialized dispatcher as key derivation. */
internal class UnlockAttemptGuard(context: Context, private val canonicalCode: String) {
    sealed interface Result {
        data class Unlocked(val decoded: SecureQr.Decoded, val organizationName: String, val organizationId: String) : Result
        data class AuthenticationFailed(val retryAt: Long) : Result
        data class Waiting(val retryAt: Long) : Result
        data object KeyUnavailable : Result
        data object Expired : Result
    }

    private data class Entry(
        val failures: Int,
        val bootCount: Int,
        val elapsedDeadline: Long,
        val wallDeadline: Long,
    )

    private val app = context.applicationContext
    private val fingerprint by lazy {
        Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(canonicalCode.toByteArray(Charsets.US_ASCII)),
        )
    }
    private val preferences by lazy {
        app.getSharedPreferences("unlock_attempts", Context.MODE_PRIVATE)
    }
    private val bootCount by lazy {
        try {
            Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, UNKNOWN_BOOT)
        } catch (_: SecurityException) {
            UNKNOWN_BOOT
        }
    }

    fun retryAt(): Long = readEntry()?.let(::retryAt) ?: 0L

    class RetryRequired(val retryAt: Long, val authenticationFailed: Boolean) : Exception()

    fun <T> authenticate(operation: () -> T): T {
        val previous = readEntry()
        val retryAt = previous?.let(::retryAt) ?: 0L
        if (retryAt > SystemClock.elapsedRealtime()) throw RetryRequired(retryAt, false)
        val decoded = try {
            operation()
        } catch (_: AEADBadTagException) {
            val failures = UnlockBackoff.nextFailureCount(previous?.failures ?: 0)
            val wait = UnlockBackoff.delayMillis(failures)
            val elapsedDeadline = if (wait == 0L) 0L else SystemClock.elapsedRealtime() + wait
            val wallDeadline = if (wait == 0L) 0L else wallNow() + wait
            saveEntry(Entry(failures, bootCount, elapsedDeadline, wallDeadline))
            throw RetryRequired(elapsedDeadline, true)
        }
        if (previous != null) persist(preferences.edit().remove(fingerprint))
        return decoded
    }

    fun unlock(password: CharArray): Result = try {
        authenticate {
            OrganizationKeys.withPrivateKeys(app) { identities ->
                if (identities.isEmpty()) throw RecipientKeyUnavailableException()
                val matched = PqcQr.decryptAny(canonicalCode, password, identities.map { it.seed })
                Result.Unlocked(matched.decoded(), identities[matched.recipientIndex()].info.name, identities[matched.recipientIndex()].info.id)
            }
        }
    } catch (retry: RetryRequired) {
        if (retry.authenticationFailed) Result.AuthenticationFailed(retry.retryAt)
        else Result.Waiting(retry.retryAt)
    } catch (_: com.secureqr.core.MessageExpiredException) {
        Result.Expired
    } catch (_: RecipientKeyUnavailableException) {
        Result.KeyUnavailable
    }

    private fun retryAt(entry: Entry): Long {
        if (entry.wallDeadline == 0L) return 0L
        val currentBoot = bootCount
        if (currentBoot != UNKNOWN_BOOT && currentBoot == entry.bootCount) {
            return entry.elapsedDeadline
        }
        val wall = wallNow()
        val remaining = (entry.wallDeadline - wall)
            .coerceIn(0L, UnlockBackoff.delayMillis(entry.failures))
        val retryAt = if (remaining == 0L) 0L else SystemClock.elapsedRealtime() + remaining
        if (currentBoot != UNKNOWN_BOOT) {
            // At reboot, establish a new monotonic deadline using the remaining wall-clock interval.
            saveEntry(
                Entry(
                    entry.failures,
                    currentBoot,
                    retryAt,
                    if (remaining == 0L) 0L else wall + remaining,
                ),
            )
        }
        return retryAt
    }

    private fun readEntry(): Entry? {
        val encoded = preferences.getString(fingerprint, null) ?: return null
        val parts = encoded.split(':')
        check(parts.size == 4)
        return Entry(parts[0].toInt(), parts[1].toInt(), parts[2].toLong(), parts[3].toLong())
    }

    private fun saveEntry(entry: Entry) {
        val encoded = "${entry.failures}:${entry.bootCount}:${entry.elapsedDeadline}:${entry.wallDeadline}"
        persist(preferences.edit().putString(fingerprint, encoded))
    }

    @SuppressLint("ApplySharedPref")
    private fun persist(editor: SharedPreferences.Editor) {
        // Finish the write on the crypto worker before reporting success or failure to the screen.
        check(editor.commit()) { "Could not persist unlock attempts" }
    }

    private fun wallNow(): Long = System.currentTimeMillis().coerceAtLeast(0L)

    private companion object {
        const val UNKNOWN_BOOT = -1
    }
}
