package com.secureqr.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.secureqr.core.PqcQr
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class RecipientKeyUnavailableException(cause: Throwable? = null) :
    GeneralSecurityException("The recipient key is unavailable on this device", cause)

/** Call from a background worker. The private seed is kept encrypted in app-private storage. */
internal object RecipientKeys {
    private const val PREFERENCES = "recipient_identity"
    private const val RECORD = "ml_kem_768_v1"
    private const val PENDING = "ml_kem_768_v1_pending"
    private const val KEY_ALIAS = "secureqr.mlkem768.wrapping.v1"
    private const val ANDROID_KEY_STORE = "AndroidKeyStore"
    private const val WRAP_ALGORITHM = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BYTES = 16
    private const val PRIVATE_SEED_BYTES = 64
    private const val WRAPPED_BYTES = IV_BYTES + PRIVATE_SEED_BYTES + TAG_BYTES
    private const val WRAPPED_TEXT_LENGTH = (WRAPPED_BYTES * 8 + 5) / 6
    private val lock = Any()
    private var writeFailed = false

    fun publicCode(context: Context): String = synchronized(lock) {
        if (writeFailed) throw RecipientKeyUnavailableException()
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val existing = preferences.getString(RECORD, null)
        if (existing != null) {
            val stored = read(existing)
            unwrap(stored).fill(0)
            return@synchronized stored.publicCode
        }
        val store = loadKeyStore()
        if (!preferences.getBoolean(PENDING, false)) {
            if (store.containsAlias(KEY_ALIAS)) throw RecipientKeyUnavailableException()
            // Persist first-setup state before creating an alias that can survive process death.
            persist(preferences.edit().putBoolean(PENDING, true))
        }

        val identity = PqcQr.generateRecipientKeys()
        val publicCode = identity.publicKeyCode()
        val seed = identity.privateKeyBytes()
        try {
            check(seed.size == PRIVATE_SEED_BYTES)
            val cipher = Cipher.getInstance(WRAP_ALGORITHM)
            cipher.init(Cipher.ENCRYPT_MODE, wrappingKey(store, create = true))
            check(cipher.iv.size == IV_BYTES)
            cipher.updateAAD(publicCode.toByteArray(Charsets.US_ASCII))
            val wrapped = cipher.iv + cipher.doFinal(seed)
            val encodedWrapped = Base64.getEncoder().withoutPadding().encodeToString(wrapped)
            persist(preferences.edit().putString(RECORD, "$publicCode:$encodedWrapped").remove(PENDING))
            publicCode
        } finally {
            seed.fill(0)
        }
    }

    fun <T> withPrivateKey(context: Context, block: (ByteArray) -> T): T {
        val seed = synchronized(lock) {
            if (writeFailed) throw RecipientKeyUnavailableException()
            val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            val encoded = preferences.getString(RECORD, null) ?: throw RecipientKeyUnavailableException()
            unwrap(read(encoded))
        }
        try {
            return block(seed)
        } finally {
            seed.fill(0)
        }
    }

    private data class KeyRecord(val publicCode: String, val wrapped: ByteArray)

    private fun read(value: String): KeyRecord {
        val delimiter = value.indexOf(':')
        if (delimiter < 1 || value.length - delimiter - 1 != WRAPPED_TEXT_LENGTH) {
            throw RecipientKeyUnavailableException()
        }
        val publicCode = value.substring(0, delimiter)
        if (!PqcQr.isRecipientCode(publicCode)) throw RecipientKeyUnavailableException()
        val wrapped = try {
            Base64.getDecoder().decode(value.substring(delimiter + 1))
        } catch (failure: IllegalArgumentException) {
            throw RecipientKeyUnavailableException(failure)
        }
        if (wrapped.size != WRAPPED_BYTES) throw RecipientKeyUnavailableException()
        return KeyRecord(publicCode, wrapped)
    }

    private fun unwrap(stored: KeyRecord): ByteArray = try {
        val cipher = Cipher.getInstance(WRAP_ALGORITHM)
        cipher.init(
            Cipher.DECRYPT_MODE,
            wrappingKey(loadKeyStore(), create = false),
            GCMParameterSpec(TAG_BYTES * 8, stored.wrapped, 0, IV_BYTES),
        )
        cipher.updateAAD(stored.publicCode.toByteArray(Charsets.US_ASCII))
        cipher.doFinal(stored.wrapped, IV_BYTES, stored.wrapped.size - IV_BYTES).also {
            if (it.size != PRIVATE_SEED_BYTES) {
                it.fill(0)
                throw RecipientKeyUnavailableException()
            }
        }
    } catch (failure: Exception) {
        if (failure is RecipientKeyUnavailableException) throw failure
        throw RecipientKeyUnavailableException(failure)
    }

    private fun loadKeyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    private fun wrappingKey(store: KeyStore, create: Boolean): SecretKey {
        val existing = store.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing
        if (existing != null || !create) throw RecipientKeyUnavailableException()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE).apply {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    @SuppressLint("ApplySharedPref")
    private fun persist(editor: SharedPreferences.Editor) {
        if (!editor.commit()) {
            // A failed commit may still expose an in-memory value until the process exits.
            writeFailed = true
            throw RecipientKeyUnavailableException()
        }
    }
}
